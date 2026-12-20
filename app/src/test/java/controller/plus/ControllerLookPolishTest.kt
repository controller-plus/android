package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ControllerLookPolishTest {
  private val views = JSONObject(File("src/androidTest/assets/controller-look-polish-views.json").readText())
  private val keyboard = SurfaceKeyboard(JSONObject(File("src/main/assets/surfaces/keyboards.json").readText()))
  private val profiles = listOf(320f to 568f, 390f to 844f, 430f to 932f, 768f to 1024f)
  @Test fun actualDemoKeysKeepTheirShapesAtEveryPhoneAndTabletSize() {
    for ((pw, ph) in profiles) for ((w, h) in listOf(pw to ph, ph to pw)) for (game in listOf("ink-heist", "signal-vault")) {
      val surface = GameSurfaceModel.normalizeSurface(views.getJSONObject(game).getJSONObject("surface"))!!
      val original = surface.toString()
      val fit = ScreenFit.fitting(w, h)
      val layout = GameSurfaceModel.layoutSurface(surface, fit)
      for (p in layout.parts) {
        assertTrue("$game $w x $h ${p.rect}", p.rect.w > 0 && p.rect.h > 0)
        val keys = when (p.node.optString("type")) {
          "keys" -> GameSurfaceModel.keyGrid(p.node, p.rect).map { it.rect }
          "keyboard" -> keyboard.boardKeys(keyboard.boardRows(p.node, "en", false, "letters", "en"), p.rect).map { it.rect }
          else -> emptyList()
        }
        for (key in keys) {
          assertTrue("Stretched $game $w x $h $key", key.h / key.w < 1.8)
          assertTrue(key.w > 0 && key.h > 0)
          assertTrue(key.x >= p.rect.x && key.y >= p.rect.y && key.x + key.w <= p.rect.x + p.rect.w + .01 && key.y + key.h <= p.rect.y + p.rect.h + .01)
        }
      }
      assertEquals("Layout must not rewrite events or paths", original, surface.toString())
      if (game == "signal-vault" && h > w * 1.15f) {
        val action = layout.parts.first { it.node.objects("keys").any { k -> k.optString("id") == "open" } }
        val digits = layout.parts.first { it.node.objects("keys").any { k -> k.optString("id") == "d1" } }
        assertTrue("OPEN belongs below the portrait grids", action.rect.y >= digits.rect.y + digits.rect.h)
      }
    }
  }
  @Test fun everyBundledKeyboardRetainsKeyProportionsInTallAndWideSlots() {
    for (id in keyboard.ids) for (charset in listOf("letters", "text", "digits")) {
      val node = JSONObject().put("language", id).put("charset", charset)
      for (box in listOf(GameSurfaceModel.Box(0f, 0f, 892f, 2200f), GameSurfaceModel.Box(0f, 0f, 892f, 290f))) {
        val board = keyboard.boardRows(node, id, false, "letters", id)
        val keys = keyboard.boardKeys(board, box).filter { it.key.kind != "gap" }
        keys.forEach { assertTrue("$id $charset ${it.rect}", it.rect.h / it.rect.w <= 1.301f) }
      }
    }
  }
  @Test fun noticePagesKeepEveryWordWithoutShrinkingOrNarrowingType() {
    val value = "The game needs every phone to stay open. Match your answer on the LCD, then press the blue key when everyone is ready. Keep the phone connected to this game."
    for (width in listOf(42f, 60f, 88f, 140f, 220f, 500f)) for (rows in 1..5) {
      val pages = NoticePages.paginate(value, width, rows) { it.length * 6f }
      val rendered = pages.flatten().joinToString(" ")
      if (value.split(' ').all { it.length * 6f <= width }) assertEquals(value, rendered)
      else assertEquals(value.filterNot { it.isWhitespace() }, rendered.filterNot { it.isWhitespace() })
      pages.forEach { page -> assertTrue(page.size <= rows); page.forEach { assertTrue(it.length * 6f <= width) } }
    }
    val token = "https://example.invalid/" + "long".repeat(30) + "🎮"
    val pages = NoticePages.paginate(token, 60f, 2) { it.codePointCount(0, it.length) * 6f }
    assertEquals(token, pages.flatten().joinToString(""))
  }
  @Test fun manualPagingWrapsCountsAndRetainsPositionThroughNetworkSamples() {
    val reader = NoticeReader()
    reader.show("one two three four five six seven eight nine ten", "N3")
    reader.layout(55f, 1) { it.length * 6f }
    assertTrue(reader.pages.size > 1); assertFalse(reader.allRead)
    assertTrue(reader.navigation.startsWith("NEXT 1/"))
    assertTrue(reader.advance()); reader.layout(55f, 1) { it.length * 6f }
    assertEquals(1, reader.page)
    reader.show("one two three four five six seven eight nine WWW", "N3")
    reader.layout(55f, 1) { it.length * 6f }; assertEquals(1, reader.page)
    repeat(reader.pages.size) { reader.advance(); reader.layout(55f, 1) { it.length * 6f } }
    assertTrue(reader.allRead)
    reader.show("A different notice", "M3"); reader.layout(55f, 1) { it.length * 6f }; assertEquals(0, reader.page)
    reader.show("Ready", "X1"); reader.layout(200f, 2) { it.length * 6f }
    assertEquals("DETAILS >", reader.navigation); assertFalse(reader.advance())
  }
  @Test fun automaticPagesUseTheSharedTimingAndLeaveTimeForTheLastPage() {
    val reader = NoticeReader()
    reader.show("one two three", "X42")
    fun paint(at: Long) = reader.layout(30f, 1, at) { it.length * 6f }
    paint(100)
    assertEquals(0, reader.page)
    assertEquals(2500L, reader.nextDelay(100))
    paint(2599); assertEquals(0, reader.page)
    paint(2600); assertEquals(1, reader.page); assertFalse(reader.allRead)
    paint(5100); assertEquals(2, reader.page); assertTrue(reader.allRead)
    assertEquals(7600L, reader.readThroughAt)
    paint(7600); assertEquals(0, reader.page)
    reader.pause(); paint(20000); assertEquals(0, reader.page)
    reader.advance(); paint(21000); assertEquals(1, reader.page)
    paint(23499); assertEquals(1, reader.page)
    paint(23500); assertEquals(2, reader.page)
  }
  @Test fun aPageWithMoreAfterItEndsAtASentenceAndNeverLeavesTheLastWordAlone() {
    val measure = { line: String -> line.length * 6f }
    // A sentence ends in the page's second half: the page ends with it.
    assertEquals(listOf(listOf("one two three."), listOf("four five six", "seven")),
      NoticePages.paginate("one two three. four five six seven", 90f, 2, measure))
    // No sentence end: the last word takes the one before it along.
    assertEquals(listOf(listOf("one two three", "four five"), listOf("six seven")),
      NoticePages.paginate("one two three four five six seven", 90f, 2, measure))
    // A word that fills a line by itself still gets its own page.
    assertEquals(listOf(listOf("one"), listOf("two"), listOf("three")), NoticePages.paginate("one two three", 30f, 1, measure))
  }
  @Test fun aLongerTranslationTurnsThePageAtALineEndAndNeverLeavesAWordAlone() {
    // G2 in Turkish on the Remote's LCD: it used to put its last word, BAS., on a page of its own.
    // Measured with the pixel face's own advance widths (it has no kerning), at glass sizes the
    // Remote and the game surfaces use: (body width, rows, type size) in dp.
    val face = Advances(File("src/main/assets/fonts/Silkscreen-Bold.ttf").readBytes())
    L10n.use(L10n.parse("tr", File("src/main/assets/Localization/cp-tr.json").readText()))
    try {
      // What the Remote shows now (the iPhone app's words), and the shorter wording it had before.
      val shipped = L10n.upper(StatusCatalog.lcd(StatusCatalog.of("G2"), remote = true).substringAfter(" · "))
      assertEquals("OYUN YANIT VERMİYOR.\nGERİ DÖNMESİ BEKLENİYOR.\nODADAN ÇIKMAK İÇİN BAĞLANTIYI KES’E BAS.", shipped)
      val before = L10n.upper(tr("Game not responding.\nWaiting for the game.\nDISCONNECT leaves the room."))
      val glasses = listOf(Triple(290f, 3, 10f), Triple(200f, 5, 14f), Triple(230f, 3, 10f), Triple(237f, 3, 10f), Triple(220f, 3, 10.824f), Triple(195f, 5, 14f))
      for (text in listOf(shipped, before)) for ((width, rows, size) in glasses) {
        val pages = NoticePages.paginate(text, width, rows) { face.width(it, size) }
        val words = { s: String -> s.split(' ', '\n').filter { it.isNotEmpty() } }
        assertEquals("$width $rows $size", words(text), pages.flatten().flatMap(words))
        for (page in pages) {
          assertTrue("$width $rows $size: $pages", page.size <= rows && page.flatMap(words).size > 1)
          page.forEach { assertTrue("$it", face.width(it, size) <= width) }
        }
        if (pages.size > 1) assertTrue("$width $rows $size: $pages", pages[0].last().endsWith("."))
      }
    } finally { L10n.use(L10n.ENGLISH) }
  }

  @Test fun theScannersPrintedLineFitsItsStripAndNeverEndsOnAWordAlone() {
    // The line printed above WEBSITE / APP until a computer is saved. On iPhone it is a box that
    // wraps, whose last line was LINUX. alone; here one line on the plastic ran past its strip at
    // its smallest size (Turkish by 34 dp on a 360 dp phone, Polish past the screen). Measured with
    // Nunito's own advance widths, 10% wider for weight 800 (it measures 9 to 10% wider than the
    // file's default weight), across the strip (20 dp high) on phones 320 to 412 dp wide held
    // upright, a phone on its side and a tablet.
    val face = Advances(File("src/main/assets/fonts/Nunito.ttf").readBytes())
    val ink = { s: String, size: Float -> face.width(s, size) * 1.1f }
    val words = { s: String -> s.split(' ', '\u00A0').filter { it.isNotEmpty() } }
    try {
      for (language in listOf("en", "tr", "de", "pl", "fr")) {
        L10n.use(if (language == "en") L10n.ENGLISH else L10n.parse(language, File("src/main/assets/Localization/cp-$language.json").readText()))
        val text = DesktopLink.scannerLine()
        for (width in listOf(256f, 296f, 320f, 329f, 348f, 323f, 466f)) {
          val (lines, size) = ScannerGeometry.printedLine(text, width, 20f, ink)
          val at = "$language $width: $lines $size"
          assertTrue(at, size in 8f..13f && lines.size in 1..2)
          assertEquals(at, words(text), lines.flatMap(words))
          lines.forEach { assertTrue(at, ink(it, size) <= width) }
          if (lines.size == 2) assertTrue(at, size <= 9f && words(lines.last()).size > 1)
        }
      }
      // English keeps its one line on a 360 dp phone, as before; Turkish there takes two, the
      // last ending UYGULAMAYI İNDİR.
      L10n.use(L10n.ENGLISH)
      assertEquals(1, ScannerGeometry.printedLine(DesktopLink.scannerLine(), 296f, 20f, ink).first.size)
      L10n.use(L10n.parse("tr", File("src/main/assets/Localization/cp-tr.json").readText()))
      val turkish = ScannerGeometry.printedLine(DesktopLink.scannerLine(), 296f, 20f, ink).first
      assertEquals(2, turkish.size)
      assertTrue("$turkish", turkish[1].endsWith("uygulamayı\u00A0indir."))
      // No room to break: one line.
      assertNull(ScannerGeometry.halves("Linux.", ink))
    } finally { L10n.use(L10n.ENGLISH) }
  }

  /** A TrueType font's advance widths: its Unicode cmap (format 4) and hmtx tables. */
  private class Advances(private val font: ByteArray) {
    private val b = java.nio.ByteBuffer.wrap(font)
    private fun u16(at: Int) = b.getShort(at).toInt() and 0xFFFF
    private fun table(tag: String): Int {
      for (i in 0 until u16(4)) { val rec = 12 + 16 * i; if (String(font, rec, 4, Charsets.US_ASCII) == tag) return b.getInt(rec + 8) }
      error("no $tag table")
    }
    private val unitsPerEm = u16(table("head") + 18)
    private val metrics = u16(table("hhea") + 34)
    private val hmtx = table("hmtx")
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
}
