package controller.plus

import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import controller.plus.ControllerSession.ConnectionState.*
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

class ConnectionLifecycleTest {
  private fun get(s: Any, name: String): Any? = s.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(s)
  private fun set(s: Any, name: String, value: Any?) = s.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(s, value)
  private fun call(s: Any, name: String, vararg args: Any?): Any? = s.javaClass.declaredMethods.first {
    it.name == name && it.parameterCount == args.size
  }.apply { isAccessible = true }.invoke(s, *args)
  private class Clock : PacerTimers {
    var now = 0.0
    val queued = mutableListOf<Pair<Double, Runnable>>()
    override fun post(delayMs: Long, work: Runnable) { queued.add(now + delayMs to work) }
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
  private class Socket : WebSocket {
    var cancelled = false
    val frames = mutableListOf<Any>()
    override fun request() = Request.Builder().url("http://127.0.0.1:49809").build()
    override fun queueSize() = 0L
    override fun send(text: String): Boolean { if (cancelled) return false; frames.add(text); return true }
    override fun send(bytes: ByteString): Boolean { if (cancelled) return false; frames.add(bytes); return true }
    override fun close(code: Int, reason: String?) = true.also { cancelled = true }
    override fun cancel() { cancelled = true }
    fun events() = frames.filterIsInstance<String>().map(::JSONObject).filter { it.optString("type") == "event" }
  }
  private class Peer : SessionPeer {
    override val id = "lifecycle-peer"
    override val route = "lan"
    override val isOpen get() = !closed
    var closed = false
    val frames = mutableListOf<ByteArray>()
    override fun receive(data: JSONObject) {}
    override fun sendInput(bytes: ByteArray): Boolean { if (closed) return false; frames.add(bytes); return true }
    override fun sendReliable(bytes: ByteArray) = sendInput(bytes)
    override fun close(notify: Boolean) { closed = true }
  }
  private class Fixture {
    val context = SessionTestContext()
    val seats = object : SeatStore(context) {
      private val values = mutableMapOf<String, String>()
      override fun read(id: String) = values[id]
      override fun write(id: String, value: String?) { if (value == null) values.remove(id) else values[id] = value }
    }
    val computer = RememberedComputer("lifecycle", "Review", "macOS", "127.0.0.1", 49809, "/ws", PinFixtures.leafPin,
      "http://127.0.0.1:49801", 0, "https://controller.plus", "r".repeat(22))
    val session = ControllerSession(context, context.computers().apply { save(computer, "s".repeat(43)) })
    val sockets = mutableListOf<Socket>()
    val candidates = mutableListOf<Pair<Socket, WebSocketListener>>()
    val peer = Peer()
    val clock = Clock()
    lateinit var journal: PeerInputDrain
  }
  private fun fixture(): Fixture {
    val f = Fixture(); val s = f.session
    set(s, "store", f.seats)
    s.socketFactory = { _, _, _ -> Socket().also { f.sockets.add(it) } }
    s.candidateFactory = { _, _, listener -> Socket().also { f.sockets.add(it); f.candidates.add(it to listener) } }
    s.candidateDispatch = { it() }
    set(s, "pairing", Pairing("ws://127.0.0.1:49801/relay/ws", "", "", "http://127.0.0.1:49801",
      computerJoin = ComputerJoin("r".repeat(22), f.computer.id, "s".repeat(43))))
    set(s, "computerId", f.computer.id); set(s, "fellBack", true)
    val pacer = get(s, "pacer") as InputPacer
    set(pacer, "timers", f.clock); set(pacer, "clock", { f.clock.now })
    f.journal = get(s, "peerDrain") as PeerInputDrain
    return f
  }
  private fun welcome(s: ControllerSession) {
    call(s, "receive", """{"v":1,"type":"welcome","role":"player","playerId":"p1","wire":1,"resume":"kept-seat"}""")
    call(s, "receive", """{"v":1,"type":"view","view":{"playerId":"p1"}}""")
  }
  private fun ready(f: Fixture) {
    set(f.session, "closed", false); call(f.session, "open"); welcome(f.session)
    set(f.session, "peer", f.peer); set(f.session, "inputOnPeer", true)
    f.journal.negotiated = true; f.journal.acknowledge(0)
    f.session.controls.buttons[0] = 1.0; f.session.sendInput(force = true)
    f.session.controls.buttons[0] = 0.0; f.session.sendInput(force = true)
  }
  private fun probe(f: Fixture): Pair<Socket, WebSocketListener> {
    val plan = get(f.session, "directUpgrade") as DirectUpgrade
    plan.start(DirectAddress("127.0.0.1", 49809), "p1", -1000.0)
    call(f.session, "pollDirectUpgrade")
    return f.candidates.last()
  }
  private fun promote(candidate: Pair<Socket, WebSocketListener>) {
    candidate.second.onMessage(candidate.first,
      """{"v":1,"type":"welcome","role":"player","playerId":"p1","wire":1,"handoff":true,"handoffDrain":"lifecycle-token","peerDrain":true,"resume":"direct-seat"}""")
  }

