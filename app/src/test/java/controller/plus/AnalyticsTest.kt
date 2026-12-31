package controller.plus

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Versioning, the update prompt's text, test runs, network kinds, the event queue, the Play
 * referrer, minute counting and purchase recording.
 */
class AnalyticsTest {
  @Test fun versionsAreThreeShortNumbers() {
    assertTrue(AppVersion.valid("0.1.8"))
    assertTrue(AppVersion.valid("10.20.300"))
    for (bad in listOf(null, "", "0.1", "1.2.3.4", "a.b.c", "0.1.7-beta", "12345.1.1", " 0.1.7")) assertFalse(bad.toString(), AppVersion.valid(bad))
  }

  @Test fun theHelloSaysWhichAppAndVersion() {
    val app = AppVersion.hello()
    assertEquals("android", app.getString("platform"))
    assertEquals(BuildConfig.VERSION_NAME, app.getString("version"))
    assertTrue(AppVersion.valid(app.getString("version")))
  }

  @Test fun theUpdatePromptIsLocalText() {
    assertEquals("Future Game needs Controller+ 9.9.9 or newer. You have 0.1.8.", UpdatePrompt.message("Future Game", "9.9.9", "0.1.8"))
    // No valid minimum (or none at all): a plain sentence, never the server's words.
    assertEquals("This game needs a newer Controller+. You have 0.1.8.", UpdatePrompt.message(null, "nine", "0.1.8"))
    assertEquals("This game needs a newer Controller+. You have 0.1.8.", UpdatePrompt.message("\u202E\u200B", null, "0.1.8"))
    // The update page is Controller+'s own, never one a server sent.
    assertEquals("https://controller.plus/update?platform=android", UpdatePrompt.URL)
  }

  @Test fun serverTextIsPlainAndShort() {
    // Bidi overrides, zero-width and other format characters, and controls are dropped.
    assertEquals("evil game", Plain.text("\u202Eevil\u200B game\u0007", "x", 40))
    // Line and paragraph separators, newlines and runs of whitespace become one space; ends are trimmed.
    assertEquals("Line one two three", Plain.text("  Line\none\u2028two\u2029\t\u00A0 three \n", "x", 40))
    // At most two combining marks stay on a letter, and none without one.
    assertEquals("e\u0301\u0302x", Plain.text("e\u0301\u0302\u0303\u0304\u0305x", "x", 40))
    assertEquals("ab", Plain.text("\u0301ab", "x", 40))
    assertEquals("a b", Plain.text("a \u0301b", "x", 40))
    // Cut at 40 code points, never inside a character (an emoji is two UTF-16 units).
    val emoji = "\uD83C\uDFAE"
    assertEquals("A".repeat(39) + emoji, Plain.text("A".repeat(39) + emoji + "BBB", "x", 40))
    assertEquals("A".repeat(40), Plain.text("A".repeat(40) + emoji, "x", 40))
    assertEquals(40, Plain.text("A".repeat(90), "x", 40).length)
    // A space is never left at the end of a cut.
    assertEquals("A".repeat(39), Plain.text("A".repeat(39) + " B", "x", 40))
    // A lone surrogate is dropped; nothing left gives the fallback.
    assertEquals("ok", Plain.text("o\uD800k", "x", 40))
    assertEquals("This game", UpdatePrompt.plain("\u200B\u200E\u2028", "This game"))
  }

  @Test fun testLabAndPreLaunchRunsSendNothing() {
    // Release builds on Firebase Test Lab (where Play's pre-launch report runs) are test runs.
    assertTrue(CaptureRun.of(debug = false, extras = emptySet(), testLab = "true", monkey = false, harness = false))
    assertFalse(CaptureRun.of(debug = false, extras = emptySet(), testLab = null, monkey = false, harness = false))
    assertFalse(CaptureRun.of(debug = false, extras = emptySet(), testLab = "false", monkey = false, harness = false))
    // Debug entry points count only in debug builds (release cannot receive them).
    assertTrue(CaptureRun.of(debug = true, extras = setOf("join"), testLab = null, monkey = false, harness = false))
    assertFalse(CaptureRun.of(debug = false, extras = setOf("join"), testLab = null, monkey = false, harness = false))
    for (key in listOf("practice", "practice-game", "practice-bot", "practice-result")) {
      assertTrue(CaptureRun.of(debug = true, extras = setOf(key), testLab = null, monkey = false, harness = false))
    }
    // Pictures of a game's own buttons and its open list, without a game.
    assertTrue(CaptureRun.of(debug = true, extras = setOf("mode", "demo"), testLab = null, monkey = false, harness = false))
    assertTrue(CaptureRun.of(debug = true, extras = setOf("demo"), testLab = null, monkey = false, harness = false))
    assertFalse(CaptureRun.of(debug = false, extras = setOf("demo"), testLab = null, monkey = false, harness = false))
    assertFalse(CaptureRun.of(debug = true, extras = setOf("android.intent.extra.REFERRER"), testLab = null, monkey = false, harness = false))
    assertTrue(CaptureRun.of(debug = false, extras = emptySet(), testLab = null, monkey = true, harness = false))
    assertTrue(CaptureRun.of(debug = false, extras = emptySet(), testLab = null, monkey = false, harness = true))
  }

