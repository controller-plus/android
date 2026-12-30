package controller.plus

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.max
import kotlin.math.roundToInt

data class Pairing(
  val endpoint: String,
  val room: String,
  val token: String,
  val origin: String,
  val fingerprint: String? = null,
  /** Set when reconnecting to a remembered computer: its pairing id and key replace room + token. */
  val credential: Pair<String, String>? = null,
  /** The desktop QR's relay room (relay=<room>~<token>): where to go when the local link fails. */
  val remote: RemoteLink? = null,
  /** A remembered computer reached through the relay by its address (a challenge in both directions). */
  val computerJoin: ComputerJoin? = null,
  val keyPin: String? = null,
) {
  companion object {
    /**
     * A scanned, typed (ENTER CODE) or opened join link. The controller.plus link
     * (https://controller.plus/j#…&local=<host>:<port>, [JoinLink]) is the older link with its origin
     * moved into `local`: it becomes that link and gets every check below, never fewer.
     */
    fun parse(raw: String): Pairing {
      require(raw.length < 4096) { "Pairing link is too long." }
      return fromLink(JoinLink.older(raw) ?: raw)
    }

    /**
     * A link whose origin is the computer or game: the only form before 1.14, a computer's own /join
     * page, and what Controller+ 1.13 makes of every link (a /j link's origin is controller.plus there,
     * so its local try fails and it joins through the relay fields).
     */
    internal fun fromLink(raw: String): Pairing {
      require(raw.length < 4096) { "Pairing link is too long." }
      val u = Uri.parse(raw)
      val host = u.host
      require(u.scheme in listOf("http", "https") && !host.isNullOrEmpty() && u.userInfo == null) { "Scan the QR code from Controller+ on your computer." }
      val q = Uri.parse("https://local/?" + (u.fragment ?: ""))
      require(listOf("v", "room", "token", "path", "tlsPort", "pin", "key", "relay", "relayorigin").all { q.getQueryParameters(it).size <= 1 }) { "Duplicate pairing fields." }
      // Older desktop apps send no relay fields; a malformed one is ignored, the local link still works.
      val remote = RemoteLink.fields(q.getQueryParameter("relay"), q.getQueryParameter("relayorigin"))
      val room = q.getQueryParameter("room") ?: ""
      val token = q.getQueryParameter("token") ?: ""
      require(q.getQueryParameter("v") == "1" && room.matches(Regex("[A-Z0-9]{4,12}")) && token.length in 20..128) { "This is not a Controller+ pairing link." }
      val origin = u.buildUpon().path("").query(null).fragment(null).build().toString().trimEnd('/')
      val endpointPath = q.getQueryParameter("path") ?: "/ws"
      require(endpointPath.matches(Regex("^/(?!/)[A-Za-z0-9_/-]{1,127}$"))) { "Invalid controller path." }
      val tlsPort = q.getQueryParameter("tlsPort")?.toIntOrNull()
      val pin = q.getQueryParameter("pin")
      val keyPin = q.getQueryParameter("key")
      require(keyPin == null || (pin != null && validKeyPin(keyPin))) { "Invalid secure pairing data." }
      if (tlsPort != null && tlsPort in 1..65535 && pin?.matches(Regex("[a-fA-F0-9]{64}")) == true) {
        val authority = if (host.contains(":")) "[$host]:$tlsPort" else "$host:$tlsPort"
        val endpoint = "wss://$authority$endpointPath"
        return Pairing(endpoint, room, token, origin, pin.lowercase(), remote = remote, keyPin = keyPin)
      }
      require(q.getQueryParameter("tlsPort") == null && pin == null) { "Invalid secure pairing data." }
      return Pairing(origin.replaceFirst("http", "ws") + endpointPath, room, token, origin, remote = remote)
    }

    fun validKeyPin(pin: String) = pin.matches(Regex("^[A-Za-z0-9_-]{43}$"))

    /** A computer remembered with a relay address, reached through the relay (remote.mjs computer join). */
    fun remote(c: RememberedComputer, secret: String, trusted: (String) -> Boolean = { RemoteLink.allowed(it) }): Pairing? {
      val origin = c.relayOrigin ?: return null
      val id = c.relayId ?: return null
      if (!trusted(origin) || !id.matches(Regex("^[A-Za-z0-9_-]{22}$"))) return null
      return Pairing(RemoteLink.endpoint(origin), "", "", origin, null, null, null, ComputerJoin(id, c.id, secret))
    }

    fun remembered(c: RememberedComputer, secret: String): Pairing {
      require(c.fingerprint.matches(Regex("^[a-f0-9]{64}$"))) { "That computer needs a new scan." }
      val host = if (c.host.contains(":")) "[${c.host}]" else c.host
      return Pairing("wss://$host:${c.port}${c.path}", "", "", c.origin, c.fingerprint, c.id to secret, keyPin = c.keyPin)
    }

    /** Reuse a scan's saved pairing only when the certificate matches and it has a relay ID. */
    fun rememberedForScan(fingerprint: String?, computers: List<RememberedComputer>, keyPin: String? = null): RememberedComputer? =
      computers.firstOrNull { fingerprint != null && it.fingerprint == fingerprint || keyPin != null && it.keyPin == keyPin }
  }
}

/** Small secrets (seat resume tokens, pairing keys), AES-GCM with a key in the Android Keystore. */
open class SeatStore(context: Context, file: String = "seats") {
  private val preferences = context.getSharedPreferences(file, Context.MODE_PRIVATE)
  private val alias = "Controller+.resume"
  private fun key(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    return (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
      init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
      generateKey()
    }
  }
  open fun read(id: String): String? = try {
    val raw = preferences.getString(id, null)?.split(":")
    if (raw == null || raw.size != 2) null else {
      val c = Cipher.getInstance("AES/GCM/NoPadding")
      c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(raw[0], Base64.NO_WRAP)))
      String(c.doFinal(Base64.decode(raw[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }
  } catch (_: Exception) { null }
  /** Some phones' key stores fail at times. Nothing is kept then and the game goes on: the next
   *  visit may need another scan. */
  open fun write(id: String, value: String?) {
    val sealed = if (value == null) null else try { seal(value) } catch (_: Exception) { null }
    val edit = preferences.edit()
    if (sealed == null) edit.remove(id) else edit.putString(id, sealed)
    edit.apply()
  }
  private fun seal(value: String): String {
    val c = Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.ENCRYPT_MODE, key())
    return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(c.doFinal(value.toByteArray()), Base64.NO_WRAP)
  }
}

/** A computer this phone paired with. Its pairing key is encrypted with a Keystore key; the rest is plain metadata. */
data class RememberedComputer(
  val id: String,
  val name: String,
  val os: String,
  val host: String,
  val port: Int,
  val path: String,
  val fingerprint: String,
  val origin: String,
  val lastUsed: Long,
  /** The computer's relay address (welcome.computer.relay), for joining it from another network. */
  val relayOrigin: String? = null,
  val relayId: String? = null,
  val keyPin: String? = null,
) {
  fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("os", os).put("host", host).put("port", port).put("path", path)
    .put("fingerprint", fingerprint).put("origin", origin).put("lastUsed", lastUsed).apply { keyPin?.let { put("keyPin", it) }; if (relayOrigin != null && relayId != null) put("relay", JSONObject().put("origin", relayOrigin).put("id", relayId)) }
  companion object {
    fun from(o: JSONObject) = RememberedComputer(o.optString("id"), o.optString("name"), o.optString("os"), o.optString("host"), o.optInt("port", 443),
      o.optString("path", "/ws"), o.optString("fingerprint"), o.optString("origin"), o.optLong("lastUsed"),
      o.optJSONObject("relay")?.optString("origin")?.takeIf { it.isNotEmpty() }, o.optJSONObject("relay")?.optString("id")?.takeIf { it.isNotEmpty() }, o.optString("keyPin").takeIf { Pairing.validKeyPin(it) })
  }
}

class ComputerStore(context: Context, private val secrets: SeatStore = SeatStore(context, "computer-secrets"), private val seats: SeatStore = SeatStore(context)) {
  private val prefs = context.getSharedPreferences("computers", Context.MODE_PRIVATE)

