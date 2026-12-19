package controller.plus

/** The D-pad buttons (12 up, 13 down, 14 left, 15 right) for a touch at [angle] degrees from the
 *  centre (0 right, 90 down): eight directions in play; four in menus (the console shape), where a
 *  diagonal would also press left or right, which changes a setting. */
fun dpadDirections(angle: Float, console: Boolean): Set<Int> {
  if (console) return listOf(setOf(15), setOf(13), setOf(14), setOf(12))[((((angle + 360 + 45) % 360) / 90).toInt()).coerceIn(0, 3)]
  val sector = (((angle + 360 + 22.5f) % 360) / 45).toInt()
  return listOf(setOf(15), setOf(15, 13), setOf(13), setOf(13, 14), setOf(14), setOf(14, 12), setOf(12), setOf(12, 15))[sector.coerceIn(0, 7)]
}

/** Menus: a thumb rocking up and down crosses the left or right side of the cross, so once a
 *  finger has pressed up or down, its left and right are ignored until it lifts. Returns the
 *  directions to use and whether this finger has now pressed up or down. */
fun menuDirections(set: Set<Int>, vertical: Boolean): Pair<Set<Int>, Boolean> {
  val now = vertical || set.contains(12) || set.contains(13)
  return Pair(if (now) set - setOf(14, 15) else set, now)
}
