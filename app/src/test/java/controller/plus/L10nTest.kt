package controller.plus

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The app's language: matching the player's locales, catalogs, placeholders, direction and safety. */
class L10nTest {
  @After fun english() = L10n.use(L10n.ENGLISH)

  private fun resolve(vararg tags: String, have: Set<String> = LocaleMatch.TAGS.toSet()) = LocaleMatch.resolve(tags.toList()) { it in have }

  @Test fun englishPassesThroughAndFillsPlaceholders() {
    assertEquals("Scan QR code", tr("Scan QR code"))
    assertEquals("Forgot Studio Mac", tr("Forgot {0}", "Studio Mac"))
    assertEquals("One large A, or A and B under your thumb.", tr("One large {0}, or {0} and {1} under your thumb.", "A", "B"))
    assertEquals("3 days", tr("{0} days", 3))
    // A value is never read as a template: braces in a name stay as typed.
    assertEquals("Forgot {1}", tr("Forgot {0}", "{1}"))
  }

  /** Whole sentences in the app's code stand in the language files, so no menu line reaches a reader in
   *  English by mistake. The connection log is English in every language, for our support. */
  @Test fun everySentenceOfTheAppHasTranslations() {
    val keys = JSONObject(File("src/main/assets/Localization/cp-fr.json").readText()).keys().asSequence().toSet()
    val log = setOf("ControllerSession.kt", "PeerLink.kt")
    val literal = Regex("\"((?:[^\"\\\\\n]|\\\\.)*)\""); val sentence = Regex("^[A-Z].*\\s.*[.?]$", RegexOption.DOT_MATCHES_ALL)
    val missing = File("src/main/java").walk().filter { it.extension == "kt" && it.name !in log }.flatMap { file ->
      file.readLines().filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") }
        .flatMap { line -> literal.findAll(line).map { it.groupValues[1] }.filter { "$" !in it } }
        .map { it.replace("\\n", "\n").replace("\\\"", "\"").replace("\\'", "'") }
        .filter { sentence.matches(it) && it !in keys }.map { "${file.name}: $it" }
    }.toList()
    assertEquals(missing.joinToString("\n"), 0, missing.size)
  }

  @Test fun everyEnglishRegionIsEnglish() {
    for (tag in listOf("en", "en-US", "en-GB", "en-AU", "en-IN", "en-CA", "en_NZ", "en-US-u-nu-arab")) assertEquals(tag, "en", resolve(tag, "de"))
  }

  @Test fun regionalLanguagesPickTheirOwnCatalog() {
    val cases = mapOf(
      "zh-CN" to "zh-Hans", "zh" to "zh-Hans", "zh-Hans-SG" to "zh-Hans", "zh-SG" to "zh-Hans",
      "zh-TW" to "zh-Hant", "zh-Hant" to "zh-Hant", "zh-Hant-TW" to "zh-Hant",
      "zh-HK" to "zh-Hant-HK", "zh-Hant-HK" to "zh-Hant-HK", "zh-MO" to "zh-Hant-HK", "zh-Hans-HK" to "zh-Hans",
      "yue" to "zh-Hant-HK", "yue-HK" to "zh-Hant-HK", "yue-Hant-HK" to "zh-Hant-HK", "yue-Hans" to "zh-Hans", "yue-Hans-CN" to "zh-Hans",
      "es-MX" to "es-419", "es-US" to "es-419", "es-419" to "es-419", "es-AR" to "es-419", "es-CO" to "es-419",
      "es-ES" to "es", "es" to "es", "pt-BR" to "pt-BR", "pt" to "pt-BR", "pt-PT" to "pt-PT", "pt-AO" to "pt-PT",
      "fr-CA" to "fr-CA", "fr-FR" to "fr", "fr-BE" to "fr", "nb-NO" to "nb", "no" to "nb", "nn-NO" to "nb",
      "id-ID" to "id", "in-ID" to "id", "he-IL" to "he", "iw-IL" to "he", "fil-PH" to "fil", "tl" to "fil",
      "sr" to "sr", "sr-Cyrl-RS" to "sr", "sr-Latn-RS" to "sr", "az-Latn-AZ" to "az", "uz-UZ" to "uz", "pa-IN" to "pa",
      "ar-EG" to "ar", "fa-IR" to "fa", "ur-PK" to "ur", "de-AT" to "de", "ja-JP" to "ja", "ko-KR" to "ko", "pt_BR" to "pt-BR")
    for ((tag, want) in cases) assertEquals(tag, want, resolve(tag))
  }

