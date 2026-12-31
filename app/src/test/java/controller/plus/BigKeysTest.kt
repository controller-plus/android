package controller.plus

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/** A game's own big keys beside the pedals ([Cockpit]): how large they are, where they stand and what a
 *  thumb reaches. [BoundedSurfaceTest] checks on every screen that nothing lies on anything else. */
class BigKeysTest {
  private val drift = CockpitButton(2, "DRIFT", CockpitButton.Look.TIRE)
  private val boost = CockpitButton(0, "BOOST", CockpitButton.Look.BOOST, .1)
  private val fire = CockpitButton(0, "FIRE", CockpitButton.Look.FIRE)
  private val steady = CockpitButton(2, "STEADY")
  private val afterburner = CockpitButton(3, "BOOST", CockpitButton.Look.BOOST)
  private val race = Cockpit(listOf(drift), listOf(boost))
  private val flight = Cockpit(listOf(afterburner), listOf(fire, steady))
  private fun wheel(w: Float, h: Float, cockpit: Cockpit? = race, side: Float = 0f, bottom: Float = 0f) =
    SurfaceLayout(ScreenFit.fitting(w, h, 460f, left = side, right = side, bottom = bottom), ControllerMode.WHEEL, cockpit = cockpit)
  private fun stick(w: Float, h: Float, cockpit: Cockpit? = flight, side: Float = 0f, bottom: Float = 0f) =
    SurfaceLayout(ScreenFit.fitting(w, h, 460f, left = side, right = side, bottom = bottom), ControllerMode.FLIGHT, cockpit = cockpit)
  /** How wide a key is on a screen with one pixel to the dp. */
  private fun SurfaceLayout.dp(key: BigKey) = key.r * 2 * fit.scale
  private fun SurfaceLayout.dp(label: String) = dp(big.first { it.button.label == label })
  private fun SurfaceLayout.hits() = dashHits(44 / fit.scale)

  @Test fun driftAndPlainShareTheFullBlackCapAndFireKeepsItsCollar() {
    val black = CockpitCap.of(drift.look)
    assertSame(CockpitCap.BLACK, black)
    assertSame(black, CockpitCap.of(steady.look))
    assertEquals(73f, black.radius, 0f)
    assertEquals(73f, CockpitCap.of(fire.look).radius, 0f)
    assertEquals(54f, CockpitCap.of(boost.look).radius, 0f)
    assertEquals(65f, CockpitCap.START.radius, 0f)
    assertEquals(40f, CockpitPaint.ENGINE, 0f)
    assertEquals(74f, CockpitPaint.FLIGHT_FIRE, 0f)
    assertEquals(96, CockpitCap.START.cuts(40f))
    assertEquals(124, black.cuts(61.9f))
    assertEquals(192, black.cuts(62f))
    for (cap in CockpitCap.entries) assertEquals(1.7f, cap.face(0f) - cap.face(1f), .00001f)
    assertEquals(-5.8f, CockpitPaint.capY(0f), .00001f)
    assertEquals(.7f, CockpitPaint.capY(1f), .00001f)
  }

  @Test fun boostHasFiftyDivisionsAndItsIndexFollowsTheGame() {
    assertEquals(50, CockpitPaint.DIVISIONS)
    assertEquals(130f, CockpitPaint.dial(0f), 0f)
    assertEquals(158f, CockpitPaint.dial(boost.needs.toFloat()), .0001f)
    assertEquals(270f, CockpitPaint.dial(.5f), 0f)
    assertEquals(410f, CockpitPaint.dial(1f), 0f)
  }

  @Test fun aKeyBesideAPedalIsAboutThreeThumbsWide() {
    for ((w, h, least) in listOf(Triple(667f, 375f, 130f), Triple(640f, 360f, 130f), Triple(852f, 393f, 155f))) {
      val own = wheel(w, h)
      for (key in own.big) assertTrue("$w x $h ${key.button.label}: ${own.dp(key)} dp", own.dp(key) >= least)
      // The one that matters most under the right thumb, and the one beside the throttle.
      val plane = stick(w, h)
      for (label in listOf("BOOST", "FIRE")) assertTrue("$w x $h $label: ${plane.dp(label)} dp", plane.dp(label) >= least - 2)
      assertTrue("$w x $h STEADY: ${plane.dp("STEADY")} dp", plane.dp("STEADY") >= 70)
    }
    // With a cutout beside the controls and the home line below them.
    for ((w, h) in listOf(844f to 390f, 874f to 402f, 932f to 430f)) {
      val own = wheel(w, h, side = 59f, bottom = 21f)
      for (key in own.big) assertTrue("$w x $h ${key.button.label}: ${own.dp(key)} dp", own.dp(key) >= 140)
    }
  }

