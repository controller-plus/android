package controller.plus

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import java.util.Locale
import kotlin.math.*

/** Only this render node changes with motion. The camera stays fixed in the world. */
internal class RemoteMotionGlass(context:Context,private val telemetry:RemoteTelemetry):View(context) {
  private val d=resources.displayMetrics.density
  private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
  var glassStyle=LCDScreen.Style(Color.rgb(184,198,162),Color.rgb(32,51,35),false)
  private val ink get()=glassStyle.ink
  private val muted=Color.rgb(76,95,66)
  /** Faint lines in the glass's own ink (the default glass's dark green unless a screen is chosen). */
  private val grid get()=Color.argb(36,Color.red(ink),Color.green(ink),Color.blue(ink))
  var usesCustomGlass=false
  private val axes get()=if(usesCustomGlass)intArrayOf(ink,ink,ink)else intArrayOf(Color.rgb(142,32,28),Color.rgb(18,81,39),Color.rgb(32,68,139))
  var offCode:String?=null
  var pointer=doubleArrayOf(0.0,0.0)
  var flash=""
  /** The glass's width in design units at the last draw, so a translated line can shrink to fit it. */
  private var glassWidth=0f
  var isDemonstration=false
    set(value) {if(field!=value){field=value;invalidate()}}
  var centreCue=RemoteCentreFeedback.Cue.UPRIGHT
    set(value) {if(field!=value){field=value;invalidate()}}
  /** The game has the phone pointed at the screen: nothing here asks for the upright pose or says CENTERED. */
  var pointing=false
    set(value) {if(field!=value){field=value;invalidate()}}
  val showsCentred get()=telemetry.current!=null && !isDemonstration && !pointing && centreCue==RemoteCentreFeedback.Cue.CENTRED
  /** A line-up's target on the game's screen (the Remote view's aimAt, 0 to 1 from its top left):
   *  with motion on, the glass shows a person aiming the phone at that spot of the TV, from the hip
   *  and then held up like a gun, whatever page it was on. */
  var aimAt:DoubleArray?=null
    set(value) {if(!(field contentEquals value)){field=value;invalidate()}}
  val showsLineup get()=telemetry.current!=null && !isDemonstration && aimAt?.size==2
  internal var paintedTag:RectF?=null; private set
  internal var paintedSides:List<Int> = emptyList(); private set
  internal val offText get()=when(offCode) {
    "M5"->tr("MOTION OFF\nTap MOTION to turn on.\nDrag here to aim.")
    "M1","M2"->tr("MOTION BLOCKED\nTap MOTION for settings.\nDrag here to aim.")
    "M3"->tr("NO MOTION SENSOR\nDrag here to aim.")
    "M4"->tr("MOTION STOPPED\nTap MOTION to retry.\nDrag here to aim.")
    else->tr("STARTING MOTION\nMove your phone.\nDrag here to aim.")
  }
  internal data class Ink(val text:String,val bounds:RectF,val size:Float,val numeric:Boolean)
  internal val drawnInk=mutableListOf<Ink>()
  override fun onDraw(c:Canvas) {
    c.save();c.scale(d,d)
    val w=width/d;val h=height/d;glassWidth=w
    c.clipPath(Path().apply {addRoundRect(0f,0f,w,h,7f,7f,Path.Direction.CW)})
    RemoteFacePaint.glass(c,w,h,back=glassStyle.back,ink=glassStyle.ink)
    drawnInk.clear();paintedTag=null;paintedSides=emptyList()
    val aim=aimAt
    if(showsLineup && aim!=null) {
      cssText(c,tr("AIM AT THE TV"),7f,5f,10f,14f,ink,bold=true)
      lineup(c,w,h,aim,SystemClock.uptimeMillis()/1000.0)
      cssText(c,tr("SHOOT IT HOW YOU'LL PLAY"),w/2,h-18,10f,14f,ink,Paint.Align.CENTER)
      c.restore()
      // An old handheld's pace: eight pictures a second while the line-up lasts.
      postInvalidateDelayed(125)
      return
    }
    cssText(c,telemetry.page.shown,7f,5f,10f,14f,ink,bold=true)
    cssText(c,"${telemetry.page.ordinal+1}/3",w-6,5f,10f,14f,ink,Paint.Align.RIGHT)
    val result=telemetry.current
    if(result==null) {
      val graphPage=telemetry.page!=RemoteTelemetry.Page.POSE
      if(graphPage)readings(c,w,null)
      val recovery=offText.lines()
      val offTop=if(graphPage)38+valueSize(w)*1.1f else h-4-(recovery.size*11+(recovery.size-1)*2)
      recovery.forEachIndexed {i,line->cssText(c,line,if(graphPage)6f else 4f,offTop+i*13,10f,11f,ink)}
      if(!graphPage) {
        val x=(w*(.5+pointer[0]*.43)).toFloat();val y=(h*(.5+pointer[1]*.39)).toFloat()
        paint.style=Paint.Style.STROKE;paint.color=ink;paint.strokeWidth=1f
        c.drawRect(x-11.5f,y-11.5f,x+11.5f,y+11.5f,paint)
        line(c,x-6,y,x+6,y,ink,1f);line(c,x,y-6,x,y+6,ink,1f)
      }
    } else when(telemetry.page) {
      RemoteTelemetry.Page.POSE->phone(c,w,h,result.motion.getValue("orientation"))
      RemoteTelemetry.Page.RATE->graph(c,w,h,false)
      RemoteTelemetry.Page.ACCEL->graph(c,w,h,true)
    }
    if(flash.isNotEmpty() && !showsCentred) {
      // The flash sits on a strip of the glass's own colour (a chosen screen's, not the default green).
      paint.style=Paint.Style.FILL;paint.color=glassStyle.back;c.drawRect(4f,h-20,w-4,h-4,paint)
      cssText(c,flash,w/2,h-18,10f,14f,ink,Paint.Align.CENTER)
    }
    c.restore()
  }
  private fun valueSize(w:Float)=min(16f,max(12f,w/24))
  private fun cssText(c:Canvas,value:String,x:Float,top:Float,size:Float,lineHeight:Float,color:Int,align:Paint.Align=Paint.Align.LEFT,numeric:Boolean=false,bold:Boolean=false) {
    paint.typeface=Fonts.pixel(bold);paint.textSize=size
    text(c,value,x,top+(lineHeight-paint.fontMetrics.ascent-paint.fontMetrics.descent)/2,size,color,align,numeric,bold)
  }
  private fun readings(c:Canvas,w:Float,values:DoubleArray?) {
    val size=valueSize(w);val gap=4f;val cell=(w-12-2*gap)/3
    for(i in 0..2) {
      val x=6+i*(cell+gap)+cell/2
      cssText(c,listOf("X","Y","Z")[i],x,24f,10f,11f,axes[i],Paint.Align.CENTER)
      val acceleration=telemetry.page==RemoteTelemetry.Page.ACCEL
      val number=values?.let {String.format(Locale.US,if(acceleration)"%+.2f"else"%+.1f",RemoteTelemetry.displayValue(it[i],acceleration))}?:"--"
      cssText(c,number,x,35f,size,size*1.1f,axes[i],Paint.Align.CENTER,numeric=true)
    }
  }
  private fun text(c:Canvas,value:String,x:Float,y:Float,size:Float,color:Int,align:Paint.Align=Paint.Align.LEFT,numeric:Boolean=false,bold:Boolean=false) {
    paint.style=Paint.Style.FILL;paint.color=color;paint.typeface=Fonts.pixel(bold);paint.textSize=size;paint.textAlign=align
    // The glass shows only the app's words: its language's letter forms (Turkish dots the small i).
    L10n.letterForms(paint,false)
    // Outside English a longer line shrinks to stay on the glass; English keeps its sizes.
    if(L10n.tag!="en"&&glassWidth>0f) {
      val room=when(align){Paint.Align.RIGHT->x-4;Paint.Align.CENTER->2*min(x,glassWidth-x)-8;else->glassWidth-x-4}
      val wide=paint.measureText(value);if(wide>room&&room>0f)paint.textSize=size*room/wide
    }
    val symbols=if(value.any {it=='−'||it=='→'||it=='←'})symbolText(value,x,y,align)else null
    val line=L10n.line(value)
    if(symbols==null)c.drawText(line,x,y,paint)else c.drawPath(symbols,paint)
    if(BuildConfig.DEBUG) {
      val path=symbols?:Path().also {paint.getTextPath(line,0,line.length,x,y,it)};val box=RectF();path.computeBounds(box,true)
      drawnInk.add(Ink(value,box,size,numeric))
    }
  }
  private fun symbolText(value:String,x:Float,y:Float,align:Paint.Align):Path {
    // Pixel lacks these symbols. Use the browser's measured Menlo fallback
    // advance (0.60205078125 em), so Android's symbol fallback cannot widen it.
    fun symbol(word:String)=word=="−"||word=="→"||word=="←"
    fun advance(word:String)=if(symbol(word))paint.textSize*.60205078125f else paint.measureText(word)
    // English goes letter by letter as before. A translation's words between the symbols stay whole,
    // so joined scripts keep their shapes and a right-to-left phrase keeps its order.
    val pieces=if(value.all {it.code<0x250||symbol(it.toString())})value.map {it.toString()}
      else Regex("[−→←]|[^−→←]+").findAll(value).map {it.value}.toList()
    val width=pieces.sumOf {advance(it).toDouble()}.toFloat()
    var cursor=x-when(align){Paint.Align.RIGHT->width;Paint.Align.CENTER->width/2;else->0f}
    paint.textAlign=Paint.Align.LEFT
    return Path().apply {
      for(word in pieces) {
        val glyph=Path();paint.getTextPath(word,0,word.length,0f,y,glyph)
        if(symbol(word))glyph.transform(Matrix().apply {setScale(advance(word)/paint.measureText(word),1f)})
        glyph.offset(cursor,0f);addPath(glyph);cursor+=advance(word)
      }
      paint.textAlign=align
    }
  }
  /** The line-up's picture at time `now` (seconds), as the browser Remote draws it: the TV with the
   *  target at `aim`, a sign's pictogram of a person aiming at it (two and a half seconds from the
   *  hip, as long up like a gun) and the dashed line from the phone to the target. */
  private fun lineup(c:Canvas,w:Float,h:Float,aim:DoubleArray,now:Double) {
    val top=26f;val bottom=h-24;val room=max(40f,bottom-top)
    val tw=min(w*.5f,room*.6f*16/9);val th=tw*9/16;val tx=max(8f,w*.06f);val ty=top+room*.06f
    paint.color=ink;paint.strokeCap=Paint.Cap.ROUND;paint.strokeJoin=Paint.Join.ROUND
    paint.style=Paint.Style.STROKE;paint.strokeWidth=2f
    c.drawRoundRect(tx,ty,tx+tw,ty+th,3f,3f,paint)
    c.drawLine(tx+tw/2,ty+th,tx+tw/2,ty+th+room*.07f,paint);c.drawLine(tx+tw/2-tw*.16f,ty+th+room*.07f,tx+tw/2+tw*.16f,ty+th+room*.07f,paint)
    val ax=tx+aim[0].toFloat()*tw;val ay=ty+aim[1].toFloat()*th;val r=max(4f,th*.12f);val lit=floor(now*2.5).toInt()%4!=3
    paint.alpha=if(lit)255 else 64;paint.strokeWidth=1.6f
    c.drawCircle(ax,ay,r,paint);c.drawCircle(ax,ay,r*.55f,paint)
    paint.style=Paint.Style.FILL;c.drawCircle(ax,ay,r*.22f,paint);paint.alpha=255
    val gun=floor(now/2.5).toInt()%2==1;val size=room*.92f;val feet=bottom-1;val px=w-max(18f,size*.2f)
    fun at(x:Float,y:Float)=PointF(px+x*size,feet-y*size)
    fun stroke(width:Float,vararg points:PointF) {
      paint.style=Paint.Style.STROKE;paint.strokeWidth=width
      val path=Path();path.moveTo(points[0].x,points[0].y);for(i in 1 until points.size)path.lineTo(points[i].x,points[i].y);c.drawPath(path,paint)
    }
    stroke(size*.12f,at(0f,.76f),at(.01f,.53f))
    stroke(size*.07f,at(-.005f,.5f),at(-.04f,.25f),at(-.08f,.03f));stroke(size*.07f,at(.025f,.5f),at(.05f,.25f),at(.075f,.03f))
    val elbow=if(gun)at(-.15f,.79f) else at(-.03f,.6f);val hands=if(gun)at(-.3f,.83f) else at(-.19f,.55f)
    stroke(size*.06f,at(-.01f,.77f),elbow,hands)
    val head=at(-.01f,.905f);paint.style=Paint.Style.FILL;c.drawCircle(head.x,head.y,max(3f,size*.072f),paint)
    // The phone in the hands, its far end towards the target, and the dashed line to it.
    val turn=atan2(ay-hands.y,ax-hands.x);val along=PointF(cos(turn),sin(turn));val across=PointF(-along.y,along.x);val long=size*.14f;val thick=size*.035f
    fun corner(u:Float,v:Float)=PointF(hands.x+along.x*u+across.x*v,hands.y+along.y*u+across.y*v)
    val phone=Path()
    listOf(corner(-long*.2f,-thick),corner(long*.8f,-thick),corner(long*.8f,thick),corner(-long*.2f,thick)).forEachIndexed {i,p->if(i==0)phone.moveTo(p.x,p.y) else phone.lineTo(p.x,p.y)}
    phone.close();c.drawPath(phone,paint)
    val tip=corner(long*.8f,0f);val gap=hypot(ax-tip.x,ay-tip.y)
    val end=if(gap>r*1.4f)PointF(ax+(tip.x-ax)*r*1.4f/gap,ay+(tip.y-ay)*r*1.4f/gap) else tip
    paint.style=Paint.Style.STROKE;paint.strokeWidth=1.6f;paint.pathEffect=DashPathEffect(floatArrayOf(4f,4f),8f-((now*24)%8).toFloat())
    c.drawLine(tip.x,tip.y,end.x,end.y,paint);paint.pathEffect=null
    cssText(c,if(gun)tr("OR LIKE A GUN") else tr("FROM THE HIP"),w-8,top-6,10f,12f,ink,Paint.Align.RIGHT)
    contentDescription=if(gun)tr("Aim at the TV: a person aiming the phone at the target, held up like a gun") else tr("Aim at the TV: a person aiming the phone at the target, from the hip")
  }
  private fun line(c:Canvas,x:Float,y:Float,endX:Float,endY:Float,color:Int,width:Float,cap:Paint.Cap=Paint.Cap.BUTT) {
    paint.style=Paint.Style.STROKE;paint.color=color;paint.strokeWidth=width;paint.strokeCap=cap
    c.drawLine(x,y,endX,endY,paint)
  }
  private fun phone(c:Canvas,w:Float,h:Float,q:DoubleArray) {
    val size=min((w-36)/2.7f,(h-44)/2.9f)
    val cx=w/2;val cy=22+1.35f*size
    fun world(v:DoubleArray)=RemotePhoneGeometry.project(q,v)
    fun point(p:DoubleArray)=PointF(cx+p[0].toFloat()*size,cy+p[1].toFloat()*size)
    fun project(v:DoubleArray)=point(world(v))
    fun polygon(points:List<DoubleArray>,fill:Int,stroke:Int=ink,strokeWidth:Float=.8f) {
      val path=Path();points.map(::project).forEachIndexed {i,p->if(i==0)path.moveTo(p.x,p.y)else path.lineTo(p.x,p.y)};path.close()
      paint.style=Paint.Style.FILL;paint.color=fill;c.drawPath(path,paint)
      paint.style=Paint.Style.STROKE;paint.strokeWidth=strokeWidth;paint.color=stroke;paint.strokeJoin=Paint.Join.ROUND;c.drawPath(path,paint)
    }
    // The floor and gravity marker are world references; they never follow q or the pointer.
    c.save()
    for(i in -2..2) {
      val at=i*.45
      for(swap in listOf(false,true)) {
        fun floor(v:Double)=point(RemotePhoneGeometry.camera(if(swap)doubleArrayOf(v,at,RemotePhoneGeometry.FLOOR_Z)else doubleArrayOf(at,v,RemotePhoneGeometry.FLOOR_Z)))
        val a=floor(-.9);val b=floor(.9);line(c,a.x,a.y,b.x,b.y,grid,1f)
      }
    }
    c.restore()
    val downX=w-20;val downY=h-35
    line(c,downX,downY-13,downX,downY,ink,1.3f)
    line(c,downX-3,downY-4,downX,downY,ink,1.3f);line(c,downX,downY,downX+3,downY-4,ink,1.3f)
    text(c,tr("DOWN"),downX,h-23,10f,ink,Paint.Align.CENTER)
    val vertices=RemotePhoneGeometry.vertices
    paintedSides=RemotePhoneGeometry.visibleSides(q)
    for(side in paintedSides) {
      polygon(RemotePhoneGeometry.sides[side].map {vertices[it]},when(side){RemotePhoneGeometry.BACK->Color.rgb(104,119,106);RemotePhoneGeometry.FRONT->Color.rgb(61,73,65);else->Color.rgb(137,149,129)})
      if(side==RemotePhoneGeometry.FRONT) {
        polygon(listOf(doubleArrayOf(-.35,-.70,.078),doubleArrayOf(.35,-.70,.078),doubleArrayOf(.35,.64,.078),doubleArrayOf(-.35,.64,.078)),Color.rgb(220,233,191))
        val a=project(doubleArrayOf(-.13,.735,.079));val b=project(doubleArrayOf(.13,.735,.079))
        line(c,a.x,a.y,b.x,b.y,ink,2f,Paint.Cap.ROUND)
      } else if(side==RemotePhoneGeometry.BACK) {
        polygon((0 until 24).map {i->val a=i*PI/12;doubleArrayOf(-.215+cos(a)*.10,.61+sin(a)*.10,-.079)},ink,Color.rgb(145,161,127),1f)
      }
    }
    val labels=RemotePhoneGeometry.browserLabels(q,size.toDouble(),w.toDouble(),h.toDouble())
    RemotePhoneGeometry.directions.forEachIndexed {i,v->
      val tip=project(DoubleArray(3){v[it]*RemotePhoneGeometry.AXIS_LENGTH})
      line(c,cx,cy,tip.x,tip.y,axes[i],2f)
      val label=labels[i];val lx=label[0].toFloat();val ly=label[1].toFloat()
      val alpha=(label[2]*255).roundToInt()
      val color=Color.argb(alpha,Color.red(axes[i]),Color.green(axes[i]),Color.blue(axes[i]))
      paint.style=Paint.Style.FILL;paint.color=color;c.drawCircle(tip.x,tip.y,2f,paint)
      val length=hypot(lx-tip.x,ly-tip.y)
      if(length>9)line(c,tip.x,tip.y,lx-(lx-tip.x)*6/length,ly-(ly-tip.y)*6/length,color,.7f)
      paint.style=Paint.Style.STROKE;paint.strokeWidth=3f;paint.strokeJoin=Paint.Join.ROUND;paint.color=Color.argb(alpha,Color.red(glassStyle.back),Color.green(glassStyle.back),Color.blue(glassStyle.back))
      paint.textSize=11f;paint.typeface=Fonts.keycap(true);paint.textAlign=Paint.Align.CENTER;c.drawText(listOf("X","Y","Z")[i],lx,ly+3,paint)
      text(c,listOf("X","Y","Z")[i],lx,ly+3,11f,color,Paint.Align.CENTER,bold=true)
    }
    if(showsCentred)tag(c,w/2,h-20,11f)
    else RemoteCentreFeedback.footer(centreCue,isDemonstration,pointing).takeIf {it.isNotEmpty()}?.let {cssText(c,it,w/2,h-18,10f,14f,ink,Paint.Align.CENTER)}
  }
  private fun tag(c:Canvas,cx:Float,top:Float,size:Float) {
    paint.typeface=Fonts.pixel(true);paint.textSize=size
    val width=paint.measureText(tr("CENTERED"))+18
    val rect=RectF(cx-width/2,top,cx+width/2,top+18)
    paint.style=Paint.Style.FILL;paint.color=ink;c.drawRect(rect,paint);paintedTag=rect
    // Inverted in the chosen screen's own colours (a screen part changes the glass).
    cssText(c,tr("CENTERED"),cx,top,size,18f,glassStyle.back,Paint.Align.CENTER,bold=true)
  }
  private fun graph(c:Canvas,w:Float,h:Float,acceleration:Boolean) {
    val readings=telemetry.readings
    val current=telemetry.current?:return
    val values=current.motion.getValue(if(acceleration)"accel" else "gyro")
    val range=telemetry.range(acceleration)
    readings(c,w,values)
    val left=18f;val right=w-6;val top=38+valueSize(w)*1.1f;val bottom=h-21;val mid=(top+bottom)/2
    for(i in 1..3) {val x=left+(right-left)*i/4;line(c,x,top,x,bottom,grid,1f)}
    for(i in listOf(6f,40f,74f)) {val y=top+(bottom-top)*i/80;line(c,left,y,right,y,grid,1f)}
    cssText(c,"0",6f,h/2+valueSize(w)*.55f+3.5f,10f,10f,ink)
    c.save();c.clipRect(left,top,right,bottom)
    for(axis in 0..2) {
      val path=Path();var previous:RemoteTelemetry.Reading?=null
      readings.forEach {r->
        val x=(right-(current.t-r.t)/RemoteTelemetry.WINDOW_MS*(right-left)).toFloat()
        val raw=(if(acceleration)r.accel else r.gyro)[axis]
        val y=(mid-RemoteTelemetry.displayValue(raw,acceleration)/range*(bottom-top)*.425).toFloat()
        if(previous==null||r.t-previous!!.t>RemoteTelemetry.GAP_MS)path.moveTo(x,y)else path.lineTo(x,y)
        previous=r
      }
      paint.style=Paint.Style.STROKE;paint.strokeWidth=1.5f;paint.strokeJoin=Paint.Join.ROUND;paint.strokeCap=Paint.Cap.ROUND;paint.color=axes[axis];c.drawPath(path,paint)
    }
    c.restore()
    val label=if(range==range.toInt().toDouble())range.toInt().toString()else range.toString()
    cssText(c,"±$label ${if(acceleration)"g" else "°/s"}",6f,h-19,10f,14f,ink)
    if(showsCentred) {
      paint.typeface=Fonts.pixel(true);paint.textSize=10f
      tag(c,right-(paint.measureText(tr("CENTERED"))+18)/2,h-21,10f)
    } else cssText(c,"−4s → "+tr("NOW"),right,h-19,10f,14f,ink,Paint.Align.RIGHT)
  }
}
