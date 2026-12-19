package controller.plus

import android.app.*
import android.content.Intent
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import org.json.*
import java.io.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Permanent pixel and input regressions for review F5/F6/F8/F9. Local relay only, port 49126.
 * -PtestRunner=controller.plus.ControllerLookFixesInstrumentation; -e device small|standard|large|tablet
 * -e baseline true records the old build without asserting the corrected presentation.
 */
class ControllerLookFixesInstrumentation : Instrumentation() {
  private var activity:MainActivity?=null
  private var device="standard"
  private var baseline=false
  private var part="all"
  private val captures=JSONArray()
  private val checks=JSONArray()
  private val geometry=JSONArray()
  private lateinit var relay:LookRelay
  override fun onCreate(args:Bundle?) {super.onCreate(args);device=args?.getString("device")?:device;baseline=args?.getString("baseline")=="true";part=args?.getString("part")?:part;start()}
  private fun <T> main(work:()->T):T {var r:Result<T>?=null;runOnMainSync{r=runCatching(work)};return r!!.getOrThrow()}
  private fun field(name:String)=activity!!.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(activity)
  private fun call(name:String,vararg args:Any?)=activity!!.javaClass.declaredMethods.first{it.name==name&&it.parameterCount==args.size}.apply{isAccessible=true}.invoke(activity,*args)
  private fun shell(s:String)=uiAutomation.executeShellCommand(s).use{FileInputStream(it.fileDescriptor).bufferedReader().readText()}
  private fun await(label:String,p:()->Boolean) {val end=SystemClock.uptimeMillis()+12000;while(SystemClock.uptimeMillis()<end){if(p())return;SystemClock.sleep(50)};error("Timed out: $label")}
  private fun frame() {val ready=CountDownLatch(1);main{(field("root") as View).postOnAnimation{ready.countDown()}};check(ready.await(4,TimeUnit.SECONDS));SystemClock.sleep(120)}
  private fun closeActivity(){activity?.let{a->main{a.finish()};await("destroy"){main{a.isDestroyed}}};activity=null}
  private fun launch(mode:String,join:Boolean=false) {
    closeActivity();relay.configure(mode,"normal")
    main {
      for(name in listOf("modes","controller","press-feedback","remote"))targetContext.getSharedPreferences(name,0).edit().clear().commit()
      ControllerMode.save(targetContext,ControllerMode.from(mode));PressFeedback.get(targetContext).sound=PressFeedback.Sound.OFF
    }
    activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode",mode).putExtra("show-controller",true).putExtra("effects",false)) as MainActivity
    await("focus"){main{activity!!.hasWindowFocus()&&(field("root") as View).width>0}}
    main{activity!!.getPreferences(0).edit().putBoolean("orientation.device",true).putString("name","Alex").commit();call("applyOrientation");call("stopSurfaceMotion")}
    if(join){main{call("join",relay.join,"qr")};await("joined"){main{(field("session") as ControllerSession).indicator.light==ConnectionIndicator.Light.CONNECTED}}}
    frame();main{call("stopSurfaceMotion");(field("pad") as ControllerPad).attract=false;(field("surface") as? DrawnSurface)?.attract=false;(field("root") as Stage).clearNotice()}
  }
  private fun rotate(rotation:Int){main{activity!!.requestedOrientation=if(rotation%2==1)android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT};shell("wm user-rotation lock $rotation");uiAutomation.setRotation(rotation);await("rotation $rotation"){main{val v=field("root") as View;(v.width>v.height)==(rotation%2==1)}};frame();main{call("stopSurfaceMotion")}}
  private fun capture(name:String) {
    frame();val image=uiAutomation.takeScreenshot()?:error("No screenshot")
    val filename="fixes-$device-$name.png";File(targetContext.filesDir,filename).outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
    captures.put(JSONObject().put("name",filename).put("width",image.width).put("height",image.height).put("source","Android screenshot"));image.recycle()
  }
  private fun visible(v:View)=v.isShown&&v.getGlobalVisibleRect(Rect())
  private fun tree(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{tree(v.getChildAt(it))}else emptyList()
  private fun tap(view:View){val p=main{IntArray(2).also{view.getLocationOnScreen(it)}.let{floatArrayOf(it[0]+view.width/2f,it[1]+view.height/2f)}};touch(p)}
  private fun touch(p:FloatArray){val now=SystemClock.uptimeMillis();for(a in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){val e=MotionEvent.obtain(now,SystemClock.uptimeMillis(),a,p[0],p[1],0).apply{source=InputDevice.SOURCE_TOUCHSCREEN};sendPointerSync(e);e.recycle()}}
  private fun guide() {
    for(rotation in listOf(0,1)){
      launch(if(rotation==0)"remote" else "gamepad")
      rotate(rotation)
      main{call("showGuide")};frame()
      for(page in 0..6){main{(field("appGuide") as AppGuide).open(page)};capture("guide-$rotation-page-$page")
        if(!baseline)main{
          val guide=field("appGuide") as AppGuide
          val texts=tree(guide).filterIsInstance<TextView>().filter{visible(it)&&it.text.isNotEmpty()}
          check(texts.isNotEmpty())
          texts.forEach{v->
            var at:View?=v;var lcd=false
            while(at!=null&&at!==guide){if(at is ControllerLCD||at is LCDScreen||at is ControllerKey)lcd=true;at=at.parent as? View}
            check(lcd){"Guide page $page has text outside an LCD/key: ${v.text}"}
            if(v !is ControllerKey&&v.maxLines==1)v.layout?.let{layout->
              check(layout.getLineEnd(0)>=v.text.length&&layout.getLineWidth(0)<=v.width-v.paddingLeft-v.paddingRight+1){"Guide LCD heading clips: ${v.text}"}
            }
          }
          val keys=tree(guide).filterIsInstance<ControllerKey>().filter{visible(it)}
          check(keys.any{it.text=="BACK"});check(keys.any{it.text==if(page==6)"DONE" else "NEXT"});check(keys.any{it.text=="CLOSE"})
          val lcds=tree(guide).filterIsInstance<ControllerLCD>().filter{visible(it)};check(lcds.isNotEmpty())
          // Paging keys must expose every line, including the long settings reference.
          lcds.forEach{lcd->check(lcd.width>0&&lcd.height>0);check(lcd.words.ellipsize==null)}
          if(page==1){check(keys.any{it.text=="REMOTE"});check(lcds.any{it.text.contains("Four controller modes")})}
        }
      }
      if(!baseline){
        main{(field("appGuide") as AppGuide).open(1)};frame()
        val remote=main{tree(field("appGuide") as View).filterIsInstance<ControllerKey>().first{it.text=="REMOTE"&&visible(it)}}
        tap(remote);frame();check(main{tree(field("appGuide") as View).any{it is RemoteSurface&&visible(it)}})
        capture("guide-$rotation-remote-demo")
        main{(field("appGuide") as AppGuide).open(6)};frame()
        val lcd=main{tree(field("appGuide") as View).filterIsInstance<ControllerLCD>().first{visible(it)}}
        val down=main{tree(field("appGuide") as View).filterIsInstance<ControllerKey>().first{it.contentDescription=="Scroll guide down"&&visible(it)}}
        tap(down);frame();check(main{lcd.scroll.scrollY>0});capture("guide-$rotation-reference-scrolled")
      }
      main{(field("appGuide") as AppGuide).onClose()}
      checks.put(if(baseline)"Before: captured seven Guide pages at rotation $rotation." else "Guide: all seven pages at rotation $rotation, LCD text, physical navigation, Remote demo and scroll keys.")
    }
  }
  private fun remote() {
    launch("remote",true)
    if(!baseline&&device=="tablet")check(main{activity!!.requestedOrientation==android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR}){"Tablet Remote ignored Orientation > Device"}
    for(rotation in if(device=="tablet")listOf(0,1)else listOf(0)){
      if(device=="tablet")rotate(rotation)
      for(hand in listOf("right","left"))for(buttons in listOf(1,2))for(stick in listOf(false,true)){
        main{RemotePreferences(targetContext).apply{hand(hand);buttons(buttons);stick(stick)};call("refreshRemoteLayout")};frame()
        capture("remote-$rotation-$hand-$buttons-$stick")
        main{
          val v=(field("root") as Stage).getChildAt(0) as RemoteSurface;val l=v.remoteLayout
          val side=if(hand=="right")l.lcd.right<=l.deck.left else l.deck.right<=l.lcd.left
          geometry.put(JSONObject().put("rotation",rotation).put("hand",hand).put("buttons",buttons).put("stick",stick).put("shellWidth",l.w).put("viewportWidth",v.width/v.resources.displayMetrics.density).put("sideBySide",side))
          if(!baseline&&rotation==1){
            check(side){"LCD rail is above the deck in landscape"};check(l.w>v.width/v.resources.displayMetrics.density*.85f)
            // Keep a visible strip of plastic beyond the LCD bezel and the raised deck.
            val shapes=listOf(Kit.rect(l.deck.rect().apply{inset(-6f,-6f)},l.deckRadius+6),Kit.rect(l.notice.rect().apply{inset(-6f,-6f)},12f),Kit.rect(l.lcd.rect().apply{inset(-12f,-12f)},12f))
            shapes.forEach{path->val outside=Path();check(outside.op(path,v.shellPath(),Path.Op.DIFFERENCE));check(outside.isEmpty){"Wide Remote hardware crosses the sculpted shell"}}
          }
        }
        if(!baseline)for((id,index)in if(buttons==2)listOf("face.south" to 0,"face.east" to 1)else listOf("face.south" to 0)){
          val p=main{val v=(field("root") as Stage).getChildAt(0) as RemoteSurface;v.targetCenter(id)!!.also{val xy=IntArray(2);v.getLocationOnScreen(xy);it[0]+=xy[0];it[1]+=xy[1]}}
          val now=SystemClock.uptimeMillis()
          for(a in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){val e=MotionEvent.obtain(now,SystemClock.uptimeMillis(),a,p[0],p[1],0).apply{source=InputDevice.SOURCE_TOUCHSCREEN};sendPointerSync(e);e.recycle();check(main{((field("session") as ControllerSession).controls.buttons[index]>.5)==(a==MotionEvent.ACTION_DOWN)})}
        }
      }
      val before=main{val l=((field("root") as Stage).getChildAt(0) as RemoteSurface).remoteLayout;listOf(l.lcd,l.centerKey,l.menuKey,l.notice,l.aim,l.deck).toString()}
      relay.host(false);await("G2"){main{(field("session") as ControllerSession).currentStatus?.code=="G2"}};capture("remote-$rotation-game-gone")
      if(!baseline)main{
        val v=(field("root") as Stage).getChildAt(0) as RemoteSurface;val l=v.remoteLayout
        check(before==listOf(l.lcd,l.centerKey,l.menuKey,l.notice,l.aim,l.deck).toString())
        check(v.targetCenter("calibrate")!!.let{ kotlin.math.abs(it[0]/v.resources.displayMetrics.density-l.centerKey.centerX())<1f&&kotlin.math.abs(it[1]/v.resources.displayMetrics.density-l.centerKey.centerY())<1f })
        check(tree(v).filterIsInstance<ControllerKey>().any{it.text=="CENTER"})
      }
      relay.host(true);await("game returned"){main{(field("session") as ControllerSession).currentStatus?.code!="G2"}};capture("remote-$rotation-game-back")
      if(!baseline)main{val v=(field("root") as Stage).getChildAt(0) as RemoteSurface;val l=v.remoteLayout;check(before==listOf(l.lcd,l.centerKey,l.menuKey,l.notice,l.aim,l.deck).toString());check(tree(v).filterIsInstance<ControllerKey>().any{it.text=="CENTER"})}
      checks.put(if(baseline)"Before: captured eight Remote configurations and G2 at rotation $rotation." else "Remote: eight configurations, first A/B touches, permanent CENTER key and G2 recovery at rotation $rotation.")
    }
  }
  private fun desktop() {
    launch("gamepad",true)
    relay.customView(JSONObject().put("kind","desktop").put("title","Older game view"))
    await("desktop"){main{(field("root") as Stage).getChildAt(0) is ControllerLegacyPage}}
    main{activity!!.requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR}
    for(rotation in listOf(0,1)){
      rotate(rotation);capture("desktop-$rotation-ready")
      if(!baseline)main{
        val page=(field("root") as Stage).getChildAt(0) as ControllerLegacyPage
        check(tree(page).none{it is ScrollView&&it.parent !is ControllerLCD&&it.parent?.parent !is ControllerLCD}){"Desktop has a scrolling app form"}
        check(tree(page).filterIsInstance<ControllerKey>().any{it.text=="KEYBOARD"})
        check(activity!!.window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.statusBars())!=true)
      }
      if(!baseline){
        val track=main{tree((field("root") as Stage).getChildAt(0)).first{it.contentDescription?.toString()?.startsWith("Trackpad.")==true}}
        val clicks=relay.events.count{it.optJSONObject("payload")?.optString("action")=="click"}
        tap(track)
        await("trackpad click down/up"){relay.events.count{it.optJSONObject("payload")?.optString("action")=="click"}>=clicks+2}
        val point=main{IntArray(2).also{track.getLocationOnScreen(it)}.let{floatArrayOf(it[0]+track.width/2f,it[1]+track.height/2f)}}
        val moves=relay.events.count{it.optJSONObject("payload")?.optString("action")=="move"}
        val began=SystemClock.uptimeMillis()
        for((action,dx)in listOf(MotionEvent.ACTION_DOWN to 0f,MotionEvent.ACTION_MOVE to 32f,MotionEvent.ACTION_UP to 32f)){
          val event=MotionEvent.obtain(began,SystemClock.uptimeMillis(),action,point[0]+dx,point[1],0).apply{source=InputDevice.SOURCE_TOUCHSCREEN};sendPointerSync(event);event.recycle();frame()
        }
        await("trackpad move"){relay.events.count{it.optJSONObject("payload")?.optString("action")=="move"}>moves}
        check(relay.events.last{it.optJSONObject("payload")?.optString("action")=="move"}.getJSONObject("payload").optInt("x") in 43..46)
        val keyboard=main{tree((field("root") as Stage).getChildAt(0)).filterIsInstance<ControllerKey>().first{it.text=="KEYBOARD"}}
        tap(keyboard);frame();check(main{tree((field("root") as Stage).getChildAt(0)).any{it is ControllerKeyboard&&visible(it)}})
        capture("desktop-$rotation-keyboard")
        val key=main{tree((field("root") as Stage).getChildAt(0)).filterIsInstance<ControllerKey>().first{visible(it)&&it.text=="a"}}
        tap(key);val send=main{tree((field("root") as Stage).getChildAt(0)).filterIsInstance<ControllerKey>().first{it.text=="SEND"}};tap(send)
        await("typed system event"){relay.events.any{it.optString("event")=="system"&&it.optJSONObject("payload")?.optString("text")=="a"}}
        for((label,keyName)in listOf("ENTER" to "Enter","PLAY / PAUSE" to "MediaPlayPause","MUTE" to "VolumeMute")){
          val count=relay.events.count{it.optJSONObject("payload")?.optString("key")==keyName}
          val keyView=main{tree((field("root") as Stage).getChildAt(0)).filterIsInstance<ControllerKey>().first{it.text==label}};tap(keyView)
          await("$keyName down/up"){relay.events.count{it.optString("event")=="system"&&it.optJSONObject("payload")?.optString("key")==keyName}>=count+2}
        }
        tap(keyboard)
      }
      val before=if(baseline)null else main{val g=((field("root") as Stage).getChildAt(0) as ControllerLegacyPage).layout;g?.let{listOf(it.lcd,it.menu,it.disconnect,it.trackpad,it.entry,it.keyboardKey,it.send,it.actions).toString()}}
      relay.host(false);await("desktop G2"){main{(field("session") as ControllerSession).currentStatus?.code=="G2"}};capture("desktop-$rotation-game-gone")
      relay.host(true);await("desktop recovered"){main{(field("session") as ControllerSession).currentStatus?.code!="G2"}};capture("desktop-$rotation-game-back")
      if(!baseline)check(main{val g=((field("root") as Stage).getChildAt(0) as ControllerLegacyPage).layout!!;before==listOf(g.lcd,g.menu,g.disconnect,g.trackpad,g.entry,g.keyboardKey,g.send,g.actions).toString()})
      checks.put(if(baseline)"Before: captured desktop and G2 at rotation $rotation." else "Desktop: fixed controller viewport, drawn keyboard, text and key protocol, G2 recovery at rotation $rotation.")
    }
    if(!baseline){
      relay.customView(JSONObject().put("kind","desktop").put("title","Older game view").put("textInput",false))
      await("desktop without text"){main{tree((field("root") as Stage).getChildAt(0)).filterIsInstance<ControllerKey>().none{it.text=="KEYBOARD"||it.text=="SEND"}}}
      capture("desktop-no-text")
      val gamepad=main{tree((field("root") as Stage).getChildAt(0)).filterIsInstance<ControllerKey>().first{it.text=="GAMEPAD"}};tap(gamepad)
      await("back to gamepad protocol"){relay.events.any{it.optString("event")=="desktop-mode"&&it.optJSONObject("payload")?.opt("enabled")==false}}
      relay.host(false);await("desktop exit available"){main{(field("session") as ControllerSession).currentStatus?.code=="G2"}}
      val exit=main{tree((field("root") as Stage).getChildAt(0)).filterIsInstance<ControllerKey>().first{it.text=="DISCONNECT"}};tap(exit)
      await("desktop local exit"){main{field("kind")=="entry"}}
      capture("desktop-disconnected")
    }
  }
  override fun onStart(){val out=Bundle();var code=Activity.RESULT_CANCELED
    try{
      relay=LookRelay(49126);shell("settings put system accelerometer_rotation 0");shell("settings put system sound_effects_enabled 0")
      if(part in listOf("all","guide"))guide()
      if(part in listOf("all","remote"))remote()
      if(part in listOf("all","desktop"))desktop()
      out.putBoolean("passed",true);code=Activity.RESULT_OK
    }catch(e:Throwable){checks.put("FAIL: ${e.stackTraceToString()}");out.putBoolean("passed",false)}
    finally{runCatching{closeActivity()};if(::relay.isInitialized)relay.close();File(targetContext.filesDir,"fixes-$device-results.json").writeText(JSONObject().put("baseline",baseline).put("captures",captures).put("checks",checks).put("remoteGeometry",geometry).toString(2));out.putString("stream","\n"+checks.toString(2)+"\n")}
    finish(code,out)
  }
}
