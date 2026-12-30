package controller.plus

import org.junit.Assert.*
import org.junit.Test

class LCDReadoutTest {
  private val values=listOf("W".repeat(24),"Developer server · Mobile data · 9999 ms",
    "A very long game name with wide WWW letters and twenty four players", "W".repeat(20),
    "N3 · Connection dropped. Reconnecting · attempt 9999 · trying the developer game server. Keep the game open.")
  @Test fun worstCaseReadoutsKeepEveryWordInsideEveryGlassSlot() {
    for((w,h) in listOf(88f to 18f,140f to 25f,220f to 36f,320f to 48f,500f to 90f))for(value in values) {
      fun measure(s:String,size:Float)=s.sumOf {if(it=='W') .9 else .65}.toFloat()*size
      val fit=WrappedText.fit(value,w,h,13f,measure=::measure)
      assertEquals(value.replace(Regex("\\s+")," "),fit.lines.joinToString(" "))
      assertTrue("$w × $h: $value",fit.height<=h+.01f)
      fit.lines.forEach {assertTrue(measure(it,fit.size)*fit.scaleX<=w+.01f)}
      assertFalse(fit.lines.any {it.contains('…')})
    }
  }

  /** The wide display of a game's own wheel or flight stick: a driving line and one message line. */
  @Test fun aGamesTwoLinesFillItsWideDisplay() {
    assertEquals(listOf("128 KM/H","BOOST READY"),DashReadout.rows(listOf(" 128 KM/H ","BOOST READY","")))
    assertEquals(listOf("","RING 4 OF 12"),DashReadout.rows(listOf("  ","RING 4 OF 12")))
    assertEquals(3,DashReadout.rows(listOf("1","2","3","4")).size);assertEquals(20,DashReadout.rows(listOf("X".repeat(30))).single().length)
    for(nothing in listOf(emptyList(),listOf(""),listOf(" ","","  ")))assertEquals(emptyList<String>(),DashReadout.rows(nothing))
    for(count in 1..3) {
      assertEquals(1f,(0 until count).sumOf {DashReadout.share(count,it).toDouble()}.toFloat(),.0001f)
      // Letters never taller than their row, and the first line the largest.
      val sizes=(0 until count).map {i->assertTrue(DashReadout.most(count,i)<.8f);DashReadout.share(count,i)*DashReadout.most(count,i)}
      assertTrue("$count lines: $sizes",sizes.drop(1).all {it<sizes[0]})
    }
    assertTrue(DashReadout.share(2,0)>DashReadout.share(2,1))
  }

  @Test fun aLongLineOnTheWideDisplayGetsSmallerLetters() {
    // The pixel letters: about .7 of their size across, rounded to whole dots.
    fun width(letters:Int)={size:Float->letters*kotlin.math.ceil(size*.7f)}
    for(letters in 1..20)for(room in listOf(180f,320f,640f)) {
      val size=DashReadout.size(60f,room,width(letters))
      assertTrue("$letters letters in $room: $size",width(letters)(size)<=room*1.01f&&size<=60f)
      if(letters*42<=room)assertEquals(60f,size,0f) else assertTrue("$letters letters in $room use the room: $size",width(letters)(size)>room*.85f)
    }
  }
}
