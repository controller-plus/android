package controller.plus

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Where to get the desktop app: the words, the settings key and the scanner's key (11 Nov 2026). */
class DesktopLinkTest {
  @Test fun languageNamesAreSearchableAcrossScripts() {
    val tr = LanguageOptions.Entry("tr", "en")
    assertTrue(tr.matches("turkce"))
    assertTrue(tr.matches("Turkish"))
    assertFalse(tr.matches("English"))
    assertTrue(LanguageOptions.Entry("ja", "en").matches("日本語"))
    assertTrue(LanguageOptions.Entry("pt-PT", "en").matches("pt-PT"))
    assertNotEquals(LanguageOptions.nativeName("zh-Hant-HK"), LanguageOptions.nativeName("zh-Hans"))
    assertNull(PadLayout.make(false, false, false).languageKey)
  }

  @Test fun theWordsAreTheSameOnBothApps() {
    assertEquals("Turn your phone into a gamepad: get the free Controller+ desktop app at https://controller.plus/?ref=app-share", DesktopLink.SHARE_TEXT)
    assertEquals("https://controller.plus/?ref=app-open", DesktopLink.OPEN_URL)
    assertEquals("For all your other games: the free app for Mac, Windows and Linux.", DesktopLink.SCANNER_LINE)
    assertEquals("#18b4c8", DesktopLink.TEAL)
  }

  private fun well(c: P, size: P, k: Float = 1f) = DesignRect(c.x - size.x / 2 - 7 * k, c.y - size.y / 2 - 6 * k, c.x + size.x / 2 + 7 * k, c.y + size.y / 2 + 6 * k)
  private fun clearOf(w: DesignRect, c: P, r: Float) = hypot(max(0f, max(w.left - c.x, c.x - w.right)), max(0f, max(w.top - c.y, c.y - w.bottom))) - r

