package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * The relay directory and relay-moved in the running app, on real sockets and the main thread:
 * the launch fetch saves the list; a remembered computer whose relay only the list names gets it as
 * its fallback; a relay's relay-moved answer is followed once, only to a trusted relay.
 *
 * Build with -PrelayDirectoryUrl=http://10.0.2.2:49470/api/relays
 *   -PtrustedRelayOrigins=http://127.0.0.1:49472,http://127.0.0.1:49474
 * and serve the list on the host's 127.0.0.1:49470 (its answer names https://na.relay.test), then
 * am instrument -w -r debug.controller.plus.test/controller.plus.RelayDirectoryInstrumentation
 */
class RelayDirectoryInstrumentation : Instrumentation() {
  private val checks = mutableListOf<String>()
  private val failures = mutableListOf<String>()
  override fun onCreate(args: Bundle?) { super.onCreate(args); start() }
  private fun <T> main(work: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(work) }; return r!!.getOrThrow() }
  private fun await(label: String, ms: Long = 15_000, ready: () -> Boolean) { val end = SystemClock.uptimeMillis() + ms; while (SystemClock.uptimeMillis() < end) { if (ready()) return; SystemClock.sleep(50) }; error("Timed out: $label") }
  private fun case(name: String, work: () -> Unit) { try { work(); checks.add(name) } catch (t: Throwable) { failures.add("$name: ${t.message ?: t}") } }
  private fun get(o: Any, key: String): Any? = o.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(o)
  private fun served() = URL("http://10.0.2.2:49470/count").readText().trim().toInt()

  /** A relay inside the device that answers each hello with [answer] (and welcomes when it returns null). */
  private class Relay(port: Int, @Volatile var answer: (JSONObject) -> JSONObject? = { null }) {
    private val server = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
    val hellos = CopyOnWriteArrayList<JSONObject>()
    init { thread(isDaemon = true) { while (!server.isClosed) runCatching { val s = server.accept(); thread(isDaemon = true) { serve(s) } } } }
    private fun write(s: Socket, payload: ByteArray) = synchronized(s) {
      val out = s.getOutputStream(); out.write(0x81)
      if (payload.size < 126) out.write(payload.size) else { out.write(126); out.write(payload.size shr 8); out.write(payload.size and 255) }
      out.write(payload); out.flush()
    }
    private fun serve(s: Socket) = runCatching {
      s.use {
        val input = s.getInputStream(); val header = StringBuilder()
        while (!header.endsWith("\r\n\r\n")) { val b = input.read(); if (b < 0) return@use; header.append(b.toChar()); check(header.length < 16384) }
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
          if (first and 15 != 1) continue
          val f = JSONObject(String(payload))
          if (f.optString("type") != "hello") continue
          hellos.add(f)
          val reply = answer(f)
          if (reply != null) { write(s, reply.toString().toByteArray()); continue }
          write(s, JSONObject().put("v", 1).put("type", "welcome").put("playerId", "p1").put("connection", JSONObject().put("route", "relay")).toString().toByteArray())
          write(s, JSONObject().put("v", 1).put("type", "view").put("view", JSONObject().put("kind", "gamepad")).toString().toByteArray())
        }
      }
    }
    fun close() = runCatching { server.close() }
  }
  private fun moved(origin: String) = JSONObject().put("v", 1).put("type", "relay-moved").put("origin", origin)

  override fun onStart() {
    super.onStart()
    val result = Bundle(); var code = Activity.RESULT_CANCELED
    val folder = File(targetContext.filesDir, "relay-directory").apply { mkdirs() }
    val relays = mutableListOf<Relay>()
    var activity: Activity? = null
    try {
      check(BuildConfig.RELAY_DIRECTORY_URL == "http://10.0.2.2:49470/api/relays") { "Build with the local directory address" }
      main { targetContext.getSharedPreferences("relays", 0).edit().clear().commit() }

      case("Launch fetches the list once and saves it; a second launch with a fresh list does not") {
        val before = served()
        activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("effects", false))
        // The saved copy (JSON, where Android writes "/" as "\/").
        fun saved() = targetContext.getSharedPreferences("relays", 0).getString("directory", null)
          ?.let { JSONObject(it).getJSONArray("origins") }?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        await("saved list") { saved().isNotEmpty() }
        check(saved() == listOf("https://controller.plus", "https://na.relay.test")) { "saved ${saved()}" }
        check(served() == before + 1) { "requests ${served() - before}" }
        check(RemoteLink.allowed("https://na.relay.test", "")) { "The app's directory trusts the listed relay" }
        check(!RemoteLink.allowed("https://evil.relay.test", ""))
        main { activity!!.finish() }; await("finished") { main { activity!!.isDestroyed } }
        activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("effects", false))
        SystemClock.sleep(1500)
        check(served() == before + 1) { "A fresh list was fetched again" }
        main { activity!!.finish() }; await("finished") { main { activity!!.isDestroyed } }; activity = null
      }

      case("A remembered computer's relay that only the list names is fetched for and becomes its fallback") {
        val prefs = targetContext.getSharedPreferences("relay-check", 0).apply { edit().clear().commit() }
        val directory = RelayDirectory(prefs, RelayDirectory.http(BuildConfig.RELAY_DIRECTORY_URL), buildList = "")
        check(!directory.trusted("https://na.relay.test"))
        val computers = ComputerStore(targetContext, SeatStore(targetContext, "relay-check-secrets"), SeatStore(targetContext, "relay-check-seats"))
        val computer = RememberedComputer("relay-check", "Relay check", "macOS", "127.0.0.1", 49478, "/ws", "a".repeat(64),
          "http://127.0.0.1:49478", 0, "https://na.relay.test", "r".repeat(22))
        computers.save(computer, "s".repeat(43))
        val before = served()
        val session = main { ControllerSession(targetContext, computers, directory) }
        try {
          main { session.connect(computer, "Relay check") }
          await("relay attempt") { main { session.journal.snapshot().any { it.text.contains("trying the relay") } } }
          check(served() == before + 1) { "requests ${served() - before}" }
          check(directory.trusted("https://na.relay.test"))
          check(main { get(session, "fellBack") } == true)
          check(main { (get(session, "pairing") as Pairing).endpoint } == "wss://na.relay.test/relay/ws")
        } finally { main { session.close() }; computers.remove(computer.id) }
      }

      // 49472 and 49474 are trusted (the build lists them); 49473 is not.
      val first = Relay(49471).also { relays.add(it) }
      val trusted = Relay(49472).also { relays.add(it) }
      val trustedToo = Relay(49474).also { relays.add(it) }
      val untrusted = Relay(49473).also { relays.add(it) }
      fun link(room: String) = "http://127.0.0.1:49471/#v=1&room=$room&token=${"t".repeat(24)}&path=/relay/ws"
      val directory = RelayDirectory(null, { it(null) }, buildList = BuildConfig.TRUSTED_RELAY_ORIGINS)
      val session = main { ControllerSession(targetContext, ComputerStore(targetContext, SeatStore(targetContext, "relay-check-secrets"), SeatStore(targetContext, "relay-check-seats")), directory) }
      fun reset() { main { session.close() }; listOf(first, trusted, trustedToo, untrusted).forEach { it.hellos.clear() } }
      try {
        case("relay-moved is followed to a trusted relay with the same room, and the phone plays there") {
          first.answer = { moved("http://127.0.0.1:49472") }; trusted.answer = { null }
          main { session.join(link("MOVE01"), "Relay check") }
          await("welcome on the relay it was sent to") { main { session.connectionState == ControllerSession.ConnectionState.READY } }
          check(first.hellos.size == 1 && trusted.hellos.size == 1) { "hellos ${first.hellos.size}/${trusted.hellos.size}" }
          check(trusted.hellos[0].optString("room") == "MOVE01" && trusted.hellos[0].optString("token") == "t".repeat(24))
          check(main { (get(session, "pairing") as Pairing).endpoint } == "ws://127.0.0.1:49472/relay/ws")
          reset()
        }
        case("A second move in the same attempt is not followed and ends as a missing room (S3)") {
          first.answer = { moved("http://127.0.0.1:49472") }; trusted.answer = { moved("http://127.0.0.1:49474") }
          main { session.join(link("MOVE02"), "Relay check") }
          await("S3") { main { session.linkStatus?.code == "S3" } }
          check(first.hellos.size == 1 && trusted.hellos.size == 1) { "hellos ${first.hellos.size}/${trusted.hellos.size}" }
          SystemClock.sleep(500)
          check(trustedToo.hellos.isEmpty()) { "The second move was followed" }
          check(main { session.connectionState } == ControllerSession.ConnectionState.STOPPED)
          reset()
        }
        case("A move to a relay the app does not trust ends as a missing room (S3) and never reaches it") {
          first.answer = { moved("http://127.0.0.1:49473") }
          main { session.join(link("MOVE03"), "Relay check") }
          await("S3") { main { session.linkStatus?.code == "S3" } }
          check(first.hellos.size == 1)
          SystemClock.sleep(500)
          check(untrusted.hellos.isEmpty()) { "Reached an untrusted relay" }
          reset()
        }
      } finally { main { session.close() } }
      result.putBoolean("passed", failures.isEmpty()); if (failures.isEmpty()) code = Activity.RESULT_OK
    } catch (t: Throwable) { failures.add("Stopped: ${t.stackTraceToString().take(1500)}") }
    finally {
      relays.forEach { it.close() }
      runCatching { activity?.let { act -> main { act.finish() } } }
      runCatching { File(folder, "relay-directory-results.json").writeText(JSONObject().put("checks", JSONArray(checks)).put("failures", JSONArray(failures)).toString(2)) }
      result.putString("stream", "\nRELAY DIRECTORY: ${checks.size} passed, ${failures.size} failed\n" + checks.joinToString("\n") { "PASS $it" } + "\n" + failures.joinToString("\n") { "FAIL $it" } + "\n")
    }
    finish(code, result)
  }
}
