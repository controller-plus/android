package controller.plus

import android.content.Context
import android.content.SharedPreferences
import android.view.Surface
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * How the phone controls the game. Every mode writes the standard gamepad layout, so games and
 * the desktop app see an ordinary controller: the wheel steers with the left stick X and drives
 * with the triggers; flight rolls and pitches with the left stick and sets throttle on the right
 * stick Y.
 */
enum class ControllerMode(val title: String) {
  GAMEPAD("Gamepad"), WHEEL("Wheel"), FLIGHT("Flight"), REMOTE("Remote");

  val id get() = name.lowercase()

  companion object {
    fun from(id: String?) = entries.firstOrNull { it.id == id } ?: GAMEPAD
    fun saved(context: Context) = from(prefs(context).getString("controller-mode", null))
    fun hasSaved(context: Context) = prefs(context).contains("controller-mode")
    fun save(context: Context, mode: ControllerMode) = prefs(context).edit().putString("controller-mode", mode.id).apply()
    private fun prefs(context: Context) = context.getSharedPreferences("modes", Context.MODE_PRIVATE)
  }
}

/** A new game's supported modes take precedence over the player's choice for that game only. */
class GameModeSelection {
  private var key: Pair<String, List<ControllerMode>>? = null
  private var supported = emptyList<ControllerMode>()
  val choices get() = supported.ifEmpty { ControllerMode.entries }
  fun receive(title: String, ids: List<String>, current: ControllerMode): ControllerMode {
    val modes = ids.mapNotNull { id -> ControllerMode.entries.firstOrNull { it.id == id } }
    if (modes.isEmpty()) { supported = emptyList(); return current }
    val next = title to modes
    supported = modes
    return if (key != next) { key = next; modes.first() } else choose(current)
  }
  fun choose(mode: ControllerMode) = if (supported.isEmpty() || mode in supported) mode else supported.first()
  fun clear() { key = null; supported = emptyList() }
  /** True for a view from another game that names no modes of its own: the earlier game is over,
   *  so its choice of controller ends. */
  fun endsEarlierGame(title: String, ids: List<String>): Boolean {
    val earlier = key ?: return false
    if (title == earlier.first || ids.any { id -> ControllerMode.entries.any { it.id == id } }) return false
    clear()
    return true
  }
}

/** Report supported mode or Remote hand changes, and repeat the report after a welcome. */
class ControllerModeReporter {
  private var reported: Pair<ControllerMode, String?>? = null
  fun joined() { reported = null }
  fun next(ready: Boolean, kind: String, supported: List<String>, mode: ControllerMode, hand: String = "right"): JSONObject? {
    val remoteHand = if (mode == ControllerMode.REMOTE) (if (hand == "left") "left" else "right") else null
    val report = mode to remoteHand
    if (!ready || kind !in listOf("gamepad", "remote") || mode.id !in supported || reported == report) return null
    reported = report
    return JSONObject().put("mode", mode.id).apply { if (remoteHand != null) put("hand", remoteHand) }
  }
}

/** The player's layout choice wins, including while connected to a computer. PARTS is the
 *  player's own built controller (the Left side, Right side and Shoulders rows): never offered
 *  as a Layout value nor reported; a computer is told the nearest built-in layout instead. */
enum class PadStyle(val id: String, val title: String) {
  AUTO("auto", "Follow the game"), FULL("full", "Two sticks"), CLASSIC("classic", "D-pad"), STICK("stick", "One stick"), TWO("two", "Two buttons"),
  PARTS("parts", "Your own");
  data class Resolved(val complete: Boolean, val twoButtons: Boolean, val analog: Boolean)
  fun resolve(gameWantsComplete: Boolean) = Resolved(if (this == AUTO) gameWantsComplete else this == FULL, this == TWO, this == STICK)
  companion object {
    /** The five Layout values. */
    val choices get() = entries.filter { it != PARTS }
    fun of(id: String?) = entries.firstOrNull { it.id == id }
    fun saved(context: Context) = entries.firstOrNull { it.id == context.getSharedPreferences("controller", Context.MODE_PRIVATE).getString("controller.layout", null) } ?: AUTO
    fun save(context: Context, style: PadStyle) { context.getSharedPreferences("controller", Context.MODE_PRIVATE).edit().putString("controller.layout", style.id).apply() }
    /** The player's own built controller, kept while Layout is PARTS (and after, for next time). */
    fun ownParts(context: Context): GamepadParts.Parts? = context.getSharedPreferences("controller", Context.MODE_PRIVATE).getString("controller-parts", null)
      ?.let { runCatching { GamepadParts.normalize(org.json.JSONObject(it)) }.getOrNull() }
    fun saveOwnParts(context: Context, parts: GamepadParts.Parts) {
      context.getSharedPreferences("controller", Context.MODE_PRIVATE).edit().putString("controller-parts", parts.plain.json().toString()).apply()
    }
  }
}

