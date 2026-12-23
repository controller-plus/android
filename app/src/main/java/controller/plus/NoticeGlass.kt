package controller.plus

import android.graphics.*
import android.os.SystemClock
import kotlin.math.*

/** One presentation for every Canvas LCD: badge, NEXT/count and readable, unscaled type. */
internal object NoticeGlass {
  data class Ink(val text: String, val bounds: RectF, val slot: RectF, val size: Float, val body: Boolean)
  /** [smallestWhole] (dp) lets a notice take smaller type, down to it, to read on one page before
   *  it pages (the Remote's wide, short glass fits a full room or a silent game whole). */
  fun draw(c: Canvas, glass: RectF, reader: NoticeReader, style: LCDScreen.Style, density: Float, smallestWhole: Float? = null): List<Ink> {
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.pixel(true); color = style.ink }
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val d = density; val pad = if (glass.height() < 32 * d) 2 * d else 5 * d
    val area = RectF(glass).apply { inset(pad, pad) }
    val header = min(12 * d, max(9 * d, area.height() * .18f))
    val body = RectF(area.left, area.top + header, area.right, area.bottom)
    var size = min(14 * d, max(10 * d, body.height() * .22f))
    text.textSize = size
    val estimatedPages = NoticePages.paginate(reader.source, body.width(), max(1, floor(body.height() / (size * 1.2f)).toInt())) { text.measureText(it) }.size
    text.textSize = 7.5f * d
    val codeWidth = reader.code?.takeIf { it.isNotEmpty() }?.let { text.measureText(it) + 6 * d } ?: 0f
    text.textSize = 7 * d
    // A narrow screen keeps the counter. Very long notices can put it on a second header row.
    val stacked = estimatedPages > 1 && codeWidth > 0 && text.measureText("$estimatedPages/$estimatedPages") > area.width() - codeWidth - d
    if (stacked) { body.top += 9 * d; size = min(14 * d, max(10 * d, body.height() * .22f)) }
    if (smallestWhole != null) {
      fun pages(at: Float): Int { text.textSize = at; return NoticePages.paginate(reader.source, body.width(), max(1, floor(body.height() / (at * 1.2f)).toInt())) { text.measureText(it) }.size }
      if (pages(size) > 1) {
        var smaller = size - .5f * d
        while (smaller >= smallestWhole * d) { if (pages(smaller) == 1) { size = smaller; break }; smaller -= .5f * d }
      }
    }
    val line = size * 1.2f
    text.textSize = size
    reader.layout(body.width(), max(1, floor(body.height() / line).toInt()), SystemClock.uptimeMillis()) { text.measureText(it) }
    val ink = mutableListOf<Ink>()
    fun write(value: String, slot: RectF, at: Float, color: Int = style.ink, right: Boolean = false, body: Boolean = false) {
      text.textSize = at; text.color = color
      val fm = text.fontMetrics
      val baseline = slot.centerY() - (fm.ascent + fm.descent) / 2
      // A right-to-left language's lines start at the right of the glass.
      val x = if (right || (body && L10n.rtl)) slot.right - text.measureText(value) else slot.left
      val line = L10n.line(value)
      val path = Path(); text.getTextPath(line, 0, line.length, x, baseline, path)
      val bounds = RectF(); path.computeBounds(bounds, true)
      c.drawText(line, x, baseline, text)
      if (value.isNotBlank()) ink.add(Ink(value, bounds, RectF(slot), at, body))
    }
    c.save(); c.clipRect(glass)
    var navLeft = area.left
    reader.code?.takeIf { it.isNotEmpty() }?.let { code ->
      text.textSize = 7.5f * d
      val badge = RectF(area.left, area.top, area.left + text.measureText(code) + 6 * d, area.top + 9 * d)
      fill.color = style.ink; c.drawRoundRect(badge, 2 * d, 2 * d, fill)
      write(code, RectF(badge).apply { inset(3 * d, 0f) }, 7.5f * d, style.back)
      navLeft = badge.right + 4 * d
    }
    text.textSize = 7 * d
    val count = "${reader.page + 1}/${reader.pages.size}"
    if (stacked) navLeft = area.left
    else if (reader.pages.size > 1 && text.measureText(count) > area.right - navLeft) navLeft -= 3 * d
    val navigation = listOf(reader.navigation, if(reader.pages.size > 1) "$count >" else tr("DETAILS"), if(reader.pages.size > 1) count else ">")
      .firstOrNull { text.measureText(it) <= area.right - navLeft } ?: count
    val navTop = area.top + if(stacked)9*d else 0f
    write(navigation, RectF(navLeft, navTop, area.right, navTop + 9 * d), 7 * d, right = true)
    val lines = reader.pages[reader.page]
    val top = body.top + max(0f, (body.height() - lines.size * line) / 2)
    lines.forEachIndexed { i, value -> write(value, RectF(body.left, top + i * line, body.right, top + (i + 1) * line), size, body = true) }
    c.restore()
    return ink
  }
}
