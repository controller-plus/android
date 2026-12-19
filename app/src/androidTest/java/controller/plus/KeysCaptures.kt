package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream

/**
 * Pictures of the keys Kaan asked for on 18 Dec 2026, in the running app with a remembered
 * computer: the gamepad's home and menu in classic letters (B at the bottom) and in shapes, the
 * wheel's and the flight stick's homes, the Remote's home and its upright menu, and the menu in
 * Neon. SCAN QR's light is caught at its brightest. Beside the pictures, regions.json gives where
 * the centre keys, the menu's two keys and the LCD's key lines are, in screen pixels, for crops.
 * Only for a disposable emulator: it replaces the app's settings and remembered computers.
 * Pictures go to files/keys.
 */
class KeysCaptures : Instrumentation() {
  private var activity: MainActivity? = null
  private lateinit var folder: File
  private val notes = mutableListOf<String>()
  private val regions = JSONObject()
  /** `-e only full` takes only the two-sticks pad's home and menu. */
  private var only = ""
  override fun onCreate(args: Bundle?) { super.onCreate(args); only = args?.getString("only").orEmpty(); start() }
  private fun <T> main(work: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(work) }; return r!!.getOrThrow() }
  private fun field(name: String) = activity!!.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity)
  private fun call(name: String, vararg args: Any?) = activity!!.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(activity, *args)
  private fun pad() = field("pad") as ControllerPad
  private fun lcd() = activity!!.javaClass.getDeclaredMethod("getLcd").apply { isAccessible = true }.invoke(activity) as LCDScreen
  private fun shell(cmd: String) = uiAutomation.executeShellCommand(cmd).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }.trim()
  private fun await(label: String, ready: () -> Boolean) { val end = SystemClock.uptimeMillis() + 15000; while (SystemClock.uptimeMillis() < end) { if (ready()) return; SystemClock.sleep(60) }; error("Timed out: $label") }
  private fun settle() { waitForIdleSync(); SystemClock.sleep(600); waitForIdleSync() }
  private fun capture(name: String, where: JSONObject) {
    settle()
    val b = uiAutomation.takeScreenshot() ?: error("No screenshot")
    File(folder, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; b.recycle()
    regions.put(name, where)
  }
  private fun finishActivity() { activity?.let { a -> main { a.finish() }; await("destroy") { main { a.isDestroyed } } }; activity = null }

  private fun launch(mode: String, labels: String, portrait: Boolean, skin: String? = null, style: String? = null) {
    finishActivity()
    main {
      for (file in listOf("modes", "controller", "press-feedback", "remote")) targetContext.getSharedPreferences(file, 0).edit().clear().commit()
      style?.let { targetContext.getSharedPreferences("controller", 0).edit().putString("controller.layout", it).commit() }
      targetContext.getSharedPreferences(MainActivity::class.java.name, 0).edit().clear().putString("name", "Alex").putString("controller-labels", labels).commit()
      ControllerMode.save(targetContext, ControllerMode.from(mode)); PressFeedback.get(targetContext).sound = PressFeedback.Sound.OFF
    }
    val intent = Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode", mode)
    skin?.let { intent.putExtra("skin", it) }
    activity = startActivitySync(intent) as MainActivity
    shell("wm user-rotation lock ${if (portrait) 0 else 1}")
    main { activity!!.requestedOrientation = if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
    await("window") { main { val root = field("root") as View; activity!!.hasWindowFocus() && root.width > 0 && (root.height > root.width) == portrait } }
    // The scan light at its brightest: it breathes from 0.3 to 1 and back over 2.2 seconds.
    main { activity!!.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE); pad().captureTime = 1100; (field("surface") as? DrawnSurface)?.captureTime = 1100 }
    settle()
  }

  /** A design-space box on the gamepad, in screen pixels. */
  private fun onScreen(p: ControllerPad, box: RectF): JSONArray {
    val xy = IntArray(2); p.getLocationOnScreen(xy); val r = p.drawnRect; val k = r.width() / p.layout.width
    return JSONArray(listOf(xy[0] + r.left + box.left * k, xy[1] + r.top + box.top * k, xy[0] + r.left + box.right * k, xy[1] + r.top + box.bottom * k).map { it.toDouble() })
  }
  /** Where the glass drew its key lines (words with key pictures), in screen pixels. */
  private fun keyLines(screen: LCDScreen): JSONObject {
    val xy = IntArray(2); screen.getLocationOnScreen(xy)
    fun box(r: RectF) = JSONArray(listOf(xy[0] + r.left, xy[1] + r.top, xy[0] + r.right, xy[1] + r.bottom).map { it.toDouble() })
    val out = JSONObject()
    for (ink in screen.drawnInk) if (screen.drawnKeys.any { (_, r) -> r.centerY() in ink.slot.top..ink.slot.bottom })
      out.put(ink.text, JSONObject().put("ink", box(ink.bounds)).put("slot", box(ink.slot)))
    out.put("keys", JSONArray(screen.drawnKeys.map { (key, r) -> JSONObject().put("key", key.token).put("cap", "#%06x".format(key.cap and 0xffffff)).put("box", box(r)) }))
    return out
  }

  private fun home(name: String) {
    val where = main {
      val p = pad(); val l = p.layout
      val keys = RectF(l.select.x - 60, l.menu.y - l.menuRadius - 10, l.start.x + 60, l.select.y + l.pillThickness / 2 + l.nameGap + 14)
      JSONObject().put("centre-keys", onScreen(p, keys)).put("lcd", keyLines(lcd()))
    }
    capture(name, where)
    main { notes.add("$name: LCD says '${lcd().contentDescription}'; key lines ${lcd().drawnInk.filter { it.text.contains("PLAY ON") }.map { it.text }}") }
  }
  private fun surfaceHome(name: String) {
    val where = main { JSONObject().put("lcd", keyLines(lcd())) }
    capture(name, where)
    main { notes.add("$name: LCD says '${lcd().contentDescription}'; key lines ${lcd().drawnInk.filter { it.text.contains("PLAY ON") }.map { it.text }}") }
  }
  private fun menu(name: String) {
    main { call("options") }
    await("menu") { main { field("settingsMenu") != null && pad().console } }
    main { pad().captureTime = 1100 }
    val where = main {
      val p = pad(); val l = p.layout; val r = l.faceButtonRadius * 1.35f
      val keys = l.facePositions.filterNotNull().fold(RectF()) { box, c -> box.apply { if (isEmpty) set(c.x - r, c.y - r, c.x + r, c.y + r) else union(RectF(c.x - r, c.y - r, c.x + r, c.y + r)) } }
      JSONObject().put("face-keys", onScreen(p, keys)).put("lcd", keyLines(p.screen))
    }
    capture(name, where)
    main { notes.add("$name: face keys ${(0..3).mapNotNull { pad().menuIcon(it)?.title }}; foot ${pad().screen.drawnInk.lastOrNull()?.text}") }
    main { call("closeSettings") }; settle()
  }

  override fun onStart() {
    val result = Bundle(); var code = Activity.RESULT_CANCELED
    try {
      folder = File(targetContext.filesDir, "keys").apply { if (only.isEmpty()) deleteRecursively(); mkdirs() }
      shell("settings put secure immersive_mode_confirmations confirmed")
      val computers = ComputerStore(targetContext)
      main {
        computers.all().forEach { computers.remove(it.id) }
        computers.save(RememberedComputer("keys-capture", "Studio Mac", "macOS", "192.168.1.20", 49155, "/ws",
          "67e6c3bf1b24fcd84e70a00f198ee3b3500fe36fe9742291c7dc374adc221ab3", "http://192.168.1.20:49156", System.currentTimeMillis()), "s".repeat(43))
      }
      if (only.isEmpty()) {
        for (labels in listOf("classic", "playstation")) {
          launch("gamepad", labels, false); home("gamepad-home-$labels"); menu("menu-$labels")
        }
        launch("gamepad", "standard", false, skin = "neon"); menu("menu-neon")
        launch("wheel", "playstation", false); surfaceHome("wheel-home-playstation")
        launch("flight", "playstation", false); surfaceHome("flight-home-playstation")
        launch("flight", "classic", false); surfaceHome("flight-home-classic")
        launch("remote", "playstation", true); surfaceHome("remote-home-playstation"); menu("remote-menu-playstation")
      }
      if (only.isEmpty() || only == "full") {
        launch("gamepad", "playstation", false, style = "full"); home("gamepad-home-full-playstation")
        // The same without the light, to measure how far its glow reaches into the name below it.
        main { pad().attract = false }; home("gamepad-home-full-unlit")
      }
      if (only.isEmpty() || only == "disconnect") for (style in listOf("classic", "full")) {
        // SELECT while a computer is connected: the red key that leaves, DISCONNECT printed in red.
        launch("gamepad", "standard", false, style = style)
        main { pad().attract = false; pad().scansOnSelect = false; pad().selectDisconnects = true }
        home("gamepad-disconnect-$style")
      }
      File(folder, if (only.isEmpty()) "regions.json" else "regions-$only.json").writeText(regions.toString(2))
      File(folder, if (only.isEmpty()) "notes.txt" else "notes-$only.txt").writeText(notes.joinToString("\n"))
      result.putString("stream", "\nKEYS: ${regions.length()} pictures in files/keys\n" + notes.joinToString("\n") + "\n")
      code = Activity.RESULT_OK
    } catch (t: Throwable) {
      result.putString("stream", "\nFAIL: ${t.stackTraceToString()}\n" + notes.joinToString("\n") + "\n")
    } finally {
      runCatching { finishActivity() }
      shell("wm user-rotation free")
    }
    finish(code, result)
  }
}
