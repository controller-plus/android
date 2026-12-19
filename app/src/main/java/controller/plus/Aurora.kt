package controller.plus

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.*

internal fun roundedBackground(color: Int, radius: Float, outline: Int? = null) = GradientDrawable().apply {
  setColor(color);cornerRadius=radius;outline?.let { setStroke(1,it) }
}
internal fun View.place(x: Float,y: Float,w: Float,h: Float) {
  val width=max(0,w.toInt());val height=max(0,h.toInt())
  measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
  layout(x.toInt(),y.toInt(),x.toInt()+width,y.toInt()+height)
}
internal fun Context.pageText(value: String,size: Float,weight: Int=500,color: Int=Color.WHITE,pixel: Boolean=false) = TextView(this).apply {
  text=value;textSize=size;typeface=if(pixel)Fonts.pixel(true) else Fonts.rounded(weight);setTextColor(color)
  includeFontPadding=false
}

/** Shared, slowly drifting colours for the tour and purchase page. */
open class AuroraView(context: Context) : FrameLayout(context) {
  protected val density=resources.displayMetrics.density
  protected fun dp(value: Float)=value*density
  protected val moving get()=ValueAnimator.areAnimatorsEnabled()
  private val started=SystemClock.uptimeMillis()
  private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
  init { setWillNotDraw(false);setBackgroundColor(Color.BLACK);isClickable=true }
  override fun onDraw(c:Canvas) {
    super.onDraw(c)
    val time=if(moving)(SystemClock.uptimeMillis()-started)/1000f else 0f
    val radius=max(width,height)*.75f*.7071f
    for((i,hex) in listOf("#7c4dff","#ff2e88","#00d4ff","#ffb300").withIndex()) {
      val startX=width*listOf(.15f,.85f,.7f,.3f)[i];val startY=height*listOf(.2f,.25f,.85f,.8f)[i]
      val k=(1-cos(time/listOf(9f,11f,13f,10f)[i]*PI)).toFloat()*.5f
      val x=startX+(width-startX*1.6f)*k;val y=startY+(height-startY*1.7f)*k
      val color=Colors.hex(hex)
      paint.shader=RadialGradient(x,y,max(1f,radius),intArrayOf(Colors.alpha(color,.55f),Colors.alpha(color,0f)),null,Shader.TileMode.CLAMP)
      c.drawCircle(x,y,radius,paint)
    }
    paint.shader=null
    if(moving && isShown && hasWindowFocus())postInvalidateDelayed(33)
  }
  override fun onWindowFocusChanged(hasWindowFocus:Boolean) { super.onWindowFocusChanged(hasWindowFocus);if(hasWindowFocus)invalidate() }
}

/** Gold action key, with an optional rotating rainbow border. */
class GoldButton(context:Context, private val rainbow:Boolean=false) : TextView(context) {
  private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
  private val density=resources.displayMetrics.density
  init {
    gravity=android.view.Gravity.CENTER;typeface=Fonts.rounded(900);textSize=17f
    setTextColor(Colors.hex("#3a2400"));includeFontPadding=false;isClickable=true;isFocusable=true
    setPadding((22*density).toInt(),0,(22*density).toInt(),0)
  }
  override fun onDraw(c:Canvas) {
    val inset=if(rainbow)3*density else 0f
    if(rainbow) {
      paint.shader=SweepGradient(width/2f,height/2f,listOf("#ff4f8b","#ffe259","#4dffb8","#4dc3ff","#a14dff","#ff4f8b").map(Colors::hex).toIntArray(),null).apply {
        if(ValueAnimator.areAnimatorsEnabled())setLocalMatrix(Matrix().apply { setRotate(SystemClock.uptimeMillis()%3000/3000f*360,width/2f,height/2f) })
      }
      c.drawRoundRect(0f,0f,width.toFloat(),height.toFloat(),height/2f,height/2f,paint)
    }
    paint.shader=LinearGradient(0f,0f,0f,height.toFloat(),Colors.hex("#ffe36e"),Colors.hex("#ffb300"),Shader.TileMode.CLAMP)
    c.drawRoundRect(inset,inset,width-inset,height-inset,height/2f,height/2f,paint);paint.shader=null
    super.onDraw(c)
    if(rainbow&&ValueAnimator.areAnimatorsEnabled()&&isShown&&hasWindowFocus())postInvalidateDelayed(33)
  }
  override fun onTouchEvent(event:MotionEvent):Boolean {
    if(event.actionMasked==MotionEvent.ACTION_DOWN) { scaleX=.96f;scaleY=.96f;PressFeedback.press(context,Haptics.Kind.BUTTON) }
    if(event.actionMasked==MotionEvent.ACTION_UP||event.actionMasked==MotionEvent.ACTION_CANCEL){scaleX=1f;scaleY=1f}
    return super.onTouchEvent(event)
  }
}

