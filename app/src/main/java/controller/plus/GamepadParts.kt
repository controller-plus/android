package controller.plus

import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Build your own controller: a left part, a right part and a shoulder row on the pad's body.
 * A side can hold two parts: a stick or a D-pad under its buttons, or one of those two under the
 * other. Such a side is a part of its own ("buttons-9-over-stick").
 * The developer kit's web/gamepad-parts.mjs (with the pieces of gamepad-layout.mjs it needs),
 * ported number for number: ids, names, default targets, geometry and fitting. Pure numbers in
 * Double, as in the browser, so every fitting decision falls the same way; GamepadPartsTest
 * checks this file against the kit's own output (parts-vectors.json). The four built-in layouts
 * are named combinations and keep their own code path in [PadLayout]; drawing is ControllerPad's.
 */
object GamepadParts {
  data class Pt(val x: Double, val y: Double) { fun p() = P(x.toFloat(), y.toFloat()) }
  /** A box as the kit writes it: [x, y, width, height]. */
  data class Box(val x: Double, val y: Double, val w: Double, val h: Double) {
    fun rect() = DesignRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
  }
  data class Bounds(val left: Double, val top: Double, val right: Double, val bottom: Double)
  /** The canvas a layout fills, in design units: its size, points per unit, the room the
   *  controls keep at the sides and the bottom, and where the shell may go. */
  data class Screen(val w: Double, val h: Double, val scale: Double, val side: Double, val bottom: Double, val bounds: Bounds)

  /** A combination: a part per side, the shoulder row, and a game's names and colours. */
  data class Parts(val left: String, val right: String, val shoulders: String,
                   val names: Map<String, String>? = null, val colors: Map<String, Int>? = null) {
    operator fun get(side: String) = if (side == "left") left else right
    /** The combination without its names and colours. */
    val plain get() = Parts(left, right, shoulders)
    val key get() = "$left+$right+$shoulders"
    fun json(): JSONObject = JSONObject().put("left", left).put("right", right).put("shoulders", shoulders).apply {
      names?.let { put("names", JSONObject(it as Map<*, *>)) }
      colors?.let { put("colors", JSONObject(it as Map<*, *>)) }
    }
  }

  /** The first nine are the parts every phone that knows parts has; the rest are two parts on a side. */
  val PART_IDS = listOf("dpad", "stick", "stick-dpad", "buttons-2", "buttons-4", "buttons-6", "buttons-9", "stick-buttons", "none",
    "dpad-over-stick", "buttons-2-over-stick", "buttons-2-over-dpad", "buttons-4-over-dpad", "buttons-6-over-stick", "buttons-6-over-dpad", "buttons-9-over-stick", "buttons-9-over-dpad")
  val SHOULDER_IDS = listOf("none", "lr", "lr-triggers")
  /** The parts a picker offers first: one part each. Every other part is one of these with a second under it. */
  val FIRST_IDS = listOf("dpad", "stick", "buttons-2", "buttons-4", "buttons-6", "buttons-9", "none")
  /** What a side's second part can be. */
  val SECOND_IDS = listOf("stick", "dpad")
  /** The two parts of a side that has two: the upper one, then the one under it. */
  private val PAIRS = linkedMapOf(
    "stick-dpad" to listOf("stick", "dpad"), "stick-buttons" to listOf("buttons-4", "stick"), "dpad-over-stick" to listOf("dpad", "stick"),
    "buttons-2-over-stick" to listOf("buttons-2", "stick"), "buttons-2-over-dpad" to listOf("buttons-2", "dpad"), "buttons-4-over-dpad" to listOf("buttons-4", "dpad"),
    "buttons-6-over-stick" to listOf("buttons-6", "stick"), "buttons-6-over-dpad" to listOf("buttons-6", "dpad"),
    "buttons-9-over-stick" to listOf("buttons-9", "stick"), "buttons-9-over-dpad" to listOf("buttons-9", "dpad"))
  val PART_NAMES = linkedMapOf("dpad" to "D-pad", "stick" to "Stick", "stick-dpad" to "Stick over D-pad", "buttons-2" to "Two buttons",
    "buttons-4" to "Four buttons", "buttons-6" to "Six buttons", "buttons-9" to "Nine buttons", "stick-buttons" to "Stick with four buttons", "none" to "Nothing",
    "dpad-over-stick" to "D-pad over stick", "buttons-2-over-stick" to "Two buttons over stick", "buttons-2-over-dpad" to "Two buttons over D-pad",
    "buttons-4-over-dpad" to "Four buttons over D-pad", "buttons-6-over-stick" to "Six buttons over stick", "buttons-6-over-dpad" to "Six buttons over D-pad",
    "buttons-9-over-stick" to "Nine buttons over stick", "buttons-9-over-dpad" to "Nine buttons over D-pad")
  /** Short enough for one LCD row's value. */
  val PART_SHORT = linkedMapOf("dpad" to "D-pad", "stick" to "Stick", "stick-dpad" to "Stick+Dpad", "buttons-2" to "2 buttons",
    "buttons-4" to "4 buttons", "buttons-6" to "6 buttons", "buttons-9" to "9 buttons", "stick-buttons" to "Stick+4", "none" to "Nothing",
    "dpad-over-stick" to "Dpad+Stick", "buttons-2-over-stick" to "2+Stick", "buttons-2-over-dpad" to "2+D-pad", "buttons-4-over-dpad" to "4+D-pad",
    "buttons-6-over-stick" to "6+Stick", "buttons-6-over-dpad" to "6+D-pad", "buttons-9-over-stick" to "9+Stick", "buttons-9-over-dpad" to "9+D-pad")
  val SHOULDER_NAMES = linkedMapOf("none" to "No shoulder keys", "lr" to "L and R", "lr-triggers" to "L and R with triggers")
  val SHOULDER_SHORT = linkedMapOf("none" to "None", "lr" to "L R", "lr-triggers" to "L R L2 R2")
  /** Today's layouts are named combinations. */
  val NAMED_PARTS = linkedMapOf("classic" to Parts("dpad", "buttons-4", "lr"), "full" to Parts("stick-dpad", "stick-buttons", "lr-triggers"),
    "stick" to Parts("stick", "buttons-4", "lr"), "two" to Parts("dpad", "buttons-2", "lr"))
  val PART_HELP = linkedMapOf("part-left" to "What sits under your left thumb.", "part-right" to "What sits under your right thumb.",
    "part-shoulders" to "The keys on top: none, L and R, or with L2 and R2.",
    "part-left-2" to "A stick or a D-pad under the left part, further in.", "part-right-2" to "A stick or a D-pad under the right part, further in.")
  /** The standard gamepad's buttons, in input order. */
  val BUTTONS = listOf("face.south", "face.east", "face.west", "face.north", "shoulder.left", "shoulder.right", "trigger.left", "trigger.right",
    "menu.select", "menu.start", "stick.left.press", "stick.right.press", "dpad.up", "dpad.down", "dpad.left", "dpad.right")

  private val SIDES = listOf("left", "right")
  private val DIAMOND = listOf("face.south", "face.east", "face.west", "face.north")
  private class ButtonPart(val natural: List<String?>, val names: List<String>? = null, val colors: List<Int>? = null)
  /** The colour of a button that has none on a gamepad: dark rubber, like the D-pad. */
  const val RUBBER = 4
  /** Slot order, the gamepad button each slot takes when it is free, and the printed defaults.
   *  A letter has the colour it has on the gamepad. */
  private val BUTTON_PARTS = mapOf(
    "buttons-2" to ButtonPart(listOf("face.south", "face.east")),
    "buttons-4" to ButtonPart(DIAMOND),
    "buttons-6" to ButtonPart(listOf("face.south", "face.east", null, "face.west", "face.north", null), listOf("A", "B", "C", "X", "Y", "Z"), listOf(1, 2, RUBBER, 0, 3, RUBBER)),
    "buttons-9" to ButtonPart(DIAMOND + List(5) { null }, (1..9).map { "$it" }, List(9) { RUBBER }),
  )
  /** A finish lists its four button colours top, right, bottom, left. */
  private val FACE_COLOR = mapOf("face.north" to 0, "face.east" to 1, "face.south" to 2, "face.west" to 3)
  val TARGET_NAMES = mapOf("shoulder.left" to "L", "shoulder.right" to "R", "trigger.left" to "L2", "trigger.right" to "R2",
    "stick.left.press" to "L3", "stick.right.press" to "R3")
  private val NAME = Regex("^[!-~]{1,3}$")

  /** What can go under a part: a stick or a D-pad under buttons, a D-pad under a stick, a stick under a D-pad. */
  fun under(first: String): List<String> = if (first in BUTTON_PARTS) SECOND_IDS else if (first == "stick") listOf("dpad") else if (first == "dpad") listOf("stick") else emptyList()
  /**
   * The part that is [first] with [second] under it ("buttons-9" and "stick" give
   * "buttons-9-over-stick"), [first] itself when nothing can or does go under it, null for an
   * unknown first part. Buttons always sit on top: a stick or a D-pad named first goes under them.
   */
  fun pairPart(first: String, second: String? = null): String? {
    var a = first; var b = second
    if (b != null && b in BUTTON_PARTS && a in SECOND_IDS) { val below = a; a = b; b = below }
    if (a !in FIRST_IDS) return null
    return PAIRS.entries.firstOrNull { (_, pair) -> pair[0] == a && pair[1] == b }?.key ?: a
  }
  /** The one or two parts a part id is, the upper one first; none for "none". */
  fun sideParts(id: String): List<String> = PAIRS[id] ?: if (id == "none") emptyList() else listOf(id)
  /** A side as a picker shows it: its first part and the one under it, "none" where there is none. */
  fun sideChoice(parts: Parts, side: String): Pair<String, String> = sideParts(parts[side]).let { (it.getOrNull(0) ?: "none") to (it.getOrNull(1) ?: "none") }
  /** Whether a side of a combination is two parts beyond the two every phone has always had. */
  fun needsTwoParts(parts: Parts) = SIDES.any { PART_IDS.indexOf(parts[it]) > 8 }
  /** The buttons of a side's part (a side has at most one buttons part), or null. */
  private fun buttonsSpec(part: String) = sideParts(part).firstNotNullOfOrNull { BUTTON_PARTS[it] }

