package controller.plus

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** The instrument's own drawing sizes: the plate's side, the ball's radius, the screws' distance from
 *  the middle and the side of the turning ball's picture (90 degrees of 2.6 units each way). */
private const val PLATE = 300f
private const val BALL = 132f
private const val SCREW = 124f
private const val BALL_SPAN = (BALL + 90 * 2.6f + 12) * 2

/**
 * The phone as a flight stick (a port of the iOS FlightView): a whole gamepad with an attitude
 * instrument in its middle. The throttle stands at the left edge and stays where it is left;
 * pulled below zero it brakes and springs back ([FlightLever]). A D-pad lies where the left thumb
 * rests, the guarded FIRE button with B X Y under the right one, L and R at the ends of the
 * glareshield under the index fingers. Tilt the phone to roll (from the horizon) and pitch (from
 * the hold taken at launch or by LEVEL), or turn flying to Drag and drag the instrument. The game
 * sees a standard controller: the left stick rolls and pitches, the right stick Y (and RT) is
 * throttle, LT brakes, A fires, Select and Start are themselves. A game can put one or two big buttons
 * of its own beside the throttle and under the right thumb instead ([cockpit]).
 */
class FlightSurface(context: Context) : DrawnSurface(context) {
  override val mode = ControllerMode.FLIGHT

