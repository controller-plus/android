package controller.plus

import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * App health: the frame, visit and round-trip counters, the exit classifier, the common fields,
 * the contract check on every health record, the queue's batch limits, and how long the counters
 * and a recorded event take (JVM timing, printed; not a device measurement).
 */
class PerformanceTest {
  private val ms = 1_000_000L
  private val hz60 = 16_666_667L

  @Test fun framesCountLateSlowFrozenAndMissedRefreshes() {
    val c = FrameCounter()
    assertNull(c.fields(1000))
    c.frame(10 * ms, hz60, hz60)             // on time
    c.frame(20 * ms, hz60, hz60)             // late, one refresh missed
    c.frame(40 * ms, hz60, hz60)             // late, two refreshes missed
    c.frame(60 * ms, hz60, hz60)             // slow (over 50 ms), three missed
    c.frame(700 * ms, hz60, hz60)            // frozen, 41 missed
    c.frame(0, hz60, hz60)                   // no measurement: ignored
    c.lost(3)
    c.lost(-1)
    val f = c.fields(45_000)!!
    assertEquals(5L, f["frames"])
    assertEquals(4L, f["late"])
    assertEquals(2L, f["slow"])
    assertEquals(1L, f["frozen"])
    assertEquals(1L + 2 + 3 + 41, f["missed"])
    assertEquals(700L, f["maxMs"])
    assertEquals(45_000L, f["elapsedMs"])
    assertEquals(3L, f["dropped"])
    c.reset()
    assertNull(c.fields(1))
  }

  @Test fun aDisplayDeadlineDecidesLatenessAt120Hz() {
    val c = FrameCounter()
    val hz120 = 8_333_333L
    // 12 ms is on time at 60 Hz but misses a 120 Hz deadline.
    c.frame(12 * ms, hz120, hz120)
    c.frame(12 * ms, hz60, hz60)
    val f = c.fields(1)!!
    assertEquals(1L, f["late"])
    assertEquals(1L, f["missed"])
  }

  @Test fun frameCountsStayWithinTheContract() {
    val c = FrameCounter()
    repeat(1_000_005) { c.frame(800 * ms, hz60, hz60) }
    c.lost(Int.MAX_VALUE)
    val f = c.fields(Long.MAX_VALUE)!!
    for (key in listOf("frames", "late", "slow", "frozen", "missed", "dropped", "elapsedMs")) assertTrue(key, (f[key] as Long) <= 1_000_000)
    assertNotNull(AnalyticsEvent.clean(JSONObject().put("n", "perf_frames").put("t", 1).put("p", JSONObject(f))))
  }

  @Test fun aVisitCountsForegroundTimeOnlyAndSkipsGaps() {
    var now = 0L
    val v = VisitMeter(intervalMs = 600_000, maxGapMs = 180_000) { now }
    assertNull(v.stop())
    v.start()
    now = 45_000
    assertNull(v.tick())
    v.start()                                 // a second start (a recreated activity) changes nothing
    now = 90_000
    assertEquals(90_000L, v.stop())
    // In the background nothing counts.
    now = 10_000_000
    assertNull(v.tick())
    v.start()
    now += 45_000; v.tick()
    now += 1_000_000                          // the process was frozen: the time to the next checkpoint is not counted
    now += 45_000
    assertEquals(45_000L, v.stop())
    // A long visit reports every interval.
    v.start()
    var reported = 0L
    repeat(20) { now += 45_000; v.tick()?.let { reported += it } }
    assertEquals(630_000L, reported)
    assertEquals(270_000L, v.stop())
    v.start(); now += 500; v.reset()
    assertNull(v.stop())
  }

  @Test fun roundTripsSummarisePerRouteWithReconnects() {
    var now = 0L
    val m = LinkMeter(intervalMs = 600_000) { now }
    assertNull(m.flush())
    m.reconnect()
    assertNull(m.flush())                     // reconnects alone are no summary
    for (rtt in listOf(20.4, 30.0, 151.0, 149.6)) assertNull(m.sample("local", rtt))
    m.reconnect()
    assertNull(m.sample("local", Double.NaN))
    val closed = m.sample("relay", 80.0)!!
    assertEquals(mapOf("route" to "local", "samples" to 4L, "totalMs" to 351L, "maxMs" to 151L, "slow" to 2L, "reconnects" to 1L), closed)
    now += 600_000
    assertEquals("relay", m.tick()!!["route"])
    assertNull(m.tick())
    assertEquals("unknown", m.sample("satellite", 5.0).let { m.flush()!!["route"] })
    assertNotNull(AnalyticsEvent.clean(JSONObject().put("n", "perf_link").put("t", 1).put("p", JSONObject(closed))))
  }

