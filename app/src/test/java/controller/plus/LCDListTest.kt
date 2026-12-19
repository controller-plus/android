package controller.plus

import org.junit.Assert.*
import org.junit.Test

class LCDListTest {
  @Test fun wrapsAtBothEndsAndTouchSelectsBeforeOpening() {
    var opened = 0
    val menu = LCDMenu("Settings", listOf(LCDMenu.Row("One") { opened++ }, LCDMenu.Row("Two", value={"On"}) {}))
    menu.move(-1)
    assertEquals(1, menu.cursor)
    menu.move(1)
    assertEquals(0, menu.cursor)
    menu.choose(0)
    assertEquals(0, opened)
  }
}