  @Test fun unsupportedPreferencesFallThroughInOrder() {
    assertEquals("de", resolve("yo-NG", "de-DE", "fr-FR"))
    // Another script of a language shipped in one script is not a match.
    assertEquals("ru", resolve("az-Cyrl-AZ", "ru-RU"))
    assertEquals("en", resolve("pa-Arab-PK", "en-GB", "de"))
    assertEquals("en", resolve("xx", "yy"))
    assertEquals("en", resolve())
    // English in the list stops the search, even with a later language shipped.
    assertEquals("en", resolve("sw-TZ", "en-US", "de", have = setOf("de")))
  }

  @Test fun aMissingCatalogTriesTheSameLanguageThenTheNextPreference() {
    assertEquals("pt-BR", resolve("pt-PT", have = setOf("pt-BR")))
    assertEquals("zh-Hant", resolve("zh-HK", have = setOf("zh-Hant", "zh-Hans")))
    assertEquals("zh-Hant", resolve("yue-HK", have = setOf("zh-Hant", "zh-Hans")))
    assertEquals("de", resolve("yue-Hans", "de", have = setOf("zh-Hant-HK", "de")))
    assertEquals("es", resolve("es-MX", have = setOf("es")))
    assertEquals("de", resolve("ja", "de", have = setOf("de")))
    assertEquals("en", resolve("ja", have = emptySet()))
  }

  @Test fun catalogTranslatesAndFallsBackPerMessage() {
    L10n.use(L10n.parse("de", """{"Scan QR code":"QR-Code scannen","Forgot {0}":"{0} vergessen","Back":5,"Close":"","Today":"Heute {1}"}"""))
    assertEquals("QR-Code scannen", tr("Scan QR code"))
    assertEquals("Studio Mac vergessen", tr("Forgot {0}", "Studio Mac"))
    // Not text, blank, or carrying other placeholders: English for that message only.
    assertEquals("Back", tr("Back")); assertEquals("Close", tr("Close")); assertEquals("Today", tr("Today"))
    assertEquals("Not in the catalog", tr("Not in the catalog"))
    // A capitalised source label finds its mixed-case original, in the language's capitals.
    assertEquals("QR-CODE SCANNEN", tr("SCAN QR CODE"))
  }

  @Test fun placeholdersMayBeReordered() {
    L10n.use(L10n.parse("ja", """{"Adds a thumbstick beside {0} and {1}.":"{1}と{0}の横にスティック"}"""))
    assertEquals("BとAの横にスティック", tr("Adds a thumbstick beside {0} and {1}.", "A", "B"))
  }

  @Test fun rightToLeftIsolatesValuesAndKeepsTheirDigits() {
    L10n.use(L10n.parse("ar", """{"Forgot {0}":"تم نسيان {0}","{0} days":"{0} أيام"}"""))
    assertTrue(L10n.rtl)
    assertEquals("تم نسيان ⁨Studio Mac 2⁩", tr("Forgot {0}", "Studio Mac 2"))
    // Values keep ASCII digits; nothing rewrites them.
    assertEquals("⁨12⁩ أيام", tr("{0} days", 12))
    for (tag in listOf("ar", "he", "fa", "ur", "iw")) assertTrue(tag, LocaleMatch.rtl(tag))
    for (tag in listOf("en", "de", "zh-Hant-HK", "hi", "ja")) assertFalse(tag, LocaleMatch.rtl(tag))
  }

  @Test fun capitalsFollowTheLanguage() {
    L10n.use(L10n.parse("tr", "{}"))
    assertEquals("İPTAL", L10n.upper("iptal"))
    L10n.use(L10n.ENGLISH)
    assertEquals("IPTAL", L10n.upper("iptal"))
  }

  private fun shippedTurkish() = L10n.parse("tr", File("src/main/assets/Localization/cp-tr.json").readText())

  @Test fun capitalsKeepEnglishNamesAndAddressesInEnglishCapitals() {
    val tr = java.util.Locale.forLanguageTag("tr")
    assertEquals("WINDOWS'TA CLASSIC GÖRÜNÜM", L10n.capitals("Windows'ta Classic görünüm", tr, listOf("Classic", "Windows")))
    // A name counts only as a whole word.
    assertEquals("CLASSİCAL", L10n.capitals("Classical", tr, listOf("Classic")))
    // Web and mail addresses stay as English capitals; the words around them do not.
    assertEquals("CONTROLLER.PLUS/PRIVACY ADRESİNE GİT, HELLO@CONTROLLER.PLUS",
      L10n.capitals("controller.plus/privacy adresine git, hello@controller.plus", tr, emptyList()))
    // In the app: the shipped Turkish keeps its names and the finishes' English names.
    L10n.use(shippedTurkish())
    assertEquals("WINDOWS VEYA LINUX İÇİN", L10n.upper("Windows veya Linux için"))
    assertEquals("INDIGO SEÇİLDİ", L10n.upper("Indigo seçildi"))
    assertEquals("WI-FI AÇIK", L10n.upper("Wi-Fi açık"))
    L10n.use(L10n.ENGLISH)
    assertEquals("INDIGO", L10n.upper("Indigo"))
  }

