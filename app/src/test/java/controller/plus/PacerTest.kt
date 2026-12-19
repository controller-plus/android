package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The InputPacer against a fake clock: the SDK's pacer tests (opensource/sdk/tests/wire.test.mjs). */
class PacerTest {
  /** Timers that fire only when the test advances time, in deadline order. */
  private class FakeClock : PacerTimers {
    var now = 0.0
    private class Timer(val at: Double, val work: Runnable)
    private val timers = mutableListOf<Timer>()
    override fun post(delayMs: Long, work: Runnable) { timers.add(Timer(now + delayMs, work)) }
    override fun cancel(work: Runnable) { timers.removeAll { it.work === work } }
    fun advance(ms: Double) {
      val end = now + ms
      while (true) {
        val next = timers.minByOrNull { it.at } ?: break
        if (next.at > end) break
        timers.remove(next)
        now = next.at
        next.work.run()
      }
      now = end
    }
  }

  private class Sent(val seq: Int, val repeat: Boolean, val at: Double)

  private fun pacer(c: FakeClock, sent: MutableList<Sent>, pacing: InputPacer.Pacing): InputPacer {
    val p = InputPacer(c) { c.now }
    p.pacing = pacing
    p.send = { bytes, repeat, _ -> sent.add(Sent((bytes[1].toInt() and 0xff) or ((bytes[2].toInt() and 0xff) shl 8), repeat, c.now)) }
    return p
  }

  private fun stick(x: Double) = Controls().also { it.axes[0] = x }

  @Test fun aRealMoveDoesNotWaitBehindAPendingJitterHoldBack() {
    val c = FakeClock()
    val sent = mutableListOf<Sent>()
    val p = pacer(c, sent, InputPacer.Pacing(16.0, emptyList(), 400.0, 2000.0, false, settleMs = 100.0))
    p.update(stick(0.5))
    c.advance(5.0)
    p.update(stick(0.5 + 1 / 127.0))
    c.advance(5.0)
    p.update(stick(0.6))
    c.advance(10.0)
    assertEquals("the steering move goes out at the normal rate, not after the hold-back", 2, sent.size)
    assertEquals(16.0, sent[1].at, 0.0)
    p.stop()
  }

  @Test fun jitterSizedChangesAreHeldBack() {
    val c = FakeClock()
    val sent = mutableListOf<Sent>()
    val p = pacer(c, sent, InputPacer.Pacing(16.0, emptyList(), 400.0, 2000.0, false, settleMs = 100.0))
    p.update(stick(0.5))
    c.advance(30.0)
    p.update(stick(0.5 + 1 / 127.0))
    c.advance(30.0)
    assertEquals("a one-step wobble waits", 1, sent.size)
    c.advance(80.0)
    assertEquals("and goes out once it has settled", 2, sent.size)
    p.update(stick(0.6))
    c.advance(20.0)
    assertEquals("a real movement goes out at the normal rate", 3, sent.size)
    p.stop()
  }

  @Test fun changesAreSentCoalescedRepeatedAndSilentWhenIdle() {
    val c = FakeClock()
    val sent = mutableListOf<Sent>()
    val p = pacer(c, sent, InputPacer.Pacing(16.0, listOf(40.0, 120.0), 400.0, 2000.0, false))
    p.update(Controls())
    assertEquals("first state goes out", 1, sent.size)
    c.advance(5000.0)
    assertEquals("a neutral state is repeated twice on a lossy route, then silence", 3, sent.size)
    sent.clear()
    for (i in 1..10) {
      p.update(stick(i / 10.0))
      c.advance(4.0)
    }
    assertTrue("analog movement is coalesced to one frame per 16 ms", sent.count { !it.repeat } <= 3)
    c.advance(30.0)
    val last = sent.last()
    sent.clear()
    c.advance(1000.0)
    assertTrue("a held stick is refreshed with the same sequence", sent.size >= 3 && sent.all { it.repeat && it.seq == last.seq })
    sent.clear()
    p.update(stick(1.0).also { it.buttons[0] = 1.0 })
    assertEquals("a button change goes out at once", 1, sent.size)
    assertTrue(sent[0].seq == (last.seq + 1) and 0xffff)
    p.stop()
  }