  @Test fun networkKindsFollowTheDefaultNetwork() {
    assertEquals("unknown", NetworkKind.of(connected = false, wifi = true, ethernet = false, cellular = false))
    assertEquals("wifi", NetworkKind.of(connected = true, wifi = true, ethernet = false, cellular = false))
    assertEquals("ethernet", NetworkKind.of(connected = true, wifi = false, ethernet = true, cellular = false))
    assertEquals("cellular", NetworkKind.of(connected = true, wifi = false, ethernet = false, cellular = true))
    // Wi-Fi wins when both are reported (the faster path is in use), and anything else is "other".
    assertEquals("wifi", NetworkKind.of(connected = true, wifi = true, ethernet = false, cellular = true))
    assertEquals("other", NetworkKind.of(connected = true, wifi = false, ethernet = false, cellular = false))
  }

  private fun event(i: Int) = JSONObject().put("n", "app_open").put("t", i)
  private fun times(q: EventQueue) = q.next().events.map { JSONObject(it).getInt("t") }

  @Test fun theQueueKeepsTheNewest300AndSendsFifty() {
    val q = EventQueue()
    repeat(305) { q.add(event(it)) }
    assertEquals(300, q.size)
    val batch = q.next()
    assertEquals(50, batch.events.size)
    assertEquals(5, JSONObject(batch.events.first()).getInt("t"))
  }

  @Test fun aBatchIsDoneOnlyWhenTheServerAnsweredIt() {
    val q = EventQueue()
    repeat(60) { q.add(event(it)) }
    val sent = q.next()
    // Offline (0), a server error or a rate limit: kept for the next try.
    for (status in listOf(0, 500, 503, 429, 401)) {
      assertFalse(q.done(sent, status))
      assertEquals(60, q.size)
    }
    // Accepted, or refused as invalid or too large: gone either way.
    assertTrue(q.done(sent, 202))
    assertEquals(10, q.size)
    assertEquals(50, times(q).first())
    assertTrue(q.done(q.next(), 400))
    assertTrue(q.isEmpty())
    q.add(event(1))
    assertTrue(q.done(q.next(), 413))
    assertTrue(q.isEmpty())
  }

  @Test fun anAnswerNeverDropsEventsAddedAfterAClear() {
    // A batch is in flight, Usage data goes off (the queue is cleared) and on again, and new
    // events arrive: the answer to the old batch must not take them.
    val q = EventQueue()
    repeat(50) { q.add(event(it)) }
    val inFlight = q.next()
    q.clear()
    repeat(3) { q.add(event(100 + it)) }
    assertTrue(q.done(inFlight, 202))
    assertEquals(listOf(100, 101, 102), times(q))
  }

  @Test fun anAnswerNeverDropsEventsThatPushedTheBatchOut() {
    // The queue is full while a batch is in flight: new events push the oldest (sent) ones out,
    // and the answer removes only what is left of that batch, never the unsent events.
    val q = EventQueue(max = 60, batch = 50)
    repeat(60) { q.add(event(it)) }
    val inFlight = q.next()
    repeat(20) { q.add(event(1000 + it)) }
    assertEquals(60, q.size)
    assertTrue(q.done(inFlight, 202))
    assertEquals(30, q.size)
    assertEquals((50 until 60).toList() + (1000 until 1020).toList(), times(q))
  }

