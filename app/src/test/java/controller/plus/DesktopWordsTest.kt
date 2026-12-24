package controller.plus

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The desktop app's own words in the phone's language (DesktopWords): only exact first-party
 *  strings from the desktop app change; a game's words and a person's own labels never do. */
class DesktopWordsTest {
  private val list = DesktopWords.Listing(
    mapOf("Keyboard" to "Keyboard", "Click" to "Click (mouse key)", "Files" to "Files", "Esc" to "Esc", "Arrows and Space" to "Arrows and Space"),
    mapOf("{0} in front" to "{0} in front", "{0}: ready to play." to "{0}: ready to play."))
  private fun german() = L10n.parse("de", JSONObject(mapOf(
    "Keyboard" to "Tastatur", "Click (mouse key)" to "Klick", "Esc" to "Esc", "Arrows and Space" to "Pfeiltasten und Leertaste",
    "{0} in front" to "{0} im Vordergrund", "{0}: ready to play." to "{0}: bereit zum Spielen.")).toString())
  private fun turkish() = L10n.parse("tr", JSONObject(mapOf("Files" to "Dosyalar", "{0} in front" to "Önde: {0}", "Keyboard" to "Klavye")).toString())

  @After fun english() = L10n.use(L10n.ENGLISH)

  @Test fun onlyAnExactFirstPartyStringIsTranslated() {
    L10n.use(german())
    assertEquals("Tastatur", DesktopWords.translate("Keyboard", list))
    // A word with its own catalog key, where the app uses the same English for something else.
    assertEquals("Klick", DesktopWords.translate("Click", list))
    for (sent in listOf("keyboard", "KEYBOARD", "Keyboard ", " Keyboard", "My keyboard", "Keyboard 2", ""))
      assertNull(sent, DesktopWords.translate(sent, list))
    // A key the catalog lacks, or a translation that is the English word: shown as sent.
    assertNull(DesktopWords.translate("Files", list))
    assertNull(DesktopWords.translate("Esc", list))
  }

  /** The desktop app numbers its pages of games, sounds and scenes. A key or deck a person called
   *  "Games Only" is theirs and stays as they wrote it. */
  @Test fun aPagesNumberIsTranslatedAndAPersonsOwnNameIsNot() {
    val pages = DesktopWords.Listing(emptyMap(), listOf("Games {0}", "Audio {0}", "Scenes {0}").associateWith { it })
    L10n.use(L10n.parse("de", JSONObject(mapOf("Games {0}" to "Spiele {0}", "Audio {0}" to "Ton {0}", "Scenes {0}" to "Szenen {0}")).toString()))
    assertEquals("Spiele 2", DesktopWords.translate("Games 2", pages))
    for (own in listOf("Games Only", "Audio Mixer", "Scenes 2 left")) assertNull(own, DesktopWords.translate(own, pages))
  }

  @Test fun englishShowsExactlyWhatTheDesktopSent() {
    assertNull(DesktopWords.translate("Click", list))
    val view = JSONObject("""{"kind":"surface","desktop":true,"hint":"Gamepad: ready to play.","surface":{"root":{"type":"lcd","title":"Keyboard"}}}""")
    val out = DesktopWords.localized(view, list)
    assertEquals("Keyboard", out.view.getJSONObject("surface").getJSONObject("root").getString("title"))
    assertFalse(out.ownHint)
  }

  @Test fun templatesTranslateAndKeepTheirValuesAsSent() {
    L10n.use(german())
    assertEquals("Safari im Vordergrund", DesktopWords.translate("Safari in front", list))
    assertEquals("Studio Mac: bereit zum Spielen.", DesktopWords.translate("Studio Mac: ready to play.", list))
    assertNull(DesktopWords.translate(" in front", list))
    assertNull(DesktopWords.translate("Safari in front of you", list))
    // On a surface: the language's capitals (Turkish dotted İ) and a name in English capitals.
    L10n.use(turkish())
    assertEquals("DOSYALAR", DesktopWords.translate("Files", list, capitals = true))
    assertEquals("ÖNDE: FINDER", DesktopWords.translate("Finder in front", list, capitals = true))
    assertEquals("KLAVYE", DesktopWords.translate("Keyboard", list, capitals = true))
  }

