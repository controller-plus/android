package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SurfaceSwitchTypingTest {
  @Test fun replacementRunsAllOldStepsWhenEachThrows() {
    for(failure in 0..3) {
      val calls=mutableListOf<Int>()
      SurfaceSteps.run((0..3).map { i -> {calls.add(i);if(i==failure)throw IllegalStateException("old screen");Unit} })
      calls.add(4);assertEquals(listOf(0,1,2,3,4),calls)
    }
  }
  /** Two quick letters after Shift: the first one ends Shift, so the key under the second finger
   *  has another letter when it lifts. It is the same key, unless the page changed. */
  @Test fun aKeyThatShiftRenamedUnderAFingerIsStillThatKey() {
    val node=JSONObject();val rect=GameSurfaceModel.Box(100f,40f,44f,44f)
    fun key(text:String,kind:String="char",sheet:String="en/letters",at:GameSurfaceModel.Box=rect)=
      GameSurfaceView.Target("board","root/$kind:$text",at,node,board=SurfaceKeyboard.Key(kind,text),sheet=sheet)
    assertTrue(key("I").renamed(key("i")))
    assertFalse("another page",key("i").renamed(key("8",sheet="en/symbols")))
    assertFalse("another key",key("I").renamed(key("o",at=GameSurfaceModel.Box(150f,40f,44f,44f))))
    assertFalse("a control key",key("",kind="shift").renamed(key("a")))
  }
  @Test fun accentChooserStaysInsideAllEdges() {
    val key=SurfaceKeyboard.Key("char","e",listOf("é","è","ê","ë"))
    for(width in listOf(568f,844f,932f))for(x in listOf(8f,width/2,width-50)) {
      val choices=keyboard.alternates(key,GameSurfaceModel.Box(x,200f,44f,44f),GameSurfaceModel.Box(0f,0f,width,320f))
      assertEquals(key.alt,choices.map{it.key.text})
      choices.forEach {assertTrue(it.rect.x>=0);assertTrue(it.rect.x+it.rect.w<=width);assertTrue(it.rect.y>=0);assertTrue(it.rect.y+it.rect.h<200)}
    }
  }

  // Second review (10 November): holding e or o in landscape put accent keys over the quick
  // key, so its ordinary tap chose an accent instead of switching.
  @Test fun accentChooserNeverCoversTheRoundKeysBesideTheLCD() {
    val quick="""{"id":"surface-switch","label":"Use trackpad","icon":"trackpad","event":"surface-switch"}"""
    val tray=(0 until 8).joinToString(",") {"""{"id":"k$it","label":"Delete","event":"keyboard-input"}"""}
    // The desktop's keyboard screen, then the screen of the SDK's browser test of this finding.
    val screens=listOf(
      """{"type":"column","children":[{"type":"row","size":128,"children":[{"type":"lcd","entry":true,"title":"Keyboard","weight":3,"quick":$quick},{"type":"keys","shape":"tile","columns":4,"weight":2,"keys":[$tray]}]},{"type":"keyboard","charset":"text","input":{"event":"keyboard-input"}}]}""",
      """{"type":"column","children":[{"type":"lcd","entry":true,"size":128,"quick":$quick},{"type":"keyboard","charset":"text","input":{"event":"typing"}},{"type":"keys","size":44,"keys":[{"id":"hold","label":"Hold","button":0}]}]}""")
    var choosers=0;var covered=0
    for(root in screens)for((w,h,density) in listOf(Triple(844f,390f,1f),Triple(667f,375f,1f),Triple(2424f,1080f,2.625f)))for(language in listOf("en","fr"))for(shift in listOf(false,true)) {
      val fit=ScreenFit.fitting(w,h);val layout=GameSurfaceModel.layoutSurface(GameSurfaceModel.normalizeSurface(JSONObject().put("v",1).put("id","keyboard").put("root",JSONObject(root)))!!,fit,density)
      // As the view asks: the whole screen, its smallest touch target, and the round keys' targets.
      val screen=GameSurfaceModel.Box(0f,0f,fit.width,fit.height);val minimum=44*density/fit.scale;val round=GameSurfacePaint.roundKeys(layout,minimum)
      assertEquals("MENU and the quick key",2,round.size)
      fun covers(cells:List<SurfaceKeyboard.PlacedKey>)=cells.any {c->round.any {r->c.rect.x<r.x+r.w&&c.rect.x+c.rect.w>r.x&&c.rect.y<r.y+r.h&&c.rect.y+c.rect.h>r.y}}
      val part=layout.parts.first {it.node.optString("type")=="keyboard"}
      for((key,rect) in keyboard.boardKeys(keyboard.boardRows(part.node,language,shift,"letters",language),part.rect,layout.minimumKey).filter {it.key.alt.isNotEmpty()}) {
        val cells=keyboard.alternates(key,rect,screen,minimum,round);choosers++
        if(covers(keyboard.alternates(key,rect,screen,minimum)))covered++
        assertTrue("${key.text}: no accent keys ($w x $h, $language)",cells.isNotEmpty())
        assertFalse("${key.text}: an accent key lies on a round key ($w x $h, $language)",covers(cells))
        assertTrue("${key.text}: inside the screen ($w x $h, $language)",cells.all {it.rect.x>=0&&it.rect.y>=0&&it.rect.x+it.rect.w<=fit.width&&it.rect.y+it.rect.h<=fit.height})
      }
    }
    assertTrue("The round keys were in the way of only $covered of $choosers choosers",covered>0)
  }
  // Second review (10 November): an accent chosen through the spoken "Alternates for e" control
  // typed nothing. The selection kept its opener's kind, which opened the chooser again.
  @Test fun accentChosenThroughSpokenAlternatesTypesThatLetterOnce() {
    val node=JSONObject().put("type","keyboard").put("input",JSONObject().put("event","typing"))
    val held=GameSurfaceView.Target("board","1/char:e",GameSurfaceModel.Box(400f,150f,60f,50f),node,board=SurfaceKeyboard.Key("char","e",listOf("è","é","ê","ë")),label="e")
    // The spoken control the view adds for every key that has alternates.
    val spoken=held.copy(kind="alternates",id=held.id+"/alternates",label="Alternates for e")
    // The view types board keys only; activating an "alternates" target opens the chooser instead.
    fun typing(t:GameSurfaceView.Target)=if(t.kind!="board")emptyList() else
      listOfNotNull(keyboard.liveKey(SurfaceKeyboard.State(),t.board!!).second).map {t.node.getJSONObject("input").getString("event") to it}
    for(opener in listOf(spoken,held)) {
      val events=typing(opener.typed(SurfaceKeyboard.Key("char","é")))
      assertEquals("Typing events after choosing é, opened through ${opener.label}",1,events.size)
      assertEquals("typing",events[0].first);assertEquals("é",events[0].second.getString("text"));assertEquals(0,events[0].second.getInt("deleteBefore"))
    }
    // A held key released without a choice types the key itself.
    assertEquals(listOf("e"),typing(held.typed()).map {it.second.getString("text")})
  }
  // The view cannot be built in a plain test, so its two halves of the above are read from source.
  @Test fun surfaceViewReservesTheRoundKeysAndTypesEveryChoiceAsABoardKey() {
    val source=File("src/main/java/controller/plus/GameSurfaceView.kt").readText()
    val chooser=source.substringAfter("private fun alternateKeys()").substringBefore("?:emptyList()")
    assertTrue("The chooser is placed without the round keys: $chooser",chooser.contains("GameSurfacePaint.roundKeys("))
    val spoken=source.substringAfter("\"alternate\"->{").substringBefore("\n");val held=source.substringAfter("if(accent?.pointer==id){val chosen").substringBefore("\n")
    assertTrue("A tapped or spoken choice keeps its opener's kind: $spoken",spoken.contains("activate(source.typed("))
    assertTrue("A held choice keeps its opener's kind: $held",held.contains("activate(t.typed("))
  }

  private val keyboard=SurfaceKeyboard(JSONObject(File("src/main/assets/surfaces/keyboards.json").readText()))
  @Test fun quickSwitchCancelsContactsAndRepeatsBeforeSending() {
    val source=File("src/main/java/controller/plus/GameSurfaceView.kt").readText()
    val quick=source.substringAfter("\"quick\"->t.key?.let").substringBefore("\"alternates\"")
    assertTrue(quick.indexOf("cancelTouches()")>=0);assertTrue(quick.indexOf("cancelTouches()")<quick.indexOf("emit("))
    val cancel=source.substringAfter("fun cancelTouches() {").substringBefore("private fun emit(")
    assertTrue(cancel.contains("removeCallbacks(it)"));assertTrue(cancel.contains("trackpad.cancel()"));assertTrue(cancel.contains("pointers.clear()"))
  }
  @Test fun optionalSurfaceFieldsAndLegacyDefaults() {
    val root=JSONObject("""{"v":1,"id":"live","root":{"type":"column","children":[{"type":"lcd","quick":{"id":"swap","label":"Use trackpad","icon":"trackpad","event":"swap"}},{"type":"keyboard","input":{"event":"typing"}},{"type":"keys","keys":[{"id":"left","repeat":true,"event":"typing","payload":{"key":"ArrowLeft"}}]}]}}""")
    val children=GameSurfaceModel.normalizeSurface(root)!!.getJSONObject("root").getJSONArray("children")
    assertEquals("swap",children.getJSONObject(0).getJSONObject("quick").getString("event"))
    assertEquals("typing",children.getJSONObject(1).getJSONObject("input").getString("event"))
    assertTrue(children.getJSONObject(2).getJSONArray("keys").getJSONObject(0).getBoolean("repeat"))
    assertFalse(GameSurfaceModel.normalizeSurface(JSONObject("""{"v":1,"id":"game","root":{"type":"keyboard"}}"""))!!.getJSONObject("root").has("input"))
  }
  @Test fun compositionNavigationAndBoundedHistory() {
    var state=SurfaceKeyboard.State()
    repeat(500) {val (next,edit)=keyboard.liveKey(state,SurfaceKeyboard.Key("char","a"));state=next;assertEquals("a",edit!!.getString("text"))}
    assertEquals(64,keyboard.displayText(state).length)
    state=keyboard.liveKey(SurfaceKeyboard.State(),SurfaceKeyboard.Key("char","ㄱ")).first
    val composed=keyboard.liveKey(state,SurfaceKeyboard.Key("char","ㅏ"))
    assertEquals(1,composed.second!!.getInt("deleteBefore"));assertEquals("가",composed.second!!.getString("text"))
    state=keyboard.liveKey(state,SurfaceKeyboard.Key("ArrowLeft")).first
    val moved=keyboard.liveKey(state,SurfaceKeyboard.Key("char","ㅏ"))
    assertEquals(0,moved.second!!.getInt("deleteBefore"))
    assertEquals("Backspace",keyboard.liveKey(SurfaceKeyboard.State(),SurfaceKeyboard.Key("delete")).second!!.getString("key"))
  }
  @Test fun keyboardKeepsReadableLCDAndFourUtilityColumns() {
    val keys=org.json.JSONArray((0 until 8).map {JSONObject().put("id","k$it").put("label","Delete").put("event","typing")})
    val lcd=JSONObject().put("type","lcd").put("weight",3).put("quick",JSONObject().put("id","swap").put("label","Use trackpad").put("icon","trackpad").put("event","swap"))
    val tray=JSONObject().put("type","keys").put("keys",keys).put("shape","tile").put("columns",4).put("weight",2)
    val header=JSONObject().put("type","row").put("size",128).put("children",org.json.JSONArray(listOf(lcd,tray)))
    val board=JSONObject().put("type","keyboard").put("charset","text").put("input",JSONObject().put("event","typing"))
    val raw=JSONObject().put("v",1).put("id","keyboard").put("root",JSONObject().put("type","column").put("children",org.json.JSONArray(listOf(header,board))))
    for((w,h,density) in listOf(Triple(844f,390f,1f),Triple(667f,375f,1f),Triple(2424f,1080f,2.625f))) {
      val fit=ScreenFit.fitting(w,h);val layout=GameSurfaceModel.layoutSurface(GameSurfaceModel.normalizeSurface(raw)!!,fit,density)
      val display=layout.parts.first {it.node.optString("type")=="lcd"}
      assertTrue("The LCD was squeezed at $w x $h",display.rect.w*fit.scale/density>=220f)
      val part=layout.parts.first {it.node.optString("type")=="keys"};val grid=GameSurfaceModel.keyGrid(part.node,part.rect,layout.minimumKey)
      assertEquals(2,grid.map {it.rect.y}.distinct().size);assertEquals(4,grid.map {it.rect.x}.distinct().size)
    }
  }
}
