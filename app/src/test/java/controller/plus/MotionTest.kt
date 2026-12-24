package controller.plus

import android.content.SharedPreferences
import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt

/** Tilt feel for wheel and flight: the one-euro filter, the dead zone and the wheel's clicks. */
class MotionTest {
  private fun deviation(values: List<Double>): Double {
    val mean = values.average()
    return sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
  }

  @Test fun theFirstSampleGoesStraightThrough() {
    assertEquals(12.5, OneEuro(1.2, 0.05).filter(12.5, 1.0), 0.0)
  }

  @Test fun aStillHandIsSteadied() {
    // 0.5 degrees of tremor sampled at 100 Hz, as from a phone held still.
    val random = Random(7)
    val raw = List(500) { random.nextGaussian() * 0.5 }
    val filter = OneEuro(1.2, 0.05)
    val out = raw.mapIndexed { i, v -> filter.filter(v, i / 100.0) }.drop(100)
    assertTrue("normal smoothing cuts tremor at rest at least threefold", deviation(raw.drop(100)) / deviation(out) > 3)
  }

  @Test fun aFastTurnStaysSharp() {
    // 300 degrees per second at 100 Hz: the output trails by about one sample.
    val filter = OneEuro(1.2, 0.05)
    var out = 0.0
    for (i in 0..30) out = filter.filter(i * 3.0, i / 100.0)
    val lagMs = (90.0 - out) / 300.0 * 1000
    assertTrue("lag on a fast turn is $lagMs ms", lagMs < 25)
  }

  @Test fun aRepeatedTimestampAddsNothing() {
    val filter = OneEuro(1.2, 0.05)
    filter.filter(0.0, 0.0)
    val first = filter.filter(10.0, 0.01)
    assertEquals(first, filter.filter(50.0, 0.01), 0.0)
  }

  @Test fun theDeadZoneRescalesTheRest() {
    assertEquals(0.0, Motion.deadzone(0.015, 0.02), 0.0)
    assertEquals(-0.0, Motion.deadzone(-0.02, 0.02), 0.0)
    assertEquals(1.0, Motion.deadzone(1.0, 0.02), 1e-12)
    assertEquals(-0.5, Motion.deadzone(-0.51, 0.02), 1e-12)
    assertEquals(0.3, Motion.deadzone(0.3, 0.0), 0.0)
  }

  @Test fun wheelClicksDoNotChatter() {
    val clicks = WheelClicks()
    // Wobbling just outside the detent never clicks; leaving and coming back clicks once.
    for (v in listOf(0.03, 0.01, 0.03, 0.01)) assertNull(clicks.update(v))
    assertNull(clicks.update(0.1))
    assertEquals(WheelClicks.Click.CENTRE, clicks.update(0.01))
    for (v in listOf(0.05, 0.012, 0.055, 0.0)) assertNull(clicks.update(v))
    // Full lock clicks once, and again only after backing off below 0.94.
    assertEquals(WheelClicks.Click.LOCK, clicks.update(0.996))
    for (v in listOf(0.99, 0.997, 0.95, 1.0)) assertNull(clicks.update(v))
    assertNull(clicks.update(-0.9))
    assertEquals(WheelClicks.Click.LOCK, clicks.update(-1.0))
  }

  @Test fun flightRangesRunLowToHigh() {
    assertEquals(listOf(60.0, 40.0, 25.0), MotionSettings.flightRanges)
    assertTrue(abs(40.0 * 0.875 - 35.0) < 1e-12)
  }

  /** Android's gravity reading (m/s², pointing up from the ground) for a phone held upright with `up` along device x, y. */
  private fun held(upX: Double, upY: Double, tippedBack: Double = 0.0): DeviceGravity {
    val c = kotlin.math.cos(Math.toRadians(tippedBack))
    val s = kotlin.math.sin(Math.toRadians(tippedBack))
    return DeviceGravity.fromAndroid(floatArrayOf((9.81 * upX * c).toFloat(), (9.81 * upY * c).toFloat(), (9.81 * s).toFloat()))
  }

  /** A game opens the cockpit while the phone still points at the TV: that is not the hold to fly from. */
  @Test fun levelIsTheFirstFlyingHoldNotTheFirstReading() {
    var hold = FlyingHold()
    assertNull("aimed like a gun, on its long edge", hold.settle(0.0, 0.0, 0.0))
    assertNull("and resting there", hold.settle(0.0, 1.0, 1.2))
    assertNull("on its way", hold.settle(60.0, 30.0, 1.4))
    assertNull(hold.settle(3.0, 44.0, 1.6))
    assertNull("not at rest yet", hold.settle(2.0, 46.0, 1.8))
    assertEquals(45.0, hold.settle(2.0, 45.0, 1.95)!!, 0.0)
    hold = FlyingHold()
    assertNull(hold.settle(0.0, 88.0, 0.0))
    assertEquals("no flying hold in sight: the usual one", FlyingHold.USUAL, hold.settle(0.0, 88.0, 2.6)!!, 0.0)
  }

