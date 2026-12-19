package controller.plus

import org.junit.Assert.assertTrue
import org.junit.Test

class ScannerGeometryTest {
  private fun inside(outer:ScannerGeometry.Box,inner:ScannerGeometry.Box)=inner.left>=outer.left-.01f&&inner.top>=outer.top-.01f&&inner.right<=outer.right+.01f&&inner.bottom<=outer.bottom+.01f
  private fun apart(a:ScannerGeometry.Box,b:ScannerGeometry.Box)=a.right<=b.left+.01f||b.right<=a.left+.01f||a.bottom<=b.top+.01f||b.bottom<=a.top+.01f

  @Test fun everyScreenKeepsItsPartsInsideTheConsoleAndApart() {
    // phones and tablets, both ways round, in dp
    for((w,h) in listOf(731f to 411f,411f to 731f,915f to 412f,1280f to 720f,720f to 1280f,1280f to 800f,1600f to 1000f,2000f to 1200f)) {
      val g=ScannerGeometry.of(w,h)
      for(part in listOf(g.well,g.lcd,g.code,g.report)) assertTrue("$w x $h: part inside the console",inside(g.body,part))
      assertTrue("$w x $h: camera and screen apart",apart(g.well,g.lcd))
      assertTrue("$w x $h: keys apart from the screen",apart(g.lcd,g.code)&&apart(g.code,g.report))
      for(key in listOf(g.code,g.report,g.close)) assertTrue("$w x $h: keys are at least 44 dp tall",key.height()>=44f)
      assertTrue("$w x $h: BACK sits in the camera window",inside(g.well,g.close))
    }
  }

  @Test fun aTabletHeldSidewaysUsesItsWholeScreen() {
    val g=ScannerGeometry.of(1280f,720f)
    assertTrue("the console fills the width: ${g.body.width()}",g.body.width()>=1280f-24f-.01f)
    assertTrue("the camera window is at least as wide as it is tall: ${g.well.width()} x ${g.well.height()}",g.well.width()>=g.well.height())
    assertTrue("the instructions screen is only as tall as it needs to be: ${g.lcd.height()}",g.lcd.height()<=300f)
    assertTrue("the instructions keep a readable width: ${g.lcd.width()}",g.lcd.width()>=300f)
  }

  @Test fun phonesKeepTheirLayout() {
    val g=ScannerGeometry.of(731f,411f)
    assertTrue("a phone held sideways still splits about half and half",g.well.width()/(g.body.width()-40f)in .45f..0.56f)
  }
}
