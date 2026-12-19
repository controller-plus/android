package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FaceButtonLabelsTest {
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
  @Test fun rejectsPartialOrHostileLabelsAsAWhole() {
    fun cp(vararg points: Int) = StringBuilder().apply { points.forEach { appendCodePoint(it) } }.toString()
    for (bad in listOf<Any>("a", "ABC", "", 1, true, "A" + cp(0x202e), cp(0x1f600), cp(0xd800), cp(0x41,0x0a))) {
      val v = view(); v.getJSONObject("faceLabels").put("face.east", bad)
      assertNull(FaceButtonLabels.from(v))
    }
    val v = view(); v.getJSONObject("faceLabels").remove("face.west")
    assertNull(FaceButtonLabels.from(v))
    assertNull(FaceButtonLabels.from(view().put("kind", "waiting")))
  }
}
