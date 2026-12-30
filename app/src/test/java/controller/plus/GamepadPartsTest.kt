package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Build your own controller, number for number against the developer kit (the browser
 * controller): every combination's controls and default targets on both bodies, and its layout
 * on four phone screens: fitting, shell, screen, small keys, triggers, every control, every
 * touch target in hit order, the D-pads' direction boxes and the caption slots. The vectors are
 * the kit's own output (scripts/generate-parts-vectors.mjs).
 */
class GamepadPartsTest {
  /** New names or colours are printed on the pad the player holds. Other controls are another pad. */
  @Test fun namesAndColoursDoNotMakeAnotherPad() {
    val jump=CompactPad(false,mapOf("face.south" to "Jump","face.east" to "Dash"),false)
    assertEquals(jump.controls,jump.copy(buttons=mapOf("face.south" to "Open","face.east" to "Dash")).controls)
    assertNotEquals(jump.controls,jump.copy(dpad=true).controls)
    assertNotEquals(jump.controls,jump.copy(buttons=mapOf("face.south" to "Jump")).controls)
    fun nines(names:Map<String,String>?,colors:Map<String,Int>?=null)=ControllerPad.PartsChoice(GamepadParts.Parts("buttons-9","buttons-9","none",names,colors))
    assertEquals(nines(mapOf("part.left.5" to "AX")).controls,nines(mapOf("part.left.5" to "BOW"),mapOf("part.left.5" to 2)).controls)
    // A built-in combination without names is drawn as the built-in pad, with them from parts.
    assertNotEquals(nines(null).controls,nines(mapOf("part.left.5" to "AX")).controls)
  }
  private val vectors = JSONObject(javaClass.getResource("/parts-vectors.json")!!.readText())
  private val failures = mutableListOf<String>()
  private var compared = 0

  private fun screen(name: String): GamepadParts.Screen {
    val s = vectors.getJSONObject("screens").getJSONObject(name); val b = s.getJSONArray("bounds")
    return GamepadParts.Screen(s.getDouble("w"), s.getDouble("h"), s.getDouble("scale"), s.getDouble("side"), s.getDouble("bottom"),
      GamepadParts.Bounds(b.getDouble(0), b.getDouble(1), b.getDouble(2), b.getDouble(3)))
  }
  private fun parts(key: String) = key.split("+").let { GamepadParts.Parts(it[0], it[1], it[2]) }
  private fun near(where: String, what: String, expected: Double, actual: Double?, tolerance: Double = .01) {
    compared++
    if (actual == null || abs(expected - actual) > tolerance) failures += "$where: $what expected $expected, was $actual"
  }
  private fun same(where: String, what: String, expected: Any?, actual: Any?) {
    compared++
    if (expected != actual) failures += "$where: $what expected $expected, was $actual"
  }
  private fun point(where: String, what: String, expected: Any?, actual: GamepadParts.Pt?) {
    if (expected == null || expected == JSONObject.NULL) return same(where, what, null, actual)
    val a = expected as JSONArray
    if (actual == null) { failures += "$where: $what missing"; return }
    near(where, "$what.x", a.getDouble(0), actual.x); near(where, "$what.y", a.getDouble(1), actual.y)
  }
  private fun optDouble(a: JSONArray, i: Int): Double? = if (a.isNull(i)) null else a.getDouble(i)
  private fun maybe(where: String, what: String, expected: Double?, actual: Double?) {
    if (expected == null) same(where, what, null, actual) else near(where, what, expected, actual)
  }

