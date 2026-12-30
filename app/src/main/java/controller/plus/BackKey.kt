package controller.plus

/** What Android's Back works on while a controller is on the screen: the topmost thing that is open. */
internal enum class BackKey {
  PRO, GUIDE, BLUETOOTH, SETTINGS,
  /** The list a game has open. Back is its red key, and the game decides whether the list closes. */
  GAME_LIST,
  PRACTICE;

  companion object {
    /** Null while nothing of the app's own is open: then Back is Android's. */
    fun of(pro: Boolean, guide: Boolean, bluetooth: Boolean, settings: Boolean, gameList: Boolean, practice: Boolean): BackKey? = when {
      pro -> PRO
      guide -> GUIDE
      bluetooth -> BLUETOOTH
      settings -> SETTINGS
      gameList -> GAME_LIST
      practice -> PRACTICE
      else -> null
    }
  }
}
