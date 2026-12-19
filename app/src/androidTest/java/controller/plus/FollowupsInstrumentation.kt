package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import kotlin.math.*

/**
 * The phone follow-ups of 11 November 2026 in the running app and its painters: every deck icon
 * the desktop can send, the desktop's input problems as coded notices (through a local computer
 * fixture), long values on the settings LCD, Get Pro on the upright console, and a chosen screen's
 * colours on the Remote's motion glass. Pictures go to files/followups. One part per run with
 * `-e part icons|deck|codes|menu|pro|glass`, or all of them. The device is put back as it was.
 */
class FollowupsInstrumentation : Instrumentation() {
  private var activity: MainActivity? = null
  private var part = "all"
  private val checks = mutableListOf<String>()
  private val failures = mutableListOf<String>()
  private val captures = JSONArray()
  private lateinit var folder: File
  private lateinit var relay: LookRelay
  override fun onCreate(args: Bundle?) { super.onCreate(args); part = args?.getString("part") ?: part; start() }
  private fun <T> main(work: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(work) }; return r!!.getOrThrow() }
  private fun field(name: String) = activity!!.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity)
  private fun call(name: String, vararg args: Any?) = activity!!.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(activity, *args)
  private fun render(view: JSONObject) = MainActivity::class.java.getDeclaredMethod("render", JSONObject::class.java).apply { isAccessible = true }.invoke(activity, view)
  private fun session() = field("session") as ControllerSession
  private fun stage() = field("root") as Stage
  private fun pad() = field("pad") as ControllerPad
  private fun drawn() = stage().getChildAt(0)
  private fun shell(cmd: String) = uiAutomation.executeShellCommand(cmd).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
  private fun await(label: String, ready: () -> Boolean) {
    val end = SystemClock.uptimeMillis() + 16000
    while (SystemClock.uptimeMillis() < end) { if (ready()) return; SystemClock.sleep(60) }
    error("Timed out: $label")
  }
  private fun case(name: String, work: () -> Unit) {
    try { work(); checks.add(name) } catch (t: Throwable) { failures.add("$name: ${t.message ?: t}") }
  }
  private fun settle() {
    await("layout") { main { activity!!.hasWindowFocus() && drawn().width > 0 && !drawn().isLayoutRequested } }
    waitForIdleSync(); SystemClock.sleep(220)
    main {
      call("stopSurfaceMotion"); pad().attract = false; (drawn() as? DrawnSurface)?.attract = false; stage().clearNotice()
      activity!!.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    waitForIdleSync(); SystemClock.sleep(120)
  }
  private fun finishActivity() { activity?.let { a -> main { a.finish() }; await("destroy") { main { a.isDestroyed } } }; activity = null }
  private fun launch(mode: String, join: Boolean = false, view: JSONObject? = null, name: String = "Alex", look: ControllerLook? = null) {
    finishActivity()
    if (join) { relay.configure(if (mode == "remote") "remote" else "gamepad", "normal"); view?.let { relay.customView(it) } }
    main {
      for (file in listOf("modes", "controller", "press-feedback", "remote")) targetContext.getSharedPreferences(file, 0).edit().clear().commit()
      targetContext.getSharedPreferences(MainActivity::class.java.name, 0).edit().clear().putString("name", name).commit()
      look?.let { targetContext.getSharedPreferences(MainActivity::class.java.name, 0).edit().putString("controller-look", it.json().toString()).putString("controller-skin", it.finish).commit() }
      ControllerMode.save(targetContext, ControllerMode.from(mode))
      PressFeedback.get(targetContext).sound = PressFeedback.Sound.OFF
    }
    activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode", mode).putExtra("effects", false)) as MainActivity
    settle()
    if (join) {
      main { call("join", relay.join, "qr") }
      await("join") { main { field("kind") != "entry" && session().connectionState == ControllerSession.ConnectionState.READY } }
      settle()
    }
  }
  private fun orientation(portrait: Boolean) {
    shell("wm user-rotation lock ${if (portrait) 0 else 1}")
    main { activity!!.requestedOrientation = if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
    await("rotation") { main { val v = stage(); (v.height > v.width) == portrait && !v.isLayoutRequested } }; settle()
  }
  private fun display(w: Int, h: Int, density: Int = 320) { finishActivity(); shell("wm size ${w}x$h"); shell("wm density $density"); SystemClock.sleep(600) }
  private fun save(bitmap: Bitmap, name: String) {
    File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    captures.put(JSONObject().put("file", "$name.png").put("width", bitmap.width).put("height", bitmap.height))
  }
  private fun capture(name: String) { waitForIdleSync(); SystemClock.sleep(160); val b = uiAutomation.takeScreenshot() ?: error("No screenshot"); save(b, name); b.recycle() }
  private fun tap(x: Float, y: Float) {
    val began = SystemClock.uptimeMillis()
    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
      val e = MotionEvent.obtain(began, SystemClock.uptimeMillis(), action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
      sendPointerSync(e); e.recycle(); SystemClock.sleep(60)
    }
    waitForIdleSync()
  }
  private fun near(a: Int, b: Int, tolerance: Int = 24) = abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)) <= tolerance

  // 2. Every icon the desktop (or any SDK game) can send, on a 96-unit screen key, filled and glass, in every finish.
  private fun icons() {
    val scale = 2f; val size = 96f; val px = (size * scale).toInt()
    val inset = max(5f, size * .075f) * scale; val lo = inset; val hi = px - inset
    fun key(icon: String?, fill: Boolean) = JSONObject().put("label", "").put("color", "#3b82f6").apply { if (fill) put("fill", true); if (icon != null) put("icon", icon) }
    fun draw(theme: PadTheme, key: JSONObject): IntArray = main {
      val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
      GameSurfacePaint(Canvas(b), Pen(Matrix().apply { setScale(scale, scale) }, scale), theme).key(key, GameSurfaceModel.Box(0f, 0f, size, size), "screen", false)
      IntArray(px * px).also { b.getPixels(it, 0, px, 0, 0, px, px); b.recycle() }
    }
    // Pictures the SDK itself draws alike (one picture, two names).
    val twins = mapOf("left" to "back", "right" to "next", "cross" to "clear")
    var renders = 0; var leastInk = Int.MAX_VALUE; var leastInkAt = ""
    val masks = mutableMapOf<String, BooleanArray>()
    val problems = mutableListOf<String>()
    for (theme in PadTheme.all) for (fill in listOf(true, false)) {
      val blank = draw(theme, key(null, fill))
      for (icon in GameSurfaceModel.ICONS) {
        val data = draw(theme, key(icon, fill)); renders++
        var ink = 0; var outside = 0; val mask = BooleanArray(px * px)
        for (i in data.indices) {
          val a = data[i]; val z = blank[i]
          if (abs(Color.red(a) - Color.red(z)) + abs(Color.green(a) - Color.green(z)) + abs(Color.blue(a) - Color.blue(z)) > 60) {
            ink++; mask[i] = true; val x = i % px; val y = i / px; if (x < lo || x > hi || y < lo || y > hi) outside++
          }
        }
        val at = "$icon ${theme.id} ${if (fill) "filled" else "glass"}"
        if (ink < leastInk) { leastInk = ink; leastInkAt = at }
        if (ink < 200) problems.add("$at: no picture ($ink pixels)")
        if (outside > 0) problems.add("$at: $outside pixels outside the glass")
        if (theme.id == "classic") masks["$icon/$fill"] = mask
      }
    }
    case("All ${GameSurfaceModel.ICONS.size} icons draw a picture inside the glass: $renders renders on ${PadTheme.all.size} finishes, filled and glass; least ink $leastInk pixels ($leastInkAt)") { check(problems.isEmpty()) { problems.take(12).joinToString("; ") } }
    for (fill in listOf(true, false)) {
      val distinct = GameSurfaceModel.ICONS.filter { it !in twins.keys }
      var least = Int.MAX_VALUE; var leastPair = ""; val alike = mutableListOf<String>()
      for (i in distinct.indices) for (j in i + 1 until distinct.size) {
        val a = masks.getValue("${distinct[i]}/$fill"); val b = masks.getValue("${distinct[j]}/$fill")
        var xor = 0; var union = 0
        for (k in a.indices) { if (a[k] != b[k]) xor++; if (a[k] || b[k]) union++ }
        val share = xor * 1000 / max(1, union)
        if (share < least) { least = share; leastPair = "${distinct[i]} and ${distinct[j]} ($xor pixels)" }
        if (xor < 60 || share < 30) alike.add("${distinct[i]}/${distinct[j]}")
      }
      case("No two of the ${distinct.size} distinct pictures alike on ${if (fill) "filled" else "glass"} keys; closest pair ${leastPair}, ${least / 10.0}% of their ink differs") { check(alike.isEmpty()) { alike.joinToString() } }
      for ((name, twin) in twins) case("$name draws $twin's picture, as the SDK does (${if (fill) "filled" else "glass"})") {
        check(masks.getValue("$name/$fill").contentEquals(masks.getValue("$twin/$fill")))
      }
    }
    // Contact sheets for the eye: every icon on the classic finish, filled and glass, named below.
    for (fill in listOf(true, false)) {
      val columns = 9; val rows = ceil(GameSurfaceModel.ICONS.size / columns.toFloat()).toInt(); val cell = 120f
      val sheet = main {
        Bitmap.createBitmap((columns * cell * scale).toInt(), (rows * cell * scale).toInt(), Bitmap.Config.ARGB_8888).also { b ->
          val c = Canvas(b); c.drawColor(Color.rgb(206, 203, 196))
          val painter = GameSurfacePaint(c, Pen(Matrix().apply { setScale(scale, scale) }, scale), PadTheme.classic)
          val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f * scale; color = Color.rgb(40, 40, 46); textAlign = Paint.Align.CENTER }
          GameSurfaceModel.ICONS.forEachIndexed { i, icon ->
            val x = (i % columns) * cell; val y = (i / columns) * cell
            painter.key(key(icon, fill), GameSurfaceModel.Box(x + 12f, y + 4f, size, size), "screen", false)
            c.drawText(icon, (x + cell / 2) * scale, (y + 114f) * scale, label)
          }
        }
      }
      save(sheet, "icons-${if (fill) "filled" else "glass"}"); sheet.recycle()
    }
  }

  // 2. The deck the desktop sends, as the phone draws it (fixtures made by the desktop's own deck code).
  private fun deck() {
    val views = JSONObject(context.assets.open("deck-surfaces.json").bufferedReader().use { it.readText() })
    launch("gamepad"); orientation(false)
    for (name in listOf("home", "shortcuts", "home-old")) {
      val view = views.getJSONObject(name)
      main { render(view) }
      await("deck $name") { main { field("kind") == "surface" && drawn() is GameSurfaceView } }
      settle()
      case("Deck $name: every key keeps the icon the desktop sent") {
        val sent = view.getJSONObject("surface").getJSONObject("root").let { root -> keysOf(root) }.mapNotNull { it.optString("icon").takeIf { i -> i.isNotEmpty() } }
        val kept = GameSurfaceModel.normalizeSurface(view.getJSONObject("surface"))!!.getJSONObject("root").let { keysOf(it) }.mapNotNull { it.optString("icon").takeIf { i -> i.isNotEmpty() } }
        check(sent == kept) { "sent $sent, kept $kept" }
      }
      capture("deck-$name")
    }
    finishActivity()
  }
  private fun keysOf(node: JSONObject): List<JSONObject> =
    (node.optJSONArray("keys")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()) +
      (node.optJSONArray("children")?.let { a -> (0 until a.length()).flatMap { keysOf(a.getJSONObject(it)) } } ?: emptyList())

  // 3. A computer's input problem for this phone, through a local computer fixture.
  private fun codes() {
    val views = JSONObject(context.assets.open("deck-surfaces.json").bufferedReader().use { it.readText() })
    fun state(problem: String?) = JSONObject().put("type", "state").put("room", JSONObject().put("name", "Your computer").put("players", JSONArray()
      .put(JSONObject().put("id", "p1").put("name", "Alex").put("connected", true).put("approved", true)
        .put("inputProblem", problem?.let { JSONObject().put("code", it).put("text", "Words for the computer").put("hint", "Allow Controller+ in Accessibility on your Mac.") } ?: JSONObject.NULL))))
    relay.welcomeExtra = JSONObject().put("computer", JSONObject().put("name", "Studio Mac").put("os", "macOS").put("version", "1.13.0"))
    val gamepad = JSONObject().put("kind", "gamepad").put("title", "Your computer").put("completeControls", true).put("labels", "standard")
      .put("hint", "Allow Controller+ in Accessibility on your Mac.").put("desktop", true)
    launch("gamepad", join = true, view = gamepad); orientation(false)
    relay.raw(state("accessibility"))
    case("D1 from the computer's row shows on the gamepad's LCD with its code") {
      await("D1") { main { session().currentStatus?.code == "D1" && pad().screen.status?.code == "D1" } }
      settle()
      // A long notice pages on the small glass, as the phone's own do: the code, then its words.
      val ink = main { pad().screen.drawnInk.joinToString(" ") { it.text } }
      check(ink.contains("D1") && ink.contains("YOUR COMPUTER CANNOT")) { ink }
    }
    capture("codes-gamepad-D1")
    relay.raw(state("layout-approval"))
    case("D5 replaces it when the row says so") { await("D5") { main { session().currentStatus?.code == "D5" } } }
    relay.customView(views.getJSONObject("home"))
    relay.raw(state("accessibility"))
    case("D1 shows on the deck's LCD") {
      await("deck D1") { main { drawn() is GameSurfaceView && (drawn() as GameSurfaceView).status?.code == "D1" } }
      settle()
    }
    capture("codes-deck-D1")
    relay.raw(state(null))
    case("The notice clears when the computer's row no longer names a problem") {
      await("cleared") { main { session().currentStatus == null && (drawn() as GameSurfaceView).status == null } }
      settle()
    }
    capture("codes-deck-cleared")
    case("Connection details keep the step with its code") { check(main { session().journal.text() }.contains("[D1] Your computer cannot press keys yet.")) }
    relay.welcomeExtra = null
    finishActivity()
  }

  // 1. Long values on the settings LCD of a small phone: whole, inside their slots, never cut.
  private fun menu() {
    display(640, 1136)
    val name = "Alexandria Nightingale X"
    launch("gamepad", name = name); orientation(false)
    main { call("options") }
    await("settings") { main { field("settingsMenu") != null && pad().console } }; settle()
    fun inkCheck(label: String, expected: List<String>) = case("$label: every long value is drawn whole inside its slot") {
      val ink = main { pad().screen.drawnInk.toList() }
      check(ink.none { it.text.contains("…") }) { "An ellipsis was drawn" }
      for (text in expected) {
        val line = ink.firstOrNull { it.text == text } ?: error("\"$text\" was not drawn whole: ${ink.map { it.text }}")
        check(line.bounds.left >= line.slot.left - 1 && line.bounds.right <= line.slot.right + 1) { "\"$text\" leaves its slot: ${line.bounds} in ${line.slot}" }
      }
    }
    // The real settings: the player's long name and the contact address.
    val rows = main { (field("settingsMenu") as LCDMenu).rows.map { it.title } }
    main { val m = field("settingsMenu") as LCDMenu; m.cursor = rows.indexOf("Name"); pad().screen.invalidate() }
    settle(); capture("menu-name-small")
    inkCheck("Name row", listOf(name.uppercase()))
    main { val m = field("settingsMenu") as LCDMenu; m.cursor = rows.indexOf("Contact"); pad().screen.invalidate() }
    settle(); capture("menu-contact-small")
    inkCheck("Contact row", listOf(ProblemReport.EMAIL.uppercase()))
    // Longer than any real value, with the selected row's arrows.
    val long = listOf("Button letters" to "Shapes (PlayStation style)", "Finish" to "Midnight Six · Animated", "Computer" to "Kaan's MacBook Pro in the living room", "Button sound" to "Arcade cabinet clicks")
    main {
      pad().screen.menu = LCDMenu("Settings", long.map { (title, value) -> LCDMenu.Row(title, value = { value }, help = "A long value fits its slot whole.") {} }).also { it.cursor = 0 }
      pad().screen.invalidate()
    }
    settle(); capture("menu-long-values-small")
    inkCheck("Long values", listOf("‹ SHAPES (PLAYSTATION STYLE) ›") + long.drop(1).map { it.second.uppercase() })
    main { pad().screen.menu = field("settingsMenu") as LCDMenu }
    finishActivity()
  }

  // 5. Get Pro on the upright Remote's settings console, at three sizes; tapping it opens Pro.
  private fun pro() {
    for ((device, size) in listOf("small" to (640 to 1136), "large" to (860 to 1864), "tablet" to (1200 to 1920))) {
      display(size.first, size.second, if (device == "tablet") 240 else 320)
      launch("remote"); orientation(true)
      // A Remote that is not connected may open on its start menu; settings come from MENU.
      main { if (field("settingsMenu") != null) call("closeSettings") }; settle()
      main { call("options") }
      await("settings console") { main { (field("settingsMenu") as? LCDMenu)?.title == "Menu" && pad().console } }; settle()
      case("$device: the Remote's settings console has Get Pro${if (device == "tablet") " (a tablet keeps the wide console)" else " under its screen"}") {
        val l = main { pad().layout }
        val key = checkNotNull(l.proKey) { "No Get Pro key" }
        if (l.height > l.width) check(key.y > l.lcd.bottom && key.x < l.menu.x) else check(key.y < l.lcd.top + l.lcd.height() / 2 && key.x < l.lcd.left)
      }
      capture("pro-upright-$device")
      val point = main {
        val l = pad().layout; val r = pad().drawnRect; val k = r.width() / l.width; val xy = IntArray(2); pad().getLocationOnScreen(xy)
        floatArrayOf(xy[0] + r.left + l.proKey!!.x * k, xy[1] + r.top + l.proKey!!.y * k)
      }
      tap(point[0], point[1])
      case("$device: tapping Get Pro opens the Pro page") { await("Pro page") { main { (field("proView") as? View)?.isShown == true } } }
      settle(); capture("pro-upright-$device-opened")
      runCatching { main { (field("proView") as ProView).onClose() } }
      finishActivity()
    }
  }

  // 6. A chosen screen on the Remote: the swing flash's backing and the axis letters' halo use it.
  private fun glass() {
    fun size(v: View, w: Int, h: Int) { val d = v.resources.displayMetrics.density; v.measure(View.MeasureSpec.makeMeasureSpec((w * d).roundToInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((h * d).roundToInt(), View.MeasureSpec.EXACTLY)); v.layout(0, 0, v.measuredWidth, v.measuredHeight) }
    fun draw(v: View) = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    val green = Color.rgb(184, 198, 162)
    for (chosen in listOf("ice", "amber", "paper")) {
      val result = main {
        val v = RemoteSurface(targetContext).apply { effects = false; screen.player = "ALEX · P1"; screen.connection = "LOCAL · 12 MS" }
        size(v, 390, 844)
        v.theme = ControllerLook("classic", "classic", chosen, "none").theme
        val q = doubleArrayOf(sqrt(.5), 0.0, 0.0, sqrt(.5))
        v.sample(RemoteMotion.Result(DoubleArray(2), mapOf("orientation" to q, "gyro" to DoubleArray(3), "accel" to DoubleArray(3)), emptyList(), 0.0))
        // Held still the pose reads CENTERED, which hides the flash: show the swing readout as after a swing.
        val g = v.motionGlass; g.centreCue = RemoteCentreFeedback.Cue.UPRIGHT; g.flash = "SWING 80%"; g.invalidate()
        val whole = draw(v); save(whole, "glass-remote-$chosen"); whole.recycle()
        val b = draw(g); val d = g.resources.displayMetrics.density; val h = g.height / d
        val back = g.glassStyle.back
        val strip = b.getPixel((7 * d).roundToInt(), ((h - 6) * d).roundToInt())
        val labels = g.drawnInk.filter { it.text in listOf("X", "Y", "Z") }
        var greenHalo = 0; var ownHalo = 0
        for (label in labels) {
          val box = RectF(label.bounds).apply { inset(-2.5f, -2.5f) }
          for (y in (box.top * d).toInt()..(box.bottom * d).toInt()) for (x in (box.left * d).toInt()..(box.right * d).toInt()) {
            if (x !in 0 until b.width || y !in 0 until b.height) continue
            val p = b.getPixel(x, y); if (near(p, green, 30)) greenHalo++; if (near(p, back, 30)) ownHalo++
          }
        }
        save(b, "glass-motion-$chosen"); b.recycle()
        check(g.drawnInk.any { it.text == "SWING 80%" }) { "The swing flash was not drawn" }
        listOf(back, strip, labels.size, greenHalo, ownHalo)
      }
      val (back, strip, labels, greenHalo, ownHalo) = result
      case("$chosen screen: the swing flash sits on the screen's own colour, not the default green") { check(near(strip, back, 30) && !near(strip, green, 30)) { "strip ${Integer.toHexString(strip)} back ${Integer.toHexString(back)}" } }
      case("$chosen screen: the X, Y and Z labels' halo is the screen's colour") { check(labels == 3 && greenHalo == 0 && ownHalo > 20) { "labels $labels, green $greenHalo, own $ownHalo" } }
    }
    // The Remote's settings in the running app with a chosen screen: the console's glass is that screen.
    display(860, 1864)
    val look = ControllerLook("classic", "classic", "ice", "none")
    launch("remote", look = look); orientation(true)
    main { if (field("settingsMenu") != null) call("closeSettings") }; settle()
    main { call("options") }
    await("settings console") { main { (field("settingsMenu") as? LCDMenu)?.title == "Menu" && pad().console } }; settle()
    case("Ice screen: the Remote's settings glass is the chosen screen, not the default green") {
      val style = main { pad().screen.style }; val expected = look.theme.remotePalette
      check(style.back == expected.lcdBack && style.ink == expected.lcdInk && !near(style.back, green, 30)) { "glass ${Integer.toHexString(style.back)}" }
    }
    capture("glass-remote-settings-ice")
    finishActivity()
  }

  override fun onStart() {
    val result = Bundle(); var code = Activity.RESULT_CANCELED
    val kept = DeviceState(this, listOf("modes", "controller", "press-feedback", "remote", MainActivity::class.java.name))
    try {
      folder = File(targetContext.filesDir, "followups").apply { if (part == "all") deleteRecursively(); mkdirs() }
      relay = LookRelay(48791)
      shell("settings put system accelerometer_rotation 0"); shell("settings put secure immersive_mode_confirmations confirmed")
      shell("settings put system sound_effects_enabled 0"); shell("wm dismiss-keyguard")
      for (setting in listOf("animator_duration_scale", "transition_animation_scale", "window_animation_scale")) shell("settings put global $setting 0")
      if (part == "all" || part == "icons") icons()
      if (part == "all" || part == "deck") { display(1560, 720); deck() }
      if (part == "all" || part == "codes") { display(1560, 720); codes() }
      if (part == "all" || part == "menu") menu()
      if (part == "all" || part == "pro") pro()
      if (part == "all" || part == "glass") glass()
      result.putBoolean("passed", failures.isEmpty()); if (failures.isEmpty()) code = Activity.RESULT_OK
    } catch (t: Throwable) { failures.add("Stopped: ${t.stackTraceToString().take(1500)}"); result.putBoolean("passed", false) }
    finally {
      runCatching { finishActivity() }; if (::relay.isInitialized) relay.close()
      runCatching { kept.restore() }.onFailure { failures.add("Could not restore the device: $it") }.onSuccess { checks.add("Restored: ${kept.summary}") }
      runCatching { File(folder, "followups-results.json").writeText(JSONObject().put("checks", JSONArray(checks)).put("failures", JSONArray(failures)).put("captures", captures).toString(2)) }
      result.putString("stream", "\nFOLLOWUPS: ${checks.size} passed, ${failures.size} failed\n" + checks.joinToString("\n") { "PASS $it" } + "\n" + failures.joinToString("\n") { "FAIL $it" } + "\n")
    }
    finish(code, result)
  }
}
