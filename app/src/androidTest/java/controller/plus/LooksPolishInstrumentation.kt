package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.os.Debug
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Held controls on the production painters, drawn off screen at one pixel per design unit.
 * `-e only held|contained|surfaces|inplace|colours|glow|glow2x|glow3x|glowOwn|glowShoulders|glowInside|glowOnce` narrows a run. All state stays in the test app.
 */
class LooksPolishInstrumentation : Instrumentation() {
  private lateinit var ctx: Context
  private var only = "all"
  private val failures = JSONArray()
  private val report = JSONObject()

  private var arguments: Bundle? = null
  override fun onCreate(args: Bundle?) { super.onCreate(args); arguments = args; only = args?.getString("only") ?: "all"; start() }
  private fun <T> main(block: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(block) }; return r!!.getOrThrow() }
  private fun fail(case: String, detail: Any) { if (failures.length() < 80) failures.put(JSONObject().put("case", case).put("detail", detail)) else failures.put(case) }
  private fun size(v: View, w: Int, h: Int) {
    v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
    v.layout(0, 0, w, h)
  }
  /** The view as the screen would show it, as packed pixels. */
  private fun image(v: View): IntArray {
    val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
    b.density = Bitmap.DENSITY_NONE
    v.draw(Canvas(b))
    return IntArray(v.width * v.height).also { b.getPixels(it, 0, v.width, 0, 0, v.width, v.height); b.recycle() }
  }
  private fun field(o: Any, name: String): Any? {
    var c: Class<*>? = o.javaClass
    while (c != null) { try { return c.getDeclaredField(name).apply { isAccessible = true }.get(o) } catch (_: NoSuchFieldException) { c = c.superclass } }
    error(name)
  }
  private fun call(o: Any, name: String): Any? {
    var c: Class<*>? = o.javaClass
    while (c != null) { c.declaredMethods.firstOrNull { it.name == name && it.parameterCount == 0 }?.let { it.isAccessible = true; return it.invoke(o) }; c = c.superclass }
    error(name)
  }
  private fun difference(a: Int, b: Int) = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))
  /** Coverage of a filled (and optionally fattened) path, one byte per pixel. */
  private fun coverage(w: Int, h: Int, path: Path, grow: Float = 0f): ByteArray {
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
    Canvas(b).drawPath(path, Paint().apply { style = if (grow > 0) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL; strokeWidth = grow * 2; strokeJoin = Paint.Join.ROUND })
    val buffer = java.nio.ByteBuffer.allocate(b.rowBytes * h)
    b.copyPixelsToBuffer(buffer)
    val row = b.rowBytes
    b.recycle()
    return ByteArray(w * h) { buffer.get((it / w) * row + it % w) }
  }

  private val layouts = listOf("classic", "two-buttons", "stick", "full-inner", "full-top", "full-off", "console") +
    listOf("dpad", "stick").flatMap { move -> (1..4).map { "compact-$move-$it" } }

  private fun pad(name: String, finish: String): ControllerPad {
    PadLayout.Triggers.save(ctx, when (name) { "full-top" -> PadLayout.Triggers.STACKED; "full-off" -> PadLayout.Triggers.OFF; else -> PadLayout.Triggers.INNER })
    return ControllerPad(ctx).apply {
      ignoreSafeInsets = true; skinName = finish
      completeControls = name.startsWith("full"); console = name == "console"; twoButtons = name == "two-buttons"; analog = name == "stick"
      if (name.startsWith("compact")) { val s = name.split("-"); compact = CompactPad(s[1] == "dpad", FACE_IDS.take(s[2].toInt()).associateWith { "GO" }, true) }
      animation = false; size(this, 1000, 450); captureTime = 1250
    }
  }

  /**
   * Every control of the pad: its name, the button that holds it, its outline, what hides part
   * of it (a flap runs on behind the shell), and the part whose shadow moves with it.
   */
  private class Control(val name: String, val button: Int, val outline: Path, val behind: List<Path> = emptyList(), val whole: Path = outline)
  /** The pixels of a control that show. Masks, not path arithmetic: a flap's edge runs along the shell's. */
  private fun visible(w: Int, h: Int, control: Control): ByteArray {
    val mask = coverage(w, h, control.outline)
    for (cover in control.behind) { val hidden = coverage(w, h, cover); for (i in mask.indices) if (hidden[i].toInt() and 0xff >= 128) mask[i] = 0 }
    return mask
  }
  private fun controls(p: ControllerPad): List<Control> {
    val l = p.layout
    val out = mutableListOf(Control("menu", 16, l.circle(l.menu, l.menuRadius)))
    l.facePositions.forEachIndexed { i, c -> if (c != null) out.add(Control("face-$i", intArrayOf(3, 1, 0, 2)[i], l.circle(c, l.faceButtonRadius))) }
    if (l.hasSelect) out.add(Control("select", 8, l.selectPath))
    if (l.hasStart) out.add(Control("start", 9, l.startPath))
    listOf(l.leftStick, l.rightStick).forEachIndexed { i, c -> if (c != null) out.add(Control("stick-$i", 10 + i, l.circle(c, l.stickCap))) }
    if (l.hasDpad) {
      val c = l.dpad; val a = l.dpadArm; val h = a * 0.355f
      // Each arm from where it leaves the hub to its tip.
      val arms = listOf(RectF(c.x - h, c.y - a, c.x + h, c.y - h), RectF(c.x - h, c.y + h, c.x + h, c.y + a), RectF(c.x - a, c.y - h, c.x - h, c.y + h), RectF(c.x + h, c.y - h, c.x + a, c.y + h))
      // The whole cross tilts with a held arm: its shadow moves all round it.
      arms.forEachIndexed { i, r -> out.add(Control("dpad-$i", 12 + i, Kit.rect(r, 0f), whole = l.dpadPath())) }
    }
    if (l.kind !in listOf(PadLayout.Kind.CONSOLE, PadLayout.Kind.COMPACT)) for (left in listOf(true, false)) {
      // A flap shows only above the shell (and a top trigger only above its bumper).
      out.add(Control("shoulder-$left", if (left) 4 else 5, l.shoulderPath(left, false), listOf(l.bodyPath())))
      if (l.triggers) out.add(if (l.innerTriggers) Control("trigger-$left", if (left) 6 else 7, l.innerTriggerPath(left))
        else Control("trigger-$left", if (left) 6 else 7, l.shoulderPath(left, true), listOf(l.bodyPath(), l.shoulderPath(left, false))))
    }
    val k = p.drawnRect.width() / l.width
    val matrix = Matrix().apply { setScale(k, k) }
    fun mapped(path: Path) = Path(path).apply { transform(matrix) }
    return out.map { Control(it.name, it.button, mapped(it.outline), it.behind.map(::mapped), mapped(it.whole)) }
  }

  /** B2: every control, held, differs from idle in at least 6 % of its own pixels. */
  private fun heldPads() {
    var checked = 0; var least = 1.0
    for (f in PadTheme.all) for (name in layouts) main {
      val p = pad(name, f.id)
      val idle = image(p)
      p.showPressed((0..16).toList())
      val held = image(p)
      for (control in controls(p)) {
        val mask = visible(p.width, p.height, control)
        var total = 0; var changed = 0
        for (i in mask.indices) if (mask[i].toInt() and 0xff >= 128) { total++; if (difference(idle[i], held[i]) >= CHANGED) changed++ }
        if (total < 40) { fail("held ${f.id}/$name/${control.name}", "only $total pixels show"); continue }
        val ratio = changed.toDouble() / total
        checked++; least = min(least, ratio)
        if (ratio < 0.06) fail("held ${f.id}/$name/${control.name}", ratio)
      }
    }
    report.put("heldPad", JSONObject().put("outlines", checked).put("least", least))
  }

  /**
   * B2: held light belongs to its control. One control held at a time, nothing changes further
   * than a shadow's reach from that control's outline, and a flap that runs on behind a
   * see-through shell throws no light through it.
   */
  private fun containedPads() {
    var checked = 0; var worst = 0
    for (finish in listOf("classic", "snow", "flamingo", "arcade", "lava", "crystal", "smoke")) for (name in listOf("classic", "full-inner", "full-top", "console")) main {
      val p = pad(name, finish)
      val idle = image(p)
      val l = p.layout
      val k = p.drawnRect.width() / l.width
      val shell = Path(l.bodyPath()).apply { transform(Matrix().apply { setScale(k, k) }) }
      val inside = coverage(p.width, p.height, shell)
      val rim = coverage(p.width, p.height, Path().apply { Paint().apply { style = Paint.Style.STROKE; strokeWidth = 16 * k }.getFillPath(shell, this) })
      val clear = Color.alpha(p.theme.bodyTop) < 255
      for (control in controls(p)) {
        p.showPressed(listOf(control.button))
        val held = image(p)
        p.showReleased(listOf(control.button))
        val flap = control.name.startsWith("shoulder") || (control.name.startsWith("trigger") && !l.innerTriggers)
        val near = coverage(p.width, p.height, control.whole, 26 * k)
        var most = 0
        for (i in idle.indices) {
          val d = difference(idle[i], held[i])
          if (d == 0) continue
          val deep = inside[i].toInt() and 0xff >= 128 && rim[i].toInt() and 0xff < 128
          // Behind a clear shell the flap itself is seen moving; its light must not be.
          val limit = if (flap && deep) (if (clear) 40 else 2) else if (near[i].toInt() and 0xff >= 128) 255 else 2
          if (d > limit) most = max(most, d)
        }
        checked++; worst = max(worst, most)
        if (most > 0) fail("contained $finish/$name/${control.name}", most)
      }
    }
    report.put("contained", JSONObject().put("controls", checked).put("worstEscape", worst))
  }

  /** B2 on the wheel, the flight stick and both Remote hands. */
  private fun heldSurfaces() {
    var checked = 0; var least = 1.0
    for (f in PadTheme.all) for (mode in listOf("wheel", "flight", "remote-right", "remote-left")) main {
      val v: DrawnSurface = when (mode) {
        "wheel" -> WheelSurface(ctx)
        "flight" -> FlightSurface(ctx)
        else -> RemoteSurface(ctx).apply { config = RemoteConfig(hand = if (mode.endsWith("left")) "left" else "right", stick = true) }
      }
      v.ignoreSafeInsets = true; v.theme = f; v.effects = false; v.captureTime = 1250
      size(v, if (mode.startsWith("remote")) 450 else 1000, if (mode.startsWith("remote")) 900 else 460)
      val idle = image(v)
      val ids = when (v) {
        is WheelSurface -> { v.pose(0.0, 1.0, 1.0, (0..16).toList()); listOf("wheel.button0", "wheel.button1", "wheel.button2", "wheel.button3", "wheel.l", "wheel.r", "wheel.select", "wheel.start", "wheel.centre", "controller.options", "wheel.brake", "wheel.gas") }
        is FlightSurface -> { v.pose(0.0, 0.0, 0.0, (0..16).toList()); listOf("flight.fire", "flight.button1", "flight.button2", "flight.button3", "flight.l", "flight.r", "flight.select", "flight.start", "flight.level", "controller.options") }
        else -> {
          val state = field(v, "controls") as Controls
          state.buttons[0] = 1.0; state.buttons[1] = 1.0
          for (i in 0 until v.childCount) v.getChildAt(i).isPressed = true
          v.invalidate()
          listOf("face.south", "face.east", "calibrate", "remote.view", "remote.motion.toggle", "controller.options")
        }
      }
      val held = image(v)
      @Suppress("UNCHECKED_CAST") val items = call(v, "accessItems") as List<Any>
      for (id in ids) {
        val item = items.firstOrNull { field(it, "id") == id } ?: error("Missing $mode/$id")
        // The middle of the control: an ellipse well inside the rectangle a finger aims at.
        val r = RectF(field(item, "rect") as RectF).apply { inset(width() * 0.22f, height() * 0.22f) }
        val a = v.view(P(r.left, r.top)); val z = v.view(P(r.right, r.bottom))
        val mask = coverage(v.width, v.height, Kit.oval(RectF(a[0], a[1], z[0], z[1])))
        var total = 0; var changed = 0
        for (i in mask.indices) if (mask[i].toInt() and 0xff >= 128) { total++; if (difference(idle[i], held[i]) >= CHANGED) changed++ }
        if (total == 0) continue
        val ratio = changed.toDouble() / total
        checked++; least = min(least, ratio)
        if (ratio < 0.06) fail("held ${f.id}/$mode/$id", ratio)
      }
    }
    report.put("heldSurfaces", JSONObject().put("regions", checked).put("least", least))
  }

  /** B3: a look changed in place paints exactly what a pad built in that look paints. */
  private fun looksInPlace() {
    var worst = 0; var pixels = 0L
    for (finish in listOf("classic", "brick", "lava", "crystal", "carbon", "gold")) for (name in listOf("console", "full-inner")) main {
      val fresh = image(pad(name, finish))
      val p = pad(name, "snow")
      image(p)
      p.skinName = finish
      val changed = image(p)
      for (i in fresh.indices) worst = max(worst, difference(fresh[i], changed[i]))
      pixels += fresh.size
    }
    report.put("looksInPlace", JSONObject().put("worst", worst).put("pixels", pixels))
    if (worst > 0) fail("look changed in place", worst)
  }

  /** A context drawing at [dpi] (320 for two device pixels per dp, 480 for three). */
  private fun densityContext(dpi: Int): Context = targetContext.createConfigurationContext(Configuration(targetContext.resources.configuration).apply { densityDpi = dpi; fontScale = 1f })
  /** One shape on a phone's screen at [dpi]: landscape 2424 x 1080 at 3x (1616 x 720 at 2x), the Remote upright. */
  private class Shape(val view: View, val glow: BodyGlow, val silhouette: List<Path>, val bodies: List<Path>?, val ignore: List<Path>, val unit: Float)
  private fun shape(name: String, f: PadTheme, dpi: Int, own: ControllerLook? = null): Shape {
    val c = densityContext(dpi); val long = dpi * 2424 / 480; val short = dpi * 1080 / 480
    if (name.startsWith("pad:")) {
      val layout = name.drop(4)
      PadLayout.Triggers.save(ctx, when (layout) { "full-top" -> PadLayout.Triggers.STACKED; "full-off" -> PadLayout.Triggers.OFF; else -> PadLayout.Triggers.INNER })
      val p = ControllerPad(c).apply {
        ignoreSafeInsets = true; look = own ?: ControllerLook.matched(f.id)
        completeControls = layout.startsWith("full"); console = layout == "console"; twoButtons = layout == "two-buttons"; analog = layout == "stick"
        if (layout.startsWith("compact")) { val s = layout.split("-"); compact = CompactPad(s[1] == "dpad", FACE_IDS.take(s[2].toInt()).associateWith { "GO" }, true) }
        animation = false; captureTime = 1250
      }
      size(p, long, short)
      // The drawn canvas: on a tablet a gamepad's 16:9 canvas sits centred, below the view's top.
      val drawn = p.drawnRect; val k = drawn.width() / p.layout.width
      val m = Matrix().apply { setScale(k, k); postTranslate(drawn.left, drawn.top) }
      return Shape(p, p.glow, p.glowSilhouette().map { Path(it).apply { transform(m) } }, null, emptyList(), k)
    }
    val s: DrawnSurface = when (name) { "wheel" -> WheelSurface(c); "flight" -> FlightSurface(c); else -> RemoteSurface(c).apply { config = RemoteConfig(hand = if (name.endsWith("left")) "left" else "right", stick = true) } }
    s.ignoreSafeInsets = true; s.theme = f; s.effects = false; s.captureTime = 1250
    if (name.startsWith("remote")) size(s, short, long) else size(s, long, short)
    val a = s.view(P(0f, 0f)); val z = s.view(P(1f, 1f))
    val m = Matrix().apply { setScale(z[0] - a[0], z[1] - a[1]); postTranslate(a[0], a[1]) }
    fun mapped(paths: List<Path>) = paths.map { Path(it).apply { transform(m) } }
    return Shape(s, s.glow, mapped(s.glowPaths), mapped(s.glowBodies), mapped(s.standingOnGlow), (z[0] - a[0]) * s.glowUnit)
  }
  private val glowShapes get() = layouts.map { "pad:$it" } + listOf("wheel", "flight", "remote-right", "remote-left")
  /** The surface a shape's glow is drawn on, for [BodyGlow.color]. */
  private fun surfaceOf(name: String) = name.takeIf { it == "wheel" || it == "flight" }

  /**
   * The body glow against the contract (qa/body-glow/CONTRACT.md), measured as the SDK measures
   * it (GlowMeasure, from a mask of the body's own paths): [finishes] on every shape at [dpi].
   */
  private fun glows(dpi: Int, finishes: List<PadTheme>, tag: String) {
    var cases = 0; var near = 255.0; var far = 0.0; var step = 0.0; var profile = 0.0; var share = 0.0; var longest = 0.0; var worstProfile = ""
    for (name in glowShapes) {
      var geometry: GlowMeasure.Geometry? = null
      for (f in finishes) main {
        val s = shape(name, f, dpi)
        val g = geometry ?: GlowMeasure.geometry(s.view.width, s.view.height, s.silhouette, s.unit, s.bodies ?: s.silhouette, s.ignore).also { geometry = it }
        val r = GlowMeasure.measure(g, image(s.view), BodyGlow.color(f, surfaceOf(name)))
        cases++; near = min(near, r.near); far = max(far, r.far); step = max(step, r.step); share = max(share, r.lowShare); longest = max(longest, r.longestLow)
        if (r.profileWorst > profile) { profile = r.profileWorst; worstProfile = "${f.id}/$name" }
        val why = mutableListOf<String>()
        if (r.near < 30) why.add("8 points %.1f".format(r.near))
        if (r.far >= 6) why.add("60 points %.1f".format(r.far))
        // At most 2 levels: a change of exactly 2 on every channel is 2.0000000000000004.
        if (r.step > 2.001) why.add("step %.2f at %s".format(r.step, r.stepAt))
        if (r.profileWorst > 4) why.add("profile %.1f".format(r.profileWorst))
        if (r.lowShare > .08 || r.longestLow > 48) why.add("body against glow %.1f%%, %.0f points".format(r.lowShare * 100, r.longestLow))
        if (why.isNotEmpty()) fail("glow $tag ${f.id}/$name", why.joinToString(", "))
      }
    }
    report.put("glow-$tag", JSONObject().put("cases", cases).put("least8", near).put("most60", far).put("largestStep", step).put("worstProfile", profile).put("worstProfileCase", worstProfile)
      .put("bodyAgainstGlowShare", share).put("bodyAgainstGlowLongestPoints", longest))
  }

  /**
   * Your own colours recolour a whole look as the browser does (the SDK's look-colour vectors, as
   * iOS LookColourTests checks them): every colour of the sampled themes within a level, the
   * pattern's alpha included, black or white ink and seams exactly, and each theme's light rim.
   */
  private fun colourThemes() {
    val vectors = JSONObject(context.assets.open("look-colour-vectors.json").bufferedReader().use { it.readText() })
    val themes = vectors.getJSONArray("themes")
    fun strings(a: JSONArray?) = a?.let { (0 until it.length()).map { i -> if (it.isNull(i)) null else it.getString(i).lowercase() } }
    // An opaque colour may be written with its alpha (Pop Camo's pattern is "#5c50bbff" in the catalogue).
    fun opaque(c: String?) = if (c != null && c.length == 9 && c.endsWith("ff")) c.substring(0, 7) else c
    fun apart(a: List<String?>, b: List<String?>): Double {
      if (a.size != b.size) return 255.0
      return a.indices.maxOfOrNull { i ->
        val x = opaque(a[i]); val y = opaque(b[i])
        if (x == null || y == null) (if (x == y) 0.0 else 255.0) else if (x.length != y.length) 255.0
        else (0 until if (x.length == 9) 4 else 3).maxOf { abs(LookColour.channel(x, it) - LookColour.channel(y, it)) }
      } ?: 0.0
    }
    // The app derives dish, recess, rubber and bumper itself, a level from the browser's rounding at
    // most; recolouring near the edge of the colours a screen can show can double that.
    var worst = 0.0; var worstCase = ""; var worstDerived = 0.0; var derivedCase = ""
    val derived = setOf("dish", "recess", "rubber", "bumper")
    for (i in 0 until themes.length()) {
      val v = themes.getJSONObject(i); val id = v.getString("look"); val own = v.getJSONObject("colours")
      val colours = own.keys().asSequence().associateWith { own.getString(it) }
      val want = v.getJSONObject("theme")
      val t = main { PadTheme.named(id).recoloured(colours) }
      val hex = LookColour::hexAlphaOf
      val mine = mapOf("top" to listOf(hex(t.bodyTop)), "bottom" to listOf(hex(t.bodyBottom)), "bumper" to listOf(hex(t.bumper)), "dish" to listOf(hex(t.dish)),
        "recess" to listOf(hex(t.dpadRecess)), "rubber" to listOf(hex(t.rubber)), "buttons" to t.buttons.map(hex), "dpad" to listOf(hex(t.dpad)), "stick" to listOf(hex(t.stick)),
        "accent" to listOf(t.plusHex), "accents" to t.accent.map(hex), "pattern" to t.patternHex.orEmpty())
      for ((key, colour) in mine) {
        val theirs = when (val w = want.opt(key)) { is String -> listOf(w.lowercase()); is JSONArray -> strings(w)!!; else -> continue }
        val d = apart(colour, theirs); val at = "$id $colours $key: $colour for $theirs"
        if (key in derived) { if (d > worstDerived) { worstDerived = d; derivedCase = at } } else if (d > worst) { worst = d; worstCase = at }
      }
      strings(want.optJSONArray("labels"))?.let { if (it != t.labels.map(LookColour::rgbOf)) fail("colours $id $colours labels", "${t.labels.map(LookColour::rgbOf)} for $it") }
      (want.opt("print") as? String)?.let { if (apart(listOf(LookColour.rgbOf(t.print)), listOf(it.lowercase())) > 1) fail("colours $id $colours print", "${LookColour.rgbOf(t.print)} for $it") }
      strings(want.optJSONArray("buttonRims"))?.let { theirs -> val seams = t.buttonRims.map { it?.let(LookColour::rgbOf) }; if (seams != theirs) fail("colours $id $colours seams", "$seams for $theirs") }
      val rim = v.getJSONObject("rim"); val mineRim = LookColour.rim(t)
      if (mineRim.top != rim.getString("top") || abs(mineRim.width - rim.getDouble("width")) > .002) fail("colours $id $colours rim", "$mineRim for $rim")
    }
    if (worst > 1) fail("colours within a level", "$worst at $worstCase")
    if (worstDerived > 2) fail("derived colours within two levels", "$worstDerived at $derivedCase")
    // The logo's + (LookColour.plusColour) on every finish as designed and on each sample body,
    // within a level (the print may sit a level from the browser's).
    val pluses = vectors.getJSONObject("pluses"); val bodies = listOf<String?>(null) + strings(pluses.getJSONArray("bodies"))!!
    val plusLooks = pluses.getJSONArray("looks"); var worstPlus = 0.0; var plusCase = ""
    for (i in 0 until plusLooks.length()) {
      val v = plusLooks.getJSONObject(i); val id = v.getString("look"); val want = strings(v.getJSONArray("plus"))!!
      for ((k, body) in bodies.withIndex()) {
        val t = main { if (body == null) PadTheme.named(id) else PadTheme.named(id).recoloured(mapOf("body" to body)) }
        val mine = LookColour.rgbOf(LookColour.plusColour(t)); val d = apart(listOf(mine), listOf(want[k]))
        if (d > worstPlus) { worstPlus = d; plusCase = "$id ${body ?: "as designed"}: $mine for ${want[k]}" }
      }
    }
    if (plusLooks.length() != PadTheme.all.size) fail("pluses", "${plusLooks.length()} looks for ${PadTheme.all.size}")
    if (worstPlus > 1) fail("plus within a level", "$worstPlus at $plusCase")
    report.put("colours", JSONObject().put("themes", themes.length()).put("worstLevels", worst).put("worstCase", worstCase).put("worstPlusLevels", worstPlus)
      .put("worstDerivedLevels", worstDerived).put("derivedCase", derivedCase))
  }

  /** Body colours of the player's own where they come nearest the glow's grey (the SDK's body-glow
   *  test and iOS BodyGlowTests sample the same ones). */
  private val rgbBodies = listOf("#26262b", "#2f2f36", "#3b3b44", "#44444e", "#4f4f58", "#5a5a5a", "#1c2c42", "#2e3324", "#3a1f2a", "#6c6c78", "#101010", "#d6d3cd")
  /**
   * Your own body colours stand apart from the glow (the light rim, LookColour.rim): each on a
   * plain, a camo, a pixel camo and a metal look, Matte too for the glow's own grey, on the
   * gamepad and two other shapes in turn, at [dpi], under the same contract as [glows]. A shell of
   * your own colour has the plain glow.
   */
  private fun glowsOwn(dpi: Int) {
    var cases = 0; var share = 0.0; var longest = 0.0; var turn = 0
    val geometries = HashMap<String, GlowMeasure.Geometry>()
    val others = glowShapes.filter { it != "pad:classic" }
    for (id in listOf("classic", "camo", "pixel-camo", "gunmetal")) for (body in rgbBodies) for (surface in if (body == "#3b3b44") listOf("glossy", "matte") else listOf("glossy")) {
      val look = ControllerLook.matched(id).copy(colours = "$body,,,", surface = surface); val theme = look.theme
      if (BodyGlow.color(theme) != Color.rgb(65, 65, 76)) fail("glow own $id $body", "not the plain glow")
      for (name in listOf("pad:classic", others[turn % others.size], others[(turn + 5) % others.size])) main {
        val s = shape(name, theme, dpi, look)
        val g = geometries.getOrPut(name) { GlowMeasure.geometry(s.view.width, s.view.height, s.silhouette, s.unit, s.bodies ?: s.silhouette, s.ignore) }
        val r = GlowMeasure.measure(g, image(s.view), BodyGlow.color(theme, surfaceOf(name)))
        cases++; share = max(share, r.lowShare); longest = max(longest, r.longestLow)
        val why = mutableListOf<String>()
        if (r.near < 30) why.add("8 points %.1f".format(r.near))
        if (r.far >= 6) why.add("60 points %.1f".format(r.far))
        if (r.step > 2.001) why.add("step %.2f at %s".format(r.step, r.stepAt))
        if (r.lowShare > .08 || r.longestLow > 48) why.add("body against glow %.1f%%, %.0f points".format(r.lowShare * 100, r.longestLow))
        if (why.isNotEmpty()) fail("glow own $id $body${if (surface == "matte") " matte" else ""} on $name", why.joinToString(", "))
      }
      turn++
    }
    report.put("glow-own", JSONObject().put("cases", cases).put("bodyAgainstGlowShare", share).put("bodyAgainstGlowLongestPoints", longest))
  }

  /**
   * Which glow shifts separate a finish's body from its glow: `-e only glowRange -e finishes
   * graphite,crystal -e dpi 480 -e from -30 -e to 40`. Every whole shift in the range is worked
   * out from one picture per shape (the glow is the finish's colour times a falloff over black, so
   * its pixels scale with the colour); the shifts chosen are then checked on real pictures by the
   * matrices. Reports the worst share and run over every shape for each shift, and for each shape
   * the shifts that pass.
   */
  private fun glowRange() {
    val finishes = arguments?.getString("finishes")?.split(',') ?: listOf("graphite")
    val dpi = arguments?.getString("dpi")?.toIntOrNull() ?: 320
    val shifts = ((arguments?.getString("from")?.toIntOrNull() ?: -30)..(arguments?.getString("to")?.toIntOrNull() ?: 40)).toList()
    val share = finishes.associateWith { DoubleArray(shifts.size) }; val longest = finishes.associateWith { DoubleArray(shifts.size) }
    val shareAt = finishes.associateWith { Array(shifts.size) { "" } }; val longestAt = finishes.associateWith { Array(shifts.size) { "" } }
    val passing = JSONObject(); val depths = GlowMeasure.EDGE_DEPTHS.size
    for (name in glowShapes) {
      var geometry: GlowMeasure.Geometry? = null
      for (finish in finishes) main {
        val f = PadTheme.named(finish); val s = shape(name, f, dpi)
        val g = geometry ?: GlowMeasure.geometry(s.view.width, s.view.height, s.silhouette, s.unit, s.bodies ?: s.silhouette, s.ignore).also { geometry = it }
        val px = image(s.view); val now = BodyGlow.color(f, surfaceOf(name)); val current = Color.red(now) - 65
        val low = BooleanArray(px.size); val ok = mutableListOf<Int>()
        for ((k, shift) in shifts.withIndex()) {
          val r = (Color.red(now) + shift - current) / Color.red(now).toDouble()
          val gr = (Color.green(now) + shift - current) / Color.green(now).toDouble()
          val b = (Color.blue(now) + shift - current) / Color.blue(now).toDouble()
          var lows = 0
          for (i in g.outside.indices) {
            val p = px[g.outside[i]]
            val pr = (Color.red(p) * r).roundToInt(); val pg = (Color.green(p) * gr).roundToInt(); val pb = (Color.blue(p) * b).roundToInt()
            var apart = 0
            for (j in 0 until depths) { val q = px[g.inside[i * depths + j]]; apart = maxOf(apart, abs(Color.red(q) - pr), abs(Color.green(q) - pg), abs(Color.blue(q) - pb)) }
            if (apart < 12) { low[g.outside[i]] = true; lows++ }
          }
          val part = if (g.outside.isEmpty()) 0.0 else lows.toDouble() / g.outside.size
          val run = GlowMeasure.longestRun(g, low)
          if (part <= .08 && run <= 48) ok.add(shift)
          if (part > share.getValue(finish)[k]) { share.getValue(finish)[k] = part; shareAt.getValue(finish)[k] = name }
          if (run > longest.getValue(finish)[k]) { longest.getValue(finish)[k] = run; longestAt.getValue(finish)[k] = name }
        }
        passing.put("$finish/$name", ranges(ok))
      }
    }
    for (finish in finishes) {
      val lines = JSONArray()
      for ((k, shift) in shifts.withIndex()) {
        val part = share.getValue(finish)[k]; val run = longest.getValue(finish)[k]
        lines.put("%+d: %.1f%% (%s), %.0f points (%s)%s".format(shift, part * 100, shareAt.getValue(finish)[k], run, longestAt.getValue(finish)[k], if (part <= .08 && run <= 48) " passes" else ""))
      }
      report.put("glowRange-$finish-$dpi", lines)
    }
    report.put("glowRangePassing-$dpi", passing)
  }
  /** [base] with "surface.body" to shift overrides laid over it. */
  private fun seams(base: Map<String, Map<String, Int>>, overrides: Map<String, Int>): Map<String, Map<String, Int>> {
    val out = base.mapValues { it.value.toMutableMap() }.toMutableMap()
    for ((key, shift) in overrides) { val (surface, body) = key.split('.', limit = 2); out.getOrPut(surface) { mutableMapOf() }[body] = shift }
    return out
  }
  /** Whole numbers as runs: "-30..-12, 4..9". */
  private fun ranges(values: List<Int>): String {
    if (values.isEmpty()) return "none"
    val out = mutableListOf<String>(); var first = values[0]; var last = values[0]
    for (v in values.drop(1)) { if (v == last + 1) last = v else { out.add(if (first == last) "$first" else "$first..$last"); first = v; last = v } }
    out.add(if (first == last) "$first" else "$first..$last")
    return out.joinToString(", ")
  }
  /**
   * `-e only glowDiag -e cases graphite/wheel,crystal/flight [-e dpi 480] [-e shifts graphite:-8] [-e seams wheel.graphite:15]`:
   * the measure (with where its largest step is), the first low outline samples, and marked pictures
   * (red: body against glow below 12 levels, green: apart, yellow: a step over 2 levels).
   */
  private fun glowDiag() {
    val cases = arguments?.getString("cases")?.split(',') ?: listOf("graphite/wheel")
    val dpi = arguments?.getString("dpi")?.toIntOrNull() ?: 320
    val saved = BodyGlow.SHIFTS; val savedSeams = BodyGlow.SEAMS
    fun pairs(key: String) = arguments?.getString(key)?.split(',')?.filter { ':' in it }?.associate { it.substringBefore(':') to it.substringAfter(':').trim().toInt() } ?: emptyMap()
    BodyGlow.SHIFTS = saved + pairs("shifts"); BodyGlow.SEAMS = seams(savedSeams, pairs("seams"))
    try {
      for (case in cases) main {
        val (finish, name) = case.split('/').let { it[0] to it[1] }
        val s = shape(name, PadTheme.named(finish), dpi)
        val g = GlowMeasure.geometry(s.view.width, s.view.height, s.silhouette, s.unit, s.bodies ?: s.silhouette, s.ignore)
        val px = image(s.view); val r = GlowMeasure.measure(g, px, BodyGlow.color(PadTheme.named(finish), surfaceOf(name)))
        val marked = px.copyOf(); val lows = JSONArray(); val depths = GlowMeasure.EDGE_DEPTHS.size
        for (k in g.outside.indices) {
          val o = g.outside[k]; var apart = 0
          for (j in 0 until depths) { val q = px[g.inside[k * depths + j]]; apart = maxOf(apart, difference(q, px[o])) }
          marked[o] = if (apart < 12) Color.RED else Color.GREEN
          if (apart < 12 && lows.length() < 12) { val q = px[g.inside[k * depths]]; lows.put("(${o % g.width},${o / g.width}) out ${Color.red(px[o])},${Color.green(px[o])},${Color.blue(px[o])} in ${Color.red(q)},${Color.green(q)},${Color.blue(q)}") }
        }
        for (i in px.indices) if (g.points[i] >= 0 && g.clear[i]) for (j in intArrayOf(i + 1, i + g.width)) {
          if (j >= px.size || (j == i + 1 && i % g.width + 1 >= g.width) || !g.clear[j] || g.points[j] < 0) continue
          if (abs(GlowMeasure.lum(px[j]) - GlowMeasure.lum(px[i])) > 2.001) marked[i] = Color.YELLOW
        }
        for ((tag, pixels) in listOf("diag" to marked, "plain" to px)) {
          val b = Bitmap.createBitmap(g.width, g.height, Bitmap.Config.ARGB_8888); b.setPixels(pixels, 0, g.width, 0, 0, g.width, g.height)
          File(targetContext.filesDir, "glow-$tag-$finish-$name-$dpi.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; b.recycle()
        }
        report.put("glowDiag-$case-$dpi", JSONObject().put("glow", "#%06x".format(BodyGlow.color(PadTheme.named(finish), surfaceOf(name)) and 0xffffff)).put("measure", r.toString()).put("low", lows))
      }
    } finally { BodyGlow.SHIFTS = saved; BodyGlow.SEAMS = savedSeams }
  }
  /** Pictures only, with nothing newer than 1.13.3 (`-e only glowPictures -e cases graphite/wheel -e dpi
   *  320`), so the same runner shows the glow of a build before PH-03 and after it. */
  private fun glowPictures() {
    val dpi = arguments?.getString("dpi")?.toIntOrNull() ?: 320
    for (case in arguments?.getString("cases")?.split(',') ?: listOf("graphite/wheel")) main {
      val (finish, name) = case.split('/').let { it[0] to it[1] }
      val s = shape(name, PadTheme.named(finish), dpi); val v = s.view
      // -e hidden 1: the same picture without the glow (what the body alone paints outside its outline).
      if (arguments?.getString("hidden") == "1") s.glow.hidden = true
      val px = image(v); s.glow.hidden = false
      val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); b.setPixels(px, 0, v.width, 0, 0, v.width, v.height)
      File(targetContext.filesDir, "glow-shot-$finish-$name-$dpi.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; b.recycle()
    }
  }
  /** Holding the shoulders changes no pixel of the screen around the pad; the strip they leave is lit. */
  private fun glowShoulders() {
    var checked = 0
    for (layout in listOf("full-top", "full-inner", "classic")) for (finish in listOf("classic", "arcade", "crystal", "smoke")) main {
      val s = shape("pad:$layout", PadTheme.named(finish), 320); val p = s.view as ControllerPad
      val g = GlowMeasure.geometry(p.width, p.height, s.silhouette, s.unit)
      val idle = image(p); p.showPressed(listOf(4, 5, 6, 7)); val held = image(p)
      var changed = 0
      // The screen around the pad, one pixel clear of the outline's antialiased edge (a flap's
      // edge pixels are partly flap at rest, and the flap moves).
      for (i in idle.indices) if (g.points[i] >= 0 && g.clear[i] && idle[i] != held[i]) changed++
      val m = Matrix().apply { setScale(s.unit, s.unit) }
      // The rearmost flap: with nothing behind it, the strip it leaves is the screen.
      val stacked = p.layout.triggers && !p.layout.innerTriggers
      val flap = Path(p.layout.shoulderPath(true, stacked)).apply { transform(m) }
      val rest = GlowMeasure.mask(listOf(flap), p.width, p.height); val moved = GlowMeasure.mask(listOf(Path(flap).apply { offset(0f, 3 * s.unit) }), p.width, p.height)
      val shell = GlowMeasure.mask(listOf(Path(p.layout.bodyPath()).apply { transform(m) }), p.width, p.height)
      var strip = 0; var dark = 255.0
      for (i in idle.indices) if (rest[i].toInt() and 0xff == 255 && moved[i].toInt() == 0 && shell[i].toInt() == 0) { strip++; dark = min(dark, GlowMeasure.lum(held[i])) }
      checked++
      if (changed > 0 || strip == 0 || dark < 30) fail("glow shoulders $finish/$layout", "$changed screen pixels changed, strip $strip pixels, darkest $dark")
    }
    report.put("glowShoulders", JSONObject().put("cases", checked))
  }

  /** Hiding the glow changes no pixel inside the body, on solid and see-through plastic. */
  private fun glowInside() {
    var checked = 0
    for (name in listOf("pad:full-top", "pad:classic", "pad:console", "wheel", "flight", "remote-right")) for (finish in listOf("classic", "arcade", "crystal", "smoke", "fire", "atomic")) main {
      val s = shape(name, PadTheme.named(finish), 320)
      val shown = image(s.view)
      s.glow.hidden = true
      val hidden = image(s.view)
      s.glow.hidden = false
      val body = GlowMeasure.mask(s.bodies ?: s.silhouette, s.view.width, s.view.height)
      var changed = 0
      for (i in shown.indices) if (body[i].toInt() and 0xff == 255 && shown[i] != hidden[i]) changed++
      checked++
      if (changed > 0) fail("glow inside $finish/$name", "$changed pixels inside the body change")
    }
    report.put("glowInside", JSONObject().put("cases", checked))
  }

  /**
   * Frame time: the pad painting a moving effect (Lava, two sticks, at 3x) into a software
   * canvas, the main thread's own processor time per frame, with and without its glow, in
   * alternating runs of 60 frames. The glow is laid out once per layout, so a frame only draws
   * it pixel for pixel. Also how long one falloff and one layout on the view take to make. One
   * frame per trip to the main thread: holding it for seconds gets the test killed as unresponsive.
   */
  private fun glowFrames() {
    val s = main { shape("pad:full-inner", PadTheme.named("lava"), 480) }; val p = s.view as ControllerPad
    main { p.animation = true }
    val b = Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888); val c = Canvas(b)
    fun run(hidden: Boolean): Double {
      var total = 0L
      for (f in 0 until 60) total += main { p.glow.hidden = hidden; p.captureTime = 1000L + f * 16L; val a = Debug.threadCpuTimeNanos(); p.draw(c); Debug.threadCpuTimeNanos() - a }
      return total / 60.0 / 1e6
    }
    run(false); run(true)
    val withGlow = mutableListOf<Double>(); val withoutGlow = mutableListOf<Double>()
    repeat(4) { withGlow.add(run(false)); withoutGlow.add(run(true)) }
    main { p.glow.hidden = false }
    val made = main { val a = Debug.threadCpuTimeNanos(); BodyGlow.field(s.silhouette.map { Path(it).apply { transform(Matrix().apply { setScale(1 / s.unit, 1 / s.unit) }) } }, p.layout.width, p.layout.height); (Debug.threadCpuTimeNanos() - a) / 1e6 }
    // A new size: the falloff and its layout on the view, made once, timed with the frame that makes them.
    main { size(p, p.width - 2, p.height) }
    val laidFrame = main { val a = Debug.threadCpuTimeNanos(); p.draw(c); (Debug.threadCpuTimeNanos() - a) / 1e6 }
    b.recycle()
    report.put("glowFrames", JSONObject().put("withGlowMs", JSONArray(withGlow)).put("withoutGlowMs", JSONArray(withoutGlow)).put("falloffMs", made).put("frameMakingTheGlowMs", laidFrame))
  }

  /** The falloff is made once per layout: frames, presses, effects and finish changes make no other. */
  private fun glowOnce() = main {
    val s = shape("pad:full-inner", PadTheme.classic, 320); val p = s.view as ControllerPad
    image(p)
    val made = p.glow.fields
    // Laid out on the view once, and again only when the plastic switches between solid and see-through.
    var switches = 0; var clear = BodyGlow.seeThrough(PadTheme.classic)
    for (f in PadTheme.all) { p.skinName = f.id; image(p); if (BodyGlow.seeThrough(f) != clear) { switches++; clear = !clear } }
    val laid = p.glow.laidOut
    p.showPressed((0..16).toList()); image(p); p.showReleased((0..16).toList()); p.animation = true; image(p); p.animation = false; image(p)
    if (made < 1 || p.glow.fields != made) fail("glow made again", "${p.glow.fields} falloffs for one layout")
    if (laid != 1 + switches || p.glow.laidOut != laid) fail("glow laid out again", "${p.glow.laidOut} layouts on the view; $switches switches between solid and see-through plastic")
    size(p, 1700, 760); image(p)
    if (p.glow.fields != made + 1) fail("glow for a new size", "${p.glow.fields}")
    report.put("glowOnce", JSONObject().put("falloffs", p.glow.fields).put("laidOut", p.glow.laidOut).put("switches", switches))
  }

  /**
   * The colour of the game's player on every kind of controller (`-e only playerColor`): the glow keeps
   * its falloff in that colour, also in one without any red, green or blue, the body keeps its pixels,
   * no new falloff is made, and without a colour the finish's own grey is back. A picture of each stays
   * in the app's files as player-<shape>.png.
   */
  private fun playerColor() {
    var worst = 0.0
    for ((name, finish, given) in listOf(Triple("pad:full-top", "classic", "#22c7b8"), Triple("pad:compact-stick-2", "graphite", "#ff8000"), Triple("wheel", "slate", "#9a6bff"),
        Triple("flight", "crystal", "#ff4a4a"), Triple("remote-right", "classic", "#00ff00"))) main {
      val s = shape(name, PadTheme.named(finish), 320); val color = BodyGlow.player(given)!!
      fun light(value: Int?) { when (val v = s.view) { is ControllerPad -> v.playerColor = value; is DrawnSurface -> v.playerColor = value } }
      val grey = image(s.view); val made = s.glow.fields
      light(color)
      val lit = image(s.view); val w = s.view.width; val h = s.view.height
      val r = GlowMeasure.measure(GlowMeasure.geometry(w, h, s.silhouette, s.unit, s.bodies ?: s.silhouette, s.ignore), lit, color)
      // The contract's 4 levels are for the grey, whose brightest channel is 76: in proportion for a colour.
      val share = r.profileWorst * 76 / maxOf(Color.red(color), Color.green(color), Color.blue(color))
      worst = max(worst, share)
      if (share > 4 || r.near < 30 || r.far >= 6) fail("player colour $given on $name", "profile %.1f of 4, 8 points %.1f, 60 points %.1f".format(share, r.near, r.far))
      val plastic = GlowMeasure.mask(s.bodies ?: s.silhouette, w, h); var changed = 0
      for (y in 2 until h - 2) for (x in 2 until w - 2) {
        val i = y * w + x
        if (listOf(i, i - 2, i + 2, i - 2 * w, i + 2 * w).all { plastic[it].toInt() and 0xff == 255 } && lit[i] != grey[i]) changed++
      }
      if (changed > 0) fail("player colour inside $name", "$changed pixels of the body change")
      if (s.glow.fields != made) fail("player colour on $name", "a new falloff")
      File(targetContext.filesDir, "player-${name.replace(":", "-")}.png").outputStream().use { Bitmap.createBitmap(lit, w, h, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
      light(null)
      if (!image(s.view).contentEquals(grey)) fail("player colour on $name", "the grey is not back")
    }
    report.put("playerColor", JSONObject().put("worstProfile", worst))
  }

  override fun onStart() {
    try {
      ctx = targetContext.createConfigurationContext(Configuration(targetContext.resources.configuration).apply { densityDpi = 160; fontScale = 1f })
      main { Fonts.init(ctx.assets); PressFeedback.get(ctx).sound = PressFeedback.Sound.OFF }
      // Other glow colours for the whole run, to try them on every check: -e shifts graphite:4 -e seams wheel.graphite:15,flight.crystal:9.
      fun pairs(key: String) = arguments?.getString(key)?.split(',')?.filter { ':' in it }?.associate { it.substringBefore(':') to it.substringAfter(':').trim().toInt() } ?: emptyMap()
      // Set only when given, so a build without the setters (an older app) runs every other check.
      if (only != "glowDiag") { pairs("shifts").takeIf { it.isNotEmpty() }?.let { BodyGlow.SHIFTS = BodyGlow.SHIFTS + it }; pairs("seams").takeIf { it.isNotEmpty() }?.let { BodyGlow.SEAMS = seams(BodyGlow.SEAMS, it) } }
      if (only in listOf("all", "held")) heldPads()
      if (only in listOf("all", "contained")) containedPads()
      if (only in listOf("all", "surfaces")) heldSurfaces()
      if (only in listOf("all", "inplace")) looksInPlace()
      if (only in listOf("all", "glow", "glow2x")) glows(320, PadTheme.all, "2x")
      if (only in listOf("all", "glow", "glow3x")) glows(480, listOf("arcade", "carbon", "graphite", "neon", "classic", "snow", "slate", "smoke", "crystal", "midnight-six").map { PadTheme.named(it) }, "3x")
      if (only in listOf("all", "glow", "glowOwn")) glowsOwn(320)
      if (only in listOf("all", "colours")) colourThemes()
      if (only in listOf("all", "glow", "glowShoulders")) glowShoulders()
      if (only in listOf("all", "glow", "glowInside")) glowInside()
      if (only in listOf("all", "glow", "glowOnce")) glowOnce()
      if (only in listOf("all", "glow", "glowFrames")) glowFrames()
      if (only in listOf("all", "glow", "playerColor")) playerColor()
      if (only == "glowRange") glowRange()
      if (only == "glowPictures") glowPictures()
      if (only == "glowDiag") glowDiag()
    } catch (t: Throwable) { failures.put(JSONObject().put("case", "runner").put("detail", t.stackTraceToString())) }
    report.put("failures", failures)
    File(targetContext.filesDir, "polish-$only.json").writeText(report.toString(2))
    finish(if (failures.length() > 0) Activity.RESULT_CANCELED else Activity.RESULT_OK, Bundle().apply { putString("stream", report.toString()); putBoolean("passed", failures.length() == 0) })
  }

  private companion object {
    /** A pixel has changed when a channel moved by at least this much (as in the desktop's check). */
    const val CHANGED = 12
  }
}
