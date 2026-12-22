package controller.plus

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.play.core.review.ReviewManagerFactory
import kotlin.math.abs

/** One foreground game. No score, result, purchase or network-quality filters. */
internal class PlayedGame {
  private val axes = DoubleArray(4)
  private val buttons = DoubleArray(16)
  private var previous: Long? = null
  private var interrupted = false
  fun pause() { interrupted = true }
  var activeMs = 0L
    private set

  fun controls(input: Controls, now: Long) {
    var changed = false
    for (i in axes.indices) if (abs(axes[i] - input.axes[i]) >= .15) {
      axes[i] = input.axes[i]
      if (abs(axes[i]) >= .15) changed = true
    }
    for (i in buttons.indices) if (abs(buttons[i] - input.buttons[i]) >= .15) {
      buttons[i] = input.buttons[i]
      if (buttons[i] >= .15) changed = true
    }
    if (changed) action(now)
  }

  fun action(now: Long) {
    previous?.let {
      val gap = now - it
      if (gap < 0 || gap >= 90_000L) activeMs = 0
      else if (!interrupted && gap <= 10_000L) activeMs += gap
    }
    interrupted = false
    previous = now
  }

  fun qualifies(now: Long) = previous?.let { activeMs >= 600_000L && now - it in 0L..45_000L } == true
}

/** A late store reply cannot outlive the return to pairing that requested it. */
internal class ReviewWindow {
  class Ticket(val end: Long)
  private var pending: Ticket? = null
  fun arm(now: Long) = Ticket(now).also { pending = it }
  fun cancel(): Boolean { val wasPending = pending != null; pending = null; return wasPending }
  fun current(ticket: Ticket, now: Long) = ticket === pending && now - ticket.end in 2000L..12_000L
  fun claim(ticket: Ticket, now: Long, idle: Boolean): Boolean {
    if (ticket !== pending) return false
    val allowed = idle && current(ticket, now)
    cancel()
    return allowed
  }

  companion object {
    fun due(lastVersion: String?, lastDate: Long, version: String, date: Long) =
      version.isNotBlank() && (lastVersion == null || lastVersion != version &&
        lastDate > 0 && date - lastDate >= 180L * 86_400_000)
  }
}

internal class PlayReview {
  var game = PlayedGame()
    private set
  private val window = ReviewWindow()
  private val handler = Handler(Looper.getMainLooper())

  fun cancel() {
    if (window.cancel()) handler.removeCallbacksAndMessages(null)
  }
  fun pause() { game.pause(); cancel() }

  fun reset() {
    cancel()
    game = PlayedGame()
  }

  fun afterLeaving(activity: Activity, idle: () -> Boolean) {
    if (!BuildConfig.PLAY_REVIEWS || BuildConfig.DEBUG) return
    val prefs = activity.getSharedPreferences("gameReview", Activity.MODE_PRIVATE)
    fun due() = ReviewWindow.due(prefs.getString("version", null), prefs.getLong("date", 0),
      BuildConfig.VERSION_NAME, System.currentTimeMillis())
    if (!due()) return
    cancel()
    val ticket = window.arm(SystemClock.elapsedRealtime())
    handler.postDelayed({
      if (!window.current(ticket, SystemClock.elapsedRealtime()) || !idle() || !due()) return@postDelayed
      // The Google Play task may finish after a new scan, focus loss or activity replacement.
      runCatching {
        val manager = ReviewManagerFactory.create(activity.applicationContext)
        manager.requestReviewFlow().addOnSuccessListener(activity) { info ->
          if (window.claim(ticket, SystemClock.elapsedRealtime(), idle()) && due()) {
            prefs.edit().putString("version", BuildConfig.VERSION_NAME).putLong("date", System.currentTimeMillis()).apply()
            runCatching { manager.launchReviewFlow(activity, info) }
          }
        }
      }
    }, 2100)
  }
}