  @Test fun theNamesALanguageKeepsComeFromItsOwnCatalog() {
    val kept = shippedTurkish().keptNames
    for (name in listOf("Windows", "Linux", "Wi-Fi", "iPhone", "iPad", "Android")) assertTrue(name, name in kept)
    // Only names with an i, whose Turkish capitals differ; never a name the translation changes.
    assertFalse("Mac" in kept)
    assertTrue(kept.all { it.uppercase(java.util.Locale.forLanguageTag("tr")) != it.uppercase(java.util.Locale.ROOT) })
    // A language whose capital of i is I keeps nothing: its capitals are English ones.
    assertTrue(L10n.parse("de", File("src/main/assets/Localization/cp-de.json").readText()).keptNames.isEmpty())
    assertTrue(L10n.ENGLISH.keptNames.isEmpty())
  }

  @Test fun aPageDrawsOnlyTheAppsOwnWordsInTurkishLetterForms() {
    // The contact page: in the pixel face the Turkish 'locl' form dots every small i laid out in
    // Turkish, so English names and addresses are laid out as English, the rest as Turkish.
    val line = "Mac, Windows veya Linux bilgisayarına kur: controller.plus/downloads, sonra hello@controller.plus"
    val names = listOf("Linux", "Windows")
    assertEquals(listOf("Mac, ", " veya ", " bilgisayarına kur: ", ", sonra "), L10n.ownLetterRuns(line, names).map { line.substring(it) })
    assertEquals(listOf("Windows", "Linux", "controller.plus/downloads", "hello@controller.plus"), L10n.englishParts(line, names).map { line.substring(it) })
    // Parts: the app's words, then English as written (a route, the support log), line by line,
    // so what is typed on an empty line takes the app's language.
    val parts = listOf(L10n.Part("Yakındaki sunucu · ", true), L10n.Part("WebRTC · relay\n\nstep 2: ICE", false), L10n.Part("\nWindows hazır", true))
    val page = parts.joinToString("") { it.text }
    assertEquals(listOf("WebRTC · relay", "step 2: ICE", "Windows"), L10n.englishRuns(parts, names).map { page.substring(it) })
    // Only Turkish and Azerbaijani in the pixel face tell them apart; elsewhere nothing changes.
    L10n.use(shippedTurkish()); assertTrue(L10n.marksLetterForms)
    L10n.use(L10n.parse("de", "{}")); assertFalse(L10n.marksLetterForms)
    L10n.use(L10n.ENGLISH); assertFalse(L10n.marksLetterForms)
    assertEquals(page, L10n.pixelPage(parts).toString())
  }

  @Test fun gameSurfacesGetTheAppsWordsInTheLanguagesCapitals() {
    // A game surface paints in English capitals: right for a game's words, wrong for Turkish
    // (bilgisayarında read BILGISAYARINDA). The app's words arrive in Turkish capitals.
    fun root(view: String) = LegacySurface.adapt(JSONObject(view))!!.getJSONObject("surface").getJSONObject("root")
    fun end() = root("""{"kind":"drawing","phase":"end","title":"Sketch"}""")
    L10n.use(shippedTurkish())
    assertEquals("TUR BİTTİ.", end().getString("text"))
    assertEquals("SONUCU BİLGİSAYARINDA GÖR.", end().getString("sub"))
    // The sketch prompt: the app's word in Turkish capitals, the game's word in English ones.
    assertEquals("ÇİZ: KITE", LegacySurface.drawPrompt("kite"))
    assertEquals("ÇİZ: KITE", root("""{"kind":"drawing","phase":"play","artist":true,"prompt":"kite"}""").getJSONArray("children").getJSONObject(0).getString("text"))
    assertEquals("WINDOWS'TA OYNA", L10n.surfaceCapitals("Windows'ta oyna"))
    // A game's tip under its LCD: the app's TIP in Turkish (it was English in every language).
    assertEquals("İPUCU: Hold A to boost", GameSurfacePaint.tipLine("Hold A to boost"))
    // English is left as written.
    L10n.use(L10n.ENGLISH)
    assertEquals("TIP: Hold A to boost", GameSurfacePaint.tipLine("Hold A to boost"))
    assertEquals("", GameSurfacePaint.tipLine(""))
    assertEquals("Round finished.", end().getString("text"))
    assertEquals("Draw: kite", LegacySurface.drawPrompt("kite"))
    assertEquals("Round finished.", L10n.surfaceCapitals("Round finished."))
  }

