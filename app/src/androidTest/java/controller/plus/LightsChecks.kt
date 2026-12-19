package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL

/** Offline forced states use the real session callback and native renderers; fixture checks use SDK sockets. */
class LightsChecks(private val test: Instrumentation, private val base: String) {
  private var activity: MainActivity? = null
  private val captures = JSONArray()
  private val checks = mutableListOf<String>()
  private fun <T> main(work: () -> T): T {
    var value: Result<T>? = null
    test.runOnMainSync { value = runCatching(work) }
    return value!!.getOrThrow()
  }
  private fun field(owner: Any, name: String) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }
  private fun pad() = field(activity!!, "pad").get(activity) as ControllerPad
  private fun session() = field(activity!!, "session").get(activity) as ControllerSession
  private fun surface() = field(activity!!, "surface").get(activity) as? DrawnSurface
  private fun invoke(name: String) = MainActivity::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity)
  private fun await(label: String, ready: () -> Boolean) {
    val end = SystemClock.uptimeMillis() + 20000
    while (SystemClock.uptimeMillis() < end) { if (main(ready)) return; SystemClock.sleep(80) }
    error(label)
  }
  private fun launch(mode: String = "gamepad", layout: String = "classic", join: String? = null) {
    activity?.let { main { it.finish() }; test.waitForIdleSync() }
    main { test.targetContext.getSharedPreferences("controller.plus.MainActivity", 0).edit().putString("name", "Kaan").commit() }
    val intent = Intent(test.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("screen", "gamepad").putExtra("mode", mode).putExtra("layout", layout)
      .putExtra("skin", "classic").putExtra("effects", false)
    if (join != null) intent.putExtra("join", join)
    activity = test.startActivitySync(intent) as MainActivity
    await("Controller did not lay out") { val v = surface() ?: pad(); activity!!.hasWindowFocus() && v.width > v.height && v.height > 0 }
    main { invoke("stopSurfaceMotion"); pad().attract = false; pad().hint = ""; pad().player = "KAAN" }
  }
  private fun force(state: ConnectionIndicator.State, ms: Double?, cellular: Boolean, route: String) = main {
    val s = session()
    field(s, "roundTrip").set(s, ms)
    s.javaClass.getDeclaredMethod("updateIndicator", ConnectionIndicator.State::class.java).apply { isAccessible = true }.invoke(s, state)
    pad().cellular = cellular
    pad().connectionText = route
    val expected = ConnectionIndicator.of(state, ms)
    check(pad().light.name == expected.light.name && pad().signalDots == expected.dots)
    surface()?.let { check(it.light == pad().light && it.signalDots == expected.dots && it.cellular == cellular) }
    val lcd = surface()?.screen ?: pad().screen
    check(lcd.contentDescription.toString().contains(expected.light.meaning))
    check(!cellular || lcd.contentDescription.toString().contains("Mobile data"))
  }
  private fun capture(name: String) {
    test.waitForIdleSync(); SystemClock.sleep(600)
    val meta = main {
      val view = surface() ?: pad()
      val lcd = surface()?.screen ?: pad().screen
      val loc = IntArray(2); lcd.getLocationOnScreen(loc)
      JSONObject().put("name", name).put("width", view.width).put("height", view.height)
        .put("glass", JSONArray(listOf(loc[0], loc[1], lcd.width, lcd.height)))
        .put("light", pad().light.name).put("dots", pad().signalDots).put("cellular", pad().cellular)
        .put("accessible", lcd.contentDescription)
    }
    val image = test.uiAutomation.takeScreenshot() ?: error("No screenshot")
    File(test.targetContext.filesDir, "lights-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    image.recycle(); captures.put(meta)
  }
  private fun fixture(path: String) = JSONObject(URL("$base/$path").readText())
  private fun realConnections() {
    val join = fixture("config").getString("join")
    launch(join = join)
    await("SDK welcome/ping did not light the pad") { pad().light == ControllerPad.Light.CONNECTED && pad().signalDots == 3 }
    checks.add("Real SDK welcome and ping: green / 3 dots")
    fixture("delay300")
    await("Measured 300 ms ping did not show slow") { pad().light == ControllerPad.Light.SLOW && pad().signalDots == 1 }
    capture("real-slow")
    fixture("delay0")
    await("Fast pong did not recover the lamp and dots") { pad().light == ControllerPad.Light.CONNECTED && pad().signalDots == 3 }
    checks.add("Real delayed SDK pong: amber / 1 at >=250 ms; recovers to green / 3")
    fixture("retry")
    await("Socket loss did not show reconnecting") { pad().light == ControllerPad.Light.BUSY && pad().signalDots == 0 }
    await("Automatic retry did not recover") { pad().light == ControllerPad.Light.CONNECTED && pad().signalDots == 3 }
    checks.add("Real socket failure: amber / 0, then automatic recovery to green / 3")
    fixture("moved")
    await("Moved seat did not latch red") { pad().light == ControllerPad.Light.LOST && pad().signalDots == 0 }
    SystemClock.sleep(1600)
    main { check(pad().light == ControllerPad.Light.LOST); session().suspend(); session().resumeConnection(); check(pad().light == ControllerPad.Light.LOST) }
    checks.add("Real close 4001: red / 0; remains lost across background/resume")
    launch(join = join)
    await("New join did not recover") { pad().light == ControllerPad.Light.CONNECTED }
    fixture("unpaired")
    await("Forgotten phone did not latch red") { pad().light == ControllerPad.Light.LOST && pad().signalDots == 0 }
    checks.add("Real unpaired frame: red / 0")
    main { session().close(); check(pad().light == ControllerPad.Light.OFF && pad().signalDots == 0) }
  }
  fun run() {
    val result = Bundle()
    try {
      launch()
      data class Case(val id: String, val state: ConnectionIndicator.State, val ms: Double?, val mobile: Boolean, val route: String)
      val cases = listOf(
        Case("off", ConnectionIndicator.State.OFF, null, false, "NOT CONNECTED"),
        Case("connecting", ConnectionIndicator.State.CONNECTING, null, false, "CONNECTING…"),
        Case("fast", ConnectionIndicator.State.CONNECTED, 6.0, false, "SAME WI-FI · 6 MS"),
        Case("70ms", ConnectionIndicator.State.CONNECTED, 70.0, false, "DIRECT · 70 MS"),
        Case("mobile140", ConnectionIndicator.State.CONNECTED, 140.0, true, "VIA SERVER · 140 MS"),
        Case("slow", ConnectionIndicator.State.DEGRADED, 6.0, false, "CONNECTION SLOW"),
        Case("lost", ConnectionIndicator.State.LOST, null, false, "CONNECTED ELSEWHERE"),
        Case("mobile30", ConnectionIndicator.State.CONNECTED, 30.0, true, "SAME WI-FI · 30 MS"))
      for (mode in listOf("classic", "full", "wheel", "flight")) {
        if (mode != "classic") launch(if (mode in listOf("wheel", "flight")) mode else "gamepad", if (mode == "full") "full" else "classic")
        for (case in cases) {
          force(case.state, case.ms, case.mobile, case.route)
          capture("$mode-${case.id}")
        }
      }
      checks.add("All 8 reference states captured and accessible meanings checked on classic/full/wheel/flight")
      launch()
      main { invoke("showEntry"); check(pad().light == ControllerPad.Light.OFF && pad().signalDots == 0) }
      capture("home")
      main { invoke("startPractice"); check(pad().light == ControllerPad.Light.OFF && pad().signalDots == 0) }
      capture("practice")
      checks.add("Home and practice: dark / 0")
      realConnections()
      result.putBoolean("passed", true)
      result.putString("stream", "\n" + checks.joinToString("\n") + "\n")
      File(test.targetContext.filesDir, "lights-results.json").writeText(JSONObject().put("checks", JSONArray(checks)).put("captures", captures).toString(2))
      main { activity?.finish() }
      test.finish(Activity.RESULT_OK, result)
    } catch (error: Throwable) {
      result.putBoolean("passed", false); result.putString("stream", "\nFAIL: ${error.stackTraceToString()}\n")
      main { activity?.finish() }; test.finish(Activity.RESULT_CANCELED, result)
    }
  }
}
