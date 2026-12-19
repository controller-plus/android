package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Configure as testInstrumentationRunner for the local direct-upgrade fixture. */
class DirectUpgradeInstrumentation : Instrumentation() {
  private var base = "http://10.0.2.2:49803"
  private var activity: MainActivity? = null
  private val checks = mutableListOf<String>()
  private val observed = mutableListOf<String>()
  override fun onCreate(arguments: Bundle?) {
    super.onCreate(arguments)
    arguments?.getString("fixture")?.let { base = it.trimEnd('/') }
    start()
  }
  private fun fixture(path: String, status: Int = 200): JSONObject {
    val connection = URL("$base/$path").openConnection() as HttpURLConnection
    connection.connectTimeout = 5000; connection.readTimeout = 5000
    check(connection.responseCode == status) { "$path: ${connection.responseCode}" }
    return JSONObject((if (status < 400) connection.inputStream else connection.errorStream).bufferedReader().use { it.readText() }).also { connection.disconnect() }
  }
  private fun <T> main(work: () -> T): T {
    var value: T? = null
    runOnMainSync { value = work() }
    @Suppress("UNCHECKED_CAST") return value as T
  }
  private fun field(name: String): Any = activity!!.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity!!)!!
  private fun session() = field("session") as ControllerSession
  private fun pad() = field("pad") as ControllerPad
  private fun player(): JSONObject? = fixture("state").getJSONArray("players").let { players ->
    (0 until players.length()).map { players.getJSONObject(it) }.firstOrNull { it.optBoolean("connected") }
  }
  private fun awaitPlayer(remote: Boolean, timeout: Long = 20000): JSONObject {
    val end = SystemClock.uptimeMillis() + timeout
    while (SystemClock.uptimeMillis() < end) {
      val player = player()
      if (player != null && player.optBoolean("remote") == remote && player.optBoolean("pairing") &&
        (remote || !player.optBoolean("handoff"))) return player
      SystemClock.sleep(80)
    }
    error("Expected a paired ${if (remote) "relay" else "direct"} phone")
  }
  private fun launch(join: String, staleAddress: Boolean = false) {
    activity?.let { main { session().close(); it.finish() }; waitForIdleSync() }
    main { targetContext.getSharedPreferences("controller.plus.MainActivity", 0).edit().putString("name", "Direct Upgrade").commit() }
    activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("join", join).putExtra("screen", "gamepad").putExtra("mode", "gamepad")
      .putExtra("layout", "classic").putExtra("effects", false)) as MainActivity
    val end = SystemClock.uptimeMillis() + 15000
    while (SystemClock.uptimeMillis() < end) {
      uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Got it")?.firstOrNull { it.packageName?.toString() == "com.android.systemui" }?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
      if (main { activity!!.hasWindowFocus() && pad().width > pad().height && pad().height > 0 }) {
        if (staleAddress) main {
          val session = session()
          val saved = session.computers.all().first().copy(port = 49809)
          session.computers.save(saved, null)
          session.connect(saved, "Direct Upgrade")
        }
        return
      }
      SystemClock.sleep(100)
    }
    error("Controller did not lay out")
  }
  private fun observe() = main {
    observed.clear()
    val session = session()
    val oldReady = session.onReady; session.onReady = { ready -> if (!ready) observed.add("ready:false"); oldReady(ready) }
    val oldStatus = session.onStatus; session.onStatus = { status -> observed.add("status:$status"); oldStatus(status) }
    val oldIndicator = session.onIndicator; session.onIndicator = { indicator -> observed.add("light:${indicator.light}"); oldIndicator(indicator) }
  }
  private fun dismissImmersiveTip() {
    // The system's first-use full-screen tip can appear after the Activity gains focus.
    for (i in 0 until 10) {
      val roots = uiAutomation.windows.mapNotNull { it.root } + listOfNotNull(uiAutomation.rootInActiveWindow)
      val button = roots.flatMap { it.findAccessibilityNodeInfosByText("Got it") }.firstOrNull {
        it.packageName?.toString() == "com.android.systemui" && it.text?.toString() == "Got it"
      }
      if (button != null) {
        check(button.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
        SystemClock.sleep(200)
      } else return
    }
    error("System full-screen tip did not dismiss")
  }
  private fun awaitHeld() {
    val end = SystemClock.uptimeMillis() + 5000
    while (SystemClock.uptimeMillis() < end) {
      if (player()?.getJSONArray("buttons")?.let { a -> (0 until a.length()).any { a.getDouble(it) > 0.0 } } == true) return
      SystemClock.sleep(50)
    }
    error("The desktop never received the held touch")
  }
  private fun assertQuiet() = main {
    check(observed.none { it == "ready:false" || it.startsWith("status:Reconnecting") || it in listOf("light:BUSY", "light:LOST", "light:OFF") }) { observed.toString() }
    check(pad().light == ControllerPad.Light.CONNECTED) { "LCD light: ${pad().light}" }
  }
  private fun capture(name: String) {
    waitForIdleSync()
    dismissImmersiveTip()
    uiAutomation.takeScreenshot()?.let { image ->
      File(targetContext.filesDir, "direct-upgrade-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
      image.recycle()
    }
  }
  private fun touch(down: Boolean, started: Long, x: Float, y: Float) {
    val event = MotionEvent.obtain(started, SystemClock.uptimeMillis(), if (down) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_UP, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
    sendPointerSync(event); event.recycle()
  }
  override fun onStart() {
    val result = Bundle()
    try {
      uiAutomation.serviceInfo = uiAutomation.serviceInfo.apply {
        flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
      }
      fixture("unblock")
      val join = fixture("config").getString("join")
      check(!join.contains("key=")) { "Exercise a leaf-only QR" }
      launch(join)
      val seat = awaitPlayer(false).getString("id")
      check(main { session().computers.all().first().keyPin != null }) { "Pinned direct welcome did not migrate the leaf-only pairing" }
      capture("initial-pairing")
      fixture("stage?name=first-session-relay-recovery")
      fixture("block")
      check(awaitPlayer(true).getString("id") == seat) { "A pairing issued in this session must keep the seat on relay fallback" }
      observe(); fixture("unblock")
      check(awaitPlayer(false).getString("id") == seat)
      assertQuiet()
      checks.add("The first QR session reused its newly saved pairing for an in-place relay fallback and direct upgrade")
      main { session().close(); activity!!.finish() }; waitForIdleSync(); activity = null
      fixture("block"); fixture("stage?name=relay-before-upgrade")
      launch(join, staleAddress = true)
      check(awaitPlayer(true).getString("id") == seat)
      observe(); capture("relay-before-upgrade")
      check(main { session().displayPlayerId == seat && pad().player == "PLAYER " + seat.drop(1) }) { "The LCD must use the desktop seat, not the relay alias" }
      for (kind in listOf("deck", "trackpad", "keyboard")) fixture("choice?kind=$kind", 409)
      SystemClock.sleep(3000)
      dismissImmersiveTip()
      assertQuiet()
      val coordinates = main {
        val location = IntArray(2); pad().getLocationOnScreen(location)
        val point = pad().faceCenter(2)!!
        (location[0] + point[0]) to (location[1] + point[1])
      }
      val started = SystemClock.uptimeMillis()
      val renewed = fixture("reissue")
      check(renewed.getBoolean("sameKey") && renewed.getBoolean("differentLeaf"))
      fixture("stage?name=held-across-upgrade")
      fixture("feedback")
      touch(true, started, coordinates.first, coordinates.second)
      awaitHeld()
      fixture("unblock")
      val direct = awaitPlayer(false)
      check(direct.getString("id") == seat && direct.optBoolean("secure"))
      awaitHeld()
      SystemClock.sleep(600)
      // Release a real held touch after the cutover, on the same Activity and controller.
      touch(false, started, coordinates.first, coordinates.second)
      val releaseEnd = SystemClock.uptimeMillis() + 5000
      while (SystemClock.uptimeMillis() < releaseEnd && player()?.getJSONArray("buttons")?.let { a -> (0 until a.length()).any { a.getDouble(it) != 0.0 } } == true) SystemClock.sleep(50)
      check(player()!!.getJSONArray("buttons").let { a -> (0 until a.length()).all { a.getDouble(it) == 0.0 } })
      fixture("verify-hold")
      assertQuiet()
      check(main { pad().connectionText.contains("Same Wi-Fi") })
      check(main { session().playerId == seat && pad().player == "PLAYER " + seat.drop(1) })
      val remembered = main { session().computers.all().first { it.id == session().computerId } }
      val advertised = direct.getJSONObject("view") // direct views no longer carry a hint
      check(!advertised.has("direct"))
      check(remembered.port == 49802)
      capture("direct-after-upgrade")
      checks.add("QR pairing, stale remembered TLS port recovered from the view hint, relay fallback, same-seat pinned upgrade, no ready/status/light reconnect, held touch release, remembered TLS port and LCD route passed: $observed")
      for (kind in listOf("deck", "trackpad", "keyboard")) {
        fixture("choice?kind=$kind"); SystemClock.sleep(500)
        check(player()!!.getJSONObject("view").getString("kind") == "surface")
        capture(kind)
      }
      checks.add("Deck, trackpad and keyboard were refused over relay and became available over direct")
      fixture("choice?kind=gamepad")
      fixture("block"); check(awaitPlayer(true).getString("id") == seat)
      fixture("stage?name=tap-during-upgrade"); fixture("unblock")
      val pendingEnd = SystemClock.uptimeMillis() + 20000
      while (!fixture("state").optBoolean("pendingWelcome") && SystemClock.uptimeMillis() < pendingEnd) SystemClock.sleep(30)
      check(fixture("state").optBoolean("pendingWelcome"))
      val tapped = SystemClock.uptimeMillis()
      touch(true, tapped, coordinates.first, coordinates.second); SystemClock.sleep(80)
      touch(false, tapped, coordinates.first, coordinates.second)
      check(awaitPlayer(false).getString("id") == seat); fixture("verify-tap")
      checks.add("One continuous hold, a complete tap in the delayed welcome gap, and preexisting rumble reached direct without a neutral or second press")
      main { session().close(); activity!!.finish() }; waitForIdleSync(); activity = null
      fixture("block"); fixture("stage?name=permanently-unreachable")
      launch(join)
      check(awaitPlayer(true).getString("id") == seat)
      observe()
      val quietEnd = SystemClock.uptimeMillis() + 45000
      while (SystemClock.uptimeMillis() < quietEnd) { assertQuiet(); check(player()!!.optBoolean("remote")); SystemClock.sleep(150) }
      capture("relay-stays-quiet"); assertQuiet()
      checks.add("Unreachable TLS listener stayed quietly relayed for 45 seconds across initial, 10-second and 30-second probes: $observed")
      fixture("save")
      File(targetContext.filesDir, "direct-upgrade-results.json").writeText(JSONObject().put("checks", JSONArray(checks)).toString(2))
      main { session().close(); activity!!.finish() }
      result.putBoolean("passed", true); result.putString("stream", "\n" + checks.joinToString("\n") + "\n")
      finish(Activity.RESULT_OK, result)
    } catch (error: Throwable) {
      result.putBoolean("passed", false); result.putString("stream", "\n" + checks.joinToString("\n") + "\nFAIL: " + error.stackTraceToString())
      finish(Activity.RESULT_CANCELED, result)
    }
  }
}
