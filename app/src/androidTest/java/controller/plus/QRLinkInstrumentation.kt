package controller.plus

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * The computer's QR code as a controller.plus link on the device (QR-LINK-CONTRACT sections 2 and 5),
 * with Android's own URL parser, real sockets and the real activity:
 * - parsing: a /j link and the older link with the same fields give the same pairing; the older
 *   link's refusals and hostile `local` values refuse a /j link; what Controller+ 1.13 reads from a
 *   /j link (controller.plus as the computer, the relay fields as its way in);
 * - joining (a session, stubs on 127.0.0.1): a /j link reaches the computer at `local`; off the Wi-Fi
 *   it joins through the relay; 1.13's reading joins through the relay after its first try hangs;
 * - opening: the verified link filter (approved for this debug build with pm set-app-links, as
 *   verification approves the store build) opens the app from a cold start, in front and from the
 *   background, and it joins exactly as a scan does (qr_scan via link), on one controller screen; off
 *   the Wi-Fi through the relay; once (a recreated screen does not join again); an older link or a
 *   broken /j link from outside never joins, and the broken one says so (S2).
 * Pictures go to files/qr-link.
 *
 * Build with -PanalyticsUrl= -PrelayDirectoryUrl= (nothing goes to controller.plus), then
 * am instrument -w -r debug.controller.plus.test/controller.plus.QRLinkInstrumentation
 */
