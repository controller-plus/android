package controller.plus

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Base64
import android.view.FrameMetrics
import android.view.Window
import androidx.annotation.RequiresApi
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.math.roundToLong

// App health for the first-party analytics (README › App health). Every collector keeps a few
// counters in fixed space and hands a finished summary to Analytics.perf, which builds, saves and
// sends it on its own worker. Nothing here runs unless Settings › Crash reports is on (off until
// the player turns it on, and only with Usage data), and nothing is recorded per frame, input or packet.

/** The screen a health record was taken on, as the event contract names it. */
object PerfScreen {
  val ALL = setOf("home", "scanner", "code", "menu", "gamepad", "wheel", "flight", "remote", "game", "practice", "pro",
    "guide", "support", "computer", "bluetooth", "desktop", "site", "unknown")

  /**
   * What is in front of the activity: an overlay first (the guide, Pro, the settings menu), then
   * practice, the Bluetooth gamepad, a game's own surface, the pairing home, and otherwise the
   * controller of [mode]. The scanner and code entry are dialogs with their own windows, which the
   * activity's frame counts do not see; they are never reported.
   */
  fun of(guide: Boolean, pro: Boolean, menu: Boolean, practice: Boolean, bluetooth: Boolean, kind: String, mode: String) = when {
    guide -> "guide"
    pro -> "pro"
    menu -> "menu"
    practice -> "practice"
    bluetooth || kind == "bluetooth" || kind == "bluetooth-pad" -> "bluetooth"
    kind == "surface" -> "game"
    kind == "entry" || kind == "waiting" -> "home"
    mode in setOf("gamepad", "wheel", "flight", "remote") -> mode
    else -> "unknown"
  }
}

/** The common fields of health records and opens: build, install source, OS, device class, language, screen. */
object PerfContext {
  private class Fixed(val env: String, val osMajor: Int?, val device: String)
  @Volatile private var fixed: Fixed? = null
  private val random = SecureRandom()
  private val tag = Regex("^[a-z]{2,3}(-[A-Z][a-z]{3})?(-([A-Z]{2}|[0-9]{3}))?$")

  /** Worker: adds the common fields to [p]; the install source is looked up once per process. */
  fun put(p: JSONObject, context: Context?, lang: String, screen: String) {
    val f = fixed ?: detect(context).also { fixed = it }
    build(BuildConfig.VERSION_CODE)?.let { p.put("build", it) }
    p.put("env", f.env).put("os", "android")
    f.osMajor?.let { p.put("osMajor", it) }
    p.put("device", f.device)
    if (tag.matches(lang)) p.put("lang", lang)
    p.put("screen", if (screen in PerfScreen.ALL) screen else "unknown")
  }

  /** A record id: 16 random URL-safe characters, kept with the queued record so a resend repeats it. */
  fun rid(): String {
    val b = ByteArray(12).also { random.nextBytes(it) }
    return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP) ?: hex(b)
  }

  internal fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it.toInt() and 0xff) }

  fun build(code: Int) = code.toString().takeIf { code > 0 && it.length <= 18 }

  /** How this copy was installed. Test runs never record, so "test" is not reported here. */
  fun env(debug: Boolean, emulator: Boolean, installer: String?) = when {
    debug -> "debug"
    emulator -> "emulator"
    installer == "com.android.vending" -> "play"
    else -> "sideload"
  }

  /** The major Android version from its release name ("14", "8.1.0"); null outside 1..100. */
  fun osMajor(release: String?) = release?.takeWhile { it.isDigit() }?.toIntOrNull()?.takeIf { it in 1..100 }

  fun device(smallestWidthDp: Int, television: Boolean, chromebook: Boolean) = when {
    chromebook -> "computer"
    television -> "other"
    smallestWidthDp >= 600 -> "tablet"
    smallestWidthDp > 0 -> "phone"
    else -> "other"
  }

  fun emulator(fingerprint: String?, hardware: String?, product: String?) =
    fingerprint?.startsWith("generic") == true || fingerprint?.contains("emulator") == true ||
      hardware in setOf("goldfish", "ranchu") || product?.startsWith("sdk_") == true || product?.contains("_sdk_") == true

  private fun detect(context: Context?): Fixed {
    val emulator = runCatching { emulator(Build.FINGERPRINT, Build.HARDWARE, Build.PRODUCT) }.getOrDefault(false)
    val installer = context?.let { c ->
      runCatching {
        if (Build.VERSION.SDK_INT >= 30) c.packageManager.getInstallSourceInfo(c.packageName).installingPackageName
        else @Suppress("DEPRECATION") c.packageManager.getInstallerPackageName(c.packageName)
      }.getOrNull()
    }
    val env = if (context == null) "unknown" else env(BuildConfig.DEBUG, emulator, installer)
    val config = runCatching { context?.resources?.configuration }.getOrNull()
    val tv = config != null && (config.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    val chromebook = context != null && runCatching { context.packageManager.hasSystemFeature("org.chromium.arc") }.getOrDefault(false)
    return Fixed(env, osMajor(Build.VERSION.RELEASE), device(config?.smallestScreenWidthDp ?: 0, tv, chromebook))
  }
}

