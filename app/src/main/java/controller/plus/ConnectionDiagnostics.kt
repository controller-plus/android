package controller.plus

import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A coded connection notice. [text] is English: the connection journal, problem reports and the
 * app's own checks read it. The player reads [shown], made from the same English [template] and
 * [args] in the app's language; a computer's or game's own words ([template] null) are shown as
 * they came.
 */
data class AppStatus(val code: String, val text: String, val level: String = "warning", val fromHost: Boolean = false,
  val template: String? = null, val args: List<Any> = emptyList()) {
  val line get() = "$code · $text"
  val shown: String get() = if (template == null) text else tr(template, *args.toTypedArray())
  val shownLine get() = "$code · $shown"
  /** [shown] is a computer's or game's own words ([template] null): drawn as sent, in English
   *  capitals and letter forms (no Turkish İ in them). */
  val fromGame get() = template == null
  /** [shown] in parts, for a place that draws it in capitals or marks its letter forms: the app's
   *  words with their values, except a computer's name, which goes in as an [L10n.Name] and
   *  follows the name rule; or a computer's or game's own words as sent. */
  val shownParts: List<L10n.Part> get() =
    if (template == null) listOf(L10n.Part(text, false)) else L10n.formatParts(template, args.toTypedArray(), valuesOwn = true)
  /** [shownLine] in parts, as [shownParts]. */
  val shownLineParts: List<L10n.Part> get() = listOf(L10n.Part("$code · ", true)) + shownParts
  /** The same notice with its English template changed (and values added): text and translation
   *  change together. Words a computer sent are edited as they are. */
  fun rewritten(edit: (String) -> String, extra: List<Any> = emptyList()): AppStatus =
    if (template == null) copy(text = edit(text)) else app(code, edit(template), level, args + extra)
  /** Keeps only the values the template still names (after part of it was cut away). */
  fun trimmedTo(next: String): AppStatus = if (template == null) copy(text = next) else
    app(code, next, level, args.take((L10n.placeholders(next).maxOfOrNull { it.toInt() } ?: -1) + 1))
  companion object {
    /** A notice in the app's own words: [template] with {0}, {1}… for [args]. */
    fun app(code: String, template: String, level: String = "warning", args: List<Any> = emptyList()) =
      AppStatus(code, english(template, args), level, false, template, args)
    private val slot = Regex("\\{(\\d+)\\}")
    /** The template filled in English, whatever language the app shows. */
    fun english(template: String, args: List<Any>) = slot.replace(template) { m ->
      args.getOrNull(m.groupValues[1].toInt())?.let { (it as? Phrase)?.english ?: (it as? L10n.Part)?.text ?: it.toString() } ?: m.value
    }
  }
}

/** One of the app's own phrases used as a value in a notice (a connection step): English in the
 *  notice's text, the player's language where it is shown. */
data class Phrase(val english: String) { override fun toString() = tr(english) }

