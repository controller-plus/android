package controller.plus

import org.json.JSONObject

/** Button revisions are separate from the wrapping analog packet sequence. */
class PeerInputDrain {
  data class Edge(val revision: Long, val buttons: List<Double>, val index: Long) {
    fun json() = JSONObject().put("revision", revision).put("buttons", org.json.JSONArray(buttons))
  }
  var negotiated = false
  var activated = false; private set
  var epoch = java.util.UUID.randomUUID().toString(); private set
  val inputs = mutableListOf<Edge>()
  var last: ByteArray? = null; private set
  var revision = 0L; private set
  private var index = 0L
  private var acknowledgedThrough = 0L
  private var omittedThrough: Long? = null
  private var lastButtons: List<Double>? = null
  val safe get() = omittedThrough == null && inputs.firstOrNull()?.let { index - it.index < 4096 } != false
  val transferable get() = omittedThrough == null
  fun payload() = JSONObject().put("epoch", epoch).put("revision", revision)
    .put("buttons", org.json.JSONArray(inputs.map { it.json() }))
  fun prefixPayload() = JSONObject().put("epoch", epoch).put("revision", inputs.lastOrNull()?.revision ?: acknowledgedThrough)
    .put("buttons", org.json.JSONArray(inputs.map { it.json() }))
  fun socketPayloads(): List<JSONObject> = if (inputs.isEmpty()) listOf(JSONObject().put("epoch", epoch).put("revision", acknowledgedThrough).put("buttons", org.json.JSONArray()))
    else inputs.chunked(64).map { batch -> JSONObject().put("epoch", epoch).put("revision", batch.last().revision).put("buttons", org.json.JSONArray(batch.map { it.json() })) }
  companion object {
    fun sequence(bytes: ByteArray) = (bytes[1].toInt() and 255) or ((bytes[2].toInt() and 255) shl 8)
    /** The exact axes/buttons identified by a wire packet, for common JSON copies. */
    fun snapshot(bytes: ByteArray): Controls? {
      if (bytes.size < 6 || bytes[0].toInt() != 1) return null
      val mask = (bytes[4].toInt() and 255) or ((bytes[5].toInt() and 255) shl 8)
      val state = Controls(buttons = DoubleArray(16) { if (mask and (1 shl it) == 0) 0.0 else 1.0 })
      var at = 6
      if (bytes[3].toInt() and 1 != 0) {
        if (bytes.size < at + 4) return null
        for (i in 0..3) state.axes[i] = (bytes[at++].toDouble() / 127).coerceIn(-1.0, 1.0)
      }
      if (bytes[3].toInt() and 2 != 0) {
        if (bytes.size < at + 2) return null
        state.buttons[6] = (bytes[at++].toInt() and 255) / 255.0
        state.buttons[7] = (bytes[at].toInt() and 255) / 255.0
      }
      return state
    }
  }
  fun sent(bytes: ByteArray, edge: Boolean): Edge? {
    if (bytes.size < 6 || bytes[0].toInt() != 1) return null
    last?.let { index += (sequence(bytes) - sequence(it)) and 65535 }
    last = bytes.copyOf()
    val mask = (bytes[4].toInt() and 255) or ((bytes[5].toInt() and 255) shl 8)
    val buttons = (0..15).map { if (mask and (1 shl it) == 0) 0.0 else 1.0 }.toMutableList()
    if (bytes[3].toInt() and 2 != 0) {
      val offset = 6 + if (bytes[3].toInt() and 1 != 0) 4 else 0
      if (bytes.size < offset + 2) return null
      buttons[6] = (bytes[offset].toInt() and 255) / 255.0; buttons[7] = (bytes[offset + 1].toInt() and 255) / 255.0
    }
    if (buttons == lastButtons) return null
    lastButtons = buttons
    val change = Edge(++revision, buttons, index)
    if (inputs.size < 256) inputs.add(change) else omittedThrough = revision
    return change
  }
  /** The receiver acknowledges this exact revision only after every predecessor. */
  fun acknowledge(revision: Long) {
    if (revision < 0 || revision > this.revision) return
    if (negotiated) activated = true
    acknowledgedThrough = maxOf(acknowledgedThrough, revision)
    inputs.removeAll { it.revision <= revision }
    if (omittedThrough?.let { revision >= it } == true) omittedThrough = null
  }
  fun reset() {
    inputs.clear(); last = null; revision = 0; index = 0; acknowledgedThrough = 0; omittedThrough = null
    lastButtons = null; negotiated = false; activated = false; epoch = java.util.UUID.randomUUID().toString()
  }
}

