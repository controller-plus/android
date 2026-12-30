package controller.plus

import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/**
 * Somebody who has just installed the app has no code and no computer in it. Every screen that asks
 * for a code tells them where it is, until they have been in a game. The same words as on iPhone.
 */
class NewcomerTest {
  @After fun back() { Newcomer.here = false; L10n.use(L10n.ENGLISH) }

  @Test fun everyScreenThatAsksForACodeSaysWhereItIsUntilTheFirstGame() {
    Newcomer.here = true
    assertEquals("Open controller.plus on your computer", Newcomer.home())
    assertEquals("Open controller.plus on your computer. Point your phone at the QR code on that page.", Newcomer.scan())
    assertEquals("No QR code? See where to find it.", DesktopLink.scannerLine())
    assertEquals("OPEN CONTROLLER.PLUS ON YOUR COMPUTER. TYPE THE CODE UNDER THE QR CODE ON THAT PAGE.", JoinCode.Message.shown(JoinCode.Message.PROMPT, null))
    assertEquals("CODE NOT FOUND. OPEN CONTROLLER.PLUS ON YOUR COMPUTER. USE THE CODE UNDER THE QR CODE ON THAT PAGE.", JoinCode.Message.shown(JoinCode.Message.NOT_FOUND, null))
    assertEquals("This is not a Controller+ code. Open controller.plus on your computer and scan the code on that page.", StatusCatalog.of("S2").text)

    Newcomer.here = false
    assertEquals("For all your other games: the free app for Mac, Windows and Linux.", DesktopLink.scannerLine())
    assertEquals("TYPE THE CODE UNDER THE QR", JoinCode.Message.shown(JoinCode.Message.PROMPT, null))
    assertEquals("CODE NOT FOUND. CHECK IT ON YOUR COMPUTER.", JoinCode.Message.shown(JoinCode.Message.NOT_FOUND, null))
    assertEquals("That QR code is not a Controller+ code. Scan the code on the game or computer screen.", StatusCatalog.of("S2").text)
  }

  /** What this install keeps, over several runs of the app. */
  private class Install(val since: Long = FirstGame.KEPT_SINCE) {
    var played = false
    fun run() = FirstGame(since, { played }, { played = true })
  }

  @Test fun theQuestionComesOnceWhenTheFirstGameIsOver() {
    val install = Install(); val first = install.run()
    first.remembers(0)
    assertFalse("the home before any game", first.over())
    // A code that was wrong, a game that never answered: no game yet, and nothing to ask about.
    assertFalse(first.over())
    first.ready()
    assertTrue(install.played)
    // The connection drops and comes back: still the same game.
    first.ready()
    assertTrue("Did it work?", first.over())
    assertFalse("asked once", first.over())
    first.ready(); assertFalse("not after the second game", first.over())
    install.run().let { it.remembers(0); it.ready(); assertFalse("nor on another day", it.over()) }
  }

  @Test fun aSecondScanInTheFirstGamePutsTheQuestionOff() {
    val first = Install().run()
    first.ready()
    // The player scans another game's code: a join never asks. The question comes when that game is left.
    first.ready()
    assertTrue(first.over()); assertFalse(first.over())
  }

  @Test fun whoHasPlayedBeforeIsNeverAsked() {
    val known = Install().apply { played = true }.run()
    known.ready(); assertFalse(known.over())
    // An older version kept its computers but not that it had played.
    val computer = Install()
    computer.run().let { it.remembers(2); assertTrue(computer.played); it.ready(); assertFalse(it.over()) }
    computer.run().let { it.remembers(0); it.ready(); assertFalse("also after forgetting them", it.over()) }
    // Games without a computer left no trace before 1.29.3: an install from that time is not asked.
    val old = Install(since = FirstGame.KEPT_SINCE - 1)
    old.run().let { it.remembers(0); it.ready(); assertFalse(it.over()) }
    assertTrue("and has played from now on", old.played)
    assertEquals("2026-12-29T00:00:00Z", java.time.Instant.ofEpochMilli(FirstGame.KEPT_SINCE).toString())
  }

  @Test fun theAppHadToStayOpen() {
    val install = Install()
    install.run().ready()
    // Android ended the app in the middle of the game: the next run starts on the home, and nobody asks.
    assertFalse(install.run().over())
  }

  /** The entry's own answers stay the English the code checks; only what the glass shows changes. */
  @Test fun aNewcomersMessageStillCountsAsTheSameAnswer() {
    Newcomer.here = true
    assertEquals("TYPE THE CODE UNDER THE QR", JoinCode.Message.PROMPT)
    assertEquals("CHECKING THE CODE…", JoinCode.Message.shown(JoinCode.Message.CHECKING, null))
    assertEquals("JOINING STUDIO MAC…", JoinCode.Message.shown(JoinCode.Message.joining("Studio Mac"), "Studio Mac"))
  }

  /** In every language the words are there, and each one names the address where the code is. */
  @Test fun everyLanguageNamesTheAddress() {
    val catalogs = java.io.File("src/main/assets/Localization").listFiles { f -> f.name.startsWith("cp-") }!!
    assertEquals(60, catalogs.size)
    Newcomer.here = true
    for (file in catalogs) {
      val tag = file.name.removePrefix("cp-").removeSuffix(".json")
      L10n.use(L10n.parse(tag, file.readText()))
      for (words in listOf(Newcomer.home(), Newcomer.scan(), Newcomer.type(), Newcomer.notFound(), tr(Newcomer.OTHER_CODE)))
        assertTrue("$tag: $words", words.contains("controller.plus"))
      // The address stays as it is typed when the glass writes in capitals.
      assertTrue(tag, JoinCode.Message.shown(JoinCode.Message.PROMPT, null).contains("CONTROLLER.PLUS"))
      assertNotEquals(tag, "No QR code? See where to find it.", Newcomer.sign())
    }
  }
}
