package controller.plus

import org.json.JSONObject

/** Optional game telemetry. Missing fields never infer game state from controller input. [charge] is how
 *  full the ring round each big button of a [Cockpit] is, by the button's standard index. */
data class GamepadInstruments(val rpm: Double? = null, val shift: Boolean = false, val stall: Boolean = false,
  val lcd: List<String>? = null, val attitude: Attitude? = null, val charge: Map<Int, Double>? = null) {
  data class Attitude(val roll: Double, val pitch: Double)
  fun displayAttitude(roll: Double, pitch: Double) = attitude ?: Attitude(roll * 45, -pitch * 30)
  companion object {
    val NONE = GamepadInstruments()

    fun playerLabel(view: JSONObject): String? {
      if (view.optString("kind") !in listOf("gamepad", "remote")) return null
      return (view.opt("playerLabel") as? String)?.takeIf { label ->
        label.length in 1..16 && label.all { it.code in 32..126 }
      }
    }

    fun from(view: JSONObject): GamepadInstruments {
      if (view.optString("kind") !in listOf("gamepad","remote")) return NONE
      val data = view.optJSONObject("instruments") ?: return NONE
      val rpm = (data.opt("rpm") as? Number)?.toDouble()?.takeIf { it.isFinite() && it in 0.0..1.0 }
      val lcd = data.optJSONArray("lcd")?.takeIf { it.length() <= 3 }?.let { a ->
        (0 until a.length()).map { a.opt(it) }.takeIf { lines ->
          lines.all { it is String && it.length <= 20 && it.all { c -> c.code in 32..126 } }
        }?.mapNotNull { it as? String }
      }
      fun number(value: Any?, range: ClosedFloatingPointRange<Double>) =
        (value as? Number)?.toDouble()?.takeIf { it.isFinite() && it in range }
      val attitude = data.optJSONObject("attitude")?.let { a ->
        val roll = number(a.opt("roll"), -180.0..180.0)
        val pitch = number(a.opt("pitch"), -90.0..90.0)
        if (roll != null && pitch != null && a.keys().asSequence().all { it == "roll" || it == "pitch" }) Attitude(roll, pitch) else null
      }
      return GamepadInstruments(rpm, data.opt("shift") == true, data.opt("stall") == true, lcd, attitude, ViewWords.charge(data.opt("charge")))
    }
  }
}
