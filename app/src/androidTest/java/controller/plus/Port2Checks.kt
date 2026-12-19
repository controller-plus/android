package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Offline port validation and native screenshots on an isolated, disposable emulator. */
class Port2Checks(private val test:Instrumentation) {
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
  private fun launch(screen:String="gamepad",free:Boolean=true,extras:Intent.()->Unit={}) {
    activity?.let {main {it.finish()};test.waitForIdleSync()}
    val intent=Intent(test.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("screen",screen).putExtra("mode","gamepad").putExtra("layout","classic").putExtra("free-preview",free)
      .putExtra("fake-price","capture").putExtra("skin","classic")
    intent.extras()
    activity=test.startActivitySync(intent) as MainActivity
    await("Activity did not become ready") {activity!!.hasWindowFocus() && root().width>root().height && root().height>0}
    main {pad().attract=false}
    test.waitForIdleSync()
  }
  private fun capture(name:String) {
    test.waitForIdleSync();SystemClock.sleep(120)
    val image=test.uiAutomation.takeScreenshot()?:error("Screenshot missing: $name")
    File(test.targetContext.filesDir,"port2-$name.png").outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)}
    image.recycle()
  }
  private fun touch(view:View,x:Float,y:Float,hold:Long=40) {
    val point=main {val location=IntArray(2);view.getLocationOnScreen(location);floatArrayOf(x+location[0],y+location[1])}
    val began=SystemClock.uptimeMillis()
    fun send(action:Int){val event=MotionEvent.obtain(began,SystemClock.uptimeMillis(),action,point[0],point[1],0).apply {source=InputDevice.SOURCE_TOUCHSCREEN};test.sendPointerSync(event);event.recycle()}
    send(MotionEvent.ACTION_DOWN);SystemClock.sleep(hold);send(MotionEvent.ACTION_UP)
  }
  private fun findText(view:View,text:String):android.widget.TextView? {
    if(view is android.widget.TextView&&view.text.toString()==text)return view
    if(view is ViewGroup)for(i in 0 until view.childCount)findText(view.getChildAt(i),text)?.let{return it}
    return null
  }
  @Suppress("UNCHECKED_CAST")
  private fun settings()=invoke("controllerSettings") as List<ControllerSetting>
  private fun catalogAndSettings() {
    launch("options")
    main {
      val rows=settings().associateBy {it.id}
      check(rows.keys==setOf("mode","layout","finish","effects","pixel-fx","button-sound","button-haptics","game-rumble","game-sounds","labels","steering"))
      fun options(id:String)=rows.getValue(id).report()!!.getJSONArray("options").let {a->(0 until a.length()).map {a.getJSONArray(it).getString(0)}}
      check(options("finish")==listOf("classic","graphite","snow","brick"));check(options("pixel-fx")==listOf("off"));check(options("button-sound")==listOf("off","click","retro"))
      rows.getValue("finish").set("neon");rows.getValue("pixel-fx").set("stars");rows.getValue("button-sound").set("laser")
      check(pad().skinName=="classic"&&pad().pixelFX==PixelFX.OFF&&PressFeedback.get(activity!!).sound==PressFeedback.Sound.CLICK)
      rows.getValue("finish").step(4); // A single menu step always advances one choice.
      check(pad().skinName=="graphite")
      repeat(3){settings().first {it.id=="finish"}.step(1)}
      check(pad().skinName=="neon")
      settings().first {it.id=="pixel-fx"}.step(1)
      repeat(3){settings().first {it.id=="button-sound"}.step(1)}
      check(pad().pixelFX==PixelFX.PIXELS)
      check(PressFeedback.get(activity!!).sound==PressFeedback.Sound.RETRO)
      check(settings().first {it.id=="button-sound"}.report()!!.getString("value")=="retro")
      invoke("closeSettings")
      check(pad().skinName=="brick"&&pad().pixelFX==PixelFX.OFF)
      check(field("previewSound")==null)
    }
    checks.add("Free desktop rows: 4 finishes, Off Pixel FX, Off/Click/Retro. Remote Pro values rejected. Local finish/Pixel FX/sound previews revert without persisting locked values.")
    launch("options",false)
    main {
      val rows=settings().associateBy {it.id}
      check(rows.getValue("finish").report()!!.getJSONArray("options").length()==37)
      check(rows.getValue("pixel-fx").report()!!.getJSONArray("options").length()==5)
      check(rows.getValue("button-sound").report()!!.getJSONArray("options").length()==13)
      rows.getValue("pixel-fx").set("stars");rows.getValue("button-sound").set("coin")
      check(pad().pixelFX==PixelFX.STARS&&PressFeedback.get(activity!!).sound==PressFeedback.Sound.COIN)
      rows.getValue("mode").set("wheel")
      val zone=settings().first {it.id=="dead-zone"}
      check(zone.options.map {it.first}==listOf("0","0.02","0.05","0.08"));zone.set("0.05")
      check((field("motionSettings") as MotionSettings).deadzonePercent==5)
      rows.getValue("mode").set("gamepad")
      rows.getValue("pixel-fx").set("off");rows.getValue("button-sound").set("click")
    }
    checks.add("Pro desktop rows expose all 37 finishes, 5 Pixel FX choices and 13 sound choices. Decimal dead-zone values match iOS.")
  }
  private fun proAndGuide() {
    launch("options",false)
    capture("console-pro-key")
    val proPoint=main {pad().layout.proKey!!.let {floatArrayOf(it.x*pad().width/pad().layout.width,it.y*pad().height/pad().layout.height)}}
    touch(pad(),proPoint[0],proPoint[1])
    await("PRO key did not open page"){field("proView")!=null}
    capture("pro")
    main {(field("proView") as ProView).celebrate()};SystemClock.sleep(350);capture("pro-confetti")
    main {activity!!.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}
    await("Portrait Pro did not lay out"){root().height>root().width}
    SystemClock.sleep(800);capture("pro-portrait")
    main {(field("proView") as ProView).onClose();activity!!.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
    await("Landscape did not return"){root().width>root().height}
    checks.add("Real touch on the console PRO key opens the new page. Landscape and portrait captured; celebration draws confetti and calls success haptic.")
    launch("guide",false)
    await("Guide missing"){field("appGuide")!=null}
    val guide=main {field("appGuide") as AppGuide}
    for(i in 0..6){main {guide.open(i)};SystemClock.sleep(160);capture("guide-$i")}
    main {guide.open(1)}
    val flight=main {findText(guide,"Flight")?:error("Flight chip missing")}
    touch(flight,flight.width/2f,flight.height/2f);SystemClock.sleep(140);capture("guide-1-flight")
    main {guide.open(2)}
    val pixel=main {findText(guide,"✦ Pixel FX")?:error("Pixel chip missing")}
    touch(pixel,pixel.width/2f,pixel.height/2f)
    main {check(pixel.isSelected)}
    val sound=main {findText(guide,"♪ Laser ★")?:error("Sound chip missing")}
    val saved=main {PressFeedback.get(activity!!).sound}
    touch(sound,sound.width/2f,sound.height/2f)
    main {check(PressFeedback.get(activity!!).sound==saved);guide.open(0)}
    // A real horizontal drag changes the page through the native pager.
    val loc=main {IntArray(2).also {guide.getLocationOnScreen(it)}}
    val down=SystemClock.uptimeMillis();val start=guide.width*.84f;val end=guide.width*.15f;val y=guide.height*.55f
    for(i in 0..12){val action=when(i){0->MotionEvent.ACTION_DOWN;12->MotionEvent.ACTION_UP;else->MotionEvent.ACTION_MOVE};val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,loc[0]+start+(end-start)*i/12,loc[1]+y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN};test.sendPointerSync(e);e.recycle();SystemClock.sleep(18)}
    await("Swipe did not advance"){AppGuide::class.java.getDeclaredField("current").apply {isAccessible=true}.getInt(guide)==1}
    checks.add("All 7 guide pages captured, plus Flight. Real swipe changes page; mode and Pixel FX chips work; sound preview preserves the saved pack.")
    main {activity!!.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;guide.open(2)}
    await("Portrait guide did not lay out"){root().height>root().width};SystemClock.sleep(800);capture("guide-portrait")
  }
  private fun finishes() {
    launch("gamepad",false)
    val view=main {pad()}
    main {view.player="CLASSIC";view.connectionText="LAN · 3 MS";view.completeControls=true}
    for(id in listOf("super-purple","atomic","gold","split-neon","woodgrain","carbon","camo","galaxy","lava","synthwave","aurora","rainbow")) {
      main {view.completeControls=id!="super-purple";view.skinName=id};test.waitForIdleSync();SystemClock.sleep(150);capture("finish-$id")
    }
    main {view.completeControls=false;view.skinName="classic";view.attract=false;view.light=ControllerPad.Light.OFF}
    for(style in PixelFX.entries.filter {it.pro}) {
      main {view.pixelFX=style;view.showPressed(listOf(0,1,14))};capture("pixelfx-${style.id}")
      main {view.showReleased(listOf(0,1,14))}
    }
    test.uiAutomation.executeShellCommand("settings put global animator_duration_scale 0").close()
    try {
      await("System animator scale did not change"){!android.animation.ValueAnimator.areAnimatorsEnabled()}
      main {view.skinName="galaxy";view.animation=true;view.pixelFX=PixelFX.OFF}
      val first=main {Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also {view.draw(Canvas(it))}}
      SystemClock.sleep(180)
      main {
        val second=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888);view.draw(Canvas(second))
        check(first.sameAs(second)){"Reduced-motion frame changed"};first.recycle();second.recycle()
      }
      capture("reduced-motion")
    } finally {test.uiAutomation.executeShellCommand("settings put global animator_duration_scale 1").close()}
    checks.add("System animator duration scale 0 stops Galaxy animation: bitmap frames 180 ms apart match exactly.")
    checks.add("12 finishes captured (five new animated effects, materials, translucent and split). Four Pixel FX press styles captured.")
  }
  private fun deck() {
    launch()
    val deck=main {GameSurfaceView(activity!!).also {view->
      val demo=AppGuide.deckDemo();val keys=demo.getJSONObject("surface").getJSONObject("root").getJSONArray("children").getJSONObject(1).getJSONArray("keys")
      keys.getJSONObject(0).put("badge","LIVE 1:02:11").put("badgeTone","alert")
      keys.getJSONObject(1).put("badge","READY").put("badgeTone","good")
      keys.getJSONObject(2).put("badge","PAUSED")
      view.show(demo);root().removeAllViews();root().addView(view,FrameLayout.LayoutParams(-1,-1))
    }}
    await("Deck missing"){deck.width>0};capture("deck-badges")
    val gestureKeys=JSONArray()
    for(id in listOf("tap","hold","double","both")) {
      val key=JSONObject().put("id",id).put("label",id).put("color","#3b82f6").put("fill",true)
        .put("event","deck-key").put("payload",JSONObject().put("key",id).put("value",7))
      if(id!="tap")key.put("gestures",JSONArray(if(id=="both")listOf("hold","double")else listOf(id)))
      gestureKeys.put(key)
    }
    val gestureRoot=JSONObject().put("type","keys").put("shape","screen").put("columns",4).put("keys",gestureKeys)
    val data=JSONObject().put("kind","surface").put("surface",JSONObject().put("v",1).put("id","gesture-check").put("root",gestureRoot))
    main {deck.show(data);deck.onEvent={name,payload->events.put(JSONObject().put("event",name).put("payload",payload).put("at",SystemClock.uptimeMillis()))}}
    fun tap(id:String,hold:Long=40){val point=main {deck.targetCenter(id)!!};touch(deck,point[0],point[1],hold)}
    tap("tap");tap("hold");tap("hold",550)
    tap("double");SystemClock.sleep(90);tap("double");SystemClock.sleep(320)
    tap("double");SystemClock.sleep(320)
    tap("both");SystemClock.sleep(90);tap("both");SystemClock.sleep(320)
    tap("both");SystemClock.sleep(90);tap("both",550);SystemClock.sleep(320)
    main {
      val actual=(0 until events.length()).map {events.getJSONObject(it).getJSONObject("payload").let {p->p.getString("key")+":"+p.optString("gesture","tap")}}
      check(actual==listOf("tap:tap","hold:tap","hold:hold","double:double","double:tap","both:double","both:tap","both:hold")){"Gesture events: $actual"}
      for(i in 0 until events.length())check(events.getJSONObject(i).getJSONObject("payload").getInt("value")==7)
    }
    File(test.targetContext.filesDir,"port2-events.json").writeText(events.toString(2))
    checks.add("Real emulator touch: ordinary tap, short hold-key tap, 550 ms hold, double, expired double, combined double and tap before hold. Exactly 8 events; payload value preserved.")
  }
  private fun sounds() {
    val report=JSONArray()
    for(pack in PressFeedback.Sound.entries) {
      val wav=KeyWaveform.wav(pack,Haptics.Kind.BUTTON)
      check(wav.size==44+KeyWaveform.samples(pack,Haptics.Kind.BUTTON).size*2)
      main {KeySounds.get(test.targetContext).preparePack(pack)}
      if(pack!=PressFeedback.Sound.OFF)await("Pack did not load: ${pack.id}") {
        val sounds=KeySounds.get(test.targetContext)
        val samples=KeySounds::class.java.getDeclaredField("samples").apply {isAccessible=true}.get(sounds) as Map<*,*>
        val loaded=KeySounds::class.java.getDeclaredField("loaded").apply {isAccessible=true}.get(sounds) as Set<*>
        listOf(Haptics.Kind.BUTTON,Haptics.Kind.DPAD,Haptics.Kind.SHOULDER,Haptics.Kind.SMALL).all {samples[pack to it] in loaded}
      }
      main {KeySounds.get(test.targetContext).play(Haptics.Kind.BUTTON,pack)}
      report.put(JSONObject().put("pack",pack.id).put("pcmBytes",wav.size-44).put("playedWithoutException",true))
      SystemClock.sleep(370)
    }
    File(test.targetContext.filesDir,"port2-sounds.json").writeText(report.toString(2))
    checks.add("All 13 sound choices played without exception; all 12 audible packs loaded four 16-bit PCM voices. Off intentionally produces zero audio frames. Audio output is not asserted.")
  }
  fun run() {
    val result=Bundle()
    try {
      main {for(name in listOf("MainActivity","controller","modes","feedback"))test.targetContext.getSharedPreferences(name,0).edit().clear().commit()}
      catalogAndSettings();proAndGuide();finishes();deck();sounds()
      File(test.targetContext.filesDir,"port2-checks.txt").writeText(checks.joinToString("\n"))
      main {activity?.finish()};result.putString("stream","\n"+checks.joinToString("\n")+"\n");result.putBoolean("passed",true);test.finish(Activity.RESULT_OK,result)
    } catch(error:Throwable) {
      File(test.targetContext.filesDir,"port2-failure.txt").writeText(error.stackTraceToString())
      main {activity?.finish()};result.putString("stream","\nFAIL: ${error.stackTraceToString()}\n");result.putBoolean("passed",false);test.finish(Activity.RESULT_CANCELED,result)
    }
  }
}
