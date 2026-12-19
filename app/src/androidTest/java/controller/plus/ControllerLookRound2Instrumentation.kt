package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.*
import android.os.*
import android.view.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Native pixels and real OkHttp/relay traffic. Entirely local; no external service is used.
 * Build with -PtestRunner=controller.plus.ControllerLookRound2Instrumentation.
 * am instrument -w -e device small|standard|large|tablet [-e modes gamepad,remote,surface,wheel,flight]
 *   debug.controller.plus.test/controller.plus.ControllerLookRound2Instrumentation
 */
class ControllerLookRound2Instrumentation : Instrumentation() {
  private var activity: MainActivity? = null
  private var device = "standard"
  private var part = "all"
  private var modes = listOf("gamepad","remote","surface","wheel","flight")
  private lateinit var relay: LookRelay
  private val results = mutableListOf<String>()
  private val captures = JSONArray()
  override fun onCreate(args: Bundle?) {
    super.onCreate(args);device=args?.getString("device")?:device
    part=args?.getString("part")?:part
    args?.getString("modes")?.let { modes=it.split(',') };start()
  }
  private fun <T> main(work: () -> T): T {
    var result: Result<T>? = null
    runOnMainSync { result=runCatching(work) };return result!!.getOrThrow()
  }
  private fun field(name: String)=activity!!.javaClass.getDeclaredField(name).apply {isAccessible=true}.get(activity)
  private fun call(name: String,vararg args: Any?)=activity!!.javaClass.declaredMethods.first {it.name==name&&it.parameterCount==args.size}.apply {isAccessible=true}.invoke(activity,*args)
  private fun session()=field("session") as ControllerSession
  private fun stage()=field("root") as Stage
  private fun drawn(): View=(stage().getChildAt(0) as? ControllerLegacyPage) ?: if(field("kind")=="surface")field("gameSurface") as GameSurfaceView else (field("surface") as? DrawnSurface)?:field("pad") as ControllerPad
  private fun lcd()=when(val v=drawn()) {is ControllerPad->v.screen;is DrawnSurface->v.screen;is ControllerLegacyPage->v.screen;else->null}
  private fun shell(command: String)=uiAutomation.executeShellCommand(command).use {FileInputStream(it.fileDescriptor).bufferedReader().readText()}
  private fun await(label: String,test: () -> Boolean) {
    val end=SystemClock.uptimeMillis()+12000
    while(SystemClock.uptimeMillis()<end) {if(test())return;SystemClock.sleep(50)}
    error("Timed out: $label")
  }
  private fun closeActivity() {
    activity?.let { old->main {old.finish()};await("activity destroyed"){main {old.isDestroyed}} };activity=null
  }
  private fun launch(mode: String,scenario: String="normal") {
    closeActivity();relay.configure(mode,scenario)
    main {
      targetContext.getSharedPreferences("modes",0).edit().clear().commit()
      targetContext.getSharedPreferences("controller",0).edit().clear().commit()
    }
    activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("mode",if(mode=="surface")"gamepad" else mode).putExtra("show-controller",scenario!="full").putExtra("effects",false)) as MainActivity
    await("focus and layout"){main {activity!!.hasWindowFocus()&&drawn().width>0&&!drawn().isLayoutRequested}}
    main {
      activity!!.getPreferences(0).edit().putString("name","Alex").commit()
      call("join",relay.join,"qr")
    }
    await("admission"){main {if(scenario=="full")session().currentStatus?.code=="J5" else if(scenario=="pending")session().currentStatus?.code=="J1" else session().indicator.light==ConnectionIndicator.Light.CONNECTED&&field("kind")==if(mode=="surface")"surface" else "gamepad"}}
    await("settled controller"){main {val v=drawn();!v.isLayoutRequested&&activity!!.hasWindowFocus()&&if(mode=="remote")v.height>v.width else v.width>v.height}}
    waitForIdleSync()
    main {
      call("stopSurfaceMotion");(field("pad") as ControllerPad).attract=false
      (field("surface") as? DrawnSurface)?.attract=false
      (drawn() as? GameSurfaceView)?.captureElapsed=0
      stage().clearNotice()
    }
  }
  private fun bounds(): List<String> = main {
    val out=mutableListOf<String>()
    fun walk(v: View) {
      out.add("${v.javaClass.simpleName}:${v.left},${v.top},${v.right},${v.bottom}")
      // Text may wrap or scroll inside fixed glass. Check the LCD frame and hardware keys.
      if(v is ViewGroup && v !is ControllerLCD)for(i in 0 until v.childCount)walk(v.getChildAt(i))
    }
    walk(stage())
    (drawn() as? GameSurfaceView)?.layout?.parts?.forEach {out.add("${it.path}:${it.rect}")}
    out
  }
  private fun sameBounds(expected: List<String>) {
    val actual=bounds()
    check(expected==actual) {"Controller bounds changed: "+expected.zip(actual).filter {it.first!=it.second}.joinToString()}
  }
  private fun frame(): Bitmap=main {val v=drawn();Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888).also {v.draw(Canvas(it))}}
  private fun noticeMask(): List<Rect> = main {
    val v=drawn()
    if(v is GameSurfaceView) {
      v.layout!!.parts.filter {it.node.optString("type")=="lcd"}.map {part->
        // The geometry is in the fitted canvas; derive the scale from an actual target.
        val m=GameSurfaceView::class.java.getDeclaredField("fit").apply {isAccessible=true}.get(v) as ScreenFit
        val g=GameSurfacePaint.lcdGeometry(part.rect,part.menu).glass
        Rect((g.x*m.scale).toInt()-2,(g.y*m.scale).toInt()-2,((g.x+g.w)*m.scale).toInt()+2,((g.y+g.h)*m.scale).toInt()+2)
      }
    } else buildList {
      // Signal lamps on the bezel can change with measured ping while a notice is visible.
      // Their pixels are independent of the controller's fixed geometry.
      lcd()?.let {val rim=(18*v.resources.displayMetrics.density).toInt();add(Rect(it.left-rim,it.top-rim,it.right+rim,it.bottom+rim))}
      (v as? RemoteSurface)?.motionGlass?.let {add(Rect(it.left,it.top,it.right,it.bottom))}
    }
  }
  private fun samePixels(a: Bitmap,b: Bitmap,mask: List<Rect> = emptyList()) {
    check(a.width==b.width&&a.height==b.height)
    val aa=IntArray(a.width);val bb=IntArray(b.width)
    for(y in 0 until a.height) {
      a.getPixels(aa,0,a.width,0,y,a.width,1);b.getPixels(bb,0,b.width,0,y,b.width,1)
      fun compare(from: Int,to: Int) {for(x in from until to)check(aa[x]==bb[x]) {"Controller pixels moved at $x,$y"}}
      var start=0
      for(hole in mask.filter {y>=it.top&&y<it.bottom}.sortedBy {it.left}) {
        compare(start,hole.left.coerceIn(start,a.width));start=maxOf(start,hole.right.coerceIn(0,a.width))
      }
      compare(start,a.width)
    }
  }
  private fun capture(name: String) {
    waitForIdleSync();SystemClock.sleep(180)
    val image=uiAutomation.takeScreenshot()?:error("Screenshot unavailable")
    val filename="look-round2-$device-$name.png"
    File(targetContext.filesDir,filename).outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)}
    captures.put(JSONObject().put("name",filename).put("width",image.width).put("height",image.height).put("source","Android screenshot"));image.recycle()
  }
  private fun status(code: String)=await(code){main {session().currentStatus?.code==code}}
  private fun checkDisconnect(on: Boolean)=main {
    check(session().canDisconnect==on)
    when(val v=drawn()) {
      is ControllerPad -> check(v.selectDisconnects==on)
      is DrawnSurface -> check(v.selectDisconnects==on)
      is GameSurfaceView -> check(v.disconnectAvailable==on)
      is ControllerLegacyPage -> check(v.disconnectAvailable==on)
    }
  }
  private fun tapDisconnect() {
    if(main {drawn() is RemoteSurface}) {
      main {call("options");(field("settingsMenu") as LCDMenu).rows.first {it.title=="Disconnect"}.action(1)}
      return
    }
    val point=main {
      val v=drawn()
      val at=when(v) {
        is ControllerPad -> {
          if(v.layout.compact!=null) {
            val key=(0 until v.childCount).map {v.getChildAt(it)}.filterIsInstance<ControllerKey>().first {it.visibility==View.VISIBLE}
            floatArrayOf((key.left+key.right)/2f,(key.top+key.bottom)/2f)
          } else {
            val m=ControllerPad::class.java.getDeclaredField("mapping").apply {isAccessible=true}.get(v) as Matrix
            floatArrayOf(v.layout.select.x,v.layout.select.y).also {m.mapPoints(it)}
          }
        }
        is DrawnSurface -> v.targetCenter(if(v is WheelSurface)"wheel.select" else "flight.select")!!
        is GameSurfaceView -> (v.targetCenter("disconnect")?:v.targetCenter("leave-key"))!!
        is ControllerLegacyPage -> {
          val key=(0 until v.hardware.childCount).map {v.hardware.getChildAt(it)}.filterIsInstance<ControllerKey>().first {it.text=="DISCONNECT"}
          val a=IntArray(2);val b=IntArray(2);key.getLocationOnScreen(a);v.getLocationOnScreen(b)
          floatArrayOf(a[0]-b[0]+key.width/2f,a[1]-b[1]+key.height/2f)
        }
        else -> error("No disconnect key")
      }
      val xy=IntArray(2);v.getLocationOnScreen(xy);floatArrayOf(at[0]+xy[0],at[1]+xy[1])
    }
    val began=SystemClock.uptimeMillis()
    for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
      val e=MotionEvent.obtain(began,SystemClock.uptimeMillis(),action,point[0],point[1],0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
      sendPointerSync(e);e.recycle()
    }
  }
  private fun modeChecks(mode: String) {
    launch(mode)
    check(main {session().hostAvailable==null&&!session().canDisconnect}) {"An older relay changed the controller"}
    val original=bounds();val before=frame();val masks=noticeMask()
    capture("$mode-normal")
    for((tag,text)in listOf("welcome" to "Welcome back, Alex","joined" to "Morgan joined","left" to "Morgan left")) {
      if(tag=="welcome") {relay.resumeWelcome();await("real resumed welcome"){main {stage().welcomeText==text}}}
      else main {stage().welcome(text)}
      waitForIdleSync()
      sameBounds(original)
      val during=frame();samePixels(before,during,masks);during.recycle();capture("$mode-$tag")
    }
    await("notice expired"){main {stage().welcomeText.isEmpty()&&(lcd()?.message==null)&&(drawn() as? GameSurfaceView)?.message==null}}
    sameBounds(original);val after=frame();samePixels(before,after,masks);before.recycle();after.recycle()
    capture("$mode-notice-cleared")
    relay.host(false);status("G2");checkDisconnect(true);sameBounds(original);capture("$mode-host-away")
    // Host status must survive ordinary pongs, state updates, and full view refreshes.
    relay.view();SystemClock.sleep(1100);status("G2");checkDisconnect(true)
    relay.host(true);await("host returned"){main {session().currentStatus==null}};checkDisconnect(false)
    sameBounds(original);capture("$mode-host-returned")
    relay.host("false");SystemClock.sleep(100);check(main {session().hostAvailable==true}) {"A string became a host boolean"}
    relay.error("approval_required","5829");status("J1")
    check(main {session().currentStatus!!.text.contains("5829")&&lcd()?.status?.code!="N3"})
    capture("$mode-approval-code")
    relay.view();await("approved"){main {session().currentStatus==null}}
    relay.pause=true;relay.drop();status("N3");sameBounds(original);capture("$mode-reconnecting")
    launch(mode);relay.error("room_full");status("J5");SystemClock.sleep(2800)
    check(main {session().currentStatus?.code=="J5"});capture("$mode-full")
    launch(mode);main {stage().welcome("Morgan joined")};relay.host(false);status("G2");val joins=relay.hellos
    tapDisconnect();await("returned home"){main {field("kind")=="entry"&&!session().canDisconnect&&!session().skipsNamePrompt(relay.join)}}
    await("Leaving close received"){relay.closes.any {it=="1000:Leaving"}}
    SystemClock.sleep(1100);check(relay.hellos==joins) {"A retry joined after Disconnect"}
    check(main {session().controls.buttons.all {it==0.0}&&session().currentStatus==null&&stage().welcomeText.isEmpty()})
    capture("$mode-disconnected")
    main {call("join",relay.join,"qr")}
    await("new scan joined"){relay.hellos==joins+1}
    check(!relay.lastResume) {"Disconnect retained the old seat"}
    results.add("$device $mode: identical layout and controller pixels before/during/after notices; unknown/false/true host; persistent G2, J1 + 5829, J5, N3; physical Disconnect, neutral input, Leaving close, no retry, fresh seat.")
  }
  private fun variants() {
    val compact=JSONObject("""{"kind":"gamepad","layout":"compact","move":"dpad","start":true,"buttons":[{"id":"face.south","label":"A"}]}""")
    val noLCD=JSONObject("""{"kind":"surface","surface":{"v":1,"id":"no-lcd","root":{"type":"keys","columns":2,"keys":[{"id":"a","label":"A","button":0},{"id":"b","label":"B","button":1}]}}}""")
    val select=JSONObject("""{"kind":"surface","surface":{"v":1,"id":"select-key","root":{"type":"column","children":[{"type":"lcd","size":150,"title":"Fixture","text":"Ready"},{"type":"keys","columns":2,"keys":[{"id":"leave-key","label":"SELECT","button":8,"disabled":true},{"id":"start-key","label":"START","button":9}]}]}}}""")
    val legacy=JSONObject().put("kind","desktop").put("title","Older game view")
    for((tag,view)in listOf("compact" to compact,"surface-no-lcd" to noLCD,"surface-select" to select,"legacy" to legacy)) {
      launch(if(tag=="compact")"gamepad" else "surface");relay.customView(view)
      await("variant $tag"){main {if(tag=="compact")(drawn() as? ControllerPad)?.layout?.compact!=null else if(tag=="legacy")drawn() is ControllerLegacyPage else (drawn() as? GameSurfaceView)?.surfaceSnapshot()?.optString("id")==view.getJSONObject("surface").getString("id")}}
      waitForIdleSync();val original=bounds()
      capture("$tag-normal")
      if(tag=="legacy") {main {stage().welcome("Welcome back, Alex")};sameBounds(original);capture("legacy-welcome");main {stage().clearNotice()}}
      relay.host(false);status("G2");sameBounds(original)
      capture("$tag-host-away");relay.host(true);await("variant recovered"){main {session().currentStatus==null}}
      sameBounds(original);capture("$tag-host-returned")
      relay.host(false);status("G2");tapDisconnect();await("variant left"){main {field("kind")=="entry"}}
    }
    results.add("$device: compact pad, surface SELECT, a surface without a game LCD, and older game views keep fixed bounds, recover, and leave through the physical key.")
  }
  override fun onStart() {
    val result=Bundle();var code=Activity.RESULT_CANCELED
    try {
      relay=LookRelay()
      val size=mapOf("small" to (320 to 640),"standard" to (390 to 844),"large" to (430 to 932),"tablet" to (800 to 1280)).getValue(device)
      shell("wm size ${size.first*2}x${size.second*2}");shell("wm density 320")
      shell("settings put system accelerometer_rotation 0");shell("settings put system user_rotation 0")
      if(part!="variants")for(mode in modes)modeChecks(mode)
      variants()
      if(part!="variants") {
      launch("gamepad","pending");status("J1")
      SystemClock.sleep(if(device=="standard")13000 else 2800)
      check(main {lcd()!!.statusOverMenu&&lcd()!!.status?.text?.contains("5829")==true&&session().currentStatus?.code=="J1"})
      capture("waiting-approval")
      relay.waiting();status("G1");capture("waiting-controller")
      results.add("$device: the waiting LCD shows the approval code and the game's waiting state in full${if(device=="standard")"; J1 remains after 13 seconds" else ""}.")
      // An initial room-full response never receives welcome or a game view.
      launch("gamepad","full");status("J5");SystemClock.sleep(2800)
      check(main {lcd()!!.statusOverMenu&&lcd()!!.status?.code=="J5"});capture("initial-full")
      results.add("$device: initial room-full rejection stays J5 on the pairing LCD.")
      }
      result.putBoolean("passed",true);code=Activity.RESULT_OK
    } catch(e: Throwable) {results.add("FAIL: ${e.stackTraceToString()}");result.putBoolean("passed",false)}
    finally {
      result.putString("stream","\n"+results.joinToString("\n")+"\n")
      File(targetContext.filesDir,"look-round2-results-$device.txt").writeText(results.joinToString("\n"))
      File(targetContext.filesDir,"look-round2-captures-$device.json").writeText(captures.toString(2))
      runCatching {closeActivity()};if(::relay.isInitialized)relay.close()
    }
    finish(code,result)
  }
}