/**
 * Frame counts of one window of foreground time, in fixed space. A frame is late when it took
 * longer than its deadline (the display's when Android reports it, one refresh otherwise), slow
 * past 50 ms and frozen from 700 ms; the refreshes a late frame missed are estimated from the
 * refresh interval. Lost reports are counted apart and are not dropped display frames.
 */
class FrameCounter {
  var frames = 0L; private set
  private var late = 0L
  private var slow = 0L
  private var frozen = 0L
  private var missed = 0L
  private var maxNs = 0L
  private var dropped = 0L

  fun frame(totalNs: Long, deadlineNs: Long, intervalNs: Long) {
    if (totalNs <= 0 || deadlineNs <= 0 || intervalNs <= 0 || frames >= LIMIT) return
    frames++
    if (totalNs > deadlineNs) {
      late++
      missed = minOf(LIMIT, missed + 1 + (totalNs - deadlineNs - 1) / intervalNs)
    }
    if (totalNs > 50_000_000) slow++
    if (totalNs >= 700_000_000) frozen++
    if (totalNs > maxNs) maxNs = totalNs
  }

  fun lost(count: Int) { if (count > 0) dropped = minOf(LIMIT, dropped + count) }

  /** The summary for [elapsedMs] of foreground time, or null when no frame was seen. */
  fun fields(elapsedMs: Long): Map<String, Any>? {
    if (frames == 0L) return null
    return mapOf("frames" to frames, "late" to late, "slow" to slow, "frozen" to frozen, "missed" to missed,
      "maxMs" to minOf(LIMIT, maxNs / 1_000_000), "elapsedMs" to elapsedMs.coerceIn(0, LIMIT), "dropped" to dropped)
  }

  fun reset() { frames = 0; late = 0; slow = 0; frozen = 0; missed = 0; maxNs = 0; dropped = 0 }

  companion object { const val LIMIT = 1_000_000L }
}

/**
 * Foreground time between start and stop, reported at least every [intervalMs]. Time is counted
 * between checkpoints; a gap longer than [maxGapMs] (the process was frozen, or a checkpoint never
 * came) is not counted.
 */
class VisitMeter(private val intervalMs: Long = 600_000, private val maxGapMs: Long = 180_000, private val clock: () -> Long) {
  private var last = -1L
  private var active = 0L
  val running get() = last >= 0

  fun start() { if (last < 0) last = clock() }

  /** A checkpoint: the visit so far when it reached [intervalMs], else null. */
  fun tick(): Long? {
    if (!running) return null
    advance()
    return if (active >= intervalMs) take() else null
  }

  fun stop(): Long? {
    if (!running) return null
    advance()
    last = -1
    return take()
  }

  fun reset() { last = -1; active = 0 }

