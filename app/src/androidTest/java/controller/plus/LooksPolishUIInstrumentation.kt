package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewTreeObserver
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The real activity on the real screen. `-e only edges` compares screenshots of four effect
 * finishes with a 4x supersampled painting of the same frame along every fitting's edge;
 * `-e only chooser` drives the finish list with the controller's own keys. Pictures and numbers
 * go to files/PolishEvidence in the test app.
 */
class LooksPolishUIInstrumentation : Instrumentation() {
  private var only = "all"
  private lateinit var folder: File
  private val report = JSONObject()
  private val failures = JSONArray()

  override fun onCreate(args: Bundle?) { super.onCreate(args); only = args?.getString("only") ?: "all"; start() }
  private fun <T> main(block: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(block) }; return r!!.getOrThrow() }
  private fun field(o: Any, n: String) = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
  private fun save(b: Bitmap, name: String) { File(folder, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
  private fun settle(ms: Long = 160) { waitForIdleSync(); SystemClock.sleep(ms); waitForIdleSync() }
  private fun screenshot(): Bitmap = uiAutomation.takeScreenshot() ?: error("No screenshot")
  private fun shot(name: String) { settle(); screenshot().also { save(it, name); it.recycle() } }
  private fun difference(a: Int, b: Int) = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))

  /** How far [seen] is from the painting at (x, y), as a share of the painting's contrast around it. */
  private fun share(seen: Int, wanted: IntArray, x: Int, y: Int, w: Int, h: Int): Double {
    var worst = 0.0
    for (shift in intArrayOf(16, 8, 0)) {
      var lo = 255; var hi = 0
      for (yy in max(0, y - 2)..min(h - 1, y + 2)) for (xx in max(0, x - 2)..min(w - 1, x + 2)) { val v = (wanted[yy * w + xx] shr shift) and 0xff; lo = min(lo, v); hi = max(hi, v) }
      // Only an edge with contrast enough to show a step (48 levels) is judged.
      if (hi - lo >= 48) worst = max(worst, abs(((seen shr shift) and 0xff) - ((wanted[y * w + x] shr shift) and 0xff)).toDouble() / (hi - lo))
    }
    return worst
  }

  /** The pad painted again at [factor] times the screen's resolution and averaged down. */
  private fun supersampled(p: ControllerPad, factor: Int): Bitmap {
    val out = Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888)
    val k = p.drawnRect.width() / p.layout.width * factor
    val pen = Pen(Matrix().apply { setScale(k, k) }, k)
    val step = 256
    for (y in 0 until p.height step step) for (x in 0 until p.width step step) {
      val w = min(step, p.width - x); val h = min(step, p.height - y)
      val tile = Bitmap.createBitmap(w * factor, h * factor, Bitmap.Config.ARGB_8888)
      val c = Canvas(tile)
      c.drawColor(Color.BLACK)
      c.translate(-x.toFloat() * factor, -y.toFloat() * factor)
      p.paintStack(c, pen)
      val fine = IntArray(w * factor * h * factor)
      tile.getPixels(fine, 0, w * factor, 0, 0, w * factor, h * factor)
      tile.recycle()
      val coarse = IntArray(w * h)
      val n = factor * factor
      for (j in 0 until h) for (i in 0 until w) {
        var r = 0; var g = 0; var b = 0
        for (dy in 0 until factor) for (dx in 0 until factor) {
          val v = fine[(j * factor + dy) * w * factor + i * factor + dx]
          r += Color.red(v); g += Color.green(v); b += Color.blue(v)
        }
        coarse[j * w + i] = Color.rgb((r + n / 2) / n, (g + n / 2) / n, (b + n / 2) / n)
      }
      out.setPixels(coarse, 0, w, x, y, w, h)
    }
    return out
  }

  /** The edge of every fitting that sits on the shell, and the print on it, in view pixels. */
  private fun fittingEdges(p: ControllerPad): Map<String, Path> {
    val l = p.layout
    val paths = linkedMapOf("face-dish" to l.circle(l.face, l.faceDish), "menu" to l.circle(l.menu, l.menuRadius), "select" to l.selectPath, "start" to l.startPath,
      "bezel" to Kit.rect(l.lcd.rect(), 18f))
    // The wells SELECT, MENU and START sit in (Kaan, 18 Dec 2026).
    paths["menu-well"] = l.circle(l.menu, l.menuRadius + 3)
    paths["select-well"] = l.pill(l.select, l.pillLength + 6, l.pillThickness + 6, l.pillAngle)
    paths["start-well"] = l.pill(l.start, l.pillLength + 6, l.pillThickness + 6, l.pillAngle)
    if (l.hasDpad) paths["dpad-well"] = l.circle(l.dpad, l.dpadRecess)
    listOf(l.leftStick, l.rightStick).forEachIndexed { i, c -> if (c != null) paths["stick-well-$i"] = l.circle(c, l.stickWell) }
    if (l.innerTriggers) for (left in listOf(true, false)) paths["trigger-well-$left"] = l.innerTriggerWell(left)
    for ((word, c) in listOf("SELECT" to l.select, "START" to l.start)) {
      val at = l.labelCenter(c, l.nameGap)
      paths["print-$word"] = Pen.glyphs(word, Fonts.rounded(700), l.keyNameSize, 0f, 0f, tracking = 0.5f).apply { transform(Matrix().apply { postRotate(l.pillAngle); postTranslate(at.x, at.y) }) }
    }
    paths["print-MENU"] = Pen.glyphs("MENU", Fonts.rounded(700), l.menuNameSize, l.menuNameCenter.x, l.menuNameCenter.y, tracking = 0.5f * l.nameScale)
    if (l.complete) for ((word, at) in listOf("L3" to l.leftStick!!, "R3" to l.rightStick!!)) paths["print-$word"] = Pen.glyphs(word, Fonts.rounded(800), 11f, at.x + l.stickWell * 0.82f, at.y + l.stickWell * 0.86f)
    val k = p.drawnRect.width() / l.width
    val m = Matrix().apply { setScale(k, k) }
    return paths.mapValues { Path(it.value).apply { transform(m) } }
  }

  /**
   * B1: along each fitting's edge the screen matches the supersampled painting. A cut-out mask
   * leaves a line of wrong pixels along an edge; antialiased edges leave none.
   */
  private fun edges(p: ControllerPad) {
    val results = JSONObject()
    val density = main { p.resources.displayMetrics.density }
    for (finish in listOf("lava", "galaxy", "afterglow", "crystal")) {
      main {
        p.captureTime = 1250; p.animation = false; p.completeControls = true
        p.showReleased((0..16).toList()); p.skinName = finish; p.showPressed(listOf(0, 4, 12)); p.animation = true; p.attract = false
      }
      settle(400)
      val screen = screenshot()
      val origin = IntArray(2)
      val (reference, edges) = main { p.getLocationOnScreen(origin); supersampled(p, 4) to fittingEdges(p) }
      val tag = "$finish-${density.roundToInt()}x"
      save(screen, "$tag-screen"); save(reference, "$tag-reference")
      val w = reference.width; val h = reference.height
      val seen = IntArray(w * h).also { screen.getPixels(it, 0, w, origin[0], origin[1], w, h) }
      val wanted = IntArray(w * h).also { reference.getPixels(it, 0, w, 0, 0, w, h) }
      val heat = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      val heatPixels = IntArray(w * h) { val d = min(255, difference(seen[it], wanted[it]) * 4); Color.rgb(d, d, d) }
      heat.setPixels(heatPixels, 0, w, 0, 0, w, h); save(heat, "$tag-difference"); heat.recycle()
      val perEdge = JSONObject()
      // The glass is the screen's own view, not paint: the painted reference has none of it.
      val glass = main { android.graphics.Rect(p.screen.left - 1, p.screen.top - 1, p.screen.right + 1, p.screen.bottom + 1) }
      // Printed words: the screen draws their tiny embossing blur at its own scale, the painting
      // at four times it, so the letters' own edges differ in weight. A fitting's edge is judged
      // without them, and a word by the ring just outside it, where a halo would be.
      fun mask(path: Path, width: Float, fill: Boolean): IntArray {
        val m = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val c = Canvas(m)
        if (fill) c.drawPath(path, Paint())
        c.drawPath(path, Paint().apply { style = Paint.Style.STROKE; strokeWidth = width; strokeJoin = Paint.Join.ROUND })
        val b = java.nio.ByteBuffer.allocate(m.rowBytes * h); m.copyPixelsToBuffer(b); val row = m.rowBytes; m.recycle()
        return IntArray(w * h) { b.get((it / w) * row + it % w).toInt() and 0xff }
      }
      val words = Path().apply { for ((name, path) in edges) if (name.startsWith("print-")) addPath(path) }
      val lettering = mask(words, 4f, true)
      for ((name, path) in edges) {
        val print = name.startsWith("print-")
        // A band two pixels either side of the edge, or for a word the ring 2 to 5 pixels out.
        val buffer = if (print) { val outer = mask(path, 10f, true); val inner = mask(path, 4f, true); IntArray(w * h) { if (outer[it] >= 128 && inner[it] < 128) 255 else 0 } }
          else { val band = mask(path, 4f, false); IntArray(w * h) { if (band[it] >= 128 && lettering[it] < 128) 255 else 0 } }
        var count = 0; var sum = 0L; var most = 0
        val wrong = HashSet<Int>()
        for (i in 0 until w * h) if (buffer[i] >= 128 && !glass.contains(i % w, i / w)) {
          val d = difference(seen[i], wanted[i])
          count++; sum += d; most = max(most, d)
          // A stepped pixel misses the smooth painting by a large share of its edge's own
          // contrast (a cut-out edge misses by up to half of it); the painter's own antialiasing
          // at the screen's scale differs from the averaged painting by a fifth of it at most.
          if (d >= WRONG && share(seen[i], wanted, i % w, i / w, w, h) >= SHARE) wrong.add(i)
        }
        // The longest stretch of wrong pixels that touch one another.
        var run = 0
        val pending = ArrayDeque<Int>()
        while (wrong.isNotEmpty()) {
          val first = wrong.first(); wrong.remove(first); pending.add(first)
          var left = first % w; var right = left; var top = first / w; var bottom = top
          while (pending.isNotEmpty()) {
            val at = pending.removeFirst(); val x = at % w; val y = at / w
            left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
            for (dy in -1..1) for (dx in -1..1) { val next = (y + dy) * w + x + dx; if (wrong.remove(next)) pending.add(next) }
          }
          run = max(run, max(right - left, bottom - top) + 1)
        }
        val mean = if (count == 0) 0.0 else sum.toDouble() / count
        perEdge.put(name, JSONObject().put("pixels", count).put("mean", mean).put("most", most).put("run", run))
        if (count == 0) failures.put("$finish/$name: no pixels") else if (mean > MEAN || run > RUN) failures.put("$finish/$name: mean $mean, most $most, run $run")
      }
      results.put(finish, perEdge)
      screen.recycle(); reference.recycle()
    }
    main { p.captureTime = null; p.showReleased((0..16).toList()); p.animation = false; p.skinName = "classic"; p.completeControls = false }
    report.put("edges", JSONObject().put("density", density.toDouble()).put("wrongAt", WRONG).put("meanLimit", MEAN).put("runLimit", RUN).put("finishes", results))
  }

  /**
   * Waits for the frame that follows [change] and returns how long it took to be drawn: the UI
   * thread's own processor time from the change to the end of that frame's traversal, and the
   * wall clock over the same span. The pad paints its parts on the UI thread, so the first is the
   * work; other programs sharing the machine stretch only the second.
   */
  private fun frameAfter(p: ControllerPad, change: () -> Unit): Pair<Double, Double> {
    val drawn = CountDownLatch(1)
    var work = 0.0; var wall = 0.0
    main {
      val started = SystemClock.elapsedRealtimeNanos(); val cpu = android.os.Debug.threadCpuTimeNanos()
      val observer = p.viewTreeObserver
      lateinit var listener: ViewTreeObserver.OnDrawListener
      var sent = false
      listener = ViewTreeObserver.OnDrawListener {
        // The traversal that paints the new look runs to its end before this post does.
        if (!sent) { sent = true; p.post { observer.removeOnDrawListener(listener); work = (android.os.Debug.threadCpuTimeNanos() - cpu) / 1e6; wall = (SystemClock.elapsedRealtimeNanos() - started) / 1e6; drawn.countDown() } }
      }
      observer.addOnDrawListener(listener)
      change()
      p.invalidate()
    }
    check(drawn.await(3, TimeUnit.SECONDS)) { "No frame was drawn" }
    return work to wall
  }

  /**
   * B3: the list previews the highlighted finish on the controller, keeps nothing until START
   * (or A), opens the Pro page for a Pro finish on a free phone, and SELECT (or B) puts the kept
   * look back. Left and right jump between shelves. Every key goes through the pad's own input.
   */
  private fun chooser(a: MainActivity, p: ControllerPad) {
    val store = main { a.javaClass.getDeclaredMethod("getLookStore").apply { isAccessible = true }.invoke(a) as LookStore }
    fun menu() = main { field(a, "settingsMenu") as LCDMenu? }
    fun key(button: Int) { main { p.tap(button) }; settle(190) }
    fun openFinishes() {
      if (menu() == null) main { p.onMenu() }
      settle()
      main { val m = a.menuWith("Finish"); m.cursor = m.rows.indexOfFirst { it.key == "Finish" } }
      key(START)
    }
    main { a.chooseLook(ControllerLook.matched("classic")) }
    openFinishes()
    val list = menu() ?: error("The finish list did not open")
    check(list.title == "Finish" && list.rows.size == 48) { "Unexpected list ${list.title} with ${list.rows.size} rows" }
    check(list.navigationHint == "▲︎▼︎ MOVE   ◀︎▶︎ SHELF   ✓ CHOOSE   ↩ BACK") { list.navigationHint }
    shot("chooser-classic")
    // Down through all 48: each one is painted within 150 ms (its work, plus one frame for the
    // screen to show it) and nothing is saved.
    val frames = JSONArray(); val walls = JSONArray()
    for (i in 1 until 48) {
      val (work, wall) = frameAfter(p) { p.tap(DOWN) }
      val ms = work + 1000.0 / 60
      frames.put(ms); walls.put(wall)
      main { check(list.cursor == i) { "Cursor ${list.cursor}, expected $i" }; check(p.look.finish == PadTheme.all[i].id) { "Row $i shows ${p.look.finish}" }; check(store.committed.finish == "classic") { "Row $i was saved" } }
      if (ms > 150) failures.put("chooser: ${PadTheme.all[i].id} took $ms ms of work")
      SystemClock.sleep(170)
    }
    report.put("chooserFramesMs", frames).put("chooserWallMs", walls)
    // Shelves: right from the first row of Free lands on the first row of Pop.
    main { list.cursor = 0 }; settle()
    key(RIGHT)
    main { check(list.rows[list.cursor].section == "Pop · PRO" && p.look.finish == "cherry") { "Right went to ${list.rows[list.cursor].title}" } }
    shot("chooser-pro-highlight")
    key(LEFT)
    main { check(list.cursor == 0 && p.look.finish == "classic") { "Left went to ${list.rows[list.cursor].title}" } }
    key(LEFT)
    main { check(list.rows[list.cursor].section == "Alive · PRO") { "Left from Free should wrap to the last shelf" } }
    key(RIGHT); key(RIGHT)
    // The highlight is not the four-second trial: it stays for as long as it is highlighted.
    SystemClock.sleep(4300)
    main { check(p.look.finish == "cherry" && store.committed.finish == "classic") }
    // START on a Pro finish, on a phone without Pro: the Pro page, and the preview stays behind it.
    key(START)
    main { check(field(a, "proView") != null) { "The Pro page did not open" }; check(store.committed.finish == "classic") }
    shot("chooser-pro-page")
    main { (field(a, "proView") as ProView).onClose?.invoke() }
    settle()
    main { check(field(a, "settingsMenu") === list && p.look.finish == "cherry") { "Closing Pro should return to the list on Cherry" } }
    // SELECT: back to the Look list on the Finish row, wearing the kept look.
    key(SELECT)
    main {
      val settings = field(a, "settingsMenu") as LCDMenu
      check(settings.title == "Look" && settings.rows[settings.cursor].title == "Finish") { "Back went to ${settings.title}" }
      check(p.look.finish == "classic")
    }
    // START keeps a free finish; a later highlight does not unsave it.
    key(START); key(DOWN)
    main { check(p.look.finish == "brick" && store.committed.finish == "classic") }
    key(START)
    main { check(store.committed.finish == "brick") { "START did not keep Brick" } }
    shot("chooser-brick-kept")
    key(RIGHT)
    main { check(p.look.finish == "cherry") }
    key(SELECT)
    main { check(p.look.finish == "brick" && store.committed.finish == "brick") { "SELECT should restore Brick" } }
    // In a menu MENU's key is BACK, one step back (1.21.0, as on iPhone): from the list it returns
    // to the Look list wearing the kept look, from there to the menu, and BACK there closes the menu.
    key(START); key(RIGHT)
    main { check(p.look.finish == "cherry"); p.onMenu() }
    settle()
    main {
      val settings = field(a, "settingsMenu") as? LCDMenu
      check(settings?.title == "Look" && p.look.finish == "brick") { "BACK from the list went to ${settings?.title} on ${p.look.finish}" }
      p.onMenu()
      val first = field(a, "settingsMenu") as LCDMenu
      check(first.isMain && first.rows[first.cursor].key == "Look") { "BACK from the Look list went to ${first.title}" }
      p.onMenu()
    }
    settle()
    main { check(field(a, "settingsMenu") == null && p.look.finish == "brick") { "Closing the menu should keep Brick" } }
    main { a.chooseLook(ControllerLook.matched("classic")) }
  }

  override fun onStart() {
    var a: MainActivity? = null
    try {
      folder = File(targetContext.filesDir, "PolishEvidence").apply { mkdirs() }
      main { ControllerMode.save(targetContext, ControllerMode.GAMEPAD); PressFeedback.get(targetContext).sound = PressFeedback.Sound.OFF }
      a = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("screen", "pad").putExtra("free-preview", true)) as MainActivity
      main { a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
      settle(600)
      val p = main { field(a, "pad") as ControllerPad }
      if (only in listOf("all", "edges")) edges(p)
      if (only in listOf("all", "chooser")) chooser(a, p)
    } catch (t: Throwable) { failures.put(t.stackTraceToString()) }
    finally { a?.let { activity -> main { activity.finish() } } }
    report.put("failures", failures)
    File(folder, "polish-ui-$only-${targetContext.resources.displayMetrics.density.roundToInt()}x.json").writeText(report.toString(2))
    finish(if (failures.length() > 0) Activity.RESULT_CANCELED else Activity.RESULT_OK, Bundle().apply { putString("stream", report.toString()); putBoolean("passed", failures.length() == 0) })
  }

  private companion object {
    const val DOWN = 13; const val LEFT = 14; const val RIGHT = 15; const val SELECT = 8; const val START = 9
    /** A pixel is stepped when a channel is this far from the supersampled painting… */
    const val WRONG = 24
    /** …and that is this share of the edge's own contrast around it. */
    const val SHARE = .35
    /** Stepped pixels may not line up along an edge: the longest touching stretch, in pixels. */
    const val RUN = 2
    /** Mean channel difference allowed in an edge's band. */
    const val MEAN = 8.0
  }
}