  @Test fun templatePartsKeepValuesAsWrittenAndJoinToTheSameText() {
    L10n.use(shippedTurkish())
    val parts = UpdatePrompt.parts("Bridge Night", "1.4.0", "1.2.0")
    assertEquals(UpdatePrompt.message("Bridge Night", "1.4.0", "1.2.0"), parts.joinToString("") { it.text })
    assertEquals(listOf("Bridge Night", "1.4.0", "1.2.0"), parts.filterNot { it.own }.map { it.text })
    // A Phrase is the app's own words; a list of parts goes in as it is.
    val nested = L10n.formatParts("{0}\n{1}", arrayOf(Phrase("Ready"), listOf(L10n.Part("Yakındaki sunucu · ", true), L10n.Part("relay", false))))
    assertEquals(tr("{0}\n{1}", Phrase("Ready"), "Yakındaki sunucu · relay"), nested.joinToString("") { it.text })
    assertEquals(listOf("relay"), nested.filterNot { it.own }.map { it.text })
    // Right to left: each value isolated, as in format.
    L10n.use(L10n.parse("ar", """{"Forgot {0}":"نسيت {0}"}"""))
    assertEquals(tr("Forgot {0}", "Studio Mac"), L10n.formatParts("Forgot {0}", arrayOf("Studio Mac")).joinToString("") { it.text })
  }

  @Test fun noticesFromAGameOrComputerKeepEnglishCapitals() {
    val game = StatusCatalog.notice(JSONObject("""{"code":"X42","text":"Hold still, pilot","level":"info"}"""))!!
    assertTrue(game.fromGame); assertTrue(StatusCatalog.lcdFromGame(game))
    val host = StatusCatalog.refusal("room_full", "This lobby is limited to four players")
    assertTrue(StatusCatalog.lcdFromGame(host))
    // The app's own notices, and the app's short readout for a code a game sends, take the language's.
    assertFalse(StatusCatalog.lcdFromGame(StatusCatalog.of("G2")))
    assertFalse(StatusCatalog.lcdFromGame(StatusCatalog.notice(JSONObject("""{"code":"G2","text":"Paused","level":"warning"}"""))!!))
    assertFalse(StatusCatalog.of("N3").fromGame)
  }

  @Test fun aNameTakesTheLanguagesCapitalsOnlyWhenItHoldsALetterEnglishLacks() {
    // The name rule (L10n.nameIsTheLanguages): in Turkish, a name with ı İ ğ Ğ ş Ş takes Turkish
    // capitals; any other name English ones (MINI PC, never MİNİ PC).
    L10n.use(shippedTurkish())
    val turkish = "Kaan adlı kişinin MacBook Pro'su"
    // Alone: a scanned computer's name, a game's label on the player line.
    assertEquals("KAAN ADLI KİŞİNİN MACBOOK PRO'SU", L10n.nameCapitals(turkish))
    assertEquals("MINI PC", L10n.nameCapitals("Mini PC"))
    assertEquals("GAMING RIG", L10n.nameCapitals("Gaming Rig"))
    assertEquals("SILVER TIGER", L10n.nameCapitals("Silver Tiger"))
    // An English name inside a Turkish one keeps English capitals, as in the app's words.
    assertEquals("KAAN'IN IPHONE'U", L10n.nameCapitals("Kaan'ın iPhone'u"))
    // Inside the app's own line.
    fun line(template: String, name: String) = L10n.upper(L10n.formatParts(template, arrayOf(L10n.Name(name))))
    assertEquals("BAĞLANIYOR: KAAN ADLI KİŞİNİN MACBOOK PRO'SU", line("CONNECTING TO {0}", turkish))
    assertEquals("BAĞLANIYOR: MINI PC", line("CONNECTING TO {0}", "Mini PC"))
    assertEquals("UNUTULDU: KAAN ADLI KİŞİNİN MACBOOK PRO'SU", line("Forgot {0}", turkish))
    assertEquals("UNUTULDU: GAMING RIG", line("Forgot {0}", "Gaming Rig"))
    assertEquals("MINI PC BAĞLANTISINI KES", line("Disconnect from {0}", "Mini PC"))
    // The text keeps the name as written.
    assertEquals("Unutuldu: Mini PC", tr("Forgot {0}", L10n.Name("Mini PC")))
    // A page marks a name with such a letter as Turkish, one without as English.
    fun englishOn(name: String): List<String> {
      val parts = L10n.formatParts("Forgot {0}", arrayOf(L10n.Name(name)))
      val page = parts.joinToString("") { it.text }
      return L10n.englishRuns(parts, L10n.englishNames).map { page.substring(it) }
    }
    assertEquals(listOf("Mini PC"), englishOn("Mini PC"))
    assertEquals(emptyList<String>(), englishOn(turkish))
    assertEquals(listOf(true, false), listOf(turkish, "Mini PC").map { L10n.namePart(it).own })
    // A computer's name in the app's notice: the same rule; the notice's English keeps the name.
    fun notice(name: String) = AppStatus.app("L9", "Cannot reach {0}.", args = listOf(L10n.Name(name)))
    assertEquals("Cannot reach Mini PC.", notice("Mini PC").text)
    assertEquals("MINI PC İLE BAĞLANTI KURULAMIYOR.", L10n.upper(StatusCatalog.lcdParts(notice("Mini PC"))))
    assertEquals("KAAN ADLI KİŞİNİN MACBOOK PRO'SU İLE BAĞLANTI KURULAMIYOR.", L10n.upper(StatusCatalog.lcdParts(notice(turkish))))
    assertEquals(notice(turkish).shownLine, notice(turkish).shownLineParts.joinToString("") { it.text })
    // Menus: a computer's row and menu title.
    assertEquals("MINI PC", LCDMenu.Row("Mini PC") {}.apply { titleParts = listOf(L10n.namePart("Mini PC")) }.shownTitle)
    assertEquals("GAMING RIG", LCDMenu("Gaming Rig", emptyList()).apply { titleIsName = true }.shownTitle)
    // A language whose capitals are English ones capitalizes a name as before.
    L10n.use(L10n.parse("de", File("src/main/assets/Localization/cp-de.json").readText()))
    assertEquals("MINI PC", L10n.nameCapitals("Mini PC")); assertTrue(L10n.namePart("Mini PC").own)
    L10n.use(L10n.ENGLISH)
    assertEquals("CONNECTING TO MINI PC", line("CONNECTING TO {0}", "Mini PC"))
  }

