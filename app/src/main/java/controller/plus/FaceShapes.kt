package controller.plus

import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The four shapes of "Shapes (PlayStation style)", as outlines the painters fill exactly like a
 * letter's glyph: same ink, same glow, same inner shadow. Nothing here is a typed character.
 *
 * Geometry (shared with the browser controller and the iPhone app): centre lines in units of
 * the face cap's radius, stroked with round caps and round joins.
 * - Cross: two strokes between (-0.31, -0.31) and (0.31, 0.31), and (-0.31, 0.31) and (0.31, -0.31).
 * - Circle: centre-line radius 0.37.
 * - Square: centre-line half side 0.31.
 * - Triangle: pointing up, centre-line circumradius 0.42.
 * Each shape's centre of mass is the cap's centre. For the triangle that is its centroid, not the
 * middle of its bounding box: the apex sits 0.42 above the centre, the base 0.21 below.
 *
 * This object is plain arithmetic, so the geometry is checked without a device.
 */
object FaceShapeGeometry {
  const val CROSS_REACH = 0.31f
  const val CIRCLE_RADIUS = 0.37f
  const val SQUARE_HALF = 0.31f
  const val TRIANGLE_RADIUS = 0.42f
  /** Face letters are drawn at this many cap radii, so a shape that replaces a letter of size
   *  `s` is sized for a cap of radius `s / LETTER_SIZE`. */
  const val LETTER_SIZE = 1.02f

  /** One step of an outline. Angles are degrees, clockwise on screen from the x axis. */
  sealed interface Step
  data class Move(val x: Float, val y: Float) : Step
  data class Line(val x: Float, val y: Float) : Step
  data class Arc(val cx: Float, val cy: Float, val r: Float, val start: Float, val sweep: Float) : Step
  data class Ring(val cx: Float, val cy: Float, val r: Float, val clockwise: Boolean) : Step
  data object Close : Step

  private fun dir(degrees: Float): Pair<Float, Float> {
    val a = Math.toRadians(degrees.toDouble())
    return cos(a).toFloat() to sin(a).toFloat()
  }

  /**
   * The filled outline of a shape whose centre lines are stroked [stroke] wide. [unit] is the
   * cap's radius (or, for smaller lettering, the letter size divided by [LETTER_SIZE]). One
   * closed outline per edge with holes wound the other way, so it fills the same under either
   * fill rule and never overlaps itself.
   */
  fun outline(shape: FaceShape, cx: Float, cy: Float, unit: Float, stroke: Float): List<Step> {
    val h = stroke / 2
    val out = ArrayList<Step>()
    when (shape) {
      FaceShape.CIRCLE -> {
        val r = CIRCLE_RADIUS * unit
        out += Ring(cx, cy, r + h, true)
        if (r > h) out += Ring(cx, cy, r - h, false)
      }
      FaceShape.SQUARE -> {
        // Round joins: the outer corners are arcs of radius h around the centre line's corners.
        val s = SQUARE_HALF * unit; val o = s + h; val i = s - h
        out += Move(cx - s, cy - o); out += Line(cx + s, cy - o); out += Arc(cx + s, cy - s, h, -90f, 90f)
        out += Line(cx + o, cy + s); out += Arc(cx + s, cy + s, h, 0f, 90f)
        out += Line(cx - s, cy + o); out += Arc(cx - s, cy + s, h, 90f, 90f)
        out += Line(cx - o, cy - s); out += Arc(cx - s, cy - s, h, 180f, 90f); out += Close
        if (i > 0) { out += Move(cx - i, cy - i); out += Line(cx - i, cy + i); out += Line(cx + i, cy + i); out += Line(cx + i, cy - i); out += Close }
      }
      FaceShape.TRIANGLE -> {
        // The outer edge is an arc of radius h around each corner of the centre line, joined by
        // straight edges; the inner edge is the sharp triangle of circumradius R - stroke.
        val radius = TRIANGLE_RADIUS * unit
        for (k in 0..2) {
          val at = -90f + 120f * k; val (vx, vy) = dir(at); val (sx, sy) = dir(at - 60f)
          val x = cx + vx * radius; val y = cy + vy * radius
          out += if (k == 0) Move(x + sx * h, y + sy * h) else Line(x + sx * h, y + sy * h)
          out += Arc(x, y, h, at - 60f, 120f)
        }
        out += Close
        if (radius > stroke) {
          val inner = (0..2).map { val (vx, vy) = dir(-90f + 120f * it); (cx + vx * (radius - stroke)) to (cy + vy * (radius - stroke)) }
          out += Move(inner[0].first, inner[0].second); out += Line(inner[2].first, inner[2].second); out += Line(inner[1].first, inner[1].second); out += Close
        }
      }
      FaceShape.CROSS -> {
        // Two round-capped strokes as one outline: four arms around the centre, each ending in
        // a half circle, meeting in square inner corners.
        val reach = CROSS_REACH * unit * sqrt(2f)
        for (k in 0..3) {
          val at = 45f + 90f * k; val (dx, dy) = dir(at); val (nx, ny) = dir(at + 90f)
          fun x(along: Float, across: Float) = cx + dx * along + nx * across
          fun y(along: Float, across: Float) = cy + dy * along + ny * across
          out += if (k == 0) Move(x(h, -h), y(h, -h)) else Line(x(h, -h), y(h, -h))
          out += Line(x(reach, -h), y(reach, -h)); out += Arc(x(reach, 0f), y(reach, 0f), h, at - 90f, 180f)
          out += Line(x(h, h), y(h, h))
        }
        out += Close
      }
    }
    return out
  }