  private fun stored(): List<RememberedComputer> {
    val raw = prefs.getString("list", null) ?: return emptyList()
    val list = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    return (0 until list.length()).mapNotNull { list.optJSONObject(it)?.let(RememberedComputer::from) }
  }
  fun all(): List<RememberedComputer> {
    return stored().filter { secret(it.id) != null }.sortedByDescending { it.lastUsed }
  }
  private fun store(list: List<RememberedComputer>) = prefs.edit().putString("list", JSONArray(list.map { it.json() }).toString()).apply()
  fun save(c: RememberedComputer, secret: String?) {
    val list = stored().filter { it.id != c.id }.toMutableList()
    if (secret != null) secrets.write(c.id, secret)
    list.add(0, c)
    store(list)
  }
  fun touch(id: String, relayOrigin: String? = null, relayId: String? = null) {
    val c = all().firstOrNull { it.id == id } ?: return
    val withRelay = if (relayOrigin != null && relayId != null) c.copy(relayOrigin = relayOrigin, relayId = relayId) else c
    save(withRelay.copy(lastUsed = System.currentTimeMillis()), null)
  }
  fun remove(id: String) {
    secrets.write(id, null)
    store(stored().filter { it.id != id })
  }
  fun secret(id: String): String? = secrets.read(id)
  /** A stable id for this phone install, sent when asking a computer to remember it. */
  val deviceId: String
    get() = seats.read("device-id") ?: ("android-" + java.util.UUID.randomUUID().toString().replace("-", "").take(24)).also { seats.write("device-id", it) }
}

/** Pure watchdog policy, in milliseconds of monotonic uptime. */
object ConnectionWatchdog {
  enum class Decision { HEALTHY, FALL_BACK, RECONNECT }
  fun decide(now: Double, lastHeard: Double, lastPeerHeard: Double, pingMs: Double, inputOnPeer: Boolean): Decision {
    val quiet = max(6500.0, pingMs * 3.2)
    if (inputOnPeer && now - lastPeerHeard > quiet) return Decision.FALL_BACK
    if (lastHeard > 0 && now - lastHeard > quiet) return Decision.RECONNECT
    return Decision.HEALTHY
  }
}

interface SessionPeer {
  val id: String
  val isOpen: Boolean
  val route: String?
  fun receive(data: JSONObject)
  fun sendInput(bytes: ByteArray): Boolean
  fun sendReliable(bytes: ByteArray): Boolean
  fun close(notify: Boolean)
}

interface NegotiatingPeer : SessionPeer {
  val state: PeerLink.State
  var onSignal: (JSONObject) -> Unit
  var onInput: (ByteArray) -> Unit
  var onControl: (JSONObject) -> Unit
  var onState: (PeerLink.State) -> Unit
  fun start()
}

class ControllerSession(context: Context, val computers: ComputerStore = ComputerStore(context),
  /** Which relays this phone may use, learned from controller.plus (RelayDirectory). */
  internal val relays: RelayDirectory = RelayDirectory.shared(context)) {
  companion object {
    private val CAPABILITIES = listOf("input.touch", "input.motion", "input.remote", "input.gamepad", "input.drawing", "input.text", "view.private", "output.haptics", "output.audio", "output.feedback.v1")
    val FEATURES = listOf("input-time", "surface-patch", "motion-state", "view-result", "relay-drain", "peer-drain", "surface-quick", "surface-keyboard-live", "surface-icons-2")
  }
  var features: Set<String> = emptySet(); private set
  /** Successful kept-seat welcome, including a reconnect in this activity. */
  var onResumed: () -> Unit = {}
  var onReady: (Boolean) -> Unit = {}
  var onFrame: (String, JSONObject) -> Unit = { _, _ -> }
  var onStatus: (String) -> Unit = {}
  /** The notice [onStatus] last gave, for a page that shows it by parts ([AppStatus.shownLineParts]),
   *  so a computer's name in it follows the name rule. */
  var statusShown: AppStatus? = null; private set
  val journal = ConnectionJournal()
  var onDiagnostic: (AppStatus?) -> Unit = {}
  var linkStatus: AppStatus? = null; private set
  var notice: AppStatus? = null; private set
  /** What the computer says stops this phone's input (its row's `inputProblem`), as a shared code. */
  var desktopProblem: AppStatus? = null; private set
  private var computerOs: String? = null
  /** Explicit room state, or the authenticated direct owner's welcome, establishes presence. */
  var hostAvailable: Boolean? = null; private set
  val canDisconnect get() = (hostAvailable == false || awaitingDirectView) && !closed || welcomed && closed && pairing != null
  val currentStatus: AppStatus? get() {
    // The computer's own words come first, then its input problem, then waiting and the quiet
    // route and ping advice (as on iPhone).
    val value=linkStatus?.takeUnless { it.code in setOf("N4", "L2", "L4", "G1") }
      ?: if ((hostAvailable == false || awaitingDirectView) && ready && linkStatus?.code != "G1") StatusCatalog.of("G2") else notice ?: desktopProblem ?: linkStatus
    return if(isComputer)value?.let(StatusCatalog::forComputer) else value
  }
  /** Game screens may keep their geometry and private content, but cannot act on a stale link. */
  /** The game this phone is in, for a screen that takes it over ([LiveGame]). */
  internal val game: Pairing? get() = pairing.takeUnless { closed }
  val surfaceSuspended get() = pairing != null && (!ready || closed || suspended || network == "unknown" ||
    hostAvailable == false || awaitingDirectView || admissionWaiting || awaitingView || linkStatus?.code in setOf("G1", "V3"))
  var targetName: String? = null; private set
  var targetVersion = "Not supplied"; private set
  var routeSummary = "Not connected"; private set
  private var attemptBegan = 0.0
  private var admissionWaiting = false
  private var desktopApproved: Boolean? = null
  private var awaitingView = false
  private var awaitingDirectView = false
  private val viewTimeout = Runnable { if(!closed && ready && awaitingView)coded("G1") }
  private var directProblem: AppStatus? = null
  private var identityChanged = false
  private var authenticatedKeyPin: String? = null
  private val refusals=mutableSetOf<String>()
  private val desktopEvents=DesktopEventQueue()
  private var desktopController=""
  private val desktopFlush=object:Runnable{
    override fun run(){
      if(!ready||closed||suspended){desktopEvents.reset();return}
      desktopEvents.flush(now()){send(it)}
      if(desktopEvents.pending)handler.postDelayed(this,desktopEvents.delay(now()))
    }
  }
  private var desktopPeer=false
  val isComputer get() = desktopPeer || computerId != null || pairing?.fingerprint != null || pairing?.computerJoin != null
  fun showStatus(value: AppStatus?) {
    if (linkStatus == value) return
    linkStatus = value
    value?.let { journal.add(if(it.code=="J1")StatusCatalog.of("J1").text else it.text, it.code); statusShown = it; onStatus(it.shownLine) }
    onDiagnostic(currentStatus)
  }
  private fun coded(code: String) {
    var value=StatusCatalog.of(code,maxOf(1,retry+1),connectionStep(),roundTrip?.roundToInt())
    if (code == "J1") value = StatusCatalog.approval(pairingCode)
    if(code=="N2" && runCatching { java.net.URI(pairing?.endpoint ?: "").host }.getOrNull()!="controller.plus") {
      value=value.rewritten({ it.replace("controller.plus",if(fellBack)"the relay" else "the game server") })
    }
    value=named(value)
    showStatus(if(isComputer)StatusCatalog.forComputer(value) else value)
  }
  /** The remembered computer's name in place of "your computer". */
  private fun named(status: AppStatus): AppStatus {
    val computer = computerId?.let { id -> computers.all().firstOrNull { it.id==id }?.name } ?: return status
    val target=Plain.text(computer,"Your computer",48)
    // The name is a value in the template ({n}), so the sentence around it can be translated.
    val n="{${status.args.size}}"
    if (status.template == null) return status.copy(text=status.text.replace("Your computer",target).replace("your computer",target)
      .replace("Reconnecting ·","Reconnecting to $target ·").replace("Connecting ·","Connecting to $target ·"))
    return status.rewritten({ it.replace("Your computer",n).replace("your computer",n)
      .replace("Reconnecting ·","Reconnecting to $n ·").replace("Connecting ·","Connecting to $n ·") },
      listOf(if (Plain.text(computer,"",48).isEmpty()) Phrase("Your computer") else L10n.Name(target)))
  }
  /** A computer's row for this phone names what stops its input; show it until the row stops naming it. */
  private fun receiveDesktopProblem(own: JSONObject?) {
    if (own == null || !isComputer) return
    val os = computerOs ?: computerId?.let { id -> computers.all().firstOrNull { it.id == id }?.os }
    val next = StatusCatalog.desktop((own.opt("inputProblem") as? JSONObject)?.opt("code") as? String, os)?.let(::named)
    if (next == desktopProblem) return
    desktopProblem = next
    next?.let { journal.add(it.text, it.code); statusShown = it; onStatus(it.shownLine) }
    onDiagnostic(currentStatus)
  }
  private fun connectionStep():String {
    val p=pairing ?: return "waiting for a code"
    if(p.fingerprint!=null)return "trying your computer on Wi-Fi"
    val host=runCatching { java.net.URI(p.endpoint).host }.getOrNull()
    if(host=="controller.plus")return "trying controller.plus"
    return if(fellBack || p.computerJoin!=null)"trying the relay" else "trying the game server"
  }
  private fun connectedStatus() {
    if (admissionWaiting) { coded("J1"); return }
    if (awaitingDirectView) { showStatus(null); return }
    if (awaitingView) { coded("G1"); return }
    if (linkStatus?.code == "V3") return
    showStatus(if(identityChanged)directProblem else if(fellBack && (computerId!=null || directProblem!=null)) {
      StatusCatalog.of(if(network=="cellular")"L4" else "L2").let {
        if(it.code=="L2")AppStatus.app(it.code,"Could not reach your computer on this Wi-Fi: playing through controller.plus. Join the same Wi-Fi and allow Controller+ through the computer's firewall. Check that your VPN allows local connections.",it.level) else it
      }
    } else null)
  }
  private fun waitForApproval() {
    admissionWaiting = true
    if (computerId != null || pairing?.fingerprint != null) desktopApproved = false
    awaitingView = true
    handler.removeCallbacks(admissionTimeout)
    neutral()
    coded("J1")
  }
  private val admissionTimeout = Runnable {
    if (!closed && !ready) { coded(if(computerId != null) "N5" else "N2"); lost(generation) }
  }
  var onConnection: (String) -> Unit = {}
  var onPlayer: (String) -> Unit = {}
  var onIndicator: (ConnectionIndicator) -> Unit = {}
  private var linkState = ConnectionIndicator.State.OFF
  var indicator = ConnectionIndicator.of(linkState); private set
  private fun updateIndicator(state: ConnectionIndicator.State = linkState) {
    linkState = state
    val next = ConnectionIndicator.of(state, roundTrip)
    if (indicator != next) { indicator = next; onIndicator(next) }
  }
  /** The remembered computers changed (one was added, updated or forgotten). */
  var onComputers: (String?) -> Unit = {}
  /** The first welcome of a new pairing (a scan, a link, a remembered computer); not after a reconnect or resume. */
  var onJoined: () -> Unit = {}
  /** Each round trip the existing ping probe measured, with its route (a LinkMeter route name). Never per input. */
  var onPing: (String, Double) -> Unit = { _, _ -> }
  /** A connection that was up ended unexpectedly and a reconnect was scheduled. */
  var onRetry: () -> Unit = {}
  /** The game or computer left its room (false), or came back to it. */
  var onHost: (Boolean) -> Unit = {}
  /** How the welcome reached this phone, for Usage data's join: the same network, a relay or the game's own server. */
  val joinRoute: String get() = when {
    route == "relay" || fellBack -> "relay"
    route == "local" || pairing?.let(::sameNetwork) == true -> "local"
    else -> "direct"
  }
  /** The route of the last [updateConnection], for [onPing]. */
  private var meterRoute = "unknown"
  /** The remembered computer this connection belongs to, if any. */
  var computerId: String? = null; private set
  var connectionDetails = "Not connected."; private set
  /** The current route as the player reads it: player ID, the route's name in their language with
   *  the transport and destination as written, and the ping. Built when shown, so a language change
   *  applies at once; [connectionDetails] stays English for support. */
  val connectionDisplay get() = shownConnection?.let { (id, route, ping) -> tr("{0}\n{1}\nRound-trip ping: {2}", id, route.toString(), ping) } ?: tr("Not connected.")
  /** [connectionDisplay] as the app's words and English as written (the ID, transport, destination
   *  and ping), for a page that draws only the app's words in its language's letter forms. */
  val connectionDisplayParts: List<L10n.Part> get() = shownConnection?.let { (id, route, ping) ->
    L10n.formatParts("{0}\n{1}\nRound-trip ping: {2}", arrayOf(id, route.parts(), ping)) } ?: listOf(L10n.Part(tr("Not connected."), true))
  private var shownConnection: Triple<String, ShownRoute, String>? = null
  private data class ShownRoute(val label: String, val transport: String, val destination: String) {
    override fun toString() = "${tr(label)} · $transport · $destination"
    fun parts() = listOf(L10n.Part(tr(label) + " · ", true), L10n.Part(transport, false), L10n.Part(" · ", true), L10n.Part(destination, false))
  }
  var playerId = ""; private set
  val displayPlayerId get() = directSeatHint ?: playerId
  val pinnedDesktop get() = ready && !closed && pairing?.fingerprint!=null
  var controls = Controls()
  /** The phone's network ("wifi", "cellular", "ethernet", "other" or "unknown"); games see it on this player. */
  @Volatile var network = "unknown"; private set
  /** The other side understands "status" frames (its welcome said status: 1). */
  private var statusFrames = false
  /** Only the current connection's welcome can enable settings in either direction. */
  var settingsFrames = false; private set
  var settingsRows: () -> JSONArray = { JSONArray() }
  var onSettings: (JSONObject?) -> Unit = {}
  /** An untrusted game's temporary requests (SettingsConsent.GAME_REQUESTS), never saved. */
  var onGameRequest: (JSONObject) -> Unit = {}
  /** Local consent for delegated settings, scoped to one peer (docs/settings-consent.md). */
  val consent = SettingsConsent()
  /** The other end: a remembered computer by id, otherwise the pairing's origin and room. */
  val peerKey: String? get() = computerId?.let { "computer:$it" } ?: pairing?.let { it.origin + "#" + it.room }
  /** Whether the other end may change and read the player's own settings. Its welcome alone never decides it. */
  val settingsTrusted get() = consent.trusted(rememberedAuthenticated, peerKey)
  /**
   * The saved pairing this connection proved, or null: a pinned direct connection that presented
   * the saved pairing key, or a relay join whose computer answered the pairing challenge. A
   * pairing saved automatically during this connection (a fresh scan) is not one.
   */
  private var authenticatedComputer: String? = null
  /** The relay join's computer proved it holds the saved pairing key on this connection. */
  private var computerProved: String? = null
  /** A computer the player paired before, still remembered, and authenticated on this connection. */
  val rememberedAuthenticated get() = authenticatedComputer?.let { id -> id == computerId && computers.all().any { it.id == id } } == true
  /** The host offers its settings panel and the player has not allowed it here: the menu asks. */
  val settingsOffered get() = ready && !closed && settingsFrames && !settingsTrusted && peerKey != null
  /** Game-drawn screens keep the phone's origin strip unless they come from an authenticated
   *  remembered computer. A local settings grant never removes it. */
  val gameOriginShown get() = !rememberedAuthenticated
  /** The player allowed the current peer to change settings, from local UI on this phone
   *  (the menu's Allow, see MainActivity.askSettingsConsent). Game frames never reach this. */
  fun allowSettings() { consent.grant(peerKey); reportSettings() }
  /** Where the current game screen comes from: the address this phone opened, and for a trusted
   *  relay the game's own name beside it, marked as the game's claim (GameOrigin). */
  val gameOrigin: GameOrigin? get() = pairing?.let { p -> GameOrigin.of(p.endpoint, p.fingerprint == null && relays.trusted(p.origin), targetName) }
  private val settingsReport = Runnable { reportSettings() }
  /** join() or connect() started a pairing that has not been welcomed yet. */
  private var freshPairing = false
  /** The version the last update-required frame asked for, for the local message that follows. */
  private var updateMinimum: String? = null

  private var method = "link"
  private var route = ""
  private var tier = "standard"
  private var submittedProof: String? = null
  private var pairingCode = ""
  private var lastPing = 0.0
  private var lastHeard = 0.0
  private var lastPeerHeard = 0.0
  private var retryTask: Runnable? = null
  private var roundTrip: Double? = null
  private val pings = HashMap<Long, Double>()
  private val pingRandom = java.security.SecureRandom()
  private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).pingInterval(15, TimeUnit.SECONDS).build()
  private val handler = Handler(Looper.getMainLooper())
  private val store = SeatStore(context)
  private var socket: WebSocket? = null
  private var pairing: Pairing? = null
  private var name = "Player"
  private var welcomed = false
  private var cachedMotion: JSONObject? = null
  private var sentMotion: String? = null
  private var jsonPacket: JSONObject? = null
  private var jsonPacketInput: ByteArray? = null
  private var resume: String? = null
  /** This connection's hello asked for the seat this phone kept ([resume]). */
  private var askedForSeat = false
  private var closed = true
  private var suspended = false
  private var generation = 0
  private var lastRelaySequence = 0
  private var seq = 0
  private var retry = 0
  // The desktop's local link comes first; after a short wait the session tries its relay instead.
  private var remoteFallback: Pairing? = null
  private var fellBack = false
  /** This connection attempt already followed a relay-moved answer. */
  private var movedThisAttempt = false
  private var phoneNonce = ""
  private var keyChallengeNonce: String? = null
  /** Keep the scanned code while trying its saved pairing, in case the computer forgot this phone. */
  private data class ScannedFallback(val raw: String, val method: String)
  private var scannedFallback: ScannedFallback? = null
  private val fallback = Runnable { fallBack() }
  private val directUpgrade = DirectUpgrade()
  private var directHint: DirectAddress? = null
  private var directSeatHint: String? = null
  private var rememberedDirectAddress: DirectAddress? = null
  private var upgradeSocket: WebSocket? = null
  private var retiringSocket: WebSocket? = null
  private var ready = false
    set(value) { field = value; onReady(value) }
  // Wire format 1 and the peer link: input leaves through the pacer, over a direct WebRTC link
  // when the game offers one, else over this socket (binary when the other side understands it).
  private var wire = false
  private val pacer = InputPacer(HandlerTimers(handler))
  private var peer: SessionPeer? = null
  private var answeredPeerId: String? = null
  private var answeredPeerNumbered = false
  private val peerDrain = PeerInputDrain()
  var candidateFactory: ((OkHttpClient, Request, WebSocketListener) -> WebSocket)? = null
  var candidateDispatch: (((() -> Unit)) -> Unit)? = null
  internal var socketFactory: ((OkHttpClient, Request, WebSocketListener) -> WebSocket)? = null
  private var retiringPeer: SessionPeer? = null
  private data class RetiringFence(val token: String, val epoch: String, val revision: Long, val sequence: Int,
    var retryAt: Double, var transferred: Boolean)
  private var retiringFence: RetiringFence? = null
  private var inputOnPeer = false
  private var relayAsked = false
  internal var peerFactory: (JSONArray) -> NegotiatingPeer = { PeerLink(it) }
  // Only the host's original offer is reusable. A paid relay response belongs to one attempt.
  private var peerOffer: JSONArray? = null
  private var awaitingIce = false
  private var peerRetryAt = Double.POSITIVE_INFINITY
  private var peerDeadline = Double.POSITIVE_INFINITY
  private var peerFailures = 0
  private var lastPeerStart = Double.NEGATIVE_INFINITY
  private var slowReplies = 0
  private var jsonMotion = false
  private val peerPings = HashMap<Int, Double>()
  private var nextPeerPing = 0

