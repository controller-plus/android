package controller.plus

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan
import kotlin.random.Random

/**
 * Practice on the controller's own LCD (a port of the iOS Practice): each mode gets a small game
 * that exercises every control with no computer at all. SELECT leaves.
 */
interface PracticeGame {
  /** Advances by [dt] seconds with the controller's current state. */
  fun step(dt: Double, c: Controls)
  /** Draws in the LCD's ink; [d] is the display density (pixels per dp). */
  fun draw(c: Canvas, r: RectF, ink: Int, glow: Boolean, d: Float)
}

/** Remote: aim at a target and press the main key (A, or Cross when the keys show shapes).
 *  Touch aim also works without sensors. */
class RemotePractice(private val key: () -> String = { "A" }) : PracticeGame {
  /** The line at the top of the screen names the key in words. */
  val call get() = tr("{0} TO HIT · {1}", L10n.upper(FaceButtonLabels.shownKey(key())), hits)
  private var input = Controls()
  private var held = false
  private var hits = 0
  private var target = P(.5f,.5f)
  override fun step(dt:Double,c:Controls) {
    input=c
    if(c.buttons[0]>.5 && !held) {
      val x=(c.axes[2]+1)/2; val y=(c.axes[3]+1)/2
      if(hypot(x-target.x,y-target.y)<.22){hits++;target=P(Random.nextFloat()*.7f+.15f,Random.nextFloat()*.55f+.2f)}
    }
    held=c.buttons[0]>.5
  }
  override fun draw(c:Canvas,r:RectF,ink:Int,glow:Boolean,d:Float) {
    val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=ink;style=Paint.Style.STROKE;strokeWidth=2*d }
    c.drawCircle(r.left+r.width()*target.x,r.top+r.height()*target.y,r.height()*.13f,p)
    p.style=Paint.Style.FILL
    c.drawCircle((r.left+r.width()*(input.axes[2]+1)/2).toFloat(),(r.top+r.height()*(input.axes[3]+1)/2).toFloat(),2.5f*d,p)
    Pix.text(c,call,RectF(r.left,r.top,r.right,r.top+r.height()*.2f),r.height()*.12f,ink,glow,d)
  }
}

/** Pixel-type text and plain shapes in the LCD's ink. */
internal object Pix {
  private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

  fun text(c: Canvas, s: String, r: RectF, size: Float, ink: Int, glow: Boolean, d: Float, align: Paint.Align = Paint.Align.LEFT) {
    text.typeface = Fonts.pixel(true)
    text.textSize = size
    // A translation longer than its slot shrinks to fit rather than being cut off; English keeps its size.
    if (L10n.tag != "en") { val wide = text.measureText(s); if (wide > r.width() && wide > 0f) text.textSize = size * r.width() / wide }
    text.color = ink
    text.textAlign = align
    if (glow) text.setShadowLayer(4 * d, 0f, 0f, Colors.alpha(ink, 0.8f)) else text.clearShadowLayer()
    val fm = text.fontMetrics
    val x = when (align) {
      Paint.Align.CENTER -> r.centerX()
      Paint.Align.RIGHT -> r.right
      else -> r.left
    }
    c.save()
    c.clipRect(r)
    c.drawText(L10n.line(s), x, r.centerY() - (fm.ascent + fm.descent) / 2, text)
    c.restore()
  }

  fun rect(c: Canvas, r: RectF, color: Int) {
    paint.style = Paint.Style.FILL
    paint.color = color
    c.drawRect(r, paint)
  }

  fun oval(c: Canvas, r: RectF, color: Int) {
    paint.style = Paint.Style.FILL
    paint.color = color
    c.drawOval(r, paint)
  }

  fun fillPath(c: Canvas, p: Path, color: Int) {
    paint.style = Paint.Style.FILL
    paint.color = color
    c.drawPath(p, paint)
  }

  fun stroke(c: Canvas, p: Path, color: Int, width: Float) {
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = width
    paint.color = color
    c.drawPath(p, paint)
  }
}

private fun box(x: Float, y: Float, w: Float, h: Float) = RectF(x, y, x + w, y + h)

/** Pad: the LCD calls a button, you press it. Every control lights while you hold it. */
class PadPractice(private val legend: (Int) -> FaceLegend, private val buzz: () -> Unit = {}, playable: Set<Int>? = null, target: Int? = null) : PracticeGame {
  private var c = Controls()
  private var previous = Controls()
  /** Standard indices the game asks for: the face buttons and the D-pad this gamepad has (all of
   *  them when it was built with fewer than two). */
  private val pool = listOf(0, 1, 2, 3, 12, 13, 14, 15).let { every -> every.filter { playable == null || it in playable }.takeIf { it.size > 1 } ?: every }
  private var target = target ?: pool.random()
  private var score = 0
  private var streak = 0
  private var best = 0
  private var good = 0.0
  private var bad = 0.0
  private var clock = 3.0

