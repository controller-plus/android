package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min

/**
 * The one or two big buttons a game has on each side of the Wheel or the Flight stick (a gamepad
 * view's `cockpit`): beside each pedal of the Wheel, beside the throttle and under the right thumb in
 * Flight. The first on a side is the main one. A game that says this gets only these: no D-pad, no
 * four buttons, no L, R or SELECT.
 */
data class Cockpit(val left: List<CockpitButton>, val right: List<CockpitButton>) {
  val all get() = left + right
  /** The game's word on the button at a standard index, or null when it has none here. */
  fun label(index: Int) = all.firstOrNull { it.index == index }?.label

  companion object {
    /** The usable part of a view's `cockpit`. A wrong button is left out and never breaks a view;
     *  without a usable one the answer is null and the phone shows the regular controls. */
    fun from(view: JSONObject): Cockpit? {
      if (view.opt("kind") != "gamepad") return null
      val sides = view.opt("cockpit") as? JSONObject ?: return null
      val used = HashSet<Int>()
      fun side(name: String): List<CockpitButton> {
        val value = sides.opt(name)
        // A single button may stand without the list.
        val items = if (value is JSONArray) (0 until value.length()).map { value.opt(it) } else listOf(value)
        val kept = ArrayList<CockpitButton>()
        for (item in items) {
          val button = CockpitButton.from(item) ?: continue
          if (button.index in used || kept.size == 2) continue
          used.add(button.index); kept.add(button)
        }
        return kept
      }
      val left = side("left"); val right = side("right")
      return if (left.isEmpty() && right.isEmpty()) null else Cockpit(left, right)
    }
  }
}

/** One of them. [index] is the button it presses, in the standard gamepad's order. [needs] is how full
 *  its ring has to be before it works (0: always). */
data class CockpitButton(val index: Int, val label: String, val look: Look = Look.PLAIN, val needs: Double = 0.0) {
  /** `plain` is the player's own finish; the others are the same in every finish. */
  enum class Look { PLAIN, BOOST, TIRE, FIRE; val id get() = name.lowercase() }
  /** Whether its [charge] is enough to start it. Null is a button without a ring, which always works. */
  fun ready(charge: Double?) = charge == null || charge > 0 && charge >= needs - 1e-6
  /** Whether a turbine burns, as in the game: from the press on once it is ready, and then until it is let go
   *  or empty. [was] is the answer of the frame before. */
  fun burns(was: Boolean, down: Boolean, charge: Double?) = down && (charge == null || charge > 0) && (was || ready(charge))

  companion object {
    /** How many letters a button's word has at most. */
    const val WORD = 10
    /** The buttons a game may put here. The triggers are the pedals, START has its own key, the arrows belong
     *  to menus, and a stick's click has no key on the Wheel or in Flight. */
    fun index(id: Any?): Int? = (id as? String)?.let { GamepadParts.BUTTONS.indexOf(it) }?.takeIf { it in 0..5 || it == 8 }

    fun from(value: Any?): CockpitButton? {
      val item = value as? JSONObject ?: return null
      val index = index(item.opt("button")) ?: return null
      val label = ViewWords.of(item.opt("label"), WORD) ?: return null
      val look = Look.entries.firstOrNull { it.id == item.opt("look") } ?: Look.PLAIN
      return CockpitButton(index, label, look, ViewWords.level(item.opt("needs")) ?: 0.0)
    }

    /**
     * How fast a button's wheel turns now, in degrees a second: up to speed at once while it is [turning],
     * then it runs out softly. A tyre turns while it is held, a turbine while it burns.
     */
    fun spinSpeed(look: Look, speed: Double, turning: Boolean, seconds: Double): Double {
      val top = when (look) { Look.TIRE -> 900.0; Look.BOOST -> 1080.0; else -> return 0.0 }
      return if (turning) min(top, speed + top * 6 * seconds) else if (speed < 8) 0.0 else speed * exp(-3.2 * seconds)
    }
  }
}

/**
 * The list a game has open now (a gamepad view's `menu`), shown on the phone's menu pad with arrows, a
 * check key and a back key. The game owns the list and the chosen row [at]. [title] is null when the
 * game gave none: the phone's own word stands there.
 */
data class GameMenu(val title: String?, val rows: List<Row>, val at: Int) {
  data class Row(val label: String, val value: String? = null, val help: String? = null)

  companion object {
    const val MOST_ROWS = 12
    /** The usable part of a view's `menu`, or null when there is none. */
    fun from(view: JSONObject): GameMenu? {
      if (view.opt("kind") != "gamepad") return null
      val menu = view.opt("menu") as? JSONObject ?: return null
      val list = menu.opt("rows") as? JSONArray ?: return null
      val rows = (0 until min(list.length(), MOST_ROWS)).map { i ->
        val row = list.opt(i); val more = row as? JSONObject
        // A hole would shift the rows a tap names.
        val label = ViewWords.of(if (row is String) row else more?.opt("label"), 28) ?: return null
        Row(label, ViewWords.of(more?.opt("value"), 14), ViewWords.of(more?.opt("help"), 90))
      }
      if (rows.isEmpty()) return null
      val at = (menu.opt("at") as? Number)?.toDouble()?.takeIf { it.isFinite() && it == floor(it) }?.coerceIn(0.0, rows.size - 1.0)?.toInt() ?: 0
      return GameMenu(ViewWords.of(menu.opt("title"), 20), rows, at)
    }

    /**
     * What the menu pad's keys send the game: the green check key button 0 and the red back key button
     * 1, whichever of the two the player's marking puts the check on ([accept]), and the arrows and
     * START as themselves. Nothing else is on that pad, so nothing else goes out.
     */
    fun keys(held: Controls, accept: Int): Controls {
      val out = Controls(at = held.at)
      out.buttons[0] = held.buttons[accept]; out.buttons[1] = held.buttons[1 - accept]
      for (i in intArrayOf(9, 12, 13, 14, 15)) out.buttons[i] = held.buttons[i]
      return out
    }
  }
}

/** A game's words and levels in a view, as every phone reads them. */
internal object ViewWords {
  /** [value] without the space round it when it is a text of at most [most] letters, with no control or
   *  invisible formatting characters in it. */
  fun of(value: Any?, most: Int): String? {
    if (value !is String) return null
    var i = 0
    while (i < value.length) {
      val point = value.codePointAt(i)
      if (Character.getType(point).let { it == Character.CONTROL.toInt() || it == Character.FORMAT.toInt() }) return null
      i += Character.charCount(point)
    }
    return value.trim().takeIf { it.isNotEmpty() && it.codePointCount(0, it.length) <= most }
  }
  fun level(value: Any?): Double? = (value as? Number)?.toDouble()?.takeIf { it.isFinite() && it in 0.0..1.0 }
  /** How full the ring round each big button is, by the button's standard index; null when any part of
   *  it is wrong. */
  fun charge(value: Any?): Map<Int, Double>? {
    val levels = value as? JSONObject ?: return null
    if (levels.length() > 4) return null
    val out = HashMap<Int, Double>()
    for (id in levels.keys()) out[CockpitButton.index(id) ?: return null] = level(levels.opt(id)) ?: return null
    return out
  }
}
