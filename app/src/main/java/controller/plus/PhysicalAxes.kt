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

  /** Puts one report into [c]. The D-pad and the triggers change only when their axis does, so a pad
   *  that sends them as keys keeps what it holds while its sticks move. */
  fun read(c: Controls, axis: (Int) -> Float) {
    c.axes[0] = axis(MotionEvent.AXIS_X).toDouble()
    c.axes[1] = axis(MotionEvent.AXIS_Y).toDouble()
    c.axes[2] = axis(MotionEvent.AXIS_Z).toDouble()
    c.axes[3] = axis(MotionEvent.AXIS_RZ).toDouble()
    val x = axis(MotionEvent.AXIS_HAT_X)
    val y = axis(MotionEvent.AXIS_HAT_Y)
    if (y != hatY) { c.buttons[12] = if (y < -.5f) 1.0 else 0.0; c.buttons[13] = if (y > .5f) 1.0 else 0.0; hatY = y }
    if (x != hatX) { c.buttons[14] = if (x < -.5f) 1.0 else 0.0; c.buttons[15] = if (x > .5f) 1.0 else 0.0; hatX = x }
    val l = max(axis(MotionEvent.AXIS_LTRIGGER), axis(MotionEvent.AXIS_BRAKE))
    val r = max(axis(MotionEvent.AXIS_RTRIGGER), axis(MotionEvent.AXIS_GAS))
    if (l != left) { c.buttons[6] = l.toDouble().coerceIn(0.0, 1.0); left = l }
    if (r != right) { c.buttons[7] = r.toDouble().coerceIn(0.0, 1.0); right = r }
  }

  companion object {
    /** A pad with trigger axes also sends keys for them, which would read as a full pull at the first touch. */
    fun hasTriggers(device: InputDevice?) = device != null &&
      listOf(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS).any { device.getMotionRange(it) != null }
  }
}
