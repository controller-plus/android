package controller.plus

import android.content.res.AssetManager
import android.content.res.Configuration
import org.json.JSONObject
import java.util.Locale

/**
 * The app's own words in the player's language. Every visible English literal goes through [tr]
 * where it is written: `tr("Scan QR code")`, `tr("Forgot {0}", name)`. The English text is the
 * key; a language's catalog (assets/Localization/cp-<tag>.json, a flat UTF-8 JSON object of
 * English to translation) supplies the rest. A missing or malformed entry falls back to English
 * for that message only.
 *
 * Only the app's own words are translated. Protocol keys and values, saved preferences, analytics,
 * logs, diagnostics, key legends (A, B, L1, R1), brand and finish names, game names, codes,
 * prices, player names and anything a game sends stay as they are.
 */
object L10n {
  /** A loaded language: its tag, Java locale, direction and entries. Replaced whole, never edited. */
  class Catalog(
    val tag: String,
    val locale: Locale,
    val rtl: Boolean,
    internal val entries: Map<String, String>,
    /** Uppercase English to translation, for a source-owned label the app writes in capitals
     *  ("SCAN QR") when the catalog has only its mixed-case original. */
    internal val upper: Map<String, String>,
    /** Whether the Silkscreen pixel face draws every letter of this language. */
    val pixelSafe: Boolean,
  )

  val ENGLISH = Catalog("en", Locale.ENGLISH, false, emptyMap(), emptyMap(), true)

  @Volatile var catalog: Catalog = ENGLISH
    private set

  val tag get() = catalog.tag
  val locale: Locale get() = catalog.locale
  val rtl get() = catalog.rtl
  /** Changes every time another language is loaded, so a cached fit can tell it is stale. */
  @Volatile var generation = 0
    private set

  /** Folder in the app's assets holding one catalog per language. */
  const val FOLDER = "Localization"
  fun file(tag: String) = "cp-$tag.json"

  /**
   * Picks the language from the configuration's ordered locales (the system language, or the
   * per-app language chosen in Android's settings) and loads its catalog. Called by the activity
   * at creation; a language change recreates the activity, which calls it again. Keeps no
   * reference to a Context.
   */
  fun preferred(configuration: Configuration, present: Set<String>, choice: String?): String {
    val tags = configuration.locales.toLanguageTags().split(',').filter { it.isNotBlank() }
    return choice?.takeIf { it in LocaleMatch.TAGS && (it == "en" || file(it) in present) }
      ?: LocaleMatch.resolve(tags) { file(it) in present }
  }
  fun configure(configuration: Configuration, assets: AssetManager, choice: String? = null) {
    val present = try { assets.list(FOLDER)?.toSet().orEmpty() } catch (_: Exception) { emptySet() }
    val chosen = preferred(configuration, present, choice)
    if (chosen == catalog.tag) return
    if (chosen == "en") { use(ENGLISH); return }
    val text = try { assets.open("$FOLDER/${file(chosen)}").bufferedReader(Charsets.UTF_8).use { it.readText() } } catch (_: Exception) { null }
    use(text?.let { parse(chosen, it, PixelCoverage.from(assets)) } ?: ENGLISH)
  }

  fun use(next: Catalog) { catalog = next; generation++ }

  /**
   * Reads a catalog. Entries whose value is not text, is blank, or does not carry exactly the
   * English template's placeholders are dropped (English shows for them instead).
   */
  fun parse(tag: String, json: String, pixel: PixelCoverage? = null): Catalog {
    val o = try { JSONObject(json) } catch (_: Exception) { return Catalog(tag, LocaleMatch.javaLocale(tag), LocaleMatch.rtl(tag), emptyMap(), emptyMap(), true) }
    val entries = HashMap<String, String>()
    for (key in o.keys()) {
      val value = o.opt(key) as? String ?: continue
      if (value.isBlank() || !samePlaceholders(key, value)) continue
      entries[key] = value
    }
    val locale = LocaleMatch.javaLocale(tag)
    val upper = HashMap<String, String>()
    for ((key, value) in entries) {
      val caps = key.uppercase(Locale.ROOT)
      if (caps != key && caps !in entries) upper.putIfAbsent(caps, value.uppercase(locale))
    }
    val safe = pixel?.coversAll(entries.values) ?: true
    return Catalog(tag, locale, LocaleMatch.rtl(tag), entries, upper, safe)
  }

  private val placeholder = Regex("\\{(\\d+)\\}")
  internal fun placeholders(s: String) = placeholder.findAll(s).map { it.groupValues[1] }.sorted().toList()
  internal fun samePlaceholders(english: String, translated: String) = placeholders(english) == placeholders(translated)

  /** The app's own [english] words in the player's language; English when not translated. */
  fun text(english: String): String {
    val c = catalog
    if (c.entries.isEmpty()) return english
    return c.entries[english] ?: c.upper[english] ?: english
  }

