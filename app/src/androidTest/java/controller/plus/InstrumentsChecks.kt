package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.os.Bundle
import android.os.SystemClock
import org.json.JSONObject
import java.io.File

/** Native instrument captures and checks, on a disposable emulator without a paired host. */
class InstrumentsChecks(private val test: Instrumentation, private val stage: String) {
  private var activity: MainActivity? = null
  private val checks = mutableListOf<String>()
  private fun <T> main(work: () -> T): T {
    var result: Result<T>? = null
    test.runOnMainSync { result = runCatching(work) }
    return result!!.getOrThrow()
  }
  private fun field(owner: Any, name: String): Any? {
    var type: Class<*>? = owner.javaClass
    while (type != null) {
      val found = type.declaredFields.firstOrNull { it.name == name }
      if (found != null) return found.apply { isAccessible = true }.get(owner)
      type = type.superclass
    }
    error("Missing field $name")
  }
  private fun surface() = field(activity!!, "surface") as DrawnSurface
  private fun pad() = field(activity!!, "pad") as ControllerPad
  private fun displayed(): android.view.View = field(activity!!, "surface") as? DrawnSurface ?: pad()
  private fun session() = field(activity!!, "session") as ControllerSession
  private fun invoke(name: String) = main { MainActivity::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity) }
  private fun receive(view: JSONObject) = main {
    val frame = JSONObject().put("v", 1).put("type", "view").put("view", view)
    ControllerSession::class.java.getDeclaredMethod("receive", String::class.java).apply { isAccessible = true }.invoke(session(), frame.toString())
  }
  private fun game(data: JSONObject? = null) = receive(JSONObject().put("kind", "gamepad").apply { if (data != null) put("instruments", data) })
  private fun telemetry(vararg fields: Pair<String, Any>) = JSONObject().apply { fields.forEach { (k, v) -> put(k, v) } }
  private fun switchMode(mode: ControllerMode) = main {
    ControllerMode.save(test.targetContext, mode)
    MainActivity::class.java.getDeclaredMethod("switchModeLive").apply { isAccessible = true }.invoke(activity)
  }
  private fun launch(mode: String) {
    activity?.let { main { it.finish() }; test.waitForIdleSync() }
    activity = test.startActivitySync(Intent(test.targetContext, MainActivity::class.java)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode", mode).putExtra("screen", "gamepad")
      .putExtra("skin", "classic").putExtra("effects", false)) as MainActivity
    val until = SystemClock.uptimeMillis() + 8000
    // In front for a whole second: right after another screen closed, the focus can leave once more,
    // and a controller that is not in front lets go of everything.
    var since = 0L
    while ((since == 0L || SystemClock.uptimeMillis() - since < 1000) && SystemClock.uptimeMillis() < until) {
      if (!main { activity!!.hasWindowFocus() && displayed().width > displayed().height && displayed().height > 0 }) since = 0L
      else if (since == 0L) since = SystemClock.uptimeMillis()
      SystemClock.sleep(40)
    }
    check(main { displayed().isShown && displayed().width > displayed().height })
    test.waitForIdleSync()
  }
  private fun bitmap() = main {
    Bitmap.createBitmap(surface().width, surface().height, Bitmap.Config.ARGB_8888).also { surface().draw(Canvas(it)) }
  }
  private fun snapshot(period: Long = 450, phase: Long = 1): Bitmap {
    test.waitForIdleSync()
    // Warm cached artwork, then draw wholly within the requested blink phase.
    bitmap().recycle()
    val until = SystemClock.uptimeMillis() + 5000
    while (SystemClock.uptimeMillis() < until) {
      if (SystemClock.uptimeMillis() / period % 2 == phase && SystemClock.uptimeMillis() % period in 20..(period - 40)) {
        val image = bitmap()
        if (SystemClock.uptimeMillis() / period % 2 == phase) return image
        image.recycle()
      }
      SystemClock.sleep(10)
    }
    error("No stable blink phase")
  }
  private fun save(image: Bitmap, name: String) {
    File(test.targetContext.filesDir, "instruments-$name-$stage.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }
  private fun capture(name: String) {
    val image = snapshot()
    save(image, name)
    image.recycle()
  }
  /** Sample inside each native lamp, away from its bevel and lettering. */
  private fun lampColors(image: Bitmap): List<Int> = main {
    val s = surface()
    val cx = (field(s, "fit") as ScreenFit).width / 2
    val mapping = field(s, "mapping") as Matrix
    val points = if (s is WheelSurface) (0 until 10).map { floatArrayOf(cx - 118 + it * 24.1f + 9.55f, s.geometry.hood.top + 14) }
      else (0 until 3).map { floatArrayOf(cx - 117 + it * 82 + 9, s.geometry.hood.top + 15) }
    points.map { p -> mapping.mapPoints(p); image.getPixel(p[0].toInt(), p[1].toInt()) }
  }
  private fun lamps(expected: Set<Int>, name: String? = null, period: Long = 450, phase: Long = 1): List<Int> {
    val image = snapshot(period, phase)
    val colors = lampColors(image)
    val lit = colors.indices.filter { i -> maxOf(Color.red(colors[i]), Color.green(colors[i]), Color.blue(colors[i])) > 140 }.toSet()
    if (name != null) save(image, name)
    image.recycle()
    check(lit == expected) { "Expected lamps $expected; got $lit from ${colors.map { Integer.toHexString(it) }}" }
    return colors
  }
  private fun checkTelemetry() {
    launch("wheel")
    game()
    main { (surface() as WheelSurface).pose(0.0, 0.6, 0.0) }
    val gas = lamps((0..5).toSet())
    main { (surface() as WheelSurface).pose(0.0, 1.0, 0.0) }
    val full = lamps((0..9).toSet(), "wheel-full-gas-steady", 120, 0)
    check(full == lamps((0..9).toSet(), period = 120, phase = 1)) { "Full gas must not flash" }
    check(Color.red(full.last()) > Color.blue(full.last())) { "Full gas must keep the red lamps" }
    main { (surface() as WheelSurface).pose(0.0, 0.2, 0.0) }
    game(telemetry("rpm" to 0.6))
    check(gas == lamps((0..5).toSet(), "wheel-rpm")) { "RPM must use the existing gas lamp artwork" }
    game(telemetry("rpm" to 0)); lamps(emptySet())
    game(telemetry("rpm" to 1)); lamps((0..9).toSet())
    game(telemetry("rpm" to 0.82)); lamps((0..7).toSet())
    game(telemetry("rpm" to "1", "shift" to "true")); lamps(setOf(0, 1))
    game(telemetry("rpm" to 0.0, "shift" to true))
    val flashing = lamps((0..9).toSet(), "wheel-shift-on", 120, 0)
    check(flashing.all { Color.blue(it) > Color.red(it) })
    lamps(emptySet(), "wheel-shift-off", 120, 1)
    game(telemetry("shift" to true)); lamps((0..9).toSet(), period = 120, phase = 0); lamps(emptySet(), period = 120, phase = 1)
    game(); lamps(setOf(0, 1))
    checks.add("Wheel pixels: gas fallback; steady full gas in both flash phases; RPM 0/0.6/0.82/1 overrides gas; strict types; game shift flashes blue with or without RPM; omitted data clears")

    game(telemetry("rpm" to 0.6, "stall" to true))
    invoke("options"); invoke("closeSettings")
    check(main { surface().instruments == GamepadInstruments(0.6, false, true) })
    switchMode(ControllerMode.FLIGHT)
    test.waitForIdleSync()
    main { (surface() as FlightSurface).pose(0.0, 0.0, 0.0) }
    lamps(setOf(2), "flight-game-stall")
    game(telemetry("stall" to false)); lamps(emptySet())
    game()
    for (pitch in listOf(-1.0, 0.0, 1.0)) {
      main { (surface() as FlightSurface).pose(0.0, pitch, 0.1) }
      lamps(emptySet())
    }
    game(telemetry("stall" to "true")); lamps(emptySet())
    main { (surface() as FlightSurface).pose(0.0, -1.0, 0.899) }; lamps(emptySet())
    main { (surface() as FlightSurface).pose(0.0, -1.0, 0.9) }; lamps(setOf(1))
    game(telemetry("stall" to true)); lamps(setOf(1, 2), "flight-ab-and-stall")
    lamps(setOf(1), period = 450, phase = 0)
    game(); lamps(setOf(1))
    checks.add("Flight pixels: no STALL at any input pitch; strict game stall true lights it even at neutral input; false/missing clears it; AB threshold stays 0.9 and works alongside STALL")

    game(telemetry("rpm" to 0.8, "stall" to true, "shift" to true))
    receive(JSONObject().put("kind", "waiting").put("instruments", telemetry("stall" to true)))
    check(main { pad().instruments == GamepadInstruments.NONE && surface().instruments == GamepadInstruments.NONE })
    game(telemetry("stall" to true))
    receive(JSONObject().put("kind", "surface").put("surface", JSONObject().put("v", 1).put("id", "instruments-clear")
      .put("root", JSONObject().put("type", "lcd").put("text", "READY"))))
    check(main { pad().instruments == GamepadInstruments.NONE && field(activity!!, "surface") == null })
    game(telemetry("stall" to true))
    // Only a session that is open can lose its connection.
    main { ControllerSession::class.java.getDeclaredField("closed").apply { isAccessible = true }.setBoolean(session(), false); session().suspend() }
    check(main { pad().instruments == GamepadInstruments.NONE && surface().instruments == GamepadInstruments.NONE })
    game(telemetry("stall" to true)); invoke("showEntry")
    check(main { surface().instruments == GamepadInstruments.NONE })
    checks.add("Received JSON views update existing surfaces, survive menu return and mode changes, and clear on waiting/surface views, disconnect and home")

    switchMode(ControllerMode.WHEEL)
    test.waitForIdleSync()
    check(main { surface().attract })
    main { (surface() as WheelSurface).pose(0.0, 0.0, 0.0) }
    fun chaseAt(index: Int): List<Int> {
      val image = main {
        DrawnSurface::class.java.getDeclaredField("attractStart").apply { isAccessible = true }.setLong(surface(), SystemClock.uptimeMillis() - index * 110 - 30)
        Bitmap.createBitmap(surface().width, surface().height, Bitmap.Config.ARGB_8888).also { surface().draw(Canvas(it)) }
      }
      val colors = lampColors(image)
      save(image, "wheel-chase-$index")
      image.recycle()
      return colors.indices.filter { maxOf(Color.red(colors[it]), Color.green(colors[it]), Color.blue(colors[it])) > 140 }
    }
    bitmap().recycle()
    check(chaseAt(0) == listOf(0, 9)); check(chaseAt(3) == listOf(3, 6))
    checks.add("Start screen retains the mirrored idle chase at two positions")
  }
  private fun checkReadouts() {
    fun lines(vararg text: String) = org.json.JSONArray(text.toList())
    fun captureScreen(name: String) {
      test.waitForIdleSync(); SystemClock.sleep(120)
      val image = checkNotNull(test.uiAutomation.takeScreenshot())
      save(image, "readout-$name"); image.recycle()
    }
    launch("wheel"); game()
    val wheel = main { surface() as WheelSurface }
    main { wheel.pose(0.25, 0.6, 0.2) }
    val before = main { session().controls.copy() }
    val race = listOf("LAP 2/3", "POS 1/8", "TIME 01:23.45")
    game(telemetry("rpm" to 0.8, "lcd" to org.json.JSONArray(race)))
    check(main { surface() === wheel && wheel.screen.gameLines == race })
    check(main { session().controls.axes.contentEquals(before.axes) && session().controls.buttons.contentEquals(before.buttons) })
    captureScreen("wheel")
    game(telemetry("rpm" to 0.8, "lcd" to JSONObject.NULL)); check(main { wheel.screen.gameLines == null })
    game(telemetry("lcd" to lines("bad\ntext"))); check(main { wheel.screen.gameLines == null })
    checks.add("Wheel: game LCD and RPM; null/invalid text restores gauges; same-kind updates keep the surface and held input")

    switchMode(ControllerMode.FLIGHT); test.waitForIdleSync()
    val flight = main { surface() as FlightSurface }
    main { flight.pose(-0.6, -0.3, 0.7) }
    val flightInput = main { session().controls.copy() }
    val text = listOf("SPD 240 ALT 1200", "RINGS 4/8", "RING ACCEPTED")
    game(telemetry("lcd" to org.json.JSONArray(text), "attitude" to telemetry("roll" to 35, "pitch" to 12)))
    check(main { surface() === flight && flight.screen.gameLines == text })
    check(main { (field(flight, "ballPart") as android.view.View).rotation == -35f })
    check(main { session().controls.axes.contentEquals(flightInput.axes) && session().controls.buttons.contentEquals(flightInput.buttons) })
    captureScreen("flight")
    for ((roll, pitch) in listOf(-180 to -90, 180 to 90, 0 to 0)) {
      game(telemetry("attitude" to telemetry("roll" to roll, "pitch" to pitch)))
      check(main { (field(flight, "ballPart") as android.view.View).rotation == -roll.toFloat() })
    }
    game(telemetry("lcd" to JSONObject.NULL, "attitude" to JSONObject.NULL))
    check(main { flight.screen.gameLines == null && kotlin.math.abs((field(flight, "ballPart") as android.view.View).rotation - 27f) < 0.01f })
    checks.add("Flight: host degrees override phone pose, all angle boundaries apply, null restores phone pose, and updates do not change input")

    switchMode(ControllerMode.GAMEPAD); test.waitForIdleSync()
    val pad = main { pad() }; val screen = main { pad.screen }
    // The widest possible line (20 wide letters) must show whole: squeezed, never cut.
    game(telemetry("lcd" to lines("RINGS 4/8", "MMMMMMMMMMMMMMMMMMMM", "NEXT RING 250M LEFT")))
    check(main { pad.screen === screen && screen.gameLines == listOf("RINGS 4/8", "MMMMMMMMMMMMMMMMMMMM", "NEXT RING 250M LEFT") })
    captureScreen("gamepad")
    game(); check(main { screen.gameLines == null })
    // The longest connection line shows whole (it was cut to "SAME WI-FI · 3_" on iOS).
    main { pad.connectionText = "NEARBY SERVER · 120 MS" }; captureScreen("connection")
    checks.add("Gamepad: game LCD uses the existing screen; omission restores its status lines")
  }
  /** The flight instrument shrinks as one: on every screen the ring and the aircraft stand on the ball's centre. */
  private fun checkPlate() {
    for ((w, h) in listOf(1920 to 1080, 2400 to 1080, 1480 to 1080, 2208 to 1840)) main {
      val s = FlightSurface(test.targetContext).apply { ignoreSafeInsets = true; effects = false }
      s.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
      s.layout(0, 0, w, h)
      s.pose(0.0, 0.0, 0.0)
      val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { s.draw(Canvas(it)) }
      save(image, "plate-${w}x$h")
      val c = s.view(s.geometry.instrument); val unit = s.geometry.plateScale * (field(s, "scale") as Float)
      val window = field(s, "ballWindow") as android.view.View
      val ball = (window.left + window.right) / 2f to (window.top + window.bottom) / 2f
      check(kotlin.math.hypot(ball.first - c[0], ball.second - c[1]) < 2f) { "$w x $h: ball at $ball, instrument at ${c.toList()}" }
      // The aircraft's orange: its wings end 88.5 to each side of the centre, outline included.
      val xs = (0 until image.width).filter { x -> kotlin.math.abs(x - c[0]) < 150 * unit && (-3..3).any { dy ->
        val p = image.getPixel(x, (c[1] + dy).toInt()); Color.red(p) > 225 && Color.green(p) in 130..185 && Color.blue(p) < 90 } }
      check(xs.isNotEmpty() && kotlin.math.abs(c[0] - xs.first() - 88.5f * unit) < 3 && kotlin.math.abs(xs.last() - c[0] - 88.5f * unit) < 3) { "$w x $h: aircraft from ${xs.firstOrNull()} to ${xs.lastOrNull()}, centre ${c[0]}, unit $unit" }
      // The metal ring, 132 to 146 from the centre, on all four sides.
      for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
        val p = image.getPixel((c[0] + dx * 139 * unit).toInt(), (c[1] + dy * 139 * unit).toInt())
        check(minOf(Color.red(p), Color.green(p), Color.blue(p)) > 95) { "$w x $h: no ring at $dx, $dy but ${Integer.toHexString(p)}" }
      }
      checks.add("$w x $h: instrument at ${"%.2f".format(s.geometry.plateScale)} of its size, ring and aircraft centred on the ball")
      image.recycle()
    }
  }
  fun run() {
    val result = Bundle()
    try {
      main {
        for (name in listOf(MainActivity::class.java.name, "modes", "controller", "feedback")) test.targetContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        MotionSettings(test.targetContext).apply { tiltSteering = false; tiltFlight = false }
      }
      if (stage == "plate") checkPlate() else if (stage == "readouts") checkReadouts() else {
      launch("wheel")
      main { (surface() as WheelSurface).pose(0.0, 0.0, 0.0) }; capture("wheel-idle")
      main { (surface() as WheelSurface).pose(0.25, 0.6, 0.2) }; capture("wheel-input")
      main { (surface() as WheelSurface).pose(0.0, 1.0, 0.0) }; capture("wheel-full-gas")
      launch("flight")
      main { (surface() as FlightSurface).pose(0.0, 0.0, 0.0) }; capture("flight-idle")
      main { (surface() as FlightSurface).pose(0.25, 0.2, 0.7) }; capture("flight-input")
      main { (surface() as FlightSurface).pose(0.0, -1.0, 0.1) }; capture("flight-low-throttle")
      main { (surface() as FlightSurface).pose(0.0, 0.0, 1.0) }; capture("flight-ab")
      if (stage != "before") checkTelemetry()
      }
      result.putString("stream", "\nInstrument $stage captures passed.\n" + checks.joinToString("\n") + "\n")
      result.putBoolean("passed", true)
    } catch (error: Throwable) {
      result.putString("stream", "\nFAIL: ${error.stackTraceToString()}\n")
      result.putBoolean("passed", false)
    } finally {
      activity?.let { main { it.finish() } }; test.waitForIdleSync()
    }
    test.finish(if (result.getBoolean("passed")) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
  }
}