  /** How far the shape's ink reaches from its centre. */
  fun reach(shape: FaceShape, unit: Float, stroke: Float) = stroke / 2 + unit * when (shape) {
    FaceShape.CIRCLE -> CIRCLE_RADIUS
    FaceShape.SQUARE -> SQUARE_HALF * sqrt(2f)
    FaceShape.TRIANGLE -> TRIANGLE_RADIUS
    FaceShape.CROSS -> CROSS_REACH * sqrt(2f)
  }

  /** Distance from a point to a shape's centre line, in units of the cap's radius. */
  fun centreLineDistance(shape: FaceShape, x: Double, y: Double): Double {
    fun segment(ax: Double, ay: Double, bx: Double, by: Double): Double {
      val dx = bx - ax; val dy = by - ay
      val t = max(0.0, min(1.0, ((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)))
      return hypot(x - ax - t * dx, y - ay - t * dy)
    }
    fun polygon(points: List<Pair<Double, Double>>) = points.indices.minOf { i ->
      val a = points[i]; val b = points[(i + 1) % points.size]; segment(a.first, a.second, b.first, b.second)
    }
    val q = SQUARE_HALF.toDouble(); val k = CROSS_REACH.toDouble(); val t = TRIANGLE_RADIUS.toDouble()
    return when (shape) {
      FaceShape.CROSS -> min(segment(-k, -k, k, k), segment(-k, k, k, -k))
      FaceShape.CIRCLE -> abs(hypot(x, y) - CIRCLE_RADIUS)
      FaceShape.SQUARE -> polygon(listOf(-q to -q, q to -q, q to q, -q to q))
      FaceShape.TRIANGLE -> polygon(listOf(0.0 to -t, t * sqrt(3.0) / 2 to t / 2, -t * sqrt(3.0) / 2 to t / 2))
    }
  }

  /** Whether the stroked shape covers a point given relative to its centre, in the same units as [unit]. */
  fun covers(shape: FaceShape, x: Double, y: Double, unit: Double, stroke: Double) =
    centreLineDistance(shape, x / unit, y / unit) * unit <= stroke / 2
}

/** The outlines as paths, and the letter stems that give the shapes their weight. */
object FaceShapePaths {
  private val stems = HashMap<String, Float>()

  /**
   * The stem of a letter font at a size: the width of its capital I, which is one plain stem in
   * the rounded and sans faces the controller prints with. The shapes are stroked this wide, so
   * they weigh the same as the letters they replace.
   */
  fun stem(typeface: Typeface, size: Float): Float = synchronized(stems) {
    stems.getOrPut("${System.identityHashCode(typeface)}|${"%.2f".format(java.util.Locale.ROOT, size)}") {
      val bounds = RectF()
      Pen.glyphs("I", typeface, size, 0f, 0f).computeBounds(bounds, true)
      // A face without the glyph falls back to the weight the contract names.
      if (bounds.width() > 0f && bounds.width().isFinite()) bounds.width() else size / FaceShapeGeometry.LETTER_SIZE * 0.15f
    }
  }

  /** The shape that takes the place of a letter of [letterSize] set in [typeface]. */
  fun outline(shape: FaceShape, cx: Float, cy: Float, typeface: Typeface, letterSize: Float, extraStroke: Float = 0f) =
    outline(shape, cx, cy, letterSize / FaceShapeGeometry.LETTER_SIZE, stem(typeface, letterSize) + extraStroke)

