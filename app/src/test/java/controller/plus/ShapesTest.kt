package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * "Shapes (PlayStation style)": the label set, the three drawing rules, the names, the shapes'
 * geometry and what older computers get. The painted pixels are checked on a device
 * (ShapesInstrumentation).
 */
class ShapesTest {
  private val abxy = listOf("A", "B", "X", "Y")
  private val shapes = FaceShape.entries.map { FaceLegend.shape(it) }

  @Test fun thePlayersChoiceWinsAndFollowTheGameTakesTheViewsSuggestion() {
    assertEquals(listOf("standard", "classic", "playstation"), FaceLabelSet.entries.map { it.id })
    for (suggested in listOf("standard", "classic", "playstation", "unknown", "", null)) {
      assertEquals(FaceLabelSet.STANDARD, FaceLabelSet.active("standard", suggested))
      assertEquals(FaceLabelSet.CLASSIC, FaceLabelSet.active("classic", suggested))
      assertEquals(FaceLabelSet.PLAYSTATION, FaceLabelSet.active("playstation", suggested))
    }
    assertEquals(FaceLabelSet.PLAYSTATION, FaceLabelSet.active("auto", "playstation"))
    assertEquals(FaceLabelSet.STANDARD, FaceLabelSet.active("auto", "standard"))
    assertEquals(FaceLabelSet.CLASSIC, FaceLabelSet.active("auto", "classic"))
    // Anything unknown counts as classic, as before this option existed.
    for (unknown in listOf("", "PlayStation", "shapes", "xbox", null)) assertEquals(FaceLabelSet.CLASSIC, FaceLabelSet.active("auto", unknown))
    assertEquals(FaceLabelSet.CLASSIC, FaceLabelSet.active("nonsense", "playstation"))
    assertEquals(FaceLabelSet.CLASSIC, FaceLabelSet.active(null, "playstation"))
    assertTrue(FaceLabelSet.STANDARD.confirmsAtBottom); assertTrue(FaceLabelSet.PLAYSTATION.confirmsAtBottom)
    assertFalse(FaceLabelSet.CLASSIC.confirmsAtBottom)
  }

  @Test fun legendsFollowTheThreeRules() {
    fun all(set: FaceLabelSet, labels: List<String>?, menu: Boolean = false) = (0..3).map { FaceButtonLabels.legend(it, set, labels, menu) }
    // Rule 1: no letters from the game, so the set is drawn by position (0 bottom, 1 right, 2 left, 3 top).
    assertEquals(shapes, all(FaceLabelSet.PLAYSTATION, null))
    assertEquals(abxy.map { FaceLegend.text(it) }, all(FaceLabelSet.STANDARD, null))
    assertEquals(listOf("B", "A", "Y", "X").map { FaceLegend.text(it) }, all(FaceLabelSet.CLASSIC, null))
    // Rule 2: with shapes shown, each letter the computer sends becomes the shape of that button.
    assertEquals(shapes, all(FaceLabelSet.PLAYSTATION, abxy))
    assertEquals("A computer that swaps A and B swaps Cross and Circle",
      listOf(FaceShape.CIRCLE, FaceShape.CROSS, FaceShape.SQUARE, FaceShape.TRIANGLE).map { FaceLegend.shape(it) }, all(FaceLabelSet.PLAYSTATION, listOf("B", "A", "X", "Y")))
    assertEquals("A remapped Triangle shows wherever it sits; other targets stay words",
      listOf(FaceLegend.shape(FaceShape.TRIANGLE), FaceLegend.text("L2"), FaceLegend.text("OFF"), FaceLegend.text("X1")), all(FaceLabelSet.PLAYSTATION, listOf("Y", "L2", "OFF", "X1")))
    // Rule 3: with letters shown, the computer's letters are drawn as written.
    for (set in listOf(FaceLabelSet.STANDARD, FaceLabelSet.CLASSIC)) assertEquals(listOf("B", "A", "X1", "Y").map { FaceLegend.text(it) }, all(set, listOf("B", "A", "X1", "Y")))
    // Menus use the player's own marking, never the game's.
    assertEquals(listOf(FaceLegend.shape(FaceShape.CROSS), FaceLegend.shape(FaceShape.CIRCLE)), all(FaceLabelSet.PLAYSTATION, listOf("B", "A", "X", "Y"), menu = true).take(2))
    assertEquals(FaceLegend.text("B"), FaceButtonLabels.legend(0, FaceLabelSet.CLASSIC, abxy, menu = true))
    // An incomplete set of letters is no set at all.
    assertEquals(FaceLegend.shape(FaceShape.CROSS), FaceButtonLabels.legend(0, FaceLabelSet.PLAYSTATION, listOf("B")))
    // The older two-way call keeps its answers.
    assertEquals("A", FaceButtonLabels.letter(0, true, null)); assertEquals("B", FaceButtonLabels.letter(0, false, null))
  }

