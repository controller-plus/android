package controller.plus

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The body glow against the contract (qa/body-glow/CONTRACT.md), measured the way the SDK's
 * testing/body-glow.mjs measures it: on pictures of the real views, with every distance taken
 * by the test itself from a mask of the body's own paths. Nothing here paints a glow.
 */
object GlowMeasure {
  val EDGE_DEPTHS = floatArrayOf(2f, 4f, 6f)

  /** Coverage of [paths] (pixel space), one byte per pixel; [grow] fattens them (pixels). */
  fun mask(paths: List<Path>, w: Int, h: Int, grow: Float = 0f): ByteArray {
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
    val c = Canvas(b)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = grow * 2; strokeJoin = Paint.Join.ROUND }
    for (p in paths) { c.drawPath(p, fill); if (grow > 0) c.drawPath(p, stroke) }
    val buffer = java.nio.ByteBuffer.allocate(b.rowBytes * h); b.copyPixelsToBuffer(buffer); val row = b.rowBytes; b.recycle()
    return ByteArray(w * h) { buffer.get((it / w) * row + it % w) }
  }

  /** Exact Euclidean distance from every pixel to the nearest covered one, and which pixel that is. */
  fun distanceField(covered: BooleanArray, w: Int, h: Int): Pair<FloatArray, IntArray> {
    val inf = 1e12f; val size = w * h
    val column = FloatArray(size); val nearestY = IntArray(size)
    for (x in 0 until w) {
      var last = -1
      for (y in 0 until h) { val i = y * w + x; if (covered[i]) last = y; nearestY[i] = last; column[i] = if (last < 0) inf else ((y - last) * (y - last)).toFloat() }
      last = -1
      for (y in h - 1 downTo 0) { val i = y * w + x; if (covered[i]) last = y; if (last >= 0 && ((last - y) * (last - y)).toFloat() < column[i]) { column[i] = ((last - y) * (last - y)).toFloat(); nearestY[i] = last } }
    }
    val distance = FloatArray(size) { Float.POSITIVE_INFINITY }; val nearest = IntArray(size) { -1 }
    val hull = IntArray(w); val from = FloatArray(w + 1)
    for (y in 0 until h) {
      val row = y * w; var k = -1
      for (x in 0 until w) {
        val f = column[row + x]; if (f >= inf) continue
        var start = Float.NEGATIVE_INFINITY
        while (k >= 0) { val p = hull[k]; start = (f + x * x - column[row + p] - p * p) / (2f * (x - p)); if (start <= from[k]) k-- else break }
        if (k < 0) start = Float.NEGATIVE_INFINITY
        hull[++k] = x; from[k] = start; from[k + 1] = Float.POSITIVE_INFINITY
      }
      if (k < 0) continue
      var j = 0
      for (x in 0 until w) {
        while (from[j + 1] < x) j++
        val p = hull[j]; distance[row + x] = sqrt((x - p) * (x - p) + column[row + p]); nearest[row + x] = nearestY[row + p] * w + p
      }
    }
    return distance to nearest
  }

  class Geometry(val width: Int, val height: Int, val unit: Float, val points: FloatArray, val clear: BooleanArray, val outside: IntArray, val inside: IntArray, val body: ByteArray)

  /** Everything about one layout that does not depend on the finish (the SDK's glowGeometry). */
  fun geometry(width: Int, height: Int, silhouette: List<Path>, unit: Float, bodies: List<Path> = silhouette, ignore: List<Path> = emptyList()): Geometry {
    val size = width * height; val coverage = mask(silhouette, width, height)
    val covered = BooleanArray(size) { coverage[it].toInt() and 0xff >= 128 }
    val (distance, nearest) = distanceField(covered, width, height)
    val skip = if (ignore.isEmpty()) null else mask(ignore, width, height, 6 * unit)
    val body = mask(bodies, width, height)
    val points = FloatArray(size) { -1f }; val clear = BooleanArray(size)
    val outside = ArrayList<Int>(); val inside = ArrayList<Int>()
    for (y in 0 until height) for (x in 0 until width) {
      val i = y * width + x; val n = nearest[i]
      if (covered[i] || (skip != null && skip[i].toInt() != 0) || n < 0) continue
      val edge = (coverage[n].toInt() and 0xff) / 255f - .5f
      val d = max(0f, distance[i] - edge) / unit
      points[i] = d; clear[i] = distance[i] >= 2
      if (d >= 1.5f && d < 2.5f) {
        val nx = n % width; val ny = n / width; val length = max(distance[i], 1f)
        val within = ArrayList<Int>()
        for (depth in EDGE_DEPTHS) {
          val ix = (nx + (x - nx) / length * (edge - depth * unit)).roundToInt(); val iy = (ny + (y - ny) / length * (edge - depth * unit)).roundToInt()
          if (ix in 0 until width && iy in 0 until height && body[iy * width + ix].toInt() and 0xff == 255) within.add(iy * width + ix)
        }
        if (within.isNotEmpty()) { outside.add(i); while (within.size < EDGE_DEPTHS.size) within.add(within[0]); inside.addAll(within) }
      }
    }
    return Geometry(width, height, unit, points, clear, outside.toIntArray(), inside.toIntArray(), coverage)
  }

  class Result {
    var near = 255.0; var far = 0.0; var profileWorst = 0.0; var profileMean = 0.0; var step = 0.0
    var samples = 0; var low = 0; var lowShare = 0.0; var lowest = 255; var longestLow = 0.0
    /** Where the largest step is: pixel, glow points out, and the two pixels' channels. */
    var stepAt = ""
    override fun toString() = "8pt %.1f, 60pt %.1f, profile worst %.1f mean %.2f, step %.2f%s, outline low %.1f%% (lowest %d, longest %.0f pt)".format(near, far, profileWorst, profileMean, step, if (stepAt.isEmpty()) "" else " at $stepAt", lowShare * 100, lowest, longestLow)
  }
  fun lum(c: Int) = .2126 * Color.red(c) + .7152 * Color.green(c) + .0722 * Color.blue(c)
  /** Measures one picture (packed ARGB, the geometry's size) against the glow colour [color]. */
  fun measure(g: Geometry, pixels: IntArray, color: Int): Result {
    val r = Result(); val w = g.width; val size = w * g.height
    var sum = 0.0; var count = 0
    val rgb = doubleArrayOf(Color.red(color).toDouble(), Color.green(color).toDouble(), Color.blue(color).toDouble())
    for (i in 0 until size) {
      val d = g.points[i]; if (d < 0) continue
      val px = pixels[i]; val l = lum(px)
      if (d in 7.5f..8.5f) r.near = min(r.near, l)
      if (d >= 60) r.far = max(r.far, l)
      if (!g.clear[i]) continue
      val a = BodyGlow.alpha(d).toDouble()
      val error = maxOf(abs(Color.red(px) - rgb[0] * a), abs(Color.green(px) - rgb[1] * a), abs(Color.blue(px) - rgb[2] * a))
      sum += error; count++; r.profileWorst = max(r.profileWorst, error)
      for (j in intArrayOf(i + 1, i + w)) {
        if (j >= size || (j == i + 1 && i % w + 1 >= w) || !g.clear[j] || g.points[j] < 0) continue
        val step = abs(lum(pixels[j]) - l)
        if (step > r.step) {
          r.step = step; val q = pixels[j]
          r.stepAt = "%d,%d %.1f pt %d,%d,%d|%d,%d,%d".format(i % w, i / w, d, Color.red(px), Color.green(px), Color.blue(px), Color.red(q), Color.green(q), Color.blue(q))
        }
      }
    }
    r.profileMean = if (count > 0) sum / count else 0.0
    val low = BooleanArray(size); r.samples = g.outside.size
    val depths = EDGE_DEPTHS.size
    for (k in g.outside.indices) {
      val p = pixels[g.outside[k]]; var difference = 0
      for (j in 0 until depths) { val q = pixels[g.inside[k * depths + j]]; difference = maxOf(difference, abs(Color.red(q) - Color.red(p)), abs(Color.green(q) - Color.green(p)), abs(Color.blue(q) - Color.blue(p))) }
      r.lowest = min(r.lowest, difference)
      if (difference < 12) { r.low++; low[g.outside[k]] = true }
    }
    r.lowShare = if (g.outside.isEmpty()) 0.0 else r.low.toDouble() / g.outside.size
    r.longestLow = longestRun(g, low)
    return r
  }
  /** The longest unbroken run of [low] outline samples, in glow points (it clears [low]). */
  fun longestRun(g: Geometry, low: BooleanArray): Double {
    val w = g.width; val reach = max(1, ceil(g.unit / 2).toInt()); var longest = 0.0
    val stack = ArrayDeque<Int>()
    for (o in g.outside) {
      if (!low[o]) continue
      var area = 0; low[o] = false; stack.addLast(o)
      while (stack.isNotEmpty()) {
        val i = stack.removeLast(); val x = i % w; val y = i / w; area++
        for (dy in -reach..reach) for (dx in -reach..reach) {
          val xx = x + dx; val yy = y + dy; if (xx < 0 || yy < 0 || xx >= w || yy >= g.height) continue
          val j = yy * w + xx; if (low[j]) { low[j] = false; stack.addLast(j) }
        }
      }
      longest = max(longest, area / (g.unit * g.unit).toDouble())
    }
    return longest
  }
}
