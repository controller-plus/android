package controller.plus

import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.max

/** The phone follow-ups of 11 November 2026: deck icons, the desktop's codes, long LCD values, Get Pro upright. */
class PhoneFollowupsTest {
  private fun get(o: Any, key: String): Any? = o.javaClass.getDeclaredField(key).apply { isAccessible = true }.get(o)
  private fun set(o: Any, key: String, value: Any?) { o.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(o, value) }
  private fun call(o: Any, name: String, vararg args: Any?): Any? = o.javaClass.declaredMethods.first {
    it.name == name && it.parameterCount == args.size
  }.apply { isAccessible = true }.invoke(o, *args)

  // Deck icons (surface-icons-2)

  private val sdkIcons = listOf("undo", "clear", "check", "cross", "back", "next", "play", "pause", "up", "down", "left", "right", "star", "heart", "eye", "lock", "bell", "mic", "mic-off", "speaker", "speaker-off", "volume-up", "volume-down", "plus", "minus", "skip-next", "skip-prev", "refresh", "gamepad", "tab", "home", "camera", "chat", "dot", "keyboard", "trackpad")
  private val deckIcons = listOf("search", "screenshot", "copy", "paste", "cut", "save", "folder", "windows", "desktop", "code", "slides", "hand", "share", "call-end", "globe", "settings", "trash", "music")

  @Test fun everyIconTheDesktopCanSendIsKept() {
    assertEquals(54, GameSurfaceModel.ICONS.toSet().size)
    assertEquals((sdkIcons + deckIcons).toSet(), GameSurfaceModel.ICONS.toSet())
    assertEquals(deckIcons, GameSurfaceModel.SURFACE_ICONS_2)
    for (icon in GameSurfaceModel.ICONS) {
      val view = JSONObject("""{"v":1,"id":"deck/home/home","root":{"type":"keys","shape":"screen","keys":[{"id":"k","label":"Key","icon":"$icon","fill":true,"color":"#3b82f6","event":"deck-key"}]}}""")
      val surface = GameSurfaceModel.normalizeSurface(view)!!
      assertEquals(icon, surface.getJSONObject("root").getJSONArray("keys").getJSONObject(0).optString("icon"))
    }
    val unknown = GameSurfaceModel.normalizeSurface(JSONObject("""{"v":1,"id":"x","root":{"type":"keys","keys":[{"id":"k","label":"Key","icon":"spaceship","event":"e"}]}}"""))!!
    assertFalse("An icon the phone cannot draw is dropped, so the name shows", unknown.getJSONObject("root").getJSONArray("keys").getJSONObject(0).has("icon"))
  }

  @Test fun helloAnnouncesTheDeckIconsAndAWelcomeKeepsThem() {
    assertTrue("surface-icons-2" in ControllerSession.FEATURES)
    Desk().use { d ->
      val hello = call(d.session, "hello", get(d.session, "pairing"), false) as JSONObject
      val features = hello.getJSONArray("features").let { a -> (0 until a.length()).map { a.getString(it) } }
      assertTrue(features.contains("surface-icons-2"))
      assertTrue(d.session.features.contains("surface-icons-2"))
    }
    Desk(echo = listOf("surface-quick")).use { d -> assertFalse("A desktop that does not echo it gets no new icons", d.session.features.contains("surface-icons-2")) }
  }

  // The desktop's codes as notices

