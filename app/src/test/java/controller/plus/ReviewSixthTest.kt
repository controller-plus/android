package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReviewSixthTest {
  private fun get(s: Any, key: String): Any? = s.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(s)
  private fun set(s: Any, key: String, value: Any?) = s.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(s, value)
  private fun call(s: Any, key: String, vararg args: Any?): Any? = s.javaClass.declaredMethods.first {
    it.name == key && it.parameterCount == args.size
  }.apply { isAccessible = true }.invoke(s, *args)
  private class Peer : SessionPeer {
    override val id = "sixth-peer"
    override val route = "lan"
    override val isOpen get() = open
    var open = true
    var closed = false
    val reliable = mutableListOf<ByteArray>()
    override fun receive(data: JSONObject) {}
    override fun sendInput(bytes: ByteArray) = open
    override fun sendReliable(bytes: ByteArray): Boolean {
      if (!open) return false
      reliable.add(bytes); return true
    }
    override fun close(notify: Boolean) { open = false; closed = true }
  }

  @Test fun failedRetiringPeerTransfersPendingTapOverRetainedSocket() {
    val context = SessionTestContext()
    val computer = RememberedComputer("sixth-failure", "Review", "macOS", "127.0.0.1", 49809, "/ws", PinFixtures.leafPin,
      "http://127.0.0.1:49801", 0, "https://controller.plus", "r".repeat(22))
    val session = ControllerSession(context, context.computers())
    val old = ReviewCandidateSocket(); val candidate = ReviewCandidateSocket(); val peer = Peer()
    set(session, "pairing", Pairing.remote(computer, "s".repeat(43)))
    set(session, "computerId", computer.id); set(session, "fellBack", true)
    set(session, "closed", false); set(session, "ready", true); set(session, "wire", true)
    set(session, "socket", old); set(session, "peer", peer); set(session, "inputOnPeer", true)
    val journal = get(session, "peerDrain") as PeerInputDrain
    journal.negotiated = true; journal.acknowledge(0)
    try {
      session.controls.buttons[0] = 1.0; session.sendInput(force = true)
      session.controls.buttons[0] = 0.0; session.sendInput(force = true)
      assertEquals(2, journal.inputs.size)
      call(session, "promoteDirect", candidate, Pairing.remembered(computer, "s".repeat(43)), computer,
        JSONObject().put("playerId", "p1").put("wire", 1).put("handoff", true).put("handoffDrain", "sixth-token").put("peerDrain", true))
      assertTrue(peer.reliable.mapNotNull { runCatching { JSONObject(String(it, Charsets.UTF_8)) }.getOrNull() }
        .any { it.optString("event") == "handoff-end" })
      // The peer accepted the fence into its queue, then failed before delivery.
      peer.open = false
      session.sendInput(force = true)
      val events = old.frames.filterIsInstance<String>().map(::JSONObject)
      val transfer = events.filter { it.optJSONObject("payload")?.optBoolean("transfer") == true }
      assertEquals("A failed queued fence must fall back to the retained socket", 1, transfer.size)
      val boundary = transfer.single().getJSONObject("payload")
      assertEquals("sixth-token", boundary.getString("token")); assertEquals(journal.epoch, boundary.getString("epoch"))
      assertEquals(2L, boundary.getLong("revision"))
      val changes = events.filter { it.optString("event") == "peer-buttons" }.flatMap { frame ->
        val batch = frame.getJSONObject("payload").getJSONArray("buttons")
        (0 until batch.length()).map { batch.getJSONObject(it) }
      }
      assertEquals(listOf(1L, 2L), changes.map { it.getLong("revision") })
      assertEquals(listOf(1.0, 0.0), changes.map { it.getJSONArray("buttons").getDouble(0) })
      assertEquals(2, journal.inputs.size)
      call(session, "receive", "{\"v\":1,\"type\":\"handoff\"}")
      assertTrue(peer.closed); assertTrue(journal.inputs.isEmpty())
      val count = old.frames.size
      session.sendInput(force = true)
      assertEquals(count, old.frames.size)
    } finally { session.close() }
  }

  @Test fun missingFenceAcknowledgementRetriesOnlyTheUnacknowledgedSuffixUntilHandoff() {
    val context = SessionTestContext()
    val computer = RememberedComputer("sixth-timeout", "Review", "macOS", "127.0.0.1", 49809, "/ws", PinFixtures.leafPin,
      "http://127.0.0.1:49801", 0, "https://controller.plus", "r".repeat(22))
    val session = ControllerSession(context, context.computers())
    val old = ReviewCandidateSocket(); val peer = Peer()
    set(session, "pairing", Pairing.remote(computer, "s".repeat(43))); set(session, "fellBack", true)
    set(session, "closed", false); set(session, "ready", true); set(session, "wire", true)
    set(session, "socket", old); set(session, "peer", peer); set(session, "inputOnPeer", true)
    val journal = get(session, "peerDrain") as PeerInputDrain
    journal.negotiated = true; journal.acknowledge(0)
    try {
      session.controls.buttons[0] = 1.0; session.sendInput(force = true)
      session.controls.buttons[0] = 0.0; session.sendInput(force = true)
      call(session, "promoteDirect", ReviewCandidateSocket(), Pairing.remembered(computer, "s".repeat(43)), computer,
        JSONObject().put("playerId", "p1").put("wire", 1).put("handoff", true).put("handoffDrain", "sixth-token").put("peerDrain", true))
      val due = get(get(session, "retiringFence")!!, "retryAt") as Double
      old.frames.clear(); journal.acknowledge(1)
      call(session, "retryRetiringFence", due - 1, false)
      assertTrue(old.frames.isEmpty())
      call(session, "retryRetiringFence", due, false)
      val events = old.frames.filterIsInstance<String>().map(::JSONObject)
      assertEquals(listOf("peer-buttons", "handoff-end"), events.map { it.getString("event") })
      val changes = events.first().getJSONObject("payload").getJSONArray("buttons")
      assertEquals(1, changes.length()); assertEquals(2L, changes.getJSONObject(0).getLong("revision"))
      val boundary = events.last().getJSONObject("payload")
      assertEquals(2L, boundary.getLong("revision")); assertTrue(boundary.getBoolean("transfer"))
      assertTrue(peer.open); assertFalse(peer.closed)
      val count = old.frames.size
      call(session, "retryRetiringFence", due + 1, false); assertEquals(count, old.frames.size)
      call(session, "retryRetiringFence", due + 250, false); assertEquals(count * 2, old.frames.size)
      call(session, "receive", "{\"v\":1,\"type\":\"handoff\"}")
      call(session, "retryRetiringFence", due + 500, true); assertEquals(count * 2, old.frames.size)
      assertTrue(peer.closed); assertTrue(journal.inputs.isEmpty())
    } finally { session.close() }
  }
}