  @Test fun namesShortNamesHelpAndNamedCombinationsAreTheKits() {
    val n = vectors.getJSONObject("names")
    assertEquals((0 until n.getJSONArray("parts").length()).map { n.getJSONArray("parts").getString(it) }, GamepadParts.PART_IDS)
    assertEquals((0 until n.getJSONArray("shoulders").length()).map { n.getJSONArray("shoulders").getString(it) }, GamepadParts.SHOULDER_IDS)
    for ((key, map) in listOf("partNames" to GamepadParts.PART_NAMES, "partShort" to GamepadParts.PART_SHORT, "shoulderNames" to GamepadParts.SHOULDER_NAMES,
      "shoulderShort" to GamepadParts.SHOULDER_SHORT, "help" to GamepadParts.PART_HELP)) {
      val o = n.getJSONObject(key)
      assertEquals(key, o.keys().asSequence().toSet(), map.keys)
      for (id in o.keys()) assertEquals("$key $id", o.getString(id), map[id])
    }
    val named = n.getJSONObject("named")
    assertEquals(named.keys().asSequence().toSet(), GamepadParts.NAMED_PARTS.keys)
    for (id in named.keys()) {
      val p = named.getJSONObject(id)
      assertEquals(id, GamepadParts.Parts(p.getString("left"), p.getString("right"), p.getString("shoulders")), GamepadParts.NAMED_PARTS[id])
      assertEquals(id, GamepadParts.namedLayout(GamepadParts.NAMED_PARTS[id]))
    }
    // Words a player reads: plain, none of ours.
    for (text in GamepadParts.PART_NAMES.values + GamepadParts.SHOULDER_NAMES.values + GamepadParts.PART_HELP.values)
      assertTrue(text, !Regex("preset|surface|seat|wire|HID|slot|pod", RegexOption.IGNORE_CASE).containsMatchIn(text))
  }

  @Test fun everyCombinationSendsTheKitsDefaultTargetsOnBothBodies() {
    val all = vectors.getJSONObject("controls")
    var lists = 0
    for (key in all.keys()) {
      val compact = key.endsWith("@compact"); val p = parts(key.removeSuffix("@compact"))
      val expected = all.getJSONArray(key); val actual = GamepadParts.controls(p, if (compact) "compact" else "grip")
      same(key, "count", expected.length(), actual.size)
      for (i in 0 until minOf(expected.length(), actual.size)) {
        val e = expected.getJSONArray(i); val a = actual[i]; val w = "$key ${a.id}"
        same(w, "id", e.getString(0), a.id); same(w, "kind", e.getString(1), a.kind)
        same(w, "sends", e.opt(2).takeIf { it != JSONObject.NULL }, a.sends); same(w, "press", e.opt(3).takeIf { it != JSONObject.NULL }, a.press)
        same(w, "name", e.opt(4).takeIf { it != JSONObject.NULL }, a.name); same(w, "color", e.opt(5).takeIf { it != JSONObject.NULL }, a.color)
        same(w, "cap name", e.getString(6), GamepadParts.controlName(a, mapOf("face.south" to "A", "face.east" to "B", "face.west" to "X", "face.north" to "Y")))
      }
      lists++
    }
    assertEquals(726, lists)
    val nearest = vectors.getJSONObject("nearest")
    for (key in nearest.keys()) same(key, "nearest layout", nearest.getString(key), GamepadParts.nearestLayout(parts(key)))
    assertEquals(363, nearest.length())
    report("controls")
  }

  @Test fun twoPartsOnASideAreTheKits() {
    fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
    assertEquals(strings(vectors.getJSONArray("first")), GamepadParts.FIRST_IDS); assertEquals(strings(vectors.getJSONArray("second")), GamepadParts.SECOND_IDS)
    val sides = vectors.getJSONObject("sides"); val under = vectors.getJSONObject("under"); val needs = vectors.getJSONObject("needsTwoParts")
    assertEquals(GamepadParts.PART_IDS.toSet(), sides.keys().asSequence().toSet())
    for (id in GamepadParts.PART_IDS) {
      assertEquals("$id is made of", strings(sides.getJSONArray(id)), GamepadParts.sideParts(id))
      assertEquals("under $id", strings(under.getJSONArray(id)), GamepadParts.under(id))
      assertEquals("$id needs two parts", needs.getBoolean(id), GamepadParts.needsTwoParts(GamepadParts.Parts(id, "none", "lr")))
      // A side reads back as the part it is.
      val (first, second) = GamepadParts.sideChoice(GamepadParts.Parts(id, "none", "lr"), "left")
      assertEquals("$id reads back", id, GamepadParts.pairPart(first, second))
    }
    val choices = vectors.getJSONArray("pairPart")
    for (i in 0 until choices.length()) {
      val c = choices.getJSONArray(i)
      assertEquals("${c.getString(0)} with ${c.opt(1)}", if (c.isNull(2)) null else c.getString(2), GamepadParts.pairPart(c.getString(0), if (c.isNull(1)) null else c.getString(1)))
    }
    assertEquals(63, choices.length())
    for (first in GamepadParts.FIRST_IDS) for (second in GamepadParts.under(first)) assertTrue("$first over $second is a part", GamepadParts.pairPart(first, second) in GamepadParts.PART_IDS)
  }

