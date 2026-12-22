package controller.plus

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Region
import android.os.Build
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The phone as a racing wheel, drawn like the pad (a port of the iOS WheelView): a leather
 * flat-bottom rim with paddle shifters, a dash with shift lights and the LCD, metal gas and brake
 * pedals with meters, and side consoles holding A B X Y. Tilt the phone to steer (straight ahead
 * is level, or where CENTER put it), or turn steering to Drag and drag the rim (the hub then
 * straightens). The game sees a standard controller: left stick X steers, RT is gas, LT is brake,
 * LB / RB are the paddles, Select and Start are themselves.
 */
class WheelSurface(context: Context) : DrawnSurface(context) {
  override val mode = ControllerMode.WHEEL

  // The dash and consoles stay within the safe hardware bounds; controls keep their sizes.
  private val cx get() = canvasW / 2
  private val keyR = 32f
  private val brakeRect get() = geometry.brake.rect()
  private val gasRect get() = geometry.gas.rect()
  private val keys get() = geometry.keys
  private val hub get() = geometry.hub
  private val outer get() = geometry.outer
  private val thick get() = max(32f, outer * 0.22f)
  private val flat = 0.8f
  private val innerR get() = outer - thick
  private val hubR get() = max(36f, outer * 0.25f)
  private val hood get() = geometry.hood.rect()
  private val wings get() = geometry.wings.rect()
  private val pods get() = geometry.pods.map { it.rect() }
  private val bezelRect get() = geometry.bezel.rect()
  override val glass get() = RectF(bezelRect).apply { inset(10f, 8f) }
  private val menuC get() = geometry.menu
  private val selectC get() = geometry.select
  private val startC get() = geometry.start
  private val centreC get() = geometry.center
  private val menuR = 20f
  private val paddleAngle = floatArrayOf(196f, -16f)
  private val outerFlatY get() = hub.y + outer * flat

  // State
  private var steer = 0.0
  private var tiltSteer = 0.0
  /** The latest phone angle (for CENTER). */
  private var lastAngle: Double? = null
  private var gas = 0.0
  private var brake = 0.0
  private val keyDown = BooleanArray(4)
  private val paddleDown = BooleanArray(2)
  private var startDown = false
  private var selectDown = false
  private var menuDown = false
  private var hubDown = false
  private var centreDown = false
  private class Drag(val id: Int, val angle: Float, val steer: Double)
  private var rimDrag: Drag? = null
  private sealed class Target {
    object Brake : Target()
    object Gas : Target()
    data class Key(val i: Int) : Target()
    data class Paddle(val i: Int) : Target()
    object Hub : Target()
    object Rim : Target()
    object Start : Target()
    object Select : Target()
    object Menu : Target()
    object Centre : Target()
  }
  private val targets = HashMap<Int, Target>()
  private val clicks = WheelClicks()
  private var filter = settings.filter()
  private var filterLevel = settings.smoothing
  private val fx = Paint(Paint.ANTI_ALIAS_FLAG)

  /**
   * The turning wheel (paddles, rim, hub) on its own render node, pivoting on the hub: steering
   * only sets its rotation, so nothing else is re-recorded or redrawn while the wheel turns.
   */
  private val spinner = object : View(context) {
    override fun onDraw(c: Canvas) {
      c.translate(-left.toFloat(), -top.toFloat())
      drawWheel(c)
    }
  }

  init {
    contentDescription = tr("Steering wheel")
    addPart(spinner)
    update()
  }

  // Shapes

  /** A flat-bottomed (D) circle around the hub. */
  private fun dPath(r: Float, flatY: Float): Path {
    val dy = flatY - hub.y
    val dx = sqrt(max(0f, r * r - dy * dy))
    val start = Math.toDegrees(atan2(dy, -dx).toDouble()).toFloat()
    val end = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat() + 360f
    return Path().apply {
      arcTo(RectF(hub.x - r, hub.y - r, hub.x + r, hub.y + r), start, end - start, true)
      close()
    }
  }

  private val rimPath: Path
    get() = Path().apply {
      addPath(dPath(outer, outerFlatY))
      addPath(dPath(innerR, outerFlatY - thick))
      fillType = Path.FillType.EVEN_ODD
    }

  private fun quad(deg: Float, r0: Float, r1: Float, w0: Float, w1: Float): Path {
    val a = Math.toRadians(deg.toDouble())
    val dx = cos(a).toFloat()
    val dy = sin(a).toFloat()
    val nx = -dy
    val ny = dx
    return Path().apply {
      moveTo(hub.x + dx * r0 + nx * w0 / 2, hub.y + dy * r0 + ny * w0 / 2)
      lineTo(hub.x + dx * r1 + nx * w1 / 2, hub.y + dy * r1 + ny * w1 / 2)
      lineTo(hub.x + dx * r1 - nx * w1 / 2, hub.y + dy * r1 - ny * w1 / 2)
      lineTo(hub.x + dx * r0 - nx * w0 / 2, hub.y + dy * r0 - ny * w0 / 2)
      close()
    }
  }

  private val spokes get() = listOf(quad(166f, hubR * 0.5f, innerR + 14, 46f, 34f), quad(14f, hubR * 0.5f, innerR + 14, 46f, 34f), quad(90f, hubR * 0.5f, outerFlatY - thick - hub.y + 14, 44f, 30f))

  private fun paddlePath(i: Int): Path {
    val a = Math.toRadians(paddleAngle[i].toDouble())
    val r1 = outer + 20
    val w1 = 36f
    val tip = Kit.circle(hub.x + cos(a).toFloat() * r1, hub.y + sin(a).toFloat() * r1, w1 / 2)
    return Kit.union(quad(paddleAngle[i], innerR + 8, r1, 50f, w1), tip)
  }
  /** Paddle outlines and their boxes, made once (a path union is too dear for every frame or touch). */
  private var paddlePaths = List(2) { paddlePath(it) }
  private var paddleBoxes = paddlePaths.map { Kit.box(it) }

