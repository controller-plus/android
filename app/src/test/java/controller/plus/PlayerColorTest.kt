package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerColorTest {
  /** The browser's `playerGlowColor` and iPhone's `BodyGlow.player` give the same values. */
  @Test fun aPlayersColourBecomesTheSameGlowAsInTheBrowser() {
    val table = mapOf("#22c7b8" to "#1fb7a9", "#ff8a2b" to "#f58529", "#a6d83a" to "#80a72d", "#9a6bff" to "#9a6bff", "#3f8cff" to "#3f8cff", "#ff4a4a" to "#ff4a4a",
      "#ffd23e" to "#b7972d", "#fff36b" to "#a29b44", "#FFFFFF" to "#969696", "#101a40" to "#28409e", "#200000" to "#ff0f0f", "#0000ff" to "#3333ff",
      "#ff0000" to "#ff0f0f", "#00ff00" to "#00d200", "#ff8000" to "#ff8000", "#050505" to "#424242")
    for ((given, glow) in table) {
      val color = BodyGlow.player(JSONObject().put("playerColor", given).opt("playerColor"))!!
      assertEquals(given, glow, "#%06x".format(color and 0xffffff)); assertEquals("$given is solid", 255, color ushr 24)
    }
  }
  @Test fun whatIsNoColourLeavesTheGrey() {
    assertNull(BodyGlow.player(JSONObject().opt("playerColor")))
    for (value in listOf(JSONObject.NULL, 7, JSONArray(listOf("#22c7b8")), "", "teal", "#22c7b", "#22c7b8ff", "22c7b8", "#22c7g8", "#+2c7b8", "#000000", "#030303"))
      assertNull(value.toString(), BodyGlow.player(value))
  }
}
