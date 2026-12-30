package controller.plus

import org.json.JSONObject
import kotlin.math.min

/**
 * The phone's volume buttons as two more buttons of the controller (only Android lets an app have
 * them). A volume key presses a button the controller draws, exactly as a finger on it would, so
 * nothing exists only on a volume key. The player decides last: a game's wish counts while they
 * leave it to the game, which is the default, and without a wish the keys change the volume.
 *
 * [press] presses or lets go one button at a time and says whether the controller has it. [later]
 * does something after so many milliseconds.
 */
internal class VolumeKeys(private val later: (ms: Long, run: () -> Unit) -> Unit, private val press: (key: Key, button: String, down: Boolean, at: Long) -> Boolean) {
  /** [id] in a view, [print] on the display. */
  enum class Key(val id: String, val print: String) { UP("up", "VOL+"), DOWN("down", "VOL-") }
  /** The player's choice: Menu, Controls, Volume buttons. */
  enum class Choice(val id: String, val title: String) {
    GAME("game", "Game decides"), SHOULDERS("shoulders", "L and L2"), VOLUME("volume", "Volume");
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: GAME }
  }

  /** A [button] a key holds down: when the finger [pressed] it, and when Android [told] the app. */
  private class Hold(val button: String, val pressed: Long, val told: Long)
  private val held = mutableMapOf<Key, Hold>()
  /** Keys whose press the controller took: the system must not see their release either, whatever happened since. */
  private val taken = mutableSetOf<Key>()

  /**
   * The phone's key went down or up at [at], and the app hears of it [now]. [button] is what it
   * presses now, null while it changes the volume. True when the controller took it; everything else
   * is the system's. A key that is held is one press: its repeats do nothing.
   *
   * Android keeps a volume key back until it is let go, for about 150 ms at most, in case it is half
   * of a key combination such as the screenshot. A quick press so comes together with its release, and
   * a game that looks once per frame would miss it. So the button stays down as long as the finger
   * pressed it, up to [SEEN]; a longer press ends with the finger.
   */
  fun event(key: Key, down: Boolean, repeats: Boolean, button: String?, at: Long, now: Long): Boolean {
    if (down && repeats) return key in taken
    if (!down) {
      held[key]?.let { hold ->
        val rest = hold.told + min(at - hold.pressed, SEEN) - now
        if (rest > 0) later(rest) { if (held[key] === hold) letGo(key, at) } else letGo(key, at)
      }
      return taken.remove(key)
    }
    letGo(key, at)
    taken -= key
    if (button == null || !press(key, button, true, at)) return false
    held[key] = Hold(button, at, now)
    taken += key
    return true
  }

  /** Lets go of every held key whose button is not [now] its own any more: a menu opened, the phone
   *  lost its window, or the game showed another controller. */
  fun follow(at: Long, now: (Key) -> String?) { for ((key, hold) in held.toMap()) if (now(key) != hold.button) letGo(key, at) }

  private fun letGo(key: Key, at: Long) { held.remove(key)?.let { press(key, it.button, false, at) } }

  companion object {
    /** How long a quick press is shown to the game at most, in milliseconds: some frames of a slow one. */
    const val SEEN = 80L
    /** The sentence under the setting, in the menu and in the settings help. */
    const val HELP = "Use the phone’s volume buttons as controller buttons. Game decides: they change the volume unless the game gives them a job."
    /** The buttons of a gamepad or Remote view a volume key may press, in the standard gamepad's order. */
    private val BUTTONS = GamepadParts.BUTTONS.take(10)
    /** The place of [button] in the standard gamepad's order, or null when no volume key may press it. */
    fun index(button: String?): Int? = BUTTONS.indexOf(button).takeIf { it >= 0 }
    /** What the game's view gives each key: `volumeKeys: { up, down }`, either of them. */
    fun wish(view: JSONObject): Map<Key, String> {
      val keys = view.optJSONObject("volumeKeys") ?: return emptyMap()
      return Key.entries.mapNotNull { key -> (keys.opt(key.id) as? String)?.takeIf { it.length in 1..64 }?.let { key to it } }.toMap()
    }
    /** What each key presses by the player's [choice]: up is L and down is L2, or the game's [wish]. */
    fun button(key: Key, choice: Choice, wish: Map<Key, String>): String? = when (choice) {
      Choice.GAME -> wish[key]
      Choice.SHOULDERS -> if (key == Key.UP) "shoulder.left" else "trigger.left"
      Choice.VOLUME -> null
    }
    /** What the keys do, as the display says it, a line for each: VOL+ JUMP, and under it VOL- DASH.
     *  [names] are in capitals. */
    fun words(names: Map<Key, String>) = Key.entries.mapNotNull { key -> names[key]?.trim()?.takeIf { it.isNotEmpty() }?.let { "${key.print} $it" } }.joinToString("\n")
  }
}
