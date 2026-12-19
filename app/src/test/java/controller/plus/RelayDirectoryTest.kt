package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The relay directory (RELAY-DIRECTORY-CONTRACT rules 1 and 2): what is valid, what is trusted, when it is fetched. */
class RelayDirectoryTest {
  /** A fetch that answers when the test says so, counting every request. */
  private class Stub : RelayDirectory.Fetcher {
    val pending = mutableListOf<(String?) -> Unit>()
    var calls = 0
    override fun fetch(done: (String?) -> Unit) { calls++; pending.add(done) }
    fun answer(body: String?) = pending.removeAt(0)(body)
  }
  private class Clocks { var wall = 1_000_000_000_000L; var mono = 5_000L }
  private fun relay(origin: Any?, id: Any? = "r1", region: Any? = "eu", name: Any? = "Europe") =
    JSONObject().put("id", id).put("region", region).put("origin", origin).apply { if (name != null) put("name", name) }
  private fun body(vararg relays: JSONObject, v: Any = 1, maxAge: Any? = 21600) =
    JSONObject().put("v", v).put("relays", JSONArray(relays.toList())).put("default", "r1").apply { if (maxAge != null) put("maxAgeSeconds", maxAge) }.toString()
  private fun listed(vararg origins: String) = body(*origins.mapIndexed { i, o -> relay(o, "r$i") }.toTypedArray())
  private fun directory(prefs: android.content.SharedPreferences? = SessionTestContext().getSharedPreferences("relays", 0), stub: Stub = Stub(), c: Clocks = Clocks()) =
    Triple(RelayDirectory(prefs, stub, { c.wall }, { c.mono }, ""), stub, c)

  @Test fun theContractExampleIsTrusted() {
    val l = RelayDirectory.parse("""{"v":1,"relays":[{"id":"eu-fsn","region":"eu","name":"Europe","origin":"https://controller.plus"}],"default":"eu-fsn","maxAgeSeconds":21600}""", 7)!!
    assertEquals(listOf("https://controller.plus"), l.origins)
    assertEquals(21600L, l.maxAgeSeconds); assertEquals(7L, l.fetchedAt)
  }

  @Test fun badOriginsHttpAndPathsAreIgnored() {
    val bad = listOf("http://na.example", "https://na.example/relay", "https://na.example/relay/ws", "https://na.example?x=1", "https://na.example#f",
      "https://user@na.example", "https://user:pw@na.example", "ftp://na.example", "wss://na.example", "https://", "na.example", " https://na.example",
      "https://na.example ", "https://na_example.com", "https://na.example:0", "https://na.example:70000", "javascript:alert(1)", "https://" + "a".repeat(260) + ".example")
    for (origin in bad) assertEquals(origin, emptyList<String>(), RelayDirectory.parse(body(relay(origin)), 0)!!.origins)
    for (origin in listOf(42, true, JSONObject.NULL, JSONObject().put("host", "na.example"))) assertEquals(emptyList<String>(), RelayDirectory.parse(body(relay(origin)), 0)!!.origins)
    // Written the way browsers write origins: lower case, no default port, no trailing slash.
    assertEquals(listOf("https://na.example", "https://asia.example:8443", "https://eu.example"),
      RelayDirectory.parse(body(relay("https://NA.Example:443", "a"), relay("https://asia.example:8443", "b"), relay("https://eu.example/", "c")), 0)!!.origins)
  }

  @Test fun entriesWithBadFieldsAreIgnoredAndUnknownFieldsAreNot() {
    val origin = "https://na.example"
    for (r in listOf(relay(origin, id = "EU"), relay(origin, id = ""), relay(origin, id = "a".repeat(33)), relay(origin, id = "eu_1"), relay(origin, id = 7),
      relay(origin, region = "eu1"), relay(origin, region = ""), relay(origin, region = "a".repeat(17)), relay(origin, region = null),
      relay(origin, name = "N".repeat(41)), relay(origin, name = "Bad" + 7.toChar() + "name"), relay(origin, name = "Hidden" + 0x200B.toChar() + "mark"),
      relay(origin, name = ""), relay(origin, name = 5)))
      assertEquals(r.toString(), emptyList<String>(), RelayDirectory.parse(body(r), 0)!!.origins)
    val extra = relay(origin, name = null).put("weight", 3).put("tags", JSONArray(listOf("new")))
    assertEquals(listOf(origin), RelayDirectory.parse(body(extra), 0)!!.origins)
    assertEquals(listOf(origin), RelayDirectory.parse(JSONObject(body(relay(origin, name = "N".repeat(40)))).put("future", JSONObject()).toString(), 0)!!.origins)
    // A list entry that is not an object, and a repeated origin.
    assertEquals(listOf(origin), RelayDirectory.parse("""{"v":1,"relays":["https://evil.example",null,7,${relay(origin)},${relay(origin, "r2")}]}""", 0)!!.origins)
  }

