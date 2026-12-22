package controller.plus

import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64

/** Independent review, 10 November 2026. Production classes only; nothing here is shipped. */
class ReviewPhonesTest {
  private val secret = "s".repeat(43)
  private fun get(s: Any, key: String): Any? = s.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(s)
  private fun set(s: Any, key: String, v: Any?) { s.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(s, v) }
  private fun call(s: Any, key: String, vararg args: Any?): Any? = s.javaClass.declaredMethods.first { it.name == key && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(s, *args)
  private fun cert(encoded: String) = CertificateFactory.getInstance("X.509").generateCertificate(Base64.getDecoder().decode(encoded).inputStream()) as X509Certificate
  private fun spki(c: X509Certificate) = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(c.publicKey.encoded))
  private fun trusted(encoded: String, leaf: String, key: String?): Boolean = try {
    PinnedConnection.client(OkHttpClient(), leaf, key).x509TrustManager!!.checkServerTrusted(arrayOf(cert(encoded)), "EC"); true
  } catch (_: CertificateException) { false }
  private fun saved(pin: String? = PinFixtures.spkiSha256, relay: Boolean = true, id: String = "review2-pairing", name: String = "Voyager", host: String = "127.0.0.1") =
    RememberedComputer(id, name, "macOS", host, 49311, "/ws", PinFixtures.leafPin, "http://127.0.0.1:49310", 0,
      if (relay) "https://controller.plus" else null, if (relay) "r".repeat(22) else null, pin)
  private fun relayed(c: RememberedComputer): ControllerSession {
    val ctx = SessionTestContext(); val computers = ctx.computers(); computers.save(c, secret)
    val s = ControllerSession(ctx, computers)
    set(s, "pairing", Pairing.remote(c, secret)); set(s, "computerId", c.id); set(s, "fellBack", true); set(s, "closed", false); set(s, "ready", true)
    return s
  }

  /**
   * F1. The main socket's onOpen (ControllerSession.kt:584) stores the TLS key of whatever answered
   * the main socket, including the relay (wss://controller.plus). promoteDirect never replaces it, so
   * remember() (ControllerSession.kt:987) pins the relay's key as the saved computer's key.
   */
  @Test fun relayThenDirectUpgradeMustKeepTheComputersOwnKeyPin() {
    val c = saved(); val s = relayed(c)
    try {
      // The relay's certificate key: any key that is not the computer's. This is what line 584 stores.
      val relayKey = "R".repeat(43)
      set(s, "authenticatedKeyPin", relayKey)
      call(s, "promoteDirect", ReviewCandidateSocket(), Pairing.remembered(c, secret), c,
        JSONObject().put("playerId", "p1").put("wire", 1).put("handoff", true).put("keyPin", PinFixtures.spkiSha256)
          .put("computer", JSONObject().put("name", "Voyager").put("os", "macOS")))
      val after = s.computers.all().first { it.id == c.id }
      val live = get(s, "pairing") as Pairing
      // The consequence, stated with the production trust manager: the computer's own re-issued
      // certificate (same key) is refused with the corrupted pin, which is the L3 this work removes.
      val reissuedStillTrusted = trusted(PinFixtures.after, after.fingerprint, after.keyPin)
      assertEquals("saved key pin was replaced by the relay's TLS key", PinFixtures.spkiSha256, after.keyPin)
      assertEquals("live pairing key pin was replaced by the relay's TLS key", PinFixtures.spkiSha256, live.keyPin)
      assertTrue(reissuedStillTrusted)
    } finally { s.close() }
  }

  /** Control for F1: with no relay TLS key recorded the same promotion keeps the pin. */
  @Test fun directUpgradeWithoutARecordedMainSocketKeyKeepsThePin() {
    val c = saved(); val s = relayed(c)
    try {
      call(s, "promoteDirect", ReviewCandidateSocket(), Pairing.remembered(c, secret), c,
        JSONObject().put("playerId", "p1").put("wire", 1).put("handoff", true).put("keyPin", PinFixtures.spkiSha256))
      assertEquals(PinFixtures.spkiSha256, s.computers.all().first { it.id == c.id }.keyPin)
    } finally { s.close() }
  }

  /** 1c. A code that matches only a name or an address never selects a saved computer. */
  @Test fun aCodeMatchingOnlyNameOrAddressNeverReusesASavedComputer() {
    val c = saved()
    assertNull(Pairing.rememberedForScan("b".repeat(64), listOf(c), "x".repeat(43)))
    assertNull(Pairing.rememberedForScan("b".repeat(64), listOf(c), null))
    assertNull(Pairing.rememberedForScan(null, listOf(c.copy(keyPin = null)), null))
    assertEquals(c.id, Pairing.rememberedForScan(PinFixtures.leafPin, listOf(c), "x".repeat(43))?.id)
  }

