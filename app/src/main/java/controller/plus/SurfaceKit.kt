package controller.plus

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.Button
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The iPhone's `fit` for a printed word: a translation wider than its place ([fit], design units)
 *  narrows evenly to it; English is never changed. */
internal object PrintedFit {
  fun scale(text: String, english: String, ink: Float, fit: Float) = if (fit > 0f && text != english && ink > fit) fit / ink else 1f
}

/**
 * Materials shared by every drawn surface (gamepad, wheel, flight), so each mode reads as the
 * same device: moulded plastic, debossed print, brushed metal, rubber keys, glossy face keys.
 * A port of the iOS SurfaceKit; everything is in design units through the pen.
 */
object Kit {
  fun rect(r: RectF, radius: Float) = Path().apply { addRoundRect(r, radius, radius, Path.Direction.CW) }
  fun oval(r: RectF) = Path().apply { addOval(r, Path.Direction.CW) }
  fun circle(x: Float, y: Float, r: Float) = Path().apply { addCircle(x, y, r, Path.Direction.CW) }
  fun box(p: Path) = RectF().also { p.computeBounds(it, true) }
  fun union(a: Path, b: Path) = Path().also { it.op(a, b, Path.Op.UNION) }
  fun minus(a: Path, b: Path) = Path().also { it.op(a, b, Path.Op.DIFFERENCE) }

  fun dashPath(hood: RectF, wings: RectF) = contourPath {
    SurfaceLayout.traceDash(it, DesignRect(hood.left, hood.top, hood.right, hood.bottom), DesignRect(wings.left, wings.top, wings.right, wings.bottom))
  }
  fun podPath(b: RectF, mirror: Boolean, canvasWidth: Float, hood: RectF) = contourPath {
    SurfaceLayout.tracePod(it, DesignRect(b.left, b.top, b.right, b.bottom), mirror, canvasWidth, DesignRect(hood.left, hood.top, hood.right, hood.bottom))
  }

  /**
   * A moulded well. Clear or smoked plastic shows the shell through it, never the finish's
   * light, which runs beneath every fitting: [shell] paints the plastic into the well first.
   */
  fun recess(c: Canvas, pen: Pen, path: Path, color: Int, depth: Float = 1f, lift: Float = 0.18f, shell: ((Canvas, Pen) -> Unit)? = null) {
    val b = box(path)
    val colors = intArrayOf(Colors.shade(color, -0.1f * depth), color, Colors.shade(color, 0.06f * depth))
    val shadows = {
      pen.inner(c, path, 0f, 5 * depth, 7 * depth, Colors.alpha(Color.BLACK, 0.42f))
      pen.inner(c, path, 0f, -3 * depth, 4f, Colors.alpha(Color.WHITE, lift))
    }
    if (Color.alpha(color) < 255 && shell != null) onShell(c, pen, path, shell) {
      pen.linear(c, rect(RectF(b).apply { inset(-3f, -3f) }, 0f), colors, 0f, b.top, 0f, b.bottom)
      shadows()
    } else {
      pen.linear(c, path, colors, 0f, b.top, 0f, b.bottom)
      shadows()
    }
  }

