package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionWatchdogTest {
  @Test fun directConnectionGetsSixAndAHalfSeconds() {
    assertEquals(ConnectionWatchdog.Decision.HEALTHY, ConnectionWatchdog.decide(7500.0, 1000.0, 1000.0, 2000.0, false))
    assertEquals(ConnectionWatchdog.Decision.RECONNECT, ConnectionWatchdog.decide(7501.0, 1000.0, 1000.0, 2000.0, false))
  }
  @Test fun slowRelayGetsThreePointTwoPingIntervals() {
    assertEquals(ConnectionWatchdog.Decision.HEALTHY, ConnectionWatchdog.decide(13800.0, 1000.0, 1000.0, 4000.0, true))
    assertEquals(ConnectionWatchdog.Decision.FALL_BACK, ConnectionWatchdog.decide(13801.0, 1000.0, 1000.0, 4000.0, true))
  }
  @Test fun silentPeerFallsBackEvenWhenSocketIsAlive() {
    assertEquals(ConnectionWatchdog.Decision.FALL_BACK, ConnectionWatchdog.decide(8000.0, 7900.0, 1000.0, 2000.0, true))
  }
  @Test fun fallbackGetsItsOwnGraceThenReconnectsIfSocketStaysSilent() {
    assertEquals(ConnectionWatchdog.Decision.FALL_BACK, ConnectionWatchdog.decide(8000.0, 1000.0, 1000.0, 2000.0, true))
    assertEquals(ConnectionWatchdog.Decision.HEALTHY, ConnectionWatchdog.decide(14000.0, 8000.0, 1000.0, 2000.0, false))
    assertEquals(ConnectionWatchdog.Decision.RECONNECT, ConnectionWatchdog.decide(14501.0, 8000.0, 1000.0, 2000.0, false))
  }
  @Test fun noTimeoutBeforeFirstWelcomeAndTrafficKeepsConnectionAlive() {
    assertEquals(ConnectionWatchdog.Decision.HEALTHY, ConnectionWatchdog.decide(90000.0, 0.0, 0.0, 2000.0, false))
    assertEquals(ConnectionWatchdog.Decision.HEALTHY, ConnectionWatchdog.decide(90000.0, 89999.0, 89999.0, 2000.0, true))
  }
}