class QRLinkInstrumentation : Instrumentation() {
  private val checks = mutableListOf<String>()
  private val failures = mutableListOf<String>()
  private val notes = JSONObject()
  private lateinit var folder: File
  override fun onCreate(args: Bundle?) { super.onCreate(args); start() }
  private fun <T> main(work: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(work) }; return r!!.getOrThrow() }
  private fun shell(cmd: String) = uiAutomation.executeShellCommand(cmd).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }.trim()
  private fun await(label: String, ms: Long = 15_000, ready: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; while (SystemClock.uptimeMillis() < end) { if (ready()) return; SystemClock.sleep(50) }; error("Timed out: $label") }
  private fun case(name: String, work: () -> Unit) { try { work(); checks.add(name) } catch (t: Throwable) { failures.add("$name: ${t.message ?: t}") } }
  private fun settle(ms: Long = 400) { waitForIdleSync(); SystemClock.sleep(ms); waitForIdleSync() }
  private fun capture(name: String) { val b = uiAutomation.takeScreenshot() ?: error("No screenshot"); File(folder, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; b.recycle() }
  private fun get(o: Any, key: String): Any? = o.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(o)

  private companion object {
    const val COMPUTER = 49351
    const val RELAY = 49352
    /** Nothing listens here: a computer the phone cannot reach (another network). */
    const val CLOSED = 49353
    /** Takes connections and never answers, as controller.plus does on a port it does not serve. */
    const val HANG = 49354
    /** Nothing listens: usage data waits in the queue to be read. */
    const val EVENTS = 49355
    val TOKEN = "k".repeat(43)
    val PIN = "a1".repeat(32)
    val KEY = "Q".repeat(43)
    val RELAY_TOKEN = "r".repeat(43)
  }

  /** Fields as a desktop writes them (URLSearchParams escapes ':' as %3A and '~' as %7E). */
  private fun fields(vararg f: Pair<String, String>) = f.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
  private fun j(vararg f: Pair<String, String>) = "https://controller.plus/j#" + fields(*f)
  private fun older(origin: String, vararg f: Pair<String, String>) = "$origin/join#" + fields(*f)

  /** A computer or relay on 127.0.0.1: it records each request path and hello, welcomes the phone with the gamepad and answers pings. */
  private class Stub(port: Int, private val route: String) {
    private val server = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
    val hellos = CopyOnWriteArrayList<JSONObject>()
    val paths = CopyOnWriteArrayList<String>()
    init { thread(isDaemon = true) { while (!server.isClosed) runCatching { val s = server.accept(); thread(isDaemon = true) { serve(s) } } } }
    private fun write(s: Socket, payload: ByteArray, first: Int = 0x81) = synchronized(s) {
      val out = s.getOutputStream(); out.write(first)
      if (payload.size < 126) out.write(payload.size) else { out.write(126); out.write(payload.size shr 8); out.write(payload.size and 255) }
      out.write(payload); out.flush()
    }
    private fun serve(s: Socket) = runCatching {
      s.use {
        val input = s.getInputStream(); val header = StringBuilder()
        while (!header.endsWith("\r\n\r\n")) { val b = input.read(); if (b < 0) return@use; header.append(b.toChar()); check(header.length < 16384) }
        paths.add(header.lines().first().split(' ').getOrElse(1) { "" })
        val key = header.lines().first { it.startsWith("Sec-WebSocket-Key:", true) }.substringAfter(':').trim()
        val accept = android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()), android.util.Base64.NO_WRAP)
        s.getOutputStream().write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
        fun bytes(n: Int) = ByteArray(n).also { a -> var o = 0; while (o < n) { val c = input.read(a, o, n - o); check(c > 0); o += c } }
        while (!s.isClosed) {
          val first = input.read(); if (first < 0) break; val second = input.read(); if (second < 0) break
          var length = second and 127
          if (length == 126) length = (input.read() shl 8) or input.read()
          check(length in 0..65535)
          val mask = if (second and 128 != 0) bytes(4) else null; val payload = bytes(length)
          if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
          if (first and 15 == 8) break
          // OkHttp pings every 15 s and fails a socket whose pong does not come.
          if (first and 15 == 9) { write(s, payload, 0x8A); continue }
          if (first and 15 != 1) continue
          val f = runCatching { JSONObject(String(payload)) }.getOrNull() ?: continue
          when (f.optString("type")) {
            "ping" -> write(s, JSONObject().put("v", 1).put("type", "pong").put("at", f.opt("at")).toString().toByteArray())
            "hello" -> {
              hellos.add(f)
              write(s, JSONObject().put("v", 1).put("type", "welcome").put("playerId", "p1").put("connection", JSONObject().put("route", route)).toString().toByteArray())
              write(s, JSONObject().put("v", 1).put("type", "view").put("view", JSONObject().put("kind", "gamepad")).toString().toByteArray())
            }
          }
        }
      }
    }
    fun rooms() = hellos.map { it.optString("room") }
    fun close() = runCatching { server.close() }
  }

  /** Takes each connection and holds it without a byte in answer. */
  private class Hang(port: Int) {
    private val server = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
    private val held = CopyOnWriteArrayList<Socket>()
    val accepted = AtomicInteger()
    init { thread(isDaemon = true) { while (!server.isClosed) runCatching { held.add(server.accept()); accepted.incrementAndGet() } } }
    fun close() { runCatching { server.close() }; held.forEach { runCatching { it.close() } } }
  }

  // The real activity, as Android opens it

  private val mains = CopyOnWriteArrayList<MainActivity>()
  private val resumed = CopyOnWriteArrayList<MainActivity>()
  private val stopped = CopyOnWriteArrayList<MainActivity>()
  private val created = CopyOnWriteArrayList<String>()
  private val lifecycle = object : Application.ActivityLifecycleCallbacks {
    override fun onActivityCreated(a: Activity, state: Bundle?) { created.add(a.javaClass.simpleName); if (a is MainActivity) mains.add(a) }
    override fun onActivityStarted(a: Activity) { stopped.remove(a) }
    override fun onActivityResumed(a: Activity) { if (a is MainActivity) resumed.add(a) }
    override fun onActivityPaused(a: Activity) { resumed.remove(a) }
    override fun onActivityStopped(a: Activity) { if (a is MainActivity) stopped.add(a) }
    override fun onActivitySaveInstanceState(a: Activity, state: Bundle) {}
    override fun onActivityDestroyed(a: Activity) { mains.remove(a); resumed.remove(a); stopped.remove(a) }
  }
  private fun session(a: MainActivity) = get(a, "session") as ControllerSession
  private fun ready(a: MainActivity) = main { session(a).connectionState == ControllerSession.ConnectionState.READY }
  /** Opened as the camera opens a scanned link: an implicit VIEW intent, resolved by the link filter. */
  private fun open(link: String, wait: Boolean = true): String {
    check(!link.contains(' ')) { "A link with a space cannot pass through am" }
    return shell("am start${if (wait) " -W" else ""} -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d $link")
  }
  private fun finishAll() { for (a in mains.toList()) main { a.finish() }; await("no controller screen") { mains.isEmpty() } }
  private fun inFront(a: MainActivity) = a in resumed && main { a.hasWindowFocus() }
  private fun clearSecure(a: MainActivity) = main { a.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }

  private val analytics = Analytics::class.java
  private fun queue() = analytics.getDeclaredField("queue").apply { isAccessible = true }.get(Analytics) as EventQueue
  /** Every queued event (a saved queue loaded at launch may hold more than one batch). */
  private fun events(): List<JSONObject> = main {
    (EventQueue::class.java.getDeclaredField("entries").apply { isAccessible = true }.get(queue()) as List<*>)
      .map { e -> e!!.javaClass.getDeclaredField("event").apply { isAccessible = true }.get(e) as JSONObject }
  }
  /** Usage data on, sent nowhere (nothing listens on EVENTS), so the queue keeps every event to read. */
  private fun recordEvents() = main {
    analytics.getDeclaredField("endpoint").apply { isAccessible = true }.set(Analytics, "http://127.0.0.1:$EVENTS/events")
    analytics.getDeclaredField("install").apply { isAccessible = true }.set(Analytics, "00000000000000000000000000000009")
    Analytics.enabled = true; queue().clear()
  }

  private fun parsing() {
    val desktop = listOf("room" to "C093C0", "token" to TOKEN, "tlsPort" to "47613", "pin" to PIN, "key" to KEY, "relay" to "RELAY9~$RELAY_TOKEN", "name" to "Kaan's MacBook")
    case("A /j link and the older link with the same fields give the same pairing (secure port, key, relay, another relay, a path, an offline computer, a DNS name)") {
      val sets = listOf(
        desktop,
        listOf("room" to "C093C0", "token" to TOKEN, "tlsPort" to "47613", "pin" to PIN, "key" to KEY),
        listOf("room" to "C093C0", "token" to TOKEN, "relay" to "RELAY9~$RELAY_TOKEN"),
        listOf("room" to "C093C0", "token" to TOKEN, "tlsPort" to "47613", "pin" to PIN, "relay" to "RELAY9~$RELAY_TOKEN", "relayorigin" to "https://relay.example"),
        listOf("room" to "C093C0", "token" to TOKEN, "path" to "/relay/ws"),
        listOf("room" to "C093C0", "token" to TOKEN),
      )
      var compared = 0
      for (local in listOf("192.168.1.23:47612", "kaans-mac.local:47612")) for (set in sets) {
        val viaJ = Pairing.parse(j(*(listOf("v" to "1", "local" to local) + set).toTypedArray()))
        val viaOlder = Pairing.parse(older("http://$local", *(listOf("v" to "1") + set).toTypedArray()))
        check(viaJ == viaOlder) { "$local $set:\n$viaJ\n$viaOlder" }
        compared++
      }
      val p = Pairing.parse(j(*(listOf("v" to "1", "local" to "192.168.1.23:47612") + desktop).toTypedArray()))
      check(p.endpoint == "wss://192.168.1.23:47613/ws" && p.origin == "http://192.168.1.23:47612") { "${p.endpoint} ${p.origin}" }
      check(p.fingerprint == PIN && p.keyPin == KEY && p.room == "C093C0" && p.token == TOKEN)
      check(p.remote == RemoteLink("RELAY9", RELAY_TOKEN, "https://controller.plus")) { "${p.remote}" }
      val plain = Pairing.parse(j("v" to "1", "local" to "192.168.1.23:47612", "room" to "C093C0", "token" to TOKEN))
      check(plain.endpoint == "ws://192.168.1.23:47612/ws" && plain.fingerprint == null && plain.remote == null) { plain.toString() }
      notes.put("pairs compared", compared)
    }
    case("A /j link gets every refusal the older link gets, and hostile local values refuse it") {
      val good = listOf("v" to "1", "local" to "192.168.1.23:47612", "room" to "C093C0", "token" to TOKEN, "tlsPort" to "47613", "pin" to PIN)
      check(runCatching { Pairing.parse(j(*good.toTypedArray())) }.isSuccess)
      fun with(key: String, value: String?) = good.mapNotNull { (k, v) -> if (k == key) value?.let { k to it } else k to v }
      val refused = mutableListOf(
        j(*with("v", "2").toTypedArray()), j(*with("room", "c093c0").toTypedArray()), j(*with("room", "A".repeat(13)).toTypedArray()),
        j(*with("token", "k".repeat(19)).toTypedArray()), j(*with("room", null).toTypedArray()), j(*with("token", null).toTypedArray()),
        j(*with("pin", null).toTypedArray()), j(*with("tlsPort", null).toTypedArray()), j(*with("pin", "z".repeat(64)).toTypedArray()),
        j(*(good + ("key" to "Q".repeat(42))).toTypedArray()), j(*(with("pin", null).filter { it.first != "tlsPort" } + ("key" to KEY)).toTypedArray()),
        j(*(good + ("path" to "//evil.example")).toTypedArray()), j(*good.toTypedArray()) + "&room=C093C1", j(*good.toTypedArray()) + "&local=10.0.0.9%3A80",
        j(*with("local", null).toTypedArray()), j(*good.toTypedArray()) + "#&room=C093C1", "https://controller.plus/j",
      )
      for (local in listOf("192.168.1.23", "192.168.1.23:0", "192.168.1.23:65536", "evil@192.168.1.23:80", "192.168.1.23:80/ws", "192.168.1.23:80?x",
        "192.168.1.23:80#x", " 192.168.1.23:80", "[::1]:80", "256.1.1.1:80", "1.2.3:80", "01.2.3.4:80", "0x7f000001:80", "evil_host:80", "-evil:80", "evil.example.:80",
        "192.168.1.23:80\r\nHost: evil", "http://192.168.1.23:80"))
        refused.add(j(*with("local", local).toTypedArray()))
      refused.add(j(*good.filter { it.first != "local" }.toTypedArray()) + "&local=192.168.1.23%253A80")
      for (link in refused) check(runCatching { Pairing.parse(link) }.isFailure) { "accepted $link" }
      notes.put("refused links", refused.size)
    }
    case("Controller+ 1.13 reads a /j link as controller.plus, whose try fails, with the relay fields as its way in") {
      val link = j(*(listOf("v" to "1", "local" to "192.168.1.23:47612") + desktop).toTypedArray())
      val old = Pairing.fromLink(link)
      check(old.endpoint == "wss://controller.plus:47613/ws" && old.origin == "https://controller.plus") { "${old.endpoint} ${old.origin}" }
      // Pinned to the computer's certificate, which controller.plus never presents.
      check(old.fingerprint == PIN)
      check(old.remote == RemoteLink("RELAY9", RELAY_TOKEN, "https://controller.plus")) { "${old.remote}" }
      // Without its secure port the 1.13 try goes to controller.plus's own /ws (hosted games), which does not know the room.
      val plain = Pairing.fromLink(j("v" to "1", "local" to "192.168.1.23:47612", "room" to "C093C0", "token" to TOKEN, "relay" to "RELAY9~$RELAY_TOKEN"))
      check(plain.endpoint == "wss://controller.plus/ws" && plain.fingerprint == null && plain.remote != null) { plain.toString() }
      notes.put("1.13 reading", JSONObject().put("secure", old.endpoint).put("without secure port", plain.endpoint).put("relay", old.remote.toString()))
    }
  }

  private fun joining(computer: Stub, relay: Stub, hang: Hang) {
    val directory = RelayDirectory(null, { it(null) }, buildList = "http://127.0.0.1:$RELAY")
    val session = main { ControllerSession(targetContext, ComputerStore(targetContext, SeatStore(targetContext, "qrlink-secrets"), SeatStore(targetContext, "qrlink-seats")), directory) }
    fun state() = main { session.connectionState }
    fun reset() { main { session.close() }; computer.hellos.clear(); computer.paths.clear(); relay.hellos.clear(); relay.paths.clear() }
    try {
      case("A /j link joins the computer at its local address (an offline computer: no relay fields)") {
        main { session.join(j("v" to "1", "local" to "127.0.0.1:$COMPUTER", "room" to "SESS01", "token" to TOKEN), "QR link") }
        await("ready") { state() == ControllerSession.ConnectionState.READY }
        check(computer.rooms() == listOf("SESS01") && computer.hellos[0].optString("token") == TOKEN) { "${computer.hellos}" }
        check(computer.paths == listOf("/ws")) { "${computer.paths}" }
        check(relay.hellos.isEmpty())
        reset()
      }
      case("Off the Wi-Fi a /j link joins through its relay fields") {
        main { session.join(j("v" to "1", "local" to "127.0.0.1:$CLOSED", "room" to "SESS02", "token" to TOKEN, "relay" to "RELAY2~$RELAY_TOKEN", "relayorigin" to "http://127.0.0.1:$RELAY"), "QR link") }
        await("ready on the relay") { state() == ControllerSession.ConnectionState.READY }
        check(relay.rooms() == listOf("RELAY2") && relay.hellos[0].optString("token") == RELAY_TOKEN) { "${relay.hellos}" }
        check(relay.paths == listOf("/relay/ws")) { "${relay.paths}" }
        check(computer.hellos.isEmpty())
        check(main { get(session, "fellBack") } == true)
        reset()
      }
      case("Controller+ 1.13's reading of a /j link joins through the relay once its first try hangs") {
        // 1.13 takes the link's own origin as the computer and ignores local. Here that origin is a
        // stand-in for controller.plus that holds the connection without answering; 1.14 reads a link
        // whose host is not controller.plus the same way, so this is 1.13's path.
        val began = SystemClock.uptimeMillis()
        main {
          session.join("https://127.0.0.1:$HANG/j#" + fields("v" to "1", "local" to "127.0.0.1:$COMPUTER", "room" to "SESS03", "token" to TOKEN,
            "tlsPort" to "$HANG", "pin" to PIN, "key" to KEY, "relay" to "RELAY3~$RELAY_TOKEN", "relayorigin" to "http://127.0.0.1:$RELAY"), "QR link")
        }
        await("ready on the relay") { state() == ControllerSession.ConnectionState.READY }
        val took = SystemClock.uptimeMillis() - began
        check(relay.rooms() == listOf("RELAY3")) { "${relay.hellos}" }
        check(computer.hellos.isEmpty()) { "1.13 never uses local" }
        check(hang.accepted.get() > 0) { "the stand-in was not tried first" }
        check(took >= FALLBACK_MS) { "joined after $took ms" }
        notes.put("1.13 relay join ms", took)
        reset()
      }
      // A computer this phone already paired with (same certificate pin), for the next two cases.
      val computers = session.computers
      fun remember(relayAddress: Boolean) {
        computers.all().forEach { computers.remove(it.id) }
        computers.save(RememberedComputer("qrlink-pc", "QR link PC", "macOS", "10.9.9.9", 49340, "/ws", PIN, "http://10.9.9.9:49339", 0,
          if (relayAddress) "http://127.0.0.1:$RELAY" else null, if (relayAddress) "c".repeat(22) else null), "s".repeat(43))
      }
      case("Controller+ 1.13 with the computer remembered: a /j link saves controller.plus:<tlsPort> as its address, then joins by its relay address, never the link's relay room; with no relay address saved it cannot join") {
        // 1.13's reading of a /j link: "localhost" stands for controller.plus (the link's origin), HANG for the tlsPort there.
        val link = "https://localhost:$HANG/j#" + fields("v" to "1", "local" to "127.0.0.1:$COMPUTER", "room" to "MEM113", "token" to TOKEN,
          "tlsPort" to "$HANG", "pin" to PIN, "key" to KEY, "relay" to "RELAYM~$RELAY_TOKEN", "relayorigin" to "http://127.0.0.1:$RELAY")
        remember(relayAddress = true)
        main { session.join(link, "QR link") }
        await("a computer join on the relay") { relay.hellos.isNotEmpty() }
        val saved = computers.all().single()
        check(saved.host == "localhost" && saved.port == HANG) { "saved ${saved.host}:${saved.port}" }
        val hello = relay.hellos[0]
        check(hello.optJSONObject("computer")?.optString("id") == "c".repeat(22) && !hello.has("room")) { "relay hello $hello" }
        check(computer.hellos.isEmpty())
        reset()
        remember(relayAddress = false)
        main { session.join(link, "QR link") }
        SystemClock.sleep(FALLBACK_MS + 4000)
        check(relay.hellos.isEmpty()) { "relay hellos ${relay.hellos}" }
        check(computer.hellos.isEmpty())
        check(state() != ControllerSession.ConnectionState.READY)
        check(computers.all().single().let { it.host == "localhost" && it.port == HANG }) { "saved ${computers.all()}" }
        notes.put("1.13 remembered computer", "address saved as the link's origin and tlsPort; relay address used when saved, else no join")
        reset()
      }
      case("Controller+ 1.14 with the computer remembered: a /j link saves the computer's own address from local") {
        remember(relayAddress = false)
        main { session.join(j("v" to "1", "local" to "127.0.0.1:$COMPUTER", "room" to "MEM114", "token" to TOKEN, "tlsPort" to "$CLOSED", "pin" to PIN, "key" to KEY), "QR link") }
        await("saved") { computers.all().single().host != "10.9.9.9" }
        val saved = computers.all().single()
        check(saved.host == "127.0.0.1" && saved.port == CLOSED) { "saved ${saved.host}:${saved.port}" }
        reset()
        computers.all().forEach { computers.remove(it.id) }
      }
    } finally { runCatching { main { session.close() } } }
  }

  private fun opening(computer: Stub, relay: Stub) {
    val pkg = targetContext.packageName
    // Two apps verified for the link would split it: the store build must not be on this device.
    val owners = shell("pm list packages controller.plus").lines().map { it.trim().removePrefix("package:") }.filter { it == "controller.plus" }
    check(owners.isEmpty()) { "Uninstall controller.plus first: it also takes controller.plus/j links" }
    case("The link filter declares controller.plus/j for verification: unverified it opens elsewhere; approved, it opens the app and other controller.plus pages do not") {
      // As startActivity resolves a link (MATCH_DEFAULT_ONLY), before and after the approval verification gives the store build.
      fun resolve() = shell("pm resolve-activity --brief --query-flags 0x10000 -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://controller.plus/j")
      shell("pm set-app-links --package $pkg 0 controller.plus")
      val unverified = resolve()
      notes.put("resolve /j unverified", unverified)
      check(!unverified.contains("$pkg/")) { "an unverified link opened the app: $unverified" }
      shell("pm set-app-links --package $pkg 2 controller.plus")
      val links = shell("pm get-app-links $pkg")
      notes.put("get-app-links", links)
      check(links.contains("controller.plus: approved")) { links }
      val resolved = resolve()
      notes.put("resolve /j approved", resolved)
      check(resolved.contains("$pkg/controller.plus.JoinLinkActivity")) { resolved }
      for (page in listOf("https://controller.plus/", "https://controller.plus/join", "https://controller.plus/jobs", "https://controller.plus/j/", "http://controller.plus/j")) {
        val found = shell("pm query-activities --brief -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d $page")
        check(!found.contains(pkg)) { "$page opens the app: $found" }
      }
    }
    case("Opened by its link from a cold start, the app joins as a scan does: one controller screen, qr_scan via link") {
      finishAll()
      created.clear(); recordEvents()
      val out = open(j("v" to "1", "local" to "127.0.0.1:$COMPUTER", "room" to "COLD01", "token" to TOKEN, "name" to "Kaan's MacBook"))
      notes.put("am start (cold)", out)
      await("hello") { "COLD01" in computer.rooms() }
      await("one controller screen in front") { mains.size == 1 && inFront(mains[0]) }
      check(created.take(2) == listOf("JoinLinkActivity", "MainActivity")) { "opened by ${created}: $out" }
      val a = mains[0]
      await("playing") { ready(a) }
      check(events().any { it.optString("n") == "qr_scan" && it.optJSONObject("p")?.optString("via") == "link" }) { "${events()}" }
      // After the mode's name has shown on the LCD: the player and the route.
      clearSecure(a); settle(5000); capture("link-opened-cold-joined")
    }
    case("In front, a new link joins its game on the same controller screen") {
      val a = mains.single()
      created.clear()
      open(j("v" to "1", "local" to "127.0.0.1:$COMPUTER", "room" to "WARM01", "token" to TOKEN))
      await("hello") { "WARM01" in computer.rooms() }
      await("playing") { ready(a) && inFront(a) }
      check(mains.single() === a) { "${mains.size} controller screens" }
      check("MainActivity" !in created) { "a second controller screen: $created" }
    }
    case("From the background, a link joins at once on the same controller screen, without first reconnecting to the game it left") {
      val a = mains.single()
      shell("input keyevent KEYCODE_HOME")
      await("in the background") { a in stopped }
      settle(600)
      val before = computer.hellos.size
      open(j("v" to "1", "local" to "127.0.0.1:$COMPUTER", "room" to "BACK01", "token" to TOKEN))
      await("hello") { "BACK01" in computer.rooms() }
      await("playing in front") { ready(a) && inFront(a) }
      val since = computer.rooms().drop(before)
      check(since.first() == "BACK01" && "WARM01" !in since) { "after the link: $since" }
      check(mains.single() === a)
    }
    case("Off the Wi-Fi, the opened link joins through the relay") {
      val a = mains.single()
      open(j("v" to "1", "local" to "127.0.0.1:$CLOSED", "room" to "AWAY01", "token" to TOKEN, "relay" to "AWAY02~$RELAY_TOKEN", "relayorigin" to "http://127.0.0.1:$RELAY"))
      await("relay hello") { "AWAY02" in relay.rooms() }
      await("playing") { ready(a) && inFront(a) }
      check(mains.single() === a)
      clearSecure(a); settle(1800); capture("link-opened-relay-joined")
    }
    case("A recreated controller screen does not join its link again") {
      val a = mains.single()
      val hellos = computer.hellos.size + relay.hellos.size
      main { a.recreate() }
      await("recreated") { mains.size == 1 && mains[0] !== a && inFront(mains[0]) }
      SystemClock.sleep(3000)
      check(computer.hellos.size + relay.hellos.size == hellos) { "joined again: ${computer.rooms()} ${relay.rooms()}" }
    }
    case("An older link or a broken /j link from outside never joins; the broken one says it is not a Controller+ code (S2)") {
      val a = mains.single()
      val hellos = computer.hellos.size
      // Explicit intents reach the screens without the filter: only a /j link is taken from outside.
      shell("am start -W -f 0x34000000 -n $pkg/controller.plus.MainActivity -a android.intent.action.VIEW -d " + older("http://127.0.0.1:$COMPUTER", "v" to "1", "room" to "OLD001", "token" to TOKEN))
      shell("am start -W -n $pkg/controller.plus.JoinLinkActivity -a android.intent.action.VIEW -d " + older("http://127.0.0.1:$COMPUTER", "v" to "1", "room" to "OLD002", "token" to TOKEN))
      SystemClock.sleep(2500)
      check(computer.hellos.size == hellos) { "an older link joined: ${computer.rooms()}" }
      check(mains.single() === a)
      // Without -W: am returns before the screen is back, and the LCD's first page lasts NoticeReader.PAGE_MS.
      open(j("v" to "1", "local" to "evil@127.0.0.1:$COMPUTER", "room" to "BAD001", "token" to TOKEN), wait = false)
      await("S2") { main { session(a).linkStatus?.code } == "S2" }
      await("in front") { inFront(a) }
      clearSecure(a); SystemClock.sleep(600); capture("link-broken-not-a-code-1")
      SystemClock.sleep(NoticeReader.PAGE_MS); capture("link-broken-not-a-code-2")
      check(computer.hellos.size == hellos) { "a broken link joined: ${computer.rooms()}" }
    }
    case("ENTER CODE takes the /j link controller.plus returns for a code: the panel's check passes, it names the computer and joins as a typed code does") {
      val a = mains.single()
      val link = j("v" to "1", "local" to "127.0.0.1:$COMPUTER", "room" to "CODE01", "token" to TOKEN, "name" to "Kaan's MacBook")
      val found = mutableListOf<String>()
      val entry = JoinCodeEntry({ _, done -> done(JoinCode.Outcome.Found(link)); {} }, { runCatching { Pairing.parse(it) }.isSuccess }, { _, _ -> })
      entry.onFound = { found.add(it) }
      main { entry.edit("HJ59B2"); entry.submit() }
      check(found == listOf(link)) { "found $found: ${entry.message}" }
      check(entry.message == JoinCode.Message.joining("Kaan's MacBook") && entry.message.startsWith("JOINING KAAN'S MACBOOK")) { entry.message }
      main { a.javaClass.getDeclaredMethod("joinByCode", String::class.java).apply { isAccessible = true }.invoke(a, link) }
      await("hello") { "CODE01" in computer.rooms() }
      await("playing") { ready(a) }
    }
  }

  override fun onStart() {
    super.onStart()
    val result = Bundle(); var code = Activity.RESULT_CANCELED
    val app = targetContext.applicationContext as Application
    val kept = listOf("modes", "controller", "press-feedback", "remote", MainActivity::class.java.name).associateWith { targetContext.getSharedPreferences(it, 0).all.toMap() }
    val endpoint = analytics.getDeclaredField("endpoint").apply { isAccessible = true }
    val install = analytics.getDeclaredField("install").apply { isAccessible = true }
    val oldEndpoint = endpoint.get(Analytics); val oldInstall = install.get(Analytics)
    // Settings › Usage data as saved (Analytics.enabled reads false until the first screen starts it):
    // on for this run, put back exactly afterwards.
    val usage = targetContext.getSharedPreferences("analytics", 0)
    val savedUsage = usage.all["enabled"] as? Boolean
    usage.edit().putBoolean("enabled", true).commit()
    // Every controller screen this run opens trusts the relay on 127.0.0.1 (as a relay from the list).
    val sharedRelays = RelayDirectory::class.java.getDeclaredField("shared").apply { isAccessible = true }
    val oldRelays = sharedRelays.get(null)
    val computer = Stub(COMPUTER, "local"); val relay = Stub(RELAY, "relay"); val hang = Hang(HANG)
    try {
      check(UsageBuild.endpoint(BuildConfig.ANALYTICS_URL_SET, BuildConfig.ANALYTICS_URL_OPTION, BuildConfig.OFFICIAL_ANALYTICS_URL) == null && BuildConfig.RELAY_DIRECTORY_URL.isEmpty()) { "Build with -PanalyticsUrl= -PrelayDirectoryUrl=" }
      folder = File(targetContext.filesDir, "qr-link").apply { deleteRecursively(); mkdirs() }
      sharedRelays.set(null, RelayDirectory(null, { it(null) }, buildList = "http://127.0.0.1:$RELAY"))
      app.registerActivityLifecycleCallbacks(lifecycle)
      shell("settings put secure immersive_mode_confirmations confirmed")
      main {
        for (file in listOf("modes", "controller", "press-feedback", "remote")) targetContext.getSharedPreferences(file, 0).edit().clear().commit()
        targetContext.getSharedPreferences(MainActivity::class.java.name, 0).edit().clear().putString("name", "Alex").commit()
        ControllerMode.save(targetContext, ControllerMode.GAMEPAD); PressFeedback.get(targetContext).sound = PressFeedback.Sound.OFF
      }
      parsing()
      joining(computer, relay, hang)
      opening(computer, relay)
      result.putBoolean("passed", failures.isEmpty()); if (failures.isEmpty()) code = Activity.RESULT_OK
    } catch (t: Throwable) { failures.add("Stopped: ${t.stackTraceToString().take(1500)}") }
    finally {
      runCatching { finishAll() }
      app.unregisterActivityLifecycleCallbacks(lifecycle)
      computer.close(); relay.close(); hang.close()
      sharedRelays.set(null, oldRelays)
      runCatching { shell("pm set-app-links --package ${targetContext.packageName} 0 controller.plus") }
      main { endpoint.set(Analytics, oldEndpoint); install.set(Analytics, oldInstall); queue().clear() }
      usage.edit().apply { if (savedUsage == null) remove("enabled") else putBoolean("enabled", savedUsage) }.commit()
      for ((name, values) in kept) {
        val editor = targetContext.getSharedPreferences(name, 0).edit().clear()
        for ((key, value) in values) when (value) { is String -> editor.putString(key, value); is Boolean -> editor.putBoolean(key, value); is Int -> editor.putInt(key, value); is Long -> editor.putLong(key, value); is Float -> editor.putFloat(key, value); is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet()) }
        editor.commit()
      }
      shell("settings delete secure immersive_mode_confirmations")
      runCatching { File(folder, "qr-link-results.json").writeText(JSONObject().put("checks", JSONArray(checks)).put("failures", JSONArray(failures)).put("notes", notes).toString(2)) }
      result.putString("stream", "\nQR LINK: ${checks.size} passed, ${failures.size} failed\n" + checks.joinToString("\n") { "PASS $it" } + "\n" + failures.joinToString("\n") { "FAIL $it" } + "\n")
    }
    finish(code, result)
  }
}