  /**
   * 1c. A code that matches a saved certificate but carries another key: the saved key and secret
   * stay; only the address is rewritten before anything is authenticated (F3).
   */
  @Test fun aCodeMatchingTheCertificateCannotReplaceTheSavedKeyOrSecret() {
    val c = saved(relay = false)
    // join() (ControllerSession.kt:495-505): the saved entry is selected by certificate, only host,
    // port and path are taken from the code, and the connection uses the saved pins and secret.
    val known = Pairing.rememberedForScan(PinFixtures.leafPin, listOf(c), "x".repeat(43))!!
    val updated = known.copy(host = "192.0.2.66", port = 49321)
    val live = Pairing.remembered(updated, secret)
    assertEquals(PinFixtures.spkiSha256, live.keyPin)
    assertEquals(PinFixtures.leafPin, live.fingerprint)
    assertEquals(c.id to secret, live.credential)
    // The transport that carries the saved secret refuses a certificate that has neither pin.
    val tm = PinnedConnection.client(OkHttpClient(), live.fingerprint!!, live.keyPin).x509TrustManager!!
    val other = PinnedConnection.client(OkHttpClient(), "b".repeat(64), "x".repeat(43)).x509TrustManager!!
    assertTrue(runCatching { tm.checkServerTrusted(arrayOf(cert(PinFixtures.before)), "EC") }.isSuccess)
    assertTrue(runCatching { other.checkServerTrusted(arrayOf(cert(PinFixtures.before)), "EC") }.isFailure)
    // F3: the saved address is rewritten from the code before anything is authenticated.
    assertEquals("192.0.2.66", updated.host)
  }

  /** 1d. L3 only for a known key that differs; a certificate-only entry reports L5, never L3. */
  @Test fun newIdentityIsReservedForAKnownKeyThatDiffers() {
    fun code(pin: String?): String? {
      val c = saved(pin, relay = false)
      val ctx = SessionTestContext(); val computers = ctx.computers(); computers.save(c, secret)
      val s = ControllerSession(ctx, computers)
      try {
        set(s, "pairing", Pairing.remembered(c, secret)); set(s, "computerId", c.id); set(s, "closed", false); set(s, "network", "wifi")
        val gen = s.javaClass.getDeclaredField("generation").apply { isAccessible = true }.getInt(s)
        call(s, "socketFailed", gen, javax.net.ssl.SSLHandshakeException("pin").apply { initCause(PinnedConnection.IdentityMismatch()) })
        return s.currentStatus?.code
      } finally { s.close() }
    }
    assertEquals("L3", code(PinFixtures.spkiSha256))
    assertEquals("L5", code(null))
    // Same key, re-issued certificate: accepted by the key pin, so neither is reached.
    assertTrue(trusted(PinFixtures.after, PinFixtures.leafPin, PinFixtures.spkiSha256))
    assertFalse(trusted(PinFixtures.after, PinFixtures.leafPin, null))
  }

  /** 1a. A relay challenge without the pairing secret teaches nothing and gets no answer. */
  @Test fun aRelayChallengeWithoutThePairingSecretLearnsNoKeyAndGetsNoAnswer() {
    val c = saved(pin = null); val s = relayed(c); val sent = mutableListOf<String>()
    try {
      set(s, "ready", false)
      set(s, "socket", object : okhttp3.WebSocket {
        override fun request() = okhttp3.Request.Builder().url("http://127.0.0.1:49311").build()
        override fun queueSize() = 0L
        override fun send(text: String): Boolean { sent.add(text); return true }
        override fun send(bytes: okio.ByteString) = true
        override fun close(code: Int, reason: String?) = true
        override fun cancel() {}
      })
      set(s, "phoneNonce", "n".repeat(22))
      call(s, "receive", JSONObject().put("v", 1).put("type", "challenge").put("nonce", "c".repeat(24)).put("proof", "A".repeat(43))
        .put("keyPin", "x".repeat(43)).put("keyProof", "A".repeat(43)).toString())
      assertNull(s.computers.all().first { it.id == c.id }.keyPin)
      assertTrue(sent.toString(), sent.none { JSONObject(it).optString("type") == "answer" })
      assertEquals("L5", s.currentStatus?.code)
      // A later view cannot teach a key either: no verified challenge is outstanding.
      set(s, "closed", false)
      call(s, "receiveKeyChallenge", JSONObject().put("nonce", "c".repeat(24)).put("keyPin", "x".repeat(43)).put("keyProof", "A".repeat(43)))
      assertNull(s.computers.all().first { it.id == c.id }.keyPin)
    } finally { s.close() }
  }

  /** 2. More than sixteen computers, shared address and shared name; Forget removes exactly one. */
  @Test fun manyComputersSharingAnAddressAndNameAllStayUntilForgotten() {
    val ctx = SessionTestContext(); val store = ctx.computers()
    for (i in 0 until 40) store.save(saved(id = "computer-$i", name = "Same name", host = "192.168.1.9").copy(lastUsed = i.toLong()), "k$i".padEnd(24, 'k'))
    assertEquals(40, store.all().size)
    assertEquals((0 until 40).map { "k$it".padEnd(24, 'k') }.toSet(), store.all().map { store.secret(it.id) }.toSet())
    store.remove("computer-7")
    assertEquals(39, store.all().size); assertNull(store.secret("computer-7")); assertNotNull(store.secret("computer-8"))
  }

