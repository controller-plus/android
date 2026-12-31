package controller.plus

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.round
import org.junit.Assert.*
import org.junit.Test

class PocketTest {
  private fun glass(r: DesignRect, scale: Float, w: Int = 192, h: Int = 128) {
    val z = round(r.width() * scale / w)
    assertTrue(z >= 1)
    assertEquals(w * z, r.width() * scale, .001f)
    assertEquals(h * z, r.height() * scale, .001f)
    assertEquals(round(r.left * scale), r.left * scale, .001f)
  }

  @Test fun theGamesUseTheCapsUnderThePrintedLettersAndShapes() {
    for (labels in FaceLabelSet.entries) {
      val positions = (0..3).map { practiceCapPosition(ControllerMode.GAMEPAD, labels, it) }
      val expected = if (labels == FaceLabelSet.CLASSIC) listOf(1, 2, 0, 3) else listOf(2, 1, 3, 0)
      assertEquals(labels.name, expected, positions)
      assertEquals(listOf(1, 2), (0..1).map { practiceCapPosition(ControllerMode.REMOTE, labels, it) })
      for (mode in listOf(ControllerMode.WHEEL, ControllerMode.FLIGHT))
        assertEquals(listOf(2, 1, 3, 0), (0..3).map { practiceCapPosition(mode, labels, it) })
    }
  }

  @Test fun thePracticeDisplayClearsBothSetsOfControls() {
    for ((w, h) in listOf(1280f to 720f, 2400f to 1080f, 1920f to 1440f)) {
      val fit = ScreenFit.fitting(w, h, left = 58f, bottom = 40f, minAspect = ScreenFit.PAD_MIN_ASPECT)
      for (full in listOf(false, true)) {
        val pad = practicePad(fit, sticks = full, acceptEast = true)
        glass(pad.practiceGlass!!, fit.scale)
        assertFalse(pad.hasShoulders)
        assertTrue(pad.captionBoxes().isEmpty())
        assertTrue(pad.lcd.left >= pad.dpad.x + pad.dpadRecess)
        assertTrue(pad.lcd.right <= pad.face.x - pad.faceDish)
        assertTrue(pad.menu.y >= pad.lcd.bottom + 33 && pad.brand.y + 10 < pad.bounds.bottom)
        // Kaan, 31 December 2026: not crammed at 45 degrees. Room for a thumb between any two keys,
        // and touch areas far larger than the keys that never meet.
        val keys = pad.facePositions.filterNotNull()
        assertTrue(pad.faceReach >= 1.3f)
        for ((i, a) in keys.withIndex()) for (b in keys.drop(i + 1)) {
          assertTrue(hypot(a.x - b.x, a.y - b.y) >= 2 * pad.faceButtonRadius + 24)
          assertTrue(hypot(a.x - b.x, a.y - b.y) > 2 * pad.faceButtonRadius * pad.faceReach)
        }
        if (full) {
          assertEquals(2, keys.size)
          assertTrue(keys.all { it.y - pad.faceButtonRadius > pad.bounds.top && it.y + pad.faceButtonRadius < pad.face.y - pad.stickWell })
        } else {
          // A tall diamond, 60 to 70 degrees. Its oval dish holds both grooves, leaves plastic beside the
          // picture's frame and inside the outline, and mirrors the D-pad's well.
          for ((a, b) in keys zip keys.drop(1) + keys.first()) assertTrue(Math.toDegrees(atan2(abs(a.y - b.y), abs(a.x - b.x)).toDouble()) in 60.0..70.0)
          val dish = pad.faceDishBox; val groove = pad.faceButtonRadius * 1.25f
          assertTrue(keys.all { it.x - groove >= dish.left && it.x + groove <= dish.right && it.y - groove >= dish.top && it.y + groove <= dish.bottom })
          assertTrue(dish.left >= pad.lcd.right + 1.5f && dish.top > pad.bounds.top + 40 && dish.bottom < pad.bounds.bottom - 24)
          assertEquals(pad.dpadRecess, pad.faceDish, .001f)
          assertEquals(pad.dpad.x - pad.bounds.left, pad.bounds.right - pad.face.x, .001f)
        }
      }
    }
  }