  @Test fun atMostSixtyFourRelaysAreKept() {
    val many = (0 until 70).map { relay("https://r$it.example", "r$it") }.toTypedArray()
    val l = RelayDirectory.parse(body(*many), 0)!!
    assertEquals(64, l.origins.size); assertEquals("https://r0.example", l.origins.first()); assertEquals("https://r63.example", l.origins.last())
  }

  @Test fun onlyVersionOneCounts() {
    for (v in listOf<Any>(2, 0, "1", 1.5, JSONObject.NULL)) assertNull(v.toString(), RelayDirectory.parse(body(relay("https://na.example"), v = v), 0))
    assertEquals(listOf("https://na.example"), RelayDirectory.parse(body(relay("https://na.example"), v = 1.0), 0)!!.origins)
    for (text in listOf("", "[]", "null", "{", "<html>", """{"v":1}""", """{"v":1,"relays":{}}""", """{"relays":[]}"""))
      assertNull(text, RelayDirectory.parse(text, 0))
    assertEquals(emptyList<String>(), RelayDirectory.parse("""{"v":1,"relays":[]}""", 0)!!.origins)
  }

  @Test fun maxAgeComesFromTheListWithinSaneBounds() {
    assertEquals(3600L, RelayDirectory.parse(body(maxAge = 3600), 0)!!.maxAgeSeconds)
    for (bad in listOf<Any?>(null, 0, -5, 59, 604_801, "3600", 1e12)) assertEquals("$bad", 21_600L, RelayDirectory.parse(body(maxAge = bad), 0)!!.maxAgeSeconds)
  }

  @Test fun trustBeforeAndAfterAFetch() {
    val (d, stub, c) = directory()
    assertTrue(d.trusted("https://controller.plus")); assertTrue(d.trusted("https://controller.plus/")); assertTrue(d.trusted("https://CONTROLLER.plus:443"))
    assertFalse(d.trusted("https://na.controller.plus"))
    var answer: Boolean? = null
    d.ensure("https://na.controller.plus") { answer = it }
    assertEquals(1, stub.calls); assertNull("The answer waits for the fetch", answer)
    stub.answer(listed("https://controller.plus", "https://na.controller.plus", "https://asia.controller.plus:8443"))
    assertEquals(true, answer)
    assertTrue(d.trusted("https://na.controller.plus")); assertTrue(d.trusted("https://asia.controller.plus:8443"))
    assertFalse("Only the listed port", d.trusted("https://asia.controller.plus"))
    assertFalse("Only https relays come from the list", d.trusted("http://na.controller.plus"))
    assertFalse(d.trusted("https://evil.example"))
    var again: Boolean? = null
    d.ensure("https://eu2.controller.plus") { again = it }
    assertEquals("Within a minute of the last on-demand fetch", false, again); assertEquals(1, stub.calls)
    // A minute later the relay is fetched for again. The latest list replaces the old one, and the
    // built-in relay stays trusted even when the list leaves it out.
    c.mono += 60_000
    d.ensure("https://eu2.controller.plus") { again = it }
    stub.answer(listed("https://eu2.controller.plus"))
    assertEquals(true, again); assertEquals(2, stub.calls)
    assertTrue(d.trusted("https://controller.plus")); assertFalse(d.trusted("https://na.controller.plus"))
  }

  @Test fun anOnDemandFetchHappensAtMostOnceAMinute() {
    val (d, stub, c) = directory()
    val answers = mutableListOf<Boolean>()
    d.ensure("https://na.example") { answers.add(it) }
    // A second relay named while the first fetch is under way waits for that fetch.
    d.ensure("https://asia.example") { answers.add(it) }
    assertEquals(1, stub.calls)
    stub.answer(listed("https://asia.example"))
    assertEquals(listOf(false, true), answers)
    c.mono += 59_999
    d.ensure("https://na.example") { answers.add(it) }
    assertEquals("No fetch within the minute", 1, stub.calls); assertEquals(false, answers.last())
    c.mono += 1
    d.ensure("https://na.example") { answers.add(it) }
    assertEquals(2, stub.calls)
    stub.answer(listed("https://asia.example", "https://na.example"))
    assertEquals(true, answers.last())
    // Trusted relays and relays no list can add never fetch.
    for (origin in listOf("https://na.example", "https://controller.plus", "http://new.example", "https://new.example/path", "not a url"))
      d.ensure(origin) { answers.add(it) }
    assertEquals(2, stub.calls)
    assertEquals(listOf(true, true, false, false, false), answers.takeLast(5))
  }

