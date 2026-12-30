package controller.plus

import android.view.InputDevice
import android.view.MotionEvent
import kotlin.math.max

/**
 * What a gamepad connected to this phone sends as axes: its sticks, its triggers and, on most pads, the
 * D-pad (a "hat"). The other buttons come as keys. One of these per gamepad.
 */
internal class PhysicalAxes {
  private var hatX = 0f
  private var hatY = 0f
  private var left = 0f
  private var right = 0f
  /** Where the left stick stands. */
  private var x = 0f
  private var y = 0f
  /** The arrow the left stick holds in a game's list (0: none), and whether it may hold one: a stick
   *  that was pushed as the list opened rests first. */
  private var arrow = 0
  private var rested = true

  /** Puts one report into [c]. The D-pad and the triggers change only when their axis does, so a pad
   *  that sends them as keys keeps what it holds while its sticks move. */
  fun read(c: Controls, axis: (Int) -> Float) {
    x = axis(MotionEvent.AXIS_X); y = axis(MotionEvent.AXIS_Y)
    c.axes[0] = x.toDouble()
    c.axes[1] = y.toDouble()
    c.axes[2] = axis(MotionEvent.AXIS_Z).toDouble()
    c.axes[3] = axis(MotionEvent.AXIS_RZ).toDouble()
    readHat(c, axis)
    val l = max(axis(MotionEvent.AXIS_LTRIGGER), axis(MotionEvent.AXIS_BRAKE))
    val r = max(axis(MotionEvent.AXIS_RTRIGGER), axis(MotionEvent.AXIS_GAS))
    if (l != left) { c.buttons[6] = l.toDouble().coerceIn(0.0, 1.0); left = l }
    if (r != right) { c.buttons[7] = r.toDouble().coerceIn(0.0, 1.0); right = r }
  }

  /** Puts one report into [c] while a game has its list open ([GameMenu]): the D-pad, and the left stick
   *  as its arrows. The list gets no stick and no trigger. */
  fun readList(c: Controls, axis: (Int) -> Float) {
    x = axis(MotionEvent.AXIS_X); y = axis(MotionEvent.AXIS_Y)
    readHat(c, axis)
    val way = (12..15).maxByOrNull(::pushed)!!
    if (!rested) { rested = pushed(way) < LETS_GO; return }
    val next = if (pushed(way) >= PRESSES) way else if (arrow != 0 && pushed(arrow) < LETS_GO) 0 else arrow
    if (next == arrow) return
    if (arrow != 0) c.buttons[arrow] = 0.0
    if (next != 0) c.buttons[next] = 1.0
    arrow = next
  }

  /** A game's list opens or closes. An arrow held by the stick or the D-pad counts again only after it was
   *  let go. The sticks and the triggers are positions: they count at once, with the pad's next report. */
  fun turn() {
    left = 0f; right = 0f
    arrow = 0; rested = (12..15).all { pushed(it) < LETS_GO }
  }

  private fun readHat(c: Controls, axis: (Int) -> Float) {
    val x = axis(MotionEvent.AXIS_HAT_X)
    val y = axis(MotionEvent.AXIS_HAT_Y)
    if (y != hatY) { c.buttons[12] = if (y < -.5f) 1.0 else 0.0; c.buttons[13] = if (y > .5f) 1.0 else 0.0; hatY = y }
    if (x != hatX) { c.buttons[14] = if (x < -.5f) 1.0 else 0.0; c.buttons[15] = if (x > .5f) 1.0 else 0.0; hatX = x }
  }

  /** How far the left stick is pushed in the direction of an arrow (12 to 15). */
  private fun pushed(arrow: Int) = when (arrow) { 12 -> -y; 13 -> y; 14 -> -x; else -> x }

  companion object {
    /** The left stick is an arrow of a game's list from here on, until it is back under [LETS_GO]. */
    const val PRESSES = .6f
    const val LETS_GO = .4f
    /** The keys that work a game's list: the bottom one is the check, the right one goes back, START and the arrows. */
    private fun worksList(button: Int) = button == 0 || button == 1 || button == 9 || button in 12..15
    /** Whether a key of the pad counts. One that is held repeats, and that is no press, least of all for a
     *  [list] that came or went meanwhile. The list gets its own keys only. */
    fun counts(button: Int, down: Boolean, repeats: Int, list: Boolean) = !(down && repeats > 0) && (!list || worksList(button))

    /** A pad with trigger axes also sends keys for them, which would read as a full pull at the first touch. */
    fun hasTriggers(device: InputDevice?) = device != null &&
      listOf(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS).any { device.getMotionRange(it) != null }
  }
}
