package controller.plus

import controller.plus.ControllerSession.ConnectionState.RETRYING
import controller.plus.ControllerSession.ConnectionState.STOPPED
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The session's side of the relay directory: relays named by a QR code or a remembered computer are
 * learned from the directory (rule 2), relay-moved is followed once and only to a trusted relay
 * (rule 4), and Pro proofs go only to trusted relays.
 */
class RelayMoveTest {
  private fun get(o: Any, key: String): Any? = o.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(o)
  private fun set(o: Any, key: String, value: Any?) { o.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(o, value) }
  private fun call(o: Any, name: String, vararg args: Any?): Any? = o.javaClass.declaredMethods.first {
    it.name == name && it.parameterCount == args.size
  }.apply { isAccessible = true }.invoke(o, *args)

  private class Stub : RelayDirectory.Fetcher {
    val pending = mutableListOf<(String?) -> Unit>()
    var calls = 0
    override fun fetch(done: (String?) -> Unit) { calls++; pending.add(done) }
    fun answer(body: String?) = pending.removeAt(0)(body)
  }
  private class Socket(val url: okhttp3.HttpUrl) : WebSocket {
    var cancelled = false
    val frames = mutableListOf<String>()
    override fun request() = Request.Builder().url(url).build()
    override fun queueSize() = 0L
    override fun send(text: String): Boolean { if (cancelled) return false; frames.add(text); return true }
    override fun send(bytes: ByteString) = !cancelled
    override fun close(code: Int, reason: String?) = true.also { cancelled = true }
    override fun cancel() { cancelled = true }
    val where get() = (if (url.isHttps) "wss://" else "ws://") + url.host + (if (url.port == (if (url.isHttps) 443 else 80)) "" else ":${url.port}") + url.encodedPath
  }
  private fun listed(vararg origins: String) = JSONObject().put("v", 1).put("relays", JSONArray(origins.mapIndexed { i, o ->
    JSONObject().put("id", "r$i").put("region", "eu").put("name", "Relay $i").put("origin", o) })).put("default", "r0").put("maxAgeSeconds", 21600).toString()

  private val secret = "s".repeat(43)
  private val token = "t".repeat(24)
  private inner class Fixture(relayOrigin: String? = "https://controller.plus", buildList: String = "") {
    val context = SessionTestContext()
    val stub = Stub()
    var mono = 1_000L
    var now = 0.0
    val relays = RelayDirectory(context.getSharedPreferences("relays", 0), stub, { 1_000_000_000_000L }, { mono }, buildList)
    val computer = RememberedComputer("relay-moves", "Studio", "macOS", "127.0.0.1", 49461, "/ws", PinFixtures.leafPin,
      "http://127.0.0.1:49460", 0, relayOrigin, "r".repeat(22))
    val computers = context.computers().apply { save(computer, secret) }
    val session = ControllerSession(context, computers, relays)
    val sockets = mutableListOf<Socket>()
    init {
      val seats = object : SeatStore(context) {
        private val values = mutableMapOf<String, String>()
        override fun read(id: String) = values[id]
        override fun write(id: String, value: String?) { if (value == null) values.remove(id) else values[id] = value }
      }
      set(session, "store", seats)
      session.socketFactory = { _, request: Request, _: WebSocketListener -> Socket(request.url).also { sockets.add(it) } }
      session.relayDispatch = { it() }
      session.clock = { now }
      set(session, "network", "wifi")
    }
    val pairing get() = get(session, "pairing") as Pairing?
    fun moved(origin: Any?) = call(session, "receive", JSONObject().put("v", 1).put("type", "relay-moved").put("origin", origin).toString())
    fun hello() = call(session, "hello", pairing, true) as JSONObject
    /** A relay room the session is joining: a game's link, or the desktop QR's relay room after the local link. */
    fun joinRoom(origin: String, fellBack: Boolean = false) {
      val room = Pairing(RemoteLink.endpoint(origin), "ROOM12", token, origin)
      set(session, "pairing", room); set(session, "closed", false)
      if (fellBack) { set(session, "remoteFallback", room); set(session, "fellBack", true) }
      call(session, "open")
    }
    /** A remembered computer reached through its relay (the computer join). */
    fun joinComputer() {
      set(session, "pairing", Pairing.remote(computers.all().first(), secret, relays::trusted))
      set(session, "computerId", computer.id); set(session, "fellBack", true); set(session, "closed", false)
      call(session, "open")
    }
    fun close() = session.close()
  }