  @Test fun theSavedListSurvivesARestart() {
    val prefs = SessionTestContext().getSharedPreferences("relays", 0)
    val (first, stub, c) = directory(prefs)
    first.ensure("https://na.example") {}
    stub.answer(listed("https://na.example"))
    val restartStub = Stub()
    val restarted = RelayDirectory(prefs, restartStub, { c.wall }, { 0L }, "")
    assertTrue(restarted.trusted("https://na.example"))
    assertEquals(c.wall, restarted.fetchedAt)
    restarted.refreshIfStale()
    assertEquals("A fresh saved list is not fetched again at launch", 0, restartStub.calls)
    // A damaged saved copy is ignored, never trusted.
    prefs.edit().putString("directory", """{"v":1,"origins":["http://evil.example","https://ok.example/path"],"fetchedAt":1}""").apply()
    val damaged = RelayDirectory(prefs, Stub(), { c.wall }, { 0L }, "")
    assertFalse(damaged.trusted("http://evil.example")); assertFalse(damaged.trusted("https://ok.example"))
    prefs.edit().putString("directory", "not json").apply()
    assertFalse(RelayDirectory(prefs, Stub(), { c.wall }, { 0L }, "").trusted("https://na.example"))
  }

  @Test fun aFailedFetchKeepsTheSavedList() {
    val prefs = SessionTestContext().getSharedPreferences("relays", 0)
    val (d, stub, c) = directory(prefs)
    d.ensure("https://na.example") {}
    stub.answer(listed("https://na.example"))
    val saved = prefs.getString("directory", null)
    for ((i, failure) in listOf(null, "", "<html>gateway</html>", body(relay("https://other.example"), v = 2)).withIndex()) {
      c.mono += 60_000
      var answer: Boolean? = null
      d.ensure("https://new$i.example") { answer = it }
      assertEquals(i + 2, stub.calls)
      stub.answer(failure)
      assertEquals(false, answer)
      assertTrue("Still trusted after failure ${failure ?: "timeout"}", d.trusted("https://na.example"))
      assertFalse(d.trusted("https://other.example"))
      assertEquals(saved, prefs.getString("directory", null))
    }
    // A fetcher that throws counts as a failed fetch and does not stop later ones.
    val throwing = RelayDirectory(prefs, { throw IllegalStateException("offline") }, { c.wall }, { c.mono }, "")
    var answer: Boolean? = null
    throwing.ensure("https://new.example") { answer = it }
    assertEquals(false, answer); assertTrue(throwing.trusted("https://na.example"))
  }

  @Test fun launchFetchesOnlyAMissingOrStaleList() {
    val (d, stub, c) = directory()
    d.refreshIfStale(); assertEquals("No saved list: fetch", 1, stub.calls)
    d.refreshIfStale(); assertEquals("One fetch at a time", 1, stub.calls)
    stub.answer(body(relay("https://na.example"), maxAge = 3600))
    c.mono += 120_000; c.wall += 3_599_000
    d.refreshIfStale(); assertEquals("Fresh for its maxAgeSeconds", 1, stub.calls)
    c.wall += 1_000
    d.refreshIfStale(); assertEquals("Stale: fetch", 2, stub.calls)
    stub.answer(null)
    assertTrue("A failed launch fetch keeps the list", d.trusted("https://na.example"))
    d.refreshIfStale(); assertEquals("Failed: not again within the minute", 2, stub.calls)
    c.mono += 60_000
    d.refreshIfStale(); assertEquals(3, stub.calls)
    stub.answer(listed("https://asia.example"))
    assertFalse("The latest list replaces the old one", d.trusted("https://na.example")); assertTrue(d.trusted("https://asia.example"))
    c.wall -= 10_000_000; c.mono += 60_000
    d.refreshIfStale(); assertEquals("A clock set back makes the list stale", 4, stub.calls)
  }

  @Test fun buildListAndBuiltInStillCount() {
    val d = RelayDirectory(null, Stub(), { 0L }, { 0L }, "https://own.example, http://10.0.2.2:48401")
    assertTrue(d.trusted("https://own.example")); assertTrue(d.trusted("http://10.0.2.2:48401")); assertTrue(d.trusted("https://controller.plus"))
    assertFalse(d.trusted("https://other.example"))
    var answer: Boolean? = null
    d.ensure("http://10.0.2.2:48401") { answer = it }
    assertEquals(true, answer)
  }

  @Test fun originsAreNormalizedTheWayBrowsersWriteThem() {
    assertEquals("https://x.example", RemoteLink.normalizeOrigin("https://X.example:443/"))
    assertEquals("http://x.example", RemoteLink.normalizeOrigin("http://x.example:80"))
    assertEquals("https://x.example:80", RemoteLink.normalizeOrigin("https://x.example:80"))
    assertEquals("https://[::1]:8443", RemoteLink.normalizeOrigin("https://[::1]:8443"))
    assertEquals("wss://[::1]:8443/relay/ws", RemoteLink.endpoint(RemoteLink.normalizeOrigin("https://[::1]:8443")!!))
    assertNull(RemoteLink.normalizeOrigin("https://x.example:99999")); assertNull(RemoteLink.normalizeOrigin("https://x.example:0"))
    assertTrue(RemoteLink.allowed("https://controller.plus:443", ""))
    assertTrue(RemoteLink.allowed("https://na.example", "", listOf("https://na.example")))
    assertFalse(RemoteLink.allowed("https://na.example", "", emptyList()))
  }

