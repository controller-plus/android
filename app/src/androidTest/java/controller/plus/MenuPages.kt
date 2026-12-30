package controller.plus

/** For device checks: the menu's page with the row [key] (its English name), opened the way a player opens it. */
internal fun MainActivity.menuWith(key: String): LCDMenu {
  val field = MainActivity::class.java.getDeclaredField("settingsMenu").apply { isAccessible = true }
  fun menu() = field.get(this) as LCDMenu
  fun here() = menu().rows.any { it.key == key }
  if (!here() && !menu().isMain) menu().back!!.invoke()
  if (!here()) {
    val group = MenuGroup.entries.first { MenuGroup.section(key) in it.sections }
    menu().rows.first { it.key == group.title }.action(1)
  }
  return menu()
}
