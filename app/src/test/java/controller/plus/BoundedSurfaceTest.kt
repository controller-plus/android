package controller.plus

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot

class BoundedSurfaceTest {
  /** The narrowest phones, a square one (an opened fold), and narrow ones with a cutout beside the
   *  controls (a small phone, a closed fold), where L and R come closest to MENU and CENTER. */
  private val small = listOf(GeometryChecks.Screen(568f, 320f), GeometryChecks.Screen(640f, 360f),
    GeometryChecks.Screen(800f, 360f), GeometryChecks.Screen(720f, 720f),
    GeometryChecks.Screen(568f, 320f, 24f), GeometryChecks.Screen(640f, 360f, 36f), GeometryChecks.Screen(640f, 360f, 48f, 24f),
    GeometryChecks.Screen(626f, 440f, 62f, 21f), GeometryChecks.Screen(720f, 720f, 48f))
  private val screens = GeometryChecks.screens + GeometryChecks.gestureScreens + GeometryChecks.emulatorScreen + small
  /** Every screen with the wheel in both its layouts and with the flight stick. */
  private fun layouts(check: (String, SurfaceLayout) -> Unit) {
    for (screen in screens) for ((mode, stays) in listOf(ControllerMode.WHEEL to true, ControllerMode.WHEEL to false, ControllerMode.FLIGHT to true))
      check("$screen $mode${if (stays) "" else " returning"}", SurfaceLayout(screen.fit(460f), mode, gasStays = stays))
  }
  /** Every screen with a game's own big keys: none, one or two on each side. */
  private fun cockpits(check: (String, SurfaceLayout) -> Unit) {
    fun keys(count: Int, from: Int) = List(count) { CockpitButton(from + it, "BIG ${from + it}") }
    for (screen in screens) for (mode in listOf(ControllerMode.WHEEL, ControllerMode.FLIGHT)) for (left in 0..2) for (right in 0..2)
      if (left + right > 0) check("$screen $mode with $left and $right", SurfaceLayout(screen.fit(460f), mode, cockpit = Cockpit(keys(left, 0), keys(right, 2))))
  }
  private fun all(check: (String, SurfaceLayout) -> Unit) { layouts(check); cockpits(check) }
  private fun outline(vararg points: P) = points.toList()
  /** The D-pad's plus, a third of its arms wide on each side (Kit.crossPath). */
  private fun plus(c: P, a: Float) = (a * .36f).let { t -> outline(P(c.x - t, c.y - a), P(c.x + t, c.y - a), P(c.x + t, c.y - t), P(c.x + a, c.y - t),
    P(c.x + a, c.y + t), P(c.x + t, c.y + t), P(c.x + t, c.y + a), P(c.x - t, c.y + a), P(c.x - t, c.y + t), P(c.x - a, c.y + t), P(c.x - a, c.y - t), P(c.x - t, c.y - t)) }
  private fun dense(shape: List<P>) = shape.indices.flatMap { i ->
    val a = shape[i]; val b = shape[(i + 1) % shape.size]; val n = (hypot(b.x - a.x, b.y - a.y) / 4).toInt() + 1
    (0 until n).map { P(a.x + (b.x - a.x) * it / n, a.y + (b.y - a.y) * it / n) }
  }
  /** The way the flight lever's grip can stand, from full throttle to the full brake. */
  private fun grip(l: SurfaceLayout) = DesignRect(l.well.centerX() - 44, l.track.top - 24, l.well.centerX() + 44, l.track.bottom + SurfaceLayout.BRAKE_ROOM + 24)
  /** Every control as it is drawn, and what a touch on it must reach. */
  private fun controls(l: SurfaceLayout): List<Triple<String, List<P>, SurfaceTarget>> {
    fun key(at: P, w: Float, h: Float) = GeometryChecks.rect(DesignRect(at.x - w / 2, at.y - h / 2, at.x + w / 2, at.y + h / 2), h / 2)
    val out = mutableListOf<Triple<String, List<P>, SurfaceTarget>>(
      Triple("MENU", key(l.menu, 40f, 40f), SurfaceTarget.Menu), Triple("CENTER", key(l.center, 40f, 40f), SurfaceTarget.Center))
    if (l.cockpit != null) {
      out.add(Triple("START", GeometryChecks.circle(l.start, SurfaceLayout.ENGINE_RADIUS), SurfaceTarget.Start))
      l.big.forEachIndexed { i, big -> out.add(Triple(big.button.label, GeometryChecks.circle(big.center, big.r), SurfaceTarget.Big(i))) }
    } else {
      out.add(Triple("SELECT", key(l.select, 60f, 24f), SurfaceTarget.Select)); out.add(Triple("START", key(l.start, 60f, 24f), SurfaceTarget.Start))
      for (i in 0..1) out.add(Triple(if (i == 0) "L" else "R", GeometryChecks.rect(l.ends[i], 15f), SurfaceTarget.End(i)))
      out.add(Triple("D-pad", plus(l.cross, l.arm), SurfaceTarget.Cross))
    }
    l.keys.forEachIndexed { i, (at, index) -> out.add(Triple("key $index", GeometryChecks.circle(at, l.keyR), SurfaceTarget.Key(i))) }
    if (l.mode == ControllerMode.WHEEL) {
      out.add(Triple("BRAKE", GeometryChecks.rect(l.brake, 20f), SurfaceTarget.Brake)); out.add(Triple("GAS", GeometryChecks.rect(l.gas, 20f), SurfaceTarget.Gas))
    } else {
      if (l.cockpit == null) out.add(Triple("FIRE", GeometryChecks.circle(l.fire, SurfaceLayout.FIRE_RADIUS), SurfaceTarget.Fire))
      out.add(Triple("THROTTLE", GeometryChecks.rect(grip(l), 20f), SurfaceTarget.Throttle))
    }
    return out
  }