  @Test fun theRegularFourKeysAreAsWideAsAThumb() {
    for ((w, h) in listOf(844f to 390f, 874f to 402f, 932f to 430f)) {
      val l = wheel(w, h, null, side = 59f, bottom = 21f)
      assertTrue("$w x $h: ${l.keyR * 2 * l.fit.scale} dp", l.keyR * 2 * l.fit.scale >= 60)
    }
    for (screen in listOf(568f to 320f, 626f to 440f, 640f to 360f, 720f to 720f)) for (side in listOf(0f, 24f, 48f, 62f)) for (l in listOf(wheel(screen.first, screen.second, null, side), stick(screen.first, screen.second, null, side)))
      for (a in l.keys) for (b in l.keys) if (a.second < b.second)
        assertTrue("$screen with $side: ${a.second} and ${b.second}", hypot(a.first.x - b.first.x, a.first.y - b.first.y) - 2 * l.keyR >= 3)
  }

  /** A short window, with Android's three keys under it: the round keys get smaller and never touch. */
  @Test fun roundKeysNeverTouchInAShortWindow() {
    fun gap(l: SurfaceLayout) = l.keys.flatMap { a -> l.keys.filter { it.second > a.second }.map { b -> hypot(a.first.x - b.first.x, a.first.y - b.first.y) - 2 * l.keyR } }.min()
    for (w in listOf(480f, 568f, 640f, 731f, 800f, 960f, 1280f)) for (h in listOf(200f, 240f, 270f, 300f, 320f, 360f, 411f)) for (side in listOf(0f, 24f, 48f)) for (bottom in listOf(0f, 24f, 48f)) {
      if (w < h * 1.3f) continue
      for (l in listOf(wheel(w, h, null, side, bottom), stick(w, h, null, side, bottom))) {
        val name = "$w x $h, $side beside and $bottom below, ${l.mode}"
        assertTrue("$name: ${gap(l)} units apart", gap(l) >= 3.99f)
        assertTrue("$name: a key of ${l.keyR}", l.keyR in 20f..42f)
        for ((at, _) in l.keys) {
          assertTrue("$name: under Android's keys", at.y + l.keyR <= l.controls.bottom + .01f)
          assertTrue("$name: out of the dish", at.y - l.keyR >= l.dish.top && at.y + l.keyR <= l.dish.bottom && at.x - l.keyR >= l.dish.left && at.x + l.keyR <= l.dish.right)
          if (l.mode == ControllerMode.FLIGHT) assertTrue("$name: on FIRE", hypot(at.x - l.fire.x, at.y - l.fire.y) >= l.keyR + SurfaceLayout.FIRE_RADIUS + 4)
        }
      }
    }
    // The browser's numbers for the narrowest of them.
    val short = stick(640f, 240f, null, bottom = 24f)
    assertEquals(41.97f, short.keyR, .01f); for ((i, y) in listOf(192f, 276f, 360f).withIndex()) assertEquals(y, short.keys[i].first.y, .01f); assertEquals(276f, short.fire.y, .01f)
    // Usual screens keep the keys they had.
    for (l in listOf(stick(667f, 375f, null), stick(852f, 393f, null, 59f, 21f), stick(1180f, 820f, null, bottom = 20f))) { assertEquals(42f, l.keyR, 0f); assertEquals(50f, l.dishRadius, 0f); assertEquals(122f, l.dish.width(), .01f) }
    for (l in listOf(wheel(667f, 375f, null), wheel(852f, 393f, null, 59f, 21f), wheel(1180f, 820f, null, bottom = 20f))) assertEquals(40.5f, l.keyR, .01f)
  }

