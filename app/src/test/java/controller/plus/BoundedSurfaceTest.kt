package controller.plus

import org.junit.Assert.*
import org.junit.Test

class BoundedSurfaceTest {
  private fun layouts(check: (String, SurfaceLayout) -> Unit) {
    for (screen in GeometryChecks.screens + GeometryChecks.gestureScreens + GeometryChecks.emulatorScreen) for (mode in listOf(ControllerMode.WHEEL, ControllerMode.FLIGHT))
      check("$screen $mode", SurfaceLayout(screen.fit(460f), mode))
  }

  @Test fun modulesStayInsideTheScreenAndApart() = layouts { name, l ->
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
      var turn = -lock
      while(turn<=lock) {
        for(angle in listOf(196f,-16f)) {
          val y=l.hub.y+kotlin.math.sin(Math.toRadians((angle+turn).toDouble())).toFloat()*(l.outer+20)
          assertTrue("$screen paddle top $turn",y-18>=l.bezel.bottom+6-.001f)
          assertTrue("$screen paddle bottom $turn",y+18<=l.bounds.bottom+.001f)
        };turn+=.5f
      }
    }
  }

  @Test fun everyButtonPedalAndThrottleGripStaysInTheInputSafeArea() = layouts { name, l ->
    val shapes = mutableListOf<List<P>>()
    for ((at, w, h) in listOf(Triple(l.menu, 40f, 40f), Triple(l.select, 60f, 24f), Triple(l.start, 60f, 24f), Triple(l.center, 40f, 40f)))
      shapes.add(GeometryChecks.rect(DesignRect(at.x-w/2, at.y-h/2, at.x+w/2, at.y+h/2), h/2))
    for ((at, _) in l.keys) shapes.add(GeometryChecks.circle(at, if (l.mode == ControllerMode.WHEEL) 32f else 30f))
    if (l.mode == ControllerMode.WHEEL) {
      shapes.add(GeometryChecks.rect(l.gas, 20f)); shapes.add(GeometryChecks.rect(l.brake, 20f))
    } else {
      shapes.add(GeometryChecks.circle(l.fire, 58f)); shapes.add(GeometryChecks.rect(l.lever))
      for (y in listOf(l.lever.top, l.lever.bottom)) shapes.add(GeometryChecks.rect(DesignRect(l.lever.centerX()-62, y-24, l.lever.centerX()+62, y+24), 22f))
      assertTrue("$name display floor", l.plate.bottom <= l.bounds.bottom - 6 + .001f)
    }
    for (shape in shapes) GeometryChecks.bounded(name, l.controls, shape)
  }

  @Test fun dashKeysAndNamesStayOnTheDash() = layouts { name, l ->
    val dash = contourPoints(l::traceDash)
    GeometryChecks.onBody("$name LCD bezel", dash, GeometryChecks.rect(l.bezel, 16f))
    for ((at, w, h) in listOf(Triple(l.menu, 40f, 40f), Triple(l.select, 60f, 24f), Triple(l.start, 60f, 24f), Triple(l.center, 40f, 40f))) {
      GeometryChecks.onBody("$name dash key", dash, GeometryChecks.rect(DesignRect(at.x - w/2, at.y - h/2, at.x + w/2, at.y + h/2), h/2), 0f)
      GeometryChecks.onBody("$name dash label", dash, GeometryChecks.rect(DesignRect(at.x - 26, at.y + 24, at.x + 26, at.y + 38)), 0f)
    }
  }

  @Test fun wheelPedalsKeysAndNamesHaveRoom() = layouts { name, l ->
    if (l.mode == ControllerMode.WHEEL) {
      assertEquals(106f, l.brake.width(), .001f); assertEquals(254f, l.brake.height(), .001f)
      assertEquals(106f, l.gas.width(), .001f); assertEquals(266f, l.gas.height(), .001f)
      for ((i, pedal) in listOf(l.brake, l.gas).withIndex()) {
        val pod = contourPoints { l.tracePod(i, it) }
        // Native iOS also subtracts the wheel clearance circle from the pod.
        // The unchanged iOS gas lip has 5.23 units above it on 844x390 with a 21-point bottom inset.
        // The six-unit requirement applies to the gamepad recesses; preserve the native pedal geometry.
        GeometryChecks.onBody("$name pedal", pod, GeometryChecks.rect(GeometryChecks.inset(pedal, -12f), 30f), if (l.fit.plasticBottom < l.fit.bottom) 5.9f else 5.2f)
        val meter = if (i == 0) DesignRect(pedal.right + 11, pedal.top + 6, pedal.right + 31, pedal.bottom - 6)
          else DesignRect(pedal.left - 31, pedal.top + 6, pedal.left - 11, pedal.bottom - 6)
        GeometryChecks.onBody("$name meter recess", pod, GeometryChecks.rect(meter, 7f))
        val halfWidth = if (i == 0) 35f else 24f
        val y = pedal.bottom + 25
        GeometryChecks.onBody("$name pedal label", pod, GeometryChecks.rect(DesignRect(pedal.centerX()-halfWidth, y-7, pedal.centerX()+halfWidth, y+7)))
        assertEquals(6f, y - 7 - (pedal.bottom + 12), 0f)
        val keys = l.keys.filter { (it.first.x < l.width/2) == (i == 0) }.map { it.first }
        val top = keys.minOf { it.y }; val bottom = keys.maxOf { it.y }; val x = keys.first().x
        val recess = GeometryChecks.rect(DesignRect(x-46, top-46, x+46, bottom+46), 46f)
        GeometryChecks.onBody("$name key recess", pod, recess)
        for (p in recess) assertTrue("$name cockpit clearance", kotlin.math.hypot(p.x - l.hub.x, p.y - l.hub.y) >= l.outer + 24 + 5.9f)
      }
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
      val r = l.lever
      assertEquals(34f, r.width(), .001f); assertEquals(232f, r.height(), .001f)
      assertEquals(minOf(r.right + 150, l.hood.left - 8), l.pods[0].right, 0f)
      GeometryChecks.onBody("$name throttle recess", pods[0], GeometryChecks.rect(GeometryChecks.inset(r, -40f, -26f), 30f))
      for (y in listOf(r.top, r.bottom)) GeometryChecks.onBody("$name throttle grip", pods[0], GeometryChecks.rect(DesignRect(r.centerX()-62, y-24, r.centerX()+62, y+24), 22f))
      GeometryChecks.onBody("$name throttle label", pods[0], GeometryChecks.rect(DesignRect(r.centerX()-48, r.bottom+32, r.centerX()+48, r.bottom+44)))
      val keyDish = DesignRect(l.keys[1].first.x-48, l.keys[0].first.y-44, l.keys[1].first.x+74, l.keys[2].first.y+44)
      GeometryChecks.onBody("$name key recess", pods[1], GeometryChecks.rect(keyDish, 46f))
      GeometryChecks.onBody("$name FIRE collar", pods[1], GeometryChecks.circle(l.fire, 74f))
      // The collar stands clear of the dish under B X Y, centred in the console's room beside it
      // (Kaan, 19 Dec 2026: "it's inside the darker section - looks badly placed").
      assertEquals("$name dish", keyDish, l.dish)
      val toDish = l.fire.x - 74 - l.dish.right; val toEdge = l.bounds.right - (l.fire.x + 74)
      assertTrue("$name FIRE collar clear of the dish: $toDish", toDish >= 12f)
      assertEquals("$name FIRE centred beside the dish", toDish, toEdge, .01f)
      for ((at, _) in l.keys) GeometryChecks.onBody("$name key", pods[1], GeometryChecks.circle(at, 36f), 0f)
      val plate = GeometryChecks.rect(l.plate, 34f)
      for (x in listOf(-1, 1)) for (y in listOf(-1, 1)) GeometryChecks.onBody("$name screw", plate,
        GeometryChecks.circle(P(l.instrument.x+x*l.screwOffset, l.instrument.y+y*l.screwOffset), 8f), 0f)
    }
  }
}
