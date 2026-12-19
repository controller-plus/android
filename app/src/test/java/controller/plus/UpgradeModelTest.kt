package controller.plus

import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Generated traffic drives the real session, pacer, planner and journal. The
 * receiver is an independent output oracle; all transports stay in memory. */
class UpgradeModelTest {
  private fun get(o: Any, n: String): Any? = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
  private fun set(o: Any, n: String, v: Any?) { o.javaClass.getDeclaredField(n).apply { isAccessible = true }.set(o, v) }
  private fun call(o: Any, n: String, vararg a: Any?): Any? = o.javaClass.declaredMethods.first {
    it.name == n && it.parameterCount == a.size
  }.apply { isAccessible = true }.invoke(o, *a)
  private class Random(seed: Int) {
    var x = seed
    fun next(n: Int): Int { x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5); return (x.toLong() and 0xffffffffL).rem(n).toInt() }
  }
  private class Clock : PacerTimers {
    var now = 10000.0
    val queued = mutableListOf<Pair<Double, Runnable>>()
    override fun post(delayMs: Long, work: Runnable) { queued.add(now + delayMs to work) }
    override fun cancel(work: Runnable) { queued.removeAll { it.second === work } }
    fun advance(ms: Double) {
      val end = now + ms
      while (true) {
        val next = queued.minByOrNull { it.first } ?: break
        if (next.first > end) break
        queued.remove(next); now = next.first; next.second.run()
      }
      now = end
    }
  }
  private class Socket(val output: (Any) -> Unit) : WebSocket {
    var closed = false
    val frames = mutableListOf<Any>()
    override fun request() = Request.Builder().url("http://127.0.0.1:49809").build()
    override fun queueSize() = 0L
    override fun send(text: String): Boolean { if (closed) return false; frames.add(text); output(text); return true }
    override fun send(bytes: ByteString): Boolean { if (closed) return false; frames.add(bytes); output(bytes); return true }
    override fun close(code: Int, reason: String?) = true.also { closed = true }
    override fun cancel() { closed = true }
  }
  private class Peer(val output: (Any) -> Unit) : SessionPeer {
    override val id = "model-peer"; override val route = "lan"
    var closed = false; var fail = false; var failControl = false; var signals = 0; var failedReliable = 0
    override val isOpen get() = !closed
    override fun receive(data: JSONObject) { signals++ }
    override fun sendInput(bytes: ByteArray): Boolean { if (closed || fail) return false; output(bytes); return true }
    override fun sendReliable(bytes: ByteArray): Boolean {
      if (closed) return false
      if (failControl) { failedReliable++; return false }
      output(if (bytes[0] == 123.toByte()) bytes.toString(Charsets.UTF_8) else bytes); return true
    }
    override fun close(notify: Boolean) { closed = true }
  }
  private data class Packet(val connection: Int, val order: Long, val mask: Int, val axis: Double, val at: Double)
  @Test fun threeThousandSeededRunsPreserveDeliveryJournalAndConnectionOwnership() {
    val selected = System.getenv("UPGRADE_SEED")?.toInt()
    for (seed in if (selected == null) 1..3000 else selected..selected) {
      val rng = Random(seed); val clock = Clock(); val trace = ArrayDeque<String>()
      val context = SessionTestContext(); val computer = RememberedComputer("model", "Test", "macOS", "127.0.0.1", 49809,
        "/ws", PinFixtures.leafPin, "http://127.0.0.1:49801", 0, "https://controller.plus", "r".repeat(22))
      val s = ControllerSession(context, context.computers().apply { save(computer, "s".repeat(43)) })
      val pacer = get(s, "pacer") as InputPacer; val journal = get(s, "peerDrain") as PeerInputDrain
      val plan = get(s, "directUpgrade") as DirectUpgrade
      set(pacer, "timers", clock); set(pacer, "clock", { clock.now })
      s.clock = { clock.now }
      set(pacer, "seq", if (seed % 2 == 0) 65534 else 0)
      val sockets = mutableListOf<Socket>(); val peers = mutableListOf<Peer>()
      var candidate: Pair<Socket, WebSocketListener>? = null
      var connection = 0; var live = false; var remote = true; var serial = 0L
      var acknowledged = 0L; var lastMask: Int? = null; val history = mutableListOf<Int>()
      val identities = mutableMapOf<Int, Packet>(); val wireCopies = mutableMapOf<Int,ByteArray>(); val wireAxes = mutableMapOf<Int,List<Double>>(); val wireButtons = mutableMapOf<Int,List<Double>>(); val network = mutableListOf<Packet>()
      var delivered: Packet? = null; var sinkMask = 0; var sinkAt = Double.NEGATIVE_INFINITY
      var snapshotCount = 0
      var receiverRevision = 0L; val received = mutableListOf<Int>(); val receivedValues = mutableListOf<List<Double>>()
      var lastButtons: List<Double>? = null; val historyValues = mutableListOf<List<Double>>()
      fun output(raw: Any) {
        val bytes = when (raw) { is ByteArray -> raw; is ByteString -> raw.toByteArray(); else -> null }
        val json = if (raw is String) JSONObject(raw) else null
        if (json?.optString("type") == "event" && json.optString("event") in listOf("peer-buttons", "handoff-end")) {
          val payload = json.getJSONObject("payload")
          if (payload.has("epoch")) {
            assertEquals("event epoch", journal.epoch, payload.getString("epoch"))
            val target = payload.getLong("revision")
            assertTrue("event claimed a future revision", target <= history.size)
            val entries = payload.getJSONArray("buttons")
            for (i in 0 until entries.length()) {
              val e = entries.getJSONObject(i); val r = e.getLong("revision")
              assertTrue("record outside emitted history", r in 1..history.size.toLong())
              val values = e.getJSONArray("buttons"); assertEquals(16, values.length())
              val actual = (0..15).map { values.getDouble(it) }
              assertEquals("serialized transition changed its identified buttons", historyValues[r.toInt()-1], actual)
              if (r > receiverRevision) {
                assertEquals("reliable output omitted a predecessor", receiverRevision + 1, r)
                receiverRevision = r; received.add(actual.withIndex().fold(0) { n, v -> n or (if(v.value >= .5) 1 shl v.index else 0) }); receivedValues.add(actual); sinkMask = received.last(); sinkAt = clock.now
              }
            }
            assertTrue("event omitted its claimed suffix", target <= receiverRevision)
          }
        }
        val packet = if (bytes != null && bytes[0] == Wire.INPUT) {
          val seq = (bytes[1].toInt() and 255) or ((bytes[2].toInt() and 255) shl 8)
          val expected = identities[seq] ?: error("unidentified binary packet")
          assertArrayEquals("binary transport changed packet contents",wireCopies[seq],bytes)
          val actualMask = (bytes[4].toInt() and 255) or ((bytes[5].toInt() and 255) shl 8)
          val actualAxis = if (bytes[3].toInt() and 1 != 0) bytes[6].toDouble() / 127 else 0.0
          assertEquals("binary copy changed buttons", expected.mask, actualMask)
          assertEquals("binary copy changed movement", expected.axis, actualAxis, 0.0)
          expected.copy(mask = actualMask, axis = actualAxis)
        } else if (json?.optString("type") == "input") {
          val seq = json.getInt("inputSeq")
          assertEquals(journal.epoch, json.getString("inputEpoch"))
          val expected = identities[seq] ?: error("unidentified JSON packet")
          val axes = DoubleArray(4) { json.getJSONArray("axes").getDouble(it) }
          val buttons = DoubleArray(16) { json.getJSONArray("buttons").getDouble(it) }
          assertArrayEquals("JSON changed the common wire identity",wireCopies[seq],Wire.encodeInput(Controls(axes,buttons),seq))
          assertEquals("JSON axes are not this packet's decoded wire values",wireAxes[seq],axes.toList())
          assertEquals("JSON buttons are not this packet's decoded wire values",wireButtons[seq],buttons.toList())
          val mask = (0..15).fold(0) { n, i -> n or (if (json.getJSONArray("buttons").getDouble(i) >= .5) 1 shl i else 0) }
          assertEquals("JSON copy changed the packet's buttons", expected.mask, mask)
          assertEquals("JSON copy changed the packet's movement", expected.axis, json.getJSONArray("axes").getDouble(0), 1.0 / 127)
          expected.copy(mask = mask, axis = json.getJSONArray("axes").getDouble(0))
        } else null
        if (packet != null) {
          snapshotCount++
          if (rng.next(5) != 0) network.add(packet.copy(at = clock.now + rng.next(700)))
          if (rng.next(7) == 0) network.add(packet.copy(at = clock.now + rng.next(700)))
        }
      }
      s.socketFactory = { _, _, _ -> Socket(::output).also { sockets.add(it) } }
      s.candidateFactory = { _, _, listener -> Socket(::output).also { sockets.add(it); candidate = it to listener } }
      s.candidateDispatch = { it() }
      val originalSend = pacer.send
      pacer.send = { bytes, repeat, edge ->
        val seq = (bytes[1].toInt() and 255) or ((bytes[2].toInt() and 255) shl 8)
        val mask = (bytes[4].toInt() and 255) or ((bytes[5].toInt() and 255) shl 8)
        if (!repeat || identities[seq]?.connection != connection) serial++
        wireCopies[seq] = bytes.copyOf()
        identities[seq] = Packet(connection, serial, mask, if (bytes[3].toInt() and 1 != 0) bytes[6].toDouble() / 127 else 0.0, clock.now)
        val values = MutableList(16) { if (mask and (1 shl it) == 0) 0.0 else 1.0 }
        if (bytes[3].toInt() and 2 != 0) {
          val offset = 6 + if (bytes[3].toInt() and 1 != 0) 4 else 0
          values[6] = (bytes[offset].toInt() and 255) / 255.0; values[7] = (bytes[offset+1].toInt() and 255) / 255.0
        }
        wireAxes[seq] = (0..3).map { if(bytes[3].toInt() and 1 != 0) bytes[6+it].toDouble()/127 else 0.0 }; wireButtons[seq] = values.toList()
        if (live && remote && values != lastButtons) { history.add(mask); historyValues.add(values); lastButtons = values; lastMask = mask }
        originalSend(bytes, repeat, edge)
      }
      fun start() {
        remote = true; live = true; connection++; acknowledged = 0; history.clear(); historyValues.clear(); lastButtons = null; receiverRevision = 0; received.clear(); receivedValues.clear(); lastMask = null; identities.clear(); wireCopies.clear(); wireAxes.clear(); wireButtons.clear(); delivered = null; sinkMask = 0; sinkAt = Double.NEGATIVE_INFINITY
        set(s, "pairing", Pairing("ws://127.0.0.1:49801/relay/ws", "", "", "http://127.0.0.1:49801",
          computerJoin = ComputerJoin("r".repeat(22), computer.id, "s".repeat(43))))
        val oldEpoch=journal.epoch
        set(s, "computerId", computer.id); set(s, "fellBack", true); set(s, "closed", false); call(s, "open")
        assertNotEquals("new socket retained its previous epoch",oldEpoch,journal.epoch)
        call(s, "receive", """{"v":1,"type":"welcome","role":"player","playerId":"p1","wire":1}""")
        val socketWire = rng.next(2) == 0
        set(s, "wire", socketWire)
        val peer = Peer(::output); peers.add(peer); set(s, "peer", peer); set(s, "inputOnPeer", true)
        // Two answers on one link cannot choose different input contracts.
        val legacy = JSONObject().put("description",JSONObject().put("type","answer").put("sdp","valid"))
        call(s,"receivePeerSignal",legacy,peer)
        call(s,"receivePeerSignal",JSONObject(legacy.toString()).put("extensions",org.json.JSONArray(listOf("peer-drain"))).put("peerDrain",JSONObject().put("epoch",journal.epoch)),peer)
        assertEquals("conflicting answers reached the peer",1,peer.signals);assertFalse(journal.negotiated)
        peer.signals=0
        set(s,"inputOnPeer",false)
        journal.negotiated = true
        call(s,"receive",JSONObject().put("v",1).put("type","view").put("view",JSONObject().put("peerInputAck",JSONObject().put("epoch",journal.epoch).put("revision",journal.revision+1))).toString())
        assertFalse("future receipt activated the stream",journal.activated)
        assertEquals("future receipt changed the transferable prefix",0L,journal.prefixPayload().getLong("revision"))
        call(s,"usePeer",true);assertFalse("peer used before activation",get(s,"inputOnPeer") as Boolean)
        // Queue the last JSON while the activation receipt is in flight. The
        // output oracle checks its actual epoch/sequence and encoded contents.
        // A newer peer snapshot will be delivered before this socket copy.
        set(s,"wire",false)
        s.controls.axes[0]=-.25;s.controls.buttons[rng.next(16)]=1.0;s.sendInput(force=true)
        val queued=identities.values.maxBy { it.order }
        assertFalse("pre-receipt JSON used the peer",get(s,"inputOnPeer") as Boolean)
        network.removeAll { it.connection==connection && it.order==queued.order }
        call(s,"receive",JSONObject().put("v",1).put("type","view").put("view",JSONObject().put("peerInputAck",JSONObject().put("epoch",journal.epoch).put("revision",0))).toString())
        clock.advance(20.0);s.controls.axes[0]=.75;s.controls.buttons.fill(0.0);s.sendInput(force=true)
        // Force the asymmetric schedule as well as the random packet delays.
        network.add(identities.values.maxBy { it.order }.copy(at=clock.now))
        network.add(queued.copy(at=clock.now+700.0))
        set(s,"wire",socketWire)
        assertTrue("valid activation receipt was ignored",journal.activated)
        assertTrue("valid activation did not promote the peer",get(s,"inputOnPeer") as Boolean)
        // Malformed and stale signaling cannot alter an installed contract or
        // reach the peer receiver. Use the real serialized signaling envelope.
        val badAnswer = JSONObject().put("description", JSONObject().put("type", "answer").put("sdp", rng.next(2)))
        val badCandidate = JSONObject().put("candidate", JSONObject().put("candidate", "ice").put("sdpMid", true))
        for (data in listOf(badAnswer, badCandidate,
          JSONObject().put("description", JSONObject().put("type", "answer").put("sdp", "valid")))) {
          call(s, "receive", JSONObject().put("v",1).put("type","signal").put("link",peer.id).put("data",data).toString())
          assertTrue("rejected signal changed the contract", journal.negotiated)
          assertEquals("rejected signal reached the peer", 0, peer.signals)
        }
      }
      fun receiveNetwork() {
        val due = network.filter { it.at <= clock.now }.shuffled(java.util.Random(seed.toLong() + clock.now.toLong()))
        network.removeAll(due.toSet())
        for (packet in due) if (live && packet.connection == connection) {
          val previous = delivered
          if (previous == null || packet.order >= previous.order) {
            if (previous == null || packet.order > previous.order) delivered = packet
            // Active numbered buttons come only from parsed reliable records.
            sinkMask = if (remote) received.lastOrNull() ?: 0 else packet.mask; sinkAt = clock.now
          }
        }
        if (clock.now - sinkAt > 1200) sinkMask = 0
        if (live && remote && clock.now - sinkAt <= 1200) assertEquals(history.lastOrNull() ?: 0, sinkMask)
        if (!live || clock.now - sinkAt > 1200) assertEquals(0, sinkMask)
      }
      try {
        start()
        // A reliable-channel failure must really occur, independently of an
        // unordered failure. The socket must deliver the same numbered record.
        peers.last().failControl=true
        s.controls.buttons[15]=1.0;s.controls.axes[0]=-.25;s.sendInput(force=true)
        assertEquals(historyValues,receivedValues)
        assertTrue("reliable failure was never exercised",peers.last().failedReliable > 0)
        peers.last().failControl=false;call(s,"usePeer",true)
        for (step in 0 until 40) {
          val op = rng.next(13); trace.addLast("$step:$op@${clock.now}"); if (trace.size > 24) trace.removeFirst()
          when (op) {
            0, 1, 2 -> if (live) {
              s.controls.buttons[rng.next(16)] = rng.next(2).toDouble(); for (trigger in 6..7) s.controls.buttons[trigger] = listOf(0.0,.25,.75,1.0)[rng.next(4)]; s.controls.axes[rng.next(4)] = listOf(-1.0, -.5, -.25, 0.0, .5, .75, 1.0)[rng.next(7)]
              s.sendInput(force = op != 2)
            }
            3 -> {
              val attempt = plan.attempt; val old = candidate?.first
              clock.advance(listOf(5.0, 30.0, 400.0, 900.0, 1600.0)[rng.next(5)])
              call(s, "pollDirectUpgrade")
              if (attempt != null && clock.now >= attempt.deadline) assertTrue("expired candidate retained transport", old!!.closed)
              receiveNetwork()
            }
            4 -> if (live && remote) {
              peers.last().fail = true; peers.last().failControl = rng.next(2) == 0
              if (journal.last != null) {
                val before = snapshotCount
                call(s, "sendBytes", journal.last!!, true, false)
                assertTrue("failed repeat was discarded", snapshotCount > before)
                assertFalse(get(s, "inputOnPeer") as Boolean)
              }
            }
            5 -> if (live && remote) { peers.last().fail = false; peers.last().failControl = false; call(s, "usePeer", true) }
            6 -> if (live && remote && plan.attempt == null && s.connectionState != ControllerSession.ConnectionState.DRAINING) {
              plan.start(DirectAddress("127.0.0.1", 49809), "p1", -1000.0); call(s, "pollDirectUpgrade")
              assertTrue(candidate!!.first.frames.none { it is ByteString || it is String && JSONObject(it).optString("type") == "input" })
            }
            7 -> plan.attempt?.let { attempt ->
              val old = candidate!!; call(s, "failedDirectUpgrade", attempt); assertTrue(old.first.closed)
              val epoch = journal.epoch
              old.second.onMessage(old.first, """{"v":1,"type":"welcome","role":"player","playerId":"p1","handoff":true}""")
              assertEquals(epoch, journal.epoch)
            }
            8 -> if (live && plan.attempt != null) {
              candidate!!.second.onMessage(candidate!!.first, """{"v":1,"type":"welcome","role":"player","playerId":"p1","wire":1,"handoff":true,"handoffDrain":"model-token","peerDrain":true}""")
              remote = false
              assertEquals(ControllerSession.ConnectionState.DRAINING, s.connectionState)
            }
            9 -> if (s.connectionState == ControllerSession.ConnectionState.DRAINING) {
              call(s, "retryRetiringFence", Double.POSITIVE_INFINITY, true)
              call(s, "receive", """{"v":1,"type":"handoff"}""")
              history.clear(); historyValues.clear(); lastButtons = null; receiverRevision = 0; received.clear(); receivedValues.clear(); lastMask = null; acknowledged = 0
            }
            10 -> if (live) {
              val generation = get(s, "generation")
              if (rng.next(2) == 0 && plan.attempt == null && s.connectionState != ControllerSession.ConnectionState.DRAINING) call(s, "lost", generation)
              else s.close()
              live = false; sinkMask = 0; history.clear(); historyValues.clear(); lastButtons = null; receiverRevision = 0; received.clear(); receivedValues.clear(); lastMask = null; acknowledged = 0
              call(s, "socketClosed", generation, 4003)
            }
            11 -> {
              s.close(); live = false; start()
            }
            12 -> if (live && remote && journal.revision > 0) {
              acknowledged = rng.next(receiverRevision.toInt() + 1).toLong().coerceAtLeast(acknowledged)
              call(s, "receive", JSONObject().put("v",1).put("type","view").put("view", JSONObject().put("peerInputAck",JSONObject().put("epoch",journal.epoch).put("revision",acknowledged))).toString())
            }
          }
          if (live && remote) {
            assertEquals("ordered transport lost or repeated a button transition", history, received)
            assertEquals("fractional reliable buttons differ", historyValues, receivedValues)
          }
          assertEquals(history.size.toLong(), journal.revision)
          assertEquals(history.drop(acknowledged.toInt()), journal.inputs.map { edge -> edge.buttons.withIndex().fold(0) { n, x -> n or (if (x.value >= .5) 1 shl x.index else 0) } })
          if (!live) { assertTrue(clock.queued.isEmpty()); assertNull(get(s,"socket")); assertNull(journal.last) }
          receiveNetwork()
        }
        s.close(); live = false; sinkMask = 0
        val frames = snapshotCount; clock.advance(5000.0); receiveNetwork()
        assertEquals(frames,snapshotCount); assertTrue(clock.queued.isEmpty()); assertTrue(journal.inputs.isEmpty()); assertNull(journal.last)
        assertTrue(sockets.all { it.closed }); assertTrue(peers.all { it.closed }); assertNull(get(s,"retiringSocket")); assertNull(plan.attempt)
      } catch (error: Throwable) {
        throw AssertionError("UPGRADE_SEED=$seed; replay with that environment variable\n${trace.joinToString(" ")}", error)
      } finally { s.close() }
    }
  }
}