/** Shared codes keep their meaning even when a server uses older protocol error names. */
object StatusCatalog {
  /** [mainKey] names the Remote's main key as it is drawn: A, or Cross. [computerOs] picks D1's steps (a Mac's by default). */
  fun of(code: String, attempt: Int = 1, step: String = "trying the game server", ping: Int? = null, mainKey: String = "A", computerOs: String = "macOS"): AppStatus {
    var args: List<Any> = emptyList()
    val text = when (code) {
      "S1" -> "The camera is off for Controller+. Open Settings to allow it, or press ENTER CODE."
      "S2" -> if (Newcomer.here) Newcomer.OTHER_CODE else "That QR code is not a Controller+ code. Scan the code on the game or computer screen."
      "S3" -> "This code has expired. Scan the code that is on the screen now."
      "S4" -> "The camera could not open. Close other camera apps, or press ENTER CODE."
      "J1" -> "Waiting for your computer to let you in. Click Let in next to this phone on the computer."
      "J2" -> "The computer or game removed this phone. Scan its code to join again."
      "J3" -> "The computer forgot this phone. Scan its code to play on it again."
      "J4" -> "The game or Controller+ on the computer closed. Open it again and scan its new code."
      "J5" -> "This game is full. Ask the person running the game to remove a phone, or try again later."
      "J6" -> "This controller opened on another screen of this phone. Continue there, or scan the current code to return here."
      "J7" -> "The computer did not let this phone in. Ask the person at the computer, then scan its code to try again."
      "L1" -> "Local Network access is off for Controller+. Allow Local Network access in your phone's settings."
      "L2" -> "Could not reach your computer on this Wi-Fi. Join the same Wi-Fi and allow Controller+ through the computer's firewall. Check that your VPN allows local connections."
      "L3" -> "Your computer has a new identity. Scan its current code to trust it again."
      "L5" -> "The computer's secure connection could not be verified. Check the date on both devices, then scan the computer's current code."
      "L4" -> "Connected through the server. Trying a direct connection to the computer. Trackpad and Keyboard need the local connection."
      "N1" -> "This phone is offline. Check Wi-Fi or mobile data."
      "N2" -> "Cannot reach the game server. Check your connection and keep the game open. Try again in a minute. A VPN may block the connection."
      "N3" -> { args = listOf(attempt, Phrase(step)); "Reconnecting · attempt {0} · {1}. Keep the computer awake. Check Wi-Fi and any VPN." }
      "N4" -> if (ping != null) { args = listOf(ping); "Slow connection: ping {0} ms. Move closer to the router, or use Wi-Fi." } else "Slow connection. Waiting for a reply. Move closer to the router, or use Wi-Fi."
      "N5" -> "Your computer is not online. Open Controller+ on it and keep the computer awake. This phone will reconnect."
      "N6" -> { args = listOf(attempt, Phrase(step)); "Connecting · attempt {0} · {1}. Keep the game or Controller+ open on the computer." }
      "N7" -> "Controller+ paused in the background. Return to the app to reconnect. If Android closes it, check the app's battery settings."
      "R1" -> "The computer's link to the server is ready. You can join from your phone."
      "R2" -> "The computer is connecting to the server. Keep Controller+ open while it connects."
      "R3" -> "The computer is reconnecting to the server. Check the computer's internet connection."
      "R4" -> "The computer cannot reach the server. Check its internet connection and try again."
      "R5" -> "The computer's server link is off. Turn it on in Controller+ on the computer."
      // What happened, then on its own line the one thing to do (the same words on iPhone).
      "D6" -> "Deck, trackpad and keyboard need a direct connection.\nUse the Controller+ app on the same Wi-Fi as the computer. Open Connection details if you are already on that Wi-Fi."
      "D1" -> if (computerOs == "macOS") "Your computer cannot press keys yet.\nOn the computer, allow Controller+ in System Settings › Privacy & Security › Accessibility." else "Your computer cannot press keys yet.\nOn the computer, allow Controller+ to press keys, then reopen it."
      "D2" -> "Your computer cannot make a gamepad, so gamepad buttons do nothing.\nChoose keys for them in Controller+ on the computer."
      "D3" -> "Your computer cannot press keys right now.\nQuit and reopen Controller+ on the computer."
      "D4" -> "The computer's local connection is blocked or busy. Quit other copies of Controller+ or allow it through the firewall."
      "D5" -> "Waiting for your computer to allow the mouse and keyboard.\nClick Allow next to this phone on the computer."
      "V1" -> "Update Controller+ to play this.\nInstall the latest Controller+ app on this phone."
      "V2" -> "Update Controller+ on your computer to use this. Get it at controller.plus/downloads."
      "V3" -> "This app cannot show the requested controller. Update Controller+. If it still happens, ask the game maker for a supported controller."
      "C1" -> "The game could not accept this controller request. Check the computer or game, then try again."
      "M1" -> "Motion needs your permission. Allow motion access, or drag to aim and use the big button."
      "M2" -> "Motion permission was not granted. Allow motion in settings, or drag to aim and use the big button."
      "M3" -> { args = listOf(if (FaceShape.entries.any { it.title == mainKey }) Phrase(mainKey) else mainKey); "Motion sensors are not available. Use {0} and drag the aim glass, or turn Stick on in Settings." }
      "M4" -> "Motion stopped. Tap MOTION to retry. If you enabled Sensors off in Android's Quick Settings, turn that tile off, return here and retry. Drag the LCD to aim."
      "M5" -> "Motion is off. Tap MOTION to turn on, or drag the LCD to aim."
      "G1" -> "Waiting for the game's controller. Keep the game open. If nothing appears, scan its current code again."
      "G2" -> "The game is not responding. Waiting for it to return. You can disconnect to leave."
      else -> "The connection could not continue. Open Connection details, then scan the current code to try again."
    }
    return AppStatus.app(code, text, if (code in setOf("J1","J6","L4","N6","N7","M5","D2","D5","D6")) "info" else "warning", args)
  }
  /** The shared code for a computer's own reason this phone's input does not reach it (its row's `inputProblem.code`). */
  fun desktopCode(problem: String?): String? = when (problem) {
    "helper" -> "D3"
    "accessibility", "system" -> "D1"
    "direct" -> "D6"
    "layout-approval", "system-approval" -> "D5"
    "gamepad" -> "D2"
    "old-app" -> "V1"
    else -> null
  }
  /** That reason as the phone's own coded notice. Only a Mac reports `accessibility`. */
  fun desktop(problem: String?, computerOs: String?): AppStatus? =
    desktopCode(problem)?.let { of(it, computerOs = if (problem == "accessibility") "macOS" else computerOs.orEmpty()) }
  fun forComputer(value: AppStatus): AppStatus {
    if (value.fromHost) return value
    val text=when(value.code) {
      "N2" -> "Cannot reach the computer. Keep Controller+ open on it and check the connection."
      "G1" -> "Connected. Waiting for the computer's controller. Keep Controller+ open on the computer."
      "G2" -> "The computer is not responding. Waiting for it to return. You can disconnect to leave."
      "J5" -> "All controller slots on this computer are in use. Remove a phone on the computer, or try again later."
      "C1" -> "The computer could not accept this controller request. Check Controller+ on the computer, then try again."
      "V3" -> "This app cannot show the computer's controller. Update Controller+ on this phone and the computer."
      else -> return value
    }
    return AppStatus.app(value.code, text, value.level)
  }
  fun refusal(error: String, message: String?): AppStatus {
    val code=server(error)
    val text=message?.trim()
    return if(code !in setOf("V1","J1") && !text.isNullOrEmpty() && text.length<=512 && text.none { Character.isISOControl(it) || Character.getType(it)==Character.FORMAT.toInt() })
      AppStatus(code,text,fromHost=true) else of(code)
  }
  fun server(error: String): String = when (error) {
    "invalid_qr" -> "S2"
    "unauthorized", "invalid_token", "invalid_resume", "token_rejected" -> "S3"
    "pending", "approval_required", "waiting_approval" -> "J1"
    "kicked", "removed" -> "J2"
    "pairing_revoked", "unpaired" -> "J3"
    "room_expired", "room_closed", "host_left", "closed" -> "J4"
    "room_full" -> "J5"
    "resumed_elsewhere", "seat_moved", "moved" -> "J6"
    "approval_refused", "refused", "denied" -> "J7"
    "computer_offline", "computer_not_found" -> "N5"
    "secure_phone_required" -> "D6"
    "app_update_required", "invalid_hello", "version_unsupported", "version_mismatch" -> "V1"
    else -> "C1"
  }
  fun close(code: Int, reason: String = "") = when (code) {
    4001, 4005 -> "J6"
    4003 -> if(reason == "Removed") "J2" else "S3"
    4004 -> "J4"
    1009 -> "V1"
    else -> null
  }
  fun notice(value: JSONObject?): AppStatus? {
    val code = value?.opt("code") as? String ?: return null
    val text = value.opt("text") as? String ?: return null
    val level = value.opt("level") as? String ?: return null
    if (!code.matches(ReportPrivacy.statusCode) || text.isBlank() || text.length > 160 ||
      text.any { Character.isISOControl(it) } || level !in setOf("info","warning","error")) return null
    return AppStatus(code, text, level)
  }

