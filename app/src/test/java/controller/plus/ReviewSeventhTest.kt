package controller.plus

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class ReviewSeventhTest {
  private fun get(value: Any, key: String): Any? = value.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(value)
  private fun set(value: Any, key: String, next: Any?) = value.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(value, next)
  private fun call(value: Any, key: String, vararg args: Any?): Any? = value.javaClass.declaredMethods
    .first { it.name == key && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(value, *args)
  private class Clock : PacerTimers {
    var now = 0.0
    private val queued = mutableListOf<Pair<Double, Runnable>>()
    override fun post(delayMs: Long, work: Runnable) { queued.add((now + delayMs) to work) }
    override fun cancel(work: Runnable) { queued.removeAll { it.second === work } }
    fun advance(ms: Double) {
      val end = now + ms
      while (true) {
        val next = queued.minByOrNull { it.first } ?: break
        if (next.first > end) break
        queued.remove(next); now = next.first; next.second.run()
      }
      now = end
    }
  }
  private class Peer : SessionPeer {
    override val id = "input-stream-peer"
    override val route = "lan"
    override val isOpen get() = !closed
    var closed = false
    val inputs = mutableListOf<ByteArray>(); val controls = mutableListOf<ByteArray>()
    override fun receive(data: JSONObject) {}
    override fun sendInput(bytes: ByteArray): Boolean { if (closed) return false; inputs.add(bytes); return true }
    override fun sendReliable(bytes: ByteArray): Boolean { if (closed) return false; controls.add(bytes); return true }
    override fun close(notify: Boolean) { closed = true }
  }
  private data class Fixture(val session: ControllerSession, val peer: Peer, val socket: ReviewCandidateSocket,
    val journal: PeerInputDrain, val clock: Clock)
  private fun fixture(): Fixture {
    val context = SessionTestContext(); val computers = context.computers()
    val computer = RememberedComputer("input-stream-test", "Test", "macOS", "127.0.0.1", 49801, "/ws", PinFixtures.leafPin,
      "http://127.0.0.1:49800", 0, "https://controller.plus", "r".repeat(22))
    computers.save(computer, "s".repeat(43))
    val session = ControllerSession(context, computers); val peer = Peer(); val socket = ReviewCandidateSocket()
    // All real reconnect attempts, if any, remain on loopback.
    set(session, "pairing", Pairing("ws://127.0.0.1:49801/relay/ws", "", "", "http://127.0.0.1:49801",
      computerJoin = ComputerJoin("r".repeat(22), computer.id, "s".repeat(43))))
    set(session, "computerId", computer.id); set(session, "fellBack", true)
    set(session, "closed", false); set(session, "ready", true); set(session, "wire", true)
    set(session, "peer", peer); set(session, "inputOnPeer", true); set(session, "socket", socket)
    val journal = get(session, "peerDrain") as PeerInputDrain
    journal.negotiated = true; journal.acknowledge(0)
    val pacer = get(session, "pacer") as InputPacer; val clock = Clock()
    set(pacer, "timers", clock); set(pacer, "clock", { clock.now })
    return Fixture(session, peer, socket, journal, clock)
  }


  @Test fun terminalCloseStopsTheLivePeerAndInputRefreshes() {
    val f=fixture(); val s=f.session
    try {
      s.controls.buttons[0]=1.0; s.sendInput(force=true)
      call(s,"socketClosed",get(s,"generation"),4003)
      val before=f.peer.inputs.size+f.peer.controls.size
      f.clock.advance(2000.0)
      println("ANDROID_TERMINAL_PEER closed=${get(s,"closed")} ready=${get(s,"ready")} peerClosed=${f.peer.closed} extraFrames=${f.peer.inputs.size+f.peer.controls.size-before} held=${s.controls.buttons[0]}")
      assertTrue("A terminal close must close the active peer",f.peer.closed)
      assertEquals("No input may refresh after the session is terminal",before,f.peer.inputs.size+f.peer.controls.size)
      assertTrue(s.controls.buttons.all { it==0.0 })
    } finally {s.close()}
  }

  @Test fun jsonOnlyRetainedSocketReceivesNoUnnegotiatedBinaryFlush() {
    val f=fixture();val s=f.session
    val computer=s.computers.all().first()
    try {
      set(s,"wire",false); set(s,"seq",70000)
      s.controls.axes[0]=0.75
      s.controls.buttons[0]=1.0;s.sendInput(force=true)
      s.controls.buttons[0]=0.0;s.sendInput(force=true)
      f.peer.closed=true; call(s,"usePeer",false)
      f.socket.frames.clear()
      call(s,"promoteDirect",ReviewCandidateSocket(),Pairing.remembered(computer,"s".repeat(43)),computer,
        JSONObject().put("playerId","p1").put("wire",1).put("handoff",true).put("handoffDrain","json-token").put("peerDrain",true))
      val binary=f.socket.frames.filterIsInstance<okio.ByteString>()
      val events=f.socket.frames.filterIsInstance<String>().map(::JSONObject)
      println("ANDROID_JSON_ONLY_FLUSH binary=${binary.size} events=${events.map { it.optString("event") }}")
      assertEquals("A JSON-only socket cannot accept a raw binary drain flush",0,binary.size)
      assertEquals(listOf("input", "event", "event"), events.map { it.getString("type") })
      val flush=events.first(); val boundary=events.last().getJSONObject("payload")
      assertEquals(95.0/127,flush.getJSONArray("axes").getDouble(0),0.0)
      assertTrue(flush.getJSONArray("buttons").getDouble(0)==0.0)
      assertTrue(flush.getInt("seq")>65535)
      assertEquals(flush.getInt("seq"),boundary.getInt("seq"))
      assertTrue(boundary.getBoolean("transfer"))
      assertEquals(listOf("peer-buttons","handoff-end"),events.drop(1).map { it.getString("event") })
    } finally {s.close()}
  }

}
