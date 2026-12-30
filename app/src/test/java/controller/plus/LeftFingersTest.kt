package controller.plus

import android.view.MotionEvent.*
import org.junit.Assert.*
import org.junit.Test

class LeftFingersTest {
  private val fingers = LeftFingers()
  private fun second(action: Int, index: Int) = action or (index shl ACTION_POINTER_INDEX_SHIFT)

  /** RESUME: the left thumb rests on the arrows and the right one is still on the check as the list closes. */
  @Test fun theGasAnswersWhileThumbsStillRestOnTheMenuPadThatLeft() {
    assertEquals(ACTION_DOWN to listOf(0), fingers.heard(ACTION_DOWN, 0, listOf(0)))
    assertEquals(second(ACTION_POINTER_DOWN, 1) to listOf(0, 1), fingers.heard(ACTION_POINTER_DOWN, 1, listOf(0, 1)))
    fingers.leave(); assertFalse(fingers.none)
    assertNull("Nobody hears them any more", fingers.heard(ACTION_MOVE, 0, listOf(0, 1)))
    assertNull(fingers.heard(ACTION_POINTER_UP, 1, listOf(0, 1)))
    // The right thumb comes down on the gas, with the same number as before: a touch of its own.
    assertEquals(ACTION_DOWN to listOf(1), fingers.heard(ACTION_POINTER_DOWN, 1, listOf(0, 1)))
    assertEquals(ACTION_MOVE to listOf(1), fingers.heard(ACTION_MOVE, 0, listOf(0, 1)))
    assertEquals(second(ACTION_POINTER_DOWN, 1) to listOf(1, 2), fingers.heard(ACTION_POINTER_DOWN, 2, listOf(0, 1, 2)))
    assertNull("The left thumb lifts", fingers.heard(ACTION_POINTER_UP, 0, listOf(0, 1, 2)))
    // Now Android's own events are right again.
    assertTrue(fingers.none)
    assertEquals(second(ACTION_POINTER_UP, 1) to listOf(0, 1), fingers.heard(ACTION_POINTER_UP, 1, listOf(1, 2)))
    assertEquals(ACTION_UP to listOf(0), fingers.heard(ACTION_UP, 0, listOf(1)))
  }

  @Test fun aNewTouchForgetsWhatWasLeft() {
    fingers.heard(ACTION_DOWN, 0, listOf(0)); fingers.leave()
    assertNull(fingers.heard(ACTION_CANCEL, 0, listOf(0))); assertTrue(fingers.none)
    assertEquals(ACTION_DOWN to listOf(0), fingers.heard(ACTION_DOWN, 0, listOf(0)))
  }
}
