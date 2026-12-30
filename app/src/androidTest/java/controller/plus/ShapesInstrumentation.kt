package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * "Shapes (PlayStation style)" on an emulator: the production Canvas painters on every finish and
 * layout (inside the cap, centred within one dp, the letters' ink and contrast), then the real
 * activity: the Button letters row, the LCD's words, TalkBack names and what a computer sends.
 *
 * `-e only pixels|activity|pictures` narrows a diagnostic rerun; `-e only screens` takes pictures
 * of the running app in three finishes. PNGs and a JSON result are written to files/ShapesEvidence.
 */
class ShapesInstrumentation : Instrumentation() {
  private lateinit var renderContext: Context
  private lateinit var folder: File
  private var only = ""
  private val checks = mutableListOf<String>()
  override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); only = arguments?.getString("only").orEmpty(); start() }

  private fun <T> main(work: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(work) }; return r!!.getOrThrow() }
  private fun field(o: Any, name: String): Any? {
    var type: Class<*>? = o.javaClass
    while (type != null) { try { return type.getDeclaredField(name).apply { isAccessible = true }.get(o) } catch (_: NoSuchFieldException) { type = type.superclass } }
    error(name)
  }
  private fun set(o: Any, name: String, value: Any?) = o.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(o, value)
  private fun call(o: Any, name: String, vararg args: Any?): Any? =
    o.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(o, *args)
  private fun <V : View> place(v: V, w: Int, h: Int): V {
    v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h); return v
  }
  private fun image(v: View) = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { it.density = Bitmap.DENSITY_NONE; v.draw(Canvas(it)) }
  private fun save(b: Bitmap, name: String) { File(folder, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

  // MARK: Measuring the ink of a letter or shape

  private class Pixels(b: Bitmap) {
    val w = b.width; val h = b.height
    val data = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
    fun at(x: Int, y: Int) = data[y * w + x]
  }
  /**
   * What a letter or shape added to a cap. Coverage is each pixel's share of ink: how far the
   * marked picture moved from the blank cap toward the ink's own colour. The gloss on the cap
   * and the shading inside the ink therefore do not change the measured shape.
   */
  private class Ink(val cx: Float, val cy: Float, val reach: Float, val contrast: Double, val colour: DoubleArray, val coverage: HashMap<Int, Double>)
  private fun channels(c: Int) = intArrayOf(Color.red(c), Color.green(c), Color.blue(c))
  private fun ink(marked: Pixels, blank: Pixels, cx: Float, cy: Float, r: Float): Ink? {
    val x0 = max(0, (cx - r * 1.25f).toInt()); val x1 = min(marked.w - 1, (cx + r * 1.25f).toInt())
    val y0 = max(0, (cy - r * 1.25f).toInt()); val y1 = min(marked.h - 1, (cy + r * 1.25f).toInt())
    if (x0 >= x1 || y0 >= y1) return null
    fun difference(x: Int, y: Int): Int { val a = channels(marked.at(x, y)); val b = channels(blank.at(x, y)); return (0..2).maxOf { abs(a[it] - b[it]) } }
    var strongest = 0
    for (y in y0..y1) for (x in x0..x1) strongest = max(strongest, difference(x, y))
    if (strongest < 24) return null
    // The ink's colour is the usual colour of the pixels that changed a lot: the middle value of
    // each channel, so the thin shaded edge inside a letter does not stand for the whole of it.
    val seen = Array(3) { ArrayList<Int>() }
    for (y in y0..y1) for (x in x0..x1) if (difference(x, y) * 10 >= strongest * 6) { val a = channels(marked.at(x, y)); for (k in 0..2) seen[k].add(a[k]) }
    if (seen[0].isEmpty()) return null
    val pigment = DoubleArray(3) { seen[it].sorted()[seen[it].size / 2].toDouble() }
    fun share(x: Int, y: Int): Double {
      val a = channels(marked.at(x, y)); val b = channels(blank.at(x, y)); var along = 0.0; var whole = 0.0
      for (k in 0..2) { val full = pigment[k] - b[k]; along += (a[k] - b[k]) * full; whole += full * full }
      // Where the cap is already the ink's colour nothing can be told.
      return if (whole < 24 * 24) 0.0 else (along / whole).coerceIn(0.0, 1.0)
    }
    val coverage = HashMap<Int, Double>(); var sx = 0.0; var sy = 0.0; var weight = 0.0; var reach = 0f
    for (y in y0..y1) for (x in x0..x1) {
      val v = share(x, y); if (v <= .02) continue
      coverage[y * marked.w + x] = v; sx += (x + .5) * v; sy += (y + .5) * v; weight += v
      if (v >= .5) reach = max(reach, hypot(x + .5f - cx, y + .5f - cy))
    }
    if (weight <= 0) return null
    // Contrast against the blank cap where a letter or shape sits: the middle half of its radius.
    val face = DoubleArray(3); var count = 0
    for (y in y0..y1) for (x in x0..x1) if (hypot(x + .5f - cx, y + .5f - cy) <= r * .5f) { val b = channels(blank.at(x, y)); for (k in 0..2) face[k] += b[k].toDouble(); count++ }
    fun colour(v: DoubleArray, n: Int) = Color.rgb((v[0] / n).toInt(), (v[1] / n).toInt(), (v[2] / n).toInt())
    return Ink((sx / weight).toFloat(), (sy / weight).toFloat(), reach, LookContrast.ratio(colour(pigment, 1), colour(face, max(1, count))), pigment, coverage)
  }
  private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
  /** A path filled white on black, at one pixel per unit. */
  private fun raster(path: Path, w: Int, h: Int, evenOdd: Boolean = false): Pixels {
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.density = Bitmap.DENSITY_NONE
    val c = Canvas(b); c.drawColor(Color.BLACK)
    c.drawPath(Path(path).apply { fillType = if (evenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING }, white)
    return Pixels(b).also { b.recycle() }
  }
  /**
   * How much of the painted ink is the contract's shape and the other way round: the stroked
   * centre line worked out from its distances, never from the code that draws it.
   */
  private fun overlap(ink: Ink, cap: Cap, width: Int, scale: Float = 1f): Double {
    val reach = (cap.radius * 1.25f).toInt() + 2; val px0 = cap.cx.toInt(); val py0 = cap.cy.toInt()
    var both = 0.0; var either = 0.0; val unit = cap.unit * scale
    for (y in py0 - reach..py0 + reach) for (x in px0 - reach..px0 + reach) {
      val d = FaceShapeGeometry.centreLineDistance(cap.shape, ((x + .5f - cap.cx) / unit).toDouble(), ((y + .5f - cap.cy) / unit).toDouble()) * unit - cap.stroke / 2
      val expected = (0.5 - d).coerceIn(0.0, 1.0); val painted = ink.coverage[y * width + x] ?: 0.0
      both += min(expected, painted); either += max(expected, painted)
    }
    return both / max(1.0, either)
  }
  /** One cap: its centre and radius in the picture, the shape expected on it, and the shape's
   *  unit and stroke in pixels. */
  private class Cap(val name: String, val cx: Float, val cy: Float, val radius: Float, val shape: FaceShape, val unit: Float, val stroke: Float)
  private class Tally {
    var renders = 0; var shapes = 0; var worstCentre = 0f; var worst = ""; var worstReach = 0f
    var leastOverlap = 1.0; var leastOverlapAt = ""; var leastSizeMargin = 1.0; var leastGlowSizeMargin = 1.0; var leastContrastShare = 10.0; var leastContrast = 100.0
    val failures = mutableListOf<String>()
    fun json() = JSONObject().put("renders", renders).put("shapes", shapes).put("worstCentreDp", worstCentre.toDouble()).put("worstCentreAt", worst)
      .put("farthestInkOfRadius", worstReach.toDouble()).put("leastOutlineOverlap", leastOverlap).put("leastOutlineOverlapAt", leastOverlapAt)
      .put("leastMarginOverATenthLargerOrSmaller", leastSizeMargin).put("leastGlowingMarginOverATenthLargerOrSmaller", leastGlowSizeMargin).put("leastContrastShareOfLetter", leastContrastShare)
      .put("leastContrast", leastContrast).put("failures", JSONArray(failures))
  }
  /** Neon finishes draw letters and shapes white with the button's glow (6 dp of blur). */
  private fun glows(theme: PadTheme) = theme.controlFX == PadTheme.FX.NEON && !theme.mixed
  private fun measure(tag: String, blank: Bitmap, letters: Bitmap?, shapes: Bitmap, caps: List<Cap>, tally: Tally, mixed: Boolean = false, glow: Boolean = false) {
    val empty = Pixels(blank); val drawn = Pixels(shapes); val lettered = letters?.let { Pixels(it) }
    tally.renders += if (letters == null) 2 else 3
    for (cap in caps) {
      val name = "$tag/${cap.name}/${cap.shape.name.lowercase()}"
      val shape = ink(drawn, empty, cap.cx, cap.cy, cap.radius)
      if (shape == null) { tally.failures.add("$name: no shape was drawn"); continue }
      tally.shapes++
      // Inside its button.
      if (shape.reach > cap.radius) tally.failures.add("$name: ink reaches ${shape.reach} from the centre of a cap of radius ${cap.radius}")
      tally.worstReach = max(tally.worstReach, shape.reach / cap.radius)
      // Centred within one dp (these pictures are one pixel per dp).
      val off = hypot(shape.cx - cap.cx, shape.cy - cap.cy)
      if (off > 1f) tally.failures.add("$name: centre of mass $off dp from the cap's centre")
      if (off > tally.worstCentre) { tally.worstCentre = off; tally.worst = name }
      // It is the contract's outline, where the contract puts it: most of the ink is that
      // outline. The gloss and the ink's shaded edge count against the overlap; so does a neon
      // finish's glow, which fills the hollows of the circle and the square, so on the wheel's
      // and the flight stick's small keys a glowing shape needs 0.7 rather than 0.75. With that
      // lower floor the outline must also fit the ink better than the same outline a tenth larger
      // or a tenth smaller. (Everywhere else that margin is only recorded: on small keys a tenth
      // moves a cross's tips by a pixel and a half, and on low-contrast finishes the measured ink
      // is too noisy to tell them apart, so the margin there can come out near zero.)
      val same = overlap(shape, cap, drawn.w)
      if (same < if (glow) 0.7 else 0.75) tally.failures.add("$name: only $same of the ink is the ${cap.shape.name.lowercase()}")
      if (same < tally.leastOverlap) { tally.leastOverlap = same; tally.leastOverlapAt = name }
      val margin = same - max(overlap(shape, cap, drawn.w, 1.1f), overlap(shape, cap, drawn.w, 0.9f))
      if (glow && margin <= 0) tally.failures.add("$name: the glowing ink fits a tenth larger or smaller outline as well as the contract's ($margin)")
      tally.leastSizeMargin = min(tally.leastSizeMargin, margin)
      if (glow) tally.leastGlowSizeMargin = min(tally.leastGlowSizeMargin, margin)
      // Contrast as the letters': the same ink on the same cap.
      tally.leastContrast = min(tally.leastContrast, shape.contrast)
      if (mixed && shape.contrast < 4.5) tally.failures.add("$name: contrast ${shape.contrast} is under 4.5 in a mix")
      if (lettered != null) {
        val letter = ink(lettered, empty, cap.cx, cap.cy, cap.radius)
        if (letter == null) { tally.failures.add("$name: no letter to compare with"); continue }
        val share = shape.contrast / letter.contrast
        tally.leastContrastShare = min(tally.leastContrastShare, share)
        if (share < 0.9) tally.failures.add("$name: contrast ${shape.contrast} against the letter's ${letter.contrast}")
        val apart = (0..2).maxOf { abs(shape.colour[it] - letter.colour[it]) }
        if (apart > 14) tally.failures.add("$name: ink colour is $apart levels from the letter's")
      }
    }
  }

  // MARK: The painters

  private fun pad(layout: String, configure: (ControllerPad) -> Unit): ControllerPad {
    val p = ControllerPad(renderContext); p.ignoreSafeInsets = true; p.animation = false; configure(p)
    PadLayout.Triggers.save(renderContext, when (layout) { "full-top" -> PadLayout.Triggers.STACKED; "full-off" -> PadLayout.Triggers.OFF; else -> PadLayout.Triggers.INNER })
    p.completeControls = layout.startsWith("full"); p.twoButtons = layout == "two-buttons"; p.analog = layout == "stick"; p.console = layout == "console"
    p.refreshLayout(); place(p, 1000, 450); p.captureTime = 1000
    return p
  }
  /** The caps of a pad in picture coordinates, with the shape each one carries by position or
   *  by the letters a computer sent. In the menu the console's two keys carry a check and a back
   *  arrow instead, whatever the letters (Kaan, 18 Dec 2026), so they carry no shape. */
  private fun caps(p: ControllerPad, custom: List<String>? = null): List<Cap> {
    if (p.console) return emptyList()
    val l = p.layout; val box = p.drawnRect; val k = box.width() / l.width; val r = l.faceButtonRadius
    val stem = FaceShapePaths.stem(Fonts.rounded(800), r * 1.02f)
    return l.facePositions.mapIndexedNotNull { position, c ->
      val shape = FaceButtonLabels.legend(intArrayOf(3, 1, 0, 2)[position], FaceLabelSet.PLAYSTATION, custom, menu = p.console).shape
      if (c == null || shape == null) null else Cap(FACE_IDS[position], box.left + c.x * k, box.top + c.y * k, r * k, shape, r * k, stem * k)
    }
  }
  private fun three(view: View, hide: (Boolean) -> Unit, set: (FaceLabelSet) -> Unit): Triple<Bitmap, Bitmap, Bitmap> {
    hide(true); val blank = image(view); hide(false)
    set(FaceLabelSet.STANDARD); val letters = image(view)
    set(FaceLabelSet.PLAYSTATION); val shapes = image(view)
    return Triple(blank, letters, shapes)
  }
  private val padLayouts = listOf("classic", "two-buttons", "stick", "full-inner", "full-top", "full-off", "console")

  private fun geometry() = main {
    // The outline as Android draws it is the stroked centre line, and fills the same either way.
    val unit = 200f; val c = 260f; val size = 520
    for (stroke in listOf(0.13f, 0.15f, 0.1584f, 0.17f)) for (shape in FaceShape.entries) {
      val w = stroke * unit; val path = FaceShapePaths.outline(shape, c, c, unit, w); val tag = "$shape at $stroke"
      val winding = raster(path, size, size); val evenOdd = raster(path, size, size, evenOdd = true)
      check(winding.data.contentEquals(evenOdd.data)) { "$tag: the outline overlaps itself or a hole is wound the wrong way" }
      var wrong = 0; var edge = 0; var sx = 0.0; var sy = 0.0; var area = 0.0
      for (y in 0 until size) for (x in 0 until size) {
        val coverage = Color.red(winding.at(x, y)) / 255.0; val px = x + .5 - c; val py = y + .5 - c
        val d = FaceShapeGeometry.centreLineDistance(shape, px / unit, py / unit) * unit - w / 2
        if (abs(d) < 1.5) edge++ else if ((d < 0) != (coverage > .5)) wrong++
        sx += px * coverage; sy += py * coverage; area += coverage
      }
      check(wrong == 0 && edge > 500) { "$tag: $wrong pixels are on the wrong side of the stroked centre line" }
      // Exactly at the centre in theory (each shape is symmetric about it). Skia samples edges at
      // quarter pixels, which moves a triangle's measured centre by up to about 0.13 px here, so
      // the limit is 0.25 px: a triangle centred by its bounding box would be 21 px off.
      check(abs(sx / area) < .25 && abs(sy / area) < .25) { "$tag: centre of mass ${sx / area}, ${sy / area}" }
    }
    // The menu keys' marks are each one outline that never overlaps itself: an overlap (the check's
    // stroked corner, the arrow's head on its shaft) would show as a notch where the cap's ink is
    // shaded through an even-odd fill.
    for (icon in MenuKeyIcon.entries) for (radius in listOf(10f, 27.1f, 42f, 54.3f)) {
      val r = radius * 4; val path = icon.outline(c, c, r, FaceShapePaths.stem(Fonts.rounded(800), r * 1.02f))
      check(raster(path, size, size).data.contentEquals(raster(path, size, size, evenOdd = true).data)) { "$icon at $radius: its outline overlaps itself" }
    }
    // The stroke is the stem of the face letters' own font, Nunito at weight 800.
    var stems = ""
    for (radius in listOf(27.1f, 42f, 46f, 54.3f)) {
      val size = radius * 1.02f; val stem = FaceShapePaths.stem(Fonts.rounded(800), size)
      for ((letter, row) in listOf("H" to .25f, "B" to .3f)) {
        val scale = 8f; val glyph = Pen.glyphs(letter, Fonts.rounded(800), size * scale, 0f, 0f); val b = RectF(); glyph.computeBounds(b, true)
        glyph.offset(-b.left + 16, -b.top + 16)
        val p = raster(glyph, (b.width() + 32).toInt(), (b.height() + 32).toInt()); val y = (16 + b.height() * row).toInt()
        var run = 0; var first = 0
        for (x in 0 until p.w) { if (Color.red(p.at(x, y)) > 127) run++ else if (run > 0) { first = run; break } }
        check(abs(first / scale - stem) <= stem * .06f) { "$letter at $radius: stem ${first / scale} against $stem" }
      }
      check(abs(stem / radius - 0.1584f) < 0.004f) { "Nunito 800's stem at the face letters' size is ${stem / radius} cap radii at $radius" }
      stems += "%.4f ".format(java.util.Locale.ROOT, stem / radius)
    }
    checks.add("Outlines equal the stroked centre lines under both fill rules; the menu keys' check and back marks never overlap themselves; stroke equals the letters' stem (${stems.trim()} cap radii)")
  }

  private fun pads(): Tally = Tally().also { tally ->
    for (finish in PadTheme.all) main { for (layout in padLayouts) {
      val p = pad(layout) { it.skinName = finish.id }
      val (blank, letters, shapes) = three(p, { p.legendsHidden = it }, { p.labelSet = it })
      val found = caps(p)
      check(found.size == when (layout) { "two-buttons" -> 2; "console" -> 0; else -> 4 }) { "${finish.id}/$layout shows ${found.size} shapes" }
      if (layout == "console") {
        // The menu's green check key and red back key stay the same whatever the buttons show.
        check(Pixels(letters).data.contentEquals(Pixels(shapes).data)) { "${finish.id}/console: the menu's keys changed with the letters" }
        check(!Pixels(letters).data.contentEquals(Pixels(blank).data)) { "${finish.id}/console: the menu's keys carry no marks" }
      } else measure("${finish.id}/$layout", blank, letters, shapes, found, tally, glow = glows(finish))
      if (layout == "two-buttons") {
        // Two caps show two shapes at a time: a computer's letters bring the other two.
        val other = listOf("X", "Y", "A", "B"); p.faceLabels = other; val moved = image(p)
        check(caps(p, other).map { it.shape } == listOf(FaceShape.TRIANGLE, FaceShape.SQUARE))
        measure("${finish.id}/two-buttons-remapped", blank, null, moved, caps(p, other), tally, glow = glows(finish)); moved.recycle()
      }
      if (tally.failures.isNotEmpty() && !File(folder, "failure-pad-shapes.png").exists()) { save(shapes, "failure-pad-shapes"); save(blank, "failure-pad-blank") }
      blank.recycle(); letters.recycle(); shapes.recycle()
    } }
    check(tally.failures.isEmpty()) { "Pad shapes: ${tally.failures.take(12)} (${tally.failures.size} in all)" }
    check(tally.shapes == PadTheme.all.size * (5 * 4 + 2 * 2)) { "Expected ${PadTheme.all.size * 24} shapes, measured ${tally.shapes}" }
  }

  private fun mixes(): Tally = Tally().also { tally ->
    // The mix-and-match readability rule: the ink a mix picks for its letters is the shapes' ink.
    for ((i, body) in PadTheme.all.withIndex()) main { for ((j, buttons) in PadTheme.all.withIndex()) if ((i * 7 + j) % 12 == 0) {
      val p = pad("full-inner") { it.look = ControllerLook(body.id, buttons.id, "paper", "none") }
      val (blank, letters, shapes) = three(p, { p.legendsHidden = it }, { p.labelSet = it })
      measure("mix ${body.id}+${buttons.id}", blank, letters, shapes, caps(p), tally, mixed = true)
      blank.recycle(); letters.recycle(); shapes.recycle()
    } }
    check(tally.failures.isEmpty()) { "Mixes: ${tally.failures.take(12)} (${tally.failures.size} in all)" }
    check(tally.shapes > 700)
  }

  private fun surfaces(): Tally = Tally().also { tally ->
    for (finish in PadTheme.all) main {
      for (mode in listOf("wheel", "flight")) {
        val v: DrawnSurface = if (mode == "wheel") WheelSurface(renderContext) else FlightSurface(renderContext)
        v.ignoreSafeInsets = true; v.theme = finish; v.effects = false; place(v, 1000, 460); v.captureTime = 1000
        val (blank, letters, shapes) = three(v, { v.legendsHidden = it }, { v.labelSet = it })
        val keyR = field(v, "keyR") as Float; val scale = field(v, "scale") as Float
        val stem = FaceShapePaths.stem(Fonts.rounded(800), keyR * 1.02f)
        val found = (0..3).mapNotNull { index ->
          val at = v.targetCenter("$mode.button$index") ?: return@mapNotNull null
          v.legend(index).shape?.let { Cap("$mode.button$index", at[0], at[1], keyR * scale, it, keyR * scale, stem * scale) }
        }
        // The wheel carries all four; the flight stick's bottom key is FIRE and keeps its word.
        check(found.map { it.shape } == if (mode == "wheel") FaceShape.entries else FaceShape.entries.drop(1)) { "${finish.id}/$mode: ${found.map { it.shape }}" }
        measure("${finish.id}/$mode", blank, letters, shapes, found, tally, glow = glows(finish))
        blank.recycle(); letters.recycle(); shapes.recycle()
      }
      for ((hand, buttons) in listOf("right" to 2, "left" to 2, "right" to 1)) {
        val v = RemoteSurface(renderContext); v.ignoreSafeInsets = true; v.theme = finish; v.effects = false
        v.config = RemoteConfig(hand = hand, buttons = buttons, stick = true, labels = listOf("A", "B").take(buttons)); place(v, 450, 900); v.captureTime = 1000
        val (blank, letters, shapes) = three(v, { v.legendsHidden = it }, { v.labelSet = it })
        val l = v.remoteLayout
        fun key(id: String, at: P, r: Float, shape: FaceShape): Cap {
          val letter = RemoteFacePaint.letterSize(r)
          return Cap("remote-$hand-$buttons/$id", at.x, at.y, r, shape, letter / FaceShapeGeometry.LETTER_SIZE, FaceShapePaths.stem(Fonts.rounded(800), letter))
        }
        val found = listOf(key("face.south", l.a, l.aRadius, FaceShape.CROSS)) +
          if (buttons == 2) listOf(key("face.east", l.b, l.bRadius, FaceShape.CIRCLE)) else emptyList()
        check((0 until buttons).map { v.keyLegend(it).shape } == found.map { it.shape })
        measure(finish.id, blank, letters, shapes, found, tally)
        blank.recycle(); letters.recycle(); shapes.recycle()
      }
    }
    check(tally.failures.isEmpty()) { "Surface shapes: ${tally.failures.take(12)} (${tally.failures.size} in all)" }
    check(tally.shapes == PadTheme.all.size * (4 + 3 + 2 + 2 + 1)) { "Expected ${PadTheme.all.size * 12} shapes, measured ${tally.shapes}" }
  }

  private fun words() = main {
    // A compact pad's buttons carry the game's names, whatever the label set.
    val p = ControllerPad(renderContext); p.ignoreSafeInsets = true; p.animation = false
    p.compact = CompactPad(false, mapOf("face.south" to "Jump", "face.east" to "Dash"), true); p.labelSet = FaceLabelSet.PLAYSTATION; place(p, 1000, 450); p.captureTime = 1000
    val words = image(p); p.labelSet = FaceLabelSet.STANDARD; val same = image(p)
    check(Pixels(words).data.contentEquals(Pixels(same).data)) { "Shapes changed a button that carries a game's words" }
    words.recycle(); same.recycle()
    check(names(p)["face.south"] == "Jump") { "Compact names: ${names(p)}" }
    // A compact button without a name falls back to the set: a small shape, still inside its cap.
    p.compact = CompactPad(false, mapOf("face.south" to "", "face.east" to "Dash"), true); p.labelSet = FaceLabelSet.PLAYSTATION; place(p, 1000, 450)
    val l = p.layout; val k = p.drawnRect.width() / l.width; val c = l.facePositions[2]!!
    p.legendsHidden = true; val blank = image(p); p.legendsHidden = false; val marked = image(p)
    val mark = ink(Pixels(marked), Pixels(blank), p.drawnRect.left + c.x * k, p.drawnRect.top + c.y * k, l.faceButtonRadius * k) ?: error("No shape on a compact button without a name")
    check(hypot(mark.cx - (p.drawnRect.left + c.x * k), mark.cy - (p.drawnRect.top + c.y * k)) <= 1f && mark.reach < l.faceButtonRadius * k * .5f)
    check(names(p)["face.south"] == "Cross")
    blank.recycle(); marked.recycle()
    // Remote keys the game names keep their names; with A and B they are Cross and Circle.
    val r = RemoteSurface(renderContext); r.ignoreSafeInsets = true; r.labelSet = FaceLabelSet.PLAYSTATION
    r.config = RemoteConfig(labels = listOf("Swing", "Feed")); place(r, 450, 900)
    check((0..1).map { r.keyLegend(it) } == listOf(FaceLegend.text("Swing"), FaceLegend.text("Feed")) && surfaceNames(r).let { it["face.south"] == "Swing" && it["face.east"] == "Feed" })
    r.config = RemoteConfig(); check((0..1).map { r.keyLegend(it).shape } == listOf(FaceShape.CROSS, FaceShape.CIRCLE))
    check(surfaceNames(r).let { it["face.south"] == "Cross" && it["face.east"] == "Circle" }) { "Remote names: ${surfaceNames(r)}" }
    r.labelSet = FaceLabelSet.CLASSIC; check((0..1).map { r.keyLegend(it) } == listOf(FaceLegend.text("A"), FaceLegend.text("B"))) { "The Remote's own key names are A and B for both letter choices" }
    // FIRE keeps its word; the wheel and the flight stick speak the shapes' names.
    val flight = place(FlightSurface(renderContext).apply { ignoreSafeInsets = true; labelSet = FaceLabelSet.PLAYSTATION }, 1000, 460)
    check(surfaceNames(flight).let { it["flight.fire"] == "Fire" && (1..3).map { n -> it["flight.button$n"] } == listOf("Circle", "Square", "Triangle") }) { "Flight names: ${surfaceNames(flight)}" }
    val wheel = place(WheelSurface(renderContext).apply { ignoreSafeInsets = true; labelSet = FaceLabelSet.PLAYSTATION }, 1000, 460)
    check((0..3).map { surfaceNames(wheel)["wheel.button$it"] } == listOf("Cross", "Circle", "Square", "Triangle")) { "Wheel names: ${surfaceNames(wheel)}" }
    wheel.faceLabels = listOf("B", "A", "L2", "Y")
    check((0..3).map { surfaceNames(wheel)["wheel.button$it"] } == listOf("Circle", "Cross", "Button L2", "Triangle"))
    checks.add("A game's own words stay words (compact buttons, named Remote keys, FIRE); TalkBack speaks Cross, Circle, Square and Triangle on the wheel, flight stick and Remote")
  }

  /** A game's words of up to eight characters stay inside every round key that shows a name. */
  private fun gameWords() = main {
    val words = FaceButtonLabels.from(JSONObject().put("kind", "gamepad").put("faceLabels",
      JSONObject().put("face.south", "PRIZE").put("face.east", "ASTEROID").put("face.west", "GO 2X").put("face.north", "WWWWWWWW")))!!
    val wrong = mutableListOf<String>(); var measured = 0
    fun fits(v: View, name: String, keys: List<Triple<Int, PointF, Float>>, hide: (Boolean) -> Unit) {
      hide(true); val blank = image(v); hide(false); val marked = image(v); save(marked, "words-$name")
      for ((index, at, r) in keys) {
        val tag = "${words[index]} on the $name keys"; measured++
        val drawn = ink(Pixels(marked), Pixels(blank), at.x, at.y, r); if (drawn == null) { wrong.add("$tag: nothing drawn"); continue }
        val spots = drawn.coverage.filter { it.value >= .5 }.keys
        val left = spots.minOf { it % marked.width }; val right = spots.maxOf { it % marked.width } + 1; val top = spots.minOf { it / marked.width }; val bottom = spots.maxOf { it / marked.width } + 1
        if (right - left > r * 1.65f + 2 || right - left < r) wrong.add("$tag: ${right - left} wide in a radius of $r")
        if (bottom - top < r * .15f) wrong.add("$tag: only ${bottom - top} high")
        if (abs((left + right) / 2f - at.x) > 1.5f || abs((top + bottom) / 2f - at.y) > 1.5f) wrong.add("$tag: off its centre")
      }
      blank.recycle(); marked.recycle()
    }
    fun pads(p: ControllerPad): List<Triple<Int, PointF, Float>> {
      val l = p.layout; val k = p.drawnRect.width() / l.width; fun at(x: Float, y: Float) = PointF(p.drawnRect.left + x * k, p.drawnRect.top + y * k)
      return l.parts?.controls?.filter { it.kind == "button" }?.mapNotNull { c ->
        listOf("face.south", "face.east", "face.west", "face.north").indexOf(c.sends).takeIf { it >= 0 }?.let { Triple(it, at(c.center.x.toFloat(), c.center.y.toFloat()), c.cap!!.toFloat() * k) }
      } ?: l.facePositions.mapIndexedNotNull { position, c -> c?.let { Triple(intArrayOf(3, 1, 0, 2)[position], at(it.x, it.y), l.faceButtonRadius * k) } }
    }
    for ((layout, count) in listOf("classic" to 4, "full-inner" to 4, "two-buttons" to 2)) {
      val p = pad(layout) { it.skinName = "classic"; it.faceLabels = words }; val keys = pads(p); check(keys.size == count) { "$layout shows ${keys.size} keys" }
      fits(p, layout, keys) { p.legendsHidden = it }
    }
    val compact = ControllerPad(renderContext); compact.ignoreSafeInsets = true; compact.animation = false; compact.compact = CompactPad(false, mapOf("face.south" to "", "face.east" to ""), true)
    compact.faceLabels = words; place(compact, 1000, 450); compact.captureTime = 1000; fits(compact, "compact", pads(compact)) { compact.legendsHidden = it }
    val parts = ControllerPad(renderContext); parts.ignoreSafeInsets = true; parts.animation = false; parts.parts = ControllerPad.PartsChoice(GamepadParts.Parts("buttons-4", "dpad", "lr"))
    parts.faceLabels = words; place(parts, 1000, 450); parts.captureTime = 1000; check(pads(parts).size == 4) { "The pad from parts shows ${pads(parts).size} keys" }; fits(parts, "parts", pads(parts)) { parts.legendsHidden = it }
    for (mode in listOf("wheel", "flight")) {
      val v: DrawnSurface = if (mode == "wheel") WheelSurface(renderContext) else FlightSurface(renderContext)
      v.ignoreSafeInsets = true; v.effects = false; v.faceLabels = words; place(v, 1000, 460); v.captureTime = 1000
      val r = field(v, "keyR") as Float * field(v, "scale") as Float
      val keys = (0..3).mapNotNull { index -> v.targetCenter("$mode.button$index")?.let { Triple(index, PointF(it[0], it[1]), r) } }
      check(keys.size == if (mode == "wheel") 4 else 3) { "$mode shows ${keys.size} keys" }; fits(v, mode, keys) { v.legendsHidden = it }
    }
    check(wrong.isEmpty()) { "Words: $wrong" }
    // BOOST on the key needs no BOOST under it. A caption that says more stays.
    for (p in listOf(pad("full-inner") { it.skinName = "classic" }, parts)) {
      fun picture(captions: Map<String, String>): IntArray { p.captions = captions; val b = image(p); return Pixels(b).data.also { b.recycle() } }
      p.faceLabels = listOf("BOOST", "BRAKE", "DRIFT", "RESET"); val bare = picture(emptyMap())
      check(picture(mapOf("face.south" to "Boost", "face.east" to "Brake")).contentEquals(bare)) { "A caption repeats its key" }
      check(!picture(mapOf("face.west" to "Hold to drift")).contentEquals(bare)) { "A caption that says more is missing" }
      // The caption comes back with the letters, when the game stops naming the keys.
      p.faceLabels = null; check(!picture(mapOf("face.south" to "Boost")).contentEquals(picture(emptyMap()))) { "A key with its letter lost its caption" }
    }
    checks.add("A game's words of up to eight characters fit $measured round keys: the gamepad, two buttons, a compact pad, a pad built from parts, the wheel and the flight stick")
  }

  // MARK: Spoken names

  private fun nodes(provider: android.view.accessibility.AccessibilityNodeProvider) = (1..99).mapNotNull { provider.createAccessibilityNodeInfo(it) }
    .filter { !it.viewIdResourceName.isNullOrEmpty() }.associate { it.viewIdResourceName!! to it.contentDescription?.toString().orEmpty() }
  private fun names(p: ControllerPad) = nodes(p.accessibilityNodeProvider)
  private fun surfaceNames(v: DrawnSurface) = nodes(v.accessibilityNodeProvider)

  // MARK: The real activity

  private lateinit var activity: MainActivity
  private val sent = mutableListOf<JSONObject>()
  private fun session() = field(activity, "session") as ControllerSession
  private fun livePad() = field(activity, "pad") as ControllerPad
  private fun menu() = field(activity, "settingsMenu") as? LCDMenu
  private fun prefs() = activity.getPreferences(Context.MODE_PRIVATE)
  private fun receive(frame: JSONObject) = main {
    ControllerSession::class.java.getDeclaredMethod("receive", String::class.java).apply { isAccessible = true }.invoke(session(), frame.put("v", 1).toString())
  }
  /** The settings panel stands for a peer the player allowed on this phone (docs/settings-consent.md). */
  private fun apply(values: JSONObject) = main {
    val s = session()
    if (s.peerKey == null) ControllerSession::class.java.getDeclaredField("pairing").apply { isAccessible = true }.set(s, Pairing("wss://panel.invalid/ws", "panel", "token", "https://panel.invalid"))
    s.allowSettings()
  }.let { receive(JSONObject().put("type", "settings").put("set", values)) }
  private fun render(view: JSONObject) = receive(JSONObject().put("type", "view").put("view", view))
  private fun rows(): Map<String, JSONObject> = main { val a = session().settingsRows(); (0 until a.length()).associate { a.getJSONObject(it).getString("id") to a.getJSONObject(it) } }
  private fun shown() = main { (0..3).map { livePad().legend(it).name } }
  private fun attach() = main {
    set(session(), "closed", false)
    set(session(), "socket", object : WebSocket {
      override fun request() = Request.Builder().url("http://localhost:48731/").build()
      override fun queueSize() = 0L
      override fun send(text: String): Boolean { sent.add(JSONObject(text)); return true }
      override fun send(bytes: ByteString) = true
      override fun close(code: Int, reason: String?) = true
      override fun cancel() {}
    })
  }
  private fun launch(mode: String) {
    activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("mode", mode).putExtra("show-controller", true).putExtra("effects", false)) as MainActivity
    val until = SystemClock.uptimeMillis() + 8000
    while (!main { activity.hasWindowFocus() && livePad().height > 0 } && SystemClock.uptimeMillis() < until) SystemClock.sleep(40)
    waitForIdleSync()
  }
  private fun screenshot(name: String) {
    waitForIdleSync(); SystemClock.sleep(350)
    val b = uiAutomation.takeScreenshot() ?: error("No screenshot"); save(b, name); b.recycle()
  }
  private fun press(button: Int) = main {
    val down = Controls(); down.buttons[button] = 1.0
    call(activity, "menuInput", down); call(activity, "menuInput", Controls())
  }

  private fun activityChecks() {
    // This runner is used only on its own disposable emulator, never on a player's data.
    main { for (name in listOf(MainActivity::class.java.name, "modes", "controller", "feedback")) targetContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit() }
    targetContext.getSharedPreferences("controller", 0).edit().putString("press.sound", "off").apply()
    launch("gamepad")
    try {
      attach(); receive(JSONObject().put("type", "welcome").put("playerId", "p1").put("settings", 1))
      // The row: four choices, stored by id, and the option that tells a computer shapes can be drawn.
      val row = rows().getValue("labels"); val options = row.getJSONArray("options")
      check(row.getString("title") == "Button letters" && row.getString("value") == "auto") { "Row: $row" }
      check((0 until options.length()).map { options.getJSONArray(it).getString(0) to options.getJSONArray(it).getString(1) } == FaceButtonLabels.options)
      check(row.getString("help").length <= 160 && row.getString("help").contains("shapes"))
      main {
        call(activity, "options")
        val m = activity.menuWith("Button letters"); m.cursor = m.rows.indexOfFirst { it.title == "Button letters" }; check(m.cursor >= 0)
        val screen = livePad().screen
        check(m.navigationHint.endsWith(" CHANGE   ✓ OK   ↩ BACK")) { m.navigationHint }
        val seen = (1..4).map { check(m.adjust(1)); prefs().getString("controller-labels", null) }
        check(seen == listOf("standard", "classic", "playstation", "auto")) { "Stepping the row stored $seen" }
        check(m.adjust(-1) && prefs().getString("controller-labels", null) == "playstation")
        val now = menu()!!
        check(now.rows[now.cursor].title == "Button letters" && now.rows[now.cursor].value!!() == "Shapes (PlayStation style)") { "The row reads ${now.rows[now.cursor].value?.invoke()}" }
        // With shapes the menu still draws its green check key and red back key, on the LCD and on
        // the console, and TalkBack calls them OK and Back (Kaan, 18 Dec 2026: "don't have X O").
        check(livePad().labelSet == FaceLabelSet.PLAYSTATION && now.navigationHint.endsWith(" CHANGE   ✓ OK   ↩ BACK")) { now.navigationHint }
        check(screen.menuHelp(LCDMenu("My computers", listOf(LCDMenu.Row("Scan a new one") {}))) == "Choose a row, then press OK.")
        check(livePad().console && names(livePad()).let { it["face.south"] == "OK" && it["face.east"] == "Back" }) { "Console names: ${names(livePad())}" }
        check(livePad().menuIcon(2) == MenuKeyIcon.CONFIRM && livePad().menuIcon(1) == MenuKeyIcon.BACK)
      }
      screenshot("android-settings-shapes")
      // The foot of the LCD draws both keys and their words whole, inside the screen.
      main {
        val screen = livePad().screen
        Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888).also { screen.draw(Canvas(it)); it.recycle() }
        val foot = screen.drawnInk.lastOrNull { it.text.contains("✓ OK") } ?: error("No key hint drawn: ${screen.drawnInk.map { it.text }}")
        check(foot.text.endsWith("✓ OK ↩ BACK") && foot.bounds.left >= foot.slot.left - 1 && foot.bounds.right <= foot.slot.right + 1) { "The LCD's foot reads '${foot.text}' in ${foot.bounds} of ${foot.slot}" }
        val keys = screen.drawnKeys.filter { it.first.icon != null }
        check(keys.map { it.first.icon } == listOf(MenuKeyIcon.CONFIRM, MenuKeyIcon.BACK) && keys.all { (_, r) -> r.left >= foot.slot.left - 1 && r.right <= foot.slot.right + 1 }) { "The foot's keys: $keys in ${foot.slot}" }
      }
      // The bottom key (the green check) opens a row; the right key (the red back key) goes back.
      main { val m = activity.menuWith("My computers"); m.cursor = m.rows.indexOfFirst { it.title == "My computers" }; check(m.cursor >= 0) }
      press(0); check(main { menu()?.key } != "Menu") { "The check key did not open the row: ${main { menu()?.title }}" }
      // One step back from the list of computers is the list it was opened from, on that row; then the
      // menu's first page, on the list's row; then out.
      press(1); check(main { menu()?.let { it.title to it.rows[it.cursor].title } } == ("Help and more" to "My computers")) { "The back key did not go back one step" }
      press(1); check(main { menu()?.let { it.title to it.rows[it.cursor].title } } == ("Menu" to "Help and more")) { "The back key did not lead to the menu" }
      press(1); check(main { menu() } == null) { "The back key again did not close the menu" }
      checks.add("The Button letters row steps through four choices and stores playstation; the LCD draws the green check key (OK) and the red back key (BACK), whole and inside the screen; the console's keys are OK and Back; the check key opens a row and the back key goes back")

      // On the controller: four shapes, each spoken by name, with the game's caption after it.
      render(JSONObject().put("kind", "gamepad").put("completeControls", true).put("captions", JSONObject().put("face.south", "Jump").put("face.north", "Triangle")))
      check(main { names(livePad()) }.let { it["face.south"] == "Cross, Jump" && it["face.east"] == "Circle" && it["face.west"] == "Square" && it["face.north"] == "Triangle" }) { "Spoken: ${main { names(livePad()) }}" }
      screenshot("android-gamepad-shapes")
      apply(JSONObject().put("labels", "standard"))
      check(main { names(livePad()) }.let { it["face.south"] == "Button A, Jump" && it["face.north"] == "Button Y, Triangle" })
      checks.add("TalkBack speaks Cross, Circle, Square and Triangle with the game's caption; letters stay Button A")

      // Follow the game follows what games see on the computer.
      val xbox = JSONObject().put("face.south", "A").put("face.east", "B").put("face.west", "X").put("face.north", "Y")
      val nintendo = JSONObject().put("face.south", "B").put("face.east", "A").put("face.west", "Y").put("face.north", "X")
      fun view(labels: String, face: JSONObject? = xbox) = JSONObject().put("kind", "gamepad").put("completeControls", true).put("labels", labels).apply { if (face != null) put("faceLabels", face) }
      apply(JSONObject().put("labels", "auto"))
      render(view("playstation")); check(shown() == listOf("Cross", "Circle", "Square", "Triangle")) { "PlayStation: ${shown()}" }
      render(view("standard")); check(shown() == listOf("A", "B", "X", "Y"))
      render(view("standard", nintendo)); check(shown() == listOf("B", "A", "Y", "X"))
      render(view("playstation", null)); check(shown() == listOf("Cross", "Circle", "Square", "Triangle"))
      // A letter choice on the phone keeps letters although the computer says PlayStation.
      apply(JSONObject().put("labels", "standard")); render(view("playstation")); check(shown() == listOf("A", "B", "X", "Y"))
      apply(JSONObject().put("labels", "classic")); render(view("playstation", null)); check(shown() == listOf("B", "A", "Y", "X"))
      // Shapes chosen on the phone show with an Xbox or Nintendo computer too.
      apply(JSONObject().put("labels", "playstation")); render(view("standard")); check(shown() == listOf("Cross", "Circle", "Square", "Triangle"))
      render(view("classic", null)); check(shown() == listOf("Cross", "Circle", "Square", "Triangle"))
      // A remapped button shows the shape of what it sends; other targets stay words.
      render(view("playstation", JSONObject().put("face.south", "Y").put("face.east", "L2").put("face.west", "X").put("face.north", "A")))
      check(shown() == listOf("Triangle", "L2", "Square", "Cross")) { "Remapped: ${shown()}" }
      screenshot("android-gamepad-remapped")
      // A computer may set the row, and only to a value it offers.
      for (bad in listOf<Any>("shapes", "PlayStation", "ps", "", 7, JSONArray().put("playstation"))) { apply(JSONObject().put("labels", bad)); check(main { prefs().getString("controller-labels", null) } == "playstation") { "Accepted $bad" } }
      check(rows().getValue("labels").getString("value") == "playstation")
      checks.add("Follow the game: PlayStation gives shapes, Xbox A at the bottom, Nintendo B at the bottom; a letter choice keeps letters; Shapes shows with any computer; a remapped button shows the shape it sends; unknown values are refused")

      // The Remote's help and motion notice name its keys as they are drawn.
      apply(JSONObject().put("mode", "remote"))
      check(rows().getValue("remote-buttons").getString("help") == "One large Cross, or Cross and Circle under your thumb." && rows().getValue("remote-stick").getString("help") == "Adds a thumbstick beside Cross and Circle.")
      check(main { (field(activity, "surface") as RemoteSurface).let { r -> (0..1).map { r.keyLegend(it).shape } } } == listOf(FaceShape.CROSS, FaceShape.CIRCLE))
      screenshot("android-remote-shapes")
      apply(JSONObject().put("labels", "classic"))
      check(rows().getValue("remote-buttons").getString("help") == "One large A, or A and B under your thumb.")
      check(main { (field(activity, "surface") as RemoteSurface).let { r -> (0..1).map { r.keyLegend(it).text } } } == listOf("A", "B"))
      apply(JSONObject().put("labels", "playstation"))
      checks.add("Remote keys are Cross and Circle with Shapes, A and B with either letter choice; their help follows")

      // The wheel and the flight stick are the same controller.
      apply(JSONObject().put("mode", "wheel"))
      check(main { surfaceNames(field(activity, "surface") as WheelSurface) }.let { n -> (0..3).map { n["wheel.button$it"] } } == listOf("Triangle", "Button L2", "Square", "Cross")) { "The wheel mirrors the pad's remapped letters" }
      render(view("standard")); check(main { surfaceNames(field(activity, "surface") as WheelSurface) }.let { n -> (0..3).map { n["wheel.button$it"] } } == listOf("Cross", "Circle", "Square", "Triangle"))
      screenshot("android-wheel-shapes")
      apply(JSONObject().put("mode", "flight"))
      check(main { surfaceNames(field(activity, "surface") as FlightSurface) }.let { n -> n["flight.fire"] == "Fire" && (1..3).map { n["flight.button$it"] } == listOf("Circle", "Square", "Triangle") })
      screenshot("android-flight-shapes")
      checks.add("The wheel and the flight stick draw and speak the same choice; FIRE keeps its word")
      File(folder, "android-settings.json").writeText(JSONObject().put("settings", main { session().settingsRows() }).toString(2))
    } finally {
      main { prefs().edit().remove("controller-labels").apply(); ControllerMode.save(targetContext, ControllerMode.GAMEPAD); activity.finish() }
    }
    // The choice is the phone's: it is applied from the first screen of a fresh launch.
    targetContext.getSharedPreferences(MainActivity::class.java.name, Context.MODE_PRIVATE).edit().putString("controller-labels", "playstation").commit()
    launch("gamepad")
    try {
      check(main { livePad().labelSet } == FaceLabelSet.PLAYSTATION && shown() == listOf("Cross", "Circle", "Square", "Triangle")) { "A relaunch shows ${shown()}" }
      checks.add("The stored choice shows from the first screen after a relaunch")
    } finally { main { prefs().edit().remove("controller-labels").apply(); activity.finish() } }
  }

  // MARK: Pictures

  private fun pictures() = main {
    for (finish in listOf("classic", "brick", "graphite", "snow", "neon", "lava", "sunflower", "cobalt")) {
      for (layout in listOf("full-inner", "classic")) { val p = pad(layout) { it.skinName = finish }; p.labelSet = FaceLabelSet.PLAYSTATION; image(p).also { save(it, "pad-$layout-$finish"); it.recycle() } }
      for (mode in listOf("wheel", "flight")) {
        val v: DrawnSurface = if (mode == "wheel") WheelSurface(renderContext) else FlightSurface(renderContext)
        v.ignoreSafeInsets = true; v.theme = PadTheme.named(finish); v.effects = false; v.labelSet = FaceLabelSet.PLAYSTATION; place(v, 1000, 460); v.captureTime = 1000
        image(v).also { save(it, "$mode-$finish"); it.recycle() }
      }
      for (hand in listOf("right", "left")) {
        val v = RemoteSurface(renderContext); v.ignoreSafeInsets = true; v.theme = PadTheme.named(finish); v.effects = false; v.labelSet = FaceLabelSet.PLAYSTATION
        v.config = RemoteConfig(hand = hand, stick = true); place(v, 450, 900); v.captureTime = 1000
        image(v).also { save(it, "remote-$hand-$finish"); it.recycle() }
      }
    }
    for (layout in listOf("two-buttons", "stick", "full-top", "full-off", "console")) {
      val p = pad(layout) { it.skinName = "classic" }; p.labelSet = FaceLabelSet.PLAYSTATION
      if (layout == "console") {
        p.screen.menu = LCDMenu("Settings", listOf(
          LCDMenu.Row("Shape", value = { "Gamepad" }, help = "Gamepad, wheel, flight stick or one-handed motion Remote.") {},
          LCDMenu.Row("Button letters", value = { "Shapes (PlayStation style)" }, help = "Xbox puts A at the bottom, Nintendo puts B there, PlayStation shows shapes. Only the print changes.") {})).also { it.cursor = 1 }
      }
      image(p).also { save(it, "pad-$layout-classic"); it.recycle() }
    }
    // The same pad with letters, for a side-by-side.
    pad("full-inner") { it.skinName = "classic" }.also { it.labelSet = FaceLabelSet.STANDARD; image(it).also { b -> save(b, "pad-full-inner-classic-letters"); b.recycle() } }
    // A computer that swapped two buttons and sends a trigger from a third.
    pad("full-inner") { it.skinName = "classic" }.also { it.labelSet = FaceLabelSet.PLAYSTATION; it.faceLabels = listOf("B", "A", "L2", "Y"); image(it).also { b -> save(b, "pad-full-inner-classic-remapped"); b.recycle() } }
  }

  // MARK: Screens of the running app

  /**
   * The running app with Shapes stored, in three finishes: the D-pad and two-stick gamepads, the
   * wheel and the flight stick in landscape, the Remote in portrait and turned to landscape; and
   * the D-pad gamepad and the Remote with letters, to compare their weight with the shapes'.
   * Run with `-e only screens`; the effects stay on, as players see them. One activity serves
   * every picture: the finish, layout, mode and letters change in place, as a computer or the
   * player would change them, so no window loses focus while effects are drawing.
   */
  private fun screens() {
    targetContext.getSharedPreferences("controller", 0).edit().putString("press.sound", "off").commit()
    targetContext.getSharedPreferences(MainActivity::class.java.name, Context.MODE_PRIVATE).edit().putString("controller-labels", "playstation").commit()
    /** Waits until the app shows what was asked (the turn, the controller, the letters or
     *  shapes), lets it draw, then takes the picture; a picture taken mid-turn is taken again.
     *  Under load a fixed wait alone caught the previous screen. */
    fun shoot(name: String, landscape: Boolean, ready: () -> Boolean) {
      fun settled() = main { val d = activity.window.decorView; d.width > 0 && (d.width > d.height) == landscape && ready() }
      val until = SystemClock.uptimeMillis() + 20000
      while (!settled() && SystemClock.uptimeMillis() < until) SystemClock.sleep(100)
      check(settled()) { "$name: the app did not show what was asked" }
      // A frame or two to draw it; effects keep animating, so the queue is never idle for long.
      SystemClock.sleep(2000)
      var b: Bitmap? = null
      for (attempt in 0 until 10) {
        b = uiAutomation.takeScreenshot()
        if (b != null && (b.width > b.height) == landscape) break
        b?.recycle(); b = null; SystemClock.sleep(1000)
      }
      (b ?: error("No screenshot of $name")).also { save(it, name); it.recycle() }
    }
    fun set(key: String, value: String) = apply(JSONObject().put(key, value))
    fun showing() = field(activity, "surface")
    fun pad(set: FaceLabelSet, complete: Boolean) = showing() == null && livePad().labelSet == set && livePad().completeControls == complete && !livePad().twoButtons && !livePad().analog
    fun remote(set: FaceLabelSet) = (showing() as? RemoteSurface)?.let { it.labelSet == set && it.keyLegend(0).shape == (if (set == FaceLabelSet.PLAYSTATION) FaceShape.CROSS else null) } == true
    activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("mode", "gamepad").putExtra("show-controller", true).putExtra("skin", "classic")) as MainActivity
    val until = SystemClock.uptimeMillis() + 8000
    while (!main { activity.hasWindowFocus() && livePad().height > 0 } && SystemClock.uptimeMillis() < until) SystemClock.sleep(40)
    try {
      attach(); receive(JSONObject().put("type", "welcome").put("playerId", "p1").put("settings", 1))
      for (finish in listOf("classic", "cobalt", "neon")) {
        // The capture extra is the finish the activity keeps applying; change both.
        main { activity.intent.putExtra("skin", finish); livePad().skinName = finish }
        set("mode", "gamepad"); set("labels", "playstation"); set("layout", "classic")
        shoot("android-pad-dpad-$finish-landscape", true) { livePad().theme.id == finish && pad(FaceLabelSet.PLAYSTATION, false) }
        check(shown() == listOf("Cross", "Circle", "Square", "Triangle")) { "$finish pad shows ${shown()}" }
        set("layout", "full"); shoot("android-pad-full-$finish-landscape", true) { pad(FaceLabelSet.PLAYSTATION, true) }
        set("mode", "wheel"); shoot("android-wheel-$finish-landscape", true) { (showing() as? WheelSurface)?.labelSet == FaceLabelSet.PLAYSTATION }
        set("mode", "flight"); shoot("android-flight-$finish-landscape", true) { (showing() as? FlightSurface)?.labelSet == FaceLabelSet.PLAYSTATION }
        set("mode", "remote"); shoot("android-remote-$finish-portrait", false) { remote(FaceLabelSet.PLAYSTATION) }
        set("labels", "standard"); shoot("android-remote-$finish-letters-portrait", false) { remote(FaceLabelSet.STANDARD) }
        set("labels", "playstation")
        uiAutomation.setRotation(android.app.UiAutomation.ROTATION_FREEZE_90)
        shoot("android-remote-$finish-landscape", true) { remote(FaceLabelSet.PLAYSTATION) }
        uiAutomation.setRotation(android.app.UiAutomation.ROTATION_FREEZE_0)
        set("mode", "gamepad"); set("layout", "classic"); set("labels", "standard")
        shoot("android-pad-dpad-$finish-letters-landscape", true) { pad(FaceLabelSet.STANDARD, false) }
      }
      checks.add("Screens of the running app in classic, cobalt and neon: gamepads, wheel and flight stick in landscape, the Remote in portrait and landscape")
    } finally {
      uiAutomation.setRotation(android.app.UiAutomation.ROTATION_FREEZE_0)
      main { prefs().edit().remove("controller-labels").apply(); activity.finish() }
      targetContext.getSharedPreferences("controller", 0).edit().remove("controller.layout").commit()
    }
  }

  override fun onStart() {
    val result = Bundle(); var status = Activity.RESULT_CANCELED
    val summary = JSONObject()
    // The stored button letters (Shapes) and the rest of the app's settings go back to how they were.
    val kept = DeviceState(this, listOf(MainActivity::class.java.name, "modes", "controller", "feedback"))
    try {
      renderContext = targetContext.createConfigurationContext(android.content.res.Configuration(targetContext.resources.configuration).apply { densityDpi = 160; fontScale = 1f })
      folder = File(targetContext.filesDir, "ShapesEvidence").apply { if (only.isEmpty()) deleteRecursively(); mkdirs() }
      main { Fonts.init(renderContext.assets) }
      // Keep all device sound off.
      targetContext.getSharedPreferences("controller", 0).edit().putString("press.sound", "off").apply()
      if (only.isEmpty() || only == "pixels") {
        geometry()
        val pads = pads(); summary.put("pad", pads.json())
        checks.add("Pad: ${pads.shapes} shapes in ${pads.renders} renders on ${PadTheme.all.size} finishes x ${padLayouts.size} layouts; worst centre ${pads.worstCentre} dp, farthest ink ${pads.worstReach} of the cap radius, least outline overlap ${pads.leastOverlap} (${pads.leastOverlapAt}), least margin over a tenth larger or smaller ${pads.leastSizeMargin} (glowing ${pads.leastGlowSizeMargin}), least contrast share of the letter's ${pads.leastContrastShare}")
        val mixes = mixes(); summary.put("mixes", mixes.json())
        checks.add("Mixes: ${mixes.shapes} shapes in ${mixes.renders} renders; least contrast ${mixes.leastContrast}, worst centre ${mixes.worstCentre} dp, least outline overlap ${mixes.leastOverlap}, least margin over a tenth larger or smaller ${mixes.leastSizeMargin}")
        val surfaces = surfaces(); summary.put("surfaces", surfaces.json())
        checks.add("Wheel, flight and Remote: ${surfaces.shapes} shapes in ${surfaces.renders} renders; worst centre ${surfaces.worstCentre} dp, farthest ink ${surfaces.worstReach} of the key radius, least outline overlap ${surfaces.leastOverlap} (${surfaces.leastOverlapAt}), least margin over a tenth larger or smaller ${surfaces.leastSizeMargin} (glowing ${surfaces.leastGlowSizeMargin})")
        words(); gameWords()
      }
      if (only == "words") { words(); gameWords() }
      if (only.isEmpty() || only == "pictures") pictures()
      if (only.isEmpty() || only == "activity") activityChecks()
      if (only == "screens") screens()
      summary.put("passed", true).put("checks", JSONArray(checks))
      File(folder, "android-shapes.json").writeText(summary.toString(2))
      result.putString("stream", "\nSHAPES: ${checks.size} checks passed.\n" + checks.joinToString("\n") { "- $it" } + "\nPNGs and android-shapes.json in files/ShapesEvidence.\n")
      result.putBoolean("passed", true); status = Activity.RESULT_OK
    } catch (e: Throwable) {
      runCatching { File(folder, "android-shapes.json").writeText(summary.put("passed", false).put("checks", JSONArray(checks)).put("failure", e.toString()).toString(2)) }
      result.putString("stream", "\nFAIL after ${checks.size} checks: ${e.stackTraceToString()}\n"); result.putBoolean("passed", false)
    } finally {
      // Close the app first, so nothing it saves while closing lands after the restore.
      runCatching { if (::activity.isInitialized && !activity.isDestroyed) { main { activity.finish() }; val end = SystemClock.uptimeMillis() + 8000; while (!activity.isDestroyed && SystemClock.uptimeMillis() < end) SystemClock.sleep(50) } }
      runCatching { kept.restore() }.onSuccess { result.putString("stream", result.getString("stream", "") + "Restored: ${kept.summary}\n") }
        .onFailure { result.putString("stream", result.getString("stream", "") + "Could not restore the device: $it\n") }
    }
    finish(status, result)
  }
}