/** A real controller in a phone bezel; deck content retains a phone's design height. */
class PhoneFrame(context:Context) : FrameLayout(context) {
  private val screen=object:FrameLayout(context) {override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {}}
  var designHeight:Float?=null
  var content:View?=null
    set(value) { screen.removeAllViews();field=value;value?.let { screen.addView(it) };requestLayout() }
  init {
    background=roundedBackground(Colors.hex("#16161b"),20f,Colors.hex("#3b3b46"))
    screen.setBackgroundColor(Color.BLACK);screen.clipToOutline=true;addView(screen)
  }
  override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
    val inset=max(4*resources.displayMetrics.density,height*.045f)
    background=roundedBackground(Colors.hex("#16161b"),height*.16f).apply {setStroke(max(1,(2*resources.displayMetrics.density).toInt()),Colors.hex("#3b3b46"))}
    screen.background=roundedBackground(Color.BLACK,max(0f,height*.16f-inset*.8f))
    screen.place(inset,inset,width-inset*2,height-inset*2)
    content?.let { child ->
      if(screen.width<=0||screen.height<=0)return@let
      val h=designHeight?.times(resources.displayMetrics.density)?:screen.height.toFloat()
      val scale=screen.height/h
      child.pivotX=0f;child.pivotY=0f;child.scaleX=scale;child.scaleY=scale
      child.place(0f,0f,screen.width/scale,h)
    }
  }
  companion object {
    fun fit(r:RectF,ratio:Float=2.17f):RectF {
      val w=min(r.width(),r.height()*ratio);val h=w/ratio
      return RectF(r.centerX()-w/2,r.centerY()-h/2,r.centerX()+w/2,r.centerY()+h/2)
    }
  }
}

/** White benefit symbols stay monochrome instead of becoming platform emoji. */
internal class BenefitIcon(context:Context,private val symbol:String,colors:List<String>):View(context) {
  private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.WHITE}
  init {background=GradientDrawable(GradientDrawable.Orientation.TL_BR,colors.map(Colors::hex).toIntArray()).apply {cornerRadius=11*resources.displayMetrics.density}}
  override fun onDraw(canvas:Canvas) {
    super.onDraw(canvas);val c=canvas;c.save();c.scale(width/36f,height/36f)
    val p=Path()
    when(symbol) {
      "ϟ"->{p.moveTo(20f,7f);p.lineTo(11f,20f);p.lineTo(18f,20f);p.lineTo(15f,29f);p.lineTo(26f,15f);p.lineTo(19f,15f);p.close();c.drawPath(p,paint)}
      "♥"->{p.moveTo(18f,28f);p.cubicTo(5f,19f,7f,9f,13f,9f);p.cubicTo(16f,9f,17f,11f,18f,13f);p.cubicTo(19f,11f,20f,9f,23f,9f);p.cubicTo(29f,9f,31f,19f,18f,28f);c.drawPath(p,paint)}
      else->{
        p.moveTo(27f,19f);p.cubicTo(29f,11f,23f,7f,17f,8f);p.cubicTo(5f,9f,6f,25f,17f,27f);p.cubicTo(25f,29f,23f,23f,21f,22f);p.cubicTo(19f,19f,24f,22f,27f,19f);p.close()
        val holes=Path();for((x,y)in listOf(13f to 14f,19f to 12f,24f to 16f,11f to 20f))holes.addCircle(x,y,1.7f,Path.Direction.CW)
        p.op(holes,Path.Op.DIFFERENCE);c.drawPath(p,paint)
      }
    };c.restore()
  }
}
