package controller.plus

import java.io.File
import java.text.Bidi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every line of the app in Arabic, Persian, Hebrew and Urdu, laid out by the bidirectional algorithm. */
class RightToLeftTextTest {
  @After fun english() = L10n.use(L10n.ENGLISH)

  private val tags = listOf("ar", "fa", "he", "ur")
  private fun use(tag: String) = L10n.use(L10n.parse(tag, File("src/main/assets/Localization/cp-$tag.json").readText()))
  private fun hasItsLetters(s: String) = s.any { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }
  private fun lines() = L10n.catalog.entries.values.flatMap { it.split("\n") }

  @Test fun theAppsNameKeepsItsPlusBehindIt() {
    for (tag in tags) {
      use(tag)
      var seen = 0
      for (text in lines()) for (m in Regex("controller\\+", RegexOption.IGNORE_CASE).findAll(text)) {
        val shown = L10n.line(text); val plus = m.range.last + shown.length - text.length
        val bidi = Bidi(shown, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
        assertEquals("+ in $tag: $text", '+', shown[plus])
        assertEquals("+Controller in $tag: $text", bidi.getLevelAt(plus - 1), bidi.getLevelAt(plus))
        assertEquals("Latin runs left to right: $text", 0, bidi.getLevelAt(plus) % 2)
        seen++
      }
      assertTrue("$tag names the app $seen times", seen > 100)
    }
  }

  @Test fun aSentenceThatBeginsWithALatinWordStillReadsRightToLeft() {
    for (tag in tags) {
      use(tag)
      var settled = 0
      for (text in lines()) {
        if (!hasItsLetters(text) || text.trimStart().startsWith(Char(0x200E))) continue
        val shown = L10n.line(text)
        if (shown != text) settled++
        // A filled value is isolated and takes no part in it.
        val bidi = Bidi(shown.replace(Regex("\\{\\d+\\}"), "-"), Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
        assertFalse("$tag: $text", bidi.baseIsLeftToRight())
      }
      assertTrue("$tag has such sentences: $settled", settled > 10)
    }
  }

  @Test fun theSecondLineOfAWrappedSentenceReadsTheSameWay() {
    use("ar")
    val wrapped = "Mac \u0623\u0648 Windows"
    assertEquals(Char(0x200F) + wrapped, L10n.line(wrapped))
    assertEquals("A route has no direction of its own", "3 MS \u00b7 WI-FI", L10n.line("3 MS \u00b7 WI-FI"))
  }

  @Test fun otherLanguagesAreLeftAlone() {
    for (words in listOf("Get Controller+ at controller.plus/downloads", "Mira \u0645\u064a\u0631\u0627")) assertEquals(words, L10n.line(words))
    L10n.use(L10n.parse("de", """{"Quit Controller+":"Controller+ beenden"}"""))
    assertEquals("Controller+ beenden", tr("Quit Controller+"))
    assertEquals("Controller+ beenden", L10n.line(tr("Quit Controller+")))
  }
}
