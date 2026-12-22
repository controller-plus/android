package controller.plus

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** libdatachannel through JNI (app/src/main/cpp/rtc_jni.cpp). */
object RtcNative {
  val available: Boolean = try {
    System.loadLibrary("controllerplus_rtc")
    true
  } catch (_: Throwable) {
    false
  }
  private val main = Handler(Looper.getMainLooper())

  @JvmStatic external fun create(urls: Array<String>): IntArray?
  @JvmStatic external fun setLocalDescription(pc: Int, type: String)
  @JvmStatic external fun setRemoteDescription(pc: Int, sdp: String, type: String)
  @JvmStatic external fun addRemoteCandidate(pc: Int, candidate: String, mid: String)
  @JvmStatic external fun send(channel: Int, data: ByteArray): Int
  @JvmStatic external fun selectedPair(pc: Int): String?
  @JvmStatic external fun delete(pc: Int, input: Int, control: Int)
  @JvmStatic external fun log(enabled: Boolean)

  /** Called on libdatachannel's threads; hops to the main thread. */
  @JvmStatic
  fun event(id: Int, kind: Int, data: ByteArray?) {
    if (kind == 99) {
      if (BuildConfig.DEBUG && data != null) Log.d("ControllerPlus", "rtc: " + String(data, Charsets.UTF_8))
      return
    }
    main.post { PeerLink.dispatch(id, kind, data) }
  }
}

/**
 * A WebRTC link from this phone to the game (the SDK's src/peer.mjs and the iOS PeerLink), on
 * libdatachannel. The phone offers. Two pre-negotiated channels: 0 "input" (unordered, no
 * retransmits: binary input, ping, pong) and 1 "control" (reliable: JSON feedback, and button
 * changes on paid relays). Every callback arrives on the main thread and finds its link by id, so
 * a closed link simply stops hearing anything.
 */
class PeerLink(iceServers: JSONArray, timeoutMs: Long = 7000) : NegotiatingPeer {
  enum class State { CONNECTING, OPEN, INTERRUPTED, FAILED, CLOSED }

  override var state = State.CONNECTING; private set
  /** "lan", "p2p" or "turn" once open. */
  override var route: String? = null; private set
  override val id: String = (1..6).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")
  override var onSignal: (JSONObject) -> Unit = {}
  override var onInput: (ByteArray) -> Unit = {}
  override var onControl: (JSONObject) -> Unit = {}
  override var onState: (State) -> Unit = {}

  private var pc = -1
  private var input = -1
  private var control = -1
  private var inputOpen = false
  private var controlOpen = false
  private var connected = false
  private val handler = Handler(Looper.getMainLooper())
  private val deadline = Runnable { if (state != State.OPEN && state != State.CLOSED) set(State.FAILED) }

  init {
    val ids = if (RtcNative.available) RtcNative.create(flatten(iceServers).toTypedArray()) else null
    if (ids == null || ids[0] < 0) {
      state = State.FAILED
    } else {
      pc = ids[0]
      input = ids[1]
      control = ids[2]
      for (k in listOf(pc, input, control)) if (k >= 0) byId[k] = this
      handler.postDelayed(deadline, timeoutMs)
    }
  }

  override fun start() {
    if (pc >= 0) RtcNative.setLocalDescription(pc, "offer")
  }

  /** Signaling from the game: { description } or { candidate } or { bye }. */
  override fun receive(data: JSONObject) {
    if (pc < 0 || state == State.CLOSED || !PeerSignal.valid(data)) return
    if (data.opt("bye") == true) return close(notify = false)
    val description = data.optJSONObject("description")
    val candidate = data.optJSONObject("candidate")
    if (description != null) {
      if (description.opt("type") == "answer") RtcNative.setRemoteDescription(pc, description.getString("sdp"), "answer")
    } else if (candidate != null) {
      RtcNative.addRemoteCandidate(pc, candidate.getString("candidate"), (candidate.opt("sdpMid") as? String)?.ifEmpty { "0" } ?: "0")
    }
  }

  private fun native(from: Int, kind: Int, data: ByteArray?) {
    when (kind) {
      1 -> { // local description: "type\nsdp"
        val text = data?.let { String(it, Charsets.UTF_8) } ?: return
        val split = text.indexOf('\n')
        if (split < 0) return
        onSignal(JSONObject().put("description", JSONObject().put("type", text.substring(0, split)).put("sdp", text.substring(split + 1))))
      }
      2 -> { // local candidate: "mid\ncandidate"
        val text = data?.let { String(it, Charsets.UTF_8) } ?: return
        val split = text.indexOf('\n')
        if (split < 0) return
        var candidate = text.substring(split + 1)
        if (candidate.startsWith("a=")) candidate = candidate.substring(2)
        onSignal(JSONObject().put("candidate", JSONObject().put("candidate", candidate).put("sdpMid", text.substring(0, split).ifEmpty { "0" }).put("sdpMLineIndex", 0)))
      }
      3 -> connection(data?.firstOrNull()?.toInt() ?: return)
      4 -> channel(from, true)
      5 -> channel(from, false)
      6 -> onInput(data ?: return)
      7 -> {
        if (from != control) return
        val text = data?.takeIf { it.size < 16384 }?.let { String(it, Charsets.UTF_8) } ?: return
        runCatching { JSONObject(text) }.getOrNull()?.let { onControl(it) }
      }
    }
  }

