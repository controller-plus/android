package controller.plus

/**
 * A Pro look (a mix, or parts that add up to a Pro finish) chosen in the phone's own menu
 * without Pro. It stays on the controller, unsaved, for as long as the menu is open: no
 * four-second preview, no notice. Closing the menu with Back or Close asks once, on the Get Pro
 * page; any other way out (a scan, a disconnect, a game taking over) quietly puts the kept look
 * back. Only Pro gained while the question is open keeps the look, once.
 *
 * Plain state with no Android in it, so the rules are unit tested; MainActivity paints and saves.
 */
class MenuLookHold<L : Any> {
  /** The look being edited in the menu, not yet asked about. */
  var editing: L? = null; private set
  /** The look the Get Pro page is asking about, until that page closes or Pro arrives. */
  var deciding: L? = null; private set
  /** The look on the controller while either holds; null when the kept look shows. */
  val pending: L? get() = editing ?: deciding

  /** A Pro look chosen in the menu without Pro: the newest one is held. */
  fun edit(look: L) { editing = look }

  /** Any other choice (a free one, a saved one, one from the remote) replaces whatever was held. */
  fun replaced() { editing = null; deciding = null }

  /** Back, Close or Get Pro by the player: the look to ask about, once; null when nothing is held. */
  fun ask(): L? {
    val look = editing ?: return null
    editing = null
    deciding = look
    return look
  }

  /** A forced way out of the menu: true when an edited look was dropped (and the kept one goes back). */
  fun drop(): Boolean = (editing != null).also { editing = null }

  /** Pro became active: the look to save, once (a later call returns null). */
  fun unlocked(): L? = (deciding ?: editing).also { deciding = null; editing = null }

  /** The Get Pro page closed without Pro: true when a question ended (the kept look goes back). */
  fun dismissed(): Boolean = (deciding != null).also { deciding = null }
}
