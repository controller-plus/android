package controller.plus

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Snap both ends of the glass to physical pixels. The rim follows the glass, even when
 * the next whole magnification would miss fitting by just one pixel. */
internal class PracticeDisplay(cx: Float, top: Float, roomW: Float, roomH: Float, density: Float,
                              side: Float, end: Float, w: Int = 192, h: Int = 128, offset: Float = 0f) {
  val zoom = maxOf(1, min(roomW * density / w, roomH * density / h).toInt())
  private val x = (cx * density - w * zoom / 2).roundToInt() / density
  private val y = (((top + end) * density + offset).roundToInt() - offset) / density
  val glass = DesignRect(x, y, x + w * zoom / density, y + h * zoom / density)
  val bezel = DesignRect(x - side, y - end, glass.right + side, glass.bottom + end)
}

internal fun practicePad(screen: ScreenFit, sticks: Boolean, acceptEast: Boolean): PadLayout {
  val shell = PadLayout.console(screen, game = true)
  val b = shell.bounds
  val cx = b.centerX()
  val display = PracticeDisplay(cx, b.top + 12, b.width() - 2 * 214 - 28, b.height() - 172,
    screen.scale, 14f, 11f, offset = screen.offset)
  val row = display.bezel.bottom + 34
  val y = b.top + b.height() * .55f
  val left = P(b.left + 114, y)
  // The room beside the picture is narrow and tall. So the four keys stand in a tall diamond, its
  // sides at 62 degrees instead of 45, and there is room for a thumb between any two (Kaan,
  // 31 December 2026). Their dish is an oval, as wide as the D-pad's well and as far from the edge.
  val right = P(b.right - 114, y)
  // The handheld's rounded body carries the classic pad's row, lettering and full D-pad.
  return shell.copy(kind = PadLayout.Kind.CLASSIC, gameMenu = false, practiceGlass = display.glass,
    lcd = display.bezel, brand = P(cx, min(row + 82, (row + 40 + b.bottom) / 2)), brandSize = 20f,
    select = P(cx - 70, row), menu = P(cx, row), start = P(cx + 70, row),
    dpad = left, dpadArm = 74f, dpadRecess = 98f,
    face = right, faceSpread = 50f, faceRise = 96f, faceRadius = 38f, faceDish = 98f, twoButtons = sticks,
    leftStick = if (sticks) left else null, rightStick = if (sticks) right else null,
    stickWell = 96f, stickCap = 58f, acceptEast = acceptEast)
}

/** Geometry shared by the Wheel and Flight. Their existing pedals, lever and instruments
 * still do the work. The four keys at the top belong to their respective consoles. */
internal class PracticeSurface(fit: ScreenFit) {
  private val b = fit.hardware
  val display = PracticeDisplay(b.centerX(), b.top + 2, b.width() - 2 * (222 + 8) - 24,
    min(290f, b.height() * .62f), fit.scale, 12f, 12f)
  val pod = min(250f, (b.width() - display.bezel.width() - 16) / 2)
  private val gap = b.width() - pod * 2
  val pods = listOf(DesignRect(b.left, b.top, b.left + pod, b.bottom), DesignRect(b.right - pod, b.top, b.right, b.bottom))
  val outer = min(gap / 2 - 10, 176f)
  val hub = P(b.centerX(), display.bezel.bottom + 14 + outer)
  val instrument = P(b.centerX(), (display.bezel.bottom + b.bottom) / 2)
  val plateSize = minOf(150f, gap - 16, b.bottom - display.bezel.bottom - 16)
  fun key(i: Int) = P(pods[i / 2].left + pod * (if (i % 2 == 0) .28f else .72f), b.top + 38)
  fun big(cockpit: Cockpit, wheel: Boolean, wellEnd: Float): List<BigKey> {
    val height = b.height() - 86
    val middle = b.bottom - height / 2
    return cockpit.all.mapIndexed { i, button ->
      val right = i >= cockpit.left.size
      if (wheel || !right) {
        val dx = (pod + wellEnd) / 2
        BigKey(button, if (right) b.right - dx else b.left + dx, middle, min(56f, (pod - wellEnd) / 2 - 10))
      } else {
        val shift = if (cockpit.right.size == 1) 0 else if (i == cockpit.left.size) 1 else -1
        val radius = minOf(if (shift < 0) 56f else 84f, pod / 2 - abs(shift) * 16 - 10, height / (if (shift == 0) 2 else 4) - 10)
        BigKey(button, b.right - pod / 2 + shift * 16, middle + shift * height / 4, radius)
      }
    }
  }
}
