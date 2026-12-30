package controller.plus

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

/** Samples the drawing curves, never Android's no-op local-test Path implementation. */
internal object GeometryChecks {
  data class Screen(val w: Float, val h: Float, val side: Float = 0f, val bottom: Float = 0f,
                    val plasticSide: Float? = null, val plasticBottom: Float? = null, val corner: Float = 0f) {
    fun fit(height: Float = 450f) = ScreenFit.fitting(w, h, height, left = side, bottom = bottom, corner = corner,
      plasticLeft = plasticSide, plasticRight = plasticSide, plasticBottom = plasticBottom)
  }
  val gestureScreens = listOf(
    Screen(915f, 412f, 45f, 32f, 0f, 0f, 16f),
    Screen(915f, 412f, 45f, 32f, 30f, 0f, 16f),
  )
  // Insets measured on the disposable 915x412 dp emulator (136 px side, 96 px bottom at 3x).
  val emulatorScreen = Screen(915f, 412f, 136f / 3, 32f, 136f / 3, 0f, 16f)
  val screens = listOf(
    Screen(874f, 402f, 58f, 21f), Screen(956f, 440f, 58f, 21f), Screen(844f, 390f, 47f, 21f),
    Screen(915f, 412f), Screen(667f, 375f), Screen(1180f, 820f, bottom = 20f),
    Screen(960f, 432f), Screen(800f, 360f), Screen(915f, 412f, 24f),
  )

  fun edgeDistance(outline: List<P>, p: P): Float = outline.indices.minOf { i ->
    val a = outline[i]; val b = outline[(i + 1) % outline.size]
    val dx = b.x - a.x; val dy = b.y - a.y
    val f = (((p.x - a.x) * dx + (p.y - a.y) * dy) / (dx * dx + dy * dy).coerceAtLeast(0.000001f)).coerceIn(0f, 1f)
    hypot(p.x - a.x - f * dx, p.y - a.y - f * dy)
  }
  fun pill(c: P, w: Float, h: Float, angle: Float = 0f): List<P> {
    val a = Math.toRadians(angle.toDouble())
    return List(240) { i ->
      val t = i * PI / 120; val x = sign(cos(t)) * (w - h) / 2 + cos(t) * h / 2; val y = sin(t) * h / 2
      P(c.x + (x * cos(a) - y * sin(a)).toFloat(), c.y + (x * sin(a) + y * cos(a)).toFloat())
    }
  }
  fun circle(c: P, r: Float) = pill(c, r * 2, r * 2)
  fun rect(b: DesignRect, radius: Float = 0f) = contourPoints { it.roundedRect(b, radius) }
  fun inset(r: DesignRect, x: Float, y: Float = x) = DesignRect(r.left + x, r.top + y, r.right - x, r.bottom - y)
  fun onBody(name: String, outline: List<P>, points: List<P>, clearance: Float = 5.9f) {
    for (p in points) {
      assertTrue("$name outside at $p", outline.encloses(p))
      assertTrue("$name plastic ${edgeDistance(outline, p)} at $p", edgeDistance(outline, p) >= clearance)
    }
  }
  fun bounded(name: String, b: DesignRect, points: List<P>) {
    for (p in points) assertTrue("$name outside $b at $p", p.x >= b.left - .001f && p.x <= b.right + .001f && p.y >= b.top - .001f && p.y <= b.bottom + .001f)
  }
}

class BoundedShellTest {
  private fun layouts(check: (String, PadLayout) -> Unit) {
    for (screen in GeometryChecks.screens + GeometryChecks.gestureScreens + GeometryChecks.emulatorScreen) {
      val fit = screen.fit()
      val layouts = listOf(
        "classic" to PadLayout.make(false, false, false, screen = fit),
        "two" to PadLayout.make(false, true, false, screen = fit),
        "stick" to PadLayout.make(false, false, true, screen = fit),
        "full inner" to PadLayout.make(true, false, false, PadLayout.Triggers.INNER, fit),
        "full top" to PadLayout.make(true, false, false, PadLayout.Triggers.STACKED, fit),
        "console" to PadLayout.console(fit),
        "game list" to PadLayout.console(fit, game = true),
      )
      for ((name, l) in layouts) check("$screen $name", l)
    }
  }