  @Test fun bothConsolesClearTheGlassAndEveryKeyAnswersAtItsCenter() {
    for (mode in listOf(ControllerMode.WHEEL, ControllerMode.FLIGHT)) for (width in listOf(1920f, 2400f)) {
      val fit = ScreenFit.fitting(width, 1080f, 460f, left = 70f, bottom = 48f)
      val right = listOf(CockpitButton(0,"A"), CockpitButton(1,"B")).take(if (mode == ControllerMode.WHEEL) 1 else 2)
      val l = SurfaceLayout(fit, mode, cockpit = Cockpit(listOf(CockpitButton(2,"X")), right), practice = true)
      val dash = l.dashHits(44f)
      glass(l.handheld!!.display.glass, fit.scale)
      assertTrue(l.pods[0].right + 7.5f <= l.bezel.left && l.bezel.right + 7.5f <= l.pods[1].left)
      assertEquals(SurfaceTarget.Start, l.target(l.start, dash))
      assertEquals(SurfaceTarget.Select, l.target(l.select, dash))
      for ((i, key) in l.big.withIndex()) {
        val pod = l.pods[if (i == 0) 0 else 1]
        assertTrue(key.rect.left > pod.left && key.rect.right < pod.right && key.rect.top > l.select.y + 44 && key.rect.bottom < pod.bottom)
        assertEquals(SurfaceTarget.Big(i), l.target(key.center, dash))
      }
      if (mode == ControllerMode.FLIGHT) assertTrue(l.plate.top > l.bezel.bottom && l.plate.bottom < l.bounds.bottom)
      else assertEquals(14f, l.hub.y - l.outer - l.bezel.bottom, .01f)
    }
  }

  @Test fun remoteDeckClearsTheThreeKeysForEitherHand() {
    for (hand in listOf("left", "right")) for ((w,h) in listOf(360f to 640f, 412f to 915f, 844f to 390f, 500f to 320f)) {
      val r = RemoteLayout(w, h, config = RemoteConfig(hand), practiceScale = 2.625f)
      glass(r.lcd, 2.625f, 160, 144)
      assertTrue(r.pageKey.top > r.lcd.bottom && r.centerKey.centerX() != r.menuKey.centerX())
      assertTrue("$w x $h trigger ${r.aRadius}", r.aRadius >= 49.999f)
      assertTrue(if (r.wide) r.deck.left > r.lcd.right || r.deck.right < r.lcd.left else r.deck.top > r.pageKey.bottom)
      assertTrue(r.deck.left >= r.left && r.deck.right <= r.right + .01f && r.deck.bottom <= r.bottom)
      assertTrue(hypot(r.a.x - r.b.x, r.a.y - r.b.y) > r.aRadius + r.bRadius)
    }
  }

  @Test fun theCoreGetsEvenShortPressAndTapEdgesOnceAndTheActualPedalsAndPitch() {
    val bytes = ByteBuffer.allocateDirect(76)
    val wheel = PocketControls(ControllerMode.WHEEL, bytes)
    val input = Controls().apply { axes[0] = -.2; buttons[7] = .9; buttons[6] = .1; buttons[9] = 1.0; buttons[4] = 1.0 }
    wheel.buttons(input, FaceLabelSet.CLASSIC)
    wheel.buttons(Controls(), FaceLabelSet.CLASSIC)
    wheel.tap(959f, 322f, 5, 192, 128)
    wheel.write(Controls())
    assertEquals(1024 or 256, bytes.getInt(52))
    assertEquals(1, bytes.getInt(64))
    assertEquals(191, bytes.getInt(68))
    assertEquals(64, bytes.getInt(72))
    assertEquals(.9f, bytes.getFloat(4), 0f)
    input.buttons[7] = .3
    wheel.write(input)
    assertEquals(-.2f, bytes.getFloat(0), 0f)
    assertEquals(.3f, bytes.getFloat(4), 0f)
    assertEquals(.1f, bytes.getFloat(8), 0f)
    assertEquals(0, bytes.getInt(52))
    assertEquals(0, bytes.getInt(64))
    input.axes[1] = -.45
    input.axes[3] = -.9
    PocketControls(ControllerMode.FLIGHT, bytes).write(input)
    assertEquals(.45f, bytes.getFloat(16), 0f)
    assertEquals(.9f, bytes.getFloat(20), 0f)
    val remote = PocketControls(ControllerMode.REMOTE, bytes)
    fun lean(degrees: Double) {
      val half = Math.toRadians(degrees / 2)
      remote.gravity(doubleArrayOf(0.0, kotlin.math.sin(half), 0.0, kotlin.math.cos(half)), 0)
      remote.write(Controls())
    }
    lean(10.0)
    lean(35.0)
    assertEquals(1f, bytes.getFloat(40), .001f)
    remote.center()
    lean(35.0)
    assertEquals(0f, bytes.getFloat(40), .001f)
    remote.swing(.5)
    remote.write(Controls())
    assertEquals(1.2f, bytes.getFloat(48), .001f)
    remote.write(Controls())
    assertEquals(0f, bytes.getFloat(48), 0f)
  }

  @Test fun stepsStayAtSixtyAndDoNotCatchUpAfterBackgrounding() {
    val clock = PocketClock()
    assertEquals(60, (0..90).sumOf { clock.steps(it * 1_000_000_000L / 90) })
    assertEquals(6, clock.steps(1_200_000_000L))
    assertEquals(0, clock.steps(5_000_000_000L))
    clock.reset()
    assertEquals(0, clock.steps(5_030_000_000L))
  }
}
