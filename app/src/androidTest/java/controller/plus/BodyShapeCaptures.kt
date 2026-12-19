package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import java.io.File
import kotlin.math.roundToInt

/**
 * Body-shape pictures (11 November 2026): every gamepad layout, and the menu's handheld, in Classic,
 * Graphite and Crystal, painted offscreen by the real view at a phone and two tablet sizes. Saved as
 * files/body-shape/<size>/<layout>-<finish>.png for before and after comparisons. Builds against
 * older versions of the app too (it only uses the view's public settings).
 *
 *   adb shell am instrument -w -r debug.controller.plus.test/controller.plus.BodyShapeCaptures
 *
 * `-e finishes woodgrain,classic`, `-e layouts classic,two-sticks` and `-e sizes phone-915x412`
 * narrow a run (comma-separated).
 */
class BodyShapeCaptures : Instrumentation() {
  private var only: Bundle? = null
  override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); only = arguments; start() }
  private fun <T> picked(key: String, all: List<T>, name: (T) -> String) =
    only?.getString(key)?.split(",")?.map { it.trim() }?.let { wanted -> all.filter { name(it) in wanted } } ?: all

  private data class Size(val name: String, val width: Int, val height: Int, val density: Float)
  private val sizes = listOf(Size("phone-915x412", 915, 412, 2f), Size("tablet-1280x800", 1280, 800, 1f), Size("tablet-1024x768", 1024, 768, 1f))
  private val layouts = listOf("classic", "two-sticks", "two-sticks-stacked", "two-sticks-no-triggers", "one-stick", "two-buttons",
    "compact-dpad", "compact-stick", "compact-four", "console")
  private val finishes = listOf("classic", "graphite", "crystal")

  private fun pad(name: String, finish: String) = ControllerPad(targetContext).apply {
    ignoreSafeInsets = true; animation = false; player = "PLAYER"; connectionText = "CONNECTING"; skinName = finish
    when (name) {
      "one-stick" -> analog = true
      "two-buttons" -> twoButtons = true
      "compact-dpad" -> compact = CompactPad(true, mapOf("face.south" to "A", "face.east" to "B"), true)
      "compact-stick" -> compact = CompactPad(false, mapOf("face.south" to "JUMP"), true)
      "compact-four" -> compact = CompactPad(true, mapOf("face.south" to "A", "face.east" to "B", "face.west" to "X", "face.north" to "Y"), false)
      "console" -> console = true
      "classic" -> {}
      else -> completeControls = true
    }
  }

  override fun onStart() {
    val result = Bundle(); var code = Activity.RESULT_CANCELED
    try {
      val out = File(targetContext.filesDir, "body-shape").apply { deleteRecursively(); mkdirs() }
      var count = 0
      runOnMainSync {
        Fonts.init(targetContext.assets)
        val saved = PadLayout.Triggers.saved(targetContext)
        try {
          val finishes = only?.getString("finishes")?.split(",")?.map { it.trim() } ?: finishes
          for (size in picked("sizes", sizes) { it.name }) for (name in picked("layouts", layouts) { it }) for (finish in finishes) {
            PadLayout.Triggers.save(targetContext, when (name) {
              "two-sticks-stacked" -> PadLayout.Triggers.STACKED
              "two-sticks-no-triggers" -> PadLayout.Triggers.OFF
              else -> PadLayout.Triggers.INNER
            })
            val view = pad(name, finish)
            val w = (size.width * size.density).roundToInt(); val h = (size.height * size.density).roundToInt()
            view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, w, h)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File(out, "${size.name}/$name-$finish.png").apply { parentFile!!.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle(); count++
          }
        } finally { PadLayout.Triggers.save(targetContext, saved) }
      }
      result.putString("stream", "\n$count body-shape pictures saved under files/body-shape\n")
      code = Activity.RESULT_OK
    } catch (e: Throwable) { result.putString("stream", "\n${e.stackTraceToString()}\n") }
    finish(code, result)
  }
}
