package controller.plus

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.*
import kotlin.random.Random

/** Press effects, independent of the controller's finish and shell animation setting. */
enum class PixelFX(val id: String, val title: String) {
  OFF("off", "Off"), PIXELS("pixels", "Pixels"), STARS("stars", "Stars"), HEARTS("hearts", "Hearts"), COINS("coins", "Coins");
  val pro get() = this != OFF
  companion object { fun from(id: String?) = entries.firstOrNull { it.id == id } ?: OFF }
}

/** The iOS PixelBurst recipes, in view pixels (unit = pixels per design unit). */
object PixelBurst {
  data class Spec(val count: Int, val size: Float, val minSpeed: Float, val maxSpeed: Float,
    val gravity: Float, val life: Float, val minAngle: Float, val maxAngle: Float)
  fun spec(style: PixelFX, unit: Float): Spec {
    val k = max(.5f, unit); val pi = PI.toFloat()
    return when (style) {
      PixelFX.PIXELS -> Spec(12, 7*k, 120*k, 230*k, 620*k, .6f, -pi, pi)
      PixelFX.STARS -> Spec(6, 11*k, 90*k, 170*k, 120*k, .6f, -pi, pi)
      PixelFX.HEARTS -> Spec(3, 15*k, 70*k, 120*k, -60*k, .9f, -pi/2-.6f, -pi/2+.6f)
      PixelFX.COINS -> Spec(2, 15*k, 220*k, 280*k, 760*k, .75f, -pi/2-.35f, -pi/2+.35f)
      PixelFX.OFF -> Spec(0, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
    }
  }
  val star = listOf("..X..", "..X..", "XXWXX", "..X..", "..X..")
  val heart = listOf(".XX.XX.", "XWXXXXX", "XXXXXXX", ".XXXXX.", "..XXX..", "...X...")
  val coin = listOf(".OOOO.", "OYYYYO", "OYWYYO", "OYWYYO", "OYYYYO", ".OOOO.")
  fun lighter(color: Int, amount: Float): Int {
    fun channel(shift: Int): Int {
      val c = (color ushr shift) and 255
      return (if (amount >= 0) c + (255-c)*amount else c*(1+amount)).roundToInt().coerceIn(0,255)
    }
    return (color and -0x1000000) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
  }
  fun dpadColour(direction: Int) = when (direction) {12 -> 0; 15 -> 1; 13 -> 2; else -> 3}
  data class Bit(val style: PixelFX, val x: Float, val y: Float, val size: Float, val color: Int,
    val vx: Float, val vy: Float, val gravity: Float, val life: Float, val began: Long) {
    val height get() = if (style == PixelFX.HEARTS) size*6/7 else size
    fun alpha(t: Float) = if(t < life*.45f) 1f else ((life-t)/(life*.55f)).coerceIn(0f,1f)
    // Core Animation's eight straight segments along the ballistic arc.
    fun position(t: Float): Pair<Float,Float> {
      val step = (t/life*8).coerceIn(0f,8f); val a = floor(step)*life/8; val b = min(life,a+life/8)
      fun yAt(v:Float) = y+vy*v+.5f*gravity*v*v
      return (x+vx*t) to (yAt(a)+(yAt(b)-yAt(a))*(step-floor(step)))
    }
  }
  fun emit(x: Float, y: Float, color: Int, style: PixelFX, unit: Float, began: Long,
    animations: Boolean, random: Random = Random.Default): List<Bit> {
    if (!animations || style == PixelFX.OFF) return emptyList()
    val s = spec(style, unit)
    val shades = listOf(color, lighter(color,.35f), lighter(color,-.25f))
    return List(s.count) { i ->
      val angle = s.minAngle+random.nextFloat()*(s.maxAngle-s.minAngle)
      val speed = s.minSpeed+random.nextFloat()*(s.maxSpeed-s.minSpeed)
      val tint = when(style) {PixelFX.PIXELS -> shades[i%3]; PixelFX.STARS -> lighter(color,.45f); PixelFX.HEARTS -> 0xffff4f8b.toInt(); else -> color}
      Bit(style,x,y,s.size*if(style==PixelFX.PIXELS)listOf(1f,.75f,1.25f)[i%3] else 1f,
        tint,cos(angle)*speed,sin(angle)*speed,s.gravity,s.life,began)
    }
  }
}

/** Draw last, over controls and LCD. No bitmap scaling or smoothing touches the controller. */
class PixelBursts {
  private val bits = mutableListOf<PixelBurst.Bit>()
  private val paint = Paint() // no antialiasing, filtering or blur on pixel art
  internal val count get() = bits.size
  fun clear() = bits.clear()
  fun emit(x:Float,y:Float,color:Int,style:PixelFX,unit:Float,now:Long) {
    bits.addAll(PixelBurst.emit(x,y,color,style,unit,now,ValueAnimator.areAnimatorsEnabled()))
  }
  fun draw(c:Canvas,now:Long):Boolean {
    if (!ValueAnimator.areAnimatorsEnabled()) { clear(); return false }
    bits.removeAll { (now-it.began)/1000f >= it.life }
    for (bit in bits) {
      val t = max(0f,(now-bit.began)/1000f); val (x,y) = bit.position(t); val fade = bit.alpha(t)
      val rows = when(bit.style) { PixelFX.STARS -> PixelBurst.star; PixelFX.HEARTS -> PixelBurst.heart; PixelFX.COINS -> PixelBurst.coin; else -> null }
      if (rows == null) {
        paint.color=bit.color;paint.alpha=(((bit.color ushr 24) and 255)*fade).roundToInt()
        c.drawRect(x-bit.size/2,y-bit.height/2,x+bit.size/2,y+bit.height/2,paint)
      } else {
        val cell = bit.size/rows[0].length
        rows.forEachIndexed { row, text -> text.forEachIndexed { col, ch -> if(ch != '.') {
          paint.color = when(bit.style) {
            PixelFX.COINS -> when(ch) {'O' -> 0xffc98a00.toInt(); 'W' -> 0xfffff6c4.toInt(); else -> 0xffffd23f.toInt()}
            PixelFX.HEARTS -> if(ch=='W')bit.color else PixelBurst.lighter(bit.color,-.08f)
            else -> bit.color
          }
          paint.alpha=(255*fade*if(bit.style==PixelFX.STARS&&ch=='X').85f else 1f).roundToInt()
          val left=x-bit.size/2+col*cell;val top=y-bit.height/2+row*cell
          c.drawRect(left,top,left+cell,top+cell,paint)
        } } }
      }
    }
    return bits.isNotEmpty()
  }
}
