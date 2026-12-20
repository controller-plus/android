package controller.plus

import kotlin.math.max

/** A page never makes the type smaller or narrower to fit more words. */
internal object NoticePages {
  fun wrap(value: String, width: Float, measure: (String) -> Float): List<String> {
    val lines = mutableListOf<String>()
    for (paragraph in value.trim().split('\n')) {
      var line = ""
      // Words break at spaces; Chinese, Japanese and Thai also between their words (LineBreaks).
      for ((word, spaced) in LineBreaks.words(paragraph)) {
        fun joined(a: String) = if (line.isEmpty()) a else if (spaced) "$line $a" else line + a
        if (line.isNotEmpty() && measure(joined(word)) > width) { lines.add(line); line = "" }
        // Links and other unbroken values keep every character too, each whole.
        if (measure(word) > width) {
          val marks = java.text.BreakIterator.getCharacterInstance().apply { setText(word) }
          var start = marks.first(); var end = marks.next()
          while (end != java.text.BreakIterator.DONE) {
            val glyph = word.substring(start, end)
            if (line.isNotEmpty() && measure(line + glyph) > width) { lines.add(line); line = "" }
            line += glyph; start = end; end = marks.next()
          }
        } else line = joined(word)
      }
      lines.add(line)
    }
    return lines.ifEmpty { listOf("") }
  }
  /**
   * Pages of at most [rows] wrapped lines. A page that has more after it ends with a line or a
   * sentence of the text when one ends in its second half, so the next page starts a sentence;
   * and it never leaves the last word alone on a page of its own (a longer translation's "BAS."
   * for a whole page turn): that word takes the one before it along. As on iPhone.
   */
  fun paginate(value: String, width: Float, rows: Int, measure: (String) -> Float): List<List<String>> {
    val w = max(1f, width); val r = max(1, rows)
    val pages = mutableListOf<List<String>>()
    var rest = value.trim()
    while (true) {
      val lines = wrap(rest, w, measure)
      if (lines.size <= r) { pages.add(lines); return pages }
      val shown = lines.take(r)
      val fits = pageEnd(rest, shown)
      val count = turn(rest, fits)
      val page = if (count == fits) shown else wrap(rest.substring(0, count), w, measure).takeIf { it.size <= r } ?: shown
      pages.add(page)
      rest = rest.substring(if (page === shown) fits else count).trim()
    }
  }

  /** Where the wrapped [lines] end in [text], with the spaces after them: wrapping drops only
   *  spaces, so every other character of a line is the text's next one. */
  private fun pageEnd(text: String, lines: List<String>): Int {
    var at = 0
    for (line in lines) for (ch in line) {
      if (ch == ' ') continue
      while (at < text.length && text[at] != ch) at++
      at++
    }
    at = at.coerceAtMost(text.length)
    while (at < text.length && text[at].isWhitespace()) at++
    return at
  }

  /** The iPhone's page turn for a page of [text] that holds its first [count] characters. */
  private fun turn(text: String, count: Int): Int {
    if (count >= text.length) return count
    val half = count / 2
    val end = (half until count).lastOrNull { i -> text[i] == '\n' || text[i].isWhitespace() && i > 0 && text[i - 1] in ".!?…" }
    if (end != null) return end + 1
    // Only one word left after this page: take the page's last word along with it.
    if (text.substring(count).trim().none { it.isWhitespace() }) {
      val last = (0 until count).lastOrNull { !text[it].isWhitespace() } ?: return count
      val from = max(1, half)
      if (last > from) (from until last).lastOrNull { text[it].isWhitespace() }?.let { return it + 1 }
    }
    return count
  }
}

internal class NoticeReader {
  companion object { const val PAGE_MS = 2500L }
  var source = ""; private set
  var code: String? = null; private set
  var page = 0; private set
  var pages = listOf(listOf("")); private set
  private val seen = mutableSetOf<Int>()
  private var pageSince: Long? = null
  var readThroughAt: Long? = null; private set
  val allRead get() = pages.indices.all { it in seen }
  val navigation get() = if (pages.size > 1) tr("NEXT") + " ${page + 1}/${pages.size} >" else tr("DETAILS") + " >"
  val actionLabel get() = if (pages.size > 1) tr("Next LCD page. Page {0} of {1}", page + 1, pages.size) else tr("Connection details")
  fun reset() { page = 0; seen.clear(); pause() }
  fun pause() { pageSince = null; readThroughAt = null }
  fun show(value: String, badge: String? = null) {
    val sample = badge == code && badge in setOf("N3", "N4", "N6")
    if ((source != value || code != badge) && !sample) reset()
    source = value; code = badge
  }
  fun layout(width: Float, rows: Int, now: Long = 0, measure: (String) -> Float) {
    val next = NoticePages.paginate(source, width, rows, measure)
    if (next.size != pages.size) { seen.clear(); pause() }
    pages = next; page = page.coerceIn(pages.indices)
    if (pages.size > 1 && pageSince?.let { now - it >= PAGE_MS } == true) advance()
    if (pageSince == null) pageSince = now
    seen.add(page)
    if (allRead && readThroughAt == null) readThroughAt = now + PAGE_MS
  }
  fun nextDelay(now: Long): Long? = if (pages.size > 1) pageSince?.let { max(1L, it + PAGE_MS - now) } else null
  fun advance(delta: Int = 1): Boolean {
    if (pages.size <= 1) return false
    page = (page + delta).mod(pages.size)
    pageSince = null
    return true
  }
}
