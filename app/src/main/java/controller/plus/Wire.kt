package controller.plus

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One controller state: 4 axes (left x/y, right x/y), 16 standard buttons, optional motion. */
class Controls(
  val axes: DoubleArray = DoubleArray(4),
  val buttons: DoubleArray = DoubleArray(16),
  /** "gyro" (3), "accel" (3), "orientation" (4), or null. */
  var motion: Map<String, DoubleArray>? = null,
  /** Touch capture time in Android's monotonic uptime clock, never wall time. */
  var at: Double? = null,
) {
  fun copy() = Controls(axes.copyOf(), buttons.copyOf(), motion?.mapValues { it.value.copyOf() }, at)
  val neutral get() = axes.all { it == 0.0 } && buttons.all { it == 0.0 } && motion == null
}

/** Hold local keys under the finger across a connection change. Only a new press
 *  after release can go to the host. Other simultaneous buttons work normally. */
internal class LinkPresses {
  private var down = 0
  private var local = 0
  private var partsDown = emptySet<String>()
  private var localParts = emptySet<String>()
  fun pause() { local = down; localParts = partsDown }

  /** [lever] is a button that repeats a lever's position (the throttle on the right trigger). It
   *  is no press: it goes out again as soon as the host is back. */
  fun route(state: Controls, paused: Boolean, lever: Int = -1): Controls? {
    down = 0
    for (i in state.buttons.indices) if (state.buttons[i] > 0.0 && i != lever) down = down or (1 shl i)
    if (paused) { local = down; return null }
    local = local and down
    if (local == 0) return state
    val result = state.copy()
    for (i in result.buttons.indices) if ((local and (1 shl i)) != 0) result.buttons[i] = 0.0
    return result
  }

  fun parts(held: List<String>, paused: Boolean): List<String> {
    partsDown = held.toSet()
    if (paused) { localParts = partsDown; return emptyList() }
    localParts = localParts.intersect(partsDown)
    return held.filterNot { it in localParts }
  }
}

/**
 * Controller+ wire format 1, the same bytes as the SDK's src/wire.mjs: compact binary input, ping
 * and pong. Input is 6 bytes for buttons only, 10 with sticks, 12 with analog triggers.
 */
object Wire {
  const val INPUT: Byte = 1
  const val PING: Byte = 2
  const val PONG: Byte = 3
  private const val STICKS = 1
  private const val TRIGGERS = 2
  private const val GYRO = 4
  private const val ACCEL = 8
  private const val ORIENTATION = 16
  private const val TIME = 32

  private fun finite(v: Double) = if (v.isFinite()) v else 0.0
  // Ties round up, like JavaScript's Math.round in the SDK.
  private fun int8(v: Double) = max(-127, min(127, (finite(v) * 127).roundToInt()))
  private fun uint8(v: Double) = max(0, min(255, (finite(v) * 255).roundToInt()))
  private fun int16(v: Double, scale: Double) = max(-32767, min(32767, (finite(v) * scale).roundToInt()))

  fun encodeInput(c: Controls, seq: Int, time: Double? = null): ByteArray {
    require(time == null || (time.isFinite() && time >= 0 && time <= 9007199254740991.0))
    var mask = 0
    for (i in 0 until 16) if (i < c.buttons.size && c.buttons[i] >= 0.5) mask = mask or (1 shl i)
    val sticks = IntArray(4) { int8(if (it < c.axes.size) c.axes[it] else 0.0) }
    val lt = uint8(if (c.buttons.size > 6) c.buttons[6] else 0.0)
    val rt = uint8(if (c.buttons.size > 7) c.buttons[7] else 0.0)
    fun plain(v: Int, bit: Int) = (v == 0 && mask and bit == 0) || (v == 255 && mask and bit != 0)
    var flags = 0
    if (sticks.any { it != 0 }) flags = flags or STICKS
    if (!plain(lt, 64) || !plain(rt, 128)) flags = flags or TRIGGERS
    val motion = c.motion
    if (motion?.get("gyro")?.size == 3) flags = flags or GYRO
    if (motion?.get("accel")?.size == 3) flags = flags or ACCEL
    if (motion?.get("orientation")?.size == 4) flags = flags or ORIENTATION
    if (time != null) flags = flags or TIME
    val size = 6 + (if (flags and STICKS != 0) 4 else 0) + (if (flags and TRIGGERS != 0) 2 else 0) +
      (if (flags and GYRO != 0) 6 else 0) + (if (flags and ACCEL != 0) 6 else 0) + (if (flags and ORIENTATION != 0) 8 else 0) + (if (time != null) 4 else 0)
    val out = ByteArray(size)
    out[0] = INPUT
    out[1] = (seq and 0xff).toByte()
    out[2] = ((seq shr 8) and 0xff).toByte()
    out[3] = flags.toByte()
    out[4] = (mask and 0xff).toByte()
    out[5] = ((mask shr 8) and 0xff).toByte()
    var at = 6
    if (flags and STICKS != 0) for (s in sticks) out[at++] = s.toByte()
    if (flags and TRIGGERS != 0) { out[at++] = lt.toByte(); out[at++] = rt.toByte() }
    fun vector(list: DoubleArray, scale: Double) {
      for (v in list) {
        val x = int16(v, scale) and 0xffff
        out[at++] = (x and 0xff).toByte()
        out[at++] = ((x shr 8) and 0xff).toByte()
      }
    }
    if (flags and GYRO != 0) vector(motion!!["gyro"]!!, 327.0)
    if (flags and ACCEL != 0) vector(motion!!["accel"]!!, 327.0)
    if (flags and ORIENTATION != 0) vector(motion!!["orientation"]!!, 32767.0)
    if (time != null) {
      val stamp = time.toLong() and 0xffffffffL
      repeat(4) { out[at++] = (stamp ushr (it * 8)).toByte() }
    }
    return out
  }

