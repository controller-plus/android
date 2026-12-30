package controller.plus

import org.junit.Assert.*
import org.junit.Test

/** The wheel's gas and brake and the flight stick's lever, as the game gets them. */
class SurfaceLeversTest {
  @Test fun theGasStaysWhereTheThumbLeavesIt() {
    val p = WheelPedals()
    assertTrue("stays by default", p.stays)
    p.pressGas(.4); p.pressGas(.7)
    assertEquals(.7, p.sentGas, 0.0)
    p.releaseGas()
    assertEquals("the thumb is free", .7, p.sentGas, 0.0); assertFalse(p.gasHeld)
    p.pressGas(.2); p.releaseGas()
    assertEquals("slid down to slow", .2, p.sentGas, 0.0)
    p.pressGas(0.0); p.releaseGas()
    assertEquals(0.0, p.sentGas, 0.0)
    p.pressGas(7.0); assertEquals(1.0, p.gas, 0.0)
    p.pressGas(-7.0); assertEquals(0.0, p.gas, 0.0)
  }

  @Test fun theBrakeWinsWhileItIsHeldAndTheLevelComesBack() {
    val p = WheelPedals()
    p.pressGas(.7); p.releaseGas()
    p.pressBrake(.6)
    assertTrue(p.braking); assertEquals("no gas under the brake", 0.0, p.sentGas, 0.0); assertEquals(.6, p.brake, 0.0)
    assertEquals("the lever still stands at its level", .7, p.gas, 0.0)
    p.releaseBrake()
    assertFalse(p.braking); assertEquals(.7, p.sentGas, 0.0); assertEquals(0.0, p.brake, 0.0)
    // A thumb on the gas asks for gas: brake and gas together are the player's own choice.
    p.pressBrake(1.0); p.pressGas(.5)
    assertEquals(.5, p.sentGas, 0.0); assertEquals(1.0, p.brake, 0.0)
    p.releaseGas()
    assertEquals(0.0, p.sentGas, 0.0)
  }

  @Test fun aPedalThatReturnsGoesBackToZero() {
    val p = WheelPedals().apply { stays = false }
    p.pressGas(.8); assertEquals(.8, p.sentGas, 0.0)
    p.pressBrake(.5); assertEquals("two pedals, two values", .8, p.sentGas, 0.0)
    p.releaseGas(); assertEquals(0.0, p.sentGas, 0.0)
    assertEquals(.5, p.brake, 0.0)
  }

  @Test fun nothingComesOnByItselfAfterAMenuAPauseOrALostGame() {
    val p = WheelPedals()
    // A menu, a pause, leaving, another controller.
    p.pressGas(.9); p.pressBrake(.3); p.reset()
    assertEquals(0.0, p.gas, 0.0); assertEquals(0.0, p.sentGas, 0.0); assertEquals(0.0, p.brake, 0.0); assertFalse(p.gasHeld)
    // A lost game or START, also while the brake holds the level back.
    p.pressGas(.9); p.releaseGas(); p.pressBrake(1.0); p.dropGas(); p.releaseBrake()
    assertEquals(0.0, p.sentGas, 0.0)
  }

  /** The connection was away: only a gas pushed again afterwards reaches the game ([LinkPresses]). */
  @Test fun aLostConnectionDropsTheGasAndTheNextPushCounts() {
    val gate = LinkPresses(); val p = WheelPedals()
    fun sent(paused: Boolean) = gate.route(Controls().also { it.buttons[7] = p.sentGas }, paused)
    p.pressGas(.7); p.releaseGas()
    assertEquals(.7, sent(false)!!.buttons[7], 0.0)
    gate.pause(); p.dropGas(); assertNull(sent(true))
    p.pressGas(.5); p.releaseGas(); assertNull(sent(true))
    p.dropGas(); assertEquals("back with the gas at zero", 0.0, sent(false)!!.buttons[7], 0.0)
    p.pressGas(.6); assertEquals("and the next push counts", .6, sent(false)!!.buttons[7], 0.0)
  }

  /** A volume key on the gas or the brake is a button: all of it while it is held, then the level from before. */
  @Test fun aKeyOnAPedalOrTheLeverGivesTheLevelBack() {
    val p = WheelPedals()
    p.pressGas(.4); p.releaseGas()
    p.holdGas(); assertEquals(1.0, p.sentGas, 0.0); assertTrue(p.gasHeld)
    p.releaseGas(); assertEquals(.4, p.sentGas, 0.0); assertFalse(p.gasHeld)
    p.pressGas(.6); p.releaseGas(); assertEquals("a thumb still leaves its own level", .6, p.sentGas, 0.0)
    // START or a lost game while it is held: nothing comes back.
    p.holdGas(); p.dropGas(); p.releaseGas(); assertEquals(0.0, p.sentGas, 0.0)
    p.pressGas(.5); p.releaseGas(); p.holdGas(); p.reset(); p.releaseGas(); assertEquals(0.0, p.sentGas, 0.0)
    val returning = WheelPedals().apply { stays = false }
    returning.holdGas(); assertEquals(1.0, returning.sentGas, 0.0)
    returning.releaseGas(); assertEquals(0.0, returning.sentGas, 0.0)

    val l = FlightLever()
    l.restore(.6)
    l.hold(braking = true); assertEquals(0.0, l.throttle, 0.0); assertEquals(1.0, l.brake, 0.0)
    l.release(); assertEquals(.6, l.throttle, 0.0); assertEquals(0.0, l.brake, 0.0)
    l.hold(braking = false); assertEquals(1.0, l.throttle, 0.0); assertEquals(0.0, l.brake, 0.0)
    l.release(); assertEquals(.6, l.throttle, 0.0)
    l.release(); assertEquals(.6, l.throttle, 0.0)
  }

  private val track = SurfaceLayout(ScreenFit.fitting(874f, 402f, 460f, left = 58f, right = 58f, bottom = 21f), ControllerMode.FLIGHT).track

  @Test fun theThrottleStaysAndBrakesBelowZero() {
    val l = FlightLever()
    l.move(track.top, track); assertEquals(1.0, l.throttle, 1e-6); assertEquals(0.0, l.brake, 0.0)
    l.move((track.top + track.bottom) / 2, track); l.release()
    assertEquals("the lever has no spring", .5, l.throttle, 1e-6)
    l.move(track.bottom, track); assertEquals(0.0, l.throttle, 0.0); assertEquals("zero is not the brake", 0.0, l.brake, 0.0)
    l.move(track.bottom + 8, track); assertEquals(0.0, l.brake, 0.0)
    l.move(track.bottom + 25, track)
    assertEquals(0.0, l.throttle, 0.0); assertEquals(.5, l.brake, 1e-6)
    l.move(track.bottom + 400, track); assertEquals(1.0, l.brake, 0.0)
    l.release()
    assertEquals("let go it is at zero again", 0.0, l.brake, 0.0); assertEquals(0.0, l.throttle, 0.0)
    assertEquals(track.bottom, l.y(track), .001f)
  }

  @Test fun theGripStandsWhereTheThumbIs() {
    val l = FlightLever()
    for (y in listOf(track.top, track.top + 40, track.bottom)) { l.move(y, track); assertEquals(y, l.y(track), .001f) }
    l.move(track.bottom + 42, track); assertEquals(track.bottom + SurfaceLayout.BRAKE_ROOM, l.y(track), .001f)
    l.restore(.25); assertEquals(.25, l.throttle, 0.0)
    l.restore(9.0); assertEquals(1.0, l.throttle, 0.0)
  }
}
