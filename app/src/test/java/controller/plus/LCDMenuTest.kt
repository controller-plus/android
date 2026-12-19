package controller.plus

import org.junit.Assert.*
import org.junit.Test

class LCDMenuTest {
  @Test fun valuesDefaultToChoicesButDisplayRowsCanOptOut() {
    assertTrue(LCDMenu.Row("Mode", value = { "Gamepad" }) {}.adjustable)
    assertFalse(LCDMenu.Row("Close") {}.adjustable)
    assertFalse(LCDMenu.Row("Version", value = { "test" }, adjustable = false) {}.adjustable)
    assertTrue(LCDMenu.Row("Choice", adjustable = true) {}.adjustable)
  }

  @Test fun confirmAcceptsAChoiceUnchangedAndSelectsTheNextRow() {
    var changes = 0
    var opens = 0
    val menu = LCDMenu("Settings", listOf(
      LCDMenu.Row("Mode", value = { "Gamepad" }) { changes++ },
      LCDMenu.Row("Your name", value = { "Kaan" }, adjustable = false) { opens += it },
    ))
    assertTrue(menu.confirm())
    assertEquals(1, menu.cursor)
    assertEquals(0, changes)
    assertEquals(0, opens)
    assertTrue(menu.confirm())
    assertEquals(1, menu.cursor)
    assertEquals(1, opens)
  }

  @Test fun confirmAtTheLastChoiceStaysThereWithoutChangingIt() {
    val menu = LCDMenu("Settings", listOf(LCDMenu.Row("Mode", value = { "Gamepad" }) { fail("Changed on confirm") }))
    assertFalse(menu.confirm())
    assertEquals(0, menu.cursor)
  }

  @Test fun leftAndRightChangeOnlyAdjustableRows() {
    val steps = mutableListOf<Int>()
    val menu = LCDMenu("Settings", listOf(
      LCDMenu.Row("Mode", value = { "Gamepad" }) { steps.add(it) },
      LCDMenu.Row("My computers", value = { "1" }, adjustable = false) { fail("Opened on adjust") },
      LCDMenu.Row("Close") { fail("Closed on adjust") },
    ))
    assertTrue(menu.adjust(-1))
    assertTrue(menu.adjust(1))
    assertEquals(listOf(-1, 1), steps)
    assertEquals(0, menu.cursor)
    for (index in 1..2) {
      menu.cursor = index
      assertFalse(menu.adjust(-1))
      assertFalse(menu.adjust(1))
      assertEquals(index, menu.cursor)
    }
  }

  @Test fun selectionWaitsForConfirmationBeforeRunningActions() {
    val actions = mutableListOf<String>()
    val menu = LCDMenu("Settings", listOf(
      LCDMenu.Row("Close") { actions.add("close:$it") },
      LCDMenu.Row("Mode", value = { "Gamepad" }) { fail("Changed on tap") },
      LCDMenu.Row("Your name", value = { "Kaan" }, adjustable = false) { actions.add("name:$it") },
    ))
    assertTrue(menu.choose(1))
    assertTrue(menu.choose(1))
    assertEquals(1, menu.cursor)
    assertTrue(actions.isEmpty())
    assertTrue(menu.choose(2))
    assertEquals(2, menu.cursor)
    assertTrue(actions.isEmpty())
    assertTrue(menu.confirm())
    assertEquals(listOf("name:1"), actions)
    assertTrue(menu.choose(0))
    assertEquals(0, menu.cursor)
    assertEquals(listOf("name:1"), actions)
    assertTrue(menu.confirm())
    assertEquals(listOf("name:1", "close:1"), actions)
  }

  @Test fun actionsRunAfterTheScreenCanClearItsPreviousMessage() {
    val events = mutableListOf<String>()
    val menu = LCDMenu("Settings", listOf(LCDMenu.Row("Version", value = { "test" }, adjustable = false) { events.add("message") }))
    menu.confirm { events.add("clear") }
    assertEquals(listOf("clear", "message"), events)
  }

  @Test fun emptyMenusAndInvalidRowsDoNothing() {
    val menu = LCDMenu("Settings", emptyList())
    assertFalse(menu.confirm())
    assertFalse(menu.adjust(1))
    assertFalse(menu.choose(0))
    assertFalse(menu.move(1))
    menu.rows = listOf(LCDMenu.Row("Close") { fail("Opened an invalid row") })
    assertFalse(menu.choose(-1))
    assertFalse(menu.choose(1))
    menu.cursor = 1
    assertFalse(menu.confirm())
    assertFalse(menu.adjust(-1))
  }
}
