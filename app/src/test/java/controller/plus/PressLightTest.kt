package controller.plus

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/**
 * A press's light (Kaan, 21 Dec 2026: "when I press a button - the effects should radiate from
 * under the buttons - over the controller - ... includin the buttonpad"): drawn over the fittings
 * (the wells and the button pad), under every cap and the screen, as iPhone's PadStack. The draw
 * order lives in the views' onDraw, so this reads it there.
 */
class PressLightTest {
  private fun source(name: String) = File("src/main/java/controller/plus/$name").readText()
  private fun body(text: String, start: String, end: String): String {
    val from = text.indexOf(start); assertTrue(start, from >= 0)
    val to = text.indexOf(end, from + start.length); assertTrue(end, to > from)
    return text.substring(from, to)
  }
  /** Asserts [marks] appear in [text] in this order. */
  private fun ordered(text: String, vararg marks: String) {
    var at = -1
    for (mark in marks) {
      val i = text.indexOf(mark, at + 1); assertTrue("'$mark' after the one before it", i > at)
      at = i
    }
  }

  @Test fun theGamepadDrawsAPressOverTheFittingsAndUnderEveryCap() {
    val pad = source("ControllerPad.kt")
    val stack = body(pad, "private fun drawStack(", "\n  }\n")
    ordered(stack, "\"body\"", "drawBodyEffects(c)", "\"fittings\"", "drawPressLight(c)", "\"inner-trigger:", "\"dpad:", "\"face:", "drawParts(", "\"select:", "\"menu:", "\"stick:")
    val effects = body(pad, "private fun drawBodyEffects(", "\n  }\n")
    assertFalse("The look's own light stays under the fittings, without a press's", effects.contains("drawBursts(") || effects.contains("pixelBursts.draw("))
    val light = body(pad, "private fun drawPressLight(", "\n  }\n")
    ordered(light, "glowSilhouette()", "c.clipPath(outline)", "drawBursts(c, time)", "pixelBursts.draw(c, time)", "c.restoreToCount(pass)")
  }

  @Test fun theSurfacesDrawAPressOverTheDeckAndUnderTheKeys() {
    val kit = body(source("SurfaceKit.kt"), "override fun onDraw(", "\n  }\n")
    assertFalse("The shells' pass leaves a press's bits to the surface", kit.contains("pixelBursts.draw("))
    ordered(body(source("FlightSurface.kt"), "override fun onDraw(c: Canvas) {\n    super.onDraw(c)", "\n  }\n"), "\"deck\"", "\"plate\"", "drawPressLight(c)", "\"lamps:", "\"key:")
    ordered(body(source("WheelSurface.kt"), "override fun onDraw(c: Canvas) {\n    super.onDraw(c)", "\n  }\n"), "\"deck\"", "\"pedal:", "drawPressLight(c)", "\"lamps:", "\"key:")
    ordered(body(source("RemoteSurface.kt"), "override fun onDraw(c: Canvas) {", "\n  }\n"), "\"remote-fittings\"", "drawPressLight(c)", "key(c,layout.a")
    // FIRE and a game's own big buttons are child views, which Android draws after onDraw.
    ordered(source("SurfaceKit.kt"), "BigKeyPart(\"fire\"", "addPart(it)", "private inner class BigKeyPart(")
  }
}
