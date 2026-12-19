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
    return when {
      rumble && sound -> "RUMBLE AND SOUND ARE OFF\nMENU > GAME RUMBLE / GAME SOUNDS"
      rumble -> "RUMBLE IS OFF\nMENU > GAME RUMBLE TO TURN ON"
      sound -> "SOUND IS OFF\nMENU > GAME SOUNDS TO TURN ON"
      else -> null
    }
  }
}
