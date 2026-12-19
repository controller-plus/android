package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LegacyHapticTest {
  @Test fun hostileLegacyNumbersCannotCrashRumbleSerialization() {
    // optDouble accepts the string "NaN"; serializing that result throws before the player
    // can validate it. Test the same boundary used by MainActivity's received haptic frame.
    for (raw in listOf(null, true, JSONObject.NULL, "NaN", "Infinity", "0.7", Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
      val frame = JSONObject(LegacyHaptic.frame(raw).toString())
      assertEquals(.5, frame.getDouble("low"), 0.0)
      assertEquals("rumble", frame.getString("mode"))
    }
    for ((raw, expected) in listOf(-100 to 0.0, 2 to 1.0, .7 to .7))
      assertEquals(expected, JSONObject(LegacyHaptic.frame(raw).toString()).getDouble("low"), 0.0)
    val incoming = JSONObject("""{"v":1,"type":"haptic","intensity":"NaN"}""")
    assertTrue(LegacyHaptic.frame(incoming.opt("intensity")).getDouble("low").isFinite())
  }
}
