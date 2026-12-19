package controller.plus

import org.junit.Assert.*
import org.junit.Test

class SurfaceKeyGesturesTest {
  private class Clock:SurfaceKeyGestures.Clock {
    private data class Task(val time:Long,val action:()->Unit)
    private var time=0L
    private val tasks=mutableListOf<Task>()
    override fun now()=time
    override fun later(delay:Long,action:()->Unit):Any=Task(time+delay,action).also {tasks.add(it)}
    override fun cancel(token:Any){tasks.remove(token)}
    fun advance(ms:Long) {
      val end=time+ms
      while(true){val next=tasks.filter{it.time<=end}.minByOrNull{it.time}?:break;tasks.remove(next);time=next.time;next.action()}
      time=end
    }
  }
  private val clock=Clock()
  private val events=mutableListOf<String>()
  private var haptics=0
  private val gestures=SurfaceKeyGestures(clock){haptics++}
  private fun down(id:String="key",vararg kinds:String){gestures.down(id,kinds.toSet()){events.add("$id:${it?:"tap"}")}}
  @Test fun holdTapSendsOnlyOnReleaseBefore450ms(){down(kinds=arrayOf("hold"));clock.advance(449);assertTrue(events.isEmpty());gestures.up("key",true);assertEquals(listOf("key:tap"),events);clock.advance(500);assertEquals(1,events.size)}
  @Test fun holdFiresOnceAt450AndReleaseDoesNothing(){down(kinds=arrayOf("hold"));clock.advance(450);assertEquals(listOf("key:hold"),events);assertEquals(1,haptics);clock.advance(1000);gestures.up("key",true);assertEquals(1,events.size)}
  @Test fun doubleWaits280AfterRelease(){down(kinds=arrayOf("double"));clock.advance(30);gestures.up("key",true);clock.advance(279);assertTrue(events.isEmpty());clock.advance(1);assertEquals(listOf("key:tap"),events)}
  @Test fun secondTapReplacesFirstAndNoTrailingTap(){down(kinds=arrayOf("double"));clock.advance(20);gestures.up("key",true);clock.advance(200);down(kinds=arrayOf("double"));clock.advance(30);gestures.up("key",true);clock.advance(600);assertEquals(listOf("key:double"),events)}
  @Test fun pendingTapIsSentBeforeSecondPressHold(){down(kinds=arrayOf("hold","double"));clock.advance(30);gestures.up("key",true);clock.advance(100);down(kinds=arrayOf("hold","double"));clock.advance(449);assertTrue(events.isEmpty());clock.advance(1);gestures.up("key",true);clock.advance(300);assertEquals(listOf("key:tap","key:hold"),events);assertEquals(1,haptics)}
  @Test fun lateSecondTapBecomesTwoTaps(){down(kinds=arrayOf("double"));gestures.up("key",true);clock.advance(281);down(kinds=arrayOf("double"));gestures.up("key",true);clock.advance(280);assertEquals(listOf("key:tap","key:tap"),events)}
  @Test fun differentKeysHaveIndependentTimers(){down("a","double");gestures.up("a",true);clock.advance(100);down("b","hold");clock.advance(180);assertEquals(listOf("a:tap"),events);clock.advance(270);assertEquals(listOf("a:tap","b:hold"),events)}
  @Test fun holdFlushesPendingTapOnAnotherKeyBeforeItsDeadline(){
    down("b","hold");clock.advance(250);down("a","double");gestures.up("a",true)
    clock.advance(200);assertEquals(listOf("a:tap","b:hold"),events)
    gestures.up("b",true);clock.advance(1000);assertEquals(2,events.size)
  }
  @Test fun cancellingSecondPressDropsItsWaitingTap(){
    down(kinds=arrayOf("hold","double"));gestures.up("key",true);clock.advance(100)
    down(kinds=arrayOf("hold","double"));gestures.cancel("key");clock.advance(1000)
    assertTrue(events.isEmpty())
  }
  @Test fun cancelDropsAllTimers(){down("a","double");gestures.up("a",true);down("b","hold");gestures.cancel();clock.advance(1000);assertTrue(events.isEmpty());assertEquals(0,haptics)}
  @Test fun releaseOutsideDoesNotTap(){down(kinds=arrayOf("hold","double"));clock.advance(100);gestures.up("key",false);clock.advance(1000);assertTrue(events.isEmpty())}
  @Test fun rejectedSecondTapPreservesFirst(){down(kinds=arrayOf("hold","double"));gestures.up("key",true);clock.advance(100);down(kinds=arrayOf("hold","double"));gestures.up("key",false);clock.advance(500);assertEquals(listOf("key:tap"),events)}
  @Test fun keysWithoutGesturesReleaseImmediately(){down();assertTrue(events.isEmpty());gestures.up("key",true);assertEquals(listOf("key:tap"),events)}
}
