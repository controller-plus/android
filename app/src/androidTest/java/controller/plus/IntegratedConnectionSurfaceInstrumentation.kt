package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL

/** Runs only on an owned emulator and the local Node recording companion. */
class IntegratedConnectionSurfaceInstrumentation : Instrumentation() {
  private var activity:MainActivity?=null
  private var label="launch"
  private var drawCount=0
  private val draws=JSONArray()
  private var fixtureBase="http://10.0.2.2:49662/"
  private fun request(path:String)=JSONObject(URL(fixtureBase+path).readText())
  override fun onCreate(arguments:Bundle?){super.onCreate(arguments);fixtureBase=arguments?.getString("fixture")?.trimEnd('/')?.plus("/") ?: fixtureBase;start()}
  override fun callActivityOnCreate(a:Activity,state:Bundle?){super.callActivityOnCreate(a,state);if(a is MainActivity)a.window.decorView.viewTreeObserver.addOnDrawListener {
    if(drawCount++<10)draws.put(JSONObject().put("case",label).put("frame",drawCount).put("width",a.window.decorView.width).put("height",a.window.decorView.height).put("configuration",a.resources.configuration.orientation))
  }}
  private fun <T> main(action:()->T):T {var result:Result<T>?=null;runOnMainSync{result=runCatching(action)};return result!!.getOrThrow()}
  private fun find(v:View):GameSurfaceView?=if(v is GameSurfaceView)v else if(v is ViewGroup)(0 until v.childCount).firstNotNullOfOrNull{find(v.getChildAt(it))}else null
  private fun view()=find(activity!!.window.decorView)?:error("No surface")
  private fun field(o:Any,name:String)=o.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(o)
  private fun call(name:String)=main{activity!!.javaClass.declaredMethods.first{it.name==name&&it.parameterCount==0}.apply{isAccessible=true}.invoke(activity)}
  private fun waitFor(name:String,check:()->Boolean){repeat(300){
    uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Got it")?.firstOrNull{it.packageName?.toString()=="com.android.systemui"}?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
    if(check())return;SystemClock.sleep(50)
  };error("Timed out: $name")}
  private fun begin(name:String){label=name;drawCount=0;request("marker?label=android-$name")}
  private fun launch(join:String){
    for(file in listOf("MainActivity",MainActivity::class.java.name))targetContext.getSharedPreferences(file,0).edit().putString("press.sound","off").putBoolean("feedback.sound",false).putString("name","Integration Android").commit()
    activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("capture",true).putExtra("join",join).putExtra("mode","gamepad")) as MainActivity
  }
  private fun touch(id:String,action:Int,at:Long){val p=main{val v=view();check(activity!!.hasWindowFocus());val p=checkNotNull(v.targetCenter(id)){"Missing $id"};val loc=IntArray(2);v.getLocationOnScreen(loc);floatArrayOf(p[0]+loc[0],p[1]+loc[1])};val e=MotionEvent.obtain(at,SystemClock.uptimeMillis(),action,p[0],p[1],0).apply{source=InputDevice.SOURCE_TOUCHSCREEN};sendPointerSync(e);e.recycle()}
  private fun tap(id:String){val at=SystemClock.uptimeMillis();touch(id,MotionEvent.ACTION_DOWN,at);touch(id,MotionEvent.ACTION_UP,at);waitForIdleSync()}
  private fun shot(name:String){waitForIdleSync();SystemClock.sleep(350);uiAutomation.takeScreenshot()?.let{b->File(targetContext.filesDir,"integrate-$name.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}}
  override fun onStart(){val result=Bundle();try{
    request("reset");uiAutomation.setRotation(0);val join=request("config?android=1").getString("join");begin("waiting-held-portrait");launch(join)
    waitFor("waiting seat"){request("state").getJSONArray("seats").let{a->(0 until a.length()).any{!a.getJSONObject(it).getBoolean("approved")}}};SystemClock.sleep(500);waitFor("owned activity focus"){main{activity!!.hasWindowFocus()}};shot("waiting")
    request("approve");waitFor("live pairing"){val s=request("state");s.getInt("sockets")==1&&s.getJSONArray("seats").let{a->(0 until a.length()).any{a.getJSONObject(it).optBoolean("paired")}}}
    begin("keyboard-held-portrait");request("choose?kind=keyboard");waitFor("keyboard"){main{find(activity!!.window.decorView)?.targetCenter("char:a")!=null&&activity!!.hasWindowFocus()}}
    tap("char:a");tap("char:b");check(main{view().enteredText=="ab"})
    val at=SystemClock.uptimeMillis();touch("char:e",MotionEvent.ACTION_DOWN,at);SystemClock.sleep(550)
    check(main{view().targetCenter("alternate:é")!=null});shot("accent-held-portrait")
    touch("alternate:é",MotionEvent.ACTION_MOVE,at);touch("alternate:é",MotionEvent.ACTION_UP,at);check(main{view().enteredText=="abé"});shot("live-keyboard-held-portrait")
    begin("trackpad-held-portrait");tap("surface-switch");waitFor("trackpad"){main{find(activity!!.window.decorView)?.targetCenter("trackpad")!=null}};tap("trackpad");shot("trackpad-held-portrait")
    SystemClock.sleep(350);begin("keyboard-held-landscape");uiAutomation.setRotation(1);tap("surface-switch");waitFor("keyboard again"){main{find(activity!!.window.decorView)?.targetCenter("char:a")!=null}};shot("keyboard-held-landscape")
    begin("details");call("showConnectionDetails");SystemClock.sleep(400);shot("connection-details");main{(field(activity!!,"controllerPanel") as? ControllerPanel)?.close()}
    val session=field(activity!!,"session") as ControllerSession
    check(main{session.currentStatus?.code !in listOf("C1","L3","J1")})
    begin("restart");val mark=request("state").getJSONArray("frames").length();request("restart")
    waitFor("approved reconnect"){request("state").getJSONArray("seats").let{a->(0 until a.length()).any{a.getJSONObject(it).optBoolean("paired")&&a.getJSONObject(it).optBoolean("approved")&&a.getJSONObject(it).optBoolean("connected")}}}
    waitFor("reconnected keyboard"){main{find(activity!!.window.decorView)?.targetCenter("char:a")!=null&&!session.surfaceSuspended}};tap("char:a");shot("reconnected-keyboard")
    val rows=request("state").getJSONArray("frames");var typed=false
    for(i in 0 until rows.length()){val row=rows.getJSONObject(i);val f=row.optJSONObject("frame")?:continue
      check(!(row.optString("direction")=="desktop-to-phone"&&f.optString("type")=="error")){"False error: $f"}
      check(!(row.optString("direction")=="close"&&f.optString("reason")=="Let in"))
      if(i>=mark&&f.optString("type")=="welcome")check(!f.optBoolean("pending")&&!f.has("pairingCode"))
      if(row.optString("direction")=="desktop-to-helper"&&f.optString("action")=="edit"&&f.optString("text")=="é")typed=true
    };check(typed){"Accent did not reach recording helper"}
    for(i in 0 until draws.length()){val d=draws.getJSONObject(i);check(d.getInt("width")>d.getInt("height")&&d.getInt("configuration")==2){"Wrong first frame: $d"}}
    File(targetContext.filesDir,"integrate-results.json").writeText(JSONObject().put("result","PASS").put("draws",draws).put("status",main{session.currentStatus?.code}).toString(2));request("save");main{activity?.finish()};result.putString("stream","\nPASS: live pairing, reconnect, typing, accents, switch, details and first draws.\n");finish(Activity.RESULT_OK,result)
  }catch(e:Throwable){shot("failure");File(targetContext.filesDir,"integrate-results.json").writeText(JSONObject().put("error",e.stackTraceToString()).put("draws",draws).toString(2));main{activity?.finish()};result.putString("stream","\nFAIL: ${e.stackTraceToString()}\n");finish(Activity.RESULT_CANCELED,result)}}
}
