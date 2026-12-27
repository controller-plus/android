package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Your own colours, Matte's grain and the light rim against the browser's vectors
 * (testing/look-colour-vectors.json from the SDK's web/look-colour.mjs; iOS LookColourTests).
 * Whole themes need the real android.graphics colours, so they are checked on a device
 * (LooksPolishInstrumentation); here, every rule that is only numbers and strings.
 */
class LookColourTest {
  private val vectors = JSONObject(javaClass.classLoader!!.getResourceAsStream("look-colour-vectors.json")!!.bufferedReader().use { it.readText() })
  private fun list(name: String) = vectors.getJSONArray(name).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
  private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }

  @Test fun everySlotOfEveryLookRecoloursAsTheBrowserDoesToTheByte() {
    val slots = list("slots")
    assertEquals(1296, slots.size)
    var wrong = 0; var first = ""
    for (v in slots) {
      val out = LookColour.recolourSet(strings(v.getJSONArray("set")), v.getString("target"))
      if (out != strings(v.getJSONArray("out")) && wrong++ == 0) first = "${v.getString("look")} ${v.getString("slot")} ${v.getString("target")}: $out for ${v.getJSONArray("out")}"
    }
    assertEquals(first, 0, wrong)
  }

  @Test fun thePlusFollowsTheBrowsersRuleAndTakesThePrintWhereItWouldMeltIntoTheBody() {
    // The rule and threshold are the browser's; every finish on every sample body is compared with
    // the browser's on a device (LooksPolishInstrumentation), as android.graphics colours are not
    // real here, so these themes give their colours by hand.
    val pluses = vectors.getJSONObject("pluses")
    assertEquals(pluses.getString("red"), LookColour.PLUS_RED); assertEquals(pluses.getDouble("near"), LookColour.PLUS_NEAR, 0.0)
    fun c(hex: String) = LookColour.colourOf(hex)
    fun plus(t: PadTheme) = LookColour.rgbOf(LookColour.plusColour(t))
    val classic = PadTheme.classic.copy(fx = PadTheme.FX.NONE, bodyTop = c("#c9c9ce"), print = c("#625e76"), accent = emptyList(), plus = null, mixed = false)
    assertEquals("#c8323a", plus(classic))
    assertEquals("a red body turns the red plus to the print", "#ffffff", plus(classic.copy(bodyTop = c("#e5484d"), print = c("#ffffff"))))
    assertEquals("a blue body keeps it", "#c8323a", plus(classic.copy(bodyTop = c("#3d6bff"), print = c("#ffffff"))))
    val chrome = classic.copy(fx = PadTheme.FX.SHEEN, accent = listOf(c("#e5393b")), bodyTop = c("#c8ccd2"), print = c("#3b4049"))
    assertEquals("#e5393b", plus(chrome))
    assertEquals("#ffffff", plus(chrome.copy(bodyTop = c("#e5484d"), print = c("#ffffff"))))
    // Camo: an effect without colours of its own draws the print, and the accent slot starts there.
    val camo = classic.copy(fx = PadTheme.FX.SHEEN, bodyTop = c("#6b7048"), print = c("#e6dcc0"))
    assertEquals("#e6dcc0", plus(camo)); assertEquals("#e6dcc0", camo.plusHex)
    assertEquals("#c8323a", classic.plusHex)
    // The player's own accent, unless it is the body's own colour; a mix draws the print.
    assertEquals("#3d6bff", plus(classic.copy(plus = c("#3d6bff"))))
    assertEquals("#ffffff", plus(classic.copy(plus = c("#3d6bff"), bodyTop = c("#3d6bff"), print = c("#ffffff"))))
    assertEquals("#e6dcc0", plus(classic.copy(mixed = true, bodyTop = c("#6b7048"), print = c("#e6dcc0"))))
  }

  @Test fun theSweepIsTheBrowsers() {
    val sweep = vectors.getJSONObject("sweep")
    assertEquals(sweep.getDouble("lead"), LookTilt.SWEEP_LEAD.toDouble(), 0.0); assertEquals(sweep.getDouble("half"), LookTilt.SWEEP_HALF.toDouble(), 0.0)
    assertEquals(sweep.getDouble("drop"), LookTilt.SWEEP_DROP.toDouble(), 0.0)
    assertEquals(sweep.getLong("period"), LookTilt.SWEEP_PERIOD); assertEquals(sweep.getLong("crystalPeriod"), LookTilt.SWEEP_CRYSTAL_PERIOD)
    assertEquals(sweep.getInt("alpha"), LookTilt.SWEEP_ALPHA); assertEquals(sweep.getInt("crystalAlpha"), LookTilt.SWEEP_CRYSTAL_ALPHA)
    assertEquals(sweep.getString("tint"), LookTilt.SWEEP_TINT); assertEquals(sweep.getString("afterglowTint"), LookTilt.SWEEP_AFTERGLOW_TINT)
    val bands = sweep.getJSONArray("bands").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    assertEquals(6, bands.size)
    for (b in bands) {
      val mine = LookTilt.sweep(b.getLong("time"), b.getDouble("width").toFloat(), LookLight(mx = b.getDouble("mx").toFloat(), my = b.getDouble("my").toFloat()),
        PadTheme.FX.valueOf(b.getString("fx").uppercase()))
      val from = b.getJSONArray("from"); val to = b.getJSONArray("to")
      assertEquals(b.toString(), from.getDouble(0), mine.x0.toDouble(), .01); assertEquals(b.toString(), from.getDouble(1), mine.y0.toDouble(), .01)
      assertEquals(b.toString(), to.getDouble(0), mine.x1.toDouble(), .01); assertEquals(b.toString(), to.getDouble(1), mine.y1.toDouble(), .01)
      assertEquals(b.getString("tint"), mine.tint); assertEquals(b.getInt("alpha"), mine.alpha)
    }
  }

  @Test fun randomSetsRecolourAsTheBrowserDoes() {
    val random = list("random")
    assertEquals(160, random.size)
    for (v in random) assertEquals(v.toString(), strings(v.getJSONArray("out")), LookColour.recolourSet(strings(v.getJSONArray("set")), v.getString("target")))
  }

  @Test fun aCamoKeepsItsStepsAndAMetalItsLight() {
    // Olive drab to a blue: every patch is still darker or lighter than the base, in the same order.
    val camo = listOf("#6b7048", "#3b4529d9", "#8a7a4fd9", "#2c2a1ed9", "#56603dd9")
    val blue = LookColour.recolourSet(camo, "#3d6bff")
    assertEquals("#3d6bff", blue[0])
    fun light(hex: String) = LookColour.oklab(hex.take(7))[0]
    for (i in 1 until camo.size) assertEquals(camo[i], light(camo[i]) < light(camo[0]), light(blue[i]) < light(blue[0]))
    assertTrue("alpha kept", blue.drop(1).all { it.length == 9 && it.endsWith("d9") })
    // A metal's light and shadow keep their order.
    val metal = LookColour.recolourSet(listOf("#7a808a", "#3a3d44", "#eef3fa", "#0b0c0e"), "#c8323a")
    assertTrue(light(metal[2]) > light(metal[0]) && light(metal[0]) > light(metal[1]) && light(metal[1]) > light(metal[3]))
    // A set of many hues (Classic's four buttons) takes the colour for every member; a camo is one family.
    assertTrue(LookColour.manyHues(listOf("#e5484d", "#ffd23f", "#2f9b55", "#3d6bff").map(LookColour::oklab)))
    assertFalse(LookColour.manyHues(camo.map { LookColour.oklab(it.take(7)) }))
  }

  @Test fun theBarsAreTheBrowsers() {
    val hsl = list("hsl")
    assertEquals(128, hsl.size)
    for (v in hsl) {
      if (v.has("hsl")) assertEquals(v.getString("colour"), (0..2).map { v.getJSONArray("hsl").getInt(it) }, LookColour.hsl(v.getString("colour")))
      else assertEquals(v.toString(), v.getString("colour"), LookColour.hexOfHsl(v.getInt("h"), v.getInt("s"), v.getInt("l")))
    }
    // Colour goes round; Strength and Brightness stop at their ends.
    assertEquals(listOf(359, 50, 50), LookColour.stepBar(LookColour.Bar.HUE, listOf(0, 50, 50), -1))
    assertEquals(listOf(4, 50, 50), LookColour.stepBar(LookColour.Bar.HUE, listOf(359, 50, 50), 5))
    assertEquals(listOf(10, 100, 50), LookColour.stepBar(LookColour.Bar.STRENGTH, listOf(10, 98, 50), 5))
    assertEquals(listOf(10, 50, 0), LookColour.stepBar(LookColour.Bar.LIGHT, listOf(10, 50, 3), -5))
    assertEquals(7, LookColour.barStops(LookColour.Bar.HUE, listOf(0, 0, 0)).size)
    assertEquals(listOf("#808080", "#bf4040", "#ff0000"), LookColour.barStops(LookColour.Bar.STRENGTH, listOf(0, 30, 50)))
    assertEquals(.5f, LookColour.barAt(LookColour.Bar.LIGHT, listOf(0, 0, 50)), 1e-6f)
    // Held: a first repeat after 350 ms, then every 50 ms, five steps at a time after 1.2 s.
    assertEquals(listOf(350L, 50L, 1200L, 5L), listOf(LookColour.REPEAT_DELAY, LookColour.REPEAT_EVERY, LookColour.REPEAT_AFTER, LookColour.REPEAT_FAST.toLong()))
  }

  @Test fun theMatteGrainIsTheBrowsersTile() {
    val g = vectors.getJSONObject("grain")
    assertEquals(g.getInt("size"), LookColour.GRAIN_SIZE); assertEquals(g.getLong("seed"), LookColour.GRAIN_SEED); assertEquals(g.getInt("amplitude"), LookColour.GRAIN_AMPLITUDE)
    val tile = LookColour.grainTile()
    assertEquals(64 * 64 * 4, tile.size)
    var hash = 0x811c9dc5L
    for (b in tile) hash = ((hash xor b.toLong()) * 0x01000193L) and 0xffffffffL
    assertEquals(g.getLong("hash"), hash)
    assertEquals(g.getInt("alphaSum"), (0 until tile.size / 4).sumOf { tile[it * 4 + 3] })
    val first = g.getJSONArray("first")
    for (i in 0 until first.length()) assertEquals("byte $i", first.getInt(i), tile[i])
    // Fine and faint: no cell above the amplitude.
    assertTrue((0 until tile.size / 4).all { tile[it * 4 + 3] <= LookColour.GRAIN_AMPLITUDE })
  }

  @Test fun everyRimFromTheBrowsersShellIsTheBrowsers() {
    fun shell(s: JSONObject) = LookColour.Shell(s.getString("top"), s.getString("bottom"), s.getString("bumper"), strings(s.getJSONArray("split")),
      when (s.getString("texture")) { "metal" -> PadTheme.Texture.METAL; "camo" -> PadTheme.Texture.CAMO; "digital" -> PadTheme.Texture.DIGITAL; else -> PadTheme.Texture.NONE },
      strings(s.getJSONArray("pattern")))
    val rims = list("rims").map { it.getString("look") to it } + list("themes").map { "${it.getString("look")} ${it.getJSONObject("colours")}" to it.getJSONObject("rim") }
    assertEquals(69 + 84, rims.size)
    var wide = 0
    for ((name, v) in rims) {
      val rim = LookColour.rim(shell(v.getJSONObject("shell")))
      assertEquals(name, v.getString("top"), rim.top); assertEquals(name, v.getString("bottom"), rim.bottom)
      assertEquals(name, v.getDouble("width"), rim.width, 1e-9); assertEquals(name, v.getDouble("soft"), rim.soft, 1e-9)
      if (rim.width > 0) wide++
    }
    assertTrue(wide > 10)
    // The four dark looks that met the glow have the whole rim; light looks none.
    val byLook = list("rims").associateBy { it.getString("look") }
    for (id in listOf("urban-camo", "gunmetal", "night-camo", "black-gold")) assertEquals(id, 3.0, byLook.getValue(id).getDouble("width"), 0.0)
    for (id in listOf("classic", "snow", "sand", "camo", "cube", "cherry", "lagoon")) assertEquals(id, 0.0, byLook.getValue(id).getDouble("width"), 0.0)
    assertEquals("#3b3b44", LookColour.GLOW_EDGE)
  }

  @Test fun looksCarryColoursAndASurfaceAndBothNeedPro() {
    val classic = ControllerLook.matched("classic")
    assertEquals("", classic.colours); assertEquals("glossy", classic.surface); assertFalse(classic.needsPro)
    assertTrue(classic.copy(surface = "matte").needsPro); assertEquals("classic", classic.copy(surface = "matte").finish)
    assertTrue(classic.copy(colours = "#3d6bff,,,").needsPro); assertEquals("classic", classic.copy(colours = "#3d6bff,,,").finish)
    // A look saved before colours and surfaces existed reads as its own colours, Glossy.
    val camo = ControllerLook.matched("camo")
    val old = JSONObject().put("body", camo.body).put("buttons", camo.buttons).put("screen", camo.screen).put("effect", camo.effect)
    assertEquals(camo, ControllerLook.from(old))
    val blue = camo.copy(colours = "#3d6bff,,,#ffd23f", surface = "matte")
    assertEquals(blue, ControllerLook.from(blue.json()))
    assertNull(ControllerLook.from(JSONObject(old.toString()).put("colours", "#3D6BFF,,,")))
    assertNull(ControllerLook.from(JSONObject(old.toString()).put("surface", "satin")))
    assertNull(ControllerLook.from(JSONObject(old.toString()).put("colours", 7)))
    assertEquals(setOf("body", "buttons", "screen", "effect", "colours", "surface"), blue.fields.keys)
  }

  @Test fun theWireSaysDesignedNeverEmptyAndAFinishKeepsTheSurface() {
    val camo = ControllerLook.matched("camo").copy(surface = "matte")
    assertEquals("designed", camo.coloursValue)
    val blue = camo.applying(JSONObject().put("look-colours", "#3d6bff,,,"))!!
    assertEquals("#3d6bff,,,", blue.colours); assertEquals("#3d6bff,,,", blue.coloursValue)
    assertEquals("", blue.applying(JSONObject().put("look-colours", "designed"))!!.colours)
    assertNull(blue.applying(JSONObject().put("look-colours", "")))
    for (bad in listOf(",,,", "#3d6bff", "#3d6bff,,", "#3D6BFF,,,", "#3d6bff,,,,", "red,,,")) assertNull(bad, blue.applying(JSONObject().put("look-colours", bad)))
    assertNull(blue.applying(JSONObject().put("look-surface", "satin")))
    assertEquals("glossy", blue.applying(JSONObject().put("look-surface", "glossy"))!!.surface)
    // A whole finish starts from its own colours and keeps the surface.
    val snow = blue.applying(JSONObject().put("finish", "snow"))!!
    assertEquals("snow", snow.finish); assertEquals("", snow.colours); assertEquals("matte", snow.surface)
    assertEquals("matte", ControllerLook.surprise("matte").surface); assertEquals("glossy", ControllerLook.surprise().surface)
    // The row's own grammar: "" or four entries, at least one a lowercase colour.
    assertEquals(mapOf("body" to "#3d6bff", "accent" to "#ffd23f"), LookColour.parse("#3d6bff,,,#ffd23f"))
    assertEquals("#3d6bff,,,#ffd23f", LookColour.format(mapOf("body" to "#3d6bff", "buttons" to null, "accent" to "#ffd23f")))
    assertEquals("", LookColour.format(mapOf("body" to null)))
    assertTrue(LookColour.valid("")); assertFalse(LookColour.valid(",,,"))
  }

  @Test fun theColoursRowAdvertisesItsSlotsAndTakesOnlyItsOwnGrammar() {
    var value = "designed"
    val row = ControllerSetting("look-colours", "Colours", "Change the colour of the body, buttons, D-pad or accent. Your own colours need Pro.",
      listOf("designed" to "As designed"), { value }, custom = "slots") { value = it }
    val report = row.report()!!
    assertEquals("slots", report.getString("custom")); assertEquals("designed", report.getString("value"))
    row.set("#3d6bff,,,"); assertEquals("#3d6bff,,,", value)
    for (bad in listOf("", ",,,", "#3D6BFF,,,", 42)) { row.set(bad); assertEquals("#3d6bff,,,", value) }
    row.set("designed"); assertEquals("designed", value)
    // No other row takes a colours value.
    var body = "classic"
    ControllerSetting("look-body", "Body", "", listOf("classic" to "Classic"), { body }, custom = "slots") { body = it }.set("#3d6bff,,,")
    assertEquals("classic", body)
  }
}