  @Test fun theLandscapeConsoleHasWebsiteAndShareUnderLanguage() {
    for ((w, h) in listOf(568f to 320f, 844f to 390f, 932f to 430f, 1280f to 800f, 1024f to 768f)) {
      val l = PadLayout.console(ScreenFit.fitting(w, h, 450f))
      val pro = l.proKey!!; val site = l.websiteKey!!; val send = l.shareKey!!
      val language = l.languageKey!!
      assertEquals(l.websiteSize, l.languageSize)
      assertEquals(l.menu, pro)
      assertTrue(well(pro, l.proSize).left > l.lcd.right)
      assertTrue(well(pro, l.proSize).bottom < l.face.y-l.faceDish)
      assertEquals(l.dpad.x, language.x, .001f); assertEquals(max(44f, l.brand.y - 44), language.y, .001f)
      assertEquals(112f, l.websiteSize.x); assertEquals(56f, l.shareSize.x); assertEquals(36f, l.websiteSize.y); assertEquals(36f, l.shareSize.y)
      val languageWell = well(language, l.languageSize); val siteWell = well(site, l.websiteSize); val sendWell = well(send, l.shareSize)
      assertEquals("$w x $h: one row", site.y, send.y, .001f)
      assertEquals("$w x $h: 4 units of plastic between the wells", 4f, sendWell.left - siteWell.right, .01f)
      assertEquals("$w x $h: centred under Language", language.x, (siteWell.left + sendWell.right) / 2, .01f)
      assertTrue("$w x $h: under Language", siteWell.top >= languageWell.bottom + 4 - .01f)
      for (row in listOf(siteWell, sendWell)) {
        assertTrue("$w x $h: clear of the D-pad's recess", clearOf(row, l.dpad, l.dpadRecess) >= 6)
        assertTrue("$w x $h: on the body", row.left >= l.bounds.left)
        assertTrue("$w x $h: off the screen", row.right <= l.lcd.left - 6)
      }
      val mark = l.brandMark
      assertEquals(l.menu.x, mark.x, .001f); assertTrue(mark.y < l.menu.y - l.menuRadius - 10)
      assertTrue("$w x $h: name clear of the screen", mark.x - 60 > l.lcd.right && mark.y - 12 >= l.bounds.top)
    }
    // A 450-unit-tall canvas: Language's well ends at 71, the row is centred at 103, the recess starts at 135.
    val l = PadLayout.console(ScreenFit.fitting(844f, 390f, 450f))
    assertEquals(71f, well(l.languageKey!!, l.languageSize).bottom, .5f); assertEquals(103f, l.websiteKey!!.y, .5f); assertEquals(135f, l.dpad.y - l.dpadRecess, .5f)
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
      for ((key, size) in listOf(l.languageKey to l.languageSize, l.proKey to l.proSize, l.websiteKey to l.websiteSize, l.shareKey to l.shareSize)) {
        if (key == null) continue
        val k = if (key == l.proKey) l.proScale else l.linkScale
        val w = well(key, size, k)
        assertFalse("$name: clear of the console keys", w.left < box.right && box.left < w.right && w.top < box.bottom && box.top < w.bottom)
      }
      if (l.hasSelect) for (key in listOf(l.select, l.start)) assertTrue("$name: clear of SELECT and START", clear(key, l.pillLength / 2))
    }
    assertNull("Playing pads print no address", PadLayout.make(false, false, false, screen = ScreenFit.fitting(844f, 390f, 450f)).contact)
  }

  @Test fun anEmailHasTheAddressAndASubjectAndFallsBackWithoutAMailApp() {
    assertEquals("hello@controller.plus", ProblemReport.EMAIL)
    assertEquals("Controller+ Android question · " + AppVersion.name, SupportEmail.subject)
    assertEquals("mailto:hello@controller.plus?subject=Controller%2B%20Android%20question%20%C2%B7%20" + AppVersion.name, SupportEmail.uri)
    val opened = mutableListOf<String>(); var fallbacks = 0
    SupportEmail.start({ opened.add(it); true }) { fallbacks++ }
    assertEquals(0, fallbacks)
    SupportEmail.start({ opened.add(it); false }) { fallbacks++ }
    assertEquals(listOf(SupportEmail.uri, SupportEmail.uri), opened); assertEquals(1, fallbacks)
  }

  /** Before the first game the address in the menu opens the Contact page, which says where the code is. */
  @Test fun aNewcomerSeesWhereTheCodeIsBeforeWritingAnEmail() {
    val main = java.io.File("src/main/java/controller/plus/MainActivity.kt").readText()
    fun body(name: String) = main.substringAfter(name).let { it.substring(0, it.indexOf("\n  }\n")) }
    val address = body("private fun emailUs(")
    assertTrue(address.contains("if (Newcomer.here) { showContact(); return }"))
    assertTrue(address.indexOf("Newcomer.here") < address.indexOf("SupportEmail.start"))
    val contact = body("private fun showContact(")
    assertTrue(contact.contains("else if(Newcomer.here)panel.note(tr(\"Scan QR code\"),Newcomer.scan())"))
    assertTrue("the email stays one tap away", contact.contains("SupportEmail.start"))
  }

  /** Ink shrunk by [Pen.shrinkToFit] about the room's centre: (left end gap, right end gap, top gap, bottom gap) inside a w x h key. */
  private fun gaps(inkW: Float, inkH: Float, room: P, w: Float, h: Float): FloatArray {
    val k = Pen.shrinkToFit(inkW, inkH, room.x, room.y)
    assertTrue("never enlarged", k <= 1f)
    val iw = inkW * k; val ih = inkH * k
    assertTrue("inside the room: $iw x $ih in $room", iw <= room.x + 1e-3f && ih <= room.y + 1e-3f)
    if (k < 1f) assertTrue("one side meets the room", abs(iw - room.x) < 1e-3f || abs(ih - room.y) < 1e-3f)
    assertEquals("aspect kept", inkW / inkH, iw / ih, 1e-3f)
    return floatArrayOf((w - iw) / 2, (w - iw) / 2, (h - ih) / 2, (h - ih) / 2)
  }

  /** WEBSITE / APP's word stays within 74% of its key (about 14.5 units clear at each round end),
   *  SHARE's within 63% (about 10.4), both within 42% of the height, in every layout and every
   *  language: an overlong word shrinks evenly, a short one keeps its size. The painter measures the
   *  real glyph ink at 12 units; these inks are the extremes it can hand over. */
  @Test fun theConsoleLinkWordsKeepClearOfTheRoundEnds() {
    val fits = listOf(ScreenFit.fitting(844f, 390f, 450f), ScreenFit.fitting(568f, 320f, 450f), ScreenFit.fitting(320f, 568f, 450f), ScreenFit.fitting(390f, 844f, 450f), ScreenFit.fitting(430f, 932f, 450f, left = 28f, right = 28f, corner = 56f))
    for (fit in fits) {
      val l = PadLayout.console(fit); val k = l.linkScale
      for ((website, size) in listOf(true to l.websiteSize, false to l.shareSize)) {
        val name = "${if (website) "WEBSITE / APP" else "SHARE"} at scale $k"
        val room = l.linkInkRoom(website, size.x, size.y)
        assertEquals(name, (if (website) 14.56f else 10.36f) * k, (size.x - room.x) / 2, .01f)
        assertEquals(name, 15.12f * k, room.y, .01f)
        // English WEBSITE / APP at 12 units is about 92 x 9 ink; long translations run to 200; a two-script word can be tall.
        for ((inkW, inkH) in listOf(92f * k to 9f * k, 200f * k to 9f * k, 60f * k to 30f * k, 400f * k to 12f * k)) {
          val g = gaps(inkW, inkH, room, size.x, size.y)
          assertTrue("$name: $inkW wide clears each end", g[0] >= (size.x - room.x) / 2 - 1e-3f && g[1] >= (size.x - room.x) / 2 - 1e-3f)
          assertTrue("$name: $inkH high clears top and bottom", g[2] >= (size.y - room.y) / 2 - 1e-3f)
        }
        // English SHARE (about 38 x 9) shrinks only on SHARE's narrow key; a short word keeps its 12 units.
        assertEquals(name, 1f, Pen.shrinkToFit(20f * k, 9f * k, room.x, room.y), 0f)
        assertTrue("$name: English SHARE fits", Pen.shrinkToFit(38f * k, 9f * k, room.x, room.y) * 38f * k <= room.x + 1e-3f)
      }
    }
    assertEquals("no ink, no change", 1f, Pen.shrinkToFit(0f, 0f, 10f, 10f), 0f)
  }

  /** The scanner's WEBSITE / APP and SHARE print inside their faces with visible room at the round
   *  ends, on every screen, however narrow the key. */
  @Test fun theScannerLinkLabelsKeepClearOfTheRoundEnds() {
    val sizes = listOf(320f to 568f, 390f to 844f, 430f to 932f, 568f to 320f, 844f to 390f, 1280f to 800f, 800f to 1280f)
    val keys = sizes.flatMap { (w, h) -> ScannerGeometry.of(w, h, desktop = true).let { listOf(it.desktop!!, it.share!!) } }.map { P(it.width(), it.height()) } +
      listOf(P(40f, 48f), P(24f, 30f))
    for (key in keys) {
      val room = ControllerKey.labelRoom(key.x, key.y)
      val faceW = key.x - 10; val faceH = key.y - 11; val corner = minOf(11f, key.y / 2)
      val end = (faceW - room.x) / 2
      assertTrue("$key: a real room", room.x > 0f && room.y > 0f)
      assertTrue("$key: clear of the round ends", end >= minOf(corner + 2f, faceW * .25f) - 1e-3f && end >= faceW * .13f - 1e-3f)
      assertEquals("$key: 42% of the face's height", faceH * .42f, room.y, .01f)
      for ((inkW, inkH) in listOf(70f to 7f, 180f to 7f, 30f to 20f)) {
        val g = gaps(inkW, inkH, room, faceW, faceH)
        assertTrue("$key: $inkW x $inkH inside the face, clear of its ends", g[0] >= end - 1e-3f && g[2] >= (faceH - room.y) / 2 - 1e-3f)
      }
      assertEquals("$key: a short label keeps its size", 1f, Pen.shrinkToFit(minOf(10f, room.x), minOf(5f, room.y), room.x, room.y), 0f)
    }
  }
}
