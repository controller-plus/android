package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Rect
import java.io.File
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.InputDevice
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject
import org.json.JSONArray
import java.net.URL

/** Real app, pinned TLS, desktop runtime and a recording input helper. */
class SurfaceSwitchTypingInstrumentation : Instrumentation() {
  private var phase = "baseline"
  private var activity: MainActivity? = null
  private var fixtureOverride:String?=null
  private val base get() = fixtureOverride ?: "http://10.0.2.2:"+(if(phase in listOf("baseline","legacy"))"49512"else"49515")+"/"
  override fun onCreate(args: Bundle?) { super.onCreate(args); phase=args?.getString("phase")?:"baseline";fixtureOverride=args?.getString("fixture")?.trimEnd('/')?.plus("/");start() }
  private fun request(path: String = "") = JSONObject(URL(base+path).readText())
  private fun <T> main(action: () -> T): T { var result: Result<T>?=null;runOnMainSync { result=runCatching(action) };return result!!.getOrThrow() }
  private fun find(v: View): GameSurfaceView? = if(v is GameSurfaceView) v else if(v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull {find(v.getChildAt(it))} else null
  private fun view() = find(activity!!.window.decorView) ?: error("Surface missing")
  private fun waitFor(name: String, check: () -> Boolean) {val end=SystemClock.uptimeMillis()+15000;while(SystemClock.uptimeMillis()<end){
    uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Got it")?.firstOrNull {it.packageName?.toString()=="com.android.systemui" && it.text?.toString()=="Got it"}?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    if(main(check))return;SystemClock.sleep(50)};error("Timed out: $name; "+main {find(activity!!.window.decorView)?.let {"${it.width}x${it.height}, focus=${activity!!.hasWindowFocus()}, layout=${it.isLayoutRequested}"}?:"no surface"})}
  private fun touch(id: String, action: Int, downAt: Long) {
    val p=main {val v=view();check(activity!!.hasWindowFocus());val point=v.targetCenter(id)?:error("Missing key $id");val location=IntArray(2);v.getLocationOnScreen(location);floatArrayOf(point[0]+location[0],point[1]+location[1])}
    val e=MotionEvent.obtain(downAt,SystemClock.uptimeMillis(),action,p[0],p[1],0).apply {source=InputDevice.SOURCE_TOUCHSCREEN};sendPointerSync(e);e.recycle()
  }
  private fun tap(id: String) {val at=SystemClock.uptimeMillis();touch(id,MotionEvent.ACTION_DOWN,at);touch(id,MotionEvent.ACTION_UP,at);waitForIdleSync()}
  private fun pictures() {
    request("phase?name=android-pictures")
    val geometry=JSONArray()
    for(skin in listOf("classic","indigo"))for(portrait in listOf(false,true))for(mode in listOf("trackpad","keyboard")) {
      request("choose?mode=$mode")
      waitFor(mode) {find(activity!!.window.decorView)?.targetCenter(if(mode=="keyboard")"char:a"else"trackpad")!=null}
      main {activity!!.intent.putExtra("skin",skin);val pad=activity!!.javaClass.getDeclaredField("pad").apply {isAccessible=true}.get(activity) as ControllerPad;pad.skinName=PadTheme.named(skin).id;view().theme=PadTheme.named(skin);activity!!.requestedOrientation=if(portrait)ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
      uiAutomation.setRotation(if(portrait)0 else 1)
      waitFor("orientation") {(view().height>view().width)==portrait && !view().isLayoutRequested}
      waitFor("LCD notice cleared") {view().status==null && view().message==null}
      waitForIdleSync();SystemClock.sleep(250)
      geometry.put(main {
        val v=view();val provider=v.accessibilityNodeProvider;val root=provider.createAccessibilityNodeInfo(View.NO_ID)!!
        val row=JSONObject().put("skin",skin).put("mode",mode).put("portrait",portrait).put("density",v.resources.displayMetrics.density);var found=0
        for(id in 1..root.childCount) {
          val node=provider.createAccessibilityNodeInfo(id)?:continue;val name=node.viewIdResourceName?:continue
          if(name.endsWith("/menu")||name.endsWith("/surface-switch")) {
            val bounds=Rect();node.getBoundsInParent(bounds);val minimum=(44f*v.resources.displayMetrics.density).toInt();check(bounds.width()>=minimum&&bounds.height()>=minimum) {"Small target $name: $bounds"}
            if(name.endsWith("/surface-switch"))check(node.contentDescription.toString()=="Use "+if(mode=="keyboard")"trackpad"else"keyboard")
            row.put(if(name.endsWith("/menu"))"menu"else"quick",JSONObject().put("label",node.contentDescription).put("width",bounds.width()).put("height",bounds.height()));found++
          }
        }
        check(found==2);row
      })
      val bitmap=uiAutomation.takeScreenshot()?:error("Screenshot unavailable")
      val name="android-$skin-$mode-${if(portrait)"portrait"else"landscape"}.png"
      File(targetContext.filesDir,name).outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    File(targetContext.filesDir,"android-touch-targets.json").writeText(geometry.toString(2))
  }
  override fun onStart() {
    val result=Bundle()
    try {
      request("phase?name=android-$phase")
      val config=request("?host=10.0.2.2");val cursor=config.getJSONArray("frames").length();val join=config.getString("join")
      activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("join",join).putExtra("capture",true)) as MainActivity
      waitFor("keyboard") {find(activity!!.window.decorView)?.let {it.targetCenter("char:a")!=null && it.width>0 && it.height>0 && !it.isLayoutRequested && activity!!.hasWindowFocus()}==true}
      waitForIdleSync();SystemClock.sleep(350)
      tap("char:a");tap("char:b");main {check(view().enteredText=="ab") {"Expected ab, got "+view().enteredText}}
      SystemClock.sleep(250)
      fun frames()=request().getJSONArray("frames").let {a->(cursor until a.length()).map {a.getJSONObject(it)}.filter {it.optString("phase")=="android-$phase"}}
      if(phase in listOf("baseline","legacy","legacy-new")) {
        check(frames().none {it.optString("direction")=="phone-to-desktop"&&it.getJSONObject("frame").optString("event")=="type-text"})
        tap("enter:");SystemClock.sleep(300)
        check(frames().any {it.optString("direction")=="desktop-to-helper"&&it.getJSONObject("frame").optString("text")=="ab"})
      } else {
        val immediate=frames().count {it.optString("direction")=="phone-to-desktop"&&it.getJSONObject("frame").optString("event")=="keyboard-input"}
        check(immediate==2) {"Expected two immediate events, got $immediate"}
        for(id in listOf("tab","esc","enter"))tap(id)
        val arrowAt=SystemClock.uptimeMillis();touch("arrow-left",MotionEvent.ACTION_DOWN,arrowAt);SystemClock.sleep(650);touch("arrow-left",MotionEvent.ACTION_UP,arrowAt)
        SystemClock.sleep(150)
        check(frames().count {it.optString("direction")=="desktop-to-helper"&&it.getJSONObject("frame").optString("key")=="ArrowLeft"&&it.getJSONObject("frame").optString("action")=="tap"}>=3)
        for(key in listOf("Tab","Escape","Enter","ArrowLeft"))check(frames().any {it.optString("direction")=="desktop-to-helper"&&it.getJSONObject("frame").optString("key")==key&&it.getJSONObject("frame").optString("action")=="tap"})
        tap("surface-switch");waitFor("trackpad") {view().targetCenter("trackpad")!=null}
        SystemClock.sleep(350)
        tap("surface-switch");waitFor("keyboard again") {view().targetCenter("char:a")!=null}
        val heldAt=SystemClock.uptimeMillis();touch("delete:",MotionEvent.ACTION_DOWN,heldAt)
        SystemClock.sleep(650)
        touch("delete:",MotionEvent.ACTION_UP,heldAt)
        SystemClock.sleep(200)
        check(frames().count {it.optString("direction")=="desktop-to-helper"&&(it.getJSONObject("frame").optString("action")=="edit"&&it.getJSONObject("frame").optInt("delete")>0 || it.getJSONObject("frame").optString("action")=="tap"&&it.getJSONObject("frame").optString("key")=="Backspace")}>=4)
        val stopped=frames().count {it.optString("direction")=="desktop-to-helper"&&(it.getJSONObject("frame").optString("action")=="edit"&&it.getJSONObject("frame").optInt("delete")>0 || it.getJSONObject("frame").optString("action")=="tap"&&it.getJSONObject("frame").optString("key")=="Backspace")}
        SystemClock.sleep(180)
        check(frames().count {it.optString("direction")=="desktop-to-helper"&&(it.getJSONObject("frame").optString("action")=="edit"&&it.getJSONObject("frame").optInt("delete")>0 || it.getJSONObject("frame").optString("action")=="tap"&&it.getJSONObject("frame").optString("key")=="Backspace")}==stopped)
        pictures()
      }
      result.putString("stream","\nPASS: $phase keyboard over the real desktop runtime.\n")
      main {activity?.finish()};finish(Activity.RESULT_OK,result)
    } catch(e: Throwable) {
      try { uiAutomation.takeScreenshot()?.let { image -> File(targetContext.filesDir,"android-failure.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) };image.recycle() } } catch(_:Throwable) {}
      result.putString("stream","\nFAIL: "+e.stackTraceToString()+"\n");main {activity?.finish()};finish(Activity.RESULT_CANCELED,result)}
  }
}