  @Test fun aQrRelayLearnedFromTheDirectoryBecomesTheFallback() {
    val f = Fixture(relayOrigin = null)
    try {
      // join(): the desktop QR's local link first, its relay room kept for the fallback, the relay looked up.
      val local = Pairing("ws://127.0.0.1:49462/ws", "ROOM12", token, "http://127.0.0.1:49462", remote = RemoteLink("RELAY1", "k".repeat(24), "https://na.example"))
      set(f.session, "pairing", local); set(f.session, "closed", false)
      set(f.session, "remoteFallback", Pairing(RemoteLink.endpoint("https://na.example"), "RELAY1", "k".repeat(24), "https://na.example"))
      call(f.session, "open")
      call(f.session, "learnRelay", "https://na.example")
      assertEquals("One fetch at once for the QR's relay", 1, f.stub.calls)
      assertNull("Not trusted before the list names it", call(f.session, "relayFallback"))
      assertEquals(listOf("ws://127.0.0.1:49462/ws"), f.sockets.map { it.where })
      // The local link has been quiet past the 2.5-second fallback when the list arrives.
      f.now = 3_000.0
      f.stub.answer(listed("https://controller.plus", "https://na.example"))
      assertEquals(listOf("ws://127.0.0.1:49462/ws", "wss://na.example/relay/ws"), f.sockets.map { it.where })
      assertTrue(f.sockets[0].cancelled)
      val hello = f.hello()
      assertEquals("RELAY1", hello.getString("room")); assertEquals("k".repeat(24), hello.getString("token"))
      assertEquals(true, get(f.session, "fellBack"))
    } finally { f.close() }
  }

  @Test fun aQrRelayTheDirectoryDoesNotNameIsRefusedAsToday() {
    val f = Fixture(relayOrigin = null)
    val today = Fixture(relayOrigin = null)
    try {
      val local = Pairing("ws://127.0.0.1:49462/ws", "ROOM12", token, "http://127.0.0.1:49462", remote = RemoteLink("RELAY1", "k".repeat(24), "https://evil.example"))
      for (x in listOf(f, today)) { set(x.session, "pairing", local); set(x.session, "closed", false) }
      // Today an untrusted relay leaves no fallback at all.
      set(f.session, "remoteFallback", Pairing(RemoteLink.endpoint("https://evil.example"), "RELAY1", "k".repeat(24), "https://evil.example"))
      for (x in listOf(f, today)) call(x.session, "open")
      call(f.session, "learnRelay", "https://evil.example")
      f.now = 3_000.0; today.now = 3_000.0
      f.stub.answer(listed("https://controller.plus", "https://na.example"))
      assertNull(call(f.session, "relayFallback"))
      for (x in listOf(f, today)) call(x.session, "socketFailed", get(x.session, "generation"), java.io.IOException("refused"))
      assertEquals(RETRYING, f.session.connectionState)
      assertEquals(today.session.connectionState, f.session.connectionState)
      assertEquals(today.session.linkStatus, f.session.linkStatus)
      assertEquals("Never a socket to the untrusted relay", listOf("ws://127.0.0.1:49462/ws"), f.sockets.map { it.where })
    } finally { f.close(); today.close() }
  }

