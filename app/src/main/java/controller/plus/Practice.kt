package controller.plus

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.util.SparseArray
import java.nio.ByteOrder
import kotlin.math.min

/** A sentence of the games names its keys as {A} and {B}. The player reads what is printed on their own. */
internal fun practiceKeys(text: String, shapes: Boolean, spoken: Boolean = false) = text
  .replace("{A}", if (!shapes) "A" else if (spoken) tr("Cross") else "\u2715")
  .replace("{B}", if (!shapes) "B" else if (spoken) tr("Circle") else "\u25CB")

internal fun practiceWord(english: String, number: Int, shapes: Boolean = false) = L10n.line(practiceKeys(L10n.upper(tr(english, number)), shapes))

/** The Remote always has A on its main key and B on the second. */
internal fun practiceCapPosition(mode: ControllerMode, labels: FaceLabelSet, key: Int) =
  if (mode == ControllerMode.REMOTE) RemoteFacePaint.slot(key)
  else FaceButtonLabels.colourPosition(practiceButton(mode, labels, key))

/** One shelf for the current shape. Only the LCD is invalidated when a new picture is ready. */
internal class PracticeGame private constructor(
  val mode: ControllerMode, private val scores: SharedPreferences, private val feedback: FeedbackPlayer,
  private val ids: Array<String>, private val robot: Boolean, private val result: Boolean,
) {
  companion object {
    const val SHELF = 0
    const val PLAY = 1
    const val RESULT = 2
    const val PAUSED = 3

    fun open(mode: ControllerMode, scores: SharedPreferences, feedback: FeedbackPlayer, labels: FaceLabelSet, theme: PadTheme,
             game: String?, bot: Boolean, result: Boolean): PracticeGame? {
      val count = Pocket.boot(mode.ordinal, System.nanoTime().toInt())
      if (count == 0) return null
      val ids = Array(count) { i -> Pocket.gameId(i).also { Pocket.setBest(i, scores.getInt(it, 0)) } }
      if (BuildConfig.DEBUG) {
        ids.indexOf(game).takeIf { it >= 0 }?.let { Pocket.choose(it) }
        if (bot || result) Pocket.begin()
      }
      return PracticeGame(mode, scores, feedback, ids, bot || result, result).apply { refresh(labels, theme) }
    }
  }

  val controls = PocketControls(mode, Pocket.pad())
  val clock = PocketClock()
  private val pixels = Pocket.picture()
  private val captions = Pocket.captions().order(ByteOrder.nativeOrder())
  private val picture = Bitmap.createBitmap(Pocket.width(), Pocket.height(), Bitmap.Config.ARGB_8888)
  private val blit = Paint().apply { isFilterBitmap = false }
  private val dest = Rect()
  private val shadow = Paint()
  private val type = Paint(Paint.ANTI_ALIAS_FLAG)
  private val ink = Rect()
  private val cache = SparseArray<Caption>()
  private class Caption(val english: String) {
    var number = 0
    var line = ""
  }
  private var shapes = false
  private var words = 0
  private var choice = Pocket.choice()
  private var steps = 0
  private var auto = robot
  var phase = SHELF
    private set
  val sticks get() = Pocket.sticks() != 0
  val description get() = when (phase) {
    PAUSED -> tr("PAUSED")
    RESULT -> tr("SCORE") + " " + Pocket.score()
    else -> tr(Pocket.word(1000 + choice * 4)) + ". " + practiceKeys(tr(Pocket.word(1001 + choice * 4)), shapes, spoken = true)
  }

  fun cockpit(): Cockpit {
    fun key(which: Int): CockpitButton? {
      val index = when (Pocket.keyCode(which)) {
        16 -> 0; 32 -> 1; 64 -> 2; 128 -> 3; 256 -> 4; 512 -> 5
        else -> return null
      }
      val look = Pocket.keyLook(which)
      return CockpitButton(index, tr(Pocket.keyLabel(which)), CockpitButton.Look.entries.firstOrNull { it.id == look } ?: CockpitButton.Look.PLAIN, Pocket.keyNeeds(which).toDouble())
    }
    return Cockpit(listOfNotNull(key(0)), listOfNotNull(key(1), key(2)))
  }

  /** How full BOOST is, for the line around it. */
  fun charge(cockpit: Cockpit?) = cockpit?.all?.firstOrNull { it.look == CockpitButton.Look.BOOST }?.let { mapOf(it.index to Pocket.charge().toDouble()) }

  fun refresh(labels: FaceLabelSet, theme: PadTheme) {
    shapes = labels == FaceLabelSet.PLAYSTATION
    Pocket.shapes(shapes)
    val remote = mode == ControllerMode.REMOTE
    val caps = if (remote) theme.remotePalette.buttons else theme.buttons
    repeat(if (remote) 2 else 4) { key ->
      Pocket.button(key, caps[practiceCapPosition(mode, labels, key)] and 0xFFFFFF)
    }
    cache.clear()
    clock.reset()
  }

  fun leaveRound(): Boolean {
    if (phase == SHELF) return false
    finish()
    auto = false
    controls.clear()
    Pocket.leave()
    phase = SHELF
    return true
  }

  fun finish() {
    if (!robot && (phase == PLAY || phase == PAUSED)) {
      Analytics.track("practice_end", mapOf("mode" to mode.id, "game" to ids[choice], "seconds" to (steps + 30) / 60, "score" to Pocket.score()))
    }
  }

  fun step(input: Controls, screen: LCDScreen, changed: () -> Unit) {
    controls.write(input)
    if (BuildConfig.DEBUG && auto && phase != RESULT) {
      Pocket.bot()
      if (result && steps == 60) Pocket.over()
    }
    val next = Pocket.tick()
    while (true) {
      val sound = Pocket.nextSound()
      if (sound < 0) break
      feedback.practiceSound(sound)
    }
    while (true) {
      val buzz = Pocket.nextBuzz()
      if (buzz == 0) break
      feedback.practiceBuzz(buzz)
    }
    val selected = Pocket.choice()
    if (selected != choice) { choice = selected; controls.center(); changed() }
    if (phase != next) {
      if (next == PLAY && phase != PAUSED) {
        steps = 0
        controls.center()
        if (!robot) Analytics.track("practice_play", mapOf("mode" to mode.id, "game" to ids[choice]))
      } else if (next == RESULT) {
        finish()
        if (!robot && Pocket.best() > scores.getInt(ids[choice], 0)) scores.edit().putInt(ids[choice], Pocket.best()).apply()
      }
      phase = next
      screen.practiceChanged()
    }
    if (phase == PLAY) steps++
  }

  fun render() {
    words = Pocket.render()
    pixels.rewind()
    picture.copyPixelsFromBuffer(pixels)
  }

  private fun zoom(w: Int, h: Int) = maxOf(1, min(w / picture.width, h / picture.height))
  fun tap(x: Float, y: Float, w: Int, h: Int) {
    controls.tap(x, y, zoom(w, h), picture.width, picture.height)
  }

  fun draw(c: Canvas, w: Int, h: Int) {
    val z = zoom(w, h)
    if (dest.width() != w || dest.height() != h) {
      dest.set(0, 0, w, h)
      shadow.shader = LinearGradient(0f, 0f, 0f, 2f * z, 0x60000000, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }
    c.drawBitmap(picture, null, dest, blit)
    for (i in 0 until words) drawWord(c, i * 16, z)
    repeat(4) { side ->
      c.save()
      when (side) {
        1 -> { c.translate(w.toFloat(), 0f); c.rotate(90f) }
        2 -> { c.translate(w.toFloat(), h.toFloat()); c.rotate(180f) }
        3 -> { c.translate(0f, h.toFloat()); c.rotate(270f) }
      }
      c.drawRect(0f, 0f, (if (side % 2 == 0) w else h).toFloat(), 2f * z, shadow)
      c.restore()
    }
  }

  // PkWordAt positions are in picture pixels. Measure the visible letters so accents and
  // fallback scripts fit the same slots as the pixel face.
  private fun drawWord(c: Canvas, at: Int, z: Int) {
    val id = captions.getShort(at).toInt()
    val x = captions.getShort(at + 2) * z
    val y = captions.getShort(at + 4) * z
    val width = captions.getShort(at + 6) * z
    val height = captions.get(at + 8) * z
    val align = captions.get(at + 9).toInt()
    val color = captions.get(at + 10).toInt() and 255
    val shade = captions.get(at + 11).toInt() and 255
    val n = captions.getInt(at + 12)
    val word = cache[id] ?: Caption(Pocket.word(id)).also { cache.put(id, it) }
    if (word.line.isEmpty() || word.number != n) {
      word.number = n
      word.line = practiceWord(word.english, n, shapes)
    }
    val line = word.line
    if (line.isEmpty()) return
    type.typeface = Fonts.pixel(height > 8 * z)
    L10n.letterForms(type, false)
    type.textSize = height * 1.24f
    type.getTextBounds(line, 0, line.length, ink)
    val sx = min(1f, width.toFloat() / maxOf(1, ink.width()))
    val sy = min(1f, height.toFloat() / maxOf(1, ink.height()))
    val start = when (align) { 1 -> ink.exactCenterX(); 2 -> ink.right.toFloat(); else -> ink.left.toFloat() }
    c.save()
    c.translate(x - start * sx, y + height / 2f - ink.exactCenterY() * sy)
    c.scale(sx, sy)
    if (shade < palette.size) { type.color = palette[shade]; c.drawText(line, 0f, z.toFloat(), type) }
    type.color = palette.getOrElse(color) { Color.BLACK }
    c.drawText(line, 0f, 0f, type)
    c.restore()
  }

  private val palette = intArrayOf(0xd6e2b0, 0xb7c88e, 0x90a66e, 0x637c50, 0x3b5239, 0x1a281f,
    0xf7f6dc, 0xdb483b, 0x8c2930, 0xef903c, 0xf8cf5a, 0x4b92c4, 0x2a4778, 0x92d8d0, 0xf1c097, 0x86563b, 0x5ca84b, 0xbe638c)
    .apply { for (i in indices) this[i] = this[i] or Color.BLACK }
}