  /** HORN sends button 8, which SELECT sends on the regular dash. With the game gone it is still HORN: only the key
   *  that says DISCONNECT leaves. */
  @Test fun onlyTheKeyThatSaysDisconnectLeaves() {
    val horn = Cockpit(listOf(CockpitButton(8, "HORN")), listOf(boost))
    for (own in listOf(wheel(852f, 393f, horn), stick(852f, 393f, horn))) for (gone in listOf(false, true)) {
      assertEquals(SurfaceTarget.Big(0), own.target(own.big[0].center, own.hits(), gone))
      assertEquals(if (gone) SurfaceTarget.Leave else SurfaceTarget.Start, own.target(own.start, own.hits(), gone))
      assertEquals(SurfaceTarget.Menu, own.target(own.menu, own.hits(), gone)); assertEquals(SurfaceTarget.Center, own.target(own.center, own.hits(), gone))
    }
    for (regular in listOf(wheel(852f, 393f, null), stick(852f, 393f, null))) {
      assertEquals(SurfaceTarget.Leave, regular.target(regular.select, regular.hits(), gone = true)); assertEquals(SurfaceTarget.Start, regular.target(regular.start, regular.hits(), gone = true))
      assertEquals(SurfaceTarget.Select, regular.target(regular.select, regular.hits()))
    }
  }

  /** A volume key holds BOOST as TalkBack taps it: BOOST goes on until the volume key is up. */
  @Test fun aKeyComesUpWithTheLastWhoHoldsIt() {
    val holds = Holds(); val boost = SurfaceTarget.Big(0); val volume = -1024; val reader = -2000
    assertTrue(holds.down(volume, boost)); assertFalse("It was down already", holds.down(reader, SurfaceTarget.Big(0)))
    assertNull(holds.up(reader)); assertTrue(boost in holds)
    assertEquals(boost, holds.up(volume)); assertFalse(boost in holds); assertNull(holds.up(volume))
    // A pedal follows the finger that has it, so a second one on it moves nothing and lets go of nothing.
    assertTrue(holds.down(1, SurfaceTarget.Gas)); assertFalse(holds.down(2, SurfaceTarget.Gas)); assertNull(holds[2])
    assertNull(holds.up(2)); assertEquals(SurfaceTarget.Gas, holds[1]); assertEquals(SurfaceTarget.Gas, holds.up(1))
    holds.down(3, SurfaceTarget.Start); holds.clear(); assertNull("Everything was let go", holds.up(3)); assertTrue(holds.ids.isEmpty())
  }

  /** Beside FIRE stands the smaller STEADY. A thumb on FIRE's rim is nearer to STEADY's middle, and means FIRE. */
  @Test fun aTouchBelongsToTheKeyWhoseEdgeIsNearest() {
    val l = stick(852f, 393f); val large = l.big.indexOfFirst { it.button == fire }; val small = l.big.indexOfFirst { it.button == steady }
    val a = l.big[large]; val b = l.big[small]; val apart = hypot(b.x - a.x, b.y - a.y); val toward = P((b.x - a.x) / apart, (b.y - a.y) / apart)
    fun along(r: Float) = P(a.x + toward.x * r, a.y + toward.y * r)
    assertTrue("The rim of FIRE is nearer to the middle of STEADY", apart - (a.r - 1) < a.r - 1)
    assertEquals(SurfaceTarget.Big(large), l.target(along(a.r - 1), l.hits())); assertEquals(SurfaceTarget.Big(small), l.target(along(apart - b.r + 1), l.hits()))
    val gap = apart - a.r - b.r
    assertEquals(SurfaceTarget.Big(large), l.target(along(a.r + gap * .4f), l.hits())); assertEquals(SurfaceTarget.Big(small), l.target(along(a.r + gap * .6f), l.hits()))
  }