/** Minimal RFC 6455 fixture on the emulator loopback. Dummy seats and approval codes only. */
internal class LookRelay(private val port: Int = 49124) {
  private val server=ServerSocket(port,8,InetAddress.getByName("127.0.0.1"))
  private val clients=CopyOnWriteArrayList<Socket>()
  private var mode="gamepad"
  private var scenario="normal"
  private var room=1000
  @Volatile var pause=false
  @Volatile var replyPings=true
  @Volatile var hellos=0;private set
  @Volatile var lastResume=false;private set
  val closes=CopyOnWriteArrayList<String>()
  val events=CopyOnWriteArrayList<JSONObject>()
  val inputs=CopyOnWriteArrayList<JSONObject>()
  private var heldView: JSONObject? = null
  /** Fields added to every welcome (a computer's `computer` block, for example). */
  @Volatile var welcomeExtra: JSONObject? = null
  val join get()="http://127.0.0.1:$port/#v=1&room=QA$room&token=local-fixture-token-0000"
  init {thread(isDaemon=true,name="look-relay") {while(!server.isClosed)runCatching {val s=server.accept();thread(isDaemon=true){serve(s)}}}}
  fun configure(mode: String,scenario: String) {drop();this.mode=mode;this.scenario=scenario;pause=false;room++;closes.clear();events.clear();inputs.clear();heldView=null}
  private fun frame(type: String)=JSONObject().put("v",1).put("type",type)
  private fun write(s: Socket,payload: ByteArray,opcode: Int=1) = synchronized(s) {
    val out=s.getOutputStream();out.write(0x80 or opcode)
    when {payload.size<126->out.write(payload.size);else->{out.write(126);out.write(payload.size shr 8);out.write(payload.size and 255)}}
    out.write(payload);out.flush()
  }
  private fun send(value: JSONObject) {clients.forEach {s->runCatching {write(s,value.toString().toByteArray())}}}
  fun host(value: Any) {send(frame("state").put("room",JSONObject().put("name","Fixture game").put("host",value)))}
  fun error(code: String, matching: String? = null) {send(frame("error").put("code",code).apply {matching?.let {put("pairingCode",it)}})}
  fun approval(code: String) {send(frame("approval").put("code",code))}
  fun view() {send(frame("view").put("view",viewValue()))}
  fun customView(value: JSONObject) {heldView=value;send(frame("view").put("view",value))}
  /** Any frame, as a host would send it (a computer's state with each phone's row, for example). */
  fun raw(value: JSONObject) {send(JSONObject(value.toString()).put("v",1))}
  fun waiting() {send(frame("view").put("view",JSONObject().put("kind","waiting").put("title","Fixture game").put("text","Waiting for the game's controller. Keep the game open.")))}
  private fun welcome()=frame("welcome").put("playerId","p1").put("resume","local-fixture-seat-0000").put("pairingCode","5829").put("connection",JSONObject().put("route","relay"))
    .also {w->welcomeExtra?.let {extra->extra.keys().forEach {key->w.put(key,extra.get(key))}}}
  fun resumeWelcome(sendView:Boolean=true) {send(welcome().put("resumed",true));if(sendView)view()}
  private fun viewValue(): JSONObject = heldView ?: if(mode=="surface")JSONObject("""{"kind":"surface","surface":{"v":1,"id":"round2","root":{"type":"column","gap":16,"children":[{"type":"lcd","size":150,"title":"Fixture game","text":"Round 1 · Ready"},{"type":"keys","columns":2,"keys":[{"id":"a","label":"A","button":0},{"id":"b","label":"B","button":1}]}]}}}""")
    else JSONObject().put("kind",if(mode=="remote")"remote" else "gamepad").put("title","Fixture game").put("hint","ROUND 1 · READY")
      .apply {if(mode=="remote")put("buttons",JSONArray().put(JSONObject().put("id","face.south").put("label","A")).put(JSONObject().put("id","face.east").put("label","B")))}
  private fun serve(s: Socket) {
    try {
      val input=s.getInputStream();val header=StringBuilder()
      while(!header.endsWith("\r\n\r\n")) {val b=input.read();if(b<0)return;header.append(b.toChar());check(header.length<16384)}
      val key=header.lines().first {it.startsWith("Sec-WebSocket-Key:",true)}.substringAfter(':').trim()
      val accept=android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((key+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),android.util.Base64.NO_WRAP)
      s.getOutputStream().write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray());clients.add(s)
      fun bytes(n: Int): ByteArray=ByteArray(n).also {a->var offset=0;while(offset<n){val count=input.read(a,offset,n-offset);check(count>0);offset+=count}}
      while(!s.isClosed) {
        val first=input.read();if(first<0)break;val second=input.read();if(second<0)break
        var length=second and 127
        if(length==126)length=(input.read() shl 8) or input.read()
        if(length==127) {val b=bytes(8);check(b.take(4).all {it==0.toByte()});length=java.nio.ByteBuffer.wrap(b).long.toInt()}
        check(length in 0..262144);val mask=if(second and 128!=0)bytes(4)else null;val payload=bytes(length)
        if(mask!=null)for(i in payload.indices)payload[i]=(payload[i].toInt() xor mask[i%4].toInt()).toByte()
        when(first and 15) {
          8->{val code=if(payload.size>=2)((payload[0].toInt() and 255) shl 8) or (payload[1].toInt() and 255) else 1000
            closes.add("$code:"+if(payload.size>2)String(payload.copyOfRange(2,payload.size))else "");write(s,payload,8);return}
          9->write(s,payload,10)
          1->{val f=JSONObject(String(payload));when(f.optString("type")) {
            "hello"->{hellos++;lastResume=f.optString("resume").isNotEmpty()
              if(pause)continue
              if(scenario=="full") {write(s,frame("error").put("code","room_full").toString().toByteArray());continue}
              write(s,welcome().toString().toByteArray())
              write(s,frame("state").put("room",JSONObject().put("name","Fixture game")).toString().toByteArray())
              val view=if(scenario=="pending")JSONObject().put("kind","waiting").put("pending",true).put("title","Approve this phone").put("text","Waiting for your computer to let you in.") else viewValue()
              write(s,frame("view").put("view",view).toString().toByteArray())}
            "ping"->if(!pause&&replyPings)write(s,frame("pong").put("at",f.opt("at")).toString().toByteArray())
            "event"->events.add(f)
            "input"->inputs.add(f)
          }}
        }
      }
    } catch(_: Exception) {} finally {clients.remove(s);runCatching {s.close()}}
  }
  fun drop() {clients.forEach {runCatching {it.close()}};clients.clear()}
  fun close() {server.close();drop()}
}
