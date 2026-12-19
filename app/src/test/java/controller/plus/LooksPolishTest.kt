package controller.plus

import org.junit.Assert.*
import org.junit.Test

class LooksPolishTest {
  @Test fun finishHighlightDoesNotSaveAndArrowsJumpShelves() {
    var saved="slate";var preview="slate";val chosen=mutableListOf<String>()
    val menu=FinishCatalog.menu({saved},{saved=it;chosen.add(it)},highlight={preview=it}){preview=saved}
    menu.move(1);assertEquals("olive",preview);assertEquals("slate",saved)
    menu.adjust(1);assertEquals("cherry",preview);assertEquals("Pop · PRO",menu.rows[menu.cursor].section)
    menu.adjust(-1);assertEquals("classic",preview)
    menu.cursor=31;assertEquals("ice",preview);assertTrue(chosen.isEmpty())
    menu.back?.invoke();assertEquals("slate",preview)
    menu.cursor=4;menu.confirm();assertEquals("sand",saved);assertEquals(listOf("sand"),chosen)
    assertTrue(menu.navigationHint.contains("◀︎▶︎ SHELF"))
  }
}
