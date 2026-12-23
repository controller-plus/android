package controller.plus

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import javax.net.ssl.SSLHandshakeException

/** Controller diagnostics and private-screen safety through the real upgrade lifecycle. */
class AppIntegrationTest {
  @Test fun pairingPressStaysLocalUntilLiftWithoutBlockingOtherKeys() {
    val gate = LinkPresses()
    val touch = Controls()
    touch.buttons[0] = 1.0
    assertNull(gate.route(touch, true))
    assertEquals(1.0, touch.buttons[0], 0.0)
    gate.pause()
    assertTrue(gate.parts(listOf("left"), true).isEmpty())
    touch.buttons[1] = 1.0
    val sent = checkNotNull(gate.route(touch, false))
    assertEquals(0.0, sent.buttons[0], 0.0)
    assertEquals(1.0, sent.buttons[1], 0.0)
    assertEquals(listOf("right"), gate.parts(listOf("left", "right"), false))
    gate.pause()
    assertTrue(checkNotNull(gate.route(touch, false)).neutral)
    gate.route(Controls(), false)
    gate.parts(emptyList(), false)
    assertArrayEquals(touch.buttons, gate.route(touch, false)!!.buttons, 0.0)
    assertEquals(listOf("left"), gate.parts(listOf("left"), false))
    // The throttle's copy on the right trigger is a lever, not a press: it goes out again at once.
    val flight = Controls().also { it.buttons[0] = 1.0; it.buttons[7] = 0.6 }
    assertNull(gate.route(flight, true, 7)); gate.pause()
    val back = checkNotNull(gate.route(flight, false, 7))
    assertEquals(0.0, back.buttons[0], 0.0); assertEquals(0.6, back.buttons[7], 0.0)
  }

  private fun get(o: Any, key: String): Any? = o.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(o)
  private fun set(o: Any, key: String, value: Any?) { o.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(o, value) }
  private fun call(o: Any, name: String, vararg args: Any?): Any? = o.javaClass.declaredMethods.first {
    it.name == name && it.parameterCount == args.size
  }.apply { isAccessible = true }.invoke(o, *args)
  private class Socket : WebSocket {
    var cancelled = false
    val frames = mutableListOf<Any>()
    override fun request() = Request.Builder().url("http://127.0.0.1:49109").build()
    override fun queueSize() = 0L
    override fun send(text: String): Boolean { if (cancelled) return false; frames.add(text); return true }
    override fun send(bytes: ByteString): Boolean { if (cancelled) return false; frames.add(bytes); return true }
    override fun close(code: Int, reason: String?) = true.also { cancelled = true }
    override fun cancel() { cancelled = true }
    fun lastInput() = frames.filterIsInstance<ByteString>().last().toByteArray()
  }
  private inner class Fixture : AutoCloseable {
    val context = SessionTestContext()
    val computer = RememberedComputer("integration", "Local computer", "macOS", "127.0.0.1", 49109, "/ws",
      PinFixtures.leafPin, "http://127.0.0.1:49101", 0, "http://localhost:49101", "r".repeat(22), keyPin=PinFixtures.spkiSha256)
    val session = ControllerSession(context, context.computers().apply { save(computer, "s".repeat(43)) })
    val relay = Socket()
    val candidates = mutableListOf<Pair<Socket, WebSocketListener>>()
    val planner get() = get(session, "directUpgrade") as DirectUpgrade
    val drain get() = get(session, "peerDrain") as PeerInputDrain
    init {
      val seats = object : SeatStore(context) {
        private val values = mutableMapOf<String, String>()
        override fun read(id: String) = values[id]
        override fun write(id: String, value: String?) { if (value == null) values.remove(id) else values[id] = value }
      }
      set(session, "store", seats)
      set(session, "pairing", Pairing("ws://127.0.0.1:49101/relay/ws", "", "", "http://127.0.0.1:49101",
        computerJoin = ComputerJoin("r".repeat(22), computer.id, "s".repeat(43))))
      set(session, "computerId", computer.id); set(session, "fellBack", true)
      set(session, "closed", false); set(session, "socket", relay)
      session.clock = { 10000.0 }
      set(session, "network", "wifi")
      frame("welcome", JSONObject().put("role", "player").put("playerId", "p1").put("wire", 1))
      view(JSONObject().put("kind", "gamepad"))
      session.candidateFactory = { _, _, listener -> Socket().also { candidates.add(it to listener) } }
      session.candidateDispatch = { it() }
      session.socketFactory = { _, _, _ -> Socket() }
    }
    fun frame(type: String, value: JSONObject = JSONObject()) {
      call(session, "receive", JSONObject(value.toString()).put("v", 1).put("type", type).toString())
    }
    fun view(value: JSONObject) = frame("view", JSONObject().put("view", value))
    fun host(present: Boolean) = frame("state", JSONObject().put("room", JSONObject().put("host", present)))
    fun probe(): Pair<Socket, WebSocketListener> {
      planner.start(DirectAddress(computer.host, computer.port), "p1", 0.0)
      call(session, "pollDirectUpgrade")
      return candidates.last()
    }
    fun promote(candidate: Pair<Socket, WebSocketListener>) {
      candidate.second.onMessage(candidate.first,
        """{"v":1,"type":"welcome","role":"player","playerId":"p1","wire":1,"handoff":true,"handoffDrain":"integration-boundary","peerDrain":true}""")
    }
    override fun close() = session.close()
  }

