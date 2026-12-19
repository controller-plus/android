package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Games ask for temporary things; only a remembered computer or the player on this phone changes saved settings. */
class SettingsConsentTest {
  private fun set(o: Any, key: String, value: Any?) { o.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(o, value) }
  private fun call(o: Any, name: String, vararg args: Any?) = o.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(o, *args)
  private fun frame(s: ControllerSession, type: String, body: JSONObject = JSONObject()) { call(s, "receive", body.put("v", 1).put("type", type).toString()) }
  private val personal = JSONObject().put("button-sound", "off").put("button-haptics", "off").put("steering", "drag").put("finish", "classic").put("mode", "wheel")

  private class Seen { val settings = mutableListOf<JSONObject?>(); val requests = mutableListOf<JSONObject>() }
  private fun game(room: String = "room1"): Pairing = Pairing("wss://games.example/ws", room, "token", "https://games.example")
  private fun session(pairing: Pairing, remembered: RememberedComputer? = null): Pair<ControllerSession, Seen> {
    val context = SessionTestContext()
    val s = ControllerSession(context, context.computers().apply { if (remembered != null) save(remembered, "s".repeat(43)) })
    if (remembered != null) set(s, "computerId", remembered.id)
    set(s, "pairing", pairing); set(s, "closed", false); set(s, "network", "wifi")
    val seen = Seen()
    s.onSettings = { seen.settings.add(it) }
    s.onGameRequest = { seen.requests.add(it) }
    return s to seen
  }
  /** A welcome that claims everything a host can claim about itself. */
  private fun boastfulWelcome(s: ControllerSession) {
    frame(s, "welcome", JSONObject().put("playerId", "p1").put("settings", 1)
      .put("computer", JSONObject().put("name", "My Computer"))
      .put("manifest", JSONObject().put("policy", JSONObject().put("desktopControl", true))))
    set(s, "ready", true)
  }

  @Test fun aGameDeclaringItselfAComputerCannotChangePersonalSettings() {
    val (s, seen) = session(game())
    try {
      boastfulWelcome(s)
      assertTrue(s.settingsFrames)
      assertFalse(s.settingsTrusted)
      frame(s, "settings", JSONObject().put("set", personal))
      assertTrue(seen.settings.isEmpty())
      // The shape request survives as a temporary game request, nothing else does.
      assertEquals(1, seen.requests.size)
      assertEquals(listOf("mode"), seen.requests[0].keys().asSequence().toList())
      assertEquals("wheel", seen.requests[0].getString("mode"))
    } finally { s.close() }
  }

  @Test fun aRememberedComputerKeepsTheCompanionSettingsPanel() {
    val c = RememberedComputer("consent-pc", "Desk", "macOS", "127.0.0.1", 49611, "/ws", PinFixtures.leafPin, "http://127.0.0.1:49610", 0, keyPin = PinFixtures.spkiSha256)
    val (s, seen) = session(Pairing.remembered(c, "s".repeat(43)), c)
    try {
      boastfulWelcome(s)
      assertTrue(s.settingsTrusted)
      frame(s, "settings", JSONObject().put("set", personal))
      assertEquals(personal.toString(), seen.settings.single().toString())
      assertTrue(seen.requests.isEmpty())
    } finally { s.close() }
  }

  @Test fun aForgottenComputerIdIsNotTrust() {
    val c = RememberedComputer("gone-pc", "Desk", "macOS", "127.0.0.1", 49611, "/ws", PinFixtures.leafPin, "http://127.0.0.1:49610", 0)
    val (s, _) = session(game())
    try { set(s, "computerId", c.id); assertFalse(s.settingsTrusted) } finally { s.close() }
  }

  @Test fun aLocalGrantCoversOnlyThatPeerAndEndsOnLeaving() {
    val (s, seen) = session(game("room1"))
    try {
      boastfulWelcome(s)
      s.allowSettings()
      assertTrue(s.settingsTrusted)
      frame(s, "settings", JSONObject().put("set", personal))
      assertEquals(1, seen.settings.size)
      // A different room (another game on the same service) does not inherit it.
      set(s, "pairing", game("room2"))
      assertFalse(s.settingsTrusted)
      set(s, "pairing", game("room1"))
      assertTrue(s.settingsTrusted)
      s.close(forgetSeat = true)
      assertFalse(s.settingsTrusted)
    } finally { s.close() }
  }

