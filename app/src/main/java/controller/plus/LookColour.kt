package controller.plus

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Colours, surface and rim for looks (Kaan, 21 Dec 2026: "support RGB for each ... and maybe a
 * finnish too (glossy - matte) - matte looking grainy"). Every look has four colour slots, a
 * Glossy or Matte surface, and a thin light rim where a dark body would meet the glow around it.
 *
 * The SDK's web/look-colour.mjs with the same maths and numbers, on the same #rrggbb strings: the
 * SDK's testing/look-colour-vectors.json holds results that the browser and both apps reproduce
 * byte for byte (LookColourTest). Powers of three are products, the steps run in the same order,
 * and cube roots and powers are fdlibm's ([StrictMath]), as in the browser's engine.
 */
object LookColour {
  /** The four colour slots, in the order `look-colours` lists them. */
  val SLOTS = listOf("body", "buttons", "dpad", "accent")
  val SURFACES = listOf("glossy", "matte")
  /** The settings row's value when a look has no colours of its own (a row's choices are never empty). */
  const val DESIGNED = "designed"

  // The colours value

  private val HEX = Regex("#[0-9a-f]{6}")
  fun isColour(value: String) = HEX.matches(value)
  /** `look-colours`: "" or four comma-separated entries, each "" or #rrggbb, at least one set. */
  fun parse(value: String): Map<String, String> {
    val parts = value.split(',')
    if (parts.size != 4 || parts.any { it.isNotEmpty() && !isColour(it) } || parts.all { it.isEmpty() }) return emptyMap()
    return SLOTS.indices.filter { parts[it].isNotEmpty() }.associate { SLOTS[it] to parts[it] }
  }
  fun valid(value: String): Boolean {
    if (value.isEmpty()) return true
    val parts = value.split(',')
    return parts.size == 4 && parts.all { it.isEmpty() || isColour(it) } && parts.any { it.isNotEmpty() }
  }
  fun format(colours: Map<String, String?>): String {
    val parts = SLOTS.map { slot -> colours[slot]?.takeIf(::isColour) ?: "" }
    return if (parts.any { it.isNotEmpty() }) parts.joinToString(",") else ""
  }

  // sRGB and OKLab (Björn Ottosson, 2020)

  private const val DIGITS = "0123456789abcdef"
  /** Two lowercase hex digits. */
  fun byte(n: Int): String { val v = n.coerceIn(0, 255); return "${DIGITS[v shr 4]}${DIGITS[v and 15]}" }
  /** One channel of #rrggbb or #rrggbbaa, 0 to 255 ([i] 3 is the alpha). */
  fun channel(hex: String, i: Int): Double {
    if (hex.length < 3 + i * 2) return 0.0
    fun digit(c: Char) = when (c) { in 'a'..'f' -> c - 'a' + 10; in 'A'..'F' -> c - 'A' + 10; else -> c - '0' }
    return (digit(hex[1 + i * 2]) * 16 + digit(hex[2 + i * 2])).toDouble()
  }
  /** An ARGB colour as the shared catalogue writes it: #rrggbb, and #rrggbbaa when not opaque. */
  fun hexAlphaOf(c: Int): String { val a = (c ushr 24) and 255; return rgbOf(c) + if (a < 255) byte(a) else "" }
  /** An ARGB colour as #rrggbb. */
  fun rgbOf(c: Int) = "#" + byte((c shr 16) and 255) + byte((c shr 8) and 255) + byte(c and 255)
  /** #rrggbb or #rrggbbaa as an ARGB colour. */
  fun colourOf(hex: String): Int {
    val a = if (hex.length == 9) channel(hex, 3).toInt() else 255
    return (a shl 24) or (channel(hex, 0).toInt() shl 16) or (channel(hex, 1).toInt() shl 8) or channel(hex, 2).toInt()
  }
  private fun toLinear(value: Double): Double { val v = value / 255; return if (v <= 0.04045) v / 12.92 else StrictMath.pow((v + 0.055) / 1.055, 2.4) }
  private fun fromLinear(v: Double) = if (v <= 0.0031308) 12.92 * v else 1.055 * StrictMath.pow(v, 1 / 2.4) - 0.055
  fun oklab(hex: String): DoubleArray {
    val r = toLinear(channel(hex, 0)); val g = toLinear(channel(hex, 1)); val b = toLinear(channel(hex, 2))
    val l = StrictMath.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = StrictMath.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = StrictMath.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    return doubleArrayOf(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
      1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
      0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
  }
  private fun linearOf(lightness: Double, a: Double, b: Double): DoubleArray {
    val l = lightness + 0.3963377774 * a + 0.2158037573 * b; val m = lightness - 0.1055613458 * a - 0.0638541728 * b; val s = lightness - 0.0894841775 * a - 1.2914855480 * b
    val l3 = l * l * l; val m3 = m * m * m; val s3 = s * s * s
    return doubleArrayOf(4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3,
      -1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3,
      -0.0041960863 * l3 - 0.7034186147 * m3 + 1.7076147010 * s3)
  }
  private const val GAMUT = 1e-9
  private fun inside(rgb: DoubleArray) = rgb.all { it >= -GAMUT && it <= 1 + GAMUT }
  /** An OKLab colour as #rrggbb: lightness clamped, then chroma halved toward grey (20 steps) until
   *  it is a colour the screen can show, at the same lightness and hue. */
  fun hexOf(lightness: Double, a: Double, b: Double): String {
    val l = min(1.0, max(0.0, lightness))
    var rgb = linearOf(l, a, b)
    if (!inside(rgb)) {
      var lo = 0.0; var hi = 1.0
      repeat(20) { val mid = (lo + hi) / 2; if (inside(linearOf(l, a * mid, b * mid))) lo = mid else hi = mid }
      rgb = linearOf(l, a * lo, b * lo)
    }
    return "#" + rgb.joinToString("") { byte((min(1.0, max(0.0, fromLinear(min(1.0, max(0.0, it))))) * 255).roundToInt()) }
  }
  private fun chroma(c: DoubleArray) = sqrt(c[1] * c[1] + c[2] * c[2])
  private fun smooth(from: Double, to: Double, x: Double): Double { val t = min(1.0, max(0.0, (x - from) / (to - from))); return t * t * (3 - 2 * t) }
  /** True when the set's colourful members spread over more than 90 degrees of hue (Classic's four
   *  buttons, Pop Camo's patches): such a set takes the new colour for every member. */
  fun manyHues(labs: List<DoubleArray>): Boolean {
    val hues = labs.filter { chroma(it) >= 0.04 }.map { (StrictMath.atan2(it[2], it[1]) * 180 / Math.PI + 360) % 360 }.sorted()
    if (hues.size < 2) return false
    var gap = hues[0] + 360 - hues[hues.size - 1]
    for (i in 1 until hues.size) gap = max(gap, hues[i] - hues[i - 1])
    return 360 - gap > 90
  }
  /**
   * A recolouring for a set of colours whose first member is its base: the base becomes [target]
   * and every member keeps its step of lightness from the base (camo patches, metal light and
   * shadow, a darker well), and its offset of colour, turned with the hue. Returns a function that
   * recolours any colour (#rrggbb or #rrggbbaa, alpha kept) as a member of that set.
   */
  fun recolouring(set: List<String>, target: String): (String) -> String {
    val labs = set.map { oklab(it.take(7)) }; val base = labs[0]; val n = oklab(target)
    var dmin = 0.0; var dmax = 0.0
    for (c in labs) { val d = c[0] - base[0]; if (d < dmin) dmin = d; if (d > dmax) dmax = d }
    val darker = if (dmin < 0) min(1.0, n[0] / -dmin) else 1.0; val lighter = if (dmax > 0) min(1.0, (1 - n[0]) / dmax) else 1.0
    val many = manyHues(labs); val cB = chroma(base); val cN = chroma(n)
    val w = smooth(0.01, 0.04, min(cB, cN))
    val cos = if (w > 0) (base[1] * n[1] + base[2] * n[2]) / (cB * cN) else 1.0; val sin = if (w > 0) (base[1] * n[2] - base[2] * n[1]) / (cB * cN) else 0.0
    return { colour ->
      val c = oklab(colour.take(7)); val d = c[0] - base[0]; val l = n[0] + d * (if (d < 0) darker else lighter)
      val alpha = colour.drop(7)
      if (many) hexOf(l, n[1], n[2]) + alpha else {
        val oa = c[1] - base[1]; val ob = c[2] - base[2]; val ta = oa * cos - ob * sin; val tb = oa * sin + ob * cos
        hexOf(l, n[1] + oa + (ta - oa) * w, n[2] + ob + (tb - ob) * w) + alpha
      }
    }
  }
  fun recolourSet(set: List<String>, target: String): List<String> = set.map(recolouring(set, target))

  // Contrast as the mixes judge it: WCAG luminance, black or white ink

  private fun luminance(hex: String): Double {
    fun lin(value: Double): Double { val v = value / 255; return if (v <= 0.04045) v / 12.92 else StrictMath.pow((v + 0.055) / 1.055, 2.4) }
    return 0.2126 * lin(channel(hex, 0)) + 0.7152 * lin(channel(hex, 1)) + 0.0722 * lin(channel(hex, 2))
  }
  fun contrast(a: String, b: String): Double { val x = luminance(a.take(7)); val y = luminance(b.take(7)); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }
  fun inkOn(c: String) = if (contrast(c, "#000000") >= contrast(c, "#ffffff")) "#000000" else "#ffffff"
  /** Designed ink stays while it reads at 3:1; otherwise black or white. */
  fun keepInk(ink: String, on: String) = if (contrast(ink, on) >= 3) ink else inkOn(on)
  fun half(a: String, b: String) = "#" + (0..2).joinToString("") { byte(((channel(a, it) + channel(b, it)) / 2).roundToInt()) }

  /** The camo and pixel camo patches of a look that names none (LookPattern's own colours). */
  val DEFAULT_CAMO = listOf("#3b4529d9", "#8a7a4fd9", "#2c2a1ed9", "#56603dd9")
  val DEFAULT_PIXELS = listOf("#3b4529", "#8a7a4f", "#2c2a1e", "#56603d")

  // The picker's three bars: hue (degrees), strength and light (percent)

  enum class Bar { HUE, STRENGTH, LIGHT }
  fun hsl(hex: String): List<Int> {
    val r = channel(hex, 0) / 255; val g = channel(hex, 1) / 255; val b = channel(hex, 2) / 255
    val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val l = (mx + mn) / 2; val d = mx - mn
    if (d == 0.0) return listOf(0, 0, (l * 100).roundToInt())
    val s = d / (1 - abs(2 * l - 1))
    val h = if (mx == r) ((g - b) / d + 6) % 6 else if (mx == g) (b - r) / d + 2 else (r - g) / d + 4
    return listOf((h * 60).roundToInt() % 360, (s * 100).roundToInt(), (l * 100).roundToInt())
  }
  fun hexOfHsl(hue: Int, strength: Int, light: Int): String {
    val h = (((hue % 360) + 360) % 360).toDouble(); val s = strength.coerceIn(0, 100) / 100.0; val l = light.coerceIn(0, 100) / 100.0
    val c = (1 - abs(2 * l - 1)) * s; val x = c * (1 - abs((h / 60) % 2 - 1)); val m = l - c / 2
    val rgb = if (h < 60) listOf(c, x, 0.0) else if (h < 120) listOf(x, c, 0.0) else if (h < 180) listOf(0.0, c, x)
      else if (h < 240) listOf(0.0, x, c) else if (h < 300) listOf(x, 0.0, c) else listOf(c, 0.0, x)
    return "#" + rgb.joinToString("") { byte(((it + m) * 255).roundToInt()) }
  }
  /** Each bar's colours, left to right, for the glass. */
  fun barStops(bar: Bar, v: List<Int>): List<String> = when (bar) {
    Bar.HUE -> listOf(0, 60, 120, 180, 240, 300, 360).map { hexOfHsl(it, 100, 50) }
    Bar.STRENGTH -> listOf(hexOfHsl(v[0], 0, v[2]), hexOfHsl(v[0], 50, v[2]), hexOfHsl(v[0], 100, v[2]))
    Bar.LIGHT -> listOf(hexOfHsl(v[0], v[1], 0), hexOfHsl(v[0], v[1], 50), hexOfHsl(v[0], v[1], 100))
  }
  fun barAt(bar: Bar, v: List<Int>): Float = if (bar == Bar.HUE) v[0] / 359f else (if (bar == Bar.STRENGTH) v[1] else v[2]) / 100f
  /** One step of a bar: hue wraps round, strength and light stop at their ends. */
  fun stepBar(bar: Bar, v: List<Int>, delta: Int): List<Int> = when (bar) {
    Bar.HUE -> listOf(((v[0] + delta) % 360 + 360) % 360, v[1], v[2])
    Bar.STRENGTH -> listOf(v[0], (v[1] + delta).coerceIn(0, 100), v[2])
    Bar.LIGHT -> listOf(v[0], v[1], (v[2] + delta).coerceIn(0, 100))
  }
  /** Holding left or right on a bar: the first repeat after [REPEAT_DELAY] ms, then every
   *  [REPEAT_EVERY] ms, [REPEAT_FAST] steps at a time once held for [REPEAT_AFTER] ms. */
  const val REPEAT_DELAY = 350L
  const val REPEAT_EVERY = 50L
  const val REPEAT_AFTER = 1200L
  const val REPEAT_FAST = 5

  // Matte

  /** The shell's shine, reflections and their moves on a matte shell (Glossy is 1 everywhere): no
   *  sheen sweep, a softer highlight and edge light, and a weaker, slower metal light. */
  const val MATTE_SWEEP = 0f
  const val MATTE_HIGHLIGHT = .35f
  const val MATTE_EDGE = .55f
  const val MATTE_METAL = .3f
  const val MATTE_MOTION = .35f
  /** The grain on a matte shell: one tile of [GRAIN_SIZE] design points, a cell per point. */
  const val GRAIN_SIZE = 64
  const val GRAIN_SEED = 29L
  const val GRAIN_AMPLITUDE = 28
  /** The tile as RGBA bytes (not premultiplied), rows top first: white or black cells, each with its own small alpha. */
  fun grainTile(): IntArray {
    val n = GRAIN_SIZE; val out = IntArray(n * n * 4); var seed = GRAIN_SEED
    for (i in 0 until n * n) {
      seed = (seed * 1664525 + 1013904223) and 0xffffffffL; val a = (seed ushr 24).toInt()
      seed = (seed * 1664525 + 1013904223) and 0xffffffffL; val b = (seed ushr 24).toInt()
      val s = a + b - 255; val alpha = (abs(s) * GRAIN_AMPLITUDE + 127) / 255; val v = if (s > 0) 255 else 0
      out[i * 4] = v; out[i * 4 + 1] = v; out[i * 4 + 2] = v; out[i * 4 + 3] = if (s == 0) 0 else alpha
    }
    return out
  }
  /** The tile as a bitmap (Android premultiplies it), laid in design units by [paintGrain]. */
  private val grainBitmap: Bitmap by lazy {
    val n = GRAIN_SIZE; val tile = grainTile()
    Bitmap.createBitmap(IntArray(n * n) { i -> (tile[i * 4 + 3] shl 24) or (tile[i * 4] shl 16) or (tile[i * 4 + 1] shl 8) or tile[i * 4 + 2] }, n, n, Bitmap.Config.ARGB_8888)
  }
  private val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
  /** The matte grain inside an outline (design units): fixed to the shell, so it never moves or flickers. */
  fun paintGrain(c: Canvas, pen: Pen, path: Path) {
    grainPaint.shader = BitmapShader(grainBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply { setLocalMatrix(pen.m) }
    c.drawPath(pen.dev(path), grainPaint)
    grainPaint.shader = null
  }

  // The light rim

  /**
   * Where a shell's edge, as lit and shaded, comes within [RIM_NEAR] levels of the glow beside it
   * (two points out, as the glow checks look), a line of the shell's own colour, lighter, runs
   * inside the outline: [RIM_WIDTH] design points, with a softer [RIM_SOFT] point inside it. It
   * narrows to nothing by [RIM_FAR] levels, so light shells keep their approved look. The glow it
   * is judged against is the plain one, without the small shifts each painter tunes for itself
   * ([BodyGlow.SHIFTS]), so every platform draws the same rim for the same look.
   */
  const val RIM_NEAR = 10.0
  const val RIM_FAR = 18.0
  const val RIM_LIFT = .17
  const val RIM_STEP = .08
  const val RIM_CHROMA = .8
  const val RIM_WIDTH = 3.0
  const val RIM_SOFT = 1.0
  const val RIM_ALPHA = .9f
  const val RIM_SOFT_ALPHA = .35f
  val RIM_SHADES = listOf(1.0, .84, .68)
  /** The plain glow's colour and its edge as drawn (#41414c at 0.9 over black). */
  const val GLOW_COLOUR = "#41414c"
  private const val GLOW_OPACITY = .9
  val GLOW_EDGE = "#" + (0..2).joinToString("") { byte((channel(GLOW_COLOUR, it) * GLOW_OPACITY).roundToInt()) }
  /** The glow's opacity [d] points out ([BodyGlow.alpha], in the browser's double precision). */
  fun glowAlpha(d: Double): Double {
    val s = min(1.0, max(0.0, d) / 34.0); val ramp = .7; val m = 2 / (1 + ramp)
    return GLOW_OPACITY * if (s <= ramp) 1 - m * s else m * (1 - s) * (1 - s) / (2 * (1 - ramp))
  }
  data class Rim(val top: String, val bottom: String, val width: Double, val soft: Double)
  /**
   * The + in the logo, one rule on every platform (look-colour.mjs PLUS and plusColour): the
   * player's own accent colour; else in a mix the print; else Classic's red on a look without an
   * effect, and the effect's first colour or the print on one with an effect. Where that colour is
   * close to the body (OKLab distance under [PLUS_NEAR] from the shell's top over the black screen,
   * as on a red Chrome or Classic) the plus takes the print colour, so it never melts into the body.
   */
  const val PLUS_RED = "#c8323a"
  const val PLUS_NEAR = .15
  fun plusColour(t: PadTheme): Int {
    val own = t.plus ?: if (t.mixed) t.print else if (t.fx == PadTheme.FX.NONE) colourOf(PLUS_RED) else (t.accent.firstOrNull() ?: t.print)
    val a = oklab(rgbOf(own)); val b = oklab(over(hexAlphaOf(t.bodyTop), "#000000"))
    return if (sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) }) < PLUS_NEAR) t.print else own
  }
  /** The parts of a shell the rim is judged on, as the shared catalogue writes colours. */
  data class Shell(val top: String, val bottom: String, val bumper: String, val split: List<String>, val texture: PadTheme.Texture, val pattern: List<String>)
  /** A colour over another, as the screen shows it (#rrggbbaa over #rrggbb). */
  fun over(colour: String, under: String): String {
    val a = if (colour.length == 9) channel(colour, 3) / 255 else 1.0
    return "#" + (0..2).joinToString("") { byte((channel(colour, it) * a + channel(under, it) * (1 - a)).roundToInt()) }
  }
  /** The colours of a shell that can reach its outline, as the screen shows them. */
  /** A metal's bands as its light paints them, at their strongest: its light up to .8 over the top, .55
   *  over the middle (the glints) and .32 over the bottom, its dark up to .42 over the bottom (pattern
   *  entry, shell under it, alpha byte). A band fades in, so the edge shows every step between the shell
   *  and the band: on a near-black shell a light band passes the glow's grey (the browser's METAL_EDGE). */
  val METAL_EDGE = listOf(Triple(0, "top", 204), Triple(0, "mid", 140), Triple(0, "bottom", 82), Triple(1, "bottom", 107))
  fun metalEdgeColours(s: Shell, top: String, mid: String, bottom: String): List<String> {
    val out = mutableListOf<String>()
    for ((band, at, peak) in METAL_EDGE) {
      val colour = (s.pattern.getOrNull(band) ?: if (band == 0) "#ffffff" else "#000000").take(7)
      val under = when (at) { "top" -> top; "mid" -> mid; else -> bottom }
      // A tenth of the way at a time, in whole alpha levels, up to the band's own strength.
      var k = 1
      while (true) {
        val a = minOf((k * 255 + 5) / 10, peak)
        out += over(colour + byte(a), under)
        if (a == peak) break
        k++
      }
    }
    return out
  }
  fun edgeColours(s: Shell): List<String> {
    val top = over(s.top, "#000000"); val bottom = over(s.bottom, "#000000"); val mid = half(top, bottom)
    val solid = listOf(top, bottom) + (listOf(s.bumper) + s.split).map { over(it, "#000000") }
    val pattern = when (s.texture) {
      PadTheme.Texture.METAL -> metalEdgeColours(s, top, mid, bottom)
      PadTheme.Texture.CAMO, PadTheme.Texture.DIGITAL -> s.pattern.map { over(it, mid) }
      else -> emptyList()
    }
    return solid + pattern
  }
  /** How close a shell's edge comes to the glow: the smallest largest-channel difference, in levels. */
  fun edgeDistance(s: Shell): Double {
    val a = glowAlpha(2.0); val g = (0..2).map { channel(GLOW_COLOUR, it) * a }
    var least = Double.POSITIVE_INFINITY
    for (c in edgeColours(s)) for (f in RIM_SHADES) {
      val d = max(abs(channel(c, 0) * f - g[0]), max(abs(channel(c, 1) * f - g[1]), abs(channel(c, 2) * f - g[2])))
      if (d < least) least = d
    }
    return least
  }
  private fun lifted(colour: String, floor: Double): String { val c = oklab(colour); return hexOf(max(c[0] + RIM_STEP, floor), c[1] * RIM_CHROMA, c[2] * RIM_CHROMA) }
  private fun thousandths(v: Double) = Math.round(v * 1000) / 1000.0
  /** The rim for a shell: its colour at the top and at the bottom, and its width in design points (0: no rim). */
  fun rim(s: Shell): Rim {
    val need = 1 - smooth(RIM_NEAR, RIM_FAR, edgeDistance(s)); val floor = oklab(GLOW_EDGE)[0] + RIM_LIFT
    // Under a tenth of a point a rim would not show: none at all.
    val width = if (need * RIM_WIDTH < .1) 0.0 else thousandths(need * RIM_WIDTH); val soft = if (width > 0) thousandths(need * RIM_SOFT) else 0.0
    return Rim(lifted(over(s.top, "#000000"), floor), lifted(over(s.bottom, "#000000"), floor), width, soft)
  }
  private val rims = HashMap<Shell, Rim>()
  /** The rim of a theme, kept: a repaint never measures it again. */
  fun rim(theme: PadTheme): Rim = synchronized(rims) {
    val shell = theme.shell
    rims[shell] ?: rim(shell).also { if (rims.size > 64) rims.clear(); rims[shell] = it }
  }
  private val rimPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND } }
  /**
   * The rim inside each outline (design units), running from its top colour at [top] to its bottom
   * colour at [bottom]. Nothing for a shell that stands apart from the glow on its own. [unit] is
   * one design point in the pen's units (the Remote's layout scale).
   */
  fun paintRim(c: Canvas, pen: Pen, paths: List<Path>, theme: PadTheme, top: Float, bottom: Float, unit: Float = 1f) {
    val line = rim(theme)
    if (line.width < .1) return
    val from = pen.pt(0f, top); val to = pen.pt(0f, bottom)
    for (path in paths) {
      val d = pen.dev(path)
      for ((width, alpha) in listOf(line.width + line.soft to RIM_SOFT_ALPHA, line.width to RIM_ALPHA)) {
        if (width <= 0 || alpha == RIM_SOFT_ALPHA && line.soft <= 0) continue
        c.save()
        c.clipPath(d)
        // A shader still takes the paint's alpha.
        rimPaint.color = android.graphics.Color.argb((alpha * 255).roundToInt(), 0, 0, 0)
        rimPaint.strokeWidth = (width * 2 * unit * pen.s).toFloat()
        rimPaint.shader = LinearGradient(from.x, from.y, to.x, if (from.y == to.y) to.y + .01f else to.y, colourOf(line.top), colourOf(line.bottom), Shader.TileMode.CLAMP)
        c.drawPath(d, rimPaint)
        rimPaint.shader = null
        c.restore()
      }
    }
  }
}

