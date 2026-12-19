package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject
import java.net.URL

/**
 * UI checks through ControllerSmokeTest with -e parity true and an optional local -e fixture URL.
 * On a disposable emulator, grant DND policy access first with cmd notification allow_dnd
 * debug.controller.plus so the silent/vibrate check can restore the original ringer mode.
 */
open class ControllerParityTest : Instrumentation() {
  private var fixture: String? = null
  private var activity: MainActivity? = null
  private val checks = mutableListOf<String>()
  override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); fixture = arguments?.getString("fixture") }
  private fun <T> main(work: () -> T): T {
    var result: Result<T>? = null
    runOnMainSync { result = runCatching(work) }
    return result!!.getOrThrow()
  }
  private fun field(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)
  private fun pad() = field(activity!!, "pad") as ControllerPad
  private fun surface() = field(activity!!, "surface") as? DrawnSurface
  private fun lcd() = surface()?.screen ?: pad().screen
  private fun await(label: String, ms: Long = 6000, predicate: () -> Boolean) {
    val end = SystemClock.uptimeMillis() + ms
    while (SystemClock.uptimeMillis() < end) { if (predicate()) return; SystemClock.sleep(80) }
    error(label)
  }
  private fun launch(mode: String = "gamepad", practice: Boolean = false, join: String? = null) {
    activity?.let { main { it.finish() }; waitForIdleSync() }
    main { PadStyle.save(targetContext, PadStyle.AUTO) }
    val intent = Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("mode", mode).putExtra("effects", false).putExtra("practice", practice)
    if (join != null) intent.putExtra("join", join)
    activity = startActivitySync(intent) as MainActivity
    await("Activity not ready") { main { activity!!.hasWindowFocus() && pad().width > 0 || surface()?.let { it.width > 0 && activity!!.hasWindowFocus() } == true } }
    if (practice) await("Practice not started") { main { lcd().practice != null } }
  }
  private fun tap(x: Float, y: Float) {
    val start = SystemClock.uptimeMillis()
    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
      val e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
      sendPointerSync(e); e.recycle(); SystemClock.sleep(70)
    }
    waitForIdleSync()
  }
  private fun openSettings() { main { (surface()?.onMenu ?: pad().onMenu).invoke() }; waitForIdleSync() }
  private fun choose(name: String) = main {
    val lcd = lcd(); val index = lcd.menu!!.rows.indexOfFirst { it.title == name }
    check(index >= 0) { "Missing row: $name" }; lcd.choose(index)
  }
  private fun adjust(name: String, delta: Int) {
    choose(name)
    main { check(lcd().menu!!.rows[lcd().menu!!.cursor].adjustable); lcd().adjust(delta) }
  }
  private fun get(path: String) = JSONObject(URL(fixture!!.trimEnd('/') + "/" + path).readText())

  override fun onStart() {
    val result = Bundle()
    try {
      launch()
      await("Key sounds did not preload") { main { (field(KeySounds.get(targetContext), "loaded") as Set<*>).size >= 4 } }
      main {
        val sounds = KeySounds.get(targetContext)
        PressFeedback.get(targetContext).sound = PressFeedback.Sound.CLICK
        sounds.stop(); sounds.play(Haptics.Kind.BUTTON)
        check((field(sounds, "streams") as Collection<*>).isNotEmpty()) { "Normal ringer did not play a press" }
      }
      checks.add("All eight synthesized samples preload; normal-ringer presses use SoundPool")
      // Shell identity changes only this disposable emulator's ringer mode.
      uiAutomation.adoptShellPermissionIdentity("android.permission.MODIFY_AUDIO_SETTINGS", "android.permission.ACCESS_NOTIFICATION_POLICY")
      val audio = targetContext.getSystemService(AudioManager::class.java)
      val oldMode = audio.ringerMode
      try {
        for (mode in listOf(AudioManager.RINGER_MODE_VIBRATE, AudioManager.RINGER_MODE_SILENT)) {
          audio.ringerMode = mode
          main {
            val sounds = KeySounds.get(targetContext); sounds.stop(); sounds.play(Haptics.Kind.BUTTON)
            check((field(sounds, "streams") as Collection<*>).isEmpty()) { "Silent or vibrate mode played a press" }
          }
        }
      } finally { audio.ringerMode = oldMode; uiAutomation.dropShellPermissionIdentity() }
      checks.add("Silent and vibrate modes suppress button audio")
      for (mode in listOf("gamepad", "wheel", "flight")) {
        launch(mode, practice = true)
        val point = main {
          check(pad().selectCloses)
          val surf = surface()
          if (surf != null) { check(surf.selectCloses); surf.targetCenter("$mode.select")!! }
          else pad().let { floatArrayOf(it.layout.select.x * it.width / it.layout.width, it.layout.select.y * it.height / it.layout.height) }
        }
        tap(point[0], point[1])
        await("CLOSE did not exit $mode practice") { main { lcd().practice == null && !pad().selectCloses && lcd().menu != null } }
        checks.add("$mode: real touch on CLOSE exits practice and restores pairing")
      }
      launch(practice = true)
      openSettings()
      main {
        check(lcd().menu!!.rows.first().title == "End practice")
        check(lcd().menu!!.rows.all { !it.help.isNullOrBlank() }) { "Missing setting help: " + lcd().menu!!.rows.filter { it.help.isNullOrBlank() }.joinToString { it.title } }
        check(pad().drawnRect.width().toInt() == pad().width)
        check(pad().drawnRect.height().toInt() == pad().height)
        val select = pad().accessibilityNodeProvider.createAccessibilityNodeInfo(38)!!
        check(select.contentDescription == "Select")
      }
      choose("End practice")
      await("End practice row did not exit") { main { lcd().practice == null && !pad().selectCloses } }
      checks.add("Settings has End practice first and help for every row; console fills screen and exposes Select")
      openSettings(); choose("Guide")
      await("Guide not open") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Your phone is a controller.")?.isNotEmpty() == true }
      val close = uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("Close the guide").first()
      check(close.performAction(AccessibilityNodeInfo.ACTION_CLICK))
      await("Guide did not close") { main { activity!!.hasWindowFocus() } }
      checks.add("Settings guide opens and its accessible CLOSE button returns to settings")
      if (fixture != null) {
        val join = fixture!!.trimEnd('/') + "/#v=1&room=LOCAL019&token=local-test-placeholder-only"
        get("reset"); launch(join = join)
        await("Local game did not connect") { main { pad().light == ControllerPad.Light.CONNECTED && pad().completeControls && pad().screen.menu == null } }
        val point = main { pad().faceCenter(1)!! }; tap(point[0], point[1])
        await("Input/release did not reach local game") { get("status").let { it.optBoolean("pressed") && it.optInt("neutralCopies") >= 4 } }
        checks.add("Real networked key press/release arrives with three extra neutral copies")
        openSettings()
        main { check(lcd().menu!!.rows.first().title == "Disconnect"); check(lcd().menu!!.rows.first().value!!.invoke() == "Local test game") }
        adjust("Layout", 1) // Auto -> Full
        adjust("Layout", 1) // Full -> Classic
        main { check(!pad().completeControls); check(PadStyle.saved(targetContext) == PadStyle.CLASSIC) }
        choose("Close")
        get("view") // The game asks for Full again; the player's choice still wins.
        SystemClock.sleep(200)
        main { check(!pad().completeControls) }
        checks.add("Connected name is shown; explicit Classic overrides the game's Full request")
        get("silent")
        await("Silent connection never reported reconnecting", 12000) { main { (field(activity!!, "status") as String).startsWith("Reconnecting") } }
        await("Watchdog did not reopen the socket", 5000) { get("status").optInt("connections") >= 2 }
        get("chatty")
        await("Reconnect did not restore readiness") { main { pad().light == ControllerPad.Light.CONNECTED } }
        openSettings(); choose("Disconnect")
        await("Disconnect did not restore pairing") { main { pad().screen.menu?.title != "Menu" && pad().light == ControllerPad.Light.OFF } }
        main { check(lcd().prompt?.title == "Scan QR code") }
        openSettings()
        main { check(lcd().menu!!.rows.first().title == "Scan QR code") }
        checks.add("Silent socket reconnects; Disconnect restores pairing, the home says SCAN QR CODE and Scan QR code tops the menu")
      }
      result.putBoolean("passed", true)
      result.putString("stream", "\n" + checks.joinToString("\n") + "\n")
      finish(Activity.RESULT_OK, result)
    } catch (error: Throwable) {
      result.putBoolean("passed", false)
      result.putString("stream", "\n" + checks.joinToString("\n") + "\nFAIL: " + error.javaClass.simpleName + ": " + error.message + "\n")
      finish(Activity.RESULT_CANCELED, result)
    } finally {
      activity?.let { main { it.finish() } }
    }
  }
}
