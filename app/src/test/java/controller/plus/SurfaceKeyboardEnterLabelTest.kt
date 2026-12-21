package controller.plus

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

/** The big Enter key of the keyboard that types on a computer speaks the player's language, as on iOS;
 *  a game's keyboard keeps the game's own submit label. */
class SurfaceKeyboardEnterLabelTest {
  @After fun english() = L10n.use(L10n.ENGLISH)

  private fun shipped(tag: String) = File("src/main/assets/Localization/cp-$tag.json").readText()
  /** The computer keyboard part as the desktop app sends it: typing goes out live, SEND is its fallback label. */
  private val computerKeyboard = JSONObject().put("type", "keyboard").put("input", JSONObject().put("event", "keyboard-input"))
    .put("submit", JSONObject().put("event", "type-text").put("label", "SEND"))

  @Test fun englishReadsEnter() {
    assertEquals("ENTER", SurfaceKeyboard.enterLabel(computerKeyboard))
  }

  @Test fun theComputerKeyboardsEnterIsTheLanguagesOwnWord() {
    for (tag in listOf("ru", "ar", "zh-Hant", "es-419")) {
      L10n.use(L10n.parse(tag, shipped(tag)))
      val word = JSONObject(shipped(tag)).getString("ENTER")
      assertNotEquals("$tag translates ENTER", "ENTER", word)
      assertEquals(tag, word, SurfaceKeyboard.enterLabel(computerKeyboard))
    }
  }

  @Test fun aGamesOwnSubmitLabelStillWins() {
    L10n.use(L10n.parse("ru", shipped("ru")))
    val game = JSONObject().put("type", "keyboard").put("submit", JSONObject().put("event", "submit").put("label", "GO"))
    assertEquals("GO", SurfaceKeyboard.enterLabel(game))
  }
}