  /**
   * Paints [draw] over the shell's own plastic as one group, cut to [path] along a single
   * antialiased edge (painting each layer through the same clip would harden and darken that
   * edge). [draw] may paint past the path: everything outside it is removed.
   */
  fun onShell(c: Canvas, pen: Pen, path: Path, shell: (Canvas, Pen) -> Unit, draw: () -> Unit) {
    val d = pen.dev(path)
    val bounds = RectF().also { d.computeBounds(it, true); it.inset(-2f, -2f) }
    val group = c.saveLayer(bounds, null)
    c.drawColor(Color.BLACK)
    shell(c, pen)
    draw()
    d.toggleInverseFillType()
    c.drawPath(d, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
    c.restoreToCount(group)
  }

  /** Inner shadow for a ring (an even-odd outline with a hole): light or shade falls in from both edges. */
  fun innerRing(c: Canvas, pen: Pen, ring: Path, dx: Float, dy: Float, blur: Float, color: Int) {
    ring.fillType = Path.FillType.EVEN_ODD
    pen.inner(c, ring, dx, dy, blur, color)
  }

  /** Print pressed into the surface: a light catch below, the ink, a soft inner shadow. */
  fun deboss(c: Canvas, pen: Pen, path: Path, color: Int, light: Boolean) {
    pen.fillPath(c, Path(path).apply { offset(0f, 1.2f) }, Colors.alpha(Color.WHITE, if (light) 0.5f else 0.1f))
    pen.fillPath(c, path, color)
    pen.inner(c, path, 0f, 1f, 1f, Colors.alpha(Color.BLACK, 0.45f))
  }

  private class Lcg(var seed: Int, val a: Int, val inc: Int) {
    fun next(): Long { seed = seed * a + inc; return seed.toLong() and 0xffffffffL }
  }

  fun grain(c: Canvas, pen: Pen, path: Path, seed: Int = 7, count: Int = 2200, alpha: Float = 0.035f, evenOdd: Boolean = false) {
    c.save()
    c.clipPath(pen.dev(path).apply { if (evenOdd) fillType = Path.FillType.EVEN_ODD })
    val g = Lcg(seed, 1_664_525, 1_013_904_223)
    val b = box(path)
    val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    val white = Colors.alpha(Color.WHITE, alpha)
    val black = Colors.alpha(Color.BLACK, alpha)
    repeat(count) {
      val x = b.left + (g.next() % 10_000) / 10_000f * b.width()
      val n = g.next()
      val y = b.top + (n % 10_000) / 10_000f * b.height()
      dot.color = if (n % 2 == 0L) white else black
      val p = pen.pt(x + 0.7f, y + 0.7f)
      c.drawCircle(p.x, p.y, 0.7f * pen.s, dot)
    }
    c.restore()
  }

  /**
   * The moulded body material of a theme (the pad's plastic) on any outline. Its rim light and
   * drop shadow fall everywhere around it, or with [under] only on those parts (none for an empty
   * list): hardware standing on the black screen shades only its own modules, never the screen,
   * which is where its glow is.
   */
  fun body(c: Canvas, pen: Pen, path: Path, t: PadTheme, under: List<Path>? = null, plain: List<Path> = emptyList()) {
    val b = box(path)
    val none = t.materialFX == PadTheme.FX.NONE
    val on = under?.let { parts -> if (parts.isEmpty()) null else Path().apply { for (part in parts) op(part, Path.Op.UNION) } }
    if (under == null || on != null) {
      pen.drop(c, path, 0f, 0f, 18f, Colors.alpha(t.rimLight, if (none) 0.10f else 0.26f), on)
      pen.drop(c, path, 0f, 8f, 14f, Colors.alpha(Color.BLACK, 0.6f), on)
    }
    pen.linear(c, path, intArrayOf(t.bodyTop, Colors.mix(t.bodyTop, t.bodyBottom, 0.55f), t.bodyBottom), 0f, b.top, 0f, b.bottom, floatArrayOf(0f, 0.55f, 1f))
    pen.radial(c, path, intArrayOf(Colors.alpha(Color.WHITE, (if (none) 0.2f else 0.09f) * if (t.matte) LookColour.MATTE_HIGHLIGHT else 1f), Color.TRANSPARENT), b.centerX(), b.top + b.height() * 0.15f, max(b.width(), b.height()) * 0.6f)
    grain(c, pen, path)
    pen.inner(c, path, 0f, 4f, 5f, if (t.matte) Colors.alpha(t.rimLight, Color.alpha(t.rimLight) / 255f * LookColour.MATTE_EDGE) else t.rimLight)
    pen.inner(c, path, 0f, -5f, 9f, Colors.alpha(Color.BLACK, 0.32f))
    LookMaterial.paint(c,pen,path,t,plain)
    // The light rim, where a dark shell would meet the glow (LookColour).
    LookColour.paintRim(c, pen, listOf(path), t, b.top, b.bottom)
  }

  // The parts the wheel and the flight stick share with the gamepad

  /** The D-pad's outline: a cross with arms [a] long and rounded corners, the four inner ones a little tighter. */
  fun crossPath(c: P, a: Float): Path {
    val h = a * 0.355f
    val k = h * 0.32f
    val points = listOf(
      -h to -a, h to -a, h to -h, a to -h, a to h, h to h,
      h to a, -h to a, -h to h, -a to h, -a to -h, -h to -h,
    ).map { P(c.x + it.first, c.y + it.second) }
    return roundedPolygon(points, List(12) { i -> if (i in listOf(2, 5, 8, 11)) k * 0.8f else k })
  }

  /** The gamepad's D-pad on another surface: the same cross, arrows and held light. [dirs] are the
   *  directions held now (12 up, 13 down, 14 left, 15 right). */
  fun cross(c: Canvas, pen: Pen, at: P, a: Float, theme: PadTheme, dirs: Set<Int>) {
    val path = crossPath(at, a)
    val d = theme.dpad
    val arms = listOf(Triple(12, 0f, -1f), Triple(13, 0f, 1f), Triple(14, -1f, 0f), Triple(15, 1f, 0f))
    val sx = (if (15 in dirs) 3.5f else 0f) - (if (14 in dirs) 3.5f else 0f)
    val sy = (if (13 in dirs) 3.5f else 0f) - (if (12 in dirs) 3.5f else 0f)
    pen.drop(c, path, sx * 0.6f, 5 + sy * 0.6f, if (dirs.isEmpty()) 7f else 5f, Colors.alpha(Color.BLACK, 0.55f))
    pen.linear(c, path, intArrayOf(Colors.shade(d, 0.9f), Colors.shade(d, 0.2f), d), at.x, at.y - a, at.x, at.y + a, floatArrayOf(0f, 0.35f, 1f))
    pen.inner(c, path, 0f, 2f, 2f, Colors.alpha(Color.WHITE, 0.28f))
    pen.inner(c, path, 0f, -2.5f, 4f, Colors.alpha(Color.BLACK, 0.55f))
    for ((i, x, y) in arms) if (i in dirs) pen.radial(c, path, intArrayOf(Colors.alpha(Color.BLACK, 0.6f), Color.TRANSPARENT), at.x + x * a, at.y + y * a, a * 0.95f)
    theme.dpadRim?.let { pen.stroke(c, path, it, 2.5f) }
    for ((i, x, y) in arms) if (i in dirs) {
      val h = a * 0.355f + 1
      val near = min(x, 0f) * (a + 1) - abs(y) * h
      val top = min(y, 0f) * (a + 1) - abs(x) * h
      val arm = RectF(at.x + near, at.y + top, at.x + near + abs(x) * (a + 1) + abs(y) * h * 2, at.y + top + abs(y) * (a + 1) + abs(x) * h * 2)
      c.save()
      c.clipRect(arm.also { pen.m.mapRect(it) })
      heldLight(c, pen, path, d, P(at.x + x * a * 0.18f, at.y + y * a * 0.18f), P(at.x + x * a * 0.5f, at.y + y * a * 0.5f))
      c.restore()
    }
    val dimple = circle(at.x, at.y, a * 0.26f)
    pen.radial(c, dimple, intArrayOf(Colors.shade(d, -0.4f), Colors.shade(d, 0.35f)), at.x, at.y - a * 0.06f, a * 0.3f)
    pen.inner(c, dimple, 0f, 2f, 3f, Colors.alpha(Color.BLACK, 0.6f))
    for (angle in listOf(-90f, 90f, 180f, 0f)) {
      val arrow = triangle(at.at(angle, a * 0.8f), angle, a * 0.11f)
      pen.fillPath(c, arrow, Colors.alpha(Color.BLACK, 0.55f))
      pen.inner(c, arrow, 0f, 1f, 1f, Colors.alpha(Color.WHITE, 0.25f))
    }
  }

  /** A small arrow whose point is at [tip], pointing along [angle] (degrees). */
  fun triangle(tip: P, angle: Float, size: Float): Path {
    val base = tip.at(angle, -size * 1.6f)
    val a = base.at(angle + 90, size)
    val b = base.at(angle + 90, -size)
    return Path().apply { moveTo(tip.x, tip.y); lineTo(a.x, a.y); lineTo(b.x, b.y); close() }
  }

  /** L and R on the wheel and the flight stick: a metal key at each end of the dash, under the
   *  index fingers, where the gamepad has its shoulder keys. [mark] paints beside the letter, in the
   *  colour and about the point it is given. */
  fun endKey(c: Canvas, pen: Pen, r: RectF, left: Boolean, down: Boolean, theme: PadTheme, practice: Boolean = false, mark: (Int, P) -> Unit) {
    c.save()
    if (down) c.translate(0f, 2 * pen.s)
    val path = rect(r, 15f)
    pen.drop(c, path, 0f, if (down) 1f else 4f, if (down) 2f else 6f, Colors.alpha(Color.BLACK, 0.6f))
    if (practice) {
      rubber(c, pen, path, PracticeKey.orange, down, inWell = true)
      PracticeKey.face(c, pen, r.centerX(), r.centerY(), r.width(), r.height())
      c.restore()
      return
    }
    metal(c, pen, path, if (theme.controlFX == PadTheme.FX.NONE) Colors.hex("#33333b") else Colors.mix(theme.bumper, Color.BLACK, 0.3f), 0f)
    if (down) heldLight(c, pen, path, theme.bumper)
    // A short key (the narrowest screens) keeps the letter and its mark the same share apart.
    val apart = min(1f, r.width() / 122f)
    pen.fillPath(c, Pen.glyphs(if (left) "L" else "R", Fonts.rounded(800), 30f, r.centerX() + (if (left) -21 else 21) * apart, r.centerY() + 0.5f), Colors.alpha(Color.WHITE, 0.92f))
    mark(Colors.alpha(Color.WHITE, 0.62f), P(r.centerX() + (if (left) 23 else -23) * apart, r.centerY()))
    c.restore()
  }

  /** The light behind a lever that stays: chevrons from the bottom up to its [level]. [off] is a
   *  level that is kept but not sent now (the brake is down). */
  fun chevrons(c: Canvas, pen: Pen, r: RectF, level: Float, off: Boolean, count: Int = 9, tone: Int = Colors.hex("#3ee86b"), top: Int = Colors.hex("#ffb52e")) {
    val step = r.height() / count
    val w = min(24f, r.width() / 2 - 8)
    for (i in 0 until count) {
      val y = r.bottom - (i + 0.5f) * step
      val lit = i + 0.5f < level * count
      val color = if (i >= count - 2) top else tone
      val mark = Path().apply { moveTo(r.centerX() - w, y + 7); lineTo(r.centerX(), y - 6); lineTo(r.centerX() + w, y + 7) }
      pen.stroke(c, mark, if (!lit) Colors.alpha(Color.WHITE, 0.09f) else if (off) Colors.mix(color, Color.BLACK, 0.55f) else color, 7f, if (lit && !off) color else null, 9f)
    }
  }

  /** The dark well beneath the full-screen wheel or instrument frame. */
  fun cockpit(c: Canvas, pen: Pen, rect: RectF, theme: PadTheme) {
    val path = Path().apply { addRect(RectF(rect).apply { inset(-4f, -4f) }, Path.Direction.CW) }
    val base = if (theme.materialFX == PadTheme.FX.NONE) Colors.hex("#2d2c33") else Colors.mix(theme.bodyBottom, Color.BLACK, 0.62f)
    pen.linear(c, path, intArrayOf(Colors.shade(base, 0.16f), base, Colors.shade(base, -0.4f)), 0f, rect.top, 0f, rect.bottom, floatArrayOf(0f, 0.45f, 1f))
    grain(c, pen, path, seed = 11, count = 1800, alpha = 0.05f)
  }

  /** SCAN QR's lime, the key every controller shows before a game is joined. */
  val scanLime = Colors.hex("#8fd14f")

  /**
   * SCAN QR's cap, over its lime rubber (Kaan, 18 Dec 2026: the scan key on the controller, more
   * noticeable): a QR viewfinder (four corners and three finder squares) moulded in along the
   * key's lean. The light is the ring round its well, not a glow on the cap.
   */
  fun scanCap(c: Canvas, pen: Pen, center: P, thickness: Float, angle: Float, down: Boolean) {
    val s = thickness * 0.3f
    val k = s * 0.62f
    val mark = Path()
    for ((sx, sy) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) {
      val x = sx * s; val y = sy * s
      mark.moveTo(x, y - sy * k); mark.lineTo(x, y); mark.lineTo(x - sx * k, y)
    }
    val d = s * 0.42f
    val dots = Path()
    for ((x, y) in listOf(-s * 0.55f to -s * 0.55f, s * 0.55f - d to -s * 0.55f, -s * 0.55f to s * 0.55f - d)) dots.addRect(x, y, x + d, y + d, Path.Direction.CW)
    dots.addRect(s * 0.2f, s * 0.2f, s * 0.2f + d * 0.7f, s * 0.2f + d * 0.7f, Path.Direction.CW)
    val place = Matrix().apply { postRotate(angle); postTranslate(center.x, center.y + if (down) 1f else 0f) }
    mark.transform(place); dots.transform(place)
    val ink = Colors.alpha(Colors.hex("#1d3a0b"), 0.88f)
    pen.stroke(c, mark, ink, max(1.6f, s * 0.26f))
    pen.fillPath(c, dots, ink)
  }

  /**
   * The lime light round SCAN QR's well before a game, the one light on the controller to follow:
   * a thin light pipe set in the shell with a short glow, so the name printed under the key stays
   * clear of it (Kaan, 18 Dec 2026). [path] is its centre line in design units: the key's outline
   * 3 units out. The pipe is a band [SCAN_RING_WIDTH] wide; [glow] is its glow's reach past the
   * band, blurred as iPhone's ring layer blurs it (a Core Animation shadowRadius, see
   * [Pen.strokeLayerGlow]). The gamepad shortens it where its names sit closer
   * (PadLayout.scanGlow), the Remote's keys stand close ([REMOTE_SCAN_GLOW]). Painted once into a
   * cached picture (a real glow on every Android version); the breathing is that picture's
   * opacity ([scanRingAlpha]).
   */
  fun scanRingLight(c: Canvas, pen: Pen, path: Path, glow: Float = SCAN_RING_GLOW) =
    pen.strokeLayerGlow(c, path, Colors.hex("#c4ff7a"), SCAN_RING_WIDTH, Colors.hex("#8dff3a"), glow)
  /** The light pipe's width and its glow's reach, in design units. */
  const val SCAN_RING_WIDTH = 2f
  const val SCAN_RING_GLOW = 3.5f
  /** The Remote's glow: its row's keys stand close together, and a longer glow filled the gaps
   *  beside CENTER and MOTION (as on iPhone). */
  const val REMOTE_SCAN_GLOW = 2f
  /** How far a cached picture of the light reaches past its centre line, in design units: the
   *  band's half and three deviations of its glow (where the glow has faded out). */
  fun scanRingMargin(glow: Float) = SCAN_RING_WIDTH / 2 + glow * 3 + 1f
  /** How far out from the key the light pipe's centre line runs: on the edge of the key's well. */
  const val SCAN_RING_OUT = 3f
  /** The light's opacity at [time] ms: it breathes from 0.3 to 1 and back over 2.2 seconds, easing
   *  in and out, and stays at 0.85 when the system removes animations. */
  fun scanRingAlpha(time: Long, animated: Boolean = ValueAnimator.areAnimatorsEnabled()): Float {
    if (!animated) return 0.85f
    val p = (Math.floorMod(time, 2200L)) / 1100f
    val q = if (p > 1f) 2f - p else p
    return 0.3f + 0.7f * (1f - cos(PI.toFloat() * q)) / 2f
  }

  /** BACK turns around. DISCONNECT has a break at the top of its power ring. */
  internal fun leavePath(x: Float, y: Float, s: Float, disconnects: Boolean) = Path().apply {
    if (disconnects) {
      addArc(-.88f, -.8f, .88f, .96f, -48.6f, 277.2f)
      moveTo(0f, -1f)
      lineTo(0f, -.12f)
    } else {
      moveTo(-.4f, -.95f)
      lineTo(-.95f, -.4f)
      lineTo(-.4f, .15f)
      moveTo(-.95f, -.4f)
      lineTo(.4f, -.4f)
      arcTo(-.18f, -.4f, .98f, .76f, -90f, 180f, false)
      lineTo(-.25f, .76f)
    }
    transform(Matrix().apply { setScale(s, s); postTranslate(x, y) })
  }

  fun leaveMark(c: Canvas, pen: Pen, at: P, size: Float, disconnects: Boolean, down: Boolean) {
    val mark = leavePath(at.x, at.y + if (down) 1 else 0, size, disconnects)
    pen.stroke(c, mark, Colors.alpha(Color.WHITE, .95f), size * .42f)
  }

  fun circuit(c: Canvas, pen: Pen, path: Path) {
    c.save()
    c.clipPath(pen.dev(path))
    val b = box(path)
    val g = Lcg(5, 1_103_515_245, 12345)
    fun next(n: Int) = (g.next() % max(n, 1)).toFloat()
    val ink = Colors.hex("#bfe8ff")
    repeat(max(8, (b.width() * b.height() / 9000).toInt())) {
      var px = b.left + next(b.width().toInt())
      var py = b.top + next(b.height().toInt())
      val trace = Path().apply { moveTo(px, py) }
      repeat(3) {
        if (next(2) == 0f) px += next(110) - 55 else py += next(80) - 40
        trace.lineTo(px, py)
      }
      pen.stroke(c, trace, Colors.alpha(ink, 0.16f), 2f)
      pen.fillPath(c, circle(px, py, 3f), Colors.alpha(ink, 0.22f))
    }
    c.restore()
  }

  /** Brushed metal: a cool gradient with fine streaks along `angle` (degrees). */
  fun metal(c: Canvas, pen: Pen, path: Path, base: Int, angle: Float = 0f) {
    val b = box(path)
    pen.linear(c, path, intArrayOf(Colors.shade(base, 0.32f), Colors.shade(base, 0.05f), Colors.shade(base, -0.22f), Colors.shade(base, 0.12f)), b.left, b.top, b.left, b.bottom, floatArrayOf(0f, 0.35f, 0.7f, 1f))
    c.save()
    c.clipPath(pen.dev(path))
    val cx = b.centerX()
    val cy = b.centerY()
    val a = Math.toRadians(angle.toDouble())
    val span = hypot(b.width(), b.height())
    val dx = cos(a).toFloat()
    val dy = sin(a).toFloat()
    val nx = -dy
    val ny = dx
    var seed = 11
    val white = Path()
    val black = Path()
    var k = -span / 2
    while (k < span / 2) {
      seed = seed * 1_664_525 + 1_013_904_223
      val ox = cx + nx * k
      val oy = cy + ny * k
      val target = if ((seed.toLong() and 0xffffffffL) % 3 == 0L) white else black
      target.moveTo(ox - dx * span, oy - dy * span)
      target.lineTo(ox + dx * span, oy + dy * span)
      k += 2.2f
    }
    pen.stroke(c, white, Colors.alpha(Color.WHITE, 0.06f), 0.8f)
    pen.stroke(c, black, Colors.alpha(Color.BLACK, 0.06f), 0.8f)
    c.restore()
    pen.inner(c, path, 0f, 2f, 2f, Colors.alpha(Color.WHITE, 0.45f))
    pen.inner(c, path, 0f, -2f, 3f, Colors.alpha(Color.BLACK, 0.4f))
  }

  /**
   * The tones of a held key in its own colour: [glow] is screened over the pressed face, lifting
   * it without washing it out (a dark key, the D-pad or a stick, still comes up clearly
   * lighter); [rim] is the bright band just inside the edge; [line] is the dark hairline behind
   * that band, stronger the paler the key ([pale], 0..1), because a white key cannot get any
   * brighter.
   */
  class HeldTones(val glow: Int, val rim: Int, val line: Int, val pale: Float)
  fun heldTones(base: Int): HeldTones {
    val key = Colors.alpha(base, 1f)
    val pale = ((LookContrast.luminance(key) - .5) / .4).coerceIn(0.0, 1.0).toFloat()
    return HeldTones(Colors.mix(Colors.mix(key, Color.WHITE, .25f), Color.BLACK, .4f), Colors.mix(key, Color.WHITE, .68f), Colors.alpha(Color.BLACK, .3f + .3f * pale), pale)
  }
  /** The widths of the held rim and of its hairline, for a key [size] across its narrow side. */
  fun heldRim(size: Float) = max(1.8f, min(4f, size * .045f))
  fun heldLine(pale: Float) = 1.2f + pale
  /** [color] with [glow] screened over it. */
  fun screened(color: Int, glow: Int): Int {
    fun channel(a: Int, b: Int) = 255 - (255 - a) * (255 - b) / 255
    return Color.argb(Color.alpha(color), channel(Color.red(color), Color.red(glow)), channel(Color.green(color), Color.green(glow)), channel(Color.blue(color), Color.blue(glow)))
  }

  /**
   * A held control lights up: its face brightens in its own colour and a bright rim runs just
   * inside its edge, with a dark hairline behind the rim so the ring also reads on white and
   * pastel keys. The control paints this itself, inside its own outline, so it shows on every
   * finish, with effects off and with animations removed. From [fadeFrom] to [fadeTo] the light
   * grows from nothing to full (a D-pad arm lights from the hub outward).
   */
  fun heldLight(c: Canvas, pen: Pen, path: Path, base: Int, fadeFrom: P? = null, fadeTo: P? = null) {
    val b = box(path)
    val tones = heldTones(base)
    val rim = heldRim(min(b.width(), b.height()))
    val d = pen.dev(path)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
    fun ink(color: Int) {
      if (fadeFrom != null && fadeTo != null) {
        val a = pen.pt(fadeFrom); val z = pen.pt(fadeTo)
        // A shader still takes the paint's alpha.
        paint.color = Color.BLACK
        paint.shader = LinearGradient(a.x, a.y, z.x, z.y, Colors.alpha(color, 0f), color, Shader.TileMode.CLAMP)
      } else { paint.shader = null; paint.color = color }
    }
    c.save()
    c.clipPath(d)
    paint.style = Paint.Style.FILL
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    ink(tones.glow)
    c.drawPath(d, paint)
    paint.xfermode = null
    // Each band straddles the outline; the clip keeps its inner half.
    paint.style = Paint.Style.STROKE
    for ((color, width) in listOf(tones.line to (rim + heldLine(tones.pale)) * 2, tones.rim to rim * 2)) {
      ink(color)
      paint.strokeWidth = width * pen.s
      c.drawPath(d, paint)
    }
    c.restore()
  }

  /** A rubber key (Start, Menu): soft gradient that sinks when pressed, and lights while [held].
   *  A key [inWell] (the dash's small keys) sits on a short contact shadow, as the gamepad's centre
   *  keys do, instead of floating above the plastic (Kaan, 18 Dec 2026). */
  fun rubber(c: Canvas, pen: Pen, path: Path, base: Int, down: Boolean, held: Boolean = down, inWell: Boolean = false) {
    val b = box(path)
    val k = if (down) Colors.shade(base, -0.2f) else base
    if (inWell) pen.drop(c, path, 0f, if (down) 0.5f else 1.5f, if (down) 1.5f else 2.5f, Colors.alpha(Color.BLACK, 0.45f))
    else pen.drop(c, path, 0f, if (down) 1f else 3.5f, if (down) 2f else 5f, Colors.alpha(Color.BLACK, 0.5f))
    pen.linear(c, path, intArrayOf(Colors.shade(k, 0.3f), k, Colors.shade(k, -0.2f)), 0f, b.top, 0f, b.bottom)
    pen.inner(c, path, 0f, 2f, 2f, Colors.alpha(Color.WHITE, if (down) 0.1f else 0.35f))
    if (held) heldLight(c, pen, path, base)
  }

  fun gear(c: Canvas, pen: Pen, cx: Float, cy: Float, r: Float, color: Int) {
    val gear = Path()
    val teeth = 8
    for (i in 0 until teeth * 2) {
      val a = i * PI / teeth - PI / 2
      val rr = if (i % 2 == 0) r * 0.62f else r * 0.46f
      val a1 = a - PI / teeth * 0.36
      val a2 = a + PI / teeth * 0.36
      val x1 = cx + cos(a1).toFloat() * rr
      val y1 = cy + sin(a1).toFloat() * rr
      if (i == 0) gear.moveTo(x1, y1) else gear.lineTo(x1, y1)
      gear.lineTo(cx + cos(a2).toFloat() * rr, cy + sin(a2).toFloat() * rr)
    }
    gear.close()
    gear.addCircle(cx, cy, r * 0.2f, Path.Direction.CW)
    pen.fillEvenOdd(c, gear, color)
  }

  /** A glossy face key with its letter optically centred (the pad's buttons, anywhere). */
  fun faceKey(c: Canvas, pen: Pen, cx: Float, cy: Float, r: Float, color: Int, legend: FaceLegend, labelColor: Int, down: Boolean, neon: Boolean, mixed: Boolean = false, rim: Int? = null, legendHidden: Boolean = false) {
    val circle = circle(cx, cy, r)
    pen.drop(c, circle, 0f, if (down) 1f else 6f, if (down) 2f else 8f, Colors.alpha(Color.BLACK, 0.55f))
    c.save()
    if (down) c.translate(0f, 4 * pen.s)
    if(mixed) {pen.fillPath(c,circle,color)} else if (neon) {
      pen.radial(c, circle, intArrayOf(Colors.alpha(color, if (down) 0.65f else 0.22f), Colors.hex("#0b0b10")), cx, cy, r)
      pen.stroke(c, circle, color, r * 0.09f, color, if (down) 18f else 9f)
    } else {
      val base = if (down) Colors.shade(color, -0.24f) else color
      pen.radial(c, circle, intArrayOf(Colors.shade(base, if (down) 0.12f else 0.35f), base, Colors.shade(base, -0.3f)), cx - r * 0.3f, cy - r * 0.35f, r * 1.45f, floatArrayOf(0f, 0.45f, 1f))
      pen.inner(c, circle, 0f, -3f, 5f, Colors.alpha(Color.BLACK, 0.35f))
      if (down) pen.inner(c, circle, 0f, 5f, 7f, Colors.alpha(Color.BLACK, 0.45f))
      pen.stroke(c, circle, Colors.alpha(Colors.shade(base, -0.45f), 0.8f), 1.6f)
      val gloss = oval(RectF(cx - r * 0.62f, cy - r * 0.86f, cx + r * 0.62f, cy - r * 0.14f))
      pen.linear(c, gloss, intArrayOf(Colors.alpha(Color.WHITE, if (down) 0.25f else 0.55f), Colors.alpha(Color.WHITE, 0f)), cx, cy - r * 0.86f, cx, cy - r * 0.14f)
    }
    rim?.let {pen.stroke(c,circle,it,2.5f)}
    // The held light is part of the cap, so a check that hides the legend still sees it.
    if (down) heldLight(c, pen, circle, color)
    if (legendHidden) { c.restore(); return }
    val ink = Colors.alpha(if (neon) Color.WHITE else labelColor, if(mixed)1f else 0.94f)
    val word = legend.text.orEmpty(); val font = Fonts.rounded(800)
    val size = r * when { legend.letters > 4 -> .5f; legend.letters > 1 -> .62f; else -> 1.02f }
    if (legend.shape == null && Pen.hasPictures(word)) { pen.pictured(c, word, font, size, cx, cy, r * 1.65f, ink); c.restore(); return }
    // A shape takes a single letter's place, at that letter's size and stem weight.
    val letter = legend.shape?.let { FaceShapePaths.outline(it, cx, cy, font, r * 1.02f) }
      ?: Pen.keyName(word, font, size, cx, cy, r)
    if (neon) pen.fillGlow(c, letter, ink, color, 6f) else pen.fillPath(c, letter, ink)
    if(!mixed)pen.inner(c, letter, 0f, 1.2f, 1f, Colors.alpha(Color.BLACK, 0.35f))
    c.restore()
  }

  /** Bottom to top, outside the LCD glass, in controller design units. */
  fun signalDots(c: Canvas, pen: Pen, x: Float, y: Float, quality: Int, cellular: Boolean) {
    val on = if (cellular) Colors.hex("#ff8a3d") else Colors.hex("#4ade80")
    for (i in 0..2) {
      val cy = y + 8 - i * 8
      val dot = circle(x, cy, 2.6f)
      val lit = i < quality
      if (lit) pen.drop(c, dot, 0f, 0f, 5f, on)
      pen.radial(c, dot, if (lit) intArrayOf(Colors.shade(on, .5f), on) else intArrayOf(Colors.hex("#3a3a40"), Colors.hex("#1d1d22")), x - .8f, cy - 1, 5f)
    }
  }

  /** A small indicator lamp (shift lights, status light). */
  fun lamp(c: Canvas, pen: Pen, r: RectF, color: Int, on: Boolean, glow: Boolean) {
    val radius = min(r.width(), r.height()) / 2.4f
    val path = rect(r, radius)
    if (on && glow) pen.drop(c, path, 0f, 0f, 9f, color)
    val k = if (on) color else Colors.mix(color, Color.BLACK, 0.78f)
    pen.linear(c, path, intArrayOf(Colors.shade(k, if (on) 0.55f else 0.2f), k, Colors.shade(k, -0.35f)), 0f, r.top, 0f, r.bottom)
    pen.inner(c, path, 0f, 1f, 1.5f, Colors.alpha(Color.BLACK, 0.55f))
    val shine = rect(RectF(r.left + r.width() * 0.18f, r.top + r.height() * 0.14f, r.left + r.width() * 0.82f, r.top + r.height() * 0.44f), 2f)
    pen.fillPath(c, shine, Colors.alpha(Color.WHITE, if (on) 0.45f else 0.12f))
  }

  /** A word printed on the plastic, pressed into it or [flat]. A translation keeps to its [english]
   *  word's room; with [fit] (design units) it gets that place instead, as the iPhone's `fit` gives it
   *  ([PrintedFit]). */
  fun word(c: Canvas, pen: Pen, text: String, x: Float, y: Float, size: Float, color: Int, light: Boolean, angle: Float = 0f, tracking: Float = 0f, english: String = text, fit: Float = 0f, flat: Boolean = false) {
    val g = if (fit > 0f) Pen.glyphs(text, Fonts.rounded(800), size, 0f, 0f, tracking).also { path ->
      val k = PrintedFit.scale(text, english, RectF().also { path.computeBounds(it, true) }.width(), fit)
      if (k < 1f) path.transform(Matrix().apply { setScale(k, k) })
    } else Pen.glyphsFit(text, english, Fonts.rounded(800), size, 0f, 0f, tracking)
    val m = Matrix()
    m.postRotate(angle)
    m.postTranslate(x, y)
    g.transform(m)
    if (flat) pen.fillPath(c, g, color) else deboss(c, pen, g, color, light)
  }
}

/**
 * A drawn control surface: a design canvas (1000 x 460, the pad's proportions) mapped onto the
 * view, drawn parts rendered once per state, an LCD and the pad's finishes. The wheel and flight
 * modes build on it. Each carries its own LCD, so pairing, menus and messages run on whichever
 * controller is showing. A part that moves with tilt (the wheel, the attitude ball) is a child
 * view of its own: steering only changes that view's rotation, so the rest of the surface is
 * neither re-recorded nor redrawn.
 */
abstract class DrawnSurface(context: Context) : FrameLayout(context) {
  var ignoreSafeInsets = false
  abstract val mode: ControllerMode
  val screen = LCDScreen(context)
  protected val haptics = Haptics.get(context)
  protected val settings = MotionSettings(context)
  protected val density = resources.displayMetrics.density

