package controller.plus

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The wheel and flight keys from cockpit-paint.mjs. The origin is the mounting centre, Y down.
 *  Each layer is painted on a software bitmap at the display scale, including its soft shadows. */
internal class CockpitPaint(private val c: Canvas, surface: Pen, at: P, private val mount: Float) {
  private val unit = mount / 100
  private val pen = Pen(Matrix(surface.m).apply { preTranslate(at.x, at.y); preScale(unit, unit) }, surface.s * unit)

  companion object {
    const val ENGINE = SurfaceLayout.ENGINE_RADIUS + 4f
    const val FLIGHT_FIRE = SurfaceLayout.FIRE_RADIUS + 16f
    const val COLLAR_Y = -1.5f
    const val ARC_START = 130f
    const val ARC_SWEEP = 280f
    const val DIVISIONS = 50
    fun dial(fraction: Float) = ARC_START + ARC_SWEEP * fraction
    fun capY(depth: Float) = COLLAR_Y - 4.3f + 6.5f * depth

    private fun color(css: String) = Finishes.css(css)
    private fun colors(vararg css: String) = IntArray(css.size) { color(css[it]) }

    // One fixed patch of blasted aluminium, two clipped fills shared by every cap.
    private val grit by lazy {
      val light = Path()
      val dark = Path()
      var seed = 37
      fun next(): Double {
        seed = seed * 1664525 + 1013904223
        return (seed.toLong() and 0xffffffffL) / 4294967296.0
      }
      repeat(86 * 86 * 5 / 4) { i ->
        val x = ((2 * next() - 1) * 86).toFloat()
        val y = ((2 * next() - 1) * 86).toFloat()
        val size = (.28 + next() * .51).toFloat()
        (if (i % 2 == 0) light else dark).addRect(x, y, x + size, y + size, Path.Direction.CW)
      }
      light to dark
    }
  }