  fun encodePing(id: Int, roundTripMs: Double?): ByteArray {
    val rtt = roundTripMs?.let { max(0, min(65534, it.roundToInt())) } ?: 65535
    return byteArrayOf(PING, (id and 0xff).toByte(), ((id shr 8) and 0xff).toByte(), (rtt and 0xff).toByte(), ((rtt shr 8) and 0xff).toByte())
  }

  fun encodePong(id: Int): ByteArray = byteArrayOf(PONG, (id and 0xff).toByte(), ((id shr 8) and 0xff).toByte())

  /** The id of a ping (5 bytes) or pong (3 bytes) frame of the given kind, or null. */
  fun id(data: ByteArray, kind: Byte): Int? {
    if (data.size != (if (kind == PING) 5 else 3) || data[0] != kind) return null
    return (data[1].toInt() and 0xff) or ((data[2].toInt() and 0xff) shl 8)
  }

  /** True when two input frames differ only by one quantization step on sticks or triggers. */
  fun jitterOnly(a: ByteArray, b: ByteArray?): Boolean {
    if (b == null || a.size != b.size) return false
    val flags = a[3].toInt() and 0xff
    if (a[3] != b[3] || flags and (STICKS or TRIGGERS).inv() != 0 || a[4] != b[4] || a[5] != b[5]) return false
    val stickBytes = if (flags and STICKS != 0) 4 else 0
    for (i in 6 until a.size) {
      val signed = i < 6 + stickBytes
      val x = if (signed) a[i].toInt() else a[i].toInt() and 0xff
      val y = if (signed) b[i].toInt() else b[i].toInt() and 0xff
      if (kotlin.math.abs(x - y) > 1) return false
    }
    return true
  }
}

/** Delayed work for the pacer: the main thread in the app, a fake clock in tests. */
interface PacerTimers {
  fun post(delayMs: Long, work: Runnable)
  fun cancel(work: Runnable)
}

class HandlerTimers(private val handler: Handler = Handler(Looper.getMainLooper())) : PacerTimers {
  override fun post(delayMs: Long, work: Runnable) { handler.postDelayed(work, delayMs) }
  override fun cancel(work: Runnable) = handler.removeCallbacks(work)
}

/**
 * Decides when input leaves the phone (the SDK's InputPacer): button changes at once, analog
 * coalesced per route, jitter held back, a held state refreshed, a neutral phone silent.
 */
class InputPacer(private val timers: PacerTimers = HandlerTimers(), private val clock: () -> Double = { SystemClock.uptimeMillis().toDouble() }) {
  data class Pacing(val minIntervalMs: Double, val repeatsMs: List<Double>, val refreshMs: Double, val pingMs: Double, val reliableEdges: Boolean, val settleMs: Double = 100.0) {
    companion object {
      val SOCKET = Pacing(16.0, emptyList(), 400.0, 2000.0, false, settleMs = 50.0)
      val LAN = Pacing(8.0, listOf(30.0), 400.0, 2000.0, false, settleMs = 30.0)
      val P2P = Pacing(8.0, listOf(40.0), 400.0, 2000.0, false, settleMs = 30.0)
      val TURN = Pacing(40.0, emptyList(), 450.0, 4000.0, true)
      /** Pro sessions keep the full analog rate on paid relays. */
      /** Pro: up to 120 updates a second on relays (input goes out only when it changes, so the
       *  rate follows the phone's screen: 120 Hz reports touches 120 times a second). */
      val TURN_PRO = Pacing(8.0, emptyList(), 400.0, 2000.0, true)
      val SOCKET_PRO = Pacing(8.0, emptyList(), 400.0, 2000.0, false, 40.0)
      fun route(name: String?, premium: Boolean = false) = when (name) {
        "lan" -> LAN
        "turn" -> if (premium) TURN_PRO else TURN
        else -> P2P
      }
    }
  }

  /** bytes, repeat (a copy of the last frame), edge (a button changed). */
  var send: (ByteArray, Boolean, Boolean) -> Unit = { _, _, _ -> }
  var pacing = Pacing.SOCKET
  var timing = false
  var state = Controls(); private set
  var snapshot = Controls(); private set
  var stateAt = 0.0; private set
  var sentAt = 0.0; private set
  private var seq = 0
  private var sent: ByteArray? = null
  private var sentState: ByteArray? = null
  private var sentNeutral = true
  private var releaseCopies = false
  private var lastSentAt = Double.NEGATIVE_INFINITY
  private var pending: Runnable? = null
  private var pendingAt = 0.0
  private var refresh: Runnable? = null
  private val copies = mutableListOf<Runnable>()

