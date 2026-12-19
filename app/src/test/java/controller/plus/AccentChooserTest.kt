package controller.plus

import controller.plus.GameSurfaceModel.Box
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.*

/**
 * Where the painted accent keys go. They sit above their key, inside the screen, and slide
 * sideways rather than lie on a control the caller reserves (the round keys beside the LCD).
 * The cases of the SDK's tests/accent-chooser.test.mjs, and positions from its accentKeys.
 */
class AccentChooserTest {
  private val keyboard=SurfaceKeyboard(JSONObject(File("src/main/assets/surfaces/keyboards.json").readText()))
  private fun key(n:Int)=SurfaceKeyboard.Key("char","e",listOf("é","è","ê","ë","ē","ė","ę").take(n))
  private fun overlap(a:Box,b:Box)=a.x<b.x+b.w&&a.x+a.w>b.x&&a.y<b.y+b.h&&a.y+a.h>b.y
  private fun plain(n:Int,rect:Box,bounds:Box)=keyboard.alternates(key(n),rect,bounds).map {it.rect}
  private fun avoiding(n:Int,rect:Box,bounds:Box,avoid:List<Box>)=keyboard.alternates(key(n),rect,bounds,44f,avoid).map {it.rect}

  @Test fun withoutReservedControlsTheChooserIsCentredAboveItsKey() {
    val cells=plain(3,Box(400f,150f,60f,50f),Box(0f,0f,844f,390f))
    assertEquals(3,cells.size)
    assertEquals("centred on the key",430f,(cells.first().x+cells.last().x+cells.last().w)/2,0f)
    assertTrue("above the key",cells.all {it.y+it.h<=150f})
    assertEquals(cells,avoiding(3,Box(400f,150f,60f,50f),Box(0f,0f,844f,390f),emptyList()))
  }

  @Test fun theChooserNeverLiesOnAReservedControlForEveryKeyPositionCountAndScreen() {
    var moved=0;var checked=0
    for((w,h) in listOf(844f to 390f,390f to 844f,1024f to 768f,568f to 320f))
      for(reserved in listOf(listOf(Box(w*.42f,20f,44f,44f),Box(w*.42f,64f,44f,44f)),listOf(Box(w-70,20f,44f,88f)),listOf(Box(30f,30f,44f,44f))))
        for(n in 1..7) {
          var x=0f
          while(x<=w-50) {
            val rect=Box(x,140f,50f,46f);val bounds=Box(0f,0f,w,h);val before=plain(n,rect,bounds);val cells=avoiding(n,rect,bounds,reserved)
            assertEquals(n,cells.size);checked++
            for(c in cells) {
              assertTrue("inside the screen (W $w, n $n, x $x)",c.x>=0&&c.y>=0&&c.x+c.w<=w&&c.y+c.h<=h)
              for(r in reserved)assertFalse("an accent key lies on a reserved control (W $w, n $n, x $x)",overlap(c,r))
            }
            // "Clear" keeps a 6-unit gap, the same gap as between the accent keys themselves.
            val near=before.any {c->reserved.any {overlap(c,Box(it.x-6,it.y-6,it.w+12,it.h+12))}}
            if(near)moved++ else assertEquals("left alone when it was already clear (W $w, n $n, x $x)",before,cells)
            x+=13
          }
        }
    assertTrue("the reserved controls were really in the way $moved times of $checked",moved>50&&checked>1000)
  }

  @Test fun aLongRowThatCannotGetPastAReservedControlWrapsIntoShorterRowsBesideIt() {
    val reserved=Box(164f,20f,44f,88f);val cells=avoiding(7,Box(170f,140f,50f,46f),Box(0f,0f,390f,844f),listOf(reserved))
    assertEquals(7,cells.size)
    assertTrue("more than one row",cells.map {it.y}.distinct().size>1)
    assertTrue("beside the reserved control, inside the screen: $cells",cells.all {!overlap(it,reserved)&&it.x>=0&&it.x+it.w<=390&&it.y>=0})
  }

  @Test fun whereThereIsNoClearPlaceAtAllTheChooserStaysCentredAndInsideTheScreen() {
    // A reserved band across the whole width and height above the key: nothing to slide past.
    val rect=Box(100f,140f,50f,46f);val bounds=Box(0f,0f,320f,300f)
    val cells=avoiding(4,rect,bounds,listOf(Box(0f,0f,320f,200f)))
    assertEquals(plain(4,rect,bounds),cells)
    assertTrue("inside the screen: $cells",cells.all {it.x>=0&&it.x+it.w<=320})
  }

  /** The placement before any control was reserved (commit b60a14b), kept to compare with. */
  private fun before(key:SurfaceKeyboard.Key,rect:Box,bounds:Box,minimum:Float=44f):List<SurfaceKeyboard.PlacedKey> {
    val choices=key.alt.distinct().filter{it.isNotEmpty()&&it!=key.text}
    if(choices.isEmpty())return emptyList()
    val gap=6f;val margin=8f;val size=min(min(max(minimum,rect.w),64f),bounds.w-margin*2)
    val columns=max(1,min(choices.size,((bounds.w-margin*2+gap)/(size+gap)).toInt()))
    val rows=ceil(choices.size.toFloat()/columns).toInt();val width=columns*(size+gap)-gap
    val x=max(bounds.x+margin,min(bounds.x+bounds.w-margin-width,rect.cx-width/2))
    val y=max(bounds.y+margin,min(bounds.y+bounds.h-margin-rows*(size+gap)+gap,rect.y-gap-rows*(size+gap)))
    return choices.mapIndexed{i,text->SurfaceKeyboard.PlacedKey(SurfaceKeyboard.Key("char",text),Box(x+(i%columns)*(size+gap),y+(i/columns)*(size+gap),size,size))}
  }

