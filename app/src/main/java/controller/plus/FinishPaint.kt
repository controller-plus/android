package controller.plus

import android.graphics.*
import android.os.Build
import kotlin.math.*

/** Materials are baked into the shell sprite; only the light effects draw each frame. */
internal object FinishPaint {
  private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
  /** Shell light is above the body and below every control, including the LCD. */
  /** [layout] maps the shell's layout units onto the canvas and [layoutWidth] is the layout's width:
   *  the units a glossy sweep runs in (LookTilt.sweep), moved along by [light] while the phone moves. */
  fun shell(c: Canvas, out: Path, theme: PadTheme, width: Float, height: Float, time: Long, density: Float, layout: Matrix? = null, layoutWidth: Float = width, light: LookLight = LookLight()) {
    when (theme.fx) {
      PadTheme.FX.NEON -> drawNeon(c, out, theme, time, density)
      PadTheme.FX.RAINBOW -> {
        fxPaint.reset();fxPaint.isAntiAlias=true;fxPaint.style=Paint.Style.STROKE;fxPaint.strokeWidth=4*density
        fxPaint.shader=SweepGradient(width/2f,height/2f,theme.accent.toIntArray(),null).apply {
          setLocalMatrix(Matrix().apply { setRotate(time%5000/5000f*360,width/2f,height/2f) })
        }
        c.drawPath(out,fxPaint);fxPaint.shader=null
      }
      PadTheme.FX.CRYSTAL, PadTheme.FX.AFTERGLOW, PadTheme.FX.INDIGO, PadTheme.FX.SHEEN -> drawSheen(c,out,theme,width,height,time,layout,layoutWidth,light)
      else -> {}
    }
  }

  /** A stroke with a soft halo (hardware shadows for paths need Android 9; older phones get layered strokes). */
  private fun glowStroke(c: Canvas, path: Path, color: Int, width: Float, blur: Float) {
    fxPaint.reset()
    fxPaint.isAntiAlias = true
    fxPaint.style = Paint.Style.STROKE
    fxPaint.strokeCap = Paint.Cap.ROUND
    fxPaint.strokeJoin = Paint.Join.ROUND
    if (Build.VERSION.SDK_INT >= 28) {
      fxPaint.color = color
      fxPaint.strokeWidth = width
      fxPaint.setShadowLayer(blur, 0f, 0f, color)
      c.drawPath(path, fxPaint)
      fxPaint.clearShadowLayer()
    } else {
      for (k in 3 downTo 1) {
        fxPaint.color = Colors.alpha(color, 0.12f)
        fxPaint.strokeWidth = width + blur * k * 0.6f
        c.drawPath(path, fxPaint)
      }
      fxPaint.color = color
      fxPaint.strokeWidth = width
      c.drawPath(path, fxPaint)
    }
  }

  private fun cycle(colors: List<Int>, t: Float): Int {
    if (colors.size < 2) return colors.firstOrNull() ?: Color.WHITE
    val x = t * (colors.size - 1)
    val i = min(colors.size - 2, floor(x).toInt())
    return Colors.mix(colors[i], colors[i + 1], x - i)
  }

  private fun drawNeon(c: Canvas, out: Path, theme: PadTheme, time: Long, density: Float) {
    // A light runs around the outline, and the whole rim breathes through the accent colours.
    val hue = cycle(theme.accent, (time % 6000) / 6000f)
    glowStroke(c, out, hue, 2.5f * density, 10f * density)
    val measure = PathMeasure(out, true)
    val t = (time % 4500) / 4500f
    val len = measure.length
    val segment = Path()
    measure.getSegment(0.94f * t * len, (0.06f + 0.94f * t) * len, segment, true)
    glowStroke(c, segment, Color.WHITE, 5f * density, 8f * density)
  }

