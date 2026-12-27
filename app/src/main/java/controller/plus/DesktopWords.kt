package controller.plus

import android.content.res.AssetManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * The Controller+ desktop app's own words, in the phone's language (as DesktopWords on iOS).
 *
 * The desktop app (macOS, Windows and Linux) writes its deck, trackpad and keyboard surfaces, its
 * hints and its built-in deck names and key labels in English. assets/Localization/desktop-words.json
 * lists them, generated from the three desktop runtimes, each with the catalog key that holds its
 * translation. A string in a view from the desktop app that is exactly one of them is shown in the
 * phone's language. A template's value is too when it is itself one of them (a built-in preset:
 * "Arrows and Space: ready to play."); any other value (an app's name, a person's own preset) stays
 * as sent. Everything else stays exactly as sent: a game's words, a person's own deck names and
 * labels, and words from a desktop version this list does not know. English shows what was sent.
 */
object DesktopWords {
  /** "{0} in front": the literal parts must match exactly; each placeholder takes the rest. */
  class Template(val english: String, val key: String) {
    private val slots = mutableListOf<Int>()
    private val pattern: Regex? = run {
      val out = StringBuilder("^")
      var at = 0
      for (m in Regex("\\{(\\d+)\\}").findAll(english)) {
        out.append(Regex.escape(english.substring(at, m.range.first))).append("(.+?)")
        slots.add(m.groupValues[1].toInt()); at = m.range.last + 1
      }
      out.append(Regex.escape(english.substring(at))).append("$")
      if (slots.isEmpty()) null else Regex(out.toString(), RegexOption.DOT_MATCHES_ALL)
    }
    val valid get() = pattern != null
    /** The values in their placeholder order, when [text] is this template filled in. */
    fun values(text: String): List<String>? {
      val m = pattern?.matchEntire(text) ?: return null
      val values = MutableList((slots.maxOrNull() ?: 0) + 1) { "" }
      slots.forEachIndexed { i, slot -> values[slot] = m.groupValues[i + 1] }
      return values
    }
  }

  class Listing(val words: Map<String, String>, templates: Map<String, String>) {
    val templates = templates.map { Template(it.key, it.value) }.filter { it.valid }.sortedBy { it.english }
    companion object {
      val EMPTY = Listing(emptyMap(), emptyMap())
      fun parse(json: String): Listing? = try {
        val o = JSONObject(json)
        fun map(name: String): Map<String, String> {
          val m = o.getJSONObject(name)
          return m.keys().asSequence().associateWith { m.getString(it) }
        }
        Listing(map("words"), map("templates"))
      } catch (_: Exception) { null }
    }
  }

  /** The shipped list, read once at start (empty until then, or when missing or broken). */
  @Volatile var shipped: Listing = Listing.EMPTY
  fun configure(assets: AssetManager) {
    if (shipped !== Listing.EMPTY) return
    shipped = try { assets.open("Localization/desktop-words.json").bufferedReader(Charsets.UTF_8).use { Listing.parse(it.readText()) } } catch (_: Exception) { null } ?: Listing.EMPTY
  }

