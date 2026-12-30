package controller.plus

import android.graphics.*
import kotlin.math.*

/** A static shell material, kept separate from the animated effect pass. */
internal object LookMaterial {
  /** Patterns a printed name is hard to read on. */
  val BUSY=setOf(PadTheme.Texture.CAMO,PadTheme.Texture.DIGITAL,PadTheme.Texture.CARBON)
  /** The pattern leaves out the places in [plain]: the shell's own colour shows there. */
  fun paint(c:Canvas,p:Pen,path:Path,t:PadTheme,plain:List<Path> =emptyList()) {
    if(t.texture==PadTheme.Texture.NONE && t.split==null && Color.alpha(t.bodyTop)==255 && !t.matte)return
    val box=RectF();path.computeBounds(box,true)
    c.save();c.clipPath(p.dev(path))
    t.split?.takeIf {it.size==2}?.forEachIndexed {i,colour->
      val r=RectF(box.left+i*box.width()/2,box.top,box.left+(i+1)*box.width()/2,box.bottom)
      p.linear(c,Kit.rect(r,0f),intArrayOf(Colors.shade(colour,.12f),colour,Colors.shade(colour,-.22f)),0f,box.top,0f,box.bottom,floatArrayOf(0f,.55f,1f))
    }
    var seed=0x9e3779b97f4a7c15UL.toLong()
    fun random():Float {seed=seed*6364136223846793005L+1442695040888963407L;return (seed ushr 33).toFloat()/2147483648f}
    c.save();for(place in plain)c.clipOutPath(p.dev(place))
    when(t.texture) {
      PadTheme.Texture.WOOD->{
        val band=RectF(box.left,box.top+box.height()*.14f,box.right,box.top+box.height()*.40f)
        p.fillPath(c,Kit.rect(band,0f),Colors.hex("#5c341a"));c.save();c.clipPath(p.dev(Kit.rect(band,0f)))
        repeat(22) {i->val y=band.top+i*band.height()/22;val phase=random()*6;val wave=random()*4+2;val line=Path();line.moveTo(band.left,y)
          var x=band.left;while(x<=band.right){line.lineTo(x,y+sin(x/40+phase)*wave);x+=8};p.stroke(c,line,Colors.alpha(Color.BLACK,.2f),1f)};c.restore()
      }
      PadTheme.Texture.CARBON->{var y=box.top;while(y<box.bottom){var x=box.left;while(x<box.right){
        p.fillPath(c,Kit.rect(RectF(x,y,x+6,y+6),0f),Colors.alpha(Color.WHITE,.05f));p.fillPath(c,Kit.rect(RectF(x+6,y,x+12,y+6),0f),Colors.alpha(Color.BLACK,.18f));x+=12};y+=6}}
      PadTheme.Texture.CAMO->LookPattern.camo(c,p,box,t.pattern)
      PadTheme.Texture.DIGITAL->LookPattern.pixels(c,p,box,t.pattern)
      PadTheme.Texture.METAL->{c.save();c.concat(p.m);LookPattern.metal(c,box,path,t,LookLight.REST);c.restore()}
      else->{}
    }
    c.restore()
    if(Color.alpha(t.bodyTop)<255)Kit.circuit(c,p,path)
    // A matte shell's fine grain lies over its pattern (LookColour).
    if(t.matte)LookColour.paintGrain(c,p,path)
    c.restore()
  }
}