  var theme = PadTheme.classic
    set(value) { field = value; screen.style = LCDScreen.Style(value.lcdBack, value.lcdInk, value.lcdGlow); themeChanged(); clearSprites(); redraw() }
  protected open fun themeChanged() {}
  var pixelFX = PixelFX.OFF
    set(value) { if(field != value) {field=value;pixelBursts.clear();invalidate()} }
  private val pixelBursts = PixelBursts()
  protected fun pixelBurst(at: P, color: Int) {
    val p=view(at)
    pixelBursts.emit(p[0],p[1],color,pixelFX,max(.5f*density,scale),now())
    invalidate()
  }
  internal var bodyEffectsVisible = true
  protected open val bodyPaths: List<Path> get() = emptyList()
  /** Each module shades only the modules painted before it (the dash over the pods). */
  protected open fun paintBodyShells(c: Canvas, pen: Pen) {
    val paths = bodyPaths
    val plain = if (theme.texture in LookMaterial.BUSY) edgeNames.map { Kit.rect(it.plate.rect(), 10f) } else emptyList()
    paths.forEachIndexed { i, path -> Kit.body(c, pen, path, theme, paths.take(i), plain) }
  }
  /** A name printed on the shell under a pedal or the throttle ([SurfaceLayout.namePlates]). Patches and
   *  a weave stay clear of its [plate], as on the browser's controller. */
  internal class EdgeName(val text: String, val english: String, val tracking: Float, val plate: DesignRect)
  internal open val edgeNames: List<EdgeName> get() = emptyList()
  /** Print lighter than its shell keeps its full colour and lies flat, as MENU and CENTER do. Darker
   *  print is darkened a little and pressed into the shell. */
  protected fun paintEdgeNames(c: Canvas, pen: Pen) {
    val shell = theme.split?.takeIf { it.size == 2 }?.let { Colors.mix(it[0], it[1], 0.5f) } ?: theme.bodyBottom
    val light = LookContrast.printsLight(theme.print, shell)
    for (name in edgeNames) Kit.word(c, pen, name.text, name.plate.centerX(), name.plate.centerY(), 14f, if (light) theme.print else Colors.shade(theme.print, -0.3f),
      theme.controlFX == PadTheme.FX.NONE, tracking = name.tracking, english = name.english, fit = name.plate.width(), flat = light)
  }
  protected open fun paintBodyFittings(c: Canvas, pen: Pen) {}
  /**
   * The glow under the hardware (see [BodyGlow]): every shell, and whatever else stands on the
   * black screen as a body of its own (the wheel, the instrument plate).
   */
  internal val glow = BodyGlow()
  /** The game's colour for this phone's player (see [BodyGlow.player]); null leaves the finish's own grey. */
  var playerColor: Int?
    get() = glow.player
    set(value) { if (glow.player != value) { glow.player = value; invalidate() } }
  internal open val glowPaths: List<Path> get() = bodyPaths
  /** The bodies the glow stops at when their plastic is see-through. */
  internal open val glowCut: List<Path> get() = bodyPaths
  /** Design units per glow point. */
  internal open val glowUnit: Float get() = 1f
  /** Which surface the glow is on, for the finishes whose glow is lighter there ([BodyGlow.SEAMS]). */
  internal open val glowSurface: String? get() = null
  /** The plastic the glow beside it is judged against (the modules; the flight stick's plate). */
  internal open val glowBodies: List<Path> get() = bodyPaths
  /** Fittings that stand on the glow outside the silhouette (the wheel's spokes and hub). */
  internal open val standingOnGlow: List<Path> get() = emptyList()
  /** Replaced whenever the hardware's outline changes. */
  protected open val glowShape: Any get() = geometry
  override fun onDraw(c: Canvas) {
    super.onDraw(c)
    if (scale <= 0f) return
    glow.draw(c, glowShape, canvasW, canvasH, mapping, theme, glowUnit, surface = glowSurface, seeThrough = { glowCut }) { glowPaths }
    drawSprite(c, sprite("body-shells", RectF(0f, 0f, canvasW, canvasH), 0f) { cv, pen ->
      paintBodyShells(cv, pen)
    })
    if (!bodyEffectsVisible) return
    val shell = Path().apply { bodyPaths.forEach { addPath(it) }; transform(mapping) }
    val pass = c.saveLayer(0f,0f,width.toFloat(),height.toFloat(),null); c.clipPath(shell)
    if (effectsOn) {
      FinishPaint.body(c, shell, theme, width.toFloat(), height.toFloat(), now()/1000f)
      FinishPaint.shell(c, shell, theme, width.toFloat(), height.toFloat(), now(), density, mapping, canvasW)
    }
    c.restoreToCount(pass)
    if (!selectCloses && effectsOn && isShown) postInvalidateOnAnimation()
  }
  /**
   * A press's pixel bits, as the gamepad's press light: over the deck, the plates and the pedals,
   * under the keys, the glass and the screen, inside the shells. Each surface calls it between
   * those parts.
   */
  protected fun drawPressLight(c: Canvas) {
    if (pixelBursts.count == 0) return
    val shell = Path().apply { bodyPaths.forEach { addPath(it) }; transform(mapping) }
    val pass = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null); c.clipPath(shell)
    val pixels = pixelBursts.draw(c, now())
    c.restoreToCount(pass)
    if (pixels && isShown) postInvalidateOnAnimation()
  }
  /** A well in one of this surface's shells (see [Kit.recess]). */
  protected fun recess(c: Canvas, pen: Pen, path: Path, color: Int, depth: Float = 1f) =
    Kit.recess(c, pen, path, color, depth) { cv, p -> paintBodyShells(cv, p) }
  /**
   * The dash's small keys (wheel and flight stick), as the gamepad's SELECT, MENU and START are
   * (Kaan, 18 Dec 2026: keys that look like a real controller's): each 60 x 24 pill key at [pills]
   * and round key of radius [r] at [rounds] sits in a shallow well 3 units larger all round, and
   * each of [names] is printed flat at its centre in the finish's print colour, in the gamepad's
   * name font (BACK and DISCONNECT too: their key turns red); ENTER CODE and DISCONNECT smaller for room. The keys
   * themselves are drawn over this ([Kit.rubber] inWell).
   */
  protected fun paintDashKeys(c: Canvas, pen: Pen, pills: List<P>, rounds: List<P>, r: Float, names: List<Pair<String, P>>) {
    val well = Colors.shade(theme.dpadRecess, -0.06f)
    for (at in pills) recess(c, pen, Kit.rect(RectF(at.x - 33, at.y - 15, at.x + 33, at.y + 15), 15f), well, 0.6f)
    for (at in rounds) recess(c, pen, Kit.circle(at.x, at.y, r + 3), well, 0.6f)
    for ((word, at) in names) {
      val size = if (word == "DISCONNECT" || word == "ENTER CODE") 9f else 11f
      // Every name in the print colour: BACK's and DISCONNECT's key turns red, and red print could
      // not be read on dark and mid-tone finishes.
      // Every name prints in the phone's language, as on iPhone; [word] stays the English slot.
      val shown = when (word) {
        "SELECT" -> tr("SELECT"); "START" -> tr("START"); "MENU" -> tr("MENU"); "DISCONNECT" -> tr("DISCONNECT"); "BACK" -> tr("BACK"); "SCAN QR" -> tr("SCAN QR"); "ENTER CODE" -> tr("ENTER CODE")
        "CENTER" -> tr("CENTER"); "LEVEL" -> tr("LEVEL"); else -> word
      }
      pen.fillPath(c, Pen.glyphsFit(L10n.upper(shown), word, Fonts.rounded(700), size, at.x, at.y, tracking = 0.5f, slot = "SELECT"), theme.print)
    }
  }
  var effects = true
    set(value) { if (field != value) { field = value; clearSprites(); redraw() } }
  var attract = false
    set(value) { if (field != value) { field = value; attractStart = now(); invalidate() } }
  var light = ControllerPad.Light.OFF
    set(value) { if (field != value) { field = value; invalidate() }; screen.linkMeaning = ConnectionIndicator.Light.valueOf(value.name).shown }
  var signalDots = 0
    set(value) { if (field != value) { field = value; invalidate() } }
  var cellular = false
    set(value) { if (field != value) { field = value; invalidate() }; screen.cellular = value }
  var instruments = GamepadInstruments.NONE
    set(value) {
      if (field == value) return
      val previous = field
      field = value
      if (previous.lcd != value.lcd || previous.charge?.keys != value.charge?.keys) showLines()
      if (previous.charge != value.charge) bigParts.forEach { it.sync() }
      if (previous.attitude != value.attitude) instrumentsChanged()
      if (previous.rpm != value.rpm || previous.shift != value.shift || previous.stall != value.stall) invalidate()
    }
  protected open fun instrumentsChanged() {}
  private fun showLines() { screen.gameLines = DashReadout.beside(cockpit, instruments.charge, instruments.lcd) }

