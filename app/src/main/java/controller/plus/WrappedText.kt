package controller.plus

import kotlin.math.*
import java.text.BreakIterator

/** Wrap and shrink without discarding text. A token too long to fit whole may be split. [least] is
 *  a size a text may go down to, below the usual share of its own, before its letters are narrowed. */
internal object WrappedText {
  data class Fit(val lines: List<String>, val size: Float, val scaleX: Float, val lineHeight: Float) {
    val height get() = lines.size * lineHeight
  }
  fun fit(value: String, width: Float, height: Float, size: Float, maxLines: Int = Int.MAX_VALUE,
          breakLongWords: Boolean = false, least: Float? = null,
          measure: (String, Float) -> Float): Fit {
    // Shrinking comes before splitting: a word is only broken across lines when the text
    // cannot fit whole at a readable size. A key reads "Delete", never "Delet" over "e".
    if (breakLongWords) {
      val whole = fit(value, width, height, size, maxLines, false, least, measure)
      if (whole.scaleX >= 1f) return whole
    }
    var text = value.trim()
    val w = max(.01f, width); val h = max(.01f, height)
    if (text.isEmpty()) return Fit(emptyList(), size, 1f, size * 1.2f)
    fun wrap(s: Float, room: Float) = text.split('\n').flatMap { paragraph ->
      val lines = mutableListOf<String>(); var line = ""
      for ((word, spaced) in LineBreaks.words(paragraph)) {
        if (breakLongWords && measure(word, s) > room) {
          if (line.isNotEmpty()) { lines.add(line); line = "" }
          val breaks = BreakIterator.getCharacterInstance().apply { setText(word) }
          var start = breaks.first(); var end = breaks.next()
          while (end != BreakIterator.DONE) {
            val character = word.substring(start,end)
            if (line.isNotEmpty() && measure(line + character,s) > room) { lines.add(line); line = "" }
            line += character; start = end; end = breaks.next()
          }
          continue
        }
        val next = if (line.isEmpty()) word else if (spaced) "$line $word" else line + word
        if (line.isNotEmpty() && measure(next, s) > room) { lines.add(line); line = word } else line = next
      }
      lines.add(line); lines
    }
    val base = min(size, h / 1.2f); val minimum = min(base * if (breakLongWords) .25f else .6f, least ?: base)
    var s = base; var lines: List<String>; var count: Int
    while (true) {
      count = max(1, min(maxLines, floor((h + .000001f) / (s * 1.2f)).toInt()))
      lines = wrap(s, w)
      if ((lines.size <= count && lines.all { measure(it, s) <= w }) || s <= minimum) break
      s = max(minimum, s - base * .05f)
    }
    var scale = 1f
    if (lines.size > count || lines.any { measure(it, s) > w }) {
      var lo = w; var hi = max(w, measure(text.replace(Regex("\\s+"), " "), s))
      if (text.split('\n').size > count) text = text.replace(Regex("\\s+"), " ")
      repeat(36) {
        val mid = (lo + hi) / 2; val trial = wrap(s, mid)
        if (trial.size <= count && trial.all { measure(it, s) <= mid }) hi = mid else lo = mid
      }
      lines = wrap(s, hi + .001f)
      scale = min(1f, w / max(hi, lines.maxOf { measure(it, s) }))
    }
    return Fit(lines, s, scale, s * 1.2f)
  }
}

/** A short line kept whole, or set on two even lines: the break between words that leaves the
 *  longer line shortest (ON YOUR GAME / OR COMPUTER, not ON YOUR GAME OR / COMPUTER). */
internal object TwoLines {
  fun split(value: String, width: Float, measure: (String) -> Float): List<String> {
    val text = value.trim()
    if (text.isEmpty()) return emptyList()
    val words = LineBreaks.words(text)
    if (words.size < 2 || measure(text) <= width) return listOf(text)
    return (1 until words.size).map { i -> listOf(LineBreaks.join(words.take(i)), LineBreaks.join(words.drop(i))) }
      .minByOrNull { lines -> lines.maxOf(measure) }!!
  }
}

/**
 * Where a line may break. Words are split at spaces; a run in a script written without spaces
 * (Chinese, Japanese, Thai, Lao, Khmer, Myanmar) is split further where the language allows, and
 * its pieces join again without a space. Latin, Cyrillic, Arabic, Indic and Korean text break
 * only at spaces, exactly as before.
 */
internal object LineBreaks {
  private val SPACELESS = setOf(Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR)
  fun spaceless(cp: Int) = try { Character.UnicodeScript.of(cp) in SPACELESS } catch (_: IllegalArgumentException) { false }
  /** A paragraph's words, each with whether a space stands before it. */
  fun words(paragraph: String): List<Pair<String, Boolean>> {
    val out = mutableListOf<Pair<String, Boolean>>()
    for (word in paragraph.trim().split(Regex("\\s+"))) {
      if (word.isEmpty()) continue
      if (word.codePoints().noneMatch(::spaceless)) { out.add(word to true); continue }
      val breaks = BreakIterator.getLineInstance(L10n.locale).apply { setText(word) }
      var start = breaks.first(); var end = breaks.next(); var first = true
      while (end != BreakIterator.DONE) { out.add(word.substring(start, end) to first); first = false; start = end; end = breaks.next() }
    }
    return out
  }
  fun join(words: List<Pair<String, Boolean>>) = buildString { words.forEachIndexed { i, (w, spaced) -> if (i > 0 && spaced) append(' '); append(w) } }
}

/** Cutting text one user-perceived character at a time, never inside one (an accent, a
 *  surrogate pair, an Indic cluster or an emoji sequence stays whole). */
internal object Graphemes {
  /** How many user-perceived characters [s] holds, as Swift counts a String's characters. */
  fun count(s: String): Int {
    val b = BreakIterator.getCharacterInstance().apply { setText(s) }
    var n = 0
    while (b.next() != BreakIterator.DONE) n++
    return n
  }
  /** The user-perceived characters of [s], one by one. */
  fun of(s: String): List<String> {
    val b = BreakIterator.getCharacterInstance().apply { setText(s) }
    val out = mutableListOf<String>(); var from = b.first(); var to = b.next()
    while (to != BreakIterator.DONE) { out.add(s.substring(from, to)); from = to; to = b.next() }
    return out
  }
  fun dropLast(s: String): String {
    if (s.isEmpty()) return s
    val b = BreakIterator.getCharacterInstance().apply { setText(s) }
    b.last(); val previous = b.previous()
    return if (previous == BreakIterator.DONE) "" else s.substring(0, previous)
  }
}
