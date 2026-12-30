package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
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
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL

/** SDK 0.3.0 regression checks. Pass a local SDK fixture with -e fixture; never contacts a service. */
class Sdk030Checks(private val test: Instrumentation, private val stage: String, private val base: String) {
  private var activity: MainActivity? = null
  private val checks=mutableListOf<String>()
  private val captures=mutableListOf<String>()
  private val context get()=test.targetContext
  private fun <T> main(work:()->T):T {if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())return work();var result:Result<T>?=null;test.runOnMainSync{result=runCatching(work)};return result!!.getOrThrow()}
  private fun field(owner:Any,name:String):Any? {var type:Class<*>?=owner.javaClass;while(type!=null){type.declaredFields.firstOrNull{it.name==name}?.let{return it.apply{isAccessible=true}.get(owner)};type=type.superclass};error("Missing $name")}
  private fun invoke(name:String)=main{MainActivity::class.java.getDeclaredMethod(name).apply{isAccessible=true}.invoke(activity)}
  private fun pad()=field(activity!!,"pad") as ControllerPad
  private fun session()=field(activity!!,"session") as ControllerSession
  private fun surface()=field(activity!!,"gameSurface") as GameSurfaceView
  private fun root()=field(activity!!,"root") as Stage
  private fun prefs()=context.getSharedPreferences(MainActivity::class.java.name,Context.MODE_PRIVATE)
  private fun json(text:String)=JSONObject(text)
  private fun fixture(path:String)=JSONObject(URL("$base/$path").readText())
  private fun waitFor(message:String,work:()->Boolean){val end=SystemClock.uptimeMillis()+15000;while(SystemClock.uptimeMillis()<end){if(work())return;SystemClock.sleep(60)};error(message)}
  private fun launch(join:String?=null) {
    activity?.let{main{it.finish()};test.waitForIdleSync()}
    activity=test.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra("screen","gamepad").putExtra("skin","classic").putExtra("effects",false).apply{if(join!=null)putExtra("join",join)}) as MainActivity
    waitFor("Activity focus"){main{(join!=null||activity!!.hasWindowFocus())&&pad().width>0}}
  }
  private fun render(view:JSONObject) {main{MainActivity::class.java.getDeclaredMethod("render",JSONObject::class.java).apply{isAccessible=true}.invoke(activity,view)};test.waitForIdleSync();SystemClock.sleep(100)}
  private fun capture(name:String,view:View?=null){
    test.waitForIdleSync();SystemClock.sleep(500)
    val image=if(view==null)test.uiAutomation.takeScreenshot()!! else main{Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also{view.draw(Canvas(it))}}
    val filename="sdk030-$stage-$name.png"
    File(context.filesDir,filename).outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle();captures.add(filename)
  }
  private fun tree(view:View):List<AccessibilityNodeInfo> = main {
    val provider=view.accessibilityNodeProvider!!
    // Virtual IDs are part of the app's own providers; preserve their actual labels/states/actions.
    (1..180).mapNotNull{provider.createAccessibilityNodeInfo(it)}
  }
  private fun windowTree():List<AccessibilityNodeInfo> {
    val out=mutableListOf<AccessibilityNodeInfo>()
    fun visit(n:AccessibilityNodeInfo){if(out.size>=1000)return;out.add(n);for(i in 0 until n.childCount)n.getChild(i)?.let(::visit)}
    test.uiAutomation.rootInActiveWindow?.let(::visit)
    return out
  }
  private fun saveTree(name:String,view:View){val nodes=tree(view);val array=JSONArray(nodes.map{n->JSONObject().put("id",n.viewIdResourceName).put("label",n.contentDescription).put("text",n.text).put("enabled",n.isEnabled).put("selected",n.isSelected).put("checked",n.isChecked).put("liveRegion",n.liveRegion).put("actions",JSONArray(n.actionList.map{JSONObject().put("id",it.id).put("label",it.label)}))});File(context.filesDir,"sdk030-$stage-$name.json").writeText(array.toString(2))}
  private fun touch(view:View,p:FloatArray,action:Int,at:Long=SystemClock.uptimeMillis())=main {
    val e=MotionEvent.obtain(at,at,action,p[0],p[1],0).apply{source=InputDevice.SOURCE_TOUCHSCREEN}
    view.dispatchTouchEvent(e);e.recycle()
  }
  private fun compact(count:Int,dpad:Boolean,start:Boolean=count%2==0)=JSONObject().put("kind","gamepad").put("layout","compact").put("move",if(dpad)"dpad"else"stick").put("start",start)
    .put("buttons",JSONArray(FACE_IDS.take(count).map{JSONObject().put("id",it).put("label","WWWWMMMMWWWW")}))
    .put("captions",JSONObject().put("stick.left","Move").put("dpad","Move").put("face.north","WWWWMMMMWWWW"))
  private fun nameDialog(value:String,button:String) {
    fun editable(n:AccessibilityNodeInfo):AccessibilityNodeInfo? {if(n.isEditable)return n;for(i in 0 until n.childCount)n.getChild(i)?.let{editable(it)?.let{return it}};return null}
    waitFor("Name field"){test.uiAutomation.rootInActiveWindow?.let{editable(it)}!=null}
    editable(test.uiAutomation.rootInActiveWindow)!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,
      Bundle().apply{putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)})
    test.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText(button).first{it.isClickable}.performAction(AccessibilityNodeInfo.ACTION_CLICK)
  }
  private fun visualPads() {
    for(dpad in listOf(false,true))for(count in 1..4){
      render(compact(count,dpad))
      main{
        val p=pad();val l=p.layout
        check(l.kind==PadLayout.Kind.COMPACT&&l.facePositions.count{it!=null}==count)
        check(l.hasDpad==dpad&&!l.hasSelect&&l.hasStart==(count%2==0))
        val actions=tree(p).map{it.viewIdResourceName}
        check(actions.count{it?.startsWith("face.")==true}==count)
        check(actions.none{it=="controller.select"||it=="controller.R3"||it=="controller.L"})
        val c=p.faceCenter(0)!!;touch(p,c,MotionEvent.ACTION_DOWN);check(session().controls.buttons[3]==1.0);touch(p,c,MotionEvent.ACTION_UP);check(session().controls.buttons[3]==0.0)
        if(dpad){val point=floatArrayOf(l.dpad.x*l.screen.scale,(l.dpad.y-l.dpadArm*.75f)*l.screen.scale);touch(p,point,MotionEvent.ACTION_DOWN);check(session().controls.buttons[12]==1.0);touch(p,point,MotionEvent.ACTION_UP)}
        else {val point=floatArrayOf((l.dpad.x+100)*l.screen.scale,l.dpad.y*l.screen.scale);touch(p,point,MotionEvent.ACTION_DOWN);check(session().controls.axes[0]>.9);touch(p,point,MotionEvent.ACTION_UP)}
      }
      capture("compact-${if(dpad)"dpad"else"stick"}-$count")
    }
    val captions=json("""{"stick.left":"Move","stick.right":"Aim + fire","dpad":"Move","face.south":"Jump","face.east":"Dash","face.west":"Reload","face.north":"Interact","shoulder.left":"Block","shoulder.right":"Boost","trigger.left":"Brake","trigger.right":"Fire","menu.select":"Map","menu.start":"Pause"}""")
    render(JSONObject().put("kind","gamepad").put("completeControls",true).put("captions",captions));capture("full-captions")
    main{PadStyle.save(context,PadStyle.CLASSIC)};invoke("applyPadStyle");test.waitForIdleSync();capture("classic-captions")
    main{PadStyle.save(context,PadStyle.FULL)};render(compact(1,false));check(main{pad().layout.complete})
    main{PadStyle.save(context,PadStyle.AUTO)};invoke("applyPadStyle");test.waitForIdleSync();check(main{pad().layout.compact!=null})
    saveTree("compact-accessibility",main{pad()})
    checks.add("Compact: 1–4 buttons, stick and D-pad touch mappings, optional Start, hidden controls, long labels, duplicate caption suppression, Full/Classic/Auto overrides and caption captures")
  }
  private fun quiz()=json("""{"kind":"surface","surface":{"v":1,"id":"quiz","root":{"type":"column","gap":12,"children":[{"type":"lcd","id":"score","size":190,"title":"Question 1 of 12","text":"Three friends share two pizzas. Each pizza has six equal slices. How many slices does each friend get?","sub":"Choose one answer","timer":{"left":22,"total":22},"tips":["Press blue now"]},{"type":"keys","shape":"tile","columns":2,"keys":[{"id":"hit","label":"Four slices for each friend","button":0,"badge":"10","selected":true},{"id":"disabled","label":"Three slices for each friend","event":"answer","disabled":true},{"id":"gesture","label":"Six slices for each friend","event":"answer","gestures":["hold","double"]},{"id":"other","label":"Eight slices for each friend","event":"answer"}]},{"type":"keys","size":52,"shape":"paddle","columns":1,"keys":[{"id":"boost","label":"USE BOOST","badge":"×2","event":"boost"}]}]}}}""")
  private fun surfaceChecks() {
    val paints=mutableListOf<String>()
    main{
      val stage=Stage(context).apply{setBackgroundColor(android.graphics.Color.BLACK)};var presentation="drawn"
      stage.onContentDrawn={paints.add(presentation)}
      stage.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(180,View.MeasureSpec.EXACTLY));stage.layout(0,0,320,180)
      val image=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888);stage.draw(Canvas(image));image.recycle()
      presentation="not drawn"
    }
    test.waitForIdleSync();check(paints==listOf("drawn")){"A paint callback observed a later, undrawn presentation"}
    render(quiz());capture("wrapped-quiz")
    val s=main{surface()};val events=mutableListOf<String>();main{s.onEvent={name,payload->events.add("$name:$payload")}}
    val list=tree(s);val firstTimer=list.first{it.viewIdResourceName.endsWith("/timer")}.text.toString();val hit=list.first{it.viewIdResourceName.endsWith("/hit")}
    check(hit.contentDescription?.toString().orEmpty().contains("Four slices for each friend, 10")&&hit.isSelected)
    val disabled=list.first{it.viewIdResourceName.endsWith("/disabled")};check(!disabled.isEnabled&&disabled.actionList.none{it.id==AccessibilityNodeInfo.ACTION_CLICK})
    val nativeTree=windowTree()
    check(nativeTree.any{it.contentDescription?.toString().orEmpty().contains("Four slices for each friend, 10")&&it.isSelected&&it.actionList.any{a->a.id==AccessibilityNodeInfo.ACTION_CLICK}})
    check(nativeTree.any{it.contentDescription?.toString().orEmpty()=="Three slices for each friend"&&!it.isEnabled})
    File(context.filesDir,"sdk030-$stage-window-accessibility.json").writeText(JSONArray(nativeTree.map{JSONObject().put("label",it.contentDescription).put("selected",it.isSelected).put("enabled",it.isEnabled).put("actions",JSONArray(it.actionList.map{a->a.id}))}).toString(2))
    val gesture=list.first{it.viewIdResourceName.endsWith("/gesture")};check(gesture.actionList.any{it.id==AccessibilityNodeInfo.ACTION_LONG_CLICK}&&gesture.actionList.any{it.id==GameSurfaceView.DOUBLE_ACTION})
    main{s.accessibilityNodeProvider.performAction(list.indexOf(gesture)+1,AccessibilityNodeInfo.ACTION_LONG_CLICK,null);s.accessibilityNodeProvider.performAction(list.indexOf(gesture)+1,GameSurfaceView.DOUBLE_ACTION,null)}
    check(events.any{it.contains("hold")}&&events.any{it.contains("double")})
    check(list.any{it.contentDescription?.toString().orEmpty().contains("22 seconds remaining")||it.contentDescription?.toString().orEmpty().contains("21 seconds remaining")})
    val generation=main{s.shellGeneration};val key=main{s.layout!!.parts.flatMap{it.node.objects("keys")}.first{it.optString("id")=="hit"}}
    val point=main{s.targetCenter("hit")!!};touch(s,point,MotionEvent.ACTION_DOWN)
    main{check(s.patch(json("""{"surface":"quiz","parts":{"score":{"text":"Correct answer. Four slices for each friend.","sub":"Score 100","meter":{"label":"COMBO","value":3,"max":8},"flash":{"text":"Perfect","id":"hit-1","tone":"good"}}},"keys":{"hit":{"badge":"100","selected":true},"boost":{"label":"BOOST ON","badge":"100","selected":true}}}""")))
      check(session().controls.buttons[0]==1.0);check(s.layout!!.parts.flatMap{it.node.objects("keys")}.any{it===key});check(s.shellGeneration==generation)}
    check(tree(s).any{it.contentDescription?.toString().orEmpty().contains("Perfect")})
    capture("patched-flash");SystemClock.sleep(1450);capture("patched-badge");touch(s,point,MotionEvent.ACTION_UP)
    check(main{session().controls.buttons[0]==0.0});saveTree("surface-accessibility",s)
    val timer=tree(s).first{it.viewIdResourceName.endsWith("/timer")};check(timer.liveRegion==View.ACCESSIBILITY_LIVE_REGION_NONE&&timer.text.toString()!=firstTimer)
    // The same secret action works by accessibility, while focus loss and settings hide it.
    render(json("""{"kind":"surface","surface":{"v":1,"id":"secret","root":{"type":"lcd","title":"Private role","text":"You are the artist","secret":true,"tips":["Do not tell anyone"],"timer":{"left":30,"total":30}}}}"""))
    val secret=main{surface()};var nodes=tree(secret);val reveal=nodes.first{it.contentDescription?.toString().orEmpty()=="Reveal secret"}
    check(nodes.none{it.contentDescription?.toString().orEmpty().contains("artist")||it.contentDescription?.toString().orEmpty().contains("remaining")})
    main{check(secret.accessibilityNodeProvider.performAction(nodes.indexOf(reveal)+1,AccessibilityNodeInfo.ACTION_CLICK,null))}
    nodes=tree(secret);check(nodes.any{it.contentDescription?.toString().orEmpty().contains("Hide secret. Private role. You are the artist")});check(nodes.any{it.contentDescription?.toString().orEmpty().contains("remaining")});check(nodes.any{it.contentDescription?.toString().orEmpty().contains("Tip: Do not tell anyone")})
    main{secret.cancelTouches()};check(tree(secret).any{it.contentDescription?.toString().orEmpty()=="Reveal secret"});saveTree("secret-covered",secret)
    // Drawing and typing must survive a patch; opening settings finishes the current stroke.
    render(json("""{"kind":"surface","surface":{"v":1,"id":"local-state","root":{"type":"column","children":[{"type":"lcd","id":"score","size":70,"entry":true},{"type":"row","children":[{"type":"canvas","id":"paper","aspect":1.5},{"type":"keyboard","charset":"digits"}]}]}}}"""))
    val state=main{surface()};val strokes=mutableListOf<Any>();main{state.onEvent={_,payload->strokes.add(payload)}}
    // Keyboard IDs differ by layout; locate the actual character node.
    val digitNodes=tree(state);val one=digitNodes.indexOfFirst{it.contentDescription?.toString().orEmpty()=="1"};check(one>=0)
    main{state.accessibilityNodeProvider.performAction(one+1,AccessibilityNodeInfo.ACTION_CLICK,null)};check(main{state.enteredText=="1"})
    val paper=main{state.layout!!.parts.first{it.node.optString("type")=="canvas"}.rect};val sf=main{field(state,"fit") as ScreenFit}
    val p=floatArrayOf((paper.x+20)*sf.scale,(paper.y+20)*sf.scale)
    touch(state,p,MotionEvent.ACTION_DOWN);touch(state,floatArrayOf(p[0]+40,p[1]+30),MotionEvent.ACTION_MOVE)
    main{check(state.patch(json("""{"surface":"local-state","parts":{"score":{"text":"Draw and type"}}}""")));check(state.enteredText=="1")}
    invoke("options");check(strokes.isNotEmpty());check(main{state.strokes.size==1});invoke("closeSettings");check(main{surface()===state&&state.enteredText=="1"})
    // Actual loaded fonts at the longest supported lengths, plus both screen-badge placements.
    val long=("A complete quiz question should keep every word on the controller. ".repeat(8)).take(512)
    val dense=quiz();dense.getJSONObject("surface").put("id","long-text").getJSONObject("root").objects("children")[0].put("text",long)
    dense.getJSONObject("surface").getJSONObject("root").objects("children")[1].objects("keys")[0].put("label","A sentence-length answer with every word still visible to the player even on the smallest screen")
    render(dense);capture("maximum-text")
    val paint=android.graphics.Paint().apply{typeface=Fonts.pixel(true)}
    for((w,h) in listOf(260f to 50f,500f to 90f)) {
      val fit=WrappedText.fit(long.uppercase(),w,h,34f){word,size->paint.textSize=size;paint.measureText(word)}
      check(fit.height<=h+.01f&&fit.lines.joinToString(" ")==long.trim().uppercase())
      check(fit.lines.all{paint.textSize=fit.size;paint.measureText(it)*fit.scaleX<=w+.01f})
    }
    val art=main{
      Bitmap.createBitmap(1500,600,Bitmap.Config.ARGB_8888).also{b->
        val canvas=Canvas(b);canvas.drawColor(android.graphics.Color.rgb(210,210,206))
        val painter=GameSurfacePaint(canvas,Pen(android.graphics.Matrix(),1f),PadTheme.classic)
        painter.key(json("""{"label":"USE BOOST","badge":"100","badgeTone":"good"}"""),GameSurfaceModel.Box(30f,30f,360f,80f),"screen",false)
        painter.key(json("""{"label":"Ready for the next round","badge":"READY","badgeTone":"good"}"""),GameSurfaceModel.Box(30f,180f,300f,300f),"screen",false)
        painter.key(json("""{"label":"A complete sentence on a short paddle","badge":"100 COMBO"}"""),GameSurfaceModel.Box(400f,260f,1000f,40f),"paddle",false)
      }
    }
    val artName="sdk030-$stage-screen-badges.png";File(context.filesDir,artName).outputStream().use{art.compress(Bitmap.CompressFormat.PNG,100,it)};art.recycle();captures.add(artName)
    checks.add("Surface: full quiz text; in-place badge/LCD/flash patches preserve shell/key identity, held input, typing and drawing; settings finish strokes; accessibility labels, values, selected/disabled states, hold/double actions, live readout, quiet timer and secret reveal/hide")
  }
  private fun hostChecks() {
    val config=fixture("config");fixture("new");fixture("reset")
    main{prefs().edit().remove("name").commit()}
    launch(config.getString("android"))
    waitFor("Name prompt"){test.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("What should the game call you?")?.isNotEmpty()==true}
    check(fixture("status").getJSONArray("joins").length()==0);capture("name-prompt")
    nameDialog("Ada Yılmaz","Play")
    waitFor("Native SDK join"){main{pad().light==ControllerPad.Light.CONNECTED&&pad().compact!=null&&activity!!.hasWindowFocus()}}
    check(main{session().features==ControllerSession.FEATURES.toSet()});check(fixture("status").getJSONArray("joins").getJSONObject(0).getString("name")=="Ada Yılmaz")
    // Delay dispatch deliberately; the host must get the original touch time.
    val p=main{pad().faceCenter(2)!!};val at=SystemClock.uptimeMillis()-90
    touch(main{pad()},p,MotionEvent.ACTION_DOWN,at);SystemClock.sleep(160);touch(main{pad()},p,MotionEvent.ACTION_UP)
    waitFor("Stamped input and view result"){val status=fixture("status");status.getJSONArray("packets").let{a->(0 until a.length()).any{a.getJSONObject(it).optLong("at",-1)==at}}&&status.getJSONArray("results").length()>0}
    // Exercise the JSON fallback on the same SDK host; timed refreshes retain seq and touch time.
    val jsonAt=SystemClock.uptimeMillis().toDouble()
    main{ControllerSession::class.java.getDeclaredField("wire").apply{isAccessible=true}.setBoolean(session(),false);session().controls=Controls().apply{buttons[0]=1.0};session().sendInput(force=true,at=jsonAt)}
    SystemClock.sleep(470)
    val timed=fixture("status").getJSONArray("packets").let{a->(0 until a.length()).map{a.getJSONObject(it)}.mapNotNull{it.optJSONObject("frame")}.filter{it.optString("type")=="input"&&it.optDouble("at")==jsonAt}}
    check(timed.size>=2&&timed.map{it.getInt("seq")}.distinct().size==1)
    main{session().neutral();ControllerSession::class.java.getDeclaredField("wire").apply{isAccessible=true}.setBoolean(session(),true)}
    val seat=main{session().playerId};val savedName="Alexandria Nightingale X"
    invoke("options");check(main{activity!!.menuWith("Name").rows.any{it.title=="Name"}});invoke("closeSettings")
    invoke("askName");nameDialog(savedName,"Save")
    waitFor("Edited name at host"){fixture("status").getJSONArray("joins").let{a->(0 until a.length()).any{a.getJSONObject(it).optString("name")==savedName&&a.getJSONObject(it).optBoolean("resumed")}}}
    check(main{session().playerId==seat&&prefs().getString("name",null)==savedName})
    fixture("view?which=quiz");waitFor("SDK surface"){main{field(activity!!,"kind")=="surface"}}
    val s=main{surface()};val key=main{s.targetCenter("hit")!!};touch(s,key,MotionEvent.ACTION_DOWN)
    fixture("patch");waitFor("Host patch badge"){tree(s).any{it.contentDescription?.toString().orEmpty().contains("friend, 100")}}
    check(main{session().controls.buttons[0]==1.0});touch(s,key,MotionEvent.ACTION_UP);capture("host-patched-surface")
    fixture("view?which=fallback");waitFor("Fallback result"){fixture("status").getJSONArray("results").let{a->(0 until a.length()).any{a.getJSONObject(it).optString("status")=="fallback"}}}
    fixture("view?which=unsupported");waitFor("Unsupported result"){fixture("status").getJSONArray("results").let{a->(0 until a.length()).any{a.getJSONObject(it).optString("status")=="unsupported"}}}
    fixture("view?which=pad");waitFor("Landscape pad after legacy view"){main{field(activity!!,"kind")=="gamepad"&&root().width>root().height&&activity!!.hasWindowFocus()}};SystemClock.sleep(600);invoke("toggleTilt")
    waitFor("Tilt state change at host"){fixture("status").getJSONArray("motion").length()>=2}
    val beforeDrop=fixture("status").getJSONArray("joins").length()
    fixture("drop");waitFor("New resumed join after socket drop"){fixture("status").getJSONArray("joins").let{a->a.length()>beforeDrop&&a.getJSONObject(a.length()-1).optBoolean("resumed")}}
    waitFor("Same-activity welcome"){main{root().welcomeText=="Welcome back, $savedName"&&pad().light==ControllerPad.Light.CONNECTED&&root().width>root().height}}
    capture("welcome-back");check(main{pad().top>=32*context.resources.displayMetrics.density})
    val joined=fixture("status");check(joined.getJSONArray("joins").let{a->(0 until a.length()).any{a.getJSONObject(it).optBoolean("resumed")}})
    File(context.filesDir,"sdk030-host-results.json").writeText(joined.toString(2))
    launch(config.getString("android"));waitFor("Saved name after activity restart"){main{pad().light==ControllerPad.Light.CONNECTED&&root().welcomeText=="Welcome back, $savedName"}}
    check(main{session().playerId==seat});capture("welcome-after-restart")
    // Older hosts agree to no extensions: inspect actual frames, not just a local feature set.
    fixture("old");main{session().join(config.getString("old"),"Ada Yılmaz")}
    waitFor("Old host join"){main{pad().light==ControllerPad.Light.CONNECTED&&session().features.isEmpty()}}
    val oldPoint=main{pad().faceCenter(2)!!};touch(main{pad()},oldPoint,MotionEvent.ACTION_DOWN);touch(main{pad()},oldPoint,MotionEvent.ACTION_UP)
    waitFor("Old input"){fixture("status").getJSONArray("packets").let{a->(0 until a.length()).any{a.getJSONObject(it).optBoolean("old")&&a.getJSONObject(it).optString("kind")=="binary"}}}
    val legacy=fixture("status");check(legacy.getJSONArray("errors").length()==0)
    check(legacy.getJSONArray("packets").let{a->(0 until a.length()).filter{a.getJSONObject(it).optBoolean("old")}.none{val o=a.getJSONObject(it);o.has("at")||o.optJSONObject("frame")?.optString("type") in setOf("view-result","status")}})
    main{ControllerSession::class.java.getDeclaredField("wire").apply{isAccessible=true}.setBoolean(session(),false);session().controls=Controls().apply{buttons[0]=1.0};session().sendInput(force=true)}
    SystemClock.sleep(470)
    val untimed=fixture("status").getJSONArray("packets").let{a->(0 until a.length()).map{a.getJSONObject(it)}.filter{it.optBoolean("old")}.mapNotNull{it.optJSONObject("frame")}.filter{it.optString("type")=="input"}}
    check(untimed.size>=2&&untimed.map{it.getInt("seq")}.distinct().size>=2&&untimed.none{it.has("at")})
    File(context.filesDir,"sdk030-old-host-results.json").writeText(fixture("status").toString(2));main{session().close()};fixture("new")
    main{prefs().edit().remove("name").commit()};launch(config.getString("android"))
    waitFor("Skip prompt"){test.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Skip")?.isNotEmpty()==true}
    nameDialog("","Skip");waitFor("Skip joins as Player"){main{pad().light==ControllerPad.Light.CONNECTED&&prefs().getString("name",null)=="Player"}}
    check(fixture("status").getJSONArray("joins").let{a->(0 until a.length()).any{a.getJSONObject(it).optString("name")=="Player"}})
    File(context.filesDir,"sdk030-name-results.json").writeText(fixture("status").getJSONArray("joins").toString(2));main{session().close()}
    checks.add("Local SDK host: name prompt before seat, Unicode Play name, original delayed touch time, held input across real patch, shown/fallback/unsupported results, tilt status changes, same-activity resume/welcome; old host receives original binary input and no extension frames")
  }
  private fun tabletChecks() {
    main{prefs().edit().putBoolean("orientation.device",true).putString("name","Ada").commit()}
    launch()
    // Rotate the actual display: large-screen Android may ignore an activity's orientation lock.
    test.uiAutomation.executeShellCommand("wm fixed-to-user-rotation enabled").close()
    test.uiAutomation.executeShellCommand("wm user-rotation lock 1").close()
    waitFor("Tablet portrait"){main{root().height>root().width}}
    render(compact(4,false));capture("letterboxed-compact")
    check(main{pad().width>pad().height*2&&pad().top>0&&pad().bottom<root().height})
    render(JSONObject().put("kind","gamepad").put("completeControls",true).put("captions",json("""{"stick.left":"Move","stick.right":"Aim + fire","face.south":"Jump"}""")));capture("letterboxed-full")
    render(quiz());capture("letterboxed-quiz")
    check(main{surface().width>surface().height*2&&surface().top>0})
    test.uiAutomation.executeShellCommand("wm user-rotation lock 0").close()
    waitFor("Tablet landscape"){main{root().width>root().height}}
    visualPads();surfaceChecks()
    checks.add("Tablet device orientation: upright compact/full/custom controller retain a landscape box with black bars; landscape matrix also checked")
  }
  fun run() {
    val result=Bundle()
    try {
      main{for(name in listOf(MainActivity::class.java.name,"controller","modes","feedback"))context.getSharedPreferences(name,Context.MODE_PRIVATE).edit().clear().commit();prefs().edit().putString("name","Player").commit();MotionSettings(context).apply{tiltSteering=false;tiltFlight=false}}
      when(stage){"tablet"->tabletChecks();"host"->hostChecks();"small"->{launch();visualPads();surfaceChecks()};else->{launch();visualPads();surfaceChecks();hostChecks()}}
      File(context.filesDir,"sdk030-$stage-checks.json").writeText(JSONObject().put("checks",JSONArray(checks)).put("captures",JSONArray(captures)).toString(2))
      result.putBoolean("passed",true);result.putString("stream","\nSDK 0.3.0 $stage passed:\n"+checks.joinToString("\n")+"\n")
      main{activity?.finish()};test.finish(Activity.RESULT_OK,result)
    }catch(e:Throwable){result.putBoolean("passed",false);result.putString("stream","\nFAIL SDK 0.3.0 $stage: $e\n"+e.stackTraceToString());test.finish(Activity.RESULT_CANCELED,result)}
  }
}