  @Test fun thePlayersOwnNameFollowsThePhonesLanguage() {
    // The player's own name is the person's own words, typed on this phone: it takes the phone's
    // language wherever it shows (L10n.playerPart). Common Turkish names have only the dotted i,
    // and ELIF would read as a different letter.
    L10n.use(shippedTurkish())
    // The player line: the Remote shows the player's name, with the player number while playing.
    fun remote(label: String?, name: String) = PlayerLine.remote(label, name, true, "p2").let { (line, isName) -> PlayerLine.capitals(line, isName) }
    assertEquals("ELİF · P2", remote(null, "Elif"))
    assertEquals("EMİR · P2", remote(null, "Emir"))
    // The phone's nickname is English words, never SİLVER TİGER; with no name, the app's word.
    assertEquals("SILVER TIGER · P2", remote(null, "Silver Tiger"))
    assertEquals("PLAYER · P2", remote(null, "Player"))
    assertEquals("OYUNCU · P2", remote(null, ""))
    // A game's label for the player is the game's name for them: the name rule.
    assertEquals("EMIR", remote("Emir", "Elif"))
    assertEquals("ELIF", PlayerLine.capitals("Elif", isName = true))
    // The Settings row, the name editor's page (no English run, so its i draws dotted) and
    // Welcome back.
    fun row(name: String) = LCDMenu.Row(tr("Name"), value = { name }) {}.apply { valueIsPlayerName = true }.shownValue()
    assertEquals("ELİF", row("Elif"))
    assertEquals("SILVER TIGER", row("Silver Tiger"))
    assertEquals(emptyList<IntRange>(), L10n.englishRuns(listOf(L10n.playerPart("Elif")), L10n.englishNames))
    assertEquals(listOf(0..11), L10n.englishRuns(listOf(L10n.playerPart("Silver Tiger")), L10n.englishNames))
    fun welcome(name: String) = L10n.upper(L10n.formatParts("Welcome back, {0}", arrayOf(L10n.playerPart(name))))
    assertEquals("TEKRAR HOŞ GELDİN, ELİF", welcome("Elif"))
    assertEquals("TEKRAR HOŞ GELDİN, SILVER TIGER", welcome("Silver Tiger"))
    // The catalog's English names in it stay English, as in the app's words.
    assertEquals("ELİF'İN IPHONE'U", L10n.playerCapitals("Elif'in iPhone'u"))
    // Names from elsewhere keep the name rule: a computer's name still reads MINI PC.
    assertEquals("MINI PC", L10n.nameCapitals("Mini PC"))
    assertEquals("BAĞLANIYOR: MINI PC", L10n.upper(L10n.formatParts("CONNECTING TO {0}", arrayOf(L10n.Name("Mini PC")))))
    assertEquals("MINI PC", LCDMenu.Row("Mini PC") {}.apply { titleParts = listOf(L10n.namePart("Mini PC")) }.shownTitle)
    // English as before.
    L10n.use(L10n.ENGLISH)
    assertEquals("ELIF · P2", remote(null, "Elif"))
    assertEquals("SILVER TIGER · P2", remote(null, "Silver Tiger"))
    assertEquals("PLAYER · P2", remote(null, ""))
    assertEquals("ELIF", row("Elif"))
    assertEquals("WELCOME BACK, ELIF", welcome("Elif"))
    assertEquals("MINI PC", L10n.nameCapitals("Mini PC"))
  }