  fun partsOfLayout(id: String) = NAMED_PARTS[id]
  /** The built-in layout a combination is, or null. Names and colours do not matter here. */
  fun namedLayout(parts: Parts?): String? =
    if (parts == null) null else NAMED_PARTS.entries.firstOrNull { (_, p) -> p.left == parts.left && p.right == parts.right && p.shoulders == parts.shoulders }?.key
  private fun buttonIds(parts: Parts) = SIDES.flatMap { side -> (buttonsSpec(parts[side])?.natural ?: emptyList()).indices.map { "part.$side.${it + 1}" } }

  private fun field(source: Any?, key: String): Pair<Boolean, Any?> = when (source) {
    is JSONObject -> source.has(key) to source.opt(key).takeIf { it != JSONObject.NULL }
    is Map<*, *> -> source.containsKey(key) to source[key]
    else -> false to null
  }
  private fun entries(source: Any?): List<Pair<String, Any?>>? = when (source) {
    is JSONObject -> source.keys().asSequence().map { it to source.opt(it).takeIf { v -> v != JSONObject.NULL } }.toList()
    is Map<*, *> -> source.entries.mapNotNull { (k, v) -> (k as? String)?.let { it to v } }
    else -> null
  }

  /**
   * A checked copy of a `parts` request, or null when it names anything unknown (the request is
   * then ignored as a whole). `shoulders` may be left out (L and R). Names and colours that are
   * malformed, or for a button this combination does not have, are dropped one by one.
   */
  fun normalize(value: Any?): Parts? {
    if (value !is JSONObject && value !is Map<*, *>) return null
    val (hasShoulders, shouldersValue) = field(value, "shoulders")
    val shoulders = if (!hasShoulders) "lr" else shouldersValue as? String ?: return null
    val left = field(value, "left").second as? String ?: return null
    val right = field(value, "right").second as? String ?: return null
    if (left !in PART_IDS || right !in PART_IDS || shoulders !in SHOULDER_IDS) return null
    val plain = Parts(left, right, shoulders)
    val ids = buttonIds(plain).toSet()
    fun <T> pick(source: Any?, valid: (Any?) -> T?): Map<String, T>? {
      val all = entries(source) ?: return null
      val kept = all.mapNotNull { (id, v) -> if (id in ids) valid(v)?.let { id to it } else null }.take(18)
      return if (kept.isEmpty()) null else linkedMapOf(*kept.toTypedArray())
    }
    val names = pick(field(value, "names").second) { v -> (v as? String)?.takeIf { NAME.matches(it) } }
    // A colour is one of the finish's four, by index (JSON may carry 1 as 1.0).
    val colors = pick(field(value, "colors").second) { v ->
      (v as? Number)?.toDouble()?.takeIf { it.isFinite() && it == floor(it) && it >= 0 && it <= 3 }?.toInt()
    }
    return Parts(left, right, shoulders, names, colors)
  }
  fun same(a: Parts?, b: Parts?) = a == b

  data class Control(val id: String, val side: String, val part: String, val kind: String, val slot: Int,
                     val sends: String?, val press: String?, val name: String?, val color: Int?)

  /**
   * Every control the two parts add, left side first: its id, what it sends before anyone maps it
   * (a standard control id, or null for an extra button that needs a target), its name and colour.
   */
  fun controls(parts: Parts, body: String = "grip"): List<Control> {
    val shoulders = if (body == "compact") "none" else parts.shoulders
    // The first stick is the left stick wherever it sits; a second one is the right stick.
    val on = SIDES.associateWith { sideParts(parts[it]) }
    val sticks = HashMap<String, String>(); var count = 0
    for (side in SIDES) if ("stick" in on.getValue(side)) sticks[side] = if (count++ > 0) "right" else "left"
    // The first D-pad is the D-pad; a second one is the right stick when nothing else is.
    val dpads = HashMap<String, String>(); var crosses = 0
    for (side in SIDES) if ("dpad" in on.getValue(side)) dpads[side] = if (crosses++ == 0 || count > 1) "dpad" else "stick.right"
    val free = DIAMOND.toMutableList()
    if (shoulders == "none") free += listOf("shoulder.left", "shoulder.right")
    if (shoulders != "lr-triggers") free += listOf("trigger.left", "trigger.right")
    // A stick that shares its side is the small one of a two-stick gamepad: it clicks (L3, R3).
    fun clicking(side: String) = on.getValue(side).size == 2 && "stick" in on.getValue(side)
    val clicks = SIDES.filter { clicking(it) }.map { "stick.${sticks[it]}.press" }.toSet()
    for (id in listOf("stick.left.press", "stick.right.press")) if (id !in clicks) free += id
    // Buttons: the right side chooses first. Natural targets, then the next free one, then nothing.
    val sends = HashMap<String, String?>()
    for (side in listOf("right", "left")) {
      val natural = buttonsSpec(parts[side])?.natural ?: emptyList()
      val waiting = mutableListOf<Int>()
      natural.forEachIndexed { i, target ->
        val at = if (target != null) free.indexOf(target) else -1
        if (at < 0) waiting += i else { free.removeAt(at); sends["$side$i"] = target }
      }
      for (i in waiting) sends["$side$i"] = if (free.isNotEmpty()) free.removeAt(0) else null
    }
    val out = mutableListOf<Control>()
    for (side in SIDES) {
      val part = parts[side]; val spec = buttonsSpec(part)
      if ("stick" in on.getValue(side)) out += Control("part.$side.stick", side, part, "stick", 0, "stick.${sticks[side]}", if (clicking(side)) "stick.${sticks[side]}.press" else null, null, null)
      if ("dpad" in on.getValue(side)) out += Control("part.$side.dpad", side, part, "dpad", 0, dpads[side], null, null, null)
      spec?.natural?.forEachIndexed { i, natural ->
        val id = "part.$side.${i + 1}"
        out += Control(id, side, part, "button", i + 1, sends["$side$i"], null,
          parts.names?.get(id) ?: spec.names?.get(i), parts.colors?.get(id) ?: spec.colors?.get(i) ?: FACE_COLOR[natural])
      }
    }
    return out
  }
  /** The ids of the buttons that have no gamepad button to send: they travel in `part-keys`. */
  fun extras(parts: Parts, body: String = "grip") = controls(parts, body).filter { it.kind == "button" && it.sends == null }.map { it.id }
  /** What a button's cap shows: its own name, else the letter (or short name) of what it sends. */
  fun controlName(control: Control, labels: Map<String, String>): String =
    control.name ?: labels[control.sends] ?: TARGET_NAMES[control.sends] ?: ""

  /**
   * The built-in layout to show where parts are not known: the combination's own name when it is
   * a built-in one, else `classic` when everything it sends exists on the D-pad layout, else `full`.
   */
  fun nearestLayout(parts: Parts): String {
    namedLayout(parts)?.let { return it }
    val classic = (DIAMOND + listOf("dpad", "shoulder.left", "shoulder.right")).toSet()
    val used = controls(parts).flatMap { listOf(it.sends, it.press) }.filterNotNull().toMutableList()
    if (parts.shoulders == "lr-triggers") used += "trigger.left"
    return if (used.all { it in classic }) "classic" else "full"
  }

  // -------------------------------------------------------------------------------------------
  // Geometry. Sizes are at scale 1 in design units; `out` is +1 on the right side, -1 on the left.

  const val PILL_ANGLE = -22.0
  const val BODY_MARGIN = 8.0
  const val PLASTIC_CLEARANCE = 6.0
  private object SIX { const val pivot = 300.0; const val lean = 18.0; const val rows = 90.0; const val chord = 92.0; const val cap = 38.0; const val dish = 152.0 }
  private object NINE { const val pitch = 84.0; const val cap = 33.0; const val half = 128.0; const val corner = 54.0; const val well = 38.5 }
  private val REACH = mapOf("dpad" to 140.0, "stick" to 140.0, "buttons-2" to 150.0, "buttons-4" to 150.0, "buttons-6" to 152.0, "buttons-9" to 150.0, "none" to 140.0)
  // Two parts on a side sit where the two-stick layout has its own: the upper one's centre this far
  // from the screen's edge (its half, and 4), the lower one this much further in. Sticks, D-pads and
  // the diamond have that layout's sizes. The pair, the six and the nine are drawn at PAIRED of
  // their own size, which sets each inside the circle the diamond's dish fills there (132 units).
  private val PAIRED = mapOf("buttons-2" to .88, "buttons-6" to .868, "buttons-9" to .832)
  private val PAIR_REACH = mapOf("stick" to 88.0, "dpad" to 84.0, "buttons-2" to 136.0, "buttons-4" to 136.0, "buttons-6" to 136.0, "buttons-9" to 136.0)
  private val PAIR_INWARD = mapOf("stick" to 160.0, "dpad" to 160.0, "buttons-2" to 174.0, "buttons-4" to 174.0, "buttons-6" to 174.0, "buttons-9" to 174.0)
  /** The smallest target a part has at scale 1 (its diameter): the scale floor keeps it at 44 points. */
  private val TARGET_SIZE = mapOf("buttons-2" to 121.58, "buttons-4" to 103.04, "buttons-6" to 85.12, "buttons-9" to 84.0)
  private val PAIR_TARGET_SIZE = mapOf("buttons-2" to 121.58 * .88, "buttons-4" to 94.08, "buttons-6" to 85.12 * .868, "buttons-9" to 84.0 * .832)
  private const val LCD_MIN = 150.0
  private const val STEP = .02
  private const val FLOOR = .5
  private const val COMPACT = .9
  private fun rad(degrees: Double) = degrees * PI / 180