  /** The numbers of the browser's surface-layout.mjs for the same screens. */
  @Test fun theKeysStandWhereTheBrowserPutsThem() {
    fun check(l: SurfaceLayout, start: Float, vararg keys: Triple<Float, Float, Float>) {
      assertEquals(keys.size, l.big.size)
      for ((key, want) in l.big.zip(keys)) {
        assertEquals("${l.fit} ${key.button.label} x", want.first, key.x, .06f)
        assertEquals("${l.fit} ${key.button.label} y", want.second, key.y, .06f)
        assertEquals("${l.fit} ${key.button.label} r", want.third, key.r, .06f)
      }
      assertEquals(start, l.start.x, .06f); assertEquals(80f, l.start.y, 0f)
    }
    val pairs = Cockpit(listOf(drift, afterburner), listOf(fire, CockpitButton(1, "HORN")))
    check(wheel(667f, 375f), 806.5f, Triple(216f, 328.2f, 98f), Triple(724f, 328.2f, 98f))
    check(wheel(852f, 393f, side = 59f, bottom = 21f), 820.9f, Triple(267.8f, 285.7f, 92.8f), Triple(729.4f, 285.7f, 92.8f))
    check(wheel(667f, 375f, pairs), 806.5f, Triple(245.4f, 410.8f, 68.6f), Triple(186.6f, 245.6f, 68.6f), Triple(694.6f, 410.8f, 68.6f), Triple(753.4f, 245.6f, 68.6f))
    check(stick(667f, 375f), 806.5f, Triple(216f, 328.2f, 98f), Triple(823.5f, 400f, 94.5f), Triple(702f, 205.8f, 54f))
    check(stick(852f, 393f, side = 59f, bottom = 21f), 820.9f, Triple(267.8f, 285.7f, 92.8f), Triple(827.3f, 326.4f, 90.8f), Triple(710.5f, 201.3f, 51.9f))
    check(stick(1180f, 820f, bottom = 20f), 806.5f, Triple(216f, 386.6f, 98f), Triple(823.5f, 505.2f, 94.5f), Triple(702f, 209.3f, 54f))
  }

  /** Android takes a swipe from the side for "back": no key lies in that room, also under the thumb that
   *  has a console to itself, and the keys get hardly smaller for it. */
  @Test fun theKeysKeepClearOfTheGestureRoom() {
    for (screen in GeometryChecks.gestureScreens + GeometryChecks.emulatorScreen) for (l in listOf(SurfaceLayout(screen.fit(460f), ControllerMode.WHEEL, cockpit = race), SurfaceLayout(screen.fit(460f), ControllerMode.FLIGHT, cockpit = flight))) {
      for (key in l.big) {
        assertTrue("$screen ${key.button.label}", key.rect.right <= l.controls.right + .001f && key.rect.left >= l.controls.left - .001f && key.rect.bottom <= l.controls.bottom + .001f)
        assertTrue("$screen ${key.button.label}: ${l.dp(key)} dp", l.dp(key) >= if (key.button == steady) 90 else 165)
      }
      assertTrue("$screen MENU", l.menu.x - 23 >= l.controls.left - .001f); assertTrue("$screen START", l.start.x + SurfaceLayout.ENGINE_RADIUS + 4 <= l.controls.right + .001f)
    }
  }

  @Test fun aGamesOwnDashHasThreeKeysAndAWiderDisplay() {
    for ((w, h, side) in listOf(Triple(568f, 320f, 0f), Triple(667f, 375f, 0f), Triple(852f, 393f, 59f), Triple(915f, 412f, 24f), Triple(1180f, 820f, 0f))) for ((own, regular) in listOf(wheel(w, h, side = side) to wheel(w, h, null, side), stick(w, h, side = side) to stick(w, h, null, side))) {
      val name = "$w x $h ${own.mode}"
      assertTrue(name, own.keys.isEmpty() && own.ends.isEmpty()); assertTrue(name, regular.big.isEmpty())
      assertTrue("$name display ${own.bezel.width()} and ${regular.bezel.width()}", own.bezel.width() > regular.bezel.width() * 1.2f)
      val dash = contourPoints(own::traceDash)
      GeometryChecks.onBody("$name display", dash, GeometryChecks.rect(own.bezel, 16f))
      GeometryChecks.onBody("$name START", dash, GeometryChecks.circle(own.start, SurfaceLayout.ENGINE_RADIUS + 4), 0f)
      for (at in listOf(own.menu, own.center)) {
        GeometryChecks.onBody("$name round key", dash, GeometryChecks.circle(at, 23f), 0f)
        GeometryChecks.onBody("$name round key's name", dash, GeometryChecks.rect(DesignRect(at.x - 26, at.y + 24, at.x + 26, at.y + 38)), 0f)
      }
      assertTrue("$name MENU and CENTER are apart", own.center.x - own.menu.x >= 2 * 23 + 8)
      // Each of the three has the whole of its wing, up to the corner of the screen.
      val hits = own.hits()
      assertEquals(name, SurfaceTarget.Menu, own.target(P(1f, 1f), hits)); assertEquals(name, SurfaceTarget.Start, own.target(P(own.width - 1, 1f), hits))
      for (i in listOf(0, 2, 3)) assertTrue("$name dash key $i", hits[i].width() * own.fit.scale >= 44 && hits[i].height() * own.fit.scale >= 44)
      assertTrue(name, hits[0].right <= hits[3].left && hits[3].right <= hits[2].left)
    }
  }

