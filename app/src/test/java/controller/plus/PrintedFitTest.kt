package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Test

/** Words printed on the wheel and the flight stick, narrowed to their place as on iPhone. */
class PrintedFitTest {
  @Test fun aTranslationNarrowsToItsPlaceAndEnglishNeverChanges() {
    assertEquals(0.8f, PrintedFit.scale("SCHUBREGLER", "THROTTLE", 117.5f, 94f), 1e-6f)
    assertEquals(1f, PrintedFit.scale("GAZ", "THROTTLE", 60f, 94f), 0f)
    assertEquals(1f, PrintedFit.scale("THROTTLE", "THROTTLE", 117.5f, 94f), 0f)
    assertEquals(1f, PrintedFit.scale("SCHUBREGLER", "THROTTLE", 117.5f, 0f), 0f)
  }
}