  private class Socket : WebSocket {
    val frames = mutableListOf<Any>()
    override fun request() = Request.Builder().url("http://127.0.0.1:49109").build()
    override fun queueSize() = 0L
    override fun send(text: String): Boolean { frames.add(text); return true }
    override fun send(bytes: ByteString): Boolean { frames.add(bytes); return true }
    override fun close(code: Int, reason: String?) = true
    override fun cancel() {}
  }
  private inner class Desk(os: String? = "macOS", remembered: Boolean = true, echo: List<String> = ControllerSession.FEATURES) : AutoCloseable {
    val context = SessionTestContext()
    val computer = RememberedComputer("followups", "Studio Mac", "macOS", "127.0.0.1", 49109, "/ws",
      PinFixtures.leafPin, "http://127.0.0.1:49101", 0, "http://localhost:49101", "r".repeat(22))
    val session = ControllerSession(context, context.computers().apply { if (remembered) save(computer, "s".repeat(43)) })
    val diagnostics = mutableListOf<String?>()
    init {
      val seats = object : SeatStore(context) {
        private val values = mutableMapOf<String, String>()
        override fun read(id: String) = values[id]
        override fun write(id: String, value: String?) { if (value == null) values.remove(id) else values[id] = value }
      }
      set(session, "store", seats)
      set(session, "pairing", Pairing("ws://127.0.0.1:49101/relay/ws", "", "", "http://127.0.0.1:49101",
        computerJoin = ComputerJoin("r".repeat(22), computer.id, "s".repeat(43))))
      if (remembered) set(session, "computerId", computer.id)
      set(session, "closed", false); set(session, "socket", Socket())
      session.clock = { 10000.0 }
      set(session, "network", "wifi")
      frame("welcome", JSONObject().put("role", "player").put("playerId", "p1").put("wire", 1).put("features", JSONArray(echo))
        .put("computer", JSONObject().put("name", "Studio Mac").put("version", "1.13.0").apply { if (os != null) put("os", os) }))
      view(JSONObject().put("kind", "gamepad").put("desktop", true).put("hint", "Gamepad: ready to play."))
      session.onDiagnostic = { diagnostics.add(it?.code) }
    }
    fun frame(type: String, value: JSONObject = JSONObject()) = call(session, "receive", JSONObject(value.toString()).put("v", 1).put("type", type).toString())
    fun view(value: JSONObject) = frame("view", JSONObject().put("view", value))
    /** The 1.13 desktop's state frame: this phone's row (approved) with [problem], and another phone's. */
    fun state(problem: String?, other: String? = "accessibility") = frame("state", JSONObject().put("room", JSONObject().put("name", "Your computer").put("players", JSONArray()
      .put(JSONObject().put("id", "p1").put("name", "Alex").put("connected", true).put("approved", true)
        .put("inputProblem", problem?.let { JSONObject().put("code", it).put("text", "Words for the computer").put("hint", "A hint") } ?: JSONObject.NULL))
      .put(JSONObject().put("id", "p2").put("name", "Sam").put("connected", true).put("approved", true)
        .put("inputProblem", other?.let { JSONObject().put("code", it) } ?: JSONObject.NULL)))))
    override fun close() = session.close()
  }

  @Test fun eachDesktopProblemBecomesItsSharedCode() {
    val expected = mapOf("helper" to "D3", "accessibility" to "D1", "system" to "D1", "direct" to "D6",
      "layout-approval" to "D5", "system-approval" to "D5", "gamepad" to "D2", "old-app" to "V1")
    for ((problem, code) in expected) {
      assertEquals(problem, code, StatusCatalog.desktopCode(problem))
      Desk().use { d ->
        d.state(problem)
        assertEquals(problem, code, d.session.desktopProblem?.code)
        assertEquals(problem, code, d.session.currentStatus?.code)
      }
    }
    for (problem in listOf(null, "", "disconnected", "a-future-problem")) {
      assertNull(StatusCatalog.desktopCode(problem))
      Desk().use { d -> d.state(problem); assertNull(d.session.desktopProblem); assertNull(d.session.currentStatus) }
    }
    // Only this phone's row counts: another phone's problem never shows here.
    Desk().use { d -> d.state(null, other = "helper"); assertNull(d.session.currentStatus) }
  }

  @Test fun theWordsSayWhatHappenedThenTheOneThingToDo() {
    Desk().use { d ->
      d.state("accessibility")
      assertEquals("Studio Mac cannot press keys yet.\nOn the computer, allow Controller+ in System Settings › Privacy & Security › Accessibility.", d.session.currentStatus!!.text)
      assertEquals("warning", d.session.currentStatus!!.level)
      d.state("layout-approval")
      assertEquals("Waiting for Studio Mac to allow the mouse and keyboard.\nClick Allow next to this phone on the computer.", d.session.currentStatus!!.text)
      assertEquals("info", d.session.currentStatus!!.level)
      d.state("gamepad")
      assertEquals("Studio Mac cannot make a gamepad, so gamepad buttons do nothing.\nChoose keys for them in Controller+ on the computer.", d.session.currentStatus!!.text)
      d.state("helper")
      assertEquals("Studio Mac cannot press keys right now.\nQuit and reopen Controller+ on the computer.", d.session.currentStatus!!.text)
      d.state("direct")
      assertEquals("Deck, trackpad and keyboard need a direct connection.\nUse the Controller+ app on the same Wi-Fi as the computer. Open Connection details if you are already on that Wi-Fi.", d.session.currentStatus!!.text)
      d.state("old-app")
      assertEquals("Update Controller+ to play this.\nInstall the latest Controller+ app on this phone.", d.session.currentStatus!!.text)
      // The LCD shows the code as its badge and these two lines below it.
      assertEquals("V1 · Update Controller+ to play this.\nInstall the latest Controller+ app on this phone.", StatusCatalog.lcd(d.session.currentStatus!!))
    }
    // A Windows or Linux computer's input permission has its own steps; without a remembered name, "Your computer".
    Desk(os = "Windows", remembered = false).use { d ->
      d.state("system")
      assertEquals("Your computer cannot press keys yet.\nOn the computer, allow Controller+ to press keys, then reopen it.", d.session.currentStatus!!.text)
      d.state("layout-approval")
      assertEquals("Waiting for your computer to allow the mouse and keyboard.\nClick Allow next to this phone on the computer.", d.session.currentStatus!!.text)
      // Only a Mac reports Accessibility.
      d.state("accessibility")
      assertTrue(d.session.currentStatus!!.text.endsWith("System Settings › Privacy & Security › Accessibility."))
    }
    // An older desktop that sends no OS: the remembered computer's.
    Desk(os = null).use { d -> d.state("system"); assertTrue(d.session.currentStatus!!.text.endsWith("Accessibility.")) }
  }