  private val numbered = setOf("Audio {0}", "Games {0}", "Scenes {0}")
  /** [text] in the phone's language when it is exactly one of the desktop app's own strings, else
   *  null. [capitals]: drawn in capitals on a surface, so the language's capitals come now (Turkish
   *  İ) and a template's values keep English ones. */
  fun translate(text: String, list: Listing = shipped, capitals: Boolean = false): String? {
    if (L10n.tag == "en" || text.isEmpty()) return null
    word(text, list)?.let { return if (capitals) L10n.surfaceCapitals(it) else it }
    for (t in list.templates) {
      val values = t.values(text) ?: continue
      // The desktop app numbers these pages. "Games Only" or "Scenes left" is somebody's own name.
      if (t.english in numbered && !values[0].all { it.isDigit() }) continue
      if (L10n.text(t.key) == t.key) return null
      // A value that is itself one of the app's words (a built-in preset's name) takes the
      // language with the rest; any other value stays as sent, in English capitals.
      val shown = values.map { value -> word(value, list) ?: if (capitals) value.uppercase(Locale.ROOT) else value }.toTypedArray()
      return if (capitals) L10n.surfaceCapitals(L10n.format(t.key, shown)) else L10n.format(t.key, shown)
    }
    return null
  }
  /** The translation of exactly one of the app's words. A key the catalog lacks comes back as
   *  itself, and a translation that is the English word ("Esc") changes nothing: either way the
   *  string is shown as sent. */
  private fun word(text: String, list: Listing): String? {
    val key = list.words[text] ?: return null
    val own = L10n.text(key)
    return if (own == key) null else own
  }
  /** A key or mouse name the desktop prints beside a control ("Space", "Arrows", "Mouse · Tap Q",
   *  "2× Space", "Ctrl+C") with each of the app's own words in the language's capitals and every
   *  other part (a letter, a key this list does not know) in English capitals. A caption with none
   *  of the app's words, and every caption in English, stays exactly as sent. */
  fun caption(text: String, list: Listing = shipped): String {
    if (L10n.tag == "en" || text.isEmpty()) return text
    return captionWords(text, list) ?: text
  }
  private fun captionWords(text: String, list: Listing): String? {
    word(text, list)?.let { return L10n.surfaceCapitals(it) }
    // Each part of "Mouse · Tap Q" on its own, "2× " as it is, "Tap {0}" as a template (its key in
    // the language when it is one of the words), then each key of "Ctrl+C". Nothing changes
    // unless a part does.
    captionParts(text, " · ", list)?.let { return it.ifEmpty { null } }
    if (text.startsWith("2× ")) return captionWords(text.substring(3), list)?.let { "2× $it" }
    for (t in list.templates) {
      val values = t.values(text) ?: continue
      if (L10n.text(t.key) == t.key) return null
      val shown = values.map { captionWords(it, list) ?: it.uppercase(Locale.ROOT) }.toTypedArray()
      return L10n.surfaceCapitals(L10n.format(t.key, shown))
    }
    captionParts(text, "+", list)?.let { return it.ifEmpty { null } }
    return null
  }
  /** null when [text] has no such parts, "" when none of its parts changes. */
  private fun captionParts(text: String, join: String, list: Listing): String? {
    val parts = text.split(join)
    if (parts.size < 2 || parts.any { it.isEmpty() }) return null
    val shown = parts.map { captionWords(it, list) }
    if (shown.all { it == null }) return ""
    return parts.indices.joinToString(join) { shown[it] ?: parts[it].uppercase(Locale.ROOT) }
  }
  /** The words a phone shows for a moment when the desktop switched its preset for a game: the
   *  built-in preset's name in the language, the game's name as sent ("Rocket League · Retro"). */
  fun modeName(text: String, list: Listing = shipped): String? {
    if (L10n.tag == "en") return null
    word(text, list)?.let { return it }
    val cut = text.lastIndexOf(" · ")
    if (cut < 0) return null
    val own = word(text.substring(cut + 3), list) ?: return null
    return text.substring(0, cut + 3) + own
  }

  class Localized(val view: JSONObject, val ownHint: Boolean)
  /** A view from the desktop app with its own words in the phone's language: the surface's LCD
   *  lines, key labels, badges and meter, the captions beside the controller's controls, the
   *  view's title, its mode name and its hint ([Localized.ownHint]: the hint is now the app's
   *  words, in the language's capitals). A game's view is returned as it is. */
  fun localized(view: JSONObject, list: Listing = shipped): Localized {
    if (L10n.tag == "en" || !(view.optBoolean("desktop") || view.optString("kind") == "desktop")) return Localized(view, false)
    val next = JSONObject(view.toString())
    var ownHint = false
    (next.opt("title") as? String)?.let { title -> translate(title, list)?.let { next.put("title", it) } }
    (next.opt("hint") as? String)?.let { hint -> translate(hint, list)?.let { next.put("hint", it); ownHint = true } }
    (next.opt("modeName") as? String)?.let { mode -> modeName(mode, list)?.let { next.put("modeName", it) } }
    next.optJSONObject("surface")?.let { surfaceWords(it, list) }
    next.optJSONObject("captions")?.let { captions ->
      for (id in captions.keys().asSequence().toList()) (captions.opt(id) as? String)?.let { captions.put(id, caption(it, list)) }
    }
    return Localized(next, ownHint)
  }
  /** The fields a surface draws as words. Ids, events and payloads are never words. */
  private val drawn = setOf("title", "text", "sub", "label", "badge")
  private fun surfaceWords(value: Any?, list: Listing) {
    when (value) {
      is JSONArray -> for (i in 0 until value.length()) surfaceWords(value.opt(i), list)
      is JSONObject -> for (key in value.keys().asSequence().toList()) {
        if (key == "payload") continue
        val v = value.opt(key)
        if (key in drawn && v is String) translate(v, list, capitals = true)?.let { value.put(key, it) }
        else if (v is JSONObject || v is JSONArray) surfaceWords(v, list)
      }
    }
  }
}