  @Test fun theQueueSurvivesARestart() {
    val q = EventQueue()
    q.add(JSONObject().put("n", "qr_scan").put("t", 1))
    q.add(JSONObject().put("n", "practice_start").put("t", 2).put("p", JSONObject().put("mode", "wheel")))
    val restored = EventQueue()
    restored.load(q.save())
    assertEquals(2, restored.size)
    assertEquals("wheel", JSONObject(restored.next().events[1]).getJSONObject("p").getString("mode"))
    // What is sent is only the event itself (no queue bookkeeping).
    assertEquals(setOf("n", "t"), JSONObject(restored.next().events[0]).keys().asSequence().toSet())
    // Anything unreadable starts empty instead of failing.
    restored.load("not json")
    assertTrue(restored.isEmpty())
    restored.load(null)
    assertTrue(restored.isEmpty())
  }

  @Test fun theReferrerKeepsCampaignLabelsAndDropsIdentifiers() {
    val raw = "utm_source=google&utm_medium=cpc&utm_campaign=launch%20week&utm_content=wheel+video&utm_term=racing%2Bwheel&gclid=Cj0KCQ&other=x"
    assertEquals(
      mapOf("source" to "google", "medium" to "cpc", "campaign" to "launch week", "content" to "wheel video", "term" to "racing+wheel"),
      Referrer.parse(raw),
    )
    // Website visitor IDs and all ad-platform click IDs are ignored.
    assertEquals(
      mapOf("source" to "tiktok"),
      Referrer.parse("utm_source=tiktok&cpv=vabc123def456&ttclid=E.C.P.123&fbclid=ignored-second"),
    )
    // The referrer text itself is never kept: anything else in it (an email, another site's token) is dropped.
    val stuffed = Referrer.parse("utm_source=newsletter&email=ada%40example.com&token=abc123")
    assertEquals(mapOf("source" to "newsletter"), stuffed)
    assertTrue(Referrer.parse("email=ada%40example.com").isEmpty())
  }

  @Test fun anOrganicOrEncodedReferrerParses() {
    assertEquals(mapOf("source" to "google-play", "medium" to "organic"), Referrer.parse("utm_source=google-play&utm_medium=organic"))
    // Encoded as a whole, it is decoded once.
    assertEquals(mapOf("source" to "ads", "medium" to "cpc"), Referrer.parse("utm_source%3Dads%26utm_medium%3Dcpc"))
    assertTrue(Referrer.parse(null).isEmpty())
    assertTrue(Referrer.parse("  ").isEmpty())
    // Malformed pairs are skipped, the first value wins, values are plain text cut to what the server keeps.
    val odd = Referrer.parse("utm_source&=x&utm_source=a&utm_source=b&utm_campaign=" + "c".repeat(400) + "&utm_term=%E2%80%AEspring%0Asale")
    assertEquals("a", odd["source"])
    assertEquals(256, odd["campaign"]!!.length)
    assertEquals("spring sale", odd["term"])
  }

  @Test fun minutesKeepTheirProgressAcrossAPause() {
    var now = 0L
    val m = MinuteMeter(120_000) { now }
    m.resume()
    now = 90_000
    m.pause()
    // Suspended for a long time: nothing counts, nothing is lost.
    now = 10_000_000
    assertEquals(30_000, m.untilDue())
    m.resume()
    now += 30_000
    assertEquals(0, m.untilDue())
    // Reported a little late: the extra carries into the next period.
    now += 5_000
    m.reported()
    assertEquals(115_000, m.untilDue())
  }

  @Test fun aPurchaseIsRecordedOnceAndARestoreNever() {
    val t0 = 1_700_000_000_000L
    // Bought after this phone opened the purchase screen.
    assertTrue(Purchases.isNewPurchase("a", t0 + 5_000, emptySet(), emptySet(), t0))
    // Seen pending first, completed later while the app was closed.
    assertTrue(Purchases.isNewPurchase("b", t0 - 86_400_000, emptySet(), setOf("b"), 0))
    // Already recorded: never twice.
    assertFalse(Purchases.isNewPurchase("a", t0 + 5_000, setOf("a"), emptySet(), t0))
    // A restore of an earlier purchase (on a new phone, or before this purchase screen) is not a sale.
    assertFalse(Purchases.isNewPurchase("c", t0 - 86_400_000, emptySet(), emptySet(), 0))
    assertFalse(Purchases.isNewPurchase("c", t0 - 86_400_000, emptySet(), emptySet(), t0))
  }
}
