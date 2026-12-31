package controller.plus

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The player's press sounds and taps, independent of game sounds and rumble. */
class PressFeedback private constructor(context: Context) {
  enum class Sound(val title: String) {
    OFF("Off"), CLICK("Click"), RETRO("Retro"), BUBBLE("Bubble"), LASER("Laser"), COIN("Coin"),
    CHIPTUNE("Chiptune"), MECHANICAL("Mechanical"), WOOD("Wood block"), DRUMS("Drum kit"),
    TYPEWRITER("Typewriter"), CHIME("Chime"), TOY("Squeaky toy");
    val id get() = name.lowercase()
    val pro get() = this !in listOf(OFF, CLICK, RETRO)
  }
  private val prefs = context.getSharedPreferences("feedback", Context.MODE_PRIVATE)
  var sound: Sound
    get() = Sound.entries.firstOrNull { it.name.lowercase() == prefs.getString("press.sound", null) } ?: Sound.CLICK
    set(value) { prefs.edit().putString("press.sound", value.name.lowercase()).apply() }
  // Falling back to Click must never replace a player's saved pack.
  var proActive = false
  val effectiveSound get() = sound.let { if (it.pro && !proActive) Sound.CLICK else it }
  var haptics: Int
    get() = prefs.getInt("press.haptics", 2).coerceIn(0, 3)
    set(value) { prefs.edit().putInt("press.haptics", value.coerceIn(0, 3)).apply() }
  init {
    // Migrate once, before a change to Game rumble could change the old shared preference.
    if (!prefs.contains("press.haptics")) haptics = initialHaptics(prefs.getBoolean("vibration", true), prefs.getInt("strength", 2))
  }
  companion object {
    val hapticNames = listOf("Off", "Light", "Normal", "Strong")
    fun initialHaptics(vibration: Boolean, strength: Int) = if (vibration) strength.coerceIn(1, 3) else 0
    @Volatile private var instance: PressFeedback? = null
    fun get(context: Context): PressFeedback = instance ?: synchronized(this) {
      instance ?: PressFeedback(context.applicationContext).also { instance = it }
    }
    fun press(context: Context, kind: Haptics.Kind) {
      Haptics.get(context).play(kind)
      KeySounds.get(context).play(kind)
    }
  }
}

/** Original iOS waveforms, synthesized once as mono 44.1 kHz PCM, with no audio assets. */
object KeyWaveform {
  const val RATE = 44_100
  fun samples(style: PressFeedback.Sound, kind: Haptics.Kind): FloatArray {
    if (style == PressFeedback.Sound.OFF) return FloatArray(0)
    if (style.pro) return pack(style, kind)
    val seconds = if (style == PressFeedback.Sound.RETRO) (if (kind == Haptics.Kind.SMALL) 0.03 else 0.05)
      else if (kind == Haptics.Kind.SHOULDER) 0.05 else 0.035
    var noise = 22_222
    var lowpass = 0f
    return FloatArray((RATE * seconds).toInt()) { i ->
      val t = i.toDouble() / RATE
      val value = if (style == PressFeedback.Sound.CLICK) {
        val (tick, thump, level) = when (kind) {
          Haptics.Kind.DPAD -> Triple(2600.0, 150.0, 0.30)
          Haptics.Kind.SHOULDER -> Triple(1700.0, 95.0, 0.34)
          Haptics.Kind.SMALL -> Triple(3400.0, 210.0, 0.20)
          else -> Triple(2900.0, 125.0, 0.32)
        }
        noise = noise * 1_664_525 + 1_013_904_223
        val white = noise.toDouble() / Int.MAX_VALUE
        lowpass += (white - lowpass.toDouble()).toFloat() * 0.45f
        val burst = lowpass.toDouble() * exp(-t * 900)
        val ping = sin(2 * PI * tick * t) * exp(-t * 420)
        val body = sin(2 * PI * thump * t) * exp(-t * 95)
        level * (0.55 * burst + 0.35 * ping + 0.6 * body)
      } else {
        val (from, to, level) = when (kind) {
          Haptics.Kind.DPAD -> Triple(520.0, 620.0, 0.12)
          Haptics.Kind.SHOULDER -> Triple(330.0, 392.0, 0.13)
          Haptics.Kind.SMALL -> Triple(1200.0, 1250.0, 0.08)
          else -> Triple(880.0, 1320.0, 0.12)
        }
        val f = from + (to - from) * min(1.0, t / seconds)
        level * (if ((f * t) % 1 < 0.5) 1 else -1) * exp(-t * 38)
      }
      val edge = min(1.0, min(t / 0.002, (seconds - t) / 0.002))
      (value * max(0.0, edge)).toFloat()
    }
  }

