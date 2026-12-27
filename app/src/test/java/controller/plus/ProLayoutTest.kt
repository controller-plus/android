package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Get Pro page's frame on the phone and tablet sizes the brief names, in dp. */
class ProLayoutTest {
  private fun inside(box: ProLayout.Box, w: Float, h: Float, l: Float, t: Float, r: Float, b: Float) =
    box.x >= l && box.y >= t && box.right <= w - r + .01f && box.bottom <= h - b + .01f

  @Test fun shortLandscapeSplitsPreviewAndPlans() {
    for ((w, h, notch) in listOf(Triple(667f, 375f, 0f), Triple(844f, 390f, 47f), Triple(932f, 430f, 59f))) {
      val f = ProLayout.frame(w, h, notch, 0f, notch, 21f)
      val side = f.side!!
      assertTrue("$w x $h is two panes", f.wide)
      val share = f.lead.w / (f.lead.w + side.w)
      assertTrue("$w x $h preview share $share", share in .40f..0.46f)
      // Plans use the rest of the width, right up to the safe margin.
      assertEquals(w - notch - f.margin, side.right, .5f)
      assertTrue(inside(f.close, w, h, notch, 0f, notch, 21f))
      assertEquals(48f, f.close.w, 0f); assertEquals(48f, f.close.h, 0f)
      assertFalse(f.close.intersects(f.lead)); assertFalse(f.close.intersects(side)); assertFalse(f.lead.intersects(side))
      assertTrue(f.rowHeight >= 48f && f.ctaHeight >= 48f)
    }
  }

  // Heights measured from the 19 December pictures: a 14sp Nunito line is about 19dp, a 15sp line 22dp.
  private fun money(lines: Int, line: Float, f: ProLayout.Frame) = lines * line + 8f + f.ctaHeight

  @Test fun shortLandscapeFitsThreeRowsTermsAndGetPro() {
    // Turkish terms run to four lines at 667 x 375: the three 48dp rows (two with a note), the whole
    // terms and Get Pro all show at once, terms right under the plans.
    val f = ProLayout.frame(667f, 375f)
    assertTrue(f.compact)
    assertEquals(48f, f.rowHeight, 0f)
    assertTrue(f.ctaHeight >= 48f)
    val parts = ProLayout.Parts(48f + 2 * 51.5f + 4f, money(4, 19.2f, f), 140f, 260f, 48f)
    val a = ProLayout.arrange(f, parts)
    assertTrue(a.wide); assertFalse("terms and Get Pro follow the plans", a.footer)
    assertTrue("room ${f.side!!.h - parts.plans - f.termsGap - parts.money}", parts.plans + f.termsGap + parts.money <= f.side!!.h)
  }

  @Test fun getProNeverHidesTheTermsItBuysUnder() {
    // Too much to show at once: either terms and Get Pro are held in view together, or both follow the
    // plans in the scroll. Get Pro is never held alone while the terms sit out of view.
    for ((w, h) in listOf(667f to 375f, 568f to 320f, 320f to 568f, 360f to 640f)) {
      for (lines in 2..9) {
        val f = ProLayout.frame(w, h)
        val pane = f.side ?: f.lead
        val parts = ProLayout.Parts(if (f.compact) 155f else 190f, money(lines, if (f.compact) 19.2f else 22f, f), 150f, 300f, 48f)
        val a = ProLayout.arrange(f, parts)
        if (a.footer) assertTrue("$w x $h $lines lines: held part fits", parts.money + (if (a.plansPinned) parts.plans + 10f else 0f) <= pane.h)
        if (f.wide && !a.footer) assertTrue("$w x $h $lines lines: one group or scroll", parts.plans + f.termsGap + parts.money <= pane.h || parts.money + 18f > pane.h * .5f)
      }
    }
  }

  @Test fun smallPortraitScrollsTermsThenGetPro() {
    // 320 x 568 in German: the five lines of terms and the key would take over the screen, so they
    // follow the plans in the scroll instead of pinning Get Pro over unseen terms.
    val f = ProLayout.frame(320f, 568f)
    val a = ProLayout.arrange(f, ProLayout.Parts(190f, money(5, 22f, f), 190f, 0f, 0f))
    assertFalse(a.wide); assertFalse(a.footer); assertFalse(a.plansPinned)
    // A tall phone still holds plans, terms and Get Pro together at the bottom.
    val tall = ProLayout.frame(390f, 844f, 0f, 47f, 0f, 34f)
    val held = ProLayout.arrange(tall, ProLayout.Parts(190f, money(3, 22f, tall), 200f, 0f, 0f))
    assertTrue(held.footer); assertTrue(held.plansPinned)
  }

