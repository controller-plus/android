package controller.plus

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** This app's version, sent in the hello so a game can require a newer Controller+. */
object AppVersion {
  val name: String get() = BuildConfig.VERSION_NAME
  val code: Int get() = BuildConfig.VERSION_CODE
  private val pattern = Regex("^\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}$")
  fun valid(v: String?) = v != null && pattern.matches(v)
  /** The hello's `app` field. */
  fun hello(): JSONObject = JSONObject().put("platform", "android").put("version", name)
}

/** Text from a server or a link, shown or stored as plain, short text. */
/**
 * Where usage data may go, from the build options (docs/usage-data-builds.md). Nothing is
 * recorded, stored or sent without an endpoint: a self-built copy has none unless its builder
 * names one with -PanalyticsUrl=<url>. [official] is non-empty only in a first party release
 * (-PfirstPartyBuild=true). An explicit -PanalyticsUrl= (empty) wins over it and turns sending off.
 * Settings > Usage data still decides at run time for every build.
 */
object UsageBuild {
  fun endpoint(optionSet: Boolean, option: String, official: String): String? {
    val chosen = if (optionSet) option.trim() else official.trim()
    if (chosen.isEmpty()) return null
    val uri = runCatching { java.net.URI(chosen) }.getOrNull() ?: return null
    return chosen.takeIf { uri.scheme?.lowercase() in setOf("https", "http") && !uri.host.isNullOrEmpty() }
  }
}

object Plain {
  /**
   * Drops control, format, unassigned and private-use characters; line and paragraph separators
   * and other whitespace become single spaces; at most two combining marks follow a character;
   * cut at [max] code points, never inside a character. Empty becomes [fallback].
   */
  fun text(s: String?, fallback: String, max: Int): String {
    val text = s ?: ""
    val out = StringBuilder()
    var count = 0
    var marks = 0
    var space = false
    var i = 0
    while (i < text.length && count < max) {
      val cp = text.codePointAt(i)
      i += Character.charCount(cp)
      val type = Character.getType(cp).toByte()
      when {
        Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> space = out.isNotEmpty()
        type == Character.CONTROL || type == Character.FORMAT || type == Character.SURROGATE ||
          type == Character.UNASSIGNED || type == Character.PRIVATE_USE -> {}
        type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK || type == Character.COMBINING_SPACING_MARK -> {
          if (out.isEmpty() || space || marks >= 2) continue
          out.appendCodePoint(cp)
          marks++
          count++
        }
        else -> {
          if (space) {
            if (count + 1 >= max) break
            out.append(' ')
            count++
            space = false
          }
          out.appendCodePoint(cp)
          marks = 0
          count++
        }
      }
    }
    return out.toString().ifEmpty { fallback }
  }
}

/** What a game that needs a newer Controller+ is shown. Nothing from the server is a link. */
object UpdatePrompt {
  /** Controller+'s own update page; a URL sent by a server is never opened. */
  const val URL = "https://controller.plus/update?platform=android"

  /** A server-sent game name as plain text of at most 40 characters. */
  fun plain(name: String?, fallback: String) = Plain.text(name, fallback, 40)

  fun message(game: String?, minimum: String?, current: String): String = parts(game, minimum, current).joinToString("") { it.text }

  /** [message] as the app's words, with the versions as written and the game's name by the name
   *  rule ([L10n.Name]), for a page that marks the app's words in its language's letter forms. */
  fun parts(game: String?, minimum: String?, current: String): List<L10n.Part> {
    // Whole sentences for a named game and for none, so each language words "This game" its own way.
    val name = plain(game, "").takeIf { it.isNotEmpty() }
    return if (AppVersion.valid(minimum)) {
      if (name != null) L10n.formatParts("{0} needs Controller+ {1} or newer. You have {2}.", arrayOf(L10n.Name(name), minimum!!, current))
      else L10n.formatParts("This game needs Controller+ {0} or newer. You have {1}.", arrayOf(minimum!!, current))
    } else if (name != null) L10n.formatParts("{0} needs a newer Controller+. You have {1}.", arrayOf(L10n.Name(name), current))
    else L10n.formatParts("This game needs a newer Controller+. You have {0}.", arrayOf(current))
  }
}

