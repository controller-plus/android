package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ENTER CODE on every screen the scanner supports, its own keyboard included (dp). */
class JoinCodeLayoutTest {
  private fun inside(outer: ScannerGeometry.Box, inner: ScannerGeometry.Box) =
    inner.left >= outer.left - .01f && inner.top >= outer.top - .01f && inner.right <= outer.right + .01f && inner.bottom <= outer.bottom + .01f
  private fun apart(a: ScannerGeometry.Box, b: ScannerGeometry.Box) =
    a.right <= b.left + .01f || b.right <= a.left + .01f || a.bottom <= b.top + .01f || b.bottom <= a.top + .01f

  /** Phones (small, common, large, 21:9), tablets and an open foldable, both ways round. */
  private val screens = listOf(320f to 568f, 360f to 640f, 360f to 808f, 411f to 731f, 412f to 915f, 411f to 914f, 430f to 932f, 360f to 840f,
    720f to 1280f, 800f to 1280f, 1000f to 1600f, 1024f to 1366f, 673f to 841f, 712f to 1138f).flatMap { (w, h) -> listOf(w to h, h to w) }

  @Test fun everyPartFitsTheScreenAndTheKeyboardCoversNothing() {
    for ((w, h) in screens) {
      val f = JoinCodeLayout.of(w, h)
      val label = "$w x $h"
      assertTrue("$label: the shell is on the screen", f.shell.left >= 0f && f.shell.right <= w + .01f && f.shell.top >= 0f && f.shell.bottom <= h + .01f)
      for ((name, part) in listOf("screen" to f.screen, "keyboard" to f.keyboard, "BACK" to f.back, "JOIN" to f.join))
        assertTrue("$label: $name inside the shell", inside(f.shell, part))
      for ((name, part) in listOf("screen" to f.screen, "BACK" to f.back, "JOIN" to f.join))
        assertTrue("$label: the keyboard never covers the $name", apart(f.keyboard, part))
      assertTrue("$label: screen, BACK and JOIN apart", apart(f.screen, f.back) && apart(f.screen, f.join) && apart(f.back, f.join))
      for (key in listOf(f.back, f.join)) assertTrue("$label: BACK and JOIN at least 44 dp tall", key.height() >= 44f * f.zoom - .01f)
      assertTrue("$label: BACK on the left, JOIN on the right", f.back.left < f.join.left)
      // Every key of the code's keyboard inside its board, apart, large enough to press.
      val keys = CodeKeys.boxes(f.keyboard.width() / f.zoom, f.keyboard.height() / f.zoom)
      assertEquals(37, keys.size)
      for (k in keys) {
        assertTrue("$label: key inside the board", k.left >= -.01f && k.top >= -.01f && k.right <= f.keyboard.width() / f.zoom + .01f && k.bottom <= f.keyboard.height() / f.zoom + .01f)
        assertTrue("$label: key ${k.width()} x ${k.height()} large enough to press", k.width() >= 25f && k.height() >= 36f)
      }
      for (i in keys.indices) for (j in i + 1 until keys.size) assertTrue("$label: keys $i and $j apart", apart(keys[i], keys[j]))
    }
  }

  @Test fun theCellsStayReadableInsideTheGlass() {
    for ((w, h) in screens) for (sentence in listOf(false, true)) {
      val f = JoinCodeLayout.of(w, h)
      val p = CodeScreenGeometry.of(f.screen.width() / f.zoom, f.screen.height() / f.zoom, sentence)
      val label = "$w x $h, sentence $sentence"
      assertEquals(6, p.cells.size)
      for (cell in p.cells) {
        assertTrue("$label: cell inside the glass", inside(p.glass, cell))
        assertTrue("$label: cell large enough to read (${cell.width()} x ${cell.height()})", cell.height() >= 40f && cell.width() >= 32f)
      }
      for (i in 0 until 5) assertTrue("$label: cells apart", p.cells[i].right < p.cells[i + 1].left)
      assertTrue("$label: the message has room", p.message.height() >= 16f && p.message.width() >= 100f && inside(p.glass, p.message))
      assertTrue("$label: the message sits above or beside the cells", p.message.bottom <= p.cells[0].top || p.message.right <= p.cells[0].left)
      p.heading?.let { assertTrue("$label: heading above the message", it.bottom <= p.message.top && inside(p.glass, it)) }
    }
  }