  @Test fun requestsAreCheckedAsTheKitChecksThem() {
    val cases = vectors.getJSONArray("normalize")
    for (i in 0 until cases.length()) {
      val c = cases.getJSONArray(i); val input = c.get(0); val expected = c.opt(1)
      val actual = GamepadParts.normalize(input)
      if (expected == null || expected == JSONObject.NULL) { assertNull("case $i", actual); continue }
      val e = expected as JSONObject
      assertEquals("case $i", e.getString("left"), actual!!.left); assertEquals(e.getString("right"), actual.right); assertEquals(e.getString("shoulders"), actual.shoulders)
      val names = e.optJSONObject("names"); val colors = e.optJSONObject("colors")
      assertEquals("case $i names", names?.keys()?.asSequence()?.associateWith { names.getString(it) }, actual.names)
      assertEquals("case $i colors", colors?.keys()?.asSequence()?.associateWith { colors.getInt(it) }, actual.colors)
    }
    // As the kit: 1.0 is a colour index, 1.5 and true are not; names are 1 to 3 printable characters.
    val p = GamepadParts.normalize(JSONObject("""{"left":"buttons-9","right":"buttons-6","names":{"part.left.1":"F1","part.left.2":"A B","part.left.3":""},"colors":{"part.left.1":1.0,"part.left.2":1.5,"part.left.3":true}}"""))!!
    assertEquals("lr", p.shoulders); assertEquals(mapOf("part.left.1" to "F1"), p.names); assertEquals(mapOf("part.left.1" to 1), p.colors)
    assertNull(GamepadParts.normalize(JSONObject("""{"left":"dpad","right":"buttons-6","shoulders":null}""")))
  }

  /** A letter has the colour it has on the gamepad; a button that has none there is dark rubber. */
  @Test fun sixButtonsHaveTheGamepadsColoursAndNineAreDark() {
    fun colours(part: String) = GamepadParts.controls(GamepadParts.Parts("none", part, "none")).associate { it.name to it.color }
    val gamepad = GamepadParts.controls(GamepadParts.Parts("none", "buttons-4", "none")).associate { it.sends to it.color }
    val six = colours("buttons-6")
    assertEquals(mapOf("X" to gamepad["face.north"], "A" to gamepad["face.east"], "B" to gamepad["face.south"], "Y" to gamepad["face.west"]), six - "C" - "Z")
    assertEquals(listOf(GamepadParts.RUBBER, GamepadParts.RUBBER), listOf(six["C"], six["Z"]))
    assertEquals((1..9).associate { "$it" to GamepadParts.RUBBER }, colours("buttons-9"))
    // The Remote's A and B are the gamepad's too.
    assertEquals(listOf(six["A"], six["B"]), listOf(RemoteFacePaint.slot(0), RemoteFacePaint.slot(1)))
    // A game may still colour its own buttons, with the finish's four.
    val game = GamepadParts.normalize(JSONObject("""{"left":"none","right":"buttons-9","shoulders":"none","colors":{"part.right.5":1}}"""))!!
    assertEquals(listOf(4, 4, 4, 4, 1, 4, 4, 4, 4), GamepadParts.controls(game).map { it.color })
  }