  @Test fun itStaysWhileTheRowKeepsItThenClears() {
    Desk().use { d ->
      d.state("accessibility")
      val first = d.diagnostics.size
      repeat(5) { d.state("accessibility") }
      assertEquals("The same state again is not a new notice", first, d.diagnostics.size)
      // A state without this phone's row (presence only) keeps it.
      d.frame("state", JSONObject().put("room", JSONObject().put("host", true)))
      assertEquals("D1", d.session.currentStatus?.code)
      d.state(null)
      assertNull(d.session.desktopProblem); assertNull(d.session.currentStatus)
      assertEquals(null, d.diagnostics.last())
      assertTrue(d.session.journal.text().contains("[D1] Studio Mac cannot press keys yet."))
      d.close()
      assertNull(d.session.desktopProblem)
    }
  }

  @Test fun theComputersOwnNoticeWinsThenTheProblemThenWaitingAndQuietAdvice() {
    Desk().use { d ->
      d.state("direct")
      d.view(JSONObject().put("kind", "gamepad").put("desktop", true)
        .put("notice", JSONObject().put("code", "D6").put("level", "info").put("text", "Using Gamepad. The button deck needs a direct connection to this computer on the same Wi-Fi.")))
      assertEquals("Using Gamepad. The button deck needs a direct connection to this computer on the same Wi-Fi.", d.session.currentStatus!!.text)
      d.view(JSONObject().put("kind", "gamepad").put("desktop", true))
      assertEquals("D6", d.session.currentStatus!!.code); assertFalse(d.session.currentStatus!!.fromHost)
      d.state("accessibility")
      for (quiet in listOf("G1", "N4", "L4", "L2")) {
        d.session.showStatus(StatusCatalog.of(quiet, ping = 180))
        assertEquals(quiet, "D1", d.session.currentStatus!!.code)
      }
      // A connection failure still comes first.
      d.session.showStatus(StatusCatalog.of("N3", 2))
      assertEquals("N3", d.session.currentStatus!!.code)
      d.session.showStatus(null)
      assertEquals("D1", d.session.currentStatus!!.code)
    }
  }

  @Test fun aGameNeverRaisesTheseCodes() {
    val s = SessionTestContext().let { ControllerSession(it, it.computers()) }
    try {
      set(s, "closed", false); set(s, "socket", Socket()); set(s, "network", "wifi")
      call(s, "receive", JSONObject().put("v", 1).put("type", "welcome").put("playerId", "p1").put("wire", 1).toString())
      call(s, "receive", JSONObject().put("v", 1).put("type", "state").put("room", JSONObject().put("players", JSONArray()
        .put(JSONObject().put("id", "p1").put("inputProblem", JSONObject().put("code", "accessibility"))))).toString())
      assertNull(s.desktopProblem)
    } finally { s.close() }
  }

  // Long LCD values

  @Test fun aLongValueShrinksThenNarrowsButKeepsEveryLetter() {
    // A pixel font's advance is about 0.62 of its size per letter.
    val measure = { text: String, size: Float -> text.length * size * .62f }
    for (value in listOf("SHAPES (PLAYSTATION STYLE)", "‹ MIDNIGHT SIX · ANIMATED ›", "KAAN'S MACBOOK PRO (2023) IN THE LIVING ROOM")) {
      for (width in listOf(60f, 120f, 240f)) {
        val fit = WrappedText.fit(value, width, 30f, 14f, maxLines = 1, measure = measure)
        assertEquals(value, 1, fit.lines.size)
        assertEquals(value, value, fit.lines.single())
        assertTrue(value, fit.size >= 14f * .6f - .001f)
        assertTrue(value, measure(fit.lines.single(), fit.size) * fit.scaleX <= width + .01f)
      }
    }
    // A value that fits keeps its size.
    val short = WrappedText.fit("ON", 120f, 30f, 14f, maxLines = 1, measure = measure)
    assertEquals(14f, short.size); assertEquals(1f, short.scaleX)
  }