  @Test fun aNewcomersSentenceHasTwoLinesOnAPhoneHeldSideways() {
    for ((w, h) in screens) if (w >= 640f && h >= 360f) {
      val f = JoinCodeLayout.of(w, h)
      val p = CodeScreenGeometry.of(f.screen.width() / f.zoom, f.screen.height() / f.zoom, sentence = true)
      assertTrue("$w x $h: ${p.message.height()} dp over the cells", p.message.height() >= 30f && p.message.bottom <= p.cells[0].top)
      assertTrue("$w x $h: the whole glass wide (${p.message.width()})", p.message.width() >= 280f)
    }
  }

  @Test fun theKeyboardHasTheWholeAlphabetAndDimsTheSevenThatAreNeverInACode() {
    val labels = CodeKeys.ROWS.joinToString("")
    assertEquals("every capital and digit, once", (('A'..'Z') + ('0'..'9')).toSet(), labels.toSet())
    assertEquals(36, labels.length)
    assertEquals("the keys that type are exactly the code's alphabet", JoinCode.ALPHABET.toSet(), labels.filter { it !in JoinCode.DIMMED }.toSet())
    assertEquals("0, 1, I, L, O, S and Z dimmed", setOf('0', '1', 'I', 'L', 'O', 'S', 'Z'), labels.filter { it in JoinCode.DIMMED }.toSet())
    assertEquals("digits on the first row: no mode switch", "1234567890", CodeKeys.ROWS.first())
  }

  @Test fun aWideRoomPutsTheKeysBesideTheScreenATallOneUnderIt() {
    val sideways = JoinCodeLayout.of(808f, 360f)
    assertTrue(sideways.wide)
    assertTrue("BACK left of the screen", sideways.back.right <= sideways.screen.left)
    assertTrue("JOIN right of the screen", sideways.join.left >= sideways.screen.right)
    assertTrue("the keyboard under them", sideways.keyboard.top >= sideways.screen.bottom)
    val upright = JoinCodeLayout.of(360f, 808f)
    assertFalse(upright.wide)
    assertTrue("BACK and JOIN under the screen", upright.back.top >= upright.screen.bottom && upright.join.top >= upright.screen.bottom)
    assertTrue("the keyboard under BACK and JOIN", upright.keyboard.top >= upright.join.bottom)
    assertTrue("with room to spare the shell keeps its printed brand", upright.brand)
  }

  @Test fun tabletsSeeThePanelLarger() {
    assertEquals(1f, JoinCodeLayout.zoom(360f, 808f))
    assertEquals(1f, JoinCodeLayout.zoom(673f, 841f))
    assertEquals(1.45f, JoinCodeLayout.zoom(800f, 1280f))
    assertEquals(1.45f, JoinCodeLayout.zoom(1280f, 800f))
    val phone = JoinCodeLayout.of(411f, 914f); val tablet = JoinCodeLayout.of(800f, 1280f)
    assertTrue("a tablet's keys are larger: ${tablet.join.height()} vs ${phone.join.height()}", tablet.join.height() > phone.join.height() * 1.4f)
    assertTrue("and its screen: ${tablet.screen.height()}", tablet.screen.height() > phone.screen.height() * 1.3f)
    val f = JoinCodeLayout.of(1280f, 800f)
    assertTrue("a tablet held sideways keeps a sensible width: ${f.shell.width()}", f.shell.width() in 1000f..1260f)
  }

  @Test fun theShellCentresOnTheScreen() {
    val f = JoinCodeLayout.of(360f, 808f)
    assertEquals("centred top to bottom", f.shell.top - 10f, 798f - f.shell.bottom, 1f)
    assertEquals("centred side to side", f.shell.left, 360f - f.shell.right, .5f)
  }
}