  private fun advance() {
    val now = clock()
    val d = now - last
    if (d in 0..maxGapMs) active += d
    last = now
  }

  private fun take(): Long? {
    val ms = active
    active = 0
    return if (ms >= 1) minOf(ms, 3_600_000) else null
  }
}

/** The route a round trip was measured on, from the same facts the connection details show. */
object LinkRoute {
  fun of(onPeer: Boolean, peerRoute: String?, route: String, tier: String, local: Boolean) = when {
    onPeer -> when (peerRoute) { "lan" -> "local"; "turn" -> "relay"; else -> "direct" }
    route == "relay" -> if (tier == "premium") "pro" else "relay"
    route == "local" -> "local"
    route == "peer" -> "direct"
    route == "developer" -> "game"
    local -> "local"
    else -> "game"
  }
}

/**
 * Round trips the connection's existing ping probes measured during play, per route: count,
 * sum, peak, slow ones (150 ms or more) and reconnects. A summary closes when the route changes,
 * after [intervalMs] or when play ends.
 */
class LinkMeter(private val intervalMs: Long = 600_000, private val clock: () -> Long) {
  private var route = "unknown"
  private var samples = 0L
  private var total = 0L
  private var max = 0L
  private var slow = 0L
  private var reconnects = 0L
  private var since = 0L

  /** One round trip on [route]; returns the summary it closed, if any. */
  fun sample(route: String, ms: Double): Map<String, Any>? {
    if (!ms.isFinite() || ms < 0) return null
    val r = if (route in ROUTES) route else "unknown"
    val now = clock()
    val closed = if (samples > 0 && (r != this.route || now - since >= intervalMs)) flush() else null
    if (samples == 0L) { this.route = r; since = now }
    if (samples >= 1_000_000) return closed
    val v = ms.roundToLong()
    samples++
    total = minOf(1_000_000_000L, total + v)
    if (v > max) max = minOf(v, 1_000_000_000L)
    if (v >= 150) slow++
    return closed
  }

  fun reconnect() { if (reconnects < 1_000_000) reconnects++ }

  /** The open summary when the interval has passed, else null. */
  fun tick(): Map<String, Any>? = if (samples > 0 && clock() - since >= intervalMs) flush() else null

  fun flush(): Map<String, Any>? {
    val out = if (samples == 0L) null
    else mapOf("route" to route, "samples" to samples, "totalMs" to total, "maxMs" to max, "slow" to slow, "reconnects" to reconnects)
    samples = 0; total = 0; max = 0; slow = 0; reconnects = 0
    return out
  }

  fun reset() { flush() }

  companion object { val ROUTES = setOf("local", "direct", "relay", "pro", "game", "bluetooth", "unknown") }
}

/**
 * The OS's own record of why this app's process ended (Android 11 and later). Only crashes,
 * native crashes, ANRs, and low-memory kills while the app was visible count; a force stop, a
 * swipe from recents, an update or any other end is never reported. Each process writes a small
 * tag (format, version, build) as its process state summary, and only tagged exits are reported,
 * under the build they happened in. No trace, description or stack is ever read.
 */
object ProcessHealth {
  const val CUTOFF = "exit.cutoff"
  private const val TAG = "CP1"
  private const val MAX_REPORTS = 8

  fun marker(version: String, build: Int) = "$TAG|$version|$build"

  fun cause(reason: Int, importance: Int): String? = when (reason) {
    ApplicationExitInfo.REASON_CRASH -> "crash"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "native"
    ApplicationExitInfo.REASON_ANR -> "anr"
    ApplicationExitInfo.REASON_LOW_MEMORY ->
      if (importance in 1..ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) "memory" else null
    else -> null
  }