  @Test fun azerbaijaniNamesAlsoCountItsSchwa() {
    L10n.use(L10n.parse("az", File("src/main/assets/Localization/cp-az.json").readText()))
    assertEquals("KƏRİMİN NOUTBUKU", L10n.nameCapitals("Kərimin noutbuku"))
    assertEquals("MINI PC", L10n.nameCapitals("Mini PC"))
    assertEquals("KƏRİMİN NOUTBUKU İLƏ BAĞLANTI QURULUR", L10n.upper(L10n.formatParts("CONNECTING TO {0}", arrayOf(L10n.Name("Kərimin noutbuku")))))
    assertEquals("MINI PC İLƏ BAĞLANTI QURULUR", L10n.upper(L10n.formatParts("CONNECTING TO {0}", arrayOf(L10n.Name("Mini PC")))))
  }

  @Test fun whatThePlayerTypesFollowsTheLanguage() {
    L10n.use(shippedTurkish())
    assertEquals("ŞİİR", L10n.typedCapitals("şiir"))
    // Typed inside an English run (a name, the report's details), the run is cut around it.
    assertEquals(listOf(0..4, 6..11), L10n.around(0..11, 5..5))
    assertEquals(listOf(3..11), L10n.around(0..11, 0..2))
    assertEquals(listOf(0..2), L10n.around(0..4, 3..8))
    // The app's keyboard replaces only what a key changed, never half a character.
    assertEquals(5, SurfaceKeyboard.keptPrefix("Hello", "Hellos"))
    assertEquals(4, SurfaceKeyboard.keptPrefix("Hello", "Hell"))
    val smile = String(Character.toChars(0x1F600)); val wink = String(Character.toChars(0x1F609))
    assertEquals(2, SurfaceKeyboard.keptPrefix("ab$smile", "ab$wink"))
    L10n.use(L10n.ENGLISH)
    assertEquals("ŞIIR", L10n.typedCapitals("şiir"))
  }

  @Test fun theReportAsksInTheLanguageAndKeepsItsDetailsEnglish() {
    val c = ProblemContext("Controller+ 1.0 (1)", "16", "Phone", "wifi", "Kaan adlı kişinin MacBook Pro'su", "1.2.3", "Same Wi-Fi", "1", "Gamepad")
    L10n.use(shippedTurkish())
    val parts = ProblemReport.parts(c, null, ConnectionJournal())
    val body = ProblemReport.body(c, null, ConnectionJournal())
    assertEquals(body, parts.joinToString("") { it.text })
    assertTrue(body.startsWith("Ne oldu?\n\nNe olmasını bekliyordun?\n\nHatayı tekrarlamak için:\n1.\n\n" +
      "Mümkünse ekran görüntüsü veya ekran kaydı ekle.\n\n" + ProblemReport.DETAILS + "\nApp: "))
    assertTrue(body.contains("\nConnected to: Kaan adlı kişinin MacBook Pro'su\n"))
    // The questions are the app's words; the details English, but for the computer's name, which
    // holds Turkish letters. A name without them stays English.
    assertTrue(parts.first().own)
    assertEquals(listOf("Kaan adlı kişinin MacBook Pro'su"), parts.drop(1).filter { it.own }.map { it.text })
    assertTrue(ProblemReport.parts(c.copy(target = "Mini PC"), null, ConnectionJournal()).drop(1).none { it.own })
    // English, with the same words as on iPhone.
    L10n.use(L10n.ENGLISH)
    assertTrue(ProblemReport.body(c, null, ConnectionJournal()).startsWith("What happened?\n\nWhat did you expect?\n\nSteps to reproduce:\n1.\n\n" +
      "Please attach screenshots or a screen recording if you can.\n\n--- Details below can be edited or deleted ---\nApp: "))
  }