  private fun pack(style: PressFeedback.Sound, kind: Haptics.Kind): FloatArray {
    val k = when (kind) { Haptics.Kind.DPAD -> 1; Haptics.Kind.SHOULDER -> 2; Haptics.Kind.SMALL -> 3; else -> 0 }
    val seconds = when (style) {
      PressFeedback.Sound.CHIME -> .35
      PressFeedback.Sound.DRUMS -> listOf(.12, .14, .22, .06)[k]
      PressFeedback.Sound.COIN -> .16
      PressFeedback.Sound.LASER, PressFeedback.Sound.TOY -> .13
      PressFeedback.Sound.BUBBLE -> .08
      else -> .06
    }
    var noise = 77_777; var lowpass = 0.0; var phase = 0.0
    val dt = 1.0 / RATE
    fun white(): Double { noise = noise * 1_664_525 + 1_013_904_223; return noise.toDouble() / Int.MAX_VALUE }
    fun square(f: Double): Double { phase = (phase + f * dt) % 1; return if (phase < .5) 1.0 else -1.0 }
    return FloatArray((RATE * seconds).toInt()) { i ->
      val t = i * dt
      val v = when (style) {
        PressFeedback.Sound.BUBBLE -> {
          phase += listOf(300.0, 260.0, 200.0, 420.0)[k] * (1 + t * 40) * dt
          .42 * sin(2 * PI * phase) * exp(-t * 55)
        }
        PressFeedback.Sound.LASER -> .11 * square(listOf(1900.0, 1500.0, 1200.0, 2400.0)[k] * exp(-t * 22)) * exp(-t * 14)
        PressFeedback.Sound.COIN -> .1 * square((if (t < .05) listOf(988.0, 784.0, 659.0, 1319.0) else listOf(1319.0, 1047.0, 880.0, 1760.0))[k]) * (if (t < .05) 1.0 else exp(-(t - .05) * 18))
        PressFeedback.Sound.CHIPTUNE -> .1 * square(listOf(523.25, 392.0, 329.63, 1046.5)[k]) * exp(-t * 30)
        PressFeedback.Sound.MECHANICAL -> {
          lowpass += (white() - lowpass) * .6
          .5 * lowpass * exp(-t * 600) + .35 * sin(2 * PI * listOf(180.0, 210.0, 150.0, 260.0)[k] * t) * exp(-t * 120) + .2 * sin(2 * PI * 4200 * t) * exp(-t * 900)
        }
        PressFeedback.Sound.WOOD -> {
          val f = listOf(820.0, 980.0, 640.0, 1200.0)[k]
          .45 * (sin(2 * PI * f * t) + .5 * sin(2 * PI * f * 2.76 * t)) * exp(-t * 85)
        }
        PressFeedback.Sound.DRUMS -> when (k) {
          2 -> { phase += (55 + 120 * exp(-t * 30)) * dt; .8 * sin(2 * PI * phase) * exp(-t * 18) }
          0 -> { lowpass += (white() - lowpass) * .7; .45 * lowpass * exp(-t * 32) + .3 * sin(2 * PI * 190 * t) * exp(-t * 40) }
          1 -> { phase += (140 + 60 * exp(-t * 25)) * dt; .6 * sin(2 * PI * phase) * exp(-t * 22) }
          else -> .25 * white() * exp(-t * 120)
        }
        PressFeedback.Sound.TYPEWRITER -> { lowpass += (white() - lowpass) * .85; .55 * lowpass * exp(-t * 220) + .15 * sin(2 * PI * 2100 * t) * exp(-t * 300) }
        PressFeedback.Sound.CHIME -> {
          val f = listOf(880.0, 659.25, 523.25, 1318.5)[k]
          .16 * (sin(2 * PI * f * t) + .45 * sin(2 * PI * f * 2.4 * t) + .2 * sin(2 * PI * f * 5.95 * t)) * exp(-t * 9)
        }
        PressFeedback.Sound.TOY -> {
          phase += listOf(1400.0, 1200.0, 950.0, 1700.0)[k] * (1 + .12 * sin(2 * PI * 28 * t)) * (1 + t * 3) * dt
          .22 * sin(2 * PI * phase) * exp(-t * 16)
        }
        else -> 0.0
      }
      (v.coerceIn(-1.0, 1.0) * min(1.0, min(t / .002, (seconds - t) / .004)).coerceAtLeast(0.0)).toFloat()
    }
  }

