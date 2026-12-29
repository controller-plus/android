package controller.plus

import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The short code a computer shows under its QR. Typed on the phone (ENTER CODE), it is looked up at
 * controller.plus, which answers with that computer's current join link: the same link its QR
 * carries. The link then goes exactly where a scanned QR code's link goes.
 */
internal object JoinCode {
  /**
   * The 29 a code is made of: no 0/O, no 1/I/L, and no S or Z, which the LCD's pixel font draws
   * like 5 and 2 (lead, 12 Nov 2026). A typed S counts as 5 and a typed Z as 2.
   */
  const val ALPHABET = "ABCDEFGHJKMNPQRTUVWXY23456789"
  /** Every capital and digit outside the alphabet: dimmed and disabled on the code's keyboard. */
  const val DIMMED = "01ILOSZ"
  const val LENGTH = 6
  const val ORIGIN = "https://controller.plus"
  /** The whole lookup, connecting included, gives up after this long. */
  const val TIMEOUT_MS = 5_000L

  /** What a typed code is made of, for Usage data about codes that were not found. */
  fun shape(code: String) = if (code.all(Char::isDigit)) "digits" else if (code.all(Char::isLetter)) "letters" else "mixed"

  /** controller.plus. Debug builds' tests and captures may point it at a stub on this phone or its computer ([testOrigin]). */
  @Volatile var origin = ORIGIN

  /**
   * What typing [raw] leaves in the cells: capital letters and digits, at most six. S becomes 5 and
   * Z becomes 2; spaces, dashes and everything else are dropped. 0, 1, I, L and O stay (a hardware
   * keyboard can type them) so the person sees what they typed; JOIN then says CODE NOT FOUND
   * without asking ([valid]).
   */
  fun normalize(raw: CharSequence): String {
    val out = StringBuilder(LENGTH)
    for (ch in raw) {
      if (out.length == LENGTH) break
      val c = when (val up = ch.uppercaseChar()) { 'S' -> '5'; 'Z' -> '2'; else -> up }
      if (c in 'A'..'Z' || c in '0'..'9') out.append(c)
    }
    return out.toString()
  }

  fun valid(code: String) = code.length == LENGTH && code.all { it in ALPHABET }

  /** <origin>/api/join-codes/<CODE>, or null for anything that cannot be a code. */
  fun endpoint(code: String, origin: String = this.origin): String? = if (valid(code)) origin.trimEnd('/') + "/api/join-codes/" + code else null

  /**
   * A debug build's stub origin, taken only for a plain http(s) address on this phone or, from the
   * emulator, its computer (10.0.2.2). Anything else is ignored: release builds never call this.
   */
  fun testOrigin(raw: String?): String? {
    val u = runCatching { URI(raw ?: return null) }.getOrNull() ?: return null
    if (u.scheme !in listOf("http", "https") || u.host !in listOf("127.0.0.1", "localhost", "10.0.2.2") || u.userInfo != null) return null
    if (!u.path.isNullOrEmpty() && u.path != "/" || u.query != null || u.fragment != null) return null
    return "${u.scheme}://${u.host}" + if (u.port > 0) ":${u.port}" else ""
  }

  sealed class Outcome {
    /** The computer's join link, exactly as controller.plus sent it. */
    data class Found(val link: String) : Outcome()
    /** Not found or expired: controller.plus never says which. */
    object NotFound : Outcome()
    /** Too many lookups from this address. */
    object Limited : Outcome()
    /** No answer: no connection, or none within five seconds. */
    object Offline : Outcome()
    /** An answer this phone cannot use (a server error, a broken reply). */
    object Unavailable : Outcome()
  }

  /** What controller.plus's answer means: 200 {"link"}, 404 or 429. No answer at all ([status] null) is offline. */
  fun outcome(status: Int?, body: String?): Outcome = when (status) {
    null -> Outcome.Offline
    200 -> link(body)?.let { Outcome.Found(it) } ?: Outcome.Unavailable
    400, 404, 410 -> Outcome.NotFound
    429 -> Outcome.Limited
    else -> Outcome.Unavailable
  }

  private fun link(body: String?): String? = try {
    (JSONObject(body ?: "").opt("link") as? String)?.takeIf { it.isNotEmpty() && it.length < 4096 }
  } catch (_: Exception) { null }

