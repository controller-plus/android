package controller.plus

import controller.plus.VolumeKeys.Choice
import controller.plus.VolumeKeys.Key
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** The phone's volume buttons as controller buttons: a game's wish, the player's choice, and otherwise the volume. */
class VolumeKeysTest {
  /** A phone in a game whose controller draws [buttons], and what the volume keys pressed on it. */
  private class Phone(vararg val buttons: String) {
    val log = mutableListOf<String>()
    var choice = Choice.GAME
    var view = JSONObject()
    /** False in a menu, on another page, before a game and in the background. */
    var inGame = true
    /** What the keys do later: after how many milliseconds, and what. */
    val later = mutableListOf<Pair<Long, () -> Unit>>()
    val keys = VolumeKeys({ ms, run -> later += ms to run }) { _, button, down, at -> (button in buttons).also { if (it) log += "$button ${if (down) "down" else "up"} $at" } }
    fun job(key: Key) = if (inGame) VolumeKeys.button(key, choice, VolumeKeys.wish(view))?.takeIf { it in buttons } else null
    /** Each says whether the controller took the event; the rest is the system's and changes the volume.
     *  Android may tell the app of it later than it was. */
    fun down(key: Key, at: Long, repeats: Boolean = false, told: Long = at) = keys.event(key, true, repeats, job(key), at, told)
    fun up(key: Key, at: Long, told: Long = at) = keys.event(key, false, false, job(key), at, told)
    fun follow(at: Long) = keys.follow(at, ::job)
  }
  private fun wish(up: Any? = null, down: Any? = null) = JSONObject().put("kind", "gamepad").put("volumeKeys", JSONObject().put("up", up).put("down", down))

  @Test fun theyChangeTheVolumeUntilAGameOrThePlayerSaysOtherwise() {
    assertEquals(Choice.GAME, MotionSettings(SessionTestContext()).volumeKeys)
    for (unknown in listOf(null, "", "both", "GAME")) assertEquals(Choice.GAME, Choice.of(unknown))
    val p = Phone("face.south", "shoulder.left", "trigger.left")
    for (key in Key.entries) { assertFalse(p.down(key, 1)); assertFalse(p.down(key, 2, repeats = true)); assertFalse(p.up(key, 3)) }
    assertEquals(emptyList<String>(), p.log)
  }

  @Test fun aGameGivesThemAButtonThatIsHeldAndLetGo() {
    val p = Phone("face.south", "shoulder.left").apply { view = wish(up = "face.south") }
    assertTrue(p.down(Key.UP, 10))
    assertEquals("held from the moment the key went down", listOf("face.south down 10"), p.log)
    // Android repeats a held key: that is one press, and none of it changes the volume.
    for (at in 11L..14L) assertTrue(p.down(Key.UP, at, repeats = true))
    assertEquals(1, p.log.size)
    assertTrue(p.up(Key.UP, 15))
    assertEquals(listOf("face.south down 10", "face.south up 15"), p.log)
    // Either key may be left out: the other one changes the volume.
    assertFalse(p.down(Key.DOWN, 20)); assertFalse(p.up(Key.DOWN, 21))
    assertEquals(2, p.log.size)
  }

  @Test fun aQuickPressIsSeenByTheGameAlthoughAndroidKeepsItBack() {
    val p = Phone("face.south", "face.east").apply { view = wish("face.south", "face.east") }
    // Pressed for 60 ms. Android hands over the press when the finger lifts, and the release right behind it.
    assertTrue(p.down(Key.UP, 0, told = 62)); assertTrue(p.up(Key.UP, 60, told = 63))
    assertEquals("still down", listOf("face.south down 0"), p.log)
    p.later.single().let { (ms, run) -> assertEquals("60 ms in all", 59L, ms); run() }
    assertEquals("the release keeps its own time", listOf("face.south down 0", "face.south up 60"), p.log)
    p.log.clear(); p.later.clear()
    // Up to 80 ms. A longer press ends with the finger.
    p.down(Key.UP, 0, told = 150); p.up(Key.UP, 140, told = 150)
    assertEquals(80L, p.later.removeAt(0).also { it.second() }.first)
    p.down(Key.UP, 0, told = 150); p.up(Key.UP, 400, told = 400)
    assertEquals(listOf("face.south down 0", "face.south up 140", "face.south down 0", "face.south up 400"), p.log)
    // A phone that does not keep it back lets go at once.
    p.log.clear(); p.down(Key.UP, 0); p.up(Key.UP, 60)
    assertEquals(listOf("face.south down 0", "face.south up 60"), p.log); assertTrue(p.later.isEmpty())
  }