  /** Short, complete readouts for the controller's small glass. Details keep the full advice.
   *  The Remote keeps CENTER; its VIEW key is DISCONNECT while the game is gone, where the other
   *  controllers use SELECT, so its glass ([remote]) names DISCONNECT as theirs do. */
  fun lcd(status: AppStatus, remote: Boolean = false): String = status.code + " · " + if(keepsItsWords(status)) status.shown else when (status.code) {
    // The iPhone app's words: the phone waits for the game to come back ("Waiting for the game"
    // said less, and both apps now say the same).
    "G2" -> tr("Game not responding.") + "\n" + tr("Waiting for it to return.") + (if (remote) "\n" + tr("DISCONNECT leaves the room.") else "")
    "G1" -> tr("Waiting for the game's controller.\nKeep the game open.")
    "J1" -> status.shown
    "J5" -> tr("This game is full.\nAsk the person running the game to remove a phone, or try again later.")
    "N1" -> tr("Phone offline.\nCheck Wi-Fi or mobile data.")
    "N3", "N6" -> status.shown
    else -> status.shown
  }
  private fun keepsItsWords(status: AppStatus) = status.fromHost || status.text.contains("computer's controller") ||
    status.text.startsWith("The computer is not responding") || status.text.startsWith("All controller slots")
  /** Whether [lcd] shows a computer's or game's own words (English capitals) rather than the app's
   *  short readout for its code. */
  fun lcdFromGame(status: AppStatus): Boolean = status.fromGame && (keepsItsWords(status) || status.code !in setOf("G1", "G2", "J5", "N1"))
  /** [lcd]'s words after the code, in parts for drawing in capitals ([L10n.upper]): a computer's or
   *  game's own words as sent ([lcdFromGame]), or the app's, with a computer's name in them by the
   *  name rule ([AppStatus.shownParts]). */
  fun lcdParts(status: AppStatus, remote: Boolean = false): List<L10n.Part> {
    val words = lcd(status, remote).substringAfter(" · ")
    return when {
      lcdFromGame(status) -> listOf(L10n.Part(words, false))
      words == status.shown -> status.shownParts
      else -> listOf(L10n.Part(words, true))
    }
  }

