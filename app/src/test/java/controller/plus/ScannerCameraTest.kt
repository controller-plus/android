package controller.plus

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The scan screen's camera: the preview turned upright on every screen, and dense codes read. */
class ScannerCameraTest {
  /** The picture after the plan covers the view exactly along one side, shape kept. */
  private fun covers(p: ScannerCamera.Plan, viewW: Float, viewH: Float, bufW: Int, bufH: Int, sensor: Int) {
    val swap = sensor % 180 == 90
    val cw = if (swap) bufH else bufW; val ch = if (swap) bufW else bufH
    val turned = p.degrees.toInt() % 180 == 90
    val w = (if (turned) ch else cw) * p.scale; val h = (if (turned) cw else ch) * p.scale
    assertTrue("covers the width", w >= viewW - 0.5f); assertTrue("covers the height", h >= viewH - 0.5f)
    assertTrue("no wasted zoom", abs(w - viewW) < 0.5f || abs(h - viewH) < 0.5f)
  }

  @Test fun phoneInLandscapeTurnsThePictureBack() {
    // A phone (natural portrait, sensor at 90) in the app's landscape: turned back by the screen's 90.
    val p = ScannerCamera.plan(1030f, 840f, 1920, 1080, 90, 90)
    assertEquals(270f, p.degrees, 0f); covers(p, 1030f, 840f, 1920, 1080, 90)
    val q = ScannerCamera.plan(1030f, 840f, 1920, 1080, 90, 270)
    assertEquals(90f, q.degrees, 0f); covers(q, 1030f, 840f, 1920, 1080, 90)
  }

  @Test fun tabletInItsNaturalLandscapeNeedsNoTurn() {
    // Tablets whose natural orientation is landscape carry the sensor at 0 (its long side along the screen's).
    val p = ScannerCamera.plan(1300f, 1000f, 1920, 1080, 0, 0)
    assertEquals(0f, p.degrees, 0f); covers(p, 1300f, 1000f, 1920, 1080, 0)
    assertEquals(180f, ScannerCamera.plan(1300f, 1000f, 1920, 1080, 0, 180).degrees, 0f)
  }

  @Test fun tabletsHeldTheOtherWayTurnLikeAPhone() {
    // A natural-portrait tablet in landscape (sensor 90), and a landscape tablet held upright, which
    // Android 16 allows on large screens whatever the app asks: the 1.13.2 picture lay on its side.
    val p = ScannerCamera.plan(1300f, 1000f, 1920, 1080, 90, 90)
    assertEquals(270f, p.degrees, 0f); covers(p, 1300f, 1000f, 1920, 1080, 90)
    val q = ScannerCamera.plan(1000f, 1300f, 1920, 1080, 0, 90)
    assertEquals(270f, q.degrees, 0f); covers(q, 1000f, 1300f, 1920, 1080, 0)
  }

  @Test fun sizesStepDownAndStayWithinTheScreen() {
    val sizes = listOf(640 to 480, 1280 to 720, 1920 to 1080, 4032 to 3024, 1440 to 1080)
    assertEquals(listOf((1920 to 1080) to (1920 to 1080), (1280 to 720) to (1280 to 720), (640 to 480) to (640 to 480)),
      ScannerCamera.attempts(sizes, sizes, 2400, 1080))
    // A 1280 x 800 tablet: 1920 x 1080 is beyond what every camera must allow there, and no size repeats.
    assertEquals(listOf((1280 to 720) to (1280 to 720), (640 to 480) to (640 to 480)), ScannerCamera.attempts(sizes, sizes, 1280, 800))
    assertEquals(640 to 480, ScannerCamera.scanSize(emptyList()))
  }

  @Test fun luminanceDropsRowPaddingAndPixelSpacing() {
    val padded = java.nio.ByteBuffer.wrap(ByteArray(8 * 2 + 3) { it.toByte() })
    assertEquals(listOf(0, 1, 2, 8, 9, 10, 16, 17, 18), ScannerCamera.luminance(padded, 3, 3, 8, 1).map { it.toInt() })
    val spaced = java.nio.ByteBuffer.wrap(ByteArray(12) { it.toByte() })
    assertEquals(listOf(0, 2, 6, 8), ScannerCamera.luminance(spaced, 2, 2, 6, 2).map { it.toInt() })
  }

  /** A desktop join link of today's length, drawn as a camera would see it: [module] pixels a module. */
  private fun frame(text: String, width: Int, height: Int, module: Int): ByteArray {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 4))
    val bytes = ByteArray(width * height) { 200.toByte() }
    val size = matrix.width * module
    val left = (width - size) / 2; val top = (height - size) / 2
    for (y in 0 until size) for (x in 0 until size)
      if (matrix.get(x / module, y / module)) bytes[(top + y) * width + left + x] = 30
    return bytes
  }
  private val link = "https://192.168.1.23:47613/#v=1&room=C093C0&token=" + "k".repeat(43) +
    "&relay=https%3A%2F%2Fcontroller.plus&relayroom=" + "r".repeat(22) + "&relaytoken=" + "t".repeat(43) + "&pin=" + "p".repeat(43) + "&name=Maya%27s%20computer"

  @Test fun aDenseJoinCodeIsReadAtTheNewSize() {
    assertEquals(link, ScannerCamera.decode(frame(link, 1920, 1080, 3), 1920, 1080))
  }

  @Test fun aRefusedCameraIsAskedAgainBeforeAnybodyIsTold() {
    // Right after the camera was allowed in Settings, Android can refuse it for a moment (two
    // reports of S4 on Android 13 phones, 25 and 27 December 2026). The scanner asks again without a word.
    for (after in listOf(0L, 700L, 2999L)) assertEquals(ScannerCamera.Retry(700, false), ScannerCamera.retry(after))
    // It goes on: S4 shows, and the scanner still asks, so closing the other camera app is enough.
    for (after in listOf(3000L, 60_000L, 3_600_000L)) assertEquals(ScannerCamera.Retry(2000, true), ScannerCamera.retry(after))
    // A device without any camera hears it at once and is not asked again.
    assertEquals(ScannerCamera.Retry(null, true), ScannerCamera.retry(0, hasCamera = false))
  }

  @Test fun theReportNamesWhyTheCameraWasRefused() {
    val words = (1..5).map(ScannerCamera::refusal)
    assertEquals("every reason has its own words", 5, words.toSet().size)
    assertEquals("in use by another app", words[0])
    assertEquals("error 9", ScannerCamera.refusal(9))
  }

  @Test fun theSameCodeFromAfarIsBeyond640x480() {
    // The 1.13.2 size: the same code across a desk is about one pixel a module, below what QR needs.
    assertNull(ScannerCamera.decode(frame(link, 640, 480, 1), 640, 480))
  }
}
