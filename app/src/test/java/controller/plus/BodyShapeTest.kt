package controller.plus

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kaan, 11 November 2026: the body curves inward only a little between the grips, like a real
 * pad (never a deep dip or a pinched waist), and on a tablet it keeps a real pad's proportions
 * instead of stretching its grips to the screen's height. The SDK's numbers (gamepad-layout.mjs).
 */
class BodyShapeTest {
  private val pads: List<Pair<String, (ScreenFit) -> PadLayout>> = listOf(
    "classic" to { f -> PadLayout.make(false, false, false, screen = f) },
    "two" to { f -> PadLayout.make(false, true, false, screen = f) },
    "stick" to { f -> PadLayout.make(false, false, true, screen = f) },
    "full inner" to { f -> PadLayout.make(true, false, false, PadLayout.Triggers.INNER, f) },
    "full top" to { f -> PadLayout.make(true, false, false, PadLayout.Triggers.STACKED, f) },
    "full off" to { f -> PadLayout.make(true, false, false, PadLayout.Triggers.OFF, f) },
  )
  private val tablets = listOf(floatArrayOf(1376f, 1032f, 20f), floatArrayOf(1194f, 834f, 20f), floatArrayOf(1280f, 800f, 0f),
    floatArrayOf(1024f, 768f, 0f), floatArrayOf(1200f, 800f, 0f), floatArrayOf(1180f, 820f, 20f), floatArrayOf(1600f, 2560f / 2f, 24f))
  private fun padFit(w: Float, h: Float, side: Float = 0f, bottom: Float = 0f) =
    ScreenFit.fitting(w, h, 450f, left = side, right = side, bottom = bottom, minAspect = ScreenFit.PAD_MIN_ASPECT)

  @Test fun cartridgeClearsBothShouldersAndTheDisplayEvenWhenPressed() {
    val screens = GeometryChecks.screens + GeometryChecks.gestureScreens + GeometryChecks.emulatorScreen +
      listOf(GeometryChecks.Screen(568f, 320f), GeometryChecks.Screen(640f, 360f, 48f, 24f), GeometryChecks.Screen(720f, 720f)) +
      tablets.map { GeometryChecks.Screen(it[0], it[1], bottom = it[2]) }
    for (screen in screens) for ((name, make) in pads) {
      val l = make(padFit(screen.w, screen.h, screen.side, screen.bottom))
      val key = l.cartridge
      val where = "$name $screen"
      assertEquals(where, l.width / 2, key.centerX(), .001f)
      assertEquals(where, max(10f, l.topDip - 42), key.top, .001f)
      assertEquals(where, l.topDip + 10, key.bottom, .001f)
      assertTrue(where, key.bottom + 5 < l.lcd.top)
      assertTrue(where, l.cartridgeHit.contains(P(key.centerX(), -l.screen.offset / l.screen.scale)))
      val rows = if (l.triggers && !l.innerTriggers) listOf(false, true) else listOf(false)
      val gap = rows.minOf { trigger ->
        val left = l.shoulderFlap(true, trigger).innerX
        val right = l.shoulderFlap(false, trigger).innerX
        assertTrue(where, left < key.left && right > key.right)
        right - left
      }
      assertEquals(where, min(172f, gap - 24), key.width(), .001f)
    }
  }

