package controller.plus

import org.junit.Assert.*
import org.junit.Test

class PlayReviewTest {
  @Test fun aLongIdleConnectionAndHeldControlsNeverQualify() {
    val game = PlayedGame()
    assertFalse(game.qualifies(3_600_000))
    val held = Controls()
    held.buttons[0] = 1.0
    repeat(1800) {
      held.axes[0] = if (it % 2 == 0) 0.06 else -0.06
      game.controls(held, it * 1000L)
    }
    assertEquals(0L, game.activeMs)
  }

  @Test fun activeMinutesAndRecentInputAreRequired() {
    val game = PlayedGame()
    repeat(600) { game.action(it * 1000L) }
    assertFalse(game.qualifies(599_000))
    game.action(600_000)
    assertTrue(game.qualifies(600_000))
    assertTrue(game.qualifies(645_000))
    assertFalse(game.qualifies(645_001))
    game.action(690_000)
    assertEquals(0L, game.activeMs)
  }

  @Test fun inputDeltasDoNotBridgeAnIdleOrPausedInterval() {
    val state = Controls()
    val game = PlayedGame()
    state.axes[0] = 0.4
    game.controls(state, 0)
    state.axes[0] = 0.45
    game.controls(state, 4000)
    state.buttons[7] = 0.6
    game.controls(state, 6000)
    assertEquals(6000L, game.activeMs)
    game.pause()
    game.action(8000)
    game.action(19_000)
    assertEquals(6000L, game.activeMs)
    game.action(29_000)
    assertEquals(16_000L, game.activeMs)
    game.action(28_000)
    assertEquals(0L, game.activeMs)
  }

  @Test fun reconnectPreservesEarnedTimeAndIgnoresTheGap() {
    val g = PlayedGame()
    repeat(581) { g.action(it * 1000L) }
    g.pause()
    g.action(585000)
    assertEquals(580000L, g.activeMs)
    g.action(595000)
    assertFalse(g.qualifies(595000))
    g.action(605000)
    assertTrue(g.qualifies(605000))
  }

  @Test fun realButtonChangesCountButReleasesDoNotRefreshRecency() {
    val g = PlayedGame()
    val c = Controls()
    for (i in 0..120) {
      c.buttons[0] = 1.0
      g.controls(c, i * 5000L)
      c.buttons[0] = 0.0
      g.controls(c, i * 5000L + 100)
    }
    assertTrue(g.qualifies(601000))
    assertFalse(g.qualifies(645050))
  }

  @Test fun staleStoreRepliesAndChangedScreensNeverLaunch() {
    val w = ReviewWindow()
    val one = w.arm(0)
    w.cancel()
    assertFalse(w.claim(one, 2000, true))
    val two = w.arm(0)
    val three = w.arm(1)
    assertFalse(w.claim(two, 2001, true))
    assertFalse(w.claim(three, 2001, false))
    assertFalse(w.claim(three, 2002, true))
    assertFalse(w.claim(w.arm(0), 1999, true))
    assertFalse(w.claim(w.arm(0), 12_001, true))
    val ticket = w.arm(0)
    assertTrue(w.claim(ticket, 2000, true))
    assertFalse(w.claim(ticket, 2001, true))
  }

  @Test fun oneRequestPerVersionAndAtLeast180DaysApart() {
    val wall = 1_800_000_000_000L
    val day = 86_400_000L
    assertTrue(ReviewWindow.due(null, 0, "1", wall))
    assertFalse(ReviewWindow.due("1", wall, "1", wall+365*day))
    assertFalse(ReviewWindow.due("1", wall, "2", wall-1))
    assertFalse(ReviewWindow.due("1", wall, "2", wall+179*day))
    assertTrue(ReviewWindow.due("1", wall, "2", wall+180*day))
  }
}