  @Test fun modulesStayInsideTheScreenAndApart() = all { name, l ->
    val modules = listOf(contourPoints(l::traceDash)) + l.pods.indices.map { i -> contourPoints { l.tracePod(i, it) } } +
      if (l.mode == ControllerMode.FLIGHT) listOf(GeometryChecks.rect(l.plate, 34f)) else emptyList()
    for (module in modules) GeometryChecks.bounded(name, l.bounds, module)
    for (i in modules.indices) for (j in modules.indices) if (i != j)
      for (p in modules[i]) assertFalse("$name modules $i / $j at $p", modules[j].encloses(p))
  }

  @Test fun fullSteeringSweepAlwaysFitsBetweenBezelAndFloor() {
    for(screen in GeometryChecks.screens + GeometryChecks.gestureScreens + GeometryChecks.emulatorScreen)for(lock in listOf(10f,45f,67.5f,90f)) {
      val l=SurfaceLayout(screen.fit(460f),ControllerMode.WHEEL,lock)
      assertTrue("$screen rim bottom",l.hub.y+l.outer<=l.bounds.bottom+.001f)
      assertTrue("$screen swept top",l.hub.y-l.sweptTop>=l.bezel.bottom+6-.001f)
      assertTrue("$screen swept bottom",l.hub.y+l.sweptBottom<=l.bounds.bottom+.001f)
    }
  }

  @Test fun everyButtonPedalAndThrottleGripStaysInTheInputSafeArea() = all { name, l ->
    for ((what, shape, _) in controls(l)) GeometryChecks.bounded("$name $what", l.controls, shape)
    if (l.mode == ControllerMode.FLIGHT) assertTrue("$name display floor", l.plate.bottom <= l.bounds.bottom - 6 + .001f)
  }

  /** Nothing drawn touches anything else that is drawn: the controls, the display and the steering wheel. */
  @Test fun noControlLiesOnAnother() = all { name, l ->
    val shapes = controls(l).map { it.first to it.second } + ("display" to GeometryChecks.rect(l.bezel, 16f)) +
      if (l.mode == ControllerMode.WHEEL) "rim" to GeometryChecks.circle(l.hub, l.outer) else "instrument" to GeometryChecks.rect(l.plate, 34f)
    val insides = shapes.map { OutlineIndex(it.second) }
    for (i in shapes.indices) for (p in dense(shapes[i].second)) for (j in shapes.indices) if (i != j && insides[j].encloses(p))
      fail("$name: ${shapes[i].first} on ${shapes[j].first} at $p")
  }

  /** A touch on what is drawn always reaches it, whatever lies beside it. */
  @Test fun everyDrawnControlAnswersItself() = all { name, l ->
    val dash = l.dashHits(44 / l.fit.scale)
    for ((what, shape, expected) in controls(l)) {
      val cx = shape.map { it.x }.average().toFloat(); val cy = shape.map { it.y }.average().toFloat()
      for (p in shape) for (k in listOf(.98f, .6f, 0f)) {
        val at = P(cx + (p.x - cx) * k, cy + (p.y - cy) * k); val reached = l.target(at, dash)
        if (reached != expected) fail("$name $what at $at reaches $reached")
      }
    }
  }

