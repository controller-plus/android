package controller.plus

import android.content.res.AssetManager
import android.content.res.Configuration
import android.graphics.Paint
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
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
    /** The English names this language's translations keep as written (Windows, Wi-Fi, iPhone)
     *  whose capitals in this language differ from English ones: they stay in English capitals.
     *  Empty in English and in every language whose capital of i is I. */
    val keptNames: List<String> = emptyList(),
  ) {
    /** Whether the language writes the capital of i as İ (Turkish, Azerbaijani). The pixel face
     *  draws small letters as capitals with a dotless i, which is right for English and for what
     *  a game or computer sends; laid out in this language, its 'locl' form dots the small i. */
    val dotsSmallI = tag != "en" && "i".uppercase(locale) == "İ"
  }

  val ENGLISH = Catalog("en", Locale.ENGLISH, false, emptyMap(), emptyMap(), true)

  @Volatile var catalog: Catalog = ENGLISH
    private set

  val tag get() = catalog.tag
  var keyboardLanguages: List<String> = listOf(Locale.getDefault().toLanguageTag())
    private set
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
    keyboardLanguages = if (choice == chosen) listOf(chosen) else configuration.locales.toLanguageTags().split(',').filter { it.isNotBlank() }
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
      entries[key] = if (LocaleMatch.rtl(tag)) latinInOrder(value) else value
    }
    val locale = LocaleMatch.javaLocale(tag)
    val kept = namesKept(entries, locale)
    val upper = HashMap<String, String>()
    for ((key, value) in entries) {
      val caps = key.uppercase(Locale.ROOT)
      if (caps != key && caps !in entries) upper.putIfAbsent(caps, capitals(value, locale, kept))
    }
    val safe = pixel?.coversAll(entries.values) ?: true
    return Catalog(tag, locale, LocaleMatch.rtl(tag), entries, upper, safe, kept)
  }

  private val brand = Regex("controller\\+", RegexOption.IGNORE_CASE)
  /** Right-to-left text moves a sign that ends a Latin word to the word's other side, so the app's
   *  name would read +Controller. A left-to-right mark after it keeps the plus in its place. */
  internal fun latinInOrder(value: String) = value.replace(brand) { it.value + Char(0x200E) }

  /** A line of the app's own words as a canvas draws it. Android takes a line's direction from its
   *  first letter, so a right-to-left sentence that begins with a Latin word (Pro, Wi-Fi), or a
   *  wrapped line that does, would run the wrong way. A right-to-left mark before it settles that.
   *  A line with none of the language's letters (a route, an address) stays as it is. */
  fun line(value: String): String {
    if (!catalog.rtl) return value
    var latinFirst = false
    for (c in value) when (Character.getDirectionality(c)) {
      Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return if (latinFirst) Char(0x200F) + value else value
      // A mark the translation begins with is its own choice.
      Character.DIRECTIONALITY_LEFT_TO_RIGHT -> if (!latinFirst) { if (c == Char(0x200E)) return value; latinFirst = true }
    }
    return value
  }
  /** [line]'s rule for wrapped text. */
  val lineDirection: android.text.TextDirectionHeuristic
    get() = if (catalog.rtl) android.text.TextDirectionHeuristics.ANYRTL_LTR else android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR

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
        val value = args[i].let { if (it is Part) it.text else it?.toString().orEmpty() }
        if (isolate) "⁨$value⁩" else value
      }
    }
  }

  /** A template's parts: its own words as [Part]s of the app's, each value as English as written
   *  (a route, an address, a number) or, with [valuesOwn], as the app's, a [Phrase] as the app's,
   *  a [Name] by the name rule, and a [Part] or a list of them as they are. Joined, the text is
   *  [format]'s. */
  fun formatParts(english: String, args: Array<out Any?>, valuesOwn: Boolean = false): List<Part> {
    val template = text(english)
    val out = mutableListOf<Part>()
    var at = 0
    for (m in placeholder.findAll(template)) {
      if (m.range.first > at) out.add(Part(template.substring(at, m.range.first), true))
      at = m.range.last + 1
      val i = m.groupValues[1].toInt()
      if (i >= args.size) { out.add(Part(m.value, true)); continue }
      val value = args[i]
      val isolate = catalog.rtl
      if (isolate) out.add(Part(Char(0x2068).toString(), true))
      when (value) {
        is Name -> out.add(namePart(value.text))
        is Part -> out.add(value)
        is List<*> -> value.filterIsInstance<Part>().forEach(out::add)
        is Phrase -> out.add(Part(value.toString(), true))
        else -> out.add(Part(value?.toString().orEmpty(), valuesOwn))
      }
      if (isolate) out.add(Part(Char(0x2069).toString(), true))
    }
    if (at < template.length) out.add(Part(template.substring(at), true))
    return out
  }

  /** Capitals for display, by the language's own rules (Turkish i → İ), with English names and
   *  web or mail addresses in English capitals: CLASSIC and WINDOWS'TA in Turkish, never CLASSİC
   *  or WİNDOWS'TA. English as before. For the app's own words: what a game or computer sends
   *  keeps English capitals ([englishCapitals]). */
  fun upper(s: String) = catalog.let { c -> if (c.tag == "en") s.uppercase(c.locale) else capitals(s, c.locale, englishNames) }

  /** A game's or computer's words in capitals, by English rules in every language: a Turkish phone
   *  shows a game's LIVES, never LİVES. */
  fun englishCapitals(s: String) = s.uppercase(Locale.ROOT)

  /**
   * The app's own words on a game surface (an older game's prompt, the end of its round), given
   * translated: `surfaceCapitals(tr("Round finished."))`. The surface paints every text in capitals
   * by English rules, right for a game's words and wrong for this language's (Turkish
   * bilgisayarında would read BILGISAYARINDA), so they arrive in this language's capitals. A game's
   * value in a template goes in already in English capitals and stays so. English is left as
   * written: the painter makes the same capitals, and TalkBack reads it as text.
   */
  fun surfaceCapitals(translated: String): String = catalog.let { c -> if (c.tag == "en") translated else capitals(translated, c.locale, c.keptNames) }

  /**
   * The name rule, the same on every platform (the iPhone app copies it as written here).
   *
   * A name that comes from elsewhere (a computer's, a game's, another player's name sent by a game)
   * takes the phone language's capitals only when it holds a letter of that language that English
   * lacks, and English capitals otherwise. On a Turkish phone "Kaan adlı kişinin MacBook Pro'su"
   * reads KAAN ADLI KİŞİNİN MACBOOK PRO'SU, and "Mini PC" and "Gaming Rig" stay MINI PC and
   * GAMING RIG, never MİNİ PC. The letters: Turkish ı İ ğ Ğ ş Ş; Azerbaijani those and ə Ə. Only
   * the languages whose capitals differ from English ones check (Turkish, Azerbaijani); every
   * other language capitalizes a name as it does its own words.
   *
   * The rule holds wherever the name is drawn: alone (a scanned computer's name, a game's label on
   * the player line, a menu row: [nameCapitals]) or inside the app's own line (CONNECTING TO {0},
   * Forgot {0}), where the name goes in as a [Name] value or a [namePart]. Where a page marks
   * English parts, a name with such a letter is marked as the language's, and one without as
   * English.
   *
   * The player's own name is not such a name: it follows the phone's language ([playerPart]).
   */
  fun nameIsTheLanguages(name: String): Boolean {
    val letters = nameLetters[catalog.locale.language] ?: return true
    return name.any { it in letters }
  }
  /** The letters of [nameIsTheLanguages], by language. */
  private val nameLetters = mapOf("tr" to "ıİğĞşŞ", "az" to "ıİğĞşŞəƏ")
  /** A computer's or game's name alone, in capitals by the name rule ([nameIsTheLanguages]). */
  fun nameCapitals(name: String) = if (nameIsTheLanguages(name)) upper(name) else englishCapitals(name)
  /** A computer's or game's name as a [Part] of a line or page, by the name rule
   *  ([nameIsTheLanguages]). */
  fun namePart(name: String) = Part(name, nameIsTheLanguages(name))
  /**
   * The player's own name (Settings, Name), as a [Part]. It is the person's own words, typed on
   * this phone in their language, so it follows the phone's language wherever the app shows it
   * (the name editor, the player line, Welcome back), with the catalog's English names kept
   * English as in the app's words ([upper]): common Turkish names have only the dotted i (Emir,
   * Elif, Ali, Deniz), and "Elif" reads ELİF, never ELIF. The phone's nickname
   * ([Sharing.isNickname]: English words such as Silver Tiger, or Player) is not the person's
   * words and stays English: SILVER TIGER, never SİLVER TİGER.
   */
  fun playerPart(name: String) = Part(name, !Sharing.isNickname(name))
  /** The player's own name alone, in capitals ([playerPart]). */
  fun playerCapitals(name: String) = upper(listOf(playerPart(name)))
  /** A computer's or game's name as a value in the app's line: `tr("Forgot {0}", Name(name))`
   *  writes it as is, and [formatParts] gives it the name rule when the line is drawn (as late as
   *  a [Phrase] is translated, so a notice kept across a language change follows the new one). */
  data class Name(val text: String) { override fun toString() = text }
  /** English as written (the report's details, the connection steps) as [Part]s, with each of the
   *  [names] in it (a computer's) that holds the language's letters marked as the language's,
   *  by the name rule. In a language that does not check names, one English part. */
  fun englishWithNames(text: String, names: List<String>): List<Part> {
    val marked = if (catalog.locale.language !in nameLetters) emptyList()
      else names.filter { it.isNotBlank() && nameIsTheLanguages(it) }.distinct().sortedByDescending { it.length }
    if (marked.isEmpty()) return listOf(Part(text, false))
    val out = mutableListOf<Part>()
    var at = 0
    while (at < text.length) {
      val next = marked.mapNotNull { n -> text.indexOf(n, at).takeIf { it >= 0 }?.let { it to n } }.minByOrNull { it.first } ?: break
      if (next.first > at) out.add(Part(text.substring(at, next.first), false))
      out.add(Part(next.second, true))
      at = next.first + next.second.length
    }
    if (at < text.length || out.isEmpty()) out.add(Part(text.substring(at), false))
    return out
  }
  /** [parts] in capitals: the app's own words (and the names [namePart] gives the language, and
   *  the player's own name: [playerPart]) by [upper], the rest by English rules. */
  fun upper(parts: List<Part>) = parts.joinToString("") { if (it.own) upper(it.text) else englishCapitals(it.text) }

  @Volatile private var namesFor = -1
  @Volatile private var names: List<String> = emptyList()
  /** English names shown untranslated: the finishes and effects the app names in English
   *  everywhere and the names this language's translations keep, wherever their capitals in this
   *  language differ from English ones (in Turkish, the names with an i). Empty in English. */
  val englishNames: List<String> get() {
    val c = catalog; val g = generation
    if (namesFor == g) return names
    val found = if (c.tag == "en") emptyList() else
      (c.keptNames + PadTheme.all.map { it.name } + ControllerLook.effectIDs.map { it.replaceFirstChar(Char::uppercase) })
        .toSortedSet().filter { it.uppercase(c.locale) != it.uppercase(Locale.ROOT) }
    names = found; namesFor = g
    return found
  }

  /** [text] in capitals by [locale]'s rules, except the English [names] in it and web or mail
   *  addresses, which keep English capitals. A name counts only as a whole word. */
  fun capitals(text: String, locale: Locale, names: List<String>): String {
    val shown = text.uppercase(locale)
    if (shown == text.uppercase(Locale.ROOT)) return shown
    val kept = englishParts(text, names)
    if (kept.isEmpty()) return shown
    val out = StringBuilder()
    var at = 0
    for (r in kept) {
      out.append(text.substring(at, r.first).uppercase(locale)).append(text.substring(r.first, r.last + 1).uppercase(Locale.ROOT))
      at = r.last + 1
    }
    return out.append(text.substring(at).uppercase(locale)).toString()
  }

  /** The parts of a translated text that stay English as written, in order and not overlapping:
   *  the [names] (whole words only) and web or mail addresses. */
  fun englishParts(text: String, names: List<String>): List<IntRange> {
    val kept = mutableListOf<IntRange>()
    for (name in names) {
      if (name.isEmpty()) continue
      var from = 0
      while (from < text.length) {
        val found = text.indexOf(name, from)
        if (found < 0) break
        val end = found + name.length
        val before = found > 0 && Character.isLetterOrDigit(text.codePointBefore(found))
        val after = end < text.length && Character.isLetterOrDigit(text.codePointAt(end))
        if (!before && !after) kept.add(found until end)
        from = end
      }
    }
    if ('.' in text || '@' in text) address.findAll(text).forEach { kept.add(it.range) }
    val merged = mutableListOf<IntRange>()
    for (r in kept.sortedBy { it.first }) {
      val last = merged.lastOrNull()
      if (last != null && r.first <= last.last + 1) merged[merged.lastIndex] = last.first..maxOf(last.last, r.last)
      else merged.add(r)
    }
    return merged
  }

  /** Where a page draws the language's own letter forms (the Turkish small i keeps its dot): the
   *  app's words, [own], minus the English names and addresses in them. */
  fun ownLetterRuns(own: String, names: List<String>): List<IntRange> {
    val runs = mutableListOf<IntRange>()
    var at = 0
    for (r in englishParts(own, names)) {
      if (at < r.first) runs.add(at until r.first)
      at = r.last + 1
    }
    if (at < own.length) runs.add(at until own.length)
    return runs
  }

  /** A mail address, or a web address such as controller.plus/privacy. */
  private val address by lazy {
    Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}|(?:https?://)?(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}(?:/[A-Za-z0-9._~/?#=&%-]*)?""")
  }

  /** Words a translation keeps exactly as its English source writes them and that hold a capital
   *  (names: Windows, Wi-Fi, iPhone), when [locale]'s capitals of them differ from English ones.
   *  Empty for every language whose capital of i is I. */
  fun namesKept(table: Map<String, String>, locale: Locale): List<String> {
    if ("i".uppercase(locale) == "I") return emptyList()
    fun words(s: String): Set<String> {
      val found = HashSet<String>()
      val word = StringBuilder()
      var i = 0
      while (i < s.length) {
        val cp = s.codePointAt(i); val n = Character.charCount(cp)
        val next = if (i + n < s.length) s.codePointAt(i + n) else -1
        val joins = (cp == '-'.code || cp == '.'.code) && word.isNotEmpty() && next >= 0 && Character.isLetter(next)
        if (Character.isLetterOrDigit(cp) || joins) word.appendCodePoint(cp)
        else { if (word.isNotEmpty()) found.add(word.toString()); word.setLength(0) }
        i += n
      }
      if (word.isNotEmpty()) found.add(word.toString())
      return found
    }
    val names = sortedSetOf<String>()
    for ((english, value) in table) {
      if (value.isEmpty()) continue
      for (w in words(value).intersect(words(english))) {
        if (w.any { it.isUpperCase() } && w.uppercase(locale) != w.uppercase(Locale.ROOT)) names.add(w)
      }
    }
    return names.toList()
  }

  /** A piece of a page: the app's own words ([own]), or English as written (an address, a game's
   *  or computer's words, the support log). A name is either, by the name rule ([namePart]); the
   *  player's own name is the app's language ([playerPart]). */
  data class Part(val text: String, val own: Boolean)

  /** Whether the app's own words and English are told apart where they are drawn: in a language
   *  that dots the small i, in the pixel face, whose Turkish 'locl' form dots every small i laid
   *  out in the language. Everywhere else nothing changes. */
  val marksLetterForms get() = catalog.let { it.dotsSmallI && it.pixelSafe }

  /**
   * A pixel-face page made of [parts]: the app's own words in the language's letter forms, except
   * the English names and addresses in them; the other parts English as written, line by line, so
   * what is typed at a line's end takes the keyboard's language. The text is unchanged (what is
   * copied or mailed is what was written); only how its small i is drawn.
   */
  fun pixelPage(parts: List<Part>): CharSequence {
    val whole = parts.joinToString("") { it.text }
    if (!marksLetterForms) return whole
    val page = SpannableString(whole)
    for (r in englishRuns(parts, englishNames)) page.setSpan(LetterForms(Locale.ENGLISH), r.first, r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    return page
  }

  /** Where [pixelPage] draws English letter forms, in the joined text: every part that is not the
   *  app's own words, and the [names] and addresses inside the app's, each cut at its line ends
   *  (Android lays out the rest of a page in the app's language: there the Turkish i is dotted). */
  fun englishRuns(parts: List<Part>, names: List<String>): List<IntRange> {
    val runs = mutableListOf<IntRange>()
    var at = 0
    for (part in parts) {
      val english = if (part.own) englishParts(part.text, names) else if (part.text.isEmpty()) emptyList() else listOf(part.text.indices)
      for (r in english) {
        var start = r.first
        while (start <= r.last) {
          val end = part.text.indexOf('\n', start).let { if (it < 0 || it > r.last) r.last + 1 else it }
          if (end > start) runs.add(at + start until at + end)
          start = end + 1
        }
      }
      at += part.text.length
    }
    return runs
  }

  /** Lays out what [paint] draws next as English ([english]: a game's or computer's words, a name)
   *  or in the app's language, where [marksLetterForms]; elsewhere the paint is left alone. */
  fun letterForms(paint: Paint, english: Boolean) {
    if (!marksLetterForms) return
    val locale = if (english) Locale.ENGLISH else catalog.locale
    if (paint.textLocale != locale) paint.textLocale = locale
  }

  /** What the person types follows the app's language (a Turkish phone shows şiir as ŞİİR): they
   *  type in their own. Typed inside an English run of a [pixelPage] (a name, the report's
   *  details), the run is cut around the [typed] text, so only what was there stays English. */
  fun typedInTheLanguage(text: Spannable, typed: IntRange) {
    if (typed.isEmpty()) return
    for (span in text.getSpans(typed.first, typed.last + 1, LetterForms::class.java)) {
      val from = text.getSpanStart(span); val to = text.getSpanEnd(span)
      if (from < 0 || to <= typed.first || from > typed.last) continue
      text.removeSpan(span)
      for (r in around(from until to, typed)) text.setSpan(LetterForms(span.locale), r.first, r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
  }
  /** [run] without [typed]: what of it stays before and after. */
  fun around(run: IntRange, typed: IntRange): List<IntRange> =
    listOf(run.first until minOf(typed.first, run.last + 1), maxOf(typed.last + 1, run.first)..run.last).filter { !it.isEmpty() }

  /** Text the person typed, in capitals by the app's language (a Turkish phone shows şiir as
   *  ŞİİR), where a surface draws it in capitals. English as before. */
  fun typedCapitals(s: String) = s.uppercase(catalog.locale)

  /** Draws a run in [locale]'s letter forms (the font's 'locl'). Unlike LocaleSpan, TalkBack keeps
   *  reading it in the page's language. */
  private class LetterForms(val locale: Locale) : MetricAffectingSpan() {
    override fun updateMeasureState(paint: TextPaint) { paint.textLocale = locale }
    override fun updateDrawState(paint: TextPaint) { paint.textLocale = locale }
  }
}

/** The app's own words, translated: `tr("Scan QR code")`, `tr("Forgot {0}", name)`. */
fun tr(english: String): String = L10n.text(english)
fun tr(english: String, vararg args: Any?): String = L10n.format(english, args)

/**
 * Each paragraph's last two words held together with a no-break space, so a box that wraps never
 * ends on one word (the iPhone scanner's NO COMPUTER YET? box ended with LINUX. by itself). A
 * paragraph of two words, or a last pair too long for a narrow line (over 18 characters), is left
 * free. The iPhone app's rule as written there. Silkscreen and Nunito draw the no-break space as a
 * space: a blank glyph with the space's advance.
 */
val String.keepingLastWordsTogether: String get() = split("\n").joinToString("\n") { line ->
  val gap = line.lastIndexOf(' ')
  val first = if (gap > 0) line.lastIndexOf(' ', gap - 1) + 1 else 0
  if (gap < 0 || gap == line.length - 1 || first == 0 || first >= gap || Graphemes.count(line.substring(first)) > 18) line
  else line.substring(0, gap) + '\u00A0' + line.substring(gap + 1)
}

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
  /** Require letters, digits and combining marks for each script. Symbols and text
   *  presentation selectors have independent system fallback, just as on iOS. */
  fun coversAll(texts: Collection<String>): Boolean {
    for (s in texts) {
      var i = 0
      while (i < s.length) {
        val cp = s.codePointAt(i); i += Character.charCount(cp)
        if (cp in 0xfe00..0xfe0f || cp in 0xe0100..0xe01ef) continue
        val type = Character.getType(cp)
        if (!(Character.isAlphabetic(cp) || Character.isDigit(cp) || type == Character.OTHER_NUMBER.toInt()
            || type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt())) continue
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
