package controller.plus

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class PressFeedbackTest {
  @Test fun oldVibrationOffMigratesToButtonHapticsOff() {
    assertEquals(0, PressFeedback.initialHaptics(false, 3))
    assertEquals(2, PressFeedback.initialHaptics(true, 2))
    assertEquals(1, PressFeedback.initialHaptics(true, -1))
    assertEquals(3, PressFeedback.initialHaptics(true, 9))
  }
  @Test fun waveformsAreDeterministicBoundedAndUseTheIosDurations() {
    for (style in listOf(PressFeedback.Sound.CLICK, PressFeedback.Sound.RETRO)) {
      for (kind in listOf(Haptics.Kind.BUTTON, Haptics.Kind.DPAD, Haptics.Kind.SHOULDER, Haptics.Kind.SMALL)) {
        val samples = KeyWaveform.samples(style, kind)
        val duration = if (style == PressFeedback.Sound.RETRO) (if (kind == Haptics.Kind.SMALL) 0.03 else 0.05) else if (kind == Haptics.Kind.SHOULDER) 0.05 else 0.035
        assertEquals((44100 * duration).toInt(), samples.size)
        assertEquals(0f, samples.first(), 0f)
        assertTrue(abs(samples.last()) < 0.002f)
        assertTrue(samples.all { it.isFinite() && abs(it) < 1 })
        assertTrue(samples.any { abs(it) > 0.02f })
        assertArrayEquals(samples, KeyWaveform.samples(style, kind), 0f)
        val wav = KeyWaveform.wav(style, kind)
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals(44100, b.getInt(24)); assertEquals(samples.size * 2, b.getInt(40))
        assertEquals(44 + samples.size * 2, wav.size)
      }
    }
    assertEquals(0, KeyWaveform.samples(PressFeedback.Sound.OFF, Haptics.Kind.BUTTON).size)
  }
}
