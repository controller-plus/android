package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LegacySurfaceTest {
  private fun parts(v: JSONObject): List<JSONObject> {
    val out=mutableListOf<JSONObject>()
    fun walk(n: JSONObject) { out.add(n);n.objects("children").forEach(::walk) }
    walk(v.getJSONObject("surface").getJSONObject("root"));return out
  }
  @Test fun longPlayerNamesNeverChangeKeyBoundsAndAllChoicesRemainReachable() {
    val names=listOf("MMMMWWWWMMMMWWWWMMMMWWWW","Ben","Cy")
    val v=JSONObject().put("kind","secret-role").put("role","Vampire").put("clue","Find a player.")
      .put("choices",JSONArray((0 until 64).map { JSONObject().put("id","p$it").put("label",names[it%3]).put("event","accuse") }))
    val seen=mutableSetOf<String>()
    val pageCount=parts(LegacySurface.adapt(v)!!).first {it.has("pages")}.getJSONObject("pages").getInt("count")
    for(page in 0 until pageCount) {
      val adapted=LegacySurface.adapt(v,choicePage=page)!!
      val normalized=GameSurfaceModel.normalizeSurface(adapted.getJSONObject("surface"))!!
      assertTrue(GameSurfaceModel.hasSecret(normalized))
      val choices=parts(adapted).flatMap { it.objects("keys") }.filter { it.optString("id").startsWith("choice-") }
      seen.addAll(choices.map { it.getJSONObject("payload").getString("target") })
      assertTrue(choices.all { it.optString("event")=="accuse" })
      for((pw,ph) in listOf(320f to 568f,390f to 844f,430f to 932f,768f to 1024f)) for((w,h) in listOf(pw to ph,ph to pw)) {
        val layout=GameSurfaceModel.layoutSurface(normalized,ScreenFit.fitting(w,h))
        for(p in layout.parts) for(k in GameSurfaceModel.keyGrid(p.node,p.rect)) {
          val r=k.rect
          if(k.key.optString("id").startsWith("choice-"))assertTrue("Player labels need the available key width",r.w>=layout.content.w*.4f)
          assertTrue("$w x $h $r",r.w>0 && r.h>0 && r.x>=layout.content.x && r.y>=layout.content.y && r.x+r.w<=layout.content.x+layout.content.w+.01f && r.y+r.h<=layout.content.y+layout.content.h+.01f)
        }
      }
    }
    assertEquals((0 until 64).map { "p$it" }.toSet(),seen)
    v.put("submitted",true)
    assertTrue(parts(LegacySurface.adapt(v)!!).flatMap {it.objects("keys")}.filter {it.optString("id").startsWith("choice-")}.all {it.optBoolean("disabled")})
  }
  /** A quiz or a vote from any engine: the answer goes back as `choice`, a role's as `choose`, unless
   *  the game names its own event. Engines write every field, so an empty event is none. */
  @Test fun answersSendTheirEvent() {
    val long = "answer-the-question-of-this-round-with-your-hand"; assertEquals(48, long.length)
    val choices = JSONArray(listOf("", null, long).mapIndexed { i, e -> JSONObject().put("id", "c$i").put("label", "C").apply { if (e != null) put("event", e) } })
    fun events(v: JSONObject): List<String> {
      val all = mutableListOf<String>()
      fun walk(n: JSONObject) { n.objects("keys").filter { it.optString("id").startsWith("choice-") }.forEach { all += it.optString("event") }; n.objects("children").forEach(::walk) }
      walk(GameSurfaceModel.normalizeSurface(LegacySurface.adapt(v)!!.getJSONObject("surface"))!!.getJSONObject("root")); return all
    }
    assertEquals(listOf("choice", "choice", long), events(JSONObject().put("kind", "choices").put("choices", choices)))
    assertEquals(listOf("choose", "choose", long), events(JSONObject().put("kind", "secret-role").put("choices", choices)))
    assertEquals(listOf("vote", "vote", long), events(JSONObject().put("kind", "choices").put("event", "vote").put("choices", choices)))
    val sent = parts(LegacySurface.adapt(JSONObject().put("kind", "choices").put("text", "Mars?").put("submitted", true).put("status", "Your answer is in.").put("choices", choices))!!)
    assertEquals("Your answer is in.", sent.first { it.optString("type") == "lcd" }.optString("sub"))
  }
  @Test fun legacyDrawingUsesRealCanvasToolsAndTheBundledKeyboard() {
    val v=JSONObject().put("kind","drawing").put("phase","play").put("artist",true).put("prompt","A castle")
    val artist=parts(LegacySurface.adapt(v)!!)
    assertEquals("Draw: A castle",artist.first {it.optString("type")=="lcd"}.optString("text"))
    assertTrue(artist.first {it.optString("type")=="canvas"}.optBoolean("enabled"))
    val tools=artist.flatMap {it.objects("keys")}
    assertEquals(6,tools.count {it.optString("tool")=="color"})
    assertTrue(tools.any {it.optString("tool")=="clear"})
    v.put("artist",false)
    val guess=parts(LegacySurface.adapt(v)!!)
    assertFalse(guess.first {it.optString("type")=="canvas"}.optBoolean("enabled"))
    assertTrue(guess.first {it.optString("type")=="lcd"}.optBoolean("entry"))
    assertEquals("guess",guess.first {it.optString("type")=="keyboard"}.getJSONObject("submit").optString("event"))
    v.put("submitted",true)
    assertFalse(parts(LegacySurface.adapt(v)!!).any {it.optString("type")=="keyboard"})
  }
  @Test fun keypadKeepsTheServerDialsAndUsesTheSameHoldButton() {
    val v=JSONObject("""{"kind":"keypad","phase":"play","fragment":{"order":["MOON","STAR"]}}""")
    val shared=JSONObject().put("dials",JSONArray(listOf(1,2,3,4)))
    val parts=parts(LegacySurface.adapt(v,shared,selectedDial=2)!!)
    val dials=parts.flatMap {it.objects("keys")}.filter {it.optString("id").startsWith("dial-")}
    assertEquals(listOf("1","2","3","4"),dials.map {it.optString("label")})
    assertTrue(dials[2].optBoolean("selected"))
    assertTrue(parts.first {it.optString("type")=="lcd"}.optString("text").contains("2. STAR"))
    v.put("phase","sync")
    val hold=parts(LegacySurface.adapt(v)!!).flatMap {it.objects("keys")}.single()
    assertEquals(0,hold.getInt("button"));assertEquals("pulse",hold.getString("id"))
  }
  @Test fun portraitReadoutsWrapLongNamesWithNormalLetterProportions() {
    val text="Waiting for\nMMMMWWWWMMMMWWWWMMMMWWWW"
    val desc=GameSurfaceModel.normalizeSurface(JSONObject().put("v",1).put("root",JSONObject().put("type","column")
      .put("children",JSONArray().put(JSONObject().put("type","lcd").put("text",text)).put(JSONObject().put("type","keys")
        .put("keys",JSONArray().put(JSONObject().put("id","ready").put("label","READY")))))))!!
    for((w,h)in listOf(320f to 568f,390f to 844f,430f to 932f,768f to 1024f)) {
      val lcd=GameSurfaceModel.layoutSurface(desc,ScreenFit.fitting(w,h)).parts.first {it.node.optString("type")=="lcd"}
      val glass=GameSurfacePaint.lcdGeometry(lcd.rect,lcd.menu).glass
      assertTrue("Portrait padding must leave the LCD useful for text",glass.w-GameSurfacePaint.lcdPadding(glass)*2>=glass.w*.8f)
    }
    for(width in listOf(100f,180f,280f,400f)) {
      val fit=WrappedText.fit(text,width,400f,78f,breakLongWords=true) { word,size -> word.length*size*.72f }
      assertEquals(text.filterNot {it.isWhitespace()},fit.lines.joinToString("").filterNot {it.isWhitespace()})
      assertEquals("Tall LCDs must wrap instead of squeezing letters",1f,fit.scaleX,.001f)
      assertTrue(fit.height<=400.01f)
    }
  }
}