  @Test fun aRememberedComputersRelayIsLearnedWhenConnecting() {
    val f = Fixture(relayOrigin = "https://asia.example")
    try {
      f.session.connect(f.computer, "Player")
      assertEquals(listOf("wss://127.0.0.1:49461/ws"), f.sockets.map { it.where })
      assertEquals("connect() looks the computer's relay up", 1, f.stub.calls)
      assertNull(call(f.session, "relayFallback"))
      f.stub.answer(listed("https://asia.example"))
      val fallback = call(f.session, "relayFallback") as Pairing
      assertEquals("wss://asia.example/relay/ws", fallback.endpoint)
      assertEquals(f.computer.id, fallback.computerJoin?.pairing)
      // The fallback timer, armed by the answer for the rest of the 2.5 seconds, fires.
      call(f.session, "fallBack")
      assertEquals("wss://asia.example/relay/ws", f.sockets.last().where)
      assertEquals("r".repeat(22), f.hello().getJSONObject("computer").getString("id"))
      // A computer whose relay is already trusted fetches nothing.
      val g = Fixture()
      try { g.session.connect(g.computer, "Player"); assertEquals(0, g.stub.calls) } finally { g.close() }
    } finally { f.close() }
  }

  @Test fun relayMovedIsFollowedOnceToATrustedRelayAndRememberedForTheComputer() {
    val f = Fixture()
    try {
      f.joinComputer()
      assertEquals(listOf("wss://controller.plus/relay/ws"), f.sockets.map { it.where })
      f.moved("https://na.example")
      assertTrue("The old relay is left at once", f.sockets[0].cancelled)
      assertEquals("na.example is not trusted yet: one fetch", 1, f.stub.calls)
      assertEquals(1, f.sockets.size)
      f.stub.answer(listed("https://controller.plus", "https://na.example", "https://asia.example"))
      assertEquals("wss://na.example/relay/ws", f.sockets.last().where)
      assertEquals("https://na.example", f.computers.all().first().relayOrigin)
      assertEquals("r".repeat(22), f.computers.all().first().relayId)
      val hello = f.hello().getJSONObject("computer")
      assertEquals("r".repeat(22), hello.getString("id")); assertEquals(f.computer.id, hello.getString("pairing"))
      assertEquals("wss://na.example/relay/ws", (call(f.session, "relayFallback") as Pairing).endpoint)
      // A second move in the same attempt is not followed: no loops. It ends as a relay that does
      // not hold the computer does today (computer_offline): N5, then a retry of its address.
      f.moved("https://asia.example")
      assertEquals(2, f.sockets.size)
      assertEquals(1, f.stub.calls)
      assertEquals("N5", f.session.linkStatus?.code)
      assertEquals(RETRYING, f.session.connectionState)
      // The next attempt may move once again.
      call(f.session, "open")
      assertEquals("wss://na.example/relay/ws", f.sockets.last().where)
      f.moved("https://asia.example")
      assertEquals("wss://asia.example/relay/ws", f.sockets.last().where)
      assertEquals("https://asia.example", f.computers.all().first().relayOrigin)
      assertEquals("Trusted already: no fetch", 1, f.stub.calls)
    } finally { f.close() }
  }

  @Test fun aMoveToAnUntrustedRelayEndsAsAMissingRoomDoesToday() {
    val f = Fixture(relayOrigin = null)
    val today = Fixture(relayOrigin = null)
    try {
      f.joinRoom("https://controller.plus"); today.joinRoom("https://controller.plus")
      f.moved("https://evil.example")
      assertEquals(1, f.stub.calls)
      f.stub.answer(listed("https://controller.plus", "https://na.example"))
      call(today.session, "socketClosed", get(today.session, "generation"), 4003, "Unknown session")
      assertEquals("S3", f.session.linkStatus?.code)
      assertEquals(today.session.linkStatus, f.session.linkStatus)
      assertEquals(STOPPED, f.session.connectionState)
      assertEquals(listOf("wss://controller.plus/relay/ws"), f.sockets.map { it.where })
      assertFalse("A redirect never adds a relay", f.relays.trusted("https://evil.example"))
    } finally { f.close(); today.close() }
  }