  // libdatachannel rtcState: 0 new, 1 connecting, 2 connected, 3 disconnected, 4 failed, 5 closed.
  private fun connection(value: Int) {
    when (value) {
      2 -> connected = true
      3, 5 -> connected = false
      4 -> { connected = false; set(State.FAILED); return }
    }
    update()
  }

  private fun channel(from: Int, open: Boolean) {
    if (from == input) inputOpen = open else if (from == control) controlOpen = open
    update()
  }

  override val isOpen get() = state == State.OPEN

  private fun update() {
    if (state == State.CLOSED || state == State.FAILED) return
    if (inputOpen && controlOpen && connected) {
      handler.removeCallbacks(deadline)
      if (state != State.OPEN) {
        readRoute()
        set(State.OPEN)
      }
    } else if (state == State.OPEN) {
      set(State.INTERRUPTED)
    }
  }

  private fun set(next: State) {
    if (state == next) return
    state = next
    onState(next)
  }

  /** The selected candidate pair, as candidate lines ("... typ host ..."). */
  private fun readRoute() {
    val pair = RtcNative.selectedPair(pc)
    if (pair == null) { route = "p2p"; return }
    val lines = pair.split('\n')
    fun parts(c: String): Pair<String, String> {
      val tokens = c.trim().split(' ')
      val typeAt = tokens.indexOf("typ")
      val type = if (typeAt >= 0 && typeAt + 1 < tokens.size) tokens[typeAt + 1] else ""
      return type to (if (tokens.size > 4) tokens[4] else "")
    }
    val l = parts(lines.getOrElse(0) { "" })
    val r = parts(lines.getOrElse(1) { "" })
    route = classify(l.first, r.first, r.second)
  }

  override fun sendInput(bytes: ByteArray) = send(bytes, input)
  override fun sendReliable(bytes: ByteArray) = send(bytes, control)

  private fun send(bytes: ByteArray, channel: Int): Boolean {
    if (!isOpen || channel < 0) return false
    return RtcNative.send(channel, bytes) >= 0
  }

  override fun close(notify: Boolean) {
    if (state == State.CLOSED) return
    if (notify) onSignal(JSONObject().put("bye", true))
    handler.removeCallbacks(deadline)
    for (k in listOf(input, control, pc)) if (k >= 0) byId.remove(k)
    val (i, c, p) = Triple(input, control, pc)
    input = -1
    control = -1
    pc = -1
    state = State.CLOSED
    onState(State.CLOSED)
    // Deleting can wait for libdatachannel's threads; keep it off the main thread.
    if (p >= 0) Thread { RtcNative.delete(p, i, c) }.start()
  }

  companion object {
    private val byId = HashMap<Int, PeerLink>()

    fun dispatch(id: Int, kind: Int, data: ByteArray?) {
      byId[id]?.native(id, kind, data)
    }

    /** Route class from the selected pair: relay anywhere is "turn", host-host or a private remote address is "lan". */
    fun classify(localType: String, remoteType: String, remoteAddress: String): String {
      val a = remoteAddress.lowercase()
      val private = a.endsWith(".local") || a.startsWith("10.") || a.startsWith("192.168.") || a.startsWith("169.254.") ||
        Regex("^172\\.(1[6-9]|2[0-9]|3[01])\\.").containsMatchIn(a) || a.startsWith("fe80:") || a.startsWith("fd")
      return if (localType == "relay" || remoteType == "relay") "turn" else if ((localType == "host" && remoteType == "host") || private) "lan" else "p2p"
    }

    /**
     * TURN credentials go into the URL the way libdatachannel expects: turn:user:pass@host:port.
     * libdatachannel's ICE agent (libjuice) relays over UDP only, so TCP and TLS TURN are skipped;
     * the WebSocket relay remains the fallback for networks that block UDP.
     */
    fun flatten(servers: JSONArray): List<String> {
      val out = mutableListOf<String>()
      fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")
      for (i in 0 until servers.length()) {
        val server = servers.optJSONObject(i) ?: continue
        val urls = server.optJSONArray("urls")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: listOfNotNull(server.optString("urls").takeIf { it.isNotEmpty() })
        val user = server.optString("username").takeIf { server.has("username") && it.isNotEmpty() }?.let(::encode)
        val pass = server.optString("credential").takeIf { server.has("credential") && it.isNotEmpty() }?.let(::encode)
        for (url in urls) {
          if (url.startsWith("stun:")) { out.add(url); continue }
          if (!url.startsWith("turn:") || url.contains("transport=tcp")) continue
          if (user == null || pass == null) continue
          out.add("turn:$user:$pass@" + url.removePrefix("turn:"))
        }
      }
      return out.take(12)
    }
  }
}
