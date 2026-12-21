package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class PortFeaturesTest {
  private fun key(value:JSONObject):JSONObject {
    val raw=JSONObject().put("v",1).put("root",JSONObject().put("type","keys").put("shape","screen").put("keys",JSONArray().put(value)))
    return GameSurfaceModel.normalizeSurface(raw)!!.getJSONObject("root").getJSONArray("keys").getJSONObject(0)
  }
  @Test fun fillNeedsABooleanAndAValidColor(){
    assertTrue(key(JSONObject().put("fill",true).put("color","#22b46b")).optBoolean("fill"))
    for(color in listOf<Any>("red",42,JSONObject.NULL))assertFalse(key(JSONObject().put("fill",true).put("color",color)).has("fill"))
    for(fill in listOf<Any>("true",1,false))assertFalse(key(JSONObject().put("fill",fill).put("color","#22b46b")).has("fill"))
  }
  @Test fun badgesTrimAndRejectInvalidLengthsAndTypes(){
    assertEquals("LIVE 1:02:11",key(JSONObject().put("badge","  LIVE 1:02:11 ")).getString("badge"))
    assertEquals("x".repeat(12),key(JSONObject().put("badge","x".repeat(13))).getString("badge"))
    for(badge in listOf<Any>(" ",123,true,JSONObject.NULL))assertFalse(key(JSONObject().put("badge",badge)).has("badge"))
    assertEquals("alert",key(JSONObject().put("badgeTone","alert")).getString("badgeTone"))
    assertEquals("good",key(JSONObject().put("badgeTone","good")).getString("badgeTone"))
    for(tone in listOf("normal","bad","ALERT"))assertFalse(key(JSONObject().put("badgeTone",tone)).has("badgeTone"))
  }
  @Test fun gesturesAreFilteredAndDeduplicated(){
    val clean=key(JSONObject().put("gestures",JSONArray(listOf("hold","wrong",7,"double","hold",true))))
    assertEquals("[\"hold\",\"double\"]",clean.getJSONArray("gestures").toString())
    assertFalse(key(JSONObject().put("gestures","hold")).has("gestures"))
    assertFalse(key(JSONObject().put("gestures",JSONArray(listOf("wrong",false)))).has("gestures"))
  }
  @Test fun catalogMatchesIosIdsAndFreeBoundary(){
    val expected="classic brick graphite snow sand slate olive camo blue-camo desert-camo snow-camo urban-camo pixel-camo pixel-blue night-camo pink-camo gold chrome solid-gold rose-gold black-gold gunmetal cube-camo gold-camo pixel-cube royal pop-camo super-purple eight-bit cube spice robot-white midnight-six red-visor arcade swirl indigo cherry tangerine sunflower lagoon cobalt grape-soda flamingo lime-soda teal-pop plum-mustard forest coral mint bubblegum lavender peach woodgrain carbon crystal atomic ice smoke neon afterglow galaxy lava synthwave aurora rainbow split-neon fire jungle".split(" ")
    assertEquals(expected,PadTheme.all.map {it.id})
    assertEquals(expected.take(7),PadTheme.all.filter {!it.pro}.map {it.id})
    val report=ControllerSetting("finish","Finish","Look",PadTheme.all.map {it.id to it.name},{"classic"}){}.report()!!
    assertEquals(69,report.getJSONArray("options").length())
    assertEquals("▲︎▼︎ MOVE   ◀︎▶︎ SHELF   ✓ CHOOSE   ↩ BACK",FinishCatalog.menu({"classic"},{},{}).navigationHint)
  }
  @Test fun everyPackHasBoundedDeterministicPcmForEachKeyKind(){
    assertEquals("off click retro bubble laser coin chiptune mechanical wood drums typewriter chime toy".split(" "),PressFeedback.Sound.entries.map {it.id})
    assertEquals(listOf("off","click","retro"),PressFeedback.Sound.entries.filter {!it.pro}.map {it.id})
    for(pack in PressFeedback.Sound.entries.filter {it.pro})for((k,kind) in listOf(Haptics.Kind.BUTTON,Haptics.Kind.DPAD,Haptics.Kind.SHOULDER,Haptics.Kind.SMALL).withIndex()) {
      val seconds=when(pack){PressFeedback.Sound.CHIME->.35;PressFeedback.Sound.DRUMS->listOf(.12,.14,.22,.06)[k];PressFeedback.Sound.COIN->.16;PressFeedback.Sound.LASER,PressFeedback.Sound.TOY->.13;PressFeedback.Sound.BUBBLE->.08;else->.06}
      val samples=KeyWaveform.samples(pack,kind)
      assertEquals((44100*seconds).toInt(),samples.size);assertEquals(0f,samples.first());assertTrue(abs(samples.last())<.003)
      assertTrue(samples.all {it.isFinite()&&abs(it)<=1});assertTrue(samples.any {abs(it)>.02})
      assertArrayEquals(samples,KeyWaveform.samples(pack,kind),0f)
      assertEquals(44+samples.size*2,KeyWaveform.wav(pack,kind).size)
    }
  }
  @Test fun pricesUseStoreTextAndIsoPeriods(){
    assertEquals("€3,49 a month",BillingPeriod.price("€3,49","P1M"))
    assertEquals("a week",BillingPeriod.phrase("P1W"));assertEquals("a week",BillingPeriod.phrase("P7D"))
    assertEquals("a year",BillingPeriod.phrase("P1Y"));assertEquals("every 3 months",BillingPeriod.phrase("P3M"))
    assertEquals("a day",BillingPeriod.phrase("P1D"));assertEquals("every 1 year 6 months",BillingPeriod.phrase("P1Y6M"))
    assertEquals("₹299.00",BillingPeriod.price("₹299.00",null))
    assertNull(BillingPeriod.phrase("garbage"));assertNull(BillingPeriod.phrase("P0M"));assertNull(BillingPeriod.phrase("P"))
  }
}
