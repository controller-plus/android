package controller.plus

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.min
import kotlin.math.roundToInt

internal object PracticeKey {
  val orange = Colors.hex("#E9893A")
  private val ink = Colors.hex("#3b1f10")
  private val handheld = listOf(
    ".##############.",
    "################",
    "#####......#####",
    "#####......#####",
    "##.##......###.#",
    "#...#......#.###",
    "##.##......#####",
    "#####......#####",
    "################",
    ".##############.",
  )

  private fun mark(c: Canvas, pen: Pen, x: Float, y: Float, u: Float) {
    val path = Path()
    for ((j, row) in handheld.withIndex()) for (i in row.indices) if (row[i] == '#') {
      val left = x + (i - 8) * u; val top = y + (j - 5) * u
      path.addRect(left, top, left + u, top + u, Path.Direction.CW)
    }
    c.drawPath(pen.dev(path), Paint().apply { color = ink; isAntiAlias = false })
  }

  /** Rounded at the top only. The light pipe stops behind the shell. */
  private fun outline(r: RectF, radius: Float) = Path().apply {
    moveTo(r.left, r.bottom)
    arcTo(r.left, r.top, r.left + 2 * radius, r.top + 2 * radius, 180f, 90f, false)
    arcTo(r.right - 2 * radius, r.top, r.right, r.top + 2 * radius, 270f, 90f, false)
    lineTo(r.right, r.bottom)
  }

  fun cartridgeLight(c: Canvas, pen: Pen, box: RectF) {
    val ring = outline(RectF(box).apply { inset(-3f, -3f) }, 13f)
    light(c, pen, ring, Kit.SCAN_RING_GLOW)
  }

  fun cartridge(c: Canvas, pen: Pen, box: RectF, topDip: Float, down: Boolean) {
    val seen = topDip - box.top
    val r = RectF(box).apply { if (down) offset(0f, 5f) }
    val mid = r.top + seen / 2 + .5f
    Kit.rubber(c, pen, outline(r, 10f).apply { close() }, orange, down)
    val ribs = Path()
    repeat(3) { i ->
      val inset = 9f + i * 5f
      for (x in listOf(r.left + inset, r.right - inset)) {
        ribs.moveTo(x, mid - seen * .24f)
        ribs.lineTo(x, mid + seen * .24f)
      }
    }
    pen.stroke(c, ribs, Colors.alpha(ink, .34f), 1.6f)
    ribs.offset(1.5f, 0f)
    pen.stroke(c, ribs, Colors.alpha(Color.WHITE, .28f), 1.6f)

    val step = 1.8f
    val stamp = 16 * step
    val gap = 8f
    val name = Pen.glyphsInside(L10n.upper(tr("PRACTICE")), Fonts.rounded(900), 14f,
      0f, 0f, r.width() - 58 - stamp - gap, seen - 10, tracking = .5f)
    val width = RectF().also { name.computeBounds(it, true) }.width()
    val left = r.centerX() - (stamp + gap + width) / 2
    mark(c, pen, left + stamp / 2, mid, step)
    name.offset(left + stamp + gap + width / 2, mid)
    pen.fillPath(c, name, ink)
  }

  fun face(c: Canvas, pen: Pen, x: Float, y: Float, width: Float, height: Float, remote: Boolean = false) {
    val size = min(height * .40f / 10, width / 22)
    mark(c, pen, x, y - height * .13f, maxOf(1, (size * pen.s).roundToInt()) / pen.s)
    val label = Pen.glyphsInside(L10n.upper(tr("PRACTICE")), if (remote) Fonts.pixel(true) else Fonts.rounded(900),
      if (remote) 10f else 16f, x, y + height * .23f, width * .8f, height * .23f)
    pen.fillPath(c, label, ink)
  }

  fun light(c: Canvas, pen: Pen, ring: Path, glow: Float) =
    pen.strokeLayerGlow(c, ring, Colors.hex("#ffbd76"), Kit.SCAN_RING_WIDTH, orange, glow)

  fun alpha(time: Long) = (Kit.scanRingAlpha(time % 3000L * 2200L / 3000L) * 127.5f).roundToInt()
}
