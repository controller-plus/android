package controller.plus

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.Half
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The soft dark-grey glow under a controller's body, so a dark finish never vanishes into the
 * black screen. The numbers are the body-glow contract, shared with the browser, the desktop and
 * iPhone: colour #41414c, 90 % at the outline, a straight fall for the first 70 % of the way and
 * a flat landing on black 34 glow points out (one glow point is one design unit of the body, so
 * the glow scales with the controller). It is background: it never moves, and pressing, effects
 * and removed animations do not change it.
 *
 * Its falloff is made once per layout and laid out on the view at the screen's own resolution,
 * once; a frame only lays the finish's colour on through it. A finish changes that colour (the
 * shifted finishes below) for free, and only switching between solid and see-through plastic,
 * which cuts the glow, lays it out again.
 *
 * The averaged falloff, its layout on the view and the colour are kept in floating point (half
 * floats) until the colour goes on, which rounds each channel to the screen's 8 bits once. Laid
 * out and coloured in 8 bits, the roundings added up, and neighbouring pixels stepped by more than
 * the 2 levels the contract allows.
 */
class BodyGlow {
  private var field: Bitmap? = null
  private var shape: Any? = null
  private var unit = 1f
  private var cut: List<Path> = emptyList()
  /** The finish's colour laid through the falloff at the glow's opacity, by a colour matrix (it
   *  works in floating point; a blend-mode filter can drop to 8 bits first). */
  private val tint = Paint(Paint.FILTER_BITMAP_FLAG).apply { isDither = false }
  private var tinted = 0
  private val box = RectF()
  /** The falloff stretched onto the view for [laidFor], one pixel per device pixel, cut when [laidCut]. */
  private var laid: Bitmap? = null
  private val laidFor = Matrix()
  private var laidCut = false
  private var laidLeft = 0f
  private var laidTop = 0f
  private val stretch = Paint(Paint.FILTER_BITMAP_FLAG)
  private val cutter = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
  /** The colour of the game's player (see [Companion.player]), which takes the place of the finish's grey. */
  var player: Int? = null
  /** How many falloffs this glow has taken on (tests: once per layout). */
  var fields = 0
    private set
  /** How many times it was laid out on the view (tests: once per layout and solid/see-through switch). */
  var laidOut = 0
    private set
  /** Tests only: leaves the screen black, to compare a body with and without its glow. */
  internal var hidden = false

  /** Forgets the falloff (it may be shared with another view through the cache, so it is not recycled). */
  fun clear() { field = null; shape = null; laid = null }

