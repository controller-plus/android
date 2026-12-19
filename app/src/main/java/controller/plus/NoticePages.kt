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
  fun paginate(value: String, width: Float, rows: Int, measure: (String) -> Float) =
    wrap(value, max(1f, width), measure).chunked(max(1, rows))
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