  /** While the gas stays its thumb is free, so the buttons lie there; a gas that springs back keeps
   *  that thumb busy, and they lie under the other one. */
  @Test fun theButtonsLieUnderTheFreeThumb() = layouts { name, l ->
    val middle = l.width / 2
    if (l.mode == ControllerMode.WHEEL) for ((_, index) in l.keys) assertEquals("$name key $index", l.gasStays, l.keys.first { it.second == index }.first.x > middle)
    assertEquals("$name D-pad", l.gasStays, l.cross.x < middle)
    assertTrue("$name brake left, gas right", l.brake.right < middle && l.gas.left > middle)
    if (l.mode == ControllerMode.WHEEL) assertEquals(name, l.width - l.cross.x, l.buttons.x, .01f)
  }

  /** The index fingers come over the edge: L and R answer out to the corner of the screen. */
  @Test fun shoulderKeysReachTheCorners() = layouts { name, l ->
    val dash = l.dashHits(44 / l.fit.scale)
    assertEquals(name, SurfaceTarget.End(0), l.target(P(1f, 1f), dash)); assertEquals(name, SurfaceTarget.End(1), l.target(P(l.width - 1, 1f), dash))
    for (end in l.ends) assertTrue("$name ${end.width()} wide", end.width() * l.fit.scale >= 44)
  }

  @Test fun theDpadKnowsEightDirectionsAndADeadCentre() = layouts { name, l ->
    fun at(angle: Float, r: Float) = l.directions(l.cross.at(angle, l.dishR * r))
    assertEquals(name, emptySet<Int>(), l.directions(l.cross)); assertEquals(name, emptySet<Int>(), at(40f, .1f))
    for ((angle, expected) in mapOf(-90f to setOf(12), 90f to setOf(13), 180f to setOf(14), 0f to setOf(15),
      -45f to setOf(12, 15), 135f to setOf(13, 14))) assertEquals("$name $angle", expected, at(angle, .8f))
  }

  @Test fun dashKeysAndNamesStayOnTheDash() = layouts { name, l ->
    val dash = contourPoints(l::traceDash)
    GeometryChecks.onBody("$name LCD bezel", dash, GeometryChecks.rect(l.bezel, 16f))
    for (end in l.ends) GeometryChecks.onBody("$name shoulder well", dash, GeometryChecks.rect(GeometryChecks.inset(end, -4f), 19f))
    for ((at, w, h) in listOf(Triple(l.menu, 40f, 40f), Triple(l.select, 60f, 24f), Triple(l.start, 60f, 24f), Triple(l.center, 40f, 40f))) {
      GeometryChecks.onBody("$name dash key", dash, GeometryChecks.rect(DesignRect(at.x - w/2, at.y - h/2, at.x + w/2, at.y + h/2), h/2), 0f)
      val word = GeometryChecks.rect(DesignRect(at.x - 26, at.y + 24, at.x + 26, at.y + 38))
      GeometryChecks.onBody("$name dash label", dash, word, 0f)
      for (end in l.ends) for (p in word) assertFalse("$name dash label in a shoulder's well", GeometryChecks.rect(GeometryChecks.inset(end, -4f), 19f).encloses(p))
    }
  }

  /** Also with a game's own keys, when a console may be no wider than its pedal needs. */
  @Test fun everyPedalStandsInItsConsoleWithItsNameBelow() = all { name, l ->
    if (l.mode == ControllerMode.WHEEL) for ((i, pedal) in listOf(l.brake, l.gas).withIndex()) {
      assertEquals(76f, pedal.width(), .001f); assertEquals(243f, pedal.height(), .001f)
      val pod = contourPoints { l.tracePod(i, it) }
      GeometryChecks.onBody("$name well", pod, GeometryChecks.rect(GeometryChecks.inset(pedal, -8f), 26f), 5f)
      GeometryChecks.onBody("$name pedal label", pod, GeometryChecks.rect(DesignRect(pedal.centerX()-32, pedal.bottom+15, pedal.centerX()+32, pedal.bottom+29)))
    }
  }

  /** Where the shell has a pattern, each name stands on a plain plate: below its well, on the console and
   *  clear of every control. */
  @Test fun aPedalsNameHasAPlateOfItsOwn() = all { name, l ->
    val wells = if (l.mode == ControllerMode.WHEEL) listOf(l.brake, l.gas) else listOf(l.well)
    assertEquals(name, wells.size, l.namePlates.size)
    for ((i, plate) in l.namePlates.withIndex()) {
      assertEquals("$name under its well", wells[i].centerX(), plate.centerX(), .01f); assertEquals(name, wells[i].bottom + 22, plate.centerY(), .01f)
      assertTrue("$name plate in the console", plate.left >= l.pods[i].left + 4 && plate.right <= l.pods[i].right - 4 && plate.bottom <= l.pods[i].bottom - 5.9f)
      val shape = GeometryChecks.rect(plate, 10f)
      for ((what, control, _) in controls(l)) { val inside = OutlineIndex(control); for (p in dense(shape)) assertFalse("$name plate on $what at $p", inside.encloses(p)) }
      if (l.cockpit == null) for (p in dense(shape)) assertFalse("$name plate in the D-pad's recess", hypot(p.x - l.cross.x, p.y - l.cross.y) < l.dishR)
    }
  }