  fun wav(style: PressFeedback.Sound, kind: Haptics.Kind) = wav(samples(style, kind))

  fun wav(samples: FloatArray): ByteArray {
    val size = samples.size * 2
    return ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN).apply {
      put("RIFF".toByteArray(Charsets.US_ASCII)); putInt(36 + size)
      put("WAVEfmt ".toByteArray(Charsets.US_ASCII)); putInt(16); putShort(1); putShort(1)
      putInt(RATE); putInt(RATE * 2); putShort(2); putShort(16)
      put("data".toByteArray(Charsets.US_ASCII)); putInt(size)
      samples.forEach { putShort((it.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()) }
    }.array()
  }
}

/** Six low-latency voices with cached packs, respecting silent and vibrate modes. */
class KeySounds private constructor(private val context: Context) {
  private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
  private var pool: SoundPool? = null
  private val samples = HashMap<Pair<PressFeedback.Sound, Haptics.Kind>, Int>()
  private val loaded = HashSet<Int>()
  private val streams = ArrayDeque<Int>()

  fun prepare() {
    if (pool != null) return
    val made = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(AudioAttributes.Builder()
      .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    pool = made
    made.setOnLoadCompleteListener { source, sample, status ->
      if (source === pool && status == 0) {
        loaded.add(sample)
        // A first preview should be heard even while SoundPool is loading its new pack.
        pending.remove(sample)?.let { requested -> if (android.os.SystemClock.uptimeMillis() - requested < 500) playSample(sample) }
      }
    }
    preparePack(PressFeedback.get(context).effectiveSound)
  }

  private val pending = HashMap<Int, Long>()
  fun preparePack(style: PressFeedback.Sound) {
    if (style == PressFeedback.Sound.OFF) return
    if (pool == null) prepare()
    val made = pool ?: return
    val folder = File(context.cacheDir, "controller-plus-keys").apply { mkdirs() }
    for (kind in listOf(Haptics.Kind.BUTTON, Haptics.Kind.DPAD, Haptics.Kind.SHOULDER, Haptics.Kind.SMALL)) {
      if (samples.containsKey(style to kind)) continue
      val file = File(folder, "v2-${style.id}-${kind.name.lowercase()}.wav")
      if (!file.isFile) file.writeBytes(KeyWaveform.wav(style, kind))
      samples[style to kind] = made.load(file.path, 1)
    }
  }

  fun play(kind: Haptics.Kind, style: PressFeedback.Sound = PressFeedback.get(context).effectiveSound) {
    if (style == PressFeedback.Sound.OFF || audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
    if (kind !in listOf(Haptics.Kind.BUTTON, Haptics.Kind.DPAD, Haptics.Kind.SHOULDER, Haptics.Kind.SMALL)) return
    preparePack(style)
    val sample = samples[style to kind] ?: return
    if (sample in loaded) playSample(sample) else pending[sample] = android.os.SystemClock.uptimeMillis()
  }
  private fun playSample(sample: Int) {
    if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
    pool?.play(sample, 1f, 1f, 1, 0, 1f)?.takeIf { it != 0 }?.let {
      streams.addLast(it)
      while (streams.size > 6) streams.removeFirst()
    }
  }
  fun stop() { pending.clear(); streams.forEach { pool?.stop(it) }; streams.clear() }
  fun close() { stop(); pool?.release(); pool = null; samples.clear(); loaded.clear() }
  companion object {
    @Volatile private var instance: KeySounds? = null
    fun get(context: Context): KeySounds = instance ?: synchronized(this) {
      instance ?: KeySounds(context.applicationContext).also { instance = it }
    }
  }
}
