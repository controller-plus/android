package controller.plus

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.max

/** Where to get the desktop app: the words, the settings key and the scanner's key (11 Nov 2026). */
class DesktopLinkTest {
  @Test fun theWordsAreTheSameOnBothApps() {
    assertEquals("Turn your phone into a gamepad: get the free Controller+ desktop app at https://controller.plus/?ref=app-share", DesktopLink.SHARE_TEXT)
    assertEquals("https://controller.plus/?ref=app-open", DesktopLink.OPEN_URL)
    assertEquals("No computer yet? Get the free app for Mac, Windows and Linux.", DesktopLink.SCANNER_LINE)
    assertEquals("#18b4c8", DesktopLink.TEAL)
  }

  private fun well(c: P, size: P, k: Float = 1f) = DesignRect(c.x - size.x / 2 - 7 * k, c.y - size.y / 2 - 6 * k, c.x + size.x / 2 + 7 * k, c.y + size.y / 2 + 6 * k)
  private fun clearOf(w: DesignRect, c: P, r: Float) = hypot(max(0f, max(w.left - c.x, c.x - w.right)), max(0f, max(w.top - c.y, c.y - w.bottom))) - r

  @Test fun theLandscapeConsoleHasWebsiteAndShareUnderGetPro() {
    for ((w, h) in listOf(568f to 320f, 844f to 390f, 932f to 430f, 1280f to 800f, 1024f to 768f)) {
      val l = PadLayout.console(ScreenFit.fitting(w, h, 450f))
      val pro = l.proKey!!; val site = l.websiteKey!!; val send = l.shareKey!!
      // Get Pro stays where it was and stays the gold one; the row is centred under it.
      assertEquals(l.dpad.x, pro.x, .001f); assertEquals(max(44f, l.brand.y - 44), pro.y, .001f)
      assertEquals(112f, l.websiteSize.x); assertEquals(56f, l.shareSize.x); assertEquals(36f, l.websiteSize.y); assertEquals(36f, l.shareSize.y)
      val proWell = well(pro, l.proSize); val siteWell = well(site, l.websiteSize); val sendWell = well(send, l.shareSize)
      assertEquals("$w x $h: one row", site.y, send.y, .001f)
      assertEquals("$w x $h: 4 units of plastic between the wells", 4f, sendWell.left - siteWell.right, .01f)
      assertEquals("$w x $h: centred under Get Pro", pro.x, (siteWell.left + sendWell.right) / 2, .01f)
      assertTrue("$w x $h: under Get Pro", siteWell.top >= proWell.bottom + 4 - .01f)
      for (row in listOf(siteWell, sendWell)) {
        assertTrue("$w x $h: clear of the D-pad's recess", clearOf(row, l.dpad, l.dpadRecess) >= 6)
        assertTrue("$w x $h: on the body", row.left >= l.bounds.left)
        assertTrue("$w x $h: off the screen", row.right <= l.lcd.left - 6)
      }
      val mark = l.brandMark
      assertEquals(l.menu.x, mark.x, .001f); assertTrue(mark.y < l.menu.y - l.menuRadius - 10)
      assertTrue("$w x $h: name clear of the screen", mark.x - 60 > l.lcd.right && mark.y - 12 >= l.bounds.top)
    }
    // A 450-unit-tall canvas: Get Pro's well ends at 75, the row is centred at 103, the recess starts at 135.
    val l = PadLayout.console(ScreenFit.fitting(844f, 390f, 450f))
    assertEquals(75f, well(l.proKey!!, l.proSize).bottom, .5f); assertEquals(103f, l.websiteKey!!.y, .5f); assertEquals(135f, l.dpad.y - l.dpadRecess, .5f)
    val pad = PadLayout.make(false, false, false, screen = ScreenFit.fitting(844f, 390f, 450f))
    assertNull("Playing pads have no link keys", pad.websiteKey); assertNull(pad.shareKey); assertEquals(pad.brand, pad.brandMark)
  }

  @Test fun theUprightConsoleHasTheRowInGetProsMirrorSpot() {
    for (fit in listOf(ScreenFit.fitting(320f, 568f, 450f), ScreenFit.fitting(390f, 844f, 450f), ScreenFit.fitting(430f, 932f, 450f, left = 28f, right = 28f, corner = 56f))) {
      val l = PadLayout.console(fit); val pro = l.proKey!!; val site = l.websiteKey!!; val send = l.shareKey!!; val k = l.linkScale
      assertEquals(site.y, send.y, .001f)
      assertEquals("centred under the screen", l.width / 2, (site.x - l.websiteSize.x / 2 - 7 * k + send.x + l.shareSize.x / 2 + 7 * k) / 2, .01f)
      val siteWell = well(site, l.websiteSize, k); val sendWell = well(send, l.shareSize, k)
      assertEquals("4 units of plastic between the wells", 4f * k, sendWell.left - siteWell.right, .01f)
      assertTrue("between the screen and the Get Pro and MENU row", siteWell.top >= l.lcd.bottom + 4 && siteWell.bottom <= l.menu.y - l.menuRadius - 8 && siteWell.bottom <= pro.y - l.proSize.y / 2 - 6 * l.proScale - 8)
      assertTrue("inside the screen's width", siteWell.left >= l.lcd.left && sendWell.right <= l.lcd.right)
      assertEquals("at Get Pro's scale", l.proScale, k, .001f)
      assertEquals("the printed name stays where it was upright", l.brand, l.brandMark)
    }
  }