  @Test fun wheelKeysAndTheirDishesHaveRoom() = layouts { name, l ->
    if (l.mode == ControllerMode.WHEEL) {
      // The four buttons lie in a tall capsule, the D-pad in a circle.
      val capsule = GeometryChecks.rect(l.dish, l.dishRadius)
      for ((i, pedal) in listOf(l.brake, l.gas).withIndex()) {
        val pod = contourPoints { l.tracePod(i, it) }
        val dish = if ((l.cross.x < l.width / 2) == (i == 0)) GeometryChecks.circle(l.cross, l.dishR) else capsule
        GeometryChecks.onBody("$name recess", pod, dish)
        for (p in dish) {
          assertTrue("$name recess in the pedal's well", !GeometryChecks.rect(GeometryChecks.inset(pedal, -8f), 26f).encloses(p))
          assertTrue("$name cockpit clearance", hypot(p.x - l.hub.x, p.y - l.hub.y) >= l.outer + 10)
        }
      }
      for ((at, _) in l.keys) GeometryChecks.onBody("$name key in its dish", capsule, GeometryChecks.circle(at, l.keyR))
      assertTrue(l.outer > 0 && l.outer <= 182f)
      if (l.bounds.bottom-l.outer-l.sweptTop >= l.bezel.bottom+6) {
        assertTrue(l.hub.y+l.outer <= l.bounds.bottom+.001f)
        assertTrue(l.hub.y-l.sweptTop >= l.bezel.bottom+6-.001f)
      }
    }
  }

  @Test fun flightThrottleFireKeysAndScrewsFit() = layouts { name, l ->
    if (l.mode == ControllerMode.FLIGHT) {
      val pods = l.pods.indices.map { i -> contourPoints { l.tracePod(i, it) } }
      val well = GeometryChecks.rect(GeometryChecks.inset(l.well, -8f), 26f)
      assertEquals(76f, l.well.width(), .001f); assertEquals(243f, l.well.height(), .001f)
      GeometryChecks.onBody("$name throttle well", pods[0], well, 5f)
      GeometryChecks.onBody("$name throttle grip", pods[0], GeometryChecks.rect(grip(l), 20f))
      for (p in GeometryChecks.rect(DesignRect(l.well.left, grip(l).top, l.well.right, grip(l).bottom))) assertTrue("$name the grip leaves its well", well.encloses(p))
      // The word's own ink, beside the console's round corner as on iPhone.
      GeometryChecks.onBody("$name throttle label", pods[0], GeometryChecks.rect(DesignRect(l.well.centerX()-41, l.well.bottom+17, l.well.centerX()+41, l.well.bottom+27)), 2f)
      val recess = GeometryChecks.circle(l.cross, l.dishR)
      GeometryChecks.onBody("$name D-pad recess", pods[0], recess)
      for (p in recess) assertFalse("$name D-pad recess in the throttle's well", well.encloses(p))
      val keyDish = DesignRect(l.keys[1].first.x-48, l.keys[0].first.y-48, l.keys[1].first.x+74, l.keys[2].first.y+48)
      GeometryChecks.onBody("$name key recess", pods[1], GeometryChecks.rect(keyDish, l.dishRadius))
      GeometryChecks.onBody("$name FIRE collar", pods[1], GeometryChecks.circle(l.fire, 74f))
      // The collar stands clear of the dish under B X Y, centred in the console's room beside it
      // (Kaan, 19 Dec 2026: "it's inside the darker section - looks badly placed").
      assertEquals("$name dish", keyDish, l.dish)
      val toDish = l.fire.x - 74 - l.dish.right; val toEdge = l.bounds.right - (l.fire.x + 74)
      assertTrue("$name FIRE collar clear of the dish: $toDish", toDish >= 12f)
      assertEquals("$name FIRE centred beside the dish", toDish, toEdge, .01f)
      // The dish is a little closer to a key in its round corners.
      for ((at, _) in l.keys) GeometryChecks.onBody("$name key in its dish", GeometryChecks.rect(l.dish, l.dishRadius), GeometryChecks.circle(at, l.keyR), 5f)
      val plate = GeometryChecks.rect(l.plate, 34f * l.plateScale)
      for (x in listOf(-1, 1)) for (y in listOf(-1, 1)) GeometryChecks.onBody("$name screw", plate,
        GeometryChecks.circle(P(l.instrument.x+x*l.screwOffset, l.instrument.y+y*l.screwOffset), 8f * l.plateScale), 0f)
    }
  }
}
