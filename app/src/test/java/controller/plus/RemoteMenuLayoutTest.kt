package controller.plus

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot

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
      assertTrue(key.x-l.proSize.x/2-7*l.proScale>l.menu.x+l.menuRadius)
    }
  }

  /** The same hardware with a list a game has open: only what that list needs, and more glass for it. */
  @Test fun aGamesListHasStartAndMenuAndNoneOfTheSettingsKeys() {
    for((w,h) in listOf(320f to 568f,390f to 844f,430f to 932f,768f to 1024f,844f to 390f,667f to 375f,1180f to 820f)) {
      val fit=ScreenFit.fitting(w*2,h*2,bottom=48f);val own=PadLayout.console(fit);val l=PadLayout.console(fit,game=true);val name="$w x $h"
      assertTrue(name,l.gameMenu);assertFalse(name,own.gameMenu)
      assertFalse("$name SELECT",l.hasSelect);assertTrue("$name START",l.hasStart)
      for((what,at) in listOf("Language" to l.languageKey,"Get Pro" to l.proKey,"WEBSITE" to l.websiteKey,"SHARE" to l.shareKey,"address" to l.contact))assertNull("$name $what",at)
      assertNull(name,l.contactBox)
      // The arrows, the check key, the back key and MENU stay under the thumbs that know them.
      assertEquals(name,listOf(own.dpad,own.face,own.menu),listOf(l.dpad,l.face,l.menu))
      assertEquals(name,own.facePositions,l.facePositions)
      assertTrue("$name ${l.lcd.height()} and ${own.lcd.height()}",l.lcd.height()>own.lcd.height()+20)
      assertEquals(name,listOf(own.lcd.left,own.lcd.top,own.lcd.right),listOf(l.lcd.left,l.lcd.top,l.lcd.right))
      // START clears the glass, the D-pad, the two keys and MENU, and stays above the home line.
      val start=GeometryChecks.pill(l.start,l.pillLength+6,l.pillThickness+6,l.pillAngle)
      GeometryChecks.bounded("$name START",fit.controls,start)
      for(p in start) {
        assertFalse("$name START on the glass",l.lcd.contains(p))
        assertTrue("$name START and the D-pad",hypot(p.x-l.dpad.x,p.y-l.dpad.y)>l.dpadRecess+4)
        assertTrue("$name START and the keys",hypot(p.x-l.face.x,p.y-l.face.y)>l.faceDish+4)
        assertTrue("$name START and MENU",hypot(p.x-l.menu.x,p.y-l.menu.y)>l.menuRadius+4)
      }
      if(h>w) {assertEquals(name,fit.width/2,l.start.x,.01f);assertTrue("$name MENU",l.lcd.bottom<l.menu.y-l.menuRadius)}
    }
  }

  /** On a narrow screen the arrows reach out of their well, as far as START. The key that is drawn there wins. */
  @Test fun aTapOnStartIsNeverAnArrow() {
    for((w,h,side) in listOf(Triple(320f,600f,32f),Triple(320f,568f,0f),Triple(360f,640f,24f),Triple(844f,390f,0f))) {
      val fit=ScreenFit.fitting(w,h,left=side,right=side,bottom=24f);val l=PadLayout.console(fit,game=true);val name="$w x $h"
      for(p in GeometryChecks.pill(l.start,l.pillLength,l.pillThickness,l.pillAngle)+l.start)assertFalse("$name START at $p",l.dpadTakes(p))
      assertTrue("$name arrows",l.dpadTakes(l.dpad)&&l.dpadTakes(P(l.dpad.x,l.dpad.y+l.dpadRecess-1)))
    }
    // Everywhere else a thumb beside the well is still on the arrows.
    val narrow=PadLayout.console(ScreenFit.fitting(320f,600f,left=32f,right=32f,bottom=24f),game=true)
    assertTrue(narrow.dpadHitRadius()>narrow.dpadRecess+2);assertTrue(narrow.dpadTakes(P(narrow.dpad.x-narrow.dpadHitRadius()+1,narrow.dpad.y)))
  }
}
