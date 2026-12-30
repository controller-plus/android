package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.*
import android.os.*
import android.view.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import kotlin.math.*

/** Native Remote polish checks, injected Android-format motion and one loopback-only game. */
class RemoteV2Instrumentation:Instrumentation() {
  private var activity:MainActivity?=null
  private val checks=JSONArray()
  private val captures=JSONArray()
  private val measurements=JSONArray()
  private var relay:LookRelay?=null
  private var part="all"
  private var orientation="both"
  override fun onCreate(args:Bundle?){super.onCreate(args);part=args?.getString("part")?:part;orientation=args?.getString("orientation")?:orientation;start()}
  private fun <T> main(work:()->T):T {
    var result:Result<T>?=null;runOnMainSync {result=runCatching(work)};return result!!.getOrThrow()
  }
  private fun field(name:String)=activity!!.javaClass.getDeclaredField(name).apply {isAccessible=true}.get(activity)
  private fun call(name:String,vararg args:Any?)=activity!!.javaClass.declaredMethods.first {it.name==name&&it.parameterCount==args.size}.apply {isAccessible=true}.invoke(activity,*args)
  private fun remote()=field("surface") as RemoteSurface
  private fun sensors()=field("remoteSensors") as RemoteSensors
  private fun session()=field("session") as ControllerSession
  private fun shell(command:String)=uiAutomation.executeShellCommand(command).use {FileInputStream(it.fileDescriptor).bufferedReader().readText()}
  private fun await(label:String,test:()->Boolean) {
    val end=SystemClock.uptimeMillis()+15000
    while(SystemClock.uptimeMillis()<end){if(test())return;SystemClock.sleep(50)}
    error("Timed out: $label")
  }
  private fun closeActivity() {
    activity?.let {old->main {old.finish()};await("activity destroyed"){main {old.isDestroyed}}}
    activity=null
  }
  private fun launch(w:Int=390,h:Int=844,join:String?=null) {
    closeActivity()
    shell("wm size ${min(w,h)*2}x${max(w,h)*2}");shell("wm density 320")
    check(uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0))
    main {
      targetContext.getSharedPreferences("modes",0).edit().clear().putBoolean("remote.motion",false).commit()
      targetContext.getSharedPreferences("controller",0).edit().clear().commit()
      PressFeedback.get(targetContext).sound=PressFeedback.Sound.OFF
    }
    activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("mode","remote").putExtra("skin","classic").putExtra("show-controller",true).putExtra("effects",false)) as MainActivity
    await("Remote ready before rotation"){main {val v=field("surface") as? RemoteSurface;v!=null&&v.width>0&&!v.isLayoutRequested&&activity!!.hasWindowFocus()}}
    // Rotate the running Activity through Android's user setting; startup can reset a prelaunch request.
    check(uiAutomation.setRotation(if(w>h)UiAutomation.ROTATION_FREEZE_90 else UiAutomation.ROTATION_FREEZE_0))
    shell("wm user-rotation lock ${if(w>h)1 else 0}")
    await("$w x $h controller"){main {
      val v=field("surface") as? RemoteSurface
      v!=null&&v.width>0&&!v.isLayoutRequested&&activity!!.hasWindowFocus()&&abs(v.width/v.resources.displayMetrics.density-w)<2
    }}
    check(main {activity!!.requestedOrientation==ActivityInfo.SCREEN_ORIENTATION_FULL_USER}){"Remote still locks orientation"}
    if(join!=null) {
      main {activity!!.getPreferences(0).edit().putString("name","Motion QA").commit();call("join",join,"qr")}
      await("loopback game"){main {session().indicator.light==ConnectionIndicator.Light.CONNECTED}}
    }
    main {call("stopSurfaceMotion");(field("root") as View).removeCallbacks(field("motionReport") as Runnable);remote().attract=false;(field("pad") as ControllerPad).attract=false}
    waitForIdleSync()
  }
  private fun bitmap(view:View)=main {Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also {view.draw(Canvas(it))}}
  private fun capture(name:String,root:Boolean=false) {
    waitForIdleSync()
    val image=bitmap(main {if(root)field("root") as View else remote()})
    val file="remote-v2-polish-$name.png"
    File(targetContext.filesDir,file).outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)}
    image.recycle();captures.put(file)
  }
  private fun axis(index:Int,radians:Double)=DoubleArray(4).apply {this[index]=sin(radians/2);this[3]=cos(radians/2)}
  private fun pose(yaw:Double,pitch:Double=1.05,roll:Double=.12)=RemoteMotion.multiply(axis(2,-yaw),RemoteMotion.multiply(axis(0,pitch),axis(1,roll)))
  private fun inject(t:Double,q:DoubleArray,g:DoubleArray=doubleArrayOf(.4,-.2,.7),a:DoubleArray=doubleArrayOf(.15,-.1,.25))=main {injectOnMain(t,q,g,a)}
  private fun injectOnMain(t:Double,q:DoubleArray,g:DoubleArray,a:DoubleArray) {
    val time=max(t,(sensors().latest?.t?:0.0)+.001)
    val androidQ=RemoteMotion.androidOrientation(q.map{it.toFloat()}.toFloatArray())
    val androidA=RemoteMotion.androidAcceleration(a.map{(it*9.80665).toFloat()}.toFloatArray())
    sensors().injectForTest(time,androidQ,g,androidA);remote().sample(sensors().latest)
  }
  private fun replay() {
    main {(field("remotePreferences") as RemotePreferences).motion=true;remote().motionEnabled=true}
    val now=SystemClock.uptimeMillis().toDouble()
    main {for(i in 0..240) {
      val phase=i/60.0
      injectOnMain(now-4000+i*16.0,pose(phase*.3),doubleArrayOf(1.8*sin(phase*3),1.4*cos(phase*2),sin(phase*4)),
        doubleArrayOf(.35*sin(phase*4),.25*cos(phase*3),.45*sin(phase*2)))
    }
    call("reportMotion")}
  }
  private fun point(id:String)=main {
    val v=remote();val p=v.targetCenter(id)?:error("No $id target")
    val xy=IntArray(2);v.getLocationOnScreen(xy);floatArrayOf(p[0]+xy[0],p[1]+xy[1])
  }
  private fun touch(action:Int,p:FloatArray,began:Long) {
    val e=MotionEvent.obtain(began,SystemClock.uptimeMillis(),action,p[0],p[1],0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
    sendPointerSync(e);e.recycle()
  }
  private fun tap(id:String,hold:Long=0) {
    val p=point(id);val began=SystemClock.uptimeMillis();touch(MotionEvent.ACTION_DOWN,p,began)
    if(hold>0)SystemClock.sleep(hold)
    touch(MotionEvent.ACTION_UP,p,began);waitForIdleSync()
  }
  private fun page(target:RemoteTelemetry.Page) {
    repeat(3){if(main {remote().telemetry.page}!=target)tap("remote.view")}
    check(main {remote().telemetry.page==target})
  }
  private fun graphPixels() {
    val glass=main {remote().motionGlass};val image=bitmap(glass);val counts=IntArray(3)
    val d=glass.resources.displayMetrics.density
    val readingBottom=main {glass.drawnInk.filter {it.numeric}.maxOf {it.bounds.bottom}}
    for(y in ((readingBottom+2)*d).toInt() until image.height-(21*d).toInt())for(x in (22*d).toInt() until image.width-(8*d).toInt()) {
      val v=image.getPixel(x,y);val r=Color.red(v);val g=Color.green(v);val b=Color.blue(v)
      if(r>100&&g<80&&b<80&&r>g*2)counts[0]++
      if(g>55&&r<65&&b<65&&g>r*1.4)counts[1]++
      if(b>85&&r<90&&g<105&&b>g*1.4)counts[2]++
    }
    image.recycle();check(counts.all {it>8}){"Missing axis trace pixels: ${counts.toList()}"}
  }
  private fun inkCheck(name:String,live:Boolean=true) {
    val glass=main {remote().motionGlass};bitmap(glass).recycle()
    main {
      val ink=glass.drawnInk
      for(item in ink) {
        check(item.size>=if(item.numeric)12f else 10f){"$name small ${item.text}: ${item.size}"}
        check(item.bounds.left>=4&&item.bounds.right<=glass.width/glass.resources.displayMetrics.density-4&&
          item.bounds.top>=3&&item.bounds.bottom<=glass.height/glass.resources.displayMetrics.density-3){"$name clipped ${item.text}: ${item.bounds}"}
      }
      if(live&&remote().telemetry.page!=RemoteTelemetry.Page.POSE) {
        val numbers=ink.filter {it.numeric};check(numbers.size==3)
        for((i,a) in numbers.withIndex()) {
          val cell=(glass.width/glass.resources.displayMetrics.density-20)/3
          val left=6+i*(cell+4)
          check(a.bounds.left>=left&&a.bounds.right<=left+cell){"$name reading crosses its labelled cell: ${a.text}, ink=${a.bounds}, cell=$left..${left+cell}, width=${glass.width/glass.resources.displayMetrics.density}"}
          for(b in numbers.drop(i+1))check(!RectF.intersects(a.bounds,b.bounds)){"$name readings overlap"}
        }
      }
      measurements.put(JSONObject().put("case",name).put("glassWidth",glass.width/glass.resources.displayMetrics.density)
        .put("glassHeight",glass.height/glass.resources.displayMetrics.density).put("ink",JSONArray(ink.map {item->JSONObject()
          .put("text",item.text).put("size",item.size).put("numeric",item.numeric).put("bounds",item.bounds.toString())})))
    }
  }
  private fun geometryCheck(w:Int,h:Int,config:RemoteConfig) = main {
    val v=remote();val l=v.remoteLayout
    val keys=listOf(l.centerKey,l.pageKey,l.motionKey,l.menuKey)
    for(key in keys)check(key.width()>=43.999f&&key.height()>=43.999f)
    for(box in listOf(l.lcd,l.aim,l.deck)+keys)check(box.left>=l.left&&box.right<=l.right&&box.top>=l.top&&box.bottom<=l.bottom)
    val paintedShell=Path();android.graphics.Paint().apply {style=android.graphics.Paint.Style.FILL_AND_STROKE;strokeWidth=6f}.getFillPath(v.shellPath(),paintedShell)
    for((name,path) in listOf("status bezel" to Kit.rect(l.lcd.rect().apply {inset(-7f,-7f)},14f),"motion bezel" to Kit.rect(l.aim.rect(),14f),"deck" to v.deckPath())) {
      val outside=Path();check(outside.op(path,paintedShell,Path.Op.DIFFERENCE));check(outside.isEmpty){"$name crosses painted shell: $w x $h $config"}
    }
    val deck=v.deckPath()
    for((p,r) in l.wells) {
      val circle=Kit.circle(p.x,p.y,r+16);val outside=Path();check(outside.op(circle,deck,Path.Op.DIFFERENCE));check(outside.isEmpty){"Deck clearance: $w x $h $config"}
    }
    check(v.targetCenter("calibrate")!=null&&v.targetCenter("remote.view")!=null&&v.targetCenter("remote.motion.toggle")!=null)
    check(v.screen.style==LCDScreen.Style(Color.rgb(184,198,162),Color.rgb(32,51,35),false))
  }
  private fun layoutAndPixels() {
    for((w,h)in listOf(320 to 568,390 to 844,430 to 932,568 to 320,844 to 390,932 to 430).filter {orientation!="landscape"||it.first>it.second}) {
      for(hand in listOf("right","left"))for(buttons in 1..2)for(stick in listOf(false,true)) {
        launch(w,h)
        val config=RemoteConfig(hand,buttons,stick)
        main {remote().config=config};waitForIdleSync()
        geometryCheck(w,h,config);replay()
        for(p in RemoteTelemetry.Page.entries) {
          page(p);val name="${w}x$h-$hand-$buttons-${if(stick)"stick" else "buttons"}-${p.name.lowercase()}"
          if(p!=RemoteTelemetry.Page.POSE)graphPixels()
          inkCheck(name);capture(name)
        }
        inject(SystemClock.uptimeMillis().toDouble(),pose(.3),doubleArrayOf(100.0,-100.0,100.0),doubleArrayOf(-100.0,100.0,-100.0))
        for(p in listOf(RemoteTelemetry.Page.RATE,RemoteTelemetry.Page.ACCEL)) {
          page(p);inkCheck("${w}x$h-$hand-$buttons-$stick-${p.name}-full-range")
          if(hand=="right"&&buttons==2&&!stick)capture("full-range-${w}x$h-${p.name.lowercase()}")
        }
        if(buttons==2&&!stick) {
          page(RemoteTelemetry.Page.POSE)
          inject(SystemClock.uptimeMillis().toDouble(),doubleArrayOf(0.0,0.0,0.0,1.0));tap("calibrate");SystemClock.sleep(360)
          for(i in 0..2) {
            val q=axis(i,PI/2);inject(SystemClock.uptimeMillis().toDouble(),q)
            main {check(remote().telemetry.current!!.motion.getValue("orientation").zip(q).all {abs(it.first-it.second)<1e-6})}
            val name="${w}x$h-$hand-axis-${listOf("x","y","z")[i]}90";inkCheck(name);capture(name)
          }
        }
      }
      checks.put("$w x $h: 24 native page/configuration captures, 6 cardinal poses; 44 dp keys, 12 dp readings, 10 dp essential text, olive glass and padded deck paths passed")
    }
  }
  private data class CenterCase(val id:String,val raw:DoubleArray,val expected:DoubleArray)
  private val centerCases=listOf(
    CenterCase("upright_forward",doubleArrayOf(.707107,0.0,0.0,.707107),doubleArrayOf(.707107,0.0,0.0,.707107)),
    CenterCase("upright_turned_90",doubleArrayOf(.5,.5,.5,.5),doubleArrayOf(.707107,0.0,0.0,.707107)),
    CenterCase("flat_turned_90",doubleArrayOf(0.0,0.0,.707107,.707107),doubleArrayOf(0.0,0.0,0.0,1.0)),
    CenterCase("upright_leaning_toward_player_10",doubleArrayOf(.766044,0.0,0.0,.642788),doubleArrayOf(.766044,0.0,0.0,.642788)),
    CenterCase("upright_leaning_toward_player_turned_90",doubleArrayOf(.541675,.541675,.454519,.454519),doubleArrayOf(.766044,0.0,0.0,.642788)),
    CenterCase("tilted_30_turned_minus_40",doubleArrayOf(.24321,-.088521,-.330366,.907673),doubleArrayOf(.258819,0.0,0.0,.965926)))
  private fun motionAndCenter() {
    val local=LookRelay(49560);relay=local;local.configure("remote","normal")
    launch(join=local.join)
    for(c in centerCases) {
      inject(SystemClock.uptimeMillis().toDouble(),c.raw)
      if(c.id in listOf("upright_turned_90","upright_leaning_toward_player_turned_90"))capture("before-center-${c.id}")
      val count=local.events.count {it.optString("event")=="remote-center"}
      val p=point("calibrate");val began=SystemClock.uptimeMillis();touch(MotionEvent.ACTION_DOWN,p,began)
      SystemClock.sleep(100);check(local.events.count {it.optString("event")=="remote-center"}==count){"Tap fired on touch down"}
      touch(MotionEvent.ACTION_UP,p,began)
      await("${c.id} center event"){local.events.count {it.optString("event")=="remote-center"}==count+1}
      main {
        val current=remote().telemetry.current!!
        check(current.pointer.all {abs(it)<1e-9})
        check(current.motion.getValue("orientation").zip(c.expected).all {abs(it.first-it.second)<1e-5}){"${c.id}: wrong upright CENTER"}
        measurements.put(JSONObject().put("center",c.id).put("orientation",JSONArray(current.motion.getValue("orientation").toList())))
      }
      await("${c.id} centered pose on game wire") {local.inputs.any {frame->
        val q=frame.optJSONObject("motion")?.optJSONArray("orientation");val axes=frame.optJSONArray("axes")
        q!=null&&(0..3).all {abs(q.getDouble(it)-c.expected[it])<1e-5}&&axes!=null&&axes.getDouble(2)==0.0&&axes.getDouble(3)==0.0
      }}
      SystemClock.sleep(360);capture("center-${c.id}")
    }
    replay();page(RemoteTelemetry.Page.RATE)
    inject(SystemClock.uptimeMillis().toDouble(),pose(.6,.5,0.0),doubleArrayOf(PI/2,-PI/4,PI/6))
    val history=main {remote().telemetry.readings.size}
    val count=local.events.count {it.optString("event")=="remote-center"}
    val p=point("calibrate");val began=SystemClock.uptimeMillis();touch(MotionEvent.ACTION_DOWN,p,began)
    SystemClock.sleep(350);check(local.events.count {it.optString("event")=="remote-center"}==count)
    await("CENTER fires during hold after 500 ms"){local.events.count {it.optString("event")=="remote-center"}==count+1}
    val fired=SystemClock.uptimeMillis()-began;check(fired in 480..750){"Hold timing $fired ms"}
    SystemClock.sleep(200);touch(MotionEvent.ACTION_UP,p,began);SystemClock.sleep(100)
    check(local.events.count {it.optString("event")=="remote-center"}==count+1){"CENTER repeated on release"}
    main {check(remote().telemetry.page==RemoteTelemetry.Page.RATE&&remote().telemetry.readings.size==history)}
    measurements.put(JSONObject().put("holdFiredMs",fired))
    await("gyro remains radians on wire"){local.inputs.any {frame->val gyro=frame.optJSONObject("motion")?.optJSONArray("gyro");gyro!=null&&abs(gyro.getDouble(0)-PI/2)<1e-8}}
    inkCheck("center-keeps-rate-page");capture("center-keeps-rate-page")
    // Cancel and leaving the key must not produce a delayed action.
    for(cancel in listOf(true,false)) {
      val before=local.events.count {it.optString("event")=="remote-center"};val down=SystemClock.uptimeMillis()
      touch(MotionEvent.ACTION_DOWN,p,down)
      if(cancel)touch(MotionEvent.ACTION_CANCEL,p,down) else {touch(MotionEvent.ACTION_MOVE,floatArrayOf(p[0],p[1]+110),down);touch(MotionEvent.ACTION_UP,floatArrayOf(p[0],p[1]+110),down)}
      SystemClock.sleep(550);check(local.events.count {it.optString("event")=="remote-center"}==before)
    }
    local.host(false)
    await("game absent"){main {session().currentStatus?.code=="G2"}}
    tap("calibrate");check(main {field("kind")=="gamepad"}){"CENTER disconnected instead of recentering"}
    capture("game-absent-center")
    menuPreservesPage()
    checks.put("Six shared CENTER vectors passed native adapter, immediate display and actual local game input at 1e-5; taps fire on release, 500 ms hold fires once before release, cancel/slide suppress action, raw gyro stays rad/s, CENTER preserves history/page, G2 keeps CENTER")
  }
  private fun menuPreservesPage() {
    val selected=main {remote().telemetry.page};val rotation=main {activity!!.display!!.rotation}
    tap("controller.options");await("settings"){main {field("settingsMenu")!=null}}
    main {
      val menu=field("settingsMenu") as LCDMenu
      check(menu.rows.any {it.title.startsWith("Disconnect from ")}||!session().canDisconnect)
      check(menu.rows.any {it.title=="Scan QR code"});val controls=activity!!.menuWith("Motion");check(controls.rows.any {it.title=="Motion"});check(controls.rows.any {it.title=="Motion help"})
      check(activity!!.requestedOrientation==ActivityInfo.SCREEN_ORIENTATION_FULL_USER&&activity!!.display!!.rotation==rotation)
    }
    capture("menu-${if(rotation==Surface.ROTATION_0)"portrait"else"landscape"}",true)
    main {call("closeSettings")}
    await("Remote returns"){main {field("surface") is RemoteSurface}}
    main {check(remote().telemetry.page==selected&&activity!!.display!!.rotation==rotation);call("stopSurfaceMotion")}
  }
  private fun motionOff() {
    launch()
    for(c in centerCases) {
      inject(SystemClock.uptimeMillis().toDouble(),c.raw);tap("calibrate")
      main {check(remote().telemetry.current!!.motion.getValue("orientation").zip(c.expected).all {abs(it.first-it.second)<1e-5})}
    }
    main {sensors().stop()}
    for(code in listOf("M5",null,"M2","M3","M4"))for(p in RemoteTelemetry.Page.entries) {
      page(p);main {remote().sample(null);remote().showMotionState(code)}
      val name="${code?:"starting"}-${p.name.lowercase()}";inkCheck(name,false);capture(name)
      main {check(remote().telemetry.current==null&&remote().telemetry.readings.isEmpty());check(remote().motionGlass.offText.contains("Drag here"))}
    }
    main {remote().showMotionState("M5")}
    val p=point("remote.aim");val began=SystemClock.uptimeMillis()
    touch(MotionEvent.ACTION_DOWN,p,began);touch(MotionEvent.ACTION_MOVE,floatArrayOf(p[0]+120,p[1]-25),began);touch(MotionEvent.ACTION_UP,floatArrayOf(p[0]+120,p[1]-25),began)
    main {check(session().controls.axes[2]>.3);check(session().controls.motion==null)}
    capture("drag-without-motion")
    tap("calibrate");main {check(session().controls.axes[2]==0.0&&session().controls.axes[3]==0.0&&session().controls.motion==null)}
    for((id,index)in listOf("face.south" to 0,"face.east" to 1)) {
      val key=point(id);val down=SystemClock.uptimeMillis()
      touch(MotionEvent.ACTION_DOWN,key,down);main {check(session().controls.buttons[index]==1.0)}
      touch(MotionEvent.ACTION_UP,key,down);main {check(session().controls.buttons[index]==0.0)}
    }
    main {remote().showMotionState("M2")};tap("remote.motion.toggle")
    await("motion recovery panel"){main {(field("controllerPanel") as? ControllerPanel)?.dialog?.isShowing==true}}
    val panel=main {field("controllerPanel") as ControllerPanel}
    main {check(panel.lcd.text.contains("Sensors off")&&panel.lcd.text.contains("degrees turned in one second")&&panel.lcd.text.contains("resting phone reads about zero"))}
    val help=bitmap(panel.view);val helpName="remote-v2-polish-motion-help.png"
    File(targetContext.filesDir,helpName).outputStream().use {help.compress(Bitmap.CompressFormat.PNG,100,it)};help.recycle();captures.put(helpName)
    main {panel.close()};await("return from motion help"){main {activity!!.hasWindowFocus()}}
    main {call("stopSurfaceMotion");remote().showMotionState("M5")}
    // The face key and MENU use the same preference, and retry restarts sensor registration.
    val pref=main {field("remotePreferences") as RemotePreferences}
    main {pref.motion=false};tap("remote.motion.toggle");main {check(pref.motion);call("stopSurfaceMotion")}
    inject(SystemClock.uptimeMillis().toDouble(),doubleArrayOf(0.0,0.0,0.0,1.0));tap("remote.motion.toggle")
    main {check(!pref.motion&&sensors().latest==null&&remote().telemetry.current==null&&remote().telemetry.readings.isEmpty())}
    tap("remote.motion.toggle");main {check(pref.motion);call("stopSurfaceMotion")}
    main {call("startSurfaceMotion");sensors().stop()}
    inject(SystemClock.uptimeMillis().toDouble(),pose(.2))
    main {check(remote().telemetry.current!=null&&remote().telemetry.readings.isNotEmpty())}
    await("stale pose and traces cleared"){main {remote().telemetry.current==null&&remote().telemetry.readings.isEmpty()&&session().controls.motion==null}}
    main {call("reportMotion");check(remote().motionGlass.offCode=="M4");call("stopSurfaceMotion")}
    page(RemoteTelemetry.Page.ACCEL);menuPreservesPage()
    launch(568,320);page(RemoteTelemetry.Page.RATE);menuPreservesPage()
    checks.put("Six unpaired CENTER vectors; every off/starting/blocked/missing/stopped page shows instructions without fabricated telemetry; drag, A/B and touch CENTER work; MOTION shares the saved preference and clears samples on off; stale watchdog omits motion and clears traces; MENU preserves page and orientation in portrait and landscape")
  }
  override fun onStart() {
    val bundle=Bundle();var passed=false
    val animationKeys=listOf("window_animation_scale","transition_animation_scale","animator_duration_scale")
    val animationValues=animationKeys.associateWith {shell("settings get global $it").trim().toFloatOrNull() ?: 1f}
    try {
      shell("settings put secure immersive_mode_confirmations confirmed")
      shell("settings put system sound_effects_enabled 0");shell("media volume --stream 3 --set 0")
      shell("settings put global window_animation_scale 0");shell("settings put global transition_animation_scale 0");shell("settings put global animator_duration_scale 0")
      if(part in listOf("all","matrix"))layoutAndPixels()
      if(part in listOf("all","motion"))motionAndCenter()
      if(part in listOf("all","off"))motionOff()
      if(part=="rotation") {launch(568,320);page(RemoteTelemetry.Page.RATE);menuPreservesPage();checks.put("Running Remote accepts Android's user landscape rotation and preserves it through MENU") }
      passed=true;bundle.putString("stream","\n"+checks.toString(2)+"\n")
    } catch(e:Throwable) {runCatching {capture("failure-$part",true)};bundle.putString("stream","\nFAIL: ${e.stackTraceToString()}\n")}
    finally {
      val result=JSONObject().put("passed",passed).put("checks",checks).put("captures",captures).put("measurements",measurements).put("part",part)
      File(targetContext.filesDir,"remote-v2-polish-results-$part.json").writeText(result.toString(2))
      closeActivity();relay?.close();shell("wm size reset");shell("wm density reset");uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
      for((key,value)in animationValues)shell("settings put global $key $value")
    }
    bundle.putBoolean("passed",passed);finish(if(passed)Activity.RESULT_OK else Activity.RESULT_CANCELED,bundle)
  }
}