  @Test fun walkWelcomeProbeFailurePromotionReceiptHandoffRetrySuspendResumeAndStop() {
    val f = fixture(); val s = f.session
    val states = mutableListOf(s.connectionState)
    try {
      set(s, "closed", false); call(s, "open"); states.add(s.connectionState)
      welcome(s); states.add(s.connectionState)
      set(s, "peer", f.peer); set(s, "inputOnPeer", true); f.journal.negotiated = true; f.journal.acknowledge(0)
      s.controls.buttons[0] = 1.0; s.sendInput(force = true)
      s.controls.buttons[0] = 0.0; s.sendInput(force = true)
      val epoch = f.journal.epoch
      val first = probe(f); states.add(s.connectionState)
      call(s, "pollDirectUpgrade"); assertEquals(1, f.candidates.size)
      val plan = get(s, "directUpgrade") as DirectUpgrade
      val failed = plan.attempt!!
      call(s, "failedDirectUpgrade", failed); states.add(s.connectionState)
      assertTrue(first.first.cancelled); assertFalse(f.peer.closed); assertEquals(2, f.journal.inputs.size)
      promote(first); assertEquals(READY, s.connectionState)
      plan.networkChanged(-1000.0)
      val second = probe(f); states.add(s.connectionState)
      promote(second); states.add(s.connectionState)
      assertEquals(DRAINING, s.connectionState)
      assertFalse(f.peer.closed); assertEquals(epoch, f.journal.epoch)
      call(s, "receive", JSONObject().put("v", 1).put("type", "view").put("view", JSONObject().put("peerInputAck",
        JSONObject().put("epoch", epoch).put("revision", 1))).toString())
      assertEquals(listOf(2L), f.journal.inputs.map { it.revision })
      val old = f.sockets.first(); old.frames.clear()
      assertSame(old, get(s, "retiringSocket")); assertFalse(old.cancelled)
      call(s, "retryRetiringFence", Double.POSITIVE_INFINITY, false)
      assertEquals(listOf("peer-buttons", "handoff-end"), old.events().map { it.getString("event") })
      assertEquals(2L, old.events().first().getJSONObject("payload").getJSONArray("buttons").getJSONObject(0).getLong("revision"))
      call(s, "receive", """{"v":1,"type":"handoff"}"""); states.add(s.connectionState)
      assertTrue(old.cancelled); assertTrue(f.peer.closed); assertTrue(f.journal.inputs.isEmpty())
      val afterAck = f.journal.epoch
      call(s, "receive", """{"v":1,"type":"handoff"}"""); assertEquals(afterAck, f.journal.epoch)
      val departedGeneration = get(s, "generation")
      s.controls.buttons[0] = 1.0; s.sendInput(force = true)
      call(s, "lost", departedGeneration); states.add(s.connectionState)
      assertTrue(second.first.cancelled); assertTrue(s.controls.buttons.all { it == 0.0 })
      call(s, "socketClosed", departedGeneration, 4003); assertEquals(RETRYING, s.connectionState)
      s.suspend(); states.add(s.connectionState); assertNull(get(s, "retryTask"))
      f.clock.advance(2000.0); assertTrue(f.clock.queued.isEmpty())
      s.resumeConnection(); states.add(s.connectionState)
      welcome(s); states.add(s.connectionState)
      call(s, "receive", JSONObject().put("v", 1).put("type", "view").put("view", JSONObject().put("peerInputAck",
        JSONObject().put("epoch", epoch).put("revision", 2))).toString())
      assertFalse(f.journal.activated); assertEquals(0L, f.journal.revision)
      s.close(); states.add(s.connectionState)
      assertTrue(f.sockets.all { it.cancelled }); assertTrue(f.clock.queued.isEmpty())
      assertEquals(listOf(STOPPED, CONNECTING, READY, PROBING, READY, PROBING, DRAINING, READY, RETRYING, SUSPENDED, CONNECTING, READY, STOPPED), states)
    } finally { s.close() }
  }