  @Test fun theEdgesBetweenTheGripsCurveInwardGently() {
    val screens = GeometryChecks.screens.map { it.w to it.h } + tablets.map { it[0] to it[1] } + listOf(1000f to 450f)
    for ((w, h) in screens) for (side in listOf(0f, 47f)) for ((name, make) in pads) {
      val l = make(padFit(w, h, side, if (side > 0) 21f else 0f)); val (left, right) = l.grips; val b = l.bounds
      val where = "$w x $h side $side $name"
      // A third of the old 14-unit dip at most, a quarter of the old 62-unit waist.
      assertTrue("$where: the top dips ${l.topDip - left.peak.y}", l.topDip - left.peak.y in 0f..14f / 3)
      assertTrue("$where: the waist rises ${b.bottom - l.waist}", b.bottom - l.waist in 0f..62f / 4)
      assertEquals(where, max(left.peak.y, right.peak.y) + min(PadLayout.MOST_DIP, abs(right.peak.x - left.peak.x) * PadLayout.TOP_DIP), l.topDip, 1e-4f)
      // Only the two-stick pad's lower wells may lower the waist, a unit at a time, and never
      // past 8 units above the bottom (as in the SDK).
      val arch = min(PadLayout.MOST_RISE, abs(right.base.x - left.base.x) * PadLayout.WAIST_RISE)
      assertTrue("$where: the arch ${b.bottom - l.waist} of $arch", b.bottom - l.waist <= arch + 1e-3f && b.bottom - l.waist >= (if (l.complete) min(arch, 8f) - 1f else arch - 1e-3f))
      // Sampled outline: between the grips the top stays between the peaks' line and the dip, the
      // bottom between the bounds and the waist, and no stretch of either is steep (no notch walls).
      val outline = l.bodyOutline(); val middle = (left.side.y + b.bottom) / 2
      val top = outline.filter { it.x > left.peak.x + 1 && it.x < right.peak.x - 1 && it.y < middle }.sortedBy { it.x }
      val bottom = outline.filter { it.x > left.base.x + 1 && it.x < right.base.x - 1 && it.y > middle }.sortedBy { it.x }
      for (p in top) assertTrue("$where: top edge at $p", p.y >= left.peak.y - 1e-3f && p.y <= l.topDip + 1e-3f)
      for (p in bottom) assertTrue("$where: bottom edge at $p", p.y <= b.bottom + 1e-3f && p.y >= l.waist - 1e-3f)
      for (edge in listOf(top, bottom)) for (i in 1 until edge.size) {
        val dx = edge[i].x - edge[i - 1].x
        if (dx > .5f) assertTrue("$where: steep edge near ${edge[i]}", abs(edge[i].y - edge[i - 1].y) / dx < .12f)
      }
    }
  }

  @Test fun onATabletThePadKeepsARealGamepadsProportionAndSitsCentred() {
    val phone = padFit(1600f, 900f)
    for (t in tablets) for ((name, make) in pads) {
      val (w, h, inset) = Triple(t[0], t[1], t[2]); val fit = padFit(w, h, bottom = inset); val l = make(fit)
      val where = "$w x $h $name"
      assertEquals("$where: a 16:9 canvas", ScreenFit.PAD_MIN_ASPECT, fit.width / fit.height, 1e-4f)
      assertEquals("$where: fills the width", w, fit.width * fit.scale, 1e-2f)
      assertEquals("$where: centred", h, fit.offset * 2 + fit.height * fit.scale, 1e-2f)
      assertTrue("$where: below the top", fit.offset > 0f)
      // The body with its shoulders: between about 1.55 and 2.1 wide per unit of height.
      val outline = l.bodyOutline()
      val flaps = if (l.grips.size == 2) listOf(true, false).map { l.shoulderFlap(it, false).top } else emptyList()
      val aspect = (outline.maxOf { it.x } - outline.minOf { it.x }) / (outline.maxOf { it.y } - (flaps + outline.map { it.y }).min())
      assertTrue("$where: body $aspect wide per unit of height", aspect in 1.55f..2.1f)
      // A taller tablet only adds empty glass: the pad is a 16:9 phone's pad, scaled.
      val same = make(phone)
      assertEquals(where, listOf(same.lcd, same.select, same.start, same.grips, same.topDip, same.waist), listOf(l.lcd, l.select, l.start, l.grips, l.topDip, l.waist))
    }
    // The home indicator falls in the glass below the centred pad: no bottom keep-out there.
    assertEquals(8f, padFit(1376f, 1032f, bottom = 20f).bottom, 0f)
    // Rounded display corners the centred canvas never reaches keep nothing out at its sides.
    assertEquals(0f, ScreenFit.fitting(1280f, 800f, 450f, corner = 32f, minAspect = ScreenFit.PAD_MIN_ASPECT).corner, 0f)
    // The menu's handheld (no smallest aspect) still fills the screen; its height goes to its screen.
    val menu = ScreenFit.fitting(1376f, 1032f, 450f)
    assertEquals(940f * 1032f / 1376f, menu.height, 1e-3f); assertEquals(0f, menu.offset, 0f)
  }