/**
 * Test and capture runs record and send nothing: debug entry points, a test harness, the monkey,
 * and Firebase Test Lab, which also runs Play's pre-launch report on release builds.
 */
object CaptureRun {
  val debugKeys = setOf(
    "join", "mode", "demo", "pose", "skin", "triggers", "complete", "two-buttons", "analog", "effects", "show-controller",
    "preview", "press", "cursor", "screen", "fake-tilt", "fake-cellular", "fake-price", "practice", "practice-game", "practice-bot", "practice-result", "join-code-origin",
  )

  /** [testLab]: Settings.System "firebase.test.lab", "true" on Test Lab devices. */
  fun of(debug: Boolean, extras: Set<String>, testLab: String?, monkey: Boolean, harness: Boolean) =
    (debug && extras.any { it in debugKeys }) || testLab == "true" || monkey || harness
}

/**
 * Events waiting to be sent: oldest first, at most [max], sent in batches of at most [batch]
 * events and [bytes] bytes of request body. Each event is serialized once, when it is added, and
 * keeps the app version and process session it was recorded under, so events saved before an
 * upgrade or by an earlier process are never sent as this one's. A batch holds only events of one
 * version and session. Each event gets a sequence number, so an answer removes exactly the events
 * of its batch that are still here, never ones added later or after the queue was cleared. A batch
 * is done when the server accepted it or refused it as invalid; on any other answer (offline, a
 * server error) it stays. Not thread safe: the analytics worker owns it.
 */
class EventQueue(private val max: Int = 300, private val batch: Int = 50, private val bytes: Int = 32_768) {
  /** A batch on its way: its serialized events, their version and session, and the last sequence number. */
  class Batch(val events: List<String>, val last: Long, val version: String, val session: String?) {
    /** The POST body: the batch fields the server has always read, then the events as recorded. */
    fun body(install: String): String {
      val out = StringBuilder(64 + events.sumOf { it.length + 1 })
      out.append("{\"install\":").append(JSONObject.quote(install))
        .append(",\"platform\":\"android\",\"version\":").append(JSONObject.quote(version))
      if (session != null) out.append(",\"session\":").append(JSONObject.quote(session))
      out.append(",\"events\":[")
      events.forEachIndexed { i, e -> if (i > 0) out.append(','); out.append(e) }
      return out.append("]}").toString()
    }
  }

  private class Entry(val seq: Long, val json: String, val size: Int, val version: String, val session: String?, val health: Boolean)
  private val entries = ArrayDeque<Entry>()
  private var seq = 0L
  val size get() = entries.size
  fun isEmpty() = entries.isEmpty()

  /** Adds [event] recorded under [version] (and [session], when known); false when it was refused. */
  fun add(event: JSONObject, version: String = AppVersion.name, session: String? = null): Boolean {
    val clean = AnalyticsEvent.clean(event) ?: return false
    val json = clean.toString()
    val size = utf8(json)
    // The batch fields take about 140 bytes; an event that cannot fit a batch alone is never kept.
    if (size > MAX_EVENT || !AppVersion.valid(version)) return false
    entries.addLast(Entry(++seq, json, size, version, session?.takeIf { SESSION.matches(it) }, clean.optString("n").startsWith("perf_")))
    while (entries.size > max) entries.removeFirst()
    return true
  }

  /** The next batch to send (the queue keeps it until [done]). */
  fun next(): Batch {
    val first = entries.firstOrNull() ?: return Batch(emptyList(), 0L, AppVersion.name, null)
    val taken = ArrayList<String>()
    var total = HEADER
    var last = 0L
    for (e in entries) {
      if (taken.size >= batch || e.version != first.version || e.session != first.session) break
      if (taken.isNotEmpty() && total + e.size + 1 > bytes) break
      taken.add(e.json)
      total += e.size + 1
      last = e.seq
    }
    return Batch(taken, last, first.version, first.session)
  }

  /** The server answered [sent] with [status]; returns true when its events are gone. */
  fun done(sent: Batch, status: Int): Boolean {
    if (!finished(status)) return false
    while (entries.firstOrNull()?.let { it.seq <= sent.last } == true) entries.removeFirst()
    return true
  }

  fun clear() = entries.clear()

  /** Removes the app health records (perf_*); true when there were any. */
  fun dropHealth(): Boolean = entries.removeAll { it.health }