/** An address is a hint; only the saved certificate authenticates the computer. */
data class DirectAddress(val host: String, val port: Int) {
  companion object {
    fun valid(host: String, port: Int): DirectAddress? {
      if (port !in 1..65535 || host.length !in 1..253 || !host.matches(Regex("[A-Za-z0-9._:-]+"))) return null
      // Reject malformed IPv6 as well as URL syntax before constructing an OkHttp request.
      if (runCatching { java.net.URI("wss", null, host, port, "/ws", null, null).host }.getOrNull() == null) return null
      return DirectAddress(host, port)
    }
    fun parse(value: JSONObject?): DirectAddress? {
      val port = value?.opt("port") as? Number ?: return null
      if (port.toDouble() != port.toInt().toDouble()) return null
      return valid(value.opt("host") as? String ?: return null, port.toInt())
    }
  }
}

/** Monotonic milliseconds, polled by the existing session heartbeat. */
class DirectUpgrade {
  enum class Response { WAITING, REJECTED, WELCOME }
  companion object {
    fun response(frame: JSONObject): Response = when {
      frame.optInt("v") != 1 -> Response.WAITING
      frame.optString("type") == "error" -> Response.REJECTED
      frame.optString("type") != "welcome" -> Response.WAITING
      frame.optString("role") != "player" || frame.optString("playerId").isEmpty() -> Response.REJECTED
      else -> Response.WELCOME
    }
  }
  data class Attempt(val serial: Long, val address: DirectAddress, val seat: String?, val deadline: Double)
  var attempt: Attempt? = null; private set
  var address: DirectAddress? = null; private set
  var nextAt = Double.POSITIVE_INFINITY; private set
  private var seat: String? = null
  private var serial = 0L
  private var failures = 0
  private var retryAddress: DirectAddress? = null
  private var retryAt = Double.POSITIVE_INFINITY
  private var deferredEnd: (() -> Unit)? = null
  var candidateHelloSent = false; private set

  fun sentHello(candidate: Attempt) {
    if (candidate == attempt) candidateHelloSent = true
  }

  fun start(address: DirectAddress, seat: String?, now: Double) {
    pause()
    if (seat?.isEmpty() == true) return
    this.address = address
    this.seat = seat
    if (retryAddress != address) { failures = 0; retryAddress = null }
    nextAt = if (retryAddress == address) maxOf(now, retryAt) else now + 500
  }
  fun update(address: DirectAddress, now: Double, seat: String? = null) {
    if (this.address == null) return
    if (!seat.isNullOrEmpty()) this.seat = seat
    if (this.address == address) return
    this.address = address
    failures = 0
    retryAddress = null
    nextAt = now + 250
  }
  fun due(now: Double): Attempt? {
    val target = address ?: return null
    if (attempt != null || now < nextAt) return null
    return Attempt(++serial, target, seat, now + 3000).also { attempt = it; candidateHelloSent = false }
  }
  fun failed(candidate: Attempt, now: Double) {
    if (candidate != attempt) return
    attempt = null
    candidateHelloSent = false
    if (candidate.address == address) {
      nextAt = now + listOf(10000.0, 30000.0, 60000.0, 120000.0)[minOf(failures, 3)]
      failures = minOf(failures + 1, 3)
      retryAddress = address
      retryAt = nextAt
    }
    val end = deferredEnd
    deferredEnd = null
    end?.invoke()
  }
  /** The desktop can remove the relay seat just before the direct welcome arrives. */
  fun deferRelayEnd(end: () -> Unit): Boolean {
    if (attempt == null) return false
    if (deferredEnd == null) deferredEnd = end
    return true
  }
  fun accept(candidate: Attempt, seat: String): Boolean {
    if (candidate != attempt || seat.isEmpty() || this.seat != null && seat != this.seat) return false
    stop()
    return true
  }
  fun networkChanged(now: Double) {
    failures = 0; retryAddress = null
    if (address != null) nextAt = now + 250
  }
  fun pause() {
    attempt = null
    candidateHelloSent = false
    address = null
    seat = null
    nextAt = Double.POSITIVE_INFINITY
    deferredEnd = null
  }
  fun stop() {
    pause()
    failures = 0; retryAddress = null; retryAt = Double.POSITIVE_INFINITY
  }
}
