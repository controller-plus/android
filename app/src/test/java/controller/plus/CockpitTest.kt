package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** What the phone takes from a view's `cockpit`, `menu` and `instruments.charge`: the SDK's src/cockpit.mjs,
 *  with the cases of its tests/cockpit.test.mjs. */
class CockpitTest {
  private fun button(id: Any?, label: Any?, look: Any? = null, needs: Any? = null) = JSONObject().apply {
    put("button", id); put("label", label); look?.let { put("look", it) }; needs?.let { put("needs", it) }
  }
  private fun view(left: Any? = null, right: Any? = null) = JSONObject().put("kind", "gamepad").put("cockpit", JSONObject().put("left", left).put("right", right))
  private fun list(vararg items: Any?) = JSONArray().apply { items.forEach { put(it) } }

  @Test fun aRacingGamesTwoButtonsKeepTheirLooksAndMark() {
    val cockpit = Cockpit.from(view(list(button("face.west", "DRIFT", "tire")), list(button("face.south", "BOOST", "boost", 0.3))))!!
    assertEquals(listOf(CockpitButton(2, "DRIFT", CockpitButton.Look.TIRE)), cockpit.left)
    assertEquals(listOf(CockpitButton(0, "BOOST", CockpitButton.Look.BOOST, 0.3)), cockpit.right)
    assertEquals("BOOST", cockpit.label(0)); assertNull(cockpit.label(1))
  }
  @Test fun aSingleButtonStandsWithoutAListAndASideMayStayEmpty() {
    val one = Cockpit.from(view(null, button("face.south", " HORN ")))!!
    assertEquals(emptyList<CockpitButton>(), one.left)
    assertEquals(listOf(CockpitButton(0, "HORN")), one.right)
  }
  @Test fun wrongButtonsAreLeftOutAndTheRestStays() {
    val wrong = listOf(JSONObject.NULL, true, 3, "face.south", JSONArray(), JSONObject(), button("trigger.left", "BRAKE"), button("trigger.right", "GAS"),
      button("menu.start", "START"), button("dpad.up", "UP"), button("dpad.left", "LEFT"), button("nothing", "X"), button(7, "X"), button("face.east", ""), button("face.east", "   "),
      // A stick's click has no key on the Wheel or in Flight.
      button("stick.left.press", "HORN"), button("stick.right.press", "HORN"),
      button("face.east", "ELEVEN CHAR"), button("face.east", 5), button("face.east", "A\nB"), button("face.east", "A" + String(Character.toChars(0x200d)) + "B"))
    for (bad in wrong) {
      assertEquals(bad.toString(), listOf(CockpitButton(3, "JUMP")), Cockpit.from(view(list(bad, button("face.north", "JUMP"))))!!.left)
      assertNull(bad.toString(), Cockpit.from(view(bad)))
    }
    for (id in listOf("face.south", "face.east", "face.west", "face.north", "shoulder.left", "shoulder.right", "menu.select"))
      assertEquals(id, GamepadParts.BUTTONS.indexOf(id), Cockpit.from(view(button(id, "GO")))!!.left.single().index)
  }
  @Test fun aButtonAppearsOnceAndASideHoldsTwo() {
    val cockpit = Cockpit.from(view(list(button("face.west", "ONE"), button("face.west", "TWO"), button("face.north", "THREE"), button("face.east", "FOUR")),
      list(button("face.north", "FIVE"), button("face.south", "SIX"))))!!
    assertEquals(listOf("ONE", "THREE"), cockpit.left.map { it.label })
    assertEquals(listOf("SIX"), cockpit.right.map { it.label })
  }
  @Test fun aButtonOfTheOtherSideIsLeftOut() {
    val drift = button("face.west", "DRIFT", "tire"); val boost = button("face.south", "BOOST", "boost", .1)
    // STEADY would press what DRIFT presses, and FIRE what BOOST presses.
    val cockpit = Cockpit.from(view(drift, list(drift, boost, button("face.south", "FIRE", "fire"), button("face.west", "STEADY"))))!!
    assertEquals(listOf("DRIFT"), cockpit.left.map { it.label }); assertEquals(listOf("BOOST"), cockpit.right.map { it.label })
    assertEquals(listOf(CockpitButton(4, "HORN")), Cockpit.from(view(button("shoulder.left", " HORN ", "gold", 7)))!!.left)
  }
  @Test fun aViewKeepsItsUsablePartWhateverElseItHolds() {
    val view = view(list(button("face.west", "DRIFT", "tire"), JSONObject().put("button", "nothing")), 5).put("menu", JSONObject().put("rows", JSONArray()))
      .put("instruments", JSONObject().put("charge", JSONObject().put("face.south", .3)).put("rpm", 9))
    assertEquals(Cockpit(listOf(CockpitButton(2, "DRIFT", CockpitButton.Look.TIRE)), emptyList()), Cockpit.from(view))
    assertNull(GameMenu.from(view))
    assertEquals(GamepadInstruments(charge = mapOf(0 to .3)), GamepadInstruments.from(view))
  }
  @Test fun unknownLooksArePlainAndOnlyARealShareIsAMark() {
    for (look in listOf("rocket", 1, true, JSONObject.NULL, "BOOST")) assertEquals(CockpitButton.Look.PLAIN, Cockpit.from(view(button("face.south", "GO", look)))!!.left.single().look)
    for (needs in listOf(0, -.1, 1.01, "0.3", true, JSONObject.NULL, java.math.BigDecimal("1e1000"))) assertEquals(needs.toString(), 0.0, Cockpit.from(view(button("face.south", "GO", "boost", needs)))!!.left.single().needs, 0.0)
    assertEquals(1.0, Cockpit.from(view(button("face.south", "GO", "boost", 1)))!!.left.single().needs, 0.0)
  }
  @Test fun lettersAreCountedAsAPersonCountsThem() {
    val car = String(Character.toChars(0x1f697))
    assertEquals(car.repeat(10), Cockpit.from(view(button("face.south", car.repeat(10))))!!.left.single().label)
    assertNull(Cockpit.from(view(button("face.south", car.repeat(11)))))
  }
  @Test fun hostileCockpitsShowTheRegularControls() {
    assertNull(Cockpit.from(JSONObject()))
    for (bad in listOf(JSONObject.NULL, true, 1, "x", JSONArray(), JSONObject())) assertNull(bad.toString(), Cockpit.from(JSONObject().put("kind", "gamepad").put("cockpit", bad)))
    for (kind in listOf("remote", "waiting", "surface", "")) assertNull(kind, Cockpit.from(view(button("face.south", "GO")).put("kind", kind)))
  }

