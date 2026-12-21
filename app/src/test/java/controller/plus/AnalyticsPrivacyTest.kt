package controller.plus

import android.content.Context
import android.content.ContextWrapper
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

class AnalyticsPrivacyTest {
  private val prefs = MemoryPreferences()
  private val dir: File = java.nio.file.Files.createTempDirectory("analytics-test").toFile()
  private val queueFile get() = File(dir, "analytics/queue.json")
  private val context = object : ContextWrapper(null) {
    override fun getApplicationContext(): Context = this
    override fun getSharedPreferences(name: String, mode: Int) = prefs
    override fun getFilesDir() = dir
  }
  private fun field(name: String) = Analytics.javaClass.getDeclaredField(name).apply { isAccessible = true }
  private fun set(name: String, value: Any?) = field(name).set(Analytics, value)
  private val queue get() = field("queue").get(Analytics) as EventQueue
  private val io get() = field("io").get(Analytics) as ExecutorService
  private val install = "a".repeat(32)
  private fun drain() { io.submit {}.get(3, TimeUnit.SECONDS) }
  /** What is saved on the phone: the queue file's events, by name. */
  private fun saved(): List<JSONObject> {
    val text = if (queueFile.isFile) queueFile.readText() else return emptyList()
    val q = JSONObject(text).getJSONArray("q")
    return (0 until q.length()).map { q.getJSONObject(it).getJSONObject("e") }
  }
  private fun names(events: List<JSONObject>) = events.map { it.getString("n") }
  private fun inQueue(): List<JSONObject> {
    val q = JSONObject(queue.save()).getJSONArray("q")
    return (0 until q.length()).map { q.getJSONObject(it).getJSONObject("e") }
  }

  @Before fun prepare() {
    drain()
    set("prefs", null); set("app", null); set("install", ""); set("sending", false); set("store", null); set("healthOn", false)
    set("endpoint", "http://127.0.0.1:49989/api/events")
    (field("backoff").get(Analytics) as Backoff).reset()
    queue.clear()
    queueFile.delete()
    prefs.edit().putString("install", install).putBoolean("referrer.done", true).apply()
  }
  @After fun cleanup() {
    Analytics.enabled = false
    drain()
    set("prefs", null); set("app", null); set("install", ""); set("sending", false); set("endpoint", null); set("store", null)
    (field("backoff").get(Analytics) as Backoff).reset()
    queue.clear()
    dir.deleteRecursively()
  }

  @Test fun oldFlagsDoNotResendAndOldAttributionIsCleanedOnStartup() {
    for (value in listOf(false, true, "legacy")) {
      if (value is Boolean) prefs.edit().putBoolean("adid.done", value).putBoolean("asked", value).apply()
      else prefs.edit().putString("adid.done", value.toString()).putString("asked", value.toString()).apply()
      prefs.edit().putString("queue", """[
        {"n":"attribution","t":1,"p":{"adid":"old-id","attStatus":"allowed"}},
        {"n":"attribution","t":2,"p":{"source":"newsletter","visitor":"old-visitor","clickId":"old-click","clickType":"gclid"}},
        {"n":"join","t":3}
      ]""").apply()
      set("prefs", null)
      queue.clear()
      queueFile.delete()
      Analytics.start(context, false)
      Analytics.background()
      drain()
      // The older release's queue moved to the file (cleaned) and left preferences.
      val stored = saved()
      assertNull(prefs.getString("queue", null))
      assertEquals(listOf("attribution", "join", "app_open"), names(stored))
      assertEquals(setOf("source"), stored[0].getJSONObject("p").keys().asSequence().toSet())
      assertEquals(install, Analytics.install)
      assertFalse(queueFile.readText().contains("old-id"))
      assertFalse(queueFile.readText().contains("old-click"))
      assertFalse(queueFile.readText().contains("old-visitor"))
      assertEquals(value, prefs.all["adid.done"])
    }
  }