  private val cockpitCut get() = Kit.circle(hub.x, hub.y, outer + 24)
  private val deckPath get() = Kit.dashPath(hood, wings)
  private fun podPath(i: Int) = Kit.minus(Kit.podPath(pods[i], i == 1, canvasW, hood), cockpitCut)

  // Colours
  private val none get() = theme.controlFX == PadTheme.FX.NONE
  private val leather get() = if (none) Colors.hex("#1f1e24") else Colors.mix(theme.dpad, Color.BLACK, 0.25f)
  private val stitch get() = if (none) Colors.hex("#d93a3f") else (theme.controlAccent.firstOrNull() ?: theme.buttons[1])
  private val metalBase get() = if (none) Colors.hex("#c4c6cc") else if (theme.controlFX == PadTheme.FX.NEON) Colors.hex("#3a3b46") else Colors.mix(theme.bumper, Colors.hex("#c4c6cc"), 0.35f)
  private val lightPrint get() = none

  // Painting

  private fun paintPods(c: Canvas, pen: Pen) {
    for (i in 0..1) {
      // A recessed well for each pedal and a shallow dish under the keys.
      val pedal = if (i == 0) brakeRect else gasRect
      recess(c, pen, Kit.rect(RectF(pedal).apply { inset(-12f, -12f) }, 30f), Colors.shade(theme.dpadRecess, -0.08f), 1.3f)
      val pair = keys.filter { (it.first.x < cx) == (i == 0) }.map { it.first }
      val top = pair.minByOrNull { it.y }!!
      val bottom = pair.maxByOrNull { it.y }!!
      val dish = RectF(top.x - keyR - 14, top.y - keyR - 14, top.x + keyR + 14, bottom.y + keyR + 14)
      recess(c, pen, Kit.rect(dish, keyR + 14), theme.dish, 0.9f)
      // Meters beside each pedal (inner side), and the printed name.
      recess(c, pen, Kit.rect(RectF(meterRect(i == 1)).apply { inset(-5f, -6f) }, 7f), Colors.alpha(Color.BLACK, 0.85f), 0.6f)
      Kit.word(c, pen, L10n.upper(if (i == 0) tr("BRAKE") else tr("GAS")), pedal.centerX(), pedal.bottom + 25, 14f, Colors.shade(theme.print, -0.3f), lightPrint, tracking = 1.4f, english = "BRAKE")
    }
  }

  private fun meterRect(isGas: Boolean) =
    if (isGas) RectF(gasRect.left - 26, gasRect.top + 12, gasRect.left - 16, gasRect.bottom - 12)
    else RectF(brakeRect.right + 16, brakeRect.top + 12, brakeRect.right + 26, brakeRect.bottom - 12)

  private fun paintDeck(c: Canvas, pen: Pen) {
    // The bezel and glass for the LCD.
    val bezel = Kit.rect(bezelRect, 16f)
    pen.linear(c, bezel, intArrayOf(Colors.shade(theme.bezel, 0.25f), theme.bezel, Colors.shade(theme.bezel, -0.25f)), 0f, bezelRect.top, 0f, bezelRect.bottom, floatArrayOf(0f, 0.4f, 1f))
    pen.inner(c, bezel, 0f, 3f, 4f, Colors.alpha(Color.BLACK, 0.6f))
    val g = Kit.rect(glass, 6f)
    pen.fillPath(c, g, theme.lcdBack)
    pen.inner(c, g, 0f, 2f, 4f, Colors.alpha(Color.BLACK, 0.55f))
    // A strip for the shift lights.
    recess(c, pen, Kit.rect(RectF(hood.left + 30, hood.top + 4, hood.right - 30, hood.top + 24), 10f), Colors.alpha(Color.BLACK, 0.9f), 0.5f)
    // The small keys' wells and names: pill names 30 below the key's centre, round keys' 32.
    val names = listOf(Triple(if (selectDisconnects) "DISCONNECT" else if (selectCloses) "CLOSE" else if (scanning) "SCAN QR" else "SELECT", selectC, 30f), Triple(if (scansOnSelect) "ENTER CODE" else "START", startC, 30f), Triple("MENU", menuC, 32f), Triple("CENTER", centreC, 32f))
    paintDashKeys(c, pen, listOf(selectC, startC), listOf(menuC, centreC), menuR, names.map { (word, at, dy) -> word to P(at.x, at.y + dy) })
  }

  private val chase get() = ((now() - attractStart) / 110).toInt()

  /** Gas or game RPM fills the lamps; only the game's shift signal flashes them blue. */
  private fun paintLamps(c: Canvas, pen: Pen, lit: Int, shift: Boolean, chaseAt: Int) {
    val count = 10
    val strip = RectF(hood.left + 36, hood.top + 7, hood.right - 36, hood.top + 21)
    val w = (strip.width() - (count - 1) * 5) / count
    for (i in 0 until count) {
      val color = if (i < 4) Colors.hex("#3ee86b") else if (i < 7) Colors.hex("#ffc23d") else Colors.hex("#ff3b3b")
      var on = i < lit
      if (chaseAt >= 0) on = i == chaseAt % count || i == count - 1 - chaseAt % count
      Kit.lamp(c, pen, RectF(strip.left + i * (w + 5), strip.top, strip.left + i * (w + 5) + w, strip.bottom), if (shift) Colors.hex("#5ab8ff") else color, on, true)
    }
    // Connection light on the bezel.
    val r = RectF(bezelRect.left + 2.5f, bezelRect.centerY() - 3.5f, bezelRect.left + 9.5f, bezelRect.centerY() + 3.5f)
    val k = light.color
    Kit.lamp(c, pen, r, k, true, light != ControllerPad.Light.OFF)
    Kit.signalDots(c, pen, bezelRect.right - 6f, bezelRect.centerY(), signalDots, cellular)
  }

