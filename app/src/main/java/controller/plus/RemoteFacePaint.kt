package controller.plus

import android.graphics.*
import kotlin.math.*

/** The public browser Remote materials. All lengths are CSS pixels / Android dp. */
internal object RemoteFacePaint {
  private fun color(hex:String)=Color.parseColor(hex)
  fun glass(c:Canvas,w:Float,h:Float,unit:Float=1f,back:Int=color("#b8c6a2"),ink:Int=color("#203323")) {
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=back}
    c.drawRect(0f,0f,w,h,paint)
    paint.shader=LinearGradient(0f,0f,0f,h*.4f,Color.argb(10,255,255,255),Color.TRANSPARENT,Shader.TileMode.CLAMP)
    c.drawRect(0f,0f,w,h,paint);paint.shader=null;paint.color=Colors.alpha(ink,5f/255)
    var scan=h-3*unit
    while(scan>=-unit) {c.drawRect(0f,scan,w,scan+unit,paint);scan-=3*unit}
    val pen=Pen(Matrix().apply {setScale(unit,unit)},unit)
    pen.inner(c,Kit.rect(RectF(0f,0f,w/unit,h/unit),7f),0f,2f,4f,Color.argb(34,38,48,30))
  }
  fun shell(c:Canvas,p:Pen,l:RemoteLayout,path:Path,theme:PadTheme = PadTheme.classic) {
    // Nothing stands behind the Remote: its shadow would only fall on the screen, where its glow is.
    // Classic's own mould stays, unless the player gave the body a colour of their own.
    p.linear(c,path,if(theme.sourceBody=="classic" && "body" !in theme.ownColours)intArrayOf(color("#e3e0d8"),color("#cac6bd"),color("#aaa69e"))else intArrayOf(theme.bodyTop,Colors.mix(theme.bodyTop,theme.bodyBottom,.55f),theme.bodyBottom),l.left,l.top,l.left+l.w*.85f,l.bottom,floatArrayOf(0f,.48f,1f))
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style=Paint.Style.STROKE;strokeWidth=6*p.s
      val from=p.pt(l.left,l.top);val to=p.pt(l.left+l.w*.5f,l.bottom)
      shader=LinearGradient(from.x,from.y,to.x,to.y,intArrayOf(color("#eeeae1"),color("#aaa59e"),color("#79757a")),floatArrayOf(0f,.48f,1f),Shader.TileMode.CLAMP)
    }
    c.drawPath(p.dev(path),paint)
    val inner=Path(path).apply {transform(Matrix().apply {setValues(floatArrayOf((l.w-8)/l.w,0f,l.left*8/l.w+4,0f,(l.h-8)/l.h,l.top*8/l.h+4,0f,0f,1f))})}
    p.stroke(c,inner,Color.argb(61,255,255,255),1f)
  }
  fun deck(c:Canvas,p:Pen,l:RemoteLayout,path:Path,theme:PadTheme=PadTheme.classic) {
    p.drop(c,path,0f,3f,5f,Color.argb(51,97,92,98))
    // CSS linear-gradient(125deg), projected through the box centre.
    val dx=sin(Math.toRadians(125.0)).toFloat();val dy=-cos(Math.toRadians(125.0)).toFloat()
    val length=l.deck.width()*dx+l.deck.height()*dy
    val x=l.deck.centerX();val y=l.deck.centerY()
    p.linear(c,path,if(theme.sourceBody!="classic" || "body" in theme.ownColours)intArrayOf(theme.dish,theme.dish,theme.dish)else intArrayOf(color("#dbd6cd"),color("#c7c1b8"),color("#b9b2ac")),x-dx*length/2,y-dy*length/2,x+dx*length/2,y+dy*length/2,floatArrayOf(0f,.55f,1f))
    p.inner(c,path,1f,2f,2f,Color.argb(153,255,255,255));p.inner(c,path,-1f,-2f,3f,Color.argb(85,119,113,110))
    p.stroke(c,path,color("#a39d9b"),1f)
  }
  fun bezel(c:Canvas,p:Pen,box:RectF,colour:Int=color("#49464e")) {
    val shape=Kit.rect(box,14f)
    val lower=Path(shape).apply {offset(0f,2f)};p.fillPath(c,lower,color("#eee9df"))
    val upper=Path(shape).apply {offset(0f,-2f)};p.fillPath(c,upper,color("#8d898a"))
    p.fillPath(c,shape,colour)
  }
  /** Where a finish's colours (top, right, bottom, left) have those of the main key and the second
   *  one: the gamepad's own for the same letters, A and B. */
  fun slot(index:Int)=if(index==0)1 else 2
  /** A Remote key. With [shape] the key carries that shape in place of its single letter. */
  fun face(c:Canvas,p:Pen,at:P,r:Float,s:Float,index:Int,label:String,down:Boolean,theme:PadTheme = PadTheme.classic,shape:FaceShape?=null,legendHidden:Boolean=false) {
    val y=at.y+if(down)2f else 0f
    val outer=Kit.circle(at.x,y,r+10*s);val collar=Kit.circle(at.x,y,r+8*s);val cap=Kit.circle(at.x,y,r)
    p.drop(c,cap,0f,if(down)2f else 5f,if(down)3f else 7f,Color.argb(if(down)68 else 85,0,0,0))
    p.fillPath(c,outer,color("#827b80"));p.fillPath(c,collar,color("#56515a"))
    val slot=slot(index);val button=theme.buttons[slot]
    p.linear(c,cap,if(theme.mixed)intArrayOf(button,button,button)else intArrayOf(Colors.shade(button,.3f),button,Colors.shade(button,-.24f)),at.x,y-r,at.x,y+r,floatArrayOf(0f,.65f,1f))
    // The light on the cap, as on the gamepad's buttons.
    if(!theme.mixed) {
      val top=y-r*.86f;val bottom=y-r*.14f
      p.linear(c,Kit.rect(RectF(at.x-r*.62f,top,at.x+r*.62f,bottom),r*.36f),intArrayOf(Colors.alpha(Color.WHITE,if(down).25f else .55f),Colors.alpha(Color.WHITE,0f)),at.x,top,at.x,bottom)
    }
    p.stroke(c,Kit.circle(at.x,y,r-1),Colors.shade(button,-.35f),2f)
    p.inner(c,cap,0f,2f,0f,Colors.alpha(Color.WHITE,.35f))
    if(down && !theme.mixed)p.inner(c,cap,0f,3f,6f,Color.argb(68,0,0,0))
    theme.buttonRims[slot]?.let {p.stroke(c,cap,it,2.5f)}
    // Held, the key lights like every other control (beneath its letter or shape).
    if(down)Kit.heldLight(c,p,cap,button)
    val size=if(shape!=null||label.length<=1)letterSize(r)else max(10f,(if(label.length>8)14f else if(label.length>4)20f else 22f)*s)
    val ink=theme.labels[slot];val face=Fonts.rounded(800)
    if(shape!=null && !legendHidden) {
      // Sized and weighted like the single letter it replaces, in the letter's ink.
      p.fillPath(c,FaceShapePaths.outline(shape,at.x,y,face,size),ink)
    } else if(!legendHidden && label.length<=1) {
      p.fillPath(c,Pen.glyphs(label,face,size,at.x,y),ink)
    } else if(!legendHidden) {
    val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {typeface=face;textSize=size;color=ink;textAlign=Paint.Align.CENTER}
    // The browser wraps a long legend inside the key's scaled padding.
    val maxWidth=r*2-4-12*s
    val rows=mutableListOf<String>();var row=""
    for(char in label) {
      if(paint.measureText(row+char)>maxWidth&&row.isNotEmpty()){rows.add(row);row=""}
      row+=char
    }
    if(row.isNotEmpty())rows.add(row)
    rows.forEachIndexed {i,line->
      val cy=y+(i-(rows.size-1)/2f)*size*1.15f
      val base=cy-(paint.fontMetrics.ascent+paint.fontMetrics.descent)/2
      val matrix=p.m;c.save();c.concat(matrix);c.drawText(line,at.x,base,paint);c.restore()
    }
    }
  }
  /** A single letter is a little over half as tall as its key [r] is wide, as on the gamepad. */
  fun letterSize(r:Float)=r*1.04f
  /** The size of a key's word, in the key's own units: 10, or as much smaller as it takes for a
   *  word [wide] units long at 10 to fit a key [w] wide with 3 units to spare on each side. */
  fun labelSize(wide:Float,w:Float)=if(wide>w-6f&&wide>0f)10f*(w-6f)/wide else 10f
  /** Stack the mark above the word so even DISCONNECT has the full width of the Remote's key. */
  fun pill(c:Canvas,w:Float,h:Float,label:String,selected:Boolean,pressed:Boolean,leave:ControllerKey.Leave?=null,scans:Boolean=false,practice:Boolean=false) {
    val leaves = leave != null
    // SCAN QR before a game is lime, as SELECT is on the other controllers (Kaan, 18 Dec 2026).
    val top=if(practice)"#ffad64" else if(selected)"#edd18b" else if(leaves)"#bd5065" else if(scans)"#c8f08c" else "#68636d";val bottom=if(practice)"#d27127" else if(selected)"#bd9449" else if(leaves)"#8e3048" else if(scans)"#7fc046" else "#39353f"
    val p=Pen(Matrix(),1f);val dy=if(pressed)2f else 0f
    val shape=Kit.rect(RectF(0f,dy,w,h+dy),h/2)
    p.fillPath(c,Kit.rect(RectF(-2f,dy-2,w+2,h+dy+2),(h+4)/2),color("#a49e9c"))
    p.fillPath(c,Kit.rect(RectF(0f,dy+if(pressed)1 else 3,w,h+dy+if(pressed)1 else 3),h/2),color("#2d2932"))
    val shades = if (practice) intArrayOf(color(top), PracticeKey.orange, color(bottom)) else intArrayOf(color(top),color(bottom))
    p.linear(c,shape,shades,0f,dy,0f,h+dy)
    p.stroke(c,Kit.rect(RectF(.5f,dy+.5f,w-.5f,h+dy-.5f),h/2),color(if(practice)"#804016" else if(selected)"#7b623c" else if(leaves)"#5e1f31" else if(scans)"#3f6b22" else "#34313b"),1f)
    p.inner(c,shape,0f,2f,0f,Color.argb(59,255,255,255))
    if(pressed)Kit.heldLight(c,p,shape,Colors.mix(color(top),color(bottom),.5f))
    if (practice) return PracticeKey.face(c, p, w/2, h/2 + dy, w, h, remote = true)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {typeface=Fonts.pixel(!leaves);textSize=10f;color=color(if(selected)"#203323" else if(leaves)"#fff7ef" else if(scans)"#1d3a0b" else "#f2ece1");textAlign=Paint.Align.CENTER}
    // A word wider than its key is set smaller, never cut short and never over the key's edge.
    paint.textSize=labelSize(paint.measureText(label),w)
    if (leaves) Kit.leaveMark(c, p, P(w/2, h*.33f + dy), h*.18f, leave == ControllerKey.Leave.DISCONNECT, down = false)
    val cy = h * (if (leaves) .73f else .5f) + dy
    c.drawText(L10n.line(label),w/2,cy-(paint.fontMetrics.ascent+paint.fontMetrics.descent)/2,paint)
  }
}
