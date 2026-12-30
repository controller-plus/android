package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.min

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
    dots.forEach { assertTrue(within(it.rect, glass)); assertEquals(8f, it.rect.w); assertEquals(8f, it.rect.h); assertEquals("in the middle of the strip's one row", glass.cy, it.rect.cy, .01f) }
    assertEquals(14f, dots[1].rect.x - dots[0].rect.x, .01f)
    val role = GameSurfaceModel.normalizeSurface(demos.getJSONObject("vampire").getJSONObject("view").getJSONObject("surface"))!!
    val roleLayout = GameSurfaceModel.layoutSurface(role, ScreenFit.fitting(915f, 412f))
    assertEquals(1, roleLayout.parts.count { it.menu })
    assertFalse(roleLayout.parts.first().menu)
    assertTrue(GameSurfaceModel.hasSecret(role)); assertFalse(GameSurfaceModel.hasSecret(desc))
  }
  private fun layout(name: String, fit: ScreenFit, density: Float = 1f) =
    GameSurfaceModel.layoutSurface(GameSurfaceModel.normalizeSurface(demos.getJSONObject(name).getJSONObject("view").getJSONObject("surface"))!!, fit, density)
  /** A game's screen is a controller of its own: a body with black all round it, whose parts stay where a touch
   *  is never the system's. */
  @Test fun everyScreenIsABodyWithBlackRoundIt() {
    val phones = listOf(ScreenFit.fitting(874f, 402f), ScreenFit.fitting(568f, 320f), ScreenFit.fitting(841f, 701f),
      // A cutout, rounded corners, and gesture edges on all three sides.
      ScreenFit.fitting(2400f, 1080f, left = 120f, right = 90f, bottom = 96f, corner = 110f, plasticLeft = 110f, plasticRight = 0f, plasticBottom = 0f))
    for (name in listOf("deck-after", "vault-after", "vampire-after", "trackpad-after", "quiz", "artist", "guess", "reveal")) for (fit in phones) {
      val l = layout(name, fit); val plate = l.plate; val at = "$name ${fit.width} x ${fit.height}"
      assertTrue("$at: $plate", plate.x >= 8 && plate.y >= 8 && plate.x + plate.w <= fit.width - 8 && plate.y + plate.h <= fit.height - 8)
      assertEquals("$at: in the middle", fit.width / 2, plate.cx, .01f)
      for (p in l.parts) {
        assertTrue("$at: ${p.node.optString("type")} leaves the body", within(p.rect, l.content))
        assertTrue("$at: under a system edge", p.rect.x >= fit.controls.left - .01f && p.rect.x + p.rect.w <= fit.controls.right + .01f && p.rect.y + p.rect.h <= fit.controls.bottom + .01f)
      }
    }
  }
  /** The deck: wide keys that fill the body, the page's name large between the two page keys. */
  @Test fun deckKeysFillTheBodyAndThePageKeysStandBesideTheDisplay() {
    for ((w, h) in listOf(874f to 402f, 800f to 360f, 640f to 360f, 568f to 320f)) for (name in listOf("deck-after", "deck-zoom-after")) {
      val fit = ScreenFit.fitting(w, h); val l = layout(name, fit); val at = "$name $w x $h"
      val (previous, next) = l.parts.filter { it.node.optString("shape") == "paddle" }; val lcd = l.parts.single { it.node.optString("type") == "lcd" }
      assertTrue(at, previous.rect.x + previous.rect.w < lcd.rect.x && lcd.rect.x + lcd.rect.w < next.rect.x)
      assertTrue("$at: the display takes the room between them", lcd.rect.w > l.content.w * .6f)
      for (p in listOf(previous, next)) l.keyGrid(p).single().rect.let { r -> assertTrue("$at: page key $r", min(r.w, r.h) * fit.scale >= 43.99f) }
      val keys = l.keyGrid(l.parts.single { it.node.optString("shape") == "screen" }).map { it.rect }
      for (r in keys) assertTrue("$at: $r", r.h <= r.w * 1.1f + .01f && r.w <= r.h * 1.75f + .01f)
      assertTrue("$at: the keys fill the width", keys.maxOf { it.x + it.w } - keys.minOf { it.x } > l.content.w * .85f)
    }
  }
  /** The drawing screen: the word to draw keeps the height its game asked for, and the brushes take a second
   *  column instead of shrinking in one. */
  @Test fun aTrayTakesAnotherColumnBeforeTheDisplayGivesUpItsHeight() {
    for ((w, h) in listOf(874f to 402f, 915f to 412f, 844f to 390f, 800f to 360f)) {
      val fit = ScreenFit.fitting(w, h); val l = layout("artist", fit); val at = "$w x $h"
      assertEquals("$at: the display", 92f, l.parts.single { it.node.optString("type") == "lcd" }.rect.h, .01f)
      for (p in l.parts.filter { it.node.optString("type") == "keys" }) {
        val keys = l.keyGrid(p).map { it.rect }
        assertEquals("$at: ${keys.size} keys", 2, keys.map { it.x }.distinct().size - if (keys.size % 2 == 1) 1 else 0)
        for (r in keys) assertTrue("$at: $r", r.w * fit.scale >= 43.99f && within(r, p.rect))
      }
    }
  }
  /** On a nearly square screen (a foldable opened) keys may be up to a quarter taller than wide, and never wider
   *  than a word needs; a deck takes the columns that make its keys largest. */
  @Test fun nearlySquareScreensUseTheSameWidthRule() {
    for ((w, h) in listOf(841f to 701f, 951f to 669f)) for (name in listOf("deck", "deck-after", "deck-zoom-after", "vault-after")) {
      val l = layout(name, ScreenFit.fitting(w, h)); assertTrue(l.roomy)
      val part = l.parts.single { it.node.optString("shape") == "screen" }; val keys = l.keyGrid(part).map { it.rect }
      for ((i, r) in keys.withIndex()) {
        assertTrue("$name $w x $h: $r", r.h <= r.w * 1.25f + .01f && r.w <= r.h * 1.75f + .01f && within(r, part.rect))
        for (other in keys.drop(i + 1)) assertFalse("$name $w x $h", overlap(r, other))
      }
      val plain = GameSurfaceModel.keyGrid(part.node, part.rect, l.minimumKey).map { it.rect }
      assertTrue("$name $w x $h: at least as large as on a phone", keys.sumOf { (it.w * it.h).toDouble() } >= plain.sumOf { (it.w * it.h).toDouble() } - .1)
    }
    assertFalse(layout("deck", ScreenFit.fitting(874f, 402f)).roomy)
  }
  /** Neighbours never differ: the longest name of a grid sets the size of every name in it. */
  @Test fun aGridHasOneLabelSize() {
    val measure = { word: String, size: Float -> word.length * size * .6f }
    fun keys(vararg names: String, icon: Boolean = true) = names.map { GameSurfaceModel.Key(JSONObject().put("label", it).apply { if (icon) put("icon", "home") }, GameSurfaceModel.Box(0f, 0f, 150f, 90f)) }
    assertEquals(19f, GameSurfacePaint.gridLabel(keys("Mute", "Play"), measure), 0f)
    val size = GameSurfacePaint.gridLabel(keys("Mute", "Volume all down"), measure)
    assertTrue("$size", size < 19f && measure("VOLUME ALL DOWN", size) <= 134f)
    assertEquals("never below 12", 12f, GameSurfacePaint.gridLabel(keys("A very long name for one key"), measure), 0f)
    assertEquals("keys without a picture have their own size", 19f, GameSurfacePaint.gridLabel(keys("A very long name for one key", icon = false), measure), 0f)
  }
  /** The controller's name never covers a display that has words of its own. */
  @Test fun aScreenWithWordsSaysItselfWhatItIs() {
    fun says(root: JSONObject) = GameSurfaceModel.hasWords(GameSurfaceModel.normalizeSurface(surface(root))!!)
    for (name in listOf("deck-after", "vampire-after", "trackpad-after", "quiz", "guess")) assertTrue(name, GameSurfaceModel.hasWords(GameSurfaceModel.normalizeSurface(demos.getJSONObject(name).getJSONObject("view").getJSONObject("surface"))!!))
    val keys = JSONObject().put("type", "keys").put("keys", JSONArray().put(JSONObject().put("id", "a").put("label", "GO")))
    val timer = JSONObject().put("type", "lcd").put("timer", JSONObject().put("left", 10).put("total", 10))
    assertFalse(says(keys))
    assertFalse(says(JSONObject().put("type", "column").put("children", JSONArray().put(timer).put(keys))))
    assertTrue(says(JSONObject().put("type", "column").put("children", JSONArray().put(timer).put(JSONObject().put("type", "lcd").put("sub", "Hold")))))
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
