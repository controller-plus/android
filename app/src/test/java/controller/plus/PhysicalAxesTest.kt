package controller.plus

import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhysicalAxesTest {
  private fun report(vararg axes: Pair<Int, Float>): (Int) -> Float = axes.toMap().let { sent -> { sent[it] ?: 0f } }
  private fun held(c: Controls) = c.buttons.indices.filter { c.buttons[it] > 0 }

  @Test fun theDPadOfAnXboxOrPlayStationPadArrivesAsAHat() {
    val pad = PhysicalAxes()
    val c = Controls()
    pad.read(c, report(MotionEvent.AXIS_HAT_X to -1f))
    assertEquals(listOf(14), held(c))
    pad.read(c, report(MotionEvent.AXIS_HAT_X to -1f, MotionEvent.AXIS_HAT_Y to 1f))
    assertEquals(listOf(13, 14), held(c))
    pad.read(c, report(MotionEvent.AXIS_HAT_X to 1f, MotionEvent.AXIS_HAT_Y to -1f))
    assertEquals(listOf(12, 15), held(c))
    pad.read(c, report())
    assertEquals(emptyList<Int>(), held(c))
  }

  @Test fun triggersKeepHowFarTheyArePulledUnderEitherName() {
    val pad = PhysicalAxes()
    val c = Controls()
    pad.read(c, report(MotionEvent.AXIS_LTRIGGER to .4f, MotionEvent.AXIS_GAS to 1f))
    assertEquals(.4, c.buttons[6], .001)
    assertEquals(1.0, c.buttons[7], .001)
    pad.read(c, report(MotionEvent.AXIS_BRAKE to .2f))
    assertEquals(.2, c.buttons[6], .001)
    assertEquals(0.0, c.buttons[7], .001)
  }

  @Test fun aPadThatSendsItsDPadAsKeysKeepsItWhileAStickMoves() {
    val pad = PhysicalAxes()
    val c = Controls()
    c.buttons[12] = 1.0
    pad.read(c, report(MotionEvent.AXIS_X to .5f, MotionEvent.AXIS_RZ to -1f))
    assertEquals(listOf(12), held(c))
    assertEquals(listOf(.5, 0.0, 0.0, -1.0), c.axes.toList())
  }

  /** What the game hears of a paired gamepad's keys and axes, with a neutral controller at each turn of its list. */
  private inner class Game {
    val pad = PhysicalAxes(); val c = Controls(); var list = false
    fun turn(open: Boolean) { list = open; pad.turn(); c.axes.fill(0.0); c.buttons.fill(0.0) }
    fun key(button: Int, down: Boolean, repeats: Int = 0) { if (PhysicalAxes.counts(button, down, repeats, list)) c.buttons[button] = if (down) 1.0 else 0.0 }
    fun move(vararg axes: Pair<Int, Float>) { if (list) pad.readList(c, report(*axes)) else pad.read(c, report(*axes)) }
    val held get() = held(c)
  }

  @Test fun aKeyThatIsStillHeldAsAListOpensOrClosesIsNoPress() {
    val game = Game()
    game.key(9, true); assertEquals(listOf(9), game.held)
    game.turn(true); game.key(9, true, repeats = 1)
    assertEquals("START opened the list and must not close it again", emptyList<Int>(), game.held)
    game.key(9, false); game.key(0, true); assertEquals(listOf(0), game.held)
    game.turn(false); game.key(0, true, repeats = 5)
    assertEquals("The check on RESUME must not fire BOOST", emptyList<Int>(), game.held)
    game.key(0, false); game.key(0, true); assertEquals(listOf(0), game.held)
    // The D-pad, which most pads send as an axis, the same way.
    game.turn(true); game.move(MotionEvent.AXIS_HAT_Y to 1f); assertEquals(listOf(13), game.held)
    game.turn(false); game.move(MotionEvent.AXIS_HAT_Y to 1f, MotionEvent.AXIS_X to .2f); assertEquals(emptyList<Int>(), game.held)
    game.move(); game.move(MotionEvent.AXIS_HAT_Y to 1f); assertEquals(listOf(13), game.held)
  }

  @Test fun anOpenListGetsItsOwnKeysAndNothingElse() {
    val game = Game(); game.turn(true)
    for (button in 0..15) game.key(button, true)
    assertEquals(listOf(0, 1, 9, 12, 13, 14, 15), game.held)
    game.turn(true)
    game.move(MotionEvent.AXIS_RTRIGGER to 1f, MotionEvent.AXIS_BRAKE to 1f, MotionEvent.AXIS_Z to 1f, MotionEvent.AXIS_RZ to 1f, MotionEvent.AXIS_X to .3f)
    assertEquals(emptyList<Int>(), game.held); assertEquals(listOf(0.0, 0.0, 0.0, 0.0), game.c.axes.toList())
    // A trigger and a stick are positions: they count at once when the race goes on.
    game.turn(false); game.move(MotionEvent.AXIS_RTRIGGER to 1f, MotionEvent.AXIS_X to .3f)
    assertEquals(listOf(7), game.held); assertEquals(.3, game.c.axes[0], .001)
  }

  @Test fun theLeftStickIsTheArrowsOfAList() {
    val game = Game(); game.turn(true)
    fun stick(x: Float, y: Float) = game.move(MotionEvent.AXIS_X to x, MotionEvent.AXIS_Y to y).let { game.held }
    assertEquals(emptyList<Int>(), stick(0f, .55f))
    assertEquals(listOf(13), stick(0f, .7f)); assertEquals("It holds until it is back", listOf(13), stick(0f, .5f)); assertEquals(emptyList<Int>(), stick(0f, .3f))
    assertEquals("The stronger axis only", listOf(12), stick(.7f, -.9f)); assertEquals(listOf(15), stick(.9f, -.7f)); assertEquals(listOf(14), stick(-1f, 0f))
    assertTrue(game.c.axes.all { it == 0.0 })
  }

  @Test fun aStickPushedAsTheListOpensRestsFirst() {
    val game = Game(); game.move(MotionEvent.AXIS_Y to -1f); assertEquals(-1.0, game.c.axes[1], .001)
    game.turn(true)
    game.move(MotionEvent.AXIS_Y to -1f); game.move(MotionEvent.AXIS_Y to -.5f); assertEquals(emptyList<Int>(), game.held)
    game.move(MotionEvent.AXIS_Y to -.3f); game.move(MotionEvent.AXIS_Y to -.7f); assertEquals(listOf(12), game.held)
  }
}
