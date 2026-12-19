package controller.plus

import org.junit.Assert.*
import org.junit.Test

class DpadDirectionsTest {
  @Test fun rockingUpAndDownInAMenuNeverChangesASetting() {
    // One finger from up (-90) to down (90), a little left of centre, crosses the left side (180).
    var vertical = false
    val pressed = HashSet<Int>()
    for (angle in listOf(-90f, -100f, -120f, -140f, -160f, 180f, 160f, 140f, 120f, 100f, 90f)) {
      val (set, v) = menuDirections(dpadDirections(angle, console = true), vertical)
      vertical = v
      pressed.addAll(set)
    }
    assertFalse("rocking must not press left or right: $pressed", pressed.contains(14) || pressed.contains(15))
    assertTrue(pressed.containsAll(listOf(12, 13)))
  }
  @Test fun aFreshFingerChangesASettingAndPlayKeepsDiagonals() {
    assertEquals(setOf(14), menuDirections(dpadDirections(140f, console = true), false).first)
    assertEquals(setOf(14, 12), dpadDirections(-135f, console = false))
    assertEquals(1, dpadDirections(-135f, console = true).size)
  }
}