  data class Cap(val slot: Int, val center: Pt)
  /** One arched row of the six: its groove follows the arc around [pivot] from [from] to [to]. */
  data class Row(val pivot: Pt, val radius: Double, val from: Double, val to: Double, val half: Double)
  data class Plate(val half: Double, val corner: Double)
  /** One drawn element of a part: a D-pad, a stick, or a set of buttons in a dish or plate. */
  data class Element(val side: String, val part: String, val type: String, val role: String, val center: Pt, val radius: Double,
                     val shape: String? = null, val outer: Double? = null, val dish: Double? = null, val cap: Double? = null,
                     val spread: Double? = null, val recess: Double? = null, val arm: Double? = null, val well: Double? = null,
                     val plate: Plate? = null, val pitch: Double? = null, val caps: List<Cap> = emptyList(), val rows: List<Row> = emptyList()) {
    fun moved(dx: Double) = copy(center = Pt(center.x + dx, center.y), caps = caps.map { Cap(it.slot, Pt(it.center.x + dx, it.center.y)) },
      rows = rows.map { it.copy(pivot = Pt(it.pivot.x + dx, it.pivot.y)) })
  }

  private class SixShape(val caps: List<Pt>, val pivot: Pt, val rows: List<Double>)
  /** The six's caps at scale 1 around (0, 0), right side: top row then bottom row, left to right. */
  private val SIX_SHAPE: SixShape = run {
    val a = rad(SIX.lean); val u = doubleArrayOf(-sin(a), -cos(a)); val v = doubleArrayOf(cos(a), -sin(a))
    val pivot = doubleArrayOf(SIX.pivot * sin(a), SIX.pivot * cos(a))
    val caps = mutableListOf<DoubleArray>(); val rows = mutableListOf<Double>()
    for (radius in listOf(SIX.pivot + SIX.rows / 2, SIX.pivot - SIX.rows / 2)) {
      val step = 2 * asin(SIX.chord / 2 / radius)
      for (d in listOf(-step, 0.0, step)) caps += DoubleArray(2) { i -> pivot[i] + radius * (cos(d) * u[i] + sin(d) * v[i]) }
      rows += radius
    }
    // Centre the six caps on the dish.
    val centre = DoubleArray(2) { i -> caps.fold(0.0) { n, c -> n + c[i] } / caps.size }
    SixShape(caps.map { Pt(it[0] - centre[0], it[1] - centre[1]) }, Pt(pivot[0] - centre[0], pivot[1] - centre[1]), rows)
  }

