package controller.plus

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

class PixelBurstTest {
  @Test fun fiveStylesHaveTheSameIdsTitlesAndProBoundary() {
    assertEquals(listOf("off","pixels","stars","hearts","coins"),PixelFX.entries.map {it.id})
    assertEquals(listOf("Off","Pixels","Stars","Hearts","Coins"),PixelFX.entries.map {it.title})
    assertEquals(listOf(PixelFX.OFF),PixelFX.entries.filter {!it.pro})
    assertEquals(PixelFX.OFF,PixelFX.from("removed-setting"));assertEquals(PixelFX.OFF,PixelFX.from(null))
    for(style in PixelFX.entries)assertEquals(style,PixelFX.from(style.id))
  }
  @Test fun recipesMatchIosAndScaleInDesignUnits() {
    val expected=listOf(listOf(12f,7f,120f,230f,620f,.6f),listOf(6f,11f,90f,170f,120f,.6f),listOf(3f,15f,70f,120f,-60f,.9f),listOf(2f,15f,220f,280f,760f,.75f))
    for((i,style) in PixelFX.entries.drop(1).withIndex()) {
      val s=PixelBurst.spec(style,1f);assertEquals(expected[i],listOf(s.count.toFloat(),s.size,s.minSpeed,s.maxSpeed,s.gravity,s.life))
      val large=PixelBurst.spec(style,3f);assertEquals(s.size*3,large.size);assertEquals(s.gravity*3,large.gravity);assertEquals(s.life,large.life)
      assertEquals(PixelBurst.spec(style,.5f),PixelBurst.spec(style,.1f))
      val bits=PixelBurst.emit(0f,0f,0xff804020.toInt(),style,1f,0,true,Random(7));assertEquals(s.count,bits.size)
      for(bit in bits){assertTrue(hypot(bit.vx,bit.vy) in s.minSpeed..s.maxSpeed);assertTrue(atan2(bit.vy,bit.vx) in s.minAngle..s.maxAngle)}
    }
  }
  @Test fun pixelsUseThreeShadesAndSizesWithoutChangingTheShell() {
    val c=0xff804020.toInt();val bits=PixelBurst.emit(20f,30f,c,PixelFX.PIXELS,1f,0,true,Random(3))
    assertEquals(listOf(c,0xffac836e.toInt(),0xff603018.toInt()),bits.take(3).map {it.color})
    assertEquals(listOf(7f,5.25f,8.75f),bits.take(3).map {it.size})
    assertEquals(listOf(0,1,2,3),listOf(12,15,13,14).map(PixelBurst::dpadColour))
  }
  @Test fun spritesMatchIosAndHeartsKeepTheirAspectRatio() {
    assertEquals(listOf("..X..","..X..","XXWXX","..X..","..X.."),PixelBurst.star)
    assertEquals(listOf(".XX.XX.","XWXXXXX","XXXXXXX",".XXXXX.","..XXX..","...X..."),PixelBurst.heart)
    assertEquals(listOf(".OOOO.","OYYYYO","OYWYYO","OYWYYO","OYYYYO",".OOOO."),PixelBurst.coin)
    val heart=PixelBurst.emit(0f,0f,0xff00ff00.toInt(),PixelFX.HEARTS,1f,0,true).first()
    assertEquals(0xffff4f8b.toInt(),heart.color);assertEquals(15f*6/7,heart.height)
  }
  @Test fun sampledArcAndFadeMatchTheIosTiming() {
    val b=PixelBurst.Bit(PixelFX.PIXELS,10f,20f,7f,-1,100f,-200f,620f,.6f,0)
    assertEquals(10f to 20f,b.position(0f))
    val (x,y)=b.position(.3f);assertEquals(40f,x,.0001f);assertEquals(20-60+.5f*620*.09f,y,.0001f)
    assertEquals(1f,b.alpha(.27f),.0001f);assertEquals(.5f,b.alpha(.435f),.0001f);assertEquals(0f,b.alpha(.6f),.0001f)
  }
  @Test fun offAndDisabledSystemAnimationsEmitNothing() {
    for(style in PixelFX.entries)assertTrue(PixelBurst.emit(0f,0f,0,style,1f,0,false).isEmpty())
    assertTrue(PixelBurst.emit(0f,0f,0,PixelFX.OFF,1f,0,true).isEmpty())
  }
}
