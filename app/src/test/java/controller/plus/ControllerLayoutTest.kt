package controller.plus

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

/** Check actual design geometry, with conservative convex shapes so no Android stub can silently pass a test. */
class ControllerLayoutTest {
  private class Shape(val polygons: List<List<P>>, val exactBounds: List<P>? = null) {
    val points get() = exactBounds ?: polygons.flatten()
    fun overlaps(other: Shape) = polygons.any { a -> other.polygons.any { b ->
      // Separating axis theorem; the D-pad is a union of two convex rectangles.
      (a.indices.map { a[(it + 1) % a.size].let { p -> P(p.y - a[it].y, a[it].x - p.x) } } +
        b.indices.map { b[(it + 1) % b.size].let { p -> P(p.y - b[it].y, b[it].x - p.x) } }).all { axis ->
        val av = a.map { it.x * axis.x + it.y * axis.y }; val bv = b.map { it.x * axis.x + it.y * axis.y }
        av.max() > bv.min() + 0.01f && bv.max() > av.min() + 0.01f
      }
    } }
  }
  private fun rect(x: Float, y: Float, w: Float, h: Float) = Shape(listOf(listOf(P(x, y), P(x + w, y), P(x + w, y + h), P(x, y + h))))
  private fun circle(at: P, radius: Float): Shape {
    // Circumscribed polygon: a conservative overlap check, including each stick's whole well.
    val r = radius / cos(PI / 64).toFloat()
    return Shape(listOf(List(64) { i -> P(at.x + r * cos(i * PI / 32).toFloat(), at.y + r * sin(i * PI / 32).toFloat()) }), listOf(P(at.x - radius, at.y - radius), P(at.x + radius, at.y + radius)))
  }
  private fun pill(at: P, length: Float, thickness: Float, angle: Float): Shape {
    val a = Math.toRadians(angle.toDouble()); val radius = thickness / 2
    val half = (length - thickness) / 2
    val points = (0..16).map { i -> val t = -PI / 2 + i * PI / 16; P(half + radius * cos(t).toFloat(), radius * sin(t).toFloat()) } +
      (0..16).map { i -> val t = PI / 2 + i * PI / 16; P(-half + radius * cos(t).toFloat(), radius * sin(t).toFloat()) }
    return Shape(listOf(points.map { P(at.x + it.x * cos(a).toFloat() - it.y * sin(a).toFloat(), at.y + it.x * sin(a).toFloat() + it.y * cos(a).toFloat()) }))
  }

  private fun rect(r: DesignRect) = rect(r.left, r.top, r.width(), r.height())

  /** Sample the actual drawing contour densely; never ask Android's no-op JVM Path stub. */
  private fun body(l: PadLayout) = mutableListOf<P>().also { points ->
    l.traceBody(object : BodyContour {
      override fun move(p: P) { points.add(p) }
      override fun arc(c: P, radius: Float, start: Float, sweep: Float) {
        val steps = kotlin.math.ceil(kotlin.math.abs(sweep)).toInt()
        for (i in 1..steps) points.add(c.at(start + sweep * i / steps, radius))
      }
      override fun curve(control1: P, control2: P, end: P) {
        val start = points.last()
        for (i in 1..128) {
          val t = i / 128f; val u = 1 - t
          points.add(P(u*u*u*start.x + 3*u*u*t*control1.x + 3*u*t*t*control2.x + t*t*t*end.x,
            u*u*u*start.y + 3*u*u*t*control1.y + 3*u*t*t*control2.y + t*t*t*end.y))
        }
      }
      override fun roundedRect(rect: DesignRect, radius: Float) {
        val r = minOf(radius, rect.width() / 2, rect.height() / 2)
        for ((c, start) in listOf(P(rect.right-r, rect.top+r) to -90f, P(rect.right-r, rect.bottom-r) to 0f,
          P(rect.left+r, rect.bottom-r) to 90f, P(rect.left+r, rect.top+r) to 180f)) {
          points.add(c.at(start, r)); arc(c, r, start, 90f)
        }
      }
      override fun close() {}
    })
  }

  private fun hitBounds(shape: Shape, dx: Float, dy: Float): Shape {
    val points = shape.polygons.flatten()
    val left = points.minOf { it.x } - dx; val top = points.minOf { it.y } - dy
    return rect(left, top, points.maxOf { it.x } + dx - left, points.maxOf { it.y } + dy - top)
  }

