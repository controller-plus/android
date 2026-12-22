package controller.plus

/** Connection policy shared by every controller. Round trips are measured in milliseconds. */
data class ConnectionIndicator(val light: Light, val dots: Int) {
  enum class State { OFF, CONNECTING, CONNECTED, DEGRADED, LOST }
  enum class Light(val color: Int, val meaning: String) {
    OFF(0xff5a1d1d.toInt(), "Not connected"),
    BUSY(0xfffbbf24.toInt(), "Connecting"),
    CONNECTED(0xff4ade80.toInt(), "Connected"),
    SLOW(0xfffbbf24.toInt(), "Connection slow"),
    LOST(0xffef4444.toInt(), "Connection lost");
    /** [meaning] in the player's language, for screen readers. */
    val shown get() = when (this) {
      OFF -> tr("Not connected"); BUSY -> tr("Connecting"); CONNECTED -> tr("Connected"); SLOW -> tr("Connection slow"); LOST -> tr("Connection lost")
    }
  }
  companion object {
    const val SLOW_MS = 120.0
    fun of(state: State, roundTripMs: Double? = null): ConnectionIndicator {
      val ms = roundTripMs?.takeIf { it.isFinite() && it >= 0 }
      return when (state) {
        State.OFF -> ConnectionIndicator(Light.OFF, 0)
        State.CONNECTING -> ConnectionIndicator(Light.BUSY, 0)
        State.LOST -> ConnectionIndicator(Light.LOST, 0)
        State.DEGRADED -> ConnectionIndicator(Light.SLOW, 1)
        State.CONNECTED -> ConnectionIndicator(
          if (ms != null && ms >= SLOW_MS) Light.SLOW else Light.CONNECTED,
          when { ms == null -> 2; ms <= 40 -> 3; ms <= 100 -> 2; else -> 1 })
      }
    }
    // HID has no ping protocol: a connected host lights the lamp without inventing signal quality.
    fun bluetooth(connected: Boolean, connecting: Boolean) = ConnectionIndicator(
      if (connected) Light.CONNECTED else if (connecting) Light.BUSY else Light.OFF, 0)
  }
}
