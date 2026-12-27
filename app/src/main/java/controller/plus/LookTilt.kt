package controller.plus

import android.graphics.*
import android.view.Choreographer
import android.view.Surface
import kotlin.math.*

// Shine that follows the phone (Kaan, 21 Dec 2026: "work with accelerometer/gyro - shine differently
// when moved"). Polished metal mirrors the room as the phone turns: leaning it back or forward slides
// the light up or down, rolling it turns the light the other way, as a reflected horizon stays level.
// Glossy and see-through plastics keep their slow sheen and let it follow a move, then drift again.
// The numbers are the SDK's (web/look-tilt.mjs) and iOS's (LookTilt.swift), so a look shines alike.

/** Where a shiny look's light is: the metal's light (x across with the roll, y up with the lean,
 *  -1 to 1) and the sheen's move (the pose minus a slow follower, zero once the phone is still). */
data class LookLight(val x: Float = 0f, val y: Float = 0f, val mx: Float = 0f, val my: Float = 0f) {
  companion object {
    /** The light at the usual hold: the designed still look, as the store pictures show it. */
    val REST = LookLight()
  }
}

object LookTilt {
  /** Degrees of roll and of lean for the full move, the usual lean (degrees back from upright), the
   *  light's lag and the slow follower's (seconds), and the smallest change worth a redraw. */
  const val FULL_ROLL = 25.0; const val FULL_LEAN = 25.0; const val REST_LEAN = 40.0
  const val SETTLE = .12; const val DRIFT = 1.5; const val STEP = .01f
  /** How far the metal's light moves at a full tilt: up or down by MOVE_LEAN of the height, turned by
   *  MOVE_TURN degrees, the glints slid by MOVE_SLIDE of the width and leaning MOVE_LEAN2 radians more. */
  const val MOVE_LEAN = .08f; const val MOVE_TURN = 8f; const val MOVE_SLIDE = .06f; const val MOVE_LEAN2 = .14f

  private fun clamp(v: Double) = max(-1.0, min(1.0, v))
  /** The light a pose asks for. Gravity points down, in the screen's axes: x to the right of the
   *  picture, y up it, z out of the glass toward the player. */
  fun target(g: DeviceGravity): Pair<Float, Float> {
    val n = sqrt(g.x * g.x + g.y * g.y + g.z * g.z)
    if (!(n > 0)) return 0f to 0f
    val roll = asin(clamp(g.x / n)) * 180 / PI
    val lean = atan2(-g.z / n, -g.y / n) * 180 / PI
    return clamp(roll / FULL_ROLL).toFloat() to clamp((lean - REST_LEAN) / FULL_LEAN).toFloat()
  }
  /** Gravity in the device's axes (Core Motion's sign, DeviceGravity) turned into the picture's, as
   *  the display is turned. ROTATION_90 is the usual landscape, the phone's top to the left. */
  fun screenGravity(g: DeviceGravity, rotation: Int): DeviceGravity = when (rotation) {
    Surface.ROTATION_90 -> DeviceGravity(-g.y, g.x, g.z)
    Surface.ROTATION_270 -> DeviceGravity(g.y, -g.x, g.z)
    Surface.ROTATION_180 -> DeviceGravity(-g.x, -g.y, g.z)
    else -> g
  }
  /** True when the light moved enough to be worth a redraw. */
  fun moved(a: LookLight, b: LookLight) = abs(a.x - b.x) >= STEP || abs(a.y - b.y) >= STEP || abs(a.mx - b.mx) >= STEP || abs(a.my - b.my) >= STEP
  /** Looks whose light follows the phone: polished metal, gold keys, and the glossy and see-through sheens. */
  fun reacts(t: PadTheme) = t.texture == PadTheme.Texture.METAL || t.keyMetal != null ||
    // A matte shell has no gloss for the sheen to run along; its metal still catches the light.
    !t.matte && t.fx in listOf(PadTheme.FX.SHEEN, PadTheme.FX.CRYSTAL, PadTheme.FX.AFTERGLOW, PadTheme.FX.INDIGO)
  /** How far a glossy sweep follows a move, as a share of the body's width (at most 0.6 either way). */
  fun sheenShift(l: LookLight) = max(-.6f, min(.6f, l.mx * .6f + l.my * .3f))