  fun outline(shape: FaceShape, cx: Float, cy: Float, unit: Float, stroke: Float): Path = Path().apply {
    for (step in FaceShapeGeometry.outline(shape, cx, cy, unit, stroke)) when (step) {
      is FaceShapeGeometry.Move -> moveTo(step.x, step.y)
      is FaceShapeGeometry.Line -> lineTo(step.x, step.y)
      is FaceShapeGeometry.Arc -> arcTo(RectF(step.cx - step.r, step.cy - step.r, step.cx + step.r, step.cy + step.r), step.start, step.sweep, false)
      is FaceShapeGeometry.Ring -> addCircle(step.cx, step.cy, step.r, if (step.clockwise) Path.Direction.CW else Path.Direction.CCW)
      FaceShapeGeometry.Close -> close()
    }
  }
}

/**
 * The menu's two keys (Kaan, 18 Dec 2026: "don't have X O - have YES / BACK etc. - or maybe icons
 * ... on the green one a confirm icon - on the red one a back / cancel icon"): whatever letters or
 * shapes the buttons show in a game, in a menu the key that accepts is green with a check mark and
 * the key that goes back is red with a back arrow. The LCD draws the same keys where it names them.
 *
 * Colours and geometry (shared with the iPhone app), in units of the cap's radius, y down:
 * - The accept key is green #24884a (white on the brighter #2f9b55 measured only 2.8:1 under the
 *   gloss), the back key red #d93a3f; both marks are white.
 * - Check mark: centre line through (-0.36, 0.02), (-0.10, 0.28) and (0.38, -0.26), stroked with
 *   round caps and joins as wide as the stem of the letter it replaces.
 * - Back arrow: the BACK key's hooked arrow at s = 0.44 r, centred on the cap as it is (its ink
 *   box is centred); its shaft stroked as wide as the letter's stem, its head filled.
 */
enum class MenuKeyIcon(
  /** The cap's colour, the same in every finish. */
  val cap: Int,
  /** The key's name in words, for screen readers. */
  val title: String,
  /** How the key is written where text stands for it (tests, logs): never drawn as a character. */
  val token: String,
) {
  CONFIRM(0xFF24884A.toInt(), "OK", "✓"), BACK(0xFFD93A3F.toInt(), "Back", "↩");

  /** [title] in the player's language. */
  val shown get() = if (this == CONFIRM) tr("OK") else tr("Back")

  /** The mark as one filled outline on a cap of radius [r] centred on ([cx], [cy]), its lines [stroke] wide. */
  fun outline(cx: Float, cy: Float, r: Float, stroke: Float): Path {
    val pen = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
      style = android.graphics.Paint.Style.STROKE; strokeWidth = stroke
      strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
    }
    val out = Path()
    when (this) {
      CONFIRM -> {
        val tick = Path()
        CHECK.forEachIndexed { i, (x, y) -> if (i == 0) tick.moveTo(cx + x * r, cy + y * r) else tick.lineTo(cx + x * r, cy + y * r) }
        val stroked = Path(); pen.getFillPath(tick, stroked)
        out.op(stroked, Path.Op.UNION)
      }
      BACK -> {
        val (shaft, head) = backArrow(cx, cy, BACK_SCALE * r)
        val stroked = Path(); pen.getFillPath(shaft, stroked)
        out.op(stroked, Path.Op.UNION); out.op(head, Path.Op.UNION)
      }
    }
    return out
  }

  companion object {
    /** The check mark's centre line, in cap radii (y down). */
    val CHECK = listOf(-0.36f to 0.02f, -0.10f to 0.28f, 0.38f to -0.26f)
    /** The back arrow's size on a cap: s = 0.44 r. */
    const val BACK_SCALE = 0.44f

    /**
     * The back arrow centred on ([cx], [cy]), [s] being half its key's radius: a hooked shaft to
     * stroke and a head to fill. The BACK key in MENU's place draws the same arrow.
     */
    fun backArrow(cx: Float, cy: Float, s: Float): Pair<Path, Path> {
      val shaft = Path().apply {
        moveTo(cx - s * 0.25f, cy + s * 0.7f)
        lineTo(cx + s * 0.2f, cy + s * 0.7f)
        arcTo(RectF(cx + s * 0.2f - s * 0.55f, cy + s * 0.15f - s * 0.55f, cx + s * 0.2f + s * 0.55f, cy + s * 0.15f + s * 0.55f), 90f, -180f)
        lineTo(cx - s * 0.55f, cy - s * 0.4f)
      }
      val head = Path().apply {
        moveTo(cx - s, cy - s * 0.4f); lineTo(cx - s * 0.4f, cy - s * 0.85f); lineTo(cx - s * 0.4f, cy + s * 0.05f); close()
      }
      return shaft to head
    }
  }
}
