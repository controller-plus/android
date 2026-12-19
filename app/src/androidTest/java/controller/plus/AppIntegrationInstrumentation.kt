package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream

/** Real local room and native UI, with a scripted in-memory direct candidate. */
class AppIntegrationInstrumentation : Instrumentation() {
  private var activity: MainActivity? = null
  private lateinit var relay: LookRelay
  private val checks = mutableListOf<String>()
  private val captures = mutableListOf<String>()
  private var candidate: Pair<Socket, WebSocketListener>? = null
  private class Socket(private val request: Request) : WebSocket {
    var cancelled = false
    override fun request() = request
    override fun queueSize() = 0L
    override fun send(text: String) = !cancelled
    override fun send(bytes: ByteString) = !cancelled
    override fun close(code: Int, reason: String?) = true.also { cancelled = true }
    override fun cancel() { cancelled = true }
  }
  override fun onCreate(args: Bundle?) { super.onCreate(args); start() }
  private fun <T> main(work: () -> T): T {
    var result: Result<T>? = null
    runOnMainSync { result = runCatching(work) }
    return result!!.getOrThrow()
  }
  private fun get(o: Any, name: String): Any? = o.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(o)
  private fun set(o: Any, name: String, value: Any?) { o.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(o, value) }
  private fun call(o: Any, name: String, vararg args: Any?): Any? = o.javaClass.declaredMethods.first {
    it.name == name && it.parameterCount == args.size
  }.apply { isAccessible = true }.invoke(o, *args)
  private fun session() = get(activity!!, "session") as ControllerSession
  private fun stage() = get(activity!!, "root") as Stage
  private fun drawn() = stage().getChildAt(0)
  private fun await(name: String, predicate: () -> Boolean) {
    val end = SystemClock.uptimeMillis() + 12000
    while (SystemClock.uptimeMillis() < end) { if (main(predicate)) return; SystemClock.sleep(50) }
    error("Timed out: $name")
  }
  private fun shell(command: String) = uiAutomation.executeShellCommand(command).use {
    FileInputStream(it.fileDescriptor).bufferedReader().readText()
  }
  private fun closeActivity() {
    activity?.let { a -> main { a.finish() }; await("activity close") { a.isDestroyed } }
    activity = null
  }
  private fun launch(mode: String) {
    closeActivity(); candidate = null; relay.configure(mode, "normal")
    main {
      for (file in listOf("modes", "controller", "press-feedback", "remote")) targetContext.getSharedPreferences(file, 0).edit().clear().commit()
      ControllerMode.save(targetContext, ControllerMode.from(mode))
      PressFeedback.get(targetContext).sound = PressFeedback.Sound.OFF
    }
    activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("mode", mode).putExtra("effects", false)) as MainActivity
    await("window") { activity!!.hasWindowFocus() && drawn().width > 0 }
    main {
      activity!!.getPreferences(0).edit().putString("name", "Local player").commit()
      call(activity!!, "join", relay.join, "qr")
    }
    await("local room") { session().indicator.light == ConnectionIndicator.Light.CONNECTED && get(activity!!, "kind") == "gamepad" }
    main {
      val s = session()
      val computer = RememberedComputer("integration-native", "Local computer", "macOS", "127.0.0.1", 49129,
        "/ws", "a".repeat(64), "http://127.0.0.1:49128", 0)
      s.computers.save(computer, "s".repeat(43))
      set(s, "computerId", computer.id); set(s, "fellBack", true)
      val fixedTime = call(s, "now") as Double
      s.clock = { fixedTime }
      s.candidateDispatch = { it() }
      s.candidateFactory = { _, request, listener -> Socket(request).also { candidate = it to listener } }
      call(activity!!, "stopSurfaceMotion")
      stage().clearNotice()
    }
  }
  private fun probe() = main {
    val s = session(); val planner = get(s, "directUpgrade") as DirectUpgrade
    planner.start(DirectAddress("127.0.0.1", 49129), "p1", (call(s, "now") as Double) - 1000)
    call(s, "pollDirectUpgrade")
    check(candidate != null)
  }
  private fun promote() = main {
    val (socket, listener) = candidate!!
    listener.onMessage(socket, """{"v":1,"type":"welcome","role":"player","playerId":"p1","wire":1,"handoff":true,"handoffDrain":"native-boundary"}""")
  }
  private fun frame(view: JSONObject) = main {
    val (socket, listener) = candidate!!
    listener.onMessage(socket, JSONObject().put("v", 1).put("type", "view").put("view", view).toString())
  }
  private fun capture(name: String) {
    waitForIdleSync()
    val image = main { drawn().let { v -> Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) } } }
    val file = "integration-$name.png"
    File(targetContext.filesDir, file).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    image.recycle(); captures.add(file)
  }
  private fun tree(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { tree(v.getChildAt(it)) } else emptyList()
  private fun tap(view: View, point: FloatArray) {
    val p = main { val xy = IntArray(2); view.getLocationOnScreen(xy); floatArrayOf(xy[0] + point[0], xy[1] + point[1]) }
    val began = SystemClock.uptimeMillis()
    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
      val e = MotionEvent.obtain(began, SystemClock.uptimeMillis(), action, p[0], p[1], 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
      sendPointerSync(e); e.recycle()
    }
  }
  private fun disconnect(promoted: Boolean) {
    launch("remote"); probe(); relay.host(false)
    await("game gone") { session().currentStatus?.code == "G2" && session().canDisconnect }
    if (promoted) promote()
    await("physical center key") { tree(drawn()).filterIsInstance<ControllerKey>().any { it.text == "CENTER" } }
    val remote = main { drawn() as RemoteSurface }
    capture(if (promoted) "remote-draining" else "remote-probing")
    tap(remote, main { remote.targetCenter("calibrate")!! })
    check(main { session().connectionState != ControllerSession.ConnectionState.STOPPED })
    tap(remote, main { remote.targetCenter("controller.options")!! })
    main {
      val menu = get(activity!!, "settingsMenu") as LCDMenu
      menu.rows.first { it.title.startsWith("Disconnect from ") }.action(1)
    }
    await("local exit") { get(activity!!, "kind") == "entry" && session().connectionState == ControllerSession.ConnectionState.STOPPED }
    main {
      check(candidate!!.first.cancelled)
      check(get(session(), "socket") == null && get(session(), "retiringSocket") == null)
    }
    promote()
    main { check(session().connectionState == ControllerSession.ConnectionState.STOPPED); check(!session().canDisconnect) }
    checks.add("Remote CENTER kept the session; MENU Disconnect during ${if (promoted) "drain" else "probe"} left the local room, disposed both owners and ignored a late welcome.")
  }
  private fun privateView() = JSONObject("""{"kind":"surface","surface":{"v":1,"id":"integration-private","root":{"type":"column","children":[{"type":"lcd","text":"INTEGRATION PRIVATE CARD","secret":true},{"type":"keys","columns":1,"keys":[{"id":"hold","label":"A","button":0}]}]}}}""")
  private fun privateCover() {
    launch("gamepad"); relay.customView(privateView())
    await("private surface") {
      (drawn() as? GameSurfaceView)?.let { !it.actionsSuspended && it.layout != null && !it.isLayoutRequested } == true
    }
    probe(); relay.host(false)
    await("private cover") { (drawn() as GameSurfaceView).actionsSuspended && session().currentStatus?.code == "G2" }
    val original = main { (drawn() as GameSurfaceView).layout!!.parts.map { it.rect }.toString() }
    promote(); capture("private-promoted-cover")
    main { check((drawn() as GameSurfaceView).actionsSuspended); check(session().canDisconnect) }
    main {
      call(session(), "acknowledgePeerInput", 0L)
      check((drawn() as GameSurfaceView).actionsSuspended)
    }
    frame(privateView())
    await("fresh private view") {
      (drawn() as? GameSurfaceView)?.let { !it.actionsSuspended && it.layout != null && !it.isLayoutRequested } == true
    }
    main {
      check(original == (drawn() as GameSurfaceView).layout!!.parts.map { it.rect }.toString())
      check(!session().canDisconnect)
      check(activity!!.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
    }
    capture("private-fresh-view")
    checks.add("Native private screen keeps its cover and geometry across promotion and a receipt; only the direct controller view restores actions, with FLAG_SECURE retained.")
  }
  override fun onStart() {
    val result = Bundle(); var code = Activity.RESULT_CANCELED
    try {
      shell("wm size 780x1688"); shell("wm density 320")
      shell("settings put secure immersive_mode_confirmations confirmed")
      relay = LookRelay(49128)
      disconnect(false); disconnect(true); privateCover()
      result.putBoolean("passed", true); code = Activity.RESULT_OK
    } catch (error: Throwable) { checks.add("FAIL: ${error.stackTraceToString()}"); result.putBoolean("passed", false) }
    finally {
      runCatching { closeActivity() }; if (::relay.isInitialized) relay.close()
      File(targetContext.filesDir, "integration-native-results.json").writeText(JSONObject().put("checks", JSONArray(checks)).put("captures", JSONArray(captures)).toString(2))
      result.putString("stream", "\n" + checks.joinToString("\n") + "\n")
    }
    finish(code, result)
  }
}