  /** A template's {0}, {1}… filled with [args], after translation. Values are never translated
   *  or rewritten; in a right-to-left language each is isolated so a Latin name, a number or a
   *  route ("3 MS") keeps its own order inside the sentence. */
  fun format(english: String, args: Array<out Any?>): String {
    val template = text(english)
    if (args.isEmpty()) return template
    val isolate = catalog.rtl
    return placeholder.replace(template) { m ->
      val i = m.groupValues[1].toInt()
      if (i >= args.size) m.value else {
        val value = args[i]?.toString().orEmpty()
        if (isolate) "⁨$value⁩" else value
      }
    }
  }

  /** Capitals for display in the language's own rules (Turkish dotted İ, for one). */
  fun upper(s: String) = s.uppercase(catalog.locale)
}

/** The app's own words, translated: `tr("Scan QR code")`, `tr("Forgot {0}", name)`. */
fun tr(english: String): String = L10n.text(english)
fun tr(english: String, vararg args: Any?): String = L10n.format(english, args)

/**
 * Which of the shipped languages to show for the player's ordered locale preferences. Each
 * preference is tried in order (with a close regional variant of the same language as a second
 * choice); English ends the search, as does the end of the list.
 */
object LocaleMatch {
  /** Every language the app ships, as BCP 47 tags (English is the source). */
  val TAGS = listOf("en", "ar", "bn", "bg", "ca", "zh-Hans", "zh-Hant-HK", "zh-Hant", "hr", "cs", "da", "nl", "fi", "fr-CA", "fr",
    "de", "el", "gu", "he", "hi", "hu", "id", "it", "ja", "kn", "kk", "ko", "lt", "ms", "ml", "mr", "nb", "or", "pl", "pt-BR",
    "pt-PT", "pa", "ro", "ru", "sk", "sl", "es-419", "es", "sv", "ta", "te", "th", "tr", "uk", "ur", "vi", "fa", "fil", "sw",
    "et", "lv", "sr", "af", "ne", "az", "uz")
  private val plain = TAGS.filter { '-' !in it }.toSet()
  private val RTL = setOf("ar", "he", "ur", "fa")
  /** Spanish-speaking Americas (and the United States): Latin American Spanish. */
  private val LATIN_AMERICA = setOf("419", "AR", "BO", "BZ", "CL", "CO", "CR", "CU", "DO", "EC", "GT", "HN", "MX", "NI", "PA",
    "PE", "PR", "PY", "SV", "US", "UY", "VE")
  /** Old and alternative language codes Android and Java still report. */
  private val ALIASES = mapOf("iw" to "he", "in" to "id", "tl" to "fil", "no" to "nb", "nn" to "nb", "mo" to "ro", "zsm" to "ms")

  data class Parts(val language: String, val script: String, val region: String)

  /** Language, script and region of a tag such as "zh-Hant-HK", "es-419" or "pt_BR". */
  fun parts(tag: String): Parts {
    var language = ""; var script = ""; var region = ""
    for ((i, raw) in tag.trim().split('-', '_').withIndex()) {
      if (raw.isEmpty()) continue
      if (i == 0) { language = raw.lowercase(Locale.ROOT); continue }
      if (raw.length == 1) break // an extension (-u-, -x-) ends what matters here
      when {
        raw.length == 4 && raw.all { it.isLetter() } && script.isEmpty() && region.isEmpty() -> script = raw.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase(Locale.ROOT) }
        (raw.length == 2 && raw.all { it.isLetter() }) || (raw.length == 3 && raw.all { it.isDigit() }) -> if (region.isEmpty()) region = raw.uppercase(Locale.ROOT)
      }
    }
    return Parts(ALIASES[language] ?: language, script, region)
  }

  /** The shipped languages that suit one preference, best first; empty when none does. */
  fun candidates(tag: String): List<String> {
    val (language, script, region) = parts(tag)
    return when (language) {
      "en" -> listOf("en")
      "zh" -> {
        val traditional = script == "Hant" || (script.isEmpty() && region in setOf("TW", "HK", "MO"))
        if (!traditional) listOf("zh-Hans")
        else if (region == "HK" || region == "MO") listOf("zh-Hant-HK", "zh-Hant") else listOf("zh-Hant", "zh-Hant-HK")
      }
      // Cantonese, as on iPhone: Hong Kong's Traditional Chinese, or Simplified when written so.
      "yue" -> if (script == "Hans") listOf("zh-Hans") else listOf("zh-Hant-HK", "zh-Hant")
      "es" -> if (region in LATIN_AMERICA) listOf("es-419", "es") else listOf("es", "es-419")
      "pt" -> if (region == "BR" || region.isEmpty()) listOf("pt-BR", "pt-PT") else listOf("pt-PT", "pt-BR")
      "fr" -> if (region == "CA") listOf("fr-CA", "fr") else listOf("fr", "fr-CA")
      // Shipped in one script only: another script of the same language is not a match.
      "az", "uz" -> if (script.isEmpty() || script == "Latn") listOf(language) else emptyList()
      "pa" -> if (script == "Arab" || (script.isEmpty() && region == "PK")) emptyList() else listOf("pa")
      "ms" -> if (script == "Arab") emptyList() else listOf("ms")
      // Serbian ships in Cyrillic; Serbian readers in Latin script read it too.
      else -> if (language in plain) listOf(language) else emptyList()
    }
  }

  /** The language to show: the first preference with a shipped catalog ([available]), English
   *  when a preference is English or nothing matches. */
  fun resolve(preferred: List<String>, available: (String) -> Boolean): String {
    for (tag in preferred) for (candidate in candidates(tag)) {
      if (candidate == "en") return "en"
      if (available(candidate)) return candidate
    }
    return "en"
  }

  fun rtl(tag: String) = parts(tag).language in RTL
  fun javaLocale(tag: String): Locale = Locale.forLanguageTag(tag)
}

