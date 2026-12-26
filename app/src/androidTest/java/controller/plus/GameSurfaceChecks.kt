package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.WindowManager
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.json.JSONObject
import java.io.File

/** Run the existing instrumentation runner with -e surfaces true. No paired host is needed. */
class GameSurfaceChecks(private val test: Instrumentation) {
  private var activity: MainActivity? = null
  private val checks=mutableListOf<String>()
  private val sent=mutableListOf<JSONObject>()
  private fun <T> main(work:()->T):T {var result:Result<T>?=null;test.runOnMainSync{result=runCatching(work)};return result!!.getOrThrow()}
  private fun field(owner:Any,name:String)=owner.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(owner)
  private fun set(owner:Any,name:String,value:Any){owner.javaClass.getDeclaredField(name).apply{isAccessible=true}.set(owner,value)}
  private fun render(v:JSONObject)=main { MainActivity::class.java.getDeclaredMethod("render",JSONObject::class.java).apply{isAccessible=true}.invoke(activity,v) }
  private fun secure()=main { activity!!.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 }
  private fun view()=field(activity!!,"gameSurface") as GameSurfaceView
  private fun await(message:String,condition:()->Boolean) {val until=SystemClock.uptimeMillis()+8000;while(SystemClock.uptimeMillis()<until){if(condition())return;SystemClock.sleep(60)};error(message)}
  private fun launch(name:String,freeze:Boolean=true) {
    activity?.let{main{it.finish()};test.waitForIdleSync()}
    val i=Intent(test.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("screen","surface").putExtra("demo",name).putExtra("skin","classic").putExtra("mode","gamepad").putExtra("effects",false)
    if(freeze)i.putExtra("surface-time",if(name=="flash")250L else 1100L)
    activity=test.startActivitySync(i) as MainActivity
    await("Surface did not become visible: $name"){main{activity!!.hasWindowFocus()&&view().isShown&&view().width>view().height&&view().height>0}}
    test.waitForIdleSync()
  }
  private fun point(id:String)=main{view().targetCenter(id)?:error("Missing target $id")}
  private fun send(action:Int,p:FloatArray,at:Long=SystemClock.uptimeMillis()) {
    val e=MotionEvent.obtain(at,SystemClock.uptimeMillis(),action,p[0],p[1],0).apply{source=InputDevice.SOURCE_TOUCHSCREEN}
    test.sendPointerSync(e);e.recycle()
  }
  private fun multi(action:Int,points:List<FloatArray>,at:Long) {
    val props=Array(points.size){i->MotionEvent.PointerProperties().apply{id=i;toolType=MotionEvent.TOOL_TYPE_FINGER}}
    val coords=Array(points.size){i->MotionEvent.PointerCoords().apply{x=points[i][0];y=points[i][1];pressure=1f;size=1f}}
    val e=MotionEvent.obtain(at,SystemClock.uptimeMillis(),action,points.size,props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
    test.sendPointerSync(e);e.recycle()
  }
  private fun tap(id:String) {val p=point(id);val at=SystemClock.uptimeMillis();send(MotionEvent.ACTION_DOWN,p,at);send(MotionEvent.ACTION_UP,p,at);test.waitForIdleSync()}
  /** Capture the actual serialized session event at the WebSocket boundary. */
  private fun attachSocket()=main {
    val session=field(activity!!,"session")!!;set(session,"ready",true);set(session,"closed",false)
    set(session,"socket",object:WebSocket {
      override fun request()=Request.Builder().url("http://localhost:47124/").build()
      override fun queueSize()=0L
      override fun send(text:String):Boolean {sent.add(JSONObject(text));return true}
      override fun send(bytes:ByteString)=true
      override fun close(code:Int,reason:String?)=true
      override fun cancel(){}
    })
  }
  private fun capture(name:String) {
    test.waitForIdleSync()
    // FLAG_SECURE stays set. For a covered secret, draw the native View into test-owned pixels;
    // the system screenshot correctly omits the entire secure window.
    val image=if(main{view().hasSecret}) main {
      check(activity!!.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
      Bitmap.createBitmap(view().width,view().height,Bitmap.Config.ARGB_8888).also{view().draw(Canvas(it))}
    } else test.uiAutomation.takeScreenshot()?:error("Screenshot unavailable")
    File(test.targetContext.filesDir,"surface-$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
    image.recycle()
  }
  fun run() {
    val result=Bundle()
    try {
      main {
        val stage=Stage(test.targetContext);val game=GameSurfaceView(test.targetContext)
        stage.addView(game,FrameLayout.LayoutParams(-1,-1).apply{topMargin=40})
        stage.measure(View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY));stage.layout(0,0,640,360)
        check(game.top==40&&game.bottom==360){"The game's screen lies under the strip with its address: ${game.top} to ${game.bottom}"}
      }
      checks.add("The strip with the game's address keeps its own room above the game's screen")
      checks.addAll(ControllerSettingsChecks(test).run())
      val keyboard = SurfaceKeyboard(JSONObject(test.targetContext.assets.open("surfaces/keyboards.json").bufferedReader().use { it.readText() }))
      fun cp(vararg values:Int) = StringBuilder().apply { values.forEach { appendCodePoint(it) } }.toString()
      val clusters = listOf(cp(0x1f44d,0x1f3fd),cp(0x915,0x94d,0x937),cp(0x1f1f9,0x1f1f7),cp(0x65,0x301),cp(0x1f469,0x200d,0x1f4bb),cp(0x31,0xfe0f,0x20e3))
      for(cluster in clusters) {
        check(SurfaceKeyboard.graphemes(cluster).size == 1)
        check(keyboard.textOf(keyboard.applyKey(SurfaceKeyboard.State("a"+cluster),SurfaceKeyboard.Key("delete"))) == "a")
        check(keyboard.textOf(keyboard.applyKey(SurfaceKeyboard.State(cluster),SurfaceKeyboard.Key("char","a"),1)) == cluster)
      }
      checks.add("Device Unicode runtime: emoji, Indic conjuncts, flags, accents and joiners delete and count as whole graphemes")
      launch("guess");attachSocket()
      for(c in "umbrella")tap("char:$c")
      main{check(view().enteredText=="umbrella")}
      tap("enter:")
      main {check(view().enteredText.isEmpty());check(sent.any{it.optString("type")=="event"&&it.optString("event")=="guess"&&it.getJSONObject("payload").optString("text")=="umbrella"})}
      checks.add("Guess: real touch types umbrella, session serializes guess {text}, entry clears")
      // Releasing elsewhere and cancellation do not type a letter.
      send(MotionEvent.ACTION_DOWN,point("char:q"));send(MotionEvent.ACTION_UP,point("char:w"))
      send(MotionEvent.ACTION_DOWN,point("char:q"));send(MotionEvent.ACTION_CANCEL,point("char:q"))
      main{check(view().enteredText.isEmpty())};tap("char:a")
      val demos=JSONObject(test.targetContext.assets.open("surfaces/demos.json").bufferedReader().use{it.readText()})
      main{val v=view();val generation=v.shellGeneration;v.show(demos.getJSONObject("guess").getJSONObject("view"));check(v.enteredText=="a");check(v.shellGeneration==generation)}
      tap("menu")
      await("Settings not visible"){main{(field(activity!!,"settingsMenu") as? LCDMenu)?.title=="Menu"}}
      main{val pad=field(activity!!,"pad") as ControllerPad;val menu=pad.screen.menu!!;pad.screen.choose(menu.rows.indexOfFirst{it.title=="Close"})}
      await("Surface not restored"){main{view().isShown&&view().enteredText=="a"}}
      checks.add("Lift/cancel semantics, same-id text preservation, cached shell and Menu return pass")
      main{view().show(demos.getJSONObject("guess-tr-letters").getJSONObject("view"));check(view().enteredText.isEmpty())}
      launch("artist");attachSocket();tap("ink-1");tap("width-8")
      val center=point("paper");val start=floatArrayOf(center[0]-150,center[1]);val at=SystemClock.uptimeMillis()
      send(MotionEvent.ACTION_DOWN,start,at)
      for(i in 1..45)send(MotionEvent.ACTION_MOVE,floatArrayOf(start[0]+i*6,start[1]+(i%3)*6),at)
      send(MotionEvent.ACTION_UP,floatArrayOf(start[0]+270,start[1]),at);test.waitForIdleSync()
      val chunks=sent.filter{it.optString("event")=="stroke"}.map{it.getJSONObject("payload")}
      check(chunks.isNotEmpty());check(chunks.all{it.getJSONArray("points").length() in 1..20&&it.optString("color")=="#e7604e"&&it.optInt("width")==8})
      for(i in 1 until chunks.size)check(chunks[i-1].getJSONArray("points").let{it.getJSONArray(it.length()-1).toString()}==chunks[i].getJSONArray("points").getJSONArray(0).toString())
      val id=chunks.first().optInt("stroke");tap("undo")
      main {check(view().strokes.size==3);check(sent.any{it.optString("event")=="undo"&&it.getJSONObject("payload").optInt("stroke")==id})}
      tap("clear");main{check(view().strokes.isEmpty());check(sent.any{it.optString("event")=="clear"});view().sharedState(demos.getJSONObject("artist").getJSONObject("state"));check(view().strokes.size==3);view().sharedState(JSONObject().put("canvas",org.json.JSONArray()));check(view().strokes.isEmpty())}
      checks.add("Artist: touch draws overlapping <=20-point chunks with selected ink/width, undo uses stroke id, clear and shared-state adoption pass")
      main {
        val provider=view().accessibilityNodeProvider
        val root=provider.createAccessibilityNodeInfo(android.view.View.NO_ID)!!
        val nodes=(1..root.childCount).mapNotNull{provider.createAccessibilityNodeInfo(it)}
        check(nodes.any{it.contentDescription=="Drawing paper"})
        check(nodes.any{it.contentDescription=="Menu"&&it.className=="android.widget.Button"})
        check(nodes.any{it.contentDescription.toString().contains("Umbrella")})
      }
      checks.add("Accessibility provider exposes drawing paper, buttons, menu and LCD content")
      launch("vampire");attachSocket();check(secure())
      tap("commit")
      main{check(sent.none{it.optString("event")=="accuse"})}
      val beforeReveal=main{sent.count{it.optString("type")=="event"}}
      main {
        val provider=view().accessibilityNodeProvider;val host=provider.createAccessibilityNodeInfo(android.view.View.NO_ID)!!
        val nodes=(1..host.childCount).mapNotNull{provider.createAccessibilityNodeInfo(it)}
        check(nodes.count{it.contentDescription=="Menu"}==1)
        check(nodes.any{it.contentDescription=="Hold to see your role"})
        check(nodes.none{it.contentDescription.toString().contains("villager")})
      }
      val role=point("0/lcd");send(MotionEvent.ACTION_DOWN,role)
      main {check(view().accessibilityNodeProvider.createAccessibilityNodeInfo(1)!!.contentDescription.toString().contains("villager"))}
      // Android omits the secure window even while the secret is revealed locally.
      test.uiAutomation.takeScreenshot()?.let { blocked ->
        var dark=0;var sampled=0
        for(y in 20 until blocked.height-20 step 20)for(x in 20 until blocked.width-20 step 20){sampled++;if(blocked.getPixel(x,y) and 0x00ffffff == 0)dark++}
        check(dark > sampled * .95) { "Secure window appeared in system screenshot" }
        File(test.targetContext.filesDir,"secret-window-capture.png").outputStream().use{blocked.compress(Bitmap.CompressFormat.PNG,100,it)}
        blocked.recycle()
      }
      send(MotionEvent.ACTION_UP,role)
      main{check(sent.count{it.optString("type")=="event"}==beforeReveal);check(!view().accessibilityNodeProvider.createAccessibilityNodeInfo(1)!!.contentDescription.toString().contains("villager"))}
      check(secure())
      tap("p-b");tap("commit")
      main {check(sent.any{it.optString("event")=="accuse"&&it.getJSONObject("payload").optString("target")=="b"})}
      val publicRole=JSONObject(demos.getJSONObject("vampire").getJSONObject("view").toString())
      publicRole.getJSONObject("surface").getJSONObject("root").getJSONArray("children").getJSONObject(0).remove("secret")
      render(publicRole);check(!secure())
      render(demos.getJSONObject("vampire").getJSONObject("view"));check(secure())
      tap("menu");main{val pad=field(activity!!,"pad") as ControllerPad;pad.screen.choose(pad.screen.menu!!.rows.indexOfFirst{it.title=="Close"})};check(secure())
      render(demos.getJSONObject("guess").getJSONObject("view"));check(!secure())
      checks.add("Covered role reveals locally only while held; send key disabled before selection; selected target sent; FLAG_SECURE follows nested/same-id secrets, survives Menu return and clears for public surfaces")
      launch("vault-sync");attachSocket()
      val holdPoint=point("hold");send(MotionEvent.ACTION_DOWN,holdPoint)
      main {check((field(activity!!,"session") as ControllerSession).controls.buttons[0]==1.0)}
      send(MotionEvent.ACTION_UP,floatArrayOf(2f,2f))
      main {check((field(activity!!,"session") as ControllerSession).controls.buttons[0]==0.0)}
      send(MotionEvent.ACTION_DOWN,point("hold"));render(demos.getJSONObject("guess").getJSONObject("view"))
      main{check((field(activity!!,"session") as ControllerSession).controls.buttons[0]==0.0)}
      render(demos.getJSONObject("vault-sync").getJSONObject("view"));test.waitForIdleSync()
      send(MotionEvent.ACTION_DOWN,point("hold"));main{MainActivity::class.java.getDeclaredMethod("options").apply{isAccessible=true}.invoke(activity)}
      send(MotionEvent.ACTION_CANCEL,holdPoint)
      main{check((field(activity!!,"session") as ControllerSession).controls.buttons[0]==0.0)}
      checks.add("Held button releases on lift outside, surface replacement and view detach")
      launch("deck");attachSocket();tap("k8")
      main {check(sent.any{it.optString("event")=="deck-key"&&it.getJSONObject("payload").optString("key")=="k8"})}
      launch("trackpad");attachSocket()
      val touch=point("trackpad");val began=SystemClock.uptimeMillis();send(MotionEvent.ACTION_DOWN,touch,began)
      send(MotionEvent.ACTION_MOVE,floatArrayOf(touch[0]+100,touch[1]+40),began)
      test.waitForIdleSync();SystemClock.sleep(40)
      send(MotionEvent.ACTION_UP,floatArrayOf(touch[0]+100,touch[1]+40),began)
      main {check(sent.any{it.optString("event")=="pointer"&&it.getJSONObject("payload").optInt("dx")>0})}
      main{sent.clear()};tap("trackpad")
      main {val clicks=sent.filter{it.optString("event")=="click"}.map{it.getJSONObject("payload")};check(clicks.map{it.optBoolean("down")}==listOf(true,false));check(clicks.all{it.length()==2&&it.getInt("button")==0})}
      main{sent.clear()};send(MotionEvent.ACTION_DOWN,touch);SystemClock.sleep(500)
      main{val clicks=sent.filter{it.optString("event")=="click"};check(clicks.size==1&&clicks.single().getJSONObject("payload").getInt("button")==0&&clicks.single().getJSONObject("payload").getBoolean("down"))}
      send(MotionEvent.ACTION_MOVE,floatArrayOf(touch[0]+30,touch[1]))
      send(MotionEvent.ACTION_CANCEL,touch)
      main {val clicks=sent.filter{it.optString("event")=="click"}.map{it.getJSONObject("payload")};check(clicks.map{it.getBoolean("down")}==listOf(true,false));check(clicks.all{it.length()==2&&it.getInt("button")==0})}
      main{sent.clear()}
      val two=SystemClock.uptimeMillis();val pair=listOf(touch,floatArrayOf(touch[0]+80,touch[1]))
      multi(MotionEvent.ACTION_DOWN,pair.take(1),two)
      multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),pair,two)
      multi(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),pair,two)
      multi(MotionEvent.ACTION_UP,pair.take(1),two)
      main{val clicks=sent.filter{it.optString("event")=="click"};check(clicks.size==2&&clicks.all{it.getJSONObject("payload").optInt("button")==2&&it.getJSONObject("payload").length()==2});check(clicks.map{it.getJSONObject("payload").getBoolean("down")}==listOf(true,false))}
      main{sent.clear()}
      val scroll=SystemClock.uptimeMillis()
      multi(MotionEvent.ACTION_DOWN,pair.take(1),scroll)
      multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),pair,scroll)
      multi(MotionEvent.ACTION_MOVE,pair.map{floatArrayOf(it[0],it[1]+80)},scroll)
      SystemClock.sleep(50)
      multi(MotionEvent.ACTION_CANCEL,pair,scroll)
      main{check(sent.any{it.optString("event")=="scroll"&&it.getJSONObject("payload").optInt("dy")>0});check(sent.none{it.optString("event")=="click"})}
      // Large coalesced deltas use the exact protocol limits, and moving cancels hold-to-drag.
      main {
        sent.clear()
        val pad=field(view(),"trackpad") as SurfaceTrackpad
        val n=JSONObject().put("event","custom-pointer").put("clickEvent","custom-click").put("scrollEvent","custom-scroll")
        pad.down(10,n,P(0f,0f));pad.move(10,P(10000f,-10000f))
      }
      SystemClock.sleep(520)
      main {
        val pointer=sent.single{it.optString("event")=="custom-pointer"}.getJSONObject("payload")
        check(pointer.length()==2&&pointer.getInt("dx")==200&&pointer.getInt("dy")==-200)
        check(sent.none{it.optString("event")=="custom-click"})
        val pad=field(view(),"trackpad") as SurfaceTrackpad;pad.up(10,false);sent.clear()
        val n=JSONObject().put("event","custom-pointer").put("clickEvent","custom-click").put("scrollEvent","custom-scroll")
        pad.down(10,n,P(0f,0f));pad.down(11,n,P(100f,0f));pad.move(10,P(-10000f,10000f));pad.move(11,P(-9900f,10000f))
      }
      SystemClock.sleep(60)
      main {
        val scrollFrame=sent.single{it.optString("event")=="custom-scroll"}.getJSONObject("payload")
        check(scrollFrame.length()==2&&scrollFrame.getInt("dx")==-50&&scrollFrame.getInt("dy")==50)
        val pad=field(view(),"trackpad") as SurfaceTrackpad;pad.up(10,false);pad.up(11,false)
        check(sent.none{it.optString("event")=="custom-click"})
      }
      checks.add("Display-key payloads; exact trackpad tap/right-click/drag frames, two-finger scroll, custom event names, coalescing and +/-200 pointer / +/-50 scroll clamps; early motion cancels hold")
      for(name in demos.keys().asSequence().toList()) {launch(name);capture(name)}
      checks.add("Captured every bundled demo at ${main{view().width}}x${main{view().height}} pixels")
      result.putBoolean("passed",true);result.putString("stream","\n"+checks.joinToString("\n")+"\n")
      test.finish(Activity.RESULT_OK,result)
    } catch(e:Throwable) {
      result.putBoolean("passed",false);result.putString("stream","\n"+checks.joinToString("\n")+"\nFAIL: "+e.stackTraceToString()+"\n");test.finish(Activity.RESULT_CANCELED,result)
    } finally {activity?.let{main{it.finish()}}}
  }
}
