package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Path
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Build your own controller on the production pad, drawn off screen: the browser's comparison
 * pictures, every part control pressed by touch, finish effects off every part, each part's held
 * light on itself alone, the glow behind built controllers, and in the real activity the part
 * rows, a game's parts and the part-keys events. `-e only pictures|touch|looks|pressed|glow|activity`
 * narrows a run. Results go to files/parts-<only>.json; pictures to files/PartsEvidence.
 */
class PartsInstrumentation : Instrumentation() {
  private lateinit var ctx: Context
  private var only = "all"
  private val failures = JSONArray()
  private val report = JSONObject()

  override fun onCreate(args: Bundle?) { super.onCreate(args); only = args?.getString("only") ?: "all"; start() }
  private fun <T> main(block: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(block) }; return r!!.getOrThrow() }
  private fun fail(case: String, detail: Any) { if (failures.length() < 120) failures.put(JSONObject().put("case", case).put("detail", detail)) }
  private fun size(v: View, w: Int, h: Int) {
    v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
    v.layout(0, 0, w, h)
  }
  private fun bitmap(v: View): Bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { it.density = Bitmap.DENSITY_NONE; v.draw(Canvas(it)) }
  private fun image(v: View): IntArray { val b = bitmap(v); return IntArray(v.width * v.height).also { b.getPixels(it, 0, v.width, 0, 0, v.width, v.height); b.recycle() } }
  private fun densityContext(dpi: Int): Context = targetContext.createConfigurationContext(Configuration(targetContext.resources.configuration).apply { densityDpi = dpi; fontScale = 1f })
  private fun combo(key: String) = key.split("+").let { GamepadParts.Parts(it[0], it[1], it[2]) }
  private fun difference(a: Int, b: Int) = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))

  /** The browser controller's picture set (tests/gamepad-parts-browser.test.mjs). */
  private val pictureCombos = listOf("fighting" to "dpad+buttons-6+none", "shortcuts" to "buttons-9+buttons-9+lr-triggers", "left-handed" to "buttons-4+dpad+lr",
    "mirrored" to "stick-buttons+stick-dpad+lr-triggers", "stick-nine" to "stick+buttons-9+lr", "one-hand" to "none+buttons-2+none")
  /** The browser's held-light matrix. */
  private val matrix = listOf("dpad+buttons-6+none", "buttons-9+buttons-9+lr-triggers", "stick-buttons+stick-dpad+lr", "dpad+dpad+none", "buttons-2+buttons-4+lr", "stick+buttons-9+none")

  private fun pad(c: Context, key: String, finish: String, w: Int, h: Int, compact: Boolean = false, triggers: PadLayout.Triggers = PadLayout.Triggers.INNER): ControllerPad {
    PadLayout.Triggers.save(c, triggers)
    return ControllerPad(c).apply {
      ignoreSafeInsets = true; skinName = finish; animation = false; captureTime = 1250
      parts = ControllerPad.PartsChoice(combo(key), compact, compact)
      size(this, w, h)
    }
  }
  /** Design units to the view's pixels. */
  private fun mapper(p: ControllerPad): (GamepadParts.Pt) -> FloatArray { val k = p.drawnRect.width() / p.layout.width; return { floatArrayOf(it.x.toFloat() * k, it.y.toFloat() * k) } }

  // ---- Pictures, to compare pixel for pixel with the browser's (qa/parts/pictures).

  private fun pictures() {
    val dir = File(targetContext.filesDir, "PartsEvidence").apply { mkdirs() }
    var saved = 0
    for ((dpi, suffix) in listOf(160 to "844x390", 480 to "844x390-3x")) for (finish in listOf("classic", "graphite", "crystal")) for ((name, key) in pictureCombos) main {
      val c = densityContext(dpi); val k = dpi / 160
      val p = pad(c, key, finish, 844 * k, 390 * k)
      p.player = "ADA"; p.connectionText = "Game server · 30 ms"; p.light = ControllerPad.Light.CONNECTED; p.signalDots = 3
      size(p, 844 * k, 390 * k)
      bitmap(p).also { b -> File(dir, "phone-$name-$finish-$suffix.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; b.recycle() }
      saved++
    }
    // Every combination's numbers on this phone, for the browser comparison.
    val layouts = JSONObject()
    for ((name, key) in pictureCombos) main {
      val p = pad(densityContext(160), key, "classic", 844, 390); val l = p.layout.parts!!
      layouts.put(name, JSONObject().put("kind", l.kind).put("fit", JSONArray(listOf(l.fit.left, l.fit.right))).put("lcd", JSONArray(listOf(l.lcd.x, l.lcd.y, l.lcd.w, l.lcd.h)))
        .put("controls", JSONArray(l.controls.map { JSONArray(listOf(it.id, it.target, it.center.x, it.center.y, it.cap ?: 0.0)) })))
    }
    File(dir, "layouts.json").writeText(layouts.toString(1))
    report.put("pictures", saved)
  }

  // ---- Touch: every part control pressed alone sends what the contract says.

  private class Record { val inputs = mutableListOf<Controls>(); val parts = mutableListOf<List<String>>() }
  private fun touch(p: ControllerPad, action: Int, x: Float, y: Float, down: Long = SystemClock.uptimeMillis()) {
    val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0); p.onTouchEvent(e); e.recycle()
  }
  private fun touches() {
    var controls = 0; var targets = 0; var combos = 0
    val keys = (pictureCombos.map { it.second } + matrix + listOf("buttons-6+buttons-6+lr", "stick-dpad+stick-buttons+lr-triggers", "buttons-9+dpad+none", "dpad+stick+lr")).distinct()
    for (key in keys) for (compact in listOf(false, true)) main {
      val p = pad(ctx, key, "classic", 844, 390, compact); p.captureTime = null
      val rec = Record(); p.onInput = { rec.inputs += it.copy() }; p.onParts = { rec.parts += it }
      // A named combination on the grip is today's layout, on today's path (its own checks cover it).
      val l = p.layout.parts ?: return@main; val at = mapper(p); val where = "$key${if (compact) " compact" else ""}"
      val all = p.layout.partTargets
      // Where a thumb presses a target: its centre, or the middle of the part of its box on screen.
      fun spotOf(t: GamepadParts.Target) = t.rect?.let { r -> GamepadParts.Pt((max(0.0, r.x) + min(p.layout.width.toDouble(), r.x + r.w)) / 2, (max(0.0, r.y) + r.y + r.h) / 2) } ?: t.center
      // Each target's own spot presses it: no target covers another's.
      for (t in all) { targets++; val hit = GamepadParts.hit(all, spotOf(t)); if (hit !== t) fail("touch $where", "${t.id} is covered by ${hit?.id}") }
      fun pressed(): Controls = rec.inputs.lastOrNull() ?: Controls()
      for (c in l.controls) {
        rec.inputs.clear(); rec.parts.clear(); controls++
        when (c.kind) {
          "button" -> {
            val xy = at(c.center); touch(p, MotionEvent.ACTION_DOWN, xy[0], xy[1])
            val i = GamepadParts.buttonIndex(c.sends); val now = pressed()
            if (i >= 0) {
              if (now.buttons[i] != 1.0 || now.buttons.count { it > .5 } != 1) fail("touch $where ${c.id}", "expected only button $i (${c.sends}), got ${now.buttons.toList()}")
              if (rec.parts.isNotEmpty()) fail("touch $where ${c.id}", "part-keys for a gamepad button: ${rec.parts}")
            } else {
              if (rec.parts.lastOrNull() != listOf(c.id)) fail("touch $where ${c.id}", "part-keys ${rec.parts}")
              if (now.buttons.any { it > .5 }) fail("touch $where ${c.id}", "an extra pressed a gamepad button: ${now.buttons.toList()}")
            }
            touch(p, MotionEvent.ACTION_UP, xy[0], xy[1])
            if (pressed().buttons.any { it > .5 }) fail("touch $where ${c.id}", "still held after release")
            if (i < 0 && rec.parts.lastOrNull() != emptyList<String>()) fail("touch $where ${c.id}", "no empty part-keys on release: ${rec.parts}")
          }
          "dpad" -> {
            val up = c.directions.first { it.button == 12 }; val xy = at(up.center); touch(p, MotionEvent.ACTION_DOWN, xy[0], xy[1])
            val now = pressed()
            if (c.sends == "stick.right") { if (now.axes[3] > -.99 || abs(now.axes[2]) > 1e-6 || now.buttons.any { it > .5 }) fail("touch $where ${c.id}", "a second D-pad's up should push the right stick up: ${now.axes.toList()} ${now.buttons.toList()}") }
            else if (now.buttons[12] != 1.0 || now.buttons.count { it > .5 } != 1) fail("touch $where ${c.id}", "D-pad up: ${now.buttons.toList()}")
            touch(p, MotionEvent.ACTION_UP, xy[0], xy[1])
          }
          "stick" -> {
            val i = if (c.sends == "stick.right") 1 else 0; val xy = at(c.center); val reach = c.radius!! * (p.drawnRect.width() / p.layout.width)
            val down = SystemClock.uptimeMillis()
            touch(p, MotionEvent.ACTION_DOWN, xy[0], xy[1], down)
            for ((fraction, expected) in listOf(.25f to .193, .5f to .45, .75f to .737)) {
              touch(p, MotionEvent.ACTION_MOVE, xy[0] + reach.toFloat() * fraction, xy[1], down)
              val value = pressed().axes[i * 2]
              if (abs(value - expected) > .01) fail("touch $where ${c.id}", "stick at $fraction gave $value")
            }
            touch(p, MotionEvent.ACTION_MOVE, xy[0] + reach.toFloat() * 1.2f, xy[1], down)
            val now = pressed()
            if (now.axes[i * 2] < .99 || abs(now.axes[i * 2 + 1]) > .01 || now.axes[(1 - i) * 2] != 0.0) fail("touch $where ${c.id}", "stick ${c.sends}: ${now.axes.toList()}")
            touch(p, MotionEvent.ACTION_UP, xy[0] + reach.toFloat() * 1.2f, xy[1], down)
            // A quick tap clicks a stick that clicks (L3 or R3), and only those.
            rec.inputs.clear()
            val tap = SystemClock.uptimeMillis(); touch(p, MotionEvent.ACTION_DOWN, xy[0], xy[1], tap); touch(p, MotionEvent.ACTION_UP, xy[0], xy[1], tap)
            val clicked = rec.inputs.any { it.buttons[10 + i] > .5 }
            if (clicked != (c.control.press != null)) fail("touch $where ${c.id}", "tap clicked=$clicked, press=${c.control.press}")
            p.reset()
          }
        }
      }
      // The middle and the shoulder row keep their own targets.
      for (t in all.filter { it.control == null && it.id != "options" }) {
        val i = GamepadParts.buttonIndex(t.id); if (i < 0) continue
        rec.inputs.clear(); val xy = at(spotOf(t)); touch(p, MotionEvent.ACTION_DOWN, xy[0], xy[1])
        if (pressed().buttons[i] != 1.0) fail("touch $where ${t.id}", "not pressed: ${pressed().buttons.toList()}")
        touch(p, MotionEvent.ACTION_UP, xy[0], xy[1])
      }
      combos++
    }
    // Rolling a thumb across the six presses each button in turn and lets go of the one before.
    main {
      val p = pad(ctx, "dpad+buttons-6+none", "classic", 844, 390); p.captureTime = null
      val rec = Record(); p.onInput = { rec.inputs += it.copy() }; p.onParts = { rec.parts += it }
      val six = p.layout.parts!!.controls.filter { it.id.startsWith("part.right.") }; val at = mapper(p)
      val down = SystemClock.uptimeMillis(); val a = at(six[0].center); touch(p, MotionEvent.ACTION_DOWN, a[0], a[1], down)
      for (c in six.drop(1).take(2)) { val xy = at(c.center); touch(p, MotionEvent.ACTION_MOVE, xy[0], xy[1], down) }
      val last = rec.inputs.last(); val b = GamepadParts.buttonIndex(six[2].sends)
      if (b >= 0 && (last.buttons[b] != 1.0 || last.buttons.count { it > .5 } != 1)) fail("touch roll", "after rolling onto ${six[2].id}: ${last.buttons.toList()}")
      if (b < 0 && (rec.parts.lastOrNull() != listOf(six[2].id) || last.buttons.any { it > .5 })) fail("touch roll", "after rolling onto ${six[2].id}: ${rec.parts.lastOrNull()} ${last.buttons.toList()}")
      touch(p, MotionEvent.ACTION_UP, 0f, 0f, down)
    }
    report.put("touch", JSONObject().put("combinations", combos).put("controls", controls).put("targets", targets))
  }

  // ---- Effects under the controls: hiding the body's effects changes no part control's pixels.

  private fun samples(p: ControllerPad): List<Pair<String, FloatArray>> {
    val l = p.layout; val pl = l.parts!!; val at = mapper(p); val k = p.drawnRect.width() / l.width
    val out = mutableListOf("LCD" to floatArrayOf(l.lcd.centerX() * k, l.lcd.centerY() * k), "bezel" to floatArrayOf((l.lcd.left + 6) * k, l.lcd.centerY() * k), "menu" to floatArrayOf(l.menu.x * k, l.menu.y * k))
    if (l.hasSelect) out += "select" to floatArrayOf(l.select.x * k, l.select.y * k)
    if (l.hasStart) out += "start" to floatArrayOf(l.start.x * k, l.start.y * k)
    for (c in pl.controls) when (c.kind) {
      "button" -> out += c.id to at(GamepadParts.Pt(c.center.x - c.cap!! * .28, c.center.y - c.cap * .2))
      "dpad" -> { out += c.id to at(c.center); out += "${c.id} well" to at(GamepadParts.Pt(c.center.x + c.element.recess!! * .85, c.center.y)) }
      else -> { out += c.id to at(c.center); out += "${c.id} well" to at(GamepadParts.Pt(c.center.x + c.radius!! * .88, c.center.y)) }
    }
    for (e in pl.pods) {
      if (e.shape == "six") out += "six dish" to at(e.center)
      if (e.shape == "nine") out += "nine plate" to at(GamepadParts.Pt(e.center.x + e.pitch!! * .5, e.center.y + e.pitch * .5))
    }
    if (l.hasShoulders) for (left in listOf(true, false)) {
      out += "shoulder $left" to floatArrayOf(l.shoulderLabel(left, false).x * k, l.shoulderLabel(left, false).y * k)
      if (l.triggers) out += "trigger $left" to floatArrayOf(l.shoulderLabel(left, true).x * k, l.shoulderLabel(left, true).y * k)
    }
    return out
  }
  private fun changedAt(on: Bitmap, off: Bitmap, points: List<Pair<String, FloatArray>>) = points.mapNotNull { (name, xy) ->
    val x = xy[0].toInt(); val y = xy[1].toInt()
    if (x < 2 || y < 2 || x >= on.width - 2 || y >= on.height - 2) null
    else if ((-1..1).any { dy -> (-1..1).any { dx -> on.getPixel(x + dx, y + dy) != off.getPixel(x + dx, y + dy) } }) name else null
  }
  private fun looks() {
    check(android.animation.ValueAnimator.areAnimatorsEnabled()) { "Enable animator_duration_scale for effect checks" }
    var frames = 0; var probes = 0
    for (finish in PadTheme.all.filter { it.fx != PadTheme.FX.NONE }) for (key in matrix) for (held in listOf(false, true)) main {
      val p = pad(ctx, key, finish.id, 1000, 450); p.animation = true; p.pixelFX = if (held) PixelFX.PIXELS else PixelFX.OFF
      if (held) { p.showPressed(listOf(0, 1, 4, 6, 8, 9, 12)); p.showPartsHeld(GamepadParts.extras(combo(key))) }
      for (time in listOf(1150L, 3500L)) {
        p.captureTime = time; p.bodyEffectsVisible = true; val on = bitmap(p)
        p.bodyEffectsVisible = false; val off = bitmap(p); val points = samples(p)
        val differences = changedAt(on, off, points); frames++; probes += points.size * 9
        on.recycle(); off.recycle()
        if (differences.isNotEmpty()) fail("looks ${finish.id}/$key/held=$held/$time", differences)
      }
    }
    report.put("looks", JSONObject().put("imagePairs", frames).put("controlPixelSamples", probes))
  }

  // ---- Held light: every part control held alone lights where it is and nowhere else (the browser's pressedMatrix).

  private fun pressedMatrix() {
    var cases = 0; var checked = 0
    for (finish in listOf("classic", "graphite", "crystal", "synthwave")) for (key in matrix) main {
      val p = pad(ctx, key, finish, 920, 460); p.captureTime = null
      val l = p.layout.parts!!; val at = mapper(p); val k = p.drawnRect.width() / p.layout.width
      val idle = bitmap(p)
      fun spot(c: GamepadParts.Placed) = if (c.kind == "dpad") at(GamepadParts.Pt(c.center.x, c.center.y - c.arm!! * .6)) else at(c.center)
      fun differs(a: Bitmap, b: Bitmap, xy: FloatArray): Int {
        var most = 0; val x0 = xy[0].roundToInt(); val y0 = xy[1].roundToInt()
        for (dy in -2..2) for (dx in -2..2) { val x = x0 + dx; val y = y0 + dy; if (x in 0 until a.width && y in 0 until a.height) most = max(most, difference(a.getPixel(x, y), b.getPixel(x, y))) }
        return most
      }
      for (c in l.controls) {
        // Hold it as a thumb would: a button or a D-pad's up arm pressed, a stick pushed most of the way.
        val down = SystemClock.uptimeMillis()
        when (c.kind) {
          "button" -> { val xy = at(c.center); touch(p, MotionEvent.ACTION_DOWN, xy[0], xy[1], down) }
          "dpad" -> { val xy = at(c.directions.first { it.button == 12 }.center); touch(p, MotionEvent.ACTION_DOWN, xy[0], xy[1], down) }
          else -> { val xy = at(c.center); val reach = c.radius!! * .72 * k * .9; touch(p, MotionEvent.ACTION_DOWN, xy[0], xy[1], down); touch(p, MotionEvent.ACTION_MOVE, xy[0] + reach.toFloat(), xy[1], down) }
        }
        val held = bitmap(p)
        val r = if (c.kind == "button") c.cap!! * .72 else 0.0
        val around = listOf(spot(c)) + if (r > 0) listOf(at(GamepadParts.Pt(c.center.x - r, c.center.y)), at(GamepadParts.Pt(c.center.x + r, c.center.y)), at(GamepadParts.Pt(c.center.x, c.center.y - r))) else emptyList()
        if (around.maxOf { differs(idle, held, it) } < 24) fail("pressed $finish/$key ${c.id}", "no visible press")
        // A button that sends a stick's click holds that click: the stick shows it, as it should.
        for (o in l.controls) if (o !== c && !(o.kind == "stick" && c.sends == o.sends + ".press")) {
          val d = differs(idle, held, spot(o)); if (d > 3) fail("pressed $finish/$key ${c.id}", "the press shows on ${o.id} ($d)")
        }
        held.recycle(); p.reset(); checked++
      }
      idle.recycle(); cases++
    }
    report.put("pressed", JSONObject().put("cases", cases).put("controls", checked))
  }

  // ---- The glow behind built controllers (qa/body-glow/CONTRACT.md), shoulder-less ones included.

  private fun glowShape(key: String, finish: PadTheme, dpi: Int, triggers: PadLayout.Triggers = PadLayout.Triggers.INNER): Triple<ControllerPad, List<Path>, Float> {
    val c = densityContext(dpi); val long = dpi * 2424 / 480; val short = dpi * 1080 / 480
    val p = pad(c, key, finish.id, long, short, triggers = triggers).apply { look = ControllerLook.matched(finish.id) }
    size(p, long, short)
    val k = p.drawnRect.width() / p.layout.width; val m = Matrix().apply { setScale(k, k) }
    return Triple(p, p.glowSilhouette().map { Path(it).apply { transform(m) } }, k)
  }
  private fun glow() {
    val finishes = listOf("arcade", "carbon", "graphite", "neon", "classic", "snow", "slate", "smoke", "crystal", "midnight-six").map { PadTheme.named(it) }
    var cases = 0; var near = 255.0; var far = 0.0; var step = 0.0; var profile = 0.0; var share = 0.0; var longest = 0.0
    val steps = mutableListOf<String>()
    for (key in (pictureCombos.map { it.second } + matrix).distinct()) {
      var geometry: GlowMeasure.Geometry? = null
      for (f in finishes) main {
        val (p, silhouette, unit) = glowShape(key, f, 320)
        val g = geometry ?: GlowMeasure.geometry(p.width, p.height, silhouette, unit).also { geometry = it }
        val r = GlowMeasure.measure(g, image(p), BodyGlow.color(f))
        cases++; near = min(near, r.near); far = max(far, r.far); step = max(step, r.step); profile = max(profile, r.profileWorst); share = max(share, r.lowShare); longest = max(longest, r.longestLow)
        val why = mutableListOf<String>()
        if (r.near < 30) why += "8 points %.1f".format(r.near)
        if (r.far >= 6) why += "60 points %.1f".format(r.far)
        if (r.profileWorst > 4) why += "profile %.1f".format(r.profileWorst)
        if (r.lowShare > .08 || r.longestLow > 48) why += "body against glow %.1f%%, %.0f points".format(r.lowShare * 100, r.longestLow)
        if (r.step > 2.001) steps += "${f.id}/$key: step %.2f".format(r.step)
        if (why.isNotEmpty()) fail("glow ${f.id}/$key", why.joinToString(", "))
      }
    }
    // Holding the shoulders changes no pixel of the screen around the pad.
    var shoulders = 0
    for ((key, triggers) in listOf("buttons-9+buttons-9+lr-triggers" to PadLayout.Triggers.INNER, "buttons-9+buttons-9+lr-triggers" to PadLayout.Triggers.STACKED, "stick+buttons-9+lr" to PadLayout.Triggers.INNER, "buttons-4+dpad+lr" to PadLayout.Triggers.INNER))
      for (finish in listOf("classic", "arcade", "crystal", "smoke")) main {
        val (p, silhouette, unit) = glowShape(key, PadTheme.named(finish), 320, triggers)
        val g = GlowMeasure.geometry(p.width, p.height, silhouette, unit)
        val idle = image(p); p.showPressed(listOf(4, 5, 6, 7)); val held = image(p)
        var changed = 0
        for (i in idle.indices) if (g.points[i] >= 0 && g.clear[i] && idle[i] != held[i]) changed++
        shoulders++
        if (changed > 0) fail("glow shoulders $finish/$key/${triggers.id}", "$changed screen pixels changed")
      }
    // Hiding the glow changes no pixel inside the body, on solid and see-through plastic.
    var inside = 0
    for (key in listOf("dpad+buttons-6+none", "buttons-9+buttons-9+lr-triggers", "none+buttons-2+none")) for (finish in listOf("classic", "arcade", "crystal", "smoke")) main {
      val (p, silhouette, _) = glowShape(key, PadTheme.named(finish), 320)
      val shown = image(p); p.glow.hidden = true; val hidden = image(p); p.glow.hidden = false
      val body = GlowMeasure.mask(silhouette, p.width, p.height)
      var changed = 0
      for (i in shown.indices) if (body[i].toInt() and 0xff == 255 && shown[i] != hidden[i]) changed++
      inside++
      if (changed > 0) fail("glow inside $finish/$key", "$changed pixels inside the body change")
    }
    report.put("glow", JSONObject().put("cases", cases).put("least8", near).put("most60", far).put("largestStep", step).put("worstProfile", profile)
      .put("bodyAgainstGlowShare", share).put("bodyAgainstGlowLongestPoints", longest).put("notMetSteps", JSONArray(steps))
      .put("shoulderCases", shoulders).put("insideCases", inside))
  }

  // ---- The activity: a game's parts, the part rows, the LCD and part-keys.

  /** Records what the session sends, as a connected computer would receive it. */
  private class RecordingSocket : okhttp3.WebSocket {
    val sent: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
    @Volatile var binary = 0
    override fun request(): okhttp3.Request = okhttp3.Request.Builder().url("http://127.0.0.1/").build()
    override fun queueSize() = 0L
    override fun send(text: String): Boolean { sent += text; return true }
    override fun send(bytes: okio.ByteString): Boolean { binary++; return true }
    override fun close(code: Int, reason: String?) = true
    override fun cancel() {}
  }
  private fun field(o: Any, name: String): Any? {
    var c: Class<*>? = o.javaClass
    while (c != null) { try { return c.getDeclaredField(name).apply { isAccessible = true }.get(o) } catch (_: NoSuchFieldException) { c = c.superclass } }
    error(name)
  }
  private fun setField(o: Any, name: String, value: Any?) {
    var c: Class<*>? = o.javaClass
    while (c != null) { try { c.getDeclaredField(name).apply { isAccessible = true }.set(o, value); return } catch (_: NoSuchFieldException) { c = c.superclass } }
    error(name)
  }
  private fun method(a: MainActivity, name: String, vararg args: Any) =
    MainActivity::class.java.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(a, *args)

  /** Lets the main thread run what is queued (the pad animates, so it is never idle for long). */
  private fun settle(ms: Long = 120) { SystemClock.sleep(ms); main { } }
  private fun activity() {
    val prefs = targetContext.getSharedPreferences("controller", 0)
    prefs.edit().putString("controller.layout", "auto").remove("controller-parts").putString("press.sound", "off").commit()
    PadLayout.Triggers.save(targetContext, PadLayout.Triggers.INNER)
    val a = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode", "gamepad").putExtra("show-controller", true)) as MainActivity
    settle(500)
    val socket = RecordingSocket()
    try {
      main {
        val session = field(a, "session")!!
        setField(session, "closed", false); setField(session, "ready", true); setField(session, "socket", socket)
        setField(a, "inputPaused", false)
      }
      val pad = main { field(a, "pad") as ControllerPad }
      fun view(parts: String, extra: String = "") = JSONObject("""{"kind":"gamepad","parts":$parts$extra}""")
      fun render(v: JSONObject) { main { method(a, "render", v) }; settle() }
      fun rows(): List<ControllerSetting> = main { @Suppress("UNCHECKED_CAST") (method(a, "controllerSettings") as List<ControllerSetting>) }
      fun row(id: String) = rows().firstOrNull { it.id == id }
      fun events() = synchronized(socket.sent) { socket.sent.toList() }.mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.filter { it.optString("event") == "part-keys" }.map { e -> e.getJSONObject("payload").getJSONArray("held").let { h -> (0 until h.length()).map { h.getString(it) } } }
      fun inputs() = synchronized(socket.sent) { socket.sent.count { runCatching { JSONObject(it).optString("type") == "input" }.getOrDefault(false) } } + socket.binary
      val six = """{"left":"dpad","right":"buttons-6","shoulders":"none"}"""; val nines = """{"left":"buttons-9","right":"buttons-9","shoulders":"lr-triggers"}"""

      // A game asks for the six: drawn as parts, its rows say so, Layout stays Follow the game.
      render(view(six))
      main { if (pad.layout.parts?.parts?.key != "dpad+buttons-6+none") fail("activity view", "pad shows ${pad.layout.parts?.parts?.key}") }
      val ids = rows().map { it.id }; val at = ids.indexOf("layout")
      if (ids.subList(at + 1, at + 4) != listOf("part-left", "part-right", "part-shoulders")) fail("activity rows", "after Layout: ${ids.subList(at + 1, min(ids.size, at + 4))}")
      if (listOf("part-left", "part-right", "part-shoulders").map { row(it)?.value?.invoke() } != listOf("dpad", "buttons-6", "none")) fail("activity rows", "values ${listOf("part-left", "part-right", "part-shoulders").map { row(it)?.value?.invoke() }}")
      val reported = ControllerSetting.reports(rows())
      val reportedIds = (0 until reported.length()).map { reported.getJSONObject(it).getString("id") }
      for (id in listOf("layout", "part-left", "part-right", "part-shoulders")) if (id !in reportedIds) fail("activity report", "$id not reported (${reportedIds.size} rows)")
      val layoutReport = reported.getJSONObject(reportedIds.indexOf("layout"))
      if (layoutReport.getString("value") != "auto" || (0 until layoutReport.getJSONArray("options").length()).any { layoutReport.getJSONArray("options").getJSONArray(it).getString(0) == "parts" }) fail("activity report", "layout row $layoutReport")
      val partLeft = reported.getJSONObject(reportedIds.indexOf("part-left"))
      if ((0 until partLeft.getJSONArray("options").length()).map { partLeft.getJSONArray("options").getJSONArray(it).getString(0) } != GamepadParts.PART_IDS) fail("activity report", "part-left options $partLeft")
      if (row("triggers") != null) fail("activity rows", "Trigger position shown without L2 and R2")

      // Nine and nine: the extras travel as part-keys, repeated while held, released once.
      render(view(nines))
      val nineExtras = GamepadParts.extras(combo("buttons-9+buttons-9+lr-triggers"))
      if (row("triggers") == null) fail("activity rows", "Trigger position missing with L2 and R2")
      val target = main { pad.layout.parts!!.controls.first { it.id == nineExtras[3] } }
      val xy = main { val k = pad.drawnRect.width() / pad.layout.width; floatArrayOf(target.center.x.toFloat() * k, target.center.y.toFloat() * k) }
      val mark = events().size; val inputMark = inputs()
      main { setField(a, "inputPaused", false); touch(pad, MotionEvent.ACTION_DOWN, xy[0], xy[1]) }
      SystemClock.sleep(950)
      val held = events().drop(mark)
      if (held.firstOrNull() != listOf(nineExtras[3])) fail("activity part-keys", "first event $held")
      if (held.count { it == listOf(nineExtras[3]) } < 3) fail("activity part-keys", "not repeated every 400 ms: $held")
      if (inputs() - inputMark < 2) fail("activity part-keys", "the input frame was not kept alive: ${inputs() - inputMark} frames")
      main { touch(pad, MotionEvent.ACTION_UP, xy[0], xy[1]) }; SystemClock.sleep(100)
      if (events().lastOrNull() != emptyList<String>()) fail("activity part-keys", "release: ${events().takeLast(2)}")
      val quiet = events().size; SystemClock.sleep(500)
      if (events().size != quiet) fail("activity part-keys", "still repeating after release: ${events().drop(quiet)}")
      // Opening the menu lets go of everything once.
      main { setField(a, "inputPaused", false); touch(pad, MotionEvent.ACTION_DOWN, xy[0], xy[1]) }; SystemClock.sleep(100)
      main { method(a, "options") }; settle(); SystemClock.sleep(100)
      if (events().lastOrNull() != emptyList<String>()) fail("activity part-keys", "the menu did not let go: ${events().takeLast(2)}")
      main { method(a, "closeSettings") }; settle()
      main { touch(pad, MotionEvent.ACTION_UP, xy[0], xy[1]) }

      // The player's own choice: one row changes, the rest of what is shown stays.
      render(view(six))
      main { method(a, "applyControllerSettings", JSONObject().put("part-left", "buttons-4")) }; settle()
      if (listOf("part-left", "part-right", "part-shoulders").map { row(it)?.value?.invoke() } != listOf("buttons-4", "buttons-6", "none")) fail("activity own", "rows ${listOf("part-left", "part-right", "part-shoulders").map { row(it)?.value?.invoke() }}")
      if (PadStyle.saved(targetContext) != PadStyle.PARTS) fail("activity own", "layout ${PadStyle.saved(targetContext)}")
      val nearest = ControllerSetting.reports(rows()).let { r -> (0 until r.length()).map { r.getJSONObject(it) }.first { it.getString("id") == "layout" }.getString("value") }
      if (nearest != "full") fail("activity own", "a computer is told $nearest, not the nearest built-in layout (full)")
      // The LCD names the parts as the phone shows them, and Layout reads Your own.
      val lcd = main { @Suppress("UNCHECKED_CAST") (method(a, "settingRows") as List<LCDMenu.Row>).associate { it.title to (it.value?.invoke() ?: "") } }
      if (lcd["Layout"] != "Your own" || lcd["Left side"] != "4 buttons" || lcd["Right side"] != "6 buttons" || lcd["Shoulders"] != "None") fail("activity LCD", "Layout ${lcd["Layout"]}, Left ${lcd["Left side"]}, Right ${lcd["Right side"]}, Shoulders ${lcd["Shoulders"]}")
      // A game's request no longer changes it.
      render(view(nines))
      if (row("part-right")?.value?.invoke() != "buttons-6") fail("activity own", "a game's parts replaced the player's own")
      // A named combination is that layout, on today's path; Follow the game returns to the game's parts.
      main { method(a, "applyControllerSettings", JSONObject().put("part-left", "dpad")) }; settle()
      main { method(a, "applyControllerSettings", JSONObject().put("part-right", "buttons-4")) }; settle()
      main { method(a, "applyControllerSettings", JSONObject().put("part-shoulders", "lr")) }; settle()
      if (PadStyle.saved(targetContext) != PadStyle.CLASSIC) fail("activity named", "layout ${PadStyle.saved(targetContext)}")
      main { if (pad.layout.parts != null || pad.layout.kind != PadLayout.Kind.CLASSIC) fail("activity named", "not today's D-pad layout") }
      main { method(a, "applyControllerSettings", JSONObject().put("layout", "auto")) }; settle()
      if (row("part-left")?.value?.invoke() != "buttons-9") fail("activity follow", "part-left ${row("part-left")?.value?.invoke()}")
      // An unknown request is ignored as a whole: the view's other fields apply.
      render(JSONObject("""{"kind":"gamepad","completeControls":true,"parts":{"left":"wheel","right":"buttons-6","shoulders":"lr"}}"""))
      main { if (pad.layout.parts != null || pad.layout.kind != PadLayout.Kind.COMPLETE) fail("activity unknown", "kind ${pad.layout.kind}, parts ${pad.layout.parts?.parts}") }
      // On the compact body.
      render(JSONObject("""{"kind":"gamepad","layout":"compact","move":"dpad","start":true,"parts":$six}"""))
      main { val l = pad.layout; if (l.kind != PadLayout.Kind.COMPACT || l.parts == null || !l.hasStart || l.hasSelect) fail("activity compact", "kind ${l.kind}, parts ${l.parts?.parts}, start ${l.hasStart}, select ${l.hasSelect}") }
      report.put("activity", JSONObject().put("partKeys", events().size).put("reportedRows", reportedIds.size))
    } finally {
      main { a.finish() }
      prefs.edit().putString("controller.layout", "auto").remove("controller-parts").commit()
    }
  }

  override fun onStart() {
    try {
      ctx = densityContext(160)
      main { Fonts.init(ctx.assets); PressFeedback.get(ctx).sound = PressFeedback.Sound.OFF }
      if (only in listOf("all", "pictures")) pictures()
      if (only in listOf("all", "touch")) touches()
      if (only in listOf("all", "looks")) looks()
      if (only in listOf("all", "pressed")) pressedMatrix()
      if (only in listOf("all", "glow")) glow()
      if (only in listOf("all", "activity")) activity()
    } catch (t: Throwable) { failures.put(JSONObject().put("case", "runner").put("detail", t.stackTraceToString())) }
    report.put("failures", failures)
    File(targetContext.filesDir, "parts-$only.json").writeText(report.toString(2))
    finish(if (failures.length() > 0) Activity.RESULT_CANCELED else Activity.RESULT_OK, Bundle().apply { putString("stream", report.toString()); putBoolean("passed", failures.length() == 0) })
  }
}
