package controller.plus

import org.junit.Assert.*
import org.junit.Test
import controller.plus.ConnectionIndicator.State.CONNECTING
import controller.plus.ConnectionIndicator.State.DEGRADED
import controller.plus.ConnectionIndicator.Light.OFF
import controller.plus.ConnectionIndicator.Light.BUSY
import controller.plus.ConnectionIndicator.Light.SLOW

class ConnectionIndicatorTest {
  @Test fun disconnectedStatesNeverShowSignalEvenWithAnOldPing() {
    for (ms in listOf(null, 6.0, 300.0)) {
      assertEquals(ConnectionIndicator(OFF, 0), ConnectionIndicator.of(ConnectionIndicator.State.OFF, ms))
      assertEquals(ConnectionIndicator(BUSY, 0), ConnectionIndicator.of(CONNECTING, ms))
      assertEquals(ConnectionIndicator(ConnectionIndicator.Light.LOST, 0), ConnectionIndicator.of(ConnectionIndicator.State.LOST, ms))
    }
  }
  @Test fun roundTripThresholdsAndUnknownPing() {
    for ((ms, dots) in listOf(null to 2, 0.0 to 3, 40.0 to 3, 40.01 to 2, 70.0 to 2, 100.0 to 2, 100.01 to 1, 119.99 to 1)) {
      assertEquals(ConnectionIndicator(ConnectionIndicator.Light.CONNECTED, dots), ConnectionIndicator.of(ConnectionIndicator.State.CONNECTED, ms))
    }
    for (ms in listOf(120.0, 137.0, 200.0, 250.0, 300.0, 10000.0))
      assertEquals(ConnectionIndicator(SLOW, 1), ConnectionIndicator.of(ConnectionIndicator.State.CONNECTED, ms))
  }
  @Test fun degradedOverridesFastAndMissingMeasurements() {
    for (ms in listOf(null, 6.0, 70.0, 300.0))
      assertEquals(ConnectionIndicator(SLOW, 1), ConnectionIndicator.of(DEGRADED, ms))
  }
  @Test fun invalidMeasurementsAreUnknown() {
    for (ms in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY))
      assertEquals(2, ConnectionIndicator.of(ConnectionIndicator.State.CONNECTED, ms).dots)
  }
  @Test fun bluetoothNeverInventsSignalQuality() {
    assertEquals(ConnectionIndicator(ConnectionIndicator.Light.CONNECTED, 0), ConnectionIndicator.bluetooth(true, false))
    assertEquals(ConnectionIndicator(BUSY, 0), ConnectionIndicator.bluetooth(false, true))
    assertEquals(ConnectionIndicator(OFF, 0), ConnectionIndicator.bluetooth(false, false))
  }
  @Test fun meaningsAndColoursMatchTheReference() {
    assertEquals(0xff4ade80.toInt(), ConnectionIndicator.Light.CONNECTED.color)
    assertEquals(0xfffbbf24.toInt(), SLOW.color)
    assertEquals(SLOW.color, BUSY.color)
    assertEquals(0xffef4444.toInt(), ConnectionIndicator.Light.LOST.color)
    assertEquals(0xff5a1d1d.toInt(), OFF.color)
    assertEquals("Connected", ConnectionIndicator.Light.CONNECTED.meaning)
    assertEquals("Connecting", BUSY.meaning)
    assertEquals("Connection slow", SLOW.meaning)
    assertEquals("Connection lost", ConnectionIndicator.Light.LOST.meaning)
  }
}
