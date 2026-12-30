package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.*

/** Local native drawing, rotated input and received-feedback checks. No host or network. */
class PlaytestInstrumentation : Instrumentation() {
  private val checks=JSONArray();private val failures=JSONArray()
  private lateinit var folder:File
  private lateinit var demos:JSONObject
  private fun <T> main(work:()->T):T {
    if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())return work()
    var r:Result<T>?=null;runOnMainSync {r=runCatching(work)};return r!!.getOrThrow()
  }
  private fun case(name:String,work:()->Unit) {try{work();checks.put(name)}catch(t:Throwable){failures.put(JSONObject().put("case",name).put("error",t.stackTraceToString()))}}
  private fun field(owner:Any,name:String)=owner.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(owner)
  private fun save(view:View,name:String):Bitmap=main {
    Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also {b->
      view.draw(Canvas(b));File(folder,"$name.png").outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
  }
  private fun size(view:View,w:Int,h:Int)=main {
    val d=view.resources.displayMetrics.density
    view.measure(View.MeasureSpec.makeMeasureSpec((w*d).roundToInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((h*d).roundToInt(),View.MeasureSpec.EXACTLY))
    view.layout(0,0,view.measuredWidth,view.measuredHeight)
  }
  private fun create(name:String,w:Int,h:Int)=main {
    GameSurfaceView(targetContext).apply {
      captureInsets=true;captureElapsed=1100;language="en"
      show(demos.getJSONObject(name).getJSONObject("view"));size(this,w,h)
    }
  }
  private fun touch(v:GameSurfaceView,action:Int,p:P)=main {
    val now=SystemClock.uptimeMillis()
    MotionEvent.obtain(now,now,action,p.x,p.y,0).also {v.onTouchEvent(it);it.recycle()}
  }
  private fun tap(v:GameSurfaceView,id:String) {
    val p=main{v.targetCenter(id)!!.let {P(it[0],it[1])}}
    touch(v,MotionEvent.ACTION_DOWN,p);touch(v,MotionEvent.ACTION_UP,p)
  }
  private fun checkKeys(v:GameSurfaceView)=main {
    val density=v.resources.displayMetrics.density
    val fit=field(v,"fit") as ScreenFit
    val layout=v.layout!!
    check(fit.width>fit.height){"A game surface used portrait layout: $fit"}
    for(part in layout.parts.filter {it.node.optString("type")=="canvas"&&it.node.optBoolean("enabled",true)}) {
      val sides=layout.parts.filter {it.node.optString("type")=="keys"&&it.rect.y<=part.rect.cy&&it.rect.y+it.rect.h>=part.rect.cy&&
        (it.rect.x+it.rect.w<=part.rect.x+.01f||it.rect.x>=part.rect.x+part.rect.w-.01f)}
      val availableWidth=layout.content.w-sides.sumOf {it.rect.w.toDouble()}.toFloat()-14*sides.size
      // The paper's frame is 9 units wide on each side.
      val minimumHeight=min(layout.content.h*.6f,(availableWidth-18)/part.node.f("aspect",1.5f))
      check(part.rect.h>=minimumHeight-.01f){"Drawing canvas does not fill the main control area: ${part.rect}"}
    }
    for(part in layout.parts.filter {it.node.optString("type")=="keys"}) {
      for(key in GameSurfaceModel.keyGrid(part.node,part.rect,layout.minimumKey)) {
        check(min(key.rect.w,key.rect.h)*fit.scale/density>=43.99f){"Small key ${key.key} ${key.rect}"}
      }
    }
    val provider=v.accessibilityNodeProvider
    val root=provider.createAccessibilityNodeInfo(View.NO_ID)!!
    val nodes = (1..(field(v,"targets") as List<*>).size).mapNotNull { provider.createAccessibilityNodeInfo(it) }
    check(nodes.size == root.childCount) { "Every advertised accessibility target must be inspected" }
    for(node in nodes) {val r=Rect();node.getBoundsInParent(r)
      check(r.left>=0&&r.top>=0&&r.right<=v.width&&r.bottom<=v.height){"Accessibility target outside view: $r"}
      val resource=node.viewIdResourceName.orEmpty()
      if(resource.contains("/char:") || resource.endsWith("/enter"))check(min(r.width(),r.height())/density>=43.99f){"Small keyboard target $resource $r"}
    }
  }
  private fun surfaceCases() {
    val names=listOf("artist","guess","guess-tr-letters","vampire","vault","vault-sync","quiz","deck","trackpad","legacy-artist","legacy-guess","legacy-role","legacy-keypad")
    for((w,h)in listOf(390 to 844,844 to 390,320 to 568,932 to 430))for(name in names)case("$name at $w x $h") {
      val v=create(name,w,h)
      try {
        checkKeys(v)
        val image=save(v,"surface-$name-${w}x$h")
        if(h>w) {
          val landscape=create(name,h,w)
          val other=save(landscape,"surface-$name-${h}x$w")
          val upright=Bitmap.createBitmap(image,0,0,image.width,image.height,Matrix().apply{postRotate(-90f)},false)
          check(upright.sameAs(other)){"Portrait rendering differs from the same landscape controller"}
          upright.recycle();other.recycle();main{landscape.cancelTouches()}
        }
        image.recycle()
        val sent=mutableListOf<Pair<String,JSONObject>>()
        main{v.onEvent={event,payload->sent.add(event to payload as JSONObject)}}
        when(name) {
          "artist"->{
            tap(v,"ink-1");tap(v,"width-8")
            val points=main {
              val fit=field(v,"fit") as ScreenFit;val paper=v.layout!!.parts.single {it.node.optString("type")=="canvas"}.rect
              val vp=SurfaceViewport(v.width,v.height)
              listOf(P(.2f,.3f),P(.8f,.7f)).map {vp.screen(P((paper.x+it.x*paper.w)*fit.scale,(paper.y+it.y*paper.h)*fit.scale))}
            }
            touch(v,MotionEvent.ACTION_DOWN,points[0]);touch(v,MotionEvent.ACTION_MOVE,points[1]);touch(v,MotionEvent.ACTION_UP,points[1])
            val stroke=main{v.strokes.last()}
            check(stroke.color=="#e7604e"&&stroke.width==8f)
            check(abs(stroke.points.first().x-.2f)<.002&&abs(stroke.points.first().y-.3f)<.002)
            check(abs(stroke.points.last().x-.8f)<.002&&abs(stroke.points.last().y-.7f)<.002)
            check(sent.any {it.first=="stroke"})
            tap(v,"undo");check(main{v.strokes.isEmpty()})
          }
          "vampire"->{tap(v,"p-b");tap(v,"commit");check(sent.single {it.first=="accuse"}.second.optString("target")=="b")}
          "vault"->{tap(v,"d7");check(sent.single {it.first=="dial"}.second.optInt("value")==7)}
          "guess"->{tap(v,"char:a");tap(v,"enter:");check(sent.single {it.first=="guess"}.second.optString("text").equals("a",true))}
          "vault-sync"->{val held=mutableListOf<Boolean>();main{v.onButton={_,down->held.add(down)}};tap(v,"hold");check(held==listOf(true,false))}
          "deck"->{tap(v,"k8");check(sent.single {it.first=="deck-key"}.second.optString("key")=="k8")}
        }
      } finally {main{v.cancelTouches()}}
    }
  }
  private fun remoteCases() {
    for((w,h)in listOf(390 to 844,844 to 390,320 to 568,932 to 430))for(hand in listOf("right","left"))case("Remote $w x $h $hand") {
      val v=main {
        RemoteSurface(targetContext).apply {
          effects=false;config=RemoteConfig(hand,labels=listOf("Swing","Feed"));motionEnabled=true
          screen.remoteConnected=true;screen.player="PLAYER · P1";screen.connection="LOCAL · 12 MS"
          screen.gameLines=listOf("RACKET DEMO","MOTION ON","SWING / FEED")
          light=ControllerPad.Light.CONNECTED;showMotionState("M5");size(this,w,h)
          sample(RemoteMotion.Result(DoubleArray(2),mapOf("orientation" to doubleArrayOf(0.0,0.0,0.0,1.0),"gyro" to DoubleArray(3),"accel" to DoubleArray(3)),emptyList(),0.0))
        }
      }
      val l=v.remoteLayout
      check(l.aRadius>l.bRadius*1.5f&&l.a.y>=l.b.y)
      check(if(hand=="right")l.a.x>l.b.x else l.a.x<l.b.x)
      save(v,"remote-${w}x$h-$hand").recycle()
    }
  }
  private fun feedbackCases() {
    case("Feedback migration and cue delivery") {main {
      val prefs=targetContext.getSharedPreferences("feedback",Context.MODE_PRIVATE)
      prefs.edit().putBoolean("sound",false).putBoolean("vibration",false).remove("game-feedback-defaults-v1").commit()
      val player=FeedbackPlayer(targetContext)
      try {
        check(player.sound&&player.vibration)
        player.sound=false;player.vibration=false
        val relaunched=FeedbackPlayer(targetContext)
        try{check(!relaunched.sound&&!relaunched.vibration)}finally{relaunched.close()}
        val notices=mutableListOf<String>();player.notice={notices.add(it)}
        val results=mutableListOf<JSONObject>();player.result={results.add(it)}
        player.play(JSONObject().put("id","fire").put("mode","rumble").put("low",.9).put("high",.5).put("durationMs",240))
        check(notices.single().contains("RUMBLE IS OFF"));check(results.single().optString("status")=="unavailable")
        player.play(JSONObject().put("mode","rumble").put("low",1).put("high",0).put("durationMs",240));check(notices.size==1)
        player.play(JSONObject().put("mode","cue").put("cue","ui.tap"));check(notices.size==2&&notices.last().contains("SOUND IS OFF"))
        player.vibration=true
        player.play(JSONObject().put("id","impact").put("mode","rumble").put("low",1).put("high",.8).put("durationMs",320))
        check(results.last().optString("id")=="impact"&&results.last().optString("status") in listOf("played","unavailable"))
      } finally{player.close()}
    }}
    case("Received views and old cues warn on the active native LCD") {
      val activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("screen","surface").putExtra("demo","artist").putExtra("effects",false)) as MainActivity
      try {
        main{activity.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}
        val until=SystemClock.uptimeMillis()+8000
        while(SystemClock.uptimeMillis()<until && !main{(field(activity,"gameSurface") as GameSurfaceView).let{it.height>it.width&&it.width>0}})SystemClock.sleep(80)
        waitForIdleSync()
        main {
          val surface=field(activity,"gameSurface") as GameSurfaceView
          check(surface.height>surface.width);checkKeys(surface)
          save(surface,"activity-portrait-locked-artist").recycle()
          val player=field(activity,"feedbackPlayer") as FeedbackPlayer;player.sound=false;player.vibration=false
          val remote=JSONObject().put("kind","remote").put("title","Racket").put("modes",JSONArray(listOf("remote")))
            .put("buttons",JSONArray().put(JSONObject().put("id","face.south").put("label","Swing")).put(JSONObject().put("id","face.east").put("label","Feed")))
            .put("feedback",JSONArray(listOf("rumble","sound")))
          MainActivity::class.java.getDeclaredMethod("render",JSONObject::class.java).apply{isAccessible=true}.invoke(activity,remote)
          val root=field(activity,"root") as Stage
          check(root.welcomeText.contains("RUMBLE IS OFF\nSOUND IS OFF"))
        }
        waitForIdleSync()
        main {
          val root=field(activity,"root") as Stage
          save(root,"activity-remote-feedback-off").recycle();root.clearNotice()
          val view=JSONObject(demos.getJSONObject("artist").getJSONObject("view").toString()).put("title","Ink Heist").put("feedback",JSONArray(listOf("sound")))
          val render=MainActivity::class.java.getDeclaredMethod("render",JSONObject::class.java).apply{isAccessible=true}
          render.invoke(activity,view)
          check((field(activity,"gameSurface") as GameSurfaceView).message?.contains("SOUND IS OFF")==true)
          root.clearNotice();render.invoke(activity,view)
          check((field(activity,"gameSurface") as GameSurfaceView).message==null)
        }
      } finally{main{activity.finish()}}
    }
  }
  override fun onCreate(args:Bundle?) {super.onCreate(args);start()}
  override fun onStart() {
    folder=File(targetContext.filesDir,"pt-android").apply{mkdirs()}
    try {
      main {
        Fonts.init(targetContext.assets)
        PressFeedback.get(targetContext).apply{sound=PressFeedback.Sound.OFF;haptics=0}
        demos=JSONObject(targetContext.assets.open("surfaces/demos.json").bufferedReader().use{it.readText()})
        val legacy=listOf(
          "legacy-artist" to JSONObject().put("kind","drawing").put("phase","play").put("artist",true).put("prompt","Umbrella"),
          "legacy-guess" to JSONObject().put("kind","drawing").put("phase","play").put("artist",false),
          "legacy-role" to JSONObject().put("kind","secret-role").put("phase","play").put("role","Villager")
            .put("choices",JSONArray(listOf("Ana","Ben","Cleo","Dev").mapIndexed {i,name->JSONObject().put("id","p$i").put("label",name).put("event","accuse")})),
          "legacy-keypad" to JSONObject().put("kind","keypad").put("phase","play").put("fragment",JSONObject().put("order",JSONArray(listOf("MOON","STAR"))))
        )
        for((name,view)in legacy)demos.put(name,JSONObject().put("view",LegacySurface.adapt(view)!!))
      }
      surfaceCases();remoteCases();feedbackCases()
    } catch(t:Throwable){failures.put(JSONObject().put("case","runner").put("error",t.stackTraceToString()))}
    File(folder,"native-results.json").writeText(JSONObject().put("passed",failures.length()==0).put("checks",checks).put("failures",failures).toString(2))
    val result=Bundle();result.putString("stream","\n${checks.length()} native checks passed, ${failures.length()} failed\n$failures\n")
    finish(if(failures.length()==0)Activity.RESULT_OK else Activity.RESULT_CANCELED,result)
  }
}
