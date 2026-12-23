package controller.plus

import org.json.JSONObject

internal val FACE_IDS = listOf("face.north", "face.east", "face.south", "face.west")

data class CompactPad(val dpad: Boolean, val buttons: Map<String, String>, val start: Boolean) {
  /** The pad without its names. */
  val controls get() = CompactPad(dpad, buttons.mapValues { "" }, start)
  companion object {
    fun from(view: JSONObject): CompactPad? {
      if (view.optString("kind") != "gamepad" || view.optString("layout") != "compact") return null
      val buttons = view.objects("buttons").filter { it.optString("id") in FACE_IDS }
        .associate { it.optString("id") to it.optString("label").take(12) }
      if (buttons.isEmpty()) return null
      return CompactPad(view.optString("move") == "dpad", buttons, view.opt("start") == true)
    }
  }
}