  fun approval(code: String?): AppStatus = code?.takeIf { it.matches(Regex("[A-Za-z0-9 -]{1,16}")) }
    ?.let { AppStatus.app("J1", "Waiting for approval.\nCode: {0}\nClick Let in on the computer.", "info", listOf(it)) }
    ?: AppStatus.app("J1", "Waiting for approval.\nClick Let in on the computer.", "info")
}

/** Diagnostics accept authored descriptions, never protocol frames, pairing URLs or exception text. */
class ConnectionJournal(private val clock: () -> Long = System::currentTimeMillis) {
  data class Entry(val time: Long, val code: String?, val text: String)
  private val entries = ArrayDeque<Entry>()
  private val playerNames = linkedSetOf<String>()
  @Synchronized fun hidePlayerNames(names: List<String>) {
    names.filter { it.isNotBlank() }.take(64).forEach { playerNames.add(ReportPrivacy.clean(it).take(80)) }
    while(playerNames.size>128)playerNames.remove(playerNames.first())
  }
  @Synchronized fun hideNamesIn(value:String):String {
    var text=value
    playerNames.sortedByDescending { it.length }.forEach { name -> if(name.isNotBlank())text=text.replace(name,"[player name removed]",ignoreCase=true) }
    return text
  }
  @Synchronized fun add(text: String, code: String? = null) {
    val clean = ReportPrivacy.clean(text).take(500)
    if (entries.lastOrNull()?.let { it.code == code && it.text == clean } == true) return
    entries.addLast(Entry(clock(), code?.takeIf { it.matches(ReportPrivacy.statusCode) }, clean))
    while (entries.size > 100) entries.removeFirst()
  }
  @Synchronized fun snapshot(): List<Entry> = entries.map { it.copy(text=hideNamesIn(it.text)) }
  fun text(): String {
    val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US)
    return snapshot().joinToString("\n") { "${format.format(Date(it.time))} ${it.code?.let { c -> "[$c] " } ?: ""}${it.text}" }
  }
}