  /** The call names the button in words: PRESS A, or PRESS CROSS when the buttons show shapes. */
  private fun name(i: Int) = if (i >= 12) listOf(tr("UP"), tr("DOWN"), tr("LEFT"), tr("RIGHT"))[i - 12] else L10n.upper(legend(i).shownName)
  val call get() = if (bad > 0) tr("MISS") else if (good > 0) tr("NICE") else tr("PRESS {0}", name(target))
  private fun another() = pool.filter { it != target }.random()

  override fun step(dt: Double, c: Controls) {
    previous = this.c
    this.c = c
    good = max(0.0, good - dt)
    bad = max(0.0, bad - dt)
    clock -= dt
    for (i in listOf(0, 1, 2, 3, 4, 5, 6, 7, 12, 13, 14, 15)) {
      if (c.buttons[i] <= 0.5 || previous.buttons[i] > 0.5) continue
      if (i == target) {
        score++
        streak++
        best = max(best, streak)
        good = 0.35
        buzz()
        clock = max(1.2, 3 - streak * 0.08)
        target = another()
      } else if (i in pool) {
        streak = 0
        bad = 0.35
      }
    }
    if (clock <= 0) {
      streak = 0
      bad = 0.35
      clock = 3.0
      target = another()
    }
  }

  override fun draw(c: Canvas, r: RectF, ink: Int, glow: Boolean, d: Float) {
    val ghost = Colors.alpha(ink, 0.13f)
    val h = r.height()
    val w = r.width()
    // The call, big, with a timer bar under it.
    Pix.text(c, call, box(r.left, r.top + h * 0.06f, w, h * 0.26f), h * 0.17f, ink, glow, d, Paint.Align.CENTER)
    val bar = box(r.left + w * 0.2f, r.top + h * 0.33f, w * 0.6f, max(2 * d, h * 0.035f))
    Pix.rect(c, bar, ghost)
    Pix.rect(c, box(bar.left, bar.top, bar.width() * (clock / 3).coerceIn(0.0, 1.0).toFloat(), bar.height()), ink)
    // A small pad: D-pad left, face buttons right, every control lit while held.
    val s = min(w * 0.11f, h * 0.15f)
    val y = r.top + h * 0.62f
    val dx0 = r.left + w * 0.24f
    for ((i, dx, dy) in listOf(Triple(12, 0f, -1f), Triple(13, 0f, 1f), Triple(14, -1f, 0f), Triple(15, 1f, 0f))) {
      val cell = box(dx0 + dx * s - s / 2, y + dy * s - s / 2, s, s).apply { inset(d, d) }
      Pix.rect(c, cell, if (this.c.buttons[i] > 0.5) ink else if (i == target) Colors.alpha(ink, 0.4f) else ghost)
    }
    Pix.rect(c, box(dx0 - s / 2, y - s / 2, s, s).apply { inset(d, d) }, ghost)
    val fx0 = r.left + w * 0.76f
    for ((i, dx, dy) in listOf(Triple(3, 0f, -1f), Triple(1, 1f, 0f), Triple(0, 0f, 1f), Triple(2, -1f, 0f))) {
      val cell = box(fx0 + dx * s * 1.05f - s * 0.45f, y + dy * s * 1.05f - s * 0.45f, s * 0.9f, s * 0.9f)
      val on = this.c.buttons[i] > 0.5
      Pix.oval(c, cell, if (on) ink else if (i == target) Colors.alpha(ink, 0.4f) else ghost)
      val mark = Colors.alpha(ink, if (on) 0.15f else 0.9f)
      val shown = legend(i)
      // The little pad shows the same shapes as the buttons, about as tall and as heavy as a letter.
      if (shown.shape != null) Pix.fillPath(c, FaceShapePaths.outline(shown.shape, cell.centerX(), cell.centerY(), s * 0.5f, max(d, s * 0.08f)), mark)
      else Pix.text(c, shown.text.orEmpty(), cell, s * 0.55f, mark, false, d, Paint.Align.CENTER)
    }
    val axes = this.c.axes
    val left = Math.round(kotlin.math.hypot(axes[0],axes[1]).coerceAtMost(1.0)*100)
    val right = Math.round(kotlin.math.hypot(axes[2],axes[3]).coerceAtMost(1.0)*100)
    val readout = if (left + right > 0) "L $left%   R $right%" else tr("SCORE {0}  BEST {1}", score, best)
    Pix.text(c, readout, box(r.left, r.top + h * 0.84f, w * 0.62f, h * 0.14f), h * 0.075f, ink, glow, d)
    Pix.text(c, tr("CLOSE: EXIT"), box(r.left + w * 0.5f, r.top + h * 0.84f, w * 0.5f, h * 0.14f), h * 0.065f, Colors.alpha(ink, 0.7f), false, d, Paint.Align.RIGHT)
  }
}