  @Test fun routesFollowTheConnectionDetails() {
    assertEquals("local", LinkRoute.of(true, "lan", "relay", "standard", false))
    assertEquals("direct", LinkRoute.of(true, "p2p", "relay", "standard", false))
    assertEquals("relay", LinkRoute.of(true, "turn", "relay", "standard", false))
    assertEquals("relay", LinkRoute.of(false, null, "relay", "standard", false))
    assertEquals("pro", LinkRoute.of(false, null, "relay", "premium", false))
    assertEquals("local", LinkRoute.of(false, null, "local", "standard", false))
    assertEquals("direct", LinkRoute.of(false, null, "peer", "standard", false))
    assertEquals("game", LinkRoute.of(false, null, "developer", "standard", true))
    assertEquals("local", LinkRoute.of(false, null, "", "standard", true))
    assertEquals("game", LinkRoute.of(false, null, "", "standard", false))
  }

  private val tag = ProcessHealth.marker("1.21.2", 46)

  @Test fun onlyRealCrashesHangsAndVisibleMemoryKillsCount() {
    val visible = RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    val cached = RunningAppProcessInfo.IMPORTANCE_CACHED
    assertEquals("crash", ProcessHealth.cause(ApplicationExitInfo.REASON_CRASH, cached))
    assertEquals("native", ProcessHealth.cause(ApplicationExitInfo.REASON_CRASH_NATIVE, visible))
    assertEquals("anr", ProcessHealth.cause(ApplicationExitInfo.REASON_ANR, visible))
    assertEquals("memory", ProcessHealth.cause(ApplicationExitInfo.REASON_LOW_MEMORY, visible))
    // A low-memory kill in the background is Android making room, not a fault.
    assertNull(ProcessHealth.cause(ApplicationExitInfo.REASON_LOW_MEMORY, cached))
    // Force stops, swipes, updates, signals, permission changes and other ends never count.
    for (reason in listOf(ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED,
      ApplicationExitInfo.REASON_EXIT_SELF, ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_PERMISSION_CHANGE,
      ApplicationExitInfo.REASON_PACKAGE_UPDATED, ApplicationExitInfo.REASON_DEPENDENCY_DIED, ApplicationExitInfo.REASON_OTHER,
      ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_FREEZER, ApplicationExitInfo.REASON_UNKNOWN)) {
      assertNull("reason $reason", ProcessHealth.cause(reason, visible))
      assertNull(ProcessHealth.fields(reason, visible, 0, tag, 1, 2))
    }
  }

  @Test fun anExitIsReportedUnderItsOwnBuildOnlyWhenTaggedByThisApp() {
    val f = ProcessHealth.fields(ApplicationExitInfo.REASON_CRASH_NATIVE, 100, 11, tag, 1_700_000_000_000, 4242)!!
    assertEquals("native", f["cause"])
    assertEquals(1, f["count"])
    assertEquals("1.21.2", f["affectedVersion"])
    assertEquals("46", f["affectedBuild"])
    assertEquals(11, f["signal"])
    // The same exit read again has the same id; another does not.
    assertEquals(f["rid"], ProcessHealth.fields(ApplicationExitInfo.REASON_CRASH_NATIVE, 100, 11, tag, 1_700_000_000_000, 4242)!!["rid"])
    assertFalse(f["rid"] == ProcessHealth.fields(ApplicationExitInfo.REASON_CRASH_NATIVE, 100, 11, tag, 1_700_000_000_001, 4242)!!["rid"])
    // A managed crash's status is not a signal.
    assertFalse(ProcessHealth.fields(ApplicationExitInfo.REASON_CRASH, 100, 1, tag, 1, 2)!!.containsKey("signal"))
    // Untagged (an older build, or another tag) is never guessed.
    for (summary in listOf(null, "", "BB1|1.0.0|1|abc", "CP1|1.0.0", "CP1|1.0.0|1|extra")) {
      assertNull(summary, ProcessHealth.fields(ApplicationExitInfo.REASON_CRASH, 100, 0, summary, 1, 2))
    }
    // A malformed version or build in the tag is left out instead of sent.
    val odd = ProcessHealth.fields(ApplicationExitInfo.REASON_ANR, 100, 0, "CP1|beta|x1", 1, 2)!!
    assertEquals(setOf("cause", "count", "rid"), odd.keys)
    assertNotNull(AnalyticsEvent.clean(JSONObject().put("n", "perf_exit").put("t", 1).put("p", JSONObject(f))))
  }

