package controller.plus

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The throttle scale's words, as on iPhone: AB and MIL are the pilots' abbreviations, the same in
 *  every language; IDLE is the app's word (RÖLANTİ in Turkish), at most 64 units wide so it stays
 *  clear of the scale's ticks. */
internal object ThrottleMarks {
  const val IDLE_FIT = 64f
  fun idle() = L10n.upper(tr("IDLE"))
}

/**
 * The phone as a flight stick, drawn like the pad (a port of the iOS FlightView): a glareshield
 * with warning lamps and the LCD, an attitude instrument in a screwed bezel, a throttle lever with
 * an afterburner gate, and a guarded FIRE button with B X Y. Tilt the phone to roll (from the
 * horizon) and pitch (from the hold taken at launch or by LEVEL), or turn flying to Drag and drag
 * the instrument. The game sees a standard controller: the left stick rolls and pitches, the
 * right stick Y (and RT) is throttle, A fires, Select and Start are themselves.
 */
class FlightSurface(context: Context) : DrawnSurface(context) {
  override val mode = ControllerMode.FLIGHT

  // Bounded glareshield and consoles, with the throttle console ending beside the hood.
  private val track get() = geometry.lever.rect()
  private val fireC get() = geometry.fire
  private val fireR = 58f
  private val keyR = 30f
  private val keys get() = geometry.keys
  private val plateSize get() = geometry.plateSize
  private val centre get() = geometry.instrument
  private val ball get() = plateSize * 0.44f
  private val plate get() = geometry.plate.rect()
  private val hood get() = geometry.hood.rect()
  private val wings get() = geometry.wings.rect()
  private val pods get() = geometry.pods.map { it.rect() }
  private val bezelRect get() = geometry.bezel.rect()
  override val glass get() = RectF(bezelRect).apply { inset(10f, 8f) }
  private val menuC get() = geometry.menu
  private val selectC get() = geometry.select
  private val startC get() = geometry.start
  private val levelC get() = geometry.center
  private val menuR = 20f

  // State
  private var roll = 0.0
  private var pitch = 0.0
  private var tiltRoll = 0.0
  private var tiltPitch = 0.0
  /** The latest roll and pitch angles of the phone (for LEVEL). */
  private var last: Pair<Double, Double>? = null
  internal var throttle = 0.0
    private set
  private var fireDown = false
  private val keyDown = BooleanArray(3)
  private var levelDown = false
  private var menuDown = false
  private var selectDown = false
  private var startDown = false
  private class Held(val id: Int, val start: P)
  private var held: Held? = null
  private sealed class Target {
    object Throttle : Target()
    object Fire : Target()
    data class Key(val i: Int) : Target()
    object Level : Target()
    object Menu : Target()
    object Select : Target()
    object Start : Target()
    object Instrument : Target()
  }
  private val targets = HashMap<Int, Target>()
  private var rollFilter = settings.filter()
  private var pitchFilter = settings.filter()
  private val flyingHold = FlyingHold()
  private var filterLevel = settings.smoothing
  private var lastStep = 0
  private val blink get() = (now() / 450) % 2 == 1L

