package controller.plus

import kotlin.math.min

/**
 * The wheel's gas and brake, 0 to 1. While the gas [stays] it keeps the level the thumb leaves it
 * at, so that thumb is free for the buttons; the brake then takes over while it is pressed, and the
 * level comes back when the brake is let go. Otherwise both are pedals that spring back.
 */
internal class WheelPedals {
  var stays = true
  var gas = 0.0
    private set
  var brake = 0.0
    private set
  /** A thumb is on the gas. */
  var gasHeld = false
    private set
  /** The level is kept but not sent now: the brake is down and no thumb asks for gas. */
  val braking get() = stays && brake > 0.04 && !gasHeld
  /** The gas as the game gets it. */
  val sentGas get() = if (braking) 0.0 else gas

  /** The level from before a key pressed the gas ([holdGas]). */
  private var before: Double? = null

  fun pressGas(level: Double) { gasHeld = true; gas = level.coerceIn(0.0, 1.0) }
  /** A key presses the gas: full while it is held, then the level from before. */
  fun holdGas() { before = gas; pressGas(1.0) }
  fun releaseGas() { gasHeld = false; gas = if (stays) before ?: gas else 0.0; before = null }
  fun pressBrake(level: Double) { brake = level.coerceIn(0.0, 1.0) }
  fun releaseBrake() { brake = 0.0 }
  /** The gas goes to zero and never comes on by itself: START (a pause menu), a lost game. */
  fun dropGas() { gas = 0.0; if (before != null) before = 0.0 }
  /** Everything lets go: a menu, a pause, leaving, another controller. */
  fun reset() { gasHeld = false; gas = 0.0; brake = 0.0; before = null }
  /** Captures: a state without a thumb. */
  fun show(gasLevel: Double, brakeLevel: Double) { gasHeld = false; gas = gasLevel.coerceIn(0.0, 1.0); brake = brakeLevel.coerceIn(0.0, 1.0) }
}

/**
 * The flight stick's lever, 0 to 1. It stays where it is left; pulled below zero it is the brake
 * (the left trigger), which springs back to zero when the thumb lifts.
 */
internal class FlightLever {
  var throttle = 0.0
    private set
  var brake = 0.0
    private set

  /** The level from before a key pressed the lever ([hold]). */
  private var before: Double? = null

  /** The thumb at [y] on the way [track], whose bottom is zero; the brake starts 8 units below it. */
  fun move(y: Float, track: DesignRect) {
    throttle = ((track.bottom - y) / track.height()).coerceIn(0f, 1f).toDouble()
    brake = if (y > track.bottom + 8) min(1.0, (y - track.bottom - 8) / (SurfaceLayout.BRAKE_ROOM - 12).toDouble()) else 0.0
  }
  /** A key presses the lever: the whole brake or full throttle while it is held, then the level from before. */
  fun hold(braking: Boolean) { before = throttle; throttle = if (braking) 0.0 else 1.0; brake = if (braking) 1.0 else 0.0 }
  fun release() { brake = 0.0; throttle = before ?: throttle; before = null }
  fun restore(level: Double) { throttle = level.coerceIn(0.0, 1.0); before = null }
  /** The middle of the grip on [track]. */
  fun y(track: DesignRect) = track.bottom - throttle.toFloat() * track.height() + brake.toFloat() * SurfaceLayout.BRAKE_ROOM
}
