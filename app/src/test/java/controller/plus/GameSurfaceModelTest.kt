package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs

class GameSurfaceModelTest {
  private val demos=JSONObject(File("src/debug/assets/surfaces/demos.json").readText())
  private val screens=listOf(listOf(874,402,62,21),listOf(956,440,62,21),listOf(844,390,47,21),listOf(667,375,0,0),listOf(915,412,0,0),listOf(1180,820,0,20),listOf(740,360,24,0))
  private fun within(r:GameSurfaceModel.Box,c:GameSurfaceModel.Box)=r.x>=c.x-.01&&r.y>=c.y-.01&&r.x+r.w<=c.x+c.w+.01&&r.y+r.h<=c.y+c.h+.01
  private fun overlap(a:GameSurfaceModel.Box,b:GameSurfaceModel.Box)=a.x<b.x+b.w-.01&&b.x<a.x+a.w-.01&&a.y<b.y+b.h-.01&&b.y<a.y+a.h-.01
  @Test fun everyDemoFitsEveryReferenceScreen() {
    demos.keys().forEach {name->val d=GameSurfaceModel.normalizeSurface(demos.getJSONObject(name).getJSONObject("view").getJSONObject("surface"))!!
      for((w,h,side,bottom)in screens) {
        val fit=ScreenFit.fitting(w.toFloat(),h.toFloat(),left=side.toFloat(),right=side.toFloat(),bottom=bottom.toFloat())
        val layout=GameSurfaceModel.layoutSurface(d,fit)
        assertTrue(layout.content.w>0&&layout.content.h>0)
        for(p in layout.parts) {
          assertTrue("$name ${p.node.optString("type")} $w x $h",within(p.rect,layout.content))
          assertTrue(p.rect.w>=40&&p.rect.h>=40)
          if(p.node.optString("type")=="canvas")assertTrue(abs(p.rect.w/p.rect.h-p.node.f("aspect"))<.01)
          if(p.node.optString("type")=="keys") {
            val tray=GameSurfaceModel.keyTray(p.node,p.rect);val keys=GameSurfaceModel.keyGrid(p.node,p.rect)
            assertTrue(within(tray,p.rect));keys.forEach{assertTrue(within(it.rect,tray));assertTrue(it.rect.w >= (if(p.node.optString("shape")=="paddle") 24 else 30) && it.rect.h>=30)}
            for(i in keys.indices)for(j in i+1 until keys.size)assertFalse(overlap(keys[i].rect,keys[j].rect))
          }
        }
        for(i in layout.parts.indices)for(j in i+1 until layout.parts.size)assertFalse(overlap(layout.parts[i].rect,layout.parts[j].rect))
      }
    }
  }
  private fun surface(root:JSONObject)=JSONObject().put("v",1).put("id","test").put("root",root)
  @Test fun validationLimits() {
    assertNull(GameSurfaceModel.normalizeSurface(null))
    assertNull(GameSurfaceModel.normalizeSurface(surface(JSONObject().put("type","iframe"))))
    assertNull(GameSurfaceModel.normalizeSurface(surface(JSONObject().put("type","lcd")).put("v",2)))
    assertNull(GameSurfaceModel.normalizeSurface(surface(JSONObject().put("type","lcd")).put("v","1")))
    val input=surface(JSONObject().put("type","column").put("children",JSONArray().put(JSONObject().put("type","lcd").put("title","T".repeat(500)).put("size",99999)).put(JSONObject().put("type","keys").put("keys",JSONArray().put(JSONObject().put("id","a").put("color","red").put("button",99)))).put(JSONObject().put("type","script"))))
    val clean=GameSurfaceModel.normalizeSurface(input)!!.getJSONObject("root").getJSONArray("children")
    assertEquals(2,clean.length());assertEquals(80,clean.getJSONObject(0).getString("title").length);assertEquals(2000,clean.getJSONObject(0).getInt("size"))
    val key=clean.getJSONObject(1).getJSONArray("keys").getJSONObject(0);assertFalse(key.has("color"));assertFalse(key.has("button"))
    var deep=JSONObject().put("type","lcd");repeat(7){deep=JSONObject().put("type","row").put("children",JSONArray().put(deep))};assertNull(GameSurfaceModel.normalizeSurface(surface(deep)))
    val keyboard=GameSurfaceModel.normalizeSurface(surface(JSONObject().put("type","keyboard").put("slots",99).put("charset","emoji")))!!.getJSONObject("root")
    assertEquals(24,keyboard.getInt("slots"));assertEquals("letters",keyboard.getString("charset"))
    assertNull(GameSurfaceModel.color("#123"));assertEquals("#123456ab",GameSurfaceModel.color("#123456ab"))
  }
  @Test fun budgetsAndDefaults() {
    val root=JSONObject().put("type","row").put("children",JSONArray(List(20){JSONObject().put("type","keys").put("keys",JSONArray(List(40){i->JSONObject().put("id",i)}))}))
    val n=GameSurfaceModel.normalizeSurface(surface(root))!!
    var count=0
    fun walk(v:JSONObject){count++;count+=v.objects("keys").size;v.objects("children").forEach{walk(it)}}
    walk(n.getJSONObject("root"));assertTrue(count<=160)
    val c=GameSurfaceModel.normalizeSurface(surface(JSONObject().put("type","canvas")))!!.getJSONObject("root")
    assertEquals("stroke",c.getString("event"));assertTrue(c.getBoolean("enabled"));assertEquals(1.5,c.getDouble("aspect"),0.0)
  }
  @Test fun timerCountsFromReceiptAndStopsAtZero() {
    val t=JSONObject().put("left",42)
    assertEquals(40.5,GameSurfaceModel.timerLeft(t,1000,2500),0.0)
    assertEquals(42.0,GameSurfaceModel.timerLeft(t,1000,0),0.0)
    assertEquals(0.0,GameSurfaceModel.timerLeft(t,1000,99999),0.0)
  }
  @Test fun loneBuzzerIs190WhileOtherRoundKeysStayAt96() {
    fun keys(n: Int) = JSONObject().put("shape", "round").put("keys", JSONArray(List(n) { JSONObject().put("id", "$it") }))
    val space = GameSurfaceModel.Box(0f, 0f, 800f, 400f)
    val lone = GameSurfaceModel.keyGrid(keys(1), space).single().rect
    assertEquals(190f, lone.w); assertEquals(lone.w, lone.h)
    assertEquals(space.cx, lone.cx); assertEquals(space.cy, lone.cy)
    GameSurfaceModel.keyGrid(keys(4), space).forEach { assertEquals(96f, it.rect.w); assertEquals(it.rect.w, it.rect.h) }
  }
  @Test fun deckPagesAndOneMenuUseTheLcdGeometry() {
    val desc = GameSurfaceModel.normalizeSurface(demos.getJSONObject("deck").getJSONObject("view").getJSONObject("surface"))!!
    val layout = GameSurfaceModel.layoutSurface(desc, ScreenFit.fitting(915f, 412f, left = 24f, right = 24f))
    val lcd = layout.parts.single { it.menu }
    val dots = GameSurfacePaint.pageDots(lcd.rect, lcd.node, lcd.menu)
    val glass = GameSurfacePaint.lcdGeometry(lcd.rect, lcd.menu).glass
    assertEquals(3, dots.size); assertEquals(listOf(true, false, false), dots.map { it.selected })
    dots.forEach { assertTrue(within(it.rect, glass)); assertEquals(6f, it.rect.w); assertEquals(6f, it.rect.h) }
    assertEquals(10f, dots[1].rect.x - dots[0].rect.x)
    val role = GameSurfaceModel.normalizeSurface(demos.getJSONObject("vampire").getJSONObject("view").getJSONObject("surface"))!!
    val roleLayout = GameSurfaceModel.layoutSurface(role, ScreenFit.fitting(915f, 412f))
    assertEquals(1, roleLayout.parts.count { it.menu })
    assertFalse(roleLayout.parts.first().menu)
    assertTrue(GameSurfaceModel.hasSecret(role)); assertFalse(GameSurfaceModel.hasSecret(desc))
  }
  @Test fun drawingToolsKeepNumericWidthsAndScreensKeepDigits() {
    val keys = JSONObject().put("type", "keys").put("shape", "screen").put("keys", JSONArray()
      .put(JSONObject().put("tool", "width").put("value", 8))
      .put(JSONObject().put("label", "7").put("value", 7)))
    val clean = GameSurfaceModel.normalizeSurface(surface(keys))!!.getJSONObject("root").getJSONArray("keys")
    assertTrue(clean.getJSONObject(0).get("value") is Number)
    assertEquals("7", clean.getJSONObject(1).get("value"))
  }
}