  private fun pill(at: P) = RectF(at.x - 30, at.y - 12, at.x + 30, at.y + 12)
  private fun paintPill(c: Canvas, pen: Pen, at: P, down: Boolean) {
    val closing = (selectCloses || selectDisconnects) && at == selectC  // red for DISCONNECT too, as on iPhone: the name is printed in the finish's ink
    // Before a game SELECT is SCAN QR: lime, a QR viewfinder in its cap, a light round its edge.
    val lit = scanning && at == selectC
    val shape = Kit.rect(pill(at), 12f)
    Kit.rubber(c, pen, shape, if (closing) Colors.hex("#d93a3f") else if (lit) Kit.scanLime else theme.rubber, down, inWell = true)
    if (lit) Kit.scanCap(c, pen, at, 24f, 0f, down)
    if (closing) Kit.closeMark(c, pen, at, 5.5f, down)
  }
  override val scanPill: RectF get() = pill(selectC)

  /** CENTER: a round key with a crosshair. */
  private fun paintCentre(c: Canvas, pen: Pen) {
    Kit.rubber(c, pen, Kit.circle(centreC.x, centreC.y, menuR), theme.rubber, centreDown, inWell = true)
    val mark = Kit.circle(centreC.x, centreC.y, 7f)
    for ((dx, dy) in listOf(0f to -1f, 0f to 1f, -1f to 0f, 1f to 0f)) {
      mark.moveTo(centreC.x + dx * 4, centreC.y + dy * 4)
      mark.lineTo(centreC.x + dx * 11, centreC.y + dy * 11)
    }
    pen.stroke(c, mark, Colors.shade(theme.print, 0.25f), 2.4f)
  }

  private fun paintMenu(c: Canvas, pen: Pen) {
    Kit.rubber(c, pen, Kit.circle(menuC.x, menuC.y, menuR), theme.rubber, menuDown, inWell = true)
    Kit.gear(c, pen, menuC.x, menuC.y, menuR, Colors.shade(theme.print, 0.25f))
  }

  private fun paintPedal(c: Canvas, pen: Pen, isGas: Boolean, value: Float) {
    val rect = if (isGas) gasRect else brakeRect
    // Pressing tips the plate away: its top edge comes down and falls into shade.
    val plate = RectF(rect.left, rect.top + value * 20, rect.right, rect.bottom)
    val path = Kit.rect(plate, 20f)
    pen.drop(c, path, 0f, 9 - value * 6, 12 - value * 6, Colors.alpha(Color.BLACK, 0.65f))
    Kit.metal(c, pen, path, metalBase, 90f)
    if (isGas) {
      // A racing pedal: rows of slots through the plate.
      val rows = 8
      val top = plate.top + 22
      val span = plate.height() - 70
      for (r in 0 until rows) {
        val y = top + r * span / (rows - 1)
        for (cx in listOf(plate.centerX() - 24, plate.centerX() + 24)) {
          val slot = Kit.rect(RectF(cx - 17, y - 5, cx + 17, y + 5), 5f)
          pen.fillPath(c, slot, Colors.alpha(Color.BLACK, 0.85f))
          pen.inner(c, slot, 0f, 2f, 2f, Colors.alpha(Color.WHITE, 0.25f))
        }
      }
    } else {
      // A brake pedal: a rubber pad with ridges.
      val pad = RectF(plate).apply { inset(14f, 16f) }
      val padPath = Kit.rect(RectF(pad.left, pad.top, pad.right, pad.bottom - 34), 14f)
      pen.linear(c, padPath, intArrayOf(Colors.hex("#2b2a30"), Colors.hex("#17161b")), 0f, pad.top, 0f, pad.bottom)
      c.save()
      c.clipPath(pen.dev(padPath))
      var y = pad.top + 10
      while (y < pad.bottom - 34) {
        pen.fillPath(c, Path().apply { addRect(pad.left, y, pad.right, y + 3, Path.Direction.CW) }, Colors.alpha(Color.WHITE, 0.07f))
        pen.fillPath(c, Path().apply { addRect(pad.left, y + 3, pad.right, y + 7, Path.Direction.CW) }, Colors.alpha(Color.BLACK, 0.5f))
        y += 16
      }
      c.restore()
      pen.inner(c, padPath, 0f, 3f, 3f, Colors.alpha(Color.BLACK, 0.6f))
    }
    // The heel strip.
    val heel = Kit.rect(RectF(plate.left + 10, plate.bottom - 30, plate.right - 10, plate.bottom - 10), 10f)
    pen.linear(c, heel, intArrayOf(Colors.hex("#24232a"), Colors.hex("#121116")), 0f, plate.bottom - 30, 0f, plate.bottom - 10)
    // Shade growing from the top as the plate tips away.
    pen.linear(c, path, intArrayOf(Colors.alpha(Color.BLACK, 0.5f * value), Colors.alpha(Color.BLACK, 0f)), 0f, plate.top, 0f, plate.top + plate.height() * 0.7f)
    val tone = if (isGas) Colors.hex("#3ee86b") else Colors.hex("#ff4d4d")
    if (value > 0) pen.inner(c, path, 0f, 0f, 6 + 10 * value, Colors.alpha(if (controlEffectsOn) (theme.controlAccent.firstOrNull() ?: tone) else tone, 0.35f + 0.5f * value))
    // The meter: twelve segments.
    val meter = meterRect(isGas)
    val count = 12
    val gap = 3f
    val seg = (meter.height() - gap * (count - 1)) / count
    val lit = (value * count).roundToInt()
    for (i in 0 until count) {
      val r = RectF(meter.left, meter.bottom - (i + 1) * seg - i * gap, meter.right, meter.bottom - i * seg - i * gap)
      val color = if (i >= count - 2) (if (isGas) Colors.hex("#ffc23d") else Colors.hex("#ff9a3d")) else tone
      Kit.lamp(c, pen, r, color, i < lit, true)
    }
  }