  /**
   * Draws the glow around the union of [silhouette] (design units) over a design canvas of
   * [width] x [height] that [mapping] puts on the view; [unit] is design units per glow point.
   * [seeThrough] lists the bodies the glow stops at when the plastic lets light through (the
   * flaps, which move, get backings instead). [shape] is any object that is replaced when the
   * outline changes. [retain] is false for a one-off painting at another scale (a capture, a
   * test's reference), which is drawn straight from the falloff and leaves the view's alone.
   * [surface] names the drawn surface ("wheel", "flight") whose glow may be lighter ([SEAMS]).
   */
  fun draw(c: Canvas, shape: Any, width: Float, height: Float, mapping: Matrix, theme: PadTheme, unit: Float = 1f,
           retain: Boolean = true, surface: String? = null, seeThrough: () -> List<Path> = { emptyList() }, silhouette: () -> List<Path>) {
    if (width < 1 || height < 1 || hidden) return
    if (field == null || this.shape !== shape || this.unit != unit) {
      clear()
      val paths = silhouette()
      if (paths.isEmpty()) return
      field = cached(paths, width, height, unit)
      fields++
      this.shape = shape
      this.unit = unit
      cut = seeThrough()
    }
    val falloff = field ?: return
    val colour = player ?: color(theme, surface)
    if (tint.colorFilter == null || tinted != colour) {
      tinted = colour
      tint.colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
        Color.red(colour) / 255f, 0f, 0f, 0f, 0f,
        0f, Color.green(colour) / 255f, 0f, 0f, 0f,
        0f, 0f, Color.blue(colour) / 255f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f)))
    }
    tint.alpha = (OPACITY * 255).roundToInt()
    val cutting = seeThrough(theme) && cut.isNotEmpty()
    box.set(-MARGIN * unit, -MARGIN * unit, (falloff.width - MARGIN) * unit, (falloff.height - MARGIN) * unit)
    mapping.mapRect(box)
    if (!retain) {
      c.save()
      if (cutting) for (path in cut) c.clipOutPath(Path(path).apply { transform(mapping) })
      c.drawBitmap(falloff, null, box, tint)
      c.restore()
      return
    }
    var sprite = laid
    if (sprite == null || laidFor != mapping || laidCut != cutting) {
      // Stretched once, straight-line between the falloff's pixels, at whole-pixel offsets so a
      // frame draws it pixel for pixel. See-through plastic keeps the black screen behind it: the
      // glow is cut away where it lies under a see-through body.
      val left = floor(box.left); val top = floor(box.top)
      sprite = Bitmap.createBitmap(max(1, ceil(box.right - left).toInt()), max(1, ceil(box.bottom - top).toInt()), Bitmap.Config.RGBA_F16, true,
        ColorSpace.get(ColorSpace.Named.EXTENDED_SRGB))
      val on = Canvas(sprite)
      on.translate(-left, -top)
      on.drawBitmap(falloff, null, box, stretch)
      if (cutting) for (path in cut) on.drawPath(Path(path).apply { transform(mapping) }, cutter)
      laid = sprite; laidFor.set(mapping); laidCut = cutting; laidLeft = left; laidTop = top
      laidOut++
    }
    c.drawBitmap(sprite, laidLeft, laidTop, tint)
  }

  companion object {
    const val EXTENT = 34f
    const val OPACITY = .9f
    const val RAMP = .7f
    /** Glow points the falloff reaches past each edge of the design canvas: its own edges, where the
     *  averaging and the stretching have no neighbours, stay off the screen. */
    const val MARGIN = 4
    /**
     * Opacity [d] glow points outside the outline. With `s = d / 34` and `m = 2 / 1.7`: a ramp
     * `0.9 (1 - m s)` up to `s = 0.7`, then `0.9 m (1 - s)² / 0.6`, which meets the ramp at its
     * own slope and lands on zero flat.
     */
    fun alpha(d: Float): Float {
      val s = min(1f, max(0f, d) / EXTENT); val m = 2 / (1 + RAMP)
      return OPACITY * if (s <= RAMP) 1 - m * s else m * (1 - s) * (1 - s) / (2 * (1 - RAMP))
    }
    /**
     * Bodies whose own edge is the plain glow's grey along a long stretch of the outline: their
     * glow moves by the smallest step that separates them on every shape at two and three device
     * pixels per dp, the same on every channel. Keyed by the body, so a mix that uses one of them
     * has the same glow. (LooksPolishInstrumentation glowRange lists, shape by shape, every shift
     * that separates a body; the matrices check the result.)
     * - Slate -5: its shadowed lower edge along the bottom of the two-stick pad.
     * - Smoke +5: the dash's lower edge on the wheel.
     */
    var SHIFTS = mapOf("slate" to -5, "smoke" to 5)
      internal set
    /**
     * On the wheel and the flight stick only: bodies whose dash's shadowed lower edge is the glow's
     * grey where it faces the lit seam between the dash and the modules under it (Graphite, 287
     * points at 0; Midnight Six, 214) or whose see-through plastic over black is (Crystal, 394).
     * There their glow is a lighter grey, the same on every channel: on each surface the smallest
     * shift that separates them at two and three pixels per dp with a level to spare (Graphite on
     * the wheel separates at 17 and 18 only; 18 leaves its longest crossing 45 points of the 48
     * allowed). Elsewhere they keep the plain glow: on the gamepad and
     * the Remote a glow point is fewer pixels at two pixels per dp, and a grey this light would
     * step by more than the 2 levels the contract allows.
     */
    var SEAMS = mapOf(
      "wheel" to mapOf("graphite" to 18, "midnight-six" to 12, "crystal" to 14),
      "flight" to mapOf("graphite" to 16, "midnight-six" to 12, "crystal" to 9))
      internal set
    /** The glow's colour for [theme] on [surface] ("wheel", "flight"; null for the gamepad and the
     *  Remote). A shell in the player's own colour has the plain glow: its light rim
     *  ([LookColour.rim]) is judged against that, and a designed body's shift was tuned for that body alone. */
    fun color(theme: PadTheme, surface: String? = null): Int {
      val shift = if ("body" in theme.ownColours) 0 else surface?.let { SEAMS[it]?.get(theme.sourceBody) } ?: SHIFTS[theme.sourceBody] ?: 0
      return Color.rgb(65 + shift, 65 + shift, 76 + shift)
    }
    /** The brightest a player's colour glows, on the scale of 0 to 255: a pale body keeps its own edge. */
    const val BRIGHTEST = 150.0
    private fun brightness(c: DoubleArray) = .2126 * c[0] + .7152 * c[1] + .0722 * c[2]
    /**
     * The glow for a player's colour, a view's `playerColor` ("#22c7b8"): people in one room see at
     * once whose phone is whose. The hue stays. A colour darker than the plain glow is lifted to its
     * brightness, so a dark body stays apart from the black screen, and one above [BRIGHTEST] comes
     * down to it. Black has no hue to show and anything else is no colour: null, the finish's own
     * grey. The browser and iPhone compute the same levels.
     */
    fun player(value: Any?): Int? {
      val text = value as? String ?: return null
      if (text.length != 7 || text[0] != '#' || !text.drop(1).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
      val number = text.drop(1).toInt(16)
      val own = doubleArrayOf((number shr 16).toDouble(), (number shr 8 and 255).toDouble(), (number and 255).toDouble())
      val light = brightness(own); val least = brightness(doubleArrayOf(65.0, 65.0, 76.0))
      if (light < 4) return null
      val by = min(BRIGHTEST, max(least, light)) / light
      val scaled = DoubleArray(3) { min(255.0, own[it] * by) }; val reached = brightness(scaled)
      // A pure red or blue is dark even at full strength: some white makes up the rest.
      val white = if (reached < least) (least - reached) / (255 - reached) else 0.0
      val (r, g, b) = scaled.map { (it + (255 - it) * white).roundToInt() }
      return (255 shl 24) or (r shl 16) or (g shl 8) or b
    }
    /**
     * See-through plastic must look exactly as it did on the black screen: the glow stops at the
     * edge of a see-through body, and a see-through flap gets a black backing of its own.
     */
    fun seeThrough(theme: PadTheme) = Color.alpha(theme.bodyTop) < 255 || Color.alpha(theme.bodyBottom) < 255 || Color.alpha(theme.bumper) < 255

    private class Entry(val key: String, val field: Bitmap)
    private val recent = ArrayDeque<Entry>()
    /**
     * The last few falloffs, by outline, size and scale: a pad switching to the console while a
     * menu is open, and back, makes each only once.
     */
    fun cached(silhouette: List<Path>, width: Float, height: Float, unit: Float): Bitmap = synchronized(recent) {
      val key = buildString {
        append(width).append('x').append(height).append('/').append(unit)
        for (p in silhouette) append('|').append(p.fillType).append(':').append(p.approximate(.25f).contentHashCode())
      }
      recent.firstOrNull { it.key == key }?.let { recent.remove(it); recent.addLast(it); return it.field }
      val made = field(silhouette, width, height, unit)
      recent.addLast(Entry(key, made))
      // Dropped, never recycled: a view may still be drawing it.
      while (recent.size > 6) recent.removeFirst()
      made
    }

    /**
     * The falloff around the union of [silhouette] (design units) over a [width] x [height]
     * design canvas and [MARGIN] glow points past each of its edges, one pixel per glow point
     * ([unit] design units), in half floats: white at the opacity relative to the 0.9 at the
     * outline, premultiplied, all of it inside the silhouette. It holds no colour, so one falloff
     * serves every finish, and stretching it loses nothing: the colour goes on at the screen's own
     * resolution.
     *
     * Made the way the browser makes it: antialiased contours, widest first, painted opaque
     * (translucent strokes would add up their rounding), stroked with round joins and caps at twice
     * the distance they stand for; then every path filled on its own (one fill of paths wound
     * opposite ways would cancel where they overlap); then a 1-2-1 average each way, which evens out
     * where a contour falls inside a pixel along a slanted outline.
     */
    fun field(silhouette: List<Path>, width: Float, height: Float, unit: Float = 1f): Bitmap {
      val w = max(1, ceil(width / unit).toInt()) + 2 * MARGIN; val h = max(1, ceil(height / unit).toInt()) + 2 * MARGIN
      val contours = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
      val c = Canvas(contours)
      val toField = Matrix().apply { setScale(1 / unit, 1 / unit); postTranslate(MARGIN.toFloat(), MARGIN.toFloat()) }
      val paths = silhouette.map { Path(it).apply { transform(toField) } }
      val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
      }
      val count = EXTENT.toInt() * 4; val step = EXTENT / count
      for (i in count downTo 1) {
        paint.alpha = (alpha((i - .5f) * step) / OPACITY * 255).roundToInt()
        paint.strokeWidth = 2 * i * step
        for (path in paths) c.drawPath(path, paint)
      }
      paint.style = Paint.Style.FILL
      paint.alpha = 255
      for (path in paths) c.drawPath(path, paint)
      // The 1-2-1 average, each way, in floating point; kept in half floats (premultiplied white),
      // so the stretch onto the view interpolates it without rounding to 8 bits.
      val levels = java.nio.ByteBuffer.allocate(contours.rowBytes * h)
      contours.copyPixelsToBuffer(levels)
      val row = contours.rowBytes
      val a = FloatArray(w * h) { (levels.get((it / w) * row + it % w).toInt() and 0xff) / 255f }
      val b = FloatArray(w * h)
      for (y in 0 until h) for (x in 0 until w) { val i = y * w + x; b[i] = (a[y * w + max(0, x - 1)] + 2 * a[i] + a[y * w + min(w - 1, x + 1)]) / 4 }
      val out = Bitmap.createBitmap(w, h, Bitmap.Config.RGBA_F16, true, ColorSpace.get(ColorSpace.Named.EXTENDED_SRGB))
      val bytes = ByteBuffer.allocate(out.byteCount).order(ByteOrder.LITTLE_ENDIAN)
      val halves = bytes.asShortBuffer(); val stride = out.rowBytes / 2
      for (y in 0 until h) for (x in 0 until w) {
        val v = Half.toHalf(((b[max(0, y - 1) * w + x] + 2 * b[y * w + x] + b[min(h - 1, y + 1) * w + x]) / 4).coerceIn(0f, 1f))
        val at = y * stride + x * 4
        halves.put(at, v); halves.put(at + 1, v); halves.put(at + 2, v); halves.put(at + 3, v)
      }
      out.copyPixelsFromBuffer(bytes)
      return out
    }
  }
}
