package controller.plus

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The key that goes ahead in a panel (Play, Save, OK) is green, so it is the first one seen (Kaan, 14 November 2026). */
class PanelKeysTest {
  private fun source(path: String) = listOf(File(path), File("app/$path"), File("../app/$path")).first { it.exists() }.readText()

  @Test fun theKeyThatGoesAheadIsGreen() {
    val activity = source("src/main/java/controller/plus/MainActivity.kt")
    assertTrue("the name box's Play and Save", activity.contains("""ControllerPanel.Action(if(firstJoin)tr("PLAY") else tr("Save"),ControllerPanel.Action.GO)"""))
    assertEquals("the birth year's and the birth month's OK", 2, Regex("""ControllerPanel\.Action\(tr\("OK"\), ControllerPanel\.Action\.GO\)""").findAll(activity).count())
    val panel = source("src/main/java/controller/plus/ControllerPanel.kt")
    assertTrue("green, with white bold words", panel.contains("""(if(action.color==Action.GO)Color.WHITE else action.ink)?.let{typeface=Fonts.pixel(true);setTextColor(it)}"""))
  }
}
