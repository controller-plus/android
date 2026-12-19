package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * A built controller as the pad draws it: PadLayout carries the parts' layout, its own fields say
 * what the shell, small keys and triggers are, and every part sits in this app's own shell
 * (traced the way the pad paints it) with its 6 units of plastic, on phones with and without
 * side insets, on both bodies.
 *
 * Every combination is built on both bodies; the five screens and the three trigger positions
 * take turns between combinations (each screen meets every part on both bodies), and a
 * combination with L2 and R2 meets all three trigger positions. The full cross product built the
 * same layouts 26,010 times and took 17 seconds (Kaan, 18 Dec 2026: keep the tests fast);
 * FULL_MATRIX=1 builds it again, as on iPhone.
 */
class PartsPadLayoutTest {
  private val combos = GamepadParts.PART_IDS.flatMap { l -> GamepadParts.PART_IDS.flatMap { r -> GamepadParts.SHOULDER_IDS.map { s -> GamepadParts.Parts(l, r, s) } } }
  private val screens = listOf(
    ScreenFit.fitting(844f, 390f, 450f), ScreenFit.fitting(915f, 412f, 450f), ScreenFit.fitting(2424f, 1080f, 450f, left = 136f, right = 0f, bottom = 63f),
    ScreenFit.fitting(667f, 375f, 450f), ScreenFit.fitting(1180f, 820f, 450f, bottom = 20f),
  )
  private fun near(a: Float, b: Double) = abs(a - b) < .01

  @Test fun theLayoutsOwnFieldsAreTheParts() {
    var count = 0
    val seen = mutableSetOf<String>()
    // FULL_MATRIX=1 builds every combination on every screen in every trigger position, as before.
    val full = System.getenv("FULL_MATRIX") == "1"
    for ((index, p) in combos.withIndex()) for (compact in listOf(false, true)) for (fit in if (full) screens else listOf(screens[(index + if (compact) 2 else 0) % screens.size])) {
      val styles = if (full || (!compact && p.shoulders == "lr-triggers")) PadLayout.Triggers.entries else listOf(PadLayout.Triggers.entries[(index / 3) % 3])
      for (triggers in styles) {
      val l = GamepadParts.layout(p, fit.partsScreen(compact), triggers.id, if (compact) "compact" else "grip", start = compact)
      val pad = PadLayout.parts(l, fit); val w = "${fit.width}x${fit.height} ${p.key} compact=$compact ${triggers.id}"
      assertEquals(w, if (compact) PadLayout.Kind.COMPACT else if (l.kind == "complete") PadLayout.Kind.COMPLETE else PadLayout.Kind.CLASSIC, pad.kind)
      assertTrue(w, !pad.hasDpad && pad.facePositions.all { it == null } && pad.leftStick == null && pad.rightStick == null)
      assertEquals(w, l.select != null, pad.hasSelect); assertEquals(w, l.start != null, pad.hasStart)
      assertEquals(w, !compact && p.shoulders != "none", pad.hasShoulders)
      // L2 and R2 are drawn only with L and R with triggers, and hidden when the player hides them.
      assertEquals(w, !compact && p.shoulders == "lr-triggers" && triggers != PadLayout.Triggers.OFF, pad.triggers)
      assertTrue(w, near(pad.menuRadius, l.menuRadius) && near(pad.pillLength, l.pillLength) && near(pad.pillThickness, l.pillThickness))
      // SELECT's and START's names print at the parts' gap, closed where their keys needed it (18 Dec 2026).
      assertEquals(w, GamepadParts.keyNameGap(l).toFloat(), pad.nameGap, 0f)
      // MENU, SELECT and START press where the parts' targets say.
      for ((id, button) in listOf("options" to 16, "menu.select" to 8, "menu.start" to 9)) {
        val t = pad.partTargets.firstOrNull { it.id == id } ?: continue
        val r = pad.menuHit(button); val b = t.rect!!
        assertTrue("$w $id", near(r.left, b.x) && near(r.top, b.y) && near(r.right, b.x + b.w) && near(r.bottom, b.y + b.h))
      }
      if (pad.innerTriggers) for (left in listOf(true, false)) { val c = pad.innerTriggerCenter(left); val t = l.partTriggers!![if (left) 0 else 1].center; assertTrue(w, near(c.x, t.x) && near(c.y, t.y)) }
      if (pad.hasShoulders) for (left in listOf(true, false)) {
        val a = pad.shoulderHit(left, false); val b = GamepadParts.shoulderHit(l, left)
        assertTrue(w, near(a.left, b.x) && near(a.right, b.x + b.w) && near(a.bottom, b.y + b.h))
      }
      // Every recess, dish, plate and well stands on this app's own shell with its plastic.
      val shell = OutlineIndex(pad.bodyOutline())
      for (e in l.pods) {
        val reach = (e.outer ?: e.radius) + GamepadParts.PLASTIC_CLEARANCE - .5
        val points = if (e.plate == null) (0 until 72).map { i -> val a = i * 2 * PI / 72; P((e.center.x + cos(a) * reach).toFloat(), (e.center.y + sin(a) * reach).toFloat()) }
          else { val inner = e.plate.half - e.plate.corner; val r = e.plate.corner + GamepadParts.PLASTIC_CLEARANCE - .5
            (0 until 4).flatMap { q -> val sx = if (q == 0 || q == 3) 1 else -1; val sy = if (q < 2) 1 else -1
              (0..8).map { i -> val a = q * PI / 2 + i * PI / 16; P((e.center.x + sx * inner + cos(a) * r).toFloat(), (e.center.y + sy * inner + sin(a) * r).toFloat()) } } }
        for (pt in points) assertTrue("$w: ${e.side} ${e.part} leaves the shell at $pt", shell.encloses(pt))
      }
      val on = "${fit.width}x${fit.height} compact=$compact"
      seen += "$on left ${p.left}"; seen += "$on right ${p.right}"; seen += "$on ${p.shoulders} ${triggers.id}"
      count++
      }
    }
    // The turns reach every part on each side, and every shoulder row with every trigger position,
    // on every screen and both bodies.
    val bodies = 2 * screens.size
    assertEquals(bodies * (2 * GamepadParts.PART_IDS.size + GamepadParts.SHOULDER_IDS.size * PadLayout.Triggers.entries.size), seen.size)
    println("PARTS_PAD $count built controllers on ${screens.size} screens")
  }