// The theme's colour slots, as the shared catalogue writes colours

/** Camo and pixel camo's patches, or LookPattern's own when the look names none. */
val PadTheme.patternHex: List<String>? get() = pattern?.takeIf { it.isNotEmpty() }?.map(LookColour::hexAlphaOf) ?: when (texture) {
  PadTheme.Texture.CAMO -> LookColour.DEFAULT_CAMO
  PadTheme.Texture.DIGITAL -> LookColour.DEFAULT_PIXELS
  else -> null
}
/** The + in the logo as the accent slot starts from it (look-colour.mjs slotSet): the effect's first
 *  colour, else Classic's red without an effect and the print with one. */
val PadTheme.plusHex: String get() = (plus ?: accent.firstOrNull())?.let(LookColour::rgbOf) ?: if (fx == PadTheme.FX.NONE) LookColour.PLUS_RED else LookColour.rgbOf(print)
/** The colours each slot recolours, base first (look-colour.mjs slotSet). */
fun PadTheme.slotSet(slot: String): List<String> = when (slot) {
  "body" -> listOf(bodyTop, bodyBottom, bumper, dish, dpadRecess, rubber).map(LookColour::hexAlphaOf) + split.orEmpty().map(LookColour::hexAlphaOf) + patternHex.orEmpty()
  "buttons" -> buttons.map(LookColour::hexAlphaOf) + listOfNotNull(keyMetal).map(LookColour::hexAlphaOf)
  "dpad" -> listOf(dpad, stick).map(LookColour::hexAlphaOf)
  else -> listOf(plusHex) + accent.map(LookColour::hexAlphaOf)
}
/** The colour a slot starts from in the picker: its base, without alpha. */
fun PadTheme.slotColour(slot: String) = slotSet(slot)[0].take(7)
/**
 * The theme with the slot colours applied (look-colour.mjs recolourTheme). Ink, print and thin
 * separating rims follow when a colour changes; with no colours set the theme is as it was.
 */