object ReportPrivacy {
  // Every status line is cleaned, so the patterns are built once.
  private val link = Regex("(?i)(?:(?:https?|wss?)://|www\\.)[^\\s<>]+")
  private val named = Regex("(?i)\\b(?:token|secret|proof|nonce|resume|pairing(?:[- _]?(?:key|id))?|install[- _]?id|authorization|fingerprint|pin|join[- _]?link|room(?:[- _]?(?:token|id))?)\\s*[:=]\\s*[^\\s,;]+")
  private val key = Regex("[A-Za-z0-9_+/=-]{20,}")
  private val ipv4 = Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b")
  private val ipv6 = Regex("(?i)(?<![\\w:])(?:[a-f0-9]{0,4}:){2,}[a-f0-9:]+(?:%[\\w]+)?")
  internal val statusCode = Regex("[A-Z][0-9]{1,2}")
  /** Only private/local addresses may be recorded. Never include a path, query or fragment. */
  fun localHost(host: String?): String? {
    val h = host?.lowercase()?.trim('[',']') ?: return null
    val labels = h.split('.')
    val parts = labels.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
    return h.takeIf { h == "localhost" || h == "::1" || h.endsWith(".local") || h.endsWith(".test") ||
      h.startsWith("fe80:") || h.startsWith("fc") && h.contains(':') || h.startsWith("fd") && h.contains(':') ||
      labels.size == 4 && parts.size == 4 && (parts[0] == 10 || parts[0] == 127 || parts[0] == 192 && parts[1] == 168 || parts[0] == 172 && parts[1] in 16..31) }
  }
  fun destination(endpoint: String) = runCatching { URI(endpoint) }.getOrNull()?.let { u ->
    localHost(u.host)?.let { "$it${if(u.port > 0) ":${u.port}" else ""}" }
  } ?: "remote service"
  fun clean(value: String): String {
    var text = value.replace(link, "[link removed]")
    text = text.replace(named, "[private value removed]")
    text = text.replace(key, "[private value removed]")
    text = text.replace(ipv4) { localHost(it.value) ?: "[public address removed]" }
    text = text.replace(ipv6) { localHost(it.value) ?: "[public address removed]" }
    return text.filter { it == '\n' || it == '\t' || !Character.isISOControl(it) && Character.getType(it) != Character.FORMAT.toInt() }
  }
}

data class ProblemContext(val app: String, val os: String, val device: String, val network: String,
  val target: String, val targetVersion: String, val route: String, val player: String, val mode: String)

object ProblemReport {
  const val EMAIL = "hello@controller.plus"
  fun subject(code: String?) = "Controller+ Android problem${code?.takeIf { it.matches(ReportPrivacy.statusCode) }?.let { " · $it" } ?: ""}"
  /** Where the person's answers end and the details for support begin. */
  const val DETAILS = "--- Details below can be edited or deleted ---"
  /** The report as the mail carries it: [parts], joined. */
  fun body(c: ProblemContext, status: AppStatus?, journal: ConnectionJournal): String = parts(c, status, journal).joinToString("") { it.text }
  /**
   * The report by parts, for the page that shows it. The questions are for the person writing, in
   * the app's language, with the same words as on iPhone; the details below [DETAILS] are
   * diagnostics for support and stay English, without player names, and with the computer's name
   * in them by the name rule ([L10n.englishWithNames]).
   */
  fun parts(c: ProblemContext, status: AppStatus?, journal: ConnectionJournal): List<L10n.Part> =
    listOf(L10n.Part(questions(), true)) + L10n.englishWithNames(details(c, status, journal), listOf(journal.hideNamesIn(ReportPrivacy.clean(c.target))))
  private fun questions() = tr("What happened?") + "\n\n" + tr("What did you expect?") + "\n\n" + tr("Steps to reproduce:") + "\n1.\n\n" +
    tr("Please attach screenshots or a screen recording if you can.") + "\n\n"
  /** Whether [text], the report as edited, says something: above [DETAILS] are neither the bare questions nor nothing. */
  fun written(text: String): Boolean {
    fun letters(value: String) = value.filterNot { it.isWhitespace() }
    val answers = letters(text.substringBefore(DETAILS))
    return answers.isNotEmpty() && answers != letters(questions())
  }
  private fun details(c: ProblemContext, status: AppStatus?, journal: ConnectionJournal): String = """
$DETAILS
App: ${ReportPrivacy.clean(c.app)}
Platform: Android ${ReportPrivacy.clean(c.os)}
Device: ${ReportPrivacy.clean(c.device)}
Network: ${mapOf("wifi" to "Wi-Fi", "cellular" to "Mobile data", "ethernet" to "Ethernet", "other" to "Other", "unknown" to "None or unknown")[c.network] ?: "None or unknown"}
Connected to: ${ReportPrivacy.clean(c.target)}
Computer or game version: ${ReportPrivacy.clean(c.targetVersion)}
Route: ${ReportPrivacy.clean(c.route)}
Player: ${c.player.takeIf { it.matches(Regex("[0-9]{1,2}")) } ?: "Not assigned"}
Mode: ${ReportPrivacy.clean(c.mode)}
Status: ${status?.let { ReportPrivacy.clean(if(it.code=="J1")StatusCatalog.of("J1").line else it.line) } ?: "Ready"}

Connection details (last ${journal.snapshot().size} steps):
${journal.text()}
""".trimIndent().let(journal::hideNamesIn)
}