  /** A thumb never has to aim: all of a console beside the pedal is the big key's. */
  @Test fun aConsoleBelongsToItsBigKey() {
    val sets = listOf(race, flight, Cockpit(listOf(drift, steady.copy(index = 1)), listOf(boost)), Cockpit(emptyList(), listOf(boost)), Cockpit(listOf(drift), emptyList()))
    for (screen in listOf(GeometryChecks.Screen(568f, 320f), GeometryChecks.Screen(852f, 393f, 59f, 21f), GeometryChecks.Screen(1180f, 820f), GeometryChecks.emulatorScreen)) for (cockpit in sets) for (mode in listOf(ControllerMode.WHEEL, ControllerMode.FLIGHT)) {
      val l = SurfaceLayout(screen.fit(460f), mode, cockpit = cockpit); val hits = l.hits()
      for (y in 1 until l.height.toInt() step 9) for (x in 1 until l.width.toInt() step 9) {
        val p = P(x.toFloat(), y.toFloat()); val reached = l.target(p, hits); val name = "$screen $mode ${cockpit.left.size}/${cockpit.right.size} at $p: $reached"
        when (reached) {
          is SurfaceTarget.Key, is SurfaceTarget.End, SurfaceTarget.Cross, SurfaceTarget.Select, SurfaceTarget.Fire -> fail("$name is not on this controller")
          is SurfaceTarget.Big -> assertEquals("$name lies on the other side", p.x > l.width / 2, l.big[reached.i].x > l.width / 2)
          else -> {}
        }
        if (y < 136) continue
        val side = l.pods.indexOfFirst { it.contains(p) }; if (side < 0) continue
        val pedal = if (side == 0) l.brake else if (mode == ControllerMode.WHEEL) l.gas else null
        // How far beside the pedal; a finger on its edge still means the pedal.
        val beside = if (pedal == null) 99f else if (side == 0) p.x - pedal.right else pedal.left - p.x
        val hasKey = l.big.any { (it.x > l.width / 2) == (side == 1) }
        if (beside > 26) assertEquals(name, hasKey, reached is SurfaceTarget.Big)
        else if (pedal != null && pedal.contains(p)) assertTrue(name, reached == SurfaceTarget.Brake || reached == SurfaceTarget.Gas || reached == SurfaceTarget.Throttle)
        else if (pedal != null && beside < 24 && p.y > pedal.bottom + 40) assertNull("$name lies in the hand that holds a tablet", reached)
      }
    }
  }

  @Test fun aConsoleWithoutAKeyIsAsWideAsItsPedalNeeds() {
    val left = wheel(852f, 393f, Cockpit(listOf(drift), emptyList())); val right = wheel(852f, 393f, Cockpit(emptyList(), listOf(boost)))
    assertEquals(104f, left.pods[1].width(), .01f); assertEquals(104f, right.pods[0].width(), .01f)
    assertEquals(310f, left.pods[0].width(), .01f); assertEquals(310f, right.pods[1].width(), .01f)
    // Flight has no pedal on the right: without a key there is no console there either.
    val throttle = stick(852f, 393f, Cockpit(listOf(afterburner), emptyList()))
    assertEquals(1, throttle.pods.size); assertEquals(listOf(afterburner), throttle.big.map { it.button })
    val trigger = stick(852f, 393f, Cockpit(emptyList(), listOf(fire)))
    assertEquals(104f, trigger.pods[0].width(), .01f); assertEquals(290f, trigger.pods[1].width(), .01f)
    // The instrument stands in the middle of the room that is left.
    for (l in listOf(throttle, trigger)) {
      val end = if (l.pods.size > 1) l.pods[1].left else l.bounds.right
      assertTrue(abs((l.instrument.x - l.pods[0].right) - (end - l.instrument.x)) < .01f)
      assertTrue(l.plateSize >= 290)
    }
  }
}
