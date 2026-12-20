package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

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

  @Test fun everyPhoneDrawsTheScannerAtExactlyItsOwnSize() {
    // Phones in dp, both ways round: small, common and large ones, the largest iPhone's size, a foldable's outer screen.
    for((w,h) in listOf(320f to 568f,360f to 640f,360f to 800f,374f to 882f,384f to 854f,393f to 873f,411f to 914f,412f to 915f,430f to 932f,440f to 956f))
      for((a,b) in listOf(w to h,h to w)) assertEquals("$a x $b",1f,ScannerGeometry.scale(a,b))
  }

  @Test fun biggerScreensGetThePhonesLayoutUpToTwiceAsLarge() {
    // A 7-inch and a 10-inch tablet, a 1440 x 2560 tablet at 240 dpi, a foldable opened, a large tablet.
    for((w,h) in listOf(600f to 960f,800f to 1280f,960f to 1707f,841f to 701f,1600f to 2560f)) {
      val k=ScannerGeometry.scale(w,h)
      assertEquals("$w x $h: turning it round changes nothing",k,ScannerGeometry.scale(h,w))
      assertTrue("$w x $h: drawn larger than on a phone: $k",k>1f)
      assertTrue("$w x $h: at most twice: $k",k<=ScannerGeometry.LARGEST)
      assertTrue("$w x $h: the layout keeps at least a phone's room both ways",min(w,h)/k>=ScannerGeometry.PHONE_SHORT-.01f&&max(w,h)/k>=ScannerGeometry.PHONE_LONG-.01f)
      for((a,b) in listOf(w to h,h to w)) for(desktop in listOf(false,true)) {
        val g=ScannerGeometry.of(a/k,b/k,desktop=desktop)
        val parts=listOfNotNull(g.well,g.lcd,g.code,g.report,g.desktop,g.share)
        for(part in parts) assertTrue("$a x $b: part inside the console",inside(g.body,part))
        for(key in listOfNotNull(g.code,g.report,g.close,g.desktop,g.share)) assertTrue("$a x $b: keys a phone's 44 dp or more before the factor",key.height()>=44f)
        assertTrue("$a x $b: camera and screen apart",apart(g.well,g.lcd))
      }
    }
    assertEquals("a 1440 x 2560 tablet at 240 dpi",2f,ScannerGeometry.scale(960f,1706.67f))
    assertEquals(ScannerGeometry.LARGEST,ScannerGeometry.scale(2000f,3000f))
  }

  @Test fun theScannersViewsAreMadeAtTheFactor() {
    val src=java.io.File("src/main/java/controller/plus/QRScanner.kt").readText()
    assertTrue("a phone makes them with the activity itself",src.contains("if(k<=1f)activity else"))
    assertTrue("the console is made with the scaled context",src.contains("ScannerConsole(look,"))
    assertTrue("the instructions screen too",src.contains("ControllerLCD(look)"))
  }

  @Test fun phonesKeepTheirLayout() {
    val g=ScannerGeometry.of(731f,411f)
    assertTrue("a phone held sideways still splits about half and half",g.well.width()/(g.body.width()-40f)in .45f..0.56f)
  }
}