  /**
   * The gloss sweep over a glossy shell, one on every platform (look-tilt.mjs SWEEP and sweepBand).
   * In layout units: a band from (middle - half, 0) to (middle + half, drop), clear at both ends and
   * the tint at [SWEEP_ALPHA] (of 255) in the middle. Its middle crosses from [SWEEP_LEAD] before
   * the shell's left edge to as far past its right in [SWEEP_PERIOD] ms; crystal is quicker and
   * brighter, Afterglow warm.
   */
  const val SWEEP_LEAD = 400f; const val SWEEP_HALF = 180f; const val SWEEP_DROP = 160f
  const val SWEEP_PERIOD = 7000L; const val SWEEP_CRYSTAL_PERIOD = 4500L
  const val SWEEP_ALPHA = 0x24; const val SWEEP_CRYSTAL_ALPHA = 0x47
  const val SWEEP_TINT = "#ffffff"; const val SWEEP_AFTERGLOW_TINT = "#ffd2a8"
  data class Sweep(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val tint: String, val alpha: Int)
  /** The sweep [time] ms into its run over a shell [width] layout units wide, moved along by the phone. */
  fun sweep(time: Long, width: Float, light: LookLight = LookLight(), fx: PadTheme.FX = PadTheme.FX.SHEEN): Sweep {
    val period = if (fx == PadTheme.FX.CRYSTAL) SWEEP_CRYSTAL_PERIOD else SWEEP_PERIOD
    val phase = (time % period).toDouble() / period
    val middle = (-SWEEP_LEAD + phase * (width + 2 * SWEEP_LEAD) + sheenShift(light).toDouble() * width).toFloat()
    return Sweep(middle - SWEEP_HALF, 0f, middle + SWEEP_HALF, SWEEP_DROP, if (fx == PadTheme.FX.AFTERGLOW) SWEEP_AFTERGLOW_TINT else SWEEP_TINT,
      if (fx == PadTheme.FX.CRYSTAL) SWEEP_CRYSTAL_ALPHA else SWEEP_ALPHA)
  }
}

/** Smooths the light so it glides, never jitters. The metal's light starts at the still look and
 *  follows the pose with a short lag; the sheen's move is the pose minus a slow follower. */
class LightFilter {
  private var light: DoubleArray? = null
  private val fast = DoubleArray(2); private val slow = DoubleArray(2)
  var last = LookLight.REST; private set
  fun step(target: Pair<Float, Float>, dt: Double): LookLight {
    val t = doubleArrayOf(target.first.toDouble(), target.second.toDouble())
    val l = light ?: DoubleArray(2).also { light = it; t.copyInto(fast); t.copyInto(slow) }
    val a = 1 - exp(-max(0.0, dt) / LookTilt.SETTLE); val b = 1 - exp(-max(0.0, dt) / LookTilt.DRIFT)
    for (k in 0..1) { l[k] += (t[k] - l[k]) * a; fast[k] += (t[k] - fast[k]) * a; slow[k] += (fast[k] - slow[k]) * b }
    last = LookLight(l[0].toFloat(), l[1].toFloat(), max(-1.0, min(1.0, fast[0] - slow[0])).toFloat(), max(-1.0, min(1.0, fast[1] - slow[1])).toFloat())
    return last
  }
  /** The light has caught up with the pose and the sheen's move has settled. */
  fun settled(target: Pair<Float, Float>): Boolean {
    val e = LookTilt.STEP / 2
    return abs(last.x - target.first) < e && abs(last.y - target.second) < e && abs(last.mx) < e && abs(last.my) < e
  }
  fun reset() { light = null; last = LookLight.REST }
}

/** The look's light on the controller: fed gravity while a shiny look is on screen, it glides at up to
 *  60 frames a second and stops when the light has settled, so a still phone draws nothing. */