  @Test fun theContractCheckDropsBadHealthRecords() {
    fun clean(name: String, p: JSONObject) = AnalyticsEvent.clean(JSONObject().put("n", name).put("t", 5).put("p", p))
    assertNull(clean("perf_launch", JSONObject().put("ms", 0)))
    assertNull(clean("perf_launch", JSONObject().put("ms", 180_001)))
    assertEquals(1200L, clean("perf_launch", JSONObject().put("ms", 1200))!!.getJSONObject("p").getLong("ms"))
    assertNull(clean("perf_frames", JSONObject().put("frames", 3).put("slow", 4)))
    assertNull(clean("perf_link", JSONObject().put("route", "relay").put("samples", 2).put("slow", 3)))
    assertNull(clean("perf_exit", JSONObject().put("cause", "crash")))             // no rid
    assertNull(clean("perf_exit", JSONObject().put("cause", "oops").put("rid", "abcdefgh")))
    assertNull(clean("perf_visit", JSONObject().put("activeMs", 10).put("reason", "sleep")))
    assertNull(clean("perf_web", JSONObject().put("lcpMs", 10)))                     // not an Android record
    assertNull(clean("perf_unknown", JSONObject().put("x", 1)))
    // Out of range or wrong type: the field goes, the record stays.
    val p = clean("perf_visit", JSONObject().put("activeMs", 10.0).put("reason", "close").put("osMajor", 0).put("lang", "en_US")
      .put("screen", "settings").put("env", "beta").put("build", "46a").put("note", "hello"))!!.getJSONObject("p")
    assertEquals(setOf("activeMs", "reason"), p.keys().asSequence().toSet())
    // Opens keep their own props and lose only malformed common fields.
    val open = AnalyticsEvent.clean(JSONObject().put("n", "app_open").put("t", 1).put("p", JSONObject().put("lang", "x y").put("os", "android")))!!
    assertEquals(setOf("os"), open.getJSONObject("p").keys().asSequence().toSet())
  }

  @Test fun everyInterfaceLanguageIsAValidLanguageField() {
    // The lang field is the chosen interface language (L10n), never the phone's full locale.
    for (tag in LocaleMatch.TAGS) {
      val p = JSONObject()
      PerfContext.put(p, null, tag, "home")
      assertEquals(tag, p.optString("lang"))
    }
    val p = JSONObject()
    PerfContext.put(p, null, "en-US-x-private", "nowhere")
    assertFalse(p.has("lang"))
    assertEquals("unknown", p.getString("screen"))
    assertEquals("android", p.getString("os"))
  }

  @Test fun environmentFieldsAreSmallEnums() {
    assertEquals("debug", PerfContext.env(true, true, "com.android.vending"))
    assertEquals("emulator", PerfContext.env(false, true, "com.android.vending"))
    assertEquals("play", PerfContext.env(false, false, "com.android.vending"))
    assertEquals("sideload", PerfContext.env(false, false, null))
    assertEquals("sideload", PerfContext.env(false, false, "com.example.store"))
    assertEquals(14, PerfContext.osMajor("14"))
    assertEquals(8, PerfContext.osMajor("8.1.0"))
    assertNull(PerfContext.osMajor("Baklava"))
    assertNull(PerfContext.osMajor(null))
    assertNull(PerfContext.osMajor("0"))
    assertEquals("phone", PerfContext.device(411, false, false))
    assertEquals("tablet", PerfContext.device(800, false, false))
    assertEquals("computer", PerfContext.device(800, false, true))
    assertEquals("other", PerfContext.device(960, true, false))
    assertTrue(PerfContext.emulator("generic/sdk_gphone64_arm64/emu64a:14", "ranchu", "sdk_gphone64_arm64"))
    assertFalse(PerfContext.emulator("google/husky/husky:14/AP1A", "husky", "husky"))
    assertEquals("46", PerfContext.build(46))
    assertNull(PerfContext.build(0))
  }

  @Test fun screensFollowWhatIsInFront() {
    assertEquals("home", PerfScreen.of(false, false, false, false, false, "entry", "gamepad"))
    assertEquals("menu", PerfScreen.of(false, false, true, false, false, "entry", "gamepad"))
    assertEquals("guide", PerfScreen.of(true, true, true, true, true, "surface", "wheel"))
    assertEquals("pro", PerfScreen.of(false, true, false, false, false, "gamepad", "wheel"))
    assertEquals("practice", PerfScreen.of(false, false, false, true, false, "entry", "flight"))
    assertEquals("bluetooth", PerfScreen.of(false, false, false, false, true, "bluetooth-pad", "gamepad"))
    assertEquals("game", PerfScreen.of(false, false, false, false, false, "surface", "remote"))
    assertEquals("wheel", PerfScreen.of(false, false, false, false, false, "gamepad", "wheel"))
    assertEquals("remote", PerfScreen.of(false, false, false, false, false, "gamepad", "remote"))
    for (mode in ControllerMode.entries) assertTrue(PerfScreen.of(false, false, false, false, false, "gamepad", mode.id) in PerfScreen.ALL)
  }

