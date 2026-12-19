package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wire format 1 must produce the SDK's exact bytes (vectors from opensource/sdk/src/wire.mjs). */
class WireTest {
  private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
  private fun neutral() = Controls()

  @Test fun neutralIsSixBytes() = assertArrayEquals(bytes(1, 1, 0, 0, 0, 0), Wire.encodeInput(neutral(), 1))

  @Test fun buttonsSetBits() {
    val c = neutral()
    c.buttons[0] = 1.0
    c.buttons[15] = 1.0
    assertArrayEquals(bytes(1, 2, 0, 0, 1, 128), Wire.encodeInput(c, 2))
  }

  @Test fun sticksRoundLikeJavaScript() {
    val c = neutral()
    c.axes[0] = 1.0; c.axes[1] = -1.0; c.axes[2] = 0.5
    assertArrayEquals(bytes(1, 3, 0, 1, 0, 0, 127, 129, 64, 0), Wire.encodeInput(c, 3))
  }

  @Test fun analogTriggerAddsTwoBytes() {
    val c = neutral()
    c.buttons[6] = 0.5
    assertArrayEquals(bytes(1, 4, 0, 2, 64, 0, 128, 0), Wire.encodeInput(c, 4))
  }

  @Test fun fullTriggerIsJustABit() {
    val c = neutral()
    c.buttons[6] = 1.0
    assertArrayEquals(bytes(1, 5, 0, 0, 64, 0), Wire.encodeInput(c, 5))
  }

  @Test fun motionVectors() {
    val c = neutral()
    c.motion = mapOf("gyro" to doubleArrayOf(1.0, -2.0, 3.0), "accel" to doubleArrayOf(0.0, 9.81, 0.0), "orientation" to doubleArrayOf(0.0, 0.0, 0.7071, 0.7071))
    assertArrayEquals(bytes(1, 6, 0, 28, 0, 0, 71, 1, 114, 253, 213, 3, 0, 0, 136, 12, 0, 0, 0, 0, 0, 0, 130, 90, 130, 90), Wire.encodeInput(c, 6))
  }

  @Test fun mixedStateAndSequenceWrap() {
    val c = neutral()
    c.axes[0] = -0.5; c.axes[1] = 0.25; c.axes[2] = -1.0; c.axes[3] = 1.0
    c.buttons[7] = 0.2
    c.buttons[12] = 1.0
    assertArrayEquals(bytes(1, 44, 1, 3, 0, 16, 193, 32, 129, 127, 0, 51), Wire.encodeInput(c, 65536 + 300))
  }

  @Test fun pingAndPong() {
    assertArrayEquals(bytes(2, 7, 0, 12, 0), Wire.encodePing(7, 12.4))
    assertArrayEquals(bytes(2, 2, 1, 255, 255), Wire.encodePing(258, null))
    assertArrayEquals(bytes(3, 1, 2), Wire.encodePong(513))
    assertEquals(513, Wire.id(bytes(3, 1, 2), Wire.PONG))
    assertEquals(258, Wire.id(bytes(2, 2, 1, 255, 255), Wire.PING))
    assertNull(Wire.id(bytes(3, 1, 2), Wire.PING))
  }

  @Test fun jitterIsOneStep() {
    val a = neutral().apply { axes[0] = 0.5 }
    val b = neutral().apply { axes[0] = 0.5 + 1.0 / 127 }
    val far = neutral().apply { axes[0] = 0.6 }
    assertTrue(Wire.jitterOnly(Wire.encodeInput(a, 1), Wire.encodeInput(b, 2)))
    assertFalse(Wire.jitterOnly(Wire.encodeInput(a, 1), Wire.encodeInput(far, 2)))
    val pressed = neutral().apply { axes[0] = 0.5; buttons[0] = 1.0 }
    assertFalse(Wire.jitterOnly(Wire.encodeInput(a, 1), Wire.encodeInput(pressed, 2)))
  }

  @Test fun routeClassification() {
    assertEquals("turn", PeerLink.classify("relay", "srflx", "1.2.3.4"))
    assertEquals("turn", PeerLink.classify("host", "relay", "1.2.3.4"))
    assertEquals("lan", PeerLink.classify("host", "host", "8.8.8.8"))
    assertEquals("lan", PeerLink.classify("srflx", "srflx", "192.168.1.20"))
    assertEquals("lan", PeerLink.classify("srflx", "prflx", "172.20.4.1"))
    assertEquals("p2p", PeerLink.classify("srflx", "srflx", "81.2.3.4"))
  }

  @Test fun turnCredentialsGoIntoTheUrl() {
    val servers = JSONArray()
      .put(JSONObject().put("urls", JSONArray().put("stun:stun.cloudflare.com:3478")))
      .put(JSONObject().put("urls", JSONArray().put("turn:turn.cloudflare.com:3478?transport=udp").put("turn:turn.cloudflare.com:3478?transport=tcp").put("turns:turn.cloudflare.com:5349?transport=tcp"))
        .put("username", "user name~1").put("credential", "p@ss/w*rd"))
    assertEquals(
      listOf("stun:stun.cloudflare.com:3478", "turn:user%20name~1:p%40ss%2Fw%2Ard@turn.cloudflare.com:3478?transport=udp"),
      PeerLink.flatten(servers),
    )
  }

  private fun assertArrayEquals(expected: ByteArray, actual: ByteArray) =
    assertEquals(expected.map { it.toInt() and 0xff }, actual.map { it.toInt() and 0xff })
}
