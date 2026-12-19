package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.InputDevice
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Offline controller regression captures. Run only on the explicitly selected QA emulator. */
class ControllerFixChecks(private val test: Instrumentation) {
  private var activity: MainActivity? = null
  private val evidence = JSONArray()
  private fun <T> main(work: () -> T): T { var value: Result<T>? = null;test.runOnMainSync{value=runCatching(work)};return value!!.getOrThrow() }
  private fun field(name: String): Any? = MainActivity::class.java.getDeclaredField(name).apply{isAccessible=true}.get(activity)
  private fun invoke(name: String) = MainActivity::class.java.getDeclaredMethod(name).apply{isAccessible=true}.invoke(activity)
  private fun launch(mode: String, screen: String = "gamepad") {
    activity?.let{main{it.finish()};test.waitForIdleSync()}
    val intent=Intent(test.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("screen",screen).putExtra("mode",mode).putExtra("skin","classic").putExtra("layout","full").putExtra("effects",false)
    activity=test.startActivitySync(intent) as MainActivity
    val end=SystemClock.uptimeMillis()+8000
    while(SystemClock.uptimeMillis()<end){
      test.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Got it")?.firstOrNull{it.packageName?.toString()=="com.android.systemui"}?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
      if(main{activity!!.hasWindowFocus()&&activity!!.window.decorView.width>activity!!.window.decorView.height})break
      SystemClock.sleep(80)
    }
    main{check(activity!!.hasWindowFocus());invoke("stopSurfaceMotion")};test.waitForIdleSync();SystemClock.sleep(250)
  }
  private fun capture(name: String) {
    test.waitForIdleSync();SystemClock.sleep(120)
    val image=checkNotNull(test.uiAutomation.takeScreenshot())
    File(test.targetContext.filesDir,"fix-$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()
  }
  private fun touchPad(pad: ControllerPad, point: P, held: Long = 50) {
    val at=main { val loc=IntArray(2);pad.getLocationOnScreen(loc);val scale=pad.width/pad.layout.width;P(loc[0]+point.x*scale,loc[1]+point.y*scale) }
    val start=SystemClock.uptimeMillis()
    fun send(action: Int) { val e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,at.x,at.y,0).apply{source=InputDevice.SOURCE_TOUCHSCREEN};test.sendPointerSync(e);e.recycle();test.waitForIdleSync() }
    send(MotionEvent.ACTION_DOWN);SystemClock.sleep(held);send(MotionEvent.ACTION_UP)
  }
  private fun padTouches() {
    launch("gamepad")
    val pad=main{field("pad") as ControllerPad};val history=mutableListOf<Controls>();var menu=false
    main{pad.onInput={history.add(it.copy())};pad.onMenu={menu=true}}
    val l=main{pad.layout}
    for((point,button)in listOf(P(l.menu.x-l.menuRadius-.5f,l.select.y) to 8,P(l.menu.x+l.menuRadius+.5f,l.start.y) to 9)) {
      history.clear();touchPad(pad,point);main{check(history.any{it.buttons[button]==1.0}&&!menu){"MENU stole SELECT/START"}}
    }
    for((i,center)in listOf(l.leftStick!!,l.rightStick!!).withIndex()) {
      history.clear();touchPad(pad,P(center.x+l.stickWell*.62f,center.y+l.stickWell*.67f),300)
      main{check(history.any{kotlin.math.abs(it.axes[i*2])>.1}&&history.all{it.buttons[10]==0.0&&it.buttons[11]==0.0}){"Stick corner became L3/R3"}}
      history.clear();touchPad(pad,center);main{check(history.any{it.buttons[10+i]==1.0}){"A short stick tap did not click"}};SystemClock.sleep(120)
    }
    for((i,r)in l.dpadHits(44*test.targetContext.resources.displayMetrics.density).withIndex()) {
      history.clear();touchPad(pad,P(r.centerX(),r.centerY()));main{check(history.any{it.buttons[12+i]==1.0})}
    }
    evidence.put(JSONObject().put("view","gamepad-input").put("menuDisjoint",true).put("stickDrag",true).put("stickTap",true).put("directions",true))
    capture("gamepad")
  }
  private fun paddles() {
    main{invoke("stopSurfaceMotion")}
    for(tall in listOf(true,false)) {
      main {
        val view=GameSurfaceView(test.targetContext)
        val raw=JSONObject("""{"kind":"surface","surface":{"v":1,"id":"paddles","root":{"type":"column","children":[{"type":"lcd","title":"Paddle controls","text":"Icon and name"},{"type":"keys","shape":"paddle","columns":2,"keys":[{"id":"record","label":"Record","icon":"dot"},{"id":"next","label":"Next scene","icon":"skip-next"}]}]}}}""")
        val children=raw.getJSONObject("surface").getJSONObject("root").getJSONArray("children")
        if(tall) {
          children.getJSONObject(0).put("size",100)
          val keys=children.getJSONObject(1);keys.put("columns",4)
          keys.getJSONArray("keys").put(JSONObject("""{"id":"mute","label":"Mic mute","icon":"mic-off"}"""))
            .put(JSONObject("""{"id":"live","label":"Go live","icon":"camera"}"""))
        } else children.getJSONObject(1).put("size",64)
        check(view.show(raw));activity!!.setContentView(view)
      };capture(if(tall)"paddles" else "wide-paddles")
    }
  }
  fun run() {
    val result=Bundle()
    val prefs=test.targetContext.getSharedPreferences("controller",0)
    val modes=test.targetContext.getSharedPreferences("modes",0)
    val saved=prefs.all;val savedModes=modes.all
    fun restore(p:android.content.SharedPreferences, values:Map<String,*>) { val e=p.edit().clear();values.forEach{(k,v)->when(v){is String->e.putString(k,v);is Boolean->e.putBoolean(k,v);is Int->e.putInt(k,v);is Long->e.putLong(k,v);is Float->e.putFloat(k,v)}};e.commit() }
    try {
      // The requested native captures use landscape; preserve the player's preference afterward.
      prefs.edit().putBoolean("orientation.device",false).commit()
      padTouches()
      launch("wheel")
      main {
        val wheel=field("surface") as WheelSurface;val l=wheel.geometry
        check(l.width>l.height){"Expected a landscape controller capture"}
        check(l.hub.y-l.sweptTop>=l.bezel.bottom+6-.01f);check(l.hub.y+l.sweptBottom<=l.bounds.bottom+.01f)
        evidence.put(JSONObject().put("view","wheel").put("radius",l.outer).put("canvasWidth",l.width).put("canvasHeight",l.height).put("scale",l.fit.scale).put("hubY",l.hub.y).put("bezelBottom",l.bezel.bottom).put("floor",l.bounds.bottom).put("sweptTop",l.sweptTop).put("sweptBottom",l.sweptBottom))
        wheel.pose(-1.0,0.0,0.0)
      };capture("wheel-left-lock")
      main{(field("surface") as WheelSurface).pose(1.0,0.0,0.0)};capture("wheel-right-lock")
      var oldRange="90"
      main {
        oldRange=MotionSettings(test.targetContext).wheelRange.toInt().toString()
        (field("session") as ControllerSession).onSettings(JSONObject().put("wheel-turn","180"))
      };test.waitForIdleSync()
      main {
        val wheel=field("surface") as WheelSurface;val l=wheel.geometry
        check(l.lock==90f&&l.hub.y-l.sweptTop>=l.bezel.bottom+6-.01f&&l.hub.y+l.sweptBottom<=l.bounds.bottom+.01f)
        wheel.pose(1.0,0.0,0.0)
        evidence.put(JSONObject().put("view","wheel-range-live").put("lock",l.lock).put("radius",l.outer))
      };capture("wheel-wide-lock")
      main{(field("session") as ControllerSession).onSettings(JSONObject().put("wheel-turn",oldRange))};test.waitForIdleSync()
      main{invoke("options")};capture("settings")
      main {
        val pad=field("pad") as ControllerPad;check(pad.console);val menu=pad.screen.menu!!
        val mode=menu.rows.first{it.title=="Shape"};mode.action(1)
        val session=field("session") as ControllerSession
        check(session.controls.axes.all{it==0.0}&&session.controls.buttons.all{it==0.0}){"Settings emitted game input"}
        evidence.put(JSONObject().put("view","flight-in-menu").put("neutral",true))
      };capture("flight-in-menu")
      main{invoke("closeSettings")};test.waitForIdleSync()
      main {
        val flight=field("surface") as FlightSurface
        check(flight.throttle==0.0){"New Flight controller must start at idle"}
        flight.restoreThrottle(.73)
        invoke("options")
        val session=field("session") as ControllerSession
        check(session.controls.axes.all{it==0.0}&&session.controls.buttons.all{it==0.0}){"Opening settings restored live throttle"}
        invoke("closeSettings")
      };test.waitForIdleSync()
      main {
        val flight=field("surface") as FlightSurface
        check(kotlin.math.abs(flight.throttle-.73)<.0001){"Closing settings moved the throttle"}
        // The game gets the lever's position again (it was left at the settings' neutral input).
        val session=field("session") as ControllerSession
        check(kotlin.math.abs(session.controls.axes[3]+.73)<.0001&&kotlin.math.abs(session.controls.buttons[7]-.73)<.0001){"Closing settings left the game at zero throttle"}
        evidence.put(JSONObject().put("view","flight-close").put("throttle",flight.throttle).put("sent",session.controls.axes[3]))
      };capture("flight-restored")
      paddles()
      File(test.targetContext.filesDir,"fix-checks.json").writeText(evidence.toString(2))
      result.putBoolean("passed",true);result.putString("stream","\nController fixes: full-lock bounds, settings gate, idle Flight and retained throttle passed.\n")
      test.finish(Activity.RESULT_OK,result)
    } catch(e:Throwable) { result.putBoolean("passed",false);result.putString("stream","\nFAIL: ${e.stackTraceToString()}\n");test.finish(Activity.RESULT_CANCELED,result) }
    finally { activity?.let{main{it.finish()}};restore(prefs,saved);restore(modes,savedModes) }
  }
}