  private fun paintKey(c: Canvas, pen: Pen, i: Int) {
    val (center, index) = keys[i]
    val pos = colourPosition(index)
    Kit.faceKey(c, pen, center.x, center.y, keyR, theme.buttons[pos], legend(index), theme.labels[pos], keyDown[i], theme.controlFX == PadTheme.FX.NEON && !theme.mixed, theme.mixed, theme.buttonRims[pos], legendsHidden)
  }

  private fun paintPaddle(c: Canvas, pen: Pen, i: Int, down: Boolean) {
    val a = Math.toRadians(paddleAngle[i].toDouble())
    val dx = cos(a).toFloat()
    val dy = sin(a).toFloat()
    c.save()
    if (down) c.translate(-dx * 6 * pen.s, -dy * 6 * pen.s)
    val path = paddlePath(i)
    Kit.metal(c, pen, path, if (none) Colors.hex("#2c2c33") else Colors.mix(theme.bumper, Color.BLACK, 0.35f), paddleAngle[i])
    if (down) pen.inner(c, path, 0f, 0f, 10f, Colors.alpha(if (controlEffectsOn) (theme.controlAccent.firstOrNull() ?: stitch) else stitch, 0.85f))
    if (down) Kit.heldLight(c, pen, path, theme.bumper)
    val sign = Pen.glyphs(if (i == 0) "−" else "+", Fonts.rounded(900), 26f, hub.x + dx * (outer + 12), hub.y + dy * (outer + 12))
    pen.fillPath(c, sign, Colors.alpha(Color.WHITE, 0.85f))
    c.restore()
  }

  private fun paintWheel(c: Canvas, pen: Pen, hubPressed: Boolean, fxOn: Boolean) {
    // Spokes and bolts under the rim.
    // The wheel's parts shade one another and nothing else: the spokes and paddles are the only
    // metal under the rim and the hub, and behind them is the screen with its glow.
    for (s in spokes) Kit.metal(c, pen, s, metalBase, 0f)
    val metalwork = Path().apply { for (s in spokes) op(s, Path.Op.UNION) }
    val under = Path(metalwork).apply { for (i in 0..1) op(paddlePath(i), Path.Op.UNION) }
    for ((deg, reach) in listOf(166f to innerR - 30, 14f to innerR - 30, 90f to outerFlatY - thick - hub.y - 26)) {
      val a = Math.toRadians(deg.toDouble())
      for (r in listOf(hubR + 18, reach)) {
        val bx = hub.x + cos(a).toFloat() * r
        val by = hub.y + sin(a).toFloat() * r
        val bolt = Kit.circle(bx, by, 5f)
        pen.radial(c, bolt, intArrayOf(Colors.hex("#f2f2f5"), Colors.hex("#7b7d86"), Colors.hex("#3a3b42")), bx - 1.5f, by - 1.5f, 7f)
        pen.inner(c, bolt, 0f, 1f, 1f, Colors.alpha(Color.BLACK, 0.5f))
      }
    }
    // The rim: leather, grip zones, stitching and the centre band.
    val rim = rimPath
    pen.drop(c, dPath(outer, outerFlatY), 0f, 10f, 16f, Colors.alpha(Color.BLACK, 0.75f), under)
    val box = RectF(hub.x - outer, hub.y - outer, hub.x + outer, hub.y + outer)
    c.save()
    c.clipPath(pen.dev(rim))
    pen.linear(c, Path().apply { addRect(box, Path.Direction.CW) }, intArrayOf(Colors.shade(leather, 0.55f), Colors.shade(leather, 0.1f), Colors.shade(leather, -0.3f)), 0f, box.top, 0f, box.bottom, floatArrayOf(0f, 0.5f, 1f))
    // Grip zones at ten-to-two, a finer suede with perforations.
    for ((from, to) in listOf(140f to 222f, -42f to 40f)) {
      val zone = Path().apply {
        moveTo(hub.x, hub.y)
        arcTo(RectF(hub.x - outer - 4, hub.y - outer - 4, hub.x + outer + 4, hub.y + outer + 4), from, to - from, false)
        close()
      }
      c.save()
      c.clipPath(pen.dev(zone))
      pen.fillPath(c, Path().apply { addRect(box, Path.Direction.CW) }, Colors.alpha(Color.BLACK, 0.22f))
      val dots = Path()
      var deg = from
      while (deg < to) {
        val a = Math.toRadians(deg.toDouble())
        var r = innerR + 9
        while (r <= outer - 9) {
          dots.addCircle(hub.x + cos(a).toFloat() * r, hub.y + sin(a).toFloat() * r, 1.3f, Path.Direction.CW)
          r += 7.5f
        }
        deg += 2.6f
      }
      pen.fillPath(c, dots, Colors.alpha(Color.BLACK, 0.55f))
      c.restore()
    }
    c.restore()
    Kit.grain(c, pen, rim, seed = 19, count = 3800, alpha = 0.05f, evenOdd = true)
    // Rounded section: light along the top of the tube, shade beneath.
    Kit.innerRing(c, pen, rimPath, 0f, 5f, 7f, Colors.alpha(Color.WHITE, if (none) 0.28f else 0.16f))
    Kit.innerRing(c, pen, rimPath, 0f, -6f, 9f, Colors.alpha(Color.BLACK, 0.6f))
    // Stitching along both edges.
    val stitches = Path().apply {
      addPath(dPath(outer - 6, outerFlatY - 6))
      addPath(dPath(innerR + 6, outerFlatY - thick + 6))
    }
    pen.stroke(c, stitches, Colors.alpha(stitch, 0.9f), 2.2f, if (fxOn) stitch else null, 4f, floatArrayOf(6f, 5f))
    // The centre band at twelve o'clock.
    val band = Kit.rect(RectF(hub.x - 8, hub.y - outer - 1, hub.x + 8, hub.y - outer + thick + 1), 3f)
    c.save()
    c.clipPath(pen.dev(rimPath))
    pen.fillPath(c, band, stitch)
    c.restore()
    pen.inner(c, band, 0f, 2f, 2f, Colors.alpha(Color.BLACK, 0.4f))
    // The hub: tap it to recentre.
    val hubPath = Kit.circle(hub.x, hub.y, hubR)
    pen.drop(c, hubPath, 0f, if (hubPressed) 2f else 7f, if (hubPressed) 3f else 10f, Colors.alpha(Color.BLACK, 0.6f), metalwork)
    Kit.metal(c, pen, hubPath, Colors.shade(metalBase, -0.1f), 45f)
    val cap = Kit.circle(hub.x, hub.y, hubR - 7)
    val capColor = if (hubPressed) Colors.shade(leather, -0.2f) else leather
    pen.radial(c, cap, intArrayOf(Colors.shade(capColor, 0.9f), Colors.shade(capColor, 0.1f), Colors.shade(capColor, -0.3f)), hub.x - 8, hub.y - 12, hubR * 1.1f)
    pen.inner(c, cap, 0f, if (hubPressed) 5f else 2f, 4f, Colors.alpha(Color.BLACK, 0.6f))
    // A centring mark: ring and cross-hair, in the accent colour.
    val mark = Path().apply {
      addCircle(hub.x, hub.y, 15f, Path.Direction.CW)
      for ((dx, dy) in listOf(0f to -1f, 0f to 1f, -1f to 0f, 1f to 0f)) {
        moveTo(hub.x + dx * 9, hub.y + dy * 9)
        lineTo(hub.x + dx * 22, hub.y + dy * 22)
      }
    }
    val glowing = hubPressed || fxOn
    pen.stroke(c, mark, if (glowing) stitch else Colors.alpha(stitch, 0.85f), 3.2f, if (glowing) stitch else null, if (hubPressed) 12f else 5f)
  }