  private fun menu(rows: Any?, at: Any? = null, title: Any? = "PAUSED") = JSONObject().put("kind", "gamepad").put("menu", JSONObject().put("rows", rows).put("at", at).put("title", title))
  @Test fun aPauseMenuKeepsItsRowsInOrder() {
    val menu = GameMenu.from(menu(list("RESUME", JSONObject().put("label", "RESET CAR").put("help", "Back on the road."), JSONObject().put("label", "CHANGE VIEW").put("value", "BEHIND")), 1))!!
    assertEquals(GameMenu("PAUSED", listOf(GameMenu.Row("RESUME"), GameMenu.Row("RESET CAR", help = "Back on the road."), GameMenu.Row("CHANGE VIEW", "BEHIND")), 1), menu)
  }
  @Test fun aMenuWithAHoleInItIsNoMenu() {
    for (bad in listOf(JSONObject.NULL, 4, true, "", "  ", "x".repeat(29), "A\tB", JSONObject(), JSONObject().put("label", 3), JSONArray())) assertNull(bad.toString(), GameMenu.from(menu(list("RESUME", bad))))
    for (rows in listOf(null, JSONObject(), "RESUME", JSONArray())) assertNull(rows.toString(), GameMenu.from(menu(rows)))
    for (bad in listOf(JSONObject.NULL, true, "x", JSONArray(), JSONObject())) assertNull(GameMenu.from(JSONObject().put("kind", "gamepad").put("menu", bad)))
    assertNull(GameMenu.from(menu(list("RESUME")).put("kind", "remote")))
  }
  @Test fun wrongValuesAndHelpAreLeftOutAndTwelveRowsAreTheMost() {
    val row = GameMenu.from(menu(list(JSONObject().put("label", "VIEW").put("value", "x".repeat(15)).put("help", 7))))!!.rows.single()
    assertEquals(GameMenu.Row("VIEW"), row)
    // Rows past the twelfth are not even read.
    val many = JSONArray().apply { repeat(12) { put("ROW $it") }; put(JSONObject.NULL) }
    assertEquals(12, GameMenu.from(menu(many))!!.rows.size)
    assertEquals(11, GameMenu.from(menu(JSONArray().apply { repeat(20) { put("ROW $it") } }, 19))!!.at)
  }
  @Test fun theChosenRowStaysOnTheListAndAWrongTitleIsNone() {
    val rows = list("ONE", "TWO", "THREE")
    for ((at, want) in listOf(0 to 0, 2 to 2, 9 to 2, -4 to 0, 1.0 to 1, 1.5 to 0, "1" to 0, true to 0, JSONObject.NULL to 0, 1e300 to 2, java.math.BigDecimal("1e1000") to 0)) assertEquals(at.toString(), want, GameMenu.from(menu(rows, at))!!.at)
    for (title in listOf("", "  ", 3, JSONObject.NULL, "x".repeat(21), "A\u0007")) assertNull(title.toString(), GameMenu.from(menu(rows, 0, title))!!.title)
    assertEquals("GAME PAUSED", GameMenu.from(menu(rows, 0, " GAME PAUSED "))!!.title)
  }
  @Test fun theMenuPadSendsItsCheckBackArrowsAndStartOnly() {
    val held = Controls(at = 12.0).apply { axes.fill(.5); buttons.indices.forEach { buttons[it] = it / 100.0 + .01 } }
    for (accept in 0..1) {
      val sent = GameMenu.keys(held, accept)
      assertEquals(12.0, sent.at!!, 0.0)
      assertTrue(sent.axes.all { it == 0.0 })
      assertEquals(held.buttons[accept], sent.buttons[0], 0.0); assertEquals(held.buttons[1 - accept], sent.buttons[1], 0.0)
      for (i in 2..15) assertEquals("$i", if (i == 9 || i >= 12) held.buttons[i] else 0.0, sent.buttons[i], 0.0)
    }
  }