  // Bounded glareshield and consoles, with the throttle's well by the edge.
  private val well get() = geometry.well.rect()
  private val track get() = geometry.track
  private val cross get() = geometry.cross
  private val arm get() = geometry.arm
  /** L and R, set into the ends of the glareshield. */
  private fun endRect(i: Int) = geometry.ends[i].rect()
  private val fireC get() = geometry.fire
  private val fireR = SurfaceLayout.FIRE_RADIUS
  private val keyR get() = geometry.keyR
  private val keys get() = geometry.keys
  private val plateSize get() = geometry.plateSize
  private val centre get() = geometry.instrument
  private val ball get() = plateSize * 0.44f
  private val plate get() = geometry.plate.rect()
  /** The instrument is drawn for a plate of 300. On a smaller one its ring, screws, ladder and
   *  aircraft shrink with it, so nothing stands over the edge. */
  private val plateScale get() = geometry.plateScale
  private val platePath get() = Kit.rect(plate, 34f * plateScale)
  /** A pen for a plate of 300 around the instrument's centre. The pen turns design units into pixels
   *  itself, so the pen shrinks and never the canvas. */
  private fun platePen(pen: Pen) = if (plateScale == 1f) pen
    else Pen(Matrix(pen.m).apply { preScale(plateScale, plateScale, centre.x, centre.y) }, pen.s * plateScale)
  private val hood get() = geometry.hood.rect()
  private val wings get() = geometry.wings.rect()
  private val pods get() = geometry.pods.map { it.rect() }
  private val bezelRect get() = geometry.bezel.rect()
  override val glass get() = geometry.handheld?.display?.glass?.rect() ?: RectF(bezelRect).apply { inset(10f, 8f) }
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
  private val lever = FlightLever()
  internal val throttle get() = lever.throttle
  private var fireDown = false
  private val keyDown = BooleanArray(3)
  private val endDown = BooleanArray(2)
  /** The D-pad directions held now (12 up, 13 down, 14 left, 15 right). */
  private var dirs = emptySet<Int>()
  private var levelDown = false
  private var menuDown = false
  private var selectDown = false
  private var startDown = false
  /** A finger is on the key that says DISCONNECT, START or SELECT: it leaves as it lifts, and the game gets no button. */
  private var leaveDown = false
  private class Held(val id: Int, val start: P)
  private var held: Held? = null
  private val holds = Holds()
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
      val span = BALL_SPAN * plateScale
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
    addEngineKey { startDown || leaveDown }
    addFireKey({ fireDown }) { flightAction }
    update()
  }

  // Colours
  private val none get() = theme.controlFX == PadTheme.FX.NONE
  private val accent get() = if (none) Colors.hex("#ff9f1c") else (theme.controlAccent.firstOrNull() ?: Colors.hex("#ff9f1c"))
  private val metalBase get() = if (none) Colors.hex("#c4c6cc") else if (theme.controlFX == PadTheme.FX.NEON) Colors.hex("#3a3b46") else Colors.mix(theme.bumper, Colors.hex("#c4c6cc"), 0.35f)

  // Painting

  private val deckPath get() = Kit.dashPath(hood, wings)

  override val edgeNames get() = listOf(EdgeName(L10n.upper(tr("THROTTLE")), "THROTTLE", 0.8f, geometry.namePlates[0]))
  private fun paintPods(c: Canvas, pen: Pen) {
    // The throttle's dark well, with its brake printed below zero.
    recess(c, pen, Kit.rect(RectF(well).apply { inset(-8f, -8f) }, 26f), Colors.hex("#1b1b20"), 1.3f)
    paintEdgeNames(c, pen)
    if (cockpit != null) {
      if (selectCloses && geometry.big.none { it.x > pods[1].left }) paintSpeaker(c, pen, pods[1])
      return paintBigWells(c, pen)
    }
    // The D-pad, the well around FIRE and the dish under B X Y.
    recess(c, pen, Kit.circle(cross.x, cross.y, geometry.dishR), theme.dpadRecess, 1f)
    paintKeyWell(c, pen, fireC, CockpitPaint.FLIGHT_FIRE)
    recess(c, pen, Kit.rect(geometry.dish.rect(), geometry.dishRadius), theme.dish, 0.8f)
  }

  /** A small game without a key under the right thumb shows the handheld's loudspeaker there. */
  private fun paintSpeaker(c: Canvas, pen: Pen, pod: RectF) {
    val step = 15f; val middle = (pod.top + 86 + pod.bottom) / 2
    for ((row, count) in intArrayOf(3, 5, 7, 7, 7, 5, 3).withIndex()) for (i in 0 until count)
      recess(c, pen, Kit.circle(pod.centerX() + (i - (count - 1) / 2f) * step, middle + (row - 3) * step, 3.6f), Colors.hex("#17161c"), .35f)
  }

  private fun paintDeck(c: Canvas, pen: Pen) {
    val bezel = Kit.rect(bezelRect, 16f)
    pen.linear(c, bezel, intArrayOf(Colors.shade(theme.bezel, 0.25f), theme.bezel, Colors.shade(theme.bezel, -0.25f)), 0f, bezelRect.top, 0f, bezelRect.bottom, floatArrayOf(0f, 0.4f, 1f))
    pen.inner(c, bezel, 0f, 3f, 4f, Colors.alpha(Color.BLACK, 0.6f))
    val g = Kit.rect(glass, 6f)
    pen.fillPath(c, g, theme.lcdBack)
    pen.inner(c, g, 0f, 2f, 4f, Colors.alpha(Color.BLACK, 0.55f))
    if (selectCloses) return paintPracticeRow(c, pen)
    if (cockpit != null) {
      paintEngineWell(c, pen)
      return paintDashKeys(c, pen, emptyList(), listOf(menuC, levelC), menuR, listOf("MENU" to P(menuC.x, menuC.y + 32), "LEVEL" to P(levelC.x, levelC.y + 32)))
    }
    // The small keys' wells and names: pill names 30 below the key's centre, round keys' 32.
    val names = listOf(Triple(if (selectDisconnects) "DISCONNECT" else if (selectCloses) "BACK" else if (scanning) "SCAN QR" else "SELECT", selectC, 30f), Triple(if (scansOnSelect) "ENTER CODE" else "START", startC, 30f), Triple("MENU", menuC, 32f), Triple("LEVEL", levelC, 32f))
    paintDashKeys(c, pen, listOf(selectC, startC), listOf(menuC, levelC), menuR, names.map { (word, at, dy) -> word to P(at.x, at.y + dy) })
    for (i in 0..1) recess(c, pen, Kit.rect(endRect(i).apply { inset(-4f, -4f) }, 19f), Colors.shade(theme.dpadRecess, -0.1f), 0.8f)
  }

  /** Warning lamps on the glareshield: LINK (connection), MAX (full throttle), STALL. */
  private fun paintLamps(c: Canvas, pen: Pen, link: Boolean, full: Boolean, stall: Boolean) {
    val names = listOf("LINK", "MAX", "STALL")
    val w = 70f
    val gap = 12f
    val x0 = hood.centerX() - (w * 3 + gap * 2) / 2
    names.forEachIndexed { i, name ->
      val r = RectF(x0 + i * (w + gap), hood.top + 6, x0 + i * (w + gap) + w, hood.top + 24)
      val (color, on) = when (i) {
        0 -> light.color to link
        1 -> Colors.hex("#ff7a1c") to full
        else -> Colors.hex("#ff3b3b") to stall
      }
      Kit.lamp(c, pen, r, color, on, true)
      val shown = L10n.upper(when (i) { 0 -> tr("LINK"); 2 -> tr("STALL"); else -> name })  // MAX is the same mark in every language, as on iPhone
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
    if (closing) Kit.leaveMark(c, pen, at, 7f, selectDisconnects, down)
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
  private fun paintPlate(c: Canvas, full: Pen) {
    // The plate shades the pods under it, never the screen.
    full.drop(c, platePath, 0f, 10f, 16f, Colors.alpha(Color.BLACK, 0.7f), Path().apply { for (pod in bodyPaths.dropLast(1)) op(pod, Path.Op.UNION) })
    val pen = platePen(full)
    val plate = RectF(centre.x - PLATE / 2, centre.y - PLATE / 2, centre.x + PLATE / 2, centre.y + PLATE / 2)
    val p = Kit.rect(plate, 34f)
    pen.linear(c, p, intArrayOf(Colors.hex("#2b2b31"), Colors.hex("#161619")), 0f, plate.top, 0f, plate.bottom)
    Kit.grain(c, pen, p, seed = 23, count = 1600, alpha = 0.05f)
    pen.inner(c, p, 0f, 3f, 3f, Colors.alpha(Color.WHITE, 0.18f))
    for ((dx, dy) in listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f)) {
      val sx = centre.x + dx * SCREW
      val sy = centre.y + dy * SCREW
      pen.radial(c, Kit.circle(sx, sy, 8f), intArrayOf(Colors.hex("#d8d9de"), Colors.hex("#6b6c74"), Colors.hex("#2c2d33")), sx - 2, sy - 2, 10f)
      pen.stroke(c, Path().apply { moveTo(sx - 5, sy - 5); lineTo(sx + 5, sy + 5) }, Colors.alpha(Color.BLACK, 0.6f), 2f)
    }
    val ring = Path().apply {
      addCircle(centre.x, centre.y, BALL + 14, Path.Direction.CW)
      addCircle(centre.x, centre.y, BALL, Path.Direction.CW)
      fillType = Path.FillType.EVEN_ODD
    }
    val box = RectF(centre.x - BALL - 14, centre.y - BALL - 14, centre.x + BALL + 14, centre.y + BALL + 14)
    pen.linear(c, ring, intArrayOf(Colors.shade(metalBase, 0.3f), Colors.shade(metalBase, -0.35f), Colors.shade(metalBase, 0.1f)), box.left, box.top, box.right, box.bottom, floatArrayOf(0f, 0.6f, 1f))
  }

  /** The ball: sky, ground, horizon, pitch ladder and the roll pointer (it turns with roll and slides with pitch). */
  private fun paintBall(c: Canvas, full: Pen) {
    val pen = platePen(full)
    val span = BALL_SPAN
    val box = RectF(centre.x - span / 2, centre.y - span / 2, centre.x + span / 2, centre.y + span / 2)
    pen.linear(c, Path().apply { addRect(box.left, box.top, box.right, centre.y, Path.Direction.CW) }, intArrayOf(Colors.hex("#0d3a7a"), Colors.hex("#2f7fd6"), Colors.hex("#7ab8f0")), 0f, centre.y - BALL * 1.6f, 0f, centre.y, floatArrayOf(0f, 0.75f, 1f))
    pen.linear(c, Path().apply { addRect(box.left, centre.y, box.right, box.bottom, Path.Direction.CW) }, intArrayOf(Colors.hex("#8a5a2e"), Colors.hex("#5c391a"), Colors.hex("#2e1c0c")), 0f, centre.y, 0f, centre.y + BALL * 1.6f, floatArrayOf(0f, 0.3f, 1f))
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
    val tipY = centre.y - BALL + 18
    pen.fillPath(c, Path().apply { moveTo(centre.x, tipY); lineTo(centre.x - 9, tipY + 15); lineTo(centre.x + 9, tipY + 15); close() }, Color.WHITE)
  }

  /** Fixed marks over the ball: the roll scale, the aircraft symbol, and glass. */
  private fun paintGlass(c: Canvas, full: Pen, fxOn: Boolean) {
    val pen = platePen(full)
    val ticks = Path()
    for (deg in listOf(-60, -45, -30, -20, -10, 0, 10, 20, 30, 45, 60)) {
      val a = Math.toRadians((deg - 90).toDouble())
      val r1 = BALL - 2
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
    val symbol = Kit.union(Kit.union(outline, Path(wing).apply { close() }), Kit.circle(centre.x, centre.y, 5f))
    pen.drop(c, symbol, 0f, 2f, 4f, Colors.alpha(Color.BLACK, 0.7f))
    pen.fillPath(c, symbol, accent)
    // Glass: inner shadow at the rim and a soft reflection.
    val window = Kit.circle(centre.x, centre.y, BALL)
    pen.inner(c, window, 0f, 6f, 14f, Colors.alpha(Color.BLACK, 0.75f))
    val shine = Kit.oval(RectF(centre.x - BALL * 0.75f, centre.y - BALL * 0.92f, centre.x + BALL * 0.75f, centre.y - BALL * 0.12f))
    pen.linear(c, shine, intArrayOf(Colors.alpha(Color.WHITE, 0.2f), Colors.alpha(Color.WHITE, 0f)), centre.x, centre.y - BALL * 0.92f, centre.x, centre.y - BALL * 0.15f)
    if (fxOn) pen.stroke(c, Kit.circle(centre.x, centre.y, BALL + 7), Colors.alpha(accent, 0.8f), 2.5f, accent, 10f)
  }

  /** Left and right beside L and R: where the rudder goes in most flying games. */
  private fun paintEnd(c: Canvas, pen: Pen, i: Int) = Kit.endKey(c, pen, endRect(i), i == 0, endDown[i], theme, offersPractice && i == 1) { ink, at ->
    pen.fillPath(c, Kit.triangle(P(at.x + if (i == 0) -11 else 11, at.y), if (i == 0) 180f else 0f, 11f), ink)
  }

  /** The lever's way: lit from zero up to the lever, with the brake below zero. */
  private fun paintLeverWay(c: Canvas, pen: Pen, level: Float, braking: Boolean) {
    Kit.chevrons(c, pen, RectF(well.left, track.top - 20, well.right, track.bottom), level, off = false, count = 7, top = Colors.hex("#ff7a1c"))
    pen.fillPath(c, Path().apply { addRect(well.left, track.bottom + 24, well.right, track.bottom + 26, Path.Direction.CW) }, if (none) Colors.alpha(Color.WHITE, 0.35f) else Colors.alpha(accent, 0.5f))
    val word = Pen.glyphs(L10n.upper(tr("BRAKE")), Fonts.rounded(800), 13f, 0f, 0f, 0.8f).also { path ->
      val k = Pen.shrinkToFit(Kit.box(path).width(), 1f, well.width() - 10, 1f)
      path.transform(android.graphics.Matrix().apply { setScale(k, k); postTranslate(well.centerX(), track.bottom + 47) })
    }
    val red = Colors.hex("#ff6b6b")
    if (braking) pen.fillGlow(c, word, red, Colors.hex("#ff4d4d"), 8f) else pen.fillPath(c, word, Colors.alpha(red, 0.75f))
  }

  /** The lever's grip, drawn at zero and moved with the throttle. */
  private fun paintGrip(c: Canvas, pen: Pen, full: Boolean, touched: Boolean) {
    val y = track.bottom
    val knob = RectF(well.centerX() - 44, y - 24, well.centerX() + 44, y + 24)
    val grip = Kit.rect(knob, 20f)
    pen.drop(c, grip, 0f, 8f, 10f, Colors.alpha(Color.BLACK, 0.7f))
    val rubber = if(theme.mixed)theme.stick else Colors.hex("#35343d")
    pen.linear(c, grip, intArrayOf(Colors.shade(rubber, 1.1f), Colors.shade(rubber, 0.2f), Colors.shade(rubber, -0.3f)), 0f, knob.top, 0f, knob.bottom)
    for (k in 0 until 5) {
      val x = knob.centerX() - 28 + k * 13
      pen.fillPath(c, Path().apply { addRect(x, knob.top + 10, x + 4, knob.bottom - 10, Path.Direction.CW) }, Colors.alpha(Color.BLACK, 0.45f))
    }
    val warm = Colors.hex("#ff7a1c")
    for (x in listOf(knob.left + 7, knob.right - 13)) {
      val dot = Kit.rect(RectF(x, knob.centerY() - 3, x + 6, knob.centerY() + 3), 3f)
      if (full) pen.fillGlow(c, dot, warm, warm, 10f) else pen.fillPath(c, dot, accent)
    }
    pen.inner(c, grip, 0f, 3f, 3f, Colors.alpha(Color.WHITE, 0.25f))
    theme.stickRim?.let {pen.stroke(c,grip,it,2.5f)}
    if (touched) Kit.heldLight(c, pen, grip, rubber)
  }

  private val customAction: FaceLegend? get() = FaceButtonLabels.flightAction(labelSet, faceLabels)
  private val flightAction: FaceLegend get() = customAction ?: FaceLegend.text(tr("FIRE"))
  /** FIRE sends the bottom button, so with A (or Cross) at the bottom the home's play key is FIRE
   *  (in the player's language; the LCD's capsule widens to the word). */
  override val playKey: LCDKey? get() =
    if (labelSet.confirmsAtBottom) LCDKey(Colors.hex("#b91d27"), Color.WHITE, flightAction) else super.playKey

  private fun paintKey(c: Canvas, pen: Pen, i: Int) {
    val (center, index) = keys[i]
    val pos = colourPosition(index)
    Kit.faceKey(c, pen, center.x, center.y, keyR, theme.buttons[pos], legend(index), theme.labels[pos], keyDown[i], theme.controlFX == PadTheme.FX.NEON && !theme.mixed, theme.mixed, theme.buttonRims[pos], legendsHidden)
  }

  override fun paintBodyFittings(c: Canvas, pen: Pen) { paintPods(c,pen); paintDeck(c,pen) }
  override val bodyPaths get() = if (selectCloses) practiceShells() else pods.mapIndexed { i, pod -> Kit.podPath(pod, i == 1, canvasW, hood) } + deckPath
  /** The instrument plate stands on the black screen as a body of its own. */
  override val glowSurface: String get() = "flight"
  override val glowPaths get() = bodyPaths + platePath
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
    val full = throttle >= 0.9
    val stallOn = stall && blink
    if (!selectCloses) drawSprite(c, sprite("lamps:$link:$full:$stallOn:$light", hood, 12f, slot = "lamps", keep = 8) { cvs, pen -> paintLamps(cvs, pen, link, full, stallOn) })
    drawSprite(c, sprite("level:$levelDown", RectF(levelC.x - 34, levelC.y - 26, levelC.x + 34, levelC.y + 36), 8f) { cvs, pen -> paintLevel(cvs, pen) })
    if (selectCloses) drawPracticeRow(c, startDown, selectDown)
    else if (cockpit == null) {
      val down = selectDown || leaveDown
      drawSprite(c, sprite("select:$down", RectF(selectC.x - 40, selectC.y - 20, selectC.x + 40, selectC.y + 32), 8f) { cvs, pen -> paintPill(cvs, pen, selectC, down) })
      drawSprite(c, sprite("start:$startDown", RectF(startC.x - 40, startC.y - 20, startC.x + 40, startC.y + 32), 8f) { cvs, pen -> paintPill(cvs, pen, startC, startDown) })
    }
    drawSprite(c, sprite("menu:$menuDown", RectF(menuC.x - 34, menuC.y - 26, menuC.x + 34, menuC.y + 36), 8f) { cvs, pen -> paintMenu(cvs, pen) })
    for (i in geometry.ends.indices) drawSprite(c, sprite("end:$i:${endDown[i]}:$offersPractice", endRect(i), 14f) { cvs, pen -> paintEnd(cvs, pen, i) })
    if (cockpit == null) drawSprite(c, sprite("dpad:${dirs.sorted()}", RectF(cross.x - arm, cross.y - arm, cross.x + arm, cross.y + arm), 16f) { cvs, pen -> Kit.cross(cvs, pen, cross, arm, theme, dirs) })
    // The lever: its lit way in steps of a chevron, the grip moved with the throttle.
    val lit = (throttle * 7 + 0.5).toInt() / 7f
    val braking = lever.brake > 0
    val touched = SurfaceTarget.Throttle in holds
    drawSprite(c, sprite("way:$lit:$braking", well, 10f, slot = "way", keep = 9) { cvs, pen -> paintLeverWay(cvs, pen, lit, braking) })
    drawSprite(c, sprite("grip:$full:$touched", RectF(well.centerX() - 44, track.bottom - 24, well.centerX() + 44, track.bottom + 24), 24f) { cvs, pen -> paintGrip(cvs, pen, full, touched) }, dy = (lever.y(track) - track.bottom) * scale)
    for (i in keys.indices) {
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
    val span = (BALL_SPAN * plateScale * scale).toInt()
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
    val lift = -attitude.pitch * 2.6 * plateScale * scale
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

  internal fun restoreThrottle(value: Double) { lever.restore(value); update() }
  /** The state again, after the game got a neutral controller in between. */
  internal fun resend() = update()
  /** No key is down and no finger holds anything. */
  private fun clearKeys() {
    fireDown = false
    keyDown.fill(false)
    bigDown.clear()
    levelDown = false
    menuDown = false
    selectDown = false
    startDown = false
    leaveDown = false
    // The brake springs back; the lever itself stays where the player left it.
    lever.release()
    endDown.fill(false)
    dirs = emptySet()
    held = null
    holds.clear()
  }
  override fun letGo() {
    if (held != null) { roll = if (settings.tiltFlight) tiltRoll else 0.0; pitch = if (settings.tiltFlight) tiltPitch else 0.0 }
    clearKeys()
    update()
  }
  override fun reset() {
    clearKeys()
    roll = 0.0; pitch = 0.0; tiltRoll = 0.0; tiltPitch = 0.0; last = null; rollFilter = settings.filter(); pitchFilter = settings.filter()
    update()
  }

  /**
   * Shows and sends the state. Attitude alone (tilt, an instrument drag) passes redraw = false: it
   * only moves the ball; keys, throttle and lamps redraw the surface. The instrument shows the
   * attitude and the lever shows the throttle: the glass is the game's.
   */
  private fun update(redraw: Boolean = true) {
    applyAttitude()
    if (redraw) redraw()
    emit()
  }

  private fun emit() {
    val c = inputSample()
    c.axes[0] = roll
    c.axes[1] = pitch
    c.axes[3] = -throttle // Full throttle is the right stick pushed up.
    c.buttons[7] = if (settings.triggerThrottle) throttle else 0.0
    c.buttons[6] = lever.brake
    c.buttons[0] = if (fireDown) 1.0 else 0.0
    keys.forEachIndexed { i, k -> c.buttons[k.second] = if (keyDown[i]) 1.0 else 0.0 }
    c.buttons[4] = if (endDown[0]) 1.0 else 0.0
    c.buttons[5] = if (endDown[1]) 1.0 else 0.0
    for (i in dirs) c.buttons[i] = 1.0
    c.buttons[8] = if (selectDown) 1.0 else 0.0
    c.buttons[9] = if (startDown) 1.0 else 0.0
    if (bigDown.isNotEmpty()) {
      val big = geometry.big
      for (i in big.indices) if (i in bigDown) c.buttons[big[i].button.index] = 1.0
    }
    c.at = inputAt
    onInput(c)
  }

  // Touch

  private val dashHits get() = geometry.dashHits(44 * resources.displayMetrics.density / scale)
  private fun target(p: P): SurfaceTarget? = geometry.target(p, dashHits, gone = selectDisconnects) {
    // Flying by tilt, the instrument ignores touches, so tilt is never held up by a thumb.
    if ((selectCloses || !settings.tiltFlight || last == null) && hypot(it.x - centre.x, it.y - centre.y) < ball + 16) SurfaceTarget.Instrument else null
  }

  private fun setThrottle(y: Float) {
    val braked = lever.brake > 0
    lever.move(y, track)
    val v = throttle
    val step = (v*10 + if (v*10 < lastStep) .15 else 0.0).toInt()
    if (lastStep < 9 && step >= 9) haptics.play(Haptics.Kind.EDGE)
    else if (step != lastStep) haptics.tick()
    lastStep = step
    // Into the brake below zero, and out of it.
    if (lever.brake > 0 != braked) haptics.play(Haptics.Kind.EDGE)
  }
  private fun burstEnd(i: Int) = endRect(i).let { pixelBurst(P(it.centerX(), it.centerY()), theme.controlAccent.firstOrNull() ?: Color.WHITE) }
  private fun steerCross(p: P) {
    val next = geometry.directions(p)
    if (next == dirs) return
    if ((next - dirs).isNotEmpty()) PressFeedback.press(context, Haptics.Kind.BUTTON)
    dirs = next
  }

  override fun touchDown(id: Int, p: P) { target(p)?.let { press(id, it, p) } }
  /** The lever is the left trigger below zero, and the right one while the throttle is sent as R2. */
  override fun draws(index: Int) = selectCloses && index == 8 || (if (cockpit == null) index in 0..9 else index == 6 || index == 7 || index == 9 || bigIndex(index) != null) && (index != 7 || settings.triggerThrottle)
  override fun printedName(index: Int) = when (index) { 6 -> tr("BRAKE"); 7 -> tr("THROTTLE"); else -> cockpit?.label(index) ?: if (index == 0) flightAction.shownName else super.printedName(index) }
  override fun pressKey(pointer: Int, index: Int) {
    val t = bigIndex(index)?.let { SurfaceTarget.Big(it) } ?: when (index) { 0 -> SurfaceTarget.Fire; 4, 5 -> SurfaceTarget.End(index - 4); 6, 7 -> SurfaceTarget.Throttle; 8 -> SurfaceTarget.Select; 9 -> SurfaceTarget.Start; else -> SurfaceTarget.Key(keys.indexOfFirst { it.second == index }) }
    if (t != SurfaceTarget.Throttle) return press(pointer, t, centre)
    if (!holds.down(pointer, t)) return
    lever.hold(braking = index == 6); haptics.play(Haptics.Kind.EDGE)
    update()
  }
  override fun press(id: Int, t: SurfaceTarget, p: P) {
    if (!holds.down(id, t)) return
    when (t) {
      is SurfaceTarget.Big -> pressBig(t.i)
      SurfaceTarget.Leave -> { leaveDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      SurfaceTarget.Fire -> { fireDown = true; PressFeedback.press(context, Haptics.Kind.BUTTON) }
      is SurfaceTarget.Key -> { keyDown[t.i] = true; PressFeedback.press(context, Haptics.Kind.BUTTON); pixelBurst(keys[t.i].first,theme.buttons[colourPosition(keys[t.i].second)]) }
      is SurfaceTarget.End -> { endDown[t.i] = true; PressFeedback.press(context, Haptics.Kind.SHOULDER); burstEnd(t.i) }
      SurfaceTarget.Cross -> steerCross(p)
      SurfaceTarget.Center -> { levelDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      SurfaceTarget.Menu -> { menuDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      SurfaceTarget.Select -> { selectDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      SurfaceTarget.Start -> { startDown = true; PressFeedback.press(context, Haptics.Kind.SMALL) }
      SurfaceTarget.Throttle -> setThrottle(p.y)
      SurfaceTarget.Instrument -> held = Held(id, p)
      SurfaceTarget.Brake, SurfaceTarget.Gas, SurfaceTarget.Hub, SurfaceTarget.Rim -> {} // The wheel's.
    }
    update()
  }

  override fun touchMove(id: Int, p: P) {
    when (holds[id] ?: return) {
      SurfaceTarget.Throttle -> setThrottle(p.y)
      SurfaceTarget.Cross -> steerCross(p)
      SurfaceTarget.Instrument -> {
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
    when (val t = holds.up(id) ?: return) {
      is SurfaceTarget.Big -> releaseBig(t.i)
      SurfaceTarget.Leave -> { leaveDown = false; if (!cancelled && target(p) == SurfaceTarget.Leave) post { onDisconnect() } }
      SurfaceTarget.Fire -> { fireDown = false; haptics.play(Haptics.Kind.RELEASE) }
      is SurfaceTarget.Key -> { keyDown[t.i] = false; haptics.play(Haptics.Kind.RELEASE) }
      is SurfaceTarget.End -> {
        endDown[t.i] = false
        if (!cancelled && t.i == 1 && offersPractice && target(p) == t) post { onPractice() }
      }
      SurfaceTarget.Cross -> dirs = emptySet()
      SurfaceTarget.Center -> { levelDown = false; if (!cancelled) recenter() }
      SurfaceTarget.Menu -> { menuDown = false; if (!cancelled) post { onMenu() } }
      SurfaceTarget.Select -> selectDown = false
      SurfaceTarget.Start -> startDown = false
      SurfaceTarget.Throttle -> lever.release() // The lever stays where it was left; the brake springs back.
      SurfaceTarget.Brake, SurfaceTarget.Gas, SurfaceTarget.Hub, SurfaceTarget.Rim -> {}
      SurfaceTarget.Instrument -> if (held?.id == id) {
        held = null
        if (settings.tiltFlight) { roll = tiltRoll; pitch = tiltPitch } else { roll = 0.0; pitch = 0.0 }
      }
    }
    update()
  }

  override fun touchCancelAll() {
    for (id in holds.ids) touchUp(id, centre, cancelled = true)
  }

  override fun accessItems(): List<AccessItem> {
    val out = bigItems("flight").toMutableList()
    if (cockpit == null) out.add(keyItem(customAction?.spokenName ?: tr("Fire"), "flight.fire", RectF(fireC.x - fireR, fireC.y - fireR, fireC.x + fireR, fireC.y + fireR), SurfaceTarget.Fire))
    keys.forEachIndexed { i, (center, index) ->
      out.add(keyItem(legend(index).spokenName, "flight.button$index", RectF(center.x - keyR, center.y - keyR, center.x + keyR, center.y + keyR), SurfaceTarget.Key(i)))
    }
    out.add(AccessItem(tr("Throttle {0}%", (throttle * 100).roundToInt()), "flight.throttle", well) {
      lever.restore(if (throttle < 0.5) 1.0 else 0.0)
      update()
    })
    if (cockpit == null) out.addAll(crossItems("flight.dpad"))
    for (i in geometry.ends.indices) out.add(endItem("flight", i, endRect(i)))
    out.add(AccessItem(tr("Level"), "flight.level", dashHits[3].rect()) { recenter() })
    out.addAll(selectAndStart("flight", dashHits))
    out.add(AccessItem(tr("Menu"), "controller.options", dashHits[0].rect()) { onMenu() })
    return out
  }

  /** Shows a state without touching (screenshots): roll and pitch -1..1, throttle 0..1, pressed keys by standard index. */
  fun pose(rollValue: Double, pitchValue: Double, throttleValue: Double, pressed: List<Int> = emptyList()) {
    roll = rollValue.coerceIn(-1.0, 1.0)
    pitch = pitchValue.coerceIn(-1.0, 1.0)
    tiltRoll = roll
    tiltPitch = pitch
    lever.restore(throttleValue)
    endDown[0] = 4 in pressed
    endDown[1] = 5 in pressed
    dirs = pressed.filter { it in 12..15 }.toSet()
    fireDown = 0 in pressed
    keys.forEachIndexed { i, k -> keyDown[i] = k.second in pressed }
    bigDown.clear(); geometry.big.forEachIndexed { i, key -> if (key.button.index in pressed) bigDown.add(i) }
    selectDown = 8 in pressed
    startDown = 9 in pressed
    menuDown = 16 in pressed
    levelDown = 10 in pressed
    update()
  }
}