  private fun touchTargets(l: PadLayout): List<Pair<String, Shape>> {
    val targets = mutableListOf("LCD touch" to rect(l.lcd), "Menu touch" to rect(l.menuHit(16)))
    listOf(l.leftStick, l.rightStick).forEachIndexed { i, at -> if (at != null) targets.add("stick $i touch" to circle(at, l.stickWell * 1.15f)) }
    l.facePositions.forEachIndexed { i, at -> if (at != null) targets.add("face $i touch" to circle(at, l.faceButtonRadius * 1.22f)) }
    if (l.hasDpad) targets.add("D-pad touch" to circle(l.dpad, l.dpadHitRadius()))
    for ((name, at) in listOf("Select" to l.select, "Start" to l.start)) {
      targets.add("$name touch" to rect(l.menuHit(if(name=="Select")8 else 9)))
    }
    if (l.innerTriggers) for (left in listOf(true, false)) targets.add("trigger $left touch" to hitBounds(pill(l.innerTriggerCenter(left), 80f, 32f, l.innerTriggerAngle(left)), 10f, 10f))
    return targets
  }

  private fun controls(l: PadLayout): List<Pair<String, Shape>> {
    val out = mutableListOf<Pair<String, Shape>>()
    val lcd = l.lcd
    out.add("LCD" to rect(lcd.left, lcd.top, lcd.width(), lcd.height()))
    if (l.hasDpad) {
      val a = l.dpadArm; val h = a * 0.355f
      out.add("D-pad" to Shape(rect(l.dpad.x - h, l.dpad.y - a, h * 2, a * 2).polygons + rect(l.dpad.x - a, l.dpad.y - h, a * 2, h * 2).polygons))
    }
    l.facePositions.forEachIndexed { i, at -> if (at != null) out.add("face $i" to circle(at, l.faceButtonRadius)) }
    listOf(l.leftStick, l.rightStick).forEachIndexed { i, at -> if (at != null) out.add("stick $i" to circle(at, l.stickWell)) }
    out.add("Select" to pill(l.select, l.pillLength, l.pillThickness, l.pillAngle))
    out.add("Start" to pill(l.start, l.pillLength, l.pillThickness, l.pillAngle))
    out.add("Menu" to circle(l.menu, l.menuRadius))
    if (l.innerTriggers) for (left in listOf(true, false)) out.add("trigger $left" to pill(l.innerTriggerCenter(left), 80f, 32f, l.innerTriggerAngle(left)))
    return out
  }

  private fun layouts(check: (PadLayout, String) -> Unit) {
    for (aspect in listOf(20f / 9, 19.5f / 9, 16f / 9)) for (inset in listOf(0f, 72f)) {
      val fit = ScreenFit.fitting(1080 * aspect, 1080f, left = inset, right = 0f, bottom = 24f)
      for (style in PadStyle.entries) for (complete in listOf(false, true)) for (trigger in PadLayout.Triggers.entries) {
        val r = style.resolve(complete)
        check(PadLayout.make(r.complete, r.twoButtons, r.analog, trigger, fit), "$aspect inset=$inset $style gameFull=$complete $trigger")
      }
      check(PadLayout.console(fit), "$aspect inset=$inset console")
      check(PadLayout.console(fit, game = true), "$aspect inset=$inset game list")
    }
  }

  @Test fun noControlsOverlapAtPhoneAspectsOrSideInsets() = layouts(::check)
  @Test fun noControlLeavesBody() = layouts(::checkBody)
  @Test fun touchTargetsStayNearTheBody() = layouts(::checkTouch)
  @Test fun shouldersNeverOverlapStickWellsOrFaceDish() = layouts(::checkShoulders)

  private fun check(layout: PadLayout, description: String) {
    val controls = controls(layout)
    for ((i, a) in controls.withIndex()) for (b in controls.drop(i + 1)) {
      assertFalse("$description: ${a.first} overlaps ${b.first}", a.second.overlaps(b.second))
    }
    for ((name, shape) in controls) {
      val points = shape.points
      assertTrue("$description: $name left", points.minOf { it.x } >= layout.screen.side - 0.01)
      assertTrue("$description: $name right", points.maxOf { it.x } <= layout.width - layout.screen.side + 0.01)
      assertTrue("$description: $name bottom", points.maxOf { it.y } <= layout.height - layout.screen.bottom + 0.01)
      assertTrue("$description: $name top", points.minOf { it.y } >= -0.01)
    }
  }

  private fun checkBody(layout: PadLayout, description: String) {
    val shell = OutlineIndex(body(layout))
    // Shoulders sit above the body; all controls drawn on the shell stay on the moulding.
    for ((name, shape) in controls(layout)) for (polygon in shape.polygons) {
      for ((i, a) in polygon.withIndex()) {
        val b = polygon[(i + 1) % polygon.size]
        for (step in 0..16) {
          val x = a.x + (b.x - a.x) * step / 16; val y = a.y + (b.y - a.y) * step / 16
          if (x in 0f..layout.width && y in 0f..layout.height) assertTrue("$description: $name outside body at $x,$y", shell.contains(x, y))
        }
      }
    }
  }

