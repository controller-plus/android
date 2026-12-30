package controller.plus

import android.app.Activity
import android.content.Intent
import android.net.Uri

/**
 * controller.plus from the phone: WEBSITE / APP opens the page with the way to a computer
 * ([ComputerPage]), which sends the link there or opens the website here, and SHARE sends the link.
 * The same words on iPhone. Tests record the intents through [launcher] instead of starting them.
 */
internal object DesktopLink {
  const val SHARE_TEXT = "Turn your phone into a gamepad: get the free Controller+ desktop app at https://controller.plus/?ref=app-share"
  const val OPEN_URL = "https://controller.plus/?ref=app-open"
  /** The scanner's line above its keys while no computer is saved: the free app, for everybody who has played. */
  const val SCANNER_LINE = "For all your other games: the free app for Mac, Windows and Linux."
  /** WEBSITE / APP's own teal: no other key uses it. */
  const val TEAL = "#18b4c8"
  @Volatile var launcher: ((Intent) -> Unit)? = null

  /** The line in the player's language: where a code is for somebody who has never played, else [SCANNER_LINE]. */
  fun scannerLine() = if (Newcomer.here) Newcomer.sign() else tr("For all your other games: the free app for Mac, Windows and Linux.")
  /** [SHARE_TEXT] in the player's language; the link is always the same. */
  fun shareText() = tr("Turn your phone into a gamepad: get the free Controller+ desktop app at {0}", "https://controller.plus/?ref=app-share")
  fun shareIntent(): Intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText())
  fun openIntent(): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(OPEN_URL))
  /** [surface]: "computer", "settings" or "scanner", for the usage event (nothing is recorded with Usage data off). */
  fun open(activity: Activity, surface: String) {
    Analytics.track("desktop_link_open", mapOf("surface" to surface))
    VisitLog.shared.leaves("site")
    launch(activity, openIntent()) { it }
  }
  fun share(activity: Activity, surface: String) {
    Analytics.track("desktop_link_share", mapOf("surface" to surface))
    launch(activity, shareIntent()) { Intent.createChooser(it, null) }
  }
  private fun launch(activity: Activity, intent: Intent, wrap: (Intent) -> Intent) {
    launcher?.let { it(intent); return }
    runCatching { activity.startActivity(wrap(intent)) }
  }
}
