package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.*
import android.graphics.Bitmap
import android.os.*
import android.view.*
import android.widget.*
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URL

/** Local-only QA. Build with -PtestRunner=controller.plus.RemoteTransparencyInstrumentation. */
class RemoteTransparencyInstrumentation : Instrumentation() {
  private var base="http://10.0.2.2:48401"
  private var part="all"
  private var activity:MainActivity?=null
  private val results=mutableListOf<String>()
  override fun onCreate(arguments:Bundle?){super.onCreate(arguments);base=arguments?.getString("fixture")?:base;part=arguments?.getString("part")?:part;start()}
  private fun fixture(path:String):JSONObject=JSONObject(URL("$base/$path").openConnection().apply {connectTimeout=5000;readTimeout=5000}.getInputStream().bufferedReader().use {it.readText()})
  private fun <T> main(work:()->T):T {var result:T?=null;runOnMainSync {result=work()};@Suppress("UNCHECKED_CAST") return result as T}
  private fun field(name:String):Any?=activity!!.javaClass.getDeclaredField(name).apply {isAccessible=true}.get(activity)
  private fun call(name:String,vararg args:Any?):Any?=activity!!.javaClass.declaredMethods.first {it.name==name&&it.parameterCount==args.size}.apply {isAccessible=true}.invoke(activity,*args)
  private fun session()=field("session") as ControllerSession
  private fun remote()=field("surface") as? RemoteSurface
  private fun await(label:String,timeout:Long=12000,test:()->Boolean){val end=SystemClock.uptimeMillis()+timeout;while(SystemClock.uptimeMillis()<end){if(test())return;SystemClock.sleep(60)};error("Timed out: $label")}
  private fun shell(command:String):String=uiAutomation.executeShellCommand(command).use {p->FileInputStream(p.fileDescriptor).bufferedReader().readText()}
  private fun launch(join:String?,hand:String="right",stick:Boolean=false,buttons:Int=2,suggested:Boolean=false){
    activity?.let {main {it.finish()};waitForIdleSync()}
    main {
      targetContext.getSharedPreferences("modes",0).edit().clear().commit()
      targetContext.getSharedPreferences("controller.plus.MainActivity",0).edit().putString("name","Remote QA").commit()
    }
    val intent=Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("effects",false)
      .putExtra("remote-hand",hand).putExtra("remote-stick",stick).putExtra("remote-buttons",buttons)
    if(!suggested)intent.putExtra("mode","remote").putExtra("show-controller",true)
    join?.let {intent.putExtra("join",it)}
    activity=startActivitySync(intent) as MainActivity
    await("activity focus"){
      uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Got it")?.firstOrNull {it.packageName?.toString()=="com.android.systemui"}?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
      main {activity!!.hasWindowFocus()}
    }
    if(join!=null)await("remote layout"){main {remote()?.let {it.height>it.width&&it.width>0}==true}}
    waitForIdleSync()
  }
  private fun point(id:String):Pair<Float,Float> {
    await("laid out Remote"){main {remote()?.let {it.width>0&&it.height>it.width&&!it.isLayoutRequested&&activity!!.hasWindowFocus()}==true}}
    waitForIdleSync()
    return main {
      val r=remote()?:error("Remote missing");val p=r.targetCenter(id)?:error("Target $id missing");val xy=IntArray(2);r.getLocationOnScreen(xy);(xy[0]+p[0]) to (xy[1]+p[1])
    }
  }
  private fun touch(action:Int,down:Long,p:Pair<Float,Float>){val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,p.first,p.second,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN};sendPointerSync(e);e.recycle()}
  private fun capture(name:String){
    if(main {activity!=null&&remote()!=null})await("portrait before capture") {main {remote()?.let {it.width>0&&it.height>it.width&&!it.isLayoutRequested&&activity!!.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT}==true}}
    await("window bounds before capture") {
      val bounds=android.graphics.Rect();uiAutomation.rootInActiveWindow?.getBoundsInScreen(bounds)
      main {activity?.window?.decorView?.let {bounds.width()>0&&bounds.left>=0&&bounds.top>=0&&bounds.right<=it.width+1&&bounds.bottom<=it.height+1} ?: true}
    }
    waitForIdleSync();SystemClock.sleep(500)
    val bitmap=uiAutomation.takeScreenshot()?:error("No screenshot")
    File(targetContext.filesDir,"remote-$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
  }
  private fun status(code:String)=await(code){main {session().currentStatus?.code==code}}
  private fun click(text:String){await("button $text"){uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)?.firstOrNull {it.text?.toString()?.equals(text,true)==true}?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)==true}}
  private fun connected()=await("connected"){main {session().indicator.light==ConnectionIndicator.Light.CONNECTED}}
  private fun layouts(config:JSONObject){
    for((name,size)in listOf("small" to "640x1280","large" to "860x1864")){
      shell("wm size $size");shell("wm density 320")
      for(hand in listOf("right","left"))for(stick in listOf(false,true)){
        launch(config.getString("join"),hand,stick);connected();SystemClock.sleep(3700)
        main {val r=remote()!!;check(r.config.hand==hand&&r.config.stick==stick);check(r.targetCenter("face.south")!=null);check(r.targetCenter("face.east")!=null)}
        capture("$name-$hand-${if(stick)"stick" else "buttons"}")
      }
    }
    launch(config.getString("join"),"left",false,1);connected();capture("large-left-one-button")
    check(main {remote()!!.targetCenter("face.east")==null})
    results.add("Nine Remote layout captures: both hands, stick off/on, small/large, and one button")
    layoutEdges(config)
  }
  private fun layoutEdges(config:JSONObject){
    shell("wm size 640x1280");shell("wm density 320")
    launch(config.getString("join"),"right",true);connected()
    fixture("labels")
    fixture("notice?code=D1&text="+java.net.URLEncoder.encode("Your computer cannot press keys yet. Allow Controller+ in System Settings, Privacy & Security, Accessibility on the computer, then return to the game.","UTF-8"))
    main {session().showStatus(StatusCatalog.of("L2"))}
    await("game labels and notice"){main {remote()!!.config.labels==listOf("Power stroke","Quick volley")&&session().notice?.code=="D1"}}
    capture("small-long-labels-two-statuses")
    shell("settings put global animator_duration_scale 0")
    try {
      // Draw the live view immediately: an emulator screenshot round trip can exceed the
      // entire 350 ms flash. This also checks that reduced motion retains the strength text.
      main {
        check(!android.animation.ValueAnimator.areAnimatorsEnabled())
        remote()!!.gesture(RemoteMotion.Event("swing",mapOf("power" to .75)))
        val view=activity!!.window.decorView
        val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        File(targetContext.filesDir,"remote-small-reduced-motion-swing.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
      }
    } finally {shell("settings put global animator_duration_scale 1")}
    results.add("Small phone with two full status messages, maximum-length labels and a Reduced Motion strength frame")
  }
  private fun inputAndUpgrade(config:JSONObject){
    fixture("reset");launch(config.getString("join"),suggested=true);connected()
    check(fixture("state").optBoolean("remoteAdvertised")) {"Remote was not advertised in hello"}
    check(main {remote()!=null&&!ControllerMode.hasSaved(activity!!)}) {"The Remote view did not select Remote"}
    var at=SystemClock.uptimeMillis();val p=point("face.south");touch(MotionEvent.ACTION_DOWN,at,p)
    await("A press"){fixture("state").optBoolean("pressed")}
    val outside=point("controller.options");touch(MotionEvent.ACTION_MOVE,at,outside);SystemClock.sleep(150)
    check(fixture("state").getJSONArray("buttons").getDouble(0)==1.0){"Sliding released A"}
    touch(MotionEvent.ACTION_UP,at,outside);await("A release"){fixture("state").optBoolean("released")}
    at=SystemClock.uptimeMillis();touch(MotionEvent.ACTION_DOWN,at,point("face.south"))
    await("A before focus loss"){fixture("state").getJSONArray("buttons").getDouble(0)==1.0}
    main {call("showConnectionDetails")}
    await("release on dialog focus loss"){fixture("state").getJSONArray("buttons").getDouble(0)==0.0}
    click("Close");touch(MotionEvent.ACTION_UP,at,p)
    main {remote()!!.recenter()};await("center event"){val e=fixture("state").getJSONArray("events");(0 until e.length()).any{e.getJSONObject(it).getString("event")=="remote-center"}}
    main {call("options")}
    await("settings"){main {field("settingsMenu")!=null}}
    main {
      for(key in listOf("Hand","Remote buttons","Remote stick","Connection details","Report a problem","Contact"))check(activity!!.menuWith(key).rows.any {it.key==key}){key}
      activity!!.menuWith("Hand").rows.first {it.key=="Hand"}.setting!!.set("left")
      activity!!.menuWith("Remote stick").rows.first {it.key=="Remote stick"}.setting!!.set("on")
      call("closeSettings")
    }
    await("left stick layout"){main {remote()?.let{it.config.hand=="left"&&it.config.stick}==true}}
    val s=point("stick.up");at=SystemClock.uptimeMillis();touch(MotionEvent.ACTION_DOWN,at,s);touch(MotionEvent.ACTION_MOVE,at,s.first to s.second-70)
    await("stick axis"){fixture("state").getJSONArray("axes").getDouble(1)<-.5}
    touch(MotionEvent.ACTION_CANCEL,at,s);await("stick cancel"){fixture("state").getJSONArray("axes").getDouble(1)==0.0}
    // A missed direct connection falls back, then upgrades without releasing a held input.
    fixture("block")
    await("relay fallback",20000){main {session().routeSummary.contains("Via server")}}
    check(main {session().displayPlayerId=="p1"}){"Relay alias replaced the desktop seat"}
    capture("relay-fallback-L2")
    main {
      call("options")
      activity!!.menuWith("Mouse & keys").rows.first {it.key=="Mouse & keys"}.action(1)
      check(session().linkStatus?.code=="D6")
      call("closeSettings")
    }
    await("relay control explanation"){main {remote()!=null}}
    capture("relay-mouse-keys-D6")
    var interruptions=0
    main {val session=session();val previous=session.onReady;session.onReady={ready->if(!ready)interruptions++;previous(ready)}}
    val a=point("face.south");at=SystemClock.uptimeMillis();touch(MotionEvent.ACTION_DOWN,at,a)
    await("held on relay"){fixture("state").getJSONArray("buttons").getDouble(0)==1.0}
    fixture("unblock")
    await("direct upgrade",20000){main {session().routeSummary.contains("Same Wi-Fi")}}
    check(main {interruptions==0&&session().controls.buttons[0]==1.0&&session().displayPlayerId=="p1"}){"Upgrade interrupted the held control"}
    touch(MotionEvent.ACTION_UP,at,a);await("release after upgrade"){fixture("state").getJSONArray("buttons").getDouble(0)==0.0}
    capture("direct-upgrade-kept-seat")
    main {remote()!!.sample(null)}
    fixture("feedback")
    await("Remote rumble result"){
      val events=fixture("state").getJSONArray("events")
      (0 until events.length()).any { i->val event=events.getJSONObject(i);event.optString("event")=="feedback-result"&&event.getJSONObject("payload").optString("id")=="qa-rumble"&&event.getJSONObject("payload").optString("status") in listOf("played","unavailable") }
    }
    fixture("scenario?name=relay-offline");fixture("block")
    status("N5");capture("remembered-computer-offline-N5")
    check(main {session().computers.all().isNotEmpty()}) {"A missing room erased the pairing"}
    fixture("unblock")
    await("room recovered",20000){main {session().routeSummary.contains("Same Wi-Fi")&&session().indicator.light==ConnectionIndicator.Light.CONNECTED}}
    check(main {session().displayPlayerId=="p1"})
    fixture("scenario?name=normal")
    results.add("A remembered computer recovered over its saved pinned direct address while the relay room stayed absent, without another scan")
    results.add("Real TLS/JSON input, A slide capture/release, stick cancel, local CENTER event, saved settings, and relay-to-direct upgrade with a held button")
  }
  private fun statuses(config:JSONObject){
    for((error,code)in listOf("unauthorized" to "S3","kicked" to "J2","pairing_revoked" to "J3","room_closed" to "J4","room_full" to "J5","resumed_elsewhere" to "J6","app_update_required" to "V1","computer_offline" to "N5","unknown_request" to "C1")){
      fixture("reset");launch(config.getString("plain"));connected();fixture("error?code=$error");status(code);capture("status-$code")
    }
    fixture("reset");fixture("scenario?name=pending");launch(config.getString("plain"));status("J1");capture("status-J1")
    fixture("reset");launch(config.getString("mismatch"));status("L3");capture("status-L3")
    fixture("reset");launch(config.getString("expired"));status("L5");capture("status-L5-expired-certificate")
    fixture("reset");launch(config.getString("plain"));connected();fixture("scenario?name=silent");fixture("close?code=1012");status("N3");capture("status-N3")
    for((close,reason,code) in listOf(Triple(4001,"Seat resumed","J6"),Triple(4003,"Removed","J2"))) {
      fixture("reset");launch(config.getString("plain"));connected()
      fixture("close?code=$close&reason="+java.net.URLEncoder.encode(reason,"UTF-8"));status(code);capture("close-$close-$code")
    }
    fixture("reset");fixture("scenario?name=no-view");launch(config.getString("plain"));connected();status("G1");capture("status-G1")
    fixture("reset");launch(config.getString("plain"));connected();fixture("slow");status("N4");capture("status-N4");fixture("slow?on=0")
    fixture("reset");launch(config.getString("plain"));connected()
    for(code in listOf("D1","D2","D3","D4","D5","D6","V2","Z42")){
      val text=if(code=="Z42")"A newer game can explain a new code. Keep the game open." else StatusCatalog.of(code).text.take(160)
      fixture("notice?code=$code&text="+java.net.URLEncoder.encode(text,"UTF-8"));status(code)
      check(main {session().notice!!.text==text});capture("notice-$code")
      check(main {remote()!!.screen.hint==code}) {"A full view overwrote the LCD code"}
    }
    fixture("view");await("notice cleared"){main {session().notice==null}}
    main {call("join","not-a-code","qr")};status("S2");capture("status-S2")
    results.add("Live failure frames and close/retry: S2/S3, J1–J6, L3, N3/N4/N5, V1/C1; host notices D1–D6, V2 and unknown Z42")
  }
  private fun reports(config:JSONObject){
    fixture("reset");launch(config.getString("plain"));connected();fixture("notice?code=D1");status("D1")
    main {call("showConnectionDetails")};SystemClock.sleep(300);capture("connection-details");click("Close")
    shell("pm disable-user --user 0 com.google.android.gm")
    shell("am start -W -n debug.controller.plus.test/controller.plus.ReportMailSetupActivity --ez enabled false")
    await("no mail app available") {main {activity!!.packageManager.queryIntentActivities(Intent(Intent.ACTION_SENDTO,android.net.Uri.parse("mailto:hello@controller.plus")),0).isEmpty()}}
    main {
      call("options")
      activity!!.menuWith("Report a problem").rows.first {it.key=="Report a problem"}.action(1)
    }
    await("report screenshot option from Settings") {
      uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Picture: Off")?.any {it.isEnabled}==true
    }
    check(uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Email report")?.none {it.text?.toString()?.equals("Email report",true)==true}==true)
    val motionWarnings=main {session().journal.snapshot().count {it.code=="M4"}}
    SystemClock.sleep(1500)
    check(main {session().journal.snapshot().count {it.code=="M4"}==motionWarnings}) {"An intentional dialog pause was logged as stopped sensors"}
    capture("report-preview");click("Copy report")
    val report=main {(activity!!.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip!!.getItemAt(0).text.toString()}
    for(secret in listOf("qa-only-join-token","qa-only-resume","qa-only-pairing","#v=1","install ID","install-id"))check(!report.contains(secret)){"Report leaked $secret"}
    check(report.contains("What happened?")&&report.contains("Connection details")&&report.contains("Remote"))
    File(targetContext.filesDir,"remote-report.txt").writeText(report)
    main {
      val r=remote()!!;val bitmap=ProblemReporter.screenshot(r,r.screen)!!
      val dir=File(activity!!.cacheDir,"reports").apply {mkdirs()};val file=File(dir,"qa-controller.png")
      file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
      File(targetContext.filesDir,"remote-controller-attachment.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
      val uri=FileProvider.getUriForFile(activity!!,"${activity!!.packageName}.reports",file)
      check(activity!!.contentResolver.openInputStream(uri)!!.use {it.read()}==137)
      try {FileProvider.getUriForFile(activity!!,"${activity!!.packageName}.reports",File(activity!!.filesDir,"private.txt"));error("Provider exposed private files")}catch(_:IllegalArgumentException){}
    }
    shell("am start -W -n debug.controller.plus.test/controller.plus.ReportMailSetupActivity --ez enabled true")
    main {call("reportProblem")}
    click("Picture: Off");click("Email report")
    main {((field("controllerPanel") as ControllerPanel).lcd.words as android.widget.EditText).let {it.setText("The wheel turns the wrong way\n"+it.text)}}
    click("Done editing");click("Email report")
    await("emulator mail target",15000) {
      val root=uiAutomation.rootInActiveWindow
      root?.findAccessibilityNodeInfosByText("Controller+ QA mail")?.firstOrNull()?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
      root?.findAccessibilityNodeInfosByText("Attachment readable: true")?.any { it.text?.contains("To: hello@controller.plus")==true }==true && root?.findAccessibilityNodeInfosByText("What happened?")?.isNotEmpty()==true
    }
    SystemClock.sleep(4000) // Let the clipboard overlay and copy toast leave the mail capture.
    capture("report-mail-attachment")
    shell("input keyevent 4")
    shell("pm enable com.google.android.gm")
    results.add("Connection details, editable report preview, no-mail Copy report, secret-free report and scoped screenshot FileProvider")
    results.add("Emulator-only mail target received the editable report and read the PNG using its temporary URI grant; no message was sent")
  }
  private fun platform(config:JSONObject){
    fixture("reset");launch(config.getString("plain"));connected()
    main {session().suspend()};status("N7");capture("status-N7-paused")
    main {session().resumeConnection()};connected()
    try {
      shell("svc wifi disable");shell("svc data disable")
      status("N1");capture("status-N1-offline")
    } finally {shell("svc wifi enable");shell("svc data enable")}
    connected()
    fixture("reset");launch(config.getString("join"));connected();fixture("block")
    try {
      shell("svc data enable");shell("svc wifi disable")
      await("mobile data network"){main {session().network=="cellular"}}
      status("L4");capture("status-L4-mobile-data")
    } finally {shell("svc wifi enable");fixture("unblock")}
    await("direct route after mobile data",20000){main {session().routeSummary.contains("Same Wi-Fi")&&session().indicator.light==ConnectionIndicator.Light.CONNECTED}}
    main {
      val preferences=field("remotePreferences") as RemotePreferences
      preferences.motion=false;call("startSurfaceMotion");call("reportMotion")
    }
    await("motion off"){main {(field("remoteProblem") as? AppStatus)?.code=="M5"}};capture("status-M5-motion-off")
    var at=SystemClock.uptimeMillis();val aim=point("remote.aim")
    touch(MotionEvent.ACTION_DOWN,at,aim);touch(MotionEvent.ACTION_MOVE,at,aim.first+main{remote()!!.width*.3f} to aim.second)
    touch(MotionEvent.ACTION_UP,at,aim)
    await("touch aim without fabricated motion") {fixture("state").let {it.getJSONArray("axes").getDouble(2)>.5&&it.optJSONObject("motion")==null}}
    main {
      (field("remotePreferences") as RemotePreferences).motion=true
      call("startSurfaceMotion")
    }
    SystemClock.sleep(300)
    main {(field("remoteSensors") as RemoteSensors).stop();call("reportMotion")}
    await("stopped samples"){main {(field("remoteProblem") as? AppStatus)?.code=="M4"}};capture("status-M4-no-samples")
    shell("pm revoke debug.controller.plus android.permission.CAMERA")
    shell("pm clear-permission-flags debug.controller.plus android.permission.CAMERA user-set user-fixed")
    main {call("scan")}
    await("camera permission prompt or denial"){main {session().linkStatus?.code=="S1"||!activity!!.hasWindowFocus()}}
    if(main {session().linkStatus?.code!="S1"})shell("input keyevent 4")
    status("S1")
    capture("status-S1-camera-denied")
    fixture("reset");fixture("scenario?name=silent");launch(config.getString("plain"));status("N6");capture("status-N6-connecting")
    status("N2");capture("status-N2-handshake-timeout")
    check(main {session().journal.snapshot().any {it.code=="N2"}})
    fixture("reset")
    launch(config.getString("plain").replace(":48401/",":48409/"));status("N2");capture("status-N2-refused")
    results.add("Platform checks: actual offline/restore, motion off and stopped samples, camera denial, initial connecting, bounded silent handshake and refused connection")
  }
  override fun onStart(){
    val bundle=Bundle()
    var result=Activity.RESULT_CANCELED
    try{
      shell("input keyevent 4") // Dismiss any stale permission window from an interrupted QA run.
      val config=fixture("config")
      if(part in listOf("all","layouts"))layouts(config)
      if(part=="edges")layoutEdges(config)
      if(part in listOf("all","input"))inputAndUpgrade(config)
      if(part in listOf("all","statuses"))statuses(config)
      if(part in listOf("all","platform"))platform(config)
      if(part in listOf("all","reports"))reports(config)
      File(targetContext.filesDir,"remote-results-$part.txt").writeText(results.joinToString("\n"))
      bundle.putString("stream","\n"+results.joinToString("\n")+"\n");bundle.putBoolean("passed",true)
      main {activity?.finish()};result=Activity.RESULT_OK
    }catch(e:Throwable){
      capture("failure-$part")
      bundle.putString("stream","\nFAIL: ${e.stackTraceToString()}\n");bundle.putBoolean("passed",false)
    }finally{shell("wm size reset");shell("wm density reset")}
    finish(result,bundle)
  }
}
