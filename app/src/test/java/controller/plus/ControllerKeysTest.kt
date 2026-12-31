package controller.plus

import java.io.File
import java.nio.ByteBuffer
import android.graphics.Color
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import org.junit.Assert.*
import org.junit.Test

/**
 * The controller's keys as Kaan asked for them on 18 Dec 2026: SELECT, MENU and START in wells
 * with their names printed flat below them, SCAN QR's light round its well, the LCD drawing the
 * keys it names, and the menu's green check key and red back key.
 */
class ControllerKeysTest {
  private fun layouts(check: (String, PadLayout) -> Unit) {
    for (screen in GeometryChecks.screens + GeometryChecks.gestureScreens + GeometryChecks.emulatorScreen) {
      val fit = screen.fit()
      for ((name, l) in listOf(
        "classic" to PadLayout.make(false, false, false, screen = fit),
        "two" to PadLayout.make(false, true, false, screen = fit),
        "stick" to PadLayout.make(false, false, true, screen = fit),
        "full inner" to PadLayout.make(true, false, false, PadLayout.Triggers.INNER, fit),
        "full top" to PadLayout.make(true, false, false, PadLayout.Triggers.STACKED, fit),
        "console" to PadLayout.console(fit),
      )) check("$screen $name", l)
    }
  }