  /** A phone that was away from its game for more than five minutes: its seat is gone, the code it came with is good. */
  @Test fun aSeatThatIsGoneIsLeftForANewOneWithTheSameCode() {
    val secret = "s".repeat(43); val token = "t".repeat(24)
    val codes = mapOf<String, (Fixture) -> Pairing>(
      "a game's room" to { _ -> Pairing("wss://controller.plus/relay/ws", "ROOM12", token, "https://controller.plus") },
      "a computer's code" to { _ -> Pairing("wss://127.0.0.1:49809/ws", "ROOM12", token, "https://127.0.0.1:49809", PinFixtures.leafPin) },
      "a remembered computer" to { f -> Pairing.remembered(f.computer, secret) })
    for ((what, code) in codes) for (cameBack in listOf(false, true)) for (letIn in listOf(true, false)) {
      val f = fixture(); val s = f.session
      try {
        val pairing = code(f)
        val seat = pairing.endpoint + "/" + pairing.room + "#" + (pairing.fingerprint ?: "system-trust")
        set(s, "pairing", pairing); set(s, "fellBack", false); set(s, "network", "wifi")
        set(s, "computerId", pairing.credential?.first)
        // Its ticket: read from the store by a scan, still in hand after a break.
        f.seats.write(seat, "kept-seat"); set(s, "resume", "kept-seat"); set(s, "welcomed", cameBack)
        val shown = mutableSetOf<String?>(); s.onDiagnostic = { shown.add(it?.code) }
        fun hello(): JSONObject {
          call(s, "sendHello", f.sockets.last(), get(s, "pairing"))
          return JSONObject(f.sockets.last().frames.filterIsInstance<String>().last())
        }
        fun refuse() = call(s, "receive", JSONObject().put("v", 1).put("type", "error").put("code", "invalid_resume").toString())
        set(s, "closed", false); call(s, "open")
        val first = hello()
        assertEquals(what, "kept-seat", first.getString("resume"))
        val before = shown.toSet()
        refuse()
        // It asks once more with the same code and no ticket, and the display says nothing of it.
        assertEquals(what, CONNECTING, s.connectionState)
        assertEquals(what, 2, f.sockets.size); assertTrue(f.sockets.first().cancelled)
        assertNull(what, f.seats.read(seat))
        assertEquals(what, before, shown); assertFalse("S3" in shown)
        assertEquals(1, s.journal.snapshot().count { it.text == "The saved seat expired. Joining again with the same code." })
        val second = hello()
        assertFalse(what, second.has("resume"))
        for (part in listOf("room", "token", "pairing")) assertEquals(what, first.opt(part)?.toString(), second.opt(part)?.toString())
        if (letIn) {
          welcome(s)
          assertEquals(what, READY, s.connectionState); assertEquals(what, "kept-seat", f.seats.read(seat))
          assertFalse("S3" in shown)
        } else {
          refuse()
          assertEquals(what, STOPPED, s.connectionState); assertEquals(what, "S3", s.currentStatus?.code)
          assertEquals(what, 2, f.sockets.size); assertNull(get(s, "retryTask"))
        }
      } finally { s.close() }
    }
  }