  /** 3. The pacer for older computers: order kept, nothing duplicated, the 65th waiting frame refused. */
  @Test fun legacyPacerKeepsOrderAndRefusesOnlyBeyondItsBound() {
    val q = DesktopEventQueue(); val out = mutableListOf<Int>(); var refused = 0
    for (i in 0 until 100) if (!q.offer(JSONObject().put("i", i), 1000.0) { out.add(it.getInt("i")) }) refused++
    var t = 1000.0
    while (q.pending) { t += 10.0; q.flush(t) { out.add(it.getInt("i")) } }
    assertEquals((0..64).toList(), out)
    assertEquals(35, refused)
    assertTrue("65 frames need 64 intervals", t - 1000.0 >= 64 * 70.0)
    // A computer that advertises a higher rate is not paced at all.
    val fast = DesktopEventQueue().apply { interval = 0.0 }; val all = mutableListOf<Int>()
    for (i in 0 until 500) assertTrue(fast.offer(JSONObject().put("i", i), 5.0) { all.add(it.getInt("i")) })
    assertEquals((0 until 500).toList(), all)
  }

  /** 3. controller-mode never reaches a computer; a game still receives it. */
  @Test fun controllerModeIsNotSentToAComputerButIsSentToAGame() {
    fun frames(computer: Boolean): List<String> {
      val ctx = SessionTestContext(); val s = ControllerSession(ctx, ctx.computers()); val sent = mutableListOf<String>()
      try {
        set(s, "socket", object : okhttp3.WebSocket {
          override fun request() = okhttp3.Request.Builder().url("http://127.0.0.1:49311").build()
          override fun queueSize() = 0L
          override fun send(text: String): Boolean { sent.add(text); return true }
          override fun send(bytes: okio.ByteString) = true
          override fun close(code: Int, reason: String?) = true
          override fun cancel() {}
        })
        set(s, "pairing", Pairing("wss://game.example/ws", "ABCD", "t".repeat(24), "https://game.example")); set(s, "closed", false); set(s, "ready", true); set(s, "network", "wifi")
        if (computer) set(s, "desktopPeer", true)
        s.event("controller-mode", JSONObject().put("mode", "gamepad"))
        return sent.filter { JSONObject(it).optString("event") == "controller-mode" }
      } finally { s.close() }
    }
    assertEquals(0, frames(true).size)
    assertEquals(1, frames(false).size)
  }

  /** 3. A known refusal keeps the app's words; an unknown one shows the host's cleaned text. */
  @Test fun knownRefusalsUseTheAppsWordsAndUnknownOnesTheHostsText() {
    assertEquals("C1", StatusCatalog.refusal("text_unavailable", "This computer cannot type text.").code)
    assertTrue(StatusCatalog.refusal("text_unavailable", "This computer cannot type text.").fromHost)
    assertFalse(StatusCatalog.refusal("text_unavailable", "bad\u0007text").fromHost)
    assertFalse(StatusCatalog.refusal("text_unavailable", "x".repeat(513)).fromHost)
    assertFalse(StatusCatalog.refusal("text_unavailable", "   ").fromHost)
  }
}

class OrientationGateSourceTest {
  @org.junit.Test fun systemLaunchHasLandscapeBoundsAndNoSecondController() {
    fun read(path: String) = java.io.File("src/main/" + path).readText()
    val main = read("AndroidManifest.xml").substringAfter("android:name=\".MainActivity\"").substringBefore(">")
    org.junit.Assert.assertTrue(main.contains("android:screenOrientation=\"sensorLandscape\""))
    org.junit.Assert.assertTrue(read("res/values/styles.xml").contains("android:windowBackground\">@android:color/black"))
    org.junit.Assert.assertTrue(read("res/values-v31/styles.xml").contains("android:windowSplashScreenAnimatedIcon\">@android:color/transparent"))
    val onCreate = read("java/controller/plus/MainActivity.kt").substringAfter("override fun onCreate(")
    org.junit.Assert.assertTrue(onCreate.indexOf("applyOrientation()") in 0 until onCreate.indexOf("L10n.configure"))
  }

  /** The first frame may wait for the final orientation, but a window the system will not turn is drawn anyway. */
  @org.junit.Test fun firstDrawNeverWaitsForever() {
    val source = java.io.File("src/main/java/controller/plus/MainActivity.kt").readText()
    val gate = source.substring(source.indexOf("private fun applyOrientation()"), source.indexOf("private fun askName()"))
    org.junit.Assert.assertTrue("multi-window draws at once", gate.contains("isInMultiWindowMode"))
    org.junit.Assert.assertTrue("the wait is bounded", gate.contains("OrientationGate.MAX_WAIT_MS"))
    org.junit.Assert.assertTrue(OrientationGate.MAX_WAIT_MS in 300L..2000L)
  }
}