/** The characters a font draws, read from its cmap table (formats 4 and 12). */
class PixelCoverage(private val codePoints: Set<Int>) {
  fun covers(cp: Int) = cp in codePoints
  /** Whether every visible character of [texts] is drawn by this face (spaces, format marks and
   *  placeholders aside). */
  fun coversAll(texts: Collection<String>): Boolean {
    for (s in texts) {
      var i = 0
      while (i < s.length) {
        val cp = s.codePointAt(i); i += Character.charCount(cp)
        if (Character.isWhitespace(cp) || Character.getType(cp) == Character.FORMAT.toInt() || Character.isSpaceChar(cp)) continue
        if (!covers(cp)) return false
      }
    }
    return true
  }

  companion object {
    @Volatile private var cached: PixelCoverage? = null
    /** The pixel faces' shared repertoire (regular and bold must both draw a character). */
    fun from(assets: AssetManager): PixelCoverage? = cached ?: try {
      val regular = assets.open("fonts/Silkscreen-Regular.ttf").use { it.readBytes() }
      val bold = assets.open("fonts/Silkscreen-Bold.ttf").use { it.readBytes() }
      PixelCoverage(cmap(regular).intersect(cmap(bold))).also { cached = it }
    } catch (_: Exception) { null }

    fun cmap(font: ByteArray): Set<Int> {
      fun u16(o: Int) = ((font[o].toInt() and 0xff) shl 8) or (font[o + 1].toInt() and 0xff)
      fun u32(o: Int) = (u16(o).toLong() shl 16) or u16(o + 2).toLong()
      val tables = u16(4)
      var cmap = -1
      for (t in 0 until tables) {
        val rec = 12 + t * 16
        if (String(font, rec, 4, Charsets.US_ASCII) == "cmap") cmap = u32(rec + 8).toInt()
      }
      if (cmap < 0) return emptySet()
      val out = HashSet<Int>()
      var best = -1; var bestFormat = 0
      for (s in 0 until u16(cmap + 2)) {
        val rec = cmap + 4 + s * 8
        val platform = u16(rec); val encoding = u16(rec + 2); val offset = cmap + u32(rec + 4).toInt()
        val format = u16(offset)
        val unicode = platform == 0 || (platform == 3 && (encoding == 1 || encoding == 10))
        if (unicode && (format == 12 || (format == 4 && bestFormat != 12))) { best = offset; bestFormat = format }
      }
      if (best < 0) return emptySet()
      if (bestFormat == 12) {
        val groups = u32(best + 12).toInt()
        for (g in 0 until groups) {
          val o = best + 16 + g * 12
          val start = u32(o).toInt(); val end = u32(o + 4).toInt()
          if (end - start < 0x20000) for (cp in start..end) out.add(cp)
        }
      } else {
        val segX2 = u16(best + 6)
        val ends = best + 14; val starts = ends + segX2 + 2; val deltas = starts + segX2; val ranges = deltas + segX2
        for (i in 0 until segX2 / 2) {
          val end = u16(ends + i * 2); val start = u16(starts + i * 2)
          val delta = u16(deltas + i * 2); val rangeOffset = u16(ranges + i * 2)
          if (start == 0xffff) continue
          for (cp in start..end) {
            val glyph = if (rangeOffset == 0) (cp + delta) and 0xffff else {
              val at = ranges + i * 2 + rangeOffset + (cp - start) * 2
              if (at + 1 >= font.size) 0 else u16(at).let { if (it == 0) 0 else (it + delta) and 0xffff }
            }
            if (glyph != 0) out.add(cp)
          }
        }
      }
      return out
    }
  }
}
