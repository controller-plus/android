package controller.plus

import org.json.JSONObject

/**
 * Who decides what the pad shows (the developer kit's controller page, as the activity applies
 * it): the player's own built controller, a named Layout, or with Follow the game the game's
 * view. Pure, so the rules are checked without a device (PartsSettingsTest).
 */
object PartsSettings {
  /** The Layout in force: "Your own" only while there is a combination of the player's own. */
  fun style(saved: PadStyle, own: GamepadParts.Parts?) = if (saved == PadStyle.PARTS && own == null) PadStyle.AUTO else saved
  /** The game's gamepad view, if the latest view is one. */
  fun gamepadView(view: JSONObject?) = view?.takeIf { it.optString("kind") == "gamepad" }
  /** The left part, right part and shoulder row the pad shows now, whoever chose them. */
  fun effective(saved: PadStyle, own: GamepadParts.Parts?, view: JSONObject?, gameWantsComplete: Boolean): GamepadParts.Parts {
    val style = style(saved, own)
    if (style == PadStyle.PARTS && own != null) return own
    if (style != PadStyle.AUTO) return GamepadParts.NAMED_PARTS.getValue(style.id)
    val game = gamepadView(view); val compact = game?.optString("layout") == "compact"
    GamepadParts.normalize(game?.opt("parts"))?.let { return if (compact) it.copy(shoulders = "none") else it }
    if (compact) return GamepadParts.Parts(if (game?.optString("move") == "dpad") "dpad" else "stick",
      if ((game?.optJSONArray("buttons")?.length() ?: 0) > 2) "buttons-4" else "buttons-2", "none")
    return GamepadParts.NAMED_PARTS.getValue(if (gameWantsComplete) "full" else "classic")
  }
  /** What the pad draws: [parts] on the grip or compact body, or null for a built-in path that
   *  [style] resolves (a named combination without names or colours of its own is today's layout). */
  data class Draw(val parts: ControllerPad.PartsChoice?, val style: PadStyle, val compactView: Boolean)
  fun draw(saved: PadStyle, own: GamepadParts.Parts?, view: JSONObject?): Draw {
    val style = style(saved, own); val game = gamepadView(view)
    val compactView = style == PadStyle.AUTO && game?.optString("layout") == "compact"
    var parts = if (style == PadStyle.PARTS) own else if (style == PadStyle.AUTO) GamepadParts.normalize(game?.opt("parts")) else null
    val named = parts?.takeIf { !compactView && it.names == null && it.colors == null }?.let { GamepadParts.namedLayout(it) }
    if (named != null) parts = null
    return Draw(parts?.let { ControllerPad.PartsChoice(it, compactView, compactView && game?.optBoolean("start") == true) }, PadStyle.of(named) ?: style, compactView)
  }
  /** A part row changed: the combination becomes the player's own, starting from what is shown
   *  (a game's names and colours stay with the game). Returns the Layout to save and, when the
   *  result has no name of its own, the combination to keep; null for a value the row lacks. */
  fun choose(effective: GamepadParts.Parts, side: String, value: String): Pair<PadStyle, GamepadParts.Parts?>? {
    val next = GamepadParts.normalize(JSONObject().put("left", effective.left).put("right", effective.right).put("shoulders", effective.shoulders).put(side, value)) ?: return null
    val named = GamepadParts.namedLayout(next)
    return (PadStyle.of(named) ?: PadStyle.PARTS) to if (named == null) next else null
  }
  /** One of a side's menu rows: its title, the id of its help text, the part it shows now, and
   *  the part the whole side becomes when the row is turned left (-1) or right (1). */
  class SideRow(val title: String, val helpId: String, val value: String, val turn: (Int) -> String?)
  /**
   * A side as the phone's own menu shows it: its first part and, when something can go under
   * it, the one under it. (The report to a computer has the side as one part, where "Nine buttons
   * over stick" is a part of its own.) A new first part keeps what is under it where that can go
   * under it.
   */
  fun sideMenu(parts: GamepadParts.Parts, side: String): List<SideRow> {
    val (first, second) = GamepadParts.sideChoice(parts, side)
    fun step(ids: List<String>, now: String, delta: Int) = ids[Math.floorMod(ids.indexOf(now).coerceAtLeast(0) + if (delta < 0) -1 else 1, ids.size)]
    val rows = mutableListOf(SideRow(if (side == "left") "Left side" else "Right side", "part-$side", first) { delta -> GamepadParts.pairPart(step(GamepadParts.FIRST_IDS, first, delta), second) })
    val below = GamepadParts.under(first)
    if (below.isNotEmpty()) rows += SideRow(if (side == "left") "Left second part" else "Right second part", "part-$side-2", second) { delta ->
      GamepadParts.pairPart(first, step(listOf("none") + below, second, delta)) }
    return rows
  }
  /** What Layout tells a computer: a combination of the player's own is its nearest built-in layout. */
  fun reportedLayout(saved: PadStyle, own: GamepadParts.Parts?, view: JSONObject?, gameWantsComplete: Boolean): String {
    val style = style(saved, own)
    return if (style == PadStyle.PARTS) GamepadParts.nearestLayout(effective(saved, own, view, gameWantsComplete)) else style.id
  }
}
