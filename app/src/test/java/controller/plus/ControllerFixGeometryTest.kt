package controller.plus

import org.junit.Assert.*
import org.junit.Test

class ControllerFixGeometryTest {
  @Test fun menuSelectAndStartHaveNoSharedArea() {
    for((w,h)in listOf(667f to 375f,740f to 360f,844f to 390f,932f to 430f,1024f to 768f,1366f to 1024f))for(full in listOf(false,true)) {
      val l=PadLayout.make(full,false,false,screen=ScreenFit.fitting(w,h))
      val dirs=l.dpadHits()
      for((i,a)in dirs.withIndex()) {
        assertTrue(a.width()*l.screen.scale>=44-.001f);assertTrue(a.height()*l.screen.scale>=44-.001f)
        for(b in dirs.drop(i+1))assertTrue(minOf(a.right,b.right)-maxOf(a.left,b.left)<.001f||minOf(a.bottom,b.bottom)-maxOf(a.top,b.top)<.001f)
      }
      val hits=listOf(8,9,16).map{l.menuHit(it)}
      for((i,a)in hits.withIndex())for(b in hits.drop(i+1))assertTrue("$w x $h $full",minOf(a.right,b.right)<=maxOf(a.left,b.left)||minOf(a.bottom,b.bottom)<=maxOf(a.top,b.top))
      for(a in hits)assertTrue(a.height()*l.screen.scale>=44-.001f)
    }
  }
  @Test fun dashSlopReaches44AndNeverOverlaps() {
    for((w,h)in listOf(667f to 375f,740f to 360f,844f to 390f,932f to 430f,1024f to 768f,1366f to 1024f))for(mode in listOf(ControllerMode.WHEEL,ControllerMode.FLIGHT)) {
      val l=SurfaceLayout(ScreenFit.fitting(w,h,460f),mode);val hits=l.dashHits(44/l.fit.scale)
      for((i,a)in hits.withIndex()) {
        assertTrue(a.width()*l.fit.scale>=44-.001f);assertTrue(a.height()*l.fit.scale>=44-.001f)
        for(b in hits.drop(i+1))assertTrue(minOf(a.right,b.right)<=maxOf(a.left,b.left)||minOf(a.bottom,b.bottom)<=maxOf(a.top,b.top))
      }
    }
  }
  @Test fun touchSlopDoesNotStealAnotherKeysArea() {
    val keys=listOf(DesignRect(10f,10f,40f,40f),DesignRect(60f,10f,90f,40f),DesignRect(10f,60f,90f,90f))
    val hits=touchRects(keys,44f,DesignRect(0f,0f,100f,100f),8f)
    for((i,a)in hits.withIndex()) {
      assertTrue(a.contains(P(keys[i].centerX(),keys[i].centerY())))
      for(b in hits.drop(i+1))assertTrue(minOf(a.right,b.right)<=maxOf(a.left,b.left)||minOf(a.bottom,b.bottom)<=maxOf(a.top,b.top))
    }
  }
}
