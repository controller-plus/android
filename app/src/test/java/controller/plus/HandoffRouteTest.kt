package controller.plus

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class HandoffRouteTest {
  private fun get(s: Any, key: String): Any? = s.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(s)
  private fun set(s: Any, key: String, v: Any?) { s.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(s, v) }
  private fun call(s: Any, key: String, vararg args: Any?): Any? = s.javaClass.declaredMethods.first { it.name == key && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(s, *args)
  private fun fixture(pin: String? = null): Pair<ControllerSession, RememberedComputer> {
    val ctx = SessionTestContext(); val computers = ctx.computers()
    val c = RememberedComputer("third-review", "Review", "macOS", "127.0.0.1", 49809, "/ws", PinFixtures.leafPin,
      "http://127.0.0.1:49801", 0, "https://controller.plus", "r".repeat(22), pin)
    computers.save(c, "s".repeat(43))
    val s = ControllerSession(ctx, computers)
    set(s, "pairing", Pairing.remote(c, "s".repeat(43)))
    set(s, "computerId", c.id); set(s, "fellBack", true); set(s, "closed", false); set(s, "ready", true)
    return s to c
  }
  private class RecordingSocket : okhttp3.WebSocket {
    val frames = mutableListOf<Any>()
    override fun request() = okhttp3.Request.Builder().url("http://127.0.0.1:49809").build()
    override fun queueSize() = 0L
    override fun send(text: String): Boolean { frames.add(text); return true }
    override fun send(bytes: okio.ByteString): Boolean { frames.add(bytes); return true }
    override fun close(code: Int, reason: String?) = true
    override fun cancel() {}
  }
  @Test fun peerFlushMustPrecedeMarkerOnAnOrderedRoute() {
    val (s, c) = fixture()
    try {
      val peer = RecordingPeer("turn")
      val old = RecordingSocket(); val direct = RecordingSocket()
      set(s, "peer", peer); set(s, "inputOnPeer", true); set(s, "wire", true); set(s, "socket", old); (get(s, "peerDrain") as PeerInputDrain).apply { negotiated = true; acknowledge(0) }
      s.controls.buttons[0] = 1.0; s.sendInput(force = true)
      s.controls.buttons[0] = 0.0; s.sendInput(force = true)
      call(s, "promoteDirect", direct, Pairing.remembered(c, "s".repeat(43)), c,
        JSONObject().put("playerId", "p1").put("wire", 1).put("handoff", true).put("handoffDrain", "candidate-token").put("peerDrain", true))
      val markers = old.frames.filterIsInstance<String>().map(::JSONObject).filter { it.optString("event") == "handoff-end" }
      val inputs = old.frames.filterIsInstance<okio.ByteString>()
      assertEquals(1, markers.size)
      assertTrue(markers.single().getJSONObject("payload").getBoolean("peer"))
      assertFalse("The claimed ordered relay flush actually went to WebRTC", inputs.isEmpty())
      val fence = JSONObject(String(peer.sentReliable.last(), Charsets.UTF_8)).getJSONObject("payload")
      assertEquals("candidate-token", fence.getString("token"))
      val journal = fence.getJSONArray("buttons")
      assertEquals(listOf(1.0, 0.0), (0 until journal.length()).map { journal.getJSONObject(it).getJSONArray("buttons").getDouble(0) })
      assertEquals(2, fence.getInt("revision"))
      assertFalse("Keep reliable edges alive until the desktop acknowledges the drain", peer.closed)
      val count = old.frames.size
      s.controls.buttons[1] = 1.0; s.sendInput(force = true)
      assertEquals(count, old.frames.size)
      call(s, "receive", "{\"v\":1,\"type\":\"handoff\"}")
      assertTrue(peer.closed)
    } finally { s.close() }
  }
  @Test fun replayAndTamperCannotChangeOrClearAnExistingKeyPin() {
    val original = PinFixtures.spkiSha256
    val (s, c) = fixture(original)
    try {
      val join = (get(s, "pairing") as Pairing).computerJoin!!
      call(s, "hello", get(s, "pairing"), true)
      val phone = get(s, "phoneNonce") as String
      val nonce = "n".repeat(22); val other = "x".repeat(43); val key = ComputerProof.key(join.secret)
      val base = ComputerProof.proof(key, "computer", join.computer, join.pairing, phone, nonce)
      call(s, "receive", JSONObject().put("v", 1).put("type", "challenge").put("nonce", nonce).put("proof", base).toString())
      for (fields in listOf(listOf("different-computer", join.pairing, phone, nonce), listOf(join.computer, "different-pairing", phone, nonce),
        listOf(join.computer, join.pairing, "stale-phone-nonce", nonce), listOf(join.computer, join.pairing, phone, "stale-computer-nonce"))) {
        val bad = ComputerProof.keyProof(key, fields[0], fields[1], fields[2], fields[3], other)
        call(s, "receiveKeyChallenge", JSONObject().put("nonce", nonce).put("keyPin", other).put("keyProof", bad))
        assertEquals(original, s.computers.all().first().keyPin)
      }
      val signed = ComputerProof.keyProof(key, join.computer, join.pairing, phone, nonce, other)
      for (swapped in listOf("", original)) {
        call(s, "receiveKeyChallenge", JSONObject().put("nonce", nonce).put("keyPin", swapped).put("keyProof", signed))
        assertEquals(original, s.computers.all().first().keyPin)
      }
      call(s, "hello", get(s, "pairing"), true)
      call(s, "receiveKeyChallenge", JSONObject().put("nonce", nonce).put("keyPin", other).put("keyProof", signed))
      assertEquals(original, s.computers.all().first().keyPin)
      println("ANDROID_KEY_PROOF_MATRIX wrongComputer=refused wrongPairing=refused oldPhone=refused oldComputer=refused swappedPin=refused downgrade=refused newHelloReplay=refused")
    } finally { s.close() }
  }
  @Test fun legacyOwnerRemovalBeforeCandidateHelloMustStayTerminal() {
    val (s, _) = fixture()
    try {
      val status = mutableListOf<String>(); s.onStatus = { status.add(it) }
      val upgrade = get(s, "directUpgrade") as DirectUpgrade
      upgrade.start(DirectAddress("127.0.0.1", 49809), null, 0.0)
      val attempt = upgrade.due(500.0)!!
      // No candidate socket was opened or hello sent, so no desktop takeover happened.
      call(s, "socketClosed", get(s, "generation"), 4003)
      call(s, "failedDirectUpgrade", attempt)
      println("ANDROID_LEGACY_OWNER_REMOVAL closed=${get(s, "closed")} retryScheduled=${get(s, "retryTask") != null} status=$status")
      assertTrue("An owner removal before any candidate hello cannot be an upgrade takeover", get(s, "closed") as Boolean)
      assertNull(get(s, "retryTask"))
    } finally { s.close() }
  }
  private class RecordingPeer(override val route: String) : SessionPeer {
    override val id = "recording"
    override val isOpen get() = !closed
    var closed = false
    val sentInput = mutableListOf<ByteArray>(); val sentReliable = mutableListOf<ByteArray>()
    override fun receive(data: JSONObject) {}
    override fun sendInput(bytes: ByteArray): Boolean { sentInput.add(bytes); return true }
    override fun sendReliable(bytes: ByteArray): Boolean { sentReliable.add(bytes); return true }
    override fun close(notify: Boolean) { closed = true }
  }
  @Test fun unorderedPeerEdgesHaveTheSameReliableFence() {
    for (route in listOf("lan", "p2p")) {
      val (s, c) = fixture()
      try {
        val peer = RecordingPeer(route)
        set(s, "peer", peer); set(s, "inputOnPeer", true); set(s, "wire", true); set(s, "socket", RecordingSocket()); (get(s, "peerDrain") as PeerInputDrain).apply { negotiated = true; acknowledge(0) }
        s.controls.buttons[0] = 1.0; s.sendInput(force = true)
        s.controls.buttons[0] = 0.0; s.sendInput(force = true)
        assertEquals(2, peer.sentReliable.size)
        call(s, "promoteDirect", RecordingSocket(), Pairing.remembered(c, "s".repeat(43)), c,
          JSONObject().put("playerId", "p1").put("wire", 1).put("handoff", true).put("handoffDrain", "candidate-token").put("peerDrain", true))
        val fence = JSONObject(String(peer.sentReliable.last(), Charsets.UTF_8)).getJSONObject("payload")
        assertEquals(2, fence.getJSONArray("buttons").length())
        assertFalse(peer.closed)
      } finally { s.close() }
    }
  }
  @Test fun peerJournalReceiptsWrapAndLimits() {
    val journal = PeerInputDrain()
    fun packet(seq: Int, mask: Int = 0) = byteArrayOf(1, (seq and 255).toByte(), (seq shr 8).toByte(), 0, mask.toByte(), 0)
    journal.sent(packet(65535, 1), true); journal.sent(packet(0), true); journal.sent(packet(0), true)
    assertEquals(2, journal.inputs.size)
    journal.acknowledge(1)
    assertEquals(listOf(2L), journal.inputs.map { it.revision })
    journal.sent(packet(4096), false); assertFalse(journal.safe)
    journal.acknowledge(2); assertTrue(journal.safe)
    journal.reset()
    for (seq in 0..256) journal.sent(packet(seq, seq % 2), true)
    assertEquals(256, journal.inputs.size); assertFalse(journal.safe)
    journal.acknowledge(256); assertFalse(journal.safe)
    journal.acknowledge(257); assertTrue(journal.safe)
  }
  @Test fun candidateHelloEvidenceExpiresWithItsAttempt() {
    val plan = DirectUpgrade()
    plan.start(DirectAddress("127.0.0.1", 49809), null, 0.0)
    val first = plan.due(500.0)!!
    plan.sentHello(first); assertTrue(plan.candidateHelloSent)
    plan.failed(first, 1000.0); assertFalse(plan.candidateHelloSent)
    val second = plan.due(plan.nextAt)!!
    plan.sentHello(first); assertFalse(plan.candidateHelloSent)
    plan.sentHello(second); assertTrue(plan.candidateHelloSent)
    plan.pause(); assertFalse(plan.candidateHelloSent)
  }

}