/** Wheel: keep your marker in a lane that wanders, and work the pedals when the dash calls them. */
class WheelPractice(private val buzz: () -> Unit = {}) : PracticeGame {
  private var t = 0.0
  private var steer = 0.0
  private var gas = 0.0
  private var brake = 0.0
  /** 0 coast, 1 gas, 2 brake. */
  private var pedal = 0
  private var pedalClock = 4.0
  private var bonus = 0.0
  private var score = 0.0
  private val laneCentre get() = 0.55 * sin(t * 0.7) + 0.25 * sin(t * 1.9 + 1)
  private val laneHalf = 0.16

  override fun step(dt: Double, c: Controls) {
    t += dt
    steer = c.axes[0]
    gas = c.buttons[7]
    brake = c.buttons[6]
    if (abs(steer - laneCentre) <= laneHalf) score += dt * 10
    pedalClock -= dt
    bonus = max(0.0, bonus - dt)
    // Holding the called pedal scores extra.
    val wanted = when (pedal) {
      1 -> gas > 0.5
      2 -> brake > 0.5
      else -> gas < 0.1 && brake < 0.1
    }
    if (wanted) score += dt * if (pedal == 0) 2 else 8
    if (pedalClock <= 0) {
      pedal = (pedal + 1 + Random.nextInt(0, 2)) % 3
      pedalClock = 3.5
      if (wanted) {
        bonus = 0.5
        buzz()
      }
    }
  }

  override fun draw(c: Canvas, r: RectF, ink: Int, glow: Boolean, d: Float) {
    val ghost = Colors.alpha(ink, 0.13f)
    val w = r.width()
    val h = r.height()
    val track = box(r.left + w * 0.04f, r.top + h * 0.38f, w * 0.92f, h * 0.3f)
    fun x(v: Double) = track.centerX() + v.toFloat() * track.width() / 2
    // Tick marks along the track (ghost segments, like the gauges), only on open track: none
    // inside the lane window or under your marker (as iOS).
    val ticks = 31
    val gap = track.width() / ticks
    val laneLeft = x(laneCentre - laneHalf); val laneRight = x(laneCentre + laneHalf); val marker = x(steer)
    for (i in 0 until ticks) {
      val left = track.left + i * gap + gap * 0.2f; val right = left + gap * 0.6f
      if (right > laneLeft - 3 * d && left < laneRight + 3 * d) continue
      if (kotlin.math.abs((left + right) / 2 - marker) < gap) continue
      Pix.rect(c, box(left, track.centerY() - d * 0.7f, gap * 0.6f, d * 1.4f), ghost)
    }
    // The lane window.
    val lane = Path().apply { addRect(RectF(x(laneCentre - laneHalf), track.top, x(laneCentre + laneHalf), track.bottom), Path.Direction.CW) }
    Pix.stroke(c, lane, ink, max(1.5f * d, h * 0.03f))
    // Your marker: a caret above and below.
    val mx = x(steer)
    val inLane = abs(steer - laneCentre) <= laneHalf
    val caret = Path().apply {
      moveTo(mx, track.top - d * 0.7f)
      lineTo(mx - h * 0.07f, track.top - h * 0.12f)
      lineTo(mx + h * 0.07f, track.top - h * 0.12f)
      close()
      moveTo(mx, track.bottom + d * 0.7f)
      lineTo(mx - h * 0.07f, track.bottom + h * 0.12f)
      lineTo(mx + h * 0.07f, track.bottom + h * 0.12f)
      close()
    }
    Pix.fillPath(c, caret, ink)
    Pix.rect(c, RectF(mx - 1.5f * d, track.top, mx + 1.5f * d, track.bottom), if (inLane) ink else Colors.alpha(ink, 0.5f))
    val call = listOf(tr("COAST"), tr("GAS!"), tr("BRAKE!"))[pedal]
    Pix.text(c, (if (inLane) tr("IN LANE") else tr("STEER BACK")) + " · " + call, box(r.left, r.top, w, h * 0.3f), h * 0.19f, ink, glow || bonus > 0, d, Paint.Align.CENTER)
    Pix.text(c, tr("SCORE {0}", "%05d".format(java.util.Locale.ROOT, score.toInt())), box(r.left + w * 0.04f, r.top + h * 0.78f, w * 0.5f, h * 0.2f), h * 0.14f, ink, glow, d)
    Pix.text(c, tr("CLOSE: EXIT"), box(r.left + w * 0.5f, r.top + h * 0.78f, w * 0.46f, h * 0.2f), h * 0.12f, Colors.alpha(ink, 0.7f), false, d, Paint.Align.RIGHT)
  }
}

