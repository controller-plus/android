package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InputStreamTest {
  @Test fun partialReleaseAndFastReversalDoNotWait() {
    val clock = Clock()
    val pacer = InputPacer(clock) { clock.now }
    pacer.pacing = InputPacer.Pacing.TURN
    val state = Controls()
    state.axes[0]=.6; state.axes[2]=.2
    state.buttons[0]=1.0; state.buttons[7]=.25
    assertTrue(pacer.update(state))
    state.axes[0]=-.6; assertTrue(pacer.update(state))
    state.axes[0]=0.0; assertTrue(pacer.update(state))
    state.buttons[7]=0.0; assertTrue(pacer.update(state))
    assertEquals(1.0,pacer.snapshot.buttons[0],0.0)
    assertEquals(.2,pacer.snapshot.axes[2],0.0)
    pacer.stop()
  }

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
    val computer = RememberedComputer("input-stream-test", "Test", "macOS", "127.0.0.1", 49809, "/ws", PinFixtures.leafPin,
      "http://127.0.0.1:49801", 0, "https://controller.plus", "r".repeat(22))
    computers.save(computer, "s".repeat(43))
    val session = ControllerSession(context, computers); val peer = Peer(); val socket = ReviewCandidateSocket()
    session.socketFactory = { _, _, _ -> ReviewCandidateSocket() }
    // Reconnects exercise the real lifecycle with in-memory transports.
    set(session, "pairing", Pairing("ws://127.0.0.1:49809/relay/ws", "", "", "http://127.0.0.1:49809",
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

  @Test fun analogSweepToDesktopPeerAndBluetooth() {
    val f = fixture()
    try {
      for (radius in listOf(84f, 122f, 126f)) {
        assertArrayEquals(floatArrayOf(0f,0f), touchStickVector(.02f * radius, 0f, radius), 0f)
        assertArrayEquals(floatArrayOf(-.6f,.8f), touchStickVector(-3 * radius, 4 * radius, radius), .0001f)
        var previous = 0
        var bluetooth = 128
        for (percent in 5..95 step 5) {
          val v = touchStickVector(radius * percent / 100, 0f, radius)
          val state = f.session.controls
          state.axes[0] = v[0].toDouble()
          if (percent == 50) assertEquals(.45, state.axes[0], .001)
          f.session.sendInput(force = true)
          val raw = f.peer.inputs.last()[6].toInt()
          assertTrue(raw > previous && raw < 127)
          val report = BluetoothGamepadReport.encode(state.axes,state.buttons)[0].toInt() and 255
          assertTrue(report > bluetooth && report < 255)
          bluetooth = report
          previous = raw
        }
        f.session.neutral()
        assertEquals(0, f.peer.inputs.last()[3].toInt() and 1)
      }
    } finally { f.session.close() }
  }

  @Test fun liveHoldRefreshesButReleaseBecomesSilentWithoutNewButtonRevisions() {
    val f = fixture(); val session = f.session
    try {
      session.controls.axes[0] = 1.0; session.controls.buttons[0] = 1.0; session.sendInput(force = true)
      val revision = f.journal.revision; val epoch = f.journal.epoch; val count = f.peer.inputs.size
      f.clock.advance(1600.0)
      assertTrue(f.peer.inputs.size > count)
      assertTrue(f.peer.inputs.all { it[4].toInt() and 1 == 1 })
      assertEquals(revision, f.journal.revision); assertEquals(epoch, f.journal.epoch)
      session.neutral()
      assertEquals(revision + 1, f.journal.revision)
      assertTrue(f.journal.inputs.last().buttons.all { it == 0.0 })
      assertEquals(0, f.peer.inputs.last()[4].toInt())
      f.clock.advance(550.0)
      val releasedCount = f.peer.inputs.size
      f.clock.advance(5000.0)
      assertEquals(releasedCount, f.peer.inputs.size)
    } finally { session.close() }
  }

  @Test fun suspensionClearsHeldInputAndStopsRefreshingTheOldPeer() {
    val f = fixture(); val session = f.session
    try {
      session.controls.axes[0] = 1.0; session.controls.buttons[0] = 1.0; session.sendInput(force = true)
      val epoch = f.journal.epoch
      session.suspend()
      assertTrue(f.peer.closed); assertFalse(get(session, "ready") as Boolean)
      assertTrue(session.controls.axes.all { it == 0.0 }); assertTrue(session.controls.buttons.all { it == 0.0 })
      assertNotEquals(epoch, f.journal.epoch)
      assertTrue(f.journal.inputs.isEmpty()); assertNull(f.journal.last)
      val peerCount = f.peer.inputs.size + f.peer.controls.size; val socketCount = f.socket.frames.size
      f.clock.advance(5000.0)
      assertEquals(peerCount, f.peer.inputs.size + f.peer.controls.size)
      assertEquals(socketCount, f.socket.frames.size)
    } finally { session.close() }
  }

  @Test fun newConnectionResetsEpochAndAllowsLegacyTapBeforeNegotiation() {
    val f = fixture(); val session = f.session
    try {
      session.controls.buttons[0] = 1.0; session.sendInput(force = true)
      val epoch = f.journal.epoch; val revision = f.journal.revision
      call(session, "open")
      assertTrue(f.peer.closed); assertFalse(get(session, "inputOnPeer") as Boolean)
      assertNotEquals(epoch, f.journal.epoch); assertEquals(0L, f.journal.revision)
      assertFalse(f.journal.negotiated); assertFalse(f.journal.activated)
      assertTrue(f.journal.inputs.isEmpty()); assertNull(f.journal.last)
      assertTrue(session.controls.buttons.all { it == 0.0 })
      assertEquals("input-stream-test", session.computerId)
      val receipt = JSONObject().put("epoch", epoch).put("revision", revision)
      call(session, "receive", JSONObject().put("v", 1).put("type", "view").put("view",
        JSONObject().put("peerInputAck", receipt)).toString())
      assertFalse(f.journal.activated)
      val socket = ReviewCandidateSocket()
      set(session, "socket", socket); set(session, "ready", true); set(session, "wire", true)
      session.controls.buttons[0] = 1.0; session.sendInput(force = true)
      session.controls.buttons[0] = 0.0; session.sendInput(force = true)
      val packets = socket.frames.filterIsInstance<okio.ByteString>().map { it.toByteArray() }
      assertTrue(packets.any { it[4].toInt() and 1 == 1 }); assertEquals(0, packets.last()[4].toInt())
      assertTrue(f.journal.inputs.isEmpty())
    } finally { session.close() }
  }
}