  @Test fun scaleFloorsAreTheKits() {
    val floors = vectors.getJSONObject("floors")
    for (name in floors.keys()) for (id in GamepadParts.PART_IDS) near(name, "floor $id", floors.getJSONObject(name).getDouble(id), GamepadParts.partScaleFloor(id, screen(name)), .001)
    report("floors")
  }

  @Test fun everyLayoutIsTheKitsOnFourScreens() {
    val layouts = vectors.getJSONArray("layouts")
    var count = 0; var scaled = 0; var dropped = 0
    for (i in 0 until layouts.length()) {
      val v = layouts.getJSONObject(i)
      val key = v.getString("parts"); val body = v.getString("body"); val style = v.getString("triggerStyle")
      val where = "${v.getString("screen")} $body $style $key" + (v.optString("named").takeIf { it.isNotEmpty() }?.let { " (built-in $it)" } ?: "")
      val l = if (v.has("named")) builtIn(v.getString("named"), style) else GamepadParts.layout(parts(key), screen(v.getString("screen")), style, body, v.getBoolean("compactStart"))
      compare(where, v, l)
      count++; if (l.fit.scaled) scaled++; if (l.fit.dropped.isNotEmpty()) dropped++
    }
    assertEquals(1701, count); assertEquals(15, dropped)
    println("PARTS_LAYOUTS $count layouts compared ($scaled drawn smaller, $dropped without their second part), $compared numbers and names")
    report("layouts")
  }

  /** A named combination whose buttons a game named or coloured: the app's own built-in numbers. */
  private fun builtIn(named: String, style: String): GamepadParts.Layout {
    val fit = ScreenFit.fitting(844f, 390f, 450f)
    val built = PadLayout.make(named == "full", named == "two", named == "stick", if (style == "stacked") PadLayout.Triggers.STACKED else PadLayout.Triggers.INNER, fit)
    val p = GamepadParts.NAMED_PARTS.getValue(named).copy(names = mapOf("part.right.1" to "OK"), colors = mapOf("part.right.2" to 0))
    return GamepadParts.fromBuiltIn(built.builtInParts(), p, built.partsScreen())
  }

