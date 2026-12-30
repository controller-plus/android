package controller.plus

import org.junit.Assert.*
import org.junit.Test

class MenuBarTest {
  @Test fun onlyTheMainMenuShowsTheBuildsOwnVersion() {
    assertEquals("v" + BuildConfig.VERSION_NAME, MenuBar.versionTag)
    assertTrue(AppVersion.valid(MenuBar.versionTag.removePrefix("v")))
    val row = LCDMenu.Row("Close") {}; val version = LCDMenu.Row("Sürüm", key = "Version") {}
    // The first page says so itself; its lists, whatever rows they hold, and a computer called Menu do not.
    assertTrue(MenuBar.showsVersion(LCDMenu("Menü", listOf(row), key = "Menu").apply { isMain = true }))
    assertFalse(MenuBar.showsVersion(LCDMenu("Yardım", listOf(row, version), key = "Menu")))
    assertFalse(MenuBar.showsVersion(LCDMenu("Settings", listOf(row, version))))
    assertFalse("a computer called Menu", MenuBar.showsVersion(LCDMenu("Menu", listOf(row))))
    assertEquals("Sürüm " + BuildConfig.VERSION_NAME, MenuBar.spoken("Sürüm"))
  }

  @Test fun titleAndVersionSlotsNeverMeetAndMirrorRightToLeft() {
    for (width in listOf(88f, 140f, 220f, 320f, 500f)) for (version in listOf(10f, 40f, 400f)) {
      val left = 6f; val right = width - 6f; val gap = 8f
      val (head, tag) = MenuBar.slots(left, right, version, gap, rtl = false)
      assertEquals(left, head.first, 0f); assertEquals(right, tag.second, 0f)
      assertTrue("$width/$version", head.second + gap <= tag.first + .001f)
      assertTrue("title keeps most of the bar", head.second - head.first >= (right - left) * .6f - gap - .001f)
      val (rHead, rTag) = MenuBar.slots(left, right, version, gap, rtl = true)
      assertEquals(left, rTag.first, 0f); assertEquals(right, rHead.second, 0f)
      assertTrue(rTag.second + gap <= rHead.first + .001f)
      assertEquals(tag.second - tag.first, rTag.second - rTag.first, .001f)
    }
  }
}
