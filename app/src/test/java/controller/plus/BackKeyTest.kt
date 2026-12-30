package controller.plus

import org.junit.Assert.*
import org.junit.Test

class BackKeyTest {
  private fun back(vararg open: BackKey) = BackKey.of(pro = BackKey.PRO in open, guide = BackKey.GUIDE in open, bluetooth = BackKey.BLUETOOTH in open,
    settings = BackKey.SETTINGS in open, gameList = BackKey.GAME_LIST in open, practice = BackKey.PRACTICE in open)

  /** START in a race, the phone's own MENU over the list, then Back twice: the settings close first, and the
   *  second Back is the list's red key. It does not leave the app. */
  @Test fun aGamesOpenListIsNextOnceThePhonesOwnScreensAreClosed() {
    assertEquals(BackKey.SETTINGS, back(BackKey.SETTINGS, BackKey.GAME_LIST))
    assertEquals(BackKey.GAME_LIST, back(BackKey.GAME_LIST))
    assertNull("Nothing is open: Back is Android's", back())
  }
  @Test fun theTopmostThingClosesFirst() {
    for (i in BackKey.entries.indices) assertEquals(BackKey.entries[i], back(*BackKey.entries.drop(i).toTypedArray()))
  }
}