  override fun paintBodyFittings(c: Canvas, pen: Pen) { paintPods(c,pen); paintDeck(c,pen) }
  override val bodyPaths get() = listOf(podPath(0), podPath(1), deckPath)
  /**
   * The rim as a whole ring, without its flat: the wheel turns, and a ring is the one outline that
   * holds at every angle. The glow follows the rim outside and inside; the spokes, hub and paddles
   * are fittings.
   */
  override val glowSurface: String get() = "wheel"
  override val glowPaths get() = bodyPaths + Path().apply { addCircle(hub.x, hub.y, outer, Path.Direction.CW); addCircle(hub.x, hub.y, innerR, Path.Direction.CCW) }
  /**
   * Inside the ring the hub, the spokes and the rim's flat bar stand on the glow; outside it the
   * paddles, and the rim's top mark a point proud of the circle.
   */
  override val standingOnGlow get() = listOf(paddlePath(0), paddlePath(1), Kit.circle(hub.x, hub.y, hubR)) + spokes +
    listOf(Kit.rect(RectF(hub.x - outer, outerFlatY - thick, hub.x + outer, hub.y + outer), 0f), Kit.rect(RectF(hub.x - 8, hub.y - outer - 1, hub.x + 8, hub.y - outer + thick + 1), 0f))

  override fun onDraw(c: Canvas) {
    super.onDraw(c)
    if (scale <= 0f) return
    drawScanRing(c)
    val full = RectF(0f, 0f, canvasW, canvasH)
    drawSprite(c, sprite("pods", full, 0f) { cv, pen -> paintPods(cv, pen) })
    drawSprite(c, sprite("deck", full, 0f) { cv, pen -> paintDeck(cv, pen) })
    for (isGas in listOf(false, true)) {
      val v = ((if (isGas) gas else brake) * 20).roundToInt() / 20f
      val area = RectF(if (isGas) gasRect else brakeRect).apply { inset(-30f, -16f) }
      drawSprite(c, sprite("pedal:$isGas:$v", area, 10f, slot = "pedal:$isGas", keep = 6) { cv, pen -> paintPedal(cv, pen, isGas, v) })
    }
    drawPressLight(c)
    val shift = instruments.shift
    val lit = if (shift) { if ((now() / 120) % 2 == 0L) 10 else 0 } else ((instruments.rpm ?: gas) * 10).roundToInt()
    // Before a game the shift lights rest: the ring round SCAN QR is the light to follow.
    val chaseAt = if (instruments.rpm == null && !shift && gas < 0.02 && attract && !scanning && android.animation.ValueAnimator.areAnimatorsEnabled()) chase % 10 else -1
    drawSprite(c, sprite("lamps:$lit:$shift:$chaseAt:$light:$signalDots:$cellular", RectF(hood.left, 0f, hood.right, bezelRect.bottom), 14f, slot = "lamps", keep = 24) { cv, pen -> paintLamps(cv, pen, lit, shift, chaseAt) })
    drawSprite(c, sprite("start:$startDown", RectF(startC.x - 40, startC.y - 20, startC.x + 40, startC.y + 32), 8f) { cv, pen -> paintPill(cv, pen, startC, startDown) })
    drawSprite(c, sprite("select:$selectDown", RectF(selectC.x - 40, selectC.y - 20, selectC.x + 40, selectC.y + 32), 8f) { cv, pen -> paintPill(cv, pen, selectC, selectDown) })
    drawSprite(c, sprite("centre:$centreDown", RectF(centreC.x - 34, centreC.y - 26, centreC.x + 34, centreC.y + 36), 8f) { cv, pen -> paintCentre(cv, pen) })
    drawSprite(c, sprite("menu:$menuDown", RectF(menuC.x - 34, menuC.y - 26, menuC.x + 34, menuC.y + 36), 8f) { cv, pen -> paintMenu(cv, pen) })
    for (i in 0..3) {
      val center = keys[i].first
      drawSprite(c, sprite("key:$i:${keyDown[i]}", RectF(center.x - keyR, center.y - keyR, center.x + keyR, center.y + keyR), 16f) { cv, pen -> paintKey(cv, pen, i) })
    }
    // The wheel itself is the spinner's: it turns without this being redrawn.
    if (chaseAt >= 0) postInvalidateOnAnimation()
    else if (shift) postInvalidateDelayed(60)
  }

