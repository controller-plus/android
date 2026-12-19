package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Desktop remote join: the QR's relay fields and the computer join proof (vectors from remote.mjs). */
class RemoteTest {
  private val args = arrayOf("AAAAAAAAAAAAAAAAAAAAAA", "pairing-abc_123", "phoneNonce-0123456789ab", "computerNonce-0123456789xy")

  @Test fun proofMatchesTheDesktop() {
    val key = ComputerProof.key("S3cretPairingKeyText_0123456789abcdef")
    assertEquals("PuBPY5eZrtux8s6Fw0yJte8jo_HC-3uSzfjpktpv3Cw", ComputerProof.proof(key, "computer", args[0], args[1], args[2], args[3]))
    assertEquals("fuLzsRQ5ax1askhxCq2j82ruUdA5qfwV3cNnEzl6-0Y", ComputerProof.proof(key, "phone", args[0], args[1], args[2], args[3]))
  }

  @Test fun keyTextIsUtf8() {
    val key = ComputerProof.key("ключ-é-🔑-key-material-xx")
    assertEquals("Y_r0eMYoHP_xH6_b2m73wxfbVlWLRV_mYXsa7fbMHHA", ComputerProof.proof(key, "phone", args[0], args[1], args[2], args[3]))
  }

  @Test fun nonceIsLongEnough() {
    val n = ComputerProof.nonce()
    assertTrue(n.matches(Regex("^[A-Za-z0-9_-]{22,64}$")))
    assertTrue(ComputerProof.same(n, n))
    assertFalse(ComputerProof.same(n, ComputerProof.nonce()))
  }

  @Test fun relayFieldsFromTheQr() {
    assertEquals(RemoteLink("67BF34", "abcdefghijklmnopqrstuvwxyz_-01", "https://controller.plus"), RemoteLink.fields("67BF34~abcdefghijklmnopqrstuvwxyz_-01", null))
    assertEquals("http://192.168.1.4:4317", RemoteLink.fields("ABCD~abcdefghijklmnopqrstuvwxyz", "http://192.168.1.4:4317/")?.origin)
    assertNull(RemoteLink.fields(null, null))
    assertNull(RemoteLink.fields("67BF34", null))
    assertNull(RemoteLink.fields("abc~abcdefghijklmnopqrstuvwxyz", null))
    assertNull(RemoteLink.fields("67BF34~short", null))
    assertNull(RemoteLink.fields("67BF34~abcdefghijklmnopqrstuvwxyz", "javascript:alert(1)"))
    assertNull(RemoteLink.fields("67BF34~abcdefghijklmnopqrstuvwxyz", "https://evil.example/path"))
  }

  @Test fun onlyTrustedRelaysAreUsed() {
    assertTrue(RemoteLink.allowed("https://controller.plus", ""))
    assertTrue(RemoteLink.allowed("https://controller.plus/", ""))
    assertFalse(RemoteLink.allowed("https://evil.example", ""))
    assertTrue(RemoteLink.allowed("https://relay.example:8443", "https://other.example, https://relay.example:8443"))
    assertFalse(RemoteLink.allowed("http://relay.example:8443", "https://relay.example:8443"))
    assertEquals("wss://controller.plus/relay/ws", RemoteLink.endpoint("https://controller.plus"))
    assertEquals("ws://10.0.2.2:4357/relay/ws", RemoteLink.endpoint("http://10.0.2.2:4357"))
  }
}
