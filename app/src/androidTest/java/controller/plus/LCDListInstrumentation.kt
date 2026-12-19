package controller.plus

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import org.json.JSONObject
import java.io.File

/** Runs on a disposable device; no host, network or store account is used. */
class LCDListInstrumentation:Instrumentation() {
  private lateinit var activity:MainActivity
  private var shape="phone"
  private var onlyEntry:String?=null
  private var onlyOrientation:String?=null
  private fun <T> main(block:()->T):T { var result:Result<T>?=null;runOnMainSync { result=runCatching(block) };return result!!.getOrThrow() }
  private fun field(name:String)=MainActivity::class.java.getDeclaredField(name).apply{isAccessible=true}.get(activity)
  private fun invoke(name:String)=MainActivity::class.java.getDeclaredMethod(name).apply{isAccessible=true}.invoke(activity)
  private fun render(v:JSONObject)=MainActivity::class.java.getDeclaredMethod("render",JSONObject::class.java).apply{isAccessible=true}.invoke(activity,v)
  private fun showPad()=MainActivity::class.java.getDeclaredMethod("showPad",Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(activity,false)
  private fun pad()=field("pad") as ControllerPad
  private fun menu()=field("settingsMenu") as LCDMenu
  override fun onCreate(arguments:Bundle?) { super.onCreate(arguments);shape=arguments?.getString("shape")?:"phone";onlyEntry=arguments?.getString("entry");onlyOrientation=arguments?.getString("orientation");start() }
  private fun settle() {
    SystemClock.sleep(250);main { Unit }
    uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Got it")?.firstOrNull { it.packageName?.toString()=="com.android.systemui" && it.text?.toString()=="Got it" }?.let {
      it.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);SystemClock.sleep(100)
    }
  }
  private fun capture(name:String) {
    settle()
    val bitmap=uiAutomation.takeScreenshot()?:error("Screenshot unavailable")
    if(onlyOrientation=="landscape")check(bitmap.width>=bitmap.height){"Landscape capture stayed portrait"}
    if(onlyOrientation=="portrait")check(bitmap.height>=bitmap.width){"Portrait capture stayed landscape"}
    val folder=File(targetContext.filesDir,"LCDListQA").apply{mkdirs()}
    val dimensions=main { JSONObject().put("windowWidth",activity.window.decorView.width).put("windowHeight",activity.window.decorView.height).put("rootWidth",(field("root") as android.view.View).width).put("rootHeight",(field("root") as android.view.View).height).put("frameWidth",bitmap.width).put("frameHeight",bitmap.height) }
    File(folder,"$shape-$name.json").writeText(dimensions.toString())
    File(folder,"$shape-$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
  }
  override fun onStart() {
    val result=Bundle()
    try {
      targetContext.getSharedPreferences("feedback",Context.MODE_PRIVATE).edit().putString("press.sound","off").putBoolean("sound",false).commit()
      activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("screen","gamepad").putExtra("preview",true)) as MainActivity
      main {
        PressFeedback.get(activity).sound=PressFeedback.Sound.OFF
        if(shape=="tablet")activity.getPreferences(Context.MODE_PRIVATE).edit().putBoolean("orientation.device",true).commit()
      }
      settle()
      main {
        val value=android.util.TypedValue()
        check(activity.theme.resolveAttribute(android.R.attr.windowBackground,value,true))
        val background=activity.getDrawable(value.resourceId)!!
        val dm=activity.resources.displayMetrics
        val frame=Bitmap.createBitmap(dm.widthPixels,dm.heightPixels,Bitmap.Config.ARGB_8888)
        background.setBounds(0,0,frame.width,frame.height);background.draw(android.graphics.Canvas(frame))
        check(frame.getPixel(0,0)==android.graphics.Color.BLACK){"Launch corners must be black: ${Integer.toHexString(frame.getPixel(0,0))}"}
        val folder=File(targetContext.filesDir,"LCDListQA").apply{mkdirs()}
        File(folder,"$shape-launch-background.png").outputStream().use{frame.compress(Bitmap.CompressFormat.PNG,100,it)};frame.recycle()
      }
      if(shape=="scanner") {
        val scanner=main { QRScanner(activity,{},{}){}.apply{show()} }
        settle();SystemClock.sleep(600)
        main {
          val decor=scanner.window!!.decorView
          fun controls(v:android.view.View):List<android.view.View> = listOf(v)+(if(v is android.view.ViewGroup)(0 until v.childCount).flatMap{controls(v.getChildAt(it))}else emptyList())
          val labels=controls(decor).filterIsInstance<android.widget.TextView>().map{it.text.toString()}
          check("NO CAMERA? PASTE A LINK" in labels && "REPORT A PROBLEM" in labels)
          val bitmap=Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
          decor.draw(android.graphics.Canvas(bitmap))
          val folder=File(targetContext.filesDir,"LCDListQA").apply{mkdirs()}
          File(folder,"scanner-scanner.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
          File(folder,"scanner-scanner.json").writeText(JSONObject().put("source","native scanner Dialog view draw on emulator").put("width",decor.width).put("height",decor.height).toString())
          scanner.dismiss();activity.finish()
        }
        result.putString("stream","PASS: native scanner view and camera fallback keys\n");finish(0,result);return
      }
      val demos=JSONObject(targetContext.assets.open("surfaces/demos.json").bufferedReader().use{it.readText()})
      val keyboard=JSONObject("""{"kind":"surface","surface":{"v":1,"id":"desktop/keyboard","root":{"type":"column","children":[{"type":"lcd","size":90,"title":"Keyboard","text":"Ready"},{"type":"keyboard","charset":"text","language":"en"}]}}}""")
      var count=0
      for(entry in listOf("classic","full","wheel","flight","remote","trackpad","keyboard","deck").filter{onlyEntry==null||it==onlyEntry}) {
        for(portrait in listOf(false,true).filter{(!it||shape=="tablet"||entry=="remote")&&(onlyOrientation==null||it==(onlyOrientation=="portrait"))}) {
          uiAutomation.setRotation(if(portrait||onlyOrientation!=null)android.app.UiAutomation.ROTATION_FREEZE_0 else android.app.UiAutomation.ROTATION_FREEZE_90)
          main {
            if(field("settingsMenu")!=null)invoke("closeSettings")
            ControllerMode.save(activity,ControllerMode.from(if(entry in listOf("classic","full","trackpad","keyboard","deck"))"gamepad" else entry))
            PadStyle.save(activity,if(entry=="full")PadStyle.FULL else PadStyle.CLASSIC)
            invoke("applyPadStyle")
            showPad()
            if(entry=="keyboard")render(keyboard)
            else if(entry in listOf("trackpad","deck"))render(demos.getJSONObject(entry).getJSONObject("view"))
            activity.requestedOrientation=if(portrait)ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
          }
          settle()
          val orientation=if(portrait)"portrait" else "landscape"
          if(entry=="deck")capture("$entry-$orientation-after")
          val active=main{field("surface")}
          val drawn=main{field("gameSurface")}
          main{pad().onMenu()};settle()
          main {
            activity.requestedOrientation=if(portrait)ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
          };settle()
          main {
            val m=menu();val lcd=pad().screen
            check(lcd.menu===m)
            check(m.rows.map{it.section}.distinct()==listOf("PLAY","LOOK","FEEL","CONNECTION","ABOUT").filter{section->m.rows.any{it.section==section}})
            check(m.rows.count{it.title=="Get Pro"||it.title=="Pro is active"}==1)
            check(lcd.rowRects.size>=4){"$shape $entry $portrait: ${lcd.rowRects.size} visible rows"}
            m.cursor=0;lcd.move(-1);check(m.cursor==m.rows.size-1);lcd.move(1);check(m.cursor==0)
          }
          settle();capture("$entry-$orientation-menu")
          main {
            check(pad().screen.drawnInk.any{it.text=="SETTINGS 1/${menu().rows.size}"})
            check(pad().screen.drawnInk.any{it.text.startsWith("1 ")})
          }
          if(entry=="full") {
            main { menu().cursor=3;pad().screen.invalidate() };settle()
            main { check(pad().screen.drawnInk.any{it.text=="SETTINGS 4/${menu().rows.size}"}) }
            capture("$entry-$orientation-position")
            main { menu().cursor=0;pad().screen.invalidate() };settle()
          }
          // Touch the selected choice's right half, then the left half, on the real LCD.
          main {
            val m=menu();val lcd=pad().screen
            val index=m.rows.indexOfFirst{it.adjustable};m.cursor=index;lcd.invalidate()
          };settle()
          main {
            val m=menu();val lcd=pad().screen;val index=m.cursor;val row=m.rows[index];val original=row.value!!()
            val rect=lcd.rowRects[index]?:error("Selected row off screen")
            lcd.touch(0,lcd.width*.85f,rect.centerY());lcd.touch(2,lcd.width*.85f,rect.centerY())
            check(row.value!!()!=original){"Right half did not change $entry"}
            lcd.touch(0,lcd.width*.15f,rect.centerY());lcd.touch(2,lcd.width*.15f,rect.centerY())
            check(row.value!!()==original){"Left half did not restore $entry"}
            lcd.goBack()
          };settle()
          main {
            check(field("settingsMenu")==null)
            check(field("surface")===active){"$entry surface rebuilt"}
            check(field("gameSurface")===drawn){"$entry surface state reset"}
          }
          count++
        }
      }
      main {
        ControllerMode.save(activity,ControllerMode.GAMEPAD);invoke("applyPadStyle");showPad();invoke("startPractice")
        val game=field("practice");check(game!=null)
        pad().onMenu();pad().screen.goBack();check(field("practice")===game){"Practice restarted on B"}
      }
      result.putString("stream","PASS: $count entry/orientation combinations; sections, four rows, wrap, two touch halves, same active view\n")
      main{activity.finish()};finish(0,result)
    } catch(e:Throwable) { result.putString("stream","FAIL: ${e.stackTraceToString()}\n");finish(1,result) }
  }
}