  /** The wheel unturned, in this view's coordinates (the spinner turns it): paddles behind the rim, the rim and hub, Pro effects. */
  private fun drawWheel(c: Canvas) {
    if (scale <= 0f) return
    for (i in 0..1) {
      val down = paddleDown[i]
      drawSprite(c, sprite("paddle:$i:$down", paddleBoxes[i], 22f) { cv, pen -> paintPaddle(cv, pen, i, down) })
    }
    val fxOn = controlEffectsOn
    drawSprite(c, sprite("rim:$hubDown:$fxOn", RectF(hub.x - outer, hub.y - outer, hub.x + outer, hub.y + outer), 24f) { cv, pen -> paintWheel(cv, pen, hubDown, fxOn) })
  }

  private var rimOutline: Path? = null
  private var rimMeasure: PathMeasure? = null
  override fun laidOut() {
    paddlePaths = List(2) { paddlePath(it) }
    paddleBoxes = paddlePaths.map { Kit.box(it) }
    rimOutline = dPath(outer + 2, outerFlatY + 2).apply { transform(mapping) }
    rimMeasure = PathMeasure(rimOutline, true)
  }

  /** The spinner: a square about the hub that holds the paddles at any turn, pivoting on the hub. */
  override fun layoutParts() {
    val reach = 280f
    val r = RectF(hub.x - reach, hub.y - reach, hub.x + reach, hub.y + reach).also { mapping.mapRect(it) }
    place(spinner, r.left.toInt(), r.top.toInt(), r.width().toInt(), r.height().toInt())
    val h = view(hub)
    spinner.pivotX = h[0] - spinner.left
    spinner.pivotY = h[1] - spinner.top
    spinner.rotation = wheelDegrees.toFloat()
  }

  /** A glow round the rim and a light running along it (Pro effects). */
  private fun drawRimFX(c: Canvas) {
    val outline = rimOutline ?: return
    val color = theme.controlAccent.firstOrNull() ?: stitch
    glow(c, outline, Colors.alpha(color, 0.7f), 2 * scale, 8 * density, color)
    val measure = rimMeasure ?: return
    val t = (now() % 3200) / 3200f
    val length = measure.length
    val run = Path()
    measure.getSegment(t * length, min(1f, t + 0.08f) * length, run, true)
    glow(c, run, Color.WHITE, 4 * scale, 9 * density, color)
  }

  private fun glow(c: Canvas, path: Path, color: Int, width: Float, blur: Float, halo: Int) {
    fx.reset()
    fx.isAntiAlias = true
    fx.style = Paint.Style.STROKE
    fx.strokeCap = Paint.Cap.ROUND
    fx.strokeWidth = width
    if (Build.VERSION.SDK_INT >= 28) {
      fx.color = color
      fx.setShadowLayer(blur, 0f, 0f, halo)
      c.drawPath(path, fx)
      fx.clearShadowLayer()
    } else {
      for (k in 3 downTo 1) {
        fx.color = Colors.alpha(halo, 0.12f)
        fx.strokeWidth = width + blur * k * 0.6f
        c.drawPath(path, fx)
      }
      fx.color = color
      fx.strokeWidth = width
      c.drawPath(path, fx)
    }
  }

  // Steering

  private val halfRange get() = max(10.0, settings.wheelRange / 2)
  private val wheelDegrees get() = steer * halfRange

  override fun motion(g: DeviceGravity, time: Double) {
    if (!settings.tiltSteering || rimDrag != null) return
    val angle = Motion.screenAngle(g) ?: return loseMotion()
    lastAngle = angle
    if (filterLevel != settings.smoothing) {
      filterLevel = settings.smoothing
      filter = settings.filter()
    }
    // Straight ahead is level, or where CENTER put it: never wherever the phone happened to be
    // when this screen appeared. Smoothing only if chosen; a small dead zone keeps the car
    // straight when you mean straight.
    var degrees = Motion.wrapDegrees(angle - level - settings.wheelCentre)
    filter?.let { degrees = it.filter(degrees, time) }
    tiltSteer = Motion.deadzone((degrees / halfRange).coerceIn(-1.0, 1.0), settings.deadzone)
    // Steering by tilt, touches never take over the wheel (the rim and hub ignore them).
    steer = tiltSteer
    update(redraw = false)
  }

  override fun loseMotion() {
    if (lastAngle == null) return
    lastAngle = null; filter = settings.filter(); tiltSteer = 0.0
    if (rimDrag == null) { steer = 0.0; clicks.update(0.0); update() }
  }

  override fun recenter() {
    filter = settings.filter()
    if (settings.tiltSteering) {
      // CENTER makes the way the phone is held now straight ahead (kept across screens and
      // launches); pressed while held level, it goes back to level.
      lastAngle?.let { settings.wheelCentre = Motion.centreOffset(it, level) }
      tiltSteer = 0.0
    }
    steer = 0.0
    haptics.play(Haptics.Kind.SUCCESS)
    screen.say(if (settings.tiltSteering) (if (settings.wheelCentre == 0.0) tr("Centred: level") else tr("Centred")) else tr("Straight"), 1.0)
    update()
  }

