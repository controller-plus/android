package controller.plus

import android.view.Surface
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

/** Shiny looks follow the phone's tilt (LookTilt.kt, the SDK's look-tilt.mjs, iOS LookTilt.swift). */
class LookTiltTest {
  /** Gravity in the screen's axes for a phone leaned [lean] degrees back from upright and rolled [roll] degrees. */
  private fun pose(lean: Double, roll: Double = 0.0): DeviceGravity {
    val l = lean * PI / 180; val r = roll * PI / 180
    return DeviceGravity(sin(r), -cos(r) * cos(l), -cos(r) * sin(l))
  }

  @Test fun tiltMapsToTheLightAndRestsAtTheUsualHold() {
    val rest = LookTilt.target(pose(40.0))
    assertEquals(0f, rest.first, 1e-6f); assertEquals(0f, rest.second, 1e-6f)
    assertEquals(1f, LookTilt.target(pose(40.0, 25.0)).first, 1e-6f)
    assertEquals(-.5f, LookTilt.target(pose(40.0, -12.5)).first, .02f)
    assertEquals(1f, LookTilt.target(pose(65.0)).second, 1e-6f)
    assertEquals(-1f, LookTilt.target(pose(15.0)).second, 1e-6f)
    // Never past a full move, however far the phone turns.
    for ((lean, roll) in listOf(90.0 to 80.0, -30.0 to -90.0, 170.0 to 45.0, 0.0 to 0.0)) {
      val t = LookTilt.target(pose(lean, roll)); assertTrue(abs(t.first) <= 1f && abs(t.second) <= 1f)
    }
    assertEquals(0f to 0f, LookTilt.target(DeviceGravity(0.0, 0.0, 0.0)))
  }

  @Test fun screenAxesFollowTheDisplay() {
    // The usual landscape (the phone's top to the left): upright, gravity runs along -x and points down the picture.
    val usual = LookTilt.screenGravity(DeviceGravity(-1.0, 0.0, 0.0), Surface.ROTATION_90)
    val other = LookTilt.screenGravity(DeviceGravity(1.0, 0.0, 0.0), Surface.ROTATION_270)
    for (g in listOf(usual, other)) { assertEquals(0.0, g.x, 1e-9); assertEquals(-1.0, g.y, 1e-9) }
    // The same pose held in either landscape gives the same light; the same reading as iOS gives.
    val a = LookTilt.screenGravity(DeviceGravity(-.9, -.3, -.3), Surface.ROTATION_90)
    val b = LookTilt.screenGravity(DeviceGravity(.9, .3, -.3), Surface.ROTATION_270)
    assertEquals(a, b)
    // TYPE_GRAVITY reads the reaction to gravity: lying face up is z = +9.81, Core Motion's z = -1.
    assertEquals(-1.0, DeviceGravity.fromAndroid(floatArrayOf(0f, 0f, 9.81f)).z, 1e-6)
  }

  @Test fun lightGlidesThenSettles() {
    val filter = LightFilter()
    val target = 1f to -.5f
    var light = filter.step(0f to 0f, 0.0)
    assertEquals("starts on the still look", LookLight.REST, light)
    repeat(7) { light = filter.step(target, 1.0 / 60) }
    // About one lag (0.12 s) in: most of the way, never a jump.
    assertEquals((1 - exp(-7.0 / 60 / LookTilt.SETTLE)).toFloat(), light.x, 1e-5f)
    assertTrue("the sheen follows the move", light.mx > .3f)
    repeat(60 * 12) { light = filter.step(target, 1.0 / 60) }
    assertEquals(1f, light.x, .005f); assertEquals(-.5f, light.y, .005f)
    assertTrue("the sheen drifts on once the phone is still", filter.settled(target))
    filter.reset(); assertEquals(LookLight.REST, filter.last)
  }

  @Test fun redrawStepAndWhichLooksReact() {
    assertFalse(LookTilt.moved(LookLight.REST, LookLight(x = .009f)))
    assertTrue(LookTilt.moved(LookLight.REST, LookLight(my = .01f)))
    assertEquals(.6f, LookTilt.sheenShift(LookLight(mx = 1f, my = 1f)), 1e-6f)
    assertEquals(-.45f, LookTilt.sheenShift(LookLight(mx = -1f, my = .5f)), 1e-6f)
    for (id in listOf("gold", "chrome", "solid-gold", "rose-gold", "black-gold", "gunmetal", "royal", "gold-camo", "crystal", "cherry"))
      assertTrue(id, LookTilt.reacts(PadTheme.named(id)))
    for (id in listOf("classic", "graphite", "neon", "galaxy")) assertFalse(id, LookTilt.reacts(PadTheme.named(id)))
  }

  @Test fun theV2LooksAndTheSDKGenerator() {
    assertEquals(listOf("Free", "Camo", "Metal", "Mixes", "Throwback", "Pop", "Pastel", "Materials", "See-through", "Alive"), FinishCatalog.shelves.map { it.name })
    assertEquals("camo blue-camo desert-camo snow-camo urban-camo pixel-camo pixel-blue night-camo pink-camo".split(" "), FinishCatalog.shelves[1].finishes.map { it.id })
    assertEquals("gold chrome solid-gold rose-gold black-gold gunmetal".split(" "), PadTheme.all.filter { it.texture == PadTheme.Texture.METAL }.map { it.id })
    assertEquals("solid-gold black-gold gold-camo royal".split(" "), PadTheme.all.filter { it.keyMetal != null }.map { it.id })
    assertEquals(PadTheme.Texture.DIGITAL, PadTheme.named("pixel-blue").texture)
    assertEquals(4, PadTheme.named("blue-camo").pattern?.size)
    assertEquals("Black & Gold", PadTheme.named("black-gold").name); assertEquals("Plum", PadTheme.named("plum-mustard").name)
    assertTrue(PadTheme.all.filter { it.id in FinishCatalog.shelves.drop(1).flatMap { s -> s.finishes.map { f -> f.id } } }.all { it.pro })
    // web/gamepad-paint.mjs: seed 19 for camo, 23 for pixel camo, so every platform draws the same patches.
    val camo = LookPattern.Random(19); val pixels = LookPattern.Random(23)
    assertEquals(listOf(1045530198L, 8325565L, 3560488952L), List(3) { (camo.next() * 4294967296.0).roundToLong() })
    assertEquals(listOf(1052188298L, 1566604385L), List(2) { (pixels.next() * 4294967296.0).roundToLong() })
    // A mix keeps its buttons' gold glint, and only theirs.
    assertNotNull(ControllerLook("classic", "royal", "paper", "none").theme.keyMetal)
    assertNull(ControllerLook("royal", "classic", "paper", "none").theme.keyMetal)
  }
}