  /** The record for one exit, or null when it does not count or was not tagged by this app. */
  fun fields(reason: Int, importance: Int, status: Int, summary: String?, timestamp: Long, pid: Int): Map<String, Any>? {
    val cause = cause(reason, importance) ?: return null
    val parts = summary?.split('|') ?: return null
    if (parts.size != 3 || parts[0] != TAG) return null
    val out = linkedMapOf<String, Any>("cause" to cause, "count" to 1, "rid" to rid(timestamp, pid, reason))
    if (AppVersion.valid(parts[1])) out["affectedVersion"] = parts[1]
    if (parts[2].matches(Regex("^[0-9]{1,18}$"))) out["affectedBuild"] = parts[2]
    // A native crash's status is the signal that ended it.
    if (cause == "native" && status in 1..255) out["signal"] = status
    return out
  }

  /** The same exit read twice (a crash before the cutoff was saved) gets the same id, so the server keeps one. */
  fun rid(timestamp: Long, pid: Int, reason: Int): String {
    val d = MessageDigest.getInstance("SHA-256").digest("exit|$timestamp|$pid|$reason".toByteArray())
    return PerfContext.hex(d.copyOf(12))
  }

  /** Tags this process, so its exit can be told apart and placed under this build. */
  fun mark(context: Context) {
    if (Build.VERSION.SDK_INT < 30) return
    runCatching {
      context.getSystemService(ActivityManager::class.java)
        ?.setProcessStateSummary(marker(AppVersion.name, AppVersion.code).toByteArray())
    }
  }

  /** Exits after [cutoff] that count, oldest first, and the newest exit time seen. */
  @RequiresApi(30)
  fun recent(context: Context, cutoff: Long): Pair<List<Map<String, Any>>, Long> {
    val manager = context.getSystemService(ActivityManager::class.java) ?: return emptyList<Map<String, Any>>() to cutoff
    val exits = runCatching { manager.getHistoricalProcessExitReasons(context.packageName, 0, 16) }.getOrNull()
      ?: return emptyList<Map<String, Any>>() to cutoff
    var latest = cutoff
    val out = ArrayList<Map<String, Any>>()
    for (exit in exits.sortedBy { it.timestamp }) {
      if (exit.timestamp <= cutoff || exit.processName != context.packageName) continue
      latest = maxOf(latest, exit.timestamp)
      if (out.size >= MAX_REPORTS) continue
      val summary = exit.processStateSummary?.let { runCatching { String(it, Charsets.UTF_8) }.getOrNull() }
      fields(exit.reason, exit.importance, exit.status, summary, exit.timestamp, exit.pid)?.let { out.add(it) }
    }
    return out to latest
  }
}

/**
 * Smoothness and the launch time of one activity window, from Android's frame metrics, counted on
 * a background thread. The listener is attached only while the window is visible and Crash
 * reports is on, and removed when it stops; the thread is started the first time it is needed.
 */
class FrameWatch(private val window: Window, created: Long = SystemClock.uptimeMillis()) {
  companion object {
    private var thread: HandlerThread? = null
    private var launchClaimed = false
    /** An activity created this soon after its process started is part of a launch. */
    const val LAUNCH_GAP_MS = 5_000L
    /** A window of foreground time is reported once it reaches this; shorter ones carry into the next. */
    const val WINDOW_MS = 30_000L
    const val MIN_WINDOW_MS = 5_000L

    private fun handler(): Handler {
      val t = thread ?: HandlerThread("frames", Process.THREAD_PRIORITY_BACKGROUND).also { it.start(); thread = it }
      return Handler(t.looper)
    }
  }

  /** The process start, when this window's first frame is the launch; -1 otherwise. */
  private val launchFrom: Long = run {
    val start = runCatching { Process.getStartUptimeMillis() }.getOrDefault(0L)
    if (!launchClaimed && start > 0 && created - start in 0..LAUNCH_GAP_MS) { launchClaimed = true; start } else -1L
  }
  private var handler: Handler? = null
  private var attached = false
  // Frame thread state.
  private val counter = FrameCounter()
  private var running = false
  private var since = 0L
  private var elapsed = 0L
  private var launchPending = launchFrom > 0
  @Volatile private var intervalNs = 16_666_667L

