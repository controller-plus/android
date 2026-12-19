package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DirectUpgradeTest {
  private val address = DirectAddress("192.168.1.20", 49802)
  @Test fun relayAliasDoesNotChooseTheComputersSeat() {
    val upgrade = DirectUpgrade()
    upgrade.start(address, null, 0.0)
    val attempt = upgrade.due(500.0)!!
    upgrade.update(address, 600.0, "p1")
    assertFalse(upgrade.accept(attempt, "p2"))
    assertTrue(upgrade.accept(attempt, "p1"))
    upgrade.start(address, null, 1000.0)
    assertTrue(upgrade.accept(upgrade.due(1500.0)!!, "p3"))
  }
  @Test fun studioBroadcastBeforeWelcomeKeepsWaiting() {
    for (type in listOf("state", "view", "desktop-status", "ping"))
      assertEquals(DirectUpgrade.Response.WAITING, DirectUpgrade.response(JSONObject().put("v", 1).put("type", type)))
    assertEquals(DirectUpgrade.Response.WELCOME, DirectUpgrade.response(JSONObject("{\"v\":1,\"type\":\"welcome\",\"role\":\"player\",\"playerId\":\"p1\"}")))
    assertEquals(DirectUpgrade.Response.REJECTED, DirectUpgrade.response(JSONObject("{\"v\":1,\"type\":\"welcome\",\"role\":\"host\"}")))
    assertEquals(DirectUpgrade.Response.REJECTED, DirectUpgrade.response(JSONObject("{\"v\":1,\"type\":\"error\",\"code\":\"pairing_revoked\"}")))
  }
  @Test fun initialProbeAndBoundedBackoff() {
    val upgrade = DirectUpgrade()
    assertNull(upgrade.due(1000000.0))
    upgrade.start(address, "p1", 0.0)
    assertNull(upgrade.due(499.0))
    var now = 500.0
    for (delay in listOf(10000.0, 30000.0, 60000.0, 120000.0, 120000.0)) {
      val attempt = upgrade.due(now)!!
      assertEquals(now + 3000, attempt.deadline, 0.0)
      assertNull(upgrade.due(now + 1000))
      upgrade.failed(attempt, now + 3000)
      now += 3000 + delay
      assertEquals(now, upgrade.nextAt, 0.0)
      assertNull(upgrade.due(now - 1))
    }
    upgrade.stop()
    assertNull(upgrade.due(now + 1000000))
  }
  @Test fun changedAddressWakesProbeAndIgnoresStaleCallbacks() {
    val upgrade = DirectUpgrade()
    upgrade.start(address, "p1", 0.0)
    val first = upgrade.due(500.0)!!
    val changed = DirectAddress("192.168.1.30", 49803)
    upgrade.update(changed, 1000.0)
    assertNull(upgrade.due(2000.0))
    upgrade.failed(first, 3500.0)
    val second = upgrade.due(3500.0)!!
    assertEquals(changed, second.address)
    assertFalse(upgrade.accept(first, "p1"))
    upgrade.failed(first, 10000.0)
    assertEquals(second, upgrade.attempt)
    assertFalse(upgrade.accept(second, "p2"))
    assertTrue(upgrade.accept(second, "p1"))
    assertNull(upgrade.due(1000000.0))
    upgrade.start(address, "p1", 20000.0)
    val third = upgrade.due(20500.0)!!
    assertNotEquals(first.serial, third.serial)
    upgrade.update(address, 21000.0)
    assertEquals(third, upgrade.attempt)
  }
  @Test fun relayCloseIsQuietOnSuccessAndReplayedOnFailure() {
    val upgrade = DirectUpgrade()
    var ends = 0
    upgrade.start(address, "p1", 0.0)
    val candidate = upgrade.due(500.0)!!
    assertTrue(upgrade.deferRelayEnd { ends++ })
    assertTrue(upgrade.deferRelayEnd { ends += 100 })
    assertTrue(upgrade.accept(candidate, "p1"))
    assertEquals(0, ends)
    upgrade.start(address, "p1", 10000.0)
    val failed = upgrade.due(10500.0)!!
    assertTrue(upgrade.deferRelayEnd { ends++ })
    upgrade.failed(failed, 13500.0)
    assertEquals(1, ends)
    assertFalse(upgrade.deferRelayEnd { ends++ })
  }
  @Test fun addressHintsAreStrict() {
    assertEquals(address, DirectAddress.parse(JSONObject("{\"host\":\"192.168.1.20\",\"port\":49802}")))
    for (bad in listOf(
      "{\"host\":\"user@host\",\"port\":49802}", "{\"host\":\"host/path\",\"port\":49802}",
      "{\"host\":\"\",\"port\":49802}", "{\"host\":\"host\",\"port\":0}", "{\"host\":\"host\",\"port\":65536}",
      "{\"host\":\"host\",\"port\":12.5}", "{\"host\":\"host\",\"port\":true}", "{\"host\":\"host\",\"port\":\"49802\"}"
    )) assertNull(DirectAddress.parse(JSONObject(bad)))
    assertNull(DirectAddress.valid("bad:host", 49802))
    assertNull(DirectAddress.valid("10.0.0.1:123", 49802))
    assertNotNull(DirectAddress.valid("::1", 49802))
  }
  private class Clock : PacerTimers {
    var now = 0.0
    val pending = mutableMapOf<Runnable, Double>()
    override fun post(delayMs: Long, work: Runnable) { pending[work] = now + delayMs }
    override fun cancel(work: Runnable) { pending.remove(work) }
    fun advance(ms: Double) {
      val end = now + ms
      while (true) {
        val next = pending.minByOrNull { it.value }?.takeIf { it.value <= end } ?: break
        now = next.value; pending.remove(next.key); next.key.run()
      }
      now = end
    }
  }
  @Test fun releaseDuringSwitchIsReplayedOnceWithoutOldHeldCopies() {
    val clock = Clock(); val pacer = InputPacer(clock) { clock.now }; val upgrade = DirectUpgrade()
    var direct = false
    val relayPackets = mutableListOf<ByteArray>(); val directPackets = mutableListOf<ByteArray>()
    pacer.send = { bytes, _, _ -> (if (direct) directPackets else relayPackets).add(bytes) }
    val controls = Controls(); controls.buttons[0] = 1.0; pacer.update(controls)
    upgrade.start(address, "p1", 0.0)
    val candidate = upgrade.due(500.0)!!
    assertTrue(directPackets.isEmpty())
    controls.buttons[0] = 0.0; pacer.update(controls)
    assertEquals(0, relayPackets.last()[4].toInt())
    assertTrue(upgrade.accept(candidate, "p1"))
    direct = true; pacer.replay(controls)
    assertEquals(1, directPackets.size)
    assertEquals(0, directPackets[0][4].toInt())
    val oldCount = relayPackets.size
    clock.advance(310.0)
    assertEquals(oldCount, relayPackets.size)
    assertEquals(1, directPackets.size)
    pacer.stop()
  }
  @Test fun holdAcrossSwitchReleasesOnlyOnTheNewRoute() {
    val clock = Clock(); val pacer = InputPacer(clock) { clock.now }
    var direct = false
    val relayPackets = mutableListOf<ByteArray>(); val directPackets = mutableListOf<ByteArray>()
    pacer.send = { bytes, _, _ -> (if (direct) directPackets else relayPackets).add(bytes) }
    val controls = Controls(); controls.buttons[0] = 1.0; pacer.update(controls)
    direct = true; pacer.replay(controls)
    assertEquals(1, directPackets.size)
    assertEquals(1, directPackets[0][4].toInt())
    controls.buttons[0] = 0.0; pacer.update(controls)
    assertEquals(2, directPackets.size)
    assertEquals(0, directPackets.last()[4].toInt())
    assertEquals(1, relayPackets.size)
    pacer.stop()
  }
}
