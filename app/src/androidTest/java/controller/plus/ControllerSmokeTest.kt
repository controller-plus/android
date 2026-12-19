package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import org.json.JSONObject
import java.net.URL
import java.io.File

class ControllerSmokeTest:ControllerParityTest(){
 private var lights = false
 private var sdk030: String? = null
 private var fixes = false
 private var port3Part = "all"
 private var port3 = false
 private var port2 = false
 private var parity = false
 private var surfaces = false
 private var instruments: String? = null
 private var looks = false
 private var looksFollowUp = false
 private var looksFlaps = false
 // The fixture on the emulator host; -e fixture <url> moves it (another test may hold the default port).
 private var base="http://10.0.2.2:4348"
 override fun onCreate(arguments:Bundle?){super.onCreate(arguments);lights=arguments?.getString("lights")=="true";sdk030=arguments?.getString("sdk030");fixes=arguments?.getString("controller-fixes")=="true";port3Part = arguments?.getString("port3-part") ?: "all";port3 = arguments?.getString("port3") == "true";port2 = arguments?.getString("port2") == "true";looksFlaps = arguments?.getString("looks") == "flaps";looksFollowUp = arguments?.getString("looks") == "follow-up";looks = arguments?.getString("looks") == "true" || looksFollowUp || looksFlaps;instruments = arguments?.getString("instruments");surfaces = arguments?.getString("surfaces") == "true";parity = arguments?.getString("parity") == "true";arguments?.getString("fixture")?.let{base=it.trimEnd('/')};start()}
 private fun fixture(path:String):JSONObject=JSONObject(URL("$base/$path").readText())
 private fun findPad(view:View):ControllerPad?{if(view is ControllerPad&&view.isShown)return view;if(view is ViewGroup)for(i in 0 until view.childCount){findPad(view.getChildAt(i))?.let{return it}};return null}
 override fun onStart(){if(lights){LightsChecks(this,base).run();return};sdk030?.let{Sdk030Checks(this,it,base).run();return};if(fixes){ControllerFixChecks(this).run();return};if(port3){Port3Checks(this,port3Part).run();return};if(port2){Port2Checks(this).run();return};if(looks){ControllerLookChecks(this,looksFollowUp,looksFlaps).run();return};instruments?.let{InstrumentsChecks(this,it).run();return};if(surfaces){GameSurfaceChecks(this).run();return};if(parity){super.onStart();return};val result=Bundle();try{
  val config=fixture("config");fixture("reset")
  val intent=Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("join",config.getString("android"))
  val activity=startActivitySync(intent)
  var pad:ControllerPad?=null
  for(i in 0 until 300){
   // Dismiss only Android's observed, non-permission immersive-mode tip.
   uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Got it")?.firstOrNull{it.packageName?.toString()=="com.android.systemui"&&it.text?.toString()=="Got it"}?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
   runOnMainSync{pad=findPad(activity.window.decorView)};// The pad is on screen from the start; wait until the game took over (connected, no menu on the LCD).
   if(pad!=null&&pad!!.width>pad!!.height&&pad!!.height>0&&activity.hasWindowFocus()&&pad!!.light==ControllerPad.Light.CONNECTED&&pad!!.screen.menu==null)break;SystemClock.sleep(100)}
  check(pad!=null&&pad!!.light==ControllerPad.Light.CONNECTED){"The paired gamepad did not appear."}
  var x=0f;var y=0f;var focused=false
  runOnMainSync{val view=pad!!;focused=activity.hasWindowFocus();val location=IntArray(2);view.getLocationOnScreen(location);val east=view.faceCenter(1)!!;x=location[0]+east[0];y=location[1]+east[1]}
  check(focused){"The test activity is not focused; refusing to inject touch."}
  val down=SystemClock.uptimeMillis()
  val press=MotionEvent.obtain(down,down,MotionEvent.ACTION_DOWN,x,y,0).apply{source=InputDevice.SOURCE_TOUCHSCREEN};sendPointerSync(press);press.recycle();SystemClock.sleep(400)
  val release=MotionEvent.obtain(down,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,x,y,0).apply{source=InputDevice.SOURCE_TOUCHSCREEN};sendPointerSync(release);release.recycle()
  var status=JSONObject()
  for(i in 0 until 30){status=fixture("status");if(status.optBoolean("pressed")&&status.optBoolean("released"))break;SystemClock.sleep(100)}
  check(status.optBoolean("pressed")&&status.optBoolean("released")){"Touch/release did not reach the companion."}
  val players=status.getJSONArray("players");check((0 until players.length()).any{players.getJSONObject(it).optBoolean("secure")}){"Native pairing did not use TLS."}
  val skipFeedback=fixture("feedback").optBoolean("skip")
  var gotFeedback=skipFeedback
  if(!skipFeedback)for(i in 0 until 30){val events=fixture("status").optJSONArray("feedback");gotFeedback=events!=null&&(0 until events.length()).any{events.getJSONObject(it).optString("id")=="qa-custom"&&events.getJSONObject(it).optString("status")=="played"};if(gotFeedback)break;SystemClock.sleep(100)}
  check(gotFeedback){"The native client did not handle game feedback."}
  uiAutomation.takeScreenshot()?.let{image->File(targetContext.filesDir,"qa-controller.png").outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}}
  runOnMainSync{activity.finish()}
  result.putString("stream","\nNative TLS pairing, real touch injection and input release passed; game feedback "+(if(skipFeedback)"skipped by the fixture" else "passed")+".\n");result.putBoolean("passed",true);finish(Activity.RESULT_OK,result)
 }catch(error:Throwable){result.putString("stream","\nFAIL: "+error.toString()+"\n");result.putBoolean("passed",false);finish(Activity.RESULT_CANCELED,result)}}
}