/** The few settings the modes need, with good defaults. */
class MotionSettings(private val d: SharedPreferences) {
  constructor(context: Context) : this(context.getSharedPreferences("modes", Context.MODE_PRIVATE))
  /** What the phone's volume buttons do in a game, in every mode. */
  internal var volumeKeys: VolumeKeys.Choice
    get() = VolumeKeys.Choice.of(d.getString("volume.keys", null))
    set(v) = d.edit().putString("volume.keys", v.id).apply()
  /** Wheel: steer by turning the phone (true) or by dragging the wheel. */
  var tiltSteering: Boolean
    get() = d.getBoolean("wheel.tilt", true)
    set(v) = d.edit().putBoolean("wheel.tilt", v).apply()
  /** Wheel: degrees of phone rotation from full left to full right. */
  var wheelRange: Double
    get() = d.getFloat("wheel.range", 90f).toDouble()
    set(v) = d.edit().putFloat("wheel.range", v.toFloat()).apply()
  /** Wheel: the gas keeps the level the thumb leaves it at (true), or is a pedal that springs back. */
  var gasStays: Boolean
    get() = d.getBoolean("wheel.gas.stays", true)
    set(v) = d.edit().putBoolean("wheel.gas.stays", v).apply()
  /** Flight: fly by tilting the phone (true) or by dragging the instrument like a stick. */
  var tiltFlight: Boolean
    get() = d.getBoolean("flight.tilt", true)
    set(v) = d.edit().putBoolean("flight.tilt", v).apply()
  var relativeStick: Boolean
    get() = d.getBoolean("stick.relative",false)
    set(v) = d.edit().putBoolean("stick.relative",v).apply()
  var centerTick: Boolean
    get() = d.getBoolean("stick.tick",false)
    set(v) = d.edit().putBoolean("stick.tick",v).apply()
  var analogTrigger: Boolean
    get() = d.getBoolean("trigger.drag",false)
    set(v) = d.edit().putBoolean("trigger.drag",v).apply()
  var triggerThrottle: Boolean
    get() = d.getBoolean("flight.trigger",true)
    set(v) = d.edit().putBoolean("flight.trigger",v).apply()
  var invertPitch: Boolean
    get() = d.getBoolean("flight.invert", false)
    set(v) = d.edit().putBoolean("flight.invert", v).apply()
  /**
   * Tilt smoothing: 0 off, 1 light, 2 normal, 3 strong. Off by default: the fused gravity sensor
   * is already steady, and any filter makes the wheel trail the hands. (A new key, so earlier
   * builds' heavier setting does not carry over.)
   */
  var smoothing: Int
    get() = d.getInt("motion.smoothing.v2", 0).coerceIn(0, 3)
    set(v) = d.edit().putInt("motion.smoothing.v2", v.coerceIn(0, 3)).apply()
  /** Wheel: straight ahead, in degrees from level. Level is straight until CENTER sets another. */
  var wheelCentre: Double
    get() = d.getFloat("wheel.centre", 0f).toDouble()
    set(v) = d.edit().putFloat("wheel.centre", v.toFloat()).apply()
  /** Wheel dead zone around straight ahead, in percent of full lock. */
  var deadzonePercent: Int
    get() = d.getInt("wheel.deadzone", 2).coerceIn(0, 20)
    set(v) = d.edit().putInt("wheel.deadzone", v).apply()
  val deadzone get() = deadzonePercent / 100.0
  /** Flight: degrees of roll / pitch for full deflection (smaller is more sensitive). */
  var flightRange: Double
    get() = d.getFloat("flight.range", 40f).toDouble()
    set(v) = d.edit().putFloat("flight.range", v.toFloat()).apply()

  /** A one-euro filter tuned for degrees at the chosen smoothing (null when off). */
  fun filter(): OneEuro? = when (smoothing) {
    0 -> null
    1 -> OneEuro(minCutoff = 2.2, beta = 0.08)
    3 -> OneEuro(minCutoff = 0.6, beta = 0.03)
    else -> OneEuro(minCutoff = 1.2, beta = 0.05)
  }

  companion object {
    /**
     * Flight: the hold that counts as level (roll offset from the horizon, pitch from upright),
     * in degrees. Taken from the first reading after launch and by LEVEL, then kept for the app's
     * life, so closing settings or switching modes never moves it.
     */
    var flightLevel: Pair<Double, Double>? = null
    val smoothingNames = listOf("Off", "Light", "Normal", "Strong")
    /** Flight sensitivity: degrees for full deflection, low to high. */
    val flightRanges = listOf(60.0, 40.0, 25.0)
    val flightRangeNames = listOf("Low", "Normal", "High")
  }
}

/**
 * One-euro filter (Casiez, Roussel and Vogel, 2012): strong smoothing while the phone is held
 * still, almost no lag when it turns fast. Cutoffs in hertz, time in seconds, values in degrees.
 */
class OneEuro(val minCutoff: Double, val beta: Double, val derivativeCutoff: Double = 1.0) {
  private var last: Double? = null
  private var lastTime = 0.0
  private var speed = 0.0