  private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, lost -> frame(metrics, lost) }

  private fun frame(metrics: FrameMetrics, lost: Int) {
    if (!running) return
    if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) {
      if (launchPending) {
        launchPending = false
        val vsync = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
        val end = if (vsync > 0) (vsync + metrics.getMetric(FrameMetrics.TOTAL_DURATION)) / 1_000_000 else SystemClock.uptimeMillis()
        val ms = end - launchFrom
        if (ms in 1..180_000) Analytics.perf("perf_launch", mapOf("ms" to ms))
      }
      return
    }
    counter.lost(lost)
    val interval = intervalNs
    val deadline = if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE).takeIf { it > 0 } ?: interval else interval
    counter.frame(metrics.getMetric(FrameMetrics.TOTAL_DURATION), deadline, interval)
  }

  /** Main thread, when the window becomes visible. */
  fun start() {
    if (attached || !Analytics.healthActive) return
    val hz = runCatching { window.decorView.display?.refreshRate }.getOrNull() ?: 60f
    val interval = (1e9 / hz.coerceIn(24f, 240f)).toLong()
    val h = handler ?: handler().also { handler = it }
    attached = runCatching { window.addOnFrameMetricsAvailableListener(listener, h) }.isSuccess
    if (!attached) return
    h.post { intervalNs = interval; running = true; since = SystemClock.uptimeMillis() }
  }

  /** Main thread, when the window stops being visible: reports the window unless it is very short. */
  fun stop(screen: String) {
    if (!detach()) return
    handler?.post {
      advance(false)
      emit(screen, MIN_WINDOW_MS)
    }
  }

  /** Main thread, every checkpoint while visible: reports once the window is long enough. */
  fun checkpoint(screen: String) {
    if (!attached) return
    handler?.post {
      advance(true)
      emit(screen, WINDOW_MS)
    }
  }

  /** Crash reports (or Usage data) went off: stop and forget everything counted. */
  fun reset() {
    detach()
    handler?.post { running = false; launchPending = false; counter.reset(); elapsed = 0 }
  }

  private fun detach(): Boolean {
    if (!attached) return false
    attached = false
    runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
    return true
  }

  private fun advance(keep: Boolean) {
    if (!running) return
    val now = SystemClock.uptimeMillis()
    elapsed += now - since
    since = now
    running = keep
  }

  private fun emit(screen: String, minimum: Long) {
    if (elapsed < minimum) return
    val fields = counter.fields(elapsed)
    counter.reset()
    elapsed = 0
    if (fields != null) Analytics.perf("perf_frames", fields, screen)
  }
}

/** Foreground time and connection round trips, for the activity (main thread only). */
object Perf {
  private val visit = VisitMeter { SystemClock.elapsedRealtime() }
  private val link = LinkMeter { SystemClock.elapsedRealtime() }

  fun visitStart() { if (Analytics.healthActive) visit.start() }

  fun visitTick() { visit.tick()?.let { send("perf_visit", mapOf("activeMs" to it, "reason" to "interval")) } }

  /** [closing]: the activity is finishing rather than going to the background. */
  fun visitStop(closing: Boolean) {
    visit.stop()?.let { send("perf_visit", mapOf("activeMs" to it, "reason" to if (closing) "close" else "background")) }
  }

  /** One round trip from the connection's ping probe. */
  fun ping(route: String, ms: Double) {
    if (!Analytics.healthActive) return
    link.sample(route, ms)?.let { send("perf_link", it) }
  }

  fun reconnect() { if (Analytics.healthActive) link.reconnect() }

  fun linkTick() { link.tick()?.let { send("perf_link", it) } }

  fun linkFlush() { link.flush()?.let { send("perf_link", it) } }

  /** Crash reports (or Usage data) went off: nothing measured before is reported later. */
  fun reset() { visit.reset(); link.reset() }

  private fun send(name: String, fields: Map<String, Any>) = Analytics.perf(name, fields)
}