  @Test fun usageDataOffDropsRestoredAndNewEvents() {
    prefs.edit().putBoolean("enabled", false).putString("queue", """[{"n":"join","t":1}]""").apply()
    queueFile.parentFile!!.mkdirs()
    queueFile.writeText("""{"v":2,"q":[{"a":"1.0.0","e":{"n":"join","t":1}}]}""")
    Analytics.start(context, false)
    Analytics.track("join")
    Analytics.perf("perf_visit", mapOf("activeMs" to 5000, "reason" to "background"))
    Analytics.flush()
    drain()
    assertTrue(queue.isEmpty())
    assertFalse(queueFile.exists())
    assertNull(prefs.getString("queue", null))
    assertNull(Analytics.storeAccount)
    Analytics.enabled = true
    Analytics.track("practice_start", mapOf("mode" to "wheel"))
    drain()
    assertEquals(1, queue.size)
    Analytics.background()
    drain()
    assertEquals(listOf("practice_start"), names(saved()))
    Analytics.enabled = false
    Analytics.flush()
    drain()
    assertTrue(queue.isEmpty())
    assertFalse(queueFile.exists())
  }

  @Test fun switchingOffDropsWorkAlreadyOnItsWayToTheWorker() {
    Analytics.start(context, false)
    Analytics.health = true
    drain()
    queue.clear()
    val release = CountDownLatch(1)
    io.execute { release.await(3, TimeUnit.SECONDS) }
    try {
      // Recorded before the switch, built after it: never kept, even once usage data is back on.
      Analytics.perf("perf_frames", mapOf("frames" to 100, "late" to 3))
      Analytics.track("join")
      Analytics.enabled = false
      Analytics.enabled = true
    } finally { release.countDown() }
    drain()
    assertTrue(queue.isEmpty())
    // Exits from before switching back on are never reported: the cutoff moved to now.
    assertTrue(prefs.getLong(ProcessHealth.CUTOFF, 0) > 0)
  }

  @Test fun healthRecordsCarryOnlyContractFieldsAndTheCommonOnes() {
    Analytics.start(context, false)
    Analytics.health = true
    Analytics.language = "zh-Hant-HK"
    Analytics.perf("perf_frames", mapOf("frames" to 120, "late" to 4, "slow" to 1, "frozen" to 0, "maxMs" to 61,
      "url" to "https://example.com/join?code=ABCD", "code" to "ABCD", "error" to "java.lang.IllegalStateException: boom"), "wheel")
    Analytics.perf("perf_link", mapOf("route" to "relay", "samples" to 3, "totalMs" to 120, "maxMs" to 60, "slow" to 0, "host" to "10.0.0.2"))
    Analytics.perf("perf_exit", mapOf("cause" to "crash", "trace" to "at controller.plus.MainActivity"))
    Analytics.perf("perf_frames", mapOf("frames" to 2, "late" to 3))
    drain()
    Analytics.language = "en"
    val events = inQueue().filter { it.getString("n").startsWith("perf_") }
    assertEquals(listOf("perf_frames", "perf_link", "perf_exit"), names(events))
    for (e in events) {
      val p = e.getJSONObject("p")
      assertEquals(AnalyticsEvent.perfFields(e.getString("n"))!!.intersect(p.keys().asSequence().toSet()), p.keys().asSequence().toSet())
      assertEquals("android", p.getString("os"))
      assertEquals("zh-Hant-HK", p.getString("lang"))
      assertTrue(p.getString("rid").matches(Regex("^[A-Za-z0-9_-]{8,64}$")))
      assertTrue(p.getString("build").matches(Regex("^[0-9]{1,18}$")))
    }
    assertEquals("wheel", events[0].getJSONObject("p").getString("screen"))
    assertEquals(1, events[2].getJSONObject("p").getInt("count"))
    val text = queue.save()
    for (leak in listOf("example.com", "ABCD", "Exception", "10.0.0.2", "MainActivity")) assertFalse(leak, text.contains(leak))
    // The opens carry the same environment fields.
    val open = inQueue().first { it.getString("n") == "app_open" }.getJSONObject("p")
    assertTrue(open.has("env") && open.has("os") && open.has("device") && open.has("build"))
  }

  /** The caller (the main thread in the app) only captures and posts; printed for the QA report. */
  @Test fun recordingCostsTheCallerOnlyAPost() {
    Analytics.start(context, false)
    drain()
    val n = 10_000
    for (round in 0 until 2) {
      val t0 = System.nanoTime()
      repeat(n) { Analytics.track("mode_change", mapOf("mode" to "wheel")) }
      val per = (System.nanoTime() - t0).toDouble() / n
      drain()
      queue.clear()
      if (round == 1) { println("PERF Analytics.track caller ns/event=%.0f events=%d".format(per, n)); assertTrue(per < 200_000) }
    }
  }