  @Test fun onlyViewsFromTheDesktopAppChangeAndOnlyTheirDrawnWords() {
    L10n.use(german())
    val surface = """{"id":"desktop/keyboard","root":{"type":"column","children":[
      {"type":"lcd","title":"Keyboard","sub":"Safari in front","meter":{"label":"Keyboard","value":1}},
      {"type":"keys","keys":[
        {"id":"Keyboard","label":"Click","event":"Keyboard","payload":{"key":"Keyboard","label":"Keyboard"}},
        {"id":"mine","label":"My own label","badge":"Keyboard"}]}]}}"""
    val game = DesktopWords.localized(JSONObject("""{"kind":"surface","title":"Keyboard","surface":$surface}"""), list)
    assertEquals("Keyboard", game.view.getString("title"))
    assertEquals(JSONObject(surface).toString(), game.view.getJSONObject("surface").toString())

    val sent = JSONObject("""{"kind":"surface","desktop":true,"title":"Keyboard","surface":$surface}""")
    val desk = DesktopWords.localized(sent, list)
    assertEquals("Tastatur", desk.view.getString("title"))
    // The view as received is left alone.
    assertEquals("Keyboard", sent.getString("title"))
    val children = desk.view.getJSONObject("surface").getJSONObject("root").getJSONArray("children")
    val lcd = children.getJSONObject(0)
    assertEquals("TASTATUR", lcd.getString("title"))
    assertEquals("SAFARI IM VORDERGRUND", lcd.getString("sub"))
    assertEquals("TASTATUR", lcd.getJSONObject("meter").getString("label"))
    val keys = children.getJSONObject(1).getJSONArray("keys")
    assertEquals("KLICK", keys.getJSONObject(0).getString("label"))
    // Ids, events and payloads are never words.
    assertEquals("Keyboard", keys.getJSONObject(0).getString("id"))
    assertEquals("Keyboard", keys.getJSONObject(0).getString("event"))
    assertEquals(JSONObject("""{"key":"Keyboard","label":"Keyboard"}""").toString(), keys.getJSONObject(0).getJSONObject("payload").toString())
    assertEquals("My own label", keys.getJSONObject(1).getString("label"))
    assertEquals("TASTATUR", keys.getJSONObject(1).getString("badge"))
  }

  @Test fun aBuiltInPresetsNameInATemplateTakesTheLanguageAndAPersonsOwnStaysAsSent() {
    L10n.use(german())
    assertEquals("Pfeiltasten und Leertaste: bereit zum Spielen.", DesktopWords.translate("Arrows and Space: ready to play.", list))
    assertEquals("Racing: bereit zum Spielen.", DesktopWords.translate("Racing: ready to play.", list))
    assertEquals("PFEILTASTEN UND LEERTASTE: BEREIT ZUM SPIELEN.", DesktopWords.translate("Arrows and Space: ready to play.", list, capitals = true))
    assertEquals("RACING: BEREIT ZUM SPIELEN.", DesktopWords.translate("Racing: ready to play.", list, capitals = true))
    // Only an exact word: a person's preset that merely starts like a built-in one stays as sent.
    assertEquals("Arrows and Space 2: bereit zum Spielen.", DesktopWords.translate("Arrows and Space 2: ready to play.", list))
    // The words a phone shows for a moment when the desktop switches its preset for a game.
    assertEquals("Rocket League · Pfeiltasten und Leertaste", DesktopWords.modeName("Rocket League · Arrows and Space", list))
    assertEquals("Pfeiltasten und Leertaste", DesktopWords.modeName("Arrows and Space", list))
    assertNull(DesktopWords.modeName("Rocket League · Racing", list))
    val view = DesktopWords.localized(JSONObject("""{"kind":"gamepad","desktop":true,"hint":"Arrows and Space: ready to play.","modeName":"Rocket League · Arrows and Space"}"""), list)
    assertEquals("Pfeiltasten und Leertaste: bereit zum Spielen.", view.view.getString("hint"))
    assertEquals("Rocket League · Pfeiltasten und Leertaste", view.view.getString("modeName"))
    val game = DesktopWords.localized(JSONObject("""{"kind":"gamepad","hint":"Arrows and Space: ready to play.","modeName":"Arrows and Space"}"""), list)
    assertEquals("Arrows and Space: ready to play.", game.view.getString("hint"))
    assertEquals("Arrows and Space", game.view.getString("modeName"))
    L10n.use(L10n.ENGLISH)
    assertNull(DesktopWords.modeName("Rocket League · Arrows and Space", list))
  }

  @Test fun theDesktopsReadyLineInGermanAndTurkishFromTheShippedFiles() {
    val (shipped, _, _) = shipped()
    fun catalog(tag: String) = L10n.parse(tag, File(resources, "cp-$tag.json").readText())
    L10n.use(catalog("de"))
    assertEquals("Pfeiltasten und Leertaste: bereit zum Spielen.", DesktopWords.translate("Arrows and Space: ready to play.", shipped))
    assertEquals("Mein Profil: bereit zum Spielen.", DesktopWords.translate("Mein Profil: ready to play.", shipped))
    // Console names stay as sent.
    assertEquals("Xbox: bereit zum Spielen.", DesktopWords.translate("Xbox: ready to play.", shipped))
    L10n.use(catalog("tr"))
    assertEquals("OKLAR VE BOŞLUK: OYNAMAYA HAZIR.", DesktopWords.translate("Arrows and Space: ready to play.", shipped, capitals = true))
    assertEquals("Oyun kolu: oynamaya hazır.", DesktopWords.translate("Gamepad: ready to play.", shipped))
  }

