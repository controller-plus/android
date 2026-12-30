package controller.plus

import android.content.Context
import android.content.ContextWrapper
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Settings › Crash reports (Kaan, 21 Dec 2026: off by default). The app health records start off
 * on every install, upgrades included, and are sent only after the player turns them on. Turning
 * them off deletes the ones not sent yet; Usage data off turns them off until the player turns
 * them on again. Product events keep following Usage data alone. The row's words are in every
 * catalog and fit the menu's glass in every language the pixel face draws (the other languages'
 * fit is drawn for real in the iOS CrashReportsTests, with the same words and menu proportions).
 */
class CrashReportsTest {
  private val prefs = MemoryPreferences()
  private val dir: File = java.nio.file.Files.createTempDirectory("crash-reports-test").toFile()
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
  private fun drain() { io.submit {}.get(3, TimeUnit.SECONDS) }
  private fun events(text: String): List<JSONObject> {
    val q = JSONObject(text).getJSONArray("q")
    return (0 until q.length()).map { q.getJSONObject(it).getJSONObject("e") }
  }
  private fun saved() = if (queueFile.isFile) events(queueFile.readText()) else emptyList()
  private fun inQueue() = events(queue.save())
  private fun names(events: List<JSONObject>) = events.map { it.getString("n") }
  private fun health(events: List<JSONObject>) = names(events).filter { it.startsWith("perf_") }
  private fun forget() {
    set("prefs", null); set("app", null); set("install", ""); set("sending", false); set("store", null); set("healthOn", false)
    (field("backoff").get(Analytics) as Backoff).reset()
    queue.clear()
  }
  /** The same install launched again: what [Analytics.start] reads back. */
  private fun relaunch() { drain(); forget(); Analytics.start(context, false); drain() }
  private val link = mapOf("route" to "local", "samples" to 1, "totalMs" to 40, "maxMs" to 40, "slow" to 0)
  /** A 1.21 install's queue file: Usage data on and health records waiting under it. */
  private val older = """{"v":2,"q":[{"a":"1.21.0","e":{"n":"join","t":1}},""" +
    """{"a":"1.21.0","e":{"n":"perf_link","t":2,"p":{"route":"local","samples":3,"rid":"oldrecord1"}}},""" +
    """{"a":"1.21.0","e":{"n":"perf_exit","t":3,"p":{"cause":"crash","count":1,"rid":"oldrecord2"}}}]}"""

  @Before fun prepare() {
    drain()
    forget()
    set("endpoint", "http://127.0.0.1:49986/api/events")
    queueFile.delete()
    prefs.edit().putString("install", "a".repeat(32)).putBoolean("referrer.done", true).apply()
  }
  @After fun cleanup() {
    Analytics.onActiveChanged = null
    Analytics.enabled = false
    drain()
    forget()
    set("endpoint", null)
    L10n.use(L10n.ENGLISH)
    dir.deleteRecursively()
  }

  @Test fun crashReportsStartOffOnANewInstallAndAfterAnUpgrade() {
    queueFile.parentFile!!.mkdirs()
    queueFile.writeText(older)
    // An even older release kept its queue in preferences.
    prefs.edit().putString("queue", """[{"n":"perf_visit","t":4,"p":{"activeMs":5000,"reason":"background"}}]""").apply()
    Analytics.start(context, false)
    drain()
    assertTrue("Usage data keeps its own default", Analytics.enabled)
    assertFalse(Analytics.health)
    assertFalse(Analytics.healthActive)
    assertFalse("nothing is saved until the player chooses", prefs.contains("health"))
    assertEquals(listOf("join", "app_open"), names(inQueue()))
    assertEquals("deleted on the phone too, before anything can be sent", emptyList<String>(), health(saved()))
    assertTrue(names(saved()).contains("join"))
    Analytics.perf("perf_frames", mapOf("frames" to 100, "late" to 3))
    Analytics.perf("perf_link", link)
    Analytics.track("join")
    drain()
    assertEquals(emptyList<String>(), health(inQueue()))
    assertEquals("product events are recorded as before", "join", names(inQueue()).last())
    // Control: the same queue with Crash reports on keeps its records.
    queueFile.writeText(older)
    prefs.edit().putBoolean("health", true).apply()
    relaunch()
    assertTrue(Analytics.health)
    assertEquals(listOf("perf_link", "perf_exit"), health(inQueue()))
  }