fun PadTheme.recoloured(colours: Map<String, String>, fixInk: Boolean = true): PadTheme {
  val chosen = LookColour.SLOTS.filter { slot -> colours[slot]?.let { LookColour.isColour(it) && it != slotColour(slot) } == true }
  if (chosen.isEmpty()) return this
  var t = this
  for (slot in chosen) {
    val map = LookColour.recolouring(slotSet(slot), colours.getValue(slot))
    fun paint(c: Int) = LookColour.colourOf(map(LookColour.hexAlphaOf(c)))
    t = when (slot) {
      "body" -> t.copy(bodyTop = paint(t.bodyTop), bodyBottom = paint(t.bodyBottom), bumper = paint(t.bumper), dish = paint(t.dish),
        dpadRecess = paint(t.dpadRecess), rubber = paint(t.rubber), split = t.split?.map(::paint), pattern = patternHex?.map { LookColour.colourOf(map(it)) } ?: t.pattern)
      "buttons" -> t.copy(buttons = t.buttons.map(::paint), keyMetal = t.keyMetal?.let(::paint))
      "dpad" -> t.copy(dpad = paint(t.dpad), stick = paint(t.stick))
      else -> t.copy(plus = LookColour.colourOf(map(plusHex)), accent = t.accent.map(::paint))
    }
  }
  t = t.copy(ownColours = t.ownColours + chosen)
  if (!fixInk) return t
  val shell = LookColour.half(LookColour.rgbOf(t.bodyTop), LookColour.rgbOf(t.bodyBottom))
  if ("buttons" in chosen) t = t.copy(labels = t.buttons.indices.map { i ->
    val on = LookColour.rgbOf(t.buttons[i])
    LookColour.colourOf(LookColour.keepInk(labels.getOrNull(i)?.let(LookColour::rgbOf) ?: LookColour.inkOn(on), on))
  })
  if ("body" in chosen) t = t.copy(print = LookColour.colourOf(LookColour.keepInk(LookColour.rgbOf(t.print), shell)))
  // A recoloured key that nearly matches the shell or its well keeps a fine black or white seam.
  val surrounds = listOf(t.bodyTop, t.bodyBottom, t.dish, t.dpadRecess).map(LookColour::rgbOf)
  fun seam(c: Int): Int? { val h = LookColour.rgbOf(c); return if (surrounds.any { LookColour.contrast(h, it) < 1.6 }) LookColour.colourOf(LookColour.inkOn(h)) else null }
  if (!t.mixed && ("body" in chosen || "buttons" in chosen)) t = t.copy(buttonRims = t.buttons.map(::seam))
  if (!t.mixed && ("body" in chosen || "dpad" in chosen)) t = t.copy(dpadRim = seam(t.dpad), stickRim = seam(t.stick))
  return t
}
/** The parts the light rim is judged on. */
val PadTheme.shell: LookColour.Shell get() = LookColour.Shell(LookColour.hexAlphaOf(bodyTop), LookColour.hexAlphaOf(bodyBottom), LookColour.hexAlphaOf(bumper),
  split.orEmpty().map(LookColour::hexAlphaOf), texture, if (texture == PadTheme.Texture.METAL) pattern.orEmpty().map(LookColour::hexAlphaOf) else patternHex.orEmpty())
