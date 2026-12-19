package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Sdk030Test {
  private fun json(text: String) = JSONObject(text)
  private fun surface() = GameSurfaceModel.normalizeSurface(json("""{"v":1,"id":"round","root":{"type":"column","children":[{"type":"lcd","id":"score","text":"Question"},{"type":"keys","keys":[{"id":"hit","label":"Hit","button":0}]}]}}"""))!!
  @Test fun timedWireMatchesSdkAndLeavesOldPacketsUnchanged() {
    val neutral=Wire.encodeInput(Controls(),65537,4294967297.9)
    assertEquals(listOf(1,1,0,32,0,0,1,0,0,0),neutral.map{it.toInt() and 255})
    val c=Controls(doubleArrayOf(1.0,0.0,0.0,0.0)).apply {
      buttons[6]=.2;motion=mapOf("gyro" to doubleArrayOf(1.0,2.0,3.0),"accel" to doubleArrayOf(1.0,2.0,3.0),"orientation" to doubleArrayOf(0.0,0.0,0.0,1.0))
    }
    val old=Wire.encodeInput(c,1);val timed=Wire.encodeInput(c,1,0x12345678.toDouble())
    assertEquals(32,old.size);assertEquals(36,timed.size);assertEquals(63,timed[3].toInt())
    assertEquals(listOf(0x78,0x56,0x34,0x12),timed.takeLast(4).map{it.toInt() and 255})
    assertTrue(old.drop(4)==timed.drop(4).dropLast(4))
  }
  @Test fun queuedTouchTimeSurvivesUnchangedOffersAndRepeats() {
    var now=100.0
    val tasks=mutableListOf<Pair<Long,Runnable>>()
    val timers=object:PacerTimers {
      override fun post(delayMs:Long,work:Runnable){tasks.add(delayMs to work)}
      override fun cancel(work:Runnable){tasks.removeAll{it.second===work}}
    }
    val pacer=InputPacer(timers){now};pacer.timing=true
    val sent=mutableListOf<ByteArray>();pacer.send={bytes,_,_->sent.add(bytes)}
    pacer.update(Controls().apply{axes[0]=.3},90.0)
    now=101.0;pacer.update(Controls().apply{axes[0]=.7},95.0)
    now=103.0;pacer.update(Controls().apply{axes[0]=.7},103.0)
    assertEquals(95.0,pacer.stateAt,0.0)
    now=116.0;val task=tasks.minBy{it.first};tasks.remove(task);task.second.run()
    assertEquals(95,sent.last()[sent.last().size-4].toInt() and 255)
    assertEquals(95.0,pacer.sentAt,0.0)
    pacer.stop();pacer.timing=false;pacer.reset();pacer.update(Controls(),200.0)
    assertEquals(6,sent.last().size)
  }
  @Test fun forcedTimedReleaseUsesItsOwnStampAndKeepsReleaseCopies() {
    var now=100.0;val tasks=mutableListOf<Runnable>()
    val timers=object:PacerTimers {
      override fun post(delayMs:Long,work:Runnable){tasks.add(work)}
      override fun cancel(work:Runnable){tasks.remove(work)}
    }
    val pacer=InputPacer(timers){now};pacer.timing=true
    val frames=mutableListOf<ByteArray>();pacer.send={bytes,_,_->frames.add(bytes)}
    pacer.update(Controls().apply{buttons[0]=1.0},90.0)
    now=120.0;pacer.update(Controls(),110.0)
    now=125.0;pacer.flush(124.0)
    assertEquals(124,frames.last()[6].toInt() and 255)
    assertEquals(3,tasks.size)
    assertFalse(frames[1].contentEquals(frames[2]))
    pacer.stop()
  }
  @Test fun expandedPatchIsAtomicAndPreservesNodeIdentity() {
    val s=surface();val lcd=s.getJSONObject("root").objects("children")[0];val key=s.getJSONObject("root").objects("children")[1].objects("keys")[0]
    assertTrue(SurfacePatch.apply(s,json("""{"surface":"round","parts":{"score":{"text":"${"Q".repeat(512)}","sub":"Correct","meter":{"value":3},"flash":{"text":"Great"}}},"keys":{"hit":{"label":"${"A".repeat(96)}","badge":"10","badgeTone":"good","selected":true,"disabled":true,"color":"#12345678"}}}""")))
    assertSame(lcd,s.getJSONObject("root").objects("children")[0]);assertSame(key,s.getJSONObject("root").objects("children")[1].objects("keys")[0])
    assertEquals(512,lcd.getString("text").length);assertEquals(1,lcd.getJSONObject("meter").getInt("max"))
    val before=s.toString()
    assertFalse(SurfacePatch.apply(s,json("""{"surface":"round","parts":{"score":{"text":"changed"}},"keys":{"hit":{"button":2}}}""")))
    assertEquals(before,s.toString())
    assertFalse(SurfacePatch.apply(s,json("""{"surface":"other","keys":{"hit":{"label":"No"}}}""")))
    assertFalse(SurfacePatch.apply(s,json("""{"surface":"round","keys":{"hit":{"label":"${"A".repeat(97)}"}}}""")))
    assertTrue(SurfacePatch.apply(s,json("""{"surface":"round","parts":{"score":{"sub":null,"meter":null,"flash":null}},"keys":{"hit":{"badge":null,"selected":null,"disabled":null}}}""")))
    assertFalse(lcd.has("flash"));assertFalse(key.optBoolean("selected"));assertEquals(0,key.getInt("button"))
  }
  @Test fun fullViewsUseTheFinalSdkTextLimits() {
    val n=json("""{"type":"lcd","title":"${"T".repeat(90)}","text":"${"Q".repeat(520)}","sub":"${"S".repeat(260)}","tips":["${"P".repeat(260)}"],"flash":{"text":"${"F".repeat(130)}"},"meter":{"label":"${"M".repeat(30)}"},"secret":true,"cover":"${"C".repeat(90)}"}""")
    val out=GameSurfaceModel.normalizeSurface(JSONObject().put("v",1).put("root",n))!!.getJSONObject("root")
    for((key,size) in mapOf("title" to 80,"text" to 512,"sub" to 256,"cover" to 80))assertEquals(size,out.getString(key).length)
    assertEquals(256,out.getJSONArray("tips").getString(0).length);assertEquals(120,out.getJSONObject("flash").getString("text").length);assertEquals(24,out.getJSONObject("meter").getString("label").length)
  }
  @Test fun compactGeometryMatchesBrowserForEverySubset() {
    for(mask in 1..15)for(dpad in listOf(false,true)) {
      val buttons=FACE_IDS.filterIndexed{i,_->mask and (1 shl i)!=0}.associateWith{"WWWWMMMMWWWW"}
      val l=PadLayout.compact(CompactPad(dpad,buttons,true),ScreenFit(width=940f,height=450f))
      assertEquals(P(174f,225f),l.dpad);assertEquals(P(758f,225f),l.face);assertEquals(DesignRect(378f,109f,562f,197f),l.lcd)
      assertEquals(21f,l.bounds.top);assertEquals(429f,l.bounds.bottom);assertEquals(P(426f,335f),l.menu);assertEquals(P(525f,339f),l.start)
      assertEquals(buttons.size,l.facePositions.count{it!=null});assertEquals(dpad,l.hasDpad);assertFalse(l.hasSelect)
      l.facePositions.filterNotNull().forEach{p->assertTrue(p.x-l.faceButtonRadius>=l.bounds.left&&p.x+l.faceButtonRadius<=l.bounds.right&&p.y-l.faceButtonRadius>=l.bounds.top&&p.y+l.faceButtonRadius<=l.bounds.bottom)}
    }
  }
  @Test fun wrappingKeepsEveryWordWithinTwoLinesAndSixtyPercentFloor() {
    val text="Four slices for each friend and a very long unbrokenwordthatmustnarrow"
    val f=WrappedText.fit(text,100f,30f,20f,2){word,size->word.length*size*.6f}
    assertEquals(text,f.lines.joinToString(" "));assertTrue(f.lines.size<=2);assertTrue(f.height<=30.001f);assertTrue(f.size>=12f)
    assertTrue(f.lines.all{it.length*f.size*.6f*f.scaleX<=100.01f})
    val tall=WrappedText.fit(text,250f,100f,20f){word,size->word.length*size*.6f}
    assertTrue(tall.lines.size>1);assertEquals(1f,tall.scaleX,0f)
  }
}
