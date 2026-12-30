package controller.plus

import org.junit.Assert.*
import org.junit.Test

class LateReleasesTest {
  private class Clock : PacerTimers {
    private val work = mutableListOf<Pair<Long, Runnable>>()
    private var now = 0L
    override fun post(delayMs: Long, work: Runnable) { this.work.add(now + delayMs to work) }
    override fun cancel(work: Runnable) { this.work.removeAll { it.second === work } }
    fun pass(ms: Long) { now += ms; val due = work.filter { it.first <= now }; work.removeAll(due); due.forEach { it.second.run() } }
  }

  @Test fun aKeyPressedForAMomentComesUpByItself() {
    val clock = Clock(); val late = LateReleases(clock); var up = 0
    late.after(140) { up++ }
    clock.pass(139); assertEquals(0, up)
    clock.pass(1); assertEquals(1, up)
    clock.pass(1000); assertEquals(1, up)
  }

  /** RESUME by TalkBack: the list closes within the 140 ms, the pad goes and the flight stick's lever is sent
   *  again. The pad's late release would have set it to zero. */
  @Test fun nothingComesUpOnceTheControllerIsGone() {
    val clock = Clock(); val late = LateReleases(clock); val sent = mutableListOf<String>()
    late.after(140) { sent += "a neutral pad" }; late.after(160) { sent += "a neutral stick" }
    clock.pass(100); late.cancel(); sent += "throttle 60 %"
    clock.pass(1000)
    assertEquals(listOf("throttle 60 %"), sent)
    // The next key of the same pad comes up again.
    late.after(140) { sent += "later" }; clock.pass(140)
    assertEquals(listOf("throttle 60 %", "later"), sent)
  }
}
