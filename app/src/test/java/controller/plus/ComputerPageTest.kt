package controller.plus

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** WEBSITE / APP's page, the way from this phone to a game on a computer (30 Dec 2026). */
class ComputerPageTest {
  private val screens = listOf(568f to 320f, 640f to 360f, 844f to 390f, 932f to 430f, 720f to 700f, 1280f to 800f, 320f to 568f, 360f to 640f, 412f to 915f, 700f to 720f, 800f to 1280f)
  private fun name(w: Float, h: Float) = "${w.toInt()} x ${h.toInt()}"

  @Test fun everyPartIsOnTheBodyAndNothingOverlaps() {
    for ((w, h) in screens) for (safe in listOf(0f, 30f)) {
      val g = ComputerPage.of(w, h, if (w > h) safe else 0f, if (w > h) 0f else safe, 0f, if (w > h) 0f else safe); val at = name(w, h)
      assertTrue("$at: black all round the body", g.body.left >= 12 && g.body.top >= 12 && g.body.right <= w - 12 + .01f && g.body.bottom <= h - 12 + .01f)
      val parts = listOf("words" to g.header, "picture" to g.picture) + g.keys.mapIndexed { i, k -> "key $i" to k }
      for ((name, b) in parts) assertTrue("$at: $name inside the body", b.left >= g.body.left + 14 && b.right <= g.body.right - 14 && b.top >= g.body.top + 14 && b.bottom <= g.body.bottom - 27.9f)
      for (i in parts.indices) for (j in i + 1 until parts.size) {
        val (an, a) = parts[i]; val (bn, b) = parts[j]
        assertFalse("$at: $an overlaps $bn", a.left < b.right - .01f && b.left < a.right - .01f && a.top < b.bottom - .01f && b.top < a.bottom - .01f)
      }
      for (key in g.keys) assertTrue("$at: a key of ${key.width()} x ${key.height()}", key.height() >= 44f - .01f && key.width() >= 130f)
      assertEquals("$at: the keys end with the picture", if (w > h * 1.1f) g.picture.bottom else g.keys.last().bottom, g.keys.last().bottom, .01f)
    }
  }

  /** The smallest letters under the picture stay readable: at least 7.5 dp high on every phone. */
  @Test fun theDrawingIsLargeEnoughToRead() {
    for ((w, h) in screens) for (density in listOf(2f, 2.625f, 3f)) {
      val g = ComputerPage.of(w, h); val room = ComputerWay.RIM * 2
      val iw = (g.picture.width() - room) * density; val ih = (g.picture.height() - room) * density
      val tall = ih * ComputerWay.WIDE >= iw * (ComputerWay.WIDE_ROWS + ComputerWay.TALL) / 2
      val unit = kotlin.math.floor(minOf(iw / ComputerWay.WIDE, ih / if (tall) ComputerWay.TALL else ComputerWay.WIDE_ROWS)) / density
      assertTrue("${name(w, h)} at $density: ${unit * if (tall) 6.4f else 4.2f}", unit * (if (tall) 6.4f else 4.2f) >= 7.5f)
      if (h > w) assertTrue("${name(w, h)}: upright, the steps stand under each other", tall || h / w < 1.1f)
    }
  }

  /** WEBSITE / APP opens it from the menu, the console and the scanner. */
  @Test fun everyWayToAComputerOpensThePage() {
    val main = File("src/main/java/controller/plus/MainActivity.kt").readText()
    assertTrue(main.contains("pad.onWebsite = { showComputer() }"))
    assertTrue(Regex("key = \"Website / app\".*showComputer\\(\\)").containsMatchIn(main))
    assertTrue("over the camera, and back to it", main.contains("({ back -> showComputer(back) })"))
    val close = main.substringAfter("private fun closePractice(").substringBefore("private fun stopPractice(")
    assertTrue(close.contains("stopPractice()") && !close.contains("showComputer()"))
    val page = main.substringAfter("private fun showComputer(").substringBefore("\n  }\n")
    assertEquals("the page's own two events", 2, Regex("DesktopLink\\.(share|open)\\(this, \"computer\"\\)").findAll(page).count())
    assertEquals(listOf("SEND LINK", "SCAN QR", "OPEN ON PHONE", "CLOSE"), Regex("Action\\(tr\\(\"([^\"]+)\"\\)").findAll(page).map { it.groupValues[1] }.toList())
    assertTrue("computer" in VisitLog.SCREENS && "computer" in PerfScreen.ALL)
  }
}
