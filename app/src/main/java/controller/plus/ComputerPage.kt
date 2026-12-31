package controller.plus

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

/**
 * WEBSITE / APP's page, "Play on your computer": where its parts go, in dp. The words stand in a
 * window over the picture of the way ([ComputerWay]); the keys are one under the other beside it, as
 * tall as it is, and under it on an upright screen.
 */
internal object ComputerPage {
  data class Frames(val body: ScannerGeometry.Box, val header: ScannerGeometry.Box, val picture: ScannerGeometry.Box, val keys: List<ScannerGeometry.Box>)
  /** SCAN QR's green (the accept key's) and its print. */
  const val GREEN = "#87bf66"
  const val GREEN_INK = "#192c1b"

  fun of(width: Float, height: Float, safeLeft: Float = 0f, safeTop: Float = 0f, safeRight: Float = 0f, safeBottom: Float = 0f, count: Int = 4): Frames {
    val left = max(12f, safeLeft); val right = width - max(12f, safeRight)
    val top = max(12f, safeTop); val bottom = height - max(12f, safeBottom)
    val roomW = right - left; val roomH = bottom - top; val cx = (left + right) / 2; val cy = (top + bottom) / 2
    fun box(x: Float, y: Float, w: Float, h: Float) = ScannerGeometry.Box(x, y, x + w, y + h)
    val gap = if (min(roomW, roomH) < 400) 8f else 12f
    if (roomW > roomH * 1.15f) {
      val w = min(roomW, 960f); val h = min(roomH, max(300f, w * .6f))
      val body = box(cx - w / 2, cy - h / 2, w, h)
      val x = body.left + 24; val end = body.right - 24; val y = body.top + if (h < 340) 18 else 24; val base = body.bottom - 28
      val keysW = min(248f, (end - x) * .32f); val keysX = end - keysW; val pictureW = keysX - 12 - x
      val header = if (h < 360) 68f else 76f; val under = y + header + gap
      fun keyH(from: Float) = (base - from - (count - 1) * gap) / count
      // On a low screen the keys start beside the words: never under 44 dp.
      val beside = keyH(under) < 44f; val from = if (beside) y else under
      return Frames(body, box(x, y, if (beside) pictureW else end - x, header), box(x, under, pictureW, base - under),
        (0 until count).map { box(keysX, from + it * (keyH(from) + gap), keysW, keyH(from)) })
    }
    val w = min(roomW, 560f); val inset = if (w < 360) 16f else 24f; val inner = w - 2 * inset
    val header = if (roomH < 640) 76f else 92f
    val around = inset + header + (count + 1) * gap + 28
    // The picture's own shape with its steps under it, less where a squarer screen leaves no room.
    val picture = min((inner - ComputerWay.RIM * 2) * ComputerWay.TALL / ComputerWay.WIDE + ComputerWay.RIM * 2, roomH - around - count * 44f)
    val keyH = ((roomH - around - picture) / count).coerceIn(44f, 60f)
    val h = around + picture + count * keyH
    val body = box(cx - w / 2, cy - h / 2, w, h); val x = body.left + inset
    val drawn = body.top + inset + header + gap; val keysY = drawn + picture + gap
    return Frames(body, box(x, body.top + inset, inner, header), box(x, drawn, inner, picture), (0 until count).map { box(x, keysY + it * (keyH + gap), inner, keyH) })
  }
}

/**
 * How this phone becomes the controller of a game on a computer, drawn: controller.plus open there
 * with its code, the phone's look at the code, and the phone as the controller. Under it the two
 * steps in words. It stands for a code and is none. The same drawing as on iPhone, everything on one
 * grid of square pixels, as the pixel letters are.
 */
