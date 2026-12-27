package controller.plus

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.min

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

  // Captions beside the controls

  private val keys = DesktopWords.Listing(
    mapOf("Space" to "Space", "Arrows" to "Arrows (key label)", "Mouse" to "Mouse (stick mode)", "Ctrl" to "Ctrl (key label)",
      "Shift" to "Shift (key label)", "Esc" to "Esc"),
    mapOf("Tap {0}" to "Tap {0} (stick press)"))
  private fun germanKeys() = L10n.parse("de", JSONObject(mapOf(
    "Space" to "Leertaste", "Arrows (key label)" to "Pfeiltasten", "Mouse (stick mode)" to "Maus", "Ctrl (key label)" to "Strg",
    "Shift (key label)" to "Umschalt", "Esc" to "Esc", "Tap {0} (stick press)" to "Tippe {0}")).toString())

  /** The desktop prints a key's name beside a control ("Space" under A): the app's own words take
   *  the language's capitals, everything else keeps English ones, and nothing changes without one. */
  @Test fun captionsBesideTheControlsTakeTheLanguagesWordsAndKeepTheRest() {
    L10n.use(germanKeys())
    assertEquals("LEERTASTE", DesktopWords.caption("Space", keys))
    assertEquals("PFEILTASTEN", DesktopWords.caption("Arrows", keys))
    assertEquals("MAUS · TIPPE Q", DesktopWords.caption("Mouse · Tap Q", keys))
    assertEquals("2× LEERTASTE", DesktopWords.caption("2× Space", keys))
    assertEquals("STRG+C", DesktopWords.caption("Ctrl+C", keys))
    // The template holds the whole combination, so a language may put the key first.
    assertEquals("TIPPE STRG+UMSCHALT", DesktopWords.caption("Tap Ctrl+Shift", keys))
    assertEquals("MAUS · TIPPE BKSP · 2× ESC", DesktopWords.caption("Mouse · Tap Bksp · 2× Esc", keys))
    // Letters, names that stay English and a person's own keys: exactly as sent.
    for (sent in listOf("Q", "WASD", "Alt", "Wheel up", "M-click · 2× Esc", "Ctrl++", "Tap")) assertEquals(sent, sent, DesktopWords.caption(sent, keys))
    // Turkish capitals for its words, English ones for the English it keeps (SHIFT, never SHİFT).
    L10n.use(L10n.parse("tr", JSONObject(mapOf("Space" to "Boşluk", "Shift (key label)" to "Shift", "Mouse (stick mode)" to "Fare",
      "Tap {0} (stick press)" to "Dokun: {0}")).toString()))
    assertEquals("SHIFT", DesktopWords.caption("Shift", keys))
    assertEquals("BOŞLUK", DesktopWords.caption("Space", keys))
    assertEquals("FARE · DOKUN: INSERT", DesktopWords.caption("Mouse · Tap Insert", keys))
    L10n.use(L10n.ENGLISH)
    assertEquals("Mouse · Tap Q", DesktopWords.caption("Mouse · Tap Q", keys))
  }

  @Test fun aDesktopViewsCaptionsAreTranslatedAndAGamesStayAsSent() {
    L10n.use(germanKeys())
    val captions = """{"face.south":"Space","stick.right":"Mouse · Tap Q","shoulder.left":"Q","dpad":"Arrows"}"""
    val desk = DesktopWords.localized(JSONObject("""{"kind":"gamepad","desktop":true,"captions":$captions}"""), keys)
    val shown = desk.view.getJSONObject("captions")
    assertEquals("LEERTASTE", shown.getString("face.south"))
    assertEquals("MAUS · TIPPE Q", shown.getString("stick.right"))
    assertEquals("Q", shown.getString("shoulder.left"))
    assertEquals("PFEILTASTEN", shown.getString("dpad"))
    val game = DesktopWords.localized(JSONObject("""{"kind":"gamepad","captions":$captions}"""), keys)
    assertEquals(JSONObject(captions).toString(), game.view.getJSONObject("captions").toString())
    L10n.use(L10n.ENGLISH)
    val english = DesktopWords.localized(JSONObject("""{"kind":"gamepad","desktop":true,"captions":$captions}"""), keys)
    assertEquals(JSONObject(captions).toString(), english.view.getJSONObject("captions").toString())
  }

  /** What the desktop's built-in presets print beside the controls (presetCaptions in its
   *  web/preset-model.mjs; scripts/desktop_words checks the list covers every word of them). */
  private val builtInCaptions = listOf(
    mapOf("face.south" to "Space", "face.east" to "Enter", "face.west" to "Ctrl", "face.north" to "Alt", "shoulder.left" to "Q",
      "shoulder.right" to "E", "menu.select" to "Esc", "menu.start" to "Enter", "dpad" to "Arrows", "stick.left" to "Arrows"),
    mapOf("face.south" to "Space", "face.east" to "E", "face.west" to "R", "face.north" to "F", "shoulder.left" to "Q",
      "shoulder.right" to "Shift", "trigger.left" to "R-click", "trigger.right" to "Click", "menu.select" to "Tab", "menu.start" to "Esc",
      "dpad" to "WASD", "stick.left" to "WASD", "stick.right" to "Mouse"),
    mapOf("face.south" to "Z", "face.east" to "X", "face.west" to "A", "face.north" to "S", "shoulder.left" to "Q", "shoulder.right" to "W",
      "menu.select" to "Shift", "menu.start" to "Enter", "dpad" to "Arrows", "stick.left" to "Arrows"),
    // A person's own: a stick that scrolls and a tap that presses a key, on either stick.
    mapOf("stick.left" to "Scroll · Tap Space", "stick.right" to "Mouse · Tap Q · 2× Esc"),
    mapOf("stick.left" to "Mouse · Tap Q · 2× Esc", "stick.right" to "Scroll · Tap Space"))

  @Test fun theBuiltInPresetsCaptionsFromTheShippedFiles() {
    val (shipped, words, templates) = shipped()
    for (word in listOf("Arrows", "Click", "Ctrl", "Enter", "Esc", "Mouse", "R-click", "Scroll", "Shift", "Space", "Tab")) assertNotNull(word, words[word])
    assertNotNull(templates["Tap {0}"])
    fun catalog(tag: String) = L10n.parse(tag, File(resources, "cp-$tag.json").readText())
    L10n.use(catalog("de"))
    assertEquals("LEERTASTE", DesktopWords.caption("Space", shipped))
    assertEquals("STRG", DesktopWords.caption("Ctrl", shipped))
    assertEquals("MAUS · TIPPE Q", DesktopWords.caption("Mouse · Tap Q", shipped))
    assertEquals("Alt", DesktopWords.caption("Alt", shipped))
    L10n.use(catalog("fr"))
    assertEquals("FLÈCHES", DesktopWords.caption("Arrows", shipped))
    assertEquals("SOURIS · TOUCHE Q", DesktopWords.caption("Mouse · Tap Q", shipped))
    assertEquals("ÉCHAP", DesktopWords.caption("Esc", shipped))
    assertEquals("ENTRÉE", DesktopWords.caption("Enter", shipped))
    // In the register of the language's own instructions, the key first where its "Press {0}" puts it first.
    L10n.use(catalog("ja"))
    assertEquals("マウス · Qをタップ", DesktopWords.caption("Mouse · Tap Q", shipped))
    L10n.use(catalog("hi"))
    assertEquals("स्पेस टैप करें", DesktopWords.caption("Tap Space", shipped))
    L10n.use(catalog("tr"))
    assertEquals("SHIFT", DesktopWords.caption("Shift", shipped))
    assertEquals("KAYDIR", DesktopWords.caption("Scroll", shipped))
  }

  /** Every language's captions stay readable where ControllerPad prints them: at its size for the
   *  place (16 under a face button and in the taller slots, 10 under SELECT and START, else 14),
   *  squeezed to no less than three fifths of their width, on the built-in controllers' caption
   *  places. Widths: a wide character is an em; a non-spacing or enclosing mark (a virama, a vowel
   *  sign above or below its letter) or a format character nothing; anything else 0.6, spacing vowel
   *  signs included. */
  private val none = setOf(Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT).map { it.toInt() }
  /** A word's width in ems, estimated: marks take none, wide scripts a whole em, the rest three fifths. */
  private fun width(s: String) = s.codePoints().toArray().sumOf { if (Character.getType(it) in none) 0.0 else if (wide(it)) 1.0 else .6 }.toFloat()
  /** Printed words' ink by the same estimate, capitals 0.72 of the size tall. */
  private val estimate = InkMeasure { text, _, size, tracking -> P(width(text) * size + tracking * (text.length - 1).coerceAtLeast(0), size * .72f) }

  @Test fun everyLanguagesCaptionsStayReadable() {
    val (shipped, _, _) = shipped()
    val fit = ScreenFit.fitting(844f, 390f, 450f)
    val places = listOf("full" to PadLayout.Triggers.INNER, "full" to PadLayout.Triggers.STACKED, "stick" to PadLayout.Triggers.INNER,
      "two" to PadLayout.Triggers.STACKED).map { (named, triggers) ->
      val built = PadLayout.make(named == "full", named == "two", named == "stick", triggers, fit)
      built to GamepadParts.captionBoxes(GamepadParts.fromBuiltIn(built.builtInParts(), GamepadParts.NAMED_PARTS.getValue(named), built.partsScreen()))
    }
    val problems = sortedSetOf<String>(); var measured = 0
    for (file in catalogs()) {
      val tag = file.name.removePrefix("cp-").removeSuffix(".json")
      L10n.use(L10n.parse(tag, file.readText()))
      for (captions in builtInCaptions) for ((id, sent) in captions) for ((layout, boxes) in places) {
        val box = boxes[id] ?: continue
        val word = DesktopWords.caption(sent, shipped).uppercase()
        // A stick's caption: the clear stretch beside its stick, one line or two, never under the printed names' size.
        if (id.startsWith("stick.")) {
          for (line in layout.stickCaption(id, word, { s, size -> width(s) * size }, estimate)) {
            measured++
            if (width(line.text) * line.size > line.room / .98 || line.size < layout.captionFloor - .01f) problems += "$tag $id: ${line.text} at ${line.size} in ${line.room.toInt()}"
          }
          continue
        }
        val size = if (id.startsWith("face.") || box.h >= 18) 16.0 else if (box.h <= 12) 10.0 else 14.0
        measured++
        if (box.w / (width(word) * size) < .6) problems += "$tag $id: $word"
      }
    }
    assertTrue(measured > 1000)
    assertTrue(problems.joinToString("\n"), problems.isEmpty())
  }

  /** No caption is printed over a printed name (SELECT, MENU, START, L3, R3, the shoulders', the
   *  brand), a key, a button, a well or another caption, and a stick's stays on the body: the built-in
   *  presets and a person's own long captions, in the languages with the longest words and in Arabic,
   *  on the large and the small phone, with L2 and R2 inside and on top (widths by the estimate). */
  @Test fun captionsKeepClearOfThePrintedNamesKeysAndEachOther() {
    val (shipped, _, _) = shipped()
    val problems = sortedSetOf<String>(); var checked = 0
    for (tag in listOf("en", "fi", "fr", "fr-CA", "de", "ru", "ml", "ja", "ar")) {
      L10n.use(if (tag == "en") L10n.ENGLISH else L10n.parse(tag, File(resources, "cp-$tag.json").readText()))
      for ((screen, fit) in listOf("large" to ScreenFit.fitting(844f, 390f, 450f), "small" to ScreenFit.fitting(667f, 375f, 450f)))
      for (triggers in listOf(PadLayout.Triggers.INNER, PadLayout.Triggers.STACKED))
      for (named in listOf("full", "stick", "two", "classic")) {
        val layout = PadLayout.make(named == "full", named == "two", named == "stick", triggers, fit)
        val outline = layout.bodyOutline(); val boxes = layout.captionBoxes()
        for (captions in builtInCaptions) {
          val drawn = mutableListOf<Pair<String, DesignRect>>()
          for ((id, sent) in captions.toSortedMap()) {
            val box = boxes[id] ?: continue
            val word = DesktopWords.caption(sent, shipped).uppercase()
            if (id.startsWith("stick.")) {
              for (line in layout.stickCaption(id, word, { s, size -> width(s) * size }, estimate)) {
                val w = min(width(line.text) * line.size, line.room); val h = line.size * .72f
                val r = DesignRect(line.center.x - w / 2, line.center.y - h / 2, line.center.x + w / 2, line.center.y + h / 2)
                drawn += id to r
                if (listOf(P(r.left, r.top), P(r.right, r.top), P(r.left, r.bottom), P(r.right, r.bottom)).any { !bodySpanHolds(outline, it) })
                  problems += "$tag $screen $named $triggers $id '${line.text}' leaves the body"
              }
            } else {
              val size = if (id.startsWith("face.") || box.height() >= 18) 16f else if (box.height() <= 12) 10f else 14f
              val w = min(width(word) * size, box.width()); val h = min(size * .72f, box.height())
              val x = layout.captionCenterX(id, box, w, h, estimate)
              drawn += id to DesignRect(x - w / 2, box.centerY() - h / 2, x + w / 2, box.centerY() + h / 2)
            }
          }
          drawn.forEachIndexed { i, (id, ink) ->
            checked++
            // Touching (half a unit) is not overlapping: L2's and R2's captions sit against their wells by design.
            val r = DesignRect(ink.left + .5f, ink.top + .5f, ink.right - .5f, ink.bottom - .5f)
            for (shape in layout.printedShapes(id, estimate, dish = !id.startsWith("face."), captions = false)) if (shape.meets(r))
              problems += "$tag $screen $named $triggers $id at $r meets $shape"
            for ((other, o) in drawn.drop(i + 1)) if (other != id && o.left < r.right && r.left < o.right && o.top < r.bottom && r.top < o.bottom)
              problems += "$tag $screen $named $triggers $id meets the caption of $other"
          }
        }
      }
    }
    assertTrue(checked > 3000)
    assertTrue(problems.take(80).joinToString("\n"), problems.isEmpty())
  }

  private fun bodySpanHolds(outline: List<P>, p: P) = bodySpan(outline, p.x, p.y, p.y, 0f) != null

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