  @Test fun whatEndsAPressDoesNotWaitForTheQuickOne() {
    val p = Phone("face.south").apply { view = wish("face.south") }
    // A menu opens before the button is let go, and the late release finds nothing to do.
    p.down(Key.UP, 0, told = 150); assertTrue(p.up(Key.UP, 60, told = 150)); p.inGame = false; p.follow(170)
    assertEquals(listOf("face.south down 0", "face.south up 170"), p.log)
    p.later.removeAt(0).second(); assertEquals(2, p.log.size)
    // The next press lets go of the last one first, and is not ended by its late release.
    p.inGame = true; p.log.clear()
    p.down(Key.UP, 0, told = 150); p.up(Key.UP, 60, told = 150); p.down(Key.UP, 170)
    p.later.removeAt(0).second()
    assertEquals(listOf("face.south down 0", "face.south up 170", "face.south down 170"), p.log)
  }

  @Test fun bothKeysAreHeldOnTheirOwn() {
    val p = Phone("face.south", "face.east").apply { view = wish("face.south", "face.east") }
    assertTrue(p.down(Key.UP, 1)); assertTrue(p.down(Key.DOWN, 2)); assertTrue(p.up(Key.UP, 3)); assertTrue(p.up(Key.DOWN, 4))
    assertEquals(listOf("face.south down 1", "face.east down 2", "face.south up 3", "face.east up 4"), p.log)
  }

  @Test fun onlyAButtonOfTheControllerCanBeWished() {
    val allowed = listOf("face.south", "face.east", "face.west", "face.north", "shoulder.left", "shoulder.right", "trigger.left", "trigger.right", "menu.select", "menu.start")
    assertEquals((0..9).toList(), allowed.map(VolumeKeys::index))
    for (no in listOf(null, "", "stick.left", "stick.right", "dpad", "FACE.SOUTH", "face.south ")) assertNull("$no", VolumeKeys.index(no))
    assertEquals(mapOf(Key.UP to "jump", Key.DOWN to "dash"), VolumeKeys.wish(wish("jump", "dash")))
    // What is not a name is ignored, and the other key keeps its own.
    for (bad in listOf<Any>(7, true, "", "x".repeat(65), JSONObject(), JSONArray())) assertEquals("$bad", mapOf(Key.DOWN to "dash"), VolumeKeys.wish(wish(bad, "dash")))
    for (bad in listOf<Any>(JSONArray(), "face.south", 3, JSONObject.NULL)) assertTrue(VolumeKeys.wish(JSONObject().put("volumeKeys", bad)).isEmpty())
    // A button this controller does not draw would exist only on a volume key: the key changes the volume.
    val p = Phone("face.south").apply { view = wish("trigger.right", "face.south") }
    assertFalse(p.down(Key.UP, 1)); assertFalse(p.up(Key.UP, 2)); assertTrue(p.down(Key.DOWN, 3))
    assertEquals(listOf("face.south down 3"), p.log)
  }

  @Test fun thePlayerDecidesLast() {
    val p = Phone("face.south", "face.east", "shoulder.left", "trigger.left").apply { view = wish("face.south", "face.east"); choice = Choice.SHOULDERS }
    assertTrue(p.down(Key.UP, 1)); assertTrue(p.down(Key.DOWN, 2))
    assertEquals("up is L, down is L2", listOf("shoulder.left down 1", "trigger.left down 2"), p.log)
    p.up(Key.UP, 3); p.up(Key.DOWN, 4); p.view = JSONObject()
    assertTrue("in every game", p.down(Key.UP, 5)); p.up(Key.UP, 6)
    p.log.clear(); p.view = wish("face.south", "face.east"); p.choice = Choice.VOLUME
    assertFalse("never a control", p.down(Key.UP, 7)); assertFalse(p.up(Key.UP, 8))
    assertEquals(emptyList<String>(), p.log)
    val settings = MotionSettings(SessionTestContext())
    for (choice in Choice.entries) { settings.volumeKeys = choice; assertEquals(choice, settings.volumeKeys) }
    assertEquals(listOf("Game decides", "L and L2", "Volume"), Choice.entries.map { it.title })
  }