  /** The name a join link gives itself, if any (games may name themselves; computers do not), as short plain text. */
  fun name(link: String): String? {
    val fragment = link.substringAfter('#', "")
    for (pair in fragment.split('&')) {
      val key = pair.substringBefore('=')
      if (key != "name" && key != "title") continue
      val value = runCatching { URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrNull() ?: continue
      return Plain.text(value, "", 32).ifEmpty { null } ?: continue
    }
    return null
  }

  /** The LCD's words. The first four are the owner's contract, word for word. */
  object Message {
    const val PROMPT = "TYPE THE CODE UNDER THE QR"
    const val NOT_FOUND = "CODE NOT FOUND. CHECK IT ON YOUR COMPUTER."
    const val LIMITED = "TOO MANY TRIES. WAIT A MINUTE."
    const val OFFLINE = "NO INTERNET. SCAN THE QR INSTEAD."
    const val CHECKING = "CHECKING THE CODE…"
    const val UNAVAILABLE = "CAN'T CHECK THE CODE RIGHT NOW. SCAN THE QR INSTEAD."
    fun joining(name: String?) = if (name.isNullOrEmpty()) "COMPUTER FOUND. JOINING…" else "JOINING ${name.uppercase(Locale.ROOT)}…"
    /** [message] (one of the above, the English the code checks) as the player reads it; [name]
     *  is the computer a found code joins, in capitals by the name rule ([L10n.nameCapitals]). */
    fun shown(message: String, name: String?): String = when (message) {
      PROMPT -> if (Newcomer.here) L10n.upper(Newcomer.type()) else tr("TYPE THE CODE UNDER THE QR")
      NOT_FOUND -> if (Newcomer.here) L10n.upper(Newcomer.notFound()) else tr("CODE NOT FOUND. CHECK IT ON YOUR COMPUTER.")
      LIMITED -> tr("TOO MANY TRIES. WAIT A MINUTE.")
      OFFLINE -> tr("NO INTERNET. SCAN THE QR INSTEAD.")
      CHECKING -> tr("CHECKING THE CODE…")
      UNAVAILABLE -> tr("CAN'T CHECK THE CODE RIGHT NOW. SCAN THE QR INSTEAD.")
      joining(name) -> if (name.isNullOrEmpty()) tr("COMPUTER FOUND. JOINING…") else tr("JOINING {0}…", L10n.nameCapitals(name))
      else -> message
    }
  }
}

/**
 * Asks controller.plus for the join link behind a code: GET <origin>/api/join-codes/<CODE>, five
 * seconds at most for the whole call. Nothing is cached, and nothing here logs the code or the link.
 */
internal class JoinCodeLookup(
  private val origin: () -> String = { JoinCode.origin },
  private val client: OkHttpClient = shared,
  /** Hands an answer to the main thread (tests run it at once). */
  private val deliver: ((() -> Unit) -> Unit)? = null,
) {
  companion object {
    val shared: OkHttpClient by lazy {
      OkHttpClient.Builder()
        .callTimeout(JoinCode.TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .connectTimeout(JoinCode.TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .cache(null)
        .build()
    }
    /** Longer answers are not a join link. */
    private const val MAX_BODY = 8192L
  }

  /** Starts a lookup. [done] gets its outcome once, on the main thread, unless the returned cancel runs first. */
  fun ask(code: String, done: (JoinCode.Outcome) -> Unit): () -> Unit {
    val live = AtomicBoolean(true)
    val post = deliver ?: run { val main = Handler(Looper.getMainLooper()); { work: () -> Unit -> main.post { work() }; Unit } }
    fun finish(outcome: JoinCode.Outcome) = post { if (live.getAndSet(false)) done(outcome) }
    val url = JoinCode.endpoint(code, origin())
    if (url == null) { finish(JoinCode.Outcome.NotFound); return { live.set(false) } }
    val call = client.newCall(Request.Builder().url(url).header("Accept", "application/json").header("Cache-Control", "no-store").build())
    call.enqueue(object : Callback {
      override fun onFailure(call: Call, e: IOException) = finish(JoinCode.Outcome.Offline)
      override fun onResponse(call: Call, response: Response) {
        // A body cut off mid-way (the connection dropped, or the five seconds ran out) is no answer.
        val outcome = try {
          response.use { JoinCode.outcome(it.code, if (it.code == 200) it.peekBody(MAX_BODY).string() else null) }
        } catch (_: IOException) { JoinCode.Outcome.Offline }
        finish(outcome)
      }
    })
    return { live.set(false); call.cancel() }
  }
}

/**
 * ENTER CODE's state: the code in the cells, the LCD's words and whether JOIN is lit. JOIN asks
 * [lookup]; a found link that a scanned QR code would also pass ([accepts]: Pairing.parse in the
 * app) goes to [onFound] exactly as controller.plus sent it. Usage data: join_code with ok, miss or
 * limited, never the code.
 */
internal class JoinCodeEntry(
  private val lookup: (String, (JoinCode.Outcome) -> Unit) -> () -> Unit,
  private val accepts: (String) -> Boolean,
  private val track: (String, Map<String, Any>) -> Unit,
) {
  enum class Phase { TYPING, CHECKING, FAILED, FOUND }
  var code = ""; private set
  var message = JoinCode.Message.PROMPT; private set
  /** The computer a found code joins (its name from the link), for the words shown. */
  private var joining: String? = null
  /** [message] in the player's language. */
  val shownMessage get() = JoinCode.Message.shown(message, joining)
  var phase = Phase.TYPING; private set
  /** The last answer that was not a join (the LCD shows its message), for feedback. */
  var failure: JoinCode.Outcome? = null; private set
  /** After every change of the code, the LCD's words or JOIN. */
  var onChange: () -> Unit = {}
  /** A lookup that did not find a computer: the panel buzzes and shakes. */
  var onFailed: (JoinCode.Outcome) -> Unit = {}
  /** The found join link, exactly as controller.plus sent it. */
  var onFound: (String) -> Unit = {}
  private var cancel: (() -> Unit)? = null
  private var attempt = 0

  /** The cells take typing (not while a code is checked, nor once one was found). */
  val accepting get() = phase == Phase.TYPING || phase == Phase.FAILED
  /** JOIN is lit: six characters are in and nothing is being checked. */
  val canJoin get() = accepting && code.length == JoinCode.LENGTH

  /** The cells now hold what [typed] normalises to. A changed code is a new attempt: the LCD asks for it again. */
  fun edit(typed: CharSequence) {
    if (!accepting) return
    val next = JoinCode.normalize(typed)
    if (next == code) return
    code = next
    if (phase == Phase.FAILED) { phase = Phase.TYPING; message = JoinCode.Message.PROMPT; failure = null }
    onChange()
  }

  /** JOIN. Returns false when it is not lit. A code outside the alphabet (0, 1, I, L or O) is never sent: CODE NOT FOUND at once. */
  fun submit(): Boolean {
    if (!canJoin) return false
    if (!JoinCode.valid(code)) { finish(JoinCode.Outcome.NotFound); return true }
    phase = Phase.CHECKING
    message = JoinCode.Message.CHECKING
    failure = null
    val ticket = ++attempt
    onChange()
    val stop = lookup(code) { outcome -> if (ticket == attempt && phase == Phase.CHECKING) { cancel = null; finish(outcome) } }
    if (ticket == attempt && phase == Phase.CHECKING) cancel = stop
    return true
  }

  private fun finish(outcome: JoinCode.Outcome) {
    when (outcome) {
      is JoinCode.Outcome.Found -> {
        // The same check a scanned QR code gets before anything else happens with it.
        if (!accepts(outcome.link)) return fail(outcome, JoinCode.Message.UNAVAILABLE)
        track("join_code", mapOf("result" to "ok"))
        phase = Phase.FOUND
        joining = JoinCode.name(outcome.link)
        message = JoinCode.Message.joining(joining)
        onChange()
        onFound(outcome.link)
      }
      // What a wrong code looks like (never the code): another product's number, or a mistyped code.
      JoinCode.Outcome.NotFound -> { track("join_code", mapOf("result" to "miss", "len" to code.length, "shape" to JoinCode.shape(code))); fail(outcome, JoinCode.Message.NOT_FOUND) }
      JoinCode.Outcome.Limited -> { track("join_code", mapOf("result" to "limited")); fail(outcome, JoinCode.Message.LIMITED) }
      JoinCode.Outcome.Offline -> fail(outcome, JoinCode.Message.OFFLINE)
      JoinCode.Outcome.Unavailable -> fail(outcome, JoinCode.Message.UNAVAILABLE)
    }
  }

  private fun fail(outcome: JoinCode.Outcome, words: String) {
    phase = Phase.FAILED
    message = words
    failure = outcome
    onChange()
    onFailed(outcome)
  }

  /** BACK or the panel closing: a lookup still on its way is dropped and never reports. */
  fun close() {
    attempt++
    cancel?.invoke()
    cancel = null
    if (phase == Phase.CHECKING) { phase = Phase.TYPING; message = JoinCode.Message.PROMPT }
  }
}
