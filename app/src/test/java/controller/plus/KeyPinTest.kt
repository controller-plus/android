package controller.plus

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import okhttp3.OkHttpClient
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.lang.reflect.Proxy
import javax.net.ssl.SSLSession
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.util.Base64

class KeyPinTest {
  private fun cert(encoded: String) = CertificateFactory.getInstance("X.509")
    .generateCertificate(Base64.getDecoder().decode(encoded).inputStream()) as X509Certificate
  private fun client(pin: String? = null) = PinnedConnection.client(OkHttpClient(), PinFixtures.leafPin, pin)
  private fun trusted(encoded: String, key: String? = null): Boolean = try {
    client(key).x509TrustManager!!.checkServerTrusted(arrayOf(cert(encoded)), "EC"); true
  } catch (_: CertificateException) { false }
  @Test fun sameKeyRenewalKeepsLeafCompatibilityAndChecksValidityAndHost() {
    assertTrue(trusted(PinFixtures.before))
    assertTrue(trusted(PinFixtures.before, "x".repeat(43)))
    assertFalse(trusted(PinFixtures.after))
    assertTrue(trusted(PinFixtures.after, PinFixtures.spkiSha256))
    assertFalse(trusted(PinFixtures.after, "x".repeat(43)))
    assertFalse(trusted(PinFixtures.expired, PinFixtures.spkiSha256))
    val session = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SSLSession::class.java)) { _, method, _ ->
      if (method.name == "getPeerCertificates") arrayOf(cert(PinFixtures.after)) else null
    } as SSLSession
    assertTrue(client(PinFixtures.spkiSha256).hostnameVerifier.verify("192.0.2.21", session))
    assertFalse(client(PinFixtures.spkiSha256).hostnameVerifier.verify("192.0.2.22", session))
  }
  @Test fun identityDiagnosticsDistinguishAnUnrecognizedKeyFromAnExpiredCertificate() {
    for ((encoded, key, mismatch) in listOf(
      Triple(PinFixtures.after, "x".repeat(43), true),
      Triple(PinFixtures.expired, PinFixtures.spkiSha256, false),
    )) {
      try {
        client(key).x509TrustManager!!.checkServerTrusted(arrayOf(cert(encoded)), "EC")
        fail("Invalid certificate accepted")
      } catch (error: CertificateException) {
        assertEquals(mismatch, PinnedConnection.identityMismatch(error))
      }
    }
  }
  private fun set(s: Any, key: String, value: Any?) { s.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(s, value) }
  private fun call(s: Any, name: String, vararg args: Any?) = s.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(s, *args)
  private fun session(): Pair<ControllerSession, RememberedComputer> {
    val context = SessionTestContext(); val computers = context.computers()
    val c = RememberedComputer("key-pin-regression", "Test", "macOS", "127.0.0.1", 49809, "/ws", PinFixtures.leafPin,
      "http://127.0.0.1:49801", 0, "https://controller.plus", "r".repeat(22))
    computers.save(c, "s".repeat(43))
    val s = ControllerSession(context, computers)
    set(s, "computerId", c.id); set(s, "closed", false)
    return s to c
  }
  @Test fun leafPinnedDirectWelcomeMigratesAndSurvivesRenewal() {
    val (s, c) = session()
    try {
      set(s, "pairing", Pairing.remembered(c, "s".repeat(43)))
      call(s, "remember", JSONObject().put("keyPin", PinFixtures.spkiSha256))
      val saved = s.computers.all().first()
      assertEquals(PinFixtures.spkiSha256, saved.keyPin)
      assertEquals(c.fingerprint, saved.fingerprint)
      assertTrue(trusted(PinFixtures.after, saved.keyPin))
      val active = s.javaClass.getDeclaredField("pairing").apply { isAccessible = true }.get(s) as Pairing
      assertTrue("An automatic reconnect must use the key just learned in this session", trusted(PinFixtures.after, active.keyPin))
    } finally { s.close() }
  }
  @Test fun relayProofMigratesAndRejectsForgeryAndHints() {
    val (s, c) = session()
    try {
      set(s, "pairing", Pairing.remote(c, "s".repeat(43)))
      call(s, "remember", JSONObject().put("keyPin", PinFixtures.spkiSha256))
      call(s, "receive", JSONObject().put("v", 1).put("type", "view").put("view", JSONObject().put("kind", "gamepad").put("keyPin", PinFixtures.spkiSha256)).toString())
      assertNull(s.computers.all().first().keyPin)
      val nonce = "n".repeat(22); val computer = "r".repeat(22)
      val key = MessageDigest.getInstance("SHA-256").digest("s".repeat(43).toByteArray())
      val proof = ComputerProof.proof(key, "computer", computer, c.id, "", nonce)
      val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
      val message = listOf("controller.plus key pin v1", computer, c.id, "", nonce, PinFixtures.spkiSha256).joinToString("\n")
      val keyProof = Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(message.toByteArray()))
      val challenge = JSONObject().put("v", 1).put("type", "challenge").put("nonce", nonce).put("proof", proof).put("keyPin", PinFixtures.spkiSha256)
      call(s, "receive", challenge.put("keyProof", "x".repeat(43)).toString())
      assertNull(s.computers.all().first().keyPin)
      set(s, "closed", false)
      call(s, "receive", challenge.put("keyProof", keyProof).toString())
      val saved = s.computers.all().first()
      assertEquals(PinFixtures.spkiSha256, saved.keyPin)
      assertTrue(trusted(PinFixtures.after, saved.keyPin))
      assertEquals(PinFixtures.spkiSha256, Pairing.remembered(saved, "s".repeat(43)).keyPin)
      assertEquals(saved, RememberedComputer.from(saved.json()))
    } finally { s.close() }
  }
  @Test fun strippedChallengeRequiresItsVerifiedNonceAndProofWhenRetransmitted() {
    val (s, c) = session()
    try {
      val secret = "s".repeat(43); val computer = "r".repeat(22); val nonce = "n".repeat(22)
      set(s, "pairing", Pairing.remote(c, secret))
      val key = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray())
      val proof = ComputerProof.proof(key, "computer", computer, c.id, "", nonce)
      val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
      val message = listOf("controller.plus key pin v1", computer, c.id, "", nonce, PinFixtures.spkiSha256).joinToString("\n")
      val keyProof = Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(message.toByteArray()))
      val challenge = JSONObject().put("nonce", nonce).put("keyPin", PinFixtures.spkiSha256).put("keyProof", keyProof)
      fun view(value: JSONObject) = call(s, "receive", JSONObject().put("v", 1).put("type", "view").put("view", JSONObject().put("kind", "gamepad").put("keyChallenge", value)).toString())
      view(challenge)
      assertNull(s.computers.all().first().keyPin)
      call(s, "receive", JSONObject().put("v", 1).put("type", "challenge").put("nonce", nonce).put("proof", proof).toString())
      view(JSONObject(challenge.toString()).put("keyProof", "x".repeat(43)))
      assertNull(s.computers.all().first().keyPin)
      view(JSONObject(challenge.toString()).put("nonce", "other"))
      assertNull(s.computers.all().first().keyPin)
      view(challenge)
      val saved = s.computers.all().first()
      assertEquals(PinFixtures.spkiSha256, saved.keyPin)
      assertTrue(trusted(PinFixtures.after, saved.keyPin))
    } finally { s.close() }
  }
  @Test fun validatesKeyPinsAndReadsOldSavedMetadata() {
    assertTrue(Pairing.validKeyPin(PinFixtures.spkiSha256))
    assertFalse(Pairing.validKeyPin("invalid"))
    val (session, computer) = session()
    try {
      assertNull(RememberedComputer.from(computer.json()).keyPin)
      assertEquals(PinFixtures.spkiSha256, RememberedComputer.from(computer.copy(keyPin = PinFixtures.spkiSha256).json()).keyPin)
    } finally { session.close() }
  }
}