  @Test fun everyTerminalEventDisposesReadyProbingAndDrainingConnections() {
    // invalid_resume is one of them for a phone that asked for no seat. With a kept seat it joins again:
    // aSeatThatIsGoneIsLeftForANewOneWithTheSameCode.
    val errors = listOf("invalid_resume", "unauthorized", "room_expired", "kicked", "room_full", "pairing_revoked",
      "secure_phone_required", "computer_offline", "invalid_hello", "app_update_required")
    for (state in listOf(READY, PROBING, DRAINING)) for (event in listOf("4001", "4003", "1009", "TLS", "identity") + errors) {
      if (event == "identity" && state == DRAINING) continue // Direct sockets do not use relay identity challenges.
      val f = fixture(); val s = f.session
      try {
        ready(f)
        if (state != READY) { val candidate = probe(f); if (state == DRAINING) promote(candidate) }
        assertEquals(state, s.connectionState)
        s.controls.buttons[0] = 1.0; s.sendInput(force = true)
        val pairing = get(s, "pairing") as Pairing
        val cacheKey = pairing.endpoint + "/" + pairing.room + "#" + (pairing.fingerprint ?: "system-trust")
        val cached = f.seats.read(cacheKey)
        assertNotNull(cached)
        val departed = get(s, "generation")
        assertEquals(false, get(s, "askedForSeat"))
        when (event) {
          "4001", "4003", "1009" -> {
            // Terminal owner removal cancels an attempted takeover before its close.
            (get(s, "directUpgrade") as DirectUpgrade).stop()
            call(s, "socketClosed", departed, event.toInt())
          }
          "TLS" -> {
            call(s, "socketFailed", departed, refused())
            (get(s, "directUpgrade") as DirectUpgrade).attempt?.let { call(s, "failedDirectUpgrade", it) }
          }
          "identity" -> call(s, "receive", JSONObject().put("v", 1).put("type", "challenge").put("nonce", "n".repeat(22)).put("proof", "wrong").toString())
          else -> call(s, "receive", JSONObject().put("v", 1).put("type", "error").put("code", event).toString())
        }
        val retriesRememberedComputer = event == "computer_offline"
        // The controller diagnostics branch keeps remembered computers retryable.
        // A pending candidate owns the deferred loss until it resolves.
        if (retriesRememberedComputer) (get(s, "directUpgrade") as DirectUpgrade).attempt?.let {
          call(s, "failedDirectUpgrade", it)
        }
        assertEquals("$state / $event", if (retriesRememberedComputer) RETRYING else STOPPED, s.connectionState)
        assertTrue(f.peer.closed); assertTrue(f.sockets.all { it.cancelled })
        assertTrue(f.journal.inputs.isEmpty()); assertNull(f.journal.last)
        assertTrue(s.controls.buttons.all { it == 0.0 }); assertFalse(get(s, "wire") as Boolean)
        assertNull(get(s, "retiringFence"))
        if (retriesRememberedComputer) {
          assertNotNull(get(s, "retryTask")); assertEquals("N5", s.currentStatus?.code)
        } else assertNull(get(s, "retryTask"))
        if (event == "TLS" || event == "identity" || retriesRememberedComputer) assertEquals(cached, f.seats.read(cacheKey))
        else assertNull(f.seats.read(cacheKey))
        val frames = f.peer.frames.size + f.sockets.sumOf { it.frames.size }
        f.clock.advance(2000.0)
        call(s, "sendBytes", byteArrayOf(1, 1, 0, 0, 1, 0), false, true)
        s.sendInput(force = true)
        assertEquals(frames, f.peer.frames.size + f.sockets.sumOf { it.frames.size })
        assertTrue(f.clock.queued.isEmpty())
      } finally { s.close() }
    }
  }
  private fun refused() = SSLHandshakeException("test").apply { initCause(CertificateException("untrusted")) }