  private class Frame(val w: Double, val edge: Double, val cy: Double, val top: Double, val low: Double)
  /** One part's element: full size when it has its side to itself, the two-stick size beside another. */
  private fun elementOf(id: String, role: String, c: Pt, s: Double, side: String, part: String, out: Double): Element? {
    val x = c.x; val y = c.y; val small = role != "single"
    // The diamond's grooves end 1.25 caps past each cap's centre: a little beyond the small dish.
    fun diamond(dish: Double, spread: Double, cap: Double) = Element(side, part, "buttons", role, c, dish * s,
      shape = "diamond", outer = max(dish, spread + cap * 1.25) * s, dish = dish * s, cap = cap * s, spread = spread * s,
      caps = listOf(0.0 to 1.0, 1.0 to 0.0, -1.0 to 0.0, 0.0 to -1.0).mapIndexed { i, (dx, dy) -> Cap(i + 1, Pt(x + dx * spread * s, y + dy * spread * s)) })
    return when (id) {
      "dpad" -> if (small) Element(side, part, "dpad", role, c, 80 * s, recess = 80 * s, arm = 62 * s) else Element(side, part, "dpad", role, c, 140 * s, recess = 140 * s, arm = 112 * s)
      "stick" -> if (small) Element(side, part, "stick", role, c, 84 * s, well = 84 * s, cap = 52 * s) else Element(side, part, "stick", role, c, 122 * s, well = 122 * s, cap = 74 * s)
      "buttons-4" -> if (small) diamond(132.0, 84.0, 42.0) else diamond(150.0, 92.0, 46.0)
      "buttons-2" -> {
        val k = if (small) PAIRED.getValue(id) * s else s
        Element(side, part, "buttons", role, c, 150 * k, shape = "two", dish = 150 * k, cap = 54.28 * k,
          caps = listOf(Cap(1, Pt(x - out * 62 * k, y + 40 * k)), Cap(2, Pt(x + out * 62 * k, y - 40 * k))))
      }
      "buttons-6" -> {
        val k = if (small) PAIRED.getValue(id) * s else s
        // Mirrored on the left so the rows follow that thumb; names stay in reading order.
        fun place(p: Pt) = Pt(x + out * p.x * k, y + p.y * k)
        val order = if (out > 0) listOf(0, 1, 2, 3, 4, 5) else listOf(2, 1, 0, 5, 4, 3)
        val caps = order.mapIndexed { i, from -> Cap(i + 1, place(SIX_SHAPE.caps[from])) }; val pivot = place(SIX_SHAPE.pivot)
        fun angle(p: Pt) = atan2(p.y - pivot.y, p.x - pivot.x)
        Element(side, part, "buttons", role, c, SIX.dish * k, shape = "six", dish = SIX.dish * k, cap = SIX.cap * k, caps = caps,
          rows = SIX_SHAPE.rows.mapIndexed { r, radius -> Row(pivot, radius * k, angle(caps[r * 3].center), angle(caps[r * 3 + 2].center), (SIX.cap + 5) * k) })
      }
      "buttons-9" -> {
        val k = if (small) PAIRED.getValue(id) * s else s
        val half = NINE.half * k; val corner = NINE.corner * k
        Element(side, part, "buttons", role, c, (half - corner) * sqrt(2.0) + corner, shape = "nine", plate = Plate(half, corner),
          cap = NINE.cap * k, pitch = NINE.pitch * k, well = NINE.well * k,
          caps = (0 until 9).map { i -> Cap(i + 1, Pt(x + (i % 3 - 1) * NINE.pitch * k, y + (i / 3 - 1) * NINE.pitch * k)) })
      }
      else -> null
    }
  }
  /**
   * A side's elements: one part at the side's middle, or two set diagonally (upper and out, lower
   * and in). [alone]: only the first part is drawn (no room for the second on this screen).
   */
  private fun elementsOf(parts: Parts, side: String, s: Double, f: Frame, alone: Boolean = false): List<Element> {
    var stack = sideParts(parts[side])
    if (stack.isEmpty()) return emptyList()
    if (alone) stack = stack.take(1)
    val out = if (side == "right") 1.0 else -1.0; val edgeX = if (side == "right") f.w - f.edge else f.edge; val part = parts[side]
    if (stack.size == 1) return listOfNotNull(elementOf(stack[0], "single", Pt(edgeX - out * REACH.getValue(stack[0]) * s, f.cy), s, side, part, out))
    val x = edgeX - out * PAIR_REACH.getValue(stack[0]) * s; val inward = max(PAIR_INWARD.getValue(stack[0]), PAIR_INWARD.getValue(stack[1]))
    return listOfNotNull(elementOf(stack[0], "upper", Pt(x, f.top), s, side, part, out), elementOf(stack[1], "lower", Pt(x - out * inward * s, f.low), s, side, part, out))
  }
  /** How far a part reaches toward the middle from its upper (or only) element's centre. */
  private fun inwardHalf(e: Element) = e.plate?.half ?: e.radius
  /** Points on an element's outline, pushed out by `margin`. */
  private fun outline(e: Element, margin: Double = 0.0, steps: Int = 48): List<Pt> {
    val radius = (e.outer ?: e.radius) + margin
    val plate = e.plate ?: return (0 until steps).map { i -> val a = i * PI * 2 / steps; Pt(e.center.x + cos(a) * radius, e.center.y + sin(a) * radius) }
    val inner = plate.half - plate.corner; val points = mutableListOf<Pt>()
    for (q in 0 until 4) {
      val sx = if (q == 0 || q == 3) 1 else -1; val sy = if (q < 2) 1 else -1
      for (i in 0..8) { val a = q * PI / 2 + i * PI / 16; points += Pt(e.center.x + sx * inner + cos(a) * (plate.corner + margin), e.center.y + sy * inner + sin(a) * (plate.corner + margin)) }
    }
    // Straight edges between the corners.
    for (t in listOf(-.5, 0.0, .5)) points += listOf(Pt(e.center.x + t * inner * 2, e.center.y + plate.half + margin), Pt(e.center.x + t * inner * 2, e.center.y - plate.half - margin),
      Pt(e.center.x + plate.half + margin, e.center.y + t * inner * 2), Pt(e.center.x - plate.half - margin, e.center.y + t * inner * 2))
    return points
  }
  private fun insidePolygon(points: List<Pt>, p: Pt): Boolean {
    var yes = false; var j = points.size - 1
    for (i in points.indices) {
      val a = points[i]; val b = points[j]
      if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) yes = !yes
      j = i
    }
    return yes
  }
  /** How far a point is outside an element's outline (negative inside). */
  private fun away(e: Element, p: Pt): Double {
    val dx = abs(p.x - e.center.x); val dy = abs(p.y - e.center.y)
    val plate = e.plate ?: return hypot(dx, dy) - e.radius
    val inner = plate.half - plate.corner; val qx = dx - inner; val qy = dy - inner
    return hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - plate.corner
  }
  /** The gap between an element and an upright box (negative when they overlap, by the depth they overlap). */
  private fun boxGap(e: Element, b: Box): Double {
    val inner = e.plate?.let { it.half - it.corner } ?: 0.0; val round = e.plate?.corner ?: e.radius
    val dx = max(b.x - e.center.x - inner, e.center.x - inner - b.x - b.w); val dy = max(b.y - e.center.y - inner, e.center.y - inner - b.y - b.h)
    return (if (dx < 0 && dy < 0) max(dx, dy) else hypot(max(dx, 0.0), max(dy, 0.0))) - round
  }
  /** The corners of a box centred on c with half sizes hw and hh, turned by `angle` degrees. */
  private fun boxPolygon(c: Pt, hw: Double, hh: Double, angle: Double = 0.0): List<Pt> {
    val a = angle * PI / 180; val cs = cos(a); val sn = sin(a)
    return listOf(-hw to -hh, hw to -hh, hw to hh, -hw to hh).map { (u, v) -> Pt(c.x + u * cs - v * sn, c.y + u * sn + v * cs) }
  }
  /** A rounded plate is this square grown by its corner radius. */
  private fun plateCore(e: Element) = boxPolygon(e.center, e.plate!!.half - e.plate.corner, e.plate.half - e.plate.corner)
  private fun segmentDistance(p: Pt, a: Pt, b: Pt): Double {
    val dx = b.x - a.x; val dy = b.y - a.y; val den = dx * dx + dy * dy
    val f = max(0.0, min(1.0, ((p.x - a.x) * dx + (p.y - a.y) * dy) / (if (den != 0.0) den else 1.0)))
    return hypot(p.x - a.x - f * dx, p.y - a.y - f * dy)
  }
  /** The exact gap between two convex polygons (a segment counts as one); negative, how deep they overlap. */
  private fun polygonGap(a: List<Pt>, b: List<Pt>): Double {
    var least = Double.POSITIVE_INFINITY; var apart = false
    for (poly in listOf(a, b)) for (i in poly.indices) {
      val p = poly[i]; val q = poly[(i + 1) % poly.size]; val length = hypot(q.x - p.x, q.y - p.y)
      if (length == 0.0) continue
      val nx = (q.y - p.y) / length; val ny = (p.x - q.x) / length
      fun span(pts: List<Pt>): Pair<Double, Double> { val d = pts.map { it.x * nx + it.y * ny }; return d.min() to d.max() }
      val (a0, a1) = span(a); val (b0, b1) = span(b); val depth = min(a1, b1) - max(a0, b0)
      if (depth < 0) apart = true
      least = min(least, depth)
    }
    if (!apart) return -least
    var gap = Double.POSITIVE_INFINITY
    for ((from, to) in listOf(a to b, b to a)) for (p in from) for (i in to.indices) gap = min(gap, segmentDistance(p, to[i], to[(i + 1) % to.size]))
    return gap
  }
  /** The gap between an element and a leaning pill (a segment with round ends). */
  private fun pillGap(e: Element, c: Pt, length: Double, thickness: Double, angle: Double): Double {
    val a = angle * PI / 180; val reach = max(0.0, (length - thickness) / 2)
    val ends = listOf(Pt(c.x - cos(a) * reach, c.y - sin(a) * reach), Pt(c.x + cos(a) * reach, c.y + sin(a) * reach))
    if (e.plate == null) return segmentDistance(e.center, ends[0], ends[1]) - e.radius - thickness / 2
    return polygonGap(plateCore(e), ends) - e.plate.corner - thickness / 2
  }
  private fun circleGap(e: Element, c: Pt, r: Double) = away(e, c) - r
  /** The gap between an element and a leaning box (a trigger's touch target). */
  private fun leaningBoxGap(e: Element, c: Pt, width: Double, height: Double, angle: Double): Double {
    if (e.plate == null) {
      val a = angle * PI / 180; val cs = cos(a); val sn = sin(a)
      val dx = e.center.x - c.x; val dy = e.center.y - c.y; val u = dx * cs + dy * sn; val v = -dx * sn + dy * cs
      return hypot(max(abs(u) - width / 2, 0.0), max(abs(v) - height / 2, 0.0)) - e.radius
    }
    return polygonGap(plateCore(e), boxPolygon(c, width / 2, height / 2, angle)) - e.plate.corner
  }
  private fun elementGap(a: Element, b: Element): Double {
    if (a.plate == null || b.plate == null) return if (a.plate != null) away(a, b.center) - b.radius else away(b, a.center) - a.radius
    val inner = a.plate.half - a.plate.corner + b.plate.half - b.plate.corner
    return hypot(max(abs(a.center.x - b.center.x) - inner, 0.0), max(abs(a.center.y - b.center.y) - inner, 0.0)) - a.plate.corner - b.plate.corner
  }
  /** The centre of a key's printed name: straight below it along its lean. */
  fun labelCenter(l: Layout, c: Pt, gap: Double): Pt {
    val a = PILL_ANGLE * PI / 180; val d = l.pillThickness / 2 + gap
    return Pt(c.x - sin(a) * d, c.y + cos(a) * d)
  }
  /** The design's gap from a small key's edge to its printed name's centre (the kit's centreNameGap). */
  fun centreNameGap(complete: Boolean) = if (complete) 12.0 else 14.0
  /** The closest a name may come to its key: where it sat before the keys had wells (MIN_NAME_GAP). */
  const val MIN_NAME_GAP = 9.0
  /** The gap SELECT's and START's names are printed at (the kit's keyNameGap): the design's, unless
   *  the keys sit on a screen too tight for it ([placeSmallKeys], or a built-in layout's own). */
  fun keyNameGap(l: Layout) = l.nameGap ?: centreNameGap(l.kind == "complete")
  /** How far a small key's printed name (about 32 x 7.5 units along its lean) stays from an
   *  element, the name printed [keyNameGap] below its key. */
  private fun nameGap(l: Layout, key: Pt, e: Element): Double {
    val a = PILL_ANGLE * PI / 180; val at = labelCenter(l, key, keyNameGap(l))
    var gap = Double.POSITIVE_INFINITY; var i = -16.0
    while (i <= 16) {
      for (j in listOf(-3.75, 3.75)) gap = min(gap, away(e, Pt(at.x + i * cos(a) - j * sin(a), at.y + i * sin(a) + j * cos(a))))
      i += .5
    }
    return gap
  }

  data class Grip(val peak: Pt, val side: Pt, val base: Pt)
  data class Trigger(val center: Pt, val length: Double, val thickness: Double, val angle: Double)
  /** [dropped]: the sides whose second part is not drawn on this screen (no room for it). */
  data class Fit(val left: Double, val right: Double, val scaled: Boolean, val tight: Boolean, val dropped: List<String> = emptyList())
  data class Direction(val id: String, val button: Int, val center: Pt, val size: Double)
  /** A part's control where it is: the list the painter, the touch rules and the accessibility share. */
  class Placed(val control: Control, val target: String, val center: Pt, val element: Element, val radius: Double? = null,
               val width: Double? = null, val cap: Double? = null, val arm: Double? = null, val travel: Double? = null,
               val directions: List<Direction> = emptyList()) {
    val id get() = control.id
    val kind get() = control.kind
    val sends get() = control.sends
    val side get() = control.side
  }
  /** A touch target: an upright rect, a circle, or a leaning box. */
  class Target(val id: String, val kind: String, val center: Pt, var rect: Box? = null, val radius: Double? = null,
               val width: Double? = null, val height: Double? = null, val angle: Double = 0.0, val control: Placed? = null) {
    fun contains(p: Pt): Boolean {
      rect?.let { return p.x >= it.x && p.x <= it.x + it.w && p.y >= it.y && p.y <= it.y + it.h }
      var x = p.x - center.x; var y = p.y - center.y
      if (radius != null && radius != 0.0) return hypot(x, y) <= radius
      val a = -angle * PI / 180
      val rx = x * cos(a) - y * sin(a); val ry = x * sin(a) + y * cos(a); x = rx; y = ry
      return abs(x) <= width!! / 2 && abs(y) <= height!! / 2
    }
  }

  /** A combination laid out on a screen: the same kind of numbers PadLayout has, with the parts' elements in [pods]. */
  class Layout(val parts: Parts, val body: String, val screen: Screen, var kind: String, var pods: List<Element>) {
    val width get() = screen.w
    val height get() = screen.h
    var bounds = screen.bounds
    var triggers = false
    var shoulderRow = parts.shoulders
    /** "inner" beside the screen, or "stacked": also where it is parked when there are no triggers. */
    var triggerStyle = "stacked"
    var lcd = Box(0.0, 0.0, 0.0, 0.0)
    var brand = Pt(0.0, 0.0)
    var brandSize = 26.0
    var select: Pt? = null
    var start: Pt? = null
    var menu = Pt(0.0, 0.0)
    var menuRadius = 20.0
    var pillLength = 74.0
    var pillThickness = 26.0
    var bodyRadius = 84.0
    var grips: List<Grip> = emptyList()
    var topDip = 0.0
    var waist = 0.0
    var partTriggers: List<Trigger>? = null
    var triggersPlaced: Boolean? = null
    var keysBlocked: List<Element> = emptyList()
    /** How far below SELECT's and START's edge their names are printed (the kit's l.nameGap): the
     *  design's gap (12 on the complete layout, 14 otherwise), closed in half steps where the keys'
     *  closest spot needs it, never under 9. Null: the design's ([keyNameGap]). */
    var nameGap: Double? = null
    var builtIn = false
    var fit = Fit(1.0, 1.0, false, false)
    var controls: List<Placed> = emptyList()
    val compact get() = kind == "compact"
    /** Shoulder keys stand behind the shell (none on the compact body or with shoulders `none`). */
    val hasShoulders get() = kind != "compact" && shoulderRow != "none"
  }

  // The body's outline and the shoulder row: gamepad-layout.mjs, on a parts layout's numbers.

  /** The body's outline as points (the kit's bodyPolygon: 64 points per curve, 2 degrees per arc). */
  fun bodyPolygon(l: Layout): List<Pt> {
    val pts = ArrayList<Pt>(600); var at = Pt(0.0, 0.0)
    fun moveTo(x: Double, y: Double) { at = Pt(x, y); pts += at }
    fun lineTo(x: Double, y: Double) { at = Pt(x, y); pts += at }
    fun arc(x: Double, y: Double, r: Double, a: Double, b0: Double) {
      var b = b0; if (b < a) b += PI * 2
      val n = max(1.0, ceil((b - a) / (PI / 90))).toInt()
      for (i in 1..n) { val t = a + (b - a) * i / n; at = Pt(x + r * cos(t), y + r * sin(t)); pts += at }
    }
    fun curve(ax: Double, ay: Double, bx: Double, by: Double, x: Double, y: Double) {
      val s = at
      for (i in 1..64) {
        val t = i / 64.0; val u = 1 - t
        at = Pt(u * u * u * s.x + 3 * u * u * t * ax + 3 * u * t * t * bx + t * t * t * x, u * u * u * s.y + 3 * u * u * t * ay + 3 * u * t * t * by + t * t * t * y); pts += at
      }
    }
    val b = l.bounds
    if (l.compact || l.grips.size != 2) {
      val x = b.left; val y = b.top; val w = b.right - b.left; val h = b.bottom - b.top; val r = min(l.bodyRadius, min(w / 2, h / 2))
      moveTo(x + r, y); lineTo(x + w - r, y); arc(x + w - r, y + r, r, -PI / 2, 0.0); lineTo(x + w, y + h - r)
      arc(x + w - r, y + h - r, r, 0.0, PI / 2); lineTo(x + r, y + h); arc(x + r, y + h - r, r, PI / 2, PI); lineTo(x, y + r)
      arc(x + r, y + r, r, PI, PI * 1.5)
      return pts
    }
    val (left, right) = l.grips; val k = .5522847498307936; val mid = l.width / 2
    fun top(g: Grip, reverse: Boolean) {
      val x = g.peak.x; val y = g.peak.y; val span = mid - x
      if (!reverse) curve(x + span * .35, y, mid - span * .25, l.topDip, mid, l.topDip) else curve(mid - span * .25, l.topDip, x + span * .35, y, x, y)
    }
    moveTo(left.peak.x, left.peak.y); top(left, false); top(right, true)
    run {
      val x = right.peak.x; val y = right.peak.y; val sx = right.side.x; val sy = right.side.y; val bx = right.base.x; val by = right.base.y
      curve(x + (sx - x) * k, y, sx, sy - (sy - y) * k, sx, sy)
      curve(sx, sy + (by - sy) * k, bx + (sx - bx) * k, by, bx, by)
    }
    val rs = right.base.x - mid; val ls = mid - left.base.x
    curve(right.base.x - min(90.0, rs * .6), b.bottom, mid + rs * .32, l.waist, mid, l.waist)
    curve(mid - ls * .32, l.waist, left.base.x + min(90.0, ls * .6), b.bottom, left.base.x, left.base.y)
    val x = left.peak.x; val y = left.peak.y; val sx = left.side.x; val sy = left.side.y; val bx = left.base.x; val by = left.base.y
    curve(bx + (sx - bx) * k, by, sx, sy + (by - sy) * k, sx, sy)
    curve(sx, sy - (sy - y) * k, x + (sx - x) * k, y, x, y)
    return pts
  }
  /** The shell's top edge from a grip's peak (u = 0) to the dip in the middle (u = 1). */
  fun bridgePoint(l: Layout, left: Boolean, u: Double): Pt {
    val peak = l.grips[if (left) 0 else 1].peak; val mid = l.width / 2; val s = mid - peak.x; val v = 1 - u
    val p1 = Pt(peak.x + s * .35, peak.y); val p2 = Pt(mid - s * .25, l.topDip); val p3 = Pt(mid, l.topDip)
    return Pt(v * v * v * peak.x + 3 * v * v * u * p1.x + 3 * v * u * u * p2.x + u * u * u * p3.x,
      v * v * v * peak.y + 3 * v * v * u * p1.y + 3 * v * u * u * p2.y + u * u * u * p3.y)
  }
  /** The bridge's height at x (between the peak and the middle). */
  fun bridgeY(l: Layout, left: Boolean, x: Double): Double {
    var lo = 0.0; var hi = 1.0
    val px = l.grips[if (left) 0 else 1].peak.x; val toward = Math.signum(l.width / 2 - px)
    repeat(40) { val m = (lo + hi) / 2; if ((bridgePoint(l, left, m).x - x) * toward < 0) lo = m else hi = m }
    return bridgePoint(l, left, (lo + hi) / 2).y
  }
  data class Flap(val T: Double, val end: Pt, val te: Double, val cap: Double, val innerX: Double, val labelDx: Double, val top: Double)
  fun shoulderFlap(l: Layout, left: Boolean, trigger: Boolean): Flap {
    val g = l.grips[if (left) 0 else 1]; val py = g.peak.y; val stacked = l.triggers && l.triggerStyle == "stacked"
    val t = if (trigger) py - 10 else if (stacked) py - 30 else min(42.0, py - 18)
    val end = bridgePoint(l, left, if (trigger) .44 else .5); val te = t * if (trigger) .6 else .7
    val sign = if (left) 1 else -1; val cap = te * .9
    return Flap(t, end, te, cap, end.x + sign * cap, abs(end.x - g.peak.x) * if (trigger) .06 else .22, py - t)
  }
  private fun flapDepth(f: Flap) = min(15.0, f.T * .36)
  /** L2 and R2 beside the screen. */
  fun innerTrigger(l: Layout, left: Boolean) = l.partTriggers!![if (left) 0 else 1]
  private fun innerTriggerAngle(left: Boolean) = if (left) 8.0 else -8.0
  /** The printed name sits on the flap's face, where it is widest. */
  fun shoulderLabel(l: Layout, left: Boolean, trigger: Boolean = false): Pt {
    if (trigger && l.triggerStyle == "inner") return innerTrigger(l, left).center
    val f = shoulderFlap(l, left, trigger); val g = l.grips[if (left) 0 else 1]; val sign = if (left) 1 else -1
    val x = g.peak.x + sign * f.labelDx; val along = f.labelDx / max(1.0, abs(f.end.x - g.peak.x))
    val thick = f.T + (f.te - f.T) * along; val edge = bridgeY(l, left, x)
    return if (trigger) Pt(x, edge - thick + flapDepth(f) / 2) else Pt(x, edge - (thick - flapDepth(f)) / 2)
  }
  /** Generous shoulder hit strips at the screen edges, clear of every element's well. */
  fun shoulderHit(l: Layout, left: Boolean, trigger: Boolean = false): Box {
    val f = shoulderFlap(l, left, false); val edge = f.innerX
    val x = if (left) -20.0 else edge; val w = if (left) edge + 20 else l.width - edge + 20
    var bottom = l.grips[if (left) 0 else 1].peak.y + 36
    for (e in l.pods) {
      val dx = max(max(x - e.center.x, e.center.x - (x + w)), 0.0)
      if (dx < e.radius) bottom = min(bottom, e.center.y - sqrt(e.radius * e.radius - dx * dx) - 2)
    }
    if (l.triggers && l.triggerStyle == "inner") {
      val t = innerTrigger(l, left); val a = abs(t.angle) * PI / 180
      val height = max(t.thickness + 14, 44 / scaleOf(l))
      bottom = min(bottom, t.center.y - (sin(a) * (t.length + 14) + cos(a) * height) / 2 - 2)
    }
    if (l.triggers && l.triggerStyle == "stacked") return if (trigger) Box(x, -20.0, w, 52.0) else Box(x, 32.0, w, bottom - 32)
    return Box(x, -20.0, w, bottom + 20)
  }
  private fun scaleOf(l: Layout) = if (l.screen.scale > 0) l.screen.scale else 1.0

  /** SELECT, MENU and START under the short screen: as low and wide as the parts allow. */
  private fun placeSmallKeys(l: Layout, cx: Double, bottom: Double) {
    val circles = l.pods.flatMap { e -> if (e.type == "buttons") e.caps.map { Triple(it.center, e.cap!!, e) } else listOf(Triple(e.center, if (e.type == "dpad") e.arm!! else e.radius, e)) }
    // The elements a key's caption or printed name would touch at this spot.
    fun blocked(key: Pt): List<Element> {
      val x = key.x - 21; val y = key.y + 43; val w = 42.0; val h = 12.0
      return circles.filter { (c, r, _) -> hypot(maxOf(x - c.x, c.x - x - w, 0.0), maxOf(y - c.y, c.y - y - h, 0.0)) < r }.map { it.third } +
        l.pods.filter { nameGap(l, key, it) < 4 }
    }
    l.nameGap = centreNameGap(l.kind == "complete")
    var best: Triple<Int, Int, Double>? = null
    for (dy in 35 downTo 28) for (dx in 66 downTo 59) {
      if (blocked(Pt(cx - dx, bottom + dy)).isNotEmpty() || blocked(Pt(cx + dx, bottom + dy)).isNotEmpty()) continue
      val score = (dy - 28) / 7.0 + (dx - 59) / 7.0
      if (best == null || score > best.third) best = Triple(dx, dy, score)
    }
    val dx = (best?.first ?: 59).toDouble(); val dy = (best?.second ?: 28).toDouble()
    l.select = Pt(cx - dx, bottom + dy); l.start = Pt(cx + dx, bottom + dy); l.menu = Pt(cx, bottom + dy + 1)
    // At the closest spot the names' gap closes only as far as keeps them clear of the parts, as on
    // the Two sticks layout (PadLayout.placeCenterKeys).
    while (keyNameGap(l) > MIN_NAME_GAP && l.pods.any { nameGap(l, l.select!!, it) < 4 || nameGap(l, l.start!!, it) < 4 }) l.nameGap = keyNameGap(l) - .5
    // No clear spot: the closest one stands, unless a key's printed name would lie on an element.
    l.keysBlocked = if (best != null) emptyList() else l.pods.filter { nameGap(l, l.select!!, it) < 0 || nameGap(l, l.start!!, it) < 0 }
  }
  /** L2 and R2 at the short screen's upper corners, raised until their wells clear the parts. */
  private fun placeTriggers(l: Layout): Boolean {
    val length = 90.0; val thickness = 36.0; val dx = l.lcd.w / 2 + 52; val cx = l.width / 2
    fun gap(y: Double, grow: Double) = l.pods.minOfOrNull { e -> pillGap(e, Pt(cx + if (e.side == "right") dx else -dx, y), length + grow, thickness + grow, innerTriggerAngle(e.side != "right")) } ?: Double.POSITIVE_INFINITY
    var y = l.lcd.y - 2
    run { var k = 0; while (k < 20 && gap(y, 0.0) < 0) { y -= 1; k++ } }
    run { var k = 0; while (k < 20 && gap(y, 12.0) < 2) { y -= 1; k++ } }
    l.partTriggers = listOf(true, false).map { left -> Trigger(Pt(cx + if (left) -dx else dx, y), length, thickness, innerTriggerAngle(left)) }
    return gap(y, 12.0) >= 2
  }

  /** Lays out one try at the given scales. [triggerStyle] is inner, stacked or off (no trigger keys drawn). */
  private fun build(parts: Parts, screen: Screen, triggerStyle: String, body: String, start: Boolean, scale: Map<String, Double>, alone: Map<String, Boolean> = emptyMap()): Layout {
    val w = screen.w; val h = screen.h; val edge = screen.side + 10; val floor = h - screen.bottom; val cx = w / 2
    val compact = body == "compact"
    val triggers = !compact && parts.shoulders == "lr-triggers" && triggerStyle != "off"
    val stacked = triggerStyle == "stacked"
    val cy = if (compact) (BODY_MARGIN + floor) / 2 else min(floor - 152, max(250.0, h * 0.56))
    val top = if (compact) cy - 72 else max(202.0, h * 0.45); val low = if (compact) cy + 72 else min(floor - 90, top + 160)
    val f = Frame(w, edge, cy, top, low)
    // `alone`: the sides whose second part is left out here (no room on this screen).
    var pods = SIDES.flatMap { elementsOf(parts, it, scale.getValue(it), f, alone[it] == true) }
    val short = !compact && (pods.any { it.role == "lower" } || triggers && !stacked)
    val l = Layout(parts, if (compact) "compact" else "grip", screen, if (compact) "compact" else if (short) "complete" else "classic", pods)
    l.triggers = triggers
    l.shoulderRow = if (compact) "none" else parts.shoulders
    // Without triggers the style is parked on "stacked", so nothing draws or hits L2 and R2 beside the screen.
    l.triggerStyle = if (triggers && !stacked) "inner" else "stacked"
    fun sideEdge(side: String): Double {
      val first = pods.firstOrNull { it.side == side } ?: return if (side == "left") edge else w - edge
      return first.center.x + (if (side == "left") 1 else -1) * inwardHalf(first)
    }
    if (compact) {
      l.lcd = Box(cx - 92, cy - 116, 184.0, 88.0); l.brand = Pt(cx, cy - 146); l.brandSize = 23.0; l.select = null
      l.start = if (start) Pt(cx + 55, cy + 114) else null; l.menu = Pt(cx - (if (start) 44 else 0), cy + 110)
      l.menuRadius = 23.0; l.pillLength = 68.0; l.pillThickness = 26.0; l.bodyRadius = 84.0
      l.bounds = l.bounds.copy(top = cy - 204, bottom = cy + 204)
    } else if (short) {
      val lcd = Box(cx - 80, top - 93, 160.0, 93.0)
      l.lcd = lcd; l.brand = Pt(cx, lcd.y - 22); l.brandSize = 21.0; l.menuRadius = 18.0; l.pillLength = 64.0; l.pillThickness = 25.0
      placeSmallKeys(l, cx, lcd.y + lcd.h)
    } else {
      // The screen takes the room between the two parts, as on the D-pad layout.
      val left = sideEdge("left"); val right = sideEdge("right")
      val lw = minOf(236.0, right - left - 28, 2 * (cx - left - 4), 2 * (right - 4 - cx)); val lh = min(160.0, lw * 0.68)
      val lcd = Box(cx - lw / 2, max(98.0, h * 0.43 - lh / 2), lw, lh)
      if (lcd.w < 180) {
        // A narrow screen: both parts move 4 units outward, as the D-pad layout does.
        pods = pods.map { it.moved(if (it.side == "left") -4.0 else 4.0) }; l.pods = pods
      }
      val shift = if (lcd.w < 200) min(15.0, (200 - lcd.w) * .5) else 0.0; val bottom = lcd.y + lcd.h
      l.lcd = lcd; l.brand = Pt(cx, lcd.y - 26); l.brandSize = 26.0; l.select = Pt(cx - 70 + shift, bottom + 44); l.start = Pt(cx + 70 - shift, bottom + 44)
      l.menu = Pt(cx, bottom + 38); l.menuRadius = 20.0; l.pillLength = 74.0; l.pillThickness = 26.0
    }
    if (!compact) {
      // The shell: each grip's peak over its part's upper element, its base under the lower one.
      val peakY = if (short) 58.0 else 64.0; val b = l.bounds
      l.grips = SIDES.map { side ->
        val mine = pods.filter { it.side == side }; val out = if (side == "right") 1 else -1
        val upper = mine.firstOrNull { it.role != "lower" }?.center ?: Pt(if (side == "right") w - edge - REACH.getValue("none") else edge + REACH.getValue("none"), cy)
        val lower = mine.firstOrNull { it.role == "lower" }?.center ?: upper
        // The Two sticks layout sets the grip's peak 42 units inside its upper stick; an upper
        // D-pad is as small and as far out, and gets the same.
        val small = mine.any { it.role == "upper" && it.type != "buttons" }
        val peak = if (small) upper.x - out * 42 else upper.x
        Grip(Pt(peak, peakY), Pt(if (side == "left") b.left else b.right, upper.y), Pt(lower.x, b.bottom))
      }
      // The developer kit's gentleCurves (TOP_DIP, MOST_DIP, WAIST_RISE, MOST_RISE): the same shallow
      // dip between the peaks and arch between the bases as every built-in layout.
      l.topDip = max(l.grips[0].peak.y, l.grips[1].peak.y) + min(4.5, abs(l.grips[1].peak.x - l.grips[0].peak.x) * 0.007)
      l.waist = b.bottom - min(15.0, abs(l.grips[1].base.x - l.grips[0].base.x) * 0.024)
      // Under the short screen: lower only the waist, a unit at a time, until the lower wells have
      // their plastic; nothing else moves. A lower waist only adds shell, so halving finds it.
      val lowerWells = pods.filter { it.role == "lower" }
      val from = l.waist; val most = max(0, ceil(b.bottom - 8 - from).toInt())
      fun clear(k: Int): Boolean { l.waist = from + k; return offShell(l, lowerWells, PLASTIC_CLEARANCE + .1).isEmpty() }
      if (short && lowerWells.isNotEmpty() && !clear(0)) {
        var lo = 0; var high = most
        if (clear(most)) while (high - lo > 1) { val mid = (lo + high) shr 1; if (clear(mid)) high = mid else lo = mid }
        l.waist = from + high
      }
      if (l.triggers && l.triggerStyle == "inner") l.triggersPlaced = placeTriggers(l)
    }
    return l
  }
  /** The elements that do not have 6 units of the shell's plastic all round. */
  private fun offShell(l: Layout, elements: List<Element> = l.pods, margin: Double = PLASTIC_CLEARANCE - .08): List<Element> {
    val shell = bodyPolygon(l)
    return elements.filter { e -> outline(e, margin).any { !insidePolygon(shell, it) } }
  }
  /** The sides whose part does not fit this layout yet. */
  private fun crowded(l: Layout): Set<String> {
    val sides = LinkedHashSet<String>()
    for (e in offShell(l)) sides += e.side
    val lcd = l.lcd
    for (e in l.pods) {
      if (boxGap(e, lcd) < 4 - 1e-6) sides += e.side
      if (boxGap(e, Box(l.brand.x - l.brandSize * 3.3, l.brand.y - l.brandSize * .6, l.brandSize * 6.6, l.brandSize * 1.2)) < 4) sides += e.side
      // The built-in layouts let a small key come this close on a narrow notched screen.
      for (key in listOfNotNull(l.select, l.start)) if (pillGap(e, key, l.pillLength, l.pillThickness, PILL_ANGLE) < -1e-6) sides += e.side
      if (circleGap(e, l.menu, l.menuRadius) < -1e-6) sides += e.side
    }
    if (l.kind == "classic" && lcd.w < LCD_MIN) sides += SIDES
    if (l.triggersPlaced == false) for (e in l.pods) sides += e.side
    // The touch targets of the small keys and of triggers beside the screen stay off every part's own targets too.
    val controls = placedControls(l)
    for (t in middleTargets(l, controls)) for (c in controls) if (targetGap(t, c) < -1e-6) sides += c.side
    for (e in l.keysBlocked) sides += e.side
    // The two parts of a side: no target of one reaches into a target of the other. (A D-pad's
    // target is larger than its recess on a small screen: its arrows are 44 points each.)
    for (a in controls) for (b in controls) if (a.side == b.side && a.element !== b.element && a.id < b.id &&
      hypot(a.center.x - b.center.x, a.center.y - b.center.y) - (a.radius ?: 0.0) - (b.radius ?: 0.0) < -1e-6) sides += a.side
    val left = l.pods.filter { it.side == "left" }; val right = l.pods.filter { it.side == "right" }
    for (a in left) for (b in right) if (elementGap(a, b) < 8) { sides += a.side; sides += b.side }
    for (e in l.pods) if (e.center.x - inwardHalf(e) < l.screen.side || e.center.x + inwardHalf(e) > l.width - l.screen.side) sides += e.side
    return sides
  }
  /** How small a side may be drawn on this screen before one of its targets would drop under 44 points. */
  fun partScaleFloor(part: String, screen: Screen, alone: Boolean = false): Double {
    var stack = sideParts(part)
    if (alone) stack = stack.take(1)
    val buttons = stack.firstOrNull { it in BUTTON_PARTS } ?: return .6
    val size = (if (stack.size == 2) PAIR_TARGET_SIZE else TARGET_SIZE)[buttons] ?: return .6
    return min(1.0, max(FLOOR, 44 / ((if (screen.scale != 0.0) screen.scale else 1.0) * size)))
  }

  /**
   * The layout of a combination on a screen: the parts' elements in `pods`, every control placed,
   * and what the fitting did in `fit`. Named combinations are not special here: the app draws
   * them on its built-in path (or [fromBuiltIn] when a game names or colours their buttons).
   */
  fun layout(parts: Parts, screen: Screen, triggerStyle: String = "inner", body: String = "grip", start: Boolean = false): Layout {
    val begin = if (body == "compact") COMPACT else 1.0
    class Try(val l: Layout, val scale: Map<String, Double>, val stuck: List<String>?)
    fun fitted(alone: Map<String, Boolean>): Try {
      val floors = SIDES.associateWith { min(begin, partScaleFloor(parts[it], screen, alone[it] == true)) }
      val scale = linkedMapOf("left" to begin, "right" to begin)
      var l = build(parts, screen, triggerStyle, body, start, scale, alone); var stuck: List<String>? = null
      for (turn in 0 until 80) {
        val sides = crowded(l).filter { parts[it] != "none" }
        if (sides.isEmpty()) break
        val able = sides.filter { scale.getValue(it) - STEP >= floors.getValue(it) - 1e-9 }
        if (able.isEmpty()) { stuck = sides; break }
        for (side in able) scale[side] = round((scale.getValue(side) - STEP) * 100) / 100
        l = build(parts, screen, triggerStyle, body, start, scale, alone)
      }
      return Try(l, scale, stuck)
    }
    val alone = linkedMapOf("left" to false, "right" to false)
    var done = fitted(alone)
    // No room at the smallest size: second parts are left out, the crowded sides' first. (The two
    // pairs every phone has always had are drawn as they are.)
    fun second(side: String) = alone[side] != true && PART_IDS.indexOf(parts[side]) > 8
    while (done.stuck != null && SIDES.any { second(it) }) {
      val crowdedSides = done.stuck!!.filter { second(it) }
      for (side in crowdedSides.ifEmpty { SIDES.filter { second(it) } }) alone[side] = true
      done = fitted(alone)
    }
    val l = done.l; val scale = done.scale
    // `scaled`: a side is drawn smaller than its full size; `tight`: it reached its floor and still
    // does not fit; `dropped`: the sides whose second part is not drawn on this screen.
    l.fit = Fit(scale.getValue("left"), scale.getValue("right"), SIDES.any { parts[it] != "none" && scale.getValue(it) < begin }, done.stuck != null,
      SIDES.filter { alone[it] == true })
    l.controls = placedControls(l)
    return l
  }

  /** The numbers of a built-in layout (PadLayout), for [fromBuiltIn]. Faces are top, right, bottom, left. */
  class BuiltIn(val kind: String, val dpad: Pt, val recess: Double, val arm: Double, val face: Pt, val dish: Double, val faceRadius: Double,
                val spread: Double, val twoButtons: Boolean, val faces: List<Pt?>, val leftStick: Pt?, val rightStick: Pt?, val well: Double, val cap: Double,
                val lcd: Box, val brand: Pt, val brandSize: Double, val select: Pt, val start: Pt, val menu: Pt, val menuRadius: Double,
                val pillLength: Double, val pillThickness: Double, val triggers: Boolean, val triggerStyle: String,
                val grips: List<Grip>, val topDip: Double, val waist: Double, val innerTriggers: List<Trigger>?,
                /** The built-in layout's closed name gap, if its keys needed one. */
                val nameGap: Double? = null)
  /** A built-in layout as a parts layout: the same numbers, described as pods (a game named or coloured its buttons). */
  fun fromBuiltIn(b: BuiltIn, parts: Parts, screen: Screen): Layout {
    fun cross(role: String) = Element("left", parts.left, "dpad", role, b.dpad, b.recess, recess = b.recess, arm = b.arm)
    fun stick(side: String, role: String, center: Pt) = Element(side, parts[side], "stick", role, center, b.well, well = b.well, cap = b.cap)
    // The built-in face order is top, right, bottom, left; slots are bottom, right, left, top.
    val full = b.kind == "complete"; val slots = if (b.twoButtons) listOf(2, 1) else listOf(2, 1, 3, 0)
    val buttons = Element("right", parts.right, "buttons", if (full) "upper" else "single", b.face, b.dish, shape = if (b.twoButtons) "two" else "diamond",
      dish = b.dish, cap = b.faceRadius, spread = if (b.twoButtons) null else b.spread, outer = if (b.twoButtons) null else max(b.dish, b.spread + b.faceRadius * 1.25),
      caps = slots.mapIndexed { i, face -> Cap(i + 1, b.faces[face]!!) })
    val pods = if (full) listOf(stick("left", "upper", b.leftStick!!), cross("lower"), buttons, stick("right", "lower", b.rightStick!!))
      else listOf(b.leftStick?.let { stick("left", "single", it) } ?: cross("single"), buttons)
    val l = Layout(parts, "grip", screen, b.kind, pods)
    l.builtIn = true; l.triggers = b.triggers; l.shoulderRow = parts.shoulders
    l.triggerStyle = if (b.triggers && b.triggerStyle == "inner") "inner" else "stacked"
    l.partTriggers = if (b.triggers && b.triggerStyle == "inner") b.innerTriggers else null
    l.lcd = b.lcd; l.brand = b.brand; l.brandSize = b.brandSize; l.select = b.select; l.start = b.start; l.menu = b.menu
    l.menuRadius = b.menuRadius; l.pillLength = b.pillLength; l.pillThickness = b.pillThickness
    l.grips = b.grips; l.topDip = b.topDip; l.waist = b.waist; l.nameGap = b.nameGap
    l.controls = placedControls(l)
    return l
  }

  /** Every part control with where it is. */
  private fun placedControls(l: Layout): List<Placed> {
    val controls = controls(l.parts, l.body); val point = 22 / scaleOf(l); val out = mutableListOf<Placed>()
    for (e in l.pods) {
      if (e.type == "stick") {
        val c = controls.first { it.id == "part.${e.side}.stick" }
        out += Placed(c, c.sends!!, e.center, e, radius = e.well, cap = e.cap, travel = e.well!! - e.cap!! * .92)
      } else if (e.type == "dpad") {
        val c = controls.first { it.id == "part.${e.side}.dpad" }
        // The first D-pad keeps the built-in ids; another one has its own.
        val first = out.none { it.kind == "dpad" }; val size = max(e.arm!! * .7, 2 * point); val reach = max(e.arm * .66, size)
        val target = if (first) "dpad" else c.id
        out += Placed(c, target, e.center, e, radius = max(e.recess!!, hypot(reach + size / 2, size / 2)), arm = e.arm,
          directions = listOf(Triple("up", 0 to -1, 12), Triple("down", 0 to 1, 13), Triple("left", -1 to 0, 14), Triple("right", 1 to 0, 15)).map { (name, d, button) ->
            Direction("$target.$name", button, Pt(e.center.x + d.first * reach, e.center.y + d.second * reach), size) })
      } else for (cap in e.caps) {
        val c = controls.first { it.id == "part.${e.side}.${cap.slot}" }
        val near = e.caps.filter { it !== cap }.minOf { hypot(it.center.x - cap.center.x, it.center.y - cap.center.y) }
        // The nine's targets are its square cells. Over a second part they are the discs inside
        // the cells: a corner cell's corner would reach into the stick or D-pad below it.
        out += if (e.shape == "nine" && e.role == "single") Placed(c, c.sends ?: c.id, cap.center, e, width = e.pitch, cap = e.cap)
          else if (e.shape == "nine") Placed(c, c.sends ?: c.id, cap.center, e, radius = e.pitch!! / 2, cap = e.cap)
          else Placed(c, c.sends ?: c.id, cap.center, e, radius = min(max(e.cap!! * 1.12, point), near / 2), cap = e.cap)
      }
    }
    return out
  }
  /** A part control's target as a shape the gap helpers take: a disc, or the nine's square cell. */
  private fun targetShape(c: Placed) = if (c.radius != null) Element(c.side, "", "target", "single", c.center, c.radius)
    else Element(c.side, "", "target", "single", c.center, 0.0, plate = Plate(c.width!! / 2, 0.0))
  private fun targetGap(t: Target, c: Placed): Double = t.rect?.let { boxGap(targetShape(c), it) }
    ?: leaningBoxGap(targetShape(c), t.center, t.width!!, t.height!!, t.angle)

  /** The built-in targets of the middle (MENU, SELECT, START, triggers beside the screen) and the shoulder row. */
  private fun centreTargets(l: Layout): MutableList<Target> {
    val out = mutableListOf<Target>(); val scale = scaleOf(l)
    val half = max(l.menuRadius * 1.5, 22 / scale)
    val menuHalf = if (l.compact) half else l.menuRadius
    val a = l.menu.x - menuHalf; val b = l.menu.x + menuHalf
    fun box(id: String, c: Pt, left: Double, right: Double, h: Double, kind: String): Target {
      val top = max(0.0, c.y - h / 2)
      return Target(id, kind, c, rect = Box(left, top, right - left, min(l.height, c.y + h / 2) - top))
    }
    out += box("options", l.menu, l.menu.x - menuHalf, l.menu.x + menuHalf, half * 2, "menu")
    val ph = max(l.pillThickness + 22, half * 2); val pw = max(l.pillLength + 16, half * 2)
    for ((id, c, left) in listOf(Triple("menu.select", l.select, true), Triple("menu.start", l.start, false))) {
      if (c == null) continue
      val x0 = c.x - pw / 2; val x1 = c.x + pw / 2
      out += box(id, c, if (left) x0 else max(b, x0), if (left) min(a, x1) else x1, ph, "button")
    }
    if (l.kind == "complete") for (left in listOf(true, false)) {
      if (l.triggerStyle == "stacked") continue
      val t = innerTrigger(l, left)
      out += Target("trigger.${if (left) "left" else "right"}", "button", t.center, width = t.length + 14, height = max(t.thickness + 14, 44 / scale), angle = t.angle)
    }
    if (!l.compact) for (left in listOf(true, false)) {
      val side = if (left) "left" else "right"
      if (l.triggers && l.triggerStyle == "stacked") {
        val rect = shoulderHit(l, left, true); val from = max(0.0, rect.x); val to = min(l.width, rect.x + rect.w); val top = max(0.0, rect.y)
        out += Target("trigger.$side", "shoulder", Pt((from + to) / 2, (top + rect.y + rect.h) / 2), rect = rect)
      }
      out += Target("shoulder.$side", "shoulder", shoulderLabel(l, left), rect = shoulderHit(l, left))
    }
    return out
  }
  /**
   * The middle's targets and the shoulder row. SELECT's and START's touch boxes are larger than
   * the keys; where one would reach into a part's target it gives way, still covering its own
   * key: it slides up, or its outer edge moves in. A built-in layout keeps its boxes exactly.
   */
  private fun middleTargets(l: Layout, controls: List<Placed>): List<Target> {
    val targets = centreTargets(l).filter { l.shoulderRow != "none" || it.kind != "shoulder" }
    if (l.builtIn) return targets
    val a = PILL_ANGLE * PI / 180; val reach = (l.pillLength - l.pillThickness) / 2
    val keyW = abs(cos(a)) * reach + l.pillThickness / 2; val keyH = abs(sin(a)) * reach + l.pillThickness / 2
    for (t in targets) {
      if (t.id != "menu.select" && t.id != "menu.start") continue
      var (x, y, w, h) = t.rect!!
      for (c in controls) {
        if (boxGap(targetShape(c), Box(x, y, w, h)) >= 0) continue
        val half = if (c.radius != null) 0.0 else c.width!! / 2; val round = c.radius ?: 0.0
        // Slide up: the lowest bottom edge that clears this control over the box's width.
        val dx = maxOf(x - c.center.x - half, c.center.x - half - x - w, 0.0); val bottom = c.center.y - half - sqrt(max(0.0, round * round - dx * dx)) - .01
        // Or move the edge that faces the control in, level with the box's height.
        val dy = maxOf(y - c.center.y - half, c.center.y - half - y - h, 0.0); val across = half + sqrt(max(0.0, round * round - dy * dy)) + .01
        val outward = c.center.x > t.center.x; val edge = if (outward) c.center.x - across else c.center.x + across
        if (c.center.y > t.center.y && bottom >= t.center.y + keyH && bottom - h >= 0) y = bottom - h
        else if (if (outward) edge >= t.center.x + keyW else edge <= t.center.x - keyW) { if (outward) w = edge - x else { w = x + w - edge; x = edge } }
      }
      t.rect = Box(x, y, w, h)
    }
    return targets
  }

  /** Touch targets in hit order: part buttons, the middle (MENU, SELECT, START, L2 and R2 beside the screen), D-pads and sticks, the shoulder row. */
  fun targets(l: Layout): List<Target> {
    val own = l.controls.map { c ->
      when (c.kind) {
        "button" -> if (c.radius != null) Target(c.target, "button", c.center, radius = c.radius, control = c)
          else Target(c.target, "button", c.center, width = c.width, height = c.width, control = c)
        "stick" -> Target(c.target, "stick", c.center, radius = c.radius, control = c)
        else -> Target(c.target, "dpad", c.center, radius = c.radius, control = c)
      }
    }
    val middle = middleTargets(l, l.controls)
    return own.filter { it.kind == "button" } + middle.filter { it.kind != "shoulder" } + own.filter { it.kind != "button" } + middle.filter { it.kind == "shoulder" }
  }
  /** The first target under a point, or null. */
  fun hit(targets: List<Target>, p: Pt) = targets.firstOrNull { it.contains(p) }
  /** The four direction boxes of every D-pad. */
  fun dpadTargets(l: Layout): List<Pair<Placed, Direction>> = l.controls.filter { it.kind == "dpad" }.flatMap { c -> c.directions.map { c to it } }
  /** Where a caption is printed. The six and the nine have no room between their rows. */
  fun captionBoxes(l: Layout): Map<String, Box> {
    val out = linkedMapOf<String, Box>()
    for (c in l.controls) {
      val e = c.element; val x = c.center.x; val y = c.center.y
      if (c.kind == "button" && (e.shape == "diamond" || e.shape == "two")) out[c.target] = Box(x - c.cap!! * .9, y + c.cap + 7, c.cap * 1.8, 18.0)
      else if (c.kind == "dpad") out[c.target] = Box(x - 70, y + if (e.role == "lower") -e.recess!! - 25 else e.recess!! + 8, 140.0, 16.0)
      else if (c.kind == "stick") out[c.target] = Box(x - 75, y + if (e.role == "lower") -e.well!! - 25 else e.well!! + 8, 150.0, 16.0)
    }
    if (!l.compact) {
      val middle = linkedMapOf<String, Box>()
      for (left in listOf(true, false)) {
        val c = shoulderLabel(l, left); val side = if (left) "left" else "right"; val x = c.x + if (left) 24 else -104
        val y = max(bridgeY(l, left, x), bridgeY(l, left, x + 80)) + 6
        // As tall as a face button's caption (developer kit 0.10.1).
        middle["shoulder.$side"] = Box(x, y, 80.0, 18.0)
        if (l.triggers) { val t = shoulderLabel(l, left, true); middle["trigger.$side"] = if (l.triggerStyle == "inner") Box(t.x - 38, t.y + 24, 76.0, 18.0) else Box(x, y + 22, 80.0, 18.0) }
      }
      for ((id, c) in listOf("menu.select" to l.select, "menu.start" to l.start)) if (c != null) middle[id] = Box(c.x - 21, c.y + 43, 42.0, 12.0)
      for ((id, box) in middle) if (l.shoulderRow != "none" || !(id.startsWith("shoulder.") || id.startsWith("trigger."))) out[id] = box
    }
    return out
  }
  /** The standard button a control holds down, or -1. */
  fun buttonIndex(id: String?) = if (id == null) -1 else BUTTONS.indexOf(id)
}
