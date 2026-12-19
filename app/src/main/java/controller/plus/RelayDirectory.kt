package controller.plus

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The relays this app may use: controller.plus, relays named at build time, and every relay in the
 * latest list from https://controller.plus/api/relays, so a relay in a new region needs no app update.
 * Only that address over HTTPS adds relays, never a QR code, a computer, a game or a relay.
 * The list is saved, so it survives restarts. It is fetched again when it is older than its
 * maxAgeSeconds, and at once (at most once a minute) when something names a relay not trusted yet.
 * A failed fetch keeps the saved list.
 */
class RelayDirectory(
  private val saved: SharedPreferences?,
  private val fetcher: Fetcher,
  /** Wall time, for the saved list's age across restarts. */
  private val wallClock: () -> Long = System::currentTimeMillis,
  /** Monotonic time, for the once-a-minute limits. */
  private val clock: () -> Long = SystemClock::elapsedRealtime,
  private val buildList: String = BuildConfig.TRUSTED_RELAY_ORIGINS,
) {
  /** One GET of the list: calls back once with the body of a 200 answer, or null. */
  fun interface Fetcher { fun fetch(done: (String?) -> Unit) }

  /** A checked list: relay origins (https only), how long it stays fresh, and when it was fetched. */
  data class Listing(val origins: List<String>, val maxAgeSeconds: Long, val fetchedAt: Long)

  companion object {
    const val URL = "https://controller.plus/api/relays"
    const val DEFAULT_MAX_AGE_SECONDS = 21_600L
    const val MAX_RELAYS = 64
    const val INTERVAL_MS = 60_000L
    const val TIMEOUT_SECONDS = 5L
    const val MAX_BYTES = 65_536L
    private const val KEY = "directory"
    private val ID = Regex("^[a-z0-9-]{1,32}$")
    private val REGION = Regex("^[a-z-]{1,16}$")

    /** "https://host[:port]" for an https origin with nothing after the host, else null. */
    fun httpsOrigin(raw: Any?): String? {
      if (raw !is String || raw.length > 255 || raw != raw.trim()) return null
      return RemoteLink.normalizeOrigin(raw)?.takeIf { it.startsWith("https://") }
    }

    private fun name(value: Any?): Boolean = value == null || value is String && value.isNotEmpty() &&
      value.codePointCount(0, value.length) <= 40 && value.none { Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() }

    /** The valid relays of a version 1 answer (at most 64), or null for anything else. */
    fun parse(body: String, fetchedAt: Long): Listing? {
      val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
      val version = o.opt("v")
      if (version !is Number || version.toDouble() != 1.0) return null
      val list = o.opt("relays") as? JSONArray ?: return null
      val origins = LinkedHashSet<String>()
      for (i in 0 until list.length()) {
        if (origins.size >= MAX_RELAYS) break
        val r = list.opt(i) as? JSONObject ?: continue
        val id = r.opt("id") as? String
        val region = r.opt("region") as? String
        if (id == null || !ID.matches(id) || region == null || !REGION.matches(region) || !name(r.opt("name"))) continue
        origins.add(httpsOrigin(r.opt("origin")) ?: continue)
      }
      val age = (o.opt("maxAgeSeconds") as? Number)?.toDouble()?.takeIf { it >= 60 && it <= 604_800 }?.toLong() ?: DEFAULT_MAX_AGE_SECONDS
      return Listing(origins.toList(), age, fetchedAt)
    }

    /** GET the list with a 5-second limit for the whole call, refusing redirects and large answers. */
    fun http(url: String = URL, base: OkHttpClient = OkHttpClient()): Fetcher {
      val client = base.newBuilder().callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
      return Fetcher { done ->
        val once = AtomicBoolean()
        val finish = { body: String? -> if (once.compareAndSet(false, true)) done(body) }
        try {
          val request = Request.Builder().url(url).header("Accept", "application/json").build()
          client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = finish(null)
            override fun onResponse(call: Call, response: Response) {
              finish(try { response.use { r -> if (r.code == 200) r.body?.source()?.let(::read) else null } } catch (_: Exception) { null })
            }
          })
        } catch (_: Exception) { finish(null) }
      }
    }

    private fun read(source: BufferedSource): String? = if (source.request(MAX_BYTES + 1)) null else source.buffer.readUtf8()

    @Volatile private var shared: RelayDirectory? = null
    /** The app's one directory; it keeps only the preferences, never the context. */
    fun shared(context: Context): RelayDirectory = shared ?: synchronized(this) {
      shared ?: RelayDirectory(context.getSharedPreferences("relays", Context.MODE_PRIVATE),
        BuildConfig.RELAY_DIRECTORY_URL.takeIf { it.isNotEmpty() }?.let { http(it) } ?: Fetcher { it(null) }).also { shared = it }
    }
    /** The shared directory's relays, for checks made without a session. */
    fun sharedOrigins(): List<String> = shared?.origins() ?: emptyList()
  }

  private val lock = Any()
  @Volatile private var listing: Listing? = load()
  private var fetching = false
  private val waiting = mutableListOf<() -> Unit>()
  private var lastDemand: Long? = null
  private var lastRefresh: Long? = null

  /** The relays from the latest list (https origins). */
  fun origins(): List<String> = listing?.origins ?: emptyList()
  val fetchedAt: Long? get() = listing?.fetchedAt

  /** controller.plus, a relay named at build time, or a relay from the latest list. */
  fun trusted(origin: String): Boolean = RemoteLink.allowed(origin, buildList, origins())

  /** At launch and back in front: fetch when the saved list is missing or older than its max age. */
  fun refreshIfStale() {
    val now = wallClock()
    val current = listing
    if (current != null && now >= current.fetchedAt && now - current.fetchedAt < current.maxAgeSeconds * 1000) return
    synchronized(lock) {
      if (fetching || recent(lastRefresh)) return
      lastRefresh = clock()
      fetching = true
    }
    fetch()
  }

  /**
   * done(true) when [origin] is trusted. A relay not trusted yet starts one fetch at once (or joins the
   * one under way), at most one a minute, and is checked again when it ends. Calls back on any thread.
   */
  fun ensure(origin: String, done: (Boolean) -> Unit) {
    if (trusted(origin)) { done(true); return }
    // Only https relays come from the list: nothing to fetch for anything else.
    if (httpsOrigin(origin) == null) { done(false); return }
    val begin: Boolean
    synchronized(lock) {
      if (fetching) { waiting.add { done(trusted(origin)) }; return }
      if (recent(lastDemand)) begin = false else {
        lastDemand = clock()
        fetching = true
        waiting.add { done(trusted(origin)) }
        begin = true
      }
    }
    if (begin) fetch() else done(false)
  }

  private fun recent(at: Long?): Boolean {
    val now = clock()
    return at != null && now >= at && now - at < INTERVAL_MS
  }

  private fun fetch() {
    val once = AtomicBoolean()
    val finish = { body: String? ->
      if (once.compareAndSet(false, true)) {
        body?.let { parse(it, wallClock()) }?.let { listing = it; save(it) }
        val calls = synchronized(lock) { fetching = false; waiting.toList().also { waiting.clear() } }
        calls.forEach { it() }
      }
    }
    try { fetcher.fetch(finish) } catch (_: Exception) { finish(null) }
  }

  private fun load(): Listing? = runCatching {
    val o = JSONObject(saved?.getString(KEY, null) ?: return null)
    val list = o.getJSONArray("origins")
    val origins = (0 until list.length()).mapNotNull { httpsOrigin(list.opt(it)) }.distinct().take(MAX_RELAYS)
    val age = o.optLong("maxAgeSeconds", DEFAULT_MAX_AGE_SECONDS).takeIf { it in 60..604_800 } ?: DEFAULT_MAX_AGE_SECONDS
    Listing(origins, age, o.getLong("fetchedAt"))
  }.getOrNull()

  private fun save(l: Listing) {
    saved?.edit()?.putString(KEY, JSONObject().put("v", 1).put("origins", JSONArray(l.origins))
      .put("maxAgeSeconds", l.maxAgeSeconds).put("fetchedAt", l.fetchedAt).toString())?.apply()
  }
}