  @Test fun anUnchangedStateIsNotSent() {
    val c = FakeClock()
    val sent = mutableListOf<Sent>()
    val p = pacer(c, sent, InputPacer.Pacing(16.0, emptyList(), 400.0, 2000.0, false))
    p.update(Controls())
    p.update(Controls())
    c.advance(10_000.0)
    assertEquals(1, sent.size)
  }

  @Test fun releasesHaveThreeExtraCopiesOnEveryRouteThenGoQuiet() {
    for (policy in listOf(InputPacer.Pacing.SOCKET, InputPacer.Pacing.LAN, InputPacer.Pacing.P2P, InputPacer.Pacing.TURN, InputPacer.Pacing.TURN_PRO)) {
      for (held in listOf(stick(-1.0), Controls().also { it.buttons[0] = 1.0 })) {
        val clock = FakeClock(); val sent = mutableListOf<Sent>(); val p = pacer(clock, sent, policy)
        p.update(held)
        clock.advance(500.0)
        sent.clear()
        p.update(Controls())
        clock.advance(50.0)
        val releaseAt = sent.first().at
        val seq = sent.first().seq
        clock.advance(5000.0)
        assertEquals(listOf(releaseAt, releaseAt + 30, releaseAt + 100, releaseAt + 250), sent.map { it.at })
        assertEquals(listOf(false, true, true, true), sent.map { it.repeat })
        assertTrue(sent.all { it.seq == seq })
      }
    }
  }

  @Test fun aNewPressCancelsOldReleaseCopiesAndStopCancelsEverything() {
    val clock = FakeClock(); val sent = mutableListOf<Sent>(); val p = pacer(clock, sent, InputPacer.Pacing.SOCKET)
    p.update(Controls().also { it.buttons[0] = 1.0 }); clock.advance(20.0)
    p.update(Controls()); val releaseSeq = sent.last().seq
    clock.advance(40.0)
    p.update(Controls().also { it.buttons[1] = 1.0 })
    clock.advance(300.0)
    assertEquals(2, sent.count { it.seq == releaseSeq })
    p.stop(); val count = sent.size; clock.advance(5000.0); assertEquals(count, sent.size)
    p.reset(); sent.clear(); p.update(Controls()); clock.advance(1000.0)
    assertEquals(1, sent.size)
  }

  @Test fun directMovesHaveEightMillisecondPacingAndThirtyMillisecondSettle() {
    for (policy in listOf(InputPacer.Pacing.LAN, InputPacer.Pacing.P2P)) {
      assertEquals(8.0, policy.minIntervalMs, 0.0); assertEquals(30.0, policy.settleMs, 0.0)
      val clock = FakeClock(); val sent = mutableListOf<Sent>(); val p = pacer(clock, sent, policy)
      p.update(stick(0.5)); clock.advance(1.0); p.update(stick(0.6)); clock.advance(7.0)
      assertEquals(listOf(0.0, 8.0), sent.map { it.at })
      p.stop()
    }
    assertEquals(50.0, InputPacer.Pacing.SOCKET.settleMs, 0.0)
  }

  @Test fun forcedNeutralDoesNotCancelTheReleaseCopies() {
    val clock = FakeClock(); val sent = mutableListOf<Sent>(); val p = pacer(clock, sent, InputPacer.Pacing.SOCKET)
    p.update(stick(1.0)); clock.advance(20.0); p.update(Controls())
    val seq = sent.last().seq; sent.clear()
    clock.advance(10.0); p.flush(); clock.advance(300.0)
    assertEquals(listOf(30.0, 50.0, 120.0, 270.0), sent.map { it.at })
    assertTrue(sent.all { it.repeat && it.seq == seq })
  }
}
