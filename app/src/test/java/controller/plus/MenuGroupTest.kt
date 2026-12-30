package controller.plus

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The menu: a first page with what people open it for, and four short lists for everything else. */
class MenuGroupTest {
  /** The ways in and out, in the order the menu has them. */
  private val ways = listOf("End practice", "Disconnect", "Allow settings", "Scan QR code", "Mouse & keys", "Enter code", "My computers", "Practice", "Bluetooth mode", "Play computer games")
  /** Every setting by its English name, in the list it belongs to. */
  private val lists = mapOf(
    MenuGroup.PLAY to listOf("Language", "Shape", "Layout", "Left side", "Left second part", "Right side", "Right second part", "Shoulders", "Trigger position", "Button letters", "Volume buttons",
      "Left stick", "Center · Button vibration", "L2 / R2 · Drag", "Tilt steering", "Steering", "Gas pedal", "Wheel turn", "Smoothing", "Dead zone",
      "Flying", "Pitch", "Sensitivity", "Throttle R2", "Hand", "Remote buttons", "Remote stick", "Motion", "Motion help"),
    MenuGroup.LOOK to listOf("Finish", "Body", "Buttons", "Screen", "Effect", "Colours", "Surface", "Surprise me", "Save this look", "Effects", "Button sparks", "Orientation"),
    MenuGroup.FEEL to listOf("Button sound", "Button vibration", "Game rumble", "Game sounds"),
    MenuGroup.HELP to listOf("Name", "Connection details", "Report a problem", "Contact", "My computers", "Get Pro", "Pro is active", "Website / app", "Guide",
      "Usage data", "Crash reports", "Sharing", "Privacy", "Version", "Close"))

  private fun row(key: String, title: String = key) = LCDMenu.Row(title, key = key) {}
  private fun opener(group: MenuGroup) = row(group.title)
  private fun all(ways: List<String>, settings: List<String>) = ways.map(::row) + MenuGroup.sorted(settings.map(::row))
  private fun page(group: MenuGroup?, rows: List<LCDMenu.Row>) = MenuGroup.page(group, rows, ::opener).map { it.key }

  /** What a gamepad's menu has on a phone with every row a grown-up's phone can show in a game. */
  private val gamepad = listOf("Language", "Get Pro", "Website / app", "Shape", "Layout", "Left side", "Left second part", "Right side", "Right second part", "Shoulders", "Trigger position",
    "Finish", "Body", "Buttons", "Screen", "Effect", "Colours", "Surface", "Surprise me", "Save this look", "Effects", "Button sparks", "Button sound", "Button vibration", "Game rumble", "Game sounds",
    "Button letters", "Volume buttons", "Left stick", "Center · Button vibration", "L2 / R2 · Drag", "Tilt steering", "Name", "Orientation", "Connection details", "Report a problem", "Contact", "My computers", "Guide",
    "Usage data", "Crash reports", "Privacy", "Version", "Close")

  @Test fun theFirstPageHasWhatPeopleOpenTheMenuFor() {
    val home = all(listOf("Scan QR code", "Enter code", "Practice", "Play computer games"), gamepad)
    assertEquals(listOf("Scan QR code", "Enter code", "Practice", "Play computer games", "Shape", "Controls", "Look", "Sound and vibration", "Help and more"), page(null, home))
    val game = all(listOf("Disconnect", "Scan QR code"), gamepad)
    assertEquals(listOf("Disconnect", "Scan QR code", "Shape", "Controls", "Look", "Sound and vibration", "Help and more"), page(null, game))
    val computer = all(listOf("Disconnect", "Scan QR code", "Mouse & keys"), gamepad)
    assertEquals(listOf("Disconnect", "Scan QR code", "Mouse & keys", "Shape", "Controls", "Look", "Sound and vibration", "Help and more"), page(null, computer))
  }

  @Test fun everySettingStandsInOneListAndNoListIsLong() {
    val rows = all(ways, gamepad)
    val pages = MenuGroup.entries.associateWith { page(it, all(ways, gamepad)) }
    val settings = rows.filter { it.section.isNotEmpty() }.map { it.key }
    // Shape stands on the first page and the Back key closes: neither is repeated.
    assertEquals((settings - "Shape" - "Close").sorted(), pages.values.flatten().sorted())
    for ((group, page) in pages) assertTrue("${group.title}: ${page.size} rows", page.size in 4..14)
    assertEquals("Language", pages.getValue(MenuGroup.PLAY).first())
    assertEquals("Finish", pages.getValue(MenuGroup.LOOK).first())
    assertEquals(listOf("Button sound", "Button vibration", "Game rumble", "Game sounds"), pages.getValue(MenuGroup.FEEL))
    assertEquals("Name", pages.getValue(MenuGroup.HELP).first())
  }

  @Test fun aPageThisShortHasNoHeadings() {
    for (group in listOf(null) + MenuGroup.entries) {
      assertTrue(MenuGroup.page(group, all(ways, gamepad), ::opener).all { it.section.isEmpty() })
    }
  }

  @Test fun rowsAreSortedByTheirEnglishNameInEveryLanguage() {
    for ((group, names) in lists) for (name in names) {
      assertTrue("$name belongs in ${group.title}", MenuGroup.section(name) in group.sections)
      val shown = MenuGroup.sorted(listOf(row(name, "Titreşim sesi")))
      assertTrue(name, shown.single().section in group.sections)
    }
  }

  /** A new row falls into Controls when nobody sorts it: every name in the code has to be in [lists]. */
  @Test fun everyRowOfTheMenuIsSortedOnPurpose() {
    val source = File("src/main/java/controller/plus/MainActivity.kt").readText().substringAfter("private fun settingRows()").substringBefore("private val onOffOptions")
    val named = Regex("""key ?= ?"([^"]+)"""").findAll(source).map { it.groupValues[1] } +
      Regex("""key=if\(proAvailable\)"([^"]+)" else "([^"]+)"""").findAll(source).flatMap { listOf(it.groupValues[1], it.groupValues[2]) } +
      Regex("""choice\("[^"]+", ?"([^"]+)", ?"""").findAll(source).map { it.groupValues[1] }
    val names = named.toSet()
    assertTrue("only ${names.size} rows found", names.size >= 40)
    assertEquals(emptySet<String>(), names - ways.toSet() - lists.values.flatten().toSet())
    // The sentence under a list's own row fits the display's help lines like every other one.
    for (group in MenuGroup.entries) assertTrue(group.help, group.help.length <= 160)
  }
}
