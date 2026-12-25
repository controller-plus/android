package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import java.io.File
import java.io.FileInputStream
import org.json.JSONArray
import org.json.JSONObject

/** Offline pixel/layout checks. No game, browser, store or mail app is opened.
 * Build with -PtestRunner=controller.plus.ControllerLookAndroidInstrumentation. */
class ControllerLookAndroidInstrumentation:Instrumentation() {
  private var activity:MainActivity?=null
  private var part="all"
  private var device="all"
  private val results=mutableListOf<String>()
  private val captures=JSONArray()
  override fun onCreate(args:Bundle?){super.onCreate(args);part=args?.getString("part")?:part;device=args?.getString("device")?:device;start()}
  private fun <T> main(work:()->T):T {var result:Result<T>?=null;runOnMainSync {result=runCatching(work)};return result!!.getOrThrow()}
  private fun field(name:String)=activity!!.javaClass.getDeclaredField(name).apply {isAccessible=true}.get(activity)
  private fun call(name:String,vararg args:Any?)=activity!!.javaClass.declaredMethods.first {it.name==name&&it.parameterCount==args.size}.apply {isAccessible=true}.invoke(activity,*args)
  private fun remote()=field("surface") as RemoteSurface
  private fun session()=field("session") as ControllerSession
  private fun panel()=field("controllerPanel") as ControllerPanel
  private fun shell(command:String)=uiAutomation.executeShellCommand(command).use {p->FileInputStream(p.fileDescriptor).bufferedReader().readText()}
  private fun await(label:String,test:()->Boolean) {
    val end=SystemClock.uptimeMillis()+10000
    while(SystemClock.uptimeMillis()<end){if(test())return;SystemClock.sleep(60)}
    error("Timed out: $label")
  }
  private fun closeActivity() {
    val old=activity?:return
    main {old.finish()}
    await("activity destroyed"){main {old.isDestroyed}}
    waitForIdleSync();activity=null
  }
  private fun launch(mode:String="remote") {
    closeActivity()
    main {
      targetContext.getSharedPreferences("modes",0).edit().clear().commit()
      targetContext.getSharedPreferences("controller",0).edit().clear().commit()
    }
    activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("mode",mode).putExtra("show-controller",true).putExtra("effects",false)) as MainActivity
    await("controller ready"){main {
      val drawing=(field("surface") as? DrawnSurface)?:field("pad") as ControllerPad
      activity!!.hasWindowFocus()&&drawing.width>0&&!drawing.isLayoutRequested&&
        (if(mode=="remote")drawing.height>drawing.width else drawing.width>drawing.height)
    }}
    main {call("stopSurfaceMotion");(field("surface") as? DrawnSurface)?.attract=false;(field("pad") as ControllerPad).attract=false}
  }
  private fun size(w:Int,h:Int) {
    // Changing wm size can recreate an Activity for smallestScreenSize. Finish before the
    // change and launch again, so checks never inspect the old, detached Activity.
    closeActivity()
    shell("wm size ${w*2}x${h*2}");shell("wm density 320")
    SystemClock.sleep(220)
  }

  private fun capture(name:String,view:View?=null) {
    waitForIdleSync();SystemClock.sleep(550)
    fun take()=if(view==null)uiAutomation.takeScreenshot()?:error("No screenshot") else main {
      Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also {view.draw(Canvas(it))}
    }
    fun visible(image:Bitmap):Boolean {
      var lit=0;var total=0
      for(y in 0 until image.height step maxOf(1,image.height/80))for(x in 0 until image.width step maxOf(1,image.width/60)) {
        val color=image.getPixel(x,y);total++
        if(Color.red(color)>24||Color.green(color)>24||Color.blue(color)>24)lit++
      }
      return lit>total*.02
    }
    var image=take();val end=SystemClock.uptimeMillis()+5000
    while(!visible(image)&&SystemClock.uptimeMillis()<end) {image.recycle();SystemClock.sleep(200);image=take()}
    check(visible(image)){"Blank rendered frame: $name"}
    File(targetContext.filesDir,"look-android-$name.png").outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)}
    captures.put(JSONObject().put("name",name).put("width",image.width).put("height",image.height).put("source",if(view==null)"Android screenshot" else "native View.draw"))
    image.recycle()
  }

  private fun config(hand:String,buttons:Int,stick:Boolean) = main {
    val p=RemotePreferences(activity!!);p.hand(hand);p.buttons(buttons);p.stick(stick)
    call("refreshRemoteLayout")
    val r=remote();r.config=r.config.copy(labels=listOf("A","B"))
    r.screen.player="CONTROLLER+";r.screen.connection="NOT CONNECTED"
    r.screen.gameLines=listOf("LAYOUT PREVIEW","ROUND 1","READY")
    session().showStatus(StatusCatalog.of("M3"))
  }
  private fun deckCheck()=main {
    val l=remote().remoteLayout
    val deck=remote().deckPath()
    val body=RemoteSurface::class.java.getDeclaredMethod("shellPath").apply {isAccessible=true}.invoke(remote()) as Path
    val bezel=l.lcd.rect().apply {inset(-6f,-6f)}
    for((name,part) in listOf("deck" to deck,"bezel" to Kit.rect(bezel,10f),"center" to Kit.rect(l.centerKey.rect(),11f),"menu" to Kit.rect(l.menuKey.rect(),11f),"notice" to Kit.rect(l.notice.rect(),13f),"aim" to Kit.rect(l.aim.rect(),17f))) {
      val outside=Kit.minus(part,body)
      check(outside.isEmpty){"$name leaves shell at ${Kit.box(outside)}; ${l.width}x${l.height}, scale=${l.scale}, ${l.config}"}
    }
    for((at,r) in l.wells) {
      val wanted=Kit.circle(at.x,at.y,r*1.6f)
      val outside=Path().apply {check(op(wanted,deck,Path.Op.DIFFERENCE))}
      check(outside.isEmpty){"A padded control leaves the actual deck path"}
    }
    check(remote().motionGlass.width>0&&remote().motionGlass.height>=100*remote().resources.displayMetrics.density)
  }
  private fun matrix() {
    size(390,844);launch()
    for((name,w,h)in listOf(Triple("short",320,568),Triple("small",320,640),Triple("standard",390,844),Triple("large",430,932),Triple("tablet",800,1280))) {
      size(w,h);launch()
      for(hand in listOf("right","left"))for(buttons in 1..2)for(stick in listOf(false,true)) {
        config(hand,buttons,stick)
        capture("$name-$hand-$buttons-${if(stick)"stick" else "buttons"}");deckCheck()
      }
    }
    size(390,844);launch();config("right",2,true)
    main {remote().config=remote().config.copy(labels=listOf("Swing","Lob"))};capture("standard-custom-labels")
    main {remote().config=remote().config.copy(labels=listOf("Power stroke","Quick volley"))};capture("standard-long-labels")
    results.add("40 Remote captures: short/small/standard/large/tablet, both hands, one/two buttons, stick off/on; native padded-circle subtraction passed for every well.")
  }
  private fun notices() {
    size(390,844);launch();config("right",2,true)
    for((sizeName,w,h) in listOf(Triple("small",320,640),Triple("standard",390,844),Triple("large",430,932),Triple("tablet",800,1280)).filter {device=="all"||it.first==device}) {
    size(w,h);launch();config("right",2,true)
    for(code in listOf("S1","S2","S3","S4","J1","J2","J3","J4","J5","J6","L2","L3","L4","L5","N1","N2","N3","N4","N5","N6","N7","D1","D2","D3","D4","D5","D6","V1","V2","V3","C1","M3","M4","M5","G1")) {
      main {session().showStatus(StatusCatalog.of(code))}
      capture("$sizeName-notice-$code")
      main {check(remote().screen.remoteSummary?.code==code);check(remote().screen.remoteSummary?.text==StatusCatalog.of(code).text)}
    }
    }
    size(390,844);launch();config("right",2,true)
    main {remote().showStatus(StatusCatalog.of("L2"),AppStatus("X42","The game needs another controller. Connect a second phone to continue."))}
    capture("notice-two-statuses")
    val page=main {remote().telemetry.page};check(main {remote().screen.remoteSummary?.code=="L2"&&remote().telemetry.page==page})
    main {remote().showStatus(AppStatus("X42","The game needs another controller. Connect a second phone to continue."))};capture("notice-X42")
    main {remote().showStatus(null);remote().screen.hint=""};capture("notice-clear")
    results.add("140 catalog notice captures at small/standard/large/tablet sizes, an unknown X42 notice, two simultaneous statuses, physical notice scrolling and the clear aim hint rendered on LCDs.")
  }
  private fun buttons(v:View):List<Button> = if(v is Button)listOf(v) else if(v is ViewGroup)(0 until v.childCount).flatMap {buttons(v.getChildAt(it))} else emptyList()
  private fun click(text:String,root:View?=null) {
    await("key $text"){main {
      val v=root?:panel().view
      v.isShown&&v.hasWindowFocus()&&!v.isLayoutRequested&&buttons(v).any {it.text.toString().equals(text,true)&&it.width>0&&it.height>0}
    }}
    val at=main {
      val key=buttons(root?:panel().view).first {it.text.toString().equals(text,true)}
      val xy=IntArray(2);key.getLocationOnScreen(xy);P(xy[0]+key.width/2f,xy[1]+key.height/2f)
    }
    val began=SystemClock.uptimeMillis()
    for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
      val event=MotionEvent.obtain(began,SystemClock.uptimeMillis(),action,at.x,at.y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
      sendPointerSync(event);event.recycle()
    }
    waitForIdleSync()
  }
  private fun dismissClipboardPreview() {
    // Android's clipboard window can consume the first outside tap. Touch the inert LCD
    // heading before closing the report, just as a player dismisses that system preview.
    val at=main {val v=panel().note;val xy=IntArray(2);v.getLocationOnScreen(xy);P(xy[0]+v.width/2f,xy[1]+12*v.resources.displayMetrics.density)}
    val began=SystemClock.uptimeMillis()
    for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
      val e=MotionEvent.obtain(began,SystemClock.uptimeMillis(),action,at.x,at.y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
      check(uiAutomation.injectInputEvent(e,true));e.recycle()
    }
    SystemClock.sleep(400);waitForIdleSync()
  }
  private fun panelCheck()=main {
    val p=panel();val boxes=mutableListOf<Rect>()
    check(p.dialog.isShowing){"The console is closed"}
    check(p.lcd.scroll.height>=p.lcd.words.lineHeight+p.lcd.words.paddingTop+p.lcd.words.paddingBottom-p.lcd.words.lineSpacingExtra){"The LCD cannot show a whole text line"}
    for(i in 0 until p.view.childCount) {
      val v=p.view.getChildAt(i);if(v.visibility!=View.VISIBLE)continue
      check(v.width>0&&v.height>0&&v.left>=0&&v.top>=0&&v.right<=p.view.width&&v.bottom<=p.view.height){"Panel part outside the display: ${v.javaClass} ${v.left},${v.top} ${v.width}x${v.height}"}
      val box=Rect(v.left,v.top,v.right,v.bottom)
      for(other in boxes)check(!Rect.intersects(box,other)){"Panel parts overlap: $box / $other"}
      boxes.add(box)
    }
  }
  private fun panels() {
    shell("pm disable-user --user 0 com.google.android.gm")
    shell("am start -W -n debug.controller.plus.test/controller.plus.ReportMailSetupActivity --ez enabled false")
    for((name,w,h)in listOf(Triple("small",320,640),Triple("standard",390,844),Triple("large",430,932),Triple("tablet",800,1280)).filter {device=="all"||it.first==device}) {
      size(w,h);launch();config("right",2,true)
      for((method,label)in listOf("showContact" to "contact","showConnectionDetails" to "details","reportProblem" to "report")) {
        main {call(method)};waitForIdleSync();panelCheck();capture("$name-$label")
        if(label=="report") {
          main {check(buttons(panel().view).none {it.text.toString()=="Email report"})}
          click("Picture: Off");waitForIdleSync();capture("$name-report-picture-on")
          click("Edit report");waitForIdleSync();panelCheck();capture("$name-report-editor")
          click("a");main {check(panel().lcd.text.startsWith("What happened?\na\n"))}
          click("Done editing")
          click("Copy report")
          val text=main {(activity!!.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip!!.getItemAt(0).text.toString()}
          check(text.startsWith("What happened?\na\n")&&text.contains("Connection details"))
          capture("$name-report-copied",main {panel().view})
          dismissClipboardPreview()
        }
        click(if(label=="report")"Cancel" else "Close");waitForIdleSync()
      }
      main {call("namePrompt",false,null)};waitForIdleSync();panelCheck();capture("$name-name-editor");click("Cancel")
      main {call("askToUpdate",JSONObject().put("game","Layout preview").put("minimum","99.0.0"))};waitForIdleSync();capture("$name-update");click("Not now",main {(field("updateDialog") as android.app.Dialog).window!!.decorView})
      main {call("showGuide");(field("appGuide") as AppGuide).open(6)};waitForIdleSync();capture("$name-settings-help");main {(field("appGuide") as AppGuide).onClose()}
      main {call("options")};waitForIdleSync();capture("$name-settings");main {call("closeSettings")};waitForIdleSync()
    }
    results.add("Contact, details, report, report editor, copied feedback and name editor passed for $device; physical report typing and clipboard contents passed. Settings and help captured.")
    // The same console adapts to landscape independently of Remote's portrait orientation.
    for((name,w,h)in listOf(Triple("small",320,640),Triple("standard",390,844),Triple("large",430,932),Triple("tablet",800,1280)).filter {device=="all"||it.first==device}) {
      size(w,h)
      shell("settings put system accelerometer_rotation 0");shell("settings put system user_rotation 1")
      launch("gamepad")
      main {call("options")};waitForIdleSync()
      for((method,label)in listOf("showContact" to "contact","showConnectionDetails" to "details","reportProblem" to "report")) {
        main {call(method)}
        await("panel opened"){main {(field("controllerPanel") as? ControllerPanel)?.dialog?.isShowing==true}}
        await("landscape panel"){main {panel().view.width>panel().view.height}}
        waitForIdleSync();panelCheck();capture("$name-landscape-$label")
        if(label=="report") {click("Edit report");waitForIdleSync();panelCheck();capture("$name-landscape-report-editor")}
        main {panel().close()}
      }
    }
  }

  private fun landscapeNotices() {
    main {activity?.finish()};waitForIdleSync();activity=null
    for((name,w,h) in listOf(Triple("small",320,640),Triple("standard",390,844),Triple("large",430,932),Triple("tablet",800,1280)).filter {device=="all"||it.first==device}) {
      size(w,h)
      shell("settings put system accelerometer_rotation 0");shell("settings put system user_rotation 1")
      activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra("mode","gamepad").putExtra("show-controller",true).putExtra("effects",false)) as MainActivity
      await("landscape gamepad"){main {val p=field("pad") as ControllerPad;p.width>p.height&&p.width>0&&activity!!.hasWindowFocus()}}
      for(code in listOf("N1","S1","S2","N3","V1")) {
        main {session().showStatus(StatusCatalog.of(code))};capture("$name-landscape-notice-$code")
      }
      main {activity!!.finish()};waitForIdleSync();activity=null
    }
    results.add("20 landscape notice-module captures across four device sizes, including two- and three-action layouts.")
  }
  private fun extras() {
    for((name,w,h)in listOf(Triple("small",320,640),Triple("standard",390,844),Triple("large",430,932),Triple("tablet",800,1280)).filter {device=="all"||it.first==device}) {
      size(w,h);launch();config("right",2,true)
      for((tag,text)in listOf("unavailable" to "Bluetooth is unavailable on this device.",
        "discovery-denied" to "Discoverability was not allowed, so other devices may not find this phone.",
        "off" to "Turn on Bluetooth to use Bluetooth controller.")) {
        main {call("bluetoothNotice",text)};waitForIdleSync();panelCheck();capture("$name-bluetooth-$tag");main {panel().close()}
      }
      main {(field("root") as Stage).welcome("Welcome back, Player")}
      capture("$name-welcome");deckCheck()
    }
    results.add("Bluetooth notices and the resumed-player LCD rendered for $device; the Remote bounds remain valid.")
  }
  private fun input() {
    size(390,844);launch();config("right",2,true)
    val r=main {remote()};var latest=Controls()
    main {r.onInput={latest=it.copy()}}
    fun point(id:String)=main {val p=r.targetCenter(id)?:error("Missing $id");val xy=IntArray(2);r.getLocationOnScreen(xy);P(p[0]+xy[0],p[1]+xy[1])}
    var began=SystemClock.uptimeMillis()
    fun send(action:Int,p:P){val e=MotionEvent.obtain(began,SystemClock.uptimeMillis(),action,p.x,p.y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN};sendPointerSync(e);e.recycle();waitForIdleSync()}
    for((id,index)in listOf("face.south" to 0,"face.east" to 1)) {
      val p=point(id);began=SystemClock.uptimeMillis();send(MotionEvent.ACTION_DOWN,p)
      check(main {latest.buttons[index]==1.0})
      send(MotionEvent.ACTION_MOVE,P(2f,2f));check(main {latest.buttons[index]==1.0})
      capture("pressed-$index")
      send(MotionEvent.ACTION_UP,P(2f,2f));check(main {latest.buttons.all {it==0.0}})
    }
    fun multi(action:Int,points:List<Pair<Int,P>>) {
      val props=points.map {(pointerId,_)->MotionEvent.PointerProperties().apply {this.id=pointerId;toolType=MotionEvent.TOOL_TYPE_FINGER}}.toTypedArray()
      val coords=points.map {(_,p)->MotionEvent.PointerCoords().apply {x=p.x;y=p.y;pressure=1f;size=1f}}.toTypedArray()
      val event=MotionEvent.obtain(began,SystemClock.uptimeMillis(),action,points.size,props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
      sendPointerSync(event);event.recycle();waitForIdleSync()
    }
    val a=point("face.south");val b=point("face.east");began=SystemClock.uptimeMillis()
    multi(MotionEvent.ACTION_DOWN,listOf(0 to a))
    multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),listOf(0 to a,1 to b))
    check(main {latest.buttons[0]==1.0&&latest.buttons[1]==1.0})
    capture("pressed-both")
    multi(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),listOf(0 to a,1 to b))
    multi(MotionEvent.ACTION_UP,listOf(0 to a));check(main {latest.buttons.all {it==0.0}})
    main {r.showStatus(StatusCatalog.of("L2"),AppStatus("X42","Connect another controller to continue playing."))}
    val firstPage=main {r.telemetry.page}
    val view=point("remote.view");began=SystemClock.uptimeMillis()
    multi(MotionEvent.ACTION_DOWN,listOf(0 to view))
    multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),listOf(0 to view,1 to a))
    check(main {latest.buttons[0]==1.0})
    multi(MotionEvent.ACTION_POINTER_UP,listOf(0 to view,1 to a));SystemClock.sleep(100)
    check(main {latest.buttons[0]==1.0}){"VIEW released the held A button"}
    check(main {r.telemetry.page!=firstPage}){"VIEW did not advance"}
    multi(MotionEvent.ACTION_UP,listOf(1 to a));check(main {latest.buttons.all {it==0.0}})
    main {r.showStatus(StatusCatalog.of("M3"))}
    val p=point("stick.up");began=SystemClock.uptimeMillis();send(MotionEvent.ACTION_DOWN,p);send(MotionEvent.ACTION_MOVE,P(p.x,p.y-80))
    check(main {latest.axes[1]<-.5});send(MotionEvent.ACTION_CANCEL,p);check(main {latest.axes[0]==0.0&&latest.axes[1]==0.0})
    main {
      val oldLines=r.screen.gameLines;val oldNotice=r.screen.remoteSummary
      r.screen.gameLines=listOf("PRIVATE ONE");r.screen.remoteSummary=AppStatus("X1","PRIVATE NOTICE ONE")
      val picture=ProblemReporter.screenshot(r,r.screen)?:error("Missing controller picture")
      r.screen.gameLines=listOf("PRIVATE TWO");r.screen.remoteSummary=AppStatus("X2","PRIVATE NOTICE TWO")
      val other=ProblemReporter.screenshot(r,r.screen)?:error("Missing second picture")
      check(picture.sameAs(other)){"Private LCD contents changed the controller picture"};other.recycle()
      r.screen.gameLines=oldLines;r.screen.remoteSummary=oldNotice
      File(targetContext.filesDir,"look-android-controller-attachment.png").outputStream().use {picture.compress(Bitmap.CompressFormat.PNG,100,it)}
      val visible=Bitmap.createBitmap(r.width,r.height,Bitmap.Config.ARGB_8888).also {r.draw(Canvas(it))}
      check(!picture.sameAs(visible));check(r.screen.visibility==View.VISIBLE&&r.motionGlass.visibility==View.VISIBLE)
      picture.recycle();visible.recycle()
    }
    // Capture the outgoing chooser in-process: no mail app or browser is opened.
    shell("am start -W -n debug.controller.plus.test/controller.plus.ReportMailSetupActivity --ez enabled true")
    var draft:Intent?=null
    val monitor=object:ActivityMonitor() {
      override fun onStartActivity(intent:Intent):ActivityResult? {
        if(intent.action==Intent.ACTION_CHOOSER) {
          @Suppress("DEPRECATION")
          draft=intent.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent
          return ActivityResult(Activity.RESULT_OK,null)
        }
        return null
      }
    }
    addMonitor(monitor)
    try {
      main {call("reportProblem")};waitForIdleSync();click("Picture: Off")
      // Nothing written: Email report opens the report for writing, however often it is tapped.
      repeat(2) {click("Email report");check(draft==null);click("Done editing")}
      click("Email report");main {(panel().lcd.words as EditText).let {it.setText("The wheel turns the wrong way\n"+it.text)}}
      click("Done editing");click("Email report")
      val intent=draft?:error("Mail chooser missing")
      check(intent.getStringArrayExtra(Intent.EXTRA_EMAIL)?.single()==ProblemReport.EMAIL)
      check(intent.getStringExtra(Intent.EXTRA_TEXT)?.contains("What happened?")==true)
      @Suppress("DEPRECATION") val uri=intent.getParcelableExtra(Intent.EXTRA_STREAM) as? android.net.Uri
      check(uri!=null&&intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0)
      val png=activity!!.contentResolver.openInputStream(uri!!)!!.use {BitmapFactory.decodeStream(it)}
      check(png!=null&&png.width>0&&png.height>png.width);png.recycle()
    } finally {removeMonitor(monitor)}
    main {
      val locale=java.util.Locale.getDefault()
      try {java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr"));call("namePrompt",false,null)}
      finally {java.util.Locale.setDefault(locale)}
    }
    waitForIdleSync()
    main {
      val editor=panel().lcd.words as EditText
      val original=editor.text.toString()
      buttons(panel().view).first {it.text.toString()=="a"}.performClick()
      buttons(panel().view).first {it.contentDescription?.toString()=="Change language"}.performClick()
      buttons(panel().view).first {it.text.toString()=="a"}.performClick()
      check(editor.text.toString()=="aa"+original){"Language change removed report/name text"}
      editor.setText("a".repeat(24));editor.setSelection(24)
      buttons(panel().view).first {it.text.toString()=="a"}.performClick()
      check(editor.length()==24&&editor.selectionStart==24){"Name limit or cursor failed"}
      buttons(panel().view).first {it.contentDescription?.toString()=="Done"}.performClick()
      check(editor.length()==24&&!editor.text.contains('\n')){"Name entry became multiline"}
      panel().close()
    }
    results.add("Real A/B presses, simultaneous A+B, a notice page turn while A stays held, slide ownership, release, stick movement/cancel, picture privacy and an intercepted email draft with a readable PNG grant passed; no mail app was opened.")
    results.add("The controller keyboard keeps existing text across a language change and honours the 24-character name limit.")
  }
  override fun onStart() {
    val result=Bundle();var code=Activity.RESULT_CANCELED
    try {
      if(part in listOf("all","matrix"))matrix()
      if(part in listOf("all","notices"))notices()
      if(part in listOf("all","panels"))panels()
      if(part in listOf("all","input"))input()
      if(part in listOf("all","bars"))landscapeNotices()
      if(part in listOf("all","extras"))extras()
      result.putBoolean("passed",true);result.putString("stream","\n"+results.joinToString("\n")+"\n");code=Activity.RESULT_OK
    } catch(e:Throwable){result.putBoolean("passed",false);result.putString("stream","\nFAIL: ${e.stackTraceToString()}\n")}
    finally {
      File(targetContext.filesDir,"look-android-captures-${part}${if(device=="all")"" else "-$device"}.json").writeText(captures.toString(2))
      File(targetContext.filesDir,"look-android-results-${part}${if(device=="all")"" else "-$device"}.txt").writeText(result.getString("stream")?:"")
      runCatching {closeActivity()};shell("settings put system user_rotation 0");shell("settings put system accelerometer_rotation 0");shell("wm size reset");shell("wm density reset")
    }
    finish(code,result)
  }
}
