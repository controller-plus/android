package controller.plus

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.asin
import kotlin.math.min

/** The core owns one machine. Only its stateless sound renderer runs off the UI thread. */
internal object Pocket {
  init { System.loadLibrary("pocket") }
  external fun boot(mode: Int, seed: Int): Int
  external fun pad(): ByteBuffer
  external fun picture(): ByteBuffer
  external fun captions(): ByteBuffer
  external fun render(): Int
  external fun width(): Int
  external fun height(): Int
  external fun choice(): Int
  external fun sticks(): Int
  external fun score(): Int
  external fun best(): Int
  external fun soundCount(): Int
  external fun sound(id: Int, samples: ByteBuffer, rate: Int): Int
  external fun nextSound(): Int
  external fun nextBuzz(): Int
  external fun word(index: Int): String
  external fun gameId(index: Int): String
  external fun keyCode(which: Int): Int
  external fun keyLabel(which: Int): String
  external fun keyLook(which: Int): String
  external fun keyNeeds(which: Int): Float
  external fun charge(): Float
  external fun setBest(index: Int, score: Int)
  external fun shapes(on: Boolean)
  external fun button(index: Int, rgb: Int)
  external fun leave()
  external fun tick(): Int
  external fun choose(index: Int)
  external fun begin()
  external fun over()
  external fun bot()
}

/** Keep the fraction of a step across refreshes, including on 90 and 120 Hz screens. */
internal class PocketClock {
  private var last = -1L
  private var balance = 0L
  fun reset() { last = -1L; balance = 0 }
  fun steps(now: Long): Int {
    val elapsed = if (last < 0) 0 else now - last
    last = now
    if (elapsed !in 0..250_000_000L) { balance = 0; return 0 }
    balance += elapsed * 60
    val steps = min(6, (balance / 1_000_000_000L).toInt())
    balance %= 1_000_000_000L
    return steps
  }
}

/** Nintendo swaps both pairs on the pad. The same swap maps a press to a game key and back. */
internal fun practiceButton(mode: ControllerMode, labels: FaceLabelSet, index: Int) =
  if (mode == ControllerMode.GAMEPAD && !labels.confirmsAtBottom) index xor 1 else index

internal class PocketControls(private val mode: ControllerMode, buffer: ByteBuffer) {
  private val pad = buffer.order(ByteOrder.nativeOrder())
  private var latched = 0
  private var held = 0
  private var peakGas = 0f
  private var orientation = -1
  private var centreX = Double.NaN
  private var centreY = Double.NaN
  private var tiltX = 0f
  private var tiltY = 0f
  private var swing = 0f
  private var tap = false
  private var tapX = 0
  private var tapY = 0

  fun clear() { held = 0; latched = 0; peakGas = 0f; swing = 0f; tap = false }
  fun buttons(c: Controls, labels: FaceLabelSet) {
    if (mode == ControllerMode.WHEEL) peakGas = maxOf(peakGas, c.buttons[7].toFloat())
    var bits = 0
    for (index in c.buttons.indices) if (c.buttons[index] > .5) {
      val bit = when (index) {
        in 0..3 -> 16 shl practiceButton(mode, labels, index)
        4 -> 256
        5 -> 512
        9 -> 1024
        in 12..15 -> 1 shl (index - 12)
        else -> 0
      }
      bits = bits or bit
    }
    // A down and up between two display frames still counts as a press.
    latched = latched or (bits and held.inv())
    held = bits
  }
  fun tap(x: Float, y: Float, scale: Int, width: Int, height: Int) {
    if (scale < 1 || x < 0 || y < 0 || x >= width * scale || y >= height * scale) return
    tapX = x.toInt() / scale; tapY = y.toInt() / scale; tap = true
  }
  fun swing(power: Double) { swing = (.4 + 1.6 * power.coerceIn(0.0, 1.0)).toFloat() }
  fun center() { centreX = Double.NaN; tiltX = 0f; tiltY = 0f }
  fun gravity(q: DoubleArray?, rotation: Int) {
    if (q == null) { tiltX = 0f; tiltY = 0f; return }
    // Project world down onto the screen's right and down axes. Heading never affects either.
    val x = 2 * (q[3] * q[1] - q[0] * q[2])
    val y = 2 * (q[3] * q[0] + q[1] * q[2])
    val right = when (rotation) { 1 -> y; 2 -> -x; 3 -> -y; else -> x }
    val down = when (rotation) { 1 -> -x; 2 -> -y; 3 -> x; else -> y }
    val a = asin(right.coerceIn(-1.0, 1.0)); val b = asin(down.coerceIn(-1.0, 1.0))
    if (centreX.isNaN() || rotation != orientation) { centreX = a; centreY = b; orientation = rotation }
    tiltX = (Math.toDegrees(a - centreX) / 25).coerceIn(-1.0, 1.0).toFloat()
    tiltY = (Math.toDegrees(b - centreY) / 25).coerceIn(-1.0, 1.0).toFloat()
  }

  fun write(c: Controls) {
    // PkPad. The core joins arrows to the stick in place, so restore every axis on every step.
    pad.putFloat(0, if (mode == ControllerMode.WHEEL) c.axes[0].toFloat() else 0f)
    pad.putFloat(4, if (mode == ControllerMode.WHEEL) maxOf(peakGas, c.buttons[7].toFloat()) else 0f)
    pad.putFloat(8, c.buttons[6].toFloat())
    pad.putFloat(12, if (mode == ControllerMode.FLIGHT) c.axes[0].toFloat() else 0f)
    // Like the attitude ball, the wire's left stick points down at positive Y.
    pad.putFloat(16, if (mode == ControllerMode.FLIGHT) -c.axes[1].toFloat() else 0f)
    pad.putFloat(20, if (mode == ControllerMode.FLIGHT) maxOf(c.buttons[7], -c.axes[3]).toFloat() else 0f)
    for (i in 0..3) pad.putFloat(24 + i * 4, if (mode == ControllerMode.GAMEPAD) c.axes[i].toFloat() else 0f)
    pad.putFloat(40, tiltX); pad.putFloat(44, tiltY); pad.putFloat(48, swing)
    pad.putInt(52, held or latched)
    pad.putInt(64, if (tap) 1 else 0); pad.putInt(68, tapX); pad.putInt(72, tapY)
    latched = 0; peakGas = 0f; tap = false; swing = 0f
  }
}
