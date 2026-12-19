package controller.plus

import android.app.*
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.*
import android.os.*
import android.view.*
import org.json.*
import java.io.File
import java.io.FileInputStream

/** Local native captures and protocol checks. No host, browser, camera permission UI or service is opened. */
class ControllerLookRound3Instrumentation:Instrumentation() {
  private var activity:MainActivity?=null
  private var device="standard"
  private var before=false
  private var part="all"
  private lateinit var relay:LookRelay
  private val captures=JSONArray()
  private val checks=mutableListOf<String>()
  private val ink=JSONArray()
  override fun onCreate(args:Bundle?) {
    super.onCreate(args);device=args?.getString("device")?:device;before=args?.getString("phase")=="before";part=args?.getString("part")?:part;start()
  }
  private fun <T> main(work:()->T):T {var result:Result<T>?=null;runOnMainSync{result=runCatching(work)};return result!!.getOrThrow()}
  private fun field(name:String)=activity!!.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(activity)
  private fun call(name:String,vararg args:Any?)=activity!!.javaClass.declaredMethods.first{it.name==name&&it.parameterCount==args.size}.apply{isAccessible=true}.invoke(activity,*args)
  private fun session()=field("session") as ControllerSession
  private fun stage()=field("root") as Stage
  private fun drawn()=stage().getChildAt(0)
  private fun lcd():LCDScreen?=when(val v=drawn()){is ControllerPad->v.screen;is DrawnSurface->v.screen;else->null}
  private fun shell(cmd:String)=uiAutomation.executeShellCommand(cmd).use{FileInputStream(it.fileDescriptor).bufferedReader().readText()}
  private fun await(label:String,check:()->Boolean) {
    val end=SystemClock.uptimeMillis()+16000
    while(SystemClock.uptimeMillis()<end){if(check())return;SystemClock.sleep(60)};error("Timed out: $label")
  }
  private fun settle() {
    await("layout"){main{activity!!.hasWindowFocus()&&drawn().width>0&&!drawn().isLayoutRequested}}
    waitForIdleSync();SystemClock.sleep(180)
    main{call("stopSurfaceMotion");(field("pad") as ControllerPad).attract=false;(drawn() as? DrawnSurface)?.attract=false;stage().clearNotice();activity!!.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)}
  }
  private fun finishActivity(){activity?.let{a->main{a.finish()};await("destroy"){main{a.isDestroyed}}};activity=null}
  private fun launch(mode:String="gamepad",join:Boolean=true,scenario:String="normal") {
    finishActivity();relay.configure(mode,scenario)
    if(mode=="remote")shell("wm user-rotation lock 0")
    main {
      for(file in listOf("modes","controller","press-feedback","remote"))targetContext.getSharedPreferences(file,0).edit().clear().commit()
      ControllerMode.save(targetContext,ControllerMode.from(if(mode=="surface")"gamepad" else mode))
      PressFeedback.get(targetContext).sound=PressFeedback.Sound.OFF
      targetContext.getSharedPreferences("modes",0).edit().putBoolean("wheel.tilt",false).putBoolean("flight.tilt",false).commit()
    }
    activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode",if(mode=="surface")"gamepad" else mode).putExtra("effects",false)) as MainActivity
    settle()
    main{activity!!.getPreferences(0).edit().putString("name","Alex").putBoolean("orientation.device",device=="tablet").commit()}
    if(join) {
      main{call("join",relay.join,"qr")}
      await("join"){main{if(scenario=="full")session().currentStatus?.code=="J5" else if(scenario=="pending")session().currentStatus?.code=="J1" else field("kind")==if(mode=="surface")"surface" else "gamepad"}}
      settle()
    }
  }
  private fun orientation(portrait:Boolean,reverse:Boolean=false) {
    val turn=if(portrait)0 else if(reverse)3 else 1
    shell("wm user-rotation lock $turn")
    main{activity!!.requestedOrientation=if(portrait)ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else if(reverse)ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
    await("rotation"){main{val v=stage();(v.height>v.width)==portrait&&!v.isLayoutRequested}};settle()
  }
  private fun capture(name:String,lcdOnly:Boolean=false) {
    val redact=main { session().currentStatus?.code=="J1" }
    if(redact)main { lcd()?.status=StatusCatalog.approval("REDACTED");(drawn() as? GameSurfaceView)?.status=StatusCatalog.approval("REDACTED") }
    waitForIdleSync();SystemClock.sleep(140)
    val bitmap=if(lcdOnly)main{val v=lcd()!!;Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888).also{v.draw(Canvas(it))}}
      else uiAutomation.takeScreenshot()?:error("No native screenshot")
    val filename="look-round3-$device-$name.png"
    File(targetContext.filesDir,filename).outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
    val glass=main {
      val boxes=JSONArray()
      lcd()?.let {screen->val xy=IntArray(2);screen.getLocationOnScreen(xy);boxes.put(JSONArray(listOf(xy[0],xy[1],xy[0]+screen.width,xy[1]+screen.height)))}
      (drawn() as? GameSurfaceView)?.let {surface->
        val fit=GameSurfaceView::class.java.getDeclaredField("fit").apply{isAccessible=true}.get(surface) as ScreenFit
        val xy=IntArray(2);surface.getLocationOnScreen(xy)
        surface.layout?.parts?.filter{it.node.optString("type")=="lcd"}?.forEach {part->
          val r=GameSurfacePaint.lcdGeometry(part.rect,part.menu).glass
          boxes.put(JSONArray(listOf(xy[0]+(r.x*fit.scale).toInt(),xy[1]+(r.y*fit.scale).toInt(),xy[0]+((r.x+r.w)*fit.scale).toInt(),xy[1]+((r.y+r.h)*fit.scale).toInt())))
        }
      };if(lcdOnly)JSONArray().put(JSONArray(listOf(0,0,bitmap.width,bitmap.height)))else boxes
    }
    captures.put(JSONObject().put("name",filename).put("width",bitmap.width).put("height",bitmap.height).put("source",if(lcdOnly)"Native LCD View.draw, forced portrait stress case"else"Android screenshot").put("lcd",glass));bitmap.recycle()
    if(redact)main { call("refreshStatus") }
  }
  private fun bounds()=main {
    val result=mutableListOf<String>()
    fun walk(v:View){result.add("${v.javaClass.simpleName}:${v.left},${v.top},${v.right},${v.bottom}");if(v is android.view.ViewGroup&&v !is ControllerLCD)for(i in 0 until v.childCount)walk(v.getChildAt(i))}
    walk(stage());(drawn() as? GameSurfaceView)?.layout?.parts?.forEach{result.add("${it.path}:${it.rect}")};result
  }
  private fun status(code:String)=await(code){main{session().currentStatus?.code==code}}
  private fun tap(v:View,point:FloatArray,downOnly:Boolean=false) {
    val at=main{val xy=IntArray(2);v.getLocationOnScreen(xy);floatArrayOf(point[0]+xy[0],point[1]+xy[1])}
    val now=SystemClock.uptimeMillis()
    for(action in if(downOnly)listOf(MotionEvent.ACTION_DOWN)else listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
      val e=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,at[0],at[1],0).apply{source=InputDevice.SOURCE_TOUCHSCREEN};sendPointerSync(e);e.recycle()
    }
  }
  private fun verifyInk(tag:String,long:Boolean=true) = main {
    val display=lcd()?:return@main
    val b=Bitmap.createBitmap(display.width,display.height,Bitmap.Config.ARGB_8888);display.draw(Canvas(b));b.recycle()
    check(display.drawnInk.isNotEmpty())
    display.drawnInk.forEach { line ->
      val r=line.bounds;val glass=RectF(0f,0f,display.width.toFloat(),display.height.toFloat())
      check(r.left>=-.6f&&r.top>=-.6f&&r.right<=glass.right+.6f&&r.bottom<=glass.bottom+.6f){"$tag clipped ${line.text}: $r / $glass"}
      check(r.left>=line.slot.left-1&&r.right<=line.slot.right+1&&r.top>=line.slot.top-1&&r.bottom<=line.slot.bottom+1){"$tag crossed slot: ${line.text}: $r / ${line.slot}"}
      check(!line.text.contains('…')){"$tag truncated ${line.text}"}
      ink.put(JSONObject().put("capture",tag).put("text",line.text).put("ink",r.toShortString()).put("slot",line.slot.toShortString()))
    }
    val words=display.drawnInk.joinToString(" "){it.text}.uppercase().replace(Regex("\\s+")," ")
    if(long) {
      for(value in listOf(display.player,display.connection,display.hint)+display.gameLines.orEmpty())
        check(words.contains(value.uppercase().replace(Regex("\\s+")," "))){"$tag lost $value: $words"}
    }
  }
  private fun longValues(mode:String,tag:String,stress:Boolean=false) {
    main {
      session().onConnection={}
      val screen=lcd()!!;screen.clearMessage();screen.menu=null;screen.status=null
      screen.player=if(mode=="remote")"A very long game name with wide WWW letters for eight players".padEnd(64,'W')+" · P8"else"W".repeat(24)
      screen.connection="Developer server · Mobile data · 9999 ms"
      screen.hint="Long developer network name · Ready to play"
      screen.gameLines=if(mode=="remote")listOf("W".repeat(20),"FOUR DIGIT PING 9999","LONG GAME READOUT WW")else null
      screen.gauges=null;screen.invalidate()
    }
    if(!before)verifyInk(tag)
    capture(tag+if(stress)"-stress-lcd"else"",stress)
  }
  private fun privateView(withLCD:Boolean=true,select:Boolean=false):JSONObject {
    val nodes=JSONArray()
    if(withLCD)nodes.put(JSONObject("""{"type":"lcd","id":"private-lcd","size":240,"title":"Midnight Table · Private hand","text":"POINTED","secret":true,"cover":"Hold to view your card","timer":{"left":97,"total":120}}"""))
    nodes.put(JSONObject().put("type","keys").put("columns",2).put("keys",JSONArray()
      .put(JSONObject().put("id","point").put("label","POINT").put("event","point").put("payload",JSONObject().put("card",1)))
      .put(JSONObject().put("id","hold").put("label","HOLD").put("button",0))
      .apply{if(select)put(JSONObject().put("id","select").put("label","SELECT").put("button",8))}))
    return JSONObject().put("kind","surface").put("surface",JSONObject().put("v",1).put("id","private-round3"+(if(withLCD)"" else "-no-lcd")+select)
      .put("root",JSONObject().put("type","column").put("gap",16).put("children",nodes)))
  }
  private fun privateChecks(portrait:Boolean,withLCD:Boolean=true,select:Boolean=false) {
    launch("surface");val view=privateView(withLCD,select);relay.customView(view)
    await("private surface"){main{(drawn() as? GameSurfaceView)?.surfaceSnapshot()?.optString("id")==view.getJSONObject("surface").getString("id")}}
    orientation(portrait);val v=main{drawn() as GameSurfaceView};val tag="${if(portrait)"portrait" else "landscape"}-private${if(withLCD)"" else "-local-lcd"}${if(select)"-select" else ""}"
    val geometry=bounds();capture("$tag-live")
    val point=main{v.targetCenter("point")!!};tap(v,point)
    await("point event"){relay.events.any{it.optString("event")=="point"}}
    tap(v,main{v.targetCenter("hold")!!},true)
    await("held button"){main{session().controls.buttons[0]>.5}}
    relay.pause=true;relay.drop();status("N3");settle();check(bounds()==geometry)
    capture("$tag-reconnecting")
    if(!before) {
      check(main{v.actionsSuspended&&session().controls.buttons.all{it==0.0}})
      val count=relay.events.size;tap(v,point);SystemClock.sleep(160)
      check(relay.events.size==count)
      tap(v,main{v.targetCenter("hold")!!})
      check(main{session().controls.buttons.all{it==0.0}})
      val nodes=main{
        val provider=v.accessibilityNodeProvider
        val total=(GameSurfaceView::class.java.getDeclaredField("targets").apply{isAccessible=true}.get(v) as List<*>).size
        (1..total).mapNotNull{provider.createAccessibilityNodeInfo(it)}
      }
      check(nodes.any{it.contentDescription?.contains("Reconnecting")==true})
      check(nodes.none{it.contentDescription?.contains("POINTED")==true||it.contentDescription?.contains("seconds remaining")==true})
      val actions=nodes.filter{it.viewIdResourceName?.endsWith("/point")==true||it.viewIdResourceName?.endsWith("/hold")==true}
      check(actions.size==2&&actions.all{!it.isEnabled})
    }
    main{session().networkChanged("unknown")};status("N1");capture("$tag-offline")
    check(bounds()==geometry)
    relay.pause=false
    main{session().networkChanged("wifi")}
    await("private reconnect"){main{session().indicator.light==ConnectionIndicator.Light.CONNECTED&&session().currentStatus==null}}
    settle();if(!before)check(main{!v.actionsSuspended&&relay.lastResume&&session().displayPlayerId=="p1"});capture("$tag-returned")
    val count=relay.events.size;tap(v,main{v.targetCenter("point")!!});await("actions restored"){relay.events.size>count}
    if(!before)checks.add("$tag: real dropped socket, neutral held key, N3/N1 replace private LCD and timer, actions suspended through touch/accessibility, same bounds, same-seat reconnect and working action.")
  }
  private fun modeChecks() {
    launch("gamepad")
    fun show(title:String,modes:List<String>) {relay.customView(JSONObject().put("kind","gamepad").put("title",title).put("modes",JSONArray(modes)));settle()}
    show("Sky Slalom",listOf("future-mode","flight","gamepad"))
    if(!before)await("automatic Flight"){main{drawn() is FlightSurface}}
    settle();capture("auto-flight")
    if(!before) {
      val v=main{drawn() as FlightSurface};tap(v,main{v.targetCenter("flight.fire")!!},true)
      await("first touch after automatic switch"){main{session().controls.buttons[0]>.5}}
      val up=main{v.targetCenter("flight.fire")!!};val e=MotionEvent.obtain(SystemClock.uptimeMillis(),SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,up[0],up[1],0);main{v.dispatchTouchEvent(e)};e.recycle()
      main{ControllerMode.save(targetContext,ControllerMode.GAMEPAD);call("switchModeLive")}
      show("Sky Slalom",listOf("future-mode","flight","gamepad"));check(main{drawn() is ControllerPad})
      show("Sky Slalom",listOf("wheel","flight"));await("changed modes"){main{drawn() is WheelSurface}}
      for(reverse in listOf(false,true)) {
        orientation(false,reverse)
        show("Other track $reverse",listOf("gamepad","wheel"));await("automatic pad"){main{drawn() is ControllerPad}}
        orientation(false,reverse)
        show("Rotated track $reverse",listOf("wheel","gamepad"));await("automatic Wheel"){main{drawn() is WheelSurface}}
        orientation(false,reverse)
        val wheel=main{drawn() as WheelSurface};tap(wheel,main{wheel.targetCenter("wheel.gas")!!},true)
        await("first pedal touch"){main{session().controls.buttons[7]>.5}}
        main{wheel.reset()};capture("auto-wheel-${if(reverse)"reverse-landscape"else"landscape"}")
      }
      show("Remote court",listOf("remote","gamepad"));await("automatic Remote"){main{drawn() is RemoteSurface}};settle();capture("auto-remote")
      checks.add("Games choose first supported mode; supported player choice persists; changed title/modes pick again; Flight and both Wheel orientations accept the first native touch.")
    }
  }
  private fun pairing(portrait:Boolean) {
    launch(if(portrait)"remote"else"gamepad",join=false);orientation(portrait)
    if(!before)check(main{lcd()!!.prompt?.title=="Scan QR code"})
    capture("${if(portrait)"portrait" else "landscape"}-pairing")
    val scanner=main{QRScanner(activity!!,onScan={}).also{it.show()}};SystemClock.sleep(500)
    if(!before)main {
      val preview=QRScanner::class.java.getDeclaredField("preview").apply{isAccessible=true}.get(scanner) as TextureView
      check(preview.isAvailable){"Scanner camera texture was not created"}
      val panel=QRScanner::class.java.getDeclaredField("message").apply{isAccessible=true}.get(scanner) as ControllerLCD
      val layout=panel.words.layout;val end=panel.scroll.height-panel.words.paddingTop
      val last=layout.getLineForVertical(end-1)
      check(layout.getLineBottom(last)<=end||layout.height<=end){"Scan LCD shows part of a resting line"}
    }
    capture("${if(portrait)"portrait" else "landscape"}-scan")
    if(!before) {
      val back=main {
        fun find(v:View):ControllerKey? {
          if(v is ControllerKey&&v.text=="BACK")return v
          if(v is android.view.ViewGroup)for(i in 0 until v.childCount)find(v.getChildAt(i))?.let{return it}
          return null
        }
        find(scanner.window!!.decorView)!!
      }
      tap(back,floatArrayOf(back.width/2f,back.height/2f));await("scanner back key"){!scanner.isShowing}
    } else main{scanner.dismiss()}
    settle()
    main{call("namePrompt",true,null)};SystemClock.sleep(250);capture("${if(portrait)"portrait" else "landscape"}-name")
    main{(field("controllerPanel") as? ControllerPanel)?.close()};settle()
  }
  private fun codes() {
    launch(scenario="pending");status("J1");capture("waiting-approval")
    if(!before) {
      relay.approval("MATCH 3826");await("approval frame"){main{session().currentStatus?.text?.contains("MATCH 3826")==true}}
      capture("approval-frame");check(main{!session().journal.text().contains("3826")})
      relay.error("waiting_approval","MATCH 4729");await("approval error"){main{session().currentStatus?.text?.contains("4729")==true}}
      main{session().networkChanged("cellular");session().networkChanged("wifi")};SystemClock.sleep(1100);status("J1")
      capture("approval-error");relay.view();await("approved view"){main{session().currentStatus==null}}
    }
    relay.waiting();status("G1");capture("waiting-controller")
    if(!before){main{session().networkChanged("cellular");session().networkChanged("wifi")};SystemClock.sleep(1100);status("G1")}
    relay.customView(JSONObject().put("kind","gamepad").put("title","Fixture game"));settle()
    relay.host(false);status("G2");capture("game-gone")
    main{session().networkChanged("unknown")};if(!before)status("N1");capture("phone-offline-game-gone")
    if(!before) {
      main{session().networkChanged("wifi")};relay.host(true)
      for((alias,expected) in listOf("invalid_qr" to "S2","approval_refused" to "J7","denied" to "J7","seat_moved" to "J6","version_mismatch" to "V1")) {
        launch();relay.error(alias);status(expected);SystemClock.sleep(200);check(main{session().canDisconnect});capture("terminal-$alias")
        val n=relay.hellos;main{session().networkChanged("cellular");session().networkChanged("wifi")};SystemClock.sleep(900)
        status(expected);check(relay.hellos==n)
      }
      checks.add("Canonical aliases use S2/J7/J6/V1 and stop retries; J1 includes matching codes from approval/error frames without logging them; J1/G1 survive network changes and pongs; N1 outranks game absence.")
    }
    launch(scenario="full");status("J5");capture("initial-full")
  }
  private fun catalog() {
    launch();orientation(false)
    main {
      val h=ControllerSession::class.java.getDeclaredField("handler").apply{isAccessible=true}.get(session()) as Handler
      val tick=ControllerSession::class.java.getDeclaredField("heartbeat").apply{isAccessible=true}.get(session()) as Runnable
      h.removeCallbacks(tick)
    }
    val codes=(1..4).map{"S$it"}+(1..7).map{"J$it"}+(1..5).map{"L$it"}+(1..7).map{"N$it"}+
      (1..5).map{"R$it"}+(1..6).map{"D$it"}+(1..3).map{"V$it"}+(1..5).map{"M$it"}+listOf("G1","G2","C1")
    for(code in codes) {
      main{session().showStatus(if(code=="J1")StatusCatalog.approval("MATCH 5829")else StatusCatalog.of(code,9999,"trying the developer game server",9999))}
      waitForIdleSync();if(!before)verifyInk("notice-$code",false);capture("notice-$code")
    }
    checks.add("45 canonical LCD notices captured, with worst-case attempt/step and 9999 ms values; native glyph bounds checked on the after APK.")
  }
  override fun onStart() {
    val result=Bundle();var code=Activity.RESULT_CANCELED
    // Display size, rotation, sound and the app's settings go back to how they were, even after a failure.
    val kept=DeviceState(this,listOf("modes","controller","press-feedback","remote",MainActivity::class.java.name))
    try {
      relay=LookRelay(49124)
      val sizes=mapOf("small" to (320 to 568),"standard" to (390 to 844),"large" to (430 to 932),"tablet" to (800 to 1280))
      val (w,h)=sizes.getValue(device);shell("wm size ${w*2}x${h*2}");shell("wm density 320")
      shell("settings put system accelerometer_rotation 0");shell("settings put system user_rotation 0")
      shell("settings put secure immersive_mode_confirmations confirmed");shell("wm dismiss-keyguard")
      shell("settings put system sound_effects_enabled 0");shell("media volume --stream 3 --set 0");shell("pm grant debug.controller.plus android.permission.CAMERA")
      if(part=="all"||part=="modes")modeChecks()
      if(part=="all"||part=="codes")codes()
      if(!before&&(part=="all"||part=="catalog"))catalog()
      if(part=="all"||part=="matrix") {
        for(portrait in listOf(true,false)) {
          pairing(portrait)
          privateChecks(portrait)
          for(mode in listOf("gamepad","wheel","flight")) {
            launch(mode);orientation(portrait);longValues(mode,"${if(portrait)"portrait" else "landscape"}-$mode-long",portrait&&device!="tablet")
          }
        }
        for(hand in listOf("right","left"))for(buttons in listOf(1,2))for(stick in listOf(false,true)) {
          launch("remote");main{(drawn() as RemoteSurface).config=RemoteConfig(hand=hand,buttons=buttons,stick=stick)};settle()
          longValues("remote","portrait-remote-$hand-$buttons-$stick-long")
          if(!before&&hand=="right"&&buttons==2&&stick) {
            main{session().showStatus(StatusCatalog.of("N3",2,"trying the developer game server"))};waitForIdleSync()
            val remote=main{drawn() as RemoteSurface}
            val page=main{remote.telemetry.page}
            main{session().showStatus(StatusCatalog.of("N3",9999,"trying the developer game server"))};waitForIdleSync()
            check(main{remote.screen.remoteSummary?.code=="N3"&&remote.telemetry.page==page})
            capture("remote-status-preserves-view")
            main{session().showStatus(StatusCatalog.of("M3"))};waitForIdleSync()
            check(main{remote.screen.remoteSummary?.code=="M3"&&remote.telemetry.page==page})
            checks.add("Remote notices stay on the status LCD and leave VIEW unchanged.")
          }
        }
        if(!before){privateChecks(false,false);privateChecks(true,true,true)}
      }
      checks.add("${if(before)"Before" else "After"}: $device completed; ${captures.length()} native screenshots.")
      result.putBoolean("passed",true);code=Activity.RESULT_OK
    }catch(e:Throwable){checks.add("FAIL: ${e.stackTraceToString()}");result.putBoolean("passed",false)}
    finally {
      File(targetContext.filesDir,"look-round3-results-$device.json").writeText(JSONObject().put("checks",JSONArray(checks)).put("captures",captures).put("ink",ink).toString(2))
      result.putString("stream","\n"+checks.joinToString("\n")+"\n")
      runCatching{finishActivity()};if(::relay.isInitialized)relay.close()
      runCatching{kept.restore()}.onFailure{checks.add("Could not restore the device: $it")}.onSuccess{checks.add("Restored: ${kept.summary}")}
      result.putString("stream","\n"+checks.joinToString("\n")+"\n")
    }
    finish(code,result)
  }
}
