package controller.plus

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PairingDecisionTest {
  private val fingerprint = "a".repeat(64)
  private val computer = RememberedComputer(
    id = "test-pairing", name = "Test computer", os = "test", host = "192.0.2.1", port = 47010,
    path = "/ws", fingerprint = fingerprint, origin = "https://example.invalid", lastUsed = 0,
    relayOrigin = "https://example.invalid", relayId = "A".repeat(22),
  )

  @Test fun sameFingerprintWithRelayIdUsesTheSavedPairing() {
    assertSame(computer, Pairing.rememberedForScan(fingerprint, listOf(computer)))
  }

  @Test fun sameFingerprintWithoutRelayIdUsesTheSavedPairing() {
    val localOnly=computer.copy(relayId=null)
    assertSame(localOnly,Pairing.rememberedForScan(fingerprint,listOf(localOnly)))
  }

  @Test fun differentFingerprintUsesTheScannedCode() {
    assertNull(Pairing.rememberedForScan("b".repeat(64), listOf(computer)))
  }

  @Test fun codeWithoutFingerprintUsesTheScannedCode() {
    assertNull(Pairing.rememberedForScan(null, listOf(computer)))
  }

  @Test fun skipsOtherComputersAndMatchesWithoutARelayId() {
    val other = computer.copy(id = "other-pairing", fingerprint = "b".repeat(64))
    val localOnly = computer.copy(id = "local-pairing", relayId = null)
    assertSame(localOnly, Pairing.rememberedForScan(fingerprint, listOf(other, localOnly, computer)))
    assertNull(Pairing.rememberedForScan(fingerprint, emptyList()))
  }
}
