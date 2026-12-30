package controller.plus

import org.junit.Assert.*
import org.junit.Test
import java.io.File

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

  private val paused = GameMenu("PAUSED", listOf(GameMenu.Row("RESUME", help = "Drive on."), GameMenu.Row("Reset car"), GameMenu.Row("CHANGE VIEW", "behind")), 1)

  /** The list a game has open: the game owns it, so the phone never opens, changes or confirms a row itself. */
  @Test fun aGamesListFollowsTheGameAndTellsItWhichRowAFingerPicked() {
    val told = mutableListOf<Int>()
    val menu = LCDMenu.of(paused) { told.add(it) }
    assertTrue(menu.fromGame); assertEquals(1, menu.cursor); assertEquals("PAUSED", menu.shownTitle)
    assertEquals(listOf("RESUME", "RESET CAR", "CHANGE VIEW"), menu.rows.map { it.shownTitle })
    assertEquals(listOf(null, null, "BEHIND"), menu.rows.map { it.shownValue() })
    assertTrue(menu.rows.none { it.adjustable })
    assertTrue(menu.pick(2)); assertEquals(2, menu.cursor); assertTrue(menu.pick(2))
    for (none in listOf(-1, 3, 99)) assertFalse("$none", menu.pick(none))
    assertEquals(listOf(2, 2), told); assertEquals(2, menu.cursor)
    // The app's own menus are not picked from: a finger selects there, and the check key opens.
    val own = LCDMenu("Settings", listOf(LCDMenu.Row("Close") { fail("Opened") }))
    assertFalse(own.fromGame); assertFalse(own.pick(0))
  }

  /** The glass shows the help of the chosen row only, so TalkBack says each row's with the row. */
  @Test fun aScreenReaderHearsWhatARowOfAGamesListDoes() {
    val menu = LCDMenu.of(paused) {}
    assertEquals(listOf("1. RESUME, Drive on.", "2. Reset car", "3. CHANGE VIEW, behind"), menu.rows.indices.map(menu::spokenRow))
    assertEquals("1. Sound, On", LCDMenu("Settings", listOf(LCDMenu.Row("Sound", value = { "On" }, help = "Press left or right.") {})).spokenRow(0))
  }

  /** The finger is down on RESUME as the game shows another list. RESET stands there now, and nobody chose it. */
  @Test fun aFingerPicksOnlyTheRowItWentDownOn() {
    val list = listOf("RESUME", "SETTINGS"); val tap = RowTap()
    tap.down(0, list, 0); assertEquals(0, tap.up(0, list, 0))
    tap.down(0, list, 0); assertNull("It lifted on another row", tap.up(1, list, 0))
    tap.down(0, list, 0); assertNull("Another list", tap.up(0, listOf("RESET", "CANCEL"), 0))
    tap.down(0, list, 0); assertNull("Another row beside it", tap.up(0, listOf("RESUME", "QUIT"), 0))
    tap.down(3, List(9) { "ROW $it" }, 0); assertNull("The list scrolled", tap.up(3, List(9) { "ROW $it" }, 1))
    tap.down(0, list, 0); tap.cancel(); assertNull(tap.up(0, list, 0))
    tap.down(-1, list, 0); assertNull("Beside the rows", tap.up(-1, list, 0))
    assertNull("Once", tap.up(0, list, 0))
  }

  /** Ninety letters can be 270 in capitals (the ligature U+FB04 is FFL): they get smaller until the last line stands. */
  @Test fun theWholeHelpFitsHoweverLongItIs() {
    val room = 118f
    for (letters in listOf(20, 90, 270, 900)) {
      // Letters 0.7 as wide as they are high, on a line of 700, and lines 1.2 high.
      fun height(size: Float) = kotlin.math.ceil(letters * size * .7f / 700f) * size * 1.2f
      val size = HelpSize.fit(45f, 1.5f, room, ::height)
      assertTrue("$letters letters at $size", height(size) <= room)
      if (letters == 20) assertEquals(45f, size, 0f)
    }
    assertTrue("It ends", HelpSize.fit(45f, 1.5f, 0f) { 10f } > 0f)
  }

  @Test fun theGlassNamesTheKeysOfAGamesList() {
    val menu = LCDMenu.of(paused) {}
    // Nothing on it changes sideways, and the check key is OK, as on the game's own screen.
    assertTrue(menu.navigationHint, menu.navigationHint.endsWith(" MOVE   ✓ OK   ↩ BACK"))
    assertEquals(listOf(MenuKeyIcon.CONFIRM, MenuKeyIcon.BACK), menu.navigationPieces.filterIsInstance<LCDPiece.Key>().map { it.key.icon })
    // The row's own help, or nothing: the app's advice for its menus would be wrong here.
    assertEquals("", menu.help); menu.cursor = 0; assertEquals("Drive on.", menu.help)
  }

  @Test fun aGamesWordsKeepEnglishCapitalsAndAMissingTitleIsThePhonesOwn() {
    try {
      L10n.use(L10n.parse("tr", File("src/main/assets/Localization/cp-tr.json").readText()))
      val menu = LCDMenu.of(GameMenu("Pit stop", listOf(GameMenu.Row("Resume driving", "inside")), 0)) {}
      assertEquals("PIT STOP", menu.shownTitle); assertEquals("RESUME DRIVING", menu.rows[0].shownTitle); assertEquals("INSIDE", menu.rows[0].shownValue())
      val untitled = LCDMenu.of(GameMenu(null, listOf(GameMenu.Row("RESUME")), 0)) {}
      assertEquals(tr("Menu"), untitled.title); assertEquals("MENÜ", untitled.shownTitle)
    } finally { L10n.use(L10n.ENGLISH) }
    assertEquals("MENU", LCDMenu.of(GameMenu(null, listOf(GameMenu.Row("RESUME")), 0)) {}.shownTitle)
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
