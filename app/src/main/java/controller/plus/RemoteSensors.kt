package controller.plus

import android.hardware.*
import android.os.Handler
import android.os.SystemClock

/** Full-rate gesture detection on the motion thread; only the latest pose crosses to drawing. */
class RemoteSensors(private val sensors: SensorManager, private val main: Handler,
  private val onEvent: (RemoteMotion.Event) -> Unit) {
  val detector = RemoteMotion()
  @Volatile var latest: RemoteMotion.Result? = null; private set
  @Volatile private var epoch = 0
  @Volatile private var paused = false
  private var q: DoubleArray? = null
  private var gyro: DoubleArray? = null
  private var accel: DoubleArray? = null
  private val times = LongArray(3)
  private var listener: SensorEventListener? = null
  val available get() = TYPES.all { sensors.getDefaultSensor(it) != null }
  @Synchronized fun start(worker: Handler): Boolean {
    stop()
    if (!available) return false
    detector.restart()
    val current = epoch
    val next = object : SensorEventListener {
      override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
      override fun onSensorChanged(e: SensorEvent) = consume(current,e)
    }
    listener = next
    for (type in TYPES) if (!sensors.registerListener(next,sensors.getDefaultSensor(type),5_000,worker)) { stop();return false }
    return true
  }
  @Synchronized private fun consume(current:Int,e:SensorEvent) {
        if (current != epoch || paused) return
        val index = TYPES.indexOf(e.sensor.type)
        if (index < 0) return
        try {
          when(index) {
            0 -> q = RemoteMotion.androidOrientation(e.values)
            1 -> gyro = DoubleArray(3) { e.values[it].toDouble() }
            2 -> accel = RemoteMotion.androidAcceleration(e.values)
          }
          times[index] = e.timestamp
          val pose = q ?: return; val g = gyro ?: return; val a = accel ?: return
          // Do not combine new readings with a sensor that has stopped.
          if (times.any { e.timestamp - it > 250_000_000 || it - e.timestamp > 50_000_000 }) return
          // Sensor timestamps use elapsed realtime; input-time uses uptime, excluding sleep.
          val t = (SystemClock.uptimeMillis().toDouble() - (SystemClock.elapsedRealtimeNanos() - e.timestamp) / 1e6).coerceAtLeast(0.0)
          val result = detector.sample(t, pose, g, a) ?: return
          if (current != epoch) return
          latest = result
          for (event in result.events) main.post { if(current == epoch) onEvent(event) }
        } catch (_: IllegalArgumentException) { /* Reject malformed samples, never synthesize zeros. */ }
  }
  /** Out of focus: nothing is read, but the sensors keep running. Starting them again gives their
   *  heading a new zero, and the player would have to press CENTER after every look at the
   *  notification shade. */
  @Synchronized fun pause() { paused = true; latest = null; detector.pause() }
  /** Reads again. False when the sensors have to be started. */
  @Synchronized fun resume(): Boolean { paused = false; return listener != null }
  @Synchronized fun stop() {
    epoch++
    paused = false
    listener?.let { sensors.unregisterListener(it) }; listener = null
    // The epoch fences callbacks from the old registration. Start resets these on its worker.
    latest = null; detector.pause()
    q = null; gyro = null; accel = null; times.fill(0)
  }
  fun fresh(): RemoteMotion.Result? = latest?.takeIf { SystemClock.uptimeMillis() - it.t < 1200 }
  @Synchronized fun center(): RemoteMotion.Event {
    val event = detector.center(SystemClock.uptimeMillis().toDouble())
    // Reproject the last real reading immediately; do not wait for the next sensor callback.
    // Its original timestamp and measured rates remain intact, including freshness checks.
    latest = latest?.let { result ->
      val motion=result.motion + ("orientation" to detector.centeredOrientation()!!)
      result.copy(pointer = DoubleArray(2),motion=motion,events=emptyList(),centre=RemoteCentre.evaluate(motion))
    }
    return event
  }
  /** Instrumentation only. Release builds reject injection; samples take the real detector path. */
  @Synchronized internal fun injectForTest(t: Double, orientation: DoubleArray, gyro: DoubleArray, accel: DoubleArray) {
    check(BuildConfig.DEBUG) { "Motion injection is available only in debug builds" }
    check(listener == null) { "Stop hardware sampling before injecting motion" }
    val result = detector.sample(t, orientation, gyro, accel) ?: return
    latest = result
    val current = epoch
    result.events.forEach { event -> main.post { if (epoch == current) onEvent(event) } }
  }
  companion object { private val TYPES = listOf(Sensor.TYPE_GAME_ROTATION_VECTOR,Sensor.TYPE_GYROSCOPE,Sensor.TYPE_LINEAR_ACCELERATION) }
}
