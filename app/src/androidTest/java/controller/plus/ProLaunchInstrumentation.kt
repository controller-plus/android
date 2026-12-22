package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle

/** Run in a disposable debug install. No Google Play account, storefront or network required. */
class ProLaunchInstrumentation : Instrumentation() {
  private val mix = ControllerLook("#9b5cff", "cobalt", "paper", "aurora")
  private var expected = true
  private var launches = 0

  override fun onCreate(args: Bundle?) { super.onCreate(args); start() }

  // Inspect synchronously, after onCreate and before the first draw or a billing callback.
  override fun callActivityOnCreate(activity: Activity, state: Bundle?) {
    super.callActivityOnCreate(activity, state)
    if (activity !is MainActivity) return
    fun field(name: String) = MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(activity)
    val pad = field("pad") as ControllerPad
    val purchases = field("purchases") as Purchases
    check(purchases.entitled == expected && pad.proActive == expected)
    check(purchases.proof == null)
    check(pad.look == if (expected) mix else ControllerLook.matched("classic"))
    check(pad.pixelFX == if (expected) PixelFX.STARS else PixelFX.OFF)
    val press = PressFeedback.get(activity)
    check(press.sound == PressFeedback.Sound.CHIME)
    check(press.effectiveSound == if (expected) PressFeedback.Sound.CHIME else PressFeedback.Sound.CLICK)
    check(LookStore(activity.getPreferences(0)).committed == mix)
    launches++
  }

  override fun onStart() {
    val result = Bundle()
    val ledger = targetContext.getSharedPreferences("purchases", 0)
    val prefs = targetContext.getSharedPreferences(MainActivity::class.java.name, 0)
    val sounds = targetContext.getSharedPreferences("feedback", 0)
    val affected = mapOf(ledger to listOf("localLifetime", "localSubscription", "localSubscriptionChecked"),
      prefs to listOf("controller-look", "controller-skin", "controller-pixel-fx"), sounds to listOf("press.sound"))
    val prior = affected.mapValues { (file, keys) -> file.all.filterKeys { it in keys } }
    var code = Activity.RESULT_CANCELED
    try {
      check(mix.valid && mix.needsPro)
      LookStore(prefs).commit(mix)
      prefs.edit().putString("controller-pixel-fx", "stars").commit()
      sounds.edit().putString("press.sound", "chime").commit()
      for (plan in listOf(ProPlan.LIFETIME, null, ProPlan.YEARLY)) {
        expected = plan != null
        ledger.edit().putBoolean("localLifetime", plan == ProPlan.LIFETIME)
          .putString("localSubscription", plan?.takeIf { it.subscription }?.productId)
          .putLong("localSubscriptionChecked", System.currentTimeMillis()).commit()
        val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
          .putExtra("free-preview", true))
        runOnMainSync { activity.finish() }
        waitForIdleSync()
      }
      check(launches == 3)
      result.putString("stream", "PASS: lifetime, revoked, renewed. Saved colors, sparks and sound before first draw.")
      code = Activity.RESULT_OK
    } catch (error: Throwable) {
      result.putString("stream", error.stackTraceToString())
    } finally {
      for ((file, keys) in affected) {
        val editor = file.edit()
        for (key in keys) when (val v = prior[file]?.get(key)) {
          is String -> editor.putString(key, v)
          is Boolean -> editor.putBoolean(key, v)
          is Long -> editor.putLong(key, v)
          else -> editor.remove(key)
        }
        editor.commit()
      }
      finish(code, result)
    }
  }
}
