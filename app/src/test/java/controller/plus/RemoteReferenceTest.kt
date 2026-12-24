package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

/** Golden numbers exported by the public browser renderer, never by the Android port. */
class RemoteReferenceTest {
  @Test fun landscapeKeepsPortraitFaceKeySize() {
    for((w,h)in listOf(390f to 844f,430f to 932f))for(hand in listOf("right","left")) {
      val config=RemoteConfig(hand,labels=listOf("Swing","Feed"))
      val portrait=RemoteLayout(w,h,config=config);val landscape=RemoteLayout(h,w,config=config)
      assertEquals(portrait.aRadius,landscape.aRadius,.001f)
      assertEquals(portrait.bRadius,landscape.bRadius,.001f)
    }
  }
  @Test fun geometryMatchesBrowserReference() {
    val fixture=JSONObject(javaClass.getResource("/remote-v5-layout.json")!!.readText()).getJSONArray("cases")
    for(i in 0 until fixture.length()) {
      val f=fixture.getJSONObject(i);val ref=f.getJSONObject("layout");val shell=f.getJSONObject("shell")
      val tag="${f.getInt("width")}x${f.getInt("height")} ${f.getString("hand")} ${f.getInt("buttons")} ${f.getBoolean("stick")}"
      val l=RemoteLayout(f.getDouble("width").toFloat(),f.getDouble("height").toFloat(),config=RemoteConfig(f.getString("hand"),f.getInt("buttons"),f.getBoolean("stick")))
      fun near(name:String,want:Double,actual:Float)=assertEquals("$tag: $name",want,actual.toDouble(),.002)
      val x=shell.getDouble("x");val y=shell.getDouble("y")
      near("shell x",x,l.left);near("shell width",shell.getDouble("width"),l.w)
      near("scale",ref.getDouble("scale"),l.scale)
      fun rect(name:String,actual:DesignRect,inset:Double=0.0) {
        val r=ref.getJSONObject(name)
        near("$name left",x+r.getDouble("x")+inset,actual.left);near("$name top",y+r.getDouble("y")+inset,actual.top)
        near("$name width",r.getDouble("width")-2*inset,actual.width());near("$name height",r.getDouble("height")-2*inset,actual.height())
      }
      rect("header",l.lcd,7.0);rect("aim",l.aim);rect("deck",l.deck)
      near("deck radius",ref.getJSONObject("deck").getDouble("radius"),l.deckRadius)
      val key=ref.getJSONObject("keys");val keyWidth=(key.getDouble("width")-18)/4
      val order=if(l.config.hand=="left")listOf(l.menuKey,l.motionKey,l.pageKey,l.centerKey)else listOf(l.centerKey,l.pageKey,l.motionKey,l.menuKey)
      order.forEachIndexed {j,k->
        near("key $j x",x+key.getDouble("x")+j*(keyWidth+6),k.left);near("key $j y",y+key.getDouble("y"),k.top)
        near("key $j width",keyWidth,k.width());near("key $j height",44.0,k.height())
      }
      val controls=ref.getJSONObject("controls")
      for((id,p,r)in listOf(Triple("a",l.a,l.aRadius),Triple("b",l.b,l.bRadius),Triple("stick",l.rest,l.stickRadius)))if(controls.has(id)) {
        val c=controls.getJSONObject(id);near("$id x",x+c.getDouble("x"),p.x);near("$id y",y+c.getDouble("y"),p.y);near("$id radius",c.getDouble("size")/2,r)
      }
    }
  }
  @Test fun theBodyHasTheBrowsersOutline() {
    val fixture=JSONObject(javaClass.getResource("/remote-v5-layout.json")!!.readText()).getJSONArray("cases")
    for(i in 0 until fixture.length()) {
      val f=fixture.getJSONObject(i);val shell=f.getJSONObject("shell")
      // SVG path data: H and V are lines that keep one of the two numbers.
      var x=0.0;var y=0.0
      val want=Regex("([MHVLQC])([^MHVLQCZ]*)").findAll(f.getString("outline")).map {part->
        val n=part.groupValues[2].trim().split(Regex("\\s+")).map {it.toDouble()}
        val at=when(part.groupValues[1]) {"H"->listOf(n[0],y);"V"->listOf(x,n[0]);else->n}
        x=at[at.size-2];y=at.last();at
      }.toList()
      val actual=RemoteLayout.outline(shell.getDouble("width").toFloat(),shell.getDouble("height").toFloat())
      assertEquals(want.map {it.size},actual.map {it.size})
      want.zip(actual).forEach {(a,b)->a.zip(b.toList()).forEach {(p,q)->assertEquals("${f.getInt("width")}x${f.getInt("height")}",p,q.toDouble(),.002)}}
    }
  }
  /** The rim is six dp wide, half of it inside the outline. With two keys the deck once covered it. */
  @Test fun theDeckAndBothScreensStayClearOfTheBrightRim() {
    fun points(w:Float,h:Float)=buildList {
      var at=P(0f,0f)
      for((n,row)in RemoteLayout.outline(w,h).withIndex()) {
        val to=(row.indices step 2).map {P(row[it],row[it+1])}
        if(n>0)for(k in 1..40) {
          var q=listOf(at)+to
          while(q.size>1)q=q.zipWithNext {a,b->P(a.x+(b.x-a.x)*k/40,a.y+(b.y-a.y)*k/40)}
          add(q[0])
        }
        at=to.last()
      }
    }
    fun room(p:P,r:DesignRect,radius:Float):Float {
      val dx=abs(p.x-r.centerX())-r.width()/2+radius;val dy=abs(p.y-r.centerY())-r.height()/2+radius
      return hypot(max(dx,0f),max(dy,0f))+min(max(dx,dy),0f)-radius
    }
    for((across,along)in listOf(320f to 568f,360f to 640f,375f to 667f,390f to 844f,412f to 915f,430f to 932f,600f to 960f,820f to 1180f))
      for((w,h)in listOf(across to along,along to across))for(hand in listOf("right","left"))for(buttons in 1..2)for((stick,apart)in listOf(false to false,true to false,true to true)) {
        val l=RemoteLayout(w,h,config=RemoteConfig(hand,buttons,stick,stickApart=apart));val body=points(l.w,l.h)
        val status=l.lcd
        for((name,box,radius)in listOf(Triple("deck",l.deck,l.deckRadius),Triple("status",status,7f),Triple("motion",l.aim,14f))) {
          val least=body.minOf {room(P(it.x+l.left,it.y+l.top),box,radius)}-if(name=="status")7f else 0f
          assertTrue("${w}x$h $hand, $buttons keys, stick $stick, apart $apart: $name has $least",least>=5f)
        }
      }
  }
  /** The stick for the other thumb (a view's stickHand: "other"): the kit's numbers, sideways and
   *  upright (the small keys then two by two beside the stick). */
  @Test fun theOtherThumbsStickMatchesTheKit() {
    val fixture=JSONObject(javaClass.getResource("/remote-apart-layout.json")!!.readText()).getJSONArray("cases")
    var apart=0
    for(i in 0 until fixture.length()) {
      val f=fixture.getJSONObject(i);val ref=f.getJSONObject("layout");val shell=f.getJSONObject("shell")
      val tag="${f.getInt("width")}x${f.getInt("height")} ${f.getString("hand")} ${f.getInt("buttons")}"
      val l=RemoteLayout(f.getDouble("width").toFloat(),f.getDouble("height").toFloat(),config=RemoteConfig(f.getString("hand"),f.getInt("buttons"),true,stickApart=true))
      fun near(name:String,want:Double,actual:Float)=assertEquals("$tag: $name",want,actual.toDouble(),.002)
      val x=shell.getDouble("x");val y=shell.getDouble("y")
      assertEquals(tag,ref.has("pad"),l.stickApart);if(l.stickApart)apart++
      near("scale",ref.getDouble("scale"),l.scale)
      fun rect(name:String,actual:DesignRect,inset:Double=0.0) {
        val r=ref.getJSONObject(name)
        near("$name left",x+r.getDouble("x")+inset,actual.left);near("$name top",y+r.getDouble("y")+inset,actual.top)
        near("$name width",r.getDouble("width")-2*inset,actual.width());near("$name height",r.getDouble("height")-2*inset,actual.height())
      }
      rect("header",l.lcd,7.0);rect("aim",l.aim);rect("deck",l.deck);l.pad?.let {rect("pad",it)}
      val key=ref.getJSONObject("keys")
      if(key.optInt("columns",4)==2) {
        val keyWidth=(key.getDouble("width")-8)/2
        listOf(l.centerKey,l.pageKey,l.motionKey,l.menuKey).forEachIndexed {j,k->near("key $j x",x+key.getDouble("x")+(j%2)*(keyWidth+8),k.left);near("key $j y",y+key.getDouble("y")+(j/2)*52,k.top);near("key $j width",keyWidth,k.width())}
      } else {
        val keyWidth=(key.getDouble("width")-18)/4
        val order=if(l.config.hand=="left")listOf(l.menuKey,l.motionKey,l.pageKey,l.centerKey)else listOf(l.centerKey,l.pageKey,l.motionKey,l.menuKey)
        order.forEachIndexed {j,k->near("key $j x",x+key.getDouble("x")+j*(keyWidth+6),k.left);near("key $j width",keyWidth,k.width())}
      }
      val controls=ref.getJSONObject("controls")
      for((id,p,r)in listOf(Triple("a",l.a,l.aRadius),Triple("b",l.b,l.bRadius),Triple("stick",l.rest,l.stickRadius)))if(controls.has(id)) {
        val c=controls.getJSONObject(id);near("$id x",x+c.getDouble("x"),p.x);near("$id y",y+c.getDouble("y"),p.y);near("$id radius",c.getDouble("size")/2,r)
      }
      if(l.stickApart) {
        // The stick is in the top corner of the far end (upright: the top), as large as a
        // controller's, 40 clear of the screens and keys (Kaan, 13 November 2026), away from FIRE.
        assertTrue(tag,l.rest.y<l.top+l.h/2);assertTrue(tag,(l.rest.x<l.a.x)==(l.config.hand=="right"))
        assertTrue(tag,l.stickRadius*2>=100f);assertEquals(tag,l.wells.size,l.config.buttons+1)
        val near=if(l.config.hand=="right")l.rest.x-l.stickRadius-l.left else l.right-l.rest.x-l.stickRadius
        assertTrue("$tag: in the corner ($near)",near<=30.01f&&l.rest.y-l.stickRadius-l.top<=26.01f)
        for(box in listOf(l.lcd,l.aim,l.deck,l.centerKey,l.pageKey,l.motionKey,l.menuKey)) {
          val across=if(l.config.hand=="right")box.left-(l.rest.x+l.stickRadius) else (l.rest.x-l.stickRadius)-box.right
          val under=box.top-(l.rest.y+l.stickRadius)
          assertTrue("$tag: ${maxOf(across,under)} clear",maxOf(across,under)>=39.99f)
        }
      }
    }
    assertEquals("apart sideways on 844, 932 and 667 wide and upright on 390, 430 and 375; a 568 by 320 or 320 by 568 phone keeps the stick on the deck",24,apart)
  }
  @Test fun aGameThatPutsTheStickUnderTheOtherThumbIsShownAsItAsks() {
    val view=JSONObject("""{"kind":"remote","stick":true,"stickHand":"other","buttons":[{"id":"face.south","label":"Fire"},{"id":"face.east","label":"Jump"}]}""")
    assertEquals(RemoteConfig("right",2,true,listOf("Fire","Jump"),true),RemoteConfig.view(view))
    assertFalse(RemoteConfig.view(JSONObject("""{"kind":"remote","stick":false,"stickHand":"other","buttons":[{"id":"face.south","label":"Fire"}]}""")).stickApart)
    assertFalse(RemoteConfig.view(JSONObject("""{"kind":"remote","stick":true,"buttons":[{"id":"face.south","label":"Fire"}]}""")).stickApart)
  }
}
