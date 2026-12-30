package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.res.Configuration
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.*

class MixMatchInstrumentation:Instrumentation() {
  private lateinit var renderContext:android.content.Context
  private lateinit var folder:File
  private var only=""
  private var frames=0;private var controls=0
  override fun onCreate(args:Bundle?) {super.onCreate(args);only=args?.getString("only").orEmpty();start()}
  private fun <T> main(work:()->T):T {var r:Result<T>?=null;runOnMainSync {r=runCatching(work)};return r!!.getOrThrow()}
  private fun field(o:Any,name:String):Any? {var type:Class<*>?=o.javaClass;while(type!=null){try{return type.getDeclaredField(name).apply{isAccessible=true}.get(o)}catch(_:NoSuchFieldException){type=type.superclass}};error(name)}
  private fun call(o:Any,name:String,vararg args:Any?) {o.javaClass.declaredMethods.first {it.name==name && it.parameterCount==args.size}.apply{isAccessible=true}.invoke(o,*args)}
  private fun place(v:View,w:Int,h:Int):View {v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));v.layout(0,0,w,h);return v}
  private fun image(v:View)=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888).also {it.density=Bitmap.DENSITY_NONE;v.draw(Canvas(it))}
  private fun save(b:Bitmap,name:String){File(folder,"$name.png").outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)}}
  private data class Probe(val name:String,val rect:RectF,val index:Int)
  private fun checkPixels(v:View,probes:List<Probe>,t:PadTheme,tag:String) {
    val b=image(v)
    fun pixel(x:Float,y:Float)=b.getPixel(x.toInt().coerceIn(0,b.width-1),y.toInt().coerceIn(0,b.height-1))
    fun has(colour:Int,r:RectF):Boolean {for(y in r.top.toInt()..r.bottom.toInt())for(x in r.left.toInt()..r.right.toInt())if(pixel(x.toFloat(),y.toFloat())==colour)return true;return false}
    try {
      check(probes.isNotEmpty()){"$tag has no probes"}
      for(q in probes) {
        val r=q.rect;val inside=RectF(r).apply {inset(r.width()*.26f,r.height()*.26f)}
        val colour=if(q.index>=0)t.buttons[q.index]else if(q.index == -1)t.dpad else t.stick
        if(q.index>=0) {check(has(t.labels[q.index],inside) && has(t.buttons[q.index],inside)){"$tag ${q.name}: missing rendered letter or button colour"}
        check(LookContrast.ratio(t.labels[q.index],t.buttons[q.index])>=4.5)}
        var separation=0.0
        repeat(16){k->val a=k*PI/8;val outside=pixel(r.centerX()+cos(a).toFloat()*r.width()*.57f,r.centerY()+sin(a).toFloat()*r.height()*.57f)
          val edge=pixel(r.centerX()+cos(a).toFloat()*r.width()*.49f,r.centerY()+sin(a).toFloat()*r.height()*.49f)
          separation=maxOf(separation,LookContrast.ratio(colour,outside),LookContrast.ratio(edge,outside))}
        check(separation>=1.6){"$tag ${q.name}: separation $separation"};controls++
      };frames++
    }catch(e:Throwable){save(b,"failure-$tag");throw e}finally{b.recycle()}
  }
  private fun pad(look:ControllerLook,layout:String="full"):ControllerPad {
    val p=ControllerPad(renderContext);p.ignoreSafeInsets=true;p.look=look;p.animation=false
    PadLayout.Triggers.save(renderContext,when(layout){"full-top"->PadLayout.Triggers.STACKED;"full-off"->PadLayout.Triggers.OFF;else->PadLayout.Triggers.INNER})
    p.completeControls=layout.startsWith("full");p.console=layout=="console";p.analog=layout=="stick";p.twoButtons=layout=="two-buttons"
    if(layout.startsWith("compact")){val parts=layout.split('-');p.compact=CompactPad(parts[1]=="dpad",FACE_IDS.take(parts.getOrNull(2)?.toInt() ?: 2).associateWith {"GO"},true)}
    place(p,1000,450);p.captureTime=1000;return p
  }
  private fun surfaceProbes(v:DrawnSurface):List<Probe> {
    val provider=v.accessibilityNodeProvider
    return (1..99).mapNotNull {id->provider.createAccessibilityNodeInfo(id)?.let {n->
      val name=n.viewIdResourceName.orEmpty();val index=if(name=="flight.fire")1 else if(name.contains(".button"))name.last().digitToIntOrNull()?.takeIf{it<4}?.let {intArrayOf(2,1,3,0)[it]}else null
      if(index==null)null else {val r=Rect();n.getBoundsInParent(r);Probe(name,RectF(r),index)}
    }}
  }
  private fun matrix()=main {
    for((i,body)in PadTheme.all.withIndex())for((j,buttons)in PadTheme.all.withIndex())if((i+j)%2==0) {
      val look=ControllerLook(body.id,buttons.id,"paper","none");val t=look.theme;val tag=body.id+"-"+buttons.id
      val p=pad(look);val k=p.drawnRect.width()/p.layout.width;val r=p.layout.faceButtonRadius*k
      val probes=p.layout.facePositions.mapIndexedNotNull {n,at->at?.let {Probe("face$n",RectF(it.x*k-r,it.y*k-r,it.x*k+r,it.y*k+r),n)}}.toMutableList()
      val layout=p.layout;val a=layout.dpadArm
      probes.add(Probe("D-pad",RectF((layout.dpad.x-a)*k,(layout.dpad.y-a)*k,(layout.dpad.x+a)*k,(layout.dpad.y+a)*k),-1))
      for(at in listOfNotNull(layout.leftStick,layout.rightStick))probes.add(Probe("stick",RectF((at.x-layout.stickCap)*k,(at.y-layout.stickCap)*k,(at.x+layout.stickCap)*k,(at.y+layout.stickCap)*k),-2))
      checkPixels(p,probes,t,"pad-$tag")
      for(mode in listOf("wheel","flight")) {
        val v:DrawnSurface=if(mode=="wheel")WheelSurface(renderContext)else FlightSurface(renderContext)
        v.theme=t;v.effects=false;place(v,1000,460);v.captureTime=1000
        checkPixels(v,surfaceProbes(v),t,"$mode-$tag")
      }
      val v=RemoteSurface(renderContext);v.theme=t;v.effects=false;v.config=RemoteConfig(stick=true);place(v,450,900);v.captureTime=1000
      val remote=v.remoteLayout
      val l=remote
      checkPixels(v,listOf(Probe("face.south",RectF(l.a.x-l.aRadius,l.a.y-l.aRadius,l.a.x+l.aRadius,l.a.y+l.aRadius),1),Probe("face.east",RectF(l.b.x-l.bRadius,l.b.y-l.bRadius,l.b.x+l.bRadius,l.b.y+l.bRadius),2),Probe("remote stick",RectF(l.rest.x-l.stickRadius*.65f,l.rest.y-l.stickRadius*.65f,l.rest.x+l.stickRadius*.65f,l.rest.y+l.stickRadius*.65f),-2)),t.remotePalette,"remote-$tag")
    }
  }
  private fun effectIsolation()=main {
    var pairs=0
    for(body in listOf("snow","crystal","carbon"))for(mode in listOf("pad","wheel","flight","remote")) {
      fun view(effect:String):Pair<View,List<Pair<Int,Int>>> {
        val look=ControllerLook(body,"snow","paper",effect)
        if(mode=="pad") {val p=pad(look);p.animation=true;p.showPressed(listOf(0,4,12));val k=p.drawnRect.width()/p.layout.width
          val points=p.layout.facePositions.mapNotNull {it?.let{(it.x*k).toInt() to (it.y*k).toInt()}}+listOf((p.layout.dpad.x*k).toInt() to (p.layout.dpad.y*k).toInt())
          return p to points}
        val v:DrawnSurface=when(mode){"wheel"->WheelSurface(renderContext);"flight"->FlightSurface(renderContext);else->RemoteSurface(renderContext)}
        v.theme=look.theme;v.effects=true;place(v,if(mode=="remote")450 else 1000,if(mode=="remote")900 else 460);v.captureTime=1600
        val provider=v.accessibilityNodeProvider
        val points=(1..99).mapNotNull {id->provider.createAccessibilityNodeInfo(id)?.let {node->val r=Rect();node.getBoundsInParent(r);r.centerX() to r.centerY()}}
        return v to points
      }
      val (plain,points)=view("none");val reference=image(plain)
      try {for(effect in ControllerLook.effectIDs.drop(1)) {
        val (v,_)=view(effect);val actual=image(v)
        try {for((x,y)in points)for(dy in -1..1)for(dx in -1..1)if(x+dx in 0 until actual.width && y+dy in 0 until actual.height)
          check(actual.getPixel(x+dx,y+dy)==reference.getPixel(x+dx,y+dy)){"Effect $effect changed $mode/$body control $x,$y"}
        }finally{actual.recycle()};pairs++
      }}finally{reference.recycle()}
    }
    File(folder,"effect-isolation.json").writeText(JSONObject().put("passed",true).put("pairs",pairs).toString(2))
  }
  private fun storage()=main {
    val prefs=targetContext.getSharedPreferences("mix-match-test",0);prefs.edit().clear().commit();val store=LookStore(prefs)
    val mix=ControllerLook("sand","cobalt","paper","sheen")
    check(store.committed==ControllerLook.matched("classic"));store.commit(mix);check(LookStore(prefs).committed==mix)
    for(i in 1..6)check(store.save(mix,"Look $i"));check(!store.save(mix,"Seven"));check(store.save(mix,"Replacement","saved-2"))
    check(store.saved.size==6 && store.saved[1].name=="Replacement" && store.saved[0].name=="Look 1")
    check(!store.save(mix," "));check(!store.save(mix,"No","saved-7"));prefs.edit().clear().commit()
    val own=ControllerLook("#ffffff","#ffffff,#ffffff,#ffffff,#ffffff","paper","none").theme
    check(own.buttonRims.all {it!=null} && own.dpadRim!=null && own.stickRim!=null)
    check(own.dpad==Color.WHITE && own.stick==Color.WHITE)
    for(s in ControllerLook.screens)check(LookContrast.ratio(Colors.hex(s.glass),Colors.hex(s.ink))>=7)
  }
  private fun pictures()=main {
    val mix=ControllerLook("sand","cobalt","paper","aurora")
    for(layout in listOf("classic","full-inner","full-top","full-off","stick","two-buttons","console")+listOf("dpad","stick").flatMap {move->(1..4).map {"compact-$move-$it"}})image(pad(mix,layout).apply {animation=true;captureTime=1500}).also{save(it,"android-$layout");it.recycle()}
    for(mode in listOf("wheel","flight")){val v:DrawnSurface=if(mode=="wheel")WheelSurface(renderContext)else FlightSurface(renderContext);v.theme=mix.theme;place(v,1000,460);v.captureTime=1500;image(v).also{save(it,"android-$mode");it.recycle()}}
    for(hand in listOf("right","left")){val v=RemoteSurface(renderContext);v.config=RemoteConfig(hand,stick=true);v.theme=mix.theme;place(v,450,900);v.captureTime=1500;image(v).also{save(it,"android-remote-$hand");it.recycle()}}
  }
  private fun activity() {
    val prefs=targetContext.getSharedPreferences("controller.plus.MainActivity",0);prefs.edit().remove("controller-look").remove("controller-looks").putString("controller-skin","sand").putString("controller-mode","gamepad").apply()
    main {ControllerMode.save(targetContext,ControllerMode.GAMEPAD)}
    val a=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("screen","pad").putExtra("free-preview",true).putExtra("effects",false)) as MainActivity
    val analyticsEndpoint=Analytics::class.java.getDeclaredField("endpoint").apply{isAccessible=true}
    val analyticsInstall=Analytics::class.java.getDeclaredField("install").apply{isAccessible=true}
    val oldEndpoint=analyticsEndpoint.get(null);val oldInstall=analyticsInstall.get(null);val wasEnabled=Analytics.enabled
    try {
      waitForIdleSync();main {
        (field(Analytics,"queue") as EventQueue).clear();Analytics.enabled=true
        analyticsEndpoint.set(null,"http://127.0.0.1:49598/events");analyticsInstall.set(null,"00000000000000000000000000000001")
        call(a,"options")
        val menu=a.menuWith("Finish");val names=menu.rows.map{it.title}
        val at=names.indexOf("Finish");check(names.subList(at,at+9)==listOf("Finish","Body","Buttons","Screen","Effect","Colours","Surface","Surprise me","Save this look"))
        menu.cursor=at+4;(field(a,"pad") as ControllerPad).screen.invalidate()
        image(a.window.decorView).also{save(it,"android-look-rows");it.recycle()};menu.cursor=at+1
        val rows=callSettings(a);val report=ControllerSetting.reports(rows);File(folder,"android-settings.json").writeText(JSONObject().put("settings",report).toString(2))
        rows.first{it.id=="finish"}.preview("neon")
        check(callSettings(a).first{it.id=="finish"}.report()!!.getString("value")=="sand")
        rows.first{it.id=="finish"}.preview("sand")
        rows.first{it.id=="look-buttons"}.preview("cobalt")
        check((field(a,"pad") as ControllerPad).look.finish=="mix");check(LookStore(prefs).committed==ControllerLook.matched("sand"))
        image(a.window.decorView).also{save(it,"android-free-preview");it.recycle()}
      }
      // In the phone's menu the mix stays, unsaved, past the old four-second limit, with no notice.
      SystemClock.sleep(4250);waitForIdleSync();main {
        val pad=field(a,"pad") as ControllerPad;val held=ControllerLook.matched("sand").changed("look-buttons","cobalt")
        check(pad.look==held){"Held mix lost: ${pad.look}"};check(pad.screen.message?.contains("PART OF PRO")!=true)
        check(LookStore(prefs).committed==ControllerLook.matched("sand"))
        // Back leads from the Look list to the menu, still wearing it; there it closes the menu and
        // asks once, on the Get Pro page, showing that exact mix.
        (field(a,"settingsMenu") as LCDMenu).back!!.invoke()
        check((field(a,"settingsMenu") as LCDMenu).let{it.isMain&&it.rows[it.cursor].key=="Look"});check(pad.look==held)
        (field(a,"settingsMenu") as LCDMenu).back!!.invoke()
        check(field(a,"settingsMenu")==null);check(field(a,"proView") is ProView);check(pad.look==held)
        check(field(a,"proSource")==null)
      }
      SystemClock.sleep(350);waitForIdleSync();main{
        image(a.window.decorView).also{save(it,"android-mix-pro-page");it.recycle()}
        val pad=field(a,"pad") as ControllerPad;val page=field(a,"proView") as ProView
        // Dismissed without Pro: the kept look comes back; a repeated close changes nothing.
        page.onClose();page.onClose()
        check(field(a,"proView")==null);check(pad.look==ControllerLook.matched("sand"));check(LookStore(prefs).committed==ControllerLook.matched("sand"))
        // An ordinary open and close afterwards asks nothing.
        call(a,"options");(field(a,"settingsMenu") as LCDMenu).back!!.invoke();check(field(a,"proView")==null)
        // A forced way out (here the plain close a scan or disconnect uses) drops a held mix quietly.
        call(a,"options");callSettings(a).first{it.id=="look-buttons"}.preview("cobalt");check(pad.look.finish=="mix")
        call(a,"closeSettings");check(field(a,"proView")==null);check(pad.look==ControllerLook.matched("sand"))
        // Outside the menu a remote's mix is still the four-second preview.
        call(a,"applyControllerSettings",JSONObject().put("look-buttons","cobalt"));check(pad.look.finish=="mix")
      }
      SystemClock.sleep(4250);waitForIdleSync();main {
        val pad=field(a,"pad") as ControllerPad
        check(pad.look==ControllerLook.matched("sand")){"Remote preview not restored ${pad.look}"}
        check(pad.screen.message?.contains("PART OF PRO")==true)
        image(a.window.decorView).also{save(it,"android-free-pro-message");it.recycle()}
        a.intent.putExtra("free-preview",false)
        val mix=ControllerLook("sand","cobalt","paper","sheen")
        call(a,"applyControllerSettings",JSONObject().put("look-body",mix.body).put("look-buttons",mix.buttons).put("look-screen",mix.screen).put("look-effect",mix.effect))
        check((field(a,"pad") as ControllerPad).look==mix)
        callSettings(a).first{it.id=="look-save"}.preview("save")
        val panel=field(a,"controllerPanel") as ControllerPanel;panel.lcd.text="sunset"
        (field(panel,"actions") as List<ControllerKey>).first{it.text.toString().equals("Save",true)}.performClick()
        check(LookStore(a.getPreferences(0)).saved.single().name=="sunset")
        callSettings(a).first{it.id=="finish"}.preview("classic")
        call(a,"settingRows")
        callSettings(a).first{it.id=="finish"}.preview("saved-1")
        check((field(a,"pad") as ControllerPad).look==mix)
        val chooser=FinishCatalog.menu({"mix"},{},saved=LookStore(a.getPreferences(0)).saved,back={})
        check(chooser.rows.first().section=="My looks");(field(a,"pad") as ControllerPad).screen.menu=chooser
        image(a.window.decorView).also{save(it,"android-my-looks");it.recycle()}
        callSettings(a).first{it.id=="look-surprise"}.preview("random")
        val events=(field(Analytics,"queue") as EventQueue).next().events.map(::JSONObject)
        for(name in listOf("look_mix_preview","look_mix_set","look_surprise","look_saved"))check(events.any{it.optString("n")==name}){name}
        check(events.any{it.optString("n")=="paywall_view" && it.optJSONObject("p")?.optString("source")=="mix"})
        for(event in events.filter{it.optString("n") in listOf("look_mix_preview","look_mix_set","look_saved")})check(event.getJSONObject("p").keys().asSequence().toSet()==setOf("body","buttons","screen","effect"))
        val captured=JSONArray(events.filter{it.optString("n").startsWith("look_")||it.optString("n")=="paywall_view"}).toString(2)
        check(!captured.contains("sunset"));File(folder,"android-tracking.json").writeText(captured)
      }
    }finally{main{analyticsEndpoint.set(null,oldEndpoint);analyticsInstall.set(null,oldInstall);(field(Analytics,"queue") as EventQueue).clear();Analytics.enabled=false;Analytics.enabled=wasEnabled;prefs.edit().remove("controller-look").remove("controller-looks").putString("controller-skin","classic").commit();ControllerMode.save(targetContext,ControllerMode.GAMEPAD);a.finish()}}
  }
  private fun callSettings(a:MainActivity):List<ControllerSetting> = MainActivity::class.java.getDeclaredMethod("controllerSettings").apply{isAccessible=true}.invoke(a) as List<ControllerSetting>
  override fun onStart() {
    val result=Bundle();var code=Activity.RESULT_CANCELED
    try {
      renderContext=targetContext.createConfigurationContext(Configuration(targetContext.resources.configuration).apply{densityDpi=160;fontScale=1f})
      folder=File(targetContext.filesDir,"MixMatchEvidence").apply{mkdirs()};main{Fonts.init(renderContext.assets)}
      storage();if(only !in listOf("ui","effects"))matrix();if(only!="matrix")effectIsolation();if(only !in listOf("matrix","effects")){pictures();activity()}
      result.putString("stream","PASS: $frames native renders, $controls controls. Selection: ${only.ifEmpty {"full"}}. Storage, screens, effect isolation, menu, four-second preview and saved recall.")
      result.putBoolean("passed",true);code=Activity.RESULT_OK
    }catch(e:Throwable){result.putString("stream",e.stackTraceToString());result.putBoolean("passed",false)}
    File(folder,"result.json").writeText(JSONObject().put("passed",code==Activity.RESULT_OK).put("frames",frames).put("controls",controls).toString(2));finish(code,result)
  }
}
