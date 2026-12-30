package controller.plus

/**
 * A phone that remembers no computer and has never been in a game. Whoever holds it has not seen a
 * code yet, so every screen that asks for one says where it is: controller.plus, opened on a computer,
 * shows a game with its QR code. Nothing needs to be installed there. The same words as on iPhone.
 */
internal object Newcomer {
  /** Kept once a game or a computer was ready to play: from then on the short words are enough. */
  const val KEY = "played-once"
  /** Set by the activity, which knows the remembered computers and [KEY]. */
  @Volatile var here = false

  /** Under SCAN QR CODE on the controller's own screen. */
  fun home() = tr("Open controller.plus on your computer")
  /** Over the camera, and first in a report. */
  fun scan() = tr("Open controller.plus on your computer. Point your phone at the QR code on that page.")
  /** Beside WEBSITE / APP under the camera: the key opens the page that shows where the code is. */
  fun sign() = tr("No QR code? See where to find it.")
  /** ENTER CODE, and its answer to a code nobody has. */
  fun type() = tr("Open controller.plus on your computer. Type the code under the QR code on that page.")
  fun notFound() = tr("Code not found. Open controller.plus on your computer. Use the code under the QR code on that page.")
  /** S2, a QR code of something else: English here, translated where it is shown ([AppStatus]). */
  const val OTHER_CODE = "This is not a Controller+ code. Open controller.plus on your computer and scan the code on that page."
}

/**
 * "Did it work?": one question in the life of an install, when somebody's first game, or first
 * computer, is over and the home shows again in the same run of the app. Never for somebody who has
 * played before. [installed]: when this phone got the app, in milliseconds.
 */
internal class FirstGame(private val installed: Long, private val played: () -> Boolean, private val keep: () -> Unit) {
  private var open = false
  /** At the start: a phone that remembers a computer has played, whatever an older version kept about it. */
  fun remembers(computers: Int) { if (computers > 0 && !played()) keep() }
  /** A game or a computer is ready to play. */
  fun ready() {
    if (played()) return
    keep()
    open = installed >= KEPT_SINCE
  }
  /** The player left for the home. True once, when the question comes now. */
  fun over() = open.also { open = false }

  companion object {
    /** Midnight before 29 December 2026 (UTC): the app from Google Play keeps [Newcomer.KEY] since
     *  the day before. An older install may have played without a trace. */
    const val KEPT_SINCE = 1_798_502_400_000L
  }
}
