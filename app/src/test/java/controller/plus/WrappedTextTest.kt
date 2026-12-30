package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Key captions shrink before a word is ever split: "Delete", never "Delet" over "e". */
class WrappedTextTest {
  private val measure = { word: String, size: Float -> word.length * size * .6f }

  /** The home's detail line (Kaan, 18 Dec 2026): whole when it fits, else two even lines. */
  @Test fun theHomesDetailIsWholeOrTwoEvenLines() {
    val measure = { line: String -> line.length * 10f }
    assertEquals(listOf("ON YOUR GAME OR COMPUTER"), TwoLines.split("on your game or computer".uppercase(), 300f, measure))
    assertEquals(listOf("ON YOUR GAME", "OR COMPUTER"), TwoLines.split("ON YOUR GAME OR COMPUTER", 200f, measure))
    assertEquals(listOf("WAITING"), TwoLines.split("WAITING", 20f, measure))
    assertEquals(emptyList<String>(), TwoLines.split("  ", 20f, measure))
  }
  @Test fun aWordThatAlmostFitsShrinksInsteadOfSplitting() {
    // Five letters fit at the starting size, six do not; two lines of room, as on a key.
    for ((word, width) in listOf("Delete" to 85f, "MICROPHONE" to 150f, "Microphone" to 150f)) {
      val fit = WrappedText.fit(word, width, 64f, 26f, maxLines = 2, breakLongWords = true, measure = measure)
      assertEquals("$word must stay whole", listOf(word), fit.lines)
      assertEquals("$word must not be squeezed", 1f, fit.scaleX, .001f)
      assertTrue("$word must fit its key", measure(word, fit.size) <= width)
      assertTrue("$word must stay readable", fit.size >= 26f * .6f)
    }
  }

  /** A display's largest word starts bigger than it used to: a long one goes down to the size it always had
   *  before its letters are made narrower. */
  @Test fun aLongWordKeepsItsLettersDownToTheSizeItAlwaysHad() {
    val word = "MMMMWWWWMMMMWWWWMMMMWWWW"
    val before = WrappedText.fit(word, 300f, 34f, 34f, maxLines = 1, measure = measure)
    val narrow = WrappedText.fit(word, 300f, 60f, 48f, maxLines = 1, measure = measure)
    val kept = WrappedText.fit(word, 300f, 60f, 48f, maxLines = 1, least = 34f * .6f, measure = measure)
    assertTrue("a bigger start alone squeezes more", narrow.scaleX < before.scaleX - .01f)
    assertTrue("${kept.scaleX} against ${before.scaleX}", kept.scaleX >= before.scaleX - .01f)
    assertEquals("a word that fits keeps the bigger size", 48f, WrappedText.fit("MOON", 300f, 60f, 48f, maxLines = 1, least = 20f, measure = measure).size, .001f)
  }

  @Test fun twoWordsStillWrapBetweenWords() {
    val fit = WrappedText.fit("VOLUME DOWN", 85f, 64f, 20f, maxLines = 2, breakLongWords = true, measure = measure)
    assertEquals(listOf("VOLUME", "DOWN"), fit.lines)
    assertEquals(20f, fit.size, .001f)
  }

  @Test fun aWordFarTooLongForItsRoomIsStillSplitRatherThanLost() {
    val word = "MMMMWWWWMMMMWWWWMMMMWWWW"
    val fit = WrappedText.fit(word, 100f, 400f, 78f, breakLongWords = true, measure = measure)
    assertTrue(fit.lines.size > 1)
    assertEquals(word, fit.lines.joinToString(""))
    assertEquals(1f, fit.scaleX, .001f)
  }
}
