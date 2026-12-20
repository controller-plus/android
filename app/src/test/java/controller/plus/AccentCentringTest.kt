package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Test

/** Printed words centre on their letters, not on their accents: [Pen.glyphs] centres up and down on
 *  the word without its accents, so PAYLAŞ's cedilla hangs below like a descender instead of lifting
 *  the word on SHARE (Kaan's Turkish scanner, 19 Dec 2026). The drawing itself needs a device; this
 *  checks the letters it centres on. */
class AccentCentringTest {
  @Test fun accentsComeOffAndEverythingElseStaysWhole() {
    for ((word, letters) in listOf("PAYLAŞ" to "PAYLAS", "KOD GİR" to "KOD GIR", "ÇIKIŞ" to "CIKIS", "AUSWÄHLEN" to "AUSWAHLEN",
        "UDOSTĘPNIJ" to "UDOSTEPNIJ", "SHARE" to "SHARE", "WEBSITE / APP" to "WEBSITE / APP", "ı" to "ı", "공유" to "공유", "共有" to "共有"))
      assertEquals(word, letters, Pen.withoutAccents(word))
  }
}
