package controller.plus

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class RemoteFixesTest {
  private val held=RemoteCentreResult(true,0.0,0.0,true)
  @Test fun cueUsesTwelveInEighteenOutAndBothTurnDirections() {
    val f=RemoteCentreFeedback()
    fun cue(tilt:Double,heading:Double=30.0)=f.update(RemoteCentreResult(false,tilt,heading),0.0).let {f.cue}
    assertEquals(RemoteCentreFeedback.Cue.UPRIGHT,cue(15.0))
    assertEquals(RemoteCentreFeedback.Cue.LEFT,cue(12.0))
    assertEquals(RemoteCentreFeedback.Cue.LEFT,cue(18.0))
    assertEquals(RemoteCentreFeedback.Cue.UPRIGHT,cue(18.01))
    assertEquals(RemoteCentreFeedback.Cue.UPRIGHT,cue(15.0))
    assertEquals(RemoteCentreFeedback.Cue.RIGHT,cue(12.0,-30.0))
    f.update(held,10.0);assertEquals(RemoteCentreFeedback.Cue.CENTRED,f.cue)
  }
  @Test fun ticksOnceAfter150MillisecondsThenRearmsOutsideCentre() {
    val f=RemoteCentreFeedback()
    for(t in listOf(0.0,50.0,100.0,149.0))assertFalse(f.update(held,t))
    assertTrue(f.update(held,150.0));assertFalse(f.update(held,200.0))
    f.update(RemoteCentreResult(),210.0)
    assertFalse(f.update(held,220.0));assertTrue(f.update(held,370.0))
  }
  @Test fun aPointedRemoteNeverAsksForTheUprightPoseOrTicks() {
    val f=RemoteCentreFeedback()
    f.update(RemoteCentreResult(false,90.0,0.0),0.0)
    assertEquals("HOLD UPRIGHT TO CENTER",RemoteCentreFeedback.footer(f.cue,demonstration=false,pointing=false))
    assertEquals("",RemoteCentreFeedback.footer(f.cue,demonstration=false,pointing=true))
    assertEquals("PREVIEW / SENSORS OFF",RemoteCentreFeedback.footer(f.cue,demonstration=true,pointing=true))
    for(t in listOf(0.0,100.0,200.0,400.0))assertFalse(f.update(held,t,pointing=true))
    // Back in a game that uses the pose, a held centre ticks again.
    assertFalse(f.update(held,500.0));assertTrue(f.update(held,650.0))
  }
  @Test fun aSwingThroughCentreDoesNotTick() {
    val f=RemoteCentreFeedback()
    for(i in 0..20)assertFalse(f.update(if(i%2==0)held else RemoteCentreResult(),i*100.0))
  }
  @Test fun stoppedOrRewoundSamplesRestartTheHold() {
    val f=RemoteCentreFeedback()
    assertFalse(f.update(held,0.0));assertFalse(f.update(held,1000.0));assertTrue(f.update(held,1150.0))
    assertFalse(f.update(held,10.0));assertTrue(f.update(held,160.0))
    f.update(held,null);assertEquals(RemoteCentreFeedback.Cue.UPRIGHT,f.cue)
    assertFalse(f.update(held,200.0));assertTrue(f.update(held,350.0))
  }
  @Test fun vibrationOffAndGuidePreviewStayQuiet() {
    val f=RemoteCentreFeedback()
    for(i in 0..10)assertFalse(f.update(held,i*100.0,haptics=false))
    assertFalse(f.update(held,1100.0,haptics=true))
    for(i in 12..20)assertFalse(f.update(held,i*100.0,demonstration=true))
    assertEquals(RemoteCentreFeedback.Cue.UPRIGHT,f.cue)
    assertFalse(f.update(held,2100.0));assertTrue(f.update(held,2250.0))
  }
  @Test fun onlyFacingSidesAreVisibleAcross512Orientations() {
    var seed=0x9E3779B97F4A7C15UL
    fun next():Double {seed=seed*6364136223846793005UL+1442695040888963407UL;return (seed shr 11).toDouble()/9007199254740992.0*2-1}
    var count=0
    while(count<512) {
      val q=DoubleArray(4){next()};val length=sqrt(q.sumOf {it*it});if(length<=.2||length>1)continue
      for(i in q.indices)q[i]/=length
      val sides=RemotePhoneGeometry.visibleSides(q)
      assertTrue(sides.size in 1..3)
      for((a,b)in listOf(0 to 5,1 to 3,2 to 4))assertFalse(sides.contains(a)&&sides.contains(b))
      assertEquals(RemotePhoneGeometry.project(q,doubleArrayOf(0.0,0.0,1.0))[2]>1e-9,sides.contains(RemotePhoneGeometry.FRONT))
      count++
    }
  }
  @Test fun consoleProKeyFollowsOrientation() {
    // Both consoles have Get Pro (11 Nov 2026: the upright Remote's settings had none): at the top
    // right when the phone lies sideways, under the screen beside Language when it stands upright.
    for((w,h)in listOf(390f to 844f,844f to 390f,390f to 844f)) {
      val l=PadLayout.console(ScreenFit.fitting(w,h,450f));val key=l.proKey!!
      if(w>h){assertEquals(l.menu,key);assertEquals(l.dpad.x,l.languageKey!!.x,.001f)}
      else{assertEquals(l.menu.y,key.y,.001f);assertTrue(key.y>l.lcd.bottom&&key.x>l.menu.x)}
    }
  }
}
