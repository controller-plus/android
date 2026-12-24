package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ConnectionTruthTest {
  private fun set(o: Any, key: String, value: Any?) { o.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(o, value) }
  private fun call(o: Any, name: String, vararg args: Any?) = o.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(o, *args)
  private fun fixture(): Pair<ControllerSession, RememberedComputer> {
    val context=SessionTestContext();val c=RememberedComputer("truth-pairing","Voyager","macOS","127.0.0.1",49611,"/ws",PinFixtures.leafPin,"http://127.0.0.1:49610",0,keyPin=PinFixtures.spkiSha256)
    val s=ControllerSession(context,context.computers().apply { save(c,"s".repeat(43)) })
    set(s,"computerId",c.id);set(s,"pairing",Pairing.remembered(c,"s".repeat(43)));set(s,"closed",false);set(s,"network","wifi")
    return s to c
  }
  private fun frame(s:ControllerSession,type:String,body:JSONObject=JSONObject()) { call(s,"receive",body.put("v",1).put("type",type).toString()) }
  @Test fun rememberedLegacyWelcomeNeverWaitsForApproval() {
    val(s,_)=fixture();val codes=mutableListOf<String>();s.onDiagnostic={it?.let { codes.add(it.code) }}
    try { frame(s,"welcome",JSONObject().put("playerId","p1").put("pairingCode","1234").put("computer",JSONObject().put("name","Voyager")))
      assertFalse(codes.toString(),codes.contains("J1"))
      assertFalse(s.currentStatus?.text?.contains("game's controller")==true)
    } finally { s.close() }
  }
  @Test fun refusalsKeepTheComputersWordsAndDoNotRepeat() {
    val(s,_)=fixture();val messages=mutableListOf<AppStatus>();s.onDiagnostic={it?.let(messages::add)}
    try { set(s,"ready",true)
      repeat(4) { frame(s,"error",JSONObject().put("code","text_unavailable").put("message","This computer cannot type text from the phone.")) }
      assertEquals("This computer cannot type text from the phone.",s.currentStatus?.text)
      assertEquals(1,messages.size)
    } finally { s.close() }
  }
  @Test fun savingOtherComputersNeverForgetsAPairingOrAnAddressCollision() {
    val context=SessionTestContext();val store=context.computers()
    for(i in 0..20)store.save(RememberedComputer("computer-$i","Computer","macOS","127.0.0.1",49611,"/ws",PinFixtures.leafPin,"http://127.0.0.1:49610",i.toLong()),"s".repeat(43))
    assertEquals(21,store.all().size)
  }
  @Test fun aScannedRenewedCertificateReusesTheSameComputerKey() {
    val(_,c)=fixture();val renewed=c.copy(host="192.0.2.21",fingerprint="a".repeat(64))
    assertEquals(c.id,Pairing.rememberedForScan(renewed.fingerprint,listOf(c),renewed.keyPin)?.id)
  }
  @Test fun legacyLetInCloseIsApprovalRatherThanDroppedConnection() {
    val(s,_)=fixture()
    try {
      set(s,"welcomed",true);set(s,"ready",true)
      val gen=s.javaClass.getDeclaredField("generation").apply { isAccessible=true }.getInt(s)
      call(s,"socketClosed",gen,1012,"Let in")
      assertEquals("N6",s.currentStatus?.code)
      assertTrue(s.currentStatus?.text?.contains("let this phone in")==true)
      assertFalse(s.currentStatus?.text?.contains("dropped")==true)
    } finally { s.close() }
  }
  @Test fun aServerThatRestartsIsADroppedConnectionThatComesBack() {
    val(s,_)=fixture()
    try {
      set(s,"welcomed",true);set(s,"ready",true)
      val gen=s.javaClass.getDeclaredField("generation").apply { isAccessible=true }.getInt(s)
      call(s,"socketClosed",gen,1012,"Server restarting")
      assertEquals("N3",s.currentStatus?.code)
      assertTrue(s.currentStatus?.text?.startsWith("Reconnecting")==true)
      assertNotNull(s.javaClass.getDeclaredField("retryTask").apply { isAccessible=true }.get(s))
    } finally { s.close() }
  }
  @Test fun renamingTheComputerKeepsItsPairingAndUpdatesItsName() {
    val(s,c)=fixture()
    try {
      call(s,"remember",JSONObject().put("computer",JSONObject().put("name","New computer name").put("os","macOS")))
      val saved=s.computers.all().first{it.id==c.id}
      assertEquals("New computer name",saved.name)
      assertEquals("s".repeat(43),s.computers.secret(saved.id))
    }finally{s.close()}
  }
  @Test fun aNewQrKeyFieldStillMatchesAnOldCertificateOnlyEntry() {
    val(_,c)=fixture();val old=c.copy(keyPin=null)
    assertEquals(c.id,Pairing.rememberedForScan(c.fingerprint,listOf(old),PinFixtures.spkiSha256)?.id)
  }
  @Test fun anIssuedPairingReplacesTheQrTicketForAutomaticReconnects() {
    val(s,_)=fixture()
    try {
      set(s,"computerId",null);set(s,"pairing",Pairing("wss://127.0.0.1:49611/ws","TEST","t".repeat(24),"http://127.0.0.1:49610",PinFixtures.leafPin,keyPin=PinFixtures.spkiSha256))
      call(s,"remember",JSONObject().put("pairing",JSONObject().put("id","earned-pairing-test").put("secret","e".repeat(43))))
      val active=s.javaClass.getDeclaredField("pairing").apply { isAccessible=true }.get(s) as Pairing
      assertEquals("earned-pairing-test",active.credential?.first)
      val hello=call(s,"hello",active,true) as JSONObject
      assertEquals("earned-pairing-test",hello.getJSONObject("pairing").getString("id"));assertFalse(hello.has("room"))
    }finally{s.close()}
  }
  @Test fun forgettingWhileOfflineStopsRetriesAndDiscardsTheActiveCredential() {
    val(s,c)=fixture()
    try {s.unpair(c.id);assertNull(s.computers.secret(c.id));assertNull(s.javaClass.getDeclaredField("pairing").apply {isAccessible=true}.get(s));assertTrue(s.javaClass.getDeclaredField("closed").apply {isAccessible=true}.getBoolean(s))}finally{s.close()}
  }
  @Test fun aLegacyBurstKeepsEveryActionInOrderAndResetDropsRetiredWork() {
    val queue=DesktopEventQueue();val sent=mutableListOf<Int>();val times=mutableListOf<Double>();var now=0.0
    val record:(JSONObject)->Unit={sent.add(it.getInt("n"));times.add(now)}
    repeat(25){assertTrue(queue.offer(JSONObject().put("n",it),now,record))}
    assertEquals(listOf(0),sent)
    for(i in 1..24){now=i*70.0;queue.flush(now,record)}
    assertEquals((0..24).toList(),sent);assertFalse(queue.pending)
    assertTrue(times.zipWithNext().all{(a,b)->b-a>=70})
    queue.offer(JSONObject().put("n",99),now,record);queue.reset();now+=1000;queue.flush(now,record);assertFalse(sent.contains(99))
  }
}
