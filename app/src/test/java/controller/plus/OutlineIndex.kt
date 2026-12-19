package controller.plus

import kotlin.math.floor

/**
 * A closed outline (a traced shell or polygon) that answers "is this point inside?" exactly as
 * ContourGeometry's `List<P>.encloses` does (the same even-odd crossing test, edge by edge, with
 * the same arithmetic), but only over the edges whose rows can cross the point: the edges are
 * filed into horizontal bands once, so a check reads a few edges instead of all of them.
 */
internal class OutlineIndex(private val points: List<P>, private val bands: Int = 64) {
  private val top = points.minOf { it.y }
  private val bottom = points.maxOf { it.y }
  private val height = ((bottom - top) / bands).takeIf { it > 0f } ?: 1f
  private val band: Array<IntArray>

  init {
    val lists = Array(bands) { mutableListOf<Int>() }
    for (i in points.indices) {
      val a = points[i]; val b = points[(i + 1) % points.size]
      // An edge counts for a row y when min(a.y, b.y) <= y < max(a.y, b.y): file it in every band
      // that range touches (the band of a value is monotonic in it, so no crossing is missed).
      for (k in bandOf(minOf(a.y, b.y))..bandOf(maxOf(a.y, b.y))) lists[k].add(i)
    }
    band = Array(bands) { lists[it].toIntArray() }
  }

  private fun bandOf(y: Float) = floor((y - top) / height).toInt().coerceIn(0, bands - 1)

  fun encloses(p: P) = contains(p.x, p.y)

  fun contains(x: Float, y: Float): Boolean {
    if (y < top || y > bottom) return false
    var inside = false
    for (i in band[bandOf(y)]) {
      val a = points[i]; val b = points[(i + 1) % points.size]
      if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) inside = !inside
    }
    return inside
  }
}
