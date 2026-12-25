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
