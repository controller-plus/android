package controller.plus

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream

/**
 * The way to a computer, in the running app: WEBSITE / APP and SHARE in the settings console, and on
 * the scanner while no computer is saved (not with one). WEBSITE / APP opens the page with the picture;
 * its keys and SHARE open exactly the agreed page and share exactly the agreed text (recorded, never
 * launched), counted by surface (nothing with Usage data off). Pictures go to files/desktop-link.
 * Rotation, app settings and analytics are put back.
 */
class DesktopLinkInstrumentation : Instrumentation() {
  private var activity: MainActivity? = null
  private val checks = mutableListOf<String>()
  private val failures = mutableListOf<String>()
  private lateinit var folder: File
  private val intents = mutableListOf<Intent>()
  override fun onCreate(args: Bundle?) { super.onCreate(args); start() }
  private fun <T> main(work: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(work) }; return r!!.getOrThrow() }
  private fun field(name: String) = activity!!.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity)
  private fun call(name: String, vararg args: Any?) = activity!!.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(activity, *args)
  private fun pad() = field("pad") as ControllerPad
  private fun shell(cmd: String) = uiAutomation.executeShellCommand(cmd).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }.trim()
  private fun await(label: String, ready: () -> Boolean) { val end = SystemClock.uptimeMillis() + 15000; while (SystemClock.uptimeMillis() < end) { if (ready()) return; SystemClock.sleep(60) }; error("Timed out: $label") }
  private fun case(name: String, work: () -> Unit) { try { work(); checks.add(name) } catch (t: Throwable) { failures.add("$name: ${t.message ?: t}") } }
  private fun settle() { waitForIdleSync(); SystemClock.sleep(400); waitForIdleSync() }
  private fun capture(name: String) { settle(); val b = uiAutomation.takeScreenshot() ?: error("No screenshot"); File(folder, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; b.recycle() }
  private fun tree(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { tree(v.getChildAt(it)) } else emptyList()
  private fun finishActivity() { activity?.let { a -> main { a.finish() }; await("destroy") { main { a.isDestroyed } } }; activity = null }
  private fun launch(mode: String, portrait: Boolean) {
    finishActivity()
    main {
      for (file in listOf("modes", "controller", "press-feedback", "remote")) targetContext.getSharedPreferences(file, 0).edit().clear().commit()
      targetContext.getSharedPreferences(MainActivity::class.java.name, 0).edit().clear().putString("name", "Alex").commit()
      ControllerMode.save(targetContext, ControllerMode.from(mode)); PressFeedback.get(targetContext).sound = PressFeedback.Sound.OFF
    }
    activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode", mode).putExtra("effects", false)) as MainActivity
    shell("wm user-rotation lock ${if (portrait) 0 else 1}")
    main { activity!!.requestedOrientation = if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
    await("window") { main { val root = field("root") as View; activity!!.hasWindowFocus() && root.width > 0 && (root.height > root.width) == portrait } }
    main { activity!!.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE); call("stopSurfaceMotion"); pad().attract = false }
    settle()
  }
  private fun openSettings() {
    main { if (field("settingsMenu") != null) call("closeSettings") }; settle()
    main { call("options") }
    await("settings console") { main { (field("settingsMenu") as? LCDMenu)?.title == "Menu" && pad().console } }; settle()
  }
  /** A real touch on one of the settings console's link keys. */
  private fun tapKey(website: Boolean) {
    val p = main { val l = pad().layout; val key = (if (website) l.websiteKey else l.shareKey)!!; val r = pad().drawnRect; val k = r.width() / l.width; val xy = IntArray(2); pad().getLocationOnScreen(xy); floatArrayOf(xy[0] + r.left + key.x * k, xy[1] + r.top + key.y * k) }
    val began = SystemClock.uptimeMillis()
    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { val e = MotionEvent.obtain(began, SystemClock.uptimeMillis(), action, p[0], p[1], 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }; sendPointerSync(e); e.recycle(); SystemClock.sleep(60) }
    settle()
  }
  private fun events(): List<JSONObject> = main { (Analytics::class.java.getDeclaredField("queue").apply { isAccessible = true }.get(Analytics) as EventQueue).next().events.map(::JSONObject).filter { it.optString("n").startsWith("desktop_link") } }
  private fun clearEvents() = main { (Analytics::class.java.getDeclaredField("queue").apply { isAccessible = true }.get(Analytics) as EventQueue).clear() }
  /** Usage data on, sending to nowhere on this phone, so the queue keeps every event to read. The app sets its own address when it starts, so this comes after each start. */
  private fun recordEvents(on: Boolean = true) {
    main {
      Analytics::class.java.getDeclaredField("endpoint").apply { isAccessible = true }.set(Analytics, "http://127.0.0.1:48792/events")
      Analytics::class.java.getDeclaredField("install").apply { isAccessible = true }.set(Analytics, "00000000000000000000000000000002")
      Analytics.enabled = on
    }
    clearEvents()
  }
  /** What a screen reader finds, the controller's drawn keys included. */
  private fun spoken(text: String): Boolean {
    fun inside(node: android.view.accessibility.AccessibilityNodeInfo?): Boolean = node != null &&
      (node.contentDescription?.toString() == text || node.text?.toString() == text || (0 until node.childCount).any { inside(node.getChild(it)) })
    return inside(uiAutomation.rootInActiveWindow)
  }
  private fun opened() = intents.any { it.action == Intent.ACTION_VIEW && it.dataString == "https://controller.plus/?ref=app-open" }
  private fun shared() = intents.any { it.action == Intent.ACTION_SEND && it.type == "text/plain" && it.getStringExtra(Intent.EXTRA_TEXT) == "Turn your phone into a gamepad: get the free Controller+ desktop app at https://controller.plus/?ref=app-share" }
  private fun counted(name: String, surface: String) = events().any { it.optString("n") == name && it.optJSONObject("p")?.optString("surface") == surface }

  private fun tapText(text: String) {
    val nodes = uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(text).orEmpty()
    checkNotNull(nodes.firstOrNull()) { "No $text on the screen" }.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK); settle()
  }
  private fun onPage() = main { (field("controllerPanel") as? ControllerPanel)?.let { it.pictured && it.dialog.isShowing } == true }
  /** The page's own keys, from wherever WEBSITE / APP opened it; it is open before and closed after. */
  private fun page(name: String) {
    case("$name: WEBSITE / APP opens the way to a computer and leaves the app alone") { check(onPage()) { "The page is not open" }; check(!opened()); check(!counted("desktop_link_open", "settings")) }
    capture("computer-$name")
    tapText("SEND LINK")
    case("$name: SEND LINK shares exactly the agreed text, counted") { check(shared()) { intents.joinToString() }; check(counted("desktop_link_share", "computer")) { events().toString() } }
    tapText("OPEN ON PHONE")
    case("$name: OPEN ON PHONE opens exactly the agreed page, counted") { check(opened()) { intents.joinToString() }; check(counted("desktop_link_open", "computer")) { events().toString() } }
    tapText("CLOSE")
    case("$name: CLOSE closes it") { check(!onPage()) }
  }

  /** The settings console's WEBSITE / APP opens the page, SHARE shares the link, counted. */
  private fun settings(mode: String, portrait: Boolean, name: String) {
    launch(mode, portrait); openSettings()
    case("$name: the settings console has WEBSITE / APP and SHARE beside Get Pro") {
      val l = main { pad().layout }
      checkNotNull(l.websiteKey) { "No WEBSITE / APP key" }; checkNotNull(l.shareKey) { "No SHARE key" }; checkNotNull(l.proKey) { "No Get Pro key" }
      check(spoken("Website and app") && spoken("Share the app link")) { "Keys not accessible" }
    }
    capture("settings-$name")
    recordEvents(); intents.clear()
    tapKey(true)
    page(name)
    recordEvents(); intents.clear()
    tapKey(false)
    case("$name: SHARE shares exactly the agreed text, counted") { check(shared()) { intents.joinToString { "${it.action} ${it.getStringExtra(Intent.EXTRA_TEXT)}" } }; check(counted("desktop_link_share", "settings")) { events().toString() } }
  }

  private fun scanner() {
    val computers = main { (field("session") as ControllerSession).computers }
    check(main { computers.all().isEmpty() }) { "Start with no saved computer" }
    launch("gamepad", false)
    recordEvents(); intents.clear()
    main { call("openScanner") }
    // Never in a game, no saved computer: the scanner says where a code is.
    await("scanner") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("POINT YOUR PHONE AT THE QR CODE ON THAT PAGE")?.isNotEmpty() == true }
    case("A newcomer reads where the code is, on the glass and beside the keys") {
      check(uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("OPEN CONTROLLER.PLUS ON YOUR COMPUTER")?.isNotEmpty() == true) { "Not on the glass" }
      check(main { DesktopLink.scannerLine() } == "No QR code? See where to find it.") { DesktopLink.scannerLine() }
    }
    case("No saved computer: the scanner shows WEBSITE / APP and SHARE") {
      val root = uiAutomation.rootInActiveWindow
      check(root?.findAccessibilityNodeInfosByText("WEBSITE / APP")?.isNotEmpty() == true && root.findAccessibilityNodeInfosByText("Share the app link")?.isNotEmpty() == true)
    }
    capture("scanner-no-computer")
    fun scanning() = main { (field("scanner") as? QRScanner)?.isShowing == true }
    tapText("WEBSITE / APP"); page("scanner")
    case("The page leads back to the camera, by CLOSE and by SCAN QR") {
      check(scanning() && uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("WEBSITE / APP")?.isNotEmpty() == true) { "Not back on the scanner" }
      tapText("WEBSITE / APP"); check(onPage()); tapText("SCAN QR"); check(!onPage() && scanning())
    }
    recordEvents(); intents.clear(); tapText("Share the app link")
    case("The scanner's SHARE shares the link, counted as the scanner's") { check(shared()) { intents.joinToString() }; check(counted("desktop_link_share", "scanner")) { events().toString() } }
    uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); settle()
    val computer = RememberedComputer("desktop-link-check", "Studio Mac", "macOS", "192.168.1.20", 49155, "/ws", "67e6c3bf1b24fcd84e70a00f198ee3b3500fe36fe9742291c7dc374adc221ab3", "http://192.168.1.20:49156", 0L)
    main { computers.save(computer, "s".repeat(43)); call("refreshBayComputers") }
    try {
      main { call("openScanner") }
      await("scanner") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("POINT THE CAMERA")?.isNotEmpty() == true }
      case("A saved computer: no WEBSITE / APP or SHARE on the scanner") {
        val root = uiAutomation.rootInActiveWindow
        check(root?.findAccessibilityNodeInfosByText("WEBSITE / APP")?.isEmpty() != false && root?.findAccessibilityNodeInfosByText("Share the app link")?.isEmpty() != false)
      }
      capture("scanner-with-computer")
      uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); settle()
    } finally { main { computers.remove(computer.id) } }
  }

  override fun onStart() {
    val result = Bundle(); var code = Activity.RESULT_CANCELED
    val rotation = shell("wm user-rotation"); val accelerometer = shell("settings get system accelerometer_rotation")
    val kept = listOf("modes", "controller", "press-feedback", "remote", MainActivity::class.java.name).associateWith { targetContext.getSharedPreferences(it, 0).all.toMap() }
    val endpoint = Analytics::class.java.getDeclaredField("endpoint").apply { isAccessible = true }
    val install = Analytics::class.java.getDeclaredField("install").apply { isAccessible = true }
    val oldEndpoint = endpoint.get(Analytics); val oldInstall = install.get(Analytics); val wasEnabled = main { Analytics.enabled }
    try {
      folder = File(targetContext.filesDir, "desktop-link").apply { deleteRecursively(); mkdirs() }
      DesktopLink.launcher = { intents.add(it) }
      shell("settings put secure immersive_mode_confirmations confirmed")
      main { endpoint.set(Analytics, "http://127.0.0.1:48792/events"); install.set(Analytics, "00000000000000000000000000000002"); Analytics.enabled = true }
      settings("gamepad", false, "landscape")
      settings("remote", true, "upright")
      scanner()
      // Usage data off: the keys still work, nothing is counted.
      launch("gamepad", false); openSettings(); recordEvents(on = false); intents.clear(); tapKey(true); tapText("OPEN ON PHONE"); tapText("CLOSE"); tapKey(false)
      case("Usage data off: the keys work and nothing is counted") { check(opened() && shared()); check(events().isEmpty()) { events().toString() } }
      result.putBoolean("passed", failures.isEmpty()); if (failures.isEmpty()) code = Activity.RESULT_OK
    } catch (t: Throwable) { failures.add("Stopped: ${t.stackTraceToString().take(1500)}") }
    finally {
      runCatching { finishActivity() }
      DesktopLink.launcher = null
      main { endpoint.set(Analytics, oldEndpoint); install.set(Analytics, oldInstall) }; clearEvents(); main { Analytics.enabled = wasEnabled }
      for ((name, values) in kept) {
        val editor = targetContext.getSharedPreferences(name, 0).edit().clear()
        for ((key, value) in values) when (value) { is String -> editor.putString(key, value); is Boolean -> editor.putBoolean(key, value); is Int -> editor.putInt(key, value); is Long -> editor.putLong(key, value); is Float -> editor.putFloat(key, value); is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet()) }
        editor.commit()
      }
      shell("settings delete secure immersive_mode_confirmations")
      shell("wm user-rotation ${if (Regex("free|lock [0-3]").matches(rotation)) rotation else "free"}"); if (accelerometer != "null") shell("settings put system accelerometer_rotation $accelerometer")
      runCatching { File(folder, "desktop-link-results.json").writeText(JSONObject().put("checks", JSONArray(checks)).put("failures", JSONArray(failures)).toString(2)) }
      result.putString("stream", "\nDESKTOP LINK: ${checks.size} passed, ${failures.size} failed\n" + checks.joinToString("\n") { "PASS $it" } + "\n" + failures.joinToString("\n") { "FAIL $it" } + "\n")
    }
    finish(code, result)
  }
}