  private fun drawSheen(c: Canvas, out: Path, theme: PadTheme, width: Float, height: Float, time: Long, layout: Matrix?, layoutWidth: Float, light: LookLight) {
    val w = width.toFloat()
    val h = height.toFloat()
    c.save()
    c.clipPath(out)
    fxPaint.reset()
    fxPaint.isAntiAlias = true
    // Light sweeping across the shell: LookTilt.sweep's band, the same on every platform, in layout
    // units. A matte shell has no gloss for it to run along (LookColour); Afterglow's bands stay.
    if (!theme.matte) {
      val band = LookTilt.sweep(time, layoutWidth, light, theme.fx)
      val tint = Colors.hex(band.tint) and 0xffffff
      fxPaint.shader = LinearGradient(band.x0, band.y0, band.x1, band.y1, intArrayOf(tint, (band.alpha shl 24) or tint, tint), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        .apply { if (layout != null) setLocalMatrix(layout) }
      c.drawRect(0f, 0f, w, h, fxPaint)
    }
    if (theme.fx == PadTheme.FX.AFTERGLOW) {
      // Slowly drifting colour bands (9 s each way).
      val p = (time % 18000) / 9000f
      val k = if (p <= 1f) p else 2f - p
      val sx = 0.6f * k * w
      val sy = (1f - 0.6f * k) * h
      val colors = (theme.accent.map { Colors.alpha(it, 0.16f) } + Color.TRANSPARENT).toIntArray()
      fxPaint.shader = LinearGradient(sx, sy, w, 0f, colors, null, Shader.TileMode.CLAMP)
      c.drawRect(0f, 0f, w, h, fxPaint)
    }
    fxPaint.shader = null
    c.restore()
  }


  fun texture(c: Canvas, pen: Pen, layout: PadLayout, theme: PadTheme) {
    if (theme.texture == PadTheme.Texture.NONE) return
    c.save(); c.clipPath(pen.dev(layout.bodyPath()))
    var seed = 0x9e3779b97f4a7c15UL.toLong()
    fun rand(): Float { seed = seed * 6364136223846793005L + 1442695040888963407L; return (seed ushr 33).toFloat() / 2147483648f }
    when (theme.texture) {
      PadTheme.Texture.WOOD -> {
        val inset = if (layout.complete) 126f else 75f
        val x = (layout.grips.firstOrNull()?.peak?.x ?: layout.dpad.x) + inset
        val y = layout.topDip + 6
        val w = max(0f, (layout.grips.lastOrNull()?.peak?.x ?: layout.face.x) - inset - x)
        val h = max(60f, layout.lcd.top - layout.topDip - 12)
        val band = Path().apply { addRoundRect(x,y,x+w,y+h,14f,14f,Path.Direction.CW) }
        pen.linear(c,band,intArrayOf(Colors.hex("#7a4a26"),Colors.hex("#5c341a"),Colors.hex("#3f2210")),0f,y,0f,y+h)
        c.save();c.clipPath(pen.dev(band))
        repeat(22) { i ->
          val yy=y+i/22f*h;val wave=rand()*4+2;val phase=rand()*6
          val line=Path().apply { moveTo(x,yy);var xx=x;while(xx<x+w){xx+=8;lineTo(xx,yy+sin(xx/40+phase)*wave)} }
          pen.stroke(c,line,Colors.alpha(Color.BLACK,.12f+rand()*.14f),.8f+rand()*1.4f)
        }
        c.restore();pen.inner(c,band,0f,2f,3f,Colors.alpha(Color.BLACK,.6f))
      }
      PadTheme.Texture.CARBON -> {
        var y=0f;var row=0
        while(y<layout.height) {
          var x=if(row%2==0)0f else -6f
          while(x<layout.width) {
            pen.fillPath(c,Path().apply { addRect(x,y,x+6,y+6,Path.Direction.CW) },Colors.alpha(Color.WHITE,.05f))
            pen.fillPath(c,Path().apply { addRect(x+6,y,x+12,y+6,Path.Direction.CW) },Colors.alpha(Color.BLACK,.18f))
            x+=12
          }
          y+=6;row++
        }
      }
      PadTheme.Texture.CAMO -> LookPattern.camo(c, pen, RectF(0f, 0f, layout.width, layout.height), theme.pattern)
      PadTheme.Texture.DIGITAL -> LookPattern.pixels(c, pen, RectF(0f, 0f, layout.width, layout.height), theme.pattern)
      // Metal's light is drawn in the pad's effect pass (LookPattern.metal), so it can follow the tilt.
      else -> {}
    }
    c.restore()
  }

  fun body(c: Canvas, outline: Path, theme: PadTheme, width: Float, height: Float, seconds: Float) {
    if(theme.fx !in listOf(PadTheme.FX.GALAXY,PadTheme.FX.LAVA,PadTheme.FX.SYNTHWAVE,PadTheme.FX.AURORA))return
    c.save();c.clipPath(outline)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG);val unit=min(width,height)
    fun blob(hex:String,alpha:Float,size:Float,x:Float,y:Float,toX:Float,toY:Float,duration:Float,stretch:Boolean=false) {
      val k=(1-cos(seconds/duration*PI)).toFloat()*.5f
      val cx=(x+(toX-x)*k)*width;val cy=(y+(toY-y)*k)*height
      val color=Colors.hex(hex);val radius=unit*size*.7071f
      c.save();if(stretch)c.scale(1.8f,.6f,cx,cy)
      paint.shader=RadialGradient(cx,cy,radius,intArrayOf(Colors.alpha(color,alpha),Colors.alpha(color,0f)),null,Shader.TileMode.CLAMP)
      c.drawCircle(cx,cy,radius,paint);paint.shader=null;c.restore()
    }
    when(theme.fx) {
      PadTheme.FX.GALAXY -> {
        blob("#7c4dff",.45f,1.2f,.25f,.4f,.45f,.6f,14f)
        blob("#00b0ff",.3f,1f,.8f,.3f,.6f,.65f,17f)
        blob("#ff4081",.22f,.8f,.55f,.85f,.7f,.4f,19f)
        repeat(140) { i ->
          val phase=(seconds*.18f+i*.371f)%1
          paint.color=Colors.alpha(Color.WHITE,(1-phase)*.8f)
          val x=((i*73.71f)%1000)/1000*width;val y=((i*113.37f)%1000)/1000*height-phase*12
          c.drawCircle(x,y,unit*(.0024f+(i%13)/12f*.0095f),paint)
        }
      }
      PadTheme.FX.LAVA -> {
        val colors=listOf("#ff3d00","#ffb300","#ff6e40","#ff9100","#dd2c00")
        for(i in colors.indices) {val x=listOf(.15f,.4f,.65f,.85f,.5f)[i];val y=listOf(.7f,.3f,.8f,.35f,.95f)[i]
          blob(colors[i],.55f,listOf(.7f,.55f,.65f,.5f,.8f)[i],x,y,1-x*.8f,1-y*.7f,listOf(11f,9f,13f,10f,15f)[i])}
      }
      PadTheme.FX.AURORA -> {
        for((i,color) in listOf("#69f0ae","#40c4ff","#b388ff").withIndex())
          blob(color,.38f,1.3f,listOf(.2f,.55f,.85f)[i],.35f,listOf(.6f,.25f,.45f)[i],.5f,listOf(12f,15f,18f)[i],true)
      }
      PadTheme.FX.SYNTHWAVE -> {
        val r=unit*.3f;val cy=height*.42f;val horizon=height*.62f
        paint.shader=LinearGradient(0f,cy-r,0f,cy+r,intArrayOf(Colors.alpha(Colors.hex("#ffe259"),.35f),Colors.alpha(Colors.hex("#ff2e88"),.35f)),null,Shader.TileMode.CLAMP)
        c.drawCircle(width/2,cy,r,paint);paint.shader=null
        paint.strokeWidth=1.5f*height/450;paint.color=Colors.alpha(Colors.hex("#ff2e88"),.55f)
        for(i in -12..12)c.drawLine(width/2+i*width*.02f,horizon,width/2+i*width*.16f,height,paint)
        paint.color=Colors.alpha(Colors.hex("#00e5ff"),.5f)
        repeat(8) { i ->val y=horizon+(i+(seconds/.9f)%1)*(height-horizon)/8;c.drawLine(0f,y,width,y,paint) }
      }
      else -> {}
    }
    c.restore()
  }
}
