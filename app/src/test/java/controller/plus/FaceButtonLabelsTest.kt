package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class FaceButtonLabelsTest {
  @Test fun flightUsesTheGamesActionAndFallsBackToTheTranslatedDefault() {
    fun action(labels: List<String>?) = FaceButtonLabels.flightAction(FaceLabelSet.PLAYSTATION, labels)
    assertNull(action(null))
    assertNull(action(listOf("BOOST")))
    for (name in listOf("BOOST", "AIRBRAKE")) {
      val key = action(listOf(name, "BRAKE", "HORN", "CAM"))
      assertEquals(FaceLegend.text(name), key)
      assertEquals("Button $name", key?.spokenName)
    }
    assertEquals(FaceLegend.shape(FaceShape.CROSS), action(listOf("A", "B", "X", "Y")))
  }

  @Test fun menuKeysMatchNavigationAndLeaveTheGameLabelsIntact() {
    val labels=listOf("B","A","X1","Y1")
    assertEquals("B",FaceButtonLabels.letter(0,true,labels))
    assertEquals("A",FaceButtonLabels.letter(0,true,labels,menu=true))
    assertEquals("B",FaceButtonLabels.letter(1,true,labels,menu=true))
    assertEquals("B",FaceButtonLabels.letter(0,false,labels,menu=true))
    assertEquals("B",FaceButtonLabels.letter(0,true,labels))
  }
  private fun view() = JSONObject().put("kind", "gamepad").put("labels", "standard").put("faceLabels",
    JSONObject().put("face.south", "B").put("face.east", "A").put("face.west", "X").put("face.north", "Y"))
  @Test fun theComputersLettersWinOverThePlayersLettering() {
    val v = view(); val labels = FaceButtonLabels.from(v)
    assertEquals(listOf("B", "A", "X", "Y"), labels)
    assertEquals("B", FaceButtonLabels.letter(0, true, labels))
    // Without letters from the computer or game, the player's own lettering applies.
    assertEquals("A", FaceButtonLabels.letter(0, true, FaceButtonLabels.from(JSONObject().put("kind", "gamepad"))))
    assertEquals("B", FaceButtonLabels.letter(0, false, null))
    v.getJSONObject("faceLabels").put("face.south", "A1")
    assertEquals("A1", FaceButtonLabels.from(v)!![0])
  }
  @Test fun aGamesNamesLeaveWithTheGame() {
    assertNull(FaceButtonLabels.from(JSONObject()))
    // Leaving empties the view first. Then the buttons, the parts and the home ask it again.
    val leave = File("src/main/java/controller/plus/MainActivity.kt").readText().substringAfter("private fun leave(").substringBefore("\n  }\n")
    val emptied = leave.indexOf("privateView = JSONObject()")
    assertTrue(emptied >= 0)
    for (again in listOf("applyLabels()", "applyPadStyle()", "showEntry()")) assertTrue(again, leave.indexOf(again) > emptied)
  }
  @Test fun aGameNamesTheKeysWithWords() {
    // Up to eight characters, as in the browser.
    val v = JSONObject().put("kind", "gamepad").put("faceLabels",
      JSONObject().put("face.south", "PRIZE").put("face.east", "GO 2X").put("face.west", "A").put("face.north", "BACK-UPS"))
    val words = FaceButtonLabels.from(v)
    assertEquals(listOf("PRIZE", "GO 2X", "A", "BACK-UPS"), words)
    // With shapes shown, words stay words. A menu keeps the player's own letters.
    assertEquals(listOf(FaceLegend.text("PRIZE"), FaceLegend.text("GO 2X"), FaceLegend.shape(FaceShape.CROSS), FaceLegend.text("BACK-UPS")),
      (0..3).map { FaceButtonLabels.legend(it, FaceLabelSet.PLAYSTATION, words) })
    assertEquals(FaceLegend.text("A"), FaceButtonLabels.legend(0, FaceLabelSet.STANDARD, words, menu = true))
    assertEquals(listOf(true, true, false, true), (0..3).map { FaceButtonLabels.legend(it, FaceLabelSet.PLAYSTATION, words).isWord })
    assertEquals("Button PRIZE", FaceLegend.text("PRIZE").spokenName)
  }
  /** An emoji is stored as two characters, and is as large on its key as one letter all the same. */
  @Test fun aPictureCountsAsOneLetter() {
    val fire = String(Character.toChars(0x1F525))
    assertEquals(1, FaceLegend.text(fire).letters); assertFalse(FaceLegend.text(fire + fire).isWord)
    assertTrue(FaceLegend.text("$fire GO").isWord); assertEquals(listOf("G", "O", fire), Graphemes.of("GO$fire"))
  }

  @Test fun rejectsPartialOrHostileLabelsAsAWhole() {
    fun cp(vararg points: Int) = StringBuilder().apply { points.forEach { appendCodePoint(it) } }.toString()
    for (bad in listOf<Any>("a", "Prize", "NINE LONG", " GO", "-GO", "GO!", "", 1, true, "A" + cp(0x202e), cp(0x1f600), cp(0xd800), cp(0x41,0x0a))) {
      val v = view(); v.getJSONObject("faceLabels").put("face.east", bad)
      assertNull(FaceButtonLabels.from(v))
    }
    val v = view(); v.getJSONObject("faceLabels").remove("face.west")
    assertNull(FaceButtonLabels.from(v))
    assertNull(FaceButtonLabels.from(view().put("kind", "waiting")))
  }
}