class LookTiltDriver(private val onLight: (LookLight) -> Unit) {
  var rotation = Surface.ROTATION_90
  private val filter = LightFilter()
  private var pose: Pair<Float, Float>? = null
  var light = LookLight.REST; private set
  private var running = false
  private var last = 0L
  private var drawn = 0L
  private val frame = Choreographer.FrameCallback { now -> tick(now) }
  /** A gravity sample, in the device's axes. */
  fun feed(g: DeviceGravity) {
    val next = LookTilt.target(LookTilt.screenGravity(g, rotation))
    pose = next
    if (running || filter.settled(next)) return
    running = true; last = 0L
    Choreographer.getInstance().postFrameCallback(frame)
  }
  private fun tick(now: Long) {
    val p = pose ?: return halt()
    val dt = if (last > 0) min(.1, (now - last) / 1e9) else 1.0 / 60
    last = now
    val next = filter.step(p, dt)
    // At most 60 redraws a second, however fast the display.
    if (LookTilt.moved(next, light) && now - drawn >= 16_000_000L) { light = next; drawn = now; onLight(next) }
    if (filter.settled(p) && !LookTilt.moved(next, light)) halt() else Choreographer.getInstance().postFrameCallback(frame)
  }
  private fun halt() { running = false; last = 0L; Choreographer.getInstance().removeFrameCallback(frame) }
  /** Back to the still look; nothing more until the next sample. */
  fun stop() {
    halt(); filter.reset(); pose = null
    if (light != LookLight.REST) { light = LookLight.REST; onLight(light) }
  }
}

/** The looks' patterns, drawn as the SDK draws them (gamepad-paint.mjs): the same generator and seeds,
 *  so camo falls the same way in the browser and in both apps. Boxes are in design units. */
internal object LookPattern {
  /** The SDK's generator: a 32-bit linear congruential sequence from a fixed seed. */
  class Random(private var seed: Int) {
    fun next(): Double { seed = seed * 1664525 + 1013904223; return (seed.toLong() and 0xffffffffL).toDouble() / 4294967296.0 }
  }
  private val camoColours = listOf("#3b4529d9", "#8a7a4fd9", "#2c2a1ed9", "#56603dd9").map(Finishes::css)
  private val pixelColours = listOf("#3b4529", "#8a7a4f", "#2c2a1e", "#56603d").map(Finishes::css)
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