  @Test fun theScannerShowsBothKeysAndTheLineOnlyWithoutAComputer() {
    for ((w, h) in listOf(320f to 568f, 390f to 844f, 430f to 932f, 568f to 320f, 844f to 390f, 1280f to 800f, 800f to 1280f)) {
      val plain = ScannerGeometry.of(w, h); assertNull(plain.desktop); assertNull(plain.share); assertNull(plain.line)
      val g = ScannerGeometry.of(w, h, desktop = true)
      val site = g.desktop!!; val send = g.share!!; val line = g.line!!
      val parts = listOf("lcd" to g.lcd, "line" to line, "website" to site, "share" to send, "code" to g.code, "report" to g.report)
      for ((name, b) in parts) assertTrue("$w x $h: $name inside the body", b.left >= g.body.left && b.right <= g.body.right && b.top >= g.body.top && b.bottom <= g.body.bottom)
      for (i in parts.indices) for (j in i + 1 until parts.size) {
        val (an, a) = parts[i]; val (bn, b) = parts[j]
        assertFalse("$w x $h: $an overlaps $bn", a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom)
      }
      assertTrue("$w x $h: WEBSITE / APP is the larger key", site.width() > send.width() && site.height() >= 44 && send.width() >= 76)
      assertEquals("$w x $h: side by side", site.top, send.top, .01f)
      assertTrue("$w x $h: the camera keeps a usable window", g.well.height() >= 120 && g.well.width() >= 120)
      assertTrue("$w x $h: the line sits on the keys", line.bottom <= site.top && site.top - line.bottom <= 8)
    }
  }

  /** hello@controller.plus printed in full under every menu console's screen, in a strip of its
   *  own clear of every key, and one tap to a plain email to it (19 Dec 2026). */
  @Test fun everyMenuConsolePrintsTheAddressUnderItsScreenClearOfEveryKey() {
    val fits = listOf(ScreenFit.fitting(568f, 320f, 450f), ScreenFit.fitting(844f, 390f, 450f, left = 48f, bottom = 24f), ScreenFit.fitting(932f, 430f, 450f),
      ScreenFit.fitting(1280f, 800f, 450f), ScreenFit.fitting(320f, 568f, 450f), ScreenFit.fitting(390f, 844f, 450f, bottom = 48f),
      ScreenFit.fitting(430f, 932f, 450f, left = 28f, right = 28f, corner = 56f), ScreenFit.fitting(800f, 1280f, 450f))
    for (fit in fits) {
      val l = PadLayout.console(fit); val name = "${fit.width} x ${fit.height}"
      val c = l.contact!!; val box = l.contactBox!!
      assertEquals(name, l.lcd.centerX(), c.x, .01f)
      assertTrue("$name: under the screen, never on it", box.top >= l.lcd.bottom)
      assertTrue("$name: inside the body", box.left >= l.bounds.left && box.right <= l.bounds.right && box.bottom <= l.bounds.bottom)
      assertTrue("$name: room for the words", box.width() >= minOf(l.lcd.width(), PadLayout.CONTACT_WIDTH * l.nameScale) - .01f && box.height() * fit.scale >= 18)
      fun clear(center: P?, r: Float) = center == null || hypot(max(0f, max(box.left - center.x, center.x - box.right)), max(0f, max(box.top - center.y, center.y - box.bottom))) >= r
      assertTrue("$name: clear of the D-pad", clear(l.dpad, l.dpadRecess)); assertTrue("$name: clear of A and B", clear(l.face, l.faceDish))
      assertTrue("$name: clear of MENU", clear(l.menu, l.menuRadius))
      for ((key, size) in listOf(l.proKey to l.proSize, l.websiteKey to l.websiteSize, l.shareKey to l.shareSize)) {
        if (key == null) continue
        val k = if (key == l.proKey) l.proScale else l.linkScale
        val w = well(key, size, k)
        assertFalse("$name: clear of the console keys", w.left < box.right && box.left < w.right && w.top < box.bottom && box.top < w.bottom)
      }
      if (l.hasSelect) for (key in listOf(l.select, l.start)) assertTrue("$name: clear of SELECT and START", clear(key, l.pillLength / 2))
    }
    assertNull("Playing pads print no address", PadLayout.make(false, false, false, screen = ScreenFit.fitting(844f, 390f, 450f)).contact)
  }

  @Test fun aPlainEmailGoesToTheAddressAloneAndFallsBackWithoutAMailApp() {
    assertEquals("hello@controller.plus", ProblemReport.EMAIL)
    assertEquals("mailto:hello@controller.plus", SupportEmail.URI)
    val opened = mutableListOf<String>(); var fallbacks = 0
    SupportEmail.start({ opened.add(it); true }) { fallbacks++ }
    assertEquals(0, fallbacks)
    SupportEmail.start({ opened.add(it); false }) { fallbacks++ }
    assertEquals(listOf(SupportEmail.URI, SupportEmail.URI), opened); assertEquals(1, fallbacks)
  }
}