  @Test fun aNamedCombinationWithNamesKeepsTheBuiltInNumbers() {
    for (fit in screens) for ((id, p) in GamepadParts.NAMED_PARTS) for (triggers in PadLayout.Triggers.entries) {
      val built = PadLayout.make(id == "full", id == "two", id == "stick", triggers, fit)
      val l = GamepadParts.fromBuiltIn(built.builtInParts(), p.copy(names = mapOf("part.right.1" to "GO")), built.partsScreen())
      val pad = PadLayout.parts(l, fit); val w = "$id ${triggers.id} ${fit.width}"
      assertEquals(w, built.kind, pad.kind); assertEquals(w, built.triggers, pad.triggers)
      assertTrue(w, near(pad.select.x, built.select.x.toDouble()) && near(pad.start.x, built.start.x.toDouble()) && near(pad.waist, built.waist.toDouble()))
      assertEquals(w, built.nameGap, pad.nameGap, 0f)
      // The diamond's caps are the built-in face buttons, bottom, right, left, top.
      val faces = built.facePositions
      val caps = l.controls.filter { it.kind == "button" }.map { it.center }
      val expected = (if (id == "two") listOf(2, 1) else listOf(2, 1, 3, 0)).map { faces[it]!! }
      for ((a, b) in caps.zip(expected)) assertTrue(w, near(b.x, a.x) && near(b.y, a.y))
      assertEquals(w, "GO", l.controls.first { it.id == "part.right.1" }.control.name)
    }
  }
}