  @Test fun aComputerMovedToAnUntrustedRelayRetriesItsAddressAsToday() {
    val f = Fixture()
    val today = Fixture()
    try {
      f.joinComputer(); today.joinComputer()
      f.moved("https://evil.example")
      f.stub.answer(listed("https://controller.plus"))
      call(today.session, "receive", """{"v":1,"type":"error","code":"computer_offline","message":"Your computer is not online."}""")
      assertEquals("N5", f.session.linkStatus?.code)
      assertEquals(today.session.linkStatus?.code, f.session.linkStatus?.code)
      assertEquals(RETRYING, f.session.connectionState); assertEquals(today.session.connectionState, f.session.connectionState)
      assertEquals("The computer keeps its relay", "https://controller.plus", f.computers.all().first().relayOrigin)
      assertEquals(1, f.sockets.size)
    } finally { f.close(); today.close() }
  }

  @Test fun relayMovedIsOnlyAnAnswerToThisPhonesHelloOnARelay() {
    val ready = Fixture()
    try {
      ready.joinRoom("https://controller.plus")
      set(ready.session, "ready", true)
      ready.moved("https://na.example")
      assertFalse(ready.sockets[0].cancelled); assertEquals(1, ready.sockets.size); assertEquals(0, ready.stub.calls)
    } finally { ready.close() }
    val pinned = Fixture()
    try {
      set(pinned.session, "pairing", Pairing.remembered(pinned.computer, secret)); set(pinned.session, "closed", false)
      call(pinned.session, "open")
      pinned.moved("https://controller.plus")
      assertFalse("The computer's own pinned link never moves", pinned.sockets[0].cancelled)
      assertEquals(1, pinned.sockets.size); assertEquals(0, pinned.stub.calls)
    } finally { pinned.close() }
  }

  @Test fun aMoveToItselfOrToSomethingThatIsNotARelayIsRefusedWithoutAFetch() {
    for (origin in listOf<Any?>("https://controller.plus", "https://CONTROLLER.plus:443/", "http://na.example", "https://na.example/relay", "nonsense", 42, null)) {
      val f = Fixture(relayOrigin = null)
      try {
        f.joinRoom("https://controller.plus")
        f.moved(origin)
        assertEquals("$origin", 0, f.stub.calls)
        assertEquals("$origin", "S3", f.session.linkStatus?.code)
        assertEquals("$origin", 1, f.sockets.size)
      } finally { f.close() }
    }
  }

  @Test fun onDemandFetchesStayWithinOneAMinuteAcrossAttempts() {
    val f = Fixture(relayOrigin = null)
    try {
      f.joinRoom("https://controller.plus")
      f.moved("https://na.example")
      f.stub.answer(listed("https://controller.plus"))
      assertEquals("S3", f.session.linkStatus?.code)
      f.mono += 30_000
      f.joinRoom("https://controller.plus")
      f.moved("https://asia.example")
      assertEquals("No second fetch within the minute", 1, f.stub.calls)
      assertEquals("S3", f.session.linkStatus?.code)
      f.mono += 30_000
      f.joinRoom("https://controller.plus")
      f.moved("https://asia.example")
      assertEquals(2, f.stub.calls)
      f.stub.answer(listed("https://controller.plus", "https://asia.example"))
      assertEquals("wss://asia.example/relay/ws", f.sockets.last().where)
      assertEquals("ROOM12", f.hello().getString("room")); assertEquals(token, f.hello().getString("token"))
    } finally { f.close() }
  }

  @Test fun aMovedQrRoomKeepsItsNewRelayForLaterFallbacks() {
    val f = Fixture(relayOrigin = null)
    try {
      f.joinRoom("https://controller.plus", fellBack = true)
      f.moved("https://na.example")
      f.stub.answer(listed("https://na.example"))
      assertEquals("wss://na.example/relay/ws", f.sockets.last().where)
      assertEquals("wss://na.example/relay/ws", (get(f.session, "remoteFallback") as Pairing).endpoint)
      assertEquals("wss://na.example/relay/ws", (call(f.session, "relayFallback") as Pairing).endpoint)
    } finally { f.close() }
  }