  private fun disc(r: Float) = Kit.circle(0f, 0f, r)
  private fun at(r: Float, degrees: Float) = P(0f, 0f).at(degrees, r)
  private fun Path.move(p: P) = moveTo(p.x, p.y)
  private fun Path.line(p: P) = lineTo(p.x, p.y)
  private fun fill(p: Path, css: String) = pen.fillPath(c, p, color(css))
  private fun stroke(p: Path, css: String, width: Float, round: Boolean = false) =
    pen.stroke(c, p, color(css), width, cut = !round)
  private fun vertical(p: Path, r: Float, colors: IntArray, stops: FloatArray? = null) =
    pen.linear(c, p, colors, 0f, -r, 0f, r, stops)
  private fun bevel(r: Float, width: Float, span: Float, colors: IntArray, middle: Float = .5f) {
    val a = pen.pt(0f, -span)
    val b = pen.pt(0f, span)
    c.drawPath(pen.dev(disc(r)), Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeWidth = width * pen.s
      shader = LinearGradient(a.x, a.y, b.x, b.y, colors, floatArrayOf(0f, middle, 1f), Shader.TileMode.CLAMP)
    })
  }

  private inline fun shift(y: Float, draw: () -> Unit) {
    c.save()
    c.translate(0f, y * pen.s)
    draw()
    c.restore()
  }

  /** Opposite bands of light across a diameter, with angular half-width [spread]. */
  private fun reflection(p: Path, r: Float, axis: Int, spread: Int, colors: IntArray, stops: FloatArray? = null) {
    val (x, y) = at(r * sin(Math.toRadians(spread.toDouble())).toFloat(), axis + 90f)
    pen.linear(c, p, colors, -x, -y, x, y, stops)
  }

  private fun steel(r: Float, width: Float) {
    val p = disc(r)
    vertical(p, r, colors("#c7cbd3", "#727783", "#9398a2", "#444750", "#777a82"), floatArrayOf(0f, .24f, .5f, .79f, 1f))
    reflection(p, r, 113, 42, colors("#ffffff00", "#f3f4f7a6", "#ffffffef", "#ffffff8c", "#ffffff00"), floatArrayOf(0f, .35f, .46f, .64f, 1f))
    reflection(p, r, 152, 22, colors("#06081000", "#06081099", "#06081000"))
    reflection(p, r, 59, 32, colors("#ffffff00", "#ffffffd9", "#ffffff5c", "#ffffff00"), floatArrayOf(0f, .47f, .6f, 1f))
    reflection(p, r, 12, 19, colors("#ffffff00", "#ffffff72", "#ffffff00"))
    var i = 1f
    while (i < width) {
      stroke(disc(r - i), if (i % 2 < 1) "#13151b4d" else "#ffffff63", .3f)
      i += .74f
    }
    bevel(r - .52f, 1.05f, r, colors("#ffffffef", "#ffffff66", "#141520ad"))
    stroke(disc(r - width + .9f), "#0a0c1638", .5f)
  }

  /** Each cut continues down the cylindrical wall on the near side. */
  private fun knurl(outer: Float, inner: Float, count: Int) {
    val shade = Path()
    val cut = Path()
    val step = 360f / count
    fun flank(p: Path, a: Float) {
      val end = at(outer, a + step * .24f)
      p.move(at(inner, a))
      p.line(end)
      if (end.y > 0) p.lineTo(end.x, end.y + 3.6f * end.y / outer)
    }
    repeat(count) { i ->
      flank(shade, i * step)
      flank(cut, (i + .36f) * step)
    }
    val pitch = (outer * PI * 2 / count).toFloat()
    stroke(shade, "#080b14a6", pitch * .43f)
    stroke(cut, "#ffffff61", pitch * .21f)
  }

  /** Recess and contact shadow, cached with the plastic of the pod or dash. */
  fun well(recess: Int, shell: (Canvas, Pen) -> Unit) {
    Kit.recess(c, pen, disc(100f), recess, 1.1f, .22f, shell)
    pen.drop(c, disc(95f), 0f, 6f, 8f, color("#000000bf"))
    fill(disc(95f), "#0c0d11")
  }

  private fun flange(cap: CockpitCap) {
    shift(2.6f) { vertical(disc(95f), 95f, colors("#26272c", "#18191d", "#08090c")) }
    shift(COLLAR_Y) {
      val start = cap == CockpitCap.START
      val rim = if (start) 88f else 90.5f
      val face = disc(95f)
      vertical(face, 95f, colors("#b3b6bb", "#656871", "#181b20", "#34363b"), floatArrayOf(0f, .31f, .78f, 1f))
      reflection(face, 95f, 120, 30, colors("#ffffff00", "#ffffff57", "#ffffff00"))
      knurl(94.8f, rim - 1, cap.cuts(mount))
      fill(disc(rim + .55f), "#15171c")
      val seat = if (start) 76f else 82.5f
      steel(rim, rim - seat)
      vertical(disc(seat + 1.1f), seat, colors("#45464b", "#15161b", "#f4f6fa"))
    }
  }

  private fun screw(x: Float, angle: Float) {
    val origin = pen.pt(0f, 0f)
    c.save()
    c.translate(x * pen.s, 63f * pen.s)
    c.scale(.75f, .75f, origin.x, origin.y)
    vertical(disc(6.7f), 7f, colors("#020205", "#111217", "#8c9096"))
    fill(disc(5.85f), "#090a0d")
    vertical(disc(5.25f), 5f, colors("#eceff5", "#83868f", "#44474e", "#8e9096"), floatArrayOf(0f, .34f, .8f, 1f))
    pen.radial(c, disc(4.25f), colors("#494c54", "#83858b", "#5b5e66"), 0f, -2f, 7f)
    val socket = Path().apply {
      move(at(2.9f, angle))
      for (i in 1..5) line(at(2.9f, angle + 60 * i))
      close()
    }
    shift(.55f) { fill(socket, "#ffffff88") }
    vertical(socket, 2.5f, colors("#000104", "#101115", "#2e3137"))
    c.restore()
  }

  // Canvas shadowBlur is twice the Gaussian deviation. Both strokes cast their own glow.
  private fun light(p: Path, width: Float, on: Boolean, blur: Float, idle: Boolean = false) {
    stroke(p, "#010204", width + 2.4f, round = true)
    if (!on) return stroke(p, "#393236", width, round = true)
    val glow = color(if (idle) "#fc243170" else "#f91924db")
    pen.strokeLayerGlow(c, p, color(if (idle) "#bc222b" else "#ff3039"), width, glow, blur / 2)
    pen.strokeLayerGlow(c, p, color(if (idle) "#ff6a65" else "#ffd1b6"), width * .42f, glow, blur / 2)
  }

  private fun track() = Path().apply { arcTo(RectF(-76.5f, -76.5f, 76.5f, 76.5f), ARC_START, ARC_SWEEP, true) }

  private fun scalePlate(needs: Float) {
    vertical(disc(82.5f), 82f, colors("#37393e", "#191b20", "#111216", "#2b2c31"), floatArrayOf(0f, .35f, .9f, 1f))
    stroke(disc(81.6f), "#101115", 1.1f)
    val track = track()
    stroke(track, "#050608", 6.8f)
    stroke(track, "#33363c", 4.6f)
    val fine = Path()
    val major = Path()
    val index = dial(needs)
    for (i in 0..DIVISIONS) {
      val a = dial(i.toFloat() / DIVISIONS)
      val mark = i % 5 == 0
      if (needs > 0 && abs(a - index) < (if (mark) 6 else 4)) continue
      val p = if (mark) major else fine
      p.move(at(72.2f, a))
      p.line(at(if (mark) 64.3f else 68f, a))
    }
    stroke(fine, "#a3a6ab", .95f)
    stroke(major, "#e1e3e6", 1.55f)
    screw(-34f, 25f)
    screw(34f, 5f)
    stroke(disc(61.7f), "#ffffff4d", .85f)
    fill(disc(61f), "#08090c")
    if (needs <= 0) return
    val pointer = Path().apply {
      move(at(74.2f, index))
      line(at(63.4f, index - 4.5f))
      line(at(63.4f, index + 4.5f))
      close()
    }
    stroke(pointer, "#08090c", 2.1f)
    val a = at(74f, index)
    val b = at(63f, index)
    pen.linear(c, pointer, colors("#ffffff", "#e8ebf1", "#9da0ab"), a.x, a.y, b.x, b.y, floatArrayOf(0f, .72f, 1f))
  }

  /** The full luminous track is cached. The live arc reveals just the charged fraction. */
  fun chargeArc(on: Boolean, burning: Boolean) = shift(COLLAR_Y) {
    val p = track()
    if (!on) return@shift stroke(p, "#aeb3bb", 4.3f)
    val glow = color(if (burning) "#ff1b23" else "#ff1b239a")
    val sigma = if (burning) 3.5f else 2f
    pen.strokeLayerGlow(c, p, color(if (burning) "#ff3039" else "#f6383e"), 4.3f, glow, sigma, cut = true)
    pen.strokeLayerGlow(c, p, color(if (burning) "#fff3df" else "#ff8171"), if (burning) 2.5f else 1.55f, glow, sigma, cut = true)
  }

  /** The fixed seat and the wall beneath the moving face. */
  fun collar(cap: CockpitCap, needs: Float) {
    flange(cap)
    shift(COLLAR_Y) {
      val start = cap == CockpitCap.START
      if (cap == CockpitCap.BOOST) scalePlate(needs) else {
        val bore = if (start) 76f else 82.5f
        vertical(disc(bore), bore, colors("#17171c", "#08090b", "#313339"))
        stroke(disc(bore - 2.5f), "#000000a0", 2f)
        if (start) light(disc(72.5f), 4.4f, true, 5f, idle = true)
      }
      shift(3.7f) {
        val size = cap.radius
        val wall = disc(size)
        val stops = if (cap == CockpitCap.FIRE)
          colors("#41060a", "#931321", "#4e080f", "#680a13", "#8c111a", "#400408")
        else colors("#08090d", "#34363b", "#0c0d10", "#141519", "#2d3035", "#08090a")
        pen.linear(c, wall, stops, -size, 0f, size, 0f, floatArrayOf(0f, .11f, .38f, .68f, .9f, 1f))
        stroke(wall, "#00000099", .95f)
      }
    }
  }

  /** The slit follows readiness. The inner lens lights only during a burn or a regular press. */
  fun lens(cap: CockpitCap, down: Boolean, on: Boolean, active: Boolean) = shift(COLLAR_Y) {
    if (cap == CockpitCap.BOOST) {
      val slit = Path().apply { moveTo(-8f, 72f); lineTo(8f, 72f) }
      shift(1f) { stroke(slit, "#ffffff46", 6.1f, round = true) }
      light(slit, 3.5f, on, 6f)
    }
    if (down) {
      val start = cap == CockpitCap.START
      val lens = disc(if (start) 72.5f else cap.radius + 3.8f)
      if (active) light(lens, if (start) 6.6f else 3.5f, true, if (start) 12f else 8f)
      else {
        stroke(lens, "#0b0c0f", 5f)
        stroke(lens, "#858993", 2.5f)
      }
    }
  }

  /** The top of the bowl is shaded by the lip. The bottom catches the overhead light. */
  private fun cap(r: Float, red: Boolean, down: Boolean, active: Boolean) {
    val face = disc(r)
    vertical(face, r, if (red) colors("#ffc7ba", "#e64a49", "#941622", "#510910", "#a81d28")
      else colors("#bac0c7", "#727780", "#2a2d31", "#111216", "#3f4147"), floatArrayOf(0f, .15f, .57f, .89f, 1f))
    reflection(face, r, 112, 29, colors("#ffffff00", if (red) "#ffc7b359" else "#ffffff6b", "#ffffff00"))
    reflection(face, r, 47, 26, colors("#ffffff00", if (red) "#ffafa64a" else "#ffffff4f", "#ffffff00"))
    val crown = disc(r * .952f)
    vertical(crown, r, if (red) colors("#df4443", "#ba1f29", "#91131b", "#670913")
      else colors("#4c4f55", "#27292f", "#232429", "#111216"))
    pen.radial(c, crown, colors("#ffffff19", "#00000026", "#00000000", "#ffffff1c"), 0f, 0f, r * .952f, floatArrayOf(.9f, .93f, .982f, 1f))
    stroke(disc(r * .931f), if (red) "#68081166" else "#03030655", .45f)
    val b = r * .844f
    val bowl = disc(b)
    vertical(bowl, b, if (red) colors("#650813", "#8f0f18", "#b91d27", "#d32f36", "#ed605a")
      else colors("#090a0d", "#17181d", "#212227", "#32353a", "#53565c"), floatArrayOf(0f, .14f, .52f, .9f, 1f))
    pen.radial(c, bowl, colors("#00000000", "#00000000", "#00000012", "#00000036"), 0f, b * .22f, b * 1.23f, floatArrayOf(0f, .52f, .85f, 1f))
    pen.radial(c, bowl, colors("#ffffff00", "#ffffff00", "#ffffff0c", "#00000017"), 0f, 0f, b, floatArrayOf(0f, .84f, .97f, 1f))
    bevel(b, .82f, b, colors("#00000078", "#ffffff00", if (red) "#ffb49b94" else "#ffffff60"), .55f)
    c.save()
    c.clipPath(pen.dev(face))
    fill(grit.first, "#ffffff0a")
    fill(grit.second, "#0000001c")
    c.restore()
    if (down) vertical(face, r, colors("#0000008a", "#00000030", "#00000033"))
    if (active) pen.radial(c, face, colors("#ff182400", "#ff352937", "#ff564f8c"), 0f, 0f, r, floatArrayOf(.89f, .97f, 1f))
  }

  /** Centre the actual ink, including accents and emoji. Reduce tracking and size to the
   *  14 console-unit floor, then narrow to the chord through the outermost ink corners. */
  private fun legend(label: FaceLegend, size: Float, face: Float, ink: Int, lit: Boolean) {
    // Match the stem weight of the reference rounded bold with the bundled Nunito face.
    val font = Fonts.rounded(920)
    val floor = 14f / unit
    val nominal = max(floor, size)
    val glow = color("#fafcff66")
    label.shape?.let {
      val path = FaceShapePaths.outline(it, 0f, 0f, font, nominal)
      shift(-.85f) { fill(path, "#000000b0") }
      if (lit) pen.fillGlow(c, path, ink, glow, 3.8f) else pen.fillPath(c, path, ink)
      return
    }
    val word = label.text ?: return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
      typeface = font
      textSize = nominal * pen.s
      letterSpacing = .092f
    }
    val room = face * 1.55f * pen.s
    var wide = paint.measureText(word)
    if (wide > room) {
      paint.letterSpacing = max(.025f, .092f * room / wide)
      wide = paint.measureText(word)
      paint.textSize = max(floor * pen.s, min(paint.textSize, paint.textSize * room / wide))
      wide = paint.measureText(word)
    }
    val bounds = Rect()
    paint.getTextBounds(word, 0, word.length, bounds)
    val r = .805f * face * pen.s
    val halfHeight = bounds.height() * .5f
    val chord = 2 * sqrt(max(1f, r * r - halfHeight * halfHeight))
    val sx = min(1f, min(room, chord) / max(wide, bounds.width().toFloat()))
    val center = pen.pt(0f, 0f)
    c.save()
    c.translate(center.x, center.y)
    c.scale(sx, 1f)
    // drawText drops the leading half of the tracking included by getTextBounds.
    val x = -bounds.exactCenterX() + paint.textSize * paint.letterSpacing * .5f
    val y = -bounds.exactCenterY()
    paint.color = color("#000000b0")
    c.drawText(word, x, y - .85f * pen.s, paint)
    if (lit) paint.setShadowLayer(Pen.layerShadowRadius(1.9f, pen.s), 0f, 0f, glow)
    paint.color = ink
    c.drawText(word, x, y, paint)
    c.restore()
  }

  /** The face and its word travel together. Both endpoints are rasterised at native size. */
  fun plunger(kind: CockpitCap, label: FaceLegend?, down: Boolean, on: Boolean, active: Boolean) {
    val depth = if (down) 1f else 0f
    val face = kind.face(depth)
    shift(capY(depth)) {
      cap(face, kind == CockpitCap.FIRE, down, active)
      val lit = active || on
      if (label != null) legend(label, kind.typeSize, face, kind.ink(lit), lit)
    }
  }
}
