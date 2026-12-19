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
}