  @Test fun aMoveAnsweredAfterTheSessionChangedIsDropped() {
    val f = Fixture(relayOrigin = null)
    try {
      f.joinRoom("https://controller.plus")
      f.moved("https://na.example")
      f.session.close()
      f.stub.answer(listed("https://na.example"))
      assertEquals(1, f.sockets.size)
      assertEquals(STOPPED, f.session.connectionState)
    } finally { f.close() }
  }

  @Test fun proProofsGoOnlyToTrustedRelaysOverTls() {
    val f = Fixture(relayOrigin = null, buildList = "http://10.0.2.2:48401")
    try {
      fun ready(endpoint: String, origin: String, route: String = "relay"): Socket {
        val socket = Socket(Request.Builder().url(endpoint).build().url)
        set(f.session, "pairing", Pairing(endpoint, "ROOM12", token, origin)); set(f.session, "socket", socket)
        set(f.session, "closed", false); set(f.session, "ready", true); set(f.session, "route", route); set(f.session, "submittedProof", null)
        return socket
      }
      fun proofs(s: Socket) = s.frames.map(::JSONObject).filter { it.optString("type") == "entitlement" }.map { it.getString("proof") }
      val proof = """{"provider":"google","purchaseToken":"test","productId":"pro.controller.plus"}"""
      val unknown = ready("wss://na.example/relay/ws", "https://na.example")
      f.session.submitEntitlement(proof)
      assertEquals("Not to a relay the directory does not name", emptyList<String>(), proofs(unknown))
      f.relays.ensure("https://na.example") {}
      f.stub.answer(listed("https://na.example"))
      val listedRelay = ready("wss://na.example/relay/ws", "https://na.example")
      f.session.submitEntitlement(proof)
      assertEquals(listOf(proof), proofs(listedRelay))
      val builtIn = ready("wss://controller.plus/relay/ws", "https://controller.plus")
      f.session.submitEntitlement(proof)
      assertEquals(listOf(proof), proofs(builtIn))
      val plain = ready("ws://10.0.2.2:48401/relay/ws", "http://10.0.2.2:48401")
      f.session.submitEntitlement(proof)
      assertEquals("Never without TLS", emptyList<String>(), proofs(plain))
      val game = ready("wss://na.example/relay/ws", "https://na.example", route = "developer")
      f.session.submitEntitlement(proof)
      assertEquals("Only on the relay route", emptyList<String>(), proofs(game))
      val big = ready("wss://na.example/relay/ws", "https://na.example")
      f.session.submitEntitlement("x".repeat(12_001))
      assertEquals(emptyList<String>(), proofs(big))
    } finally { f.close() }
  }

  @Test fun theRelaysPurchaseAnswersStayInTheConnectionDetails() {
    val f = Fixture(relayOrigin = null)
    try {
      f.joinRoom("https://controller.plus")
      call(f.session, "receive", """{"v":1,"type":"welcome","role":"player","playerId":"p1"}""")
      val shown = f.session.linkStatus
      // The relay's own answers (relay.mjs).
      val answers = mapOf("purchase_unavailable" to "Purchase verification is not configured.", "invalid_entitlement" to "The purchase could not be verified.",
        "premium_unavailable" to "Premium service is unavailable. Your session remains connected.")
      for ((code, message) in answers) call(f.session, "receive", JSONObject().put("v", 1).put("type", "error").put("code", code).put("message", message).toString())
      assertEquals(shown, f.session.linkStatus)
      assertTrue(get(f.session, "ready") as Boolean)
      val details = f.session.journal.snapshot().filter { it.code == "C1" }.map { it.text }
      assertEquals(answers.values.toList(), details)
      // Other refusals are still shown as before.
      call(f.session, "receive", """{"v":1,"type":"error","code":"invalid_action","message":"That action is not available."}""")
      assertNotNull(f.session.linkStatus)
      assertEquals("C1", f.session.linkStatus?.code)
    } finally { f.close() }
  }
}