  private fun checkTouch(layout: PadLayout, description: String) {
    val outline = body(layout); val shell = OutlineIndex(outline)
    for ((name, shape) in touchTargets(layout)) for (polygon in shape.polygons) {
      for ((i, a) in polygon.withIndex()) {
        val b = polygon[(i + 1) % polygon.size]
        for (step in 0..16) {
          val x = a.x + (b.x - a.x) * step / 16; val y = a.y + (b.y - a.y) * step / 16
          if (x !in 0f..layout.width || y !in 0f..layout.height || shell.contains(x, y)) continue
          // Forgiving touch targets can extend slightly into the surrounding black margin.
          assertTrue("$description: $name leaves the body at $x,$y", GeometryChecks.edgeDistance(outline, P(x, y)) <= 14f)
        }
      }
    }
  }

  private fun checkShoulders(layout: PadLayout, description: String) {
    if (layout.kind != PadLayout.Kind.CONSOLE) for (left in listOf(true, false)) {
      val hits = mutableListOf(rect(layout.shoulderHit(left, false)))
      if (layout.triggers && layout.triggerStyle == PadLayout.Triggers.STACKED) {
        hits.add(rect(layout.shoulderHit(left, true)))
        assertFalse("$description: shoulder rows overlap", hits[0].overlaps(hits[1]))
      }
      val wells = listOfNotNull(layout.leftStick, layout.rightStick).map { circle(it, layout.stickWell) } + circle(layout.face, layout.faceDish)
      for (hit in hits) for (well in wells) assertFalse("$description: shoulder $left overlaps stick well or face dish", hit.overlaps(well))
    }
  }

  @Test fun screenFillsExactlyAndInsetsAreSymmetricAfterRotation() {
    val a = ScreenFit.fitting(2400f, 1080f, left = 72f, bottom = 30f)
    val b = ScreenFit.fitting(2400f, 1080f, right = 72f, bottom = 30f)
    assertEquals(a, b)
    assertEquals(2400f, a.width * a.scale, 0.001f)
    assertEquals(1080f, a.height * a.scale, 0.001f)
    assertEquals(72f, a.side * a.scale, 0.001f)
    assertEquals(30f, a.bottom * a.scale, 0.001f)
    val square = ScreenFit.fitting(1080f, 1080f)
    assertEquals(940f, square.width, 0f)
    assertEquals(940f, square.height, 0f)
  }

  @Test fun plasticInsetsDefaultToControlsButCanExcludeGestures() {
    val legacy = ScreenFit.fitting(915f, 412f, left = 45f, bottom = 32f, corner = 16f)
    assertEquals(legacy.side, legacy.plasticSide, 0f)
    assertEquals(legacy.bottom, legacy.plasticBottom, 0f)
    val split = ScreenFit.fitting(915f, 412f, left = 45f, bottom = 32f, corner = 16f,
      plasticLeft = 30f, plasticRight = 0f, plasticBottom = 0f)
    assertEquals(legacy.controls, split.controls)
    assertEquals(30f, split.hardware.left * split.scale, .001f)
    assertEquals(split.height - 8, split.hardware.bottom, .001f)
    for (full in listOf(false, true)) {
      val before = PadLayout.make(full, false, false, screen = legacy)
      val after = PadLayout.make(full, false, false, screen = split)
      assertEquals(before.dpad, after.dpad); assertEquals(before.face, after.face)
      assertEquals(before.leftStick, after.leftStick); assertEquals(before.rightStick, after.rightStick)
      assertEquals(before.lcd, after.lcd); assertEquals(before.select, after.select); assertEquals(before.start, after.start)
    }
    val corners = ScreenFit.fitting(915f, 412f, left = 45f, bottom = 32f, corner = 16f,
      plasticLeft = 0f, plasticRight = 0f, plasticBottom = 0f)
    assertEquals(16f, corners.hardware.left * corners.scale, .001f)
  }

  @Test fun autoFollowsGameAndExplicitStylesWin() {
    assertEquals(PadStyle.Resolved(false, false, false), PadStyle.AUTO.resolve(false))
    assertEquals(PadStyle.Resolved(true, false, false), PadStyle.AUTO.resolve(true))
    for (game in listOf(false, true)) {
      assertEquals(PadStyle.Resolved(true, false, false), PadStyle.FULL.resolve(game))
      assertEquals(PadStyle.Resolved(false, false, false), PadStyle.CLASSIC.resolve(game))
      assertEquals(PadStyle.Resolved(false, false, true), PadStyle.STICK.resolve(game))
      assertEquals(PadStyle.Resolved(false, true, false), PadStyle.TWO.resolve(game))
    }
  }
}