  @Test fun shapesAreNamedInWordsAndNeverTyped() {
    assertEquals(listOf("Cross", "Circle", "Square", "Triangle"), FaceShape.entries.map { it.title })
    assertEquals(FaceShape.entries, abxy.map { FaceShape.of(it) })
    for (other in listOf("", "a", "AB", "L2", "OFF", "0", "FIRE", " A")) assertNull(other, FaceShape.of(other))
    assertEquals("Cross", FaceLegend.shape(FaceShape.CROSS).spokenName); assertEquals("Button A", FaceLegend.text("A").spokenName)
    assertEquals("Cross", FaceLegend.shape(FaceShape.CROSS).name); assertEquals("A", FaceLegend.text("A").name)
    assertEquals(FaceLegend.text("A"), FaceLegend.of("A", FaceLabelSet.STANDARD)); assertEquals(FaceLegend.text("A"), FaceLegend.of("A", FaceLabelSet.CLASSIC))
    assertEquals(FaceLegend.shape(FaceShape.CIRCLE), FaceLegend.of("B", FaceLabelSet.PLAYSTATION)); assertEquals(FaceLegend.text("Swing"), FaceLegend.of("Swing", FaceLabelSet.PLAYSTATION))
    assertEquals("A" to "B", FaceButtonLabels.menuKeys(FaceLabelSet.STANDARD)); assertEquals("A" to "B", FaceButtonLabels.menuKeys(FaceLabelSet.CLASSIC))
    assertEquals("Cross" to "Circle", FaceButtonLabels.menuKeys(FaceLabelSet.PLAYSTATION))
    // No name, option or help text carries a typed symbol in place of a drawn shape.
    val typed = listOf(0xd7, 0x2715, 0x2716, 0x25cb, 0x25ef, 0x25a1, 0x25b3, 0x25b2, 0x2b55)
    val words = FaceShape.entries.map { it.title } + FaceButtonLabels.options.flatMap { listOf(it.first, it.second) } +
      SettingsGuide.sections.flatMap { it.items }.filter { it.first == "Button letters" }.map { it.second }
    for (text in words) assertTrue(text, text.codePoints().toArray().none { it in typed })
  }

  @Test fun theSettingOffersShapesWithinTheLimitsComputersCheck() {
    assertEquals(listOf("auto" to "Follow the game", "standard" to "A at the bottom (Xbox style)",
      "classic" to "B at the bottom (Nintendo style)", "playstation" to "Shapes (PlayStation style)"), FaceButtonLabels.options)
    for ((value, title) in FaceButtonLabels.options) { assertTrue(value.length in 1..32); assertTrue(title.length in 1..48) }
    // Every stored id except Follow the game is a label set, and every label set can be chosen.
    assertEquals(FaceLabelSet.entries.map { it.id }, FaceButtonLabels.options.drop(1).map { it.first })
    val guide = SettingsGuide.sections.flatMap { it.items }.first { it.first == "Button letters" }.second
    for (word in listOf("Cross", "Circle", "Square", "Triangle", "PlayStation")) assertTrue(word, guide.contains(word))
  }