  // These states are derived from the owned resources, so a callback cannot
  // leave a separate lifecycle flag out of sync with its socket or candidate.
  internal enum class ConnectionState { STOPPED, CONNECTING, READY, PROBING, DRAINING, RETRYING, SUSPENDED }
  internal val connectionState: ConnectionState get() = when {
    closed -> ConnectionState.STOPPED
    suspended -> ConnectionState.SUSPENDED
    !ready -> if (retryTask != null) ConnectionState.RETRYING else ConnectionState.CONNECTING
    retiringSocket != null -> ConnectionState.DRAINING
    directUpgrade.attempt != null -> ConnectionState.PROBING
    else -> ConnectionState.READY
  }
  private val acceptsInput get() = when (connectionState) {
    ConnectionState.READY, ConnectionState.PROBING, ConnectionState.DRAINING -> true
    else -> false
  }

  /** The only exit from a socket incarnation. Invalidate callbacks before closing
   * resources; no peer, journal, queued input or timer may outlive this owner. */
  private fun leaveConnection(next: ConnectionState, finalNeutral: Boolean = false) {
    require(next in setOf(ConnectionState.STOPPED, ConnectionState.CONNECTING, ConnectionState.RETRYING, ConnectionState.SUSPENDED))
    if (finalNeutral && acceptsInput) neutral()
    generation++
    closed = next == ConnectionState.STOPPED
    suspended = next == ConnectionState.SUSPENDED
    ready = false
    if (next == ConnectionState.CONNECTING || next == ConnectionState.RETRYING) pauseDirectUpgrade() else stopDirectUpgrade()
    clearPeerOffer()
    stopPeer(notify = false)
    pacer.reset()
    askedForSeat = false
    controls = Controls()
    features = emptySet()
    wire = false
    pacer.timing = false
    pacer.pacing = InputPacer.Pacing.SOCKET
    jsonPacket = null
    jsonPacketInput = null
    jsonMotion = false
    sentMotion = null
    statusFrames = false
    settingsFrames = false
    handler.removeCallbacks(settingsReport)
    handler.removeCallbacks(admissionTimeout)
    handler.removeCallbacks(viewTimeout)
    handler.removeCallbacks(desktopFlush);desktopEvents.reset();desktopController=""
    handler.removeCallbacks(heartbeat)
    handler.removeCallbacks(fallback)
    retryTask?.let { handler.removeCallbacks(it) }; retryTask = null
    val previous = socket
    socket = null
    previous?.cancel()
    directHint = null
    directSeatHint = null
    rememberedDirectAddress = null
    pings.clear(); peerPings.clear()
    lastHeard = 0.0; lastPeerHeard = 0.0; lastPing = 0.0
    roundTrip = null
    slowReplies = 0
    seq = 0; lastRelaySequence = 0
    submittedProof = null; keyChallengeNonce = null
    authenticatedComputer = null; computerProved = null
    awaitingDirectView = false
  }

  private fun failConnection(clearSeat: Boolean = false) {
    if (clearSeat) store.write(cacheKey, null)
    leaveConnection(ConnectionState.STOPPED)
    updateIndicator(ConnectionIndicator.State.LOST)
  }

  private val cacheKey get() = pairing?.let(::seatKey) ?: ""
  private fun seatKey(p: Pairing) = p.endpoint + "/" + p.room + "#" + (p.fingerprint ?: "system-trust")
  /** A link that should not wait for the first-name prompt: a computer's pairing code, or a game this
   *  phone already has a kept seat in. */
  fun skipsNamePrompt(raw: String): Boolean {
    val p = runCatching { Pairing.parse(raw) }.getOrNull() ?: return false
    return p.fingerprint != null || store.read(seatKey(p)) != null
  }
  private val heartbeat = object : Runnable {
    override fun run() {
      if (closed) return
      val current = generation
      tick()
      if (!closed && current == generation) handler.postDelayed(this, 33)
    }
  }
  internal var clock: () -> Double = { SystemClock.elapsedRealtime().toDouble() }
  private fun now() = clock()

  init {
    pacer.send = { bytes, repeat, edge -> sendBytes(bytes, repeat, edge) }
  }

  fun join(raw: String, player: String, method: String = "link", usePairing: Boolean = true) {
    val p = Pairing.parse(raw)
    identityChanged = false; directProblem = null
    // The same certificate identifies the computer even when its local address has changed.
    // A pairing with a relay ID can also reach it from another network and keeps this phone's seat.
    val known = if (usePairing && p.fingerprint != null) Pairing.rememberedForScan(p.fingerprint, computers.all(), p.keyPin) else null
    val endpoint = Uri.parse(p.endpoint)
    val endpointHost = endpoint.host
    if (known != null && endpointHost != null) {
      val updated = known.copy(
        host = endpointHost,
        port = endpoint.port.takeIf { it != -1 } ?: known.port,
        path = endpoint.path?.takeIf { it.isNotEmpty() } ?: known.path,
      )
      computers.save(updated, null)
      connect(updated, player)
      scannedFallback = ScannedFallback(raw, method)
      p.remote?.let { learnRelay(it.origin) }
      return
    }
    close()
    consent.reset()
    scannedFallback = null
    computerId = null
    desktopPeer = false
    pairing = p
    // The relay's trust is checked whenever the fallback is used: the directory may still be learning it.
    remoteFallback = p.remote?.let { r -> Pairing(RemoteLink.endpoint(r.origin), r.room, r.token, r.origin) }
    fellBack = false
    name = player.take(24)
    welcomed = false
    this.method = method
    resume = store.read(cacheKey)
    closed = false
    suspended = false
    retry = 0
    freshPairing = true
    open()
    p.remote?.let { learnRelay(it.origin) }
  }

  fun connect(computer: RememberedComputer, player: String) {
    val secret = computers.secret(computer.id) ?: throw IllegalArgumentException("That computer needs a new scan.")
    val p = Pairing.remembered(computer, secret)
    scannedFallback = null
    close()
    consent.reset()
    identityChanged = false; directProblem = null
    pairing = p
    remoteFallback = Pairing.remote(computer, secret, relays::trusted)
    fellBack = false
    computerId = computer.id
    name = player.take(24)
    welcomed = false
    desktopPeer=true
    method = "remembered"
    resume = store.read(cacheKey)
    closed = false
    suspended = false
    retry = 0
    freshPairing = true
    open()
    computer.relayOrigin?.let { learnRelay(it) }
  }

  /** Runs the relay directory's answers on the session's thread (tests run them at once). */
  internal var relayDispatch: ((() -> Unit) -> Unit)? = null
  private fun dispatchRelay(work: () -> Unit) {
    val dispatch = relayDispatch
    if (dispatch != null) dispatch(work) else handler.post { work() }
  }

  /** A code, a computer or a remembered computer names a relay not trusted yet: one directory fetch
   *  (at most one a minute), then check again. */
  private fun learnRelay(origin: String) {
    if (relays.trusted(origin)) return
    relays.ensure(origin) { trusted -> if (trusted) dispatchRelay { relayTrusted() } }
  }

  /** A relay became trusted: an attempt still waiting for its relay fallback gets it now. */
  private fun relayTrusted() {
    if (closed || suspended || ready || fellBack || relayFallback() == null) return
    handler.removeCallbacks(fallback)
    val remaining = FALLBACK_MS - (now() - attemptBegan).toLong()
    if (remaining <= 0) fallBack() else handler.postDelayed(fallback, remaining)
  }

  /** Forget a computer here and, when connected to it, tell it to forget this phone too. */
  fun unpair(id: String) {
    val current=computerId==id
    if(current&&ready)event("unpair")
    if(current){val previousCache=cacheKey;close();store.write(previousCache,null);resume=null;pairing=null;computerId=null}
    computers.remove(id)
    onComputers(null)
  }

