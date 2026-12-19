package controller.plus

import android.content.Context

/**
 * What the controller's own LCD says before a game (Kaan, 18 Dec 2026): big words, SCAN QR CODE
 * ON YOUR GAME OR COMPUTER, with an arrow at the lit SCAN QR key; START is ENTER CODE, and the
 * accept key (A, or Cross with shapes; FIRE on the flight; the Remote's main key) plays on the
 * computer this phone used last, drawn on the glass as that key before the words that say which.
 * MENU opens everything else. Tapping the words scans too.
 */
class PairingBay(private val context: Context, private var screen: LCDScreen) {
  sealed class Mode {
    object Pair : Mode()
    data class Waiting(val game: String) : Mode()
  }

  var onScan: () -> Unit = {}
  var onLeave: () -> Unit = {}
  /** How many computers this phone remembers. */
  var computers = 0
  /** The computer this phone played on last: the accept key plays on it from the home. */
  var lastComputer: String? = null
    set(value) { val changed = field != value; field = value; if (changed && active) refresh() }
  var mode: Mode = Mode.Pair; private set
  /** True while the pairing words own the LCD. */
  var active = false; private set
  private var shown: LCDPrompt? = null
  private val haptics = Haptics.get(context)

  /** Moves the words onto another controller's LCD (gamepad, wheel, flight or Remote). */
  fun attach(next: LCDScreen) {
    if (screen === next) return
    clear()
    screen = next
    if (active) refresh()
  }

  fun show(next: Mode) {
    active = true
    setMode(next)
  }

  fun hide() {
    active = false
    clear()
  }

  fun setMode(next: Mode) {
    mode = next
    if (active) refresh()
  }

  private fun clear() {
    if (shown != null && screen.prompt === shown) screen.prompt = null
    shown = null
  }

  /** Puts the words back on the screen (after a menu closes, for example). */
  fun refresh() {
    if (!active) return
    val next = when (val current = mode) {
      Mode.Pair -> LCDPrompt(tr("Scan QR code"), tr("on your game or computer"), lastComputer?.let { tr("play on {0}", it) } ?: "",
        footerKey = lastComputer != null, pointsAtScanKey = true) { onScan() }
      is Mode.Waiting -> LCDPrompt(current.game, tr("Waiting for the game"), tr("Tap here to leave")) { onLeave() }
    }
    shown = next
    screen.prompt = next
  }

  fun say(text: String, seconds: Double = 2.6) = screen.say(text, seconds)

  fun connected(player: String) {
    screen.say(tr("{0} · connected", player), 1.8)
    haptics.play(Haptics.Kind.SUCCESS)
  }
}