  @Test fun tabletKeepsEachColumnOneGroupWithoutGaps() {
    // 1024 x 768: terms and Get Pro sit right under the plans, and the account keys right under the
    // benefits, instead of being pushed to the bottom with a blank band in between.
    val f = ProLayout.frame(1024f, 768f)
    assertTrue(f.wide); assertFalse(f.compact)
    assertTrue(f.termsGap <= 20f)
    val a = ProLayout.arrange(f, ProLayout.Parts(190f, money(2, 22f, f), 130f, 210f, 48f))
    assertFalse(a.footer); assertFalse(a.accountDocked)
    // A short landscape phone still docks the keys while its benefits scroll.
    val phone = ProLayout.frame(844f, 390f)
    assertTrue(ProLayout.arrange(phone, ProLayout.Parts(155f, money(2, 19.2f, phone), 120f, 260f, 48f)).accountDocked)
  }

  @Test fun previewedLookNamesItselfOnTheScreen() {
    assertEquals("MY LOOK", ProLayout.screenLabel(true))
    assertEquals("EVERY FINISH", ProLayout.screenLabel(false))
    // Both words are translated in every language the app ships: the language catalogs (L10n.file),
    // not desktop-words.json beside them, which holds the desktop app's own words.
    val dir = listOf("src/main/assets/Localization", "app/src/main/assets/Localization").map { java.io.File(it) }.first { it.isDirectory }
    val files = dir.listFiles()!!.filter { it.name.startsWith("cp-") && it.name.endsWith(".json") }
    assertTrue(files.isNotEmpty())
    for (file in files) {
      val words = org.json.JSONObject(file.readText())
      for (key in listOf("MY LOOK", "EVERY FINISH")) assertTrue("${file.name} $key", words.optString(key).isNotBlank())
    }
  }

  @Test fun summaryStaysUnderTheControllerInLandscape() {
    // The pad gives way so three lines of summary and the docked account keys fit under it.
    val f = ProLayout.frame(667f, 375f)
    val aroundPad = 24f + 8f + 48f + 12f + 3 * 20f
    val room = f.lead.h - 48f - 8f - aroundPad
    val pad = ProLayout.padHeight(f, f.lead.w, room)
    assertTrue("pad $pad room $room", pad <= room + .01f && pad >= ProLayout.MIN_PAD)
    assertEquals(ProLayout.padHeight(f, f.lead.w), ProLayout.padHeight(f, f.lead.w, 1000f), 0f)
  }

  @Test fun summaryFollowsTheHeldLookAndOwnership() {
    val mix = ControllerLook.matched("cherry").changed("look-buttons", "gold")
    assertTrue(mix.needsPro)
    assertEquals("Get Pro to keep this look. Closing brings back your previous look.", ProPlanText.summary(false, mix))
    assertEquals("Play for free. Pro adds custom looks, sounds and effects.", ProPlanText.summary(false, null))
    assertEquals("You have Pro. Thank you!", ProPlanText.summary(true, mix))
    assertEquals("You have Pro. Thank you!", ProPlanText.summary(true, null))
  }

  @Test fun portraitLeadsWithOneColumnUnderSafeAreas() {
    val f = ProLayout.frame(390f, 844f, 0f, 47f, 0f, 34f)
    assertFalse(f.wide); assertEquals(null, f.side)
    assertEquals(350f, f.lead.w, .01f)
    assertTrue(f.close.y >= 47f && f.lead.y >= f.close.bottom)
    assertTrue(f.lead.bottom <= 844f - 34f)
    // The controller is large but leaves the plans, terms and key on the first screen.
    val pad = ProLayout.padHeight(f, f.lead.w)
    assertTrue("pad $pad", pad in 140f..f.lead.h * .26f)
  }

  @Test fun tabletsAndNearSquareStayBalanced() {
    val land = ProLayout.frame(1194f, 834f)
    assertTrue(land.wide); assertFalse(land.compact)
    assertTrue(land.lead.w + land.side!!.w + ProLayout.PANE_GAP <= 1120.01f)
    assertEquals(1194f / 2, (land.lead.x + land.side!!.right) / 2, .5f)
    val portrait = ProLayout.frame(834f, 1194f)
    assertFalse(portrait.wide); assertEquals(ProLayout.COLUMN_MAX, portrait.lead.w, 0f)
    assertEquals(834f / 2, portrait.lead.x + portrait.lead.w / 2, .5f)
    val square = ProLayout.frame(720f, 680f)
    assertFalse(square.wide)
  }

  @Test fun rightToLeftMirrorsEveryBox() {
    val f = ProLayout.frame(844f, 390f, 47f, 0f, 0f, 0f)
    val close = f.close.mirrored(844f)
    assertEquals(844f - f.close.right, close.x, .01f)
    assertTrue(close.x < f.lead.mirrored(844f).x)
  }

  @Test fun landscapeControllerKeepsRoomForTheFinishRow() {
    for ((w, h) in listOf(667f to 375f, 844f to 390f)) {
      val f = ProLayout.frame(w, h)
      val pad = ProLayout.padHeight(f, f.lead.w)
      assertTrue("$w pad $pad", pad >= 90f)
      assertTrue(pad + 24f + 48f + ProLayout.GAP <= f.lead.h * .75f)
    }
  }
}