  private fun alpha(cutoff: Double, dt: Double) = 1 / (1 + 1 / (2 * PI * cutoff * dt))

  fun filter(value: Double, time: Double): Double {
    val previous = last
    if (previous == null) {
      last = value
      lastTime = time
      return value
    }
    // A repeated timestamp adds nothing; the next sample carries the change.
    if (time <= lastTime) return previous
    val dt = min(0.1, time - lastTime)
    speed += alpha(derivativeCutoff, dt) * ((value - previous) / dt - speed)
    val out = previous + alpha(minCutoff + beta * abs(speed), dt) * (value - previous)
    last = out
    lastTime = time
    return out
  }

  fun reset() {
    last = null
    lastTime = 0.0
    speed = 0.0
  }
}

/** Gravity in device axes, in g, with Core Motion's sign (a phone lying face up reads z = -1). */
data class DeviceGravity(val x: Double, val y: Double, val z: Double) {
  companion object {
    /** Android's TYPE_GRAVITY (m/s², the reaction to gravity: face up reads z = +9.81) to the same axes as iOS. */
    fun fromAndroid(values: FloatArray) = DeviceGravity(-values[0] / 9.81, -values[1] / 9.81, -values[2] / 9.81)
  }
}

/** Wheel detent and lock clicks with hysteresis: a steady hand never makes them chatter. */
class WheelClicks {
  enum class Click { CENTRE, LOCK }
  private var inDetent = true
  private var atLock = false

  /** The click to play for this steering value (-1..1), if any. */
  fun update(steer: Double): Click? {
    val a = abs(steer)
    var out: Click? = null
    if (a < 0.015) {
      if (!inDetent) { inDetent = true; out = Click.CENTRE }
    } else if (a > 0.06) inDetent = false
    if (a > 0.995) {
      if (!atLock) { atLock = true; out = Click.LOCK }
    } else if (a < 0.94) atLock = false
    return out
  }
}

object Motion {
  /** A dead zone around zero, rescaled so the rest of the travel still reaches full lock. */
  fun deadzone(v: Double, dz: Double): Double = if (abs(v) <= dz) 0.0 else Math.signum(v) * (abs(v) - dz) / (1 - dz)

  fun wrapDegrees(a: Double): Double {
    var x = a % 360
    if (x > 180) x -= 360
    if (x < -180) x += 360
    return x
  }

  /** Rotation of the phone in its screen plane (wheel / roll), in degrees; null within ~7° of flat. */
  fun screenAngle(g: DeviceGravity): Double? {
    if (!g.x.isFinite() || !g.y.isFinite() || !g.z.isFinite() || hypot(g.x, g.y) <= 0.12) return null
    return Math.toDegrees(atan2(g.y, g.x))
  }

  /**
   * [screenAngle] when the phone is held level in this display rotation (Surface.ROTATION_*), so
   * straight ahead never depends on how the phone was held when a screen appeared. ROTATION_90 is
   * the usual landscape (top of the phone to the left, gravity along -x); ROTATION_270 is the
   * other way round (gravity along +x).
   */
  fun levelAngle(rotation: Int): Double = when (rotation) {
    Surface.ROTATION_0 -> -90.0
    Surface.ROTATION_180 -> 90.0
    Surface.ROTATION_270 -> 0.0
    else -> 180.0
  }

  /** CENTER / LEVEL: the offset from level that becomes straight ahead; within 4° of level it clears to 0. */
  fun centreOffset(angle: Double, level: Double): Double {
    val offset = wrapDegrees(angle - level)
    return if (abs(offset) < 4) 0.0 else offset
  }

  /** How far the screen faces up (flight pitch), in degrees. */
  fun faceUpAngle(g: DeviceGravity) = Math.toDegrees(atan2(-g.z, hypot(g.x, g.y)))
}

/**
 * Finds the hold a flight stick counts from. A game can open the cockpit while the phone still
 * points at the TV, as a Remote does, so the first reading is often not how the player flies.
 * Level is the first rest with the wings about level and the screen tipped toward the player.
 * Without such a rest within two and a half seconds it is the usual hold. LEVEL sets any other.
 */
class FlyingHold {
  private var since: Double? = null
  private var rest: Pair<Double, Double>? = null
  private var restAt = 0.0

  /** Angles in degrees, time in seconds. The pitch that counts as level, once it is known. */
  fun settle(roll: Double, pitch: Double, time: Double): Double? {
    if (abs(roll) > 35) { reset(); return null }
    val began = since ?: time.also { since = it }
    if (rest?.let { abs(it.first - roll) > 6 || abs(it.second - pitch) > 6 } != false) { rest = roll to pitch; restAt = time }
    if (pitch in 12.0..68.0 && time - restAt >= .3) return pitch
    return if (time - began >= 2.5) USUAL else null
  }

  fun reset() { since = null; rest = null }

  companion object { const val USUAL = 40.0 }
}