  @Test fun menusPracticeAndMotionHelpNameTheShapesInWords() {
    val adjustable = LCDMenu("Settings", listOf(LCDMenu.Row("Shape", value = { "Gamepad" }, help = "Help") {}))
    val plain = LCDMenu("Finish", listOf(LCDMenu.Row("Classic") {}))
    // The foot draws the menu's two keys, the green check key and the red back key, whatever the
    // buttons show in a game (Kaan, 18 Dec 2026: "don't have X O"); as text each key is its mark.
    // The arrows carry invisible text-style selectors, so the words are compared, not the arrows.
    assertTrue(adjustable.navigationHint, adjustable.navigationHint.endsWith(" CHANGE   ✓ OK   ↩ BACK"))
    assertTrue(plain.navigationHint, plain.navigationHint.endsWith(" MOVE   ✓ CHOOSE   ↩ BACK"))
    val keys = adjustable.navigationPieces.filterIsInstance<LCDPiece.Key>().map { it.key }
    assertEquals(listOf(MenuKeyIcon.CONFIRM, MenuKeyIcon.BACK), keys.map { it.icon })
    assertEquals("Screen readers hear the keys as OK and Back", listOf("OK", "Back"), keys.map { it.name })
    assertTrue("No letter or shape names a menu key", keys.all { it.legend == null })
    assertEquals(listOf(MenuKeyIcon.CONFIRM.cap, MenuKeyIcon.BACK.cap), keys.map { it.cap })
    // The finish list on its shelves (left and right jump a shelf) draws the same keys.
    val shelves = FinishCatalog.menu({ "classic" }, {}, {})
    assertTrue(shelves.navigationHint, shelves.navigationHint.endsWith(" SHELF   ✓ CHOOSE   ↩ BACK"))
    // With no help on the row, the help line names the key the way the foot does.
    assertEquals("Choose a row, then press OK.", plain.help)
    assertEquals("Help", adjustable.help)
    // Practice calls the button by name.
    assertEquals("PRESS TRIANGLE", PadPractice({ FaceButtonLabels.legend(it, FaceLabelSet.PLAYSTATION, null) }, target = 3).call)
    assertEquals("PRESS CROSS", PadPractice({ FaceButtonLabels.legend(it, FaceLabelSet.PLAYSTATION, null) }, target = 0).call)
    assertEquals("PRESS B", PadPractice({ FaceButtonLabels.legend(it, FaceLabelSet.CLASSIC, null) }, target = 0).call)
    assertEquals("PRESS A", PadPractice({ FaceButtonLabels.legend(it, FaceLabelSet.STANDARD, null) }, target = 0).call)
    assertEquals("PRESS UP", PadPractice({ FaceButtonLabels.legend(it, FaceLabelSet.PLAYSTATION, null) }, target = 12).call)
    // It never asks for a button the gamepad was built without.
    fun asked(playable: Set<Int>?) = (0 until 200).map { PadPractice({ FaceButtonLabels.legend(it, FaceLabelSet.CLASSIC, null) }, playable = playable).call }.toSet()
    assertEquals(setOf("PRESS A", "PRESS B"), asked(setOf(0, 1))); assertEquals(8, asked(null).size); assertEquals(8, asked(emptySet()).size)
    assertTrue(RemotePractice().call.startsWith("A TO HIT")); assertTrue(RemotePractice { "Cross" }.call.startsWith("CROSS TO HIT"))
    // Motion help names the Remote's main key as it is drawn.
    assertTrue(StatusCatalog.of("M3").text.contains("Use A and drag"))
    assertTrue(StatusCatalog.of("M3", mainKey = "Cross").text.contains("Use Cross and drag"))
    assertNotEquals(StatusCatalog.of("M3"), StatusCatalog.of("M3", mainKey = "Cross"))
  }

  // Geometry: the contract's numbers, checked by sampling the stroked centre lines.

  @Test fun outlinesMatchTheContractGeometry() {
    assertEquals(0.31f, FaceShapeGeometry.CROSS_REACH); assertEquals(0.37f, FaceShapeGeometry.CIRCLE_RADIUS)
    assertEquals(0.31f, FaceShapeGeometry.SQUARE_HALF); assertEquals(0.42f, FaceShapeGeometry.TRIANGLE_RADIUS)
    assertEquals(1.02f, FaceShapeGeometry.LETTER_SIZE)
    val unit = 200.0
    for (stroke in listOf(0.13, 0.15, 0.1584, 0.17, 0.1825)) for (shape in FaceShape.entries) {
      val w = stroke * unit; val tag = "$shape at $stroke"
      var sx = 0.0; var sy = 0.0; var area = 0; var farthest = 0.0
      var top = Double.MAX_VALUE; var bottom = -Double.MAX_VALUE; var left = Double.MAX_VALUE; var right = -Double.MAX_VALUE
      for (py in -130..130) for (px in -130..130) {
        val x = px + 0.5; val y = py + 0.5
        if (!FaceShapeGeometry.covers(shape, x, y, unit, w)) continue
        sx += x; sy += y; area++; farthest = max(farthest, hypot(x, y))
        top = minOf(top, y); bottom = max(bottom, y); left = minOf(left, x); right = max(right, x)
      }
      assertTrue(tag, area > 2000)
      // Centre of mass at the cap's centre. The contract allows 1 pixel per 40 pixels of radius
      // (5 here); whole-pixel sampling of the slanted edges alone moves it by a tenth of a pixel.
      assertEquals(tag, 0.0, sx / area, 0.5); assertEquals(tag, 0.0, sy / area, 0.5)
      // Inside the cap, with room to spare.
      val reach = FaceShapeGeometry.reach(shape, unit.toFloat(), w.toFloat()).toDouble()
      assertEquals(tag, reach, farthest, 1.5); assertTrue(tag, reach / unit <= 0.531)
      if (shape == FaceShape.TRIANGLE) {
        // Centred by its centre of mass, not its bounding box: apex 0.42 above, base 0.21 below.
        assertEquals(tag, -(0.42 * unit + w / 2), top, 1.0); assertEquals(tag, 0.21 * unit + w / 2, bottom, 1.0)
        assertEquals(tag, 0.42 * unit * sqrt(3.0) / 2 + w / 2, right, 1.0); assertEquals(tag, -right, left, 1.0)
      } else {
        val half = (if (shape == FaceShape.CIRCLE) 0.37 else 0.31) * unit + w / 2
        for (edge in listOf(-top, bottom, -left, right)) assertEquals(tag, half, edge, 1.0)
      }
    }
  }

