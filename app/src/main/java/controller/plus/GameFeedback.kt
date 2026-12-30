package controller.plus

import android.content.SharedPreferences
import org.json.JSONObject

/** A legacy host's haptic value must be finite before it enters a JSON rumble frame. */
internal object LegacyHaptic {
  fun frame(raw: Any?): JSONObject {
    val low = (raw as? Number)?.toDouble()?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: .5
    return JSONObject().put("mode", "rumble").put("low", low).put("high", 0).put("durationMs", 120)
  }
}

/** One migration for the playtest release; later player choices are left alone. */
internal class GameFeedbackPreferences(private val prefs: SharedPreferences) {
  init {
    if (!prefs.getBoolean("game-feedback-defaults-v1", false)) {
      prefs.edit().putBoolean("sound", true).putBoolean("vibration", true)
        .putBoolean("game-feedback-defaults-v1", true).apply()
    }
  }
  var sound: Boolean
    get() = prefs.getBoolean("sound", true)
    set(value) { prefs.edit().putBoolean("sound", value).apply() }
  var vibration: Boolean
    get() = prefs.getBoolean("vibration", true)
    set(value) { prefs.edit().putBoolean("vibration", value).apply() }
}

/** Hints are optional. Older games are covered by the first actual feedback cue. */
internal class GameFeedbackWarnings {
  private var game = ""
  private val warned = linkedMapOf<String, MutableSet<String>>()
  fun reset() { game = ""; warned.clear() }
  fun view(view: JSONObject, rumbleOn: Boolean, soundOn: Boolean): String? {
    if (view.optString("kind") == "waiting") return null
    val title = view.optString("title").trim()
    val surface = view.optJSONObject("surface")?.optString("id")?.substringBefore('/') ?: ""
    if (title.isNotEmpty() || surface.isNotEmpty()) game = title.ifEmpty { surface }
    val hint = view.optJSONArray("feedback") ?: return null
    return warning((0 until hint.length()).mapNotNull { hint.opt(it) as? String }.toSet(), rumbleOn, soundOn)
  }
  fun cue(rumble: Boolean, sound: Boolean, rumbleOn: Boolean, soundOn: Boolean): String? =
    warning(buildSet { if (rumble) add("rumble"); if (sound) add("sound") }, rumbleOn, soundOn)
  private fun warning(uses: Set<String>, rumbleOn: Boolean, soundOn: Boolean): String? {
    val seen = warned.getOrPut(game) { mutableSetOf() }
    if(warned.size>32)warned.remove(warned.keys.first())
    val rumble = "rumble" in uses && !rumbleOn && seen.add("rumble")
    val sound = "sound" in uses && !soundOn && seen.add("sound")
    if (!rumble && !sound) return null
    // Both switches stand in the menu's list Sound and vibration.
    return listOfNotNull(tr("RUMBLE IS OFF").takeIf { rumble }, tr("SOUND IS OFF").takeIf { sound },
      tr("MENU > {0} TO TURN ON", L10n.upper(tr(MenuGroup.FEEL.title)))).joinToString("\n")
  }
}

// An impact must end even if the same collision keeps sending pulses.
// Preserve continuous gamepad rumble, stops and stronger follow-up impacts.
internal class GameRumbleGate {
  private var quietUntil = 0L
  private var strength = 0.0
  fun clear() { quietUntil = 0; strength = 0.0 }
  fun allow(now: Long, duration: Double, next: Double): Boolean {
    if (duration <= 0 || duration >= 250 || next <= 0) { clear(); return true }
    if (now < quietUntil && next <= strength + 0.02) {
      quietUntil = maxOf(quietUntil, now + 80)
      return false
    }
    quietUntil = now + duration.toLong() + 35
    strength = next
    return true
  }
}