  /** WCAG contrast of white on a colour, from its sRGB channels (the app's own helpers need a device). */
  private fun whiteOn(argb: Int): Double {
    fun lin(c: Int) = (c / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    val l = 0.2126 * lin(argb shr 16 and 255) + 0.7152 * lin(argb shr 8 and 255) + 0.0722 * lin(argb and 255)
    return 1.05 / (l + 0.05)
  }

  @Test fun theMenuKeysAreAGreenCheckKeyAndARedBackKey() {
    assertEquals(0xFF24884A.toInt(), MenuKeyIcon.CONFIRM.cap)
    assertEquals(0xFFD93A3F.toInt(), MenuKeyIcon.BACK.cap)
    for (icon in MenuKeyIcon.entries) assertTrue("white on ${icon.title}: ${whiteOn(icon.cap)}", whiteOn(icon.cap) >= 4.4)
    assertEquals("Screen readers hear OK and Back", listOf("OK", "Back"), MenuKeyIcon.entries.map { it.title })
    assertEquals(listOf("✓", "↩"), MenuKeyIcon.entries.map { it.token })
    // The geometry shared with the iPhone app, in cap radii.
    assertEquals(listOf(-0.36f to 0.02f, -0.10f to 0.28f, 0.38f to -0.26f), MenuKeyIcon.CHECK)
    assertEquals(0.44f, MenuKeyIcon.BACK_SCALE, 0f)
    // The key that accepts is the bottom one unless B is printed there; the other one goes back.
    for (set in FaceLabelSet.entries) {
      val accept = if (set == FaceLabelSet.CLASSIC) 1 else 0
      assertEquals(set.id, accept, FaceButtonLabels.acceptIndex(set))
      assertEquals(set.id, MenuKeyIcon.CONFIRM, FaceButtonLabels.menuIcon(accept, set))
      assertEquals(set.id, MenuKeyIcon.BACK, FaceButtonLabels.menuIcon(1 - accept, set))
      assertNull(FaceButtonLabels.menuIcon(2, set)); assertNull(FaceButtonLabels.menuIcon(3, set))
    }
    // The help line names the key the way the foot does, never a letter.
    assertEquals("Choose a row, then press OK.", LCDMenu("My computers", listOf(LCDMenu.Row("Scan a new one") {})).help)
  }

  @Test fun theLcdDrawsTheKeysItNames() {
    val cross = LCDKey(0xFFF2B51D.toInt(), 0xFF4A3605.toInt(), FaceLegend.shape(FaceShape.CROSS))
    val a = LCDKey(0xFFD93A3F.toInt(), Color.WHITE, FaceLegend.text("A"))
    val fire = LCDKey(0xFFD93A3F.toInt(), Color.WHITE, FaceLegend.text("FIRE"))
    assertEquals(listOf("Cross", "A", "FIRE", "OK", "Back"), listOf(cross, a, fire, LCDKey.menu(MenuKeyIcon.CONFIRM), LCDKey.menu(MenuKeyIcon.BACK)).map { it.name })
    assertEquals("Shapes are tokens in text, never in names", listOf("✕", "○", "□", "△"),
      FaceShape.entries.map { LCDKey(0, 0, FaceLegend.shape(it)).token })
    assertEquals(Color.WHITE, LCDKey.menu(MenuKeyIcon.BACK).ink)
    assertEquals(MenuKeyIcon.CONFIRM.cap, LCDKey.menu(MenuKeyIcon.CONFIRM).cap)
    assertEquals("✕ PLAY ON STUDIO MAC", LCDPiece.text(listOf(LCDPiece.Key(cross), LCDPiece.Words("PLAY ON STUDIO MAC"))))
    // The home's footer: the key's picture, then the words; screen readers hear the key's name.
    val home = LCDPrompt("Scan QR code", "on your game or computer", "play on Studio Mac", footerKey = true, pointsAtScanKey = true)
    assertEquals("Scan QR code, on your game or computer, Cross: play on Studio Mac", home.spoken(cross))
    assertEquals("Scan QR code, on your game or computer, A: play on Studio Mac", home.spoken(a))
    assertEquals("Scan QR code, on your game or computer, play on Studio Mac", home.spoken())
    val plain = LCDPrompt("Scan QR code", "on your game or computer", "play on Studio Mac", pointsAtScanKey = true)
    assertEquals("Scan QR code, on your game or computer, play on Studio Mac", plain.spoken(cross))
    assertNotEquals("Drawing the key is part of what the glass shows", home, plain)
    assertEquals(home, LCDPrompt("Scan QR code", "on your game or computer", "play on Studio Mac", footerKey = true, pointsAtScanKey = true))
  }

  /** One size and the design's gap (12 on the two-sticks pad, 14 elsewhere). Where the keys took
   *  their closest spot and a name would come within 4 of the D-pad's recess or the right stick's
   *  well, the gap closes in half steps only as far as keeps both clear, never under 9 (the SDK's
   *  and iPhone's rule). */
  @Test fun keyNamesArePrintedBelowTheirWellsAtOneSize() {
    val closed = mutableListOf<String>()
    layouts { name, l ->
      val design = if (l.complete) 12f else 14f
      assertEquals(name, if (l.complete) 10f else 11f, l.keyNameSize, 0f)
      val gap = l.closedNameGap ?: return@layouts assertEquals(name, design, l.nameGap, 0f)
      assertTrue("$name: $gap", l.complete && gap < design && gap >= PadLayout.MIN_NAME_GAP && (design - gap) % .5f == 0f)
      fun crowded(at: Float) = l.copy(closedNameGap = at).let { it.nameClearance(it.select, it.dpad, it.dpadRecess) < 4f || it.nameClearance(it.start, it.rightStick!!, it.stickWell) < 4f }
      assertTrue("$name: half a step wider than $gap keeps both names clear", crowded(gap + .5f))
      assertTrue("$name: a name is still crowded at $gap", gap == PadLayout.MIN_NAME_GAP || !crowded(gap))
      closed += "$name: $gap"
    }
    println("CLOSED_NAME_GAPS ${closed.size}: $closed")
    // The wide-inset screens in the set (874 x 402 with 58 at the sides, 915 x 412 with 45) need it.
    assertTrue("no screen closes the gap", closed.isNotEmpty())
  }

  /** The wells, 3 units larger than their keys, never run into each other or into the screen's bezel. */
  @Test fun theKeyWellsStandApart() = layouts { name, l ->
    val menu = l.menuRadius + 3
    val lcd = l.lcd
    fun outside(p: P) = hypot(max(max(lcd.left - p.x, p.x - lcd.right), 0f), max(max(lcd.top - p.y, p.y - lcd.bottom), 0f))
    for (key in listOf(l.select, l.start)) {
      val well = GeometryChecks.pill(key, l.pillLength + 6, l.pillThickness + 6, l.pillAngle)
      val apart = well.minOf { hypot(it.x - l.menu.x, it.y - l.menu.y) } - menu
      assertTrue("$name: a well is $apart from MENU's", apart >= 4f)
      assertTrue("$name: a well is ${well.minOf(::outside)} from the bezel", well.minOf(::outside) >= 4f)
    }
    if (l.kind != PadLayout.Kind.CONSOLE) assertTrue("$name: MENU's well touches the bezel", l.menu.y - menu - lcd.bottom >= 4f)
  }

  @Test fun scansLightBreathesBetweenAThirdAndFull() {
    assertEquals(0.85f, Kit.scanRingAlpha(0, animated = false), 0f)
    assertEquals(0.3f, Kit.scanRingAlpha(0, animated = true), 1e-4f)
    assertEquals(1f, Kit.scanRingAlpha(1100, animated = true), 1e-4f)
    assertEquals(0.3f, Kit.scanRingAlpha(2200, animated = true), 1e-4f)
    val alphas = (0L..2200L step 10).map { Kit.scanRingAlpha(it, animated = true) }
    assertTrue(alphas.all { it in 0.3f..1f })
    // Easing in and out: slow at either end, fastest halfway.
    fun step(t: Long) = Kit.scanRingAlpha(t + 10, animated = true) - Kit.scanRingAlpha(t, animated = true)
    assertTrue(step(0) < step(545) / 4); assertTrue(step(1080) < step(545) / 4)
    // A thin light pipe on the well's edge with a short glow (design units).
    assertEquals(3f, Kit.SCAN_RING_OUT, 0f); assertEquals(2f, Kit.SCAN_RING_WIDTH, 0f); assertEquals(3.5f, Kit.SCAN_RING_GLOW, 0f)
  }

  /** The names' font's cap height as a share of its size: Nunito's OS/2 sCapHeight over its em,
   *  read from the app's own font file (measuring text needs a device). */
  private val capShare: Float by lazy {
    val file = listOf("src/main/assets/fonts/Nunito.ttf", "app/src/main/assets/fonts/Nunito.ttf").map(::File).first { it.exists() }
    val b = ByteBuffer.wrap(file.readBytes())
    fun table(tag: String): Int {
      for (i in 0 until b.getShort(4).toInt()) { val at = 12 + 16 * i; if (String(ByteArray(4) { b.get(at + it) }) == tag) return b.getInt(at + 8) }
      error("Nunito.ttf has no $tag table")
    }
    b.getShort(table("OS/2") + 88) / b.getShort(table("head") + 18).toFloat()
  }

  /** The gamepads with SCAN QR that the light's checks cover: the built-in pads on the shell
   *  test's screens, and every built controller of the first nine parts with L and R with triggers
   *  on a notched phone, where some names' gaps close. */
  private fun scanPads(check: (String, PadLayout) -> Unit) {
    layouts { name, l -> if (l.kind != PadLayout.Kind.CONSOLE) check(name, l) }
    val fit = ScreenFit.fitting(874f, 402f, left = 62f, right = 62f, bottom = 21f)
    val first = GamepadParts.PART_IDS.take(9)
    for (left in first) for (right in first) {
      if (left == "none" && right == "none") continue
      val parts = GamepadParts.layout(GamepadParts.Parts(left, right, "lr-triggers"), fit.partsScreen(false), PadLayout.Triggers.INNER.id, "grip", false)
      val l = PadLayout.parts(parts, fit)
      if (l.hasSelect) check("874x402 $left+$right+lr-triggers", l)
    }
  }

  @Test fun theCartridgeLeavesBothShoulderTouchStripsFree() = scanPads { name, pad ->
    val hit = pad.cartridgeHit
    assertTrue(name, pad.shoulderHit(true, false).right < hit.left)
    assertTrue(name, pad.shoulderHit(false, false).left > hit.right)
    assertTrue(name, hit.bottom < pad.lcd.top)
  }

  /** SCAN QR's glow shortens with the names' gap (3.5 at the design's gap, never under 1), so its
   *  name's capitals keep 0.4 units clear of the light pipe and its glow on every gamepad, some
   *  with a closed gap (18 Dec 2026). */
  @Test fun scanQrsNameStaysClearOfItsLight() {
    var checked = 0; var closed = 0
    scanPads { name, l ->
      val clear = l.nameGap - capShare * l.keyNameSize / 2 - (Kit.SCAN_RING_OUT + Kit.SCAN_RING_WIDTH / 2 + l.scanGlow)
      assertTrue("$name: gap ${l.nameGap}, glow ${l.scanGlow}, $clear clear", clear >= 0.4f)
      checked++; if (l.closedNameGap != null) closed++
    }
    println("SCAN_GLOW cap share $capShare; $checked pads, $closed with a closed gap")
    assertTrue("no checked pad has a closed gap", closed > 0)
  }

  /** SCAN QR's light is drawn as iPhone's ring layer: a band 2 units wide (the stroke itself; the
   *  halo is its shadow, not a wider stroke) with a halo blurred as Core Animation blurs a
   *  shadowRadius, a Gaussian whose deviation is the glow, at every pixel density. Each gamepad's
   *  glow is its own (PadLayout.scanGlow), the wheel's and flight stick's 3.5, the Remote's 2. */
  @Test fun scanQrsLightBlursLikeIPhonesRing() {
    assertEquals(2f, Kit.SCAN_RING_WIDTH, 0f)
    assertEquals(3.5f, Kit.SCAN_RING_GLOW, 0f)
    assertEquals(2f, Kit.REMOTE_SCAN_GLOW, 0f)
    val glows = sortedSetOf(Kit.SCAN_RING_GLOW, Kit.REMOTE_SCAN_GLOW)
    scanPads { _, l -> glows += l.scanGlow }
    for (s in listOf(1f, 2f, 2.4f, 2.625f, 3f, 3.5f)) for (g in glows) {
      // Skia blurs a shadow radius R as a Gaussian of 0.57735 R + 0.5 pixels.
      assertEquals("glow $g at $s pixels a unit", g * s, Pen.shadowSigma(Pen.layerShadowRadius(g, s)), 1e-3f)
    }
    // The cached picture keeps the band and three deviations of its halo.
    for (g in glows) assertTrue("glow $g", Kit.scanRingMargin(g) >= Kit.SCAN_RING_WIDTH / 2 + 3 * g)
    println("SCAN_RING glows $glows")
  }

  /** The upright console (the Remote's menu) prints BACK as large to the eye as the gamepad prints
   *  its names on the same phone turned on its side (its own units are about half as large on
   *  screen), its capitals below the key's well and clear of the brand under it (18 Dec 2026). */
  @Test fun theUprightConsolesBackIsPrintedAsLargeAsTheGamepadsNames() {
    val scales = mutableListOf<String>()
    for ((w, h) in listOf(320f to 568f, 360f to 800f, 390f to 844f, 412f to 915f, 430f to 932f, 768f to 1024f)) {
      val name = "${w.toInt()}x${h.toInt()}"
      val upright = ScreenFit.fitting(w * 3, h * 3, bottom = 48f)
      val l = PadLayout.console(upright)
      val turned = ScreenFit.fitting(h * 3, w * 3, minAspect = ScreenFit.PAD_MIN_ASPECT)
      val pad = PadLayout.make(false, false, false, screen = turned)
      assertEquals(name, pad.keyNameSize * turned.scale, l.menuNameSize * upright.scale, 0.01f)
      assertTrue(name, l.nameScale > 1.3f)
      val at = l.menuNameCenter; val half = capShare * l.menuNameSize / 2
      assertEquals(name, l.menu.x, at.x, 0f)
      assertTrue(name, at.y - half >= l.menu.y + l.menuRadius + 3 + 4)
      assertTrue(name, at.y + half <= l.brandMark.y - l.brandSize / 2 - 4)
      scales += "$name ${"%.2f".format(l.nameScale)}"
    }
    // Every other layout prints its names at their own size.
    layouts { name, l -> assertEquals(name, 1f, l.nameScale, 0f); assertEquals(name, l.keyNameSize, l.menuNameSize, 0f) }
    println("UPRIGHT_BACK name scales $scales")
  }
}
