package controller.plus

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inspector.WindowInspector
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * ENTER CODE in the running app (JOIN-CODE-CONTRACT section 4): the scanner's key in its wide and
 * stacked layouts, the code typed on the controller's own keyboard (real taps; the phone's keyboard
 * never opens; 0, 1, I, L, O, S and Z dimmed) and on a hardware keyboard (S as 5, Z as 2), each LCD message from a stub of
 * controller.plus inside this phone, BACK while JOINING, and a found code joining a stub computer
 * exactly as a scanned QR code does: its hello arrives and the gamepad plays. The pairing menu's
 * Enter code opens the same panel. Pictures go to files/join-code; with -e tablet true the same
 * screens are drawn at a tablet's size. Rotation, size, settings and analytics are put back.
 *
 * am instrument -w -r [-e tablet true] debug.controller.plus.test/controller.plus.JoinCodeInstrumentation
 */
class JoinCodeInstrumentation : Instrumentation() {
  private var activity: MainActivity? = null
  private val checks = mutableListOf<String>()
  private val failures = mutableListOf<String>()
  private val notes = JSONObject()
  private lateinit var folder: File
  private var tablet = false
  override fun onCreate(args: Bundle?) { super.onCreate(args); tablet = args?.getString("tablet") == "true"; start() }
  private fun <T> main(work: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(work) }; return r!!.getOrThrow() }
  private fun field(name: String) = activity!!.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity)
  private fun call(name: String, vararg args: Any?) = activity!!.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(activity, *args)
  private fun shell(cmd: String) = uiAutomation.executeShellCommand(cmd).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }.trim()
  private fun await(label: String, ms: Long = 15000, ready: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; while (SystemClock.uptimeMillis() < end) { if (ready()) return; SystemClock.sleep(60) }; error("Timed out: $label") }
  private fun case(name: String, work: () -> Unit) { try { work(); checks.add(name) } catch (t: Throwable) { failures.add("$name: ${t.message ?: t}") } }
  private fun settle(ms: Long = 400) { waitForIdleSync(); SystemClock.sleep(ms); waitForIdleSync() }
  private fun capture(name: String) { val b = uiAutomation.takeScreenshot() ?: error("No screenshot"); File(folder, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; b.recycle() }
  private fun tree(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { tree(v.getChildAt(it)) } else emptyList()
  private fun shown(): List<View> = main { WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow && it.isShown }.flatMap { tree(it) } }
  private fun panel(): JoinCodeConsole? = shown().filterIsInstance<JoinCodeConsole>().firstOrNull()
  private fun scanner(): ScannerConsole? = shown().filterIsInstance<ScannerConsole>().firstOrNull()
  private fun screenRect(v: View) = main { val xy = IntArray(2); v.getLocationOnScreen(xy); Rect(xy[0], xy[1], xy[0] + v.width, xy[1] + v.height) }
  /** A real touch in the middle of [v]. */
  private fun tap(v: View) { val r = screenRect(v); shell("input tap ${r.centerX()} ${r.centerY()}"); settle(250) }
  /** Typed with real taps on the controller's own keys. */
  private fun press(text: String) { val c = panel() ?: error("No code panel"); for (ch in text) tap(main { c.keyboard.keys.first { it.tag == "code-key-$ch" } }) }
  /** Typed on a hardware keyboard (key events, as a Bluetooth or USB keyboard sends them). */
  private fun typeHardware(text: String) { shell("input text $text"); settle(300) }
  /** A long press on DEL clears the cells. */
  private fun clear() { val c = panel() ?: error("No code panel"); main { c.keyboard.keys.last().performLongClick() }; settle(150) }
  private fun imeBounds(): Rect? = uiAutomation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.let { Rect().also { r -> it.getBoundsInScreen(r) } }
  private fun message(): String { val c = panel() ?: error("No code panel"); return main { c.screen.message } }

  /** controller.plus's lookup on 127.0.0.1:49570: one found code, codes that answer 429, 503 or never, and 404 for the rest. */
  private class Lookup(port: Int, private val found: Map<String, String>) {
    private val server = ServerSocket(port, 16, InetAddress.getByName("127.0.0.1"))
    val asked = CopyOnWriteArrayList<String>()
    private val held = CopyOnWriteArrayList<Socket>()
    init { thread(isDaemon = true) { while (!server.isClosed) runCatching { val s = server.accept(); thread(isDaemon = true) { serve(s) } } } }
    private fun serve(s: Socket) = runCatching {
      val reader = s.getInputStream().bufferedReader()
      val first = reader.readLine() ?: return@runCatching
      while (reader.readLine()?.isNotEmpty() == true) {}
      val code = first.split(' ').getOrNull(1)?.removePrefix("/api/join-codes/") ?: ""
      asked.add(code)
      if (code == "HANG22") { held.add(s); return@runCatching }
      val (status, body) = when (code) {
        in found -> 200 to JSONObject().put("link", found.getValue(code)).toString()
        "MANY22" -> 429 to "{\"error\":\"rate_limited\"}"
        "BRKN22" -> 503 to "{\"error\":\"unavailable\"}"
        else -> 404 to "{\"error\":\"not_found\"}"
      }
      val bytes = body.toByteArray()
      s.getOutputStream().apply {
        write("HTTP/1.1 $status X\r\nContent-Type: application/json; charset=utf-8\r\nCache-Control: no-store\r\nAccess-Control-Allow-Origin: *\r\n${if (status == 429) "Retry-After: 60\r\n" else ""}Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
        write(bytes); flush()
      }
      s.close()
    }
    fun close() { runCatching { server.close() }; held.forEach { runCatching { it.close() } } }
  }

  /** A computer on 127.0.0.1:49571: it records each hello, welcomes the phone and shows the gamepad. */
  private class Computer(port: Int) {
    private val server = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
    val hellos = CopyOnWriteArrayList<JSONObject>()
    init { thread(isDaemon = true) { while (!server.isClosed) runCatching { val s = server.accept(); thread(isDaemon = true) { serve(s) } } } }
    private fun write(s: Socket, payload: ByteArray) = synchronized(s) {
      val out = s.getOutputStream(); out.write(0x81)
      if (payload.size < 126) out.write(payload.size) else { out.write(126); out.write(payload.size shr 8); out.write(payload.size and 255) }
      out.write(payload); out.flush()
    }
    private fun serve(s: Socket) = runCatching {
      s.use {
        val input = s.getInputStream(); val header = StringBuilder()
        while (!header.endsWith("\r\n\r\n")) { val b = input.read(); if (b < 0) return@use; header.append(b.toChar()); check(header.length < 16384) }
        val key = header.lines().first { it.startsWith("Sec-WebSocket-Key:", true) }.substringAfter(':').trim()
        val accept = android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()), android.util.Base64.NO_WRAP)
        s.getOutputStream().write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
        fun bytes(n: Int) = ByteArray(n).also { a -> var o = 0; while (o < n) { val c = input.read(a, o, n - o); check(c > 0); o += c } }
        while (!s.isClosed) {
          val first = input.read(); if (first < 0) break; val second = input.read(); if (second < 0) break
          var length = second and 127
          if (length == 126) length = (input.read() shl 8) or input.read()
          check(length in 0..65535)
          val mask = if (second and 128 != 0) bytes(4) else null; val payload = bytes(length)
          if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
          if (first and 15 == 8) break
          if (first and 15 != 1) continue
          val f = runCatching { JSONObject(String(payload)) }.getOrNull() ?: continue
          if (f.optString("type") != "hello") continue
          hellos.add(f)
          write(s, JSONObject().put("v", 1).put("type", "welcome").put("playerId", "p1").put("connection", JSONObject().put("route", "local")).toString().toByteArray())
          write(s, JSONObject().put("v", 1).put("type", "view").put("view", JSONObject().put("kind", "gamepad")).toString().toByteArray())
        }
      }
    }
    fun close() = runCatching { server.close() }
  }

  private val analytics = Analytics::class.java
  private fun queue() = analytics.getDeclaredField("queue").apply { isAccessible = true }.get(Analytics) as EventQueue
  private fun events(): List<JSONObject> = main { queue().next().events.map(::JSONObject) }
  /** Usage data on, sending to nowhere on this phone (nothing listens on 49578), so the queue keeps every event to read. */
  private fun recordEvents() = main {
    analytics.getDeclaredField("endpoint").apply { isAccessible = true }.set(Analytics, "http://127.0.0.1:49578/events")
    analytics.getDeclaredField("install").apply { isAccessible = true }.set(Analytics, "00000000000000000000000000000007")
    Analytics.enabled = true; queue().clear()
  }

  private fun finishActivity() { activity?.let { a -> main { a.finish() }; await("destroy") { main { a.isDestroyed } } }; activity = null }
  private fun launch(mode: String, portrait: Boolean, computer: RememberedComputer? = null) {
    finishActivity()
    main {
      for (file in listOf("modes", "controller", "press-feedback", "remote")) targetContext.getSharedPreferences(file, 0).edit().clear().commit()
      targetContext.getSharedPreferences(MainActivity::class.java.name, 0).edit().clear().putString("name", "Alex").putInt("birth.year", 1990).putBoolean(Newcomer.KEY, true).commit()  // an adult: no age question before the join (1.20.0)
      ControllerMode.save(targetContext, ControllerMode.from(mode)); PressFeedback.get(targetContext).sound = PressFeedback.Sound.OFF
    }
    activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode", mode).putExtra("effects", false)) as MainActivity
    shell("wm user-rotation lock ${if (portrait) 0 else 1}")
    main { activity!!.requestedOrientation = if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
    await("window") { main { val root = field("root") as View; activity!!.hasWindowFocus() && root.width > 0 && (root.height > root.width) == portrait } }
    main { activity!!.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE); call("stopSurfaceMotion"); (field("pad") as ControllerPad).attract = false }
    val computers = main { (field("session") as ControllerSession).computers }
    main { computers.all().forEach { computers.remove(it.id) }; computer?.let { computers.save(it, "s".repeat(43)) } }
    JoinCode.origin = "http://127.0.0.1:49570"
    recordEvents()
    settle()
  }
  private fun openScanner() {
    main { call("openScanner") }
    await("scanner") { scanner()?.code != null }
    settle(900)
  }
  private fun enterCode(label: String) {
    tap(scanner()!!.code!!)
    await("code panel") { panel() != null }
    keyboardClear(label)
  }
  /** The controller's keyboard is on the panel, apart from the screen and JOIN; the phone's own keyboard never opened. */
  private fun keyboardClear(label: String) {
    settle(500)
    val c = panel()!!
    check(imeBounds() == null) { "$label: the phone's keyboard opened" }
    val keys = screenRect(c.keyboard); val screen = screenRect(c.screen); val join = screenRect(c.join); val back = screenRect(c.back)
    val display = main { val m = android.util.DisplayMetrics(); @Suppress("DEPRECATION") activity!!.windowManager.defaultDisplay.getRealMetrics(m); Rect(0, 0, m.widthPixels, m.heightPixels) }
    notes.put(label, JSONObject().put("keyboard", keys.flattenToString()).put("screen", screen.flattenToString()).put("join", join.flattenToString()).put("back", back.flattenToString()).put("display", display.flattenToString()))
    for ((name, r) in listOf("screen" to screen, "JOIN" to join, "BACK" to back)) check(!Rect.intersects(keys, r)) { "$label: the keyboard overlaps the $name" }
    for ((name, r) in listOf("keyboard" to keys, "screen" to screen, "JOIN" to join, "BACK" to back)) check(display.contains(r)) { "$label: the $name runs off the screen: $r" }
  }
  /** Types [code] fresh, presses JOIN and waits for the LCD's answer. */
  private fun ask(code: String, wait: Long = 8000): String {
    clear(); press(code)
    val c = panel()!!
    await("$code typed") { main { c.screen.code == code && c.join.isEnabled } }
    tap(c.join)
    await("$code answered", wait) { main { c.screen.message != JoinCode.Message.CHECKING } }
    settle(500)
    return message()
  }

  private fun scannerAndCode(portrait: Boolean, tag: String, lookup: Lookup, computer: Computer) {
    val layout = if (portrait) "stacked" else "wide"
    val saved = RememberedComputer("join-code-check", "Studio Mac", "macOS", "192.168.1.20", 49155, "/ws", "67e6c3bf1b24fcd84e70a00f198ee3b3500fe36fe9742291c7dc374adc221ab3", "http://192.168.1.20:49156", 0L)
    case("$tag: the scanner shows ENTER CODE and REPORT A PROBLEM, apart, with a saved computer") {
      launch(if (portrait) "remote" else "gamepad", portrait, saved)
      openScanner()
      val s = scanner()!!
      check(s.desktop == null) { "WEBSITE / APP shows with a saved computer" }
      check(main { s.code!!.isShown && s.code!!.text == "ENTER CODE" })
      capture("scanner-$layout-$tag-saved-computer")
    }
    case("$tag: without a computer the scanner keeps WEBSITE / APP and SHARE, ENTER CODE beside REPORT A PROBLEM") {
      launch(if (portrait) "remote" else "gamepad", portrait)
      openScanner()
      val s = scanner()!!
      check(s.desktop != null && s.share != null)
      val code = screenRect(s.code!!); val site = screenRect(s.desktop!!)
      check(!Rect.intersects(code, site)) { "ENTER CODE overlaps WEBSITE / APP" }
      capture("scanner-$layout-$tag")
    }
    case("$tag: ENTER CODE opens six empty cells over the controller's own keyboard, which covers neither the screen nor JOIN") {
      enterCode("$tag empty")
      val c = panel()!!
      check(message() == JoinCode.Message.PROMPT) { message() }
      check(main { c.screen.code.isEmpty() && !c.join.isEnabled })
      check(main { c.keyboard.keys.filter { !it.isEnabled }.map { it.text.toString() }.sorted() } == listOf("0", "1", "I", "L", "O", "S", "Z")) { "dimmed keys" }
      capture("code-empty-$layout-$tag")
    }
    case("$tag: the keys type capitals; the dimmed 0, 1, I, L, O, S and Z do nothing; JOIN lights at six") {
      press("HJ5")
      val c = panel()!!
      check(main { c.screen.code } == "HJ5") { main { c.screen.code } }
      check(main { !c.join.isEnabled })
      capture("code-half-$layout-$tag")
      for (ch in JoinCode.DIMMED) tap(main { c.keyboard.keys.first { it.tag == "code-key-$ch" } })
      check(main { c.screen.code } == "HJ5") { "a dimmed key typed: ${main { c.screen.code }}" }
      press("9B2")
      check(main { c.screen.code } == "HJ59B2") { main { c.screen.code } }
      check(main { c.join.isEnabled })
      keyboardClear("$tag full code")
      capture("code-full-$layout-$tag")
    }
    case("$tag: a hardware keyboard types too, in capitals, dashes ignored, its S as 5 and its Z as 2") {
      clear(); typeHardware("hj-s9bz")
      val c = panel()!!
      check(main { c.screen.code } == "HJ59B2") { main { c.screen.code } }
    }
    case("$tag: a code with 0, 1, I, L or O is never sent and is not found at once") {
      clear(); typeHardware("hj59bo")
      val c = panel()!!
      check(main { c.screen.code } == "HJ59BO") { main { c.screen.code } }
      val before = lookup.asked.size
      tap(c.join)
      await("answered") { main { c.screen.message } == JoinCode.Message.NOT_FOUND }
      check(lookup.asked.size == before) { "the code was sent" }
    }
    case("$tag: a code controller.plus does not know") {
      check(ask("KX7QM4") == JoinCode.Message.NOT_FOUND) { message() }
      capture("code-not-found-$layout-$tag")
    }
    case("$tag: too many tries") {
      check(ask("MANY22") == JoinCode.Message.LIMITED) { message() }
      capture("code-limited-$layout-$tag")
    }
    case("$tag: no connection") {
      JoinCode.origin = "http://127.0.0.1:49579"
      try { check(ask("HJ59B2") == JoinCode.Message.OFFLINE) { message() } } finally { JoinCode.origin = "http://127.0.0.1:49570" }
      capture("code-offline-$layout-$tag")
    }
    case("$tag: a server error") {
      check(ask("BRKN22") == JoinCode.Message.UNAVAILABLE) { message() }
      capture("code-unavailable-$layout-$tag")
    }
    if (!portrait) case("$tag: no answer within five seconds says no internet") {
      val began = SystemClock.uptimeMillis()
      check(ask("HANG22", 12000) == JoinCode.Message.OFFLINE) { message() }
      val took = SystemClock.uptimeMillis() - began
      notes.put("timeoutMs", took)
      check(took in 4500..9000) { "took $took ms" }
    }
    case("$tag: BACK goes back to the scanner, which reads again") {
      tap(panel()!!.back)
      await("scanner again") { panel() == null && scanner() != null }
      settle()
      val s = scanner() ?: error("No scanner")
      check(main { s.isShown })
    }
    case("$tag: BACK while JOINING cancels the join") {
      computer.hellos.clear()
      enterCode("$tag cancel")
      clear(); press("HJ59B2")
      val c = panel()!!
      tap(c.join)
      await("lit") { main { c.screen.lit } }
      // At once: JOINING shows for less than half a second.
      check(main { c.screen.lit.also { if (it) c.back.performClick() } }) { "joined before BACK" }
      await("back at the scanner") { panel() == null && scanner() != null }
      SystemClock.sleep(1500)
      check(computer.hellos.isEmpty()) { "joined after BACK" }
      check(main { (field("session") as ControllerSession).connectionState } == ControllerSession.ConnectionState.STOPPED) { "the session started" }
    }
    case("$tag: a found code joins the computer exactly as a scanned QR code does") {
      computer.hellos.clear()
      enterCode("$tag join")
      clear(); press("HJ59B2")
      val c = panel()!!
      tap(c.join)
      await("lit") { main { c.screen.lit } }
      capture("code-joining-$layout-$tag")
      check(main { c.screen.message } == "COMPUTER FOUND. JOINING…") { main { c.screen.message } }
      await("computer got the hello") { computer.hellos.isNotEmpty() }
      await("panel and scanner closed") { panel() == null && scanner() == null }
      val hello = computer.hellos.first()
      check(hello.optString("room") == "ABCD2345" || hello.toString().contains("ABCD2345")) { "hello for another room: $hello" }
      await("playing") { main { (field("session") as ControllerSession).connectionState == ControllerSession.ConnectionState.READY } }
      settle(900)
      capture("joined-$layout-$tag")
      val names = events().map { it.optString("n") to (it.optJSONObject("p")?.optString("result") ?: "") }
      notes.put("events-$tag", JSONArray(events().map { it.toString() }))
      check(names.filter { it.first == "join_code" }.map { it.second } == listOf("miss", "miss", "limited", "ok", "ok")) { "join_code events: $names" }
      check(names.none { it.first == "qr_scan" }) { "a typed code counted as a QR scan: $names" }
      check(events().none { it.toString().contains("HJ59B2") || it.toString().contains("KX7QM4") }) { "a code in usage data" }
      check(lookup.asked.contains("HJ59B2"))
      main { (field("session") as ControllerSession).close() }
    }
  }

  private fun pairingMenu(tag: String, portrait: Boolean) {
    case("$tag: the home says SCAN QR CODE; the menu offers Enter code under Scan QR code, and it opens the same panel") {
      launch(if (portrait) "remote" else "gamepad", portrait)
      settle(700)
      // The home's words are on whichever controller shows: the gamepad's LCD, or the Remote's.
      val screen = main { call("getLcd") as LCDScreen }
      check(main { screen.prompt?.title } == "Scan QR code") { "No home words: ${main { screen.prompt?.title }}" }
      capture("pairing-home-${if (portrait) "upright" else "wide"}-$tag")
      main { call("options") }
      val menu = main { field("settingsMenu") as LCDMenu? } ?: error("No menu")
      check(main { menu.rows.map { it.title } }.take(2) == listOf("Scan QR code", "Enter code")) { main { menu.rows.map { it.title } }.toString() }
      main { menu.cursor = 1; call("getLcd").let { (it as LCDScreen).invalidate() } }
      settle(400)
      capture("pairing-menu-${if (portrait) "upright" else "wide"}-$tag")
      main { (call("getLcd") as LCDScreen).confirm() }
      await("code panel") { panel() != null }
      keyboardClear("$tag from the menu")
      capture("code-from-menu-${if (portrait) "upright" else "wide"}-$tag")
      tap(panel()!!.back)
      await("closed") { panel() == null }
      // BACK goes one step back: to the menu, on its Enter code row.
      await("menu again on Enter code") { main { (field("settingsMenu") as LCDMenu?)?.let { it.rows.getOrNull(it.cursor)?.title } } == "Enter code" }
      capture("code-back-to-menu-${if (portrait) "upright" else "wide"}-$tag")
      main { call("options") }
      await("menu closed") { main { field("settingsMenu") } == null }
    }
  }

  override fun onStart() {
    val result = Bundle(); var code = Activity.RESULT_CANCELED
    val rotation = shell("wm user-rotation"); val accelerometer = shell("settings get system accelerometer_rotation")
    val kept = listOf("modes", "controller", "press-feedback", "remote", MainActivity::class.java.name).associateWith { targetContext.getSharedPreferences(it, 0).all.toMap() }
    val endpoint = analytics.getDeclaredField("endpoint").apply { isAccessible = true }
    val install = analytics.getDeclaredField("install").apply { isAccessible = true }
    val oldEndpoint = endpoint.get(Analytics); val oldInstall = install.get(Analytics); val wasEnabled = main { Analytics.enabled }
    val link = "http://127.0.0.1:49571/#v=1&room=ABCD2345&token=" + "t".repeat(32)
    val lookup = Lookup(49570, mapOf("HJ59B2" to link))
    val computer = Computer(49571)
    try {
      folder = File(targetContext.filesDir, "join-code").apply { deleteRecursively(); mkdirs() }
      uiAutomation.serviceInfo = uiAutomation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
      shell("settings put secure immersive_mode_confirmations confirmed")
      shell("pm grant ${targetContext.packageName} android.permission.CAMERA")
      if (tablet) {
        shell("wm size 1600x2560"); shell("wm density 320")
        SystemClock.sleep(1500)
        scannerAndCode(false, "tablet", lookup, computer)
        scannerAndCode(true, "tablet", lookup, computer)
      } else {
        scannerAndCode(false, "phone", lookup, computer)
        scannerAndCode(true, "phone", lookup, computer)
        pairingMenu("phone", false)
        pairingMenu("phone", true)
      }
      result.putBoolean("passed", failures.isEmpty()); if (failures.isEmpty()) code = Activity.RESULT_OK
    } catch (t: Throwable) { failures.add("Stopped: ${t.stackTraceToString().take(1500)}") }
    finally {
      runCatching { finishActivity() }
      lookup.close(); computer.close()
      JoinCode.origin = JoinCode.ORIGIN
      if (tablet) { shell("wm size reset"); shell("wm density reset") }
      main { endpoint.set(Analytics, oldEndpoint); install.set(Analytics, oldInstall); queue().clear(); Analytics.enabled = wasEnabled }
      for ((name, values) in kept) {
        val editor = targetContext.getSharedPreferences(name, 0).edit().clear()
        for ((key, value) in values) when (value) { is String -> editor.putString(key, value); is Boolean -> editor.putBoolean(key, value); is Int -> editor.putInt(key, value); is Long -> editor.putLong(key, value); is Float -> editor.putFloat(key, value); is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet()) }
        editor.commit()
      }
      shell("settings delete secure immersive_mode_confirmations")
      shell("wm user-rotation ${if (Regex("free|lock [0-3]").matches(rotation)) rotation else "free"}"); if (accelerometer != "null") shell("settings put system accelerometer_rotation $accelerometer")
      runCatching { File(folder, "join-code-results${if (tablet) "-tablet" else ""}.json").writeText(JSONObject().put("checks", JSONArray(checks)).put("failures", JSONArray(failures)).put("notes", notes).toString(2)) }
      result.putString("stream", "\nJOIN CODE${if (tablet) " (tablet)" else ""}: ${checks.size} passed, ${failures.size} failed\n" + checks.joinToString("\n") { "PASS $it" } + "\n" + failures.joinToString("\n") { "FAIL $it" } + "\n")
    }
    finish(code, result)
  }
}