  @Test fun theOutlineIsTheEdgeOfTheStrokedCentreLine() {
    val unit = 100f; val cx = 300f; val cy = 200f
    for (stroke in listOf(13f, 15.84f, 18.25f)) for (shape in FaceShape.entries) {
      val steps = FaceShapeGeometry.outline(shape, cx, cy, unit, stroke); val tag = "$shape at $stroke"
      fun edge(x: Float, y: Float) = FaceShapeGeometry.centreLineDistance(shape, ((x - cx) / unit).toDouble(), ((y - cy) / unit).toDouble()) * unit
      var lines = 0; var arcs = 0; var rings = 0; var closes = 0
      for (step in steps) when (step) {
        // Every corner of the outline lies half a stroke from the centre line.
        is FaceShapeGeometry.Move -> assertEquals(tag, stroke / 2.0, edge(step.x, step.y), 0.01)
        is FaceShapeGeometry.Line -> { lines++; assertEquals(tag, stroke / 2.0, edge(step.x, step.y), 0.01) }
        // Round caps and joins: arcs of half the stroke around points on the centre line.
        is FaceShapeGeometry.Arc -> { arcs++; assertEquals(tag, stroke / 2, step.r, 0.001f); assertEquals(tag, 0.0, edge(step.cx, step.cy), 0.01); assertTrue(tag, step.sweep > 0) }
        is FaceShapeGeometry.Ring -> { rings++; assertEquals(tag, FaceShapeGeometry.CIRCLE_RADIUS * unit, step.r + (if (step.clockwise) -1 else 1) * stroke / 2, 0.001f) }
        FaceShapeGeometry.Close -> closes++
      }
      when (shape) {
        FaceShape.CIRCLE -> { assertEquals(2, rings); assertEquals(0, lines + arcs + closes) }
        // An outer edge with four round corners and a square hole wound the other way.
        FaceShape.SQUARE -> { assertEquals(4, arcs); assertEquals(2, closes); assertEquals(360f, steps.filterIsInstance<FaceShapeGeometry.Arc>().sumOf { it.sweep.toDouble() }.toFloat(), 0.01f) }
        FaceShape.TRIANGLE -> { assertEquals(3, arcs); assertEquals(2, closes); assertEquals(360f, steps.filterIsInstance<FaceShapeGeometry.Arc>().sumOf { it.sweep.toDouble() }.toFloat(), 0.01f) }
        // One outline: four arms, each ending in a half circle.
        FaceShape.CROSS -> { assertEquals(4, arcs); assertEquals(1, closes); assertTrue(steps.filterIsInstance<FaceShapeGeometry.Arc>().all { it.sweep == 180f }) }
      }
      // Each stretch of the outline starts where the last one ended: no gaps, no overlaps.
      var at: Pair<Float, Float>? = null
      for (step in steps) when (step) {
        is FaceShapeGeometry.Move -> at = step.x to step.y
        is FaceShapeGeometry.Line -> at = step.x to step.y
        is FaceShapeGeometry.Arc -> {
          val from = Math.toRadians(step.start.toDouble()); val to = Math.toRadians((step.start + step.sweep).toDouble())
          val start = (step.cx + step.r * Math.cos(from)).toFloat() to (step.cy + step.r * Math.sin(from)).toFloat()
          assertEquals(tag, start.first, at!!.first, 0.02f); assertEquals(tag, start.second, at!!.second, 0.02f)
          at = (step.cx + step.r * Math.cos(to)).toFloat() to (step.cy + step.r * Math.sin(to)).toFloat()
        }
        else -> {}
      }
    }
  }

