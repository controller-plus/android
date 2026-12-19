package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import java.io.File

/** Platform-only capture harness: also runs against the APK from before the UI changes. */
class ControllerLookBaselineInstrumentation:Instrumentation() {
  private var activity:Activity?=null
  override fun onCreate(arguments:Bundle?){super.onCreate(arguments);start()}
  private fun capture(name:String) {
    waitForIdleSync();SystemClock.sleep(500)
    val image=uiAutomation.takeScreenshot()?:error("No screenshot")
    File(targetContext.filesDir,"look-before-$name.png").outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)}
    image.recycle()
  }
  override fun onStart() {
    val result=Bundle();var code=Activity.RESULT_CANCELED
    try {
      for((name,hand,stick)in listOf(Triple("right-buttons","right",false),Triple("right-stick","right",true),Triple("left-stick","left",true))) {
        runOnMainSync {activity?.finish()};waitForIdleSync()
        activity=startActivitySync(Intent().setClassName(targetContext.packageName,"controller.plus.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          .putExtra("mode","remote").putExtra("show-controller",true).putExtra("remote-hand",hand).putExtra("remote-stick",stick).putExtra("qa-status","M3"))
        SystemClock.sleep(1600);capture(name)
      }
      for((method,name)in listOf("showContact" to "contact","showConnectionDetails" to "details","reportProblem" to "report")) {
        runOnMainSync {activity!!.javaClass.getDeclaredMethod(method).apply {isAccessible=true}.invoke(activity)}
        capture(name)
        // A dialog's Back is deliberately supplied through Android, not a desktop UI tool.
        uiAutomation.executeShellCommand("input keyevent 4").close()
        SystemClock.sleep(250)
      }
      result.putBoolean("passed",true);result.putString("stream","\nSix original Android screenshots captured.\n");code=Activity.RESULT_OK
    } catch(e:Throwable){result.putString("stream","\n${e.stackTraceToString()}\n")}
    finally {runOnMainSync {activity?.finish()}}
    finish(code,result)
  }
}
