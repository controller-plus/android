package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Remote when the game of its room is gone: CENTER stays CENTER, VIEW is the way out. */
class RemoteExitKeyTest {
  @Test fun viewReadsDisconnectOnlyWhileTheGameIsGone() {
    assertEquals("VIEW",exitKeyWord(false)); assertEquals("DISCONNECT",exitKeyWord(true))
  }
  @Test fun aPressKeepsTheMeaningItBeganWith() {
    assertEquals("page",exitKeyPress(beganGone=false,gameGone=false))
    assertEquals("leave",exitKeyPress(beganGone=true,gameGone=true))
    assertEquals("began as VIEW, the game went: the room is not left","",exitKeyPress(beganGone=false,gameGone=true))
    assertEquals("began as DISCONNECT, the game came back: no page is turned","",exitKeyPress(beganGone=true,gameGone=false))
  }
  /** DISCONNECT is ten letters on a key made for six. In the lighter face it is 7.125 units long
   *  per unit of size (71.25 at 10, as measured in the browser controller): on the narrowest keys
   *  (51 units of room on a 320-wide phone) it must shrink, and never below what is readable. */
  @Test fun theLongerWordIsSetAsLargeAsItsKeyAllows() {
    val wide=71.25f
    for(key in listOf(57f,61f,62f,64f,68f,78f,111f)) {
      val size=RemoteFacePaint.labelSize(wide,key)
      assertTrue("key $key: size $size",size<=10f&&size>=7f)
      assertTrue("key $key: the word fits",wide*size/10f<=key-6f+1e-3f)
    }
    assertEquals(10f,RemoteFacePaint.labelSize(wide,111f),0f)
    assertEquals("a word that fits keeps its size",10f,RemoteFacePaint.labelSize(50f,57f),0f)
  }
}