  /** Camo: seventy soft-edged patches, each in the next of the look's colours. */
  fun camo(c: Canvas, pen: Pen, box: RectF, pattern: List<Int>?) {
    val colours = pattern?.takeIf { it.isNotEmpty() } ?: camoColours
    val r = Random(19)
    for (i in 0 until 70) {
      val x = box.left + r.next() * box.width(); val y = box.top + r.next() * box.height(); val size = 18 + r.next() * 46
      val blob = Path()
      for (k in 0 until 9) {
        val a = k / 9.0 * PI * 2; val rr = size * (.6 + r.next() * .6)
        val px = (x + cos(a) * rr).toFloat(); val py = (y + sin(a) * rr * .7).toFloat()
        if (k == 0) blob.moveTo(px, py) else blob.lineTo(px, py)
      }
      blob.close(); pen.fillPath(c, blob, colours[i % colours.size])
    }
  }
  /** Pixel camouflage: camo patches on a grid of square pixels, the LCD's own kind of dot, drawn one
   *  rectangle per run of a colour, reaching a little into the next, so no hairline shows. */
  fun pixels(c: Canvas, pen: Pen, box: RectF, pattern: List<Int>?) {
    val colours = pattern?.takeIf { it.isNotEmpty() } ?: pixelColours
    val r = Random(23)
    val w = box.width().toDouble(); val h = box.height().toDouble()
    val cell = max(6.0, Math.round(w / 110).toDouble()); val cols = ceil(w / cell).toInt(); val rows = ceil(h / cell).toInt()
    if (cols <= 0 || rows <= 0) return
    val grid = IntArray(cols * rows) { -1 }
    for (i in 0 until 150) {
      val cx = r.next() * cols; val cy = r.next() * rows; val size = 1.2 + r.next() * 3.6; val ci = i % colours.size
      var y = floor(cy - size).toInt()
      while (y <= cy + size) {
        var x = floor(cx - size * 1.5).toInt()
        while (x <= cx + size * 1.5) {
          if (x >= 0 && y >= 0 && x < cols && y < rows) {
            val dx = (x - cx) / 1.5; val dy = y - cy
            if (dx * dx + dy * dy <= size * size * (.7 + r.next() * .6)) grid[y * cols + x] = ci
          }
          x++
        }
        y++
      }
    }
    for (y in 0 until rows) {
      var x = 0
      while (x < cols) {
        val ci = grid[y * cols + x]; var end = x + 1
        while (end < cols && grid[y * cols + end] == ci) end++
        if (ci >= 0) {
          val left = (box.left + x * cell).toFloat(); val top = (box.top + y * cell).toFloat()
          pen.fillPath(c, Path().apply { addRect(left, top, left + ((end - x) * cell + .6).toFloat(), top + (cell + .6).toFloat(), Path.Direction.CW) }, colours[ci])
        }
        x = end
      }
    }
  }
  /** The SDK's alpha steps (a colour's alpha written as two hex digits). */
  private fun alpha(c: Int, a: Float, strength: Float = 1f) = Color.argb((a * strength * 255).roundToInt(), Color.red(c), Color.green(c), Color.blue(c))
  /** Polished metal, as a curved shell mirrors a bright room: a wide soft light along the top, the
   *  floor's dark band across the middle with a faint bounce under it, and a narrow glint leaning
   *  down each grip, in the metal's own light and shadow (`pattern`). Drawn in design units on a canvas
   *  already mapped to them. At REST this is the designed still look. */
  fun metal(c: Canvas, box: RectF, outline: Path, t: PadTheme, light: LookLight) {
    if (t.texture != PadTheme.Texture.METAL) return
    // Matte metal is satin: its light is weaker and moves less (LookColour).
    val move = if (t.matte) LookColour.MATTE_MOTION else 1f; val strength = if (t.matte) LookColour.MATTE_METAL else 1f
    fun lit(c: Int, a: Float) = alpha(c, a, strength)
    val w = box.width(); val h = box.height(); val tx = light.x * move; val ty = light.y * move
    val glow = t.pattern?.getOrNull(0) ?: Color.WHITE; val dark = t.pattern?.getOrNull(1) ?: Color.BLACK
    val dy = ty * LookTilt.MOVE_LEAN * h; val turn = -tx * LookTilt.MOVE_TURN
    c.save(); c.clipPath(outline)
    c.save(); c.translate(box.left, box.top)
    if (turn != 0f) c.rotate(turn, w / 2, h / 2)
    fun band(y0: Float, y1: Float, colour: Int, stops: List<Pair<Float, Float>>) {
      val top = h * y0 + dy; val bottom = h * y1 + dy
      paint.shader = LinearGradient(0f, top, 0f, bottom, stops.map { lit(colour, it.second) }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
      c.drawRect(-w * .3f, top, w * 1.3f, bottom, paint)
    }
    band(0f, .44f, glow, listOf(0f to 0f, .32f to .8f, .5f to .5f, 1f to 0f))
    band(.38f, .8f, dark, listOf(0f to 0f, .5f to .42f, 1f to 0f))
    band(.76f, 1f, glow, listOf(0f to 0f, .55f to .32f, 1f to 0f))
    c.restore()
    val stops = listOf(0f to 0f, .42f to .1f, .5f to .55f, .58f to .1f, 1f to 0f)
    for ((x, lean) in listOf(.17f to 1f, .83f to -1f)) {
      c.save()
      c.translate(box.left + w * (x - tx * LookTilt.MOVE_SLIDE), box.top + h * .58f + dy)
      c.rotate(((lean * .42f - tx * LookTilt.MOVE_LEAN2) * 180 / PI).toFloat())
      paint.shader = LinearGradient(-w * .05f, 0f, w * .05f, 0f, stops.map { lit(glow, it.second) }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
      c.drawRect(-w * .05f, -h, w * .05f, h, paint)
      c.restore()
    }
    paint.shader = null
    c.restore()
  }
  /** A gold key catches the light as the phone tilts: a soft spot on the cap that grows with the tilt
   *  and moves against it. Nothing at the still look. */
  fun keyGlint(c: Canvas, pen: Pen, path: Path, cx: Float, cy: Float, r: Float, colour: Int?, light: LookLight) {
    val k = min(1f, hypot(light.x, light.y))
    if (colour == null || k < .01f) return
    pen.radial(c, path, intArrayOf(alpha(colour, (k * 127).roundToInt() / 255f), alpha(colour, 0f)), cx - light.x * r * .45f, cy + light.y * r * .45f, r * .7f)
  }
}
