package controller.plus

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Exercises real menu bindings and serialized session frames without a paired host. */
class ControllerSettingsChecks(private val test: Instrumentation) {
  private lateinit var activity: MainActivity
  private val sent = mutableListOf<JSONObject>()
  private fun <T> main(work: () -> T): T { var result: Result<T>? = null; test.runOnMainSync { result = runCatching(work) }; return result!!.getOrThrow() }
  private fun field(owner: Any, name: String) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)
  private fun set(owner: Any, name: String, value: Any) { owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(owner, value) }
  private fun invoke(name: String) = MainActivity::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity)
  private fun session() = field(activity, "session") as ControllerSession
  private fun pad() = field(activity, "pad") as ControllerPad
  private fun menu() = field(activity, "settingsMenu") as? LCDMenu
  private fun receive(frame: JSONObject) = main {
    ControllerSession::class.java.getDeclaredMethod("receive", String::class.java).apply { isAccessible = true }.invoke(session(), frame.put("v", 1).toString())
  }
  private fun welcome(settings: Any? = null) = receive(JSONObject().put("type", "welcome").put("playerId", "p1").apply { if (settings != null) put("settings", settings) })
  /** The settings panel stands for a peer the player allowed on this phone (docs/settings-consent.md). */
  private fun allowLocally() = main {
    if (session().peerKey == null) set(session(), "pairing", Pairing("wss://panel.invalid/ws", "panel", "token", "https://panel.invalid"))
    session().allowSettings()
  }
  private fun apply(values: JSONObject) = allowLocally().let { receive(JSONObject().put("type", "settings").put("set", values)) }
  private fun render(view: JSONObject) = receive(JSONObject().put("type", "view").put("view", view))
  private fun reports() = main { sent.filter { it.optString("type") == "settings" } }
  private fun rows(): Map<String, JSONObject> = main {
    val a = session().settingsRows()
    (0 until a.length()).associate { a.getJSONObject(it).getString("id") to a.getJSONObject(it) }
  }
  private fun waitReport() {
    val until = SystemClock.uptimeMillis() + 3000
    while (reports().isEmpty() && SystemClock.uptimeMillis() < until) SystemClock.sleep(30)
    check(reports().size == 1) { "Expected one debounced settings report: ${reports().size}" }
  }
  private fun attach() = main {
    set(session(), "closed", false)
    set(session(), "socket", object : WebSocket {
      override fun request() = Request.Builder().url("http://localhost:47144/").build()
      override fun queueSize() = 0L
      override fun send(text: String): Boolean { sent.add(JSONObject(text)); return true }
      override fun send(bytes: ByteString) = true
      override fun close(code: Int, reason: String?) = true
      override fun cancel() {}
    })
    if (session().peerKey == null) set(session(), "pairing", Pairing("wss://panel.invalid/ws", "panel", "token", "https://panel.invalid"))
    session().consent.grant(session().peerKey)
  }
  private fun launch() {
    activity = test.startActivitySync(Intent(test.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("screen", "gamepad")) as MainActivity
    val until = SystemClock.uptimeMillis() + 8000
    while (!main { activity.hasWindowFocus() && pad().width > pad().height && pad().height > 0 } && SystemClock.uptimeMillis() < until) SystemClock.sleep(40)
    check(main { activity.hasWindowFocus() && pad().isShown })
    test.waitForIdleSync()
    attach()
  }
  private fun capture(name: String) {
    test.waitForIdleSync(); SystemClock.sleep(100)
    val bitmap = test.uiAutomation.takeScreenshot() ?: error("No pad screenshot")
    File(test.targetContext.filesDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
  }
  private fun faceNames() = main {
    val provider = pad().accessibilityNodeProvider
    val root = provider.createAccessibilityNodeInfo(View.NO_ID)!!
    (1..root.childCount).mapNotNull { provider.createAccessibilityNodeInfo(it) }
      .filter { it.viewIdResourceName?.startsWith("face.") == true }.associate { it.viewIdResourceName!! to it.contentDescription.toString() }
  }
  fun run(): List<String> {
    // This runner is used only on its dedicated emulator, never on a player's data.
    main { for (name in listOf(MainActivity::class.java.name, "modes", "controller", "feedback")) test.targetContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit() }
    launch()
    val checks = mutableListOf<String>()
    try {
      val defaults = mapOf("mode" to "gamepad", "layout" to "auto", "finish" to "classic", "effects" to "on", "labels" to "auto",
        "button-sound" to "click", "button-haptics" to "2", "game-rumble" to "on", "game-sounds" to "on", "steering" to "off", "pixel-fx" to "off",
        "stick-origin" to "fixed", "trigger-drag" to "off", "stick-tick" to "off", "volume-keys" to "game",
        "part-left" to "dpad", "part-right" to "buttons-4", "part-shoulders" to "lr",
        "look-body" to "classic", "look-buttons" to "classic", "look-screen" to "finish:classic", "look-effect" to "none",
        "look-save" to "save", "look-surprise" to "random", "look-colours" to "designed", "look-surface" to "glossy")
      check(rows().mapValues { it.value.getString("value") } == defaults) { "Wrong defaults: ${rows()}" }
      val defaultRows = rows()
      main {
        @Suppress("UNCHECKED_CAST") val menuRows = invoke("settingRows") as List<LCDMenu.Row>
        for (row in menuRows.filter { it.setting != null }) {
          val report = defaultRows.getValue(row.setting!!.id)
          check(report.getString("title") == row.title && report.getString("help") == row.help) { "${row.setting!!.id}: the menu says ${row.title} (${row.help}), the report ${report.getString("title")} (${report.getString("help")})" }
          val options = report.getJSONArray("options")
          val shown = row.value?.invoke() ?: continue
          // The display shows the parts of a built controller by their short names.
          val short = GamepadParts.PART_SHORT[report.getString("value")] ?: GamepadParts.SHOULDER_SHORT[report.getString("value")]
          check((0 until options.length()).any { options.getJSONArray(it).getString(0) == report.getString("value") && shown in listOf(options.getJSONArray(it).getString(1), short) }) { "${row.setting!!.id}: the menu shows ${shown}, the report $options" }
        }
      }
      welcome(); apply(JSONObject().put("layout", "full")); main { session().settingsChanged() }; SystemClock.sleep(180)
      check(reports().isEmpty() && rows().getValue("layout").getString("value") == "auto")
      welcome("1"); main { session().settingsChanged() }; SystemClock.sleep(140); check(reports().isEmpty())
      welcome(1); check(reports().size == 1)
      checks.add("Default settings rows match the LCD; absent or string settings offers send no frames and ignore remote sets; numeric settings:1 reports immediately")

      main { sent.clear() }
      apply(JSONObject().put("triggers", "stacked").put("layout", "full").put("effects", "off").put("button-sound", "retro")
        .put("button-haptics", "1").put("game-rumble", "off").put("game-sounds", "off").put("labels", "standard").put("unknown", "on"))
      apply(JSONObject().put("layout", "unknown").put("effects", true).put("labels", JSONArray().put("classic")))
      waitReport()
      val expected = mapOf("layout" to "full", "triggers" to "stacked", "effects" to "off", "button-sound" to "retro", "button-haptics" to "1", "game-rumble" to "off", "game-sounds" to "off", "labels" to "standard")
      expected.forEach { (id, value) -> check(rows().getValue(id).getString("value") == value) { id } }
      main { check(menu() == null && pad().completeControls && pad().layout.triggerStyle == PadLayout.Triggers.STACKED && !pad().animation && pad().standardLabels) }
      main {
        sent.clear(); invoke("options")
        val m = activity.menuWith("Button sound"); m.cursor = m.rows.indexOfFirst { it.setting?.id == "button-sound" }; check(m.adjust(1))
        check(PressFeedback.get(activity).sound == PressFeedback.Sound.BUBBLE)
        invoke("closeSettings")
      }
      waitReport(); check(rows().getValue("button-sound").getString("value") == "bubble")
      checks.add("Remote changes persist and redraw through menu handlers; unknown ids/types/values ignored; bursts and a local LCD change each produce one report")

      main { sent.clear() }
      apply(JSONObject().put("mode", "wheel").put("steering", "drag").put("wheel-turn", "180").put("smoothing", "3").put("dead-zone", "0.08"))
      waitReport(); check(rows().keys.containsAll(listOf("steering", "wheel-turn", "smoothing", "dead-zone")))
      check("layout" !in rows() && "triggers" !in rows() && "flying" !in rows())
      main { check(menu() == null && (field(activity, "surface") as WheelSurface).isShown) }
      main { sent.clear() }
      apply(JSONObject().put("mode", "flight").put("flying", "drag").put("pitch", "inverted").put("sensitivity", "25").put("smoothing", "1"))
      waitReport(); check(rows().keys.containsAll(listOf("flying", "pitch", "sensitivity", "smoothing")))
      check("wheel-turn" !in rows() && "dead-zone" !in rows() && "steering" !in rows())
      main { val m = field(activity, "motionSettings") as MotionSettings; check(!m.tiltFlight && m.invertPitch && m.flightRange == 25.0 && m.smoothing == 1); check(menu() == null && (field(activity, "surface") as FlightSurface).isShown) }
      checks.add("Mode changes show wheel/flight immediately, expose only their menu rows and apply turn/dead-zone/steering/flying/pitch/sensitivity/smoothing")

      apply(JSONObject().put("mode", "gamepad").put("labels", "auto"))
      val swap = JSONObject().put("kind", "gamepad").put("completeControls", true).put("labels", "standard").put("faceLabels",
        JSONObject().put("face.south", "B").put("face.east", "A").put("face.west", "X").put("face.north", "Y"))
      render(swap)
      main { check(pad().faceLabels == listOf("B", "A", "X", "Y")) }
      check(faceNames()["face.south"] == "Button B") { "Wrong accessible labels: ${faceNames()}" }
      capture("settings-face-swap")
      apply(JSONObject().put("labels", "standard")); check(faceNames()["face.south"] == "Button A")
      main { check(pad().faceLabels == null) }; capture("settings-face-manual")
      apply(JSONObject().put("labels", "auto")); swap.getJSONObject("faceLabels").put("face.south", "A1"); render(swap)
      check(faceNames()["face.south"] == "Button A1"); capture("settings-face-two-letters")
      apply(JSONObject().put("mode", "wheel")); main { check((field(activity, "surface") as WheelSurface).letter(0) == "A1") }
      apply(JSONObject().put("mode", "gamepad")); render(JSONObject().put("kind", "gamepad").put("labels", "standard"))
      main { check(pad().faceLabels == null) }; check(faceNames()["face.south"] == "Button A")
      checks.add("Swap A/B updates cached pad artwork and accessibility; manual letters win; two-character labels and wheel mirroring work; later views clear overrides")

      main { session().suspend(); sent.clear() }; attach()
      apply(JSONObject().put("effects", "on")); SystemClock.sleep(140); check(reports().isEmpty())
      welcome(1); check(reports().size == 1)
      main { sent.clear() }; welcome(); apply(JSONObject().put("effects", "on")); SystemClock.sleep(140)
      check(reports().isEmpty() && rows().getValue("effects").getString("value") == "off")
      welcome(1); main { sent.clear(); session().settingsChanged(); session().close() }; SystemClock.sleep(140); check(reports().isEmpty())
      checks.add("Reconnect re-reports settings; capability resets on suspend/new welcome; close cancels queued reports")
      main { activity.finish() }; test.waitForIdleSync(); launch()
      check(rows().getValue("layout").getString("value") == "full" && rows().getValue("effects").getString("value") == "off")
      check(rows().getValue("button-sound").getString("value") == "off")
      checks.add("A new activity restores settings changed remotely and from the LCD")
      return checks
    } finally { main { activity.finish() }; test.waitForIdleSync() }
  }
}