  private fun after(delayMs: Double, work: () -> Unit): Runnable {
    val r = Runnable { work() }
    timers.post(max(0.0, delayMs).toLong(), r)
    return r
  }

  private fun cancel(r: Runnable?) {
    if (r != null) timers.cancel(r)
  }

  private fun sameState(a: ByteArray, b: ByteArray): Boolean {
    if (a.size != b.size) return false
    for (i in 3 until a.size) if (a[i] != b[i]) return false
    return true
  }

  private fun emit(bytes: ByteArray, repeat: Boolean, edge: Boolean) {
    lastSentAt = clock()
    send(bytes, repeat, edge)
    cancel(refresh)
    refresh = if (state.neutral) null else after(pacing.refreshMs) {
      refresh = null
      sent?.let { emit(it, true, false) }
    }
  }

  private fun sendNow() {
    cancel(pending)
    pending = null
    seq = (seq + 1) and 0xffff
    val bytes = Wire.encodeInput(state, seq, if (timing) stateAt else null)
    snapshot = state.copy()
    sentAt = stateAt
    sentState = Wire.encodeInput(state, 0)
    val previous = sent
    val edge = previous == null || previous[4] != bytes[4] || previous[5] != bytes[5]
    val releasing = state.neutral && (!sentNeutral || timing && releaseCopies)
    sentNeutral = state.neutral
    releaseCopies = releasing
    sent = bytes
    emit(bytes, false, edge)
    copies.forEach { cancel(it) }
    copies.clear()
    for (delay in if (releasing) listOf(30.0, 100.0, 250.0) else pacing.repeatsMs) {
      copies.add(after(delay) {
        if (sent === bytes) {
          emit(bytes, true, false)
          if (releasing && delay == 250.0) releaseCopies = false
        }
      })
    }
  }

  /** Offer the latest state; it is sent when and if the policy says so. Returns true when sent now. */
  fun update(controls: Controls, at: Double = controls.at ?: clock()): Boolean {
    val probe = Wire.encodeInput(controls, 0)
    // Heartbeats and render-loop offers cannot replace a queued touch's original time.
    if (!sameState(probe, Wire.encodeInput(state, 0)) || sentState == null) {
      stateAt = at
    }
    state = controls.copy()
    val last = sentState
    if (last != null && sameState(probe, last)) return false
    val buttonsChanged = last == null || probe[4] != last[4] || probe[5] != last[5]
    val now = clock()
    val wait = (if (Wire.jitterOnly(probe, last)) pacing.settleMs else pacing.minIntervalMs) - (now - lastSentAt)
    // Release a stick or pedal independently of other held controls.
    val urgent = (snapshot.motion != null && controls.motion == null) ||
      (0..2 step 2).any { i -> controls.axes[i] == 0.0 && controls.axes[i+1] == 0.0 &&
        (snapshot.axes[i] != 0.0 || snapshot.axes[i+1] != 0.0) } ||
      (6..7).any { controls.buttons[it] == 0.0 && snapshot.buttons[it] > 0 } ||
      (0..3).any { i ->
        val a = controls.axes[i]; val b = snapshot.axes[i]
        a*b < 0 && minOf(kotlin.math.abs(a),kotlin.math.abs(b)) >= .08
      }
    if (buttonsChanged || urgent || wait <= 0) {
      sendNow()
      return true
    }
    // A real move never waits behind a jitter hold-back that is already pending.
    if (pending != null && pendingAt > now + wait + 1) {
      cancel(pending)
      pending = null
    }
    if (pending == null) {
      pendingAt = now + wait
      pending = after(wait) {
        pending = null
        val s = sentState
        if (s != null && sameState(Wire.encodeInput(state, 0), s)) return@after
        sendNow()
      }
    }
    return false
  }

  /** Sends the current state now, for example after a route change. */
  fun flush(at: Double = clock()) {
    stateAt = at
    val last = sent
    // Focus loss and menu entry can request neutral more than once. Preserve its release
    // timers instead of replacing them with the route's shorter ordinary repeat policy.
    if (!timing && releaseCopies && state.neutral && last != null && sentState?.let { sameState(Wire.encodeInput(state, 0), it) } == true) emit(last, true, false)
    else sendNow()
  }

  /** Begin a new route with one current snapshot, discarding the old route's queued copies. */
  fun replay(controls: Controls) {
    reset()
    update(controls)
  }
  /** Forget what was sent, so the next update goes out as new. */
  fun reset() {
    stop()
    state = Controls()
    snapshot = Controls()
    stateAt = 0.0
    sentAt = 0.0
    sent = null
    sentState = null
    sentNeutral = true
    lastSentAt = Double.NEGATIVE_INFINITY
  }

  fun stop() {
    cancel(pending)
    cancel(refresh)
    copies.forEach { cancel(it) }
    pending = null
    refresh = null
    copies.clear()
    releaseCopies = false
  }
}