  @Test fun aTranslatedHintIsTheAppsOwnWords() {
    L10n.use(german())
    val ready = DesktopWords.localized(JSONObject("""{"kind":"gamepad","desktop":true,"hint":"Gamepad: ready to play."}"""), list)
    assertEquals("Gamepad: bereit zum Spielen.", ready.view.getString("hint"))
    assertTrue(ready.ownHint)
    val unknown = DesktopWords.localized(JSONObject("""{"kind":"gamepad","desktop":true,"hint":"Something new from a later desktop."}"""), list)
    assertEquals("Something new from a later desktop.", unknown.view.getString("hint"))
    assertFalse(unknown.ownHint)
  }

  // The shipped list and catalogs

  private val resources = File("src/main/assets/Localization")
  private fun shipped(): Triple<DesktopWords.Listing, Map<String, String>, Map<String, String>> {
    val text = File(resources, "desktop-words.json").readText()
    val o = JSONObject(text)
    fun map(name: String) = o.getJSONObject(name).let { m -> m.keys().asSequence().associateWith { m.getString(it) } }
    return Triple(DesktopWords.Listing.parse(text)!!, map("words"), map("templates"))
  }
  private fun catalogs() = resources.listFiles()!!.filter { it.name.startsWith("cp-") }

  @Test fun theShippedListParsesAndEveryLanguageHasEveryKey() {
    val (parsed, words, templates) = shipped()
    assertTrue(words.size > 100)
    assertEquals("every template compiles", templates.size, parsed.templates.size)
    // Names stay English: they are never in the list.
    for (name in listOf("Safari", "Spotify", "Steam", "Chrome", "PowerPoint", "Big Picture", "BRB", "Xbox", "PlayStation", "Nintendo")) assertNull(name, words[name])
    // The built-in presets' names are words.
    for (preset in listOf("Gamepad", "Arrows and Space", "WASD and mouse", "Retro", "No controller")) assertNotNull(preset, words[preset])
    val keys = words.values.toSet() + templates.values
    val files = catalogs()
    assertEquals(LocaleMatch.TAGS.size - 1, files.size)
    for (file in files) {
      val table = JSONObject(file.readText())
      for (key in keys) {
        assertTrue("${file.name} lacks $key", table.has(key))
        assertEquals("${file.name}: $key", L10n.placeholders(key), L10n.placeholders(table.getString(key)))
      }
    }
  }

  /** Key labels, badges and page names fit no worse than English: on two lines of a key where the
   *  longest English word (APPLICATIONS) fits at the starting size, whole and at three fifths of
   *  that size or more (WrappedText splits a word only past that). Longer lines take at most twice
   *  the room of the English (an LCD line has two). Widths: a wide character is an em, else 0.6. */
  @Test fun everyLanguagesWordsFitTheirPlaces() {
    val (_, words, templates) = shipped()
    val keys = words.values.toSet() + templates.values
    val lines = keys.filter { it.length > 16 || "." in it || "·" in it }.toSet(); val labels = keys - lines
    fun width(s: String) = s.codePoints().toArray().sumOf { if (wide(it)) 1.0 else .6 }.toFloat()
    val start = 26f; val box = width("APPLICATIONS") * start
    val measure = { text: String, size: Float -> width(text) * size }
    val problems = mutableListOf<String>()
    for (file in catalogs()) {
      val tag = file.name.removePrefix("cp-").removeSuffix(".json")
      val catalog = L10n.parse(tag, file.readText())
      val table = JSONObject(file.readText())
      L10n.use(catalog)
      for (key in labels) {
        if (!table.has(key)) continue
        val shown = L10n.surfaceCapitals(table.getString(key).replace("{0}", "2"))
        val fit = WrappedText.fit(shown, box, 64f, start, maxLines = 2, breakLongWords = false, measure = measure)
        if (fit.scaleX < 1f || fit.size < start * .6f - .01f) problems += "${file.name}: $shown"
      }
      for (key in lines) if (table.has(key) && width(table.getString(key)) > 2 * width(key)) problems += "${file.name} line: ${table.getString(key)}"
    }
    assertTrue(problems.joinToString("\n"), problems.isEmpty())
  }
  private fun wide(c: Int) = c in 0x1100..0x115F || c in 0x2E80..0xA4CF || c in 0xAC00..0xD7A3 || c in 0xF900..0xFAFF ||
    c in 0xFE30..0xFE4F || c in 0xFF00..0xFF60 || c in 0xFFE0..0xFFE6
}
