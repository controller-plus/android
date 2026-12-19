package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MixMatchTest {
  @Test fun matchedFreeOrderAndAtomicParts() {
    assertEquals(ControllerLook.free,PadTheme.all.filter {!it.pro}.map {it.id})
    for(t in PadTheme.all) {
      val l=ControllerLook.matched(t.id);assertTrue(l.valid);assertEquals(t.id,l.finish);assertEquals(t.pro,l.needsPro)
      for(id in ControllerLook.rowIDs) {
        val v=when(id){"look-screen"->"paper";"look-effect"->if(l.effect=="none")"sheen" else "none";else->if(t.id=="classic")"brick" else "classic"}
        assertEquals("mix",l.changed(id,v).finish);assertTrue(l.changed(id,v).needsPro)
      }
    }
    val brick=ControllerLook.matched("brick")
    val set=JSONObject();ControllerLook.rowIDs.forEach {set.put(it,brick[it])}
    assertEquals(brick,ControllerLook.matched("classic").applying(set))
    assertNull(brick.applying(JSONObject().put("look-body","snow").put("look-buttons","#ffffff,bad")))
    assertNull(brick.applying(JSONObject().put("look-screen",42)))
    assertEquals(brick,brick.applying(JSONObject().put("future-look-row","ignored")))
    assertEquals(ControllerLook.matched("classic"),ControllerLook.matched("classic_dual"))
  }
  @Test fun strictCustomGrammarAndWireLimits() {
    assertTrue(ControllerLook.valid("look-body","#abc012"));assertFalse(ControllerLook.valid("look-body","#ABC012"))
    assertTrue(ControllerLook.valid("look-buttons","#ffffff,#000000,#ff0000,#00ff00"))
    for(v in listOf("#fff","#ffffff,","#ffffff,#ffffff,#ffffff","#ffffff,#ffffff,#ffffff,#ffffff,","none"))assertFalse(v,ControllerLook.valid("look-buttons",v))
    for(id in ControllerLook.rowIDs)for(option in ControllerLook.matched("classic").options(id)){assertTrue(option.first.length<=32);assertTrue(option.second.length<=48)}
  }
  @Test fun allNewScreensHaveSevenToOneContrast() {
    fun hex(v:String)=(0xff000000L or v.drop(1).toLong(16)).toInt()
    for(s in ControllerLook.screens)assertTrue(s.id,LookContrast.ratio(hex(s.glass),hex(s.ink))>=7)
  }
  @Test fun surpriseAlwaysBuildsAValidMixAndSavedValuesValidate() {
    repeat(300) {val l=ControllerLook.surprise();assertTrue(l.valid);assertEquals("mix",l.finish);assertEquals(l,ControllerLook.from(l.json()))}
    assertNull(ControllerLook.from(JSONObject().put("body","classic")))
    assertNull(ControllerLook.from(ControllerLook.matched("classic").json().put("effect",false)))
    assertEquals("A name",LookStore.clean("  A name  "))
    assertEquals(24,LookStore.clean("x".repeat(40)).length)
  }
  @Test fun customMetadataIsOnlyAdvertisedOnItsOwnRow() {
    val l=ControllerLook.matched("classic")
    for(id in ControllerLook.rowIDs) {
      val row=ControllerSetting(id,"Part","Choose a part",l.options(id),{l[id]},custom=if(id=="look-body")"color" else if(id=="look-buttons")"colors4"else null) {}
      assertNotNull(row.report());assertEquals(id in listOf("look-body","look-buttons"),row.report()!!.has("custom"))
    }
    var changed=""
    val row=ControllerSetting("look-buttons","Buttons","Colours",l.options("look-buttons"),{l.buttons},custom="colors4"){changed=it}
    row.set("#ffffff,#000000,#ff0000,#00ff00");assertEquals("#ffffff,#000000,#ff0000,#00ff00",changed)
    row.set("#fff");assertEquals("#ffffff,#000000,#ff0000,#00ff00",changed)
  }
}