/** Flight: hold your aim inside a ring that drifts, and set the throttle the panel asks for. */
class FlightPractice : PracticeGame {
  private var t = 0.0
  private var roll = 0.0
  private var pitch = 0.0
  private var throttle = 0.0
  private var score = 0.0
  private var want = 0.5
  private var wantClock = 4.0
  private val ringX get() = 0.6 * sin(t * 0.55)
  private val ringY get() = 0.55 * sin(t * 0.83 + 0.6)

  override fun step(dt: Double, c: Controls) {
    t += dt
    roll = c.axes[0]
    pitch = -c.axes[1]
    throttle = max(c.buttons[7], -c.axes[3])
    if (hypot(roll - ringX, pitch - ringY) < 0.22) score += dt * 10
    if (abs(throttle - want) < 0.12) score += dt * 4
    wantClock -= dt
    if (wantClock <= 0) {
      want = listOf(0.25, 0.5, 0.8, 1.0).random()
      wantClock = 4.0
    }
  }

  override fun draw(c: Canvas, r: RectF, ink: Int, glow: Boolean, d: Float) {
    val ghost = Colors.alpha(ink, 0.13f)
    val w = r.width()
    val h = r.height()
    val field = box(r.left + w * 0.2f, r.top + h * 0.06f, w * 0.6f, h * 0.78f)
    fun px(x: Double) = field.centerX() + x.toFloat() * field.width() / 2
    fun py(y: Double) = field.centerY() - y.toFloat() * field.height() / 2
    // A tilted horizon (roll) for feel, and the frame.
    Pix.stroke(c, Path().apply { addRect(field, Path.Direction.CW) }, ghost, d * 0.7f)
    val a = (-roll * 0.6).toFloat()
    val hy = field.centerY() + pitch.toFloat() * field.height() * 0.3f
    val horizon = Path().apply {
      moveTo(field.left, hy - tan(a) * field.width() / 2)
      lineTo(field.right, hy + tan(a) * field.width() / 2)
    }
    c.save()
    c.clipRect(field)
    Pix.stroke(c, horizon, Colors.alpha(ink, 0.45f), 1.5f * d)
    c.restore()
    // The ring and your aim.
    val rx = px(ringX)
    val ry = py(ringY)
    val rr = min(field.width(), field.height()) * 0.12f
    Pix.stroke(c, Path().apply { addOval(RectF(rx - rr, ry - rr, rx + rr, ry + rr), Path.Direction.CW) }, ink, max(1.5f * d, h * 0.025f))
    val ax = px(roll)
    val ay = py(pitch)
    val inside = hypot(roll - ringX, pitch - ringY) < 0.22
    val cross = Path().apply {
      moveTo(ax - rr * 0.6f, ay)
      lineTo(ax + rr * 0.6f, ay)
      moveTo(ax, ay - rr * 0.6f)
      lineTo(ax, ay + rr * 0.6f)
    }
    Pix.stroke(c, cross, if (inside) ink else Colors.alpha(ink, 0.6f), 2 * d)
    // Throttle: the ask and where you are.
    val bar = box(r.left + w * 0.05f, field.top, w * 0.06f, field.height())
    Pix.rect(c, bar, ghost)
    val level = throttle.coerceIn(0.0, 1.0).toFloat()
    Pix.rect(c, RectF(bar.left, bar.bottom - bar.height() * level, bar.right, bar.bottom), ink)
    val wy = bar.bottom - bar.height() * want.toFloat()
    Pix.rect(c, RectF(bar.left - 3 * d, wy - 1.5f * d, bar.right + 3 * d, wy + 1.5f * d), ink)
    Pix.text(c, if (inside) tr("LOCK") else tr("AIM"), box(r.left + w * 0.8f, r.top + h * 0.08f, w * 0.2f, h * 0.34f), h * 0.17f, ink, glow || inside, d, Paint.Align.CENTER)
    Pix.text(c, "%05d".format(java.util.Locale.ROOT, score.toInt()), box(r.left + w * 0.8f, r.top + h * 0.44f, w * 0.2f, h * 0.26f), h * 0.14f, ink, glow, d, Paint.Align.CENTER)
    Pix.text(c, tr("CLOSE: EXIT"), box(r.left, r.top + h * 0.86f, w, h * 0.13f), h * 0.065f, Colors.alpha(ink, 0.7f), false, d, Paint.Align.CENTER)
  }
}
