package controller.plus

import android.view.MotionEvent
import org.junit.Assert.assertEquals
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
}