  /** Saved form: {"v":2,"q":[{"a":version,"s":session,"e":event}, …]}, built from the stored text. */
  fun save(): String {
    val out = StringBuilder(32 + entries.sumOf { it.json.length + 64 })
    out.append("{\"v\":2,\"q\":[")
    entries.forEachIndexed { i, e ->
      if (i > 0) out.append(',')
      out.append("{\"a\":").append(JSONObject.quote(e.version))
      if (e.session != null) out.append(",\"s\":").append(JSONObject.quote(e.session))
      out.append(",\"e\":").append(e.json).append('}')
    }
    return out.append("]}").toString()
  }

  /**
   * Restores a saved queue. Queues saved by earlier releases are a plain array without
   * versions: they are sent under [legacyVersion] and no session, as those releases did.
   */
  fun load(saved: String?, legacyVersion: String = AppVersion.name, append: Boolean = false) {
    if (!append) entries.clear()
    val text = saved?.trim().orEmpty()
    if (text.startsWith("[")) {
      val list = runCatching { JSONArray(text) }.getOrNull() ?: return
      for (i in 0 until list.length()) list.optJSONObject(i)?.let { add(it, legacyVersion) }
      return
    }
    val root = runCatching { JSONObject(text) }.getOrNull() ?: return
    val list = root.optJSONArray("q") ?: return
    for (i in 0 until list.length()) {
      val item = list.optJSONObject(i) ?: continue
      val event = item.optJSONObject("e") ?: continue
      add(event, item.optString("a"), item.opt("s") as? String)
    }
  }

  companion object {
    /** Request body bytes besides the events: install, platform, version, session and brackets. */
    const val HEADER = 512
    const val MAX_EVENT = 8_192
    private val SESSION = Regex("^[0-9a-f]{32}$")

    /** 202 accepted; 400 or 413 refused as invalid or too large: either way the batch is done. */
    fun finished(status: Int) = status == 202 || status == 400 || status == 413

    /** UTF-8 length without encoding the text. */
    fun utf8(s: String): Int {
      var n = 0
      var i = 0
      while (i < s.length) {
        val c = s[i]
        n += when {
          c.code < 0x80 -> 1
          c.code < 0x800 -> 2
          Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1]) -> { i++; 4 }
          else -> 3
        }
        i++
      }
      return n
    }
  }
}

/**
 * The saved queue: one small file written whole to a temporary file and renamed over the old one,
 * so a write cut off by a crash leaves the previous queue. Used only by the analytics worker.
 */
open class QueueStore(private val file: File) {
  open fun read(): String? = runCatching { if (file.isFile) file.readText() else null }.getOrNull()

  open fun write(text: String) {
    runCatching {
      file.parentFile?.mkdirs()
      val temp = File(file.path + ".tmp")
      temp.writeText(text)
      if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
    }
  }

  open fun delete() {
    runCatching { file.delete(); File(file.path + ".tmp").delete() }
  }
}

/**
 * When an unanswered batch may be sent again: 30 seconds after the first failure, doubling to
 * at most 10 minutes. An accepted or refused batch resets it.
 */
class Backoff(private val baseMs: Long = 30_000, private val maxMs: Long = 600_000) {
  var failures = 0; private set
  private var until = 0L
  fun ready(now: Long) = now >= until
  fun failed(now: Long) {
    failures = minOf(failures + 1, 16)
    until = now + minOf(maxMs, baseMs shl minOf(failures - 1, 10))
  }
  fun reset() { failures = 0; until = 0L }
}


/**
 * The Play install referrer (a URL query): only campaign labels are taken.
 * Click IDs, website visitor IDs and the referrer text itself are never sent.
 */
object Referrer {
  private val fields = mapOf(
    "utm_source" to "source", "utm_medium" to "medium", "utm_campaign" to "campaign",
    "utm_content" to "content", "utm_term" to "term",
  )
  fun parse(raw: String?): Map<String, String> {
    var text = raw?.trim().orEmpty()
    // A referrer encoded as a whole (utm_source%3Dads%26utm_medium%3Dcpc) is decoded once first.
    if ('=' !in text && text.contains("%3D", ignoreCase = true)) text = decode(text)
    val out = LinkedHashMap<String, String>()
    for (pair in text.split('&')) {
      val at = pair.indexOf('=')
      if (at <= 0) continue
      val name = decode(pair.substring(0, at)).trim()
      val value = Plain.text(decode(pair.substring(at + 1)), "", 256)
      if (value.isEmpty()) continue
      val key = fields[name] ?: continue
      if (key !in out) out[key] = value
    }
    return out
  }