  // A game's own big buttons (a view's `cockpit`), on the wheel and the flight stick.

  /** The buttons the game asks for, or null for the regular controls. Other buttons under the thumbs
   *  are another controller: nothing stays pressed. The gas that stays and the throttle keep their level. */
  var cockpit: Cockpit? = null
    set(value) {
      if (field == value || mode == ControllerMode.REMOTE) return
      field = value
      bigDown.clear()
      bigParts.forEach { parts.remove(it); removeView(it) }
      bigParts = value?.all.orEmpty().mapIndexed { i, button ->
        BigKeyPart("big:$i", CockpitCap.of(button.look), button, { i in bigDown }, { FaceLegend.text(button.label) })
      }
      bigParts.forEach { addPart(it) }
      screen.dash = value != null
      showLines()
      clearSprites()
      refreshGeometry()
      letGo()
      sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }
  // A tilt sample can arrive every display frame. Local play consumes it synchronously.
  private val practiceSample = Controls()
  protected fun inputSample(): Controls {
    if (!selectCloses) return Controls()
    practiceSample.buttons.fill(0.0)
    return practiceSample
  }

  /** In a small game on the phone the game's own charge moves the line, not a connected game's reading. */
  var practiceCharge: Map<Int, Double>? = null
    set(value) { if (field != value) { field = value; bigParts.forEach { it.sync() } } }

