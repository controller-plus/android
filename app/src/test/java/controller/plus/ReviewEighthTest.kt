package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReviewEighthTest {
  private fun get(s: Any, name: String): Any? = s.javaClass.getDeclaredField(name).apply { isAccessible=true }.get(s)
  private fun set(s: Any, name: String, value: Any?) = s.javaClass.getDeclaredField(name).apply { isAccessible=true }.set(s,value)
  private fun call(s: Any, name: String, vararg args: Any?): Any? = s.javaClass.declaredMethods.first {
    it.name==name && it.parameterCount==args.size
  }.apply { isAccessible=true }.invoke(s,*args)
  private class Peer : SessionPeer {
    override val id="eighth-peer"; override val route="lan"
    var closed=false; var rejectInput=false; var signals=0
    override val isOpen get() = !closed
    val inputs=mutableListOf<ByteArray>(); val reliable=mutableListOf<ByteArray>()
    override fun receive(data: JSONObject) { signals++ }
    override fun sendInput(bytes: ByteArray): Boolean { if(closed || rejectInput)return false; inputs.add(bytes);return true }
    override fun sendReliable(bytes: ByteArray): Boolean { if(closed)return false;reliable.add(bytes);return true }
    override fun close(notify: Boolean) { closed=true }
  }
  private fun fixture(): Triple<ControllerSession,Peer,ReviewCandidateSocket> {
    val ctx=SessionTestContext();val s=ControllerSession(ctx,ctx.computers());val peer=Peer();val socket=ReviewCandidateSocket()
    set(s,"closed",false);set(s,"ready",true);set(s,"wire",true);set(s,"fellBack",true)
    set(s,"socket",socket);set(s,"peer",peer);set(s,"inputOnPeer",true)
    val journal=get(s,"peerDrain") as PeerInputDrain;journal.negotiated=true;journal.acknowledge(0)
    s.controls.buttons[0]=1.0;s.sendInput(force=true)
    return Triple(s,peer,socket)
  }
  @Test fun failedPeerRefreshMustFallBackToSocketInput() {
    val(s,peer,socket)=fixture()
    try {
      socket.frames.clear();peer.rejectInput=true
      val journal=get(s,"peerDrain") as PeerInputDrain
      call(s,"sendBytes",journal.last!!,true,false)
      val binary=socket.frames.filterIsInstance<okio.ByteString>()
      val events=socket.frames.filterIsInstance<String>().map(::JSONObject)
      println("ANDROID_FAILED_REFRESH inputOnPeer=${get(s,"inputOnPeer")} socketBinary=${binary.size} events=${events.map { it.optString("event") }}")
      assertTrue("Pending numbered transitions still transfer",events.any { it.optString("event")=="peer-buttons" })
      assertEquals("An unsuccessful peer refresh must refresh input over the working socket",1,binary.size)
      assertEquals(1,binary.single()[4].toInt() and 1)
    } finally {s.close()}
  }
  @Test fun anExplicitPeerFallbackDoesSendTheHeldSocketSnapshot() {
    val(s,peer,socket)=fixture()
    try {
      socket.frames.clear();peer.rejectInput=true
      call(s,"usePeer",false)
      val binary=socket.frames.filterIsInstance<okio.ByteString>()
      assertTrue(binary.isNotEmpty());assertEquals(1,binary.last()[4].toInt() and 1)
    } finally {s.close()}
  }
  @Test fun jsonFallbackUsesTheFailedPacketInsteadOfAnOlderSocketCache() {
    val(s,peer,socket)=fixture()
    try {
      set(s,"wire",false);call(s,"usePeer",false) // Cache the first socket snapshot.
      call(s,"usePeer",true)
      s.controls.axes[0]=.75;s.sendInput(force=true)
      val journal=get(s,"peerDrain") as PeerInputDrain
      peer.rejectInput=true;socket.frames.clear()
      call(s,"sendBytes",journal.last!!,true,false)
      val frame=socket.frames.filterIsInstance<String>().map(::JSONObject).last { it.optString("type")=="input" }
      assertEquals(95.0/127,frame.getJSONArray("axes").getDouble(0),0.0)
      assertEquals(journal.epoch,frame.getString("inputEpoch"))
      assertEquals((journal.last!![1].toInt() and 255) or ((journal.last!![2].toInt() and 255) shl 8),frame.getInt("inputSeq"))
    } finally {s.close()}
  }

  @Test fun ninthMalformedAnswersCannotDowngradeAnActivatedButtonStream() {
    val results = mutableListOf<Long>()
    for (bad in listOf<Any?>(null, JSONObject.NULL, 1, true, "x".repeat(6100))) {
      val (s,peer,_)=fixture()
      try {
        val journal=get(s,"peerDrain") as PeerInputDrain
        val d=JSONObject().put("type","answer"); if (bad != null) d.put("sdp",bad)
        val before=peer.reliable.size
        call(s,"receive",JSONObject().put("v",1).put("type","signal").put("link",peer.id)
          .put("data",JSONObject().put("description",d)).toString())
        s.controls.buttons[0]=0.0;s.controls.axes[0]=.75;s.sendInput(force=true)
        println("NINTH_BAD_ANSWER kind=${bad?.javaClass?.simpleName ?: "missing"} negotiated=${journal.negotiated} revision=${journal.revision} reliableDelta=${peer.reliable.size-before} unorderedMask=${peer.inputs.lastOrNull()?.get(4)}")
        results.add(journal.revision)
      } finally { s.close() }
    }
    assertEquals("Rejected answers cannot suppress the next numbered release",List(5){2L},results)
  }
  @Test fun ninthValidMatchingAnswerKeepsTheButtonContract() {
    val(s,peer,_)=fixture()
    try {
      val journal=get(s,"peerDrain") as PeerInputDrain
      val data=JSONObject().put("description",JSONObject().put("type","answer").put("sdp","test"))
        .put("extensions",org.json.JSONArray(listOf("peer-drain"))).put("peerDrain",JSONObject().put("epoch",journal.epoch))
      call(s,"receive",JSONObject().put("v",1).put("type","signal").put("link",peer.id).put("data",data).toString())
      s.controls.buttons[0]=0.0;s.sendInput(force=true);assertEquals(2L,journal.revision)
    } finally {s.close()}
  }
  @Test fun completeSignalValidationPrecedesNegotiationAndPeerReceive() {
    val bad = listOf(
      """{"description":[]}""", """{"description":{"type":"answer","sdp":true}}""",
      """{"candidate":[]}""", """{"candidate":{"candidate":1}}""",
      """{"candidate":{"candidate":"ice","sdpMid":1}}""",
      """{"candidate":{"candidate":"ice","sdpMLineIndex":true}}""",
      """{"candidate":{"candidate":"ice","sdpMLineIndex":-1}}""",
      """{"candidate":{"candidate":"ice","sdpMLineIndex":65536}}""",
      """{"candidate":{"candidate":"ice","sdpMLineIndex":1.5}}""",
      """{"candidate":{"candidate":"ice","sdpMLineIndex":"0"}}""",
      """{"description":{"type":"answer","sdp":"ok"},"extensions":null}""",
      """{"description":{"type":"answer","sdp":"ok"},"extensions":[7]}""",
      """{"description":{"type":"answer","sdp":"ok"},"peerDrain":{"epoch":7}}""",
      """{"description":{"type":"answer","sdp":"ok"},"candidate":{"candidate":"ice"}}""",
      """{"bye":"true"}""", """{"bye":1}"""
    ).map(::JSONObject) + listOf(
      JSONObject().put("description",JSONObject().put("type","answer").put("sdp","é".repeat(3000))),
      JSONObject().put("candidate",JSONObject().put("candidate","é".repeat(256))),
      JSONObject().put("candidate",JSONObject().put("candidate","ice")).put("padding","x".repeat(6000)))
    val(s,peer,_)=fixture()
    try {
      val journal=get(s,"peerDrain") as PeerInputDrain
      val before=journal.payload().toString()
      for (data in bad) {
        assertFalse(data.toString().take(100),PeerSignal.valid(data))
        call(s,"receive",JSONObject().put("v",1).put("type","signal").put("link",peer.id).put("data",data).toString())
        assertTrue(journal.negotiated);assertEquals(before,journal.payload().toString());assertEquals(0,peer.signals)
      }
      val stale=JSONObject().put("description",JSONObject().put("type","answer").put("sdp","valid"))
      for(data in listOf(stale,JSONObject(stale.toString()).put("extensions",org.json.JSONArray(listOf("peer-drain"))).put("peerDrain",JSONObject().put("epoch","old-epoch")))) {
        call(s,"receive",JSONObject().put("v",1).put("type","signal").put("link",peer.id).put("data",data).toString())
        assertTrue(journal.negotiated);assertEquals(0,peer.signals)
      }
      val good=JSONObject().put("candidate",JSONObject().put("candidate","é".repeat(255)).put("sdpMid",JSONObject.NULL).put("sdpMLineIndex",65535))
      assertTrue(PeerSignal.valid(good))
      call(s,"receive",JSONObject().put("v",1).put("type","signal").put("link",peer.id).put("data",good).toString())
      assertEquals(1,peer.signals)
    } finally {s.close()}
  }

}