  @Test fun turningCrashReportsOnSendsHealthRecordsFromThatMomentOn() {
    // Its own fixed port: AnalyticsPrivacyTest, which can run beside this class, listens on 49989.
    set("endpoint", "http://127.0.0.1:49987/api/events")
    ServerSocket().use { server ->
      server.reuseAddress = true
      server.bind(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 49987))
      server.soTimeout = 3000
      Analytics.start(context, false)
      Analytics.perf("perf_link", link)
      drain()
      assertEquals(emptyList<String>(), health(inQueue()))
      val before = System.currentTimeMillis()
      Analytics.health = true
      assertTrue(Analytics.health)
      assertTrue(Analytics.healthActive)
      assertTrue(prefs.getBoolean("health", false))
      assertTrue("exits from before the switch are never reported", prefs.getLong(ProcessHealth.CUTOFF, 0) >= before)
      Analytics.perf("perf_link", mapOf("route" to "relay", "samples" to 3, "totalMs" to 120, "maxMs" to 60, "slow" to 0))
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
        val sent = JSONObject(String(chars)).getJSONArray("events")
        val batch = (0 until sent.length()).map { sent.getJSONObject(it) }
        assertEquals(listOf("perf_link"), health(batch))
        assertEquals("relay", batch.first { it.getString("n") == "perf_link" }.getJSONObject("p").getString("route"))
        socket.getOutputStream().write("HTTP/1.1 202 Accepted\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        socket.getOutputStream().flush()
      }
    }
    drain()
    relaunch()
    assertTrue("the choice is kept", Analytics.health)
  }

  @Test fun turningCrashReportsOffDeletesTheHealthRecordsNotSentYet() {
    Analytics.start(context, false)
    Analytics.health = true
    // Nothing leaves the phone in this test: a send is always already running.
    set("sending", true)
    Analytics.perf("perf_link", link)
    Analytics.track("join")
    Analytics.background()
    drain()
    assertEquals(listOf("perf_link"), health(saved()))
    Analytics.health = false
    drain()
    assertFalse(Analytics.health)
    assertFalse(Analytics.healthActive)
    assertFalse(prefs.getBoolean("health", true))
    assertEquals(emptyList<String>(), health(inQueue()))
    assertEquals("the other events stay", "join", names(inQueue()).last())
    assertEquals("deleted on the phone too", emptyList<String>(), health(saved()))
    assertTrue(names(saved()).contains("join"))
    Analytics.perf("perf_visit", mapOf("activeMs" to 5000, "reason" to "background"))
    drain()
    assertEquals("nothing is recorded any more", emptyList<String>(), health(inQueue()))
    relaunch()
    assertFalse(Analytics.health)
    assertEquals(emptyList<String>(), health(inQueue()))
  }

  @Test fun usageDataOffTurnsCrashReportsOffUntilThePlayerTurnsThemOnAgain() {
    Analytics.start(context, false)
    var changes = 0
    Analytics.onActiveChanged = { changes++ }
    Analytics.health = true
    assertTrue(Analytics.healthActive)
    Analytics.enabled = false
    assertFalse(Analytics.health)
    assertFalse(Analytics.healthActive)
    assertFalse(prefs.getBoolean("health", true))
    Analytics.health = true
    assertFalse("it cannot be turned on without Usage data", Analytics.health)
    assertFalse(prefs.getBoolean("health", true))
    Analytics.enabled = true
    assertFalse("Usage data back on leaves it off", Analytics.health)
    relaunch()
    assertFalse(Analytics.health)
    Analytics.health = true
    assertTrue(Analytics.health)
    // The collectors hear each change once: on, Usage data off, Usage data on, on.
    assertEquals(4, changes)
  }

  private val folder = File("src/main/assets/Localization")
  private fun catalogs() = folder.listFiles()!!.filter { it.name.startsWith("cp-") && it.name.endsWith(".json") }.sortedBy { it.name }
  private val words = listOf("Crash reports", "Crashes, launch time, smoothness and connection speed. Needs Usage data.",
    "Off unless you turn it on. Sends crash reports, launch time, smoothness and connection speed with the random install ID, so problems can be found and fixed. Needs Usage data. Turning it off deletes reports not yet sent.",
    "Turn on Usage data first", "A random ID links usage, purchases and install source.",
    "A random install ID links app activity, purchases and install sources. Turn this off to stop sending reports.")

  @Test fun everyCatalogHasTheCrashReportsWords() {
    val gone = listOf("A random ID links usage, purchases, install source, crashes and performance.",
      "A random install ID links app activity, purchases, install sources, crash reports and performance data. Turn this off to stop sending reports.")
    assertEquals(60, catalogs().size)
    for (file in catalogs()) {
      val catalog = JSONObject(file.readText())
      for (key in words) assertTrue("${file.name}: $key", catalog.optString(key).isNotBlank())
      for (key in gone) assertFalse("${file.name}: $key", catalog.has(key))
      assertNotEquals(file.name, catalog.getString("Usage data"), catalog.getString("Crash reports"))
    }
    // The app and its guide use exactly these words.
    val source = File("src/main/java/controller/plus/MainActivity.kt").readText() + File("src/main/java/controller/plus/SettingsGuide.kt").readText()
    for (key in words) assertTrue(key, source.contains("\"$key\""))
  }

  /** Where the console's glass draws a menu, in dp, as ControllerPad lays it out (LCDScreen.drawMenu). */
  private class MenuGlass(w: Float, h: Float, side: Float, bottom: Float) {
    val width: Float; val height: Float
    init {
      val fit = ScreenFit.fitting(w, h, left = side, right = side, bottom = bottom)
      val lcd = PadLayout.console(fit).lcd
      width = (lcd.width() - 24) * fit.scale; height = (lcd.height() - 24) * fit.scale
    }
    val line = min(50f, height / 7.6f)
    val pad = max(6f, width * .025f)
    val size = min(line * .52f, (width - pad * 2) / 17)
  }
  // The smallest phones of GeometryChecks held on their side, and phones held upright.
  private val screens = listOf(
    MenuGlass(667f, 375f, 0f, 0f), MenuGlass(800f, 360f, 0f, 0f), MenuGlass(844f, 390f, 47f, 21f),
    MenuGlass(360f, 640f, 0f, 48f), MenuGlass(412f, 915f, 0f, 48f),
  )

  /** A way to measure the glass's type: width of a string at a size, and its line heights. */
  private interface Measure {
    fun width(s: String, size: Float, bold: Boolean): Float
    /** Paint.fontSpacing / size, and the height of one StaticLayout line / size. */
    fun spacing(bold: Boolean): Float
    fun line(bold: Boolean): Float
  }

  /** The row's name on one line beside its value, narrowed no more than the menu's other rows;
   *  its help whole within the help lines (it is clipped past the smallest size); the message for
   *  Usage data off on one page. */
  private fun checkFit(tag: String, m: Measure, report: MutableList<String>, problems: MutableList<String>) {
    fun assertTrue(what: String, ok: Boolean) { if (!ok) problems += what }
    fun assertEquals(what: String, expected: Int, actual: Int) { if (expected != actual) problems += what }
    val n = "30 "
    val value = listOf(tr("On"), tr("Off")).map { "‹ ${L10n.upper(it)} ›" }
    for (g in screens) {
      val at = "$tag ${g.width.toInt()}x${g.height.toInt()}"
      val right = g.width - g.pad - 10; val room = right - g.pad; val gap = 8f
      val vw = min(value.maxOf { m.width(it, g.size * .92f, false) } + 2, (room - gap) * .44f)
      fun fit(title: String) = WrappedText.fit(n + L10n.upper(tr(title)), room - vw - gap, g.line * 1.2f / max(1.2f, m.spacing(true)), g.size, maxLines = 1) { s, size -> m.width(s, size, true) }
      // A long name is narrowed once it is at its smallest size, as the menu's other rows already
      // are in some languages on small phones: the new row is never narrowed more than the
      // narrowest row the menu already shows in that language.
      val shown = SettingsGuide.sections.flatMap { it.items.map { item -> item.first } }.filter { ',' !in it && it != "Crash reports" }
      val narrowest = shown.minOf { fit(it).scaleX }
      for (title in listOf("Usage data", "Crash reports")) {
        val f = fit(title)
        assertTrue("$at $title: ${f.lines} at ${f.size} narrowed to ${f.scaleX}, the menu's narrowest row $narrowest", f.lines.size == 1 && f.scaleX >= narrowest - .001f)
        report += "$at $title size %.2f width %.2f (narrowest row %.2f)".format(f.size / g.size, f.scaleX, narrowest)
      }
      for (help in listOf("A random ID links usage, purchases and install source.", "Crashes, launch time, smoothness and connection speed. Needs Usage data.")) {
        val shown = L10n.upper(tr(help)); val width = g.width - g.pad * 2; val height = g.line * 1.12f
        var size = g.size * .78f
        fun tall(s: Float) = NoticePages.wrap(shown, width) { m.width(it, s, false) }.size * m.line(false) * s
        while (tall(size) > height + .5f && size > g.size * .45f) size -= .5f
        assertTrue("$at help is clipped: $shown", tall(size) <= height + .5f)
        report += "$at help %.2f".format(size / (g.size * .78f))
      }
      // The longest sentences of the menu, at the smallest letters the display goes down to (LCDScreen.drawMenu).
      val least = generateSequence(g.size * .78f) { it - .5f }.first { it <= g.size * .45f }
      for (help in (MenuGroup.entries.map { it.help } + VolumeKeys.HELP +
          "Stays: it holds where you leave it, so your right thumb is free. Returns: it goes back to zero when you let go, and the buttons move to your left thumb.").map(::tr)) {
        val lines = NoticePages.wrap(L10n.upper(help), g.width - g.pad * 2) { m.width(it, least, false) }.size
        assertTrue("$at help is clipped: $help", lines * m.line(false) * least <= g.line * 1.12f + .5f)
      }
      // NoticeGlass: the message fills the glass under its header, at its readable size.
      val area = Pair(g.width - 10, g.height - 10); val header = min(12f, max(9f, area.second * .18f))
      val body = Pair(area.first, area.second - header); val size = min(14f, max(10f, body.second * .22f))
      val pages = NoticePages.paginate(L10n.upper(tr("Turn on Usage data first")), body.first, max(1, floor(body.second / (size * 1.2f)).toInt())) { m.width(it, size, true) }
      assertEquals("$at message $pages", 1, pages.size)
    }
  }

  private fun shipped(tag: String, coverage: PixelCoverage) = if (tag == "en") L10n.ENGLISH else L10n.parse(tag, File(folder, "cp-$tag.json").readText(), coverage)
  private fun tags() = listOf("en") + catalogs().map { it.name.removePrefix("cp-").removeSuffix(".json") }
  private fun coverage() = PixelCoverage(PixelCoverage.cmap(File("src/main/assets/fonts/Silkscreen-Regular.ttf").readBytes())
    .intersect(PixelCoverage.cmap(File("src/main/assets/fonts/Silkscreen-Bold.ttf").readBytes())))

  /** Languages drawn in the pixel face, measured with the face's own files. */
  @Test fun crashReportsWordsFitTheGlassInThePixelFace() {
    val plain = FaceMetrics(File("src/main/assets/fonts/Silkscreen-Regular.ttf").readBytes())
    val heavy = FaceMetrics(File("src/main/assets/fonts/Silkscreen-Bold.ttf").readBytes())
    val m = object : Measure {
      override fun width(s: String, size: Float, bold: Boolean) = (if (bold) heavy else plain).width(s, size)
      override fun spacing(bold: Boolean) = (if (bold) heavy else plain).spacing
      override fun line(bold: Boolean) = (if (bold) heavy else plain).line
    }
    val coverage = coverage(); val report = mutableListOf<String>(); val problems = mutableListOf<String>(); var count = 0
    for (tag in tags()) {
      val catalog = shipped(tag, coverage)
      if (!catalog.pixelSafe) continue
      L10n.use(catalog); checkFit(tag, m, report, problems); count++
    }
    println("CRASH REPORTS FIT pixel face, $count languages\n" + report.joinToString("\n") + "\nPROBLEMS\n" + problems.joinToString("\n"))
    assertEquals("Every shipped language uses the LCD font", 61, count)
    assertEquals(emptyList<String>(), problems)
  }
}