  private fun charge(value: Any?) = GamepadInstruments.from(JSONObject().put("kind", "gamepad").put("instruments", JSONObject().put("charge", value).put("rpm", 0.5)))
  @Test fun chargeIsReadOnItsOwnAndAWrongOneHurtsNothingElse() {
    assertEquals(mapOf(0 to 0.74, 2 to 0.0), charge(JSONObject().put("face.south", 0.74).put("face.west", 0)).charge)
    assertEquals(emptyMap<Int, Double>(), charge(JSONObject()).charge)
    for (bad in listOf(JSONObject.NULL, 0.5, true, "0.5", JSONArray(), JSONObject().put("face.south", 1.01), JSONObject().put("face.south", -0.1), JSONObject().put("face.south", "1"),
      JSONObject().put("face.south", 0.5).put("trigger.left", 0.5), JSONObject().put("trigger.right", 0.5), JSONObject().put("gas", 0.5), JSONObject().put("stick.left.press", 0.5),
      JSONObject().put("face.south", 0.5).put("nothing", 0.5), JSONObject().put("face.south", JSONObject.NULL),
      JSONObject(mapOf("face.south" to 0, "face.east" to 0, "face.west" to 0, "face.north" to 0, "shoulder.left" to 0)))) {
      val read = charge(bad)
      assertNull(bad.toString(), read.charge); assertEquals(0.5, read.rpm!!, 0.0)
    }
  }