  @Test fun bodyAndFlapsStayInsidePlasticBounds() = layouts { name, l ->
    GeometryChecks.bounded(name, l.bounds, l.bodyOutline())
    assertTrue(l.bounds.left >= max(l.screen.plasticSide, l.screen.corner) - .001f)
    if (l.kind != PadLayout.Kind.CONSOLE) for (left in listOf(true, false)) {
      for (trigger in if (l.triggers && l.triggerStyle == PadLayout.Triggers.STACKED) listOf(false, true) else listOf(false)) {
        val outline = contourPoints { l.traceShoulder(it, left, trigger) }
        GeometryChecks.bounded("$name flap $left/$trigger", l.bounds, outline)
        GeometryChecks.bounded("$name pressed flap $left/$trigger", l.bounds, outline.map { it.copy(y = it.y + 3) })
      }
    }
  }

  @Test fun everyRecessKeepsSixUnitsOfPlastic() = layouts { name, l ->
    val recesses = mutableListOf("face dish" to GeometryChecks.circle(l.face, l.faceDish))
    if (l.hasDpad) recesses.add("D-pad" to GeometryChecks.circle(l.dpad, l.dpadRecess))
    for (c in listOfNotNull(l.leftStick, l.rightStick)) recesses.add("stick" to GeometryChecks.circle(c, l.stickWell))
    val f = l.facePositions; val r = l.faceButtonRadius
    for ((a, b) in if (l.twoButtons) listOf(f[2]!! to f[1]!!) else listOf(f[3]!! to f[0]!!, f[2]!! to f[1]!!)) {
      val mid = P((a.x + b.x) / 2, (a.y + b.y) / 2)
      recesses.add("face pair" to GeometryChecks.pill(mid, hypot(b.x - a.x, b.y - a.y) + r * 2.5f, r * 2.5f, Math.toDegrees(atan2(b.y - a.y, b.x - a.x).toDouble()).toFloat()))
    }
    if (l.innerTriggers) for (left in listOf(true, false)) recesses.add("trigger" to GeometryChecks.pill(l.innerTriggerCenter(left), 92f, 44f, l.innerTriggerAngle(left)))
    l.proKey?.let { c -> recesses.add("PRO well" to GeometryChecks.pill(c, l.proSize.x + 14, l.proSize.y + 12)) }
    recesses.add("LCD" to GeometryChecks.rect(l.lcd, 18f))
    // SELECT, MENU and START sit in wells 3 units larger all round (Kaan, 18 Dec 2026).
    l.languageKey?.let { c -> recesses.add("language well" to GeometryChecks.pill(c, l.languageSize.x + 14, l.languageSize.y + 12)) }
    if (l.kind != PadLayout.Kind.CONSOLE) recesses.add("menu well" to GeometryChecks.circle(l.menu, l.menuRadius + 3))
    for (c in listOf(l.select, l.start)) recesses.add("small key well" to GeometryChecks.pill(c, l.pillLength + 6, l.pillThickness + 6, l.pillAngle))
    val outline = l.bodyOutline()
    for ((what, points) in recesses) GeometryChecks.onBody("$name $what", outline, points)
  }

  @Test fun selectAndStartNamesClearTheirNeighboursByFour() = layouts { name, l ->
    if (l.complete) for ((word, data) in listOf(
      "SELECT" to Triple(l.select, l.dpad, l.dpadRecess), "START" to Triple(l.start, l.rightStick!!, l.stickWell))) {
      val (key, c, radius) = data
      // The printed name sits below the key's well (Kaan, 18 Dec 2026), at the gap the pad prints it:
      // where the keys took their closest spot (wide side insets), that gap closes in half steps
      // until both names clear by 4, as in the SDK.
      val at = l.labelCenter(key, l.nameGap); val a = -22 * PI / 180
      var closest = Float.MAX_VALUE
      for (i in -32..32) for (j in listOf(-3.75f, 3.75f)) {
        val x = at.x + i * .5 * cos(a) - j * sin(a); val y = at.y + i * .5 * sin(a) + j * cos(a)
        closest = min(closest, hypot(x - c.x, y - c.y).toFloat())
      }
      assertTrue("$name $word clearance ${closest - radius} at gap ${l.nameGap}", closest - radius >= 4f)
    }
  }