  /** What Android's TLS library reports when a secure connection breaks: a reset or a lost network
   *  while it is up, then a close and a reset during the handshake. None names a certificate. */
  private fun broken() = listOf(
    SSLException("Read error: ssl=0x7b: I/O error during system call, Connection reset by peer"),
    SSLException("Read error: ssl=0x7b: I/O error during system call, Software caused connection abort"),
    SSLHandshakeException("Connection closed by peer"),
    SSLHandshakeException("SSL handshake aborted: ssl=0x7b: I/O error during system call, Connection reset by peer"))

  @Test fun aSecureConnectionThatBreaksReconnectsOnTheSameSeat() {
    for (error in broken()) {
      val f = fixture(); val s = f.session
      try {
        ready(f)
        (get(s, "directUpgrade") as DirectUpgrade).stop()
        val pairing = get(s, "pairing") as Pairing
        val cacheKey = pairing.endpoint + "/" + pairing.room + "#system-trust"
        val seat = f.seats.read(cacheKey)
        assertNotNull(seat)
        call(s, "socketFailed", get(s, "generation"), error)
        assertEquals(error.message, RETRYING, s.connectionState)
        assertNotNull(get(s, "retryTask"))
        assertFalse("${error.message}: ${s.currentStatus?.code}", s.currentStatus?.code in setOf("L3", "L5"))
        assertEquals(seat, f.seats.read(cacheKey))
      } finally { s.close() }
    }
  }

  @Test fun aBrokenLinkToTheComputerIsNotCalledAWrongCertificate() {
    for (error in broken()) {
      // Straight to the computer, with no relay to turn to: try again.
      val f = fixture(); val s = f.session
      try {
        set(s, "pairing", Pairing.remembered(f.computer.copy(relayOrigin = null, relayId = null), "s".repeat(43)))
        s.computers.save(f.computer.copy(relayOrigin = null, relayId = null), null)
        set(s, "fellBack", false); set(s, "closed", false)
        call(s, "open"); welcome(s)
        assertEquals(READY, s.connectionState)
        call(s, "socketFailed", get(s, "generation"), error)
        assertEquals(error.message, RETRYING, s.connectionState)
        assertFalse(get(s, "identityChanged") as Boolean)
        assertFalse("${error.message}: ${s.currentStatus?.code}", s.currentStatus?.code in setOf("L3", "L5"))
      } finally { s.close() }
      // A direct try that breaks leaves the relay game alone and is tried again later.
      val g = fixture(); val t = g.session
      try {
        ready(g)
        val candidate = probe(g)
        candidate.second.onFailure(candidate.first, error, null)
        val plan = get(t, "directUpgrade") as DirectUpgrade
        assertEquals(READY, t.connectionState)
        assertNull(plan.attempt); assertNotNull(error.message, plan.address)
        assertFalse(t.currentStatus?.code in setOf("L3", "L5"))
      } finally { t.close() }
    }
  }

  /** The phone's key store is missing in these tests, as it can fail on a phone. */
  @Test fun aFailingKeyStoreKeepsNothingAndDoesNotStopTheGame() {
    val context = SessionTestContext()
    val seats = SeatStore(context)
    context.getSharedPreferences("seats", 0).edit().putString("seat", "old:value").apply()
    seats.write("seat", "a new seat")
    assertNull(context.getSharedPreferences("seats", 0).getString("seat", null))
    assertNull(seats.read("seat"))
    seats.write("seat", null)
  }

