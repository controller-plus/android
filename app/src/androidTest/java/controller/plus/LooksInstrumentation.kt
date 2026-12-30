package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import java.io.File

/** Pixel comparisons use the production Canvas painter on an emulator, with a fixed clock. */
class LooksInstrumentation : Instrumentation() {
  private lateinit var renderContext: android.content.Context
  private var capturesOnly = false
  private var baseline = false
  private var menuOnly = false
  private var onlyFinish: String? = null
  private var onlyMode: String? = null
  override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); capturesOnly = arguments?.getString("captures") == "true"; baseline = arguments?.getString("baseline") == "true";menuOnly=arguments?.getString("menu-only")=="true"; onlyFinish=arguments?.getString("finish");onlyMode=arguments?.getString("mode");start() }
  private fun main(block: () -> Unit) {
    var error: Throwable? = null
    runOnMainSync { try { block() } catch(e: Throwable) { error=e } }
    error?.let { throw it }
  }
  private fun image(view: android.view.View): Bitmap = Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also { it.density=Bitmap.DENSITY_NONE;view.draw(Canvas(it)) }
  private fun save(image: Bitmap, name: String) {
    val dir = File(targetContext.filesDir,if(baseline)"LooksBefore" else "LooksEvidence").apply { mkdirs() }
    File(dir,"$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
  }
  private fun pad(layout: String, finish: String): ControllerPad {
    val p = ControllerPad(renderContext); p.ignoreSafeInsets = true; p.skinName = finish
    p.completeControls = layout.startsWith("full"); p.twoButtons = layout == "two-buttons"; p.analog = layout == "stick"; p.console = layout == "console"
    PadLayout.Triggers.save(targetContext,when(layout) { "full-top" -> PadLayout.Triggers.STACKED; "full-off" -> PadLayout.Triggers.OFF; else -> PadLayout.Triggers.INNER })
    p.refreshLayout()
    if (layout.startsWith("compact")) {
      val parts=layout.split("-"); p.compact=CompactPad(parts[1]=="dpad",FACE_IDS.take(parts[2].toInt()).associateWith { "GO" },true)
    }
    val w=android.view.View.MeasureSpec.makeMeasureSpec(1000,android.view.View.MeasureSpec.EXACTLY)
    val h=android.view.View.MeasureSpec.makeMeasureSpec(450,android.view.View.MeasureSpec.EXACTLY)
    p.measure(w,h);p.layout(0,0,1000,450);p.captureTime=1000
    return p
  }
  private fun samples(p: ControllerPad): List<Pair<String,P>> {
    val l=p.layout; val k=p.drawnRect.width()/l.width
    val out=mutableListOf("LCD" to P(l.lcd.centerX(),l.lcd.centerY()),"bezel" to P(l.lcd.left+6,l.lcd.centerY()),"dish" to l.face,"menu" to l.menu)
    if(l.hasDpad)out+=listOf("D-pad" to l.dpad,"D-pad well" to P(l.dpad.x+l.dpadRecess*.85f,l.dpad.y))
    l.facePositions.forEachIndexed { i,c -> if(c!=null)out.add("face $i" to P(c.x-l.faceButtonRadius*.28f,c.y-l.faceButtonRadius*.2f)) }
    listOf(l.leftStick,l.rightStick).forEachIndexed { i,c -> if(c!=null)out+=listOf("stick $i" to c,"stick well $i" to P(c.x+l.stickWell*.88f,c.y)) }
    if(l.hasSelect)out.add("select" to l.select);if(l.hasStart)out.add("start" to l.start)
    if(l.kind !in listOf(PadLayout.Kind.CONSOLE,PadLayout.Kind.COMPACT))for(left in listOf(true,false)) {
      out.add("shoulder $left" to l.shoulderLabel(left,false));if(l.triggers)out.add("trigger $left" to l.shoulderLabel(left,true))
    }
    return out.map { it.first to P(it.second.x*k,it.second.y*k) }
  }
  private fun changed(on: Bitmap, off: Bitmap, points: List<Pair<String,P>>): List<String> = points.mapNotNull { (name,p) ->
    val x=p.x.toInt();val y=p.y.toInt()
    if(x<2||y<2||x>=on.width-2||y>=on.height-2)null
    else if((-1..1).any { dy -> (-1..1).any { dx -> on.getPixel(x+dx,y+dy)!=off.getPixel(x+dx,y+dy) } })name else null
  }
  override fun onStart() {
    val result=Bundle();var status=Activity.RESULT_CANCELED
    try {
      renderContext=targetContext.createConfigurationContext(android.content.res.Configuration(targetContext.resources.configuration).apply { densityDpi=160; fontScale=1f })
      if(!menuOnly)check(android.animation.ValueAnimator.areAnimatorsEnabled()) { "Enable animator_duration_scale for effect checks" }
      main { Fonts.init(renderContext.assets) }
      var frames=0;var probes=0
      // Keep all device sound off, including feedback from showPressed.
      targetContext.getSharedPreferences("controller",0).edit().putString("press.sound","off").apply()
      main {
        for(finish in listOf("lava","galaxy","afterglow","sand","slate","olive")) {
          val p=pad("full-inner",finish);if(finish in listOf("lava","galaxy","afterglow"))p.showPressed(listOf(0,4,12));p.captureTime=3500
          image(p).also { save(it,finish);it.recycle() }
        }
        val p=pad("console","classic")
        p.screen.menu=FinishCatalog.menu({"classic"},{},{})
        for((name,cursor)in listOf("free" to 0,"pop" to 7,"pastel" to 15,"throwback" to 19,"see-through" to 29,"materials" to 33,"alive" to 38)) {
          p.screen.menu!!.cursor=cursor;image(p).also { save(it,"chooser-$name");it.recycle() }
        }
      }
      if(!capturesOnly && !menuOnly && onlyMode == null) {
        val layouts=listOf("classic","two-buttons","stick","full-inner","full-top","full-off","console")+listOf("dpad","stick").flatMap { move -> (1..4).map { "compact-$move-$it" } }
        for(finish in PadTheme.all.filter { it.fx!=PadTheme.FX.NONE && (onlyFinish==null || it.id==onlyFinish) })for(layout in layouts)for(held in listOf(false,true)) {
          main {
            val p=pad(layout,finish.id);p.pixelFX=if(held)PixelFX.PIXELS else PixelFX.OFF
            if(held)p.showPressed(listOf(0,1,4,6,8,9,12))
            for(time in listOf(1150L,3500L)) {
              p.captureTime=time;p.bodyEffectsVisible=true;val on=image(p)
              p.bodyEffectsVisible=false;val off=image(p);val points=samples(p)
              val differences=changed(on,off,points);frames++;probes+=points.size*9
              on.recycle();off.recycle()
              check(differences.isEmpty()) { "${finish.id}/$layout/held=$held/$time: $differences" }
            }
          }
        }
      }
      if(!capturesOnly && !menuOnly) for(finish in PadTheme.all.filter { it.fx!=PadTheme.FX.NONE && (onlyFinish==null || it.id==onlyFinish) })for(mode in listOf("wheel","flight","remote-right","remote-left").filter { onlyMode==null || it==onlyMode })for(held in listOf(false,true)) {
        main {
          val p: DrawnSurface = when(mode) { "wheel" -> WheelSurface(renderContext); "flight" -> FlightSurface(renderContext); else -> RemoteSurface(renderContext).apply { config=RemoteConfig(hand=if(mode=="remote-left")"left" else "right",stick=true) } }
          p.ignoreSafeInsets=true;p.theme=finish;p.effects=true;p.captureTime=1000
          val width=if(mode.startsWith("remote"))450 else 1000;val height=if(mode.startsWith("remote"))900 else 460
          p.measure(android.view.View.MeasureSpec.makeMeasureSpec(width,android.view.View.MeasureSpec.EXACTLY),android.view.View.MeasureSpec.makeMeasureSpec(height,android.view.View.MeasureSpec.EXACTLY));p.layout(0,0,width,height)
          val buttons=if(held)listOf(0,1,4,6,8,9)else emptyList()
          if(p is WheelSurface)p.pose(0.0,0.0,0.0,buttons)
          if(p is FlightSurface)p.pose(0.0,0.0,0.0,buttons)
          if(p is RemoteSurface && held) {
            val c=p.targetCenter("face.south")!!
            val e=android.view.MotionEvent.obtain(1000,1000,android.view.MotionEvent.ACTION_DOWN,c[0],c[1],0);p.onTouchEvent(e);e.recycle()
          }
          val ids=when(mode) {
            "wheel" -> listOf("wheel.button0","wheel.button1","wheel.button2","wheel.button3","wheel.brake","wheel.gas","wheel.center","wheel.l","wheel.r","wheel.select","wheel.start","wheel.centre","controller.options")
            "flight" -> listOf("flight.fire","flight.button1","flight.button2","flight.button3","flight.throttle","flight.l","flight.r","flight.level","flight.select","flight.start","controller.options")
            else -> listOf("face.south","face.east","calibrate","remote.view","remote.motion.toggle","controller.options","remote.motion","stick.up")
          }
          val points=ids.map { id -> val c=p.targetCenter(id)?:error("Missing $mode/$id");id to P(c[0],c[1]) }+listOf("LCD" to P(p.screen.x+p.screen.width/2,p.screen.y+p.screen.height/2))
          for(time in listOf(1150L,3500L)) {
            p.captureTime=time;p.bodyEffectsVisible=true;val on=image(p)
            p.bodyEffectsVisible=false;val off=image(p);val differences=changed(on,off,points)
            frames++;probes+=points.size*9
            if(differences.isNotEmpty()){save(on,"failure-on");save(off,"failure-off")}
            on.recycle();off.recycle()
            check(differences.isEmpty()) { "${finish.id}/$mode/held=$held/$time: $differences" }
          }
        }
      }
      if(!baseline && onlyMode==null && !capturesOnly) {
        targetContext.getSharedPreferences("controller.plus.MainActivity",0).edit().remove("controller-look").remove("controller-looks").putString("controller-skin","classic").commit()
        val activity=startActivitySync(android.content.Intent(targetContext,MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode","gamepad").putExtra("show-controller",true)) as MainActivity
        waitForIdleSync()
        try { main {
          MainActivity::class.java.getDeclaredMethod("options").apply {isAccessible=true}.invoke(activity)
          val field=MainActivity::class.java.getDeclaredField("settingsMenu").apply {isAccessible=true}
          var menu=field.get(activity) as LCDMenu
          for(row in menu.rows)check(!row.help.isNullOrBlank()) { "Missing help: ${row.title}" }
          check(menu.rows.any {it.title=="Shape"});check(activity.menuWith("Button letters").rows.any {it.title=="Button letters"})
          for(group in MenuGroup.entries)for(row in activity.menuWith(mapOf(MenuGroup.PLAY to "Layout",MenuGroup.LOOK to "Finish",MenuGroup.FEEL to "Button sound",MenuGroup.HELP to "Guide").getValue(group)).rows)
            check(!row.help.isNullOrBlank() || row.key=="Language") { "Missing help: ${row.title}" }
          activity.menuWith("Finish").rows.first {it.title=="Finish"}.action(1)
          menu=field.get(activity) as LCDMenu
          check(menu.title=="Finish" && menu.rows.size==PadTheme.all.size){"Expected all ${PadTheme.all.size} finishes; got ${menu.title}/${menu.rows.size}: ${menu.rows.take(3).map{it.title}}"}
          check(menu.rows.map {it.section}.distinct()==FinishCatalog.shelves.map {it.name+if(it.pro)" · PRO" else ""})
          val sand=menu.rows.indexOfFirst {it.title=="Sand"};menu.cursor=sand;menu.rows[sand].action(1)
          check(activity.getPreferences(0).getString("controller-skin",null)=="sand")
          activity.window.decorView.invalidate()
        };waitForIdleSync();main {
          image(activity.window.decorView).also {save(it,"chooser-live");it.recycle()}
          val field=MainActivity::class.java.getDeclaredField("settingsMenu").apply {isAccessible=true}
          val menu=field.get(activity) as LCDMenu;menu.back?.invoke()
          val settings=field.get(activity) as LCDMenu
          check(settings.rows[settings.cursor].title=="Finish")
        } } finally {main { activity.getPreferences(0).edit().putString("controller-skin","classic").apply(); activity.finish() }}
      }
      result.putString("stream","\nLOOKS: $frames image pairs, $probes control pixel samples. PNGs in files/LooksEvidence.\n")
      result.putBoolean("passed",true);status=Activity.RESULT_OK
    } catch(e:Throwable) { result.putString("stream","\nFAIL: ${e.stackTraceToString()}\n");result.putBoolean("passed",false) }
    finish(status,result)
  }
}
