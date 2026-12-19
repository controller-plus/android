package controller.plus

import android.graphics.Path
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

/** Native drawing and JVM geometry checks consume the same curves. */
internal fun contourPath(trace: (BodyContour) -> Unit) = Path().also { path ->
  trace(object : BodyContour {
    override fun move(p: P) { path.moveTo(p.x, p.y) }
    override fun line(p: P) { path.lineTo(p.x, p.y) }
    override fun arc(c: P, radius: Float, start: Float, sweep: Float) {
      path.arcTo(c.x - radius, c.y - radius, c.x + radius, c.y + radius, start, sweep, false)
    }
    override fun curve(control1: P, control2: P, end: P) {
      path.cubicTo(control1.x, control1.y, control2.x, control2.y, end.x, end.y)
    }
    override fun roundedRect(rect: DesignRect, radius: Float) {
      val r = min(radius, min(rect.width(), rect.height()) / 2)
      path.addRoundRect(rect.rect(), r, r, Path.Direction.CW)
    }
    override fun close() { path.close() }
  })
}

internal fun contourPoints(trace: (BodyContour) -> Unit): List<P> = mutableListOf<P>().also { points ->
  trace(object : BodyContour {
    override fun move(p: P) { points.add(p) }
    override fun line(p: P) { points.add(p) }
    override fun arc(c: P, radius: Float, start: Float, sweep: Float) {
      val steps = ceil(abs(sweep) / 1.5f).toInt().coerceAtLeast(1)
      for (i in 1..steps) points.add(c.at(start + sweep * i / steps, radius))
    }
    override fun curve(control1: P, control2: P, end: P) {
      val s = points.last()
      for (i in 1..96) {
        val t = i / 96f; val u = 1 - t
        points.add(P(u*u*u*s.x + 3*u*u*t*control1.x + 3*u*t*t*control2.x + t*t*t*end.x,
          u*u*u*s.y + 3*u*u*t*control1.y + 3*u*t*t*control2.y + t*t*t*end.y))
      }
    }
    override fun roundedRect(rect: DesignRect, radius: Float) {
      val r = min(radius, min(rect.width(), rect.height()) / 2)
      for ((c, start) in listOf(P(rect.right-r, rect.top+r) to -90f, P(rect.right-r, rect.bottom-r) to 0f,
        P(rect.left+r, rect.bottom-r) to 90f, P(rect.left+r, rect.top+r) to 180f)) {
        line(c.at(start, r)); arc(c, r, start, 90f)
      }
    }
    override fun close() {}
  })
}

internal fun List<P>.encloses(p: P): Boolean {
  var inside = false
  for (i in indices) {
    val a = this[i]; val b = this[(i + 1) % size]
    if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
  }
  return inside
}
