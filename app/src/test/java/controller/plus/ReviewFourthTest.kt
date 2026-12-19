package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class ReviewCandidateSocket : WebSocket {
  val frames = mutableListOf<Any>()
  override fun request() = Request.Builder().url("http://127.0.0.1:49809").build()
  override fun queueSize() = 0L
  override fun send(text: String): Boolean { frames.add(text); return true }
  override fun send(bytes: okio.ByteString): Boolean { frames.add(bytes); return true }
  override fun close(code: Int, reason: String?) = true
  override fun cancel() {}
}

class ReviewFourthTest {
  private fun get(s: Any, key: String): Any? = s.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(s)
  private fun set(s: Any, key: String, value: Any?) { s.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(s, value) }
  private fun call(s: Any, key: String, vararg args: Any?): Any? = s.javaClass.declaredMethods.first { it.name == key && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(s, *args)
  private class Peer(override val route: String) : SessionPeer {
    override val id = "fourth-review-peer"
    override val isOpen get() = open && !closed
    var open = true; var closed = false
    val sentInput = mutableListOf<ByteArray>(); val sentReliable = mutableListOf<ByteArray>()
    override fun receive(data: JSONObject) {}
    override fun sendInput(bytes: ByteArray): Boolean { if (!isOpen) return false; sentInput.add(bytes); return true }
    override fun sendReliable(bytes: ByteArray): Boolean { if (!isOpen) return false; sentReliable.add(bytes); return true }
    override fun close(notify: Boolean) { closed = true }
  }
  private data class Fixture(val s: ControllerSession, val c: RememberedComputer, val peer: Peer, val old: ReviewCandidateSocket) {
    val journal get() = s.javaClass.getDeclaredField("peerDrain").apply { isAccessible = true }.get(s) as PeerInputDrain
  }
  private fun fixture(): Fixture {
    val ctx = SessionTestContext(); val computers = ctx.computers()
    val c = RememberedComputer("fourth-review", "Review", "macOS", "127.0.0.1", 49809, "/ws", PinFixtures.leafPin,
      "http://127.0.0.1:49801", 0, "https://controller.plus", "r".repeat(22))
    computers.save(c, "s".repeat(43))
    val s = ControllerSession(ctx, computers); val peer = Peer("lan"); val old = ReviewCandidateSocket()
    set(s, "pairing", Pairing.remote(c, "s".repeat(43)))
    set(s, "computerId", c.id); set(s, "fellBack", true); set(s, "closed", false); set(s, "ready", true)
    set(s, "peer", peer); set(s, "inputOnPeer", true); set(s, "wire", true); set(s, "socket", old)
    return Fixture(s,c,peer,old).also { it.journal.negotiated = true; it.journal.acknowledge(0) }
  }
  private fun welcome() = JSONObject().put("v",1).put("type","welcome").put("role","player").put("playerId","p1")
    .put("wire",1).put("handoff",true).put("handoffDrain","candidate-token").put("peerDrain",true)
  private fun promote(f: Fixture) = call(f.s, "promoteDirect", ReviewCandidateSocket(), Pairing.remembered(f.c,"s".repeat(43)), f.c, welcome())
  private fun deliverWelcome(s: ControllerSession, frame: JSONObject) {
    lateinit var listener: WebSocketListener
    val candidate = ReviewCandidateSocket()
    s.candidateFactory = { _, _, callback -> listener = callback; candidate }
    s.candidateDispatch = { it() }
    (get(s,"directUpgrade") as DirectUpgrade).start(DirectAddress("127.0.0.1",49809),null,0.0)
    (get(s,"directUpgrade") as DirectUpgrade).networkChanged(-1000.0)
    call(s,"pollDirectUpgrade")
    listener.onMessage(candidate,frame.toString())
  }
  @Test fun interruptedPeerStillNeedsItsOutstandingJournal() {
    val f=fixture(); val s=f.s
    try {
      s.controls.buttons[0]=1.0; s.sendInput(force=true); s.controls.buttons[0]=0.0; s.sendInput(force=true)
      assertEquals(2,f.journal.inputs.size)
      call(s,"usePeer",false); promote(f)
      assertFalse(f.peer.closed)
      assertEquals(1,f.peer.sentReliable.filter { it[0].toInt()==0x7b }.map { JSONObject(String(it,Charsets.UTF_8)) }.count { it.optString("event")=="handoff-end" })
      assertEquals(2,f.journal.inputs.size)
    } finally { s.close() }
  }
  @Test fun unavailablePeerTransfersItsSuffixOverTheSocket() {
    val f=fixture(); val s=f.s
    try {
      s.controls.buttons[0]=1.0; s.sendInput(force=true); s.controls.buttons[0]=0.0; s.sendInput(force=true)
      f.peer.open=false; call(s,"usePeer",false); promote(f)
      val end=f.old.frames.filterIsInstance<String>().map(::JSONObject).last { it.optString("event")=="handoff-end" }.getJSONObject("payload")
      assertTrue(end.getBoolean("transfer")); assertEquals(0,end.getJSONArray("buttons").length()); assertFalse(f.peer.closed)
      call(s,"receive","{\"v\":1,\"type\":\"handoff\"}")
      assertTrue(f.peer.closed); assertTrue(f.journal.inputs.isEmpty())
    } finally { s.close() }
  }
  @Test fun windowOverrunRecoversAfterEveryOutstandingEdgeIsAcknowledged() {
    val f=fixture(); val s=f.s
    try {
      repeat(4097) { s.controls.axes[0]=if(it%2==0)0.5 else 0.75; s.sendInput(force=true) }
      assertFalse(f.journal.safe); f.journal.acknowledge(f.journal.revision); assertTrue(f.journal.safe)
      deliverWelcome(s,welcome()); assertFalse(get(s,"fellBack") as Boolean)
    } finally { s.close() }
  }
  @Test fun overflowNeedsAnAcknowledgedBoundaryAndThenRecovers() {
    val f=fixture(); val s=f.s
    try {
      repeat(300) { s.controls.buttons[0]=(it%2).toDouble(); s.sendInput(force=true) }
      assertEquals(256,f.journal.inputs.size); assertFalse(f.journal.safe)
      f.journal.acknowledge(256); assertFalse(f.journal.safe)
      deliverWelcome(s,welcome()); assertTrue(get(s,"fellBack") as Boolean)
      f.journal.acknowledge(f.journal.revision); assertTrue(f.journal.safe)
      deliverWelcome(s,welcome()); assertFalse(get(s,"fellBack") as Boolean)
    } finally { s.close() }
  }
  @Test fun socketBatchesFitTheRelayLimitIncludingFractionalTriggers() {
    val journal=PeerInputDrain()
    for(seq in 1..256) journal.sent(byteArrayOf(1,(seq and 255).toByte(),(seq shr 8).toByte(),2,(seq%2).toByte(),0,37,211.toByte()),true)
    assertEquals(4,journal.socketPayloads().size)
    for(payload in journal.socketPayloads()) {
      val frame=JSONObject().put("v",1).put("type","event").put("event","peer-buttons").put("payload",payload)
      assertTrue(frame.toString().toByteArray(Charsets.UTF_8).size<16384);assertTrue(payload.getJSONArray("buttons").length()<=64)
    }
  }
  @Test fun peerWaitsForTheSocketActivationReceipt() {
    val f=fixture();val s=f.s
    try {
      f.journal.reset();set(s,"inputOnPeer",false)
      val epoch=f.journal.epoch
      val data=JSONObject().put("description",JSONObject().put("type","answer").put("sdp","test"))
        .put("extensions",org.json.JSONArray(listOf("peer-drain"))).put("peerDrain",JSONObject().put("epoch",epoch))
      call(s,"receive",JSONObject().put("v",1).put("type","signal").put("link",f.peer.id).put("data",data).toString())
      assertTrue(f.journal.negotiated);assertFalse(f.journal.activated)
      call(s,"usePeer",true);assertFalse(get(s,"inputOnPeer") as Boolean)
      s.controls.buttons[0]=1.0;s.sendInput(force=true);assertTrue(f.peer.sentReliable.isEmpty())
      val first=f.old.frames.filterIsInstance<String>().map(::JSONObject).first()
      assertTrue(first.getJSONObject("payload").getBoolean("begin"))
      call(s,"receive",JSONObject().put("v",1).put("type","view").put("view",JSONObject().put("peerInputAck",JSONObject().put("epoch",epoch).put("revision",0))).toString())
      assertTrue(f.journal.activated);assertTrue(get(s,"inputOnPeer") as Boolean)
      s.controls.buttons[0]=0.0;s.sendInput(force=true)
      val event=JSONObject(String(f.peer.sentReliable.last(),Charsets.UTF_8))
      assertEquals(2,event.getJSONObject("payload").getJSONArray("buttons").length())
    } finally {s.close()}
  }
  @Test fun legacyWelcomeWithoutDrainTokenDoesNotRequirePeerReceipts() {
    for(schema in 0..2) {
      val f=fixture(); val s=f.s
      try {
        f.journal.negotiated=false
        repeat(4200) { s.controls.buttons[0]=(it%2).toDouble(); s.sendInput(force=true) }
        val frame=welcome(); frame.remove("peerDrain")
        if(schema<2) frame.remove("handoffDrain"); if(schema==0) frame.remove("handoff")
        deliverWelcome(s,frame); assertFalse(get(s,"fellBack") as Boolean)
        val markers=f.old.frames.filterIsInstance<String>().map(::JSONObject).filter { it.optString("event")=="handoff-end" }
        assertEquals(if(schema==2)1 else 0,markers.size)
        markers.firstOrNull()?.getJSONObject("payload")?.let { assertFalse(it.has("peer")); assertFalse(it.has("buttons")) }
      } finally { s.close() }
    }
  }
  @Test fun overlappingButtonsUseReliableIdentitiesAndNeverJournalSnapshots() {
    val f=fixture(); val s=f.s
    try {
      for(mask in listOf(0,1,3,2,0)) {
        s.controls.buttons[0]=if(mask and 1==0)0.0 else 1.0; s.controls.buttons[1]=if(mask and 2==0)0.0 else 1.0; s.sendInput(force=true)
      }
      assertEquals(5,f.peer.sentReliable.size)
      assertTrue(f.peer.sentReliable.map { JSONObject(String(it,Charsets.UTF_8)) }.all { it.optString("event")=="peer-buttons" })
      assertEquals(listOf(1L,2L,3L,4L,5L),f.journal.inputs.map { it.revision })
      f.journal.acknowledge(4); assertEquals(listOf(5L),f.journal.inputs.map { it.revision })
      assertFalse(f.journal.payload().has("inputs")); assertEquals(5,f.peer.sentInput.size)
    } finally { s.close() }
  }
  @Test fun retiringPeerIsClosedOnSuspendStopAndTransportFailure() {
    for(action in listOf("suspend","stop","failure")) {
      val f=fixture(); val s=f.s
      try {
        s.controls.buttons[0]=1.0; s.sendInput(force=true); promote(f); assertFalse(f.peer.closed)
        when(action) { "suspend"->s.suspend(); "stop"->s.close(); else->call(s,"lost",get(s,"generation")) }
        assertTrue(f.peer.closed); assertTrue(f.journal.inputs.isEmpty()); assertNull(f.journal.last)
      } finally { s.close() }
    }
  }
}