  @Test fun thePlayersMenuAllowGrantsThisConnectionAndKeepsTheOriginStrip() {
    val (s, seen) = session(game("room1"))
    try {
      boastfulWelcome(s)
      // The menu row appears because the host offers settings, and its question names the host the phone opened.
      assertTrue(s.settingsOffered)
      assertTrue(SettingsConsent.question(s.gameOrigin, "My Computer").contains("games.example"))
      assertTrue(s.gameOriginShown)
      // The game's own settings frame grants nothing.
      frame(s, "settings", JSONObject().put("set", personal).put("allow", true))
      assertFalse(s.settingsTrusted); assertTrue(seen.settings.isEmpty())
      // The player presses Allow for the peer the panel was opened for.
      val asked = s.peerKey
      assertTrue(SettingsConsent.sameOffer(asked, s.peerKey, s.settingsOffered))
      s.allowSettings()
      assertTrue(s.settingsTrusted)
      assertFalse(s.settingsOffered)
      // Settings consent is not content trust: the disconnect and identity strip stays.
      assertTrue(s.gameOriginShown)
      frame(s, "settings", JSONObject().put("set", personal))
      assertEquals(1, seen.settings.size)
      // An Allow pressed after the connection changed grants nothing.
      assertFalse(SettingsConsent.sameOffer(asked, "https://games.example#room2", true))
      assertFalse(SettingsConsent.sameOffer(asked, asked, false))
    } finally { s.close() }
  }

  @Test fun aRememberedIdWithoutItsSavedPairingIsNotTrusted() {
    // The computer is saved, but this connection came from a fresh scan: no saved key, no pin.
    val c = RememberedComputer("scan-pc", "Desk", "macOS", "127.0.0.1", 49611, "/ws", PinFixtures.leafPin, "http://127.0.0.1:49610", 0)
    val (s, seen) = session(game(), c)
    try {
      boastfulWelcome(s)
      assertFalse(s.rememberedAuthenticated)
      assertFalse(s.settingsTrusted)
      assertTrue(s.gameOriginShown)
      frame(s, "settings", JSONObject().put("set", personal))
      assertTrue(seen.settings.isEmpty())
    } finally { s.close() }
  }

  @Test fun aRememberedComputerIsTrustedOnlyAfterItsWelcome() {
    val c = RememberedComputer("early-pc", "Desk", "macOS", "127.0.0.1", 49611, "/ws", PinFixtures.leafPin, "http://127.0.0.1:49610", 0, keyPin = PinFixtures.spkiSha256)
    val (s, _) = session(Pairing.remembered(c, "s".repeat(43)), c)
    try {
      assertFalse(s.settingsTrusted)
      boastfulWelcome(s)
      assertTrue(s.rememberedAuthenticated)
      assertFalse(s.gameOriginShown)
    } finally { s.close() }
  }

  @Test fun aGrantWithoutAPeerIsIgnored() {
    val consent = SettingsConsent()
    consent.grant(null); assertFalse(consent.trusted(false, null))
    consent.grant(""); assertFalse(consent.trusted(false, ""))
    consent.grant("a#1"); assertTrue(consent.trusted(false, "a#1")); assertFalse(consent.trusted(false, "a#2"))
    consent.reset(); assertFalse(consent.trusted(false, "a#1"))
  }

  @Test fun anUntrustedGameReadsOnlyTheShapeRow() {
    val rows = JSONArray().put(JSONObject().put("id", "mode")).put(JSONObject().put("id", "button-sound")).put(JSONObject().put("id", "remote-motion"))
    assertEquals(listOf("mode"), SettingsConsent.reports(rows, trusted = false).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } })
    assertEquals(3, SettingsConsent.reports(rows, trusted = true).length())
  }

  @Test fun gameRequestsDropNonStringsAndPersonalRows() {
    assertEquals(0, SettingsConsent.gameRequests(JSONObject().put("mode", 3).put("button-sound", "off")).length())
    assertEquals(0, SettingsConsent.gameRequests(null).length())
  }
}