  @Test fun withNothingReservedEveryPlacementIsExactlyWhatItWasBefore() {
    var checked=0;var clearOfTheTop=0
    fun same(key:SurfaceKeyboard.Key,rect:Box,bounds:Box,minimum:Float,where:String) {
      val old=before(key,rect,bounds,minimum);checked++
      if(old.isNotEmpty()&&old[0].rect.y>bounds.y+8)clearOfTheTop++
      assertEquals(where,old,keyboard.alternates(key,rect,bounds,minimum))
      assertEquals(where,old,keyboard.alternates(key,rect,bounds,minimum,emptyList()))
    }
    // Key positions across each screen, one to eight choices, narrow to wide keys and touch targets.
    for(bounds in listOf(Box(0f,0f,844f,390f),Box(0f,0f,390f,844f),Box(0f,0f,1024f,768f),Box(0f,0f,568f,320f),Box(0f,0f,1010f,450f),Box(0f,0f,2077.2f,925.4f),Box(12f,5f,940f,450f)))
      for(minimum in listOf(44f,48.125f,44*2.625f/2.4f,36f))for(width in listOf(30f,50f,61.3f,90f))
        for(top in listOf(bounds.y,bounds.y+9.5f,bounds.y+30,bounds.y+140,bounds.y+bounds.h*.63f,bounds.y+bounds.h-46))for(n in 1..8) {
          var x=bounds.x
          while(x<=bounds.x+bounds.w-width) {
            same(SurfaceKeyboard.Key("char","e",listOf("é","è","ê","ë","ē","ė","ę","ě").take(n)),Box(x,top,width,46f),bounds,minimum,"$n choices of a $width-wide key at $x, $top in $bounds, target $minimum")
            x+=13.7f
          }
        }
    // Every key with alternates on every keyboard, as the phone lays it out.
    val synthetic=checked
    val root=JSONObject("""{"type":"column","children":[{"type":"lcd","entry":true,"size":128,"quick":{"id":"swap","label":"Use trackpad","icon":"trackpad","event":"swap"}},{"type":"keyboard","charset":"text","input":{"event":"typing"}}]}""")
    for((w,h,density) in listOf(Triple(844f,390f,1f),Triple(667f,375f,1f),Triple(2424f,1080f,2.625f))) {
      val fit=ScreenFit.fitting(w,h);val layout=GameSurfaceModel.layoutSurface(GameSurfaceModel.normalizeSurface(JSONObject().put("v",1).put("id","keyboard").put("root",root))!!,fit,density)
      val part=layout.parts.first {it.node.optString("type")=="keyboard"}
      for(id in keyboard.ids)for(shift in listOf(false,true))for(page in listOf("letters","symbols"))
        for((key,rect) in keyboard.boardKeys(keyboard.boardRows(part.node,id,shift,page,id),part.rect,layout.minimumKey).filter {it.key.alt.isNotEmpty()})
          same(key,rect,Box(0f,0f,fit.width,fit.height),44*density/fit.scale,"${key.text} on $id ($page, shift $shift) at $w x $h")
    }
    assertTrue("Only $synthetic positions and ${checked-synthetic} keyboard keys were compared",synthetic>100000&&checked-synthetic>3000)
    assertTrue("Only $clearOfTheTop choosers were clear of the top edge, where the distance to the key shows",clearOfTheTop>50000)
  }

  /** What the SDK's accentKeys returns for the same inputs: the same gap and the same order of fallbacks. */
  @Test fun positionsAreTheReferenceImplementations() {
    val wide=Box(0f,0f,844f,390f);val round=listOf(Box(380f,54f,44f,44f),Box(380f,98f,44f,44f))
    fun at(n:Int,rect:Box,bounds:Box,avoid:List<Box>)=avoiding(n,rect,bounds,avoid).map {listOf(it.x,it.y)}
    fun xy(vararg values:Float)=values.toList().chunked(2)
    assertEquals("nothing reserved",xy(334f,78f,400f,78f,466f,78f),at(3,Box(400f,150f,60f,50f),wide,emptyList()))
    assertEquals("already clear",xy(34f,78f,100f,78f,166f,78f),at(3,Box(100f,150f,60f,50f),wide,round))
    assertEquals("the nearer side is the left",xy(182f,78f,248f,78f,314f,78f),at(3,Box(360f,150f,60f,50f),wide,round))
    assertEquals("the nearer side is the right",xy(430f,78f,496f,78f,562f,78f),at(3,Box(400f,150f,60f,50f),wide,round))
    assertEquals("equally near: the left",xy(268f,88f,324f,88f),at(2,Box(377f,150f,50f,46f),wide,listOf(Box(380f,54f,44f,44f))))
    assertEquals("no room on the left",xy(80f,88f,136f,88f,192f,88f,248f,88f),at(4,Box(20f,150f,50f,46f),wide,listOf(Box(30f,54f,44f,44f))))
    assertEquals("three shorter rows",xy(214f,8f,270f,8f,326f,8f,214f,64f,270f,64f,326f,64f,214f,120f),at(7,Box(170f,140f,50f,46f),Box(0f,0f,390f,844f),listOf(Box(164f,20f,44f,88f))))
    assertEquals("nowhere clear",xy(16f,78f,72f,78f,128f,78f,184f,78f),at(4,Box(100f,140f,50f,46f),Box(0f,0f,320f,300f),listOf(Box(0f,0f,320f,200f))))
  }
}
