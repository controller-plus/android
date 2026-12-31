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
    /** [game] is the game's own title ([isName]: capitals by the name rule) or the app's words. */
    data class Waiting(val game: String, val isName: Boolean = false) : Mode()
  }

  var onScan: () -> Unit = {}
  var onPractice: () -> Unit = {}
  private var hint = false
  var offersPractice = false
    set(value) {
      if (value == field) return
      field = value
      touched()
    }
  private val alternate = object : Runnable {
    override fun run() {
      if (!active || mode != Mode.Pair || !offersPractice) return
      hint = !hint
      refresh()
      screen.postDelayed(this, 4000)
    }
  }

  fun touched(held: Boolean = false) {
    screen.removeCallbacks(alternate)
    if (held) return
    if (hint) { hint = false; refresh() }
    if (active && mode == Mode.Pair && offersPractice) screen.postDelayed(alternate, 6000)
  }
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
    if (active) { refresh(); touched() }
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
    if (active) { refresh(); touched() }
  }

  private fun clear() {
    screen.removeCallbacks(alternate)
    hint = false
    if (shown != null && screen.prompt === shown) screen.prompt = null
    shown = null
  }

  /** Puts the words back on the screen (after a menu closes, for example). */
  fun refresh() {
    if (!active) return
    val next = when (val current = mode) {
      Mode.Pair -> if (hint && offersPractice) LCDPrompt(tr("NO COMPUTER HERE?"), tr("PRESS PRACTICE"), pointsAtPracticeKey = true) { onPractice() }
      else LCDPrompt(tr("Scan QR code"), if (Newcomer.here) Newcomer.home() else tr("on your game or computer"), lastComputer?.let { tr("play on {0}", it) } ?: "",
        footerKey = lastComputer != null, pointsAtScanKey = true,
        footerParts = lastComputer?.let { L10n.formatParts("play on {0}", arrayOf(L10n.Name(it))) }) { onScan() }
      is Mode.Waiting -> LCDPrompt(current.game, tr("Waiting for the game"), tr("Tap here to leave"), titleIsName = current.isName) { onLeave() }
    }
    shown = next
    screen.prompt = next
  }

  fun say(text: String, seconds: Double = 2.6, fromGame: Boolean = false) = screen.say(text, seconds, fromGame)
  /** The app's line with a computer's name in it ("CONNECTING TO {0}"): the name by the name rule. */
  fun say(parts: List<L10n.Part>, seconds: Double = 2.6) = screen.say(parts, seconds)

  /** [player] is the pad's player line; [isName] when it is the game's label for the player. */
  fun connected(player: String, isName: Boolean = false) {
    screen.say(L10n.formatParts("{0} · connected", arrayOf(if (isName) L10n.Name(player) else player), valuesOwn = true), 1.8)
    haptics.play(Haptics.Kind.SUCCESS)
  }
}