  /** The SDK's own numbers (gamepad-layout.mjs at sdk body-shape 140f3a4, padScreenFit with no
   *  insets): canvas, offset, grips, dip and waist, so all painters draw the same body. */
  @Test fun theBodyIsTheSdksBody() {
    data class Kit(val w: Float, val h: Float, val kind: String, val canvas: Pair<Float, Float>, val offset: Float,
                   val peaks: Pair<Float, Float>, val bases: Pair<Float, Float>, val peakY: Float, val bottom: Float, val topDip: Float, val waist: Float)
    val kit = listOf(
      Kit(915f, 412f, "classic", 999.393f to 450f, 0f, 162f to 827.393f, 162f to 827.393f, 64f, 442f, 68.5f, 427f),
      Kit(915f, 412f, "full", 999.393f to 450f, 0f, 152f to 841.393f, 270f to 667.393f, 58f, 442f, 62.5f, 434.463f),
      Kit(844f, 390f, "classic", 973.846f to 450f, 0f, 162f to 801.846f, 162f to 801.846f, 64f, 442f, 68.479f, 427f),
      Kit(844f, 390f, "full", 973.846f to 450f, 0f, 152f to 815.846f, 270f to 641.846f, 58f, 442f, 62.5f, 434.076f),
      Kit(1280f, 800f, "classic", 940f to 528.75f, 40f, 162f to 768f, 162f to 768f, 64f, 520.75f, 68.242f, 506.206f),
      Kit(1280f, 800f, "full", 940f to 528.75f, 40f, 152f to 782f, 270f to 608f, 58f, 520.75f, 62.41f, 512.638f),
      Kit(1024f, 768f, "classic", 940f to 528.75f, 96f, 162f to 768f, 162f to 768f, 64f, 520.75f, 68.242f, 506.206f),
      Kit(1024f, 768f, "full", 940f to 528.75f, 96f, 152f to 782f, 270f to 608f, 58f, 520.75f, 62.41f, 512.638f),
    )
    for (k in kit) {
      val fit = padFit(k.w, k.h); val l = PadLayout.make(k.kind == "full", false, false, screen = fit); val e = .01f
      val where = "${k.w} x ${k.h} ${k.kind}"
      assertEquals(where, k.canvas.first, fit.width, e); assertEquals(where, k.canvas.second, fit.height, e); assertEquals(where, k.offset, fit.offset, e)
      assertEquals(where, k.peaks.first, l.grips[0].peak.x, e); assertEquals(where, k.peaks.second, l.grips[1].peak.x, e)
      assertEquals(where, k.bases.first, l.grips[0].base.x, e); assertEquals(where, k.bases.second, l.grips[1].base.x, e)
      assertEquals(where, k.peakY, l.grips[0].peak.y, e); assertEquals(where, k.bottom, l.bounds.bottom, e)
      assertEquals(where, k.topDip, l.topDip, e); assertEquals(where, k.waist, l.waist, e)
    }
  }

  @Test fun phonesKeepTheFitTheyHad() {
    for (s in GeometryChecks.screens + GeometryChecks.gestureScreens + GeometryChecks.emulatorScreen) {
      if (s.w / s.h < ScreenFit.PAD_MIN_ASPECT) continue
      val old = ScreenFit.fitting(s.w, s.h, 450f, left = s.side, bottom = s.bottom, corner = s.corner,
        plasticLeft = s.plasticSide, plasticRight = s.plasticSide, plasticBottom = s.plasticBottom)
      val now = ScreenFit.fitting(s.w, s.h, 450f, left = s.side, bottom = s.bottom, corner = s.corner,
        plasticLeft = s.plasticSide, plasticRight = s.plasticSide, plasticBottom = s.plasticBottom, minAspect = ScreenFit.PAD_MIN_ASPECT)
      assertEquals("$s", old, now)
      assertEquals("$s", 0f, now.offset, 0f)
    }
  }
}