/** A TrueType face's own advance widths and line metrics (cmap format 4, hmtx, hhea). */
internal class FaceMetrics(private val font: ByteArray) {
  private val b = java.nio.ByteBuffer.wrap(font)
  private fun u16(at: Int) = b.getShort(at).toInt() and 0xFFFF
  private fun s16(at: Int) = b.getShort(at).toInt()
  private fun table(tag: String): Int {
    for (i in 0 until u16(4)) { val rec = 12 + 16 * i; if (String(font, rec, 4, Charsets.US_ASCII) == tag) return b.getInt(rec + 8) }
    error("no $tag table")
  }
  private val unitsPerEm = u16(table("head") + 18)
  private val hhea = table("hhea")
  private val metrics = u16(hhea + 34)
  private val hmtx = table("hmtx")
  /** One line without padding (ascent and descent), and Paint.fontSpacing (with the gap), per unit of size. */
  val line = (s16(hhea + 4) - s16(hhea + 6)).toFloat() / unitsPerEm
  val spacing = (s16(hhea + 4) - s16(hhea + 6) + s16(hhea + 8)).toFloat() / unitsPerEm
  private val glyphs = HashMap<Int, Int>()
  init {
    val cmap = table("cmap")
    val sub = (0 until u16(cmap + 2)).map { cmap + 4 + 8 * it }.first { u16(it) == 3 && u16(it + 2) == 1 }.let { cmap + b.getInt(it + 4) }
    check(u16(sub) == 4)
    val segments = u16(sub + 6) / 2
    val ends = sub + 14; val starts = ends + 2 * segments + 2; val deltas = starts + 2 * segments; val offsets = deltas + 2 * segments
    for (s in 0 until segments) {
      val start = u16(starts + 2 * s); val end = u16(ends + 2 * s); val delta = u16(deltas + 2 * s); val offset = u16(offsets + 2 * s)
      if (start == 0xFFFF) continue
      for (c in start..end) {
        val g = if (offset == 0) (c + delta) and 0xFFFF else u16(offsets + 2 * s + offset + 2 * (c - start)).let { if (it == 0) 0 else (it + delta) and 0xFFFF }
        if (g != 0) glyphs[c] = g
      }
    }
  }
  fun width(s: String, size: Float) = s.codePoints().toArray().sumOf { c -> u16(hmtx + 4 * minOf(glyphs[c] ?: 0, metrics - 1)) } * size / unitsPerEm
}