  // Get Pro on the upright settings console

  private fun upright(w: Float, h: Float) = PadLayout.console(ScreenFit.fitting(w, h, 450f))
  private fun wellOf(l: PadLayout): DesignRect {
    val c = l.proKey!!; val k = l.proScale
    return DesignRect(c.x - l.proSize.x / 2 - 7 * k, c.y - l.proSize.y / 2 - 6 * k, c.x + l.proSize.x / 2 + 7 * k, c.y + l.proSize.y / 2 + 6 * k)
  }

  @Test fun theUprightConsoleHasGetProUnderTheScreenClearOfEverything() {
    for ((name, size) in mapOf("small" to (320f to 568f), "standard" to (390f to 844f), "large" to (430f to 932f), "tablet" to (800f to 1280f))) {
      val l = upright(size.first, size.second)
      val key = l.proKey
      assertNotNull(name, key)
      val well = wellOf(l)
      assertEquals(name, l.menu.y, key!!.y, .01f)
      assertTrue("$name: the key reads at least as large as the landscape one", l.proScale >= 1.9f)
      assertTrue("$name: inside the body", well.left >= l.bounds.left + 8 && well.right <= l.bounds.right - 8 && well.bottom <= l.bounds.bottom - 8)
      assertTrue("$name: below the screen", well.top >= l.lcd.bottom + 8)
      assertTrue("$name: right of centre", well.left >= l.menu.x + l.menuRadius + 20)
      assertTrue("$name: opposite Language", key.x > l.menu.x && l.languageKey!!.x < l.menu.x)
      // Clear of the D-pad's recess and the A/B dish.
      fun clear(c: P, r: Float) = hypot(max(0f, max(well.left - c.x, c.x - well.right)), max(0f, max(well.top - c.y, c.y - well.bottom))) >= r + 8
      assertTrue("$name: clear of the D-pad", clear(l.dpad, l.dpadRecess))
      assertTrue("$name: clear of A and B", clear(l.face, l.faceDish))
      // MENU, the D-pad, A/B and the screen are where they were.
      val w = l.width; val floor = l.height - l.screen.bottom; val edge = l.screen.side + 10
      assertEquals(name, w / 2, l.menu.x, .01f); assertEquals(name, floor - 485, l.menu.y, .01f)
      assertEquals(name, edge + 236, l.dpad.x, .01f); assertEquals(name, floor - 220, l.dpad.y, .01f)
      // The screen gives WEBSITE / APP and SHARE their band under it (11 Nov 2026), and the printed
      // contact address its strip above them (19 Dec 2026).
      assertEquals(name, floor - 560 - PadLayout.UPRIGHT_LINK_BAND - PadLayout.UPRIGHT_CONTACT_BAND, l.lcd.bottom, .01f); assertEquals(name, 64f, l.menuRadius, .01f)
    }
  }

  @Test fun roundedCornersAndGestureEdgesKeepTheKeyInsideTheBody() {
    // A large phone with gesture edges and rounded display corners narrows the body.
    for (fit in listOf(ScreenFit.fitting(430f, 932f, 450f, left = 28f, right = 28f, corner = 56f), ScreenFit.fitting(320f, 568f, 450f, left = 24f, right = 24f, corner = 40f))) {
      val l = PadLayout.console(fit); val well = wellOf(l)
      assertTrue("inside the body: $well in ${l.bounds}", well.left >= l.bounds.left + 12)
      assertTrue("opposite Language", well.left >= l.menu.x + l.menuRadius + 20)
      assertTrue("still large", l.proScale >= 1.5f)
    }
  }

  @Test fun theLandscapeConsoleKeepsItsKey() {
    val l = PadLayout.console(ScreenFit.fitting(844f, 390f, 450f))
    assertEquals(1f, l.proScale)
    assertEquals(136f, l.proSize.x); assertEquals(44f, l.proSize.y)
    assertEquals(l.menu, l.proKey); assertEquals(l.dpad.x, l.languageKey!!.x, .001f)
    assertNull("Playing pads have no Get Pro key", PadLayout.make(false, false, false, screen = ScreenFit.fitting(844f, 390f, 450f)).proKey)
  }
}
