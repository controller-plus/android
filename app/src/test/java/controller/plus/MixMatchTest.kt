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
  private fun hex(v:String)=(0xff000000L or v.drop(1).toLong(16)).toInt()
  @Test fun allNewScreensHaveSevenToOneContrast() {
    for(s in ControllerLook.screens)assertTrue(s.id,LookContrast.ratio(hex(s.glass),hex(s.ink))>=7)
  }
  /** BRAKE, GAS and THROTTLE: light print stays as it is, only print darker than its shell is darkened. */
  @Test fun aPrintedNameNeverComesCloserToItsShell() {
    fun darker(c: Int) = (0xff shl 24) or listOf(16, 8, 0).sumOf { (((c ushr it) and 255) * 7 / 10) shl it }
    for ((shell, print, light) in listOf(Triple("#b9b6ae", "#625e76", false), Triple("#4b5638", "#e6dcc0", true), Triple("#202226", "#c9ccd2", true),
      Triple("#d87ea3", "#5a1f3a", false), Triple("#d8d3c9", "#22202a", false), Triple("#4a5536", "#e3c470", true), Triple("#e2574b", "#fff3ea", true))) {
      assertEquals("$print on $shell", light, LookContrast.printsLight(hex(print), hex(shell)))
      val shown = if (light) hex(print) else darker(hex(print))
      assertTrue("$print on $shell", LookContrast.ratio(shown, hex(shell)) >= LookContrast.ratio(hex(print), hex(shell)))
    }
  }
  /** L, R and SELECT as a game's big keys have the shell's colour and no letter colour of their own. */
  @Test fun aWordOnAShellColouredKeyCanAlwaysBeRead() {
    val dark = hex("#26222e"); val white = hex("#ffffff")
    for ((cap, ink) in listOf("#ffffff" to dark, "#e4e1da" to dark, "#ffd23f" to dark, "#33333b" to white, "#000000" to white, "#8a1f24" to white)) assertEquals(cap, ink, LookContrast.capInk(hex(cap), hex("#808080")))
    // A see-through cap has the colour of the well that shows through it.
    val glass = hex("#ffffff") and 0x00ffffff or (0x20 shl 24)
    assertEquals(white, LookContrast.capInk(glass, hex("#101014"))); assertEquals(dark, LookContrast.capInk(glass, hex("#f2f0ea")))
    for (r in 0..255 step 15) for (g in 0..255 step 15) for (b in 0..255 step 15) {
      val cap = (0xff shl 24) or (r shl 16) or (g shl 8) or b
      assertTrue(LookContrast.hex(cap), LookContrast.ratio(LookContrast.capInk(cap, 0), cap) >= 3)
    }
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
  /** The picture on a dark rubber key is its only colour, on whatever colour a finish or a player gives the keys:
   *  lighter on a dark key, darker on a light one, and the key's own ink where the colour itself cannot be seen. */
  @Test fun aKeysPictureCanAlwaysBeSeen() {
    fun grey(v: Int) = (0xff shl 24) or (v shl 16) or (v shl 8) or v
    val desktop = listOf("#3fcf72", "#ffb52e", "#5a95ff", "#ff5a52", "#e9e6df").map { hex(it) }
    for (ground in (0..255 step 5).map(::grey) + listOf("#1b1b1f", "#4a5d33", "#3456aa", "#f4e9d0", "#c8102e", "#ffd21e").map { hex(it) }) for (colour in desktop) {
      val ink = if (LookContrast.light(ground)) hex("#26232c") else hex("#f3efe6")
      val shown = LookContrast.legible(colour, ground, ink)
      assertTrue(LookContrast.hex(colour) + " on " + LookContrast.hex(ground), shown == ink || LookContrast.ratio(shown, ground) >= 3)
    }
    val dark = hex("#26262b"); val light = grey(245); val amber = hex("#ffb52e")
    assertTrue("lighter on a dark key", LookContrast.luminance(LookContrast.legible(amber, dark, 0)) > LookContrast.luminance(amber))
    assertTrue("darker on a light one", LookContrast.luminance(LookContrast.legible(amber, light, 0)) < LookContrast.luminance(amber))
    assertEquals("a dark colour stays itself on a light key", hex("#8a1d16"), LookContrast.legible(hex("#8a1d16"), light, 0))
  }
}
