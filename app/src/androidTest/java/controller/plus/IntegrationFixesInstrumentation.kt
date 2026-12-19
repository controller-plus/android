package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Button
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Native legacy-controller regressions over a real, loopback-only room. */
class IntegrationFixesInstrumentation : Instrumentation() {
  private var activity: MainActivity? = null
  private lateinit var relay: LookRelay
  private var before = false
  private var portraitLayout = false
  private val checks = JSONArray()
  private val captures = JSONArray()
  override fun onCreate(args: Bundle?) { super.onCreate(args); before = args?.getString("phase") == "before"; start() }
  private fun <T> main(work: () -> T): T { var result: Result<T>? = null; runOnMainSync { result = runCatching(work) }; return result!!.getOrThrow() }
  private fun field(name: String) = activity!!.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity)
  private fun call(name: String, vararg args: Any?) = activity!!.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(activity, *args)
  private fun session() = field("session") as ControllerSession
  private fun root() = field("root") as Stage
  private fun drawn() = root().getChildAt(0)
  private fun await(name: String, predicate: () -> Boolean) { val end = SystemClock.uptimeMillis() + 12000; while (SystemClock.uptimeMillis() < end) { if (main(predicate)) return; SystemClock.sleep(40) }; error("Timed out: $name") }
  private fun tree(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { tree(v.getChildAt(it)) } else emptyList()
  private fun capture(name: String) {
    waitForIdleSync()
    val bitmap = main { drawn().let { v -> Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) } } }
    val file = "fixes-${if (before) "before" else "after"}-$name.png"
    File(targetContext.filesDir, file).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle(); captures.put(file)
  }
  private fun rotate(portrait: Boolean) {
    portraitLayout = portrait
    main { activity!!.requestedOrientation = if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
    uiAutomation.setRotation(if (portrait) 0 else 1)
    await("rotation") { (root().height > root().width) == portrait && !drawn().isLayoutRequested && activity!!.hasWindowFocus() }
    waitForIdleSync();SystemClock.sleep(180)
  }
  private fun show(view: JSONObject) {
    relay.customView(view)
    await("view") { (field("privateView") as JSONObject).optString("id") == view.optString("id") }
    // A new controller reapplies the app's preferred orientation. Test touches
    // must wait for the requested portrait/landscape frame, as a player would.
    rotate(portraitLayout)
  }
  private fun touch(v: View, p: FloatArray, action: Int) = main {
    val now = SystemClock.uptimeMillis(); val e = MotionEvent.obtain(now, now, action, p[0], p[1], 0)
    v.dispatchTouchEvent(e); e.recycle()
  }
  private fun tap(v: View, p: FloatArray) { touch(v,p,MotionEvent.ACTION_DOWN); touch(v,p,MotionEvent.ACTION_UP); waitForIdleSync() }
  private fun role(id: String = "role") = JSONObject("""{"id":"$id","kind":"secret-role","title":"Private role","phase":"day","role":"vampire","clue":"Ben is your next target.","text":"Choose a player.","choices":[{"id":"p2","label":"MMMMWWWWMMMMWWWWMMMMWWWW","event":"choose"},{"id":"p3","label":"Ben","event":"choose"},{"id":"p4","label":"Cy","event":"choose"}]}""")
  private fun matrix() {
    val views = listOf(role(),
      JSONObject("""{"id":"artist","kind":"drawing","title":"Drawing","phase":"play","artist":true,"prompt":"A moonlit castle"}"""),
      JSONObject("""{"id":"guesser","kind":"drawing","title":"Guess","phase":"play","artist":false,"text":"What is being drawn?"}"""),
      JSONObject("""{"id":"keypad","kind":"keypad","title":"Vault","phase":"play","text":"Set the code.","fragment":{"pairs":[{"glyph":"MOON","digit":4},{"glyph":"STAR","digit":7}]}}"""),
      JSONObject("""{"id":"pulse","kind":"keypad","title":"Vault","phase":"sync","text":"Hold the pulse together."}"""),
      JSONObject("""{"id":"long-lcd","kind":"surface","surface":{"v":1,"id":"long-lcd","root":{"type":"column","children":[{"type":"lcd","title":"Paused","text":"Waiting for\nMMMMWWWWMMMMWWWWMMMMWWWW"},{"type":"keys","keys":[{"id":"ready","label":"READY","event":"ready"}]}]}}}"""))
    for (portrait in listOf(true,false)) for (view in views) {
      show(view); rotate(portrait); capture("${view.optString("id")}-${if(portrait)"portrait"else"landscape"}")
      if (!before) main {
        check(drawn() is GameSurfaceView)
        check(tree(root()).none { it is EditText || it is ScrollView })
        val surface = drawn() as GameSurfaceView
        for (part in surface.layout!!.parts) {
          val keys = if (part.node.optString("type") == "keys") GameSurfaceModel.keyGrid(part.node,part.rect).map { it.rect } else listOf(part.rect)
          for (r in keys) check(r.x >= 0 && r.y >= 0 && r.w > 0 && r.h > 0 && r.x+r.w <= surface.layout!!.content.x+surface.layout!!.content.w+.1f && r.y+r.h <= surface.layout!!.content.y+surface.layout!!.content.h+.1f)
        }
      }
    }
    checks.put("Legacy role, drawing, guess keyboard, keypad and pulse have bounded controller parts in portrait and landscape.")
  }
  private fun safety() {
    show(role("safety")); rotate(true)
    val surface = main { drawn() as GameSurfaceView }
    // Use accessibility to hold the secret open, then interrupt the live socket's network.
    main {
      root().clearNotice();surface.clearNotice()
      val provider = surface.accessibilityNodeProvider
      val host = provider.createAccessibilityNodeInfo(View.NO_ID)!!
      val targetCount=(GameSurfaceView::class.java.getDeclaredField("targets").apply{isAccessible=true}.get(surface) as List<*>).size
      val id = (1..targetCount).first { provider.createAccessibilityNodeInfo(it)?.contentDescription?.toString() == "Reveal secret" }
      check(provider.performAction(id,android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,null))
      session().networkChanged("unknown")
      check(surface.actionsSuspended); check(session().controls.buttons.all { it == 0.0 })
      check(provider.createAccessibilityNodeInfo(id)?.contentDescription?.toString()?.contains("vampire",true) != true)
    }
    capture("role-offline-covered")
    val count = relay.events.size
    tap(surface,main { surface.targetCenter("choice-p3")!! })
    main { session().networkChanged("wifi") }
    waitForIdleSync()
    main { check(surface.actionsSuspended) }
    capture("role-online-awaiting-view")
    SystemClock.sleep(120); check(relay.events.size == count)
    show(role("fresh")); await("fresh view") { !(drawn() as GameSurfaceView).actionsSuspended }
    val fresh = main { drawn() as GameSurfaceView }
    tap(fresh,main { fresh.targetCenter("choice-p3")!! })
    await("choice reaches room") { relay.events.any { it.optString("event") == "choose" && it.optJSONObject("payload")?.optString("target") == "p3" } }
    relay.host(false); await("game gone") { (drawn() as GameSurfaceView).actionsSuspended }
    capture("role-game-gone-covered")
    relay.host(true); waitForIdleSync(); main { check((drawn() as GameSurfaceView).actionsSuspended) }
    show(role("returned")); await("new playable role") { !(drawn() as GameSurfaceView).actionsSuspended }
    checks.put("Secret cover, cancelled holds, refused choices, and fresh-view recovery pass for network and game loss over a local room.")
  }
  private fun beforeSafety() {
    show(role("before-offline"));rotate(true)
    val hold=main {tree(root()).filterIsInstance<Button>().first {it.text.toString().equals("Hold to view",true)}}
    val p=main {floatArrayOf(hold.width/2f,hold.height/2f)}
    touch(hold,p,MotionEvent.ACTION_DOWN)
    main {session().networkChanged("unknown")}
    capture("role-offline-held")
    touch(hold,p,MotionEvent.ACTION_UP)
    val count=relay.events.size
    main {tree(root()).filterIsInstance<Button>().first {it.text.toString().equals("Cy",true)}.performClick()}
    SystemClock.sleep(150)
    checks.put("Before: offline private choice reached the local room = ${relay.events.size>count}; held-role pixels captured.")
    main {
      session().networkChanged("wifi")
      val computer=RememberedComputer("legacy-approval","Local computer","macOS","127.0.0.1",49139,"/ws","a".repeat(64),"http://127.0.0.1:49138",0)
      session().computers.save(computer,"s".repeat(43))
      for((name,value)in listOf("computerId" to computer.id,"pairing" to Pairing.remembered(computer,"s".repeat(43))))
        session().javaClass.getDeclaredField(name).apply {isAccessible=true}.set(session(),value)
    }
    relay.approval("TEST CODE");await("before approval") {session().currentStatus?.code=="J1"}
    main {
      session().javaClass.getDeclaredMethod("receive",String::class.java).apply {isAccessible=true}.invoke(session(),
        """{"v":1,"type":"state","room":{"players":[{"id":"p1","approved":false}]}}""")
    }
    show(JSONObject("""{"id":"desktop-approval-before","kind":"gamepad","desktop":true,"title":"Local computer","completeControls":true}"""))
    capture("desktop-approval-placeholder")
    checks.put("Before: unapproved desktop placeholder retained J1 = ${main {session().currentStatus?.code=="J1"}}.")
  }
  private fun legacyActions() {
    val guess=JSONObject("""{"id":"guess-input","kind":"drawing","phase":"play","artist":false,"text":"Your guess"}""")
    show(guess);rotate(true)
    var surface=main { drawn() as GameSurfaceView }
    for(c in "cat")tap(surface,main { surface.targetCenter("char:$c")!! })
    main { check(surface.enteredText=="cat");call("render",JSONObject(guess.toString()).put("feedback","Keep guessing"));check(surface.enteredText=="cat") }
    main {call("options")}
    await("legacy settings") {field("settingsMenu")!=null}
    main {call("closeSettings")}
    await("legacy menu return") {drawn()===surface && !surface.actionsSuspended && surface.enteredText=="cat"}
    rotate(true)
    tap(surface,main { surface.targetCenter("enter:")!! })
    await("legacy guess on wire") { relay.events.any { it.optString("event")=="guess" && it.optJSONObject("payload")?.optString("text")=="cat" } }
    main { check(surface.enteredText.isEmpty()) }
    show(JSONObject("""{"id":"dial-input","kind":"keypad","phase":"play","text":"Set the code"}"""));rotate(true)
    surface=main { drawn() as GameSurfaceView }
    tap(surface,main {surface.targetCenter("dial-3")!!});tap(surface,main {surface.targetCenter("digit-7")!!});tap(surface,main {surface.targetCenter("open")!!})
    await("legacy dial on wire") { relay.events.any { it.optString("event")=="dial" && it.optJSONObject("payload")?.optInt("index")==3 && it.optJSONObject("payload")?.optInt("value")==7 } }
    await("legacy vault submit") {relay.events.any {it.optString("event")=="submit"}}
    val pulse=JSONObject("""{"id":"pulse-input","kind":"keypad","phase":"sync","text":"Hold together"}""")
    show(pulse);surface=main {drawn() as GameSurfaceView}
    val point=main {surface.targetCenter("pulse")!!}
    touch(surface,point,MotionEvent.ACTION_DOWN)
    await("pulse held") {relay.inputs.any {it.optJSONArray("buttons")?.optDouble(0)==1.0}}
    main {session().networkChanged("unknown")}
    await("pulse released offline") {relay.inputs.lastOrNull()?.optJSONArray("buttons")?.optDouble(0)==0.0}
    main {check(surface.actionsSuspended)}
    capture("pulse-offline-released")
    touch(surface,point,MotionEvent.ACTION_UP)
    main {session().networkChanged("wifi");check(surface.actionsSuspended)}
    show(JSONObject(pulse.toString()).put("id","pulse-fresh"))
    val artist=JSONObject("""{"id":"stroke-input","kind":"drawing","phase":"play","artist":true,"prompt":"A castle"}""")
    show(artist);rotate(true);surface=main {drawn() as GameSurfaceView}
    tap(surface,main {surface.targetCenter("ink-1")!!})
    val paper=main {surface.targetCenter("paper")!!}
    touch(surface,paper,MotionEvent.ACTION_DOWN)
    touch(surface,floatArrayOf(paper[0]+20,paper[1]+12),MotionEvent.ACTION_MOVE)
    touch(surface,floatArrayOf(paper[0]+30,paper[1]+18),MotionEvent.ACTION_UP)
    await("legacy stroke on wire") {relay.events.any {it.optString("event")=="stroke" && it.optJSONObject("payload")?.optString("color")=="#e7604e"}}
    touch(surface,paper,MotionEvent.ACTION_DOWN)
    val count=relay.events.size
    main {session().networkChanged("unknown")}
    touch(surface,floatArrayOf(paper[0]+20,paper[1]),MotionEvent.ACTION_UP)
    SystemClock.sleep(100);check(relay.events.size==count)
    capture("drawing-offline-covered")
    checks.put("Real touches submit and clear a preserved guess, select and set a dial, open the vault, draw coloured strokes, release a held pulse offline, and discard an interrupted stroke.")
  }
  override fun onStart() {
    val result=Bundle();var passed=false
    try {
      main { ControllerMode.save(targetContext,ControllerMode.GAMEPAD);PressFeedback.get(targetContext).sound=PressFeedback.Sound.OFF }
      relay=LookRelay(49138)
      activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("effects",false)) as MainActivity
      await("window") { activity!!.hasWindowFocus() && root().width > 0 }
      main { activity!!.getPreferences(0).edit().putString("name","Local player").commit();call("join",relay.join,"qr") }
      await("local room joined") { session().connectionState == ControllerSession.ConnectionState.READY && field("kind") == "gamepad" }
      main { root().clearNotice();call("stopSurfaceMotion") }
      matrix(); if(before)beforeSafety() else {safety();legacyActions()}
      passed=true
    } catch(e:Throwable) { checks.put("FAIL: ${e.stackTraceToString()}") }
    finally {
      main { activity?.finish() };if(::relay.isInitialized)relay.close();uiAutomation.setRotation(-2)
      File(targetContext.filesDir,"integration-fixes-${if(before)"before"else"after"}.json").writeText(JSONObject().put("passed",passed).put("checks",checks).put("captures",captures).toString(2))
      result.putBoolean("passed",passed);result.putString("stream","\n$checks\n")
    }
    finish(if(passed)Activity.RESULT_OK else Activity.RESULT_CANCELED,result)
  }
}