  @Test fun eventsArriveInOrderAndTheQueueIsSavedAtMostOnceWhileTheyArrive() {
    var writes = 0
    Analytics.start(context, false)
    drain()
    set("store", object : QueueStore(queueFile) { override fun write(text: String) { writes++; super.write(text) } })
    queue.clear()
    repeat(150) { Analytics.track("mode_change", mapOf("mode" to "m$it")) }
    drain()
    // Every 20th event starts a send (nothing listens here). The file is written once, two seconds
    // after the first event, however many follow.
    assertTrue("writes: $writes", writes <= 1)
    assertEquals((0 until 150).map { "m$it" }, inQueue().map { it.getJSONObject("p").getString("mode") })
    Analytics.background()
    drain()
    assertTrue("writes: $writes", writes in 1..2)
    assertEquals(150, saved().size)
  }

  @Test fun usageStillReachesTheHttpTransportWithOnlyCampaignLabels() {
    ServerSocket().use { server ->
      // Fixed allowed port; never an ephemeral port outside the task's range.
      server.reuseAddress = true
      server.bind(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 49989))
      server.soTimeout = 3000
      Analytics.start(context, false)
      Analytics.track("practice_start", mapOf("mode" to "wheel"))
      Analytics.track("attribution", Referrer.parse("utm_source=newsletter&gclid=old-click&cpv=old-visitor"))
      Analytics.flush()
      server.accept().use { socket ->
        socket.soTimeout = 3000
        val reader = socket.getInputStream().bufferedReader()
        assertEquals("POST /api/events HTTP/1.1", reader.readLine())
        var length = 0
        while (true) {
          val line = reader.readLine()
          if (line.isEmpty()) break
          if (line.startsWith("Content-Length:", ignoreCase = true)) length = line.substringAfter(':').trim().toInt()
        }
        val chars = CharArray(length)
        var read = 0
        while (read < length) read += reader.read(chars, read, length - read)
        val body = JSONObject(String(chars))
        assertEquals(install, body.getString("install"))
        assertEquals(BuildConfig.VERSION_NAME, body.getString("version"))
        assertEquals(Analytics.session, body.getString("session"))
        assertTrue(Analytics.session.matches(Regex("^[0-9a-f]{32}$")))
        assertNotEquals(install, Analytics.session)
        val events = body.getJSONArray("events")
        assertEquals(listOf("app_open", "practice_start", "attribution"), (0 until events.length()).map { events.getJSONObject(it).getString("n") })
        assertEquals(setOf("source"), events.getJSONObject(2).getJSONObject("p").keys().asSequence().toSet())
        socket.getOutputStream().write("HTTP/1.1 202 Accepted\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        socket.getOutputStream().flush()
      }
    }
    drain()
  }

  @Test fun disablingUsageCancelsABatchWaitingOnTheWorkerEvenAfterReenabling() {
    Analytics.start(context, false)
    val started = CountDownLatch(1)
    val release = CountDownLatch(1)
    io.execute { started.countDown(); release.await(3, TimeUnit.SECONDS) }
    assertTrue(started.await(3, TimeUnit.SECONDS))
    try {
      Analytics.flush()
      Analytics.enabled = false
      Analytics.enabled = true
      ServerSocket().use { server ->
        server.reuseAddress = true
        server.bind(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 49989))
        server.soTimeout = 200
        release.countDown()
        drain()
        try {
          server.accept().close()
          fail("A disabled batch must never reach HTTP, even after re-enabling")
        } catch (_: java.net.SocketTimeoutException) {}
      }
      assertTrue(queue.isEmpty())
    } finally { release.countDown() }
  }

  @Test fun malformedAndIdentifierOnlyAttributionNeverEntersTheQueue() {
    for (props in listOf(null, "invalid", JSONObject().put("source", 7), JSONObject().put("adid", "old-id"))) {
      queue.add(JSONObject().put("n", "attribution").put("p", props))
    }
    assertTrue(queue.isEmpty())
    assertTrue(Referrer.parse("gclid=x&gbraid=x&wbraid=x&dclid=x&fbclid=x&ttclid=x&msclkid=x&rdt_cid=x&twclid=x&li_fat_id=x&ScCid=x&cpv=x&adid=x&aaid=x").isEmpty())
  }
}