  /**
   * The ball turns and slides on its own render node, under a round window that clips it; the
   * glass (roll scale, aircraft) sits above on another. Tilt only moves the ball.
   */
  private val ballWindow = object : FrameLayout(context) {
    private val round = Path()
    init {
      clipToOutline = true
      outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) { o.setOval(0, 0, v.width, v.height) }
      }
    }
    // The outline clips on the render thread; a software snapshot (the cross-fade) needs the clip drawn.
    override fun dispatchDraw(c: Canvas) {
      if (c.isHardwareAccelerated) return super.dispatchDraw(c)
      round.rewind()
      round.addOval(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
      c.save()
      c.clipPath(round)
      super.dispatchDraw(c)
      c.restore()
    }
  }
  private val ballPart = object : View(context) {
    override fun onDraw(c: Canvas) {
      if (scale <= 0f) return
      c.translate(-(ballWindow.left + left).toFloat(), -(ballWindow.top + top).toFloat())
      val span = (ball + 90 * 2.6f + 12) * 2
      drawSprite(c, sprite("ball", RectF(centre.x - span / 2, centre.y - span / 2, centre.x + span / 2, centre.y + span / 2), 0f) { cvs, pen -> paintBall(cvs, pen) })
    }
  }
  private val glassPart = object : View(context) {
    override fun onDraw(c: Canvas) {
      if (scale <= 0f) return
      c.translate(-left.toFloat(), -top.toFloat())
      val fxOn = controlEffectsOn
      drawSprite(c, sprite("glass:$fxOn", plate, 4f) { cvs, pen -> paintGlass(cvs, pen, fxOn) })
    }
  }

  init {
    contentDescription = tr("Flight stick")
    ballWindow.addView(ballPart)
    addPart(ballWindow)
    addPart(glassPart)
    parts.add(ballPart)
    update()
  }

  // Colours
  private val none get() = theme.controlFX == PadTheme.FX.NONE
  private val lightPrint get() = none
  private val accent get() = if (none) Colors.hex("#ff9f1c") else (theme.controlAccent.firstOrNull() ?: Colors.hex("#ff9f1c"))
  private val metalBase get() = if (none) Colors.hex("#c4c6cc") else if (theme.controlFX == PadTheme.FX.NEON) Colors.hex("#3a3b46") else Colors.mix(theme.bumper, Colors.hex("#c4c6cc"), 0.35f)

  // Painting

  private val deckPath get() = Kit.dashPath(hood, wings)

  private fun paintPods(c: Canvas, pen: Pen) {
    for (i in 0..1) {
      if (i == 0) {
        // The throttle quadrant: a slot and its scale.
        recess(c, pen, Kit.rect(RectF(track).apply { inset(-40f, -26f) }, 30f), Colors.shade(theme.dpadRecess, -0.08f), 1.2f)
        val slot = Kit.rect(RectF(track).apply { inset(8f, 0f) }, 9f)
        pen.fillPath(c, slot, Color.BLACK)
        pen.inner(c, slot, 0f, 3f, 4f, Colors.alpha(Color.WHITE, 0.12f))
        // The afterburner gate, top tenth.
        pen.fillPath(c, Path().apply { addRect(track.right + 20, track.top, track.right + 30, track.top + track.height() * 0.1f, Path.Direction.CW) }, Colors.alpha(Colors.hex("#ff7a1c"), 0.85f))
        for (k in 0..10) {
          val y = track.bottom - k / 10f * track.height()
          pen.fillPath(c, Path().apply { addRect(track.right + 34, y - 1, track.right + 34 + if (k % 5 == 0) 18 else 10, y + 1, Path.Direction.CW) }, Colors.alpha(theme.print, if (k % 5 == 0) 0.9f else 0.5f))
        }
        Kit.word(c, pen, "AB", track.right + 80, track.top + 12, 14f, Colors.hex("#ff7a1c"), false, tracking = 0.8f)
        Kit.word(c, pen, "MIL", track.right + 84, track.bottom - track.height() * 0.8f, 12f, Colors.shade(theme.print, -0.22f), lightPrint, tracking = 0.8f)
        Kit.word(c, pen, ThrottleMarks.idle(), track.right + 88, track.bottom, 12f, Colors.shade(theme.print, -0.22f), lightPrint, tracking = 0.8f, english = "IDLE", fit = ThrottleMarks.IDLE_FIT)
        Kit.word(c, pen, L10n.upper(tr("THROTTLE")), track.centerX(), track.bottom + 38, 12f, Colors.shade(theme.print, -0.22f), lightPrint, tracking = 1.2f, english = "THROTTLE")
      } else {
        // A guard collar around FIRE and a dish under B X Y.
        val collar = Kit.circle(fireC.x, fireC.y, fireR + 16)
        recess(c, pen, collar, Colors.shade(theme.dish, -0.1f), 1.4f)
        recess(c, pen, Kit.rect(geometry.dish.rect(), keyR + 16), theme.dish, 0.8f)
        // Hazard stripes on the guard's lip.
        val lip = Path().apply {
          addCircle(fireC.x, fireC.y, fireR + 16, Path.Direction.CW)
          addCircle(fireC.x, fireC.y, fireR + 6, Path.Direction.CW)
          fillType = Path.FillType.EVEN_ODD
        }
        c.save()
        c.clipPath(pen.dev(lip))
        for (k in 0 until 24) {
          val a = Math.toDegrees(k * PI / 12).toFloat()
          val wedge = Path().apply {
            moveTo(fireC.x, fireC.y)
            arcTo(RectF(fireC.x - fireR - 20, fireC.y - fireR - 20, fireC.x + fireR + 20, fireC.y + fireR + 20), a, 15f, false)
            close()
          }
          pen.fillPath(c, wedge, Colors.alpha(if (k % 2 == 0) Colors.hex("#f2c230") else Colors.hex("#141418"), 0.85f))
        }
        c.restore()
      }
    }
  }

  private fun paintDeck(c: Canvas, pen: Pen) {
    val bezel = Kit.rect(bezelRect, 16f)
    pen.linear(c, bezel, intArrayOf(Colors.shade(theme.bezel, 0.25f), theme.bezel, Colors.shade(theme.bezel, -0.25f)), 0f, bezelRect.top, 0f, bezelRect.bottom, floatArrayOf(0f, 0.4f, 1f))
    pen.inner(c, bezel, 0f, 3f, 4f, Colors.alpha(Color.BLACK, 0.6f))
    val g = Kit.rect(glass, 6f)
    pen.fillPath(c, g, theme.lcdBack)
    pen.inner(c, g, 0f, 2f, 4f, Colors.alpha(Color.BLACK, 0.55f))
    // The small keys' wells and names: pill names 30 below the key's centre, round keys' 32.
    val names = listOf(Triple(if (selectDisconnects) "DISCONNECT" else if (selectCloses) "CLOSE" else if (scanning) "SCAN QR" else "SELECT", selectC, 30f), Triple(if (scansOnSelect) "ENTER CODE" else "START", startC, 30f), Triple("MENU", menuC, 32f), Triple("LEVEL", levelC, 32f))
    paintDashKeys(c, pen, listOf(selectC, startC), listOf(menuC, levelC), menuR, names.map { (word, at, dy) -> word to P(at.x, at.y + dy) })
  }

  /** Warning lamps on the glareshield: LINK (connection), AB (afterburner), STALL. */
  private fun paintLamps(c: Canvas, pen: Pen, link: Boolean, ab: Boolean, stall: Boolean) {
    val names = listOf("LINK", "AB", "STALL")
    val w = 70f
    val gap = 12f
    val x0 = hood.centerX() - (w * 3 + gap * 2) / 2
    names.forEachIndexed { i, name ->
      val r = RectF(x0 + i * (w + gap), hood.top + 6, x0 + i * (w + gap) + w, hood.top + 24)
      val (color, on) = when (i) {
        0 -> light.color to link
        1 -> Colors.hex("#ff7a1c") to ab
        else -> Colors.hex("#ff3b3b") to stall
      }
      Kit.lamp(c, pen, r, color, if (i == 0) true else on, if (i == 0) on else true)
      val shown = L10n.upper(when (i) { 0 -> tr("LINK"); 2 -> tr("STALL"); else -> name })  // AB is the afterburner's own mark
      pen.fillPath(c, Pen.glyphsFit(shown, name, Fonts.rounded(900), 11f, r.centerX(), r.centerY() + 0.5f, slot = "STALL"), if (on) Colors.alpha(Color.BLACK, 0.72f) else Colors.alpha(Color.WHITE, 0.7f))
    }
  }

  private fun pill(at: P) = RectF(at.x - 30, at.y - 12, at.x + 30, at.y + 12)
  private fun paintPill(c: Canvas, pen: Pen, at: P, down: Boolean) {
    val closing = (selectCloses || selectDisconnects) && at == selectC  // red for DISCONNECT too, as on iPhone: the name is printed in the finish's ink
    // Before a game SELECT is SCAN QR: lime, lit from inside, a QR viewfinder in its cap.
    val lit = scanning && at == selectC
    val shape = Kit.rect(pill(at), 12f)
    Kit.rubber(c, pen, shape, if (closing) Colors.hex("#d93a3f") else if (lit) Kit.scanLime else theme.rubber, down, inWell = true)
    if (lit) Kit.scanCap(c, pen, at, 24f, 0f, down)
    if (closing) Kit.closeMark(c, pen, at, 5.5f, down)
  }
  override val scanPill: RectF get() = pill(selectC)

  /** LEVEL: a round key with a little horizon (wings over a line). */
  private fun paintLevel(c: Canvas, pen: Pen) {
    Kit.rubber(c, pen, Kit.circle(levelC.x, levelC.y, menuR), theme.rubber, levelDown, inWell = true)
    val ink = Colors.shade(theme.print, 0.25f)
    val wingsMark = Path().apply {
      moveTo(levelC.x - 11, levelC.y)
      lineTo(levelC.x - 4, levelC.y)
      moveTo(levelC.x + 4, levelC.y)
      lineTo(levelC.x + 11, levelC.y)
    }
    pen.stroke(c, wingsMark, ink, 2.4f)
    pen.fillPath(c, Kit.circle(levelC.x, levelC.y, 2.5f), ink)
  }

  private fun paintMenu(c: Canvas, pen: Pen) {
    Kit.rubber(c, pen, Kit.circle(menuC.x, menuC.y, menuR), theme.rubber, menuDown, inWell = true)
    Kit.gear(c, pen, menuC.x, menuC.y, menuR, Colors.shade(theme.print, 0.25f))
  }

  /** The square instrument plate, its screws and the bezel ring. */
  private fun paintPlate(c: Canvas, pen: Pen) {
    val p = Kit.rect(plate, 34f)
    // The plate shades the pods under it, never the screen.
    pen.drop(c, p, 0f, 10f, 16f, Colors.alpha(Color.BLACK, 0.7f), Path().apply { for (pod in bodyPaths.dropLast(1)) op(pod, Path.Op.UNION) })
    pen.linear(c, p, intArrayOf(Colors.hex("#2b2b31"), Colors.hex("#161619")), 0f, plate.top, 0f, plate.bottom)
    Kit.grain(c, pen, p, seed = 23, count = 1600, alpha = 0.05f)
    pen.inner(c, p, 0f, 3f, 3f, Colors.alpha(Color.WHITE, 0.18f))
    for ((dx, dy) in listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f)) {
      val sx = centre.x + dx * geometry.screwOffset
      val sy = centre.y + dy * geometry.screwOffset
      pen.radial(c, Kit.circle(sx, sy, 8f), intArrayOf(Colors.hex("#d8d9de"), Colors.hex("#6b6c74"), Colors.hex("#2c2d33")), sx - 2, sy - 2, 10f)
      pen.stroke(c, Path().apply { moveTo(sx - 5, sy - 5); lineTo(sx + 5, sy + 5) }, Colors.alpha(Color.BLACK, 0.6f), 2f)
    }
    val ring = Path().apply {
      addCircle(centre.x, centre.y, ball + 14, Path.Direction.CW)
      addCircle(centre.x, centre.y, ball, Path.Direction.CW)
      fillType = Path.FillType.EVEN_ODD
    }
    val box = RectF(centre.x - ball - 14, centre.y - ball - 14, centre.x + ball + 14, centre.y + ball + 14)
    pen.linear(c, ring, intArrayOf(Colors.shade(metalBase, 0.3f), Colors.shade(metalBase, -0.35f), Colors.shade(metalBase, 0.1f)), box.left, box.top, box.right, box.bottom, floatArrayOf(0f, 0.6f, 1f))
  }

  /** The ball: sky, ground, horizon, pitch ladder and the roll pointer (it turns with roll and slides with pitch). */
  private fun paintBall(c: Canvas, pen: Pen) {
    val span = (ball + 90 * 2.6f + 12) * 2
    val box = RectF(centre.x - span / 2, centre.y - span / 2, centre.x + span / 2, centre.y + span / 2)
    pen.linear(c, Path().apply { addRect(box.left, box.top, box.right, centre.y, Path.Direction.CW) }, intArrayOf(Colors.hex("#0d3a7a"), Colors.hex("#2f7fd6"), Colors.hex("#7ab8f0")), 0f, centre.y - ball * 1.6f, 0f, centre.y, floatArrayOf(0f, 0.75f, 1f))
    pen.linear(c, Path().apply { addRect(box.left, centre.y, box.right, box.bottom, Path.Direction.CW) }, intArrayOf(Colors.hex("#8a5a2e"), Colors.hex("#5c391a"), Colors.hex("#2e1c0c")), 0f, centre.y, 0f, centre.y + ball * 1.6f, floatArrayOf(0f, 0.3f, 1f))
    pen.fillPath(c, Path().apply { addRect(box.left, centre.y - 1.5f, box.right, centre.y + 1.5f, Path.Direction.CW) }, Color.WHITE)
    // Pitch ladder every 10 degrees (one degree is 2.6 units).
    for (step in listOf(-30, -20, -10, 10, 20, 30)) {
      val y = centre.y - step * 2.6f
      val w = if (step % 20 == 0) 74f else 44f
      pen.stroke(c, Path().apply { moveTo(centre.x - w / 2, y); lineTo(centre.x + w / 2, y) }, Colors.alpha(Color.WHITE, 0.9f), 2f)
      if (step % 20 == 0 || abs(step) == 10) {
        for (side in listOf(-1f, 1f)) pen.fillPath(c, Pen.glyphs("${abs(step)}", Fonts.rounded(800), 12f, centre.x + side * (w / 2 + 14), y), Colors.alpha(Color.WHITE, 0.85f))
      }
    }
    // Roll pointer at the top.
    val tipY = centre.y - ball + 18
    pen.fillPath(c, Path().apply { moveTo(centre.x, tipY); lineTo(centre.x - 9, tipY + 15); lineTo(centre.x + 9, tipY + 15); close() }, Color.WHITE)
  }

  /** Fixed marks over the ball: the roll scale, the aircraft symbol, and glass. */
  private fun paintGlass(c: Canvas, pen: Pen, fxOn: Boolean) {
    val ticks = Path()
    for (deg in listOf(-60, -45, -30, -20, -10, 0, 10, 20, 30, 45, 60)) {
      val a = Math.toRadians((deg - 90).toDouble())
      val r1 = ball - 2
      val r2 = r1 - if (deg % 30 == 0) 16 else 9
      ticks.moveTo(centre.x + cos(a).toFloat() * r1, centre.y + sin(a).toFloat() * r1)
      ticks.lineTo(centre.x + cos(a).toFloat() * r2, centre.y + sin(a).toFloat() * r2)
    }
    pen.stroke(c, ticks, Color.WHITE, 2.5f)
    // The aircraft: wings and a centre dot, in the accent colour.
    val wing = Path().apply {
      addRoundRect(RectF(centre.x - 86, centre.y - 4, centre.x - 34, centre.y + 4), 4f, 4f, Path.Direction.CW)
      addRoundRect(RectF(centre.x + 34, centre.y - 4, centre.x + 86, centre.y + 4), 4f, 4f, Path.Direction.CW)
      moveTo(centre.x - 34, centre.y)
      lineTo(centre.x - 16, centre.y + 16)
      lineTo(centre.x, centre.y)
      lineTo(centre.x + 16, centre.y + 16)
      lineTo(centre.x + 34, centre.y)
    }
    val outline = Path()
    Paint().apply { style = Paint.Style.STROKE; strokeWidth = 5f; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }.getFillPath(wing, outline)
    val symbol = Kit.union(outline, Path(wing).apply { close() })
    symbol.addCircle(centre.x, centre.y, 5f, Path.Direction.CW)
    pen.drop(c, symbol, 0f, 2f, 4f, Colors.alpha(Color.BLACK, 0.7f))
    pen.fillPath(c, symbol, accent)
    // Glass: inner shadow at the rim and a soft reflection.
    val window = Kit.circle(centre.x, centre.y, ball)
    pen.inner(c, window, 0f, 6f, 14f, Colors.alpha(Color.BLACK, 0.75f))
    val shine = Kit.oval(RectF(centre.x - ball * 0.75f, centre.y - ball * 0.92f, centre.x + ball * 0.75f, centre.y - ball * 0.12f))
    pen.linear(c, shine, intArrayOf(Colors.alpha(Color.WHITE, 0.2f), Colors.alpha(Color.WHITE, 0f)), centre.x, centre.y - ball * 0.92f, centre.x, centre.y - ball * 0.15f)
    if (fxOn) pen.stroke(c, Kit.circle(centre.x, centre.y, ball + 7), Colors.alpha(accent, 0.8f), 2.5f, accent, 10f)
  }

  private fun leverY(t: Double) = track.bottom - t.toFloat() * track.height()

  /** The stem, from the grip down to the slot's foot (cached in small steps of travel). */
  private fun paintStem(c: Canvas, pen: Pen, t: Double) {
    val y = leverY(t)
    Kit.metal(c, pen, Kit.rect(RectF(track.centerX() - 7, y, track.centerX() + 7, track.bottom + 10), 7f), metalBase, 90f)
  }

  /** The T-handle grip, drawn at idle and moved with the throttle. */
  private fun paintGrip(c: Canvas, pen: Pen, afterburner: Boolean) {
    val y = track.bottom
    val knob = RectF(track.centerX() - 62, y - 24, track.centerX() + 62, y + 24)
    val grip = Kit.rect(knob, 22f)
    pen.drop(c, grip, 0f, 8f, 10f, Colors.alpha(Color.BLACK, 0.65f))
    val rubber = if(theme.mixed)theme.stick else Colors.hex("#232229")
    pen.linear(c, grip, intArrayOf(Colors.shade(rubber, 1.2f), Colors.shade(rubber, 0.2f), Colors.shade(rubber, -0.3f)), 0f, knob.top, 0f, knob.bottom)
    for (k in 0 until 7) {
      val x = knob.left + 22 + k * 13.5f
      pen.fillPath(c, Path().apply { addRect(x, knob.top + 9, x + 4, knob.bottom - 9, Path.Direction.CW) }, Colors.alpha(Color.BLACK, 0.45f))
    }
    val stripe = Kit.rect(RectF(knob.left + 6, knob.centerY() - 3, knob.left + 20, knob.centerY() + 3), 3f)
    val ab = Colors.hex("#ff7a1c")
    if (afterburner) pen.fillGlow(c, stripe, ab, ab, 10f) else pen.fillPath(c, stripe, accent)
    pen.inner(c, grip, 0f, 3f, 3f, Colors.alpha(Color.WHITE, 0.25f))
    theme.stickRim?.let {pen.stroke(c,grip,it,2.5f)}
    if (afterburner) pen.drop(c, grip, 0f, 0f, 14f, Colors.alpha(ab, 0.9f))
  }

  /** FIRE's cap: red on the plain finishes, the finish's right-hand colour otherwise. */
  private val fireColor get() = if (none && !theme.mixed) Colors.hex("#d93a3f") else theme.buttons[1]
  private val fireInk get() = if (theme.mixed) theme.labels[1] else Color.WHITE
  private val customAction: FaceLegend? get() = FaceButtonLabels.flightAction(labelSet, faceLabels)
  private val flightAction: FaceLegend get() = customAction ?: FaceLegend.text(tr("FIRE"))
  private fun paintFire(c: Canvas, pen: Pen) =
    Kit.faceKey(c, pen, fireC.x, fireC.y, fireR, fireColor, flightAction, fireInk, fireDown, theme.controlFX == PadTheme.FX.NEON && !theme.mixed, theme.mixed, theme.buttonRims[1], legendsHidden, fitTo = if (customAction == null) "FIRE" else null)
  /** FIRE sends the bottom button, so with A (or Cross) at the bottom the home's play key is FIRE
   *  (in the player's language; the LCD's capsule widens to the word). */
  override val playKey: LCDKey? get() =
    if (labelSet.confirmsAtBottom) LCDKey(fireColor, fireInk, flightAction) else super.playKey

  private fun paintKey(c: Canvas, pen: Pen, i: Int) {
    val (center, index) = keys[i]
    val pos = colourPosition(index)
    Kit.faceKey(c, pen, center.x, center.y, keyR, theme.buttons[pos], legend(index), theme.labels[pos], keyDown[i], theme.controlFX == PadTheme.FX.NEON && !theme.mixed, theme.mixed, theme.buttonRims[pos], legendsHidden)
  }

  override fun paintBodyFittings(c: Canvas, pen: Pen) { paintPods(c,pen); paintDeck(c,pen) }
  override val bodyPaths get() = pods.mapIndexed { i, pod -> Kit.podPath(pod, i == 1, canvasW, hood) } + deckPath
  /** The instrument plate stands on the black screen as a body of its own. */
  override val glowSurface: String get() = "flight"
  override val glowPaths get() = bodyPaths + Kit.rect(plate, 34f)
  override val glowBodies get() = glowPaths

  override fun onDraw(c: Canvas) {
    super.onDraw(c)
    if (scale <= 0f) return
    drawScanRing(c)
    drawSprite(c, sprite("pods", RectF(0f, 0f, canvasW, canvasH), 0f) { cv, pen -> paintPods(cv, pen) })
    drawSprite(c, sprite("deck", RectF(0f, 0f, canvasW, canvasH), 0f) { cv, pen -> paintDeck(cv, pen) })
    drawSprite(c, sprite("plate", plate, 26f) { cv, pen -> paintPlate(cv, pen) })
    drawPressLight(c)
    // The ball and the glass over it are parts of their own (see ballPart, glassPart).
    val stall = instruments.stall
    val link = light != ControllerPad.Light.OFF
    val ab = throttle >= 0.9
    val stallOn = stall && blink
    drawSprite(c, sprite("lamps:$link:$ab:$stallOn:$light", hood, 12f, slot = "lamps", keep = 8) { cvs, pen -> paintLamps(cvs, pen, link, ab, stallOn) })
    drawSprite(c, sprite("level:$levelDown", RectF(levelC.x - 34, levelC.y - 26, levelC.x + 34, levelC.y + 36), 8f) { cvs, pen -> paintLevel(cvs, pen) })
    drawSprite(c, sprite("select:$selectDown", RectF(selectC.x - 40, selectC.y - 20, selectC.x + 40, selectC.y + 32), 8f) { cvs, pen -> paintPill(cvs, pen, selectC, selectDown) })
    drawSprite(c, sprite("start:$startDown", RectF(startC.x - 40, startC.y - 20, startC.x + 40, startC.y + 32), 8f) { cvs, pen -> paintPill(cvs, pen, startC, startDown) })
    drawSprite(c, sprite("menu:$menuDown", RectF(menuC.x - 34, menuC.y - 26, menuC.x + 34, menuC.y + 36), 8f) { cvs, pen -> paintMenu(cvs, pen) })
    // The lever: a stem cached in steps of travel, the grip moved with the throttle.
    val step = (throttle * 50).roundToInt() / 50.0
    drawSprite(c, sprite("stem:$step", RectF(track.centerX() - 7, track.top, track.centerX() + 7, track.bottom + 10), 8f, slot = "stem", keep = 12) { cvs, pen -> paintStem(cvs, pen, step) })
    drawSprite(c, sprite("grip:$ab", RectF(track.centerX() - 62, track.bottom - 24, track.centerX() + 62, track.bottom + 24), 24f) { cvs, pen -> paintGrip(cvs, pen, ab) }, dy = (leverY(throttle) - track.bottom) * scale)
    drawSprite(c, sprite("fire:$fireDown", RectF(fireC.x - fireR, fireC.y - fireR, fireC.x + fireR, fireC.y + fireR), 30f) { cvs, pen -> paintFire(cvs, pen) })
    for (i in 0..2) {
      val center = keys[i].first
      drawSprite(c, sprite("key:$i:${keyDown[i]}", RectF(center.x - keyR, center.y - keyR, center.x + keyR, center.y + keyR), 16f) { cvs, pen -> paintKey(cvs, pen, i) })
    }
    if (light == ControllerPad.Light.BUSY || stall) postInvalidateDelayed(120)
  }

  /** The window (a circle, so its outline clips) and the ball inside it, centred on the instrument. */
  override fun layoutParts() {
    val c = view(centre)
    val r = ball * scale
    val size = (2 * r).toInt()
    val wl = (c[0] - size / 2f).toInt()
    val wt = (c[1] - size / 2f).toInt()
    place(ballWindow, wl, wt, size, size)
    val span = ((ball + 90 * 2.6f + 12) * 2 * scale).toInt()
    place(ballPart, (c[0] - wl - span / 2f).toInt(), (c[1] - wt - span / 2f).toInt(), span, span)
    ballPart.pivotX = c[0] - wl - ballPart.left
    ballPart.pivotY = c[1] - wt - ballPart.top
    val g = RectF(plate).apply { inset(-4f, -4f) }.also { mapping.mapRect(it) }
    place(glassPart, g.left.toInt(), g.top.toInt(), g.width().toInt() + 1, g.height().toInt() + 1)
    applyAttitude()
  }

  /** Rolls the ball about the instrument's centre and slides it along its own vertical (pitch). */
  private fun applyAttitude() {
    val attitude = instruments.displayAttitude(roll, pitch)
    val degrees = -attitude.roll
    val lift = -attitude.pitch * 2.6 * scale
    val a = Math.toRadians(degrees)
    ballPart.rotation = degrees.toFloat()
    ballPart.translationX = (lift * sin(a)).toFloat()
    ballPart.translationY = (-lift * cos(a)).toFloat()
  }
  override fun instrumentsChanged() { applyAttitude() }

  // Attitude

  override fun motion(g: DeviceGravity, time: Double) {
    if (!settings.tiltFlight || held != null) return
    val r = Motion.screenAngle(g) ?: return loseMotion()
    val p = Motion.faceUpAngle(g)
    last = r to p
    // Roll is measured from the horizon; the pitch hold is taken once (the first flying hold after
    // launch) and by LEVEL, and kept across screens and modes. The stick rests until then.
    val cal = MotionSettings.flightLevel ?: run {
      val hold = flyingHold.settle(Motion.wrapDegrees(r - level), p, time)
      if (hold == null) {
        if (roll != 0.0 || pitch != 0.0) { tiltRoll = 0.0; tiltPitch = 0.0; roll = 0.0; pitch = 0.0; update() }
        return
      }
      (0.0 to hold).also { MotionSettings.flightLevel = it }
    }
    if (filterLevel != settings.smoothing) {
      filterLevel = settings.smoothing
      rollFilter = settings.filter()
      pitchFilter = settings.filter()
    }
    val range = settings.flightRange
    var rollDegrees = Motion.wrapDegrees(r - level - cal.first)
    var pitchDegrees = p - cal.second
    rollFilter?.let { rollDegrees = it.filter(rollDegrees, time) }
    pitchFilter?.let { pitchDegrees = it.filter(pitchDegrees, time) }
    tiltRoll = (rollDegrees / range).coerceIn(-1.0, 1.0)
    val forward = pitchDegrees / (range * 0.875)
    tiltPitch = (if (settings.invertPitch) forward else -forward).coerceIn(-1.0, 1.0)
    // Flying by tilt, the instrument ignores touches, so tilt is never held up by a thumb.
    roll = tiltRoll
    pitch = tiltPitch
    update(redraw = false)
  }

  override fun loseMotion() {
    if (last == null) return
    last = null; rollFilter = settings.filter(); pitchFilter = settings.filter(); flyingHold.reset()
    tiltRoll = 0.0; tiltPitch = 0.0
    if (held == null) { roll = 0.0; pitch = 0.0; update() }
  }
  override fun recenter() {
    if (settings.tiltFlight) last?.let { (r, p) -> MotionSettings.flightLevel = Motion.centreOffset(r, level) to p }
    rollFilter = settings.filter()
    pitchFilter = settings.filter()
    tiltRoll = 0.0
    tiltPitch = 0.0
    roll = 0.0
    pitch = 0.0
    haptics.play(Haptics.Kind.SUCCESS)
    screen.say(tr("Level"), 1.0)
    update()
  }

  internal fun restoreThrottle(value: Double) { throttle = value.coerceIn(0.0,1.0); update() }
  override fun reset() {
    fireDown = false
    keyDown.fill(false)
    levelDown = false
    menuDown = false
    selectDown = false
    startDown = false
    held = null
    targets.clear()
    roll = 0.0; pitch = 0.0; tiltRoll = 0.0; tiltPitch = 0.0; last = null; rollFilter = settings.filter(); pitchFilter = settings.filter()
    update()
  }

  /**
   * Shows and sends the state. Attitude alone (tilt, an instrument drag) passes redraw = false: it
   * only moves the ball and updates the LCD gauges; keys, throttle and lamps redraw the surface.
   */
  private fun update(redraw: Boolean = true) {
    fun q(v: Double) = Math.round(v * 20) / 20.0
    screen.gauges = listOf(LCDScreen.Gauge(tr("ROLL"), q(roll), true), LCDScreen.Gauge(tr("PTCH"), q(-pitch), true), LCDScreen.Gauge(tr("THR"), q(throttle)))
    screen.gaugeTag = if (throttle >= 0.9) "AB" else if (settings.tiltFlight && last != null) tr("TILT") else tr("DRAG")
    applyAttitude()
    if (redraw) redraw()
    emit()
  }

  private fun emit() {
    val c = Controls()
    c.axes[0] = roll
    c.axes[1] = pitch
    c.axes[3] = -throttle // Full throttle is the right stick pushed up.
    c.buttons[7] = if (settings.triggerThrottle) throttle else 0.0
    c.buttons[0] = if (fireDown) 1.0 else 0.0
    keys.forEachIndexed { i, k -> c.buttons[k.second] = if (keyDown[i]) 1.0 else 0.0 }
    c.buttons[8] = if (selectDown) 1.0 else 0.0
    c.buttons[9] = if (startDown) 1.0 else 0.0
    c.at = inputAt
    onInput(c)
  }

  // Touch

  private val dashHits get() = geometry.dashHits(44 * resources.displayMetrics.density / scale)
  private fun target(p: P): Target? {
    if (hypot(p.x - fireC.x, p.y - fireC.y) < fireR + 18) return Target.Fire
    keys.forEachIndexed { i, k -> if (hypot(p.x - k.first.x, p.y - k.first.y) < keyR + 14) return Target.Key(i) }
    if (dashHits[3].contains(p)) return Target.Level
    if (dashHits[0].contains(p)) return Target.Menu
    if (dashHits[1].contains(p)) return Target.Select
    if (dashHits[2].contains(p)) return Target.Start
    if (RectF(track.left - 90, track.top - 50, track.left + 140, track.bottom + 50).contains(p.x, p.y)) return Target.Throttle
    if ((!settings.tiltFlight || last == null) && hypot(p.x - centre.x, p.y - centre.y) < ball + 16) return Target.Instrument
    return null
  }

  private fun setThrottle(y: Float) {
    val v = ((track.bottom - y) / track.height()).coerceIn(0f, 1f).toDouble()
    val step = (v*10 + if (v*10 < lastStep) .15 else 0.0).toInt()
    if (lastStep < 9 && step >= 9) haptics.play(Haptics.Kind.EDGE)
    else if (step != lastStep) haptics.tick()
    lastStep = step
    throttle = v
  }

  override fun touchDown(id: Int, p: P) {
    val t = target(p) ?: return
    if (targets.containsValue(t)) return
    targets[id] = t
    when (t) {
      Target.Fire -> { fireDown = true; PressFeedback.press(context, Haptics.Kind.BUTTON); pixelBurst(fireC,if(theme.controlFX==PadTheme.FX.NONE)Colors.hex("#d93a3f") else theme.buttons[1]) }
      is Target.Key -> { keyDown[t.i] = true; PressFeedback.press(context, Haptics.Kind.BUTTON); pixelBurst(keys[t.i].first,theme.buttons[colourPosition(keys[t.i].second)]) }
      Target.Level -> { levelDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      Target.Menu -> { menuDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      Target.Select -> { selectDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      Target.Start -> { startDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      Target.Throttle -> setThrottle(p.y)
      Target.Instrument -> held = Held(id, p)
    }
    update()
  }

  override fun touchMove(id: Int, p: P) {
    when (targets[id] ?: return) {
      Target.Throttle -> setThrottle(p.y)
      Target.Instrument -> {
        val h = held?.takeIf { it.id == id } ?: return
        val half = ball * 0.9f
        roll = ((p.x - h.start.x) / half).toDouble().coerceIn(-1.0, 1.0)
        pitch = ((p.y - h.start.y) / half * if (settings.invertPitch) -1 else 1).toDouble().coerceIn(-1.0, 1.0)
        return update(redraw = false)
      }
      else -> return
    }
    update()
  }

  override fun touchUp(id: Int, p: P, cancelled: Boolean) {
    when (val t = targets.remove(id) ?: return) {
      Target.Fire -> { fireDown = false; haptics.play(Haptics.Kind.RELEASE) }
      is Target.Key -> { keyDown[t.i] = false; haptics.play(Haptics.Kind.RELEASE) }
      Target.Level -> { levelDown = false; if (!cancelled) recenter() }
      Target.Menu -> { menuDown = false; if (!cancelled) post { onMenu() } }
      Target.Select -> selectDown = false
      Target.Start -> startDown = false
      Target.Throttle -> {} // The lever stays where it was left.
      Target.Instrument -> if (held?.id == id) {
        held = null
        if (settings.tiltFlight) { roll = tiltRoll; pitch = tiltPitch } else { roll = 0.0; pitch = 0.0 }
      }
    }
    update()
  }

  override fun touchCancelAll() {
    for (id in targets.keys.toList()) touchUp(id, centre, cancelled = true)
  }

  private fun pulse(press: () -> Unit, release: () -> Unit) {
    press()
    update()
    postDelayed({ release(); update() }, 160)
  }

  override fun accessItems(): List<AccessItem> {
    val out = mutableListOf(AccessItem(customAction?.spokenName ?: tr("Fire"), "flight.fire", RectF(fireC.x - fireR, fireC.y - fireR, fireC.x + fireR, fireC.y + fireR)) { pulse({ fireDown = true; pixelBurst(fireC,if(theme.controlFX==PadTheme.FX.NONE)Colors.hex("#d93a3f") else theme.buttons[1]) }, { fireDown = false }) })
    keys.forEachIndexed { i, (center, index) ->
      out.add(AccessItem(legend(index).spokenName, "flight.button$index", RectF(center.x - keyR, center.y - keyR, center.x + keyR, center.y + keyR)) { pulse({ keyDown[i] = true; pixelBurst(center,theme.buttons[colourPosition(index)]) }, { keyDown[i] = false }) })
    }
    out.add(AccessItem(tr("Throttle {0}%", (throttle * 100).roundToInt()), "flight.throttle", track) {
      throttle = if (throttle < 0.5) 1.0 else 0.0
      update()
    })
    out.add(AccessItem(tr("Level"), "flight.level", dashHits[3].rect()) { recenter() })
    out.add(AccessItem(if (selectDisconnects) tr("Disconnect") else if (selectCloses) tr("Close practice") else if (scanning) tr("Scan QR code") else tr("Select"), "flight.select", dashHits[1].rect()) { pulse({ selectDown = true }, { selectDown = false }) })
    out.add(AccessItem(if (scansOnSelect) tr("Enter code") else tr("Start"), "flight.start", dashHits[2].rect()) { pulse({ startDown = true }, { startDown = false }) })
    out.add(AccessItem(tr("Menu"), "controller.options", dashHits[0].rect()) { onMenu() })
    return out
  }

  /** Shows a state without touching (screenshots): roll and pitch -1..1, throttle 0..1, pressed keys by standard index. */
  fun pose(rollValue: Double, pitchValue: Double, throttleValue: Double, pressed: List<Int> = emptyList()) {
    roll = rollValue.coerceIn(-1.0, 1.0)
    pitch = pitchValue.coerceIn(-1.0, 1.0)
    tiltRoll = roll
    tiltPitch = pitch
    throttle = throttleValue.coerceIn(0.0, 1.0)
    fireDown = 0 in pressed
    keys.forEachIndexed { i, k -> keyDown[i] = k.second in pressed }
    selectDown = 8 in pressed
    startDown = 9 in pressed
    menuDown = 16 in pressed
    levelDown = 10 in pressed
    update()
  }
}
