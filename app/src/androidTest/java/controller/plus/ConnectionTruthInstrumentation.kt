package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.InputDevice
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL

/** Disposable emulator tests against a local recording helper, never the Mac input helper. */
class ConnectionTruthInstrumentation : Instrumentation() {
  private val base="http://10.0.2.2:49630/qa/"
  private val draws=JSONArray()
  private var label=""
  private var orientationOnly=false
  override fun onCreate(arguments:Bundle?) { super.onCreate(arguments);orientationOnly=arguments?.getString("orientationOnly")=="1";start() }
  private fun request(path:String)=JSONObject(URL(base+path).readText())
  override fun callActivityOnCreate(activity:Activity,state:Bundle?) {
    super.callActivityOnCreate(activity,state)
    if(activity !is MainActivity)return
    var frames=0
    activity.window.decorView.viewTreeObserver.addOnDrawListener {
      if(frames++<8)draws.put(JSONObject().put("case",label).put("frame",frames).put("time",SystemClock.uptimeMillis())
        .put("width",activity.window.decorView.width).put("height",activity.window.decorView.height)
        .put("requested",activity.requestedOrientation).put("configuration",activity.resources.configuration.orientation))
    }
  }
  private fun setPrefs() {
    for(file in listOf("MainActivity",MainActivity::class.java.name))targetContext.getSharedPreferences(file,0).edit().putString("press.sound","off").putBoolean("feedback.sound",false).putString("name","Truth").commit()
  }
  private fun launch(extra:Intent=Intent()):MainActivity {
    setPrefs()
    val i=Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("preview",true).putExtra("effects",false).putExtra("mode","gamepad")
    i.putExtras(extra)
    return startActivitySync(i) as MainActivity
  }
  private fun field(o:Any,name:String)=o.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(o)
  private fun call(o:Any,name:String){o.javaClass.declaredMethods.first{it.name==name&&it.parameterCount==0}.apply{isAccessible=true}.invoke(o)}
  private fun pad(view:View):ControllerPad? {
    if(view is ControllerPad&&view.isShown)return view
    if(view is ViewGroup)for(i in 0 until view.childCount)pad(view.getChildAt(i))?.let{return it}
    return null
  }
  private fun node(text:String):AccessibilityNodeInfo? {
    fun visit(n:AccessibilityNodeInfo?,depth:Int=0):AccessibilityNodeInfo? {
      if(n==null||depth>40)return null
      if(n.packageName?.toString()==targetContext.packageName && (n.text?.toString()==text||n.contentDescription?.toString()==text))return n
      for(i in 0 until n.childCount)visit(n.getChild(i),depth+1)?.let{return it}
      return null
    }
    return visit(uiAutomation.rootInActiveWindow)
  }
  private fun touch(activity:Activity,x:Float,y:Float) {
    check(activity.hasWindowFocus()){"Owned test activity is not focused"}
    val at=SystemClock.uptimeMillis()
    for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
      val e=MotionEvent.obtain(at,SystemClock.uptimeMillis(),action,x,y,0).apply{source=InputDevice.SOURCE_TOUCHSCREEN}
      sendPointerSync(e);e.recycle()
    }
  }
  private fun tapNode(activity:Activity,text:String) {
    var found:AccessibilityNodeInfo?=null
    for(i in 0 until 80){found=node(text);if(found!=null)break;SystemClock.sleep(50)}
    val bounds=Rect();checkNotNull(found){"Missing owned control: $text"}.getBoundsInScreen(bounds)
    touch(activity,bounds.exactCenterX(),bounds.exactCenterY())
  }
  private fun tapPad(activity:Activity) {
    var view:ControllerPad?=null;var x=0f;var y=0f
    runOnMainSync {view=pad(activity.window.decorView);val p=checkNotNull(view);val center=checkNotNull(p.faceCenter(0));val at=IntArray(2);p.getLocationOnScreen(at);x=at[0]+center[0];y=at[1]+center[1]}
    touch(activity,x,y)
  }
  private fun shot(name:String) {uiAutomation.takeScreenshot()?.let{b->File(targetContext.filesDir,"truth-$name.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()}}
  override fun onStart() {
    val result=Bundle();val outcomes=JSONArray()
    try {
      val config=request("config")
      if(!orientationOnly)for(route in listOf("direct","relay","webrtc")) {
        label="android-$route-gamepad";request("marker?label=$label");request("peer?enabled="+if(route=="relay")"0" else "1");request("mode?kind=gamepad")
        val activity=launch(Intent().putExtra("join",config.getString(if(route=="direct")"android" else "androidRelay")))
        try {
          val session=field(activity,"session") as ControllerSession
          for(i in 0 until 240){
            uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Got it")?.firstOrNull { it.packageName?.toString()=="com.android.systemui" && it.text?.toString()=="Got it" }?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if((field(session,"ready") as Boolean) && !session.surfaceSuspended && activity.hasWindowFocus())break;SystemClock.sleep(50)}
          if(!(field(session,"ready") as Boolean)||session.surfaceSuspended){
            val diagnostic=JSONObject()
            for(key in listOf("ready","closed","suspended","network","admissionWaiting","awaitingView","welcomed"))diagnostic.put(key,field(session,key))
            runOnMainSync{diagnostic.put("kind",field(activity,"kind"));diagnostic.put("name",activity.getPreferences(0).getString("name","missing"))}
            diagnostic.put("status",session.currentStatus?.text);File(targetContext.filesDir,"connection-truth-diagnostic.json").writeText(diagnostic.toString(2));shot("not-ready-$route")
          }
          check((field(session,"ready") as Boolean)&&!session.surfaceSuspended){"Controller did not become ready on $route"}
          SystemClock.sleep(1000);tapPad(activity)
          for(mode in listOf("gamepad","trackpad","keyboard")) {
            label="android-$route-$mode";request("marker?label=$label");request("mode?kind=$mode");SystemClock.sleep(300)
            if(route!="direct"||mode=="gamepad")tapPad(activity) else if(mode=="trackpad")tapNode(activity,"Trackpad") else {
              tapNode(activity,"Enter")
              val box=Rect();checkNotNull(node("Enter")).getBoundsInScreen(box)
              repeat(25){touch(activity,box.exactCenterX(),box.exactCenterY())};SystemClock.sleep(2000)
            }
            runOnMainSync {call(activity,"options")};SystemClock.sleep(150);shot("$route-$mode-settings")
            runOnMainSync {call(activity,"closeSettings")};SystemClock.sleep(150)
            runOnMainSync {call(activity,"showConnectionDetails")};SystemClock.sleep(150);shot("$route-$mode-details")
            runOnMainSync {(field(activity,"controllerPanel") as? ControllerPanel)?.close()};SystemClock.sleep(100)
            outcomes.put(JSONObject().put("route",route).put("mode",mode).put("ready",(field(session,"ready") as Boolean)).put("status",session.currentStatus?.text))
          }
        }finally{runOnMainSync{activity.finish()};SystemClock.sleep(300)}
      }
      for(screen in listOf("details","options","scanner","practice","gamepad")) {
        label="android-orientation-$screen";request("marker?label=$label")
        val extras=Intent();if(screen=="practice")extras.putExtra("practice",true) else extras.putExtra("screen",screen)
        val a=launch(extras);if(screen=="scanner")runOnMainSync{call(a,"scan")};SystemClock.sleep(1500);shot("orientation-$screen")
        runOnMainSync{a.finish()};SystemClock.sleep(200)
      }
      File(targetContext.filesDir,"connection-truth-results.json").writeText(JSONObject().put("cases",outcomes).put("draws",draws).toString(2))
      request("save");result.putString("stream","\nConnection truth: ${outcomes.length()} route/mode cases completed.\n");finish(Activity.RESULT_OK,result)
    }catch(e:Throwable){File(targetContext.filesDir,"connection-truth-results.json").writeText(JSONObject().put("error",e.toString()).put("cases",outcomes).put("draws",draws).toString(2));result.putString("stream","\nFAIL: $e\n");finish(Activity.RESULT_CANCELED,result)}
  }
}
