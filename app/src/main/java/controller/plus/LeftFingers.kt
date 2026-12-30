package controller.plus

import android.view.MotionEvent

/**
 * Fingers that rest on a controller as it leaves the screen: the thumbs on the menu pad when its check key closes a
 * game's list. Android would give every further finger to nobody until the last of them is up, and the gas would
 * not answer. So the [Stage] leaves them out, and the next finger begins a touch of its own.
 */
internal class LeftFingers {
  private val down = mutableSetOf<Int>()
  private val left = mutableSetOf<Int>()
  val none get() = left.isEmpty()

  /** The controller under them leaves now. */
  fun leave() { left += down }

  /** What the other controllers hear of a touch event: its action, and which of its fingers ([ids], by their places)
   *  are in it. Null when it is only about fingers that were left. */
  fun heard(action: Int, index: Int, ids: List<Int>): Pair<Int, List<Int>>? {
    if (action == MotionEvent.ACTION_DOWN) { down.clear(); left.clear() }
    if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) down += ids[index]
    val rest = ids.indices.filter { ids[it] !in left }; val at = rest.indexOf(index)
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) { down -= ids[index]; left -= ids[index] }
    if (action == MotionEvent.ACTION_CANCEL) { down.clear(); left.clear() }
    fun one(alone: Int, beside: Int) = if (at < 0) null else (if (rest.size == 1) alone else beside or (at shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)) to rest
    return when (action) {
      MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> one(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN)
      MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> one(MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP)
      else -> if (rest.isEmpty()) null else action to rest
    }
  }
}