  private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
}

/**
 * Active time reported in whole periods (play and practice minutes). Pausing keeps what was
 * already counted, so a suspend or a reconnect never throws away part of a period.
 */
class MinuteMeter(private val periodMs: Long, private val clock: () -> Long) {
  private var counted = 0L
  private var since = -1L
  val running get() = since >= 0

  fun resume() {
    if (since < 0) since = clock()
  }

  fun pause() {
    if (since >= 0) counted += clock() - since
    since = -1
  }

  /** Active time not yet reported, in milliseconds. */
  fun elapsed() = counted + if (since >= 0) clock() - since else 0

  /** Milliseconds of active time until the next period is due. */
  fun untilDue() = maxOf(0L, periodMs - elapsed())

  /** One period was reported; time beyond it carries into the next. */
  fun reported() {
    counted = maxOf(0L, elapsed() - periodMs)
    if (since >= 0) since = clock()
  }
}


/**
 * Usage counts, app health and campaign measurement for controller.plus (the iOS Analytics, for Android).
 *
 * Events are batched, kept on the phone until sent and posted in the background; nothing waits on
 * them. Callers on the main thread only capture the name, time and props: building, saving and
 * sending happen on one low-priority worker, the queue file is written at most every two
 * seconds (and at once when the app goes to the background) and requests run on OkHttp's own
 * threads. Each install is a random ID chosen here; each process adds a random session to its
 * batches. Attribution: the Play install referrer's campaign labels, with no device or click
 * identifiers, read only once the age question has said 13 or over (Sharing: Google Play's
 * Families rules; before that, usage counts serve only to keep the app working). Settings › Usage
 * data turns all of it off, health reports included, and drops what was waiting. Health reports
 * (perf_*) also need Settings › Crash reports, which is off until the player turns it on. Capture and test
 * runs send nothing, and builds without an endpoint (self-built copies, debug, or -PanalyticsUrl=)
 * record and send nothing (UsageBuild, docs/usage-data-builds.md).
 */
