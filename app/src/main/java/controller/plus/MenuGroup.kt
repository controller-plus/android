package controller.plus

/**
 * The menu's first page holds what people open the menu for. Everything else stands in four short
 * lists, one press away, so no list is much longer than a dozen rows. Rows are told apart by their
 * English key, so every language has the same lists.
 */
internal enum class MenuGroup(val title: String, val help: String, vararg val sections: String) {
  PLAY("Controls", "Choose your buttons and sticks, their letters and how tilting works.", "PLAY"),
  LOOK("Look", "The body, buttons, screen and effects of your controller.", "LOOK"),
  FEEL("Sound and vibration", "What you hear and feel when you press a button.", "FEEL"),
  HELP("Help and more", "Your name, the guide, how to contact us, connection details and privacy.", "CONNECTION", "ABOUT");

  companion object {
    /** Shape stands on the first page, and Back leaves a list: neither is repeated in one. */
    private val ONCE = setOf("Shape", "Close")
    private val LOOKS = setOf("finish", "body", "buttons", "screen", "effect", "colours", "surface", "surprise me", "save this look", "effects", "button sparks", "lcd", "orientation")
    private val LINKS = listOf("scan", "disconnect", "connection", "problem", "computer", "contact")
    private val ABOUT = setOf("website / app", "guide", "usage data", "crash reports", "sharing", "privacy", "version", "close")

    /** The section of a setting by its row's English [key], whatever language the glass shows. */
    fun section(key: String): String {
      val name = key.lowercase()
      return when {
        name in LOOKS -> "LOOK"
        // "Center · Button vibration" is about the stick: it stays with the controls.
        name.contains("sound") || name.contains("rumble") || name == "button vibration" -> "FEEL"
        LINKS.any { name.contains(it) } || name == "name" -> "CONNECTION"
        name.contains("pro") || name in ABOUT -> "ABOUT"
        else -> "PLAY"
      }
    }

    /** The settings in the order of their sections. */
    fun sorted(rows: List<LCDMenu.Row>): List<LCDMenu.Row> {
      for (row in rows) row.section = section(row.key)
      return entries.flatMap { it.sections.asList() }.flatMap { section -> rows.filter { it.section == section } }
    }

    /**
     * One page of the menu out of [all] rows: an open [group]'s own, or the first page, which has
     * the ways in and out (the rows without a section), Shape and the four lists ([opener]). A
     * page this short needs no headings.
     */
    fun page(group: MenuGroup?, all: List<LCDMenu.Row>, opener: (MenuGroup) -> LCDMenu.Row): List<LCDMenu.Row> {
      val rows = if (group != null) all.filter { it.section in group.sections && it.key !in ONCE }
        else all.filter { it.section.isEmpty() } + all.filter { it.key == "Shape" } + entries.map(opener)
      return rows.onEach { it.section = "" }
    }
  }
}
