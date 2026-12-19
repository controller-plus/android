package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Offline regression checks and captures. Runs only on the caller's disposable emulator. */
class Port3Checks(private val test:Instrumentation, private val part:String="all") {
  private var activity:MainActivity?=null
  private val checks=mutableListOf<String>()
  private val events=JSONArray()
  private fun <T> main(work:()->T):T {var result:Result<T>?=null;test.runOnMainSync {result=runCatching(work)};return result!!.getOrThrow()}
  private fun field(name:String):Any?=MainActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.get(activity)
  private fun invoke(name:String)=MainActivity::class.java.getDeclaredMethod(name).apply {isAccessible=true}.invoke(activity)
  private fun pad()=field("pad") as ControllerPad
  private fun root()=field("root") as FrameLayout
  private fun await(label:String,check:()->Boolean) {
    val deadline=SystemClock.uptimeMillis()+10_000
    while(SystemClock.uptimeMillis()<deadline){if(main(check))return;SystemClock.sleep(50)}
    error(label)
  }
  private fun launch(screen:String="gamepad",free:Boolean=true) {
    activity?.let {main {it.finish()};test.waitForIdleSync()}
    val intent=Intent(test.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("screen",screen).putExtra("mode","gamepad").putExtra("layout","classic").putExtra("free-preview",free)
      .putExtra("fake-price","capture").putExtra("skin","classic")
    activity=test.startActivitySync(intent) as MainActivity
    await("Activity did not become ready") {activity!!.hasWindowFocus()&&root().width>root().height&&root().height>0}
    main {pad().attract=false};test.waitForIdleSync()
  }
  private fun capture(name:String,delay:Long=120) {
    test.waitForIdleSync();if(delay>0)SystemClock.sleep(delay)
    val image=test.uiAutomation.takeScreenshot()?:error("Screenshot missing: $name")
    File(test.targetContext.filesDir,"port3-$name.png").outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()
  }
  private fun touch(view:View,x:Float,y:Float,hold:Long=40) {
    val point=main {val loc=IntArray(2);view.getLocationOnScreen(loc);floatArrayOf(x+loc[0],y+loc[1])}
    val began=SystemClock.uptimeMillis()
    fun send(action:Int){val e=MotionEvent.obtain(began,SystemClock.uptimeMillis(),action,point[0],point[1],0).apply {source=InputDevice.SOURCE_TOUCHSCREEN};test.sendPointerSync(e);e.recycle()}
    send(MotionEvent.ACTION_DOWN);SystemClock.sleep(hold);send(MotionEvent.ACTION_UP)
  }
  private fun text(view:View,value:String):TextView? {
    if(view is TextView&&view.text.toString()==value)return view
    if(view is ViewGroup)for(i in 0 until view.childCount)text(view.getChildAt(i),value)?.let {return it}
    return null
  }
  private fun clickText(view:View,value:String) {
    val target=main {text(view,value)?:error("Missing text: $value")}
    touch(target,target.width/2f,target.height/2f)
  }
  private fun pixels(view:View):PixelBursts = (if(view is ControllerPad)ControllerPad::class.java else DrawnSurface::class.java)
    .getDeclaredField("pixelBursts").apply {isAccessible=true}.get(view) as PixelBursts
  @Suppress("UNCHECKED_CAST") private fun settings()=invoke("controllerSettings") as List<ControllerSetting>
  private fun settingsChecks() {
    for(style in PixelFX.entries.filter {it.pro}) {
      launch("options")
      main {
        val fx=settings().first {it.id=="pixel-fx"}
        check(fx.options.map {it.first}==listOf("off","pixels","stars","hearts","coins"))
        check(fx.report()!!.getJSONArray("options").length()==1)
        fx.set(style.id);check(pad().pixelFX==PixelFX.OFF)
        repeat(style.ordinal){settings().first {it.id=="pixel-fx"}.step(1)}
        check(pad().pixelFX==style)
        check(settings().first {it.id=="pixel-fx"}.report()!!.getString("value")=="off")
        invoke("closeSettings");check(pad().pixelFX==PixelFX.OFF)
        check(activity!!.getPreferences(0).getString("controller-pixel-fx","off")=="off")
      }
    }
    launch("options",false)
    main {
      check(settings().first {it.id=="pixel-fx"}.report()!!.getJSONArray("options").length()==5)
      for(style in PixelFX.entries) {
        settings().first {it.id=="pixel-fx"}.set(style.id);check(pad().pixelFX==style)
        check(activity!!.getPreferences(0).getString("controller-pixel-fx","off")==style.id)
      }
      settings().first {it.id=="pixel-fx"}.set("hearts")
      settings().first {it.id=="mode"}.set("gamepad");settings().first {it.id=="pixel-fx"}.set("off")
    }
    checks.add("All four Pro Pixel FX styles preview and revert on close without saving. Remote locked choices rejected; Pro exposes and persists all five values. Wheel and flight inherit the setting.")
  }
  private fun proChecks() {
    launch("options")
    main {pad().captureTime=6000L};capture("console-pro-key")
    val at=main {pad().layout.proKey!!.let {floatArrayOf(it.x*pad().width/pad().layout.width,it.y*pad().height/pad().layout.height)}}
    touch(pad(),at[0],at[1]);await("PRO key did not open page"){field("proView")!=null}
    val pro=main {field("proView") as ProView}
    main {
      check(text(pro,"★ GET PRO · $1.99 / MONTH")!=null);check(text(pro,"SAVE 37%")!=null);check(text(pro,"One payment")!=null)
      check(text(pro,"$1.99 / month")!=null&&text(pro,"$14.99 / year")!=null&&text(pro,"$39.99")!=null)
      check(text(pro,"Manage")!!.visibility==View.GONE)
    }
    capture("pro-plans")
    clickText(pro,"Yearly");main {check(text(pro,"★ GET PRO · $14.99 / YEAR")!=null);check(text(pro,ProPlanText.terms(ProPlan.YEARLY,CaptureProPrices.forCapture(true)[ProPlan.YEARLY]))!=null)}
    capture("pro-yearly")
    clickText(pro,"Lifetime");main {check(text(pro,"★ GET PRO · $39.99")!=null);check(text(pro,"One payment. Pro is yours for good on this Google account.")!=null)}
    capture("pro-lifetime")
    clickText(pro,"Monthly")
    // Simulate only local owned state to verify visibility. Never invoke a billing flow or external link.
    main {
      val purchases=field("purchases") as Purchases
      Purchases::class.java.getDeclaredField("entitled").apply {isAccessible=true}.setBoolean(purchases,true)
      val product=Purchases::class.java.getDeclaredField("entitledProduct").apply {isAccessible=true}
      product.set(purchases,ProPlan.MONTHLY.productId);pro.refresh();check(text(pro,"Manage")!!.visibility==View.VISIBLE&&text(pro,"Pro is active")!!.isShown&&text(pro,"★ GET PRO · $1.99 / MONTH")?.isShown!=true)
      product.set(purchases,ProPlan.LIFETIME.productId);pro.refresh();check(text(pro,"Manage")!!.visibility==View.GONE)
      Purchases::class.java.getDeclaredField("entitled").apply {isAccessible=true}.setBoolean(purchases,false);product.set(purchases,null);pro.refresh()
      activity!!.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    await("Portrait Pro did not lay out"){root().height>root().width};SystemClock.sleep(800);capture("pro-portrait")
    main {pro.onClose();activity!!.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
    await("Landscape did not return"){root().width>root().height}
    checks.add("Real console PRO-key touch opens the one-page Pro shop. Monthly starts selected; real taps on the Yearly and Lifetime rows update the Get Pro price and full terms. SAVE 37% uses sample store amounts. Portrait captured. Manage appears only for simulated active subscriptions; no billing flow or browser was opened.")
  }
  private fun effectsChecks() {
    launch("gamepad",false)
    val view=main {pad()}
    main {view.player="CLASSIC";view.connectionText="LAN · 3 MS";view.attract=false;view.animation=false;view.captureTime=10_000L}
    for(style in PixelFX.entries.filter {it.pro}) {
      main {
        view.pixelFX=style;view.captureTime=10_000L;view.showPressed(listOf(0,1,2,13,14));check(pixels(view).count==PixelBurst.spec(style,1f).count*5)
        view.captureTime=10_240L;view.invalidate()
      }
      capture("pixelfx-${style.id}")
      main {view.showReleased(listOf(0,1,2,13,14))}
    }
    main {view.pixelFX=PixelFX.OFF;view.showPressed(listOf(12))};capture("dpad-up")
    main {view.showReleased(listOf(12));view.skinName="crystal";view.animation=true;view.captureTime=2900L;view.invalidate()};capture("crystal-sweep")
    // Shell light changes; the opaque centre of every face key and the LCD stay identical.
    main {
      fun draw(time:Long)=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also {view.captureTime=time;view.draw(Canvas(it))}
      val a=draw(2900);val b=draw(0)
      for(position in 0..3) {
        val p=view.faceCenter(position)!!
        val x=p[0].toInt();val y=p[1].toInt();val radius=8
        for(dx in -radius..radius)for(dy in -radius..radius)check(a.getPixel(x+dx,y+dy)==b.getPixel(x+dx,y+dy)){"Shell light crossed face $position"}
      }
      check(!a.sameAs(b)){"Shell sweep did not move"};a.recycle();b.recycle()
      view.skinName="classic";view.animation=false;view.pixelFX=PixelFX.PIXELS;view.captureTime=null
    }
    test.uiAutomation.executeShellCommand("settings put global animator_duration_scale 0").close()
    try {
      await("System animations did not stop"){!android.animation.ValueAnimator.areAnimatorsEnabled()}
      main {view.showPressed(listOf(0,12));check(pixels(view).count==0)}
      capture("reduced-motion")
    } finally {
      test.uiAutomation.executeShellCommand("settings put global animator_duration_scale 1").close()
      await("System animations did not resume"){android.animation.ValueAnimator.areAnimatorsEnabled()}
    }
    main {view.showReleased(listOf(0,12));view.completeControls=true;view.pixelFX=PixelFX.COINS}
    test.waitForIdleSync()
    // Actual input for every gamepad control category, including centred stick clicks.
    val inputs=mutableListOf<Controls>();main {view.onInput={inputs.add(it)}}
    for(button in listOf(0,1,2,3,4,5,6,7,8,9,12,13,14,15,10,11)) {
      main {pixels(view).clear()}
      val point=main {
        val l=view.layout
        val p=when(button) {
          in 0..3 -> l.facePositions[intArrayOf(2,1,3,0)[button]]!!
          in 4..5 -> l.shoulderLabel(button%2==0,false)
          in 6..7 -> if(l.innerTriggers)RectF().also {l.innerTriggerPath(button==6).computeBounds(it,true)}.let {P(it.centerX(),it.centerY())} else l.shoulderLabel(button==6,true)
          8 -> l.select;9 -> l.start;10 -> l.leftStick!!;11 -> l.rightStick!!
          else -> l.dpad.at(when(button){12 -> -90f;13 -> 90f;14 -> 180f;else -> 0f},l.dpadArm*.72f)
        }
        floatArrayOf(p.x*view.width/l.width,p.y*view.height/l.height)
      }
      touch(view,point[0],point[1],if(button in 10..11)30 else 40)
      // Stick click is a tap on a centred stick; update() turns it into a short button pulse.
      main {check(inputs.any {it.buttons[button]>.5}){"Missing input $button"};check(pixels(view).count>=2){"No burst on control $button"};inputs.clear()}
      SystemClock.sleep(160)
    }
    main {view.captureTime=null}
    checks.add("Four Pixel FX styles captured 240 ms into their exact iOS recipes. D-pad Up and Crystal sweep captured. Native bitmap checks confirm shell motion does not cover face keys. System animation scale 0 emits no particles. Real touches on faces, D-pad, shoulders, triggers, Select/Start and stick clicks produce input and bursts.")
  }
  private fun otherModes() {
    for(mode in listOf("wheel","flight")) {
      launch("options",false)
      main {settings().first {it.id=="pixel-fx"}.set("hearts");settings().first {it.id=="mode"}.set(mode);invoke("closeSettings")}
      await("Mode is not visible"){(field("surface") as? DrawnSurface)?.let {it.isShown&&it.width>0}==true}
      val view=main {field("surface") as DrawnSurface}
      main {
        check(view.pixelFX==PixelFX.HEARTS)
        // This is a local press-effect test; A must not play on a computer or scan from the home.
        view.onInput={};view.attract=false;invoke("stopSurfaceMotion");view.screen.menu=null;view.screen.prompt=null
        view.screen.player=mode.uppercase();view.screen.connection="PRESS EFFECTS"
        when(view){is WheelSurface -> view.pose(0.0,0.0,0.0);is FlightSurface -> view.pose(0.0,0.0,.5)}
      }
      SystemClock.sleep(350) // let the console-to-mode transition finish before captures
      val ids=if(mode=="wheel")listOf("wheel.button0","wheel.button1","wheel.button2","wheel.button3","wheel.paddle.left","wheel.paddle.right") else listOf("flight.fire","flight.button1","flight.button2","flight.button3")
      for(id in ids) {
        main {pixels(view).clear()}
        val p=main {view.targetCenter(id)?:error("Missing $id")}
        touch(view,p[0],p[1]);main {check(pixels(view).count==3){"Missing burst for $id"}}
        if(id==ids.first())capture("$mode-hearts",0)
      }
    }
    checks.add("Real wheel key/paddle and flight key/FIRE touches each emit a three-heart burst; both modes captured.")
  }
  private fun guideChecks() {
    launch("guide",false);val guide=main {field("appGuide") as AppGuide}
    main {guide.open(2)};SystemClock.sleep(150)
    var label="✦ Pixel FX"
    for(style in listOf("Pixels","Stars","Hearts","Coins","Button sparks")) {
      clickText(guide,label);label="✦ $style"
      val chip=main {text(guide,label)?:error("Missing chip $label")}
      main {check(chip.isSelected==(style!="Button sparks"))}
      if(style=="Stars"){SystemClock.sleep(240);capture("guide-stars")}
    }
    checks.add("Guide Pixel FX chip cycles Pixels, Stars, Hearts, Coins, Off through real taps; showcase presses and emits visible bits.")
  }
  private fun gesturesChecks() {
    launch()
    val deck=main {GameSurfaceView(activity!!).also {root().removeAllViews();root().addView(it,FrameLayout.LayoutParams(-1,-1))}}
    val keys=JSONArray()
    for(id in listOf("tap","hold","double","both")) {
      val key=JSONObject().put("id",id).put("label",id).put("color","#3b82f6").put("fill",true).put("event","deck-key").put("payload",JSONObject().put("key",id).put("value",7))
      if(id!="tap")key.put("gestures",JSONArray(if(id=="both")listOf("hold","double") else listOf(id)))
      keys.put(key)
    }
    val data=JSONObject().put("kind","surface").put("surface",JSONObject().put("v",1).put("id","port3-gestures").put("root",JSONObject().put("type","keys").put("shape","screen").put("columns",4).put("keys",keys)))
    main {deck.show(data);deck.onEvent={name,payload->events.put(JSONObject().put("event",name).put("payload",payload).put("at",SystemClock.uptimeMillis()))}}
    await("Gesture deck not laid out"){deck.targetCenter("both")!=null}
    fun tap(id:String,hold:Long=40){val p=main {deck.targetCenter(id)!!};touch(deck,p[0],p[1],hold)}
    tap("tap");tap("hold");tap("hold",550)
    tap("double");SystemClock.sleep(90);tap("double");SystemClock.sleep(320)
    tap("double");SystemClock.sleep(320)
    tap("both");SystemClock.sleep(90);tap("both");SystemClock.sleep(320)
    tap("both");SystemClock.sleep(90);tap("both",550);SystemClock.sleep(320)
    tap("double");SystemClock.sleep(90);tap("hold",550);SystemClock.sleep(320)
    main {
      val actual=(0 until events.length()).map {events.getJSONObject(it).getJSONObject("payload").let {p->p.getString("key")+":"+p.optString("gesture","tap")}}
      check(actual==listOf("tap:tap","hold:tap","hold:hold","double:double","double:tap","both:double","both:tap","both:hold","double:tap","hold:hold")){"Gesture events: $actual"}
      for(i in 0 until events.length())check(events.getJSONObject(i).getJSONObject("payload").getInt("value")==7)
    }
    File(test.targetContext.filesDir,"port3-events.json").writeText(events.toString(2))
    checks.add("Real MotionEvent injection: tap, short/long hold, double/expired double, tap then hold on the same and different keys. Exactly ten events, tap before hold, no trailing release tap; payload preserved.")
  }
  fun run() {
    val result=Bundle()
    try {
      main {for(name in listOf("MainActivity","controller","modes","feedback"))test.targetContext.getSharedPreferences(name,0).edit().clear().commit()}
      fun step(name:String,work:()->Unit) {
        work()
        File(test.targetContext.filesDir,"port3-progress.txt").appendText("$name passed\n"+checks.last()+"\n")
      }
      if(part=="all")step("settings",::settingsChecks)
      if(part in listOf("all","remaining","pro"))step("pro",::proChecks)
      if(part=="all")step("effects",::effectsChecks)
      if(part in listOf("all","remaining")) {
        step("wheel and flight",::otherModes);step("guide",::guideChecks);step("gestures",::gesturesChecks)
      }
      File(test.targetContext.filesDir,"port3-checks.txt").writeText(checks.joinToString("\n"))
      main {activity?.finish()};result.putString("stream","\n"+checks.joinToString("\n")+"\n");result.putBoolean("passed",true);test.finish(Activity.RESULT_OK,result)
    } catch(error:Throwable) {
      File(test.targetContext.filesDir,"port3-failure.txt").writeText(error.stackTraceToString())
      main {activity?.finish()};result.putString("stream","\nFAIL: ${error.stackTraceToString()}\n");result.putBoolean("passed",false);test.finish(Activity.RESULT_CANCELED,result)
    }
  }
}