  private fun compare(w: String, v: JSONObject, l: GamepadParts.Layout) {
    same(w, "kind", v.getString("kind"), l.kind)
    val fit = v.getJSONArray("fit")
    near(w, "fit left", fit.getDouble(0), l.fit.left, .001); near(w, "fit right", fit.getDouble(1), l.fit.right, .001)
    same(w, "scaled", fit.getBoolean(2), l.fit.scaled); same(w, "tight", fit.getBoolean(3), l.fit.tight)
    // The sides whose second part this screen has no room for.
    same(w, "left out", v.optJSONArray("dropped")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList<String>(), l.fit.dropped)
    val lcd = v.getJSONArray("lcd")
    near(w, "lcd x", lcd.getDouble(0), l.lcd.x); near(w, "lcd y", lcd.getDouble(1), l.lcd.y); near(w, "lcd w", lcd.getDouble(2), l.lcd.w); near(w, "lcd h", lcd.getDouble(3), l.lcd.h)
    point(w, "brand", v.get("brand"), l.brand); near(w, "brand size", v.getDouble("brandSize"), l.brandSize)
    point(w, "select", v.opt("select"), l.select); point(w, "start", v.opt("start"), l.start); point(w, "menu", v.get("menu"), l.menu)
    near(w, "menu radius", v.getDouble("menuRadius"), l.menuRadius); near(w, "pill length", v.getDouble("pillLength"), l.pillLength); near(w, "pill thickness", v.getDouble("pillThickness"), l.pillThickness)
    // The gap SELECT's and START's names print at: the design's, closed where the keys' closest spot needs it (18 Dec 2026).
    // The kit leaves the design's own gap out: 12 on the full controller, 14 on the others.
    near(w, "name gap", v.optDouble("nameGap", if (l.kind == "complete") 12.0 else 14.0), GamepadParts.keyNameGap(l))
    same(w, "triggers", v.getBoolean("triggers"), l.triggers); same(w, "trigger style", v.getString("triggerStyleOut"), l.triggerStyle); same(w, "shoulder row", v.getString("shoulderRow"), l.shoulderRow)
    v.optJSONArray("grips")?.let { grips ->
      for (g in 0 until 2) { val e = grips.getJSONArray(g); val a = l.grips[g]
        point(w, "grip $g peak", e.get(0), a.peak); point(w, "grip $g side", e.get(1), a.side); point(w, "grip $g base", e.get(2), a.base) }
      near(w, "top dip", v.getDouble("topDip"), l.topDip); near(w, "waist", v.getDouble("waist"), l.waist)
    }
    v.optJSONArray("bounds")?.let { b -> near(w, "bounds left", b.getDouble(0), l.bounds.left); near(w, "bounds top", b.getDouble(1), l.bounds.top); near(w, "bounds right", b.getDouble(2), l.bounds.right); near(w, "bounds bottom", b.getDouble(3), l.bounds.bottom) }
    val triggers = v.optJSONArray("partTriggers")
    if (triggers == null) same(w, "part triggers", null, l.partTriggers) else for (t in 0 until 2) {
      val e = triggers.getJSONArray(t); val a = l.partTriggers?.getOrNull(t)
      if (a == null) { failures += "$w: part trigger $t missing"; continue }
      near(w, "trigger $t x", e.getDouble(0), a.center.x); near(w, "trigger $t y", e.getDouble(1), a.center.y)
      near(w, "trigger $t length", e.getDouble(2), a.length); near(w, "trigger $t thickness", e.getDouble(3), a.thickness); near(w, "trigger $t angle", e.getDouble(4), a.angle)
    }
    val controls = v.getJSONArray("controls")
    same(w, "control count", controls.length(), l.controls.size)
    for (i in 0 until minOf(controls.length(), l.controls.size)) {
      val e = controls.getJSONArray(i); val a = l.controls[i]; val cw = "$w ${a.id}"
      same(cw, "id", e.getString(0), a.id); same(cw, "target", e.getString(1), a.target)
      near(cw, "x", e.getDouble(2), a.center.x); near(cw, "y", e.getDouble(3), a.center.y)
      maybe(cw, "radius", optDouble(e, 4), a.radius); maybe(cw, "width", optDouble(e, 5), a.width); maybe(cw, "cap", optDouble(e, 6), a.cap)
      maybe(cw, "arm", optDouble(e, 7), a.arm); maybe(cw, "travel", optDouble(e, 8), a.travel)
    }
    v.optJSONArray("targets")?.let { targets ->
      val actual = GamepadParts.targets(l)
      same(w, "target count", targets.length(), actual.size)
      for (i in 0 until minOf(targets.length(), actual.size)) {
        val e = targets.getJSONArray(i); val a = actual[i]; val tw = "$w target $i ${a.id}"
        same(tw, "id", e.getString(0), a.id); same(tw, "kind", e.getString(1), a.kind)
        if (e.length() == 3) { same(tw, "control", e.getString(2), a.control?.id); continue }
        near(tw, "x", e.getDouble(2), a.center.x); near(tw, "y", e.getDouble(3), a.center.y)
        when (e.getString(4)) {
          "rect" -> { val r = a.rect; if (r == null) failures += "$tw: no rect" else { near(tw, "left", e.getDouble(5), r.x); near(tw, "top", e.getDouble(6), r.y); near(tw, "width", e.getDouble(7), r.w); near(tw, "height", e.getDouble(8), r.h) } }
          "circle" -> near(tw, "radius", e.getDouble(5), a.radius)
          else -> { near(tw, "width", e.getDouble(5), a.width); near(tw, "height", e.getDouble(6), a.height); near(tw, "angle", e.getDouble(7), a.angle) }
        }
      }
    }
    v.optJSONArray("pods")?.let { pods ->
      same(w, "pod count", pods.length(), l.pods.size)
      for (i in 0 until minOf(pods.length(), l.pods.size)) {
        val e = pods.getJSONObject(i); val a = l.pods[i]; val pw = "$w pod $i"
        same(pw, "side", e.getString("side"), a.side); same(pw, "part", e.getString("part"), a.part); same(pw, "type", e.getString("type"), a.type)
        same(pw, "role", e.getString("role"), a.role); same(pw, "shape", e.optString("shape").takeIf { it.isNotEmpty() }, a.shape)
        point(pw, "centre", e.get("center"), a.center); near(pw, "radius", e.getDouble("radius"), a.radius)
        for ((k, value) in listOf("outer" to a.outer, "dish" to a.dish, "cap" to a.cap, "spread" to a.spread, "recess" to a.recess, "arm" to a.arm, "well" to a.well, "pitch" to a.pitch))
          if (e.has(k)) near(pw, k, e.getDouble(k), value) else same(pw, k, null, value)
        e.optJSONArray("plate")?.let { near(pw, "plate half", it.getDouble(0), a.plate?.half); near(pw, "plate corner", it.getDouble(1), a.plate?.corner) }
        val caps = e.optJSONArray("caps")
        same(pw, "caps", caps?.length() ?: 0, a.caps.size)
        if (caps != null) for (c in 0 until minOf(caps.length(), a.caps.size)) point(pw, "cap ${c + 1}", caps.get(c), a.caps[c].center)
        e.optJSONArray("rows")?.let { rows ->
          same(pw, "rows", rows.length(), a.rows.size)
          for (r in 0 until minOf(rows.length(), a.rows.size)) { val x = rows.getJSONArray(r); val row = a.rows[r]
            near(pw, "row $r pivot x", x.getDouble(0), row.pivot.x); near(pw, "row $r pivot y", x.getDouble(1), row.pivot.y); near(pw, "row $r radius", x.getDouble(2), row.radius)
            near(pw, "row $r from", x.getDouble(3), row.from, .001); near(pw, "row $r to", x.getDouble(4), row.to, .001); near(pw, "row $r half", x.getDouble(5), row.half) }
        }
      }
    }
    v.optJSONArray("dpadTargets")?.let { dirs ->
      val actual = GamepadParts.dpadTargets(l)
      same(w, "direction count", dirs.length(), actual.size)
      for (i in 0 until minOf(dirs.length(), actual.size)) {
        val e = dirs.getJSONArray(i); val (pad, d) = actual[i]; val dw = "$w ${d.id}"
        same(dw, "id", e.getString(0), d.id); near(dw, "x", e.getDouble(1), d.center.x); near(dw, "y", e.getDouble(2), d.center.y)
        near(dw, "size", e.getDouble(3), d.size); same(dw, "button", e.getInt(4), d.button); same(dw, "pad", e.getString(5), pad.target)
      }
    }
    v.optJSONObject("captions")?.let { captions ->
      val actual = GamepadParts.captionBoxes(l)
      same(w, "caption slots", captions.keys().asSequence().toSet(), actual.keys)
      for (id in captions.keys()) { val e = captions.getJSONArray(id); val a = actual[id] ?: continue
        near(w, "caption $id x", e.getDouble(0), a.x); near(w, "caption $id y", e.getDouble(1), a.y); near(w, "caption $id w", e.getDouble(2), a.w); near(w, "caption $id h", e.getDouble(3), a.h) }
    }
  }

  private fun report(what: String) {
    if (failures.isNotEmpty()) println("PARTS_FAILURES $what ${failures.size}:\n" + failures.take(40).joinToString("\n"))
    assertTrue("${failures.size} of $compared differ:\n" + failures.take(40).joinToString("\n"), failures.isEmpty())
  }
}
