package controller.plus

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The app's own words in a language, while what a computer, a report or a game reads stays English. */
class L10nTextTest {
  @After fun english() = L10n.use(L10n.ENGLISH)

  @Test fun aStatusShowsTranslatedAndKeepsItsEnglishText() {
    L10n.use(L10n.parse("de", """{"Motion sensors are not available. Use {0} and drag the aim glass, or turn Stick on in Settings.":"Keine Bewegungssensoren. Nutze {0} und ziehe das Zielglas.","Cross":"Kreuz"}"""))
    val status = StatusCatalog.of("M3", mainKey = "Cross")
    assertEquals("Motion sensors are not available. Use Cross and drag the aim glass, or turn Stick on in Settings.", status.text)
    assertEquals("Keine Bewegungssensoren. Nutze Kreuz und ziehe das Zielglas.", status.shown)
    assertEquals("A letter is never looked up", "Keine Bewegungssensoren. Nutze A und ziehe das Zielglas.", StatusCatalog.of("M3", mainKey = "A").shown)
  }

  @Test fun aRewrittenStatusKeepsTranslatingWithItsNewValue() {
    L10n.use(L10n.parse("de", """{"{0} is far away.":"{0} ist weit weg."}"""))
    val status = AppStatus.app("X1", "Your computer is far away.", "warning").rewritten({ it.replace("Your computer", "{0}") }, listOf("Studio"))
    assertEquals("Studio is far away.", status.text)
    assertEquals("Studio ist weit weg.", status.shown)
  }

  @Test fun updatePromptHasASentenceForANamedGameAndForNone() {
    L10n.use(L10n.parse("de", """{"This game needs a newer Controller+. You have {0}.":"Dieses Spiel braucht ein neueres Controller+. Du hast {0}.","{0} needs Controller+ {1} or newer. You have {2}.":"{0} braucht Controller+ {1} oder neuer. Du hast {2}."}"""))
    assertEquals("Dieses Spiel braucht ein neueres Controller+. Du hast 0.1.8.", UpdatePrompt.message(null, null, "0.1.8"))
    assertEquals("Future Game braucht Controller+ 9.9.9 oder neuer. Du hast 0.1.8.", UpdatePrompt.message("Future Game", "9.9.9", "0.1.8"))
  }

  @Test fun keyNamesTranslateButLettersStayLetters() {
    L10n.use(L10n.parse("de", """{"Cross":"Kreuz","Button {0}":"Taste {0}","OK":"Bestätigen"}"""))
    assertEquals("Kreuz", FaceLegend.shape(FaceShape.CROSS).spokenName)
    assertEquals("Taste A", FaceLegend.text("A").spokenName)
    assertEquals("Cross", FaceLegend.shape(FaceShape.CROSS).name)
    assertEquals("Bestätigen", LCDKey.menu(MenuKeyIcon.CONFIRM).name)
    assertEquals("Kreuz", FaceButtonLabels.shownKey("Cross"))
    assertEquals("A", FaceButtonLabels.shownKey("A"))
  }

  @Test fun practiceWordsUseTheLanguageAndAsciiScores() {
    L10n.use(L10n.parse("de", """{"BEST {0}":"Rekord {0}","GEM RUSH":"Edelsteinjagd"}"""))
    assertEquals("REKORD 321", practiceWord("BEST {0}", 321))
    assertEquals("EDELSTEINJAGD", practiceWord("GEM RUSH", 0))
  }

  @Test fun remoteArrowsStayOnTheSideToTurn() {
    L10n.use(L10n.parse("ar", """{"TURN, OR TAP CENTER":"استدر أو اضغط توسيط"}"""))
    assertEquals("← استدر أو اضغط توسيط", RemoteCentreFeedback.Cue.LEFT.shown)
    assertEquals("استدر أو اضغط توسيط →", RemoteCentreFeedback.Cue.RIGHT.shown)
    assertEquals("Its English text is unchanged", "← TURN, OR TAP CENTER", RemoteCentreFeedback.Cue.LEFT.text)
  }

  @Test fun connectionLightKeepsItsEnglishMeaning() {
    L10n.use(L10n.parse("de", """{"Connection lost":"Verbindung verloren"}"""))
    assertEquals("Connection lost", ConnectionIndicator.Light.LOST.meaning)
    assertEquals("Verbindung verloren", ConnectionIndicator.Light.LOST.shown)
  }
}
