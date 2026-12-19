package controller.plus

import org.junit.Assert.*
import org.junit.Test

class RemoteMenuLayoutTest {
  @Test fun portraitMenuKeepsReadableGlassAboveItsControls() {
    for((w,h) in listOf(320f to 568f,390f to 844f,430f to 932f,768f to 1024f)) {
      val fit=ScreenFit.fitting(w*2,h*2,bottom=48f)
      val l=PadLayout.console(fit)
      assertTrue(l.lcd.width()>=fit.width*.8f)
      assertTrue(l.lcd.bottom<l.menu.y-l.menuRadius)
      assertTrue(l.menu.y+l.menuRadius<l.dpad.y-l.dpadRecess)
      assertTrue(l.lcd.bottom<l.face.y-l.faceDish)
      assertTrue(l.dpad.y+l.dpadRecess<fit.height-fit.bottom)
      assertTrue(l.face.y+l.faceDish<fit.height-fit.bottom)
      assertTrue(l.faceButtonRadius*2*fit.scale/2>=44)
      assertFalse(l.hasSelect);assertFalse(l.hasStart)
      // Get Pro sits under the glass in MENU's row, clear of the glass, MENU and the D-pad.
      val key=l.proKey!!;val half=l.proSize.y/2+6*l.proScale
      assertTrue(key.y-half>l.lcd.bottom);assertTrue(key.y+half<l.dpad.y-l.dpadRecess)
      assertTrue(key.x+l.proSize.x/2+7*l.proScale<l.menu.x-l.menuRadius)
    }
  }
}