  override fun reset() {
    gas = 0.0
    brake = 0.0
    keyDown.fill(false)
    paddleDown.fill(false)
    startDown = false
    selectDown = false
    menuDown = false
    hubDown = false
    centreDown = false
    targets.clear()
    rimDrag = null
    steer = 0.0; tiltSteer = 0.0; lastAngle = null; filter = settings.filter(); pedalLocked.fill(false)
    update()
  }

  /**
   * Shows and sends the state. Steering alone (tilt, a rim drag) passes redraw = false: it only
   * turns the spinner and updates the LCD gauges; pressed keys and pedals redraw the surface.
   */
  private fun update(redraw: Boolean = true) {
    when (clicks.update(steer)) {
      WheelClicks.Click.CENTRE -> haptics.tick()
      WheelClicks.Click.LOCK -> haptics.play(Haptics.Kind.EDGE)
      null -> {}
    }
    fun q(v: Double) = Math.round(v * 20) / 20.0
    screen.gauges = listOf(LCDScreen.Gauge(tr("STR"), q(steer), true), LCDScreen.Gauge(tr("BRK"), q(brake)), LCDScreen.Gauge(tr("GAS"), q(gas)))
    screen.gaugeTag = if (settings.tiltSteering && lastAngle != null) tr("TILT") else tr("DRAG")
    spinner.rotation = wheelDegrees.toFloat()
    if (redraw) redraw()
    emit()
  }

  private fun emit() {
    val c = Controls()
    c.axes[0] = steer
    c.buttons[6] = brake
    c.buttons[7] = gas
    keys.forEachIndexed { i, k -> c.buttons[k.second] = if (keyDown[i]) 1.0 else 0.0 }
    c.buttons[4] = if (paddleDown[0]) 1.0 else 0.0
    c.buttons[5] = if (paddleDown[1]) 1.0 else 0.0
    c.buttons[8] = if (selectDown) 1.0 else 0.0
    c.buttons[9] = if (startDown) 1.0 else 0.0
    c.at = inputAt
    onInput(c)
  }

  // Touch

  /** A design point in the wheel's own (unturned) frame. */
  private fun onWheel(p: P): P {
    val a = -Math.toRadians(wheelDegrees)
    val dx = p.x - hub.x
    val dy = p.y - hub.y
    return P(hub.x + (dx * cos(a) - dy * sin(a)).toFloat(), hub.y + (dx * sin(a) + dy * cos(a)).toFloat())
  }

  private fun inside(path: Path, p: P): Boolean {
    val b = Kit.box(path)
    val region = Region()
    region.setPath(path, Region(b.left.toInt() - 1, b.top.toInt() - 1, b.right.toInt() + 1, b.bottom.toInt() + 1))
    return region.contains(p.x.toInt(), p.y.toInt())
  }

  private val dashHits get() = geometry.dashHits(44 * resources.displayMetrics.density / scale)
  private fun target(p: P): Target? {
    keys.forEachIndexed { i, k -> if (hypot(p.x - k.first.x, p.y - k.first.y) < keyR + 14) return Target.Key(i) }
    if (dashHits[2].contains(p)) return Target.Start
    if (dashHits[1].contains(p)) return Target.Select
    if (dashHits[0].contains(p)) return Target.Menu
    if (dashHits[3].contains(p)) return Target.Centre
    val w = onWheel(p)
    for (i in 0..1) {
      if (inside(paddlePaths[i], w) || (RectF(paddleBoxes[i]).apply { inset(-8f, -8f) }.contains(w.x, w.y) && hypot(w.x - hub.x, w.y - hub.y) > outer - 4)) return Target.Paddle(i)
    }
    // Steering by tilt, the wheel ignores touches: a thumb resting on the rim must never freeze
    // the steering, and a brush of the hub must never move straight ahead.
    if (!settings.tiltSteering || lastAngle == null) {
      val d = hypot(w.x - hub.x, w.y - hub.y)
      if (d < hubR + 10) return Target.Hub
      if (d > innerR - 30 && d < outer + 22 && w.y < outerFlatY + 18) return Target.Rim
    }
    if (RectF(brakeRect).apply { inset(-28f, -26f) }.contains(p.x, p.y)) return Target.Brake
    if (RectF(gasRect).apply { inset(-28f, -26f) }.contains(p.x, p.y)) return Target.Gas
    return null
  }

  private fun pedalValue(p: P, rect: RectF): Double {
    val f = ((p.y - rect.top) / rect.height()).coerceIn(0f, 1f).toDouble()
    return 1.0 - f
  }

  private fun burstPaddle(i: Int) {
    val box=paddleBoxes[i];val dx=box.centerX()-hub.x;val dy=box.centerY()-hub.y
    val a=Math.toRadians(wheelDegrees)
    pixelBurst(P(hub.x+(dx*cos(a)-dy*sin(a)).toFloat(),hub.y+(dx*sin(a)+dy*cos(a)).toFloat()),theme.controlAccent.firstOrNull() ?: Color.WHITE)
  }

