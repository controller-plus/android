package controller.plus

import org.junit.Assert.*
import org.junit.Test

class GameModeSelectionTest {
  @Test fun aNewGamesFirstSupportedModeReplacesAnEarlierPreference() {
    val modes=GameModeSelection()
    assertEquals(ControllerMode.FLIGHT,modes.receive("Sky Slalom",listOf("unsupported","flight","gamepad"),ControllerMode.WHEEL))
    assertEquals(ControllerMode.REMOTE,modes.receive("Court",listOf("remote","gamepad"),ControllerMode.FLIGHT))
  }
  @Test fun aSupportedPlayerChoiceStandsThroughRepeatedViews() {
    val modes=GameModeSelection()
    modes.receive("Sky Slalom",listOf("flight","gamepad"),ControllerMode.WHEEL)
    repeat(20) {assertEquals(ControllerMode.GAMEPAD,modes.receive("Sky Slalom",listOf("flight","gamepad"),ControllerMode.GAMEPAD))}
    assertEquals(ControllerMode.FLIGHT,modes.choose(ControllerMode.WHEEL))
    assertEquals(ControllerMode.GAMEPAD,modes.choose(ControllerMode.GAMEPAD))
    assertEquals(listOf(ControllerMode.FLIGHT,ControllerMode.GAMEPAD),modes.choices)
  }
  @Test fun aChangedTitleOrModesListPicksAgainAndLeavingResetsTheGame() {
    val modes=GameModeSelection()
    modes.receive("One",listOf("wheel","gamepad"),ControllerMode.GAMEPAD)
    assertEquals(ControllerMode.WHEEL,modes.receive("Two",listOf("wheel","gamepad"),ControllerMode.GAMEPAD))
    assertEquals(ControllerMode.GAMEPAD,modes.receive("Two",listOf("gamepad","wheel"),ControllerMode.WHEEL))
    modes.clear()
    assertEquals(ControllerMode.GAMEPAD,modes.choose(ControllerMode.GAMEPAD))
    assertEquals(ControllerMode.WHEEL,modes.receive("Two",listOf("wheel","gamepad"),ControllerMode.GAMEPAD))
  }
  @Test fun missingAndUnknownModesDoNotInventASupportedController() {
    val modes=GameModeSelection()
    for(ids in listOf(emptyList(),listOf("unknown","FLIGHT")))assertEquals(ControllerMode.REMOTE,modes.receive("Unknown",ids,ControllerMode.REMOTE))
    modes.receive("Wheel game",listOf("wheel"),ControllerMode.GAMEPAD)
    modes.receive("Unrestricted",emptyList(),ControllerMode.WHEEL)
    assertEquals(ControllerMode.REMOTE,modes.choose(ControllerMode.REMOTE))
  }
  /** Kaan, 18 Dec 2026: a game's shape ends with the game. A view from another game that names no
   *  modes says the earlier game is over; the same game's views without modes do not. */
  @Test fun aViewFromAnotherGameWithoutModesEndsTheEarlierChoice() {
    val modes=GameModeSelection()
    assertFalse(modes.endsEarlierGame("Couch Party",emptyList()))
    assertEquals(ControllerMode.REMOTE,modes.receive("Racket Demo",listOf("remote"),ControllerMode.GAMEPAD))
    assertFalse(modes.endsEarlierGame("Racket Demo",emptyList()))
    assertFalse(modes.endsEarlierGame("Sky Slalom",listOf("flight")))
    assertTrue(modes.endsEarlierGame("Couch Party",emptyList()))
    assertFalse(modes.endsEarlierGame("Couch Party",emptyList()))
    assertEquals(ControllerMode.entries,modes.choices)
  }
}