  @Test fun contactCancellationPassesSuspensionWhileNewTouchesStayBlocked() {
    Fixture().use { f ->
      f.host(false);assertTrue(f.session.surfaceSuspended);assertEquals(true,get(f.session,"ready"))
      f.relay.frames.clear()
      f.session.event("trackpad-touch",JSONObject().put("fingers",0).put("cancelled",true))
      f.session.event("trackpad-touch",JSONObject().put("fingers",1))
      val events=f.relay.frames.filterIsInstance<String>().map { JSONObject(it) }.filter {it.optString("type")=="event"}
      assertEquals(1,events.size)
      assertEquals("trackpad-touch",events.single().getString("event"))
      assertTrue(events.single().getJSONObject("payload").getBoolean("cancelled"))
    }
  }

  @Test fun goneGameStaysCoveredThroughCandidateAndPromotionUntilItsFreshView() {
    Fixture().use { f ->
      val s = f.session
      s.controls.buttons[0] = 1.0; s.sendInput(force = true)
      val candidate = f.probe()
      f.host(false)
      assertEquals("G2", s.currentStatus?.code); assertTrue(s.surfaceSuspended); assertTrue(s.canDisconnect)
      assertTrue(s.controls.buttons.all { it == 0.0 })
      assertTrue(candidate.first.frames.isEmpty())
      f.promote(candidate)
      assertEquals(ControllerSession.ConnectionState.DRAINING, s.connectionState)
      assertEquals("G2", s.currentStatus?.code); assertTrue(s.surfaceSuspended); assertTrue(s.canDisconnect)
      assertEquals(0, candidate.first.lastInput()[4].toInt())
      f.view(JSONObject().put("peerInputAck", JSONObject().put("epoch", f.drain.epoch).put("revision", 0)))
      assertTrue(s.surfaceSuspended); assertTrue(s.canDisconnect)
      f.view(JSONObject().put("kind", "waiting"))
      assertEquals("G1", s.currentStatus?.code); assertTrue(s.surfaceSuspended)
      f.view(JSONObject().put("kind", "surface").put("surface", JSONObject()))
      assertFalse(s.surfaceSuspended); assertFalse(s.canDisconnect); assertNull(s.currentStatus)
    }
  }

  @Test fun disconnectDuringProbeAndDrainClosesEveryOwnerAndRejectsLateCallbacks() {
    for (promoted in listOf(false, true)) Fixture().use { f ->
      val s = f.session
      f.host(false)
      val candidate = f.probe()
      if (promoted) f.promote(candidate)
      assertTrue(s.canDisconnect)
      s.close(forgetSeat = true)
      val epoch = f.drain.epoch
      val frames = f.relay.frames.size + candidate.first.frames.size
      assertTrue(f.relay.cancelled); assertTrue(candidate.first.cancelled)
      assertEquals(ControllerSession.ConnectionState.STOPPED, s.connectionState)
      f.promote(candidate)
      candidate.second.onFailure(candidate.first, SSLHandshakeException("late"), null)
      candidate.second.onClosed(candidate.first, 4003, "Removed")
      s.sendInput(force = true)
      assertEquals(ControllerSession.ConnectionState.STOPPED, s.connectionState)
      assertEquals(epoch, f.drain.epoch); assertTrue(f.drain.inputs.isEmpty())
      assertEquals(frames, f.relay.frames.size + candidate.first.frames.size)
      assertNull(s.currentStatus); assertFalse(s.canDisconnect); assertNull(get(s, "retryTask"))
    }
  }