  // The real request against local stub servers (Android's test ports 49451-49456).

  /** A one-route HTTP/1.1 server on 127.0.0.1 that answers every request the same way. */
  private class StubServer(port: Int, private val status: Int, private val delayMs: Long, private val text: () -> String,
    private val hits: AtomicInteger, private val location: String?) {
    private val socket = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress("127.0.0.1", port)) }
    private val pool = Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
    init { pool.execute { while (!socket.isClosed) { val c = try { socket.accept() } catch (_: Exception) { break }; pool.execute { answer(c) } } } }
    private fun answer(c: Socket) = c.use {
      try {
        val reader = c.getInputStream().bufferedReader()
        while (reader.readLine()?.isNotEmpty() == true) {}
        hits.incrementAndGet()
        if (delayMs > 0) Thread.sleep(delayMs)
        val bytes = text().toByteArray()
        val head = "HTTP/1.1 $status X\r\nContent-Type: application/json\r\nCache-Control: public, max-age=300\r\n" +
          (location?.let { "Location: $it\r\n" } ?: "") + "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        c.getOutputStream().apply { write(head.toByteArray()); write(bytes); flush() }
      } catch (_: Exception) {}
    }
    fun stop() { socket.close(); pool.shutdownNow() }
  }
  private fun serve(port: Int, status: Int = 200, delayMs: Long = 0, text: () -> String, hits: AtomicInteger = AtomicInteger(), location: String? = null) =
    StubServer(port, status, delayMs, text, hits, location)
  private fun get(url: String): Pair<String?, Long> {
    val latch = CountDownLatch(1)
    var result: String? = "unset"
    val began = System.nanoTime()
    RelayDirectory.http(url).fetch { result = it; latch.countDown() }
    assertTrue("The fetch must call back", latch.await(15, TimeUnit.SECONDS))
    return result to (System.nanoTime() - began) / 1_000_000
  }

  @Test fun theRealRequestReadsTheContractAnswer() {
    val answer = listed("https://controller.plus", "https://na.controller.plus")
    val server = serve(49451, text = { answer })
    try {
      val (text, _) = get("http://127.0.0.1:49451/api/relays")
      assertEquals(answer, text)
      val prefs = SessionTestContext().getSharedPreferences("relays", 0)
      val d = RelayDirectory(prefs, RelayDirectory.http("http://127.0.0.1:49451/api/relays"), System::currentTimeMillis, { 0L }, "")
      val latch = CountDownLatch(1); var trusted = false
      d.ensure("https://na.controller.plus") { trusted = it; latch.countDown() }
      assertTrue(latch.await(10, TimeUnit.SECONDS)); assertTrue(trusted)
      assertTrue(RelayDirectory(prefs, Stub(), System::currentTimeMillis, { 0L }, "").trusted("https://na.controller.plus"))
    } finally { server.stop() }
  }

  @Test fun aSlowAnswerFailsAfterFiveSeconds() {
    val server = serve(49452, delayMs = 8_000, text = { listed("https://na.example") })
    try {
      val (text, ms) = get("http://127.0.0.1:49452/api/relays")
      assertNull(text)
      assertTrue("Gave up after $ms ms", ms in 4_500..7_000)
    } finally { server.stop() }
  }

  @Test fun redirectsErrorsAndHugeAnswersFail() {
    val hits = AtomicInteger()
    val target = serve(49453, text = { listed("https://evil.example") }, hits = hits)
    val redirect = serve(49454, status = 302, text = { "" }, location = "http://127.0.0.1:49453/api/relays")
    val broken = serve(49455, status = 500, text = { listed("https://na.example") })
    val huge = serve(49456, text = { body(*(0 until 2000).map { relay("https://r$it.example", "r$it", name = "N".repeat(30)) }.toTypedArray()) })
    try {
      assertNull("A redirect is not followed", get("http://127.0.0.1:49454/api/relays").first); assertEquals(0, hits.get())
      assertNull(get("http://127.0.0.1:49455/api/relays").first)
      assertNull("Answers over 64 KB are refused", get("http://127.0.0.1:49456/api/relays").first)
      assertNull("Nothing listens there", get("http://127.0.0.1:49457/api/relays").first)
      assertNull(get("not a url").first)
    } finally { listOf(target, redirect, broken, huge).forEach { it.stop() } }
  }
}
