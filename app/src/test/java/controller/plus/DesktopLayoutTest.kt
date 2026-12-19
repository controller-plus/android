package controller.plus

import org.junit.Assert.*
import org.junit.Test

class DesktopLayoutTest {
  @Test fun fixedControllerPartsFitBothOrientationsAtEverySupportedSize() {
    fun overlap(a:DesignRect,b:DesignRect)=a.left<b.right&&a.right>b.left&&a.top<b.bottom&&a.bottom>b.top
    for((w,h)in listOf(320f to 568f,390f to 844f,430f to 932f,768f to 1024f,568f to 320f,844f to 390f,932f to 430f,1024f to 768f))for(text in listOf(false,true)) {
      val layout=DesktopLayout(w,h,textInput=text)
      val parts=listOf(layout.lcd,layout.menu,layout.disconnect,layout.trackpad)+layout.actions+if(text)listOf(layout.entry,layout.keyboardKey,layout.send)else emptyList()
      for((i,a)in parts.withIndex()) {
        assertTrue("$w x $h: $a",a.width()>0&&a.height()>0)
        assertTrue(a.left>=layout.shell.left&&a.top>=layout.shell.top&&a.right<=layout.shell.right&&a.bottom<=layout.shell.bottom)
        for(b in parts.drop(i+1))assertFalse("$w x $h overlap: $a / $b",overlap(a,b))
      }
      for(key in listOf(layout.menu,layout.disconnect)+layout.actions+if(text)listOf(layout.keyboardKey,layout.send)else emptyList())assertTrue(key.width()>=44&&key.height()>=44)
      assertTrue(layout.trackpad.height()>=100)
    }
  }
  @Test fun safeAreasLeaveBlackAroundTheController() {
    val layout=DesktopLayout(932f,430f,44f,24f,908f,406f)
    assertEquals(44f,layout.shell.left,0f);assertEquals(908f,layout.shell.right,0f)
    assertTrue(layout.lcd.left>44&&layout.actions.last().right<908)
  }
}
