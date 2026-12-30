package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.*
import android.os.*
import android.view.View
import android.view.ViewGroup
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import kotlin.math.*

/** Native Canvas fixtures and a loopback game; no hardware sensor readings are claimed. */
class RemoteV3Instrumentation : Instrumentation() {
  private val checks=JSONArray()
  private val failures=JSONArray()
  private val captures=JSONArray()
  private val measurements=JSONArray()
  private var part="all"
  private var activity:MainActivity?=null
  private var relay:LookRelay?=null
  override fun onCreate(args:Bundle?) {super.onCreate(args);part=args?.getString("part")?:part;start()}
  private fun <T> main(work:()->T):T {var result:Result<T>?=null;runOnMainSync {result=runCatching(work)};return result!!.getOrThrow()}
  private fun checkCase(name:String,work:()->Unit) {
    try {work();checks.put(name)} catch(e:Throwable) {failures.put(JSONObject().put("case",name).put("error",e.stackTraceToString()))}
  }
  private fun shell(cmd:String)=uiAutomation.executeShellCommand(cmd).use {FileInputStream(it.fileDescriptor).bufferedReader().readText()}
  private fun field(name:String)=activity!!.javaClass.getDeclaredField(name).apply {isAccessible=true}.get(activity)
  private fun call(name:String,vararg args:Any?)=activity!!.javaClass.declaredMethods.first {it.name==name&&it.parameterCount==args.size}.apply {isAccessible=true}.invoke(activity,*args)
  private fun await(label:String,ms:Long=5000,test:()->Boolean) {
    val end=SystemClock.uptimeMillis()+ms
    while(SystemClock.uptimeMillis()<end) {if(test())return;SystemClock.sleep(30)}
    error("Timed out: $label")
  }
  private val sizes=listOf(320 to 568,390 to 844,430 to 932,568 to 320,844 to 390,932 to 430)
  private val gameLines=listOf("RACKET DEMO","MOTION ON","SWING / FEED")
  private fun create(w:Int,h:Int,hand:String="right",paired:Boolean=true,ctx:android.content.Context=targetContext):RemoteSurface = main {
    RemoteSurface(ctx).apply {
      effects=false;config=RemoteConfig(hand,labels=if(paired)listOf("Swing","Feed")else listOf("A","B"))
      light=if(paired)ControllerPad.Light.CONNECTED else ControllerPad.Light.OFF
      screen.remoteConnected=paired;screen.player=if(paired)"PLAYER · P1" else "PLAYER"
      screen.connection="LOCAL";screen.gameLines=if(paired)gameLines else null
      motionEnabled=true;showMotionState("M5")
      val d=resources.displayMetrics.density
      measure(View.MeasureSpec.makeMeasureSpec((w*d).roundToInt(),View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec((h*d).roundToInt(),View.MeasureSpec.EXACTLY))
      layout(0,0,measuredWidth,measuredHeight)
    }
  }
  private fun bitmap(v:View)=main {Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888).also {v.draw(Canvas(it))}}
  private fun render(v:RemoteSurface) {bitmap(v).recycle()}
  private fun keys(v:RemoteSurface)=(0 until v.childCount).map {v.getChildAt(it)}.filterIsInstance<ControllerKey>()
  private fun motionKey(v:RemoteSurface)=keys(v).first {it.text=="MOTION"}
  private fun stream(v:RemoteSurface) = main {
    for(i in 0..240) {
      val t=i/60.0
      v.sample(RemoteMotion.Result(DoubleArray(2),mapOf("orientation" to doubleArrayOf(0.0,0.0,0.0,1.0),
        "gyro" to doubleArrayOf(1.8*sin(t*3),1.4*cos(t*2),sin(t*4)),
        "accel" to doubleArrayOf(.35*sin(t*4),.25*cos(t*3),.45*sin(t*2))),emptyList(),i*4000.0/240))
    }
  }
  private fun capture(v:RemoteSurface,name:String) {
    val b=bitmap(v);val file="remote-v3-$name.png"
    File(targetContext.filesDir,file).outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle();captures.put(file)
  }
  /** PH-02: a connection or game notice reads in full on the Remote's status glass, what happened and
   *  what to do, as on the other controllers; the status rows never stand in for it with a code
   *  beside "NO GAME CONNECTED". Motion problems stay on the motion LCD, which spells them out. */
  private fun noticeChecks() {
    val expected=listOf("J5" to listOf("THIS GAME IS FULL.","ASK THE PERSON RUNNING THE GAME TO REMOVE A PHONE, OR TRY AGAIN LATER."),
      "G2" to listOf("GAME NOT RESPONDING.","WAITING FOR THE GAME.","DISCONNECT LEAVES THE ROOM."))
    for((w,h) in listOf(320 to 568,390 to 844,844 to 390))for(paired in listOf(false,true)) {
      val tag="${w}x$h-${if(paired)"paired" else "unpaired"}"
      checkCase("PH-02: room full and game lost read in full on the Remote's glass, $tag") {
        val v=create(w,h,paired=paired)
        for((code,words) in expected) {
          main {v.screen.status=StatusCatalog.of(code);v.showStatus(StatusCatalog.of(code))};render(v)
          main {
            val ink=v.screen.drawnInk;val shown=ink.map {it.text}
            val all=v.screen.noticeReader.pages.flatten().joinToString(" ").replace(Regex("\\s+")," ")
            check(code in shown) {"$code badge missing: $shown"}
            for(word in words)check(all.contains(word)) {"$code: '$word' missing from '$all'"}
            check(ink.firstOrNull {it.noticeBody}?.text?.let {words.first().startsWith(it)||it.startsWith(words.first())}==true) {"$code: the glass does not open with what happened: $shown"}
            check(shown.none {it.contains("NO GAME CONNECTED")||it.contains("SCAN QR")||it.contains("MENU FOR DETAILS")}) {"$code: a generic row stands in for the notice: $shown"}
            check(ink.filter {it.noticeBody}.all {it.size/v.resources.displayMetrics.density>=10f}) {"$code: words below 10 dp"}
            check(ink.all {RectF(0f,0f,v.screen.width.toFloat(),v.screen.height.toFloat()).contains(it.bounds)}) {"$code: words leave the glass"}
            check(v.screen.contentDescription.toString().startsWith("$code · ")) {"TalkBack does not read the notice: ${v.screen.contentDescription}"}
            if(w>=390)check(v.screen.noticeReader.pages.size==1) {"$code pages on the Remote's glass: ${v.screen.noticeReader.pages}"}
          }
          capture(v,"notice-$code-$tag")
        }
        main {v.screen.status=null;v.showStatus(null)};render(v)
        main {
          val shown=v.screen.drawnInk.map {it.text}
          check("REMOTE" in shown) {"The status rows did not return: $shown"}
          if(!paired)check("NO GAME CONNECTED" in shown) {"Unpaired rows missing: $shown"}
        }
        main {v.showStatus(StatusCatalog.of("M3"))};render(v)
        main {check(v.screen.drawnInk.any {it.text=="REMOTE"}&&v.screen.drawnInk.none {it.noticeBody}) {"A motion code covered the status rows"}}
      }
    }
  }
  /** Pictures only, no checks, with nothing newer than 1.13.3 (`-e part noticePictures`): a full room
   *  and a silent game on the Remote, so the same runner shows a build before PH-02 and after it. */
  private fun noticePictures() {
    for((w,h) in listOf(390 to 844,844 to 390))for(paired in listOf(false,true))checkCase("notice pictures ${w}x$h ${if(paired)"paired" else "unpaired"}") {
      val v=create(w,h,paired=paired)
      for(code in listOf("J5","G2")) {
        main {v.screen.status=StatusCatalog.of(code);v.showStatus(StatusCatalog.of(code))};render(v)
        capture(v,"notice-shot-$code-${w}x$h-${if(paired)"paired" else "unpaired"}")
      }
    }
  }
  /** The open settings list and the console's Pro key follow Pro the moment it changes (the iPhone
   *  StoreKit review's scenario 8, checked on Android): a purchase, a restore, a refund or an
   *  expiry reaches them through Purchases.onChanged while the list stays open. */
  private fun proChecks() {
    checkCase("Settings' Pro row and the Pro key follow Pro while the list is open") {
      // A controller an earlier part left open (the transport checks) keeps the main thread from idling.
      main {activity?.finish()};activity=null;waitForIdleSync()
      activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("free-preview",true)) as MainActivity
      await("activity focus") {main {activity!!.hasWindowFocus()}}
      main {call("options");activity!!.menuWith("Get Pro")}
      fun row()=main {(field("settingsMenu") as LCDMenu).rows.first {it.title=="Get Pro"||it.title=="Pro is active"}.title}
      fun key()=main {(field("pad") as ControllerPad).proActive}
      check(row()=="Get Pro"&&!key()) {"Before: ${row()} / ${key()}"}
      val purchases=main {field("purchases") as Purchases}
      val entitled=Purchases::class.java.getDeclaredField("entitled").apply {isAccessible=true}
      main {entitled.setBoolean(purchases,true);purchases.onChanged()}
      check(row()=="Pro is active"&&key()) {"After a purchase: ${row()} / ${key()}"}
      main {entitled.setBoolean(purchases,false);purchases.onChanged()}
      check(row()=="Get Pro"&&!key()) {"After a refund: ${row()} / ${key()}"}
      main {activity?.finish()};activity=null
    }
  }
  private fun statusChecks() {
    for((w,h) in sizes)for(hand in listOf("right","left"))checkCase("F2: all three readable game rows, $w x $h $hand") {
      val v=create(w,h,hand);main {v.showStatus(StatusCatalog.of("M5"))};render(v)
      main {
        val ink=v.screen.drawnInk
        for(line in gameLines)check(ink.any {it.text==line}) {"Missing supplied game row: $line; ${ink.map {it.text}}"}
        val body=ink.filter {it.text in gameLines}
        check(body.all {it.size/v.resources.displayMetrics.density>=10f}) {"Body below 10 dp"}
        check(ink.first {it.text=="PLAYER · P1"}.slot.centerY()==ink.first {it.text=="REMOTE"}.slot.centerY()) {"Player uses an extra row"}
        check(body.all {abs(it.bounds.left-body.first().bounds.left)<.1f}) {"Game rows are not left aligned"}
      }
    }
    checkCase("Known route is visible before the first RTT") {
      val v=create(320,568)
      for(route in listOf("LOCAL","LOCAL · —")) {
        main {v.screen.connection=route};render(v)
        check(main {v.screen.drawnInk.any {it.text=="LOCAL"}&&v.screen.drawnInk.none {it.text.contains("—")}})
      }
    }
    checkCase("Unpaired header keeps the nickname without a seat") {
      val v=create(320,568,paired=false);main {v.screen.player="ADA"};render(v)
      check(main {v.screen.drawnInk.map {it.text}.containsAll(listOf("REMOTE","ADA","NO GAME CONNECTED","MENU → SCAN QR"))})
    }
  }
  private fun keyChecks() {
    checkCase("Key legends retain 10 logical units and fit at small and large system font scales") {
      for(scale in listOf(.85f,1f,1.3f)) {
        val ctx=targetContext.createConfigurationContext(android.content.res.Configuration(targetContext.resources.configuration).apply {fontScale=scale})
        val v=create(320,568,ctx=ctx)
        main {for(k in keys(v)) {
          check(k.textSize/k.resources.displayMetrics.density>=10f) {"${k.text} fell below 10 dp at font scale $scale"}
          check(k.layout.lineCount==1&&k.paint.measureText(k.text.toString())<=k.width-k.paddingLeft-k.paddingRight)
        }}
      }
    }
    checkCase("MOTION latches only for live samples and uses dark ink") {
      val v=create(390,844)
      check(main {!motionKey(v).isSelected}) {"Enabled preference incorrectly paints live motion"}
      stream(v)
      check(main {motionKey(v).isSelected&&motionKey(v).currentTextColor==Color.rgb(32,51,35)}) {"Live MOTION lacks gold/dark-ink state"}
      main {v.sample(null)};check(main {!motionKey(v).isSelected})
      stream(v);main {v.reset()};check(main {!motionKey(v).isSelected})
    }
    checkCase("Molded keys have 10 dp bold upright legends and 44 dp targets") {
      val v=create(320,568)
      main {for(k in keys(v)) {
        check(k.textSize/k.resources.displayMetrics.density>=10f) {"Small ${k.text}: ${k.textSize/k.resources.displayMetrics.density}"}
        check(k.typeface.isBold) {"Legend is not bold"}
        check(k.layout.lineCount==1) {"${k.text} wraps across ${k.layout.lineCount} lines"}
        check(k.paint.measureText(k.text.toString())<=k.width-k.paddingLeft-k.paddingRight) {"${k.text} does not fit"}
        check(!k.isSelected);check(k.rotation==0f)
        check(k.width/k.resources.displayMetrics.density>=44&&k.height/k.resources.displayMetrics.density>=44)
      }}
    }
  }
  private fun glassChecks() {
    checkCase("Both LCDs retain rounded corners in native software captures") {
      val v=create(390,844)
      for(glass in listOf(v.screen,v.motionGlass)) {
        val b=bitmap(glass)
        check(Color.alpha(b.getPixel(0,0))==0) {"Square glass corner"}
        check(Color.alpha(b.getPixel(b.width/2,b.height/2))==255)
        b.recycle()
      }
    }
    checkCase("Phone uses bold 11 dp axis labels and lower-right DOWN") {
      val v=create(568,320);stream(v);render(v)
      main {
        val g=v.motionGlass;val ink=g.drawnInk
        check(ink.filter {it.text in listOf("X","Y","Z")}.all {it.size==11f}) {"Axis label below 11 dp"}
        val down=ink.first {it.text=="DOWN"}
        check(down.bounds.centerX()>g.width/g.resources.displayMetrics.density*.75f&&down.bounds.top>g.height/g.resources.displayMetrics.density*.5f)
      }
    }
    checkCase("Graphs put range left and explicit time right") {
      val v=create(320,568);stream(v);main {v.selectPage(RemoteTelemetry.Page.RATE)};render(v)
      main {
        val ink=v.motionGlass.drawnInk
        val time=ink.first {it.text=="−4s → NOW"};val range=ink.first {it.text.startsWith("±")}
        check(range.bounds.right<time.bounds.left)
      }
    }
    checkCase("Inactive XYZ dashes stay above recovery text") {
      val v=create(568,320);main {v.selectPage(RemoteTelemetry.Page.ACCEL);v.sample(null);v.showMotionState("M2")};render(v)
      main {
        val ink=v.motionGlass.drawnInk;val dashes=ink.filter {it.text=="--"}
        check(dashes.size==3);check(dashes.all {it.size>=12})
        val help=ink.first {it.text=="MOTION BLOCKED"};check(dashes.all {it.bounds.bottom<help.bounds.top})
      }
    }
    checkCase("Inactive phone page keeps recovery actions in its footer") {
      val v=create(568,320)
      for(code in listOf("M5","M2","M4")) {
        main {v.sample(null);v.showMotionState(code)};render(v)
        main {
          val g=v.motionGlass;val bodyHeight=g.height/g.resources.displayMetrics.density
          val actions=g.drawnInk.filter {it.text.startsWith("Tap MOTION")||it.text=="Drag here to aim."}
          check(actions.size==2&&actions.all {it.bounds.top>bodyHeight/2})
        }
      }
    }
  }
  private fun geometry() {
    for((w,h) in sizes)for(hand in listOf("right","left"))for(buttons in 1..2)for(stick in listOf(false,true))
      checkCase("Sculpted shell, bezels and 16 dp deck clearance: $w x $h $hand $buttons $stick") {
        val v=create(w,h,hand)
        main {v.config=RemoteConfig(hand,buttons,stick)}
        main {v.measure(View.MeasureSpec.makeMeasureSpec(v.width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(v.height,View.MeasureSpec.EXACTLY));v.layout(0,0,v.measuredWidth,v.measuredHeight)}
        render(v)
        main {
          val l=v.remoteLayout
          val panels=listOf(Kit.rect(l.lcd.rect().apply {inset(-7f,-7f)},14f),Kit.rect(l.aim.rect(),14f),v.deckPath())
          val paintedShell=Path();Paint().apply {style=Paint.Style.FILL_AND_STROKE;strokeWidth=6f}.getFillPath(v.shellPath(),paintedShell)
          for((index,panel) in panels.withIndex()) {
            val outside=Path();check(outside.op(panel,paintedShell,Path.Op.DIFFERENCE))
            val bounds=RectF();outside.computeBounds(bounds,true)
            if(!outside.isEmpty) {val shot=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);v.draw(Canvas(shot));File(targetContext.filesDir,"remote-geometry-$w-$h-$hand-$buttons-$stick.png").outputStream().use{shot.compress(Bitmap.CompressFormat.PNG,100,it)};shot.recycle()}
            check(outside.isEmpty) {"Panel $index crosses painted shell at $bounds"}
          }
          for((p,r)in l.wells) {
            val outside=Path();check(outside.op(Kit.circle(p.x,p.y,r+16),v.deckPath(),Path.Op.DIFFERENCE));check(outside.isEmpty) {"Well is less than 16 dp from the deck edge"}
          }
        }
      }
  }
  private fun matrix() {
    for((w,h)in sizes)for(hand in listOf("right","left"))for(paired in listOf(false,true)) {
      val v=create(w,h,hand,paired)
      main {v.screen.connection="LOCAL · 12 MS"}
      for(state in listOf("live","off","blocked","stopped")) {
        if(state=="live")stream(v)else main {v.sample(null);v.showMotionState(when(state){"off"->"M5";"blocked"->"M2";else->"M4"})}
        for(page in RemoteTelemetry.Page.entries) {
          main {v.selectPage(page)}
          val name="${w}x$h-$hand-${if(paired)"paired"else"unpaired"}-$state-${page.name.lowercase()}"
          capture(v,name)
          checkCase("Fit $name") {main {
            val glass=v.motionGlass;val d=glass.resources.displayMetrics.density
            for(item in glass.drawnInk) {
              check(item.size>=if(item.numeric)12f else 10f)
              check(item.bounds.left>=4&&item.bounds.right<=glass.width/d-4&&item.bounds.top>=3&&item.bounds.bottom<=glass.height/d-3) {"Clipped ${item.text}: ${item.bounds}"}
            }
            measurements.put(JSONObject().put("case",name).put("status",JSONArray(v.screen.drawnInk.map {it.text}))
              .put("ink",JSONArray(glass.drawnInk.map {JSONObject().put("text",it.text).put("size",it.size).put("bounds",it.bounds.toString())})))
          }}
        }
      }
    }
  }
  private fun modes() {
    val local=LookRelay(49560);relay=local;local.configure("remote","normal");local.replyPings=false
    main {
      targetContext.getSharedPreferences("modes",0).edit().clear().putBoolean("remote.motion",false).commit()
      targetContext.getSharedPreferences("controller",0).edit().clear().commit()
      // This probe observes a fresh join before RTT, rather than a saved seat's welcome banner.
      targetContext.getSharedPreferences("seats",0).edit().clear().commit()
      PressFeedback.get(targetContext).sound=PressFeedback.Sound.OFF
    }
    activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("mode","remote").putExtra("show-controller",true).putExtra("effects",false)) as MainActivity
    await("activity focused") {main {activity!!.hasWindowFocus()}}
    main {activity!!.getPreferences(0).edit().putString("name","Player").commit();call("join",local.join,"qr")}
    await("local connection") {main {(field("session") as ControllerSession).indicator.light==ConnectionIndicator.Light.CONNECTED}}
    fun modeEvents()=local.events.filter {it.optString("event")=="controller-mode"}
    fun view(kind:String="remote",modes:List<String> = listOf("remote","wheel","flight","gamepad"))=JSONObject().put("kind",kind).put("title","Mode fixture")
      .put("modes",JSONArray(modes)).put("instruments",JSONObject().put("lcd",JSONArray(gameLines)))
      .apply {if(kind=="remote")put("buttons",JSONArray().put(JSONObject().put("id","face.south").put("label","A")).put(JSONObject().put("id","face.east").put("label","B")))}
    checkCase("F2: remote game lines and route survive real transport before RTT") {
      local.customView(view())
      await("Remote instruments from the loopback game") {main {(field("surface") as? RemoteSurface)?.screen?.gameLines==gameLines}}
      val v=main {(field("surface") as RemoteSurface).also {it.screen.clearMessage()}};render(v)
      main {
        val texts=v.screen.drawnInk.map {it.text}
        check(texts.containsAll(gameLines)&&texts.contains("VIA SERVER")) {"Wrong wire readout: $texts"}
        check(texts.none {it.contains("—")||it.contains(" MS")}) {"Unmeasured RTT in $texts"}
      }
      capture(v,"wire-status-before-rtt")
    }
    local.replyPings=true
    checkCase("controller-mode: supported view reports, MENU changes, no duplicates, welcome repeats") {
      local.customView(view());await("first remote mode event",2000) {modeEvents().size==1}
      check(modeEvents().last().getJSONObject("payload").getString("mode")=="remote")
      repeat(4) {local.customView(view())};SystemClock.sleep(150);check(modeEvents().size==1)
      main {call("options");(field("settingsMenu") as LCDMenu).rows.first {it.title=="Shape"}.action(1)}
      await("MENU wheel report") {modeEvents().size==2};check(modeEvents().last().getJSONObject("payload").getString("mode")=="wheel")
      main {call("closeSettings")}
      local.customView(view(modes=listOf("flight","remote")));await("game switches to flight") {modeEvents().size==3}
      check(modeEvents().last().getJSONObject("payload").getString("mode")=="flight")
      local.resumeWelcome(false);await("welcome reports flight before the host sends its next view") {modeEvents().size==4}
      local.view()
      SystemClock.sleep(150);check(modeEvents().size==4)
      val hellos=local.hellos;local.drop()
      await("socket reconnect",15000) {local.hellos>hellos&&modeEvents().size==5}
      SystemClock.sleep(150);check(modeEvents().size==5)
      local.customView(view("gamepad",listOf("gamepad","remote")));await("gamepad report") {modeEvents().size==6}
      local.customView(view("waiting",listOf("wheel")));SystemClock.sleep(150)
      main {ControllerMode.save(activity!!,ControllerMode.WHEEL);call("switchModeLive")}
      SystemClock.sleep(150);check(modeEvents().size==6) {"Reported an unlisted mode/non-controller view"}
      measurements.put(JSONObject().put("modeEvents",JSONArray(modeEvents())))
    }
  }
  override fun onStart() {
    val bundle=Bundle()
    try {
      shell("settings put secure immersive_mode_confirmations confirmed")
      shell("settings put system sound_effects_enabled 0");shell("media volume --stream 3 --set 0")
      main {Fonts.init(targetContext.assets);PressFeedback.get(targetContext).sound=PressFeedback.Sound.OFF}
      if(part in listOf("all","regressions")) {statusChecks();keyChecks();glassChecks();geometry();modes()}
      if(part in listOf("all","regressions","notices"))noticeChecks()
      if(part in listOf("all","regressions","pro"))proChecks()
      if(part=="noticePictures")noticePictures()
      if(part=="geometry")geometry()
      if(part=="transport")modes()
      if(part in listOf("all","matrix"))matrix()
    }catch(e:Throwable) {failures.put(JSONObject().put("case","runner").put("error",e.stackTraceToString()))}
    finally {main {activity?.finish()};relay?.close()}
    val result=JSONObject().put("passed",failures.length()==0).put("checks",checks).put("failures",failures).put("captures",captures).put("measurements",measurements)
    File(targetContext.filesDir,"remote-v3-results-$part.json").writeText(result.toString(2))
    bundle.putString("stream","\n"+JSONObject().put("checks",checks.length()).put("failures",failures).toString(2)+"\n")
    bundle.putBoolean("passed",failures.length()==0);finish(if(failures.length()==0)Activity.RESULT_OK else Activity.RESULT_CANCELED,bundle)
  }
}
