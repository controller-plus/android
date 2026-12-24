package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.graphics.*
import android.os.Bundle
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.*

/** Native Canvas evidence for the browser face contract; injected data, no external service. */
class RemoteV4Instrumentation:Instrumentation() {
  private var baseline=false
  private val checks=JSONArray();private val failures=JSONArray();private val captures=JSONArray();private val measurements=JSONArray()
  private val sizes=listOf(390 to 844,844 to 390,320 to 568,932 to 430)
  override fun onCreate(args:Bundle?) {super.onCreate(args);baseline=args?.getString("baseline")=="true";start()}
  private fun <T> main(work:()->T):T {var r:Result<T>?=null;runOnMainSync {r=runCatching(work)};return r!!.getOrThrow()}
  private fun case(name:String,work:()->Unit) {try {work();checks.put(name)}catch(t:Throwable){failures.put(JSONObject().put("case",name).put("error",t.stackTraceToString()))}}
  private fun create(w:Int,h:Int,hand:String)=main {
    RemoteSurface(targetContext).apply {
      effects=false;config=RemoteConfig(hand,labels=listOf("Swing","Feed"));screen.remoteConnected=true
      screen.player="PLAYER · P1";screen.connection="LOCAL · 12 MS";screen.gameLines=listOf("RACKET DEMO","MOTION ON","SWING / FEED")
      light=ControllerPad.Light.CONNECTED;motionEnabled=true;showMotionState("M5")
      val d=resources.displayMetrics.density
      measure(View.MeasureSpec.makeMeasureSpec((w*d).roundToInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((h*d).roundToInt(),View.MeasureSpec.EXACTLY))
      layout(0,0,measuredWidth,measuredHeight)
    }
  }
  private fun stream(v:RemoteSurface)=main {
    for(i in 0..80) {val t=i/20.0;v.sample(RemoteMotion.Result(DoubleArray(2),mapOf("orientation" to doubleArrayOf(0.0,0.0,0.0,1.0),
      "gyro" to doubleArrayOf(sin(t*2),cos(t*3),sin(t*4)),"accel" to doubleArrayOf(.2*sin(t*3),.3*cos(t*2),.4*sin(t*4))),emptyList(),i*50.0))}
  }
  private fun bitmap(v:View)=main {Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888).also {v.draw(Canvas(it))}}
  private fun save(image:Bitmap,file:String) {File(targetContext.filesDir,file).outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle();captures.put(file)}
  private fun rect(r:DesignRect)=JSONArray(listOf(r.left,r.top,r.width(),r.height()))
  private fun refShell(l:RemoteLayout):Path {
    val x=l.left;val y=l.top;val w=l.w;val h=l.h;val corner=if(l.wide)50f else 72f;val bend=corner*7/12
    return Path().apply {
      moveTo(x+44,y+3);lineTo(x+w-44,y+3);quadTo(x+w-3,y+3,x+w-3,y+48);lineTo(x+w-3,y+h*.31f)
      cubicTo(x+w-3,y+h*.43f,x+w-22,y+h*.47f,x+w-19,y+h*.58f);lineTo(x+w-12,y+h*.84f)
      cubicTo(x+w-9,y+h*.96f,x+w-bend,y+h-3,x+w-corner,y+h-3);lineTo(x+corner,y+h-3)
      cubicTo(x+bend,y+h-3,x+9,y+h*.96f,x+12,y+h*.84f);lineTo(x+19,y+h*.58f)
      cubicTo(x+22,y+h*.47f,x+3,y+h*.43f,x+3,y+h*.31f);lineTo(x+3,y+48);quadTo(x+3,y+3,x+44,y+3);close()
    }
  }
  private fun masks(v:RemoteSurface,name:String)=main {
    val d=v.resources.displayMetrics.density;val l=v.remoteLayout
    val b=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);val c=Canvas(b);c.scale(d,d)
    val p=Paint(Paint.ANTI_ALIAS_FLAG)
    fun path(path:Path,color:Int){p.color=color;c.drawPath(path,p)}
    path(v.shellPath(),Color.WHITE);path(v.deckPath(),Color.RED)
    path(Kit.rect(l.lcd.rect().apply {inset(-7f,-7f)},14f),Color.GREEN);path(Kit.rect(l.aim.rect(),14f),Color.BLUE)
    for(r in listOf(l.centerKey,l.pageKey,l.motionKey,l.menuKey))path(Kit.rect(r.rect(),22f),Color.YELLOW)
    for((pt,r)in listOf(l.a to l.aRadius,l.b to l.bRadius))path(Kit.circle(pt.x,pt.y,r+10*l.scale),Color.MAGENTA)
    save(b,"remote-v4-mask-$name.png")
    // Separate layers avoid an antialiased sliver at three-colour intersections
    // being mistaken for a displaced edge in the distance calculation.
    val layers=listOf(
      "shell" to listOf(v.shellPath()),"deck" to listOf(v.deckPath()),
      "status" to listOf(Kit.rect(l.lcd.rect().apply {inset(-7f,-7f)},14f)),
      "motion" to listOf(Kit.rect(l.aim.rect(),14f)),
      "keys" to listOf(l.centerKey,l.pageKey,l.motionKey,l.menuKey).map {Kit.rect(it.rect(),22f)},
      "faces" to listOf(l.a to l.aRadius,l.b to l.bRadius).map {(pt,r)->Kit.circle(pt.x,pt.y,r+10*l.scale)})
    for((part,shapes)in layers) {
      val layer=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);val canvas=Canvas(layer);canvas.scale(d,d)
      p.color=Color.WHITE;for(shape in shapes)canvas.drawPath(shape,p)
      save(layer,"remote-v4-mask-$name-$part.png")
    }
  }
  private fun geometry(v:RemoteSurface,name:String) {
    case("Browser shell path $name") {main {val diff=Path();check(diff.op(v.shellPath(),refShell(v.remoteLayout),Path.Op.XOR));check(diff.isEmpty){"Shell differs from browser path"}}}
    case("Browser shell/deck/rail containment $name") {main {
      val l=v.remoteLayout
      val paintedShell=Path()
      Paint().apply {style=Paint.Style.FILL_AND_STROKE;strokeWidth=6f}.getFillPath(v.shellPath(),paintedShell)
      for(panel in listOf(Kit.rect(l.lcd.rect().apply {inset(-7f,-7f)},14f),Kit.rect(l.aim.rect(),14f),v.deckPath())) {
        val diff=Path();check(diff.op(panel,paintedShell,Path.Op.DIFFERENCE));check(diff.isEmpty){"Panel leaves painted shell"}
      }
      for((pt,r)in l.wells) {val diff=Path();check(diff.op(Kit.circle(pt.x,pt.y,r+16),v.deckPath(),Path.Op.DIFFERENCE));check(diff.isEmpty){"Deck clearance below 16"}}
    }}
    masks(v,name)
  }
  private fun materials(v:RemoteSurface,name:String) {
    case("Browser face gradients and collar $name") {
      val b=bitmap(v);val l=v.remoteLayout;val d=v.resources.displayMetrics.density
      fun pixel(x:Float,y:Float)=b.getPixel((x*d).roundToInt(),(y*d).roundToInt())
      fun near(actual:Int,want:Int) {
        check(abs(Color.red(actual)-Color.red(want))<=3&&abs(Color.green(actual)-Color.green(want))<=3&&abs(Color.blue(actual)-Color.blue(want))<=3) {"Material ${Integer.toHexString(actual)} differs from ${Integer.toHexString(want)}"}
      }
      near(pixel(l.a.x,l.a.y-l.aRadius/2),Color.rgb(180,75,109))
      near(pixel(l.b.x,l.b.y-l.bRadius/2),Color.rgb(106,137,189))
      near(pixel(l.a.x+l.aRadius+4*l.scale,l.a.y),Color.rgb(86,81,90))
      near(pixel(l.a.x+l.aRadius+9*l.scale,l.a.y),Color.rgb(130,123,128))
      b.recycle()
    }
    case("Soft scan lines on both glasses $name") {
      for(glass in listOf(v.screen,v.motionGlass)) {
        val b=bitmap(glass);val d=glass.resources.displayMetrics.density
        val x=b.width-(15*d).roundToInt();val y=b.height-(20*d).roundToInt()
        val values=(0 until (3*d).roundToInt()).map {Color.red(b.getPixel(x,y+it))}
        check(values.max()-values.min()<=4) {"Scan line contrast is stronger than the browser's 5/255 overlay: $values"}
        b.recycle()
      }
    }
    case("Browser rear camera palette $name") {
      val q=doubleArrayOf(0.0,1.0,0.0,0.0)
      main {v.selectPage(RemoteTelemetry.Page.POSE);v.sample(RemoteMotion.Result(DoubleArray(2),mapOf("orientation" to q,"gyro" to DoubleArray(3),"accel" to DoubleArray(3)),emptyList(),0.0))}
      val g=v.motionGlass;val b=bitmap(g);val d=g.resources.displayMetrics.density;val w=g.width/d;val h=g.height/d
      val size=min((w-36)/2.7f,(h-44)/2.9f);val at=RemotePhoneGeometry.project(q,doubleArrayOf(-.215,.61,-.079))
      val pixel=b.getPixel(((w/2+at[0]*size)*d).roundToInt(),((22+1.35*size+at[1]*size)*d).roundToInt())
      check(abs(Color.red(pixel)-32)<=3&&abs(Color.green(pixel)-51)<=3&&abs(Color.blue(pixel)-35)<=3) {"Rear camera differs from browser ink"}
      save(b,"remote-v4-camera-$name.png");main {v.sample(null)}
    }
  }
  private fun pageOrder() {
    case("Phone drawing is unchanged after visiting a graph") {
      val v=create(390,844,"right");stream(v)
      val before=bitmap(v.motionGlass)
      main {v.selectPage(RemoteTelemetry.Page.RATE)};bitmap(v.motionGlass).recycle()
      main {v.selectPage(RemoteTelemetry.Page.POSE)};val after=bitmap(v.motionGlass)
      check(before.sameAs(after)) {"Graph paint state leaked into the phone page"}
      before.recycle();after.recycle()
    }
  }
  private fun stateCheck(v:RemoteSurface,name:String,state:String,page:RemoteTelemetry.Page) {
    case("Text and inactive layout $name") {main {
      val g=v.motionGlass;val d=g.resources.displayMetrics.density;val w=g.width/d;val h=g.height/d;val ink=g.drawnInk
      check(v.screen.drawnInk.map {it.text}.containsAll(listOf("PLAYER · P1","LOCAL · 12 MS","RACKET DEMO","MOTION ON","SWING / FEED"))) {"LCD rows changed"}
      if(state!="live") {
        val lines=g.offText.lines();val recovery=ink.filter {it.text in lines}
        check(recovery.size==lines.size){"Missing recovery line"}
        val drag=recovery.first {it.text=="Drag here to aim."}
        check(abs(drag.bounds.width()-107.5f)<1f) {"Recovery uses rounded font advances instead of the browser's fractional advances"}
        if(page==RemoteTelemetry.Page.POSE)check(recovery.all {it.bounds.top>=h-46}) {"PHONE recovery is not together at lower left"}
        else {
          val dashes=ink.filter {it.text=="--"};check(dashes.size==3)
          check(recovery.first().bounds.top-dashes.maxOf {it.bounds.bottom} in 4f..22f) {"Graph recovery is not directly below live-position readings"}
        }
      }
      for(item in ink)check(item.bounds.left>=0&&item.bounds.right<=w&&item.bounds.top>=0&&item.bounds.bottom<=h){"Clipped ${item.text}: ${item.bounds}, $w x $h"}
    }}
    if(state=="off")case("Boxed aim reticle only on PHONE $name") {
      val g=v.motionGlass;val b=bitmap(g);val d=g.resources.displayMetrics.density
      val x=((b.width/d/2-11.5f)*d).roundToInt();val y=((b.height/d/2-11.5f)*d).roundToInt()
      val pixel=b.getPixel(x.coerceIn(0,b.width-1),y.coerceIn(0,b.height-1));b.recycle()
      val dark=Color.red(pixel)<100
      check(dark==(page==RemoteTelemetry.Page.POSE)) {"Reticle corner mismatch: $pixel"}
    }
  }
  override fun onStart() {
    try {
      main {Fonts.init(targetContext.assets);PressFeedback.get(targetContext).sound=PressFeedback.Sound.OFF}
      pageOrder()
      for((w,h)in sizes)for(hand in listOf("right","left")) {
        val v=create(w,h,hand);val stem="${w}x$h-$hand";geometry(v,stem);materials(v,stem)
        for(state in listOf("live","off","blocked","stopped")) {
          if(state=="live")stream(v)else main {v.sample(null);v.showMotionState(when(state){"off"->"M5";"blocked"->"M2";else->"M4"})}
          for(page in RemoteTelemetry.Page.entries) {
            main {v.selectPage(page)};val name="$stem-$state-${page.name.lowercase()}"
            save(bitmap(v),"remote-v4-$name.png");stateCheck(v,name,state,page)
            main {
              val l=v.remoteLayout;val g=v.motionGlass;val d=g.resources.displayMetrics.density
              measurements.put(JSONObject().put("name",name).put("density",d).put("shell",JSONArray(listOf(l.left,l.top,l.w,l.h)))
                .put("status",rect(l.lcd)).put("aim",rect(l.aim)).put("deck",rect(l.deck)).put("deckRadius",l.deckRadius)
                .put("keys",JSONArray(listOf(l.centerKey,l.pageKey,l.motionKey,l.menuKey).map(::rect)))
                .put("controls",JSONArray(listOf(JSONArray(listOf(l.a.x,l.a.y,l.aRadius)),JSONArray(listOf(l.b.x,l.b.y,l.bRadius)))))
                .put("motionOrigin",JSONArray(listOf(g.left/d,g.top/d))).put("motionSize",JSONArray(listOf(g.width/d,g.height/d)))
                .put("ink",JSONArray(g.drawnInk.map {JSONObject().put("text",it.text).put("size",it.size).put("bounds",JSONArray(listOf(it.bounds.left,it.bounds.top,it.bounds.right,it.bounds.bottom)))})))
            }
          }
        }
        main {v.sample(null);v.selectPage(RemoteTelemetry.Page.POSE);v.motionGlass.pointer=doubleArrayOf(.5,-.5)}
        save(bitmap(v),"remote-v4-$stem-drag.png")
      }
    }catch(t:Throwable){failures.put(JSONObject().put("case","runner").put("error",t.stackTraceToString()))}
    val r=JSONObject().put("passed",failures.length()==0).put("baseline",baseline).put("checks",checks).put("failures",failures).put("captures",captures).put("measurements",measurements)
    File(targetContext.filesDir,"remote-v4-results.json").writeText(r.toString(2))
    val out=Bundle();out.putString("stream","\n${checks.length()} passed, ${failures.length()} failed\n$failures\n");finish(if(failures.length()==0)Activity.RESULT_OK else Activity.RESULT_CANCELED,out)
  }
}
