package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.*

class PlaytestSurfaceLayoutTest {
  private val demos=JSONObject(File("src/debug/assets/surfaces/demos.json").readText())
  private val sizes=listOf(390f to 844f,844f to 390f,320f to 568f,932f to 430f)
  @Test fun portraitUsesTheSameLandscapeBoxAndTouchMapping() {
    for((w,h)in sizes) {
      val viewport=SurfaceViewport(w.toInt(),h.toInt())
      assertEquals(max(w,h).toInt(),viewport.landscapeWidth)
      assertEquals(min(w,h).toInt(),viewport.landscapeHeight)
      for(p in listOf(P(0f,0f),P(w,h),P(w*.3f,h*.7f))) {
        val back=viewport.screen(viewport.landscape(p))
        assertEquals(p.x,back.x,.0001f);assertEquals(p.y,back.y,.0001f)
      }
      val box=viewport.screen(DesignRect(10f,20f,110f,70f))
      assertEquals(if(h>w)50f else 100f,box.width(),.001f)
      assertEquals(if(h>w)100f else 50f,box.height(),.001f)
      if(h>w)assertEquals("Top LCD sits on the right, as on browser and iPhone",P(w-20f,10f),viewport.screen(P(10f,20f)))
    }
  }
  @Test fun gameKeysAreAtLeastFortyFourDpAndPrimaryActionsUseFaceKeySizes() {
    for((w,h)in sizes)for(density in listOf(1f,2.75f))for(name in listOf("artist","vampire","vampire-after","vault","vault-after","vault-sync","quiz","deck","deck-after","deck-zoom-after","trackpad","trackpad-after")) {
      val fit=ScreenFit.fitting(max(w,h)*density,min(w,h)*density)
      val desc=GameSurfaceModel.normalizeSurface(demos.getJSONObject(name).getJSONObject("view").getJSONObject("surface"))!!
      val layout=GameSurfaceModel.layoutSurface(desc,fit,density)
      for(part in layout.parts.filter {it.node.optString("type")=="keys"})for((key,r)in GameSurfaceModel.keyGrid(part.node,part.rect,layout.minimumKey)) {
        assertTrue("$name ${key.optString("id")} $w x $h: ${r.w*fit.scale/density} x ${r.h*fit.scale/density}",min(r.w,r.h)*fit.scale/density>=43.99f)
        // POINT has a face key's height, and the names above it take the room that leaves.
        val dp=r.h*fit.scale/density
        if(key.optString("id")=="commit")assertTrue("$name $w x $h: POINT must have a face key's height ($dp dp)",dp>=63.99f)
        if(key.optString("toggle")=="target")assertTrue("$name ${key.optString("id")} $w x $h: names must not be squeezed ($dp dp)",dp>=56f)
      }
      layout.parts.firstOrNull {it.node.optString("type")=="canvas"}?.let {paper->
        assertTrue("Paper must use the main control area",paper.rect.h>=layout.content.h*.6f)
        assertEquals(1.5f,paper.rect.w/paper.rect.h,.001f)
      }
    }
  }
  @Test fun guessingAndKeypadsKeepFullSizeKeyboardKeys() {
    val keyboard=SurfaceKeyboard(JSONObject(File("src/main/assets/surfaces/keyboards.json").readText()))
    for((w,h)in sizes)for(name in listOf("guess","guess-tr-letters","guess-ja","guess-code")) {
      if(!demos.has(name))continue
      val fit=ScreenFit.fitting(max(w,h),min(w,h))
      val desc=GameSurfaceModel.normalizeSurface(demos.getJSONObject(name).getJSONObject("view").getJSONObject("surface"))!!
      for(part in GameSurfaceModel.layoutSurface(desc,fit).parts.filter {it.node.optString("type")=="keyboard"}) {
        val language=keyboard.languages(part.node,"en").first()
        for(key in keyboard.boardKeys(keyboard.boardRows(part.node,language,false,"letters","en"),part.rect,44f/fit.scale).filter {it.key.kind!="gap"}) {
          assertTrue("$name ${key.key.id} $w x $h: ${key.rect}",min(key.rect.w,key.rect.h)*fit.scale>=43.99f)
        }
      }
    }
  }
  @Test fun crowdedLanguageRowsKeepEveryKeyAtFortyFourDpWithSideInsets() {
    val keyboard=SurfaceKeyboard(JSONObject(File("src/main/assets/surfaces/keyboards.json").readText()))
    val fit=ScreenFit.fitting(568f,320f,left=24f,right=24f)
    for(language in keyboard.ids)for(charset in listOf("letters","text")) {
      val desc=GameSurfaceModel.normalizeSurface(JSONObject(demos.getJSONObject("guess").getJSONObject("view").getJSONObject("surface").toString()))!!
      val node=desc.getJSONObject("root").getJSONArray("children").getJSONObject(1).put("language",language).put("charset",charset)
      val rect=GameSurfaceModel.layoutSurface(desc,fit).parts.single {it.node===node}.rect
      val board=keyboard.boardRows(node,language,false,"letters",language)
      val placed=keyboard.boardKeys(board,rect,44f/fit.scale)
      assertEquals("$language $charset must retain every character",board.rows.flatten().filter{it.kind!="gap"}.map{it.id}.sorted(),placed.filter{it.key.kind!="gap"}.map{it.key.id}.sorted())
      for(key in placed.filter {it.key.kind!="gap"})assertTrue("$language $charset ${key.key.id}: ${key.rect.w*fit.scale} x ${key.rect.h*fit.scale}",min(key.rect.w,key.rect.h)*fit.scale>=43.99f)
    }
  }
  @Test fun olderDrawingViewsGiveTheCanvasTheMainControlArea() {
    val view=LegacySurface.adapt(JSONObject().put("kind","drawing").put("phase","play").put("artist",true).put("prompt","Umbrella"))!!
    val desc=GameSurfaceModel.normalizeSurface(view.getJSONObject("surface"))!!
    for((w,h)in sizes) {
      val fit=ScreenFit.fitting(max(w,h),min(w,h),left=24f,right=24f)
      val layout=GameSurfaceModel.layoutSurface(desc,fit)
      val paper=layout.parts.single {it.node.optString("type")=="canvas"}.rect
      assertTrue("$w x $h: older drawing canvas ${paper.h}, controller ${layout.content.h}",paper.h>=layout.content.h*.6f)
      assertEquals(1.5f,paper.w/paper.h,.001f)
    }
  }
}