  @Test fun aHeldKeyIsLetGoByAPauseAndItsReleaseIsStillTaken() {
    val p = Phone("face.south").apply { view = wish("face.south") }
    assertTrue(p.down(Key.UP, 1))
    p.inGame = false; p.follow(2)
    assertEquals(listOf("face.south down 1", "face.south up 2"), p.log)
    p.follow(3)
    assertTrue("half a press would change the volume", p.down(Key.UP, 4, repeats = true)); assertTrue(p.up(Key.UP, 5))
    assertEquals("let go once", 2, p.log.size)
    // In the menu, the scanner, the code page, before a game and in the background they change the volume.
    assertFalse(p.down(Key.UP, 6)); assertFalse(p.up(Key.UP, 7))
    p.inGame = true; p.follow(8)
    assertEquals("nothing presses itself again", 2, p.log.size)
    assertTrue(p.down(Key.UP, 9))
  }

  @Test fun anotherScreenLetsGoOnlyWhenTheKeysJobIsAnother() {
    val p = Phone("face.south", "face.north").apply { view = wish("face.south") }
    p.down(Key.UP, 1)
    // A game sends its readouts many times a second.
    p.view = wish("face.south").put("health", 3); p.follow(2)
    assertEquals(1, p.log.size)
    p.view = wish("face.north"); p.follow(3)
    assertEquals(listOf("face.south down 1", "face.south up 3"), p.log)
    assertTrue(p.up(Key.UP, 4)); assertEquals(2, p.log.size)
    assertTrue(p.down(Key.UP, 5)); assertEquals("face.north down 5", p.log.last())
  }

  @Test fun aPressBelongsToWhoeverHadItsFirstMoment() {
    val p = Phone("face.south")
    assertFalse("before the game", p.down(Key.UP, 1))
    p.view = wish("face.south"); p.follow(2)
    assertFalse(p.down(Key.UP, 3, repeats = true)); assertFalse(p.up(Key.UP, 4))
    assertEquals(emptyList<String>(), p.log)
    // A release that never came (another window had it) does not leave the button down.
    p.down(Key.UP, 5); p.down(Key.UP, 6)
    assertEquals(listOf("face.south down 5", "face.south up 6", "face.south down 6"), p.log)
  }

  @Test fun theDisplaySaysWhatTheyDo() {
    assertEquals("VOL+ JUMP\nVOL- DASH", VolumeKeys.words(mapOf(Key.DOWN to "DASH", Key.UP to "JUMP")))
    assertEquals("VOL- L2", VolumeKeys.words(mapOf(Key.DOWN to " L2 ", Key.UP to " ")))
    assertEquals("", VolumeKeys.words(emptyMap()))
  }

  @Test fun aPhoneThatHasThemSaysSo() {
    val s = SessionTestContext().let { ControllerSession(it, it.computers()) }
    try {
      val pairing = Pairing("ws://127.0.0.1:49581/ws", "VOLUME", "t".repeat(24), "http://127.0.0.1:49581")
      fun capabilities(): List<String> {
        val hello = s.javaClass.declaredMethods.first { it.name == "hello" && it.parameterCount == 2 }.apply { isAccessible = true }.invoke(s, pairing, false) as JSONObject
        return hello.getJSONArray("capabilities").let { a -> (0 until a.length()).map(a::getString) }
      }
      val before = capabilities()
      assertFalse("input.volume-keys" in before)
      s.volumeKeys = true
      assertEquals(before + "input.volume-keys", capabilities())
    } finally { s.close() }
  }
}
