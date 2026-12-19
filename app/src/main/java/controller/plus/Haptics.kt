package controller.plus

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Haptics for the controller, the Android side of iOS's prepared feedback generators: every
 * effect is built once up front so a press plays at once. Uses rich primitives where the phone
 * supports them (crisp clicks, a firmer thud for shoulders, a soft tick on release), predefined
 * effects on Android 10, and the view's haptic feedback before that. Strength follows the
 * Button haptics setting: Light halves the impacts, Strong makes presses heavy.
 */
class Haptics private constructor(context: Context) {
  enum class Kind { BUTTON, DPAD, SHOULDER, SMALL, RELEASE, EDGE, TICK, SUCCESS, WARNING }

  private val press = PressFeedback.get(context)
  private val vibrator: Vibrator? =
    if (Build.VERSION.SDK_INT >= 31) (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
  /** Effects for each strength: index 1 light, 2 normal, 3 strong. */
  private val effects = Array(4) { HashMap<Kind, VibrationEffect>() }
  /** A view for the oldest fallback (performHapticFeedback). */
  var view: View? = null

  val enabled get() = level > 0

  /** Button haptics only; Game rumble is controlled by FeedbackPlayer. */
  var level: Int
    get() = press.haptics
    set(value) { press.haptics = value }

  init {
    for (level in 1..3) prepare(level)
  }

  private fun prepare(level: Int) {
    val v = vibrator ?: return
    if (!v.hasVibrator()) return
    val set = effects[level]
    val k = if (level == 1) 0.5f else 1f
    if (Build.VERSION.SDK_INT >= 30) {
      fun primitive(id: Int, scale: Float, fallback: Int): VibrationEffect =
        if (v.areAllPrimitivesSupported(id)) VibrationEffect.startComposition().addPrimitive(id, scale).compose()
        else VibrationEffect.createPredefined(fallback)
      val click = VibrationEffect.Composition.PRIMITIVE_CLICK
      val tick = VibrationEffect.Composition.PRIMITIVE_TICK
      val thud = VibrationEffect.Composition.PRIMITIVE_THUD
      val lowTick = if (Build.VERSION.SDK_INT >= 31) VibrationEffect.Composition.PRIMITIVE_LOW_TICK else tick
      val light = if (level == 1) VibrationEffect.EFFECT_TICK else VibrationEffect.EFFECT_CLICK
      // Strong presses are heavy clicks; strong shoulders a full thud.
      set[Kind.BUTTON] = if (level == 3) VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK) else primitive(click, k, light)
      set[Kind.DPAD] = primitive(click, 0.75f * k, light)
      set[Kind.SHOULDER] = when {
        v.areAllPrimitivesSupported(thud) -> VibrationEffect.startComposition().addPrimitive(thud, if (level == 3) 1f else 0.55f * k).compose()
        level == 3 -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
        else -> primitive(click, k, if (level == 1) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_HEAVY_CLICK)
      }
      set[Kind.SMALL] = primitive(tick, 0.85f * k, VibrationEffect.EFFECT_TICK)
      set[Kind.RELEASE] = primitive(lowTick, 0.5f * k, VibrationEffect.EFFECT_TICK)
      set[Kind.EDGE] = primitive(tick, 0.5f * k, VibrationEffect.EFFECT_TICK)
      set[Kind.TICK] = primitive(tick, 0.6f, VibrationEffect.EFFECT_TICK)
      set[Kind.SUCCESS] = VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
      set[Kind.WARNING] = VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
    } else if (Build.VERSION.SDK_INT >= 29) {
      val press = when (level) { 1 -> VibrationEffect.EFFECT_TICK; 3 -> VibrationEffect.EFFECT_HEAVY_CLICK; else -> VibrationEffect.EFFECT_CLICK }
      set[Kind.BUTTON] = VibrationEffect.createPredefined(press)
      set[Kind.DPAD] = VibrationEffect.createPredefined(if (level == 1) VibrationEffect.EFFECT_TICK else VibrationEffect.EFFECT_CLICK)
      set[Kind.SHOULDER] = VibrationEffect.createPredefined(if (level == 1) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_HEAVY_CLICK)
      set[Kind.SMALL] = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
      set[Kind.RELEASE] = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
      set[Kind.EDGE] = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
      set[Kind.TICK] = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
      set[Kind.SUCCESS] = VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
      set[Kind.WARNING] = VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
    }
  }

  fun play(kind: Kind) {
    val level = level
    if (level == 0) return
    val effect = effects[level][kind]
    val v = vibrator
    if (effect != null && v != null) {
      if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
      else @Suppress("DEPRECATION") v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
      return
    }
    // Android 8 and 9: the view's own feedback.
    val constant = when (kind) {
      Kind.TICK, Kind.EDGE, Kind.RELEASE, Kind.SMALL -> HapticFeedbackConstants.CLOCK_TICK
      Kind.SHOULDER, Kind.WARNING -> if (level == 1) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.LONG_PRESS
      Kind.BUTTON -> if (level == 1) HapticFeedbackConstants.CLOCK_TICK else if (level == 3) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.VIRTUAL_KEY
      else -> if (level == 1) HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.VIRTUAL_KEY
    }
    view?.performHapticFeedback(constant)
  }

  fun tick() = play(Kind.TICK)

  companion object {
    @Volatile private var instance: Haptics? = null
    fun get(context: Context): Haptics = instance ?: synchronized(this) { instance ?: Haptics(context.applicationContext).also { instance = it } }
  }
}
