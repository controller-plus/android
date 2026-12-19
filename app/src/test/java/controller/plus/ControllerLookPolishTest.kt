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
}
