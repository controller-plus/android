package controller.plus

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Who decides what the pad shows, as the developer kit's browser test has it (a game asks for
 * parts; the player's own choice; named combinations; an unknown request; the compact body).
 */
class PartsSettingsTest {
  private val six = GamepadParts.Parts("dpad", "buttons-6", "none")
  private val nines = GamepadParts.Parts("buttons-9", "buttons-9", "lr-triggers")
  private fun view(parts: GamepadParts.Parts?, extra: String = "") = JSONObject("""{"kind":"gamepad"${if (parts != null) ""","parts":${parts.json()}""" else ""}$extra}""")

  @Test fun aGameAsksForPartsAndThePhoneDrawsThemWithFollowTheGame() {
    val draw = PartsSettings.draw(PadStyle.AUTO, null, view(six))
    assertEquals(ControllerPad.PartsChoice(six), draw.parts)
    assertEquals(six, PartsSettings.effective(PadStyle.AUTO, null, view(six), false))
    assertEquals("auto", PartsSettings.reportedLayout(PadStyle.AUTO, null, view(six), false))
    // Any other Layout is the player's and wins.
    assertNull(PartsSettings.draw(PadStyle.CLASSIC, null, view(six)).parts)
    assertEquals(GamepadParts.NAMED_PARTS["classic"], PartsSettings.effective(PadStyle.CLASSIC, null, view(six), false))
    // A view that is not a gamepad's says nothing about parts.
    assertNull(PartsSettings.draw(PadStyle.AUTO, null, JSONObject("""{"kind":"remote","parts":${six.json()}}""")).parts)
  }

  /** Two parts on a side: the phone's own menu shows a side as its first part and the one under it. */
  @Test fun aSideIsChosenAsItsFirstPartAndTheOneUnderIt() {
    fun shown(parts: GamepadParts.Parts, side: String) = PartsSettings.sideMenu(parts, side).map { it.title to GamepadParts.PART_SHORT[it.value] }
    fun turned(parts: GamepadParts.Parts, side: String, row: Int, delta: Int): GamepadParts.Parts {
      val part = PartsSettings.sideMenu(parts, side)[row].turn(delta)!!
      return PartsSettings.choose(parts, side, part)!!.second ?: GamepadParts.NAMED_PARTS.getValue(PartsSettings.choose(parts, side, part)!!.first.id)
    }
    var parts = GamepadParts.Parts("buttons-9-over-stick", "buttons-6-over-stick", "lr")
    assertEquals(listOf("Left side" to "9 buttons", "Left second part" to "Stick"), shown(parts, "left"))
    assertEquals(listOf("Right side" to "6 buttons", "Right second part" to "Stick"), shown(parts, "right"))
    // The game's request is drawn with Follow the game, both parts of each side.
    assertEquals(ControllerPad.PartsChoice(parts), PartsSettings.draw(PadStyle.AUTO, null, view(parts)).parts)
    // The second row turns the stick under the nine into a D-pad, then into nothing.
    parts = turned(parts, "left", 1, 1); assertEquals("buttons-9-over-dpad", parts.left)
    // A new first part keeps what is under it.
    parts = turned(parts, "left", 0, -1); assertEquals("buttons-6-over-dpad", parts.left)
    parts = turned(parts, "left", 1, 1); assertEquals("buttons-6", parts.left)
    assertEquals(listOf("Left side" to "6 buttons", "Left second part" to "Nothing"), shown(parts, "left"))
    // Nothing goes under nothing.
    parts = turned(turned(parts, "left", 0, 1), "left", 0, 1); assertEquals("none", parts.left)
    assertEquals(listOf("Left side" to "Nothing"), shown(parts, "left"))
    // A stick over a D-pad and four buttons over a stick are the two parts every phone has always had.
    parts = turned(turned(turned(parts, "left", 0, 1), "left", 0, 1), "left", 1, 1); assertEquals("stick-dpad", parts.left)
    assertEquals(listOf("Left side" to "Stick", "Left second part" to "D-pad"), shown(parts, "left"))
    parts = turned(parts, "right", 0, -1); assertEquals("stick-buttons", parts.right)
    assertEquals(listOf("Right side" to "4 buttons", "Right second part" to "Stick"), shown(parts, "right"))
    // With L and R that is the Two sticks layout's two sides; its own triggers make it that layout.
    assertEquals(PadStyle.FULL to null, PartsSettings.choose(parts, "shoulders", "lr-triggers"))
    // Every part a row can turn to is a part the report offers.
    for (left in GamepadParts.PART_IDS) for (row in PartsSettings.sideMenu(GamepadParts.Parts(left, "none", "lr"), "left")) for (delta in listOf(-1, 1))
      assertEquals(true, row.turn(delta) in GamepadParts.PART_IDS)
    for (id in listOf("part-left", "part-left-2", "part-right", "part-right-2")) assertEquals(true, GamepadParts.PART_HELP.containsKey(id))
  }

