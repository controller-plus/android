package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.json.JSONObject

/** Render actual key faces during a stalled connection without a host or a game account. */
class PairingFeedbackInstrumentation : Instrumentation() {
  override fun onCreate(args: Bundle?) { super.onCreate(args); start() }
  override fun onStart() {
    val result = Bundle()
    try {
      var failure: Throwable? = null
      runOnMainSync {
        try { exercise() } catch (e: Throwable) { failure = e }
      }
      failure?.let { throw it }
      result.putString("stream", "PASS: local travel, release, cancellation, reconnect, keyboard and new presses")
      finish(Activity.RESULT_OK, result)
    } catch (e: Throwable) {
      result.putString("stream", "FAIL: " + e.stackTraceToString())
      finish(Activity.RESULT_CANCELED, result)
    }
  }

  private fun exercise() {
    Fonts.init(targetContext.assets)
    val view = GameSurfaceView(targetContext)
    val buttons = mutableListOf<Boolean>()
    val events = mutableListOf<String>()
    view.onButton = { _, down -> buttons.add(down) }
    view.onEvent = { name, _ -> events.add(name) }
    val surface = JSONObject("""{"surface":{"v":1,"id":"paused","root":{"type":"keys","keys":[{"id":"go","label":"GO","button":0},{"id":"fire","label":"FIRE","event":"fire"}]}}}""")
    check(view.show(surface))
    val width = 1800
    val height = 900
    view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
    view.layout(0, 0, width, height)
    fun frame(): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    fun touch(key: String, action: Int) {
      val p = checkNotNull(view.targetCenter(key))
      val now = SystemClock.uptimeMillis()
      val e = MotionEvent.obtain(now, now, action, p[0], p[1], 0)
      try { check(view.onTouchEvent(e)) } finally { e.recycle() }
    }
    touch("go", MotionEvent.ACTION_DOWN)
    view.actionsSuspended = true
    check(buttons == listOf(true, false))
    touch("go", MotionEvent.ACTION_UP)
    val rest = frame()
    touch("go", MotionEvent.ACTION_DOWN)
    check(!rest.sameAs(frame())) { "Paused key did not depress" }
    touch("go", MotionEvent.ACTION_CANCEL)
    check(rest.sameAs(frame())) { "Cancelled press did not lift" }
    touch("fire", MotionEvent.ACTION_DOWN)
    view.actionsSuspended = false
    touch("fire", MotionEvent.ACTION_UP)
    check(events.isEmpty() && buttons == listOf(true, false))
    touch("fire", MotionEvent.ACTION_DOWN)
    touch("fire", MotionEvent.ACTION_UP)
    check(events == listOf("fire"))
    check(view.show(JSONObject("""{"surface":{"v":1,"id":"text","root":{"type":"keyboard","charset":"text","language":"en","input":"typing"}}}""")))
    view.actionsSuspended = true
    val keys = frame()
    touch("char:a", MotionEvent.ACTION_DOWN)
    check(!keys.sameAs(frame()))
    view.actionsSuspended = false
    touch("char:a", MotionEvent.ACTION_UP)
    check(events == listOf("fire") && view.enteredText.isEmpty())
    view.cancelTouches()
  }
}
