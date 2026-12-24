package controller.plus

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class SessionHandoffTest {
  @Test fun waitingForAControllerSurvivesOfflineRecoveryUntilAPlayableView() {
    val s=session()
    try {
      call(s,"receive",JSONObject().put("v",1).put("type","view").put("view",JSONObject().put("kind","waiting")).toString())
      assertEquals("G1",s.currentStatus?.code)
      s.networkChanged("unknown");assertEquals("N1",s.currentStatus?.code)
      s.networkChanged("wifi");assertEquals("G1",s.currentStatus?.code)
      call(s,"receive",JSONObject().put("v",1).put("type","view").put("view",JSONObject().put("kind","gamepad")).toString())
      assertNull(s.currentStatus);assertFalse(s.surfaceSuspended)
    }finally{s.close()}
  }
  @Test fun firstAttemptsUseN6AndAJoinedConnectionUsesN3() {
    for(joined in listOf(false,true)) {
      val s=session()
      try {
        set(s,"welcomed",joined);set(s,"ready",joined)
        call(s,"socketClosed",7,1006)
        assertEquals(if(joined)"N3" else "N6",s.currentStatus?.code)
        assertTrue(s.journal.snapshot().all { it.code == if(joined)"N3" else "N6" })
        assertTrue(s.surfaceSuspended)
      } finally {s.close()}
    }
  }
  @Test fun phoneLossTakesPriorityOverGameLossAndLeavingClearsTheLocalExit() {
    val s=session()
    set(s,"hostAvailable",false)
    assertEquals("G2",s.currentStatus?.code);assertTrue(s.surfaceSuspended)
    s.showStatus(StatusCatalog.of("N1"));assertEquals("N1",s.currentStatus?.code)
    s.showStatus(StatusCatalog.of("N3"));assertEquals("N3",s.currentStatus?.code)
    s.close();assertFalse(s.canDisconnect)
  }
  @Test fun reportTargetUsesTheRoomNameAndClearsOnLeave() {
    val s=session()
    set(s,"computerId",null)
    call(s,"receive",JSONObject().put("v",1).put("type","state")
      .put("room",JSONObject().put("name","Local motion game")).toString())
    assertEquals("Local motion game",s.targetName)
    s.close()
    assertNull(s.targetName)
  }
  @Test fun leavingClearsAHostNoticeEvenWithoutALocalFailure() {
    val s=session()
    val seen=mutableListOf<AppStatus?>()
    set(s,"notice",AppStatus("D1","Allow Controller+ on the computer."))
    s.onDiagnostic={seen.add(it)}
    s.close()
    assertNull(s.currentStatus)
    assertEquals(listOf<AppStatus?>(null),seen)
  }
  @Test fun errorAliasesStopRetryingForExpiredRemovedAndMovedSeats() {
    for(error in listOf("invalid_token","token_rejected","removed","room_closed","host_left","moved","seat_moved","resumed_elsewhere","version_mismatch")) {
      val s=session()
      try {
        call(s,"receive",JSONObject().put("v",1).put("type","error").put("code",error).toString())
        assertTrue(error,get(s,"closed") as Boolean)
        assertEquals(error,StatusCatalog.server(error),s.linkStatus?.code)
      } finally {s.close()}
    }
  }
  @Test fun missingRememberedComputerKeepsItsPairingAndSchedulesRetry() {
    val s=session()
    try {
      call(s,"receive",JSONObject().put("v",1).put("type","error").put("code","computer_not_found").toString())
      assertFalse(get(s,"closed") as Boolean)
      assertFalse(get(s,"ready") as Boolean)
      assertEquals("N5",s.linkStatus?.code)
      assertNotNull((get(s,"pairing") as Pairing).computerJoin)
      assertNotNull(get(s,"retryTask"))
    } finally {s.close()}
  }
  private fun get(s: Any, key: String): Any? = s.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(s)
  private fun set(s: Any, key: String, value: Any?) { s.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(s, value) }
  private fun call(s: Any, name: String, vararg args: Any?): Any? = s.javaClass.declaredMethods
    .first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(s, *args)
  private fun session(): ControllerSession {
    val context = SessionTestContext()
    val computers = context.computers()
    computers.save(RememberedComputer("handoff-regression", "Test", "macOS", "127.0.0.1", 49109, "/ws", "a".repeat(64),
      "http://127.0.0.1:49101", 0, "https://controller.plus", "r".repeat(22)), "s".repeat(43))
    return ControllerSession(context, computers).also { s ->
      set(s, "computerId", "handoff-regression")
      set(s, "pairing", Pairing("ws://127.0.0.1:49109/relay/ws", "", "", "http://127.0.0.1:49109",
        computerJoin = ComputerJoin("r".repeat(22), "handoff-regression", "s".repeat(43))))
      set(s, "fellBack", true); set(s, "closed", false); set(s, "ready", true); set(s, "welcomed", true); set(s, "generation", 7)
      set(s, "network", "wifi")
    }
  }
  private fun probe(s: ControllerSession): DirectUpgrade.Attempt {
    val u = get(s, "directUpgrade") as DirectUpgrade
    u.start(DirectAddress("127.0.0.1", 49109), "p1", 0.0)
    return u.due(500.0)!!.also { u.sentHello(it) }
  }
  @Test fun failedCandidateAfterRelayTakeoverReconnectsWithPairing() {
    val s = session()
    try {
      val status = mutableListOf<String>(); s.onStatus = { status.add(it) }
      val attempt = probe(s)
      call(s, "socketClosed", 7, 4003)
      assertTrue(get(s, "ready") as Boolean)
      call(s, "failedDirectUpgrade", attempt)
      assertFalse(get(s, "closed") as Boolean)
      assertFalse(get(s, "ready") as Boolean)
      assertEquals(listOf(StatusCatalog.of("N3",2,"trying the relay").line.replace("Reconnecting ·", "Reconnecting to Test ·")), status)
      assertNotNull((get(s, "pairing") as Pairing).computerJoin)
      assertNotNull(get(s, "retryTask"))
    } finally { s.close() }
  }
  /** After a gap in the Wi-Fi an older relay says 4003 to a phone whose seat it still keeps. The token is good, so the app comes back. */
  @Test fun aRelayThatOnlyMissedThePhoneKeepsItsSeat() {
    val s = session()
    try {
      call(s, "socketClosed", 7, 4003, "Connection timed out")
      assertFalse(get(s, "closed") as Boolean)
      assertFalse(get(s, "ready") as Boolean)
      assertNotNull(get(s, "pairing")); assertNotNull(get(s, "retryTask"))
    } finally { s.close() }
    val removed = session()
    try { call(removed, "socketClosed", 7, 4003, "Token rejected"); assertTrue(get(removed, "closed") as Boolean) } finally { removed.close() }
  }
  @Test fun repeatedLegacyTakeoversKeepBackoffAcrossPairedRecovery() {
    val s = session()
    val delays = mutableListOf<Double>()
    try {
      for (expected in listOf(500.0, 10000.0, 30000.0)) {
        set(s, "ready", true)
        val before = call(s, "now") as Double
        call(s, "startDirectUpgrade")
        val upgrade = get(s, "directUpgrade") as DirectUpgrade
        delays.add(upgrade.nextAt - before)
        assertEquals(expected, upgrade.nextAt - before, 1.0)
        val candidate = upgrade.due(upgrade.nextAt)!!
        upgrade.sentHello(candidate)
        call(s, "socketClosed", get(s, "generation"), 4003)
        call(s, "failedDirectUpgrade", candidate)
        assertFalse(get(s, "closed") as Boolean)
        assertNotNull(get(s, "retryTask"))
        call(s, "open") // Recovery reopens only this test’s closed loopback endpoint.
      }
      println("ANDROID_DESTRUCTIVE_HANDOFF_RETRY_MS $delays")
    } finally { s.close() }
  }
  @Test fun ownerRemovalDuringProbeStaysTerminal() {
    val s = session()
    try {
      probe(s)
      call(s, "receive", JSONObject().put("v", 1).put("type", "view")
        .put("view", JSONObject().put("kind", "gamepad").put("desktop", true).put("ended", "removed")).toString())
      assertTrue(get(s, "closed") as Boolean)
      assertNull((get(s, "directUpgrade") as DirectUpgrade).attempt)
    } finally { s.close() }
  }
  @Test fun ownerClosesCandidateAfterRelayTakeoverStaysTerminal() {
    val s = session()
    try {
      val attempt = probe(s)
      call(s, "socketClosed", 7, 4003)
      call(s, "candidateClosed", attempt, 4003)
      assertTrue(get(s, "closed") as Boolean)
      assertNull((get(s, "directUpgrade") as DirectUpgrade).attempt)
    } finally { s.close() }
  }
  @Test fun revocationDuringProbeStaysTerminal() {
    val s = session()
    try {
      probe(s)
      call(s, "receive", JSONObject().put("v", 1).put("type", "view")
        .put("view", JSONObject().put("kind", "gamepad").put("desktop", true).put("ended", "pairing_revoked")).toString())
      assertTrue(get(s, "closed") as Boolean)
      assertNull(s.computerId)
    } finally { s.close() }
  }
  @Test fun removalOutsideHandoffStaysTerminal() {
    val s = session()
    try { call(s, "socketClosed", 7, 4003); assertTrue(get(s, "closed") as Boolean) }
    finally { s.close() }
  }
  @Test fun newConnectionDropsPreviousSeatExpectationForLegacyDesktop() {
    val s = session()
    try {
      set(s, "directSeatHint", "p1")
      call(s, "open") // Only the deliberately closed localhost port.
      call(s, "receive", "{\"v\":1,\"type\":\"welcome\",\"role\":\"player\",\"playerId\":\"p2\"}")
      call(s, "receive", "{\"v\":1,\"type\":\"view\",\"view\":{\"kind\":\"gamepad\"}}")
      val u = get(s, "directUpgrade") as DirectUpgrade
      u.start(DirectAddress("127.0.0.1", 49109), get(s, "directSeatHint") as String?, 0.0)
      assertTrue(u.accept(u.due(500.0)!!, "p2"))
    } finally { s.close() }
  }
  @Test fun currentRelayMetadataStillFencesWrongSeat() {
    val s = session()
    try {
      call(s, "receive", "{\"v\":1,\"type\":\"view\",\"view\":{\"kind\":\"gamepad\",\"playerId\":\"p2\"}}")
      val u = get(s, "directUpgrade") as DirectUpgrade
      u.start(DirectAddress("127.0.0.1", 49109), get(s, "directSeatHint") as String?, 0.0)
      val attempt = u.due(500.0)!!
      assertFalse(u.accept(attempt, "p1")); assertTrue(u.accept(attempt, "p2"))
    } finally { s.close() }
  }
  @Test fun promotionEndsRelayInputInOrderOnlyWhenTheWelcomeNegotiatesDrain() {
    for (drain in listOf(false, true)) {
      val s = session()
      try {
        val old = RecordingSocket(); val direct = RecordingSocket()
        set(s, "socket", old); set(s, "wire", true)
        s.controls.buttons[0] = 1.0; s.sendInput(force = true)
        s.controls.buttons[0] = 0.0; s.sendInput(force = true)
        val c = s.computers.all().first()
        val welcome = JSONObject().put("playerId", "p1").put("wire", 1).put("handoff", true)
        if (drain) welcome.put("handoffDrain", "this-candidate")
        call(s, "promoteDirect", direct, Pairing.remembered(c, "s".repeat(43)), c, welcome)
        val markers = old.frames.filterIsInstance<String>().map(::JSONObject).filter { it.optString("event") == "handoff-end" }
        assertEquals(if (drain) 1 else 0, markers.size)
        if (drain) {
          assertTrue(old.frames.last() is String)
          val lastInput = old.frames.filterIsInstance<okio.ByteString>().last().toByteArray()
          val sequence = (lastInput[1].toInt() and 255) or ((lastInput[2].toInt() and 255) shl 8)
          assertEquals(sequence, markers.single().getJSONObject("payload").getInt("seq"))
          assertEquals("this-candidate", markers.single().getJSONObject("payload").getString("token"))
        }
        val count = old.frames.size
        s.controls.buttons[1] = 1.0; s.sendInput(force = true)
        assertEquals(count, old.frames.size)
        assertTrue(direct.frames.any { it is okio.ByteString })
      } finally { s.close() }
    }
  }
  private class RecordingSocket : okhttp3.WebSocket {
    val frames = mutableListOf<Any>()
    override fun request() = okhttp3.Request.Builder().url("http://127.0.0.1:49109").build()
    override fun queueSize() = 0L
    override fun send(text: String): Boolean { frames.add(text); return true }
    override fun send(bytes: okio.ByteString): Boolean { frames.add(bytes); return true }
    override fun close(code: Int, reason: String?) = true
    override fun cancel() {}
  }

}
