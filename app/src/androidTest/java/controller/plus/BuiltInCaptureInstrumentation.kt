package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import java.io.File

/**
 * Today's pads drawn off screen, idle and held, in several finishes, using only what every
 * version of the pad has: run against the app before and after a painter change, the two sets
 * must match pixel for pixel. Pictures go to files/BuiltInCapture.
 */
class BuiltInCaptureInstrumentation : Instrumentation() {
  override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
  override fun onStart() {
    val result = Bundle(); var count = 0
    try {
      val ctx = targetContext.createConfigurationContext(Configuration(targetContext.resources.configuration).apply { densityDpi = 160; fontScale = 1f })
      runOnMainSync { Fonts.init(ctx.assets) }
      val dir = File(targetContext.filesDir, "BuiltInCapture").apply { deleteRecursively(); mkdirs() }
      val layouts = listOf("classic", "two-buttons", "stick", "full-inner", "full-top", "full-off", "console", "compact-dpad-2", "compact-stick-4")
      for (finish in listOf("classic", "graphite", "crystal", "neon", "gold", "eight-bit")) for (layout in layouts) for (held in listOf(false, true)) runOnMainSync {
        PadLayout.Triggers.save(ctx, when (layout) { "full-top" -> PadLayout.Triggers.STACKED; "full-off" -> PadLayout.Triggers.OFF; else -> PadLayout.Triggers.INNER })
        val p = ControllerPad(ctx).apply {
          ignoreSafeInsets = true; skinName = finish; animation = false; captureTime = 1250
          completeControls = layout.startsWith("full"); console = layout == "console"; twoButtons = layout == "two-buttons"; analog = layout == "stick"
          if (layout.startsWith("compact")) { val s = layout.split("-"); compact = CompactPad(s[1] == "dpad", FACE_IDS.take(s[2].toInt()).associateWith { "GO" }, true) }
          refreshLayout()
          measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(450, View.MeasureSpec.EXACTLY)); layout(0, 0, 1000, 450)
          if (held) showPressed(listOf(0, 1, 4, 5, 6, 7, 8, 9, 10, 11, 12))
        }
        val b = Bitmap.createBitmap(1000, 450, Bitmap.Config.ARGB_8888).also { it.density = Bitmap.DENSITY_NONE; p.draw(Canvas(it)) }
        File(dir, "$finish-$layout-${if (held) "held" else "idle"}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        b.recycle(); count++
      }
      result.putString("stream", "\nBUILTIN $count pictures\n"); finish(Activity.RESULT_OK, result)
    } catch (t: Throwable) { result.putString("stream", "\nFAIL ${t.stackTraceToString()}\n"); finish(Activity.RESULT_CANCELED, result) }
  }
}
