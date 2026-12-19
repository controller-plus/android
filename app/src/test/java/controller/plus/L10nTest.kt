package controller.plus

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
    assertFalse(coverage.coversAll(listOf("Сканировать")))
    assertFalse(coverage.coversAll(listOf("扫描")))
    assertFalse(L10n.parse("ru", """{"Back":"Назад"}""", coverage).pixelSafe)
    assertTrue(L10n.parse("de", """{"Back":"Zurück {0}"}""", coverage).let { it.pixelSafe || !coverage.covers('ü'.code) })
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
}