  @Test fun everyControlStaysInTheInputSafeArea() = layouts { name, l ->
    val shapes = mutableListOf(GeometryChecks.circle(l.face, l.faceDish), GeometryChecks.rect(l.lcd, 18f))
    if (l.kind != PadLayout.Kind.CONSOLE) shapes.add(GeometryChecks.circle(l.menu, l.menuRadius))
    l.languageKey?.let { shapes.add(GeometryChecks.pill(it, l.languageSize.x, l.languageSize.y)) }
    if (l.hasDpad) shapes.add(GeometryChecks.circle(l.dpad, l.dpadRecess))
    for (c in listOfNotNull(l.leftStick, l.rightStick)) shapes.add(GeometryChecks.circle(c, l.stickWell))
    for (c in listOfNotNull(*l.facePositions.toTypedArray())) shapes.add(GeometryChecks.circle(c, l.faceButtonRadius))
    for (c in listOf(l.select, l.start)) shapes.add(GeometryChecks.pill(c, l.pillLength, l.pillThickness, l.pillAngle))
    l.proKey?.let { shapes.add(GeometryChecks.pill(it, l.proSize.x, l.proSize.y)) }
    if (l.kind != PadLayout.Kind.CONSOLE) for (left in listOf(true, false)) {
      // Flaps extend to the plastic edge; their touch strips deliberately extend beyond the
      // screen, as on iOS. They are checked against the plastic bounds separately.
      val strip = l.shoulderHit(left, false)
      assertTrue("$name shoulder strip reaches the edge", if (left) strip.left <= 0f else strip.right >= l.width)
      if (l.innerTriggers) shapes.add(GeometryChecks.pill(l.innerTriggerCenter(left), 80f, 32f, l.innerTriggerAngle(left)))
    }
    for (points in shapes) GeometryChecks.bounded(name, l.screen.controls, points)
  }

  @Test fun consoleRightColumnMovesTogether() = layouts { name, l ->
    if (l.kind == PadLayout.Kind.CONSOLE) {
      assertEquals(name, l.face.x, l.menu.x, 0f)
      assertEquals(name, l.face.x, l.start.x, 0f)
    }
  }

  @Test fun innerTriggerRecessClearsTheFaceDish() = layouts { name, l ->
    if (l.innerTriggers) assertTrue(name, l.dishGap(l.innerTriggerCenter(false), 92f, 44f, -8f) >= 2f)
  }

  @Test fun flapLabelAnchorsStayInsideTheirFlapsAndAboveTheShell() = layouts { name, l ->
    if (l.kind != PadLayout.Kind.CONSOLE) for (left in listOf(true, false)) {
      for (trigger in if (l.triggers && l.triggerStyle == PadLayout.Triggers.STACKED) listOf(false, true) else listOf(false)) {
        val at = l.shoulderLabel(left, trigger); val size = l.shoulderLabelSize(left, trigger)
        assertTrue("$name label size", size > 0 && size <= if (trigger) 17f else 22f)
        // JVM Path/font stubs cannot measure ink. Native checks use the actual glyph outlines.
        val label = listOf(at)
        GeometryChecks.onBody("$name label $left/$trigger", contourPoints { l.traceShoulder(it, left, trigger) }, label, 0f)
        val cover = if (trigger) contourPoints { l.traceShoulder(it, left, false) } else l.bodyOutline()
        for (p in label) assertFalse("$name label hidden by ${if (trigger) "bumper" else "shell"}", cover.encloses(p))
        val strip = l.shoulderHit(left, trigger)
        assertEquals("$name inner end", l.shoulderFlap(left, false).innerX, if (left) strip.right else strip.left, .001f)
        assertEquals("$name outer touch edge", if (left) -20f else l.width+20, if (left) strip.left else strip.right, .001f)
      }
    }
  }

  @Test fun shoulderStripsClearAllWellsAndContainTheirLabels() = layouts { name, l ->
    if (l.kind != PadLayout.Kind.CONSOLE) for (left in listOf(true, false)) {
      val wells = listOf(l.face to l.faceDish) + listOfNotNull(l.leftStick, l.rightStick).map { it to l.stickWell } +
        if (l.hasDpad) listOf(l.dpad to l.dpadRecess) else emptyList()
      for (trigger in if (l.triggers && l.triggerStyle == PadLayout.Triggers.STACKED) listOf(false, true) else listOf(false)) {
        val hit = l.shoulderHit(left, trigger)
        assertTrue("$name label touch", hit.contains(l.shoulderLabel(left, trigger)))
        assertTrue("$name edge touch", hit.contains(P(if (left) hit.left + 1 else hit.right - 1, (max(0f, hit.top) + hit.bottom) / 2)))
        for ((c, r) in wells) {
          val dx = max(0f, max(hit.left - c.x, c.x - hit.right)); val dy = max(0f, max(hit.top - c.y, c.y - hit.bottom))
          assertTrue("$name shoulder overlaps well", hypot(dx, dy) >= r)
        }
      }
    }
  }
}
