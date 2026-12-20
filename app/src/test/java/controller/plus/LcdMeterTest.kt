package controller.plus

import controller.plus.GameSurfaceModel.Box
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ink Heist's drawing screen: a strip LCD with a timer and a meter in its side column. The meter's label and cells sit
 *  under the timer's bar (glass top + half its height) and stay on the glass, at every strip height up to the large LCD. */
class LcdMeterTest {
  @Test fun aStripsMeterRowSitsUnderTheTimersBar() {
    var gh = 40f
    while (gh <= 170f) {
      val glass = Box(22f, 22f, 725f, gh)
      val pad = GameSurfacePaint.lcdPadding(glass); val small = min(12f, gh * .15f)
      val barBottom = glass.y + gh * .5f + max(3f, min(6f, gh * .06f))
      val base = GameSurfacePaint.meterBaseline(glass, pad, false, 180f, true, 0f, 0f, small)
      assertTrue("glass $gh: the meter row stays under the timer's bar", base - small * .9f >= barBottom)
      assertTrue("glass $gh: the meter row stays on the glass", base <= glass.y + gh)
      gh += 2f
    }
  }
}