  /** The views the pictures are made with, as a game would send them. */
  @Test fun thePicturesShowWhatAGameWouldSend() {
    val demos = JSONObject(File("src/debug/assets/cockpit/demos.json").readText())
    assertEquals(setOf("car", "car-held", "slalom", "menu"), demos.keys().asSequence().toSet())
    fun view(name: String) = demos.getJSONObject(name).getJSONObject("view")
    val race = Cockpit(listOf(CockpitButton(2, "DRIFT", CockpitButton.Look.TIRE)), listOf(CockpitButton(0, "BOOST", CockpitButton.Look.BOOST, .3)))
    for (name in listOf("car", "car-held", "menu")) {
      assertEquals(name, race, Cockpit.from(view(name)))
      val instruments = GamepadInstruments.from(view(name))
      assertEquals(name, mapOf(0 to .74), instruments.charge); assertEquals(name, listOf("128 KM/H", "BOOST READY"), instruments.lcd)
    }
    assertEquals(setOf(0, 2), demos.getJSONObject("car-held").getJSONArray("held").let { held -> (0 until held.length()).map(held::getInt) }.toSet())
    assertEquals(Cockpit(listOf(CockpitButton(3, "BOOST", CockpitButton.Look.BOOST)), listOf(CockpitButton(0, "FIRE", CockpitButton.Look.FIRE), CockpitButton(2, "STEADY"))), Cockpit.from(view("slalom")))
    assertEquals(2, GamepadInstruments.from(view("slalom")).lcd!!.size); assertNull(GameMenu.from(view("car")))
    val menu = GameMenu.from(view("menu"))!!
    assertEquals("PAUSED", menu.title); assertEquals(1, menu.at)
    assertEquals(listOf("RESUME" to null, "RESET CAR" to null, "CHANGE VIEW" to "BEHIND"), menu.rows.map { it.label to it.value })
  }

  @Test fun aCapSinksIn60MillisecondsAndReturnsIn120() {
    val motion = CockpitMotion()
    motion.set(null, false, null, 0, true)
    motion.set(null, true, null, 5000, true)
    assertEquals(0f, motion.depth(5000), 0f)
    assertTrue(motion.depth(5020) in 0.01f..0.99f)
    assertTrue(motion.moving(5059))
    assertEquals(1f, motion.depth(5060), 0f)
    assertFalse(motion.moving(5060))
    motion.set(null, false, null, 6000, true)
    assertEquals(1f, motion.depth(6000), 0f)
    assertTrue(motion.depth(6060) in 0.01f..0.99f)
    assertTrue(motion.moving(6119))
    assertEquals(0f, motion.depth(6120), 0f)
    assertFalse(motion.moving(6120))
  }

  @Test fun changingDirectionMidPressAndRetargetingChargeNeverJump() {
    val boost = CockpitButton(0, "BOOST", CockpitButton.Look.BOOST, .3)
    val motion = CockpitMotion()
    motion.set(boost, false, .2, 0, true)
    assertEquals(.2f, motion.fill(0), 0f)
    assertFalse(motion.moving(0))
    motion.set(boost, true, .8, 1000, true)
    assertEquals(.2f, motion.fill(1000), .00001f)
    assertTrue(motion.lit && motion.burning)
    val fill = motion.fill(1020)
    val depth = motion.depth(1020)
    assertTrue(fill > .2f && fill < .8f)
    motion.set(boost, false, .1, 1020, true)
    assertEquals(depth, motion.depth(1020), .00001f)
    assertEquals(fill, motion.fill(1020), .00001f)
    assertFalse(motion.lit || motion.burning)
    assertTrue(motion.fill(1080) in .1f..fill)
    motion.set(boost, false, .1, 1090, true)
    assertTrue(motion.fill(1109) > .1f)
    assertEquals(.1f, motion.fill(1110), 0f)
    assertFalse(motion.moving(1140))
  }

  @Test fun onlyTheLengthOfTheLineLagsTheGame() {
    val boost = CockpitButton(0, "BOOST", CockpitButton.Look.BOOST, .3)
    val motion = CockpitMotion()
    motion.set(boost, true, .1, 0, true)
    assertFalse(motion.lit || motion.burning)
    motion.set(boost, true, .3, 20, true)
    assertTrue(motion.fill(20) < .3f && motion.lit && motion.burning)
    motion.set(boost, true, .02, 30, true)
    assertTrue(motion.lit && motion.burning)
    motion.set(boost, true, 0.0, 40, true)
    assertTrue(motion.fill(40) > 0f)
    assertFalse(motion.lit || motion.burning)
    motion.set(boost, true, .25, 40, true)
    assertFalse(motion.lit || motion.burning)
    assertTrue(motion.moving(129))
    assertFalse(motion.moving(130))
    motion.set(boost, false, null, 200, true)
    assertTrue(motion.lit && !motion.burning)
    assertEquals(1f, motion.fill(290), 0f)
  }