  @Test fun reconnectN3KeepsPriorityAndAnOldCandidateCannotClearItOrDeliverItsNotice() {
    Fixture().use { f ->
      val s = f.session; val candidate = f.probe()
      f.host(false)
      call(s, "socketClosed", get(s, "generation"), 1006, "")
      assertEquals(ControllerSession.ConnectionState.PROBING, s.connectionState)
      call(s, "failedDirectUpgrade", f.planner.attempt!!)
      assertEquals("N3", s.currentStatus?.code); assertTrue(s.surfaceSuspended)
      assertEquals(ControllerSession.ConnectionState.RETRYING, s.connectionState)
      call(s, "open")
      assertEquals("N3", s.currentStatus?.code)
      f.promote(candidate)
      candidate.second.onMessage(candidate.first,
        """{"v":1,"type":"view","view":{"kind":"gamepad","notice":{"code":"X42","text":"Old candidate","level":"info"}}}""")
      assertEquals("N3", s.currentStatus?.code); assertNull(s.notice)
      assertTrue(s.surfaceSuspended); assertNull(f.planner.attempt)
      f.frame("welcome", JSONObject().put("role", "player").put("playerId", "p1").put("wire", 1))
      assertTrue(s.surfaceSuspended)
      f.view(JSONObject().put("kind", "gamepad"))
      assertFalse(s.surfaceSuspended); assertEquals("p1", s.displayPlayerId)
    }
  }

  @Test fun aNoticeDoesNotSwallowTheSameViewsReceiptOrCandidateSeatHint() {
    Fixture().use { f ->
      f.drain.negotiated = true
      f.drain.sent(Wire.encodeInput(Controls(), 1), true)
      f.drain.sent(Wire.encodeInput(Controls(buttons = DoubleArray(16) { if (it == 0) 1.0 else 0.0 }), 2), true)
      f.view(JSONObject().put("kind", "gamepad").put("playerId", "p2")
        .put("notice", JSONObject().put("code", "D1").put("text", "Allow access on the computer.").put("level", "warning"))
        .put("peerInputAck", JSONObject().put("epoch", f.drain.epoch).put("revision", 1)))
      assertEquals(listOf(2L), f.drain.inputs.map { it.revision })
      assertEquals("D1", f.session.notice?.code); assertEquals("p2", f.session.displayPlayerId)
    }
  }

  @Test fun explicitTerminalClosesCannotBeMistakenForARelayTakeover() {
    for ((code, reason, status) in listOf(Triple(4003, "Removed", "J2"), Triple(4004, "", "J4"), Triple(4005, "", "J6"))) {
      Fixture().use { f ->
        val candidate = f.probe()
        candidate.second.onOpen(candidate.first, Response.Builder().request(candidate.first.request())
          .protocol(Protocol.HTTP_1_1).code(101).message("Switching").build())
        assertTrue(f.planner.candidateHelloSent)
        call(f.session, "socketClosed", get(f.session, "generation"), code, reason)
        assertEquals(ControllerSession.ConnectionState.STOPPED, f.session.connectionState)
        assertEquals(status, f.session.currentStatus?.code)
        assertTrue(candidate.first.cancelled); assertTrue(f.relay.cancelled)
      }
    }
  }

  @Test fun candidateIdentityFailureResolvesADeferredRelayLossBeforeShowingHelp() {
    Fixture().use { f ->
      val s = f.session; val candidate = f.probe()
      call(s, "socketClosed", get(s, "generation"), 1006, "")
      val error = SSLHandshakeException("test").apply { initCause(PinnedConnection.IdentityMismatch()) }
      candidate.second.onFailure(candidate.first, error, null)
      assertEquals(ControllerSession.ConnectionState.RETRYING, s.connectionState)
      assertEquals("N3", s.currentStatus?.code); assertTrue(s.surfaceSuspended)
      assertTrue(f.relay.cancelled); assertTrue(candidate.first.cancelled)
      assertNull(f.planner.attempt); assertNotNull(get(s, "retryTask"))
      call(s, "open")
      f.frame("welcome", JSONObject().put("role", "player").put("playerId", "p1"))
      f.view(JSONObject().put("kind", "gamepad"))
      assertEquals("L3", s.currentStatus?.code); assertNull(f.planner.address)
    }
  }

  @Test fun candidateIdentityHelpPreservesTheLiveRelayEpochAndUnacknowledgedButtons() {
    Fixture().use { f ->
      f.drain.negotiated = true
      f.drain.sent(Wire.encodeInput(Controls(), 1), true)
      val epoch = f.drain.epoch
      val candidate = f.probe()
      candidate.second.onFailure(candidate.first,
        SSLHandshakeException("test").apply { initCause(PinnedConnection.IdentityMismatch()) }, null)
      assertEquals(ControllerSession.ConnectionState.READY, f.session.connectionState)
      assertEquals("L3", f.session.currentStatus?.code)
      assertEquals(epoch, f.drain.epoch); assertEquals(listOf(1L), f.drain.inputs.map { it.revision })
      assertTrue(f.drain.negotiated); assertFalse(f.relay.cancelled)
      assertTrue(candidate.first.cancelled); assertNull(f.planner.address)
    }
  }
}