  @Test fun secretCoverUsesTheLanguagesCapitalsAndKeepsAGamesOwnWords() {
    L10n.use(L10n.parse("tr", """{"Hold to see":"Görmek için basılı tut"}"""))
    fun cover(extra: String) = GameSurfaceModel.normalizeSurface(JSONObject("""{"v":1,"root":{"type":"lcd","text":"x","secret":true$extra}}"""))!!
      .getJSONObject("root").getString("cover")
    assertEquals("GÖRMEK İÇİN BASILI TUT", cover(""))
    assertEquals("Tap to view", cover(""","cover":"Tap to view""""))
  }

  @Test fun brokenCatalogMeansEnglish() {
    L10n.use(L10n.parse("de", "not json"))
    assertEquals("Scan QR code", tr("Scan QR code"))
    assertEquals("de", L10n.tag)
  }

  @Test fun menuIdentityStaysEnglish() {
    L10n.use(L10n.parse("de", """{"Shape":"Form","Menu":"Menü"}"""))
    val row = LCDMenu.Row(tr("Shape"), key = "Shape") {}
    val menu = LCDMenu(tr("Menu"), listOf(row), key = "Menu")
    assertEquals("Form", row.title); assertEquals("Shape", row.key)
    assertEquals("Menü", menu.title); assertEquals("Menu", menu.key)
    // A row with no key of its own (a computer's name) is its own identity, untranslated.
    assertEquals("Studio Mac", LCDMenu.Row("Studio Mac") {}.key)
  }

  @Test fun settingsSentToAComputerStayEnglish() {
    L10n.use(L10n.parse("de", """{"Shape":"Form","On":"An","Off":"Aus","Gamepad":"Gamepad DE"}"""))
    val setting = ControllerSetting("mode", "Shape", "Gamepad or wheel.", listOf("on" to "On", "off" to "Off"), { "on" }) {}
    val report = setting.report()!!
    assertEquals("Shape", report.getString("title"))
    assertEquals("On", report.getJSONArray("options").getJSONArray(0).getString(1))
    assertEquals("On", setting.titleOfValue())
  }

  @Test fun spacelessScriptsBreakBetweenCharactersAndLatinOnlyAtSpaces() {
    val latin = LineBreaks.words("Scan the QR-code now")
    assertEquals(listOf("Scan", "the", "QR-code", "now"), latin.map { it.first }); assertTrue(latin.all { it.second })
    val chinese = LineBreaks.words("扫描二维码")
    assertTrue(chinese.size > 1); assertEquals("扫描二维码", LineBreaks.join(chinese))
    val fit = WrappedText.fit("扫描电脑屏幕上的二维码", 50f, 100f, 10f) { s, size -> s.length * size }
    assertTrue(fit.lines.size > 1); assertEquals(1f, fit.scaleX)
    assertEquals("扫描电脑屏幕上的二维码", fit.lines.joinToString(""))
  }

  @Test fun cuttingTextNeverSplitsACharacter() {
    assertEquals("Te", Graphemes.dropLast("Te😀"))
    assertEquals("ab", Graphemes.dropLast("abé"))
    assertEquals("", Graphemes.dropLast("👍🏽"))
    assertEquals("", Graphemes.dropLast(""))
  }

  @Test fun pixelFaceIsKeptOnlyForLanguagesItSpells() {
    val font = File("src/main/assets/fonts/Silkscreen-Regular.ttf")
    val bold = File("src/main/assets/fonts/Silkscreen-Bold.ttf")
    val coverage = PixelCoverage(PixelCoverage.cmap(font.readBytes()).intersect(PixelCoverage.cmap(bold.readBytes())))
    assertTrue(coverage.coversAll(listOf("SCAN QR CODE · 3 MS", "Scan a new one?")))
    assertTrue(coverage.coversAll(listOf("Сканировать")))
    assertTrue(coverage.coversAll(listOf("扫描")))
    assertTrue(L10n.parse("ru", """{"Back":"Назад"}""", coverage).pixelSafe)
    assertTrue(L10n.parse("de", """{"Back":"Zurück {0}"}""", coverage).let { it.pixelSafe || !coverage.covers('ü'.code) })
    // Symbols English shares (arrows, triangles, stars, the text-style selector) never decide it.
    assertTrue(coverage.coversAll(listOf("▲\uFE0E▼\uFE0E HAREKET   ◀\uFE0E▶\uFE0E DEĞİŞTİR", "★ PRO AL", "MENÜ → PRO AL", "Görmek için basılı tut")))
    val files = File("src/main/assets/Localization").listFiles()!!.filter { it.name.startsWith("cp-") && it.extension == "json" }
    assertEquals(60, files.size)
    for (file in files) {
      val tag = file.nameWithoutExtension.removePrefix("cp-")
      val catalog = L10n.parse(tag, file.readText(), coverage)
      assertTrue(tag, catalog.entries.isNotEmpty() && catalog.pixelSafe)
      assertTrue(tag, coverage.coversAll(catalog.entries.values.map { it.uppercase(catalog.locale) }))
    }
    val incomplete = PixelCoverage(setOf('a'.code))
    assertFalse(incomplete.coversAll(listOf("á")))
    assertFalse(incomplete.coversAll(listOf("Ω")))

  }

  /** The wheel prints a word under each pedal, and a language names both in one script: Tamil and Marathi printed
   *  an English GAS beside their own BRAKE. (The LCD's gauges share the GAS word.) */
  @Test fun theWheelsPedalsAreNamedInOneScript() {
    fun latin(text: String) = text.codePoints().filter { Character.isLetter(it) }
      .allMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.LATIN }
    val catalogs = File("src/main/assets/Localization").listFiles { f -> f.name.startsWith("cp-") && f.name.endsWith(".json") }!!
    assertEquals(60, catalogs.size)
    for (file in catalogs) {
      val table = JSONObject(file.readText())
      val brake = table.getString("BRAKE"); val gas = table.getString("GAS")
      assertEquals("${file.name}: BRAKE $brake, GAS $gas", latin(brake), latin(gas))
    }
    assertFalse(latin("கேஸ்")); assertFalse(latin("गॅस")); assertTrue(latin("ƏYLƏC")); assertTrue(latin("PHANH"))
  }

  @Test fun keyHintsReadFromTheRightInRightToLeft() {
    val ok = LCDKey.menu(MenuKeyIcon.CONFIRM); val back = LCDKey.menu(MenuKeyIcon.BACK)
    val pieces = listOf(LCDPiece.Words("▲︎▼︎ MOVE   "), LCDPiece.Key(ok), LCDPiece.Words("OK   "), LCDPiece.Key(back), LCDPiece.Words("BACK"))
    val mirrored = LCDPiece.mirrored(pieces)
    assertEquals(LCDPiece.Words("BACK"), mirrored[0]); assertEquals(LCDPiece.Key(back), mirrored[1])
    assertEquals(LCDPiece.Words("   "), mirrored[2]); assertEquals(LCDPiece.Words("OK"), mirrored[3]); assertEquals(LCDPiece.Key(ok), mirrored[4])
    assertEquals(LCDPiece.text(pieces).replace(" ", ""), LCDPiece.text(mirrored.reversed()).replace(" ", ""))
  }

  @Test fun androidOffersExactlyTheShippedLanguages() {
    val xml = File("src/main/res/xml/locales_config.xml").readText()
    val listed = Regex("android:name=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.toList()
    assertEquals(61, listed.size)
    assertEquals(LocaleMatch.TAGS.toSet(), listed.toSet())
    assertTrue(File("src/main/AndroidManifest.xml").readText().contains("android:localeConfig=\"@xml/locales_config\""))
  }

  @Test fun aWrappedBoxKeepsItsLastTwoWordsTogether() {
    // The iPhone app's rule, with its test: the scanner's NO COMPUTER YET? box ended on LINUX. alone.
    assertEquals("NO COMPUTER YET? GET THE FREE APP FOR MAC, WINDOWS AND\u00A0LINUX.",
      "NO COMPUTER YET? GET THE FREE APP FOR MAC, WINDOWS AND LINUX.".keepingLastWordsTogether)
    // Every paragraph on its own; two words, one word and a trailing space stay as they are.
    assertEquals("ONE TWO\u00A0THREE\nFOUR FIVE\u00A0SIX", "ONE TWO THREE\nFOUR FIVE SIX".keepingLastWordsTogether)
    assertEquals("TWO WORDS", "TWO WORDS".keepingLastWordsTogether)
    assertEquals("ALONE", "ALONE".keepingLastWordsTogether)
    assertEquals("ENDS WITH A SPACE ", "ENDS WITH A SPACE ".keepingLastWordsTogether)
    // Turkish: ÜCRETSİZ UYGULAMAYI İNDİR. keeps its last pair; a pair longer than a short line stays free.
    assertEquals("ÜCRETSİZ UYGULAMAYI\u00A0İNDİR.", "ÜCRETSİZ UYGULAMAYI İNDİR.".keepingLastWordsTogether)
    assertEquals("BIR IKI UCUNCUKELIME DORDUNCUKELIME", "BIR IKI UCUNCUKELIME DORDUNCUKELIME".keepingLastWordsTogether)
  }
}