  @Test fun levelIsStraightAheadInEveryRotation() {
    // ROTATION_90: the top of the phone to the left, so device +x points up.
    assertEquals(180.0, abs(Motion.screenAngle(held(1.0, 0.0))!!), 1e-9)
    assertEquals(180.0, Motion.levelAngle(Surface.ROTATION_90), 0.0)
    // ROTATION_270: the top to the right, device +x points down.
    assertEquals(Motion.levelAngle(Surface.ROTATION_270), Motion.screenAngle(held(-1.0, 0.0))!!, 1e-9)
    assertEquals(Motion.levelAngle(Surface.ROTATION_0), Motion.screenAngle(held(0.0, 1.0))!!, 1e-9)
    assertEquals(Motion.levelAngle(Surface.ROTATION_180), Motion.screenAngle(held(0.0, -1.0))!!, 1e-9)
    // Held level, whatever the tip back, steering is straight ahead.
    for (rotation in listOf(Surface.ROTATION_90, Surface.ROTATION_270)) {
      val up = if (rotation == Surface.ROTATION_90) 1.0 else -1.0
      for (tip in listOf(0.0, 30.0, 60.0)) {
        assertEquals(0.0, Motion.wrapDegrees(Motion.screenAngle(held(up, 0.0, tip))!! - Motion.levelAngle(rotation)), 1e-6)
      }
    }
  }

  @Test fun turningLikeAWheelToTheRightSteersRight() {
    // Turning the phone clockwise (as seen by the player) by 12°: the up direction turns
    // counter-clockwise by 12° in the phone's own axes.
    val a = Math.toRadians(12.0)
    for ((rotation, sign) in listOf(Surface.ROTATION_90 to 1.0, Surface.ROTATION_270 to -1.0)) {
      val g = held(sign * kotlin.math.cos(a), sign * kotlin.math.sin(a), 35.0)
      assertEquals(12.0, Motion.wrapDegrees(Motion.screenAngle(g)!! - Motion.levelAngle(rotation)), 1e-6)
    }
  }

  @Test fun centreSavesAnOffsetAndClearsNearLevel() {
    assertEquals(0.0, Motion.centreOffset(183.0, 180.0), 0.0)
    assertEquals(0.0, Motion.centreOffset(-178.0, 180.0), 0.0) // 2° past level, across the wrap
    assertEquals(10.0, Motion.centreOffset(-170.0, 180.0), 1e-9)
    assertEquals(-12.0, Motion.centreOffset(168.0, 180.0), 1e-9)
    assertEquals(-4.0, Motion.centreOffset(-4.0, 0.0), 0.0) // 4° is no longer level
  }

  @Test fun nearlyFlatHasNoAngleButATippedPhoneStillSteers() {
    assertNull(Motion.screenAngle(held(1.0, 0.0, 85.0)))
    assertEquals(180.0, abs(Motion.screenAngle(held(1.0, 0.0, 80.0))!!), 1e-6)
  }

  @Test fun smoothingIsOffByDefaultAndOldBuildsDoNotCarryOver() {
    val prefs = MemoryPreferences()
    prefs.edit().putInt("motion.smoothing", 2).apply() // what earlier builds saved
    val settings = MotionSettings(prefs)
    assertEquals(0, settings.smoothing)
    assertNull(settings.filter())
    settings.smoothing = 2
    assertEquals(2, MotionSettings(prefs).smoothing)
    assertTrue(MotionSettings(prefs).filter() != null)
  }

  @Test fun wheelCentreStartsAtLevelAndIsKept() {
    val prefs = MemoryPreferences()
    assertEquals(0.0, MotionSettings(prefs).wheelCentre, 0.0)
    MotionSettings(prefs).wheelCentre = -7.5
    assertEquals(-7.5, MotionSettings(prefs).wheelCentre, 0.0)
  }
}

/** SharedPreferences in memory, for settings tests. */
class MemoryPreferences : SharedPreferences {
  private val values = HashMap<String, Any>()
  override fun getAll(): MutableMap<String, *> = HashMap(values)
  override fun getString(key: String, defValue: String?) = values[key] as? String ?: defValue
  @Suppress("UNCHECKED_CAST")
  override fun getStringSet(key: String, defValues: MutableSet<String>?) = values[key] as? MutableSet<String> ?: defValues
  override fun getInt(key: String, defValue: Int) = values[key] as? Int ?: defValue
  override fun getLong(key: String, defValue: Long) = values[key] as? Long ?: defValue
  override fun getFloat(key: String, defValue: Float) = values[key] as? Float ?: defValue
  override fun getBoolean(key: String, defValue: Boolean) = values[key] as? Boolean ?: defValue
  override fun contains(key: String) = values.containsKey(key)
  override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
  override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
  override fun edit(): SharedPreferences.Editor = Editor()

  private inner class Editor : SharedPreferences.Editor {
    private val changes = HashMap<String, Any?>()
    private var clearing = false
    private fun put(key: String, value: Any?): SharedPreferences.Editor { changes[key] = value; return this }
    override fun putString(key: String, value: String?) = put(key, value)
    override fun putStringSet(key: String, values: MutableSet<String>?) = put(key, values)
    override fun putInt(key: String, value: Int) = put(key, value)
    override fun putLong(key: String, value: Long) = put(key, value)
    override fun putFloat(key: String, value: Float) = put(key, value)
    override fun putBoolean(key: String, value: Boolean) = put(key, value)
    override fun remove(key: String) = put(key, null)
    override fun clear(): SharedPreferences.Editor { clearing = true; return this }
    override fun commit(): Boolean { apply(); return true }
    override fun apply() {
      if (clearing) values.clear()
      for ((k, v) in changes) if (v == null) values.remove(k) else values[k] = v
    }
  }
}
