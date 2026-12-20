package controller.plus

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Where Android opens the verified link https://controller.plus/j (the computer's QR code scanned
 * with the phone's camera, or the link tapped). It draws nothing: it hands the link to the one
 * controller screen and closes.
 *
 * Opened directly, MainActivity (launch mode standard) would open a second controller on top of a
 * running one, in this task or the camera's, with its own connection. From here a running controller
 * gets the link in onNewIntent (CLEAR_TOP with SINGLE_TOP) and a closed one starts with it. This
 * activity has no task of its own in Recents (an empty task affinity, excluded from Recents).
 */
class JoinLinkActivity : Activity() {
  override fun onCreate(state: Bundle?) {
    super.onCreate(state)
    val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data?.takeIf { JoinLink.matches(it.toString()) }
    val next = Intent(this, MainActivity::class.java)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    // Anything else opens the controller as the launcher does.
    if (link != null) next.setAction(Intent.ACTION_VIEW).setData(link)
    startActivity(next)
    finish()
  }
}
