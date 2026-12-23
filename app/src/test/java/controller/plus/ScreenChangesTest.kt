package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Android builds a new screen, in the middle of a game, for every change the manifest does not name. */
class ScreenChangesTest {
  @Test fun aGameStaysOnItsScreenWhenTheThemeAFoldOrAGamepadChangesIt() {
    val file = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }
    val activities = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("activity")
    val main = (0 until activities.length).map { activities.item(it).attributes }.first { it.getNamedItem("android:name").nodeValue == ".MainActivity" }
    val taken = main.getNamedItem("android:configChanges").nodeValue.split("|").toSet()
    val needed = mapOf(
      "the dark theme" to setOf("uiMode"),
      "unfolding or split screen" to setOf("screenSize", "smallestScreenSize", "screenLayout", "orientation"),
      "a keyboard or a mouse" to setOf("keyboard", "keyboardHidden", "navigation", "touchscreen"),
      "another screen" to setOf("colorMode"),
      "larger text" to setOf("fontScale"),
      "another mobile network" to setOf("mcc", "mnc"),
    )
    assertEquals(emptyMap<String, Set<String>>(), needed.mapValues { it.value - taken }.filterValues { it.isNotEmpty() })
    // The words and the sizes are read when the screen is built; LiveGame carries the game over then.
    assertEquals(emptySet<String>(), setOf("locale", "layoutDirection", "density") intersect taken)
  }
}
