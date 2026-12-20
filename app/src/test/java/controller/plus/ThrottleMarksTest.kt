package controller.plus

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The flight throttle's printed IDLE in the app's language, narrowed to its place as on iPhone. */
class ThrottleMarksTest {
  @After fun english() = L10n.use(L10n.ENGLISH)

  @Test fun idleIsPrintedInTheAppsLanguage() {
    assertEquals("IDLE", ThrottleMarks.idle())
    L10n.use(L10n.parse("tr", File("src/main/assets/Localization/cp-tr.json").readText()))
    assertEquals("RÖLANTİ", ThrottleMarks.idle())
  }

  @Test fun aTranslationNarrowsToItsPlaceAndEnglishNeverChanges() {
    assertEquals(0.8f, PrintedFit.scale("RÖLANTİ", "IDLE", 80f, ThrottleMarks.IDLE_FIT), 1e-6f)
    assertEquals(1f, PrintedFit.scale("RÖLANTİ", "IDLE", 60f, ThrottleMarks.IDLE_FIT), 0f)
    assertEquals(1f, PrintedFit.scale("IDLE", "IDLE", 80f, ThrottleMarks.IDLE_FIT), 0f)
    assertEquals(1f, PrintedFit.scale("RÖLANTİ", "IDLE", 80f, 0f), 0f)
  }
}
