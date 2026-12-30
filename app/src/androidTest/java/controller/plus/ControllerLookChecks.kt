package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.InputDevice
import android.view.View
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import java.io.File

/** Offline native captures and shoulder input checks on a disposable emulator: -e looks true. */
class ControllerLookChecks(private val test: Instrumentation, private val followUp: Boolean = false, private val flaps: Boolean = false) {
  private var activity: MainActivity? = null
  private val touches = StringBuilder()
  private val captureData = JSONArray()
  private fun <T> main(work: () -> T): T {
    var value: Result<T>? = null
    test.runOnMainSync { value = runCatching(work) }
    return value!!.getOrThrow()
  }
  private fun pad() = MainActivity::class.java.getDeclaredField("pad").apply { isAccessible = true }.get(activity) as ControllerPad
  private fun surface() = MainActivity::class.java.getDeclaredField("surface").apply { isAccessible = true }.get(activity) as? DrawnSurface
  private fun await(label: String, ready: () -> Boolean) {
    val end = SystemClock.uptimeMillis() + 8000
    while (SystemClock.uptimeMillis() < end) { if (main(ready)) return; SystemClock.sleep(80) }
    error(label)
  }
  private fun launch(name: String) {
    activity?.let { main { it.finish() }; test.waitForIdleSync() }
    main {
      test.targetContext.getSharedPreferences("controller", 0).edit().clear().commit()
      test.targetContext.getSharedPreferences("modes", 0).edit().clear().commit()
    }
    val mode = if (name in listOf("wheel", "flight")) name else "gamepad"
    val layout = when { name.startsWith("fin-") || name == "top" -> "full"; name == "console" -> "auto"; else -> name }
    val intent = Intent(test.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("screen", if (name == "console") "options" else "gamepad")
      .putExtra("mode", mode).putExtra("layout", layout)
      .putExtra("skin", if (name.startsWith("fin-")) name.removePrefix("fin-") else "classic")
      .putExtra("triggers", if (name == "top") "stacked" else "inner")
      .putExtra("effects", true)
    activity = test.startActivitySync(intent) as MainActivity
    await("$name did not lay out") { val view = surface() ?: pad(); activity!!.hasWindowFocus() && view.width > view.height && view.height > 0 }
    if (mode != "gamepad") await("Missing $mode") { surface()?.width?.let { it > 0 } == true }
    if (name == "console") await("Settings did not open") { pad().screen.menu != null && pad().console }
    main {
      // Keep the reference pose still; the real sensor loop otherwise replaces it each frame.
      MainActivity::class.java.getDeclaredMethod("stopSurfaceMotion").apply { isAccessible = true }.invoke(activity)
      pad().player = "CLASSIC"
      pad().connectionText = "LAN · 3 MS"
      pad().attract = false
      if (name == "console") { pad().screen.menu!!.cursor = 1; pad().screen.invalidate() }
      when (val s = surface()) {
        is WheelSurface -> s.pose(0.0, 0.0, 0.0)
        is FlightSurface -> s.pose(0.0, 0.0, 0.0)
      }
    }
    test.waitForIdleSync()
    SystemClock.sleep(800)
  }
  /** Inject through Android's input dispatcher, including the view's screen offset. */
  private fun press(view: View, at: P, label: String, downCheck: () -> Unit, upCheck: () -> Unit) {
    val point = main {
      val loc = IntArray(2); view.getLocationOnScreen(loc)
      val scale = if (view is ControllerPad) view.width / view.layout.width else (view as DrawnSurface).geometry.fit.scale
      P(loc[0] + at.x * scale, loc[1] + at.y * scale)
    }
    val down = SystemClock.uptimeMillis()
    fun send(action: Int) {
      val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, point.x, point.y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
      test.sendPointerSync(e); e.recycle(); test.waitForIdleSync()
    }
    try { send(MotionEvent.ACTION_DOWN); main(downCheck) } finally { send(MotionEvent.ACTION_UP) }
    main(upCheck)
    touches.append("$label: real DOWN/UP at $point passed\n")
  }
  private fun shoulders() {
    val view = main { pad() }; val l = main { view.layout }
    var latest = Controls()
    main { view.onInput = { latest = it.copy() } }
    for (left in listOf(true, false)) for (trigger in if (l.triggers) listOf(false, true) else listOf(false)) {
      val button = (if (left) 4 else 5) + if (trigger) 2 else 0
      val at = l.shoulderLabel(left, trigger)
      press(view, at, "${l.triggerStyle} shoulder $button", {
        check(latest.buttons[button] == 1.0) { "Shoulder $button did not press" }
        check(latest.buttons.withIndex().all { it.index == button || it.value == 0.0 }) { "Shoulder $button pressed another control" }
      }, { check(latest.buttons.all { it == 0.0 }) { "Shoulder $button did not release" } })
      if (!trigger || !l.innerTriggers) {
        val hit = l.shoulderHit(left, trigger)
        press(view, P(if (left) 4f else l.width - 4, (maxOf(0f, hit.top) + hit.bottom) / 2), "${l.triggerStyle} edge strip $button",
          { check(latest.buttons[button] == 1.0) }, { check(latest.buttons.all { it == 0.0 }) })
      }
    }
  }
  private fun surfaceTouches() {
    val view = main { surface()!! }; val l = main { view.geometry }
    var latest = Controls()
    main {
      view.onInput = { latest = it.copy() }
      when (view) { is WheelSurface -> view.pose(0.0, 0.0, 0.0); is FlightSurface -> view.pose(0.0, 0.0, 0.0) }
    }
    val controls = l.keys.map { (at, button) -> Triple("${view.mode} key $button", at, button) }.toMutableList()
    controls.add(Triple("${view.mode} SELECT", l.select, 8)); controls.add(Triple("${view.mode} START", l.start, 9))
    if (view is WheelSurface) controls.add(Triple("BRAKE", P(l.brake.centerX(), l.brake.centerY()), 6))
    else controls.add(Triple("FIRE", l.fire, 0))
    for (i in 0..1) controls.add(Triple("${view.mode} ${if (i == 0) "L" else "R"}", P(l.ends[i].centerX(), l.ends[i].centerY()), 4 + i))
    for ((angle, button) in listOf(-90f to 12, 90f to 13, 180f to 14, 0f to 15)) controls.add(Triple("${view.mode} D-pad $button", l.cross.at(angle, l.arm * .8f), button))
    for ((name, at, button) in controls) press(view, at, name, {
      check(latest.buttons[button] > 0.0) { "$name did not press" }
      check(latest.buttons.withIndex().all { it.index == button || it.value == 0.0 }) { "$name pressed another control" }
    }, { check(latest.buttons.all { it == 0.0 }) { "$name did not release" } })
    if (view is WheelSurface) press(view, P(l.gas.centerX(), l.gas.top + 60), "GAS", { check(latest.buttons[7] > .5) { "GAS did not press" } },
      { check(latest.buttons[7] > .5) { "The gas must stay where it was left" } })
    if (view is FlightSurface) {
      for ((label, y, value) in listOf(Triple("THROTTLE full", l.track.top, 1.0), Triple("THROTTLE idle", l.track.bottom, 0.0))) {
        press(view, P(l.track.centerX(), y), label,
          { check(kotlin.math.abs(latest.buttons[7] - value) < .001); check(kotlin.math.abs(latest.axes[3] + value) < .001) },
          { check(kotlin.math.abs(latest.buttons[7] - value) < .001) { "Throttle must stay where released" } })
      }
      press(view, P(l.track.centerX(), l.track.bottom + 50), "THROTTLE below zero", { check(latest.buttons[6] == 1.0 && latest.axes[3] == 0.0) },
        { check(latest.buttons[6] == 0.0 && latest.axes[3] == 0.0) { "The brake must spring back" } })
    }
    main { when (view) { is WheelSurface -> view.pose(0.0, 0.0, 0.0); is FlightSurface -> view.pose(0.0, 0.0, 0.0) } }
  }
  private fun crystalLayers() = main {
    val view = pad()
    fun render(time: Long) = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.captureTime = time; view.draw(Canvas(it)) }
    val a = render(2900); val b = render(0)
    check(!a.sameAs(b)) { "Crystal sweep did not move" }
    for (position in 0..3) {
      val at = view.faceCenter(position)!!
      for (dx in -8..8) for (dy in -8..8) check(a.getPixel(at[0].toInt()+dx, at[1].toInt()+dy) == b.getPixel(at[0].toInt()+dx, at[1].toInt()+dy)) { "Crystal light crossed face $position" }
    }
    a.recycle(); b.recycle(); view.captureTime = 2900; view.invalidate()
    touches.append("Crystal: shell sweep moves below all four face keys\n")
  }
  private fun save(image: Bitmap, name: String) {
    File(test.targetContext.filesDir, name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }

  /** Rasterize the same native paths as the painters, without the intentional soft glow/shadow. */
  private fun plasticPixels(name: String, screenshot: Bitmap) = main {
    val view = surface() ?: pad()
    val fit = if (view is ControllerPad) view.layout.screen else (view as DrawnSurface).geometry.fit
    val paths = mutableListOf<Path>()
    if (view is ControllerPad) {
      val l = view.layout; paths.add(l.bodyPath())
      if (!view.console) for (left in listOf(true, false)) {
        paths.add(l.bumperPath(left))
        if (l.triggers && !l.innerTriggers) paths.add(l.topTriggerPath(left))
      }
    } else {
      view as DrawnSurface
      val l = view.geometry
      paths.add(Kit.dashPath(l.hood.rect(), l.wings.rect()))
      for (i in 0..1) {
        val pod = Kit.podPath(l.pods[i].rect(), i == 1, l.width, l.hood.rect())
        paths.add(if (view is WheelSurface) Kit.minus(pod, Kit.circle(l.hub.x, l.hub.y, l.outer + 24)) else pod)
      }
      if (view is FlightSurface) paths.add(Kit.rect(l.plate.rect(), 34f))
    }
    val loc = IntArray(2); view.getLocationOnScreen(loc)
    val mask = Bitmap.createBitmap(screenshot.width, screenshot.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(mask); canvas.drawColor(Color.BLACK)
    canvas.translate(loc[0].toFloat(), loc[1].toFloat()); canvas.scale(fit.scale, fit.scale)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    paths.forEach { canvas.drawPath(it, paint) }
    val b = fit.hardware
    val left = loc[0] + b.left * fit.scale; val top = loc[1] + b.top * fit.scale
    val right = loc[0] + b.right * fit.scale; val bottom = loc[1] + b.bottom * fit.scale
    val maskPixels = IntArray(mask.width * mask.height); mask.getPixels(maskPixels, 0, mask.width, 0, 0, mask.width, mask.height)
    val nativePixels = IntArray(maskPixels.size); screenshot.getPixels(nativePixels, 0, mask.width, 0, 0, mask.width, mask.height)
    var maskOutside = 0; var brightPlasticOutside = 0
    for (y in 0 until mask.height) for (x in 0 until mask.width) {
      // One physical pixel covers raster edge antialiasing; it is not a design-unit inset.
      if (x + .5f >= left - 1 && x + .5f <= right + 1 && y + .5f >= top - 1 && y + .5f <= bottom + 1) continue
      val i = y * mask.width + x
      if (Color.red(maskPixels[i]) > 127) maskOutside++
      val c = nativePixels[i]; val lo = min(Color.red(c), min(Color.green(c), Color.blue(c)))
      val hi = max(Color.red(c), max(Color.green(c), Color.blue(c)))
      // Classic's neutral plastic, excluding black leather, coloured stitching and soft glow.
      if (lo >= 80 && hi - lo <= 24) brightPlasticOutside++
    }
    save(mask, "followup-mask-$name.png"); mask.recycle()
    check(maskOutside == 0) { "$name: $maskOutside plastic mask pixels outside hardware bounds" }
    check(brightPlasticOutside == 0) { "$name: $brightPlasticOutside bright neutral pixels outside hardware bounds" }
    fun rect(r: DesignRect) = JSONArray(listOf(r.left, r.top, r.right, r.bottom))
    val row = JSONObject().put("name", name).put("pixels", JSONArray(listOf(screenshot.width, screenshot.height)))
      .put("scale", fit.scale).put("designSize", JSONArray(listOf(fit.width, fit.height)))
      .put("controls", rect(fit.controls)).put("hardware", rect(fit.hardware)).put("corner", fit.corner)
      .put("plasticSide", fit.plasticSide).put("plasticBottom", fit.plasticBottom)
      .put("maskOutside", maskOutside).put("brightPlasticOutside", brightPlasticOutside)
    val cutout = view.rootWindowInsets?.displayCutout
    row.put("cutoutPixels", JSONArray(listOf(cutout?.safeInsetLeft ?: 0, cutout?.safeInsetTop ?: 0, cutout?.safeInsetRight ?: 0, cutout?.safeInsetBottom ?: 0)))
    if (view is WheelSurface) {
      val l = view.geometry
      row.put("hub", JSONArray(listOf(l.hub.x, l.hub.y))).put("radius", l.outer)
        .put("fullLockBottom", l.hub.y + l.outer).put("restBottom", l.hub.y + l.outer * .8f)
      val spinner = WheelSurface::class.java.getDeclaredField("spinner").apply { isAccessible = true }.get(view) as View
      row.put("wheelDegrees", spinner.rotation)
    }
    captureData.put(row)
  }

  private fun captureFollowUp(name: String) {
    test.waitForIdleSync(); SystemClock.sleep(200)
    val bitmap = test.uiAutomation.takeScreenshot() ?: error("Missing capture $name")
    save(bitmap, "followup-$name.png"); plasticPixels(name, bitmap); bitmap.recycle()
  }

  private fun gutterPixels() = main {
    val lcd = pad().screen; val original = lcd.menu
    var value = "A VERY LONG SETTING VALUE THAT MUST STOP BEFORE THE SCROLL MARK"
    val probe = LCDMenu("Settings", List(18) { LCDMenu.Row("Setting $it", value = { value }, help = "Help") {} }).apply { cursor = 8 }
    lcd.menu = probe
    fun render() = Bitmap.createBitmap(lcd.width, lcd.height, Bitmap.Config.ARGB_8888).also { lcd.draw(Canvas(it)) }
    val long = render(); value = "X"; val short = render()
    val line = LCDScreen::class.java.getDeclaredMethod("getLine").apply { isAccessible = true }.invoke(lcd) as Float
    val scroll = LCDScreen::class.java.getDeclaredField("scroll").apply { isAccessible = true }.getInt(lcd)
    val pad = max(6 * lcd.resources.displayMetrics.density, lcd.width * .035f); val gutter = line * .5f * .75f
    val visible = max(1, ((lcd.height - line - line * 1.62f) / line).toInt())
    check(scroll > 0 && scroll + visible < probe.rows.size) { "Both scroll marks must be present" }
    val left = ceil(lcd.width - pad - gutter).toInt() + 2
    var changes = 0
    for (x in left until min(lcd.width, ceil(lcd.width - pad + gutter * .1f).toInt()))
      for (y in ceil(line).toInt() until min(lcd.height, (line * (visible + 1)).toInt()))
        if (long.getPixel(x, y) != short.getPixel(x, y)) changes++
    save(long, "followup-gutter-long.png"); save(short, "followup-gutter-short.png")
    long.recycle(); short.recycle(); lcd.menu = original
    check(changes == 0) { "$changes value pixels entered the scroll-mark gutter" }
    touches.append("LCD: both scroll marks retain identical gutter pixels with long and short values\n")
  }

  private fun runFollowUp() {
    val result = Bundle()
    try {
      for (name in listOf("classic", "full", "console", "wheel", "flight")) {
        launch(name)
        if (name in listOf("wheel", "flight")) surfaceTouches()
        captureFollowUp(name)
        if (name == "console") {
          main { pad().screen.menu!!.cursor = 8; pad().screen.invalidate() }
          captureFollowUp("console-scrolled"); gutterPixels()
        }
        if (name == "wheel") {
          for (steer in listOf(-1.0, 1.0)) {
            main { (surface() as WheelSurface).pose(steer, 0.0, 0.0) }
            captureFollowUp(if (steer < 0) "wheel-lock-left" else "wheel-lock-right")
          }
        }
      }
      File(test.targetContext.filesDir, "followup-geometry.json").writeText(captureData.toString(2))
      File(test.targetContext.filesDir, "followup-touches.txt").writeText(touches.toString())
      result.putBoolean("passed", true); result.putString("stream", "\nEight captures, plastic pixel bounds and input checks passed.\n" + touches)
      test.finish(Activity.RESULT_OK, result)
    } catch (e: Throwable) {
      result.putBoolean("passed", false); result.putString("stream", "\nFAIL: $e\n${e.stackTraceToString()}\n" + touches)
      test.finish(Activity.RESULT_CANCELED, result)
    } finally { activity?.let { main { it.finish() } } }
  }

  private fun checkFlapGlyphs(l: PadLayout, name: String) {
    for (left in listOf(true, false)) for (trigger in if (l.triggers && !l.innerTriggers) listOf(false, true) else listOf(false)) {
      val text = (if (left) "L" else "R") + if (trigger) "2" else ""
      val at = l.shoulderLabel(left, trigger)
      val glyph = Pen.glyphs(text, Fonts.rounded(900), l.shoulderLabelSize(left, trigger), at.x, at.y)
      val outside = Path().apply { check(op(glyph, l.flapPath(left, trigger), Path.Op.DIFFERENCE)) }
      check(outside.isEmpty) { "$name: $text glyph leaves its flap" }
      val cover = if (trigger) l.bumperPath(left) else l.bodyPath()
      val hidden = Path().apply { check(op(glyph, cover, Path.Op.INTERSECT)) }
      check(hidden.isEmpty) { "$name: $text glyph is hidden by the ${if (trigger) "bumper" else "shell"}" }
    }
  }
  private fun flapGlyphs() = main {
    val l = pad().layout; checkFlapGlyphs(l, "${l.kind}/${l.triggerStyle}")
    touches.append("${l.kind}/${l.triggerStyle}: native glyph paths fit their exposed flap faces\n")
  }
  private fun referenceFlapGlyphs() = main {
    val screens = listOf(floatArrayOf(874f,402f,58f,21f), floatArrayOf(956f,440f,58f,21f),
      floatArrayOf(844f,390f,47f,21f), floatArrayOf(915f,412f,0f,0f), floatArrayOf(667f,375f,0f,0f),
      floatArrayOf(1180f,820f,0f,20f), floatArrayOf(960f,432f,0f,0f), floatArrayOf(800f,360f,0f,0f),
      floatArrayOf(915f,412f,24f,0f))
    for ((w,h,side,bottom) in screens) {
      val fit = ScreenFit.fitting(w,h,left=side,bottom=bottom)
      for ((full,style) in listOf(false to PadLayout.Triggers.INNER,true to PadLayout.Triggers.INNER,true to PadLayout.Triggers.STACKED))
        checkFlapGlyphs(PadLayout.make(full,false,false,style,fit), "$w x $h $style")
    }
    touches.append("Nine reference screen shapes: actual native label glyphs fit the flaps and clear the shell/bumper\n")
  }

  private fun captureFlaps(name: String) {
    test.waitForIdleSync(); SystemClock.sleep(200)
    val bitmap = test.uiAutomation.takeScreenshot() ?: error("Missing flap capture $name")
    save(bitmap, "flaps-$name.png"); bitmap.recycle()
    captureData.put(main {
      val l = pad().layout
      fun point(p: P) = JSONArray(listOf(p.x, p.y))
      val row = JSONObject().put("name", name).put("width", l.width).put("height", l.height)
        .put("fit", l.screen.toString()).put("topDip", l.topDip).put("triggers", l.triggers).put("triggerStyle", l.triggerStyle.id)
        .put("grips", JSONArray(l.grips.map { JSONObject().put("peak", point(it.peak)).put("side", point(it.side)).put("base", point(it.base)) }))
      val shapes = JSONArray()
      for (left in listOf(true, false)) for (trigger in if (l.triggers && !l.innerTriggers) listOf(false, true) else listOf(false)) {
        val f = l.shoulderFlap(left, trigger); val commands = JSONArray()
        l.traceShoulder(object : BodyContour {
          override fun move(p: P) { commands.put(JSONArray(listOf("move", p.x, p.y))) }
          override fun line(p: P) { commands.put(JSONArray(listOf("line", p.x, p.y))) }
          override fun curve(control1: P, control2: P, end: P) { commands.put(JSONArray(listOf("curve", control1.x, control1.y, control2.x, control2.y, end.x, end.y))) }
          override fun arc(c: P, radius: Float, start: Float, sweep: Float) { error("Unexpected arc in flap") }
          override fun roundedRect(rect: DesignRect, radius: Float) { error("Unexpected rectangle in flap") }
          override fun close() { commands.put(JSONArray(listOf("close"))) }
        }, left, trigger)
        shapes.put(JSONObject().put("left", left).put("trigger", trigger).put("T", f.T).put("end", point(f.end))
          .put("te", f.te).put("cap", f.cap).put("innerX", f.innerX).put("labelDx", f.labelDx).put("top", f.top)
          .put("depth", l.flapDepth(f)).put("label", point(l.shoulderLabel(left, trigger)))
          .put("labelSize", l.shoulderLabelSize(left, trigger)).put("commands", commands))
      }
      row.put("flaps", shapes)
    })
  }

  /** A real two-finger press, matching the supplied iOS pressed-classic reference. */
  private fun pressedFlaps() {
    val view = main { pad() }; var latest = Controls()
    val points = main {
      view.onInput = { latest = it.copy() }
      val loc = IntArray(2); view.getLocationOnScreen(loc)
      listOf(true, false).map { left -> view.layout.shoulderLabel(left, false).let { P(loc[0] + it.x * view.layout.screen.scale, loc[1] + it.y * view.layout.screen.scale) } }
    }
    val began = SystemClock.uptimeMillis()
    fun send(action: Int, count: Int) {
      val props = Array(count) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
      val coords = Array(count) { i -> MotionEvent.PointerCoords().apply { x = points[i].x; y = points[i].y; pressure = 1f; size = 1f } }
      val e = MotionEvent.obtain(began, SystemClock.uptimeMillis(), action, count, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
      test.sendPointerSync(e); e.recycle(); test.waitForIdleSync()
    }
    send(MotionEvent.ACTION_DOWN, 1)
    try {
      send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2)
      try {
        main { check(latest.buttons[4] == 1.0 && latest.buttons[5] == 1.0); check(latest.buttons.withIndex().all { it.index in 4..5 || it.value == 0.0 }) }
        captureFlaps("pressed")
      } finally { send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2) }
    } finally { send(MotionEvent.ACTION_UP, 1) }
    main { check(latest.buttons.all { it == 0.0 }) }
    touches.append("Classic: real simultaneous L/R press, pressed capture, and release passed\n")
  }

  private fun shoulderDragToEdge() {
    val view = main { pad() }; var latest = Controls()
    val points = main {
      view.onInput = { latest = it.copy() }
      val loc = IntArray(2); view.getLocationOnScreen(loc); val at = view.layout.shoulderLabel(true, false)
      listOf(at, P(4f, at.y)).map { P(loc[0]+it.x*view.layout.screen.scale, loc[1]+it.y*view.layout.screen.scale) }
    }
    val began = SystemClock.uptimeMillis()
    fun send(action: Int, at: P) {
      val e = MotionEvent.obtain(began, SystemClock.uptimeMillis(), action, at.x, at.y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
      test.sendPointerSync(e); e.recycle(); test.waitForIdleSync()
    }
    send(MotionEvent.ACTION_DOWN, points[0])
    try {
      send(MotionEvent.ACTION_MOVE, points[1])
      main { check(latest.buttons[4] == 1.0) { "L cancelled while dragging to the screen edge" } }
    } finally { send(MotionEvent.ACTION_UP, points[1]) }
    main { check(latest.buttons.all { it == 0.0 }) }
    touches.append("Classic: real L drag to the screen edge stays held until release\n")
  }

  private fun runFlaps() {
    val result = Bundle()
    try {
      for (name in listOf("classic", "full", "top", "fin-crystal")) {
        launch(name); flapGlyphs(); shoulders()
        if (name == "classic") referenceFlapGlyphs()
        if (name == "fin-crystal") crystalLayers()
        captureFlaps(if (name == "fin-crystal") "crystal" else name)
        if (name == "classic") { pressedFlaps(); shoulderDragToEdge() }
      }
      File(test.targetContext.filesDir, "flaps-geometry.json").writeText(captureData.toString(2))
      File(test.targetContext.filesDir, "flaps-touches.txt").writeText(touches.toString())
      result.putBoolean("passed", true); result.putString("stream", "\nFive flap captures and native checks passed.\n" + touches)
      test.finish(Activity.RESULT_OK, result)
    } catch (e: Throwable) {
      result.putBoolean("passed", false); result.putString("stream", "\nFAIL: $e\n${e.stackTraceToString()}\n" + touches)
      test.finish(Activity.RESULT_CANCELED, result)
    } finally { activity?.let { main { it.finish() } } }
  }

  fun run() {
    if (flaps) { runFlaps(); return }
    if (followUp) { runFollowUp(); return }
    val result = Bundle()
    try {
      val names = listOf("classic", "two", "stick", "full", "top", "console", "wheel", "flight", "fin-crystal")
      val geometry = StringBuilder()
      for (name in names) {
        launch(name)
        if (name in listOf("full", "top")) shoulders()
        if (name in listOf("wheel", "flight")) surfaceTouches()
        if (name == "fin-crystal") crystalLayers()
        test.waitForIdleSync()
        // A touch release schedules a render frame after the input queue becomes idle.
        SystemClock.sleep(200)
        val bitmap = test.uiAutomation.takeScreenshot() ?: error("No native screenshot")
        File(test.targetContext.filesDir, "look-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        geometry.append(main {
          val s = surface()
          if (s != null) {
            val fit = DrawnSurface::class.java.getDeclaredField("fit").apply { isAccessible = true }.get(s)
            "$name: ${bitmap.width}x${bitmap.height}; fit=$fit\n"
          } else {
            val l = pad().layout
            "$name: ${bitmap.width}x${bitmap.height}; fit=${l.screen}; bounds=${l.bounds}; grips=${l.grips}; topDip=${l.topDip}; waist=${l.waist}\n"
          }
        })
        bitmap.recycle()
      }
      File(test.targetContext.filesDir, "look-geometry.txt").writeText(geometry.toString())
      File(test.targetContext.filesDir, "look-touches.txt").writeText(touches.toString())
      result.putString("stream", "\nCaptured nine bounded reference screens.\n" + touches.toString())
      result.putBoolean("passed", true)
      test.finish(Activity.RESULT_OK, result)
    } catch (e: Throwable) {
      result.putString("stream", "\nFAIL: $e\n${e.stackTraceToString()}\n"); result.putBoolean("passed", false)
      test.finish(Activity.RESULT_CANCELED, result)
    } finally { activity?.let { main { it.finish() } } }
  }
}
