package controller.plus

import org.junit.Assert.*
import org.junit.Test

class GameOriginTest {
  @Test fun showsOnlyTheHostThePhoneOpened() {
    assertEquals("games.example", GameOrigin.host("wss://games.example/ws?token=secret#frag"))
    assertEquals("192.168.1.20:48120", GameOrigin.host("ws://192.168.1.20:48120/ws?room=abc"))
    assertEquals("games.example", GameOrigin.host("wss://games.example:443/ws"))
    assertEquals("games.example", GameOrigin.host("wss://user:pass@GAMES.example/ws"))
  }

  @Test fun refusesAddressesThatAreNotPlainNetworkHosts() {
    for (bad in listOf(null, "", "javascript:alert(1)", "file:///etc/hosts", "wss:///ws", "not a url")) assertNull(bad, GameOrigin.host(bad))
  }

  @Test fun aRelayGameShowsTheServiceAndTheGamesClaimApart() {
    val o = GameOrigin.of("wss://relay.example/ws?room=r&token=t", relay = true, gameName = "Bank‮ Login")!!
    assertEquals("relay.example", o.host)
    assertEquals("relay.example · “Bank Login”", o.target)
  }

  @Test fun aDirectGameNeverShowsItsSuppliedName() {
    val o = GameOrigin.of("ws://10.0.0.5:48200/ws", relay = false, gameName = "controller.plus")!!
    assertEquals("10.0.0.5:48200", o.target)
  }
}