  @Test fun reducedMotionSwitchesBothPartsImmediately() {
    val boost = CockpitButton(0, "BOOST", CockpitButton.Look.BOOST, .3)
    val motion = CockpitMotion()
    motion.set(boost, false, 0.0, 0, false)
    motion.set(boost, true, .85, 20, false)
    assertEquals(1f, motion.depth(20), 0f)
    assertEquals(.85f, motion.fill(20), 0f)
    assertTrue(motion.burning)
    assertFalse(motion.moving(20))
    motion.set(boost, false, .1, 30, false)
    assertEquals(0f, motion.depth(30), 0f)
    assertEquals(.1f, motion.fill(30), 0f)
    assertFalse(motion.moving(30) || motion.lit)
  }

  /** BOOST lights as the game does: it starts at its mark and then burns until it is let go or empty. */
  @Test fun boostStartsAtItsMarkAndThenBurnsUntilItIsEmpty() {
    val boost = CockpitButton(0, "BOOST", CockpitButton.Look.BOOST, .1)
    fun burnt(vararg frames: Pair<Boolean, Double?>): List<Boolean> { var on = false; return frames.map { (down, charge) -> boost.burns(on, down, charge).also { on = it } } }
    assertEquals("Held below the mark it stays dark, and starts once it is there", listOf(false, false, true), burnt(true to .05, true to .09, true to .1))
    assertEquals("It goes on below the mark", listOf(true, true, true, false), burnt(true to .5, true to .09, true to .01, true to 0.0))
    assertEquals("Empty while held, it waits for the mark again", listOf(true, false, false, true), burnt(true to .1, true to 0.0, true to .05, true to .2))
    assertEquals("Let go and pressed again below the mark", listOf(true, false, false), burnt(true to .5, false to .05, true to .05))
    assertEquals("Without a charge reading it always works", listOf(false, true, false), burnt(false to null, true to null, false to null))
    for ((charge, ready) in listOf(0.0 to false, .05 to false, .1 to true, .74 to true, null to true)) assertEquals("$charge", ready, boost.ready(charge))
    assertFalse("Nothing works when it is empty", boost.copy(needs = 0.0).ready(0.0))
    for (look in CockpitButton.Look.entries - CockpitButton.Look.BOOST) {
      assertFalse(boost.copy(look = look).burns(true, true, 1.0))
    }
  }

  /** Games send the boost as a line too, for phones without the ring. Beside the ring it would stand there twice. */
  @Test fun theDisplayLeavesOutAMeterThatARingShows() {
    val lines = listOf("128 KM/H", "BOOST [####------]", "LAP 2"); val without = listOf("128 KM/H", "LAP 2")
    fun shown(look: CockpitButton.Look, charge: Map<Int, Double>?, given: List<String>? = lines, word: String = "BOOST") =
      DashReadout.beside(Cockpit(listOf(CockpitButton(2, "DRIFT", CockpitButton.Look.TIRE)), listOf(CockpitButton(0, word, look, .1))), charge, given)
    val boost = CockpitButton.Look.BOOST
    assertEquals(without, shown(boost, mapOf(0 to .4)))
    assertEquals("Large and small letters are the same word", without, shown(boost, mapOf(0 to 0.0), word = "Boost"))
    assertEquals("The game sends no charge", lines, shown(boost, null)); assertEquals("It sends another button's", lines, shown(boost, mapOf(2 to .4)))
    for (look in CockpitButton.Look.entries - boost) assertEquals("$look has no ring", lines, shown(look, mapOf(0 to .4)))
    assertEquals("Another word", lines, shown(boost, mapOf(0 to .4), word = "TURBO"))
    for (line in listOf("BOOST READY", "BOOST[###---]", "BOOST [50%]", "BOOST []", "[###---]")) assertEquals(listOf(line), shown(boost, mapOf(0 to .4), listOf(line)))
    assertNull("Nothing else was sent: the phone's own readout stands there", shown(boost, mapOf(0 to .4), listOf("BOOST [###---]")))
    assertEquals(emptyList<String>(), shown(boost, mapOf(0 to .4), emptyList())); assertNull(shown(boost, mapOf(0 to .4), null))
    assertEquals("Without a cockpit every line stays", lines, DashReadout.beside(null, mapOf(0 to .4), lines))
  }
}