  @Test fun aBatchKeepsToFiftyEventsAndThirtyTwoKilobytes() {
    val q = EventQueue()
    val big = "x".repeat(2000)
    repeat(60) { q.add(JSONObject().put("n", "mode_change").put("t", it).put("p", JSONObject().put("mode", big))) }
    val b = q.next()
    assertTrue(b.events.size < 50)
    assertTrue(EventQueue.utf8(b.body("a".repeat(32))) <= 32_768)
    // Multi-byte text counts in bytes, not characters.
    assertEquals(EventQueue.utf8("ğ中🎮"), "ğ中🎮".toByteArray().size)
    // One event too big for any batch is never kept.
    assertFalse(q.add(JSONObject().put("n", "mode_change").put("t", 1).put("p", JSONObject().put("mode", "y".repeat(9000)))))
    repeat(80) { q.add(JSONObject().put("n", "join").put("t", it)) }
    var sent = 0
    while (!q.isEmpty()) { val n = q.next(); assertTrue(n.events.size <= 50); sent += n.events.size; q.done(n, 202) }
    assertEquals(140, sent)
  }

  @Test fun eventsFromAnEarlierVersionOrProcessAreSentAsTheirOwn() {
    val q = EventQueue()
    val old = "a".repeat(32)
    val now = "b".repeat(32)
    q.add(JSONObject().put("n", "join").put("t", 1), "1.20.0", old)
    q.add(JSONObject().put("n", "join").put("t", 2), "1.20.0", old)
    q.add(JSONObject().put("n", "join").put("t", 3), "1.21.2", now)
    q.add(JSONObject().put("n", "join").put("t", 4), "bad version", now)
    val restored = EventQueue().apply { load(q.save()) }
    val first = restored.next()
    assertEquals("1.20.0", first.version)
    assertEquals(old, first.session)
    assertEquals(2, first.events.size)
    val body = JSONObject(first.body("c".repeat(32)))
    assertEquals("1.20.0", body.getString("version"))
    assertEquals(old, body.getString("session"))
    assertEquals("android", body.getString("platform"))
    restored.done(first, 202)
    val second = restored.next()
    assertEquals("1.21.2", second.version)
    assertEquals(listOf(3), second.events.map { JSONObject(it).getInt("t") })
    // An older release's plain list is sent under the version given, without a session.
    val legacy = EventQueue().apply { load("""[{"n":"join","t":9}]""", "1.21.2") }
    assertNull(legacy.next().session)
    assertFalse(JSONObject(legacy.next().body("c".repeat(32))).has("session"))
  }

  @Test fun backoffDoublesToTenMinutesAndResets() {
    val b = Backoff()
    assertTrue(b.ready(0))
    b.failed(0); assertFalse(b.ready(29_999)); assertTrue(b.ready(30_000))
    b.failed(30_000); assertFalse(b.ready(89_999)); assertTrue(b.ready(90_000))
    repeat(20) { b.failed(100_000) }
    assertFalse(b.ready(699_999)); assertTrue(b.ready(700_000))
    b.reset(); assertTrue(b.ready(0))
  }

  /** Timing of the hot-path work on this JVM: printed for the QA report, with generous ceilings. */
  @Test fun countersAndRecordingAreCheap() {
    val c = FrameCounter()
    val frames = 5_000_000
    for (round in 0 until 2) {                 // the first round warms the JIT
      c.reset()
      val t0 = System.nanoTime()
      for (i in 0 until frames) c.frame(if (i % 97 == 0) 40 * ms else 9 * ms, hz60, hz60)
      val per = (System.nanoTime() - t0).toDouble() / frames
      if (round == 1) { println("PERF frameCounter ns/frame=%.2f frames=%d".format(per, frames)); assertTrue(per < 1_000) }
    }
    var now = 0L
    val m = LinkMeter { now }
    val samples = 2_000_000
    for (round in 0 until 2) {
      val t0 = System.nanoTime()
      for (i in 0 until samples) { now += 1; m.sample("relay", 20.0 + i % 50) }
      val per = (System.nanoTime() - t0).toDouble() / samples
      if (round == 1) { println("PERF linkMeter ns/sample=%.2f samples=%d".format(per, samples)); assertTrue(per < 2_000) }
    }
    val q = EventQueue()
    val n = 20_000
    val t0 = System.nanoTime()
    for (i in 0 until n) q.add(JSONObject().put("n", "perf_visit").put("t", i).put("p", JSONObject().put("activeMs", 1000 + i).put("reason", "interval").put("rid", "abcdefgh12345678")))
    val add = (System.nanoTime() - t0).toDouble() / n
    val t1 = System.nanoTime()
    val saved = q.save()
    val save = (System.nanoTime() - t1) / 1000
    println("PERF queue.add(worker) us/event=%.2f save(300 events) us=%d bytes=%d".format(add / 1000, save, saved.length))
    assertTrue(add < 1_000_000)
  }
}
