package controller.plus

fun FinishCatalog.menu(selected: () -> String, choose: (String) -> Unit, saved: List<SavedLook> = emptyList(), highlight: (String) -> Unit = {}, back: () -> Unit): LCDMenu {
    val rows = saved.map { slot -> LCDMenu.Row(slot.name,help=tr("Use this look saved on this phone."),adjustable=false) {choose(slot.id)}.also {it.section="My looks"} } +
      (if(selected()=="mix")listOf(LCDMenu.Row(tr("Mix"),value={if(selected()=="mix")tr("Selected")else ""},help=tr("Your body, buttons, screen and effect are chosen separately."),adjustable=false,key="Mix") {}.also {it.section="Current look"})else emptyList()) + shelves.flatMap { shelf -> shelf.finishes.map { finish ->
      LCDMenu.Row(finish.name, value = { if (selected() == finish.id) tr("Selected") else "" },
        help = if (shelf.pro) tr("Try this finish. Keeping it needs Pro on this phone.") else tr("A free finish. Choose it to use it on this phone."),
        adjustable = false) { choose(finish.id) }.also { it.section = shelf.name + if (shelf.pro) " · PRO" else "" }
    } }
    return LCDMenu(tr("Finish"), rows, footer = "A choose · B back", key = "Finish", back = back).also {
      val ids = saved.map { slot -> slot.id } + (if (selected() == "mix") listOf("mix") else emptyList()) + PadTheme.all.map { finish -> finish.id }
      it.cursor = ids.indexOf(selected()).coerceAtLeast(0)
      it.shelfNavigation = true
      it.onHighlight = { index -> ids.getOrNull(index)?.let(highlight) }
    }
  }

fun FinishCatalog.menu(selected: () -> String, choose: (String) -> Unit, back: () -> Unit): LCDMenu = menu(selected, choose, emptyList(), back = back)