  override fun touchDown(id: Int, p: P) {
    val t = target(p) ?: return
    if (targets.containsValue(t)) return
    targets[id] = t
    when (t) {
      is Target.Key -> { keyDown[t.i] = true; PressFeedback.press(context, Haptics.Kind.BUTTON); pixelBurst(keys[t.i].first,theme.buttons[colourPosition(keys[t.i].second)]) }
      is Target.Paddle -> { paddleDown[t.i] = true; PressFeedback.press(context, Haptics.Kind.SHOULDER); burstPaddle(t.i) }
      Target.Start -> { startDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      Target.Select -> { selectDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      Target.Centre -> { centreDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      Target.Menu -> { menuDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      Target.Hub -> { hubDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      Target.Rim -> rimDrag = Drag(id, atan2(p.y - hub.y, p.x - hub.x), steer)
      Target.Brake -> setPedal(false, pedalValue(p, brakeRect))
      Target.Gas -> setPedal(true, pedalValue(p, gasRect))
    }
    update()
  }

  override fun touchMove(id: Int, p: P) {
    when (targets[id] ?: return) {
      Target.Brake -> setPedal(false, pedalValue(p, brakeRect))
      Target.Gas -> setPedal(true, pedalValue(p, gasRect))
      Target.Rim -> {
        val drag = rimDrag?.takeIf { it.id == id } ?: return
        val delta = Motion.wrapDegrees(Math.toDegrees((atan2(p.y - hub.y, p.x - hub.x) - drag.angle).toDouble()))
        steer = (drag.steer + delta / halfRange).coerceIn(-1.0, 1.0)
        return update(redraw = false)
      }
      else -> return
    }
    update()
  }

  override fun touchUp(id: Int, p: P, cancelled: Boolean) {
    when (val t = targets.remove(id) ?: return) {
      is Target.Key -> { keyDown[t.i] = false; haptics.play(Haptics.Kind.RELEASE) }
      is Target.Paddle -> paddleDown[t.i] = false
      Target.Start -> startDown = false
      Target.Select -> selectDown = false
      Target.Centre -> { centreDown = false; if (!cancelled) recenter() }
      Target.Menu -> { menuDown = false; if (!cancelled) post { onMenu() } }
      Target.Hub -> { hubDown = false; if (!cancelled) recenter() }
      Target.Rim -> if (rimDrag?.id == id) {
        rimDrag = null
        steer = if (settings.tiltSteering) tiltSteer else 0.0
      }
      Target.Brake -> setPedal(false, 0.0)
      Target.Gas -> setPedal(true, 0.0)
    }
    update()
  }

  override fun touchCancelAll() {
    for (id in targets.keys.toList()) touchUp(id, hub, cancelled = true)
  }

  private val pedalLocked = BooleanArray(2)
  private fun setPedal(isGas: Boolean, value: Double) {
    val old = if (isGas) gas else brake
    if (isGas) gas = value else brake = value
    if ((old == 0.0) != (value == 0.0)) { if (value == 0.0) haptics.play(Haptics.Kind.RELEASE) else PressFeedback.press(context, Haptics.Kind.SHOULDER) }
    val i = if (isGas) 1 else 0
    if (value < .94) pedalLocked[i] = false
    if (!pedalLocked[i] && value >= .99) {
      if (old > 0) haptics.play(Haptics.Kind.EDGE)
      pedalLocked[i] = true
    }
  }

  /** Presses a key, paddle, pedal or Start for a moment (accessibility and tests). */
  private fun pulse(press: () -> Unit, release: () -> Unit) {
    press()
    update()
    postDelayed({ release(); update() }, 160)
  }

  override fun accessItems(): List<AccessItem> {
    val out = keys.mapIndexed { i, (center, index) ->
      AccessItem(legend(index).spokenName, "wheel.button$index", RectF(center.x - keyR, center.y - keyR, center.x + keyR, center.y + keyR)) { pulse({ keyDown[i] = true; pixelBurst(center,theme.buttons[colourPosition(index)]) }, { keyDown[i] = false }) }
    }.toMutableList()
    out.add(AccessItem(tr("Brake"), "wheel.brake", brakeRect) { pulse({ brake = 1.0 }, { brake = 0.0 }) })
    out.add(AccessItem(tr("Gas"), "wheel.gas", gasRect) { pulse({ gas = 1.0 }, { gas = 0.0 }) })
    out.add(AccessItem(tr("Shift down"), "wheel.paddle.left", paddleBoxes[0]) { pulse({ paddleDown[0] = true; burstPaddle(0) }, { paddleDown[0] = false }) })
    out.add(AccessItem(tr("Shift up"), "wheel.paddle.right", paddleBoxes[1]) { pulse({ paddleDown[1] = true; burstPaddle(1) }, { paddleDown[1] = false }) })
    out.add(AccessItem(tr("Centre the wheel"), "wheel.center", RectF(hub.x - hubR, hub.y - hubR, hub.x + hubR, hub.y + hubR)) { recenter() })
    out.add(AccessItem(if (selectDisconnects) tr("Disconnect") else if (selectCloses) tr("Close practice") else if (scanning) tr("Scan QR code") else tr("Select"), "wheel.select", dashHits[1].rect()) { pulse({ selectDown = true }, { selectDown = false }) })
    out.add(AccessItem(if (scansOnSelect) tr("Enter code") else tr("Start"), "wheel.start", dashHits[2].rect()) { pulse({ startDown = true }, { startDown = false }) })
    out.add(AccessItem(tr("Centre the wheel"), "wheel.centre", dashHits[3].rect()) { recenter() })
    out.add(AccessItem(tr("Menu"), "controller.options", dashHits[0].rect()) { onMenu() })
    return out
  }

  /** Shows a state without touching (screenshots): steering -1..1, pedals 0..1, pressed keys by standard index. */
  fun pose(steering: Double, gasValue: Double, brakeValue: Double, pressed: List<Int> = emptyList()) {
    steer = steering.coerceIn(-1.0, 1.0)
    tiltSteer = steer
    gas = gasValue
    brake = brakeValue
    keys.forEachIndexed { i, k -> keyDown[i] = k.second in pressed }
    paddleDown[0] = 4 in pressed
    paddleDown[1] = 5 in pressed
    selectDown = 8 in pressed
    startDown = 9 in pressed
    menuDown = 16 in pressed
    centreDown = 10 in pressed
    update()
  }
}