internal class ComputerWay(context: Context) : View(context) {
  private val d = resources.displayMetrics.density
  private val ink = Colors.hex("#263721")
  private val paint = Paint()
  private val type = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER; color = ink }
  init { contentDescription = tr("Open controller.plus on your computer. Point your phone at the QR code on that page."); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

  override fun onDraw(c: Canvas) {
    val margin = (RIM - ControllerLCD.RIM) * d
    val w = width - 2 * margin; val h = height - 2 * margin
    // An upright screen has the steps one under the other, in larger letters.
    val tall = h * WIDE >= w * (WIDE_ROWS + TALL) / 2
    val rows = if (tall) TALL else WIDE_ROWS
    val u = max(1f, floor(min(w / WIDE, h / rows)))
    val ox = floor((width - WIDE * u) / 2); val oy = floor((height - rows * u) / 2)
    fun area(x: Float, y: Float, bw: Float, bh: Float) = RectF(ox + x * u, oy + y * u, ox + (x + bw) * u, oy + (y + bh) * u)
    fun box(x: Int, y: Int, bw: Int, bh: Int, a: Float = 1f) { paint.color = Colors.alpha(ink, a); c.drawRect(area(x.toFloat(), y.toFloat(), bw.toFloat(), bh.toFloat()), paint) }
    fun frame(x: Int, y: Int, bw: Int, bh: Int, t: Int) { box(x + t, y, bw - 2 * t, t); box(x + t, y + bh - t, bw - 2 * t, t); box(x, y + t, t, bh - 2 * t); box(x + bw - t, y + t, t, bh - 2 * t) }
    fun words(value: String, x: Int, y: Int, bw: Int, size: Float) {
      val room = area(x.toFloat(), y.toFloat(), bw.toFloat(), size * 1.5f)
      val line = L10n.upper(value)
      type.typeface = Fonts.pixel(true)
      type.textSize = size * u
      if (L10n.tag != "en") type.textSize *= min(1f, room.width() / type.measureText(line))
      val fm = type.fontMetrics
      c.save(); c.clipRect(room)
      c.drawText(L10n.line(line), room.centerX(), room.centerY() - (fm.ascent + fm.descent) / 2, type)
      c.restore()
    }
    // Wrapped in its box, and smaller where a language says it with more letters.
    fun step(value: String, x: Float, y: Float, bw: Float, bh: Float, size: Float, least: Float) {
      type.typeface = Fonts.pixel(true)
      val room = area(x, y, bw, bh)
      val fit = WrappedText.fit(L10n.upper(value), room.width(), room.height(), size * u, least = least * u) { text, at -> type.textSize = at; type.measureText(text) }
      type.textSize = fit.size
      val metrics = type.fontMetrics; val first = room.centerY() - fit.height / 2 + fit.lineHeight / 2 - (metrics.ascent + metrics.descent) / 2
      fit.lines.forEachIndexed { i, line -> c.save(); c.scale(fit.scaleX, 1f, room.centerX(), 0f); c.drawText(L10n.line(line), room.centerX(), first + i * fit.lineHeight, type); c.restore() }
    }
    // The computer: the address on top, the code in the middle, and its keyboard.
    frame(6, 1, 58, 38, 2)
    box(10, 5, 50, 5, .16f); words("controller.plus", 10, 5, 50, 3.4f)
    for ((row, line) in CODE.withIndex()) for ((col, bit) in line.withIndex()) if (bit == '1') box(26 + col * 2, 14 + row * 2, 2, 2)
    box(2, 41, 66, 3); box(28, 41, 14, 1, .35f)
    // The phone's look at the code.
    for (i in 0 until 9) box(48 + i * 4 + if (i > 3) 1 else 0, 22, 2, 2, if (i % 2 == 0) 1f else .55f)
    // The phone, held sideways, is the controller.
    frame(86, 10, 36, 26, 2)
    box(92, 21, 9, 3); box(95, 18, 3, 9)
    for ((x, y) in listOf(110 to 17, 114 to 21, 110 to 25, 106 to 21)) box(x, y, 3, 3)
    if (tall) {
      words("1", 2, 52, 10, 9f); words(tr("On your computer:"), 13, 49, 111, 6.4f); words("controller.plus", 13, 58, 111, 6.4f)
      words("2", 2, 72, 10, 9f); step(tr("Scan the QR code"), 13f, 70f, 111f, 16f, 6.4f, 3.4f)
    } else {
      words("1", 2, 49, 8, 7f); words(tr("On your computer:"), 10, 48, 58, 4.2f); words("controller.plus", 9, 55, 60, 4.6f)
      words("2", 78, 49, 8, 7f); step(tr("Scan the QR code"), 87f, 47f, 39f, 17f, 4.6f, 2.6f)
    }
  }

  companion object {
    /** The grid's columns, and its rows with the two steps side by side or one under the other. */
    const val WIDE = 126; const val WIDE_ROWS = 66; const val TALL = 86
    /** From the window's outer edge to the drawing, in dp. */
    const val RIM = 14f
    private val CODE = listOf("111010111", "101001101", "111010111", "000110010", "101101101", "011010110", "111001011", "101100100", "111011101")
  }
}