  @Test fun theBuiltInCombinationsKeepTodaysPathUnlessTheirButtonsAreRenamed() {
    for ((id, p) in GamepadParts.NAMED_PARTS) {
      val draw = PartsSettings.draw(PadStyle.AUTO, null, view(p))
      assertNull(id, draw.parts); assertEquals(id, PadStyle.of(id), draw.style)
      val named = p.copy(names = mapOf("part.right.1" to "GO"))
      assertEquals(id, ControllerPad.PartsChoice(named), PartsSettings.draw(PadStyle.AUTO, null, view(named)).parts)
    }
  }

  @Test fun anUnknownRequestIsIgnoredAsAWhole() {
    val v = JSONObject("""{"kind":"gamepad","completeControls":true,"parts":{"left":"wheel","right":"buttons-6","shoulders":"lr"}}""")
    val draw = PartsSettings.draw(PadStyle.AUTO, null, v)
    assertNull(draw.parts); assertEquals(PadStyle.AUTO, draw.style)
    assertEquals(GamepadParts.NAMED_PARTS["full"], PartsSettings.effective(PadStyle.AUTO, null, v, true))
  }

  @Test fun onTheCompactBodyThePartsHaveNoShoulderKeys() {
    val v = view(six, ""","layout":"compact","move":"dpad","start":true""")
    val draw = PartsSettings.draw(PadStyle.AUTO, null, v)
    assertEquals(ControllerPad.PartsChoice(six, compact = true, start = true), draw.parts)
    assertEquals(six.copy(shoulders = "none"), PartsSettings.effective(PadStyle.AUTO, null, v, false))
    // A named combination there is still parts: the compact body has no built-in path for it.
    val classic = GamepadParts.NAMED_PARTS.getValue("classic")
    assertEquals(ControllerPad.PartsChoice(classic, compact = true, start = false), PartsSettings.draw(PadStyle.AUTO, null, view(classic, ""","layout":"compact"""")).parts)
    // A compact view without parts: its move and buttons say what it is.
    assertEquals(GamepadParts.Parts("stick", "buttons-4", "none"), PartsSettings.effective(PadStyle.AUTO, null,
      JSONObject("""{"kind":"gamepad","layout":"compact","move":"stick","buttons":[{"id":"face.south"},{"id":"face.east"},{"id":"face.north"}]}"""), false))
  }

  @Test fun thePlayersOwnChoiceKeepsWhatIsShownAndWinsOverTheGame() {
    // Setting one row keeps the rest of what is shown, and makes the combination the player's own.
    val (style, own) = PartsSettings.choose(six, "left", "buttons-4")!!
    assertEquals(PadStyle.PARTS, style); assertEquals(GamepadParts.Parts("buttons-4", "buttons-6", "none"), own)
    assertEquals(own, PartsSettings.effective(PadStyle.PARTS, own, view(nines), false))
    assertEquals(ControllerPad.PartsChoice(own!!), PartsSettings.draw(PadStyle.PARTS, own, view(nines)).parts)
    // A computer that does not know parts is told the nearest built-in layout.
    assertEquals("full", PartsSettings.reportedLayout(PadStyle.PARTS, own, view(nines), false))
    assertEquals("classic", PartsSettings.reportedLayout(PadStyle.PARTS, GamepadParts.Parts("buttons-4", "dpad", "lr"), null, false))
    // A game's names and colours stay with the game.
    val named = six.copy(names = mapOf("part.right.3" to "RB"))
    assertEquals(GamepadParts.Parts("dpad", "buttons-6", "lr"), PartsSettings.choose(named, "shoulders", "lr")!!.second)
    // Reaching a named combination is that layout, on today's path; nothing new to keep.
    var now: GamepadParts.Parts = own
    for ((side, value) in listOf("left" to "dpad", "right" to "buttons-4", "shoulders" to "lr")) {
      val (next, keep) = PartsSettings.choose(now, side, value)!!
      now = keep ?: GamepadParts.NAMED_PARTS.getValue(next.id)
      if (side == "shoulders") { assertEquals(PadStyle.CLASSIC, next); assertNull(keep) }
    }
    // Unknown values are refused.
    assertNull(PartsSettings.choose(six, "left", "wheel"))
    // "Your own" without a combination of the player's own is Follow the game.
    assertEquals(PadStyle.AUTO, PartsSettings.style(PadStyle.PARTS, null))
    assertEquals(ControllerPad.PartsChoice(nines), PartsSettings.draw(PadStyle.PARTS, null, view(nines)).parts)
  }
}