  /** The ones held now, by their place in [SurfaceLayout.big]. */
  protected val bigDown = sortedSetOf<Int>()
  private var bigParts = emptyList<BigKeyPart>()
  /** Every finger and key lets go, as when the controller under them becomes another one. */
  protected open fun letGo() {}
  /** The place in [SurfaceLayout.big] of the button at a standard index, if the game put it there. */
  protected fun bigIndex(index: Int) = geometry.big.indexOfFirst { it.button.index == index }.takeIf { it >= 0 }
  protected fun pressBig(i: Int) {
    bigDown.add(i)
    PressFeedback.press(context, Haptics.Kind.BUTTON)
  }
  protected fun releaseBig(i: Int) { if (bigDown.remove(i)) haptics.play(Haptics.Kind.RELEASE) }
  /** Puts finger [id] on [t] at [p]. */
  internal open fun press(id: Int, t: SurfaceTarget, p: P) {}
  internal fun bigItems(id: String) = geometry.big.mapIndexed { i, key -> keyItem(FaceLegend.text(key.button.label).spokenName, "$id.button${key.button.index}", key.rect.rect(), SurfaceTarget.Big(i)) }

  protected fun practiceShells(): List<Path> = geometry.pods.map { Kit.rect(it.rect(), 30f) } +
    Kit.rect(geometry.bezel.rect(), 16f)

  protected fun paintPracticeRow(c: Canvas, pen: Pen) {
    val keys = listOf(geometry.menu, geometry.center, geometry.start, geometry.select)
    val words = listOf("MENU", if (mode == ControllerMode.WHEEL) "CENTER" else "LEVEL", "START", "BACK")
    paintDashKeys(c, pen, emptyList(), keys, 20f, words.mapIndexed { i, word -> word to P(keys[i].x, keys[i].y + 32) })
  }

  protected fun drawPracticeRow(c: Canvas, start: Boolean, close: Boolean) {
    fun cap(at: P, down: Boolean, red: Boolean) {
      drawSprite(c, sprite("practice:$red:$down", RectF(at.x - 24, at.y - 24, at.x + 24, at.y + 24), 6f) { cv, pen ->
        Kit.rubber(cv, pen, Kit.circle(at.x, at.y, 20f), if (red) Colors.hex("#d93a3f") else theme.rubber, down, inWell = true)
        if (red) Kit.leaveMark(cv, pen, at, 9f, disconnects = false, down = down)
      })
    }
    cap(geometry.start, start, false)
    cap(geometry.select, close, true)
  }

