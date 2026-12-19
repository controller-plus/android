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

/** Draw the production views on one disposable emulator; sensor data is repeatable. */
class RemoteFixesInstrumentation:Instrumentation() {
  private val checks=JSONArray();private val failures=JSONArray();private val captures=JSONArray()
  private var tag="final"
  private val held=doubleArrayOf(sqrt(.5),0.0,0.0,sqrt(.5))
  override fun onCreate(args:Bundle?) {super.onCreate(args);tag=args?.getString("tag")?:"final";start()}
  private fun <T> main(work:()->T):T {var r:Result<T>?=null;runOnMainSync {r=runCatching(work)};return r!!.getOrThrow()}
  private fun case(name:String,work:()->Unit) {try {work();checks.put(name)}catch(t:Throwable){failures.put(JSONObject().put("case",name).put("error",t.stackTraceToString()))}}
  private fun size(v:View,w:Int,h:Int) {val d=v.resources.displayMetrics.density;v.measure(View.MeasureSpec.makeMeasureSpec((w*d).roundToInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((h*d).roundToInt(),View.MeasureSpec.EXACTLY));v.layout(0,0,v.measuredWidth,v.measuredHeight)}
  private fun draw(v:View)=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888).also {v.draw(Canvas(it))}
  private fun save(v:View,name:String) {val b=draw(v);File(targetContext.filesDir,"$tag-$name.png").outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle();captures.put("$tag-$name.png")}
  private fun output(q:DoubleArray=held,t:Double=0.0)=RemoteMotion.Result(DoubleArray(2),mapOf("orientation" to q,"gyro" to DoubleArray(3),"accel" to DoubleArray(3)),emptyList(),t)
  private fun remote(w:Int=390,h:Int=844)=RemoteSurface(targetContext).apply {effects=false;screen.player="PLAYER · P1";screen.connection="LOCAL · 12 MS";size(this,w,h)}
  private fun axis(i:Int,degrees:Double)=DoubleArray(4).apply {this[i]=sin(degrees*PI/360);this[3]=cos(degrees*PI/360)}
  private fun poses():List<DoubleArray> {
    var seed=0x9E3779B97F4A7C15UL
    fun next():Double {seed=seed*6364136223846793005UL+1442695040888963407UL;return (seed shr 11).toDouble()/9007199254740992.0*2-1}
    val out=mutableListOf<DoubleArray>()
    while(out.size<512){val q=DoubleArray(4){next()};val n=sqrt(q.sumOf {it*it});if(n>.2&&n<=1)out.add(q.map {it/n}.toDoubleArray())}
    return out
  }
  private fun phonePixels()=main {
    val telemetry=RemoteTelemetry();val g=RemoteMotionGlass(targetContext,telemetry);size(g,370,260)
    val d=g.resources.displayMetrics.density;val w=g.width/d;val h=g.height/d;val scale=min((w-36)/2.7f,(h-44)/2.9f)
    var fronts=0;var backs=0;val bad=JSONArray();var badSides=0
    for(q in poses()) {
      telemetry.sample(output(q));val b=draw(g);val facing=RemotePhoneGeometry.project(q,doubleArrayOf(0.0,0.0,1.0))[2]
      if(g.paintedSides.size !in 1..3 || listOf(0 to 5,1 to 3,2 to 4).any {(a,b)->a in g.paintedSides && b in g.paintedSides} || ((5 in g.paintedSides)!=(facing>1e-9)))badSides++
      if(abs(facing)>.3) {
        val lit=listOf(.2,-.2).count {x->val p=RemotePhoneGeometry.project(q,doubleArrayOf(x,-.42,.078));val c=b.getPixel(((w/2+p[0]*scale)*d).roundToInt(),((22+1.35*scale+p[1]*scale)*d).roundToInt());Color.red(c)>205&&Color.green(c)>218}
        if(facing>0)fronts++ else backs++
        if(if(facing>0)lit==0 else lit!=0)bad.put(JSONObject().put("q",JSONArray(q.toList())).put("facing",facing).put("lit",lit))
      }
      b.recycle()
    }
    File(targetContext.filesDir,"$tag-phone-pixels.json").writeText(JSONObject().put("orientations",512).put("fronts",fronts).put("backs",backs).put("failures",bad).put("badSides",badSides).toString(2))
    case("Screen pixels follow the front over 512 orientations") {check(fronts>80&&backs>80);check(bad.length()==0){bad.toString()}}
    case("Only camera-facing box sides are painted") {check(badSides==0){"$badSides orientations painted hidden or opposing sides"}}
  }
  private fun centrePictures()=main {
    for(w in listOf(212,280,370))for(page in RemoteTelemetry.Page.entries)case("CENTERED plate ${w}px ${page.name}") {
      val v=remote();v.sample(output());val g=v.motionGlass;size(g,w,200);v.selectPage(page)
      val b=draw(g);val d=g.resources.displayMetrics.density
      check(g.drawnInk.any {it.text=="CENTERED"}){"No CENTERED text"}
      val r=checkNotNull(g.paintedTag){"No inverted plate"}
      check(r.left>=0&&r.right<=g.width/d&&r.top>=0&&r.bottom<=g.height/d){"Plate leaves glass: $r"}
      val c=b.getPixel(((r.left+2)*d).roundToInt(),((r.top+2)*d).roundToInt());check(Color.red(c)+Color.green(c)+Color.blue(c)<200){"Plate is not solid ink"}
      for(line in g.drawnInk.filter {it.text==page.title||it.text.endsWith("/3")||it.text.startsWith("±")})check(!RectF.intersects(r,line.bounds)){"Plate covers ${line.text}"}
      check(g.drawnInk.none {it.text=="−4s → NOW"});b.recycle()
    }
    val v=remote()
    for(lean in listOf(0,10,25,40,-25)){v.sample(output(RemoteMotion.multiply(axis(0,lean.toDouble()),held)));save(v,"phone-lean-$lean")}
    for(connected in listOf(false,true))case("Both LCDs share centre connected=$connected") {
      v.screen.remoteConnected=connected;v.sample(output())
      for(page in RemoteTelemetry.Page.entries){v.selectPage(page);save(v,"centered-${if(connected)"game"else"no-game"}-page-${page.ordinal+1}");check(v.motionGlass.showsCentred);check(v.screen.drawnInk.any {it.text=="CENTERED"}){"Top LCD does not say CENTERED"}}
    }
    v.selectPage(RemoteTelemetry.Page.POSE);v.sample(output());save(v,"top-lcd-lit")
    for((angle,hint)in listOf(30.0 to "← TURN, OR TAP CENTER",-30.0 to "TURN, OR TAP CENTER →"))case("Turn hint $angle") {
      v.sample(output(RemoteMotion.multiply(axis(2,-angle),held)));save(v,"turn-hint-${if(angle>0)"left"else"right"}")
      check(v.motionGlass.drawnInk.any {it.text==hint}){"Missing $hint"}
    }
    case("Upright hint and unlit top LCD") {
      v.sample(output(doubleArrayOf(0.0,0.0,0.0,1.0)));save(v,"top-lcd-unlit")
      check(v.motionGlass.drawnInk.any {it.text=="HOLD UPRIGHT TO CENTER"});check(!v.screen.centre.centred)
    }
    case("Tapping CENTER while tilted never claims centered") {
      v.onCenter={output(doubleArrayOf(0.0,0.0,0.0,1.0))};v.recenter();draw(v).recycle()
      check(v.motionGlass.drawnInk.none {it.text=="CENTERED"}){"CENTER flashed despite the phone being flat"}
      check(v.motionGlass.drawnInk.any {it.text=="HOLD UPRIGHT TO CENTER"});check(!v.screen.centre.centred)
    }
    case("The swing notice cannot cover CENTERED") {
      val r=remote();r.sample(output());r.gesture(RemoteMotion.Event("swing",mapOf("power" to .5)))
      save(r,"centered-after-swing")
      check(r.motionGlass.drawnInk.any {it.text=="CENTERED"});check(r.motionGlass.drawnInk.none {it.text.startsWith("SWING")})
      r.sample(output(doubleArrayOf(0.0,0.0,0.0,1.0)));draw(r).recycle()
      check(r.motionGlass.drawnInk.any {it.text.startsWith("SWING")});r.reset()
    }
    case("No centre in guide preview or stopped motion") {
      v.isDemonstration=true;v.sample(output());draw(v).recycle();check(!v.motionGlass.showsCentred);check(v.motionGlass.drawnInk.none {it.text=="CENTERED"});check(!v.screen.centre.centred)
      v.isDemonstration=false;v.sample(output());v.sample(null);draw(v).recycle();check(!v.motionGlass.showsCentred);check(v.motionGlass.drawnInk.none {it.text=="CENTERED"});check(!v.screen.centre.centred)
    }
  }
  private fun gold(b:Bitmap):Int {var n=0;for(y in 0 until (b.height*.4).toInt())for(x in 0 until (b.width*.4).toInt()){val c=b.getPixel(x,y);if(Color.red(c)>240&&Color.green(c) in 151..244&&Color.blue(c)<120&&Color.red(c)-Color.blue(c)>130)n++};return n}
  private fun pad(console:Boolean=false)=ControllerPad(targetContext).apply {ignoreSafeInsets=true;animation=false;attract=false;captureTime=0;this.console=console}
  private fun same(a:View,b:View) {val x=draw(a);val y=draw(b);val equal=x.sameAs(y);x.recycle();y.recycle();check(equal){"Reused view differs from a fresh view"}}
  private fun layouts()=main {
    // Since 11 Nov 2026 the upright (Remote) console has Get Pro too, under its screen beside MENU.
    case("Settings Get Pro is on both consoles and moves with the orientation") {
      fun goldAll(b:Bitmap):Int {var n=0;for(y in 0 until b.height)for(x in 0 until b.width){val c=b.getPixel(x,y);if(Color.red(c)>240&&Color.green(c) in 151..244&&Color.blue(c)<120&&Color.red(c)-Color.blue(c)>130)n++};return n}
      val p=pad(true);val fresh=pad(true);size(p,390,844);size(fresh,390,844)
      val upright=checkNotNull(p.layout.proKey){"No Get Pro upright"};check(upright.y>p.layout.lcd.bottom&&upright.x<p.layout.menu.x)
      val portrait=draw(p);check(goldAll(portrait)>1500){"Gold key missing upright"};same(p,fresh)
      size(p,844,390);size(fresh,844,390);check(p.layout.proKey!=null);val wide=draw(p);check(gold(wide)>1500){"Gold key missing"};same(p,fresh)
      p.screen.menu=LCDMenu("Settings",listOf(LCDMenu.Row("Mode",value={"Gamepad"}){},LCDMenu.Row("Finish",value={"Classic"}){},LCDMenu.Row("Get Pro",tone=LCDMenu.Tone.PRO){}))
      save(p,"settings-after-remote-to-gamepad");p.screen.menu=null;size(p,390,844);val back=draw(p);check(back.sameAs(portrait)){"The wide key or its glow remained upright"};save(p,"settings-back-to-remote")
      portrait.recycle();wide.recycle();back.recycle()
    }
    case("Pad parts appear and disappear after layout and control changes") {
      val p=pad();size(p,390,844);draw(p).recycle()
      for(complete in listOf(true,false))for((w,h)in listOf(844 to 390,390 to 844)){
        p.completeControls=complete;p.analog=!complete;size(p,w,h)
        val fresh=pad().apply {completeControls=complete;analog=!complete;size(this,w,h)};same(p,fresh)
      }
    }
    for(kind in listOf("Wheel","Flight"))case("$kind parts match fresh views in both rotation directions") {
      fun create():DrawnSurface=(if(kind=="Wheel")WheelSurface(targetContext) else FlightSurface(targetContext)).apply {ignoreSafeInsets=true;effects=false}
      val v=create();size(v,390,844);draw(v).recycle()
      for((w,h)in listOf(844 to 390,390 to 844)){size(v,w,h);val fresh=create();size(fresh,w,h);same(v,fresh)}
    }
    case("Remote buttons and stick appear and disappear in both orientations") {
      val v=remote()
      for(stick in listOf(true,false))for(buttons in listOf(1,2))for((w,h)in listOf(844 to 390,390 to 844)) {
        v.config=RemoteConfig(stick=stick,buttons=buttons);size(v,w,h)
        val fresh=remote(w,h);fresh.config=v.config;fresh.requestLayout();size(fresh,w,h);same(v,fresh)
      }
    }
  }
  override fun onStart() {
    try {main {Fonts.init(targetContext.assets);PressFeedback.get(targetContext).sound=PressFeedback.Sound.OFF;Haptics.get(targetContext).level=0};phonePixels();centrePictures();layouts()}
    catch(t:Throwable){failures.put(JSONObject().put("case","runner").put("error",t.stackTraceToString()))}
    val report=JSONObject().put("tag",tag).put("passed",failures.length()==0).put("checks",checks).put("failures",failures).put("captures",captures)
    File(targetContext.filesDir,"$tag-results.json").writeText(report.toString(2))
    val out=Bundle();out.putString("stream","\n${checks.length()} passed, ${failures.length()} failed\n$failures\n");finish(if(failures.length()==0)Activity.RESULT_OK else Activity.RESULT_CANCELED,out)
  }
}