  private class Trial(override val id: String) : NegotiatingPeer {
    override var state = PeerLink.State.CONNECTING
    override var onSignal: (JSONObject)->Unit = {}
    override var onControl: (JSONObject)->Unit = {}
    override var onInput: (ByteArray)->Unit = {}
    override var onState: (PeerLink.State)->Unit = {}
    override val isOpen get() = state == PeerLink.State.OPEN
    override val route get() = if (isOpen) "lan" else null
    override fun start() {}
    override fun receive(data: JSONObject) {}
    override fun sendInput(bytes: ByteArray) = isOpen
    override fun sendReliable(bytes: ByteArray) = isOpen
    fun signal(value: PeerLink.State) { state = value; onState(value) }
    override fun close(notify: Boolean) { signal(PeerLink.State.CLOSED) }
  }

  @Test fun gameRecoversOnTheSameSeatEvenWhenItsRelayIsHealthy() {
    val f = fixture()
    val s = f.session
    val socket = Socket()
    val peers = mutableListOf<Trial>()
    s.peerFactory = { check(it.length() == 0); Trial("test" + peers.size).also(peers::add) }
    set(s, "pairing", Pairing("ws://127.0.0.1:49801/relay/ws","sample-room","mock","http://127.0.0.1:49801"))
    set(s, "computerId", null); set(s,"fellBack",false)
    set(s,"closed",false); set(s,"socket",socket)
    f.clock.now = 10000.0
    s.clock = { f.clock.now }
    fun incoming(data: String) {
      set(s,"lastHeard",f.clock.now)
      call(s,"receive",JSONObject(data).put("v",1).toString())
    }
    fun tick(elapsed: Double) {
      f.clock.advance(elapsed)
      incoming("""{"type":"ping","at":1}""")
      call(s,"tick")
    }
    incoming("""{"type":"welcome","role":"player","playerId":"p1","wire":1,"status":1,"connection":{"route":"relay"},"peer":{"ice":[]}}""")
    incoming("""{"type":"view","view":{"kind":"gamepad","playerId":"p1"}}""")
    s.networkChanged("wifi")
    tick(7000.0)
    peers.single().signal(PeerLink.State.FAILED)
    incoming("""{"type":"ice","relay":"none","iceServers":[]}""")
    tick(1999.0); check(peers.size == 1)
    s.controls.buttons[0] = 1.0; s.sendInput(force = true)
    tick(1.0); check(peers.size == 2)
    s.controls.buttons[0] = 0.0; s.sendInput(force = true)
    check(socket.frames.filterIsInstance<ByteString>().size >= 2)
    s.retryDirect(); tick(100.0); check(peers.size == 2)
    peers.last().signal(PeerLink.State.FAILED)
    tick(2300.0); check(peers.size == 2)
    s.networkChanged("cellular"); s.networkChanged("wifi"); tick(1.0)
    check(peers.size == 3)
    peers.last().signal(PeerLink.State.OPEN)
    peers.first().signal(PeerLink.State.CLOSED)
    incoming("""{"type":"ice","iceServers":[{"urls":["turn:unused.example"]}]}""")
    incoming("""{"type":"peer","retry":true}""")
    check(!s.canRetryDirect && get(s,"inputOnPeer")==true && peers.size == 3)
    peers.last().signal(PeerLink.State.INTERRUPTED)
    tick(3001.0); tick(2001.0)
    check(peers.size == 4 && s.canRetryDirect)
    peers.last().signal(PeerLink.State.FAILED)
    tick(2000.0); s.retryDirect(); tick(1.0)
    check(peers.size == 5 && s.playerId=="p1" && !socket.cancelled)
    check(socket.frames.filterIsInstance<String>().map(::JSONObject).count { it.optString("type")=="ice" } == 1)
    incoming("""{"type":"peer","available":false}""")
    tick(60000.0); check(!s.canRetryDirect && peers.size == 5)
    incoming("""{"type":"peer","ice":[]}""")
    check(peers.size == 6)
    s.suspend(); f.clock.advance(60000.0); call(s,"tick")
    check(!s.canRetryDirect && peers.size == 6)
  }
}