  protected fun paintKeyWell(c: Canvas, pen: Pen, at: P, r: Float) {
    CockpitPaint(c, pen, at, r).well(theme.dpadRecess) { cv, _ -> paintBodyShells(cv, pen) }
  }

  protected fun paintBigWells(c: Canvas, pen: Pen) {
    for (key in geometry.big) paintKeyWell(c, pen, key.center, key.r)
  }

  protected fun paintEngineWell(c: Canvas, pen: Pen) = paintKeyWell(c, pen, geometry.start, CockpitPaint.ENGINE)

  private var engine: BigKeyPart? = null
  private var regularFire: BigKeyPart? = null

  protected fun addEngineKey(pressed: () -> Boolean) {
    engine = BigKeyPart("engine", CockpitCap.START, null, pressed) {
      FaceLegend.text(L10n.upper(if (selectDisconnects) tr("DISCONNECT") else tr("START")))
    }.also { addPart(it) }
  }

  protected fun addFireKey(pressed: () -> Boolean, label: () -> FaceLegend) {
    regularFire = BigKeyPart("fire", CockpitCap.FIRE, null, pressed, label).also { addPart(it) }
  }

  /** A key has its own render node. Travel only transforms cached pictures. Charge only changes
   *  the sweep through the luminous track, with a separate picture for each lighting state. */
  private inner class BigKeyPart(
    private val name: String, private val cap: CockpitCap, private val button: CockpitButton?,
    private val pressed: () -> Boolean, private val label: () -> FaceLegend
  ) : View(context) {
    private val motion = CockpitMotion()
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var ring: Sprite? = null
    private var track: Sprite? = null
    private var light: Sprite? = null
    private var face: Sprite? = null
    private lateinit var at: P
    private var radius = 0f
    private var unit = 0f
    private val bounds = RectF()
    private val faceBounds = RectF()
    private var drawn = false

    fun placeKey(center: P, r: Float, show: Boolean = true) {
      visibility = if (show) VISIBLE else GONE
      if (!show) {
        drawn = false
        return
      }
      at = center
      radius = r
      unit = scale * r / 100
      val reach = 1.04f * r
      bounds.set(at.x - reach, at.y - reach, at.x + reach, at.y + reach)
      val edge = (cap.radius + 6f) * r / 100
      faceBounds.set(at.x - edge, at.y - edge, at.x + edge, at.y + edge)
      val box = RectF(bounds).also { mapping.mapRect(it) }
      val x = floor(box.left).toInt()
      val y = floor(box.top).toInt()
      place(this, x, y, ceil(box.right).toInt() - x, ceil(box.bottom).toInt() - y)
      sync()
    }

    /** Update the latch on each input, even if a release or an empty level falls between frames. */
    fun sync() {
      if (visibility != VISIBLE) return
      val down = pressed()
      val charge = if (cap == CockpitCap.BOOST && button != null) (practiceCharge ?: instruments.charge)?.get(button.index) else null
      if (drawn && down == motion.down && charge == motion.charge) return
      val changed = down != motion.down || (charge == null) != (motion.charge == null)
      val lit = motion.lit
      motion.set(button, down, charge, now(), drawn && ValueAnimator.areAnimatorsEnabled())
      if (changed || lit != motion.lit) clearPictures() else invalidate()
    }

    fun clearPictures() {
      ring = null
      track = null
      face = null
      light = null
      arc.shader = null
      invalidate()
    }

    private fun picture(part: String, area: RectF = bounds, paint: CockpitPaint.() -> Unit) =
      sprite("$name:$part", area, 1f) { cv, pen -> CockpitPaint(cv, pen, at, radius).paint() }

    /** Keep references to this state so a frame of travel does no bitmap lookup or allocation. */
    private fun pictures() {
      val down = motion.down
      val boost = cap == CockpitCap.BOOST
      val active = if (boost) motion.burning else down
      val on = motion.lit
      val needs = if (motion.charge != null && button != null) button.needs.toFloat() else 0f
      ring = picture("collar:$needs") { collar(cap, needs) }
      if (boost) {
        track = picture("arc:$on:$active") { chargeArc(on, active) }
        track?.let {
          arc.shader = BitmapShader(it.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setTranslate(it.left, it.top) })
          }
        }
      }
      if (down || boost) light = picture("lens:$down:$on") { lens(cap, down, on, active) }
      face = picture("face:$down:$on", faceBounds) { plunger(cap, label().takeUnless { legendsHidden }, down, on, active) }
    }

    override fun onDraw(c: Canvas) {
      if (unit <= 0f) return
      val time = now()
      if (!drawn || !ValueAnimator.areAnimatorsEnabled()) {
        motion.set(button, motion.down, motion.charge, time, false)
        drawn = true
      }
      c.translate(-left.toFloat(), -top.toFloat())
      if (face == null) pictures()
      drawSprite(c, ring)
      track?.let { drawCharge(c, it, motion.fill(time)) }
      drawSprite(c, light)
      val depth = motion.depth(time)
      val endpoint = if (motion.down) 1f else 0f
      if (depth != endpoint) {
        val k = cap.face(depth) / cap.face(endpoint)
        c.translate(0f, (CockpitPaint.capY(depth) - CockpitPaint.capY(endpoint)) * unit)
        c.scale(k, k, at.x * scale, at.y * scale + CockpitPaint.capY(endpoint) * unit)
      }
      drawSprite(c, face)
      if (motion.moving(time) && isShown) postInvalidateOnAnimation()
    }

    private fun drawCharge(c: Canvas, full: Sprite, fill: Float) {
      if (fill <= 0f) return
      if (fill >= 1f) return drawSprite(c, full)
      val x = at.x * scale
      val y = at.y * scale + CockpitPaint.COLLAR_Y * unit
      val r = 96 * unit
      val sweep = CockpitPaint.ARC_SWEEP * fill
      // Include the halo before the start. Reuse the halo beyond the full track's tip
      // at the moving end too, so the sector never cuts a hard edge through the blur.
      c.drawArc(x - r, y - r, x + r, y + r, CockpitPaint.ARC_START - 12, 12 + sweep, true, arc)
      if (motion.lit) {
        c.save()
        c.rotate(sweep - CockpitPaint.ARC_SWEEP, x, y)
        c.drawArc(x - r, y - r, x + r, y + r, CockpitPaint.dial(1f), 12f, true, arc)
        c.restore()
      }
    }
  }

  /** A at the bottom, B at the bottom or the four shapes, as on the pad. */
  var labelSet = FaceLabelSet.CLASSIC
    set(value) {
      if (field != value) {
        field = value
        clearSprites()
        redraw()
        // Accessibility names follow the printed letters or shapes.
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        // The home's footer draws the key that plays, which can change with the marking.
        screen.keysChanged()
      }
    }
  /** What the key for a standard button index (0 bottom, 1 right, 2 left, 3 top) shows. */
  fun legend(index: Int) = FaceButtonLabels.legend(index, labelSet, faceLabels)
  /** The key's name in words: its letter, or the shape's name. */
  fun letter(index: Int) = legend(index).name
  /** Pixel checks compare a face key with and without its letter or shape. */
  internal var legendsHidden = false
    set(value) { if (field != value) { field = value; clearSprites(); redraw() } }
  var faceLabels: List<String>? = null
    set(value) {
      if (field != value) {
        field = value
        clearSprites(); redraw()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
      }
    }
  /** Theme colour position (north, east, south, west) for a standard button index. */
  fun colourPosition(index: Int) = FaceButtonLabels.colourPosition(index)
  /** The key that plays on the last computer from the home (the menus' accept key: the bottom one
   *  unless B is printed there), as this controller paints it, for the LCD to draw. */
  open val playKey: LCDKey? get() {
    val index = FaceButtonLabels.acceptIndex(labelSet); val position = colourPosition(index)
    return LCDKey(theme.buttons[position], theme.labels[position], FaceButtonLabels.legend(index, labelSet, null, menu = true))
  }
  var onInput: (Controls) -> Unit = {}
  protected var inputAt: Double? = null
  var onMenu: () -> Unit = {}
  var onPractice: () -> Unit = {}
  var offersPractice = false
    set(value) {
      if (field == value) return
      field = value
      scanChanged()
      invalidate()
      sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }
  /** The key that says DISCONNECT ([selectDisconnects]). It is the phone's own, which no game's button is. */
  var onDisconnect: () -> Unit = {}

  protected var fit = ScreenFit(height = 460f); private set
  protected val canvasW get() = fit.width
  protected val canvasH get() = fit.height
  protected val edge get() = fit.side + 10
  protected val hardware get() = fit.hardware
  private var geometryCache: SurfaceLayout? = null
  internal val geometry: SurfaceLayout
    get() = geometryCache?.takeIf { it.fit == fit && it.mode == mode && it.lock == max(10.0, settings.wheelRange / 2).toFloat() && it.gasStays == settings.gasStays && it.cockpit == cockpit }
      ?: SurfaceLayout(fit, mode, max(10.0, settings.wheelRange / 2).toFloat(), settings.gasStays, cockpit, selectCloses).also { geometryCache = it }
  var selectCloses = false
    set(value) {
      if (field != value) { field = value; clearSprites(); refreshGeometry(); redraw(); scanChanged(); sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) }
    }
  var selectDisconnects = false
    set(value) {
      if (field != value) { field = value; clearSprites(); redraw(); sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) }
    }
  /** Before a game is joined SELECT is SCAN QR (lime, lit, with a breathing ring) and START reads
   *  ENTER CODE (Kaan, 18 Dec 2026). */
  var scansOnSelect = false
    set(value) {
      if (field != value) { field = value; clearSprites(); redraw(); scanChanged(); sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) }
    }
  protected open fun scanChanged() {}
  /** Whether SELECT is showing SCAN QR now. */
  open val scanning get() = scansOnSelect && !selectCloses && !selectDisconnects
  /** SCAN QR's pill, in design units (null: this surface has none). */
  protected open val scanPill: RectF? get() = null
  /** Where SCAN QR sits, seen from the LCD: left of the glass on the dash. */
  open val scanToward: LCDPrompt.Toward get() = if (scanPill == null) LCDPrompt.Toward.None else LCDPrompt.Toward.Left
  /** SCAN QR's glow round its light pipe, in design units (see [Kit.scanRingLight]). */
  protected open val scanGlow get() = Kit.SCAN_RING_GLOW
  /** The lime light round SCAN QR before a game (see [Kit.scanRingLight]). Its centre line is the
   *  key's edge 3 units out, the edge of its well. The wheel and flight stick draw it on their
   *  shells, under the dash's fittings, as on iPhone: the well covers the band's inner half. The
   *  Remote draws it over its fittings and under the key. */
  protected fun drawScanRing(c: Canvas) {
    val pill = scanPill ?: return
    if (!attract || !scanning || scale <= 0f) return
    val r = RectF(pill).apply { inset(-Kit.SCAN_RING_OUT, -Kit.SCAN_RING_OUT) }
    val ring = Path().apply { addRoundRect(r, r.height() / 2, r.height() / 2, Path.Direction.CW) }
    val glow = scanGlow
    val light = sprite("scan-ring:${r.left},${r.top},${r.right},${r.bottom}:$glow", r, Kit.scanRingMargin(glow), "scan-ring", keep = 1) { cv, pen -> Kit.scanRingLight(cv, pen, ring, glow) }
    drawSprite(c, light, alpha = (Kit.scanRingAlpha(now()) * 255).roundToInt())
    if (offersPractice) {
      val remote = this is RemoteSurface
      val area = if (remote) (this as RemoteSurface).remoteLayout.motionKey.rect() else geometry.ends.getOrNull(1)?.rect()
      if (area != null) {
        val margin = if (remote) 3f else 4f
        area.inset(-margin, -margin)
        val lightKey = sprite("practice-ring", area, Kit.scanRingMargin(glow)) { cv, pen ->
          PracticeKey.light(cv, pen, Kit.rect(area, if (remote) area.height() / 2 else 19f), glow)
        }
        drawSprite(c, lightKey, alpha = PracticeKey.alpha(now()))
      }
    }
    if (ValueAnimator.areAnimatorsEnabled() && isShown) postInvalidateOnAnimation()
  }
  protected var scale = 1f
  protected val mapping = Matrix()
  private val inverse = Matrix()
  private var mappedFor: ScreenFit? = null
  protected var attractStart = 0L
  val controlEffectsOn get() = effects && theme.controlFX != PadTheme.FX.NONE && ValueAnimator.areAnimatorsEnabled()
  val effectsOn get() = effects && theme.fx != PadTheme.FX.NONE && ValueAnimator.areAnimatorsEnabled()
  /** The LCD glass, in design units. */
  protected abstract val glass: RectF

  init {
    setBackgroundColor(Color.BLACK)
    setWillNotDraw(false)
    clipChildren = false
    addView(screen)
    screen.scanKeyDirection = { scanToward }
    screen.homeKey = { playKey }
    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    setOnApplyWindowInsetsListener { _, insets -> requestLayout(); insets }
  }

  internal var captureTime: Long? = null
  protected fun now() = if(BuildConfig.DEBUG) captureTime ?: SystemClock.uptimeMillis() else SystemClock.uptimeMillis()

  // Level: where straight ahead is for tilt, from the display's rotation.

  /** The display's rotation (Surface.ROTATION_*), kept fresh by a listener: a 180° turn changes no configuration. */
  private var displayRotation = Surface.ROTATION_90
  /** [Motion.screenAngle] of gravity when the phone is held level on this screen. */
  val level get() = Motion.levelAngle(displayRotation)
  private val displays = context.getSystemService(DisplayManager::class.java)
  private val displayChanged = object : DisplayManager.DisplayListener {
    override fun onDisplayAdded(id: Int) {}
    override fun onDisplayRemoved(id: Int) {}
    override fun onDisplayChanged(id: Int) {
      display?.takeIf { it.displayId == id }?.let { displayRotation = it.rotation; requestApplyInsets(); requestLayout() }
    }
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    haptics.view = this
    display?.let { displayRotation = it.rotation }
    displays?.registerDisplayListener(displayChanged, null)
  }

  // Parts on their own render node (the turning wheel, the attitude ball): laid out by the
  // subclass on the design mapping, redrawn only when their own state changes.

  protected val parts = ArrayList<View>()

  /** Adds a part below the LCD, which stays on top as on the real device. */
  protected fun addPart(part: View) {
    part.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    parts.add(part)
    addView(part, indexOfChild(screen))
  }

  /** Lays out a part (or any child) on a rectangle in view coordinates. */
  protected fun place(v: View, left: Int, top: Int, width: Int, height: Int) {
    v.measure(MeasureSpec.makeMeasureSpec(max(1, width), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(max(1, height), MeasureSpec.EXACTLY))
    v.layout(left, top, left + max(1, width), top + max(1, height))
  }

  /** Places the parts; called on every layout pass, after the mapping is current. */
  protected open fun layoutParts() {}

  /** Redraws the surface and every part (a new finish, effects, labels or mapping). */
  protected fun redraw() {
    invalidate()
    parts.forEach { if (it is BigKeyPart) it.sync() else it.invalidate() }
  }

  /**
   * A part turning or sliding changes nothing a screen reader can read (the controls are virtual
   * nodes), so its moves are not announced: otherwise every accessibility service would get a
   * content change ten times a second while the wheel turns.
   */
  override fun notifySubtreeAccessibilityStateChanged(child: View, source: View, changeType: Int) {
    if (source in parts) return
    super.notifySubtreeAccessibilityStateChanged(child, source, changeType)
  }

  // Sprites (as on the pad): each part rendered once per state on a software canvas.

  protected class Sprite(val bitmap: Bitmap, val left: Float, val top: Float)
  private val sprites = HashMap<String, Sprite>()
  /** Parts with many states keep only their latest few renders. */
  private val recent = HashMap<String, ArrayDeque<String>>()

  protected fun clearSprites() {
    parts.forEach { if (it is BigKeyPart) it.clearPictures() }
    sprites.values.forEach { it.bitmap.recycle() }
    sprites.clear()
    recent.clear()
  }

  override fun onDetachedFromWindow() {
    if (haptics.view === this) haptics.view = null
    displays?.unregisterDisplayListener(displayChanged)
    pixelBursts.clear()
    clearSprites()
    glow.clear()
    super.onDetachedFromWindow()
  }

  /** A sprite for `key`; with `slot`, only the latest `keep` states of that part stay cached. */
  protected fun sprite(key: String, design: RectF, pad: Float, slot: String? = null, keep: Int = 4, draw: (Canvas, Pen) -> Unit): Sprite? {
    sprites[key]?.let { return it }
    if (width == 0 || height == 0 || scale <= 0f) return null
    val r = RectF(design.left - pad, design.top - pad, design.right + pad, design.bottom + pad)
    mapping.mapRect(r)
    val left = floor(r.left)
    val top = floor(r.top)
    val w = max(1, (ceil(r.right) - left).toInt())
    val h = max(1, (ceil(r.bottom) - top).toInt())
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val m = Matrix(mapping)
    m.postTranslate(-left, -top)
    draw(Canvas(bitmap), Pen(m, scale))
    val made = Sprite(bitmap, left, top)
    sprites[key] = made
    if (slot != null) {
      val list = recent.getOrPut(slot) { ArrayDeque() }
      list.remove(key)
      list.addLast(key)
      while (list.size > keep) sprites.remove(list.removeFirst())?.bitmap?.recycle()
    }
    return made
  }

  private val blit = Paint(Paint.FILTER_BITMAP_FLAG)
  protected fun drawSprite(c: Canvas, s: Sprite?, dx: Float = 0f, dy: Float = 0f, alpha: Int = 255) {
    if (s == null || s.bitmap.isRecycled) return
    blit.alpha = alpha
    c.drawBitmap(s.bitmap, s.left + dx, s.top + dy, blit)
  }

  // Layout

  protected open fun fitForView() = if(ignoreSafeInsets)ScreenFit.fitting(width.toFloat(),height.toFloat(),460f) else ScreenFit.fitting(this, 460f)
  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val next = fitForView()
    if (next != mappedFor) {
      mappedFor = next
      fit = next
      scale = fit.scale
      mapping.setScale(scale, scale)
      mapping.invert(inverse)
      clearSprites()
      laidOut()
      redraw()
    }
    val g = RectF(glass).also { mapping.mapRect(it) }
    if (selectCloses) place(screen, g.left.roundToInt(), g.top.roundToInt(), g.width().roundToInt(), g.height().roundToInt())
    else place(screen, g.left.toInt(), g.top.toInt(), g.width().toInt(), g.height().toInt())
    layoutParts()
    engine?.placeKey(geometry.start, CockpitPaint.ENGINE, cockpit != null && !selectCloses)
    regularFire?.placeKey(geometry.fire, CockpitPaint.FLIGHT_FIRE, cockpit == null)
    geometry.big.forEachIndexed { i, key -> bigParts[i].placeKey(key.center, key.r) }
  }

  /** The wheel's range, its gas and a game's own buttons reshape it even when the screen's size is unchanged. */
  fun refreshGeometry() { geometryCache=null; mappedFor=null; requestLayout(); invalidate() }
  /** Called when the design canvas was mapped onto the view again. */
  protected open fun laidOut() {}

  fun design(x: Float, y: Float): P {
    val a = floatArrayOf(x, y)
    inverse.mapPoints(a)
    return P(a[0], a[1])
  }

  fun view(p: P): FloatArray = floatArrayOf(p.x, p.y).also { mapping.mapPoints(it) }

  // Touch: every pointer comes here; the LCD's own touches are forwarded to it.

  private val onScreen = HashSet<Int>()
  override fun onInterceptTouchEvent(ev: MotionEvent) = true

  override fun onTouchEvent(e: MotionEvent): Boolean {
    inputAt=e.eventTime.toDouble()
    try {
    when (e.actionMasked) {
      MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
        val i = e.actionIndex
        val x = e.getX(i)
        val y = e.getY(i)
        val id = e.getPointerId(i)
        if (x >= screen.left && x <= screen.right && y >= screen.top && y <= screen.bottom) {
          onScreen.add(id)
          screen.touch(0, x - screen.left, y - screen.top)
        } else touchDown(id, design(x, y))
      }
      MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
        val id = e.getPointerId(i)
        if (id in onScreen) screen.touch(1, e.getX(i) - screen.left, e.getY(i) - screen.top)
        else touchMove(id, design(e.getX(i), e.getY(i)))
      }
      MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
        val i = e.actionIndex
        val id = e.getPointerId(i)
        if (onScreen.remove(id)) screen.touch(2, e.getX(i) - screen.left, e.getY(i) - screen.top)
        else touchUp(id, design(e.getX(i), e.getY(i)), cancelled = false)
      }
      MotionEvent.ACTION_CANCEL -> {
        if (onScreen.isNotEmpty()) screen.touch(3, 0f, 0f)
        onScreen.clear()
        touchCancelAll()
      }
    }
    return true
    } finally { inputAt=null }
  }

  /** A phone's volume key presses the drawn button at a standard index (0 to 9) as another finger
   *  on it would: [pointer] is the key's own number, never a finger's. False when this controller
   *  has no such button. */
  fun volumeDown(pointer: Int, index: Int, at: Long): Boolean {
    if (!draws(index)) return false
    inputAt = at.toDouble()
    try { pressKey(pointer, index) } finally { inputAt = null }
    return true
  }
  /** The volume key is up again: what it holds here, if anything, is let go. */
  fun volumeUp(pointer: Int, at: Long) {
    inputAt = at.toDouble()
    try { touchUp(pointer, P(0f, 0f), cancelled = false) } finally { inputAt = null }
  }
  /** Whether the button at a standard index is on this controller. */
  abstract fun draws(index: Int): Boolean
  protected abstract fun pressKey(pointer: Int, index: Int)
  /** What is printed on that button, in the player's language. */
  open fun printedName(index: Int): String = if (index < 4) legend(index).shownName else FaceButtonLabels.printed(index)

  protected abstract fun touchDown(id: Int, p: P)
  protected abstract fun touchMove(id: Int, p: P)
  protected abstract fun touchUp(id: Int, p: P, cancelled: Boolean)
  protected abstract fun touchCancelAll()

  /** Gravity in iOS's convention (see [DeviceGravity]); time in seconds, for the tilt filter. */
  open fun loseMotion() {}
  abstract fun motion(g: DeviceGravity, time: Double)
  abstract fun recenter()
  abstract fun reset()

  // Accessibility: controls and menu actions are buttons; menu choices support adjustment.

  /** [clicks]: a press of it sounds and is felt already. */
  internal class AccessItem(val label: String, val id: String, val rect: RectF, val clicks: Boolean = false, val action: () -> Unit)
  internal abstract fun accessItems(): List<AccessItem>
  /** The next finger of a screen reader, whose tap is a press like any other. No finger and no volume key has such a number. */
  private var reader = -2000
  /** A key: a screen reader's tap on it holds [t] for a moment, at [at] or in its middle. */
  internal fun keyItem(label: String, id: String, rect: RectF, t: SurfaceTarget, at: P = P(rect.centerX(), rect.centerY())) = AccessItem(label, id, rect, clicks = true) {
    val finger = reader--
    press(finger, t, at)
    postDelayed({ touchUp(finger, at, cancelled = false) }, 160)
  }
  /** SELECT, which a game's own dash does not have, and START. One of them says DISCONNECT while the game is gone. */
  internal fun endItem(id: String, i: Int, rect: RectF) = if (i == 1 && offersPractice)
    AccessItem(tr("Practice"), "controller.practice", rect) { onPractice() }
  else keyItem(if (i == 0) "L" else "R", if (i == 0) "$id.l" else "$id.r", rect, SurfaceTarget.End(i))
  internal fun selectAndStart(id: String, dash: List<DesignRect>): List<AccessItem> {
    val own = cockpit != null && !selectCloses
    val start = keyItem(if (own && selectDisconnects) tr("Disconnect") else if (scansOnSelect) tr("Enter code") else tr("Start"), "$id.start", dash[2].rect(),
      if (own && selectDisconnects) SurfaceTarget.Leave else SurfaceTarget.Start)
    return if (own) listOf(start) else listOf(keyItem(if (selectDisconnects) tr("Disconnect") else if (selectCloses) tr("Back") else if (scanning) tr("Scan QR code") else tr("Select"),
      "$id.select", dash[1].rect(), if (selectDisconnects) SurfaceTarget.Leave else SurfaceTarget.Select), start)
  }
  /** The D-pad of the wheel and the flight stick, one item a direction as on the gamepad: a screen
   *  reader's tap has no place of its own on the cross. */
  internal fun crossItems(id: String): List<AccessItem> {
    val names = listOf("up" to tr("D-pad up"), "down" to tr("D-pad down"), "left" to tr("D-pad left"), "right" to tr("D-pad right"))
    return geometry.arms(44 * density / scale).mapIndexed { i, r -> keyItem(names[i].second, "$id.${names[i].first}", r.rect(), SurfaceTarget.Cross) }
  }

  /** Centre of an accessibility target in view coordinates (tests and screenshots). */
  fun targetCenter(id: String): FloatArray? = accessItems().firstOrNull { it.id == id }?.let { view(P(it.rect.centerX(), it.rect.centerY())) }

  private inner class Nodes : AccessibilityNodeProvider() {
    private inner class Item(val number: Int, val label: String, val name: String, val rect: RectF,
      val adjustable: Boolean = false, val selected: Boolean = false, val action: () -> Unit)
    private fun items(): List<Item> {
      val out = mutableListOf<Item>()
      accessItems().forEachIndexed { i, a -> out.add(Item(1 + i, a.label, a.id, RectF(a.rect).also { mapping.mapRect(it) }) { if (!a.clicks) PressFeedback.press(context, Haptics.Kind.BUTTON); a.action() }) }
      val m = screen.menu
      if (m != null) for ((index, r) in screen.rowRects) {
        val row = m.rows.getOrNull(index) ?: continue
        out.add(Item(100 + index, row.title + (row.value?.let { ", " + it() } ?: ""), "lcd-row",
          RectF(r).apply { offset(screen.left.toFloat(), screen.top.toFloat()) }, row.adjustable, index == m.cursor) { screen.choose(index) })
      } else out.add(Item(99, screen.readoutActionLabel + ". " + (screen.contentDescription?.toString() ?: tr("Screen")), "lcd", RectF(screen.left.toFloat(), screen.top.toFloat(), screen.right.toFloat(), screen.bottom.toFloat())) { screen.activateReadout() })
      val safe = fit.controls.rect().also { mapping.mapRect(it) }
      return out.filter { it.rect.intersect(safe) }
    }

    override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
      val host = this@DrawnSurface
      if (virtualViewId == View.NO_ID) {
        val info = AccessibilityNodeInfo.obtain(host)
        host.onInitializeAccessibilityNodeInfo(info)
        items().forEach { info.addChild(host, it.number) }
        return info
      }
      val item = items().firstOrNull { it.number == virtualViewId } ?: return null
      val info = AccessibilityNodeInfo.obtain(host, virtualViewId)
      info.setParent(host)
      info.setSource(host, virtualViewId)
      info.packageName = context.packageName
      info.className = if (item.adjustable) android.widget.SeekBar::class.java.name else Button::class.java.name
      info.contentDescription = item.label
      if (item.name == "controller.practice") info.hintText = tr("Small games on this phone")
      info.viewIdResourceName = item.name
      info.isClickable = true
      info.isScrollable = item.adjustable
      info.isSelected = item.selected
      info.isEnabled = true
      info.isVisibleToUser = true
      val location = IntArray(2)
      host.getLocationOnScreen(location)
      val r = Rect(item.rect.left.toInt(), item.rect.top.toInt(), item.rect.right.toInt(), item.rect.bottom.toInt())
      @Suppress("DEPRECATION") info.setBoundsInParent(r)
      r.offset(location[0], location[1])
      info.setBoundsInScreen(r)
      info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
      if (item.adjustable) {
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
      }
      return info
    }

    override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
      if (virtualViewId == View.NO_ID) return this@DrawnSurface.performAccessibilityAction(action, arguments)
      val item = items().firstOrNull { it.number == virtualViewId } ?: return false
      when (action) {
        AccessibilityNodeInfo.ACTION_CLICK -> item.action()
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> {
          if (!item.adjustable) return false
          screen.choose(virtualViewId - 100)
          screen.adjust(if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) 1 else -1)
        }
        else -> return false
      }
      return true
    }
  }

  private val nodes = Nodes()
  override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = nodes
}