  private fun open() = open(moved = false)
  /** [moved]: this attempt continues on the relay another relay named (at most one move per attempt). */
  private fun open(moved: Boolean) {
    val p = pairing ?: return
    if (closed) return
    leaveConnection(ConnectionState.CONNECTING)
    movedThisAttempt = moved
    val current = generation
    updateIndicator(ConnectionIndicator.State.CONNECTING)
    relayAsked = false
    admissionWaiting = false
    desktopApproved = null
    hostAvailable = null
    pairingCode = ""
    awaitingView = false
    handler.removeCallbacks(viewTimeout)
    notice = null
    desktopProblem = null
    attemptBegan = now()
    journal.add("Attempt ${retry+1}: ${connectionStep()} (${ReportPrivacy.destination(p.endpoint)}).")
    coded(if(network == "unknown") "N1" else if(welcomed) "N3" else "N6")
    onDiagnostic(currentStatus)
    handler.removeCallbacks(admissionTimeout)
    handler.postDelayed(admissionTimeout, 12_000)
    authenticatedKeyPin=null;refusals.clear()
    val transport = if (p.fingerprint != null) PinnedConnection.client(client, p.fingerprint, p.keyPin) else client
    val listener = object : WebSocketListener() {
      override fun onOpen(ws: WebSocket, response: Response) {
        if (current != generation) { ws.close(1000, "Stale"); return }
        handler.post {
          if (current != generation || closed) { ws.cancel(); return@post }
          // Only a pinned, direct connection ends at the computer: on the relay this handshake is
          // the relay's own, and saving its key as the computer's made the next direct connection
          // look like a new identity.
          authenticatedKeyPin=if(p.fingerprint==null) null else response.handshake?.peerCertificates?.firstOrNull()?.publicKey?.encoded?.let {
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(it))
          }
          journal.add("Connection opened after ${(now()-attemptBegan).roundToInt()} ms; asking to join.")
          sendHello(ws, p)
        }
      }
      override fun onMessage(ws: WebSocket, text: String) {
        if (text.length > 262144) { ws.close(1009, "Frame too large"); return }
        handler.post { if (current == generation && !closed) { lastHeard = now(); receive(text) } }
      }
      override fun onMessage(ws: WebSocket, bytes: ByteString) {
        handler.post { if (current == generation && !closed) lastHeard = now() }
      }
      override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
        if (BuildConfig.DEBUG) android.util.Log.d("ControllerPlus", "Connection failed: " + t.javaClass.simpleName + ": " + t.message)
        handler.post { socketFailed(current, t) }
      }
      override fun onClosed(ws: WebSocket, code: Int, reason: String) {
        handler.post { socketClosed(current, code, reason) }
      }
      override fun onClosing(ws: WebSocket, code: Int, reason: String) { ws.close(code, reason) }
    }
    val request = Request.Builder().url(p.endpoint).build()
    socket = socketFactory?.invoke(transport, request, listener) ?: transport.newWebSocket(request, listener)
    handler.removeCallbacks(heartbeat)
    handler.post(heartbeat)
    handler.removeCallbacks(fallback)
    if (!fellBack && relayFallback() != null) handler.postDelayed(fallback, FALLBACK_MS)
  }

  private fun sendHello(ws: WebSocket, p: Pairing) {
    val hello = hello(p)
    askedForSeat = hello.has("resume")
    ws.send(hello.toString())
  }

  /** The seat this phone kept is gone: it was away for more than five minutes. The code it came with can
   *  still be good, so the phone joins again with it as a new player. Without a kept seat a refusal is final. */
  private fun joinAsNewPlayer() {
    journal.add("The saved seat expired. Joining again with the same code.")
    store.write(cacheKey, null)
    resume = null
    open(moved = movedThisAttempt)
  }

  /** This phone has volume buttons a game may use as controller buttons ([VolumeKeys]). */
  var volumeKeys = false
  private fun hello(p: Pairing, resuming: Boolean = true): JSONObject {
    val hello = JSONObject().put("v", 1).put("type", "hello").put("role", "player").put("name", name)
      .put("capabilities", JSONArray(CAPABILITIES + if (volumeKeys) listOf("input.volume-keys") else emptyList()))
      .put("wire", 1).put("pairingUpdates",1).put("motionRevision",1).put("features", JSONArray(FEATURES)).put("peer", JSONArray(listOf("webrtc")))
      // Which app this is, so a game that needs a newer Controller+ can say so, and the network.
      .put("app", AppVersion.hello()).put("network", network)
    if (resuming) resume?.let { hello.put("resume", it) }
    val credential = p.credential
    val join = p.computerJoin
    if (join != null) {
      phoneNonce = ComputerProof.nonce()
      hello.put("computer", JSONObject().put("id", join.computer).put("pairing", join.pairing).put("nonce", phoneNonce))
      hello.remove("resume")
    } else if (credential != null) {
      hello.put("pairing", JSONObject().put("id", credential.first).put("secret", credential.second))
    } else {
      hello.put("room", p.room).put("token", p.token)
      // Encrypted desktop pairing: ask the computer to remember this phone.
      if (p.fingerprint != null) hello.put("remember", JSONObject().put("device", computers.deviceId).put("name", name.take(48)).put("platform", "Android"))
    }
    return hello
  }

  private fun socketFailed(current: Int, error: Throwable) {
    if (current != generation || closed) return
    if (directUpgrade.deferRelayEnd { socketFailed(current, error) }) return
    if (PinnedConnection.refused(error)) {
      val failureCode = if (pairing?.fingerprint != null) {
        val code = if(PinnedConnection.identityMismatch(error) && pairing?.keyPin != null) "L3" else "L5"
        identityChanged = code == "L3"; directProblem = StatusCatalog.of(code)
        code
      } else "N2"
      if (!ready && !fellBack && relayFallback() != null) { fallBack(); return }
      failConnection()
      coded(failureCode)
      onConnection(tr("Pair again") + " · —")
    } else {
      coded(if (network == "unknown") "N1" else if(welcomed) "N3" else if(pairing?.fingerprint != null) "L2" else "N2")
      if (!fellBack && relayFallback() != null) fallBack() else lost(current)
    }
  }
  private fun socketClosed(current: Int, code: Int) = socketClosed(current, code, "")
  private fun socketClosed(current: Int, code: Int, reason: String) {
    if (current != generation || closed) return
    // A relay from before 24 December 2026 sends 4003, the end, to a phone that only fell silent. The seat is still there.
    if (code == 4003 && reason == "Connection timed out") { socketClosed(current, 4010, reason); return }
    // A failed paired handoff reauthenticates. The owner's explicit removal/revocation
    // view cancels the probe first; other terminal close codes retain their meaning.
    val handoff = code == 4003 && reason != "Removed" && fellBack && computerId != null && directUpgrade.candidateHelloSent
    val terminal = StatusCatalog.close(code, reason)
    if ((terminal == null || handoff) &&
      directUpgrade.deferRelayEnd { if (handoff) lost(current) else socketClosed(current, code, reason) }) return
    if (terminal != null) {
      if(terminal=="J2" && isComputer)computerId?.let { computers.remove(it);computerId=null;onComputers(null) }
      failConnection(clearSeat = true)
      coded(terminal)
      onConnection(tr("Not connected") + " · —")
      return
    }
    journal.add("Socket closed: $code${if(reason.isBlank()) "" else " ($reason)"}.",if(code in setOf(1000,1001) || !welcomed)"N6" else "N3")
    // 1012 is a server or computer that restarts, for an update for example: it is back in a moment, and
    // so is the seat. Only a computer that just let this phone in means it as an answer.
    lost(current, deliberate = code in setOf(1000,1001) || code == 1012 && reason == "Let in", approved = reason == "Let in")
  }

  /** A pairing issued during this session takes priority over the QR room on later fallback. */
  private fun relayFallback(): Pairing? {
    val id = computerId
    val computer = computers.all().firstOrNull { it.id == id }
    val secret = id?.let { computers.secret(it) }
    return if (computer != null && secret != null) Pairing.remote(computer, secret, relays::trusted)
      else remoteFallback?.takeIf { relays.trusted(it.origin) }
  }

  /**
   * A relay's answer to this phone's hello: the room or computer lives on another relay. Follow it once
   * per attempt and only to a trusted relay (after one directory fetch if needed), remembering it for
   * that computer; otherwise end exactly as when a relay does not hold the room or the computer.
   */
  private fun relayMoved(f: JSONObject) {
    val p = pairing ?: return
    // Only an answer to this phone's hello on a relay; a computer's own pinned link never moves.
    if (ready || p.fingerprint != null) return
    val target = (f.opt("origin") as? String)?.let { RemoteLink.normalizeOrigin(it) }
    val again = movedThisAttempt || target == null || target == RemoteLink.normalizeOrigin(p.origin)
    // Leave this relay first, so its close cannot race the move.
    leaveConnection(ConnectionState.CONNECTING)
    val moving = generation
    if (again || target == null) { refuseMove(p); return }
    relays.ensure(target) { trusted ->
      dispatchRelay {
        if (moving != generation || closed || suspended || pairing !== p) return@dispatchRelay
        if (trusted) followMove(p, target) else refuseMove(p)
      }
    }
  }

  private fun followMove(p: Pairing, target: String) {
    val next = p.copy(endpoint = RemoteLink.endpoint(target), origin = target)
    pairing = next
    p.computerJoin?.let { join ->
      computers.all().firstOrNull { it.id == join.pairing }?.let { computers.save(it.copy(relayOrigin = target), null) }
    }
    if (fellBack && p.computerJoin == null && remoteFallback?.endpoint == p.endpoint) remoteFallback = next
    open(moved = true)
  }

  /** The move is not followed: the failure a relay gives today for a computer it does not hold
   *  (computer_offline: retry its address) or a room it does not know (4003). */
  private fun refuseMove(p: Pairing) {
    if (p.computerJoin != null) receive(JSONObject().put("v", 1).put("type", "error").put("code", "computer_offline").toString())
    else socketClosed(generation, 4003, "Unknown session")
  }

  /** The local link did not answer in time: reach the computer through its relay room instead. */
  private fun fallBack() {
    val next = relayFallback() ?: return
    if (ready || closed || fellBack) return
    fellBack = true
    generation++
    socket?.cancel()
    socket = null
    pairing = next
    resume = if (next.computerJoin == null) store.read(cacheKey) else null
    val problem = directProblem?.takeIf { identityChanged } ?: StatusCatalog.of(if(network == "cellular") "L4" else "L2")
    directProblem = problem
    showStatus(problem)
    open()
  }

  private fun receive(text: String) {
    val f = runCatching { JSONObject(text) }.getOrNull() ?: return
    val version = f.opt("v")
    if (version !is Number || version.toDouble() != 1.0) return
    val type = f.optString("type")
    when (type) {
      "challenge" -> {
        val join = pairing?.computerJoin ?: return
        val key = ComputerProof.key(join.secret)
        val nonce = f.optString("nonce")
        val expected = ComputerProof.proof(key, "computer", join.computer, join.pairing, phoneNonce, nonce)
        // The computer proves it holds the pairing first; only then does this phone prove itself.
        if (!ComputerProof.same(f.optString("proof"), expected)) {
          failConnection()
          coded("L5")
          onConnection(tr("Not connected") + " · —")
          return
        }
        keyChallengeNonce = nonce
        computerProved = join.pairing
        if (f.has("keyPin") || f.has("keyProof")) {
          val pin = f.optString("keyPin")
          val keyProof = ComputerProof.keyProof(key, join.computer, join.pairing, phoneNonce, nonce, pin)
          if (!Pairing.validKeyPin(pin) || !ComputerProof.same(f.optString("keyProof"), keyProof)) {
            failConnection(); coded("L5"); return
          }
          learnKeyPin(join.pairing, pin)
          keyChallengeNonce = null
        }
        send(JSONObject().put("type", "answer").put("proof", ComputerProof.proof(key, "phone", join.computer, join.pairing, phoneNonce, nonce)), force = true)
        return
      }
      "welcome" -> {
        desktopPeer=desktopPeer || f.has("computer") || f.optJSONObject("manifest")?.optJSONObject("policy")?.optBoolean("desktopControl")==true
        handler.removeCallbacks(fallback)
        handler.removeCallbacks(admissionTimeout)
        admissionWaiting = false
        awaitingView = true
        handler.removeCallbacks(viewTimeout)
        handler.postDelayed(viewTimeout,10_000)
        targetVersion = (f.optJSONObject("app")?.opt("version") as? String
          ?: f.optJSONObject("computer")?.opt("version") as? String)?.takeIf { AppVersion.valid(it) } ?: "Not supplied"
        (f.optJSONObject("computer")?.opt("name") as? String)?.let { targetName=Plain.text(it,"Computer",64) }
        (f.optJSONObject("computer")?.opt("os") as? String)?.let { computerOs=it.take(32) }
        journal.add("Joined after ${(now()-attemptBegan).roundToInt()} ms.")
        lastHeard = now()
        val returning = welcomed || resume != null || f.optBoolean("resumed")
        welcomed = true
        features = FEATURES.filter { feature -> f.optJSONArray("features")?.let { a -> (0 until a.length()).any { a.opt(it) == feature } } == true }.toSet()
        pacer.timing = "input-time" in features
        sentMotion = null
        retry = 0
        playerId = f.optString("playerId")
        resume = f.optString("resume").takeIf { it.isNotEmpty() }
        store.write(cacheKey, resume)
        route = f.optJSONObject("connection")?.optString("route") ?: ""
        tier = f.optString("tier", "standard")
        if (!inputOnPeer) pacer.pacing = if (tier == "premium") InputPacer.Pacing.SOCKET_PRO else InputPacer.Pacing.SOCKET
        pairingCode = if(pairing?.credential != null && !f.optBoolean("pending")) "" else f.optString("pairingCode")
        admissionWaiting = f.optBoolean("pending") || pairingCode.isNotEmpty() && computerId == null && pairing?.credential == null && f.opt("pending") != false && pairing?.fingerprint != null
        wire = f.optInt("wire") == 1
        ready = true
        updateIndicator(ConnectionIndicator.State.CONNECTED)
        desktopEvents.reset();desktopEvents.interval=if(f.optInt("eventRate",20)>20)0.0 else 70.0
        statusFrames = f.optInt("status") == 1
        settingsFrames = f.opt("settings") is Number && f.optDouble("settings") == 1.0
        // The network may have been learned after the hello went out.
        if (statusFrames && network != "unknown") send(JSONObject().put("type", "status").put("network", network))
        // Before remember(): a pairing this welcome saves for the first time proves nothing yet.
        authenticatedComputer = pairing?.let { p -> if (p.fingerprint != null) p.credential?.first else computerProved }?.takeIf { it == computerId }
        remember(f)
        if (!fellBack && computerId != null) directSeatHint = playerId
        startDirectUpgrade()
        updateConnection()
        statusShown = null; onStatus(tr("Connected") + " · " + playerId.uppercase())
        coded(if (admissionWaiting) "J1" else "G1")
        f.optJSONObject("peer")?.let { offerPeer(it) }
        if (freshPairing) {
          freshPairing = false
          onJoined()
        }
        if (returning) onResumed()
        replayMotion()
      }
      "view" -> {
        val view = f.optJSONObject("view")
        val controllerKey=view?.optJSONObject("surface")?.optString("id") ?: view?.optString("kind") ?: ""
        if(controllerKey!=desktopController){handler.removeCallbacks(desktopFlush);desktopEvents.reset();desktopController=controllerKey}
        desktopPeer=desktopPeer || view?.optBoolean("desktop")==true || view?.optString("kind")=="desktop"
        val kinds = setOf("gamepad", "remote", "surface", "desktop", "secret-role", "drawing", "keypad", "choices", "waiting")
        val controller = if (view?.has("kind") != true) null else view.takeIf { it.optString("kind") in kinds } ?: view.optJSONObject("legacy")
        val ended = view?.opt("ended") as? String
        if (ended != null && ended in listOf("removed", "pairing_revoked", "room_closed", "closed", "resumed_elsewhere")) {
          endDesktopConnection(ended)
          return
        }
        val desktopPending = desktopApproved != true && admissionWaiting && (computerId != null || pairing?.fingerprint != null)
        val pending = desktopApproved == false || desktopPending || controller != null && (controller.optBoolean("pending") || controller.optString("phase") in listOf("approval","pending") ||
            desktopApproved != true && controller.optBoolean("desktop") && controller.optString("hint").contains("let you in",true) ||
            controller.optString("kind")=="waiting" && controller.optString("text").contains("let in",true))
        val playable = controller?.optString("kind") in kinds - "waiting"
        if (pending) waitForApproval()
        else if (controller?.optString("kind") == "waiting") {
          admissionWaiting = false; awaitingView = true; coded("G1")
        } else if (playable && hostAvailable != false && network != "unknown") {
          admissionWaiting = false; awaitingView = false
          handler.removeCallbacks(viewTimeout)
          pairingCode = ""
          if (linkStatus?.code in listOf("J1", "G1", "N1")) showStatus(null)
        }
        // Transport metadata and receipts cannot reveal the old private screen.
        // Only the promoted host's controller view ends its offline cover.
        if (awaitingDirectView && playable && !admissionWaiting && !awaitingView) {
          awaitingDirectView = false
          onDiagnostic(currentStatus)
        }
        val nextNotice = StatusCatalog.notice(view?.optJSONObject("notice"))
        if (notice != nextNotice) {
          notice = nextNotice
          nextNotice?.let { journal.add(it.text,it.code) }
          onDiagnostic(currentStatus)
        }
        if (identityChanged && ready && !closed && !admissionWaiting && !awaitingView) connectedStatus()
        view?.optJSONObject("peerInputAck")?.takeIf { it.optString("epoch") == peerDrain.epoch }?.let {
          (it.opt("revision") as? Number)?.let { revision -> if (revision.toDouble() == revision.toLong().toDouble()) acknowledgePeerInput(revision.toLong()) }
        }
        view?.optJSONObject("keyChallenge")?.let { receiveKeyChallenge(it) }
        directHint = DirectAddress.parse(view?.optJSONObject("direct"))
        if (fellBack && computerId != null) {
          (view?.opt("playerId") as? String)?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) }?.let {
            directSeatHint = it
            onPlayer(it)
          }
        }
        (directHint ?: rememberedDirectAddress)?.let { directUpgrade.update(it, now(), directSeatHint) }
      }
      "handoff" -> closeRetiringRelay()
      "relay-moved" -> { relayMoved(f); return }
      "surface-patch" -> {
        if (!ready || closed || "surface-patch" !in features) return
      }
      "update-required" -> updateMinimum = (f.opt("minimum") as? String)?.takeIf { AppVersion.valid(it) }
      "settings" -> {
        if (ready && !closed && settingsFrames) {
          if (settingsTrusted) onSettings(f.optJSONObject("set"))
          else SettingsConsent.gameRequests(f.optJSONObject("set")).takeIf { it.length() > 0 }?.let(onGameRequest)
          settingsChanged()
        }
        return
      }
      "peer" -> {
        offerPeer(f)
        return
      }
      "signal" -> {
        val link = peer ?: return
        if (f.opt("link") == link.id) f.optJSONObject("data")?.let { receivePeerSignal(it, link) }
        return
      }
      "ice" -> {
        // The service picked a relay for a link that could not connect directly.
        if (!awaitingIce || peerOffer == null) return
        awaitingIce = false
        val servers = f.optJSONArray("iceServers") ?: JSONArray()
        if (servers.length() == 0) schedulePeerRetry() else startPeer(servers)
        return
      }
      "ping" -> send(JSONObject().put("type", "pong").put("at", f.opt("at")))
      "pong" -> {
        val at = f.optLong("at", -1)
        pings.remove(at)?.let { start ->
          val sample = max(0.0, now() - start)
          samplePing(sample)
          updateIndicator(ConnectionIndicator.State.CONNECTED)
          updateConnection()
          onPing(meterRoute, sample)
        }
      }
      "unpaired" -> {
        computerId?.let { computers.remove(it) }
        computerId = null
        close()
        updateIndicator(ConnectionIndicator.State.LOST)
        onConnection(tr("Not connected") + " · —")
        onComputers(tr("This computer forgot this phone."))
        coded("J3")
      }
      "paired" -> { if(ready && pairing?.fingerprint != null)remember(f) }
      "approval" -> {
        pairingCode = f.optString("pairingCode", f.optString("code"))
        waitForApproval()
      }
      "error" -> {
        val code = f.optString("code")
        // The relay's answer to a Pro proof only decides its service tier: it is kept in the
        // connection details and never shown over play or ends it.
        if (code in setOf("purchase_unavailable", "invalid_entitlement", "premium_unavailable")) {
          journal.add(StatusCatalog.refusal(code, f.opt("message") as? String).text, "C1")
          return
        }
        if (code == "invalid_resume" && askedForSeat && !ready) { joinAsNewPlayer(); return }
        if (code == "pairing_revoked") computerId?.let {
          computers.remove(it)
          computerId = null
          // This attempt started with a scan: use that code as a new phone, without another prompt.
          scannedFallback?.let { scanned ->
            scannedFallback = null
            join(scanned.raw, name, scanned.method, usePairing = false)
            return
          }
          onComputers(tr("That computer no longer remembers this phone. Scan its code again."))
        }
        // The server's words are never shown as they are: a local line for an update, plain text otherwise.
        val statusCode=StatusCatalog.server(code)
        if (statusCode == "J1" && f.has("pairingCode")) pairingCode = f.optString("pairingCode")
        if (statusCode == "J1") waitForApproval()
        else if(statusCode == "C1") {
          val refusal=StatusCatalog.refusal(code,f.opt("message") as? String)
          if(refusals.add(code+"\n"+refusal.text))showStatus(if(isComputer)StatusCatalog.forComputer(refusal) else refusal)
        } else coded(statusCode)
        if (statusCode=="N5" && computerId != null) {
          // A remembered pairing survives room replacement and a relay restart. Retry its address.
          lost(generation)
          return
        }
        if(statusCode=="J2" && isComputer)computerId?.let { computers.remove(it);computerId=null;onComputers(null) }
        if (statusCode == "C1" && !ready || statusCode in setOf("S2","S3","J2","J3","J4","J5","J6","J7","D6","N5","V1")) {
          failConnection(clearSeat = true)
          onDiagnostic(currentStatus)
        }
      }
      "state" -> {
        val host = f.optJSONObject("room")?.opt("host") as? Boolean
        if (host != null && hostAvailable != host) {
          hostAvailable = host
          onHost(host)
          if (!host) { awaitingView = true; neutral() }
          else connectedStatus()
          journal.add(if (host) if(isComputer) "The computer returned." else "The game returned." else (if(isComputer)StatusCatalog.forComputer(StatusCatalog.of("G2")) else StatusCatalog.of("G2")).text, "G2")
          onDiagnostic(currentStatus)
        }
        if(computerId==null)(f.optJSONObject("room")?.opt("name") as? String)?.let { targetName=Plain.text(it,"Game",64) }
        for(players in listOfNotNull(f.optJSONArray("players"),f.optJSONObject("room")?.optJSONArray("players")))
          journal.hidePlayerNames((0 until players.length()).mapNotNull { players.optJSONObject(it)?.opt("name") as? String })
        val roomPlayers = f.optJSONObject("room")?.optJSONArray("players") ?: f.optJSONArray("players")
        val ownRow = roomPlayers?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it) }.firstOrNull { it.optString("id") == displayPlayerId } }
        receiveDesktopProblem(ownRow)
        if (computerId != null || pairing?.fingerprint != null) {
          val own = ownRow
          (own?.opt("approved") as? Boolean)?.let { approved ->
            desktopApproved = approved
            if (!approved) waitForApproval()
            else if (admissionWaiting) { admissionWaiting = false; connectedStatus() }
          }
        }
        if (f.has("tier")) {
        tier = f.optString("tier")
        pacer.pacing = if (inputOnPeer) InputPacer.Pacing.route(peer?.route, tier == "premium") else if (tier == "premium") InputPacer.Pacing.SOCKET_PRO else InputPacer.Pacing.SOCKET
        updateConnection()
        }
      }
    }
    onFrame(type, f)
    if (type == "welcome") reportSettings()
  }

  fun settingsChanged() {
    handler.removeCallbacks(settingsReport)
    if (ready && !closed && settingsFrames) handler.postDelayed(settingsReport, 100)
  }

  private fun reportSettings() {
    handler.removeCallbacks(settingsReport)
    if (ready && !closed && settingsFrames) send(JSONObject().put("type", "settings").put("settings", SettingsConsent.reports(settingsRows(), settingsTrusted)))
  }

  private fun receiveKeyChallenge(challenge: JSONObject) {
    if (closed) return
    val join = pairing?.computerJoin ?: return
    val nonce = keyChallengeNonce ?: return
    if (challenge.optString("nonce") != nonce) return
    val pin = challenge.optString("keyPin")
    val proof = ComputerProof.keyProof(ComputerProof.key(join.secret), join.computer, join.pairing, phoneNonce, nonce, pin)
    if (!Pairing.validKeyPin(pin) || !ComputerProof.same(challenge.optString("keyProof"), proof)) return
    learnKeyPin(join.pairing, pin)
    keyChallengeNonce = null
  }
  private fun learnKeyPin(id: String, pin: String) {
    if (!Pairing.validKeyPin(pin)) return
    val c = computers.all().firstOrNull { it.id == id } ?: return
    computers.save(c.copy(keyPin = pin), null)
  }

  /** Saves the computer after a welcome: a new pairing key, or a fresh "last played", and its relay address. */
  private fun remember(f: JSONObject) {
    val p = pairing ?: return
    val computer = f.optJSONObject("computer")
    val relay = computer?.optJSONObject("relay")
    val relayOrigin = relay?.optString("origin")?.let { RemoteLink.normalizeOrigin(it) }
    // Learn the computer's relay now, so a later fallback to it does not wait for the directory.
    relayOrigin?.let { learnRelay(it) }
    val relayId = relay?.optString("id")?.takeIf { it.matches(Regex("^[A-Za-z0-9_-]{22}$")) }
    val fingerprint = p.fingerprint
    if (fingerprint == null) {
      // Through the relay no key is issued: refresh "last played" and the relay address.
      computerId?.let {
        computers.touch(it, relayOrigin, relayId)
        onComputers(null)
      }
      return
    }
    val uri = runCatching { java.net.URI(p.endpoint) }.getOrNull() ?: return
    val host = uri.host?.trim('[', ']') ?: return
    val learnedPin = authenticatedKeyPin ?: f.optString("keyPin").takeIf { Pairing.validKeyPin(it) } ?: p.keyPin
    // Automatic reconnects reuse this pairing before a remembered computer is reopened.
    pairing = p.copy(keyPin = learnedPin)
    val name = (computer?.optString("name")?.ifEmpty { null } ?: "Computer").take(48)
    val os = (computer?.optString("os") ?: "").take(24)
    val issued = f.optJSONObject("pairing")
    val id = issued?.optString("id") ?: ""
    val secret = issued?.optString("secret") ?: ""
    if (issued != null && id.matches(Regex("^[A-Za-z0-9_-]{8,64}$")) && secret.length in 20..128) {
      val saved=RememberedComputer(id, name, os, host, if (uri.port > 0) uri.port else 443, uri.path.ifEmpty { "/ws" }, fingerprint, p.origin, System.currentTimeMillis(), relayOrigin, relayId, learnedPin)
      val previousCache=cacheKey
      computers.save(saved,secret)
      computerId = id
      pairing=Pairing.remembered(saved,secret)
      if(previousCache!=cacheKey)store.write(previousCache,null)
      store.write(cacheKey,resume)
      onComputers(null)
    } else computerId?.let {
      computers.all().firstOrNull { c -> c.id == it }?.let { c ->
        computers.save(c.copy(name=(computer?.opt("name") as? String)?.take(48) ?: c.name,
          os=(computer?.opt("os") as? String)?.take(24) ?: c.os,
          host=host,port=uri.port.takeIf { port -> port>0 } ?: c.port,path=uri.path.ifEmpty { c.path },keyPin=learnedPin),null)
      }
      computers.touch(it, relayOrigin, relayId)
      onComputers(null)
    }
  }

  private fun startDirectUpgrade() {
    if (!fellBack || identityChanged) return
    val id = computerId ?: return
    val computer = computers.all().firstOrNull { it.id == id } ?: return
    val secret = computers.secret(id)?.takeIf { it.isNotEmpty() } ?: return
    if (runCatching { Pairing.remembered(computer, secret) }.isFailure) return
    val address = directHint ?: DirectAddress.valid(computer.host, computer.port) ?: return
    rememberedDirectAddress = DirectAddress.valid(computer.host, computer.port)
    directUpgrade.start(address, directSeatHint, now())
  }
  private fun stopDirectUpgrade() {
    directUpgrade.stop()
    upgradeSocket?.cancel()
    upgradeSocket = null
    closeRetiringRelay(reset = true)
  }
  private fun pauseDirectUpgrade() {
    directUpgrade.pause()
    upgradeSocket?.cancel()
    upgradeSocket = null
    closeRetiringRelay(reset = true)
  }
  private fun closeRetiringRelay(reset: Boolean = false) {
    if (!reset && retiringFence == null && retiringPeer == null && retiringSocket == null) return
    retiringFence = null
    val oldPeer = retiringPeer; retiringPeer = null
    val oldSocket = retiringSocket; retiringSocket = null
    oldPeer?.close(notify = false)
    oldSocket?.cancel()
    peerDrain.reset()
  }
  private fun endDesktopConnection(reason: String) {
    if (reason == "pairing_revoked") {
      computerId?.let { computers.remove(it) }
      computerId = null
      onComputers(tr("This computer forgot this phone."))
    }
    failConnection(clearSeat = true)
    coded(StatusCatalog.server(reason))
    onConnection(tr("Not connected") + " · —")
  }
  private fun failedDirectUpgrade(attempt: DirectUpgrade.Attempt) {
    if (directUpgrade.attempt != attempt) return
    val previous = upgradeSocket
    upgradeSocket = null
    journal.add("Direct upgrade did not answer within its deadline; keeping the current route.","L2")
    directUpgrade.failed(attempt, now())
    previous?.cancel()
  }
  private fun candidateClosed(attempt: DirectUpgrade.Attempt, code: Int) = candidateClosed(attempt, code, "")
  private fun candidateClosed(attempt: DirectUpgrade.Attempt, code: Int, reason: String) {
    if (directUpgrade.attempt != attempt) return
    if (StatusCatalog.close(code, reason) != null) {
      // A terminal close on the pinned candidate is authoritative on older desktops too.
      stopDirectUpgrade()
      socketClosed(generation, code, reason)
    } else failedDirectUpgrade(attempt)
  }
  private fun dispatchCandidate(work: () -> Unit) {
    val dispatch = candidateDispatch
    if (dispatch != null) dispatch(work) else handler.post { work() }
  }
  private fun pollDirectUpgrade() {
    if (!fellBack || suspended) return
    val t = now()
    directUpgrade.attempt?.takeIf { t >= it.deadline }?.let { failedDirectUpgrade(it) }
    if (!ready || closed) return
    val attempt = directUpgrade.due(t) ?: return
    val id = computerId
    val saved = computers.all().firstOrNull { it.id == id }
    val secret = id?.let { computers.secret(it) }
    if (saved == null || secret == null) { stopDirectUpgrade(); return }
    val computer = saved.copy(host = attempt.address.host, port = attempt.address.port)
    val direct = runCatching { Pairing.remembered(computer, secret) }.getOrNull()
    val directPin = direct?.fingerprint
    if (direct == null || directPin == null) { failedDirectUpgrade(attempt); return }
    val current = generation
    journal.add("Trying direct upgrade at ${ReportPrivacy.destination(direct.endpoint)}.")
    val transport = PinnedConnection.client(client, directPin, direct.keyPin).newBuilder().connectTimeout(3, TimeUnit.SECONDS).build()
    val request = Request.Builder().url(direct.endpoint).build()
    val listener = object : WebSocketListener() {
      // After promotion this listener belongs to the active session, with its new generation.
      var promoted: Int? = null
      override fun onOpen(ws: WebSocket, response: Response) {
        dispatchCandidate {
          if (current != generation || directUpgrade.attempt != attempt || closed) { ws.cancel(); return@dispatchCandidate }
          if (ws.send(hello(direct, resuming = false).toString())) directUpgrade.sentHello(attempt)
        }
      }
      override fun onMessage(ws: WebSocket, text: String) {
        if (text.length > 262144) { ws.close(1009, "Frame too large"); return }
        dispatchCandidate {
          val active = promoted
          if (active != null) {
            if (active == generation && !closed) { lastHeard = now(); receive(text) }
            return@dispatchCandidate
          }
          if (current != generation || closed || directUpgrade.attempt != attempt) return@dispatchCandidate
          val frame = runCatching { JSONObject(text) }.getOrNull()
          if (frame == null || frame.optInt("v") != 1) return@dispatchCandidate
          // Studio broadcasts can arrive before hello is admitted. Wait for welcome, bounded
          // by the probe deadline, without delivering any candidate input or UI frames.
          when (DirectUpgrade.response(frame)) {
            DirectUpgrade.Response.WAITING -> return@dispatchCandidate
            DirectUpgrade.Response.REJECTED -> {
              if (frame.optString("code") == "pairing_revoked") endDesktopConnection("pairing_revoked")
              else failedDirectUpgrade(attempt)
              return@dispatchCandidate
            }
            DirectUpgrade.Response.WELCOME -> {}
          }
          if (!pacer.update(controls)) pacer.flush()
          if (frame.optBoolean("peerDrain") && peerDrain.negotiated && !peerDrain.safe) { failedDirectUpgrade(attempt); return@dispatchCandidate }
          if (!directUpgrade.accept(attempt, frame.optString("playerId"))) {
            failedDirectUpgrade(attempt)
            return@dispatchCandidate
          }
          promoteDirect(ws, direct, computer, frame)
          promoted = generation
        }
      }
      override fun onMessage(ws: WebSocket, bytes: ByteString) {
        dispatchCandidate { if (promoted == generation && !closed) lastHeard = now() }
      }
      override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
        dispatchCandidate {
          val active = promoted
          if (active != null) socketFailed(active,t)
          else if (current == generation && directUpgrade.attempt == attempt && PinnedConnection.refused(t)) {
            val code = if(PinnedConnection.identityMismatch(t) && direct.keyPin != null) "L3" else "L5"
            identityChanged = code == "L3"; directProblem = StatusCatalog.of(code)
            failedDirectUpgrade(attempt)
            directUpgrade.stop()
            if (ready) coded(code)
          } else failedDirectUpgrade(attempt)
        }
      }
      override fun onClosing(ws: WebSocket, code: Int, reason: String) { ws.close(code, reason) }
      override fun onClosed(ws: WebSocket, code: Int, reason: String) {
        dispatchCandidate { promoted?.let { socketClosed(it, code, reason) } ?: candidateClosed(attempt, code, reason) }
      }
    }
    upgradeSocket = candidateFactory?.invoke(transport, request, listener) ?: transport.newWebSocket(request, listener)
  }
  private fun promoteDirect(ws: WebSocket, direct: Pairing, computer: RememberedComputer, frame: JSONObject) {
    pacer.update(controls)
    val oldSocket = socket
    val oldPeer = peer
    val strong = frame.optBoolean("peerDrain") && peerDrain.negotiated
    frame.optString("handoffDrain").takeIf { it.isNotEmpty() }?.let { marker ->
      var payload = JSONObject().put("token", marker).put("seq", lastRelaySequence)
      if (strong) {
        payload = peerDrain.payload().put("token", marker).put("seq", lastRelaySequence)
        peerDrain.last?.let { last ->
          oldPeer?.sendReliable(last)
          sendSocketInput(last, isRepeat = false)
          payload.put("seq", lastRelaySequence)
        }
        val fence = JSONObject().put("v", 1).put("type", "event").put("event", "handoff-end").put("payload", payload)
        if (peerDrain.activated && oldPeer?.sendReliable(fence.toString().toByteArray(Charsets.UTF_8)) == true)
          payload = JSONObject().put("token", marker).put("seq", lastRelaySequence).put("peer", true)
        else {
          for (batch in peerDrain.socketPayloads()) oldSocket?.send(JSONObject().put("v", 1).put("type", "event").put("event", "peer-buttons").put("payload", batch).toString())
          payload.put("buttons", JSONArray()).put("transfer", true)
        }
        retiringFence = RetiringFence(marker, peerDrain.epoch, peerDrain.revision, lastRelaySequence,
          now() + 250.0, payload.optBoolean("transfer"))
      }
      oldSocket?.send(JSONObject().put("v", 1).put("type", "event").put("event", "handoff-end").put("payload", payload).toString())
    }
    // Old callbacks become stale before closing the relay. Keep ready, controls and the UI intact.
    generation++
    socket = ws
    pairing = direct
    // The pinned direct socket presented the saved pairing key; the relay's proof does not carry over otherwise.
    authenticatedComputer = computer.id.takeIf { direct.fingerprint != null && direct.credential?.first == it && it == computerId }
    // Keep a vanished game's cover and local exit until this host sends its view.
    awaitingDirectView = hostAvailable == false
    // Relay presence describes that relay connection, not the newly welcomed direct host.
    hostAvailable = true
    playerId = frame.optString("playerId", playerId)
    directSeatHint = playerId
    onPlayer(playerId)
    fellBack = false
    upgradeSocket = null
    clearPeerOffer()
    val previousPeer = peer
    peer = null
    inputOnPeer = false
    if (strong && frame.optString("handoffDrain").isNotEmpty()) retiringPeer = previousPeer
    else previousPeer?.close(notify = false)
    if (!strong) peerDrain.reset()
    peerPings.clear()
    pings.clear()
    roundTrip = null
    slowReplies = 0
    lastPing = 0.0
    lastHeard = now()
    resume = frame.optString("resume").takeIf { it.isNotEmpty() }
    store.write(cacheKey, resume)
    route = "local"
    directProblem = null
    targetVersion = (frame.optJSONObject("app")?.opt("version") as? String)?.takeIf { AppVersion.valid(it) } ?: targetVersion
    tier = frame.optString("tier", "local")
    pairingCode = frame.optString("pairingCode", pairingCode)
    wire = frame.optInt("wire") == 1
    features = FEATURES.filter { feature -> frame.optJSONArray("features")?.let { a -> (0 until a.length()).any { a.opt(it) == feature } } == true }.toSet()
    pacer.timing = "input-time" in features
    pacer.pacing = if (tier == "premium") InputPacer.Pacing.SOCKET_PRO else InputPacer.Pacing.SOCKET
    jsonPacket = null
    jsonPacketInput = null
    // Cancel old queued copies. The first direct input is the current state, including any
    // release during the handshake; a candidate never receives input before its welcome.
    pacer.replay(controls)
    handler.removeCallbacks(desktopFlush);desktopEvents.reset();desktopEvents.interval=if(frame.optInt("eventRate",20)>20)0.0 else 70.0
    statusFrames = frame.optInt("status") == 1
    settingsFrames = frame.opt("settings") is Number && frame.optDouble("settings") == 1.0
    if (statusFrames && network != "unknown") send(JSONObject().put("type", "status").put("network", network))
    sentMotion = null
    replayMotion()
    reportSettings()
    computers.save(computer, null)
    // The pin now comes from the direct connection's own pinned welcome, never from the route it replaces.
    authenticatedKeyPin = null
    remember(frame)
    scannedFallback = null
    updateIndicator(ConnectionIndicator.State.CONNECTED)
    updateConnection()
    journal.add("Direct upgrade complete; kept the player's seat and current input.")
    connectedStatus()
    onDiagnostic(currentStatus)
    // The desktop acknowledges the first direct input after fencing the relay. Closing
    // the relay sooner could race that input and deliver its disconnect neutral first.
    if (frame.optBoolean("handoff")) retiringSocket = oldSocket
    else oldSocket?.close(1000, "Direct connection")
  }

  // A successful peer send only queues the fence. Until the desktop confirms
  // handoff, the socket can still carry the same contiguous button boundary.
  private fun retryRetiringFence(t: Double = now(), failed: Boolean = retiringPeer?.isOpen == false) {
    if (!acceptsInput) return
    val fence = retiringFence ?: return
    val old = retiringSocket ?: return
    if (t < fence.retryAt && !(failed && !fence.transferred)) return
    fence.retryAt = t + 250.0
    for (batch in peerDrain.socketPayloads()) {
      if (!old.send(JSONObject().put("v", 1).put("type", "event").put("event", "peer-buttons").put("payload", batch).toString())) return
    }
    val payload = JSONObject().put("token", fence.token).put("seq", fence.sequence).put("epoch", fence.epoch)
      .put("revision", fence.revision).put("buttons", JSONArray()).put("transfer", true)
    fence.transferred = old.send(JSONObject().put("v", 1).put("type", "event").put("event", "handoff-end").put("payload", payload).toString())
  }

  private fun lost(current: Int) = lost(current, false, false)
  private fun lost(current: Int, deliberate: Boolean, approved: Boolean) {
    if (current != generation || closed) return
    if (directUpgrade.deferRelayEnd { lost(current,deliberate,approved) }) return
    leaveConnection(ConnectionState.RETRYING)
    updateIndicator(ConnectionIndicator.State.CONNECTING)
    handler.removeCallbacks(admissionTimeout)
    handler.removeCallbacks(fallback)
    retry++
    if (welcomed && !deliberate) onRetry()
    val attemptCode = if(welcomed && !deliberate) "N3" else "N6"
    journal.add("Connection ended after ${(now()-attemptBegan).roundToInt()} ms; scheduling attempt ${retry+1}.",attemptCode)
    val cause = linkStatus?.takeIf { it.code in setOf("N1","N2","N5") || it.code == "L2" && !welcomed }
    if(cause!=null) {
      if(cause.template==null) showStatus(cause.copy(text="${cause.text.substringBefore(" Retrying ·")} Retrying · attempt ${retry+1} · ${connectionStep()}."))
      else {
        // The attempt and step are values of the template, so the whole line translates.
        val kept=cause.trimmedTo(cause.template.substringBefore(" Retrying ·"))
        val a=kept.args.size
        showStatus(kept.rewritten({ "$it Retrying · attempt {$a} · {${a+1}}." }, listOf(retry+1, Phrase(connectionStep()))))
      }
    }
    else if(deliberate)showStatus(AppStatus.app("N6",if(approved)"The computer let this phone in. Saving the pairing." else "The computer or game closed the connection. Reconnecting.","info"))
    else coded(if(network == "unknown") "N1" else if(computerId != null && retry >= 3) "N5" else if(welcomed) "N3" else "N6")
    onConnection(tr("{0} · attempt {1} · {2}", linkStatus?.code ?: attemptCode, retry+1, Phrase(connectionStep())))
    retryTask?.let { handler.removeCallbacks(it) }
    val retryGeneration = generation
    retryTask = Runnable { if (!closed && !suspended && retryGeneration == generation) reconnect() }
    // Quick at first, so a relay update is a short pause, then slower. Half of the wait is random:
    // every phone comes back, but not in the same instant.
    handler.postDelayed(retryTask!!, (minOf(5000.0, 400 * Math.pow(1.5, minOf(10, retry - 1).toDouble())) * (0.5 + Math.random() / 2)).toLong())
  }

  /** A missing relay room must not hide a computer that has come back on this Wi-Fi. */
  private fun reconnect() {
    if(fellBack && !identityChanged && network in setOf("wifi","ethernet")) {
      val computer = computers.all().firstOrNull { it.id == computerId }
      val secret = computer?.let { computers.secret(it.id) }
      if(computer != null && secret != null) {
        pairing = Pairing.remembered(computer,secret)
        fellBack = false
        resume = store.read(cacheKey)
        journal.add("Trying the saved direct connection before the relay retry.",if(welcomed) "N3" else "N6")
      }
    }
    open()
  }

  private fun tick() {
    sendInput()
    if (!ready || closed) return
    pollDirectUpgrade()
    if (!ready || closed) return
    val t = now()
    when (ConnectionWatchdog.decide(t, lastHeard, lastPeerHeard, pacer.pacing.pingMs, inputOnPeer)) {
      ConnectionWatchdog.Decision.FALL_BACK -> { failedPeer("Link went quiet."); lastHeard = t; return }
      ConnectionWatchdog.Decision.RECONNECT -> { lost(generation); return }
      ConnectionWatchdog.Decision.HEALTHY -> {}
    }
    pollPeer(t)
    if (t - lastPing <= pacer.pacing.pingMs) return
    lastPing = t
    val link = peer
    if (inputOnPeer && link != null && link.isOpen) {
      peerPings.entries.removeAll { t - it.value >= 6000 }
      if (peerPings.size >= 3) { updateIndicator(ConnectionIndicator.State.DEGRADED); onConnection("N4 · " + tr("Slow connection")); coded("N4") }
      nextPeerPing = (nextPeerPing + 1) and 0xffff
      peerPings[nextPeerPing] = t
      link.sendInput(Wire.encodePing(nextPeerPing, roundTrip))
      return
    }
    pings.entries.removeAll { t - it.value >= 6000 }
    if (pings.size >= 3) { updateIndicator(ConnectionIndicator.State.DEGRADED); onConnection("N4 · " + tr("Slow connection")); coded("N4") }
    val nonce = pingRandom.nextLong().ushr(12)
    pings[nonce] = t
    send(JSONObject().put("type", "ping").put("at", nonce))
  }

  private fun clearPeerOffer() {
    peerOffer = null
    peerFailures = 0
    awaitingIce = false
    peerRetryAt = Double.POSITIVE_INFINITY
    peerDeadline = Double.POSITIVE_INFINITY
    lastPeerStart = Double.NEGATIVE_INFINITY
  }

  private fun offerPeer(frame: JSONObject) {
    if (frame.optBoolean("retry")) { retryDirect(); return }
    clearPeerOffer()
    if (!frame.optBoolean("available", true)) { stopPeer(notify = false); return }
    val offer = frame.optJSONArray("ice") ?: JSONArray()
    peerOffer = offer
    startPeer(offer)
  }

  // The WebSocket keeps carrying input during negotiation. Never tear down a working
  // peer, a saved computer's pinned upgrade or a seat just to try another link.
  val canRetryDirect: Boolean get() = ready && !closed && !suspended && route == "relay" &&
    (!inputOnPeer || peer?.route == "turn") && (directUpgrade.address != null || peerOffer != null && !inputOnPeer)

  fun retryDirect() {
    if (!canRetryDirect) return
    val t = now()
    directUpgrade.networkChanged(t)
    expeditePeer(t)
  }

  private fun expeditePeer(t: Double) {
    if (peerOffer != null && !inputOnPeer && peer == null && !awaitingIce)
      peerRetryAt = max(t, lastPeerStart + 2000)
  }

  private fun schedulePeerRetry() {
    awaitingIce = false
    peerDeadline = Double.POSITIVE_INFINITY
    if (peerOffer == null || !ready || route != "relay") return
    val delay = when (peerFailures) { 0 -> 2000; 1 -> 6000; 2 -> 15000; else -> 30000 }
    peerFailures = minOf(peerFailures + 1, 3)
    peerRetryAt = now() + delay
  }

  private fun failedPeer(reason: String, ask: Boolean = false) {
    journal.add("Peer: " + reason)
    stopPeer(notify = true)
    if (ask && !relayAsked && route == "relay" && peerOffer != null) {
      relayAsked = true
      awaitingIce = true
      peerDeadline = now() + 5000
      send(JSONObject().put("type", "ice"))
    } else schedulePeerRetry()
  }

  private fun pollPeer(t: Double) {
    val offer = peerOffer ?: return
    if (inputOnPeer || suspended || route != "relay") return
    if (t >= peerDeadline) {
      if (awaitingIce) schedulePeerRetry() else failedPeer("Handshake timed out.", ask = true)
    }
    if (t >= peerRetryAt && peer == null && !awaitingIce && directUpgrade.attempt == null)
      startPeer(offer)
  }

  private fun startPeer(ice: JSONArray) {
    if (!ready || closed || suspended) return
    stopPeer(notify = false)
    lastPeerStart = now()
    peerRetryAt = Double.POSITIVE_INFINITY
    peerDeadline = lastPeerStart + 10000
    journal.add(if (peerFailures == 0) "Peer: trying a connection." else "Peer: retrying a direct connection.")
    val link = peerFactory(ice)
    peer = link
    link.onSignal = { data ->
      if (data.has("description")) data.put("extensions", JSONArray(listOf("peer-drain"))).put("peerDrain", JSONObject().put("epoch", peerDrain.epoch))
      if (link === peer || data.has("bye")) send(JSONObject().put("type", "signal").put("link", link.id).put("data", data))
    }
    link.onInput = { bytes ->
      if (link === peer) {
        lastPeerHeard = now()
        lastHeard = lastPeerHeard
        val pong = Wire.id(bytes, Wire.PONG)
        val ping = Wire.id(bytes, Wire.PING)
        if (pong != null) {
          peerPings.remove(pong)?.let { start ->
            val sample = max(0.0, now() - start)
            samplePing(sample)
            updateIndicator(ConnectionIndicator.State.CONNECTED)
            updateConnection()
            onPing(meterRoute, sample)
          }
        } else if (ping != null) link.sendInput(Wire.encodePong(ping))
      }
    }
    link.onControl = { frame ->
      if (link === retiringPeer && frame.optString("type") == "peer-input-ack" && frame.optString("epoch") == peerDrain.epoch)
        (frame.opt("revision") as? Number)?.let { if (it.toDouble() == it.toLong().toDouble()) peerDrain.acknowledge(it.toLong()) }
      if (link === peer) {
        lastPeerHeard = now(); lastHeard = lastPeerHeard
        if (frame.optString("type") == "peer-input-ack" && frame.optString("epoch") == peerDrain.epoch)
          (frame.opt("revision") as? Number)?.let { if (it.toDouble() == it.toLong().toDouble()) acknowledgePeerInput(it.toLong()) }
        if (frame.optString("type") == "feedback") onFrame("feedback", frame)
      }
    }
    link.onState = { state ->
      if (BuildConfig.DEBUG) android.util.Log.d("ControllerPlus", "peer " + link.id + " " + state + " route=" + link.route)
      if (link === retiringPeer) {
        if (state in listOf(PeerLink.State.INTERRUPTED, PeerLink.State.FAILED, PeerLink.State.CLOSED)) retryRetiringFence(failed = true)
      } else if (link === peer) when (state) {
        PeerLink.State.OPEN -> usePeer(true)
        PeerLink.State.INTERRUPTED, PeerLink.State.CONNECTING -> {
          usePeer(false)
          if (!peerDeadline.isFinite()) peerDeadline = now() + 3000
        }
        PeerLink.State.FAILED -> failedPeer(if (answeredPeerId == link.id) "No working path after answer." else "No answer from game.", ask = true)
        PeerLink.State.CLOSED -> failedPeer("Link closed.")
      }
    }
    if (link.state == PeerLink.State.FAILED) {
      failedPeer("Transport unavailable.")
      return
    }
    link.start()
  }

  private fun stopPeer(notify: Boolean) {
    val link = peer
    peer = null
    answeredPeerId = null
    link?.close(notify = notify && ready)
    if (!ready || closed || suspended) peerDrain.reset()
    usePeer(false)
  }

  private fun acknowledgePeerInput(revision: Long) {
    val wasActive = peerDrain.activated
    peerDrain.acknowledge(revision)
    if (!wasActive && peerDrain.activated) usePeer(true)
  }
  private fun receivePeerSignal(data: JSONObject, link: SessionPeer) {
    if (link !== peer || !PeerSignal.valid(data)) return
    data.optJSONObject("description")?.let { description ->
      if (description.opt("type") != "answer") return
      val numbered = PeerSignal.numbered(data)
      if (numbered && data.optJSONObject("peerDrain")?.opt("epoch") != peerDrain.epoch) return
      if (answeredPeerId == link.id && numbered != answeredPeerNumbered) return
      // A replacement link retains the socket's contract and numbered history.
      // A downgrade requires a new socket incarnation, which resets both ends.
      if (peerDrain.negotiated && !numbered) return
      if (answeredPeerId != link.id) journal.add("Peer: game answered.")
      answeredPeerId = link.id; answeredPeerNumbered = numbered
      peerDrain.negotiated = numbered
      if (numbered && !peerDrain.activated) send(JSONObject().put("type", "event").put("event", "peer-buttons").put("payload",
        JSONObject().put("epoch", peerDrain.epoch).put("revision", 0).put("buttons", JSONArray()).put("begin", true)))
    }
    link.receive(data)
  }
  private fun usePeer(on: Boolean) = usePeer(on, replay = true)
  private fun usePeer(on: Boolean, replay: Boolean) {
    val wanted = on && peer?.isOpen == true && (!peerDrain.negotiated || peerDrain.activated)
    if (inputOnPeer == wanted) return
    if (wanted) {
      peerDeadline = Double.POSITIVE_INFINITY
      peerFailures = 0
      journal.add(if (peer?.route == "turn") "Peer: connected through TURN." else "Peer: direct connection active.")
    } else if (peer != null) peerDeadline = now() + 3000
    inputOnPeer = wanted
    lastPeerHeard = now()
    lastHeard = max(lastHeard, lastPeerHeard)
    peerPings.clear()
    pings.clear()
    roundTrip = null
    slowReplies = 0
    if (ready) updateIndicator(ConnectionIndicator.State.CONNECTED)
    lastPing = 0.0
    pacer.pacing = if (wanted) InputPacer.Pacing.route(peer?.route, tier == "premium") else if (tier == "premium") InputPacer.Pacing.SOCKET_PRO else InputPacer.Pacing.SOCKET
    updateConnection()
    if (ready && replay) {
      if (!pacer.update(controls)) pacer.flush()
    }
  }

  private fun sendBytes(bytes: ByteArray, isRepeat: Boolean, edge: Boolean) {
    if (!acceptsInput) return
    val link = peer
    if (peerDrain.negotiated && fellBack) {
      val change = peerDrain.sent(bytes, edge)
      if (!peerDrain.transferable) usePeer(false, replay = false)
      if (inputOnPeer && link != null && link.isOpen) {
        if (change != null) {
          val payload = peerDrain.payload()
          val event = JSONObject().put("v", 1).put("type", "event").put("event", "peer-buttons").put("payload", payload)
          if (!link.sendReliable(event.toString().toByteArray(Charsets.UTF_8))) usePeer(false, replay = false)
        }
        if (inputOnPeer && link.sendInput(bytes)) return
      }
      if (peerDrain.transferable) {
        for (batch in peerDrain.socketPayloads()) send(JSONObject().put("type", "event").put("event", "peer-buttons").put("payload", batch))
      }
      else {
        for (batch in peerDrain.socketPayloads()) send(JSONObject().put("type", "event").put("event", "peer-buttons").put("payload", batch))
        if (change != null) send(JSONObject().put("type", "event").put("event", "peer-buttons").put("payload",
          JSONObject().put("epoch", peerDrain.epoch).put("revision", change.revision).put("buttons", JSONArray(listOf(change.json())))))
      }
    } else if (inputOnPeer && link != null && link.isOpen) {
      val reliable = edge && InputPacer.Pacing.route(link.route, tier == "premium").reliableEdges
      if (if (reliable) link.sendReliable(bytes) else link.sendInput(bytes)) {
        return
      }
    }
    // Only successful delivery above suppresses this packet's socket copy.
    // Change the route without recursively flushing the pacer in its send callback.
    usePeer(false, replay = false)
    sendSocketInput(bytes, isRepeat)
  }

  // Ordinary fallback and the final handoff flush share one format and sequence
  // contract. This runs before promotion changes the socket's negotiation.
  private fun sendSocketInput(bytes: ByteArray, isRepeat: Boolean) {
    if (!acceptsInput) return
    if (wire) {
      if (fellBack && bytes.size >= 3) lastRelaySequence = (bytes[1].toInt() and 255) or ((bytes[2].toInt() and 255) shl 8)
      socket?.send(bytes.toByteString())
      return
    }
    // Computers and games that predate wire format 1 get the full state as JSON.
    if (!isRepeat || jsonPacket == null || jsonPacketInput !== bytes) {
      val state = pacer.snapshot
      // Repeats reuse this packet object. Sequence alone would alias after wrap.
      jsonPacketInput = bytes
      seq++
      jsonPacket = JSONObject().put("type", "input").put("seq", seq).put("axes", JSONArray(state.axes.toList())).put("buttons", JSONArray(state.buttons.toList())).apply {
        if ("input-time" in features) put("at", pacer.sentAt)
        val motion = state.motion
        if (motion != null) put("motion", JSONObject(motion.mapValues { JSONArray(it.value.toList()) }))
        jsonMotion = motion != null
      }
    }
    val f = JSONObject(jsonPacket!!.toString())
    if (peerDrain.negotiated && bytes.size >= 3) {
      val common = PeerInputDrain.snapshot(bytes) ?: return
      f.put("axes", JSONArray(common.axes.toList())).put("buttons", JSONArray(common.buttons.toList()))
      f.put("inputEpoch", peerDrain.epoch).put("inputSeq", (bytes[1].toInt() and 255) or ((bytes[2].toInt() and 255) shl 8))
    }
    if (isRepeat && "input-time" !in features) { seq++; f.put("seq", seq) }
    if (fellBack) lastRelaySequence = seq
    send(f)
  }

  private fun samplePing(sample: Double) {
    roundTrip = roundTrip?.let { it * 0.7 + sample * 0.3 } ?: sample
    slowReplies = if (sample >= ConnectionIndicator.SLOW_MS) minOf(2, slowReplies + 1) else 0
  }

  /** The address is on this phone's own network. */
  private fun sameNetwork(p: Pairing): Boolean {
    val host = runCatching { java.net.URI(p.endpoint).host }.getOrNull()?.trim('[', ']') ?: ""
    val parts = host.split('.').mapNotNull { it.toIntOrNull() }
    return host == "localhost" || host == "::1" || host.endsWith(".local") || host.endsWith(".test") ||
      (parts.size == 4 && (parts[0] == 10 || parts[0] == 127 || (parts[0] == 192 && parts[1] == 168) || (parts[0] == 172 && parts[1] in 16..31)))
  }

  private fun updateConnection() {
    updateIndicator()
    if(network != "unknown" && !admissionWaiting && !awaitingView && linkStatus?.code !in setOf("G1", "V3") && slowReplies >= 2 && (roundTrip ?: 0.0) >= ConnectionIndicator.SLOW_MS) coded("N4")
    else if(linkStatus?.code == "N4" && (roundTrip ?: 0.0) < 100) connectedStatus()
    val p = pairing ?: return
    val local = sameNetwork(p)
    val labels = mapOf("local" to "Same Wi-Fi", "developer" to "Game server", "peer" to "Direct", "relay" to if (tier == "premium") "Pro server" else "Via server")
    // On a direct WebRTC link the label says how it was reached.
    val peerLabels = mapOf("lan" to "Same Wi-Fi", "p2p" to "Direct", "turn" to "Nearby server")
    val onPeer = inputOnPeer && peer?.isOpen == true
    val label = if (onPeer) peerLabels[peer?.route ?: "p2p"] ?: "Direct" else labels[route] ?: if (local) "Same Wi-Fi" else "Game server"
    meterRoute = LinkRoute.of(onPeer, peer?.route, route, tier, local)
    val ping = roundTrip?.let { if (it < 1) "<1 ms" else "${it.roundToInt()} ms" } ?: "—"
    val transport = if (onPeer) "WebRTC" else if (p.endpoint.startsWith("wss:")) "Secure WebSocket" else "WebSocket"
    val destination = ReportPrivacy.destination(p.endpoint)
    val details = "$label · $transport · $destination"
    if(routeSummary != details) journal.add("Route: $details.")
    routeSummary = details
    connectionDetails = "${displayPlayerId.uppercase()}\n$details\nRound-trip ping: $ping"
    shownConnection = Triple(displayPlayerId.uppercase(), ShownRoute(label, transport, destination), ping)
    // The route's name in the player's language; the details above stay English (diagnostics).
    onConnection(tr(label) + " · " + ping)
  }

  fun submitEntitlement(proof: String?) {
    val p = pairing ?: return
    if (proof == null || !ready || closed || route != "relay" || !p.endpoint.startsWith("wss:") || proof.toByteArray().size > 12000 || proof == submittedProof) return
    // Proofs go only to trusted relays, over TLS: controller.plus and the relays the directory or the build names.
    val endpoint = runCatching { java.net.URI(p.endpoint) }.getOrNull() ?: return
    val host = endpoint.host ?: return
    if (!relays.trusted("https://" + host + if (endpoint.port < 0) "" else ":${endpoint.port}")) return
    submittedProof = proof
    send(JSONObject().put("type", "entitlement").put("proof", proof))
  }

  private fun send(f: JSONObject, force: Boolean = false) {
    if (closed && !force) return
    socket?.send(f.put("v", 1).toString())
  }

  /** Offers the current controls; the pacer decides whether and when they leave the phone. */
  fun sendInput(force: Boolean = false, at: Double? = null) {
    if (!ready || closed) return
    retryRetiringFence()
    val stamp = at ?: controls.at ?: SystemClock.uptimeMillis().toDouble()
    val sent = pacer.update(controls, stamp)
    if (force && !sent) pacer.flush(stamp)
  }

  fun viewResult(id: String, status: String): Boolean {
    if (!ready || closed || "view-result" !in features || id.length !in 1..64 || status !in setOf("shown", "fallback", "unsupported")) return false
    send(JSONObject().put("type", "view-result").put("id", id).put("status", status))
    return true
  }

  fun reportMotion(tilt: String, receiving: Boolean): Boolean {
    require(tilt in setOf("on", "off", "needs-permission", "denied", "unavailable"))
    cachedMotion = JSONObject().put("tilt", tilt).put("receiving", receiving)
    return replayMotion()
  }

  private fun replayMotion(): Boolean {
    val motion = cachedMotion ?: return false
    if (!ready || closed || "motion-state" !in features || motion.toString() == sentMotion) return false
    send(JSONObject().put("type", "status").put("motion", motion))
    sentMotion = motion.toString()
    return true
  }

  fun changeName(value: String) {
    name = value.trim().take(24).ifEmpty { "Player" }
    if (ready && !closed) { generation++; socket?.cancel(); socket = null; open() }
  }

  /** The phone's network changed: kept for the next hello, and told to servers that understand it. */
  fun networkChanged(kind: String) {
    if (kind == network) return
    directUpgrade.networkChanged(now())
    if (kind != "unknown") expeditePeer(now())
    network = kind
    journal.add("Network changed to ${mapOf("wifi" to "Wi-Fi", "cellular" to "mobile data", "ethernet" to "Ethernet", "other" to "other", "unknown" to "none or unknown")[kind] ?: "unknown"}.")
    if (!closed && !suspended) {
      if(kind == "unknown") { awaitingView = true; neutral(); coded("N1") }
      else if(!ready) {
        // Resume immediately after a handover instead of waiting for an old retry deadline.
        generation++; socket?.cancel(); socket = null; reconnect()
      } else connectedStatus()
    }
    // Only to servers that said they understand it (older desktop apps would refuse the frame).
    if (ready && statusFrames && !closed) send(JSONObject().put("type", "status").put("network", kind))
  }

  fun event(name: String, payload: Any = JSONObject()) {
    // Protocol responses may precede the next private view. In particular, the host can need
    // controller-mode after a welcome before it knows which controller view to send.
    if (!ready || surfaceSuspended && name !in setOf("unpair", "feedback-result", "controller-mode") && !isSurfaceRelease(payload)) return
    if(isComputer && name=="controller-mode")return
    val frame=JSONObject().put("type","event").put("event",name).put("payload",payload)
    if(isComputer&&desktopEvents.interval>0&&name in setOf("trackpad-key","type-text","deck-key")){
      if(!desktopEvents.offer(frame,now()){send(it)})coded("V2")
      if(desktopEvents.pending){handler.removeCallbacks(desktopFlush);handler.postDelayed(desktopFlush,desktopEvents.delay(now()))}
      return
    }
    send(frame)
  }

  fun neutral() {
    controls = Controls()
    sendInput(force = true)
  }

  fun suspend() {
    if (closed) return
    leaveConnection(ConnectionState.SUSPENDED, finalNeutral = true)
    coded("N7")
    updateIndicator(ConnectionIndicator.State.OFF)
  }

  fun resumeConnection() {
    if (!closed && suspended) {
      suspended = false
      reconnect()
    }
  }

  fun close(forgetSeat: Boolean = false) {
    welcomed = false
    if(!closed) journal.add("Disconnected by the player.")
    // Leave explicitly, so a later scan starts a new seat rather than resuming this one.
    if (forgetSeat) store.write(cacheKey, null)
    consent.reset()
    leaveConnection(ConnectionState.STOPPED, finalNeutral = true)
    resume = null
    hostAvailable = null
    pairingCode = ""
    notice = null
    desktopProblem = null
    computerOs = null
    showStatus(null)
    onDiagnostic(null)
    routeSummary = "Not connected"
    connectionDetails = "Not connected."
    shownConnection = null
    targetVersion = "Not supplied"
    targetName = null
    updateIndicator(ConnectionIndicator.State.OFF)
  }
}
