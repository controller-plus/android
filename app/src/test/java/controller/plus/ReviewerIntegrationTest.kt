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
class ReviewerIntegrationTest {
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
      PinFixtures.leafPin, "http://127.0.0.1:49101", 0, "http://localhost:49101", "r".repeat(22))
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

  @Test fun approvalErrorSuspendsPrivateScreenBeforeNotifyingItsRenderer() {
    Fixture().use { f ->
      set(f.session, "pairing", Pairing.remembered(f.computer, "s".repeat(43)))
      assertTrue(f.session.pinnedDesktop)
      val renderedSuspension = mutableListOf<Boolean>()
      f.session.controls.buttons[0] = 1.0
      f.session.sendInput(force = true)
      f.session.onDiagnostic = { status ->
        if (status?.code == "J1") {
          renderedSuspension.add(f.session.surfaceSuspended)
          assertTrue("Held controls must be neutral before rendering J1", f.session.controls.buttons.all { it == 0.0 })
          assertEquals(0, f.relay.lastInput()[4].toInt())
        }
      }
      f.frame("error", JSONObject().put("code", "waiting_approval").put("pairingCode", "MATCH 5829"))
      assertEquals("J1", f.session.currentStatus?.code)
      assertTrue(f.session.surfaceSuspended)
      assertEquals("The J1 callback must already cover and disable the private screen", listOf(true), renderedSuspension)
    }
  }

  @Test fun approvalFrameSuspendsPrivateScreenBeforeNotifyingItsRenderer() {
    Fixture().use { f ->
      set(f.session, "pairing", Pairing.remembered(f.computer, "s".repeat(43)))
      val renderedSuspension = mutableListOf<Boolean>()
      f.session.onDiagnostic = { status -> if (status?.code == "J1") renderedSuspension.add(f.session.surfaceSuspended) }
      f.frame("approval", JSONObject().put("code", "MATCH 5829"))
      assertEquals(listOf(true), renderedSuspension)
      assertFalse(f.session.journal.text().contains("5829"))
    }
  }

  @Test fun pendingViewSuspendsPrivateScreenBeforeNotifyingItsRenderer() {
    Fixture().use { f ->
      set(f.session, "pairing", Pairing.remembered(f.computer, "s".repeat(43)))
      val renderedSuspension = mutableListOf<Boolean>()
      f.session.onDiagnostic = { status -> if (status?.code == "J1") renderedSuspension.add(f.session.surfaceSuspended) }
      f.view(JSONObject().put("kind", "waiting").put("pending", true))
      assertEquals(listOf(true), renderedSuspension)
    }
  }
  @Test fun removedCloseOnThePinnedCandidateRetainsItsCanonicalMeaning() {
    Fixture().use { f ->
      val c = f.probe()
      c.second.onClosed(c.first, 4003, "Removed")
      assertEquals(ControllerSession.ConnectionState.STOPPED, f.session.connectionState)
      assertEquals("Removal must show J2, rather than expired-code S3", "J2", f.session.currentStatus?.code)
    }
  }

  private fun candidateCloseIsTerminal(code:Int,status:String) {
    Fixture().use { f ->
      val c=f.probe();c.second.onClosed(c.first,code,"")
      assertEquals("candidate close $code",ControllerSession.ConnectionState.STOPPED,f.session.connectionState)
      assertEquals(status,f.session.currentStatus?.code);assertTrue(f.relay.cancelled)
    }
  }
  @Test fun roomClosedOnTheCandidateIsTerminal() = candidateCloseIsTerminal(4004,"J4")
  @Test fun seatMovedOnTheCandidateIsTerminal() = candidateCloseIsTerminal(4005,"J6")

  private fun desktopState(approved: Boolean): JSONObject = JSONObject(javaClass.getResource("/desktop-protocol.json")!!.readText())
    .getJSONObject("state").also { it.getJSONObject("room").getJSONArray("players").getJSONObject(0).put("approved",approved) }

  @Test fun explicitDesktopApprovalKeepsTheCodeThroughAPlaceholderAndMissingFields() {
    Fixture().use { f ->
      set(f.session,"pairing",Pairing.remembered(f.computer,"s".repeat(43)))
      f.frame("state",desktopState(true))
      f.frame("approval",JSONObject().put("pairingCode","TEST 1234"))
      val placeholder=JSONObject(javaClass.getResource("/desktop-protocol.json")!!.readText()).getJSONObject("view")
      // State is authoritative even if a translated desktop omits the old English hint.
      placeholder.remove("hint")
      f.view(placeholder)
      assertEquals("J1",f.session.currentStatus?.code)
      assertTrue(f.session.currentStatus!!.text.contains("TEST 1234"))
      f.frame("state",desktopState(false))
      f.view(placeholder)
      f.frame("state",JSONObject().put("room",JSONObject().put("players",org.json.JSONArray().put(JSONObject().put("id","p1")))))
      f.view(JSONObject().put("peerInputAck",JSONObject().put("epoch",f.drain.epoch).put("revision",0)))
      assertEquals("J1",f.session.currentStatus?.code)
      assertTrue(f.session.currentStatus!!.text.contains("TEST 1234"));assertTrue(f.session.surfaceSuspended)
      assertFalse(f.session.journal.text().contains("TEST 1234"))
      val report=ProblemReport.body(ProblemContext("Controller+","Android","Phone","wifi","Game","1","Local","1","Gamepad"),f.session.currentStatus,f.session.journal)
      assertFalse(report.contains("TEST 1234"))
      f.frame("state",desktopState(true))
      assertTrue("Admission still needs a fresh playable view",f.session.surfaceSuspended)
      f.view(placeholder)
      assertFalse(f.session.surfaceSuspended);assertEquals("",get(f.session,"pairingCode"))
      assertNotEquals("J1",f.session.currentStatus?.code)
    }
  }

  @Test fun authenticatedDirectOwnerRecoversWithTheRealDesktopPacketShape() {
    Fixture().use { f ->
      val candidate=f.probe()
      f.host(false)
      f.frame("pong",JSONObject().put("at",1))
      f.frame("state",desktopState(true))
      assertEquals("G2",f.session.currentStatus?.code);assertFalse(f.session.hostAvailable!!)
      assertTrue(f.session.surfaceSuspended)
      f.promote(candidate)
      assertEquals(true,f.session.hostAvailable)
      assertEquals("G2",f.session.currentStatus?.code);assertTrue(f.session.surfaceSuspended)
      candidate.second.onMessage(candidate.first,desktopState(true).toString())
      assertTrue(f.session.surfaceSuspended)
      val view=JSONObject(javaClass.getResource("/desktop-protocol.json")!!.readText()).getJSONObject("view").apply { remove("hint") }
      candidate.second.onMessage(candidate.first,JSONObject().put("v",1).put("type","view").put("view",view).toString())
      candidate.second.onMessage(candidate.first,"""{"v":1,"type":"handoff"}""")
      assertFalse(f.session.surfaceSuspended);assertFalse(f.session.canDisconnect)
      assertNotEquals("G2",f.session.currentStatus?.code);assertTrue(f.relay.cancelled)
      assertEquals(ControllerSession.ConnectionState.READY,f.session.connectionState)
    }
  }

  @Test fun offlineAndGameLossRequireANewPlayableViewEvenWhenTheSocketStaysOpen() {
    for (offline in listOf(true,false)) Fixture().use { f ->
      f.session.controls.buttons[0]=1.0;f.session.sendInput(force=true)
      if(offline)f.session.networkChanged("unknown") else f.host(false)
      assertTrue(f.session.surfaceSuspended);assertTrue(f.session.controls.buttons.all {it==0.0})
      if(offline)f.session.networkChanged("wifi") else f.host(true)
      f.frame("pong",JSONObject().put("at",1))
      f.frame("state",JSONObject().put("room",JSONObject()))
      f.view(JSONObject().put("peerInputAck",JSONObject().put("epoch",f.drain.epoch).put("revision",0)))
      assertTrue(f.session.surfaceSuspended)
      val frames=f.relay.frames.size
      f.session.event("choose",JSONObject().put("target","p3"))
      assertEquals(frames,f.relay.frames.size)
      f.view(JSONObject().put("kind","waiting"));assertTrue(f.session.surfaceSuspended)
      f.view(JSONObject().put("kind","new-controller").put("legacy",JSONObject().put("kind","waiting")))
      assertTrue(f.session.surfaceSuspended)
      f.view(JSONObject().put("kind","new-controller").put("legacy",JSONObject().put("kind","secret-role")))
      assertFalse("A supported fallback is a fresh playable view",f.session.surfaceSuspended)
      f.session.event("choose",JSONObject().put("target","p3"));assertTrue(f.relay.frames.size>frames)
    }
  }
}