  @Test fun theHolesAreWoundAgainstTheirOutlines() {
    // Signed area of each closed stretch: outer edges one way, holes the other.
    fun areas(shape: FaceShape): List<Double> {
      val out = ArrayList<Double>(); var points = ArrayList<Pair<Double, Double>>()
      fun flush() { if (points.size > 2) out += points.indices.sumOf { i -> val a = points[i]; val b = points[(i + 1) % points.size]; a.first * b.second - b.first * a.second } / 2; points = ArrayList() }
      for (step in FaceShapeGeometry.outline(shape, 0f, 0f, 100f, 16f)) when (step) {
        is FaceShapeGeometry.Move -> { flush(); points.add(step.x.toDouble() to step.y.toDouble()) }
        is FaceShapeGeometry.Line -> points.add(step.x.toDouble() to step.y.toDouble())
        is FaceShapeGeometry.Arc -> for (k in 1..8) { val a = Math.toRadians(step.start + step.sweep * k / 8.0); points.add(step.cx + step.r * Math.cos(a) to step.cy + step.r * Math.sin(a)) }
        is FaceShapeGeometry.Ring -> { flush(); out += (if (step.clockwise) 1 else -1) * Math.PI * step.r * step.r }
        FaceShapeGeometry.Close -> flush()
      }
      flush(); return out
    }
    for (shape in listOf(FaceShape.CIRCLE, FaceShape.SQUARE, FaceShape.TRIANGLE)) {
      val (outer, hole) = areas(shape)
      assertTrue("$shape", outer > 0 && hole < 0 && abs(hole) < outer)
    }
    assertEquals(1, areas(FaceShape.CROSS).size); assertTrue(areas(FaceShape.CROSS)[0] > 0)
    // The ink's area is the stroke's: the centre line's length times the stroke, less the four
    // inner corners counted twice, plus the four rounded outer corners.
    val square = areas(FaceShape.SQUARE).sum()
    assertEquals(4 * 62.0 * 16 - 4 * 64 + Math.PI * 64, square, 2.0)
  }

  // Older computers: what the recorded releases send, drawn under each choice.

  @Test fun olderComputersKeepTheirLettersAndThePlayerCanStillChooseShapes() {
    val names = javaClass.classLoader!!.getResourceAsStream("compatibility-hosts/hosts.list")?.bufferedReader()?.readLines().orEmpty().filter { it.isNotBlank() }
    assertTrue("The newest released desktop is replayed too", names.contains("desktop-1.12.0.json"))
    assertTrue(names.size >= 5)
    var views = 0
    for (name in names) {
      val capture = JSONObject(javaClass.classLoader!!.getResourceAsStream("compatibility-hosts/$name")!!.bufferedReader().readText())
      val frames = capture.getJSONArray("frames")
      val recorded = (0 until frames.length()).map { frames.getJSONObject(it) }.filter { it.optString("direction") == "host" }
        .mapNotNull { it.optJSONObject("json") }.filter { it.optString("type") == "view" }.mapNotNull { it.optJSONObject("view") }.filter { it.optString("kind") == "gamepad" }
      assertTrue(name, recorded.isNotEmpty())
      for (view in recorded) for (preference in listOf("auto", "standard", "classic", "playstation")) {
        views++
        // A released computer never says "playstation".
        assertNotEquals(name, "playstation", view.optString("labels"))
        val set = FaceLabelSet.active(preference, view.optString("labels")); val sent = FaceButtonLabels.from(view)
        val shown = (0..3).map { FaceButtonLabels.legend(it, set, sent) }
        if (preference == "playstation") {
          // The player's own choice needs nothing from the computer.
          assertEquals(name, (0..3).map { FaceLegend.of(sent?.get(it) ?: abxy[it], FaceLabelSet.PLAYSTATION) }, shown)
          if (sent == null || sent == abxy) assertEquals(name, shapes, shown)
        } else {
          // Letters exactly as before this option existed.
          val standard = preference == "standard" || (preference == "auto" && view.optString("labels") == "standard")
          assertEquals("$name $preference", (0..3).map { FaceLegend.text(FaceButtonLabels.letter(it, standard, sent)) }, shown)
        }
      }
    }
    assertTrue(views >= 20)
  }
}
