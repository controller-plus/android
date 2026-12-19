package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GamepadInstrumentsTest {
  @Test fun newViewsReplaceOrClearTheSeatLabel() {
    for (kind in listOf("gamepad", "remote")) {
      val view = JSONObject().put("kind", kind).put("playerLabel", "P1 RED")
      assertEquals("P1 RED", GamepadInstruments.playerLabel(view))
      view.remove("playerLabel")
      assertEquals(null, GamepadInstruments.playerLabel(view))
      assertEquals(null, GamepadInstruments.playerLabel(view.put("playerLabel", "BAD\nLABEL")))
    }
  }
  @Test fun remoteViewsKeepAllThreeSuppliedGameLines() {
    val lines=listOf("RACKET DEMO","MOTION ON","SWING / FEED")
    val remote=JSONObject().put("kind","remote").put("instruments",JSONObject().put("lcd",JSONArray(lines)))
    assertEquals(lines,GamepadInstruments.from(remote).lcd)
  }
  @Test fun lcdAcceptsOnlyThreeShortPrintableAsciiLines() {
    for (lines in listOf(emptyList(), listOf(""), listOf("Mixed case 123!?", "LAP 2/3", "W".repeat(20)))) {
      assertEquals(lines, GamepadInstruments.from(view(JSONObject().put("lcd", JSONArray(lines)))).lcd)
    }
    for (bad in listOf(JSONObject.NULL, true, 1, "text", JSONArray(listOf(1)), JSONArray(listOf("a", "b", "c", "d")),
      JSONArray(listOf("x".repeat(21))), JSONArray(listOf("é")), JSONArray(listOf("a\nb")), JSONArray(listOf("\u007f")))) {
      val parsed = GamepadInstruments.from(view(JSONObject().put("lcd", bad).put("rpm", 0.8)))
      assertNull(parsed.lcd); assertEquals(0.8, parsed.rpm)
    }
    assertNull(GamepadInstruments.from(view()).lcd)
  }
  @Test fun attitudeUsesDegreesAndMissingOrInvalidValuesRestorePhoneTilt() {
    for (roll in listOf(-180, 0, 180)) for (pitch in listOf(-90, 0, 90)) {
      val parsed = GamepadInstruments.from(view(JSONObject().put("attitude", JSONObject().put("roll", roll).put("pitch", pitch))))
      assertEquals(GamepadInstruments.Attitude(roll.toDouble(), pitch.toDouble()), parsed.attitude)
      assertEquals(parsed.attitude, parsed.displayAttitude(-0.5, 0.5))
    }
    for (bad in listOf(JSONObject.NULL, JSONArray(), JSONObject(), JSONObject().put("roll", 0),
      JSONObject().put("roll", true).put("pitch", 0), JSONObject().put("roll", 0).put("pitch", false),
      JSONObject().put("roll", 180.01).put("pitch", 0), JSONObject().put("roll", 0).put("pitch", -90.01),
      JSONObject().put("roll", 0).put("pitch", java.math.BigDecimal("1e1000")),
      JSONObject().put("roll", 0).put("pitch", 0).put("yaw", 0))) {
      val parsed = GamepadInstruments.from(view(JSONObject().put("attitude", bad)))
      assertNull(parsed.attitude)
      assertEquals(GamepadInstruments.Attitude(-22.5, -15.0), parsed.displayAttitude(-0.5, 0.5))
    }
  }
  private fun view(data: Any = JSONObject()) = JSONObject().put("kind", "gamepad").put("instruments", data)

  @Test fun onlyControllerViewsSupplyTelemetry() {
    val data = JSONObject().put("rpm", 0.82).put("shift", true).put("stall", true)
    assertEquals(GamepadInstruments(0.82, true, true), GamepadInstruments.from(view(data)))
    assertEquals(GamepadInstruments(0.82, true, true), GamepadInstruments.from(view(data).put("kind","remote")))
    for (kind in listOf("waiting", "surface", "secret-role", "")) {
      assertEquals(GamepadInstruments.NONE, GamepadInstruments.from(view(data).put("kind", kind)))
    }
    for (bad in listOf(JSONObject.NULL, JSONArray(), "true", 1, true)) {
      assertEquals(GamepadInstruments.NONE, GamepadInstruments.from(view(bad)))
    }
    assertEquals(GamepadInstruments.NONE, GamepadInstruments.from(JSONObject().put("kind", "gamepad")))
  }

  @Test fun rpmRequiresANumberInRangeAndPreservesZero() {
    for (rpm in listOf<Number>(0, 0.25, 0.82, 1)) {
      assertEquals(rpm.toDouble(), GamepadInstruments.from(view(JSONObject().put("rpm", rpm))).rpm)
    }
    for (bad in listOf(-0.01, 1.01, "0.82", true, JSONObject.NULL, JSONArray(), JSONObject())) {
      val parsed = GamepadInstruments.from(view(JSONObject().put("rpm", bad).put("shift", true)))
      assertNull(parsed.rpm)
      assertTrue(parsed.shift)
    }
    // org.json rejects non-finite values on put; a Number can still overflow to infinity.
    val huge = java.math.BigDecimal("1e1000")
    assertNull(GamepadInstruments.from(view(JSONObject().put("rpm", huge))).rpm)
  }

  @Test fun flagsRequireBooleanTrueAndMissingValuesClear() {
    for (value in listOf(false, "true", 1, "1", JSONObject.NULL, JSONArray(), JSONObject())) {
      assertEquals(GamepadInstruments.NONE, GamepadInstruments.from(view(JSONObject().put("stall", value).put("shift", value))))
    }
    assertEquals(GamepadInstruments(stall = true), GamepadInstruments.from(view(JSONObject().put("stall", true))))
    assertEquals(GamepadInstruments(shift = true), GamepadInstruments.from(view(JSONObject().put("shift", true))))
    assertEquals(GamepadInstruments.NONE, GamepadInstruments.from(view()))
  }
}
