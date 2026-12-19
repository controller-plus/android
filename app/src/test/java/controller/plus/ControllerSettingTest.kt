package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ControllerSettingTest {
  @Test fun menuAndRemoteUseTheSameChangeAndRejectUnknownValues() {
    var value = "auto"; var changes = 0
    val row = ControllerSetting("layout", "Layout", "Auto follows the game.", listOf("auto" to "Auto", "full" to "Full"), { value }) { value = it; changes++ }
    assertEquals("auto", row.report()!!.getString("value"))
    assertEquals("Auto", row.titleOfValue())
    row.step(1); assertEquals("full", value)
    ControllerSetting.apply(JSONObject().put("layout", "auto").put("unknown", "full")) { listOf(row) }
    assertEquals("auto", value); assertEquals(2, changes)
    listOf<Any>("missing", 1, true, JSONObject.NULL, JSONObject()).forEach { row.set(it) }
    assertEquals(2, changes)
    row.set("auto"); assertEquals(2, changes)
  }

  @Test fun lockedFinishesCanOnlyBePreviewedLocally() {
    var value = "classic"
    val options = listOf("classic" to "Classic", "neon" to "Neon")
    val row = ControllerSetting("finish", "Finish", "Look", options, { value }, { options.take(1) }, { "classic" }) { value = it }
    row.set("neon"); assertEquals("classic", value)
    row.step(1); assertEquals("neon", value)
    assertEquals(1, row.report()!!.getJSONArray("options").length())
    assertEquals("classic", row.report()!!.getString("value"))
  }

  @Test fun modeThenLayoutResolveConditionalRowsBeforeApplying() {
    var mode = "gamepad"; var turn = "90"
    val modeRow = ControllerSetting("mode", "Mode", "Mode", listOf("gamepad" to "Gamepad", "wheel" to "Wheel"), { mode }) { mode = it }
    val turnRow = ControllerSetting("wheel-turn", "Wheel turn", "Turn", listOf("90" to "90", "180" to "180"), { turn }) { turn = it }
    ControllerSetting.apply(JSONObject().put("wheel-turn", "180").put("mode", "wheel")) { listOfNotNull(modeRow, turnRow.takeIf { mode == "wheel" }) }
    assertEquals("180", turn)
  }

  @Test fun reportsHaveBoundedPrintableTextAndChoices() {
    fun row(title: String = "Layout", options: List<Pair<String, String>> = listOf("auto" to "Auto")) =
      ControllerSetting("layout", title, "Help", options, { "auto" }) {}
    fun cp(vararg points: Int) = StringBuilder().apply { points.forEach { appendCodePoint(it) } }.toString()
    for (bad in listOf(cp(0), cp(0x202e), cp(0xd800), cp(0xe000), "x".repeat(33))) assertNull(row(bad).report())
    assertNull(row(options = List(97) { "auto" to "Auto" }).report())
    assertNull(row(options = listOf("auto" to cp(0x200d))).report())
    assertEquals(1, ControllerSetting.reports(List(30) { row() }).length())
    assertEquals(32, ControllerSetting.reports(List(40) { i -> ControllerSetting("row-$i", "Row", "Help", listOf("on" to "On"), { "on" }) {} }).length())
  }
}