object Analytics {
  private const val TAG_PREFS = "analytics"
  private val main = Handler(Looper.getMainLooper())
  /** The analytics worker: owns the queue, its file and the send state. */
  private val io: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
    Thread({ runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }; r.run() }, "analytics").apply { isDaemon = true }
  }
  private val http by lazy { OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build() }
  private val json = "application/json".toMediaType()
  @Volatile private var endpoint = UsageBuild.endpoint(BuildConfig.ANALYTICS_URL_SET, BuildConfig.ANALYTICS_URL_OPTION, BuildConfig.OFFICIAL_ANALYTICS_URL)
  private var prefs: SharedPreferences? = null
  @Volatile private var app: Context? = null
  // Worker state.
  private val queue = EventQueue()
  @Volatile private var store: QueueStore? = null
  private var sending = false
  private var persistPending = false
  private val backoff = Backoff()
  /** Moves on each switch-off: work captured before it is dropped, never sent. */
  @Volatile private var generation = 0L
  @Volatile private var request: Call? = null
  @Volatile private var on = false
  /** Settings › Crash reports, as saved ("health"); it counts only while [on]. */
  @Volatile private var healthOn = false
  private val playMeter = MinuteMeter(120_000) { SystemClock.elapsedRealtime() }
  private val practiceMeter = MinuteMeter(120_000) { SystemClock.elapsedRealtime() }
  private var practiceMode = ""
  /** This install's random ID (32 hex), quoted in data requests; empty when analytics is off for this run. */
  @Volatile var install = ""; private set
  /** This process's random session (32 hex), sent with its batches and never saved as an identifier. */
  val session: String by lazy { hex(16) }
  /** The language tag of the chosen interface (L10n), set by the activity when it is created. */
  @Volatile var language = "en"
  /** The screen in front (a [PerfScreen] value), set by the activity at its checkpoints. */
  @Volatile var screen = "unknown"
  /** Called on the main thread when recording or health reports turn on or off; performance collectors follow it. */
  var onActiveChanged: (() -> Unit)? = null

  /** Settings › Usage data. Off: nothing is recorded or sent, attribution and health included, and Crash reports goes off too. */
  var enabled: Boolean
    get() = on
    set(value) {
      val p = prefs ?: return
      val edit = p.edit().putBoolean("enabled", value)
      // Exits that happened while it was off are never reported later.
      if (value && !on) edit.putLong(ProcessHealth.CUTOFF, System.currentTimeMillis())
      // Usage data back on later leaves Crash reports off until the player turns it on.
      if (!value) edit.putBoolean("health", false)
      edit.apply()
      if (!value) healthOn = false
      if (on == value) return
      on = value
      if (!value) {
        generation++
        request?.cancel()
        io.execute { queue.clear(); backoff.reset(); store?.delete() }
      }
      onActiveChanged?.invoke()
    }

  /**
   * Settings › Crash reports: the app health records (perf_launch, perf_frames, perf_visit, perf_link,
   * perf_exit). Off until the player turns it on, on every install: no release before 1.22.0 saved
   * "health", so an upgrade starts with it off too. It needs Usage data, and Usage data off turns it
   * off. Off: health records waiting to be sent are deleted.
   */
  var health: Boolean
    get() = on && healthOn
    set(value) {
      val p = prefs ?: return
      if (value && !on) return
      val was = on && healthOn
      val edit = p.edit().putBoolean("health", value)
      // Exits from before this moment are never reported.
      if (value && !was) edit.putLong(ProcessHealth.CUTOFF, System.currentTimeMillis())
      edit.apply()
      healthOn = value
      if (was == value) return
      // A batch already on its way is left to finish; nothing waiting is sent any more.
      if (!value) io.execute { if (queue.dropHealth()) persistNow() }
      onActiveChanged?.invoke()
    }

  /** Health records are measured: recording, and Crash reports is on. */
  val healthActive get() = active && healthOn

  /** Whether the install's campaign labels may be read and sent: once the age question says 13 or over. */
  var attributionAllowed: () -> Boolean = { false }
  /** The age question said 13 or over: the campaign labels, held until now, go too. */
  fun olderConfirmed() { if (active) attribute() }

  /** True while events are recorded: started, sending somewhere, and allowed. */
  val active get() = install.isNotEmpty() && endpoint != null && on

  /** This process is the install's first: its first visit is the one that decides. */
  @Volatile var firstRun = false
    private set

  /** Starts the install record. [capture]: a test or capture run, which records and sends nothing. */
  fun start(context: Context, capture: Boolean) {
    if (prefs != null) return
    val c = context.applicationContext
    app = c
    val p = c.getSharedPreferences(TAG_PREFS, Context.MODE_PRIVATE)
    prefs = p
    on = p.getBoolean("enabled", true)
    healthOn = on && p.getBoolean("health", false)
    if (capture) {
      endpoint = null
      return
    }
    if (endpoint == null) return
    val s = QueueStore(File(c.filesDir, "analytics/queue.json"))
    store = s
    io.execute { restore(p, s) }
    val saved = p.getString("install", null)
    if (saved != null && saved.matches(Regex("^[0-9a-f]{32}$"))) install = saved
    else {
      install = hex(16)
      p.edit().putString("install", install).apply()
      firstRun = true
      track("first_open")
    }
    track("app_open")
    val gen = generation
    io.execute { reportExits(c, p, gen) }
    attribute()
    main.postDelayed(flusher, 30_000)
  }

  /** Worker: the saved queue (or an older release's, kept in preferences) comes back unless usage data is off. */
  private fun restore(p: SharedPreferences, s: QueueStore) {
    val legacy = p.getString("queue", null)
    if (!on) {
      queue.clear()
      s.delete()
    } else {
      queue.load(s.read())
      // An older release's queue (after an upgrade, or a downgrade and upgrade again) joins the end.
      if (legacy != null) queue.load(legacy, append = true)
      // Health records queued while Crash reports was on, or by a release before it had its own
      // switch, are deleted unless it is on now.
      val dropped = !healthOn && queue.dropHealth()
      if (legacy != null || dropped) persistNow()
    }
    // Moved to the file first, so a crash here keeps the events in one place or the other.
    if (legacy != null) p.edit().remove("queue").apply()
  }

  /** Worker: the OS's record of this app's recent exits, reported once each (Android 11 and later). */
  private fun reportExits(context: Context, p: SharedPreferences, gen: Long) {
    if (Build.VERSION.SDK_INT < 30) return
    ProcessHealth.mark(context)
    if (gen != generation || !healthActive) return
    val cutoff = p.getLong(ProcessHealth.CUTOFF, 0L)
    val (exits, latest) = ProcessHealth.recent(context, cutoff)
    if (gen != generation || !on || !healthOn) return
    for (fields in exits) add("perf_exit", fields, true, language, screen, System.currentTimeMillis())
    // Saved before the cutoff moves, so a crash between the two repeats a report (same rid) instead of losing it.
    if (exits.isNotEmpty()) persistNow()
    if (latest > cutoff) p.edit().putLong(ProcessHealth.CUTOFF, latest).apply()
  }

  private fun hex(bytes: Int): String {
    val b = ByteArray(bytes).also { SecureRandom().nextBytes(it) }
    return b.joinToString("") { "%02x".format(it.toInt() and 0xff) }
  }

  private val flusher = object : Runnable {
    override fun run() {
      flush()
      main.postDelayed(this, 30_000)
    }
  }

  /** Records an event (names match the server's list) with small, plain props. */
  fun track(name: String, props: Map<String, Any> = emptyMap()) =
    record(name, props, name == "first_open" || name == "app_open", screen)

  /**
   * A health record (perf_*) from any thread, with the build, environment, OS, device class,
   * interface language and [screen]. [fields] must already follow the event contract.
   */
  fun perf(name: String, fields: Map<String, Any>, screen: String = this.screen) { if (healthOn) record(name, fields, true, screen) }

  private fun record(name: String, props: Map<String, Any>, common: Boolean, screen: String) {
    if (!active) return
    val t = System.currentTimeMillis()
    val gen = generation
    val lang = language
    io.execute {
      if (gen != generation || !on || name.startsWith("perf_") && !healthOn) return@execute
      if (!add(name, props, common, lang, screen, t)) return@execute
      schedulePersist()
      if (queue.size >= 20) send(gen)
    }
  }

  /** Worker: builds and queues one event. */
  private fun add(name: String, props: Map<String, Any>, common: Boolean, lang: String, screen: String, t: Long): Boolean {
    val p = JSONObject(props)
    if (common) PerfContext.put(p, app, lang, screen)
    if (name.startsWith("perf_") && !p.has("rid")) p.put("rid", PerfContext.rid())
    val event = JSONObject().put("n", name).put("t", t)
    if (p.length() > 0) event.put("p", p)
    return queue.add(event, AppVersion.name, session)
  }

  /** Sends the next batch in the background. */
  fun flush() {
    if (!active) return
    val gen = generation
    io.execute { send(gen) }
  }

  /** The app is going to the background: save what is waiting now and try to send it. */
  fun background() {
    if (store == null) return
    val gen = generation
    io.execute { persistNow(); send(gen) }
  }

  /** Worker: one batch at a time; after a failure, not before the backoff allows. */
  private fun send(gen: Long) {
    val url = endpoint ?: return
    if (gen != generation || !active || sending || queue.isEmpty() || !backoff.ready(SystemClock.elapsedRealtime())) return
    val batch = queue.next()
    if (batch.events.isEmpty()) return
    val call = try {
      http.newCall(Request.Builder().url(url).post(batch.body(install).toRequestBody(json)).build())
    } catch (_: Exception) { return }
    sending = true
    request = call
    // Switched off between the check above and now: the call is cancelled, never sent, even if
    // usage data has since been switched on again.
    if (gen != generation || !on) { call.cancel(); request = null; sending = false; return }
    call.enqueue(object : Callback {
      override fun onFailure(call: Call, e: IOException) { io.execute { answered(batch, 0, gen) } }
      override fun onResponse(call: Call, response: Response) {
        val code = response.code
        response.close()
        io.execute { answered(batch, code, gen) }
      }
    })
  }

  private fun answered(batch: EventQueue.Batch, status: Int, gen: Long) {
    sending = false
    request = null
    if (gen != generation) return
    if (queue.done(batch, status)) {
      backoff.reset()
      persistNow()
      if (status == 202 && !queue.isEmpty()) send(gen)
    } else backoff.failed(SystemClock.elapsedRealtime())
  }

  /** Worker: the queue is written at most every two seconds while events arrive. */
  private fun schedulePersist() {
    if (persistPending) return
    persistPending = true
    io.schedule({ persistPending = false; persistNow() }, 2, TimeUnit.SECONDS)
  }

  private fun persistNow() {
    val s = store ?: return
    if (!on || queue.isEmpty()) s.delete() else s.write(queue.save())
  }

  // Play and practice time, in 2-minute reports of time actually spent; a suspend or a reconnect
  // pauses the count instead of starting it over.

  private val playTick = object : Runnable {
    override fun run() {
      track("play_minutes", mapOf("minutes" to 2))
      playMeter.reported()
      main.postDelayed(this, playMeter.untilDue())
    }
  }

  private val practiceTick = object : Runnable {
    override fun run() {
      track("practice_minutes", mapOf("minutes" to 2, "mode" to practiceMode))
      practiceMeter.reported()
      main.postDelayed(this, practiceMeter.untilDue())
    }
  }

  /** While a game is connected. */
  fun playing(on: Boolean) {
    main.removeCallbacks(playTick)
    if (!on) return playMeter.pause()
    playMeter.resume()
    main.postDelayed(playTick, playMeter.untilDue())
  }

  /**
   * Practice on the controller's own screen: its start, then its minutes. Back from the
   * background, [fresh] = false resumes the minutes without counting another start.
   */
  fun practicing(on: Boolean, mode: String = "", fresh: Boolean = true) {
    main.removeCallbacks(practiceTick)
    if (!on) return practiceMeter.pause()
    if (fresh) track("practice_start", mapOf("mode" to mode))
    practiceMode = mode
    practiceMeter.resume()
    main.postDelayed(practiceTick, practiceMeter.untilDue())
  }

  /** The random install ID for Google Play's obfuscated account ID, or null when usage data is off. */
  val storeAccount: String? get() = if (enabled && install.isNotEmpty()) install else null

  /** A completed purchase, with its price in the store's currency and Google Play's order ID and
   *  purchase token, so the store's later renewals and refunds count with this install. */
  fun purchased(product: String, price: Double?, currency: String?, order: String? = null, token: String? = null) {
    val props = mutableMapOf<String, Any>("product" to product)
    if (price != null) props["price"] = price
    if (currency != null) props["currency"] = currency
    if (order != null) props["order"] = order
    if (token != null) props["token"] = token
    track("purchase", props)
    flush()
  }

  // Attribution: each part is read once and kept done; a passing failure tries again next launch.

  private fun attribute() {
    val p = prefs ?: return
    val context = app ?: return
    if (!enabled || !attributionAllowed()) return
    if (!p.getBoolean("referrer.done", false)) readReferrer(context, p)

  }

  private fun readReferrer(context: Context, p: SharedPreferences) {
    val client = try { InstallReferrerClient.newBuilder(context).build() } catch (_: Exception) { return }
    try {
      client.startConnection(object : InstallReferrerStateListener {
        override fun onInstallReferrerSetupFinished(code: Int) {
          when (code) {
            InstallReferrerClient.InstallReferrerResponse.OK -> io.execute {
              val raw = runCatching { client.installReferrer.installReferrer }.getOrNull()
              runCatching { client.endConnection() }
              main.post {
                if (!enabled) return@post
                val fields = Referrer.parse(raw)
                if (fields.isNotEmpty()) track("attribution", fields)
                p.edit().putBoolean("referrer.done", true).apply()
              }
            }
            // Not on this phone (no Play Store, a sideload): nothing to read, now or later.
            InstallReferrerClient.InstallReferrerResponse.FEATURE_NOT_SUPPORTED,
            InstallReferrerClient.InstallReferrerResponse.DEVELOPER_ERROR -> {
              runCatching { client.endConnection() }
              p.edit().putBoolean("referrer.done", true).apply()
            }
            else -> runCatching { client.endConnection() }
          }
        }

        override fun onInstallReferrerServiceDisconnected() {}
      })
    } catch (_: Exception) {}
  }

}
