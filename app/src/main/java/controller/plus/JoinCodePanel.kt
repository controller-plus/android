package controller.plus

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private typealias Box = ScannerGeometry.Box

/**
 * Where ENTER CODE's parts go, in dp. A tall room stacks the screen, BACK and JOIN, then the code's
 * keyboard; a wide room (a phone or tablet held sideways) puts BACK and JOIN beside the screen, over
 * the keyboard. The shell is only as tall as its parts need, centred; when the room is short the
 * printed brand and margins go first, then the keys get a little shorter, then the screen. Tablets
 * (their shorter side 700 dp or more) see the whole panel 1.45 times larger, as on iPad.
 */
internal object JoinCodeLayout {
  /** BACK and JOIN. */
  const val KEY = 48f
  const val ROW_GAP = 6f
  data class Frames(val shell: Box, val screen: Box, val keyboard: Box, val back: Box, val join: Box, val wide: Boolean, val brand: Boolean, val zoom: Float)

  fun zoom(width: Float, height: Float) = if (min(width, height) >= 700f) 1.45f else 1f

  fun of(width: Float, height: Float, safeLeft: Float = 0f, safeTop: Float = 0f, safeRight: Float = 0f, safeBottom: Float = 0f, zoom: Float = zoom(width, height)): Frames {
    // Laid out at 1x in a room [zoom] times smaller, then scaled: every part grows together.
    val f = base(width / zoom, height / zoom, safeLeft / zoom, safeTop / zoom, safeRight / zoom, safeBottom / zoom)
    fun Box.up() = Box(left * zoom, top * zoom, right * zoom, bottom * zoom)
    return Frames(f.shell.up(), f.screen.up(), f.keyboard.up(), f.back.up(), f.join.up(), f.wide, f.brand, zoom)
  }

  fun keyboardHeight(row: Float) = row * 4 + ROW_GAP * 3

  private fun base(width: Float, height: Float, safeLeft: Float, safeTop: Float, safeRight: Float, safeBottom: Float): Frames {
    // A small phone's keyboard needs every dp of its width.
    val margin = if (width < 360f) 8f else 12f
    val left = max(margin, safeLeft); val right = width - max(margin, safeRight)
    val top = max(10f, safeTop); val bottom = max(top + 1f, height - max(10f, safeBottom))
    val areaW = max(1f, right - left); val areaH = bottom - top
    val wide = areaW >= 520f && areaW > areaH * 1.25f
    val w = min(areaW, if (wide) 860f else 560f)
    val x = left + (areaW - w) / 2
    return if (wide) wide(x, top, w, areaH) else tall(x, top, w, areaH)
  }

  /** Margins, the keyboard's row height and the screen's height for a room [room] tall. */
  private data class Fit(val padTop: Float, val gap: Float, val row: Float, val screen: Float, val padBottom: Float, val brand: Boolean)
  /** [gaps] gaps and [extra] fixed height (BACK and JOIN's row) besides the screen and the keyboard; the screen wants [want] or more. */
  private fun fit(room: Float, ideal: Float, want: Float, gaps: Int, extra: Float): Fit {
    for ((row, brand) in listOf(54f to true, 50f to true, 46f to true, 46f to false, 43f to false, 40f to false)) {
      val padTop = if (brand) 18f else 10f; val padBottom = if (brand) 30f else 10f; val gap = if (brand) 12f else 8f
      val screen = min(ideal, room - padTop - padBottom - gaps * gap - extra - keyboardHeight(row))
      if (screen >= min(ideal, want)) return Fit(padTop, gap, row, screen, padBottom, brand)
    }
    // Short of what the screen wants: 40 dp rows while the screen keeps a line over its cells.
    val left = room - 20f - gaps * 8f - extra - keyboardHeight(40f)
    if (left >= 84f) return Fit(10f, 8f, 40f, min(ideal, left), 10f, false)
    val row = 36f; val gap = 6f
    val screen = max(CodeScreenGeometry.MIN_HEIGHT, min(ideal, room - 16f - gaps * gap - extra - keyboardHeight(row)))
    return Fit(8f, gap, row, screen, 8f, false)
  }

  //  [ screen: message, six cells ]
  //  [ BACK ]            [ JOIN ]
  //  [ keyboard, four rows        ]
  private fun tall(x: Float, top: Float, w: Float, room: Float): Frames {
    val padX = if (w < 340f) 8f else if (w < 400f) 14f else 22f
    val innerW = w - padX * 2
    val ideal = CodeScreenGeometry.idealHeight(innerW)
    val f = fit(room, ideal, ideal, 2, KEY)
    val shellH = f.padTop + f.screen + f.gap + KEY + f.gap + keyboardHeight(f.row) + f.padBottom
    val y = top + max(0f, (room - shellH) / 2)
    val screen = Box(x + padX, y + f.padTop, x + w - padX, y + f.padTop + f.screen)
    val keysY = screen.bottom + f.gap; val keyW = (innerW - f.gap) / 2
    val keyboardY = keysY + KEY + f.gap
    return Frames(Box(x, y, x + w, y + shellH), screen, Box(screen.left, keyboardY, screen.right, keyboardY + keyboardHeight(f.row)),
      Box(screen.left, keysY, screen.left + keyW, keysY + KEY), Box(screen.right - keyW, keysY, screen.right, keysY + KEY), wide = false, brand = f.brand, zoom = 1f)
  }

  //  [ BACK ] [ screen: message | six cells ] [ JOIN ]
  //  [            keyboard, four rows             ]
  private fun wide(x: Float, top: Float, w: Float, room: Float): Frames {
    val padX = 18f; val gap = 12f
    val keyW = min(150f, max(80f, w * .15f))
    val screenW = w - padX * 2 - keyW * 2 - gap * 2
    val ideal = CodeScreenGeometry.idealHeight(screenW)
    val f = fit(room, ideal, min(ideal, 100f), 1, 0f)
    val shellH = f.padTop + f.screen + f.gap + keyboardHeight(f.row) + f.padBottom
    val y = top + max(0f, (room - shellH) / 2)
    val screen = Box(x + padX + keyW + gap, y + f.padTop, x + w - padX - keyW - gap, y + f.padTop + f.screen)
    val keyY = screen.top + (f.screen - KEY) / 2
    // Ten keys across at most 72 dp each: a keyboard, not a strip of slabs.
    val keyboardW = min(w - padX * 2, 10 * 72f + 9 * CodeKeys.GAP)
    val keyboardY = screen.bottom + f.gap
    return Frames(Box(x, y, x + w, y + shellH), screen, Box(x + (w - keyboardW) / 2, keyboardY, x + (w + keyboardW) / 2, keyboardY + keyboardHeight(f.row)),
      Box(x + padX, keyY, x + padX + keyW, keyY + KEY), Box(x + w - padX - keyW, keyY, x + w - padX, keyY + KEY), wide = true, brand = f.brand, zoom = 1f)
  }
}

/**
 * The code's keyboard: the controller's own keys, digits and capitals on one board, so a code never
 * needs a mode switch. 0, 1, I, L, O, S and Z are never in a code: their keys are there, dimmed, and
 * do nothing (a hardware keyboard's S types 5 and Z types 2).
 */
internal object CodeKeys {
  val ROWS = listOf("1234567890", "QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")
  const val GAP = 4f
  /** The delete key's width, in keys. */
  const val DELETE_UNITS = 1.5f
  /** Each key's box in a board [w] x [h] (any unit), in order of [ROWS], then the delete key. */
  fun boxes(w: Float, h: Float): List<Box> {
    val unit = (w - 9 * GAP) / 10
    val rowH = (h - 3 * JoinCodeLayout.ROW_GAP) / 4
    val out = mutableListOf<Box>()
    for ((r, row) in ROWS.withIndex()) {
      val units = row.length + if (r == ROWS.lastIndex) DELETE_UNITS else 0f
      val keys = row.length + if (r == ROWS.lastIndex) 1 else 0
      var x = (w - (units * unit + (keys - 1) * GAP)) / 2
      val y = r * (rowH + JoinCodeLayout.ROW_GAP)
      for (i in 0 until keys) {
        val kw = if (r == ROWS.lastIndex && i == keys - 1) unit * DELETE_UNITS else unit
        out.add(Box(x, y, x + kw, y + rowH)); x += kw + GAP
      }
    }
    return out
  }
}

internal class CodeKeyboard(context: Context, onType: (Char) -> Unit, onDelete: () -> Unit, onClear: () -> Unit) : FrameLayout(context) {
  private val d = resources.displayMetrics.density
  private val cream = Colors.hex("#f4edde")
  val keys: List<ControllerKey> = CodeKeys.ROWS.joinToString("").map { ch ->
    ControllerKey(context, ch.toString()).apply {
      // The regular pixel face: its 4, W and M stay clear at key size, where the bold's fill in.
      typeface = Fonts.keycap(false); maxLines = 1
      tag = "code-key-$ch"
      if (ch in JoinCode.DIMMED) {
        isEnabled = false; setTextColor(Colors.alpha(cream, .3f))
        contentDescription = when (ch) { 'S' -> tr("{0}, never in a code: type {1}", ch, 5); 'Z' -> tr("{0}, never in a code: type {1}", ch, 2); else -> tr("{0}, never in a code", ch) }
      } else setOnClickListener { onType(ch) }
    }
  } + ControllerKey(context, tr("DEL")).apply {
    tag = "code-key-delete"; contentDescription = tr("Delete"); maxLines = 1
    setOnClickListener { onDelete() }
    setOnLongClickListener { onClear(); true }
  }
  var zoom = 1f
    set(value) { field = value; size() }
  init { keys.forEach { focusLikeAController(it); addView(it) }; size() }
  private fun size() { keys.forEach { it.textSize = (if (it.text.length == 1) 16f else 10f) * zoom } }
  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val boxes = CodeKeys.boxes(width / (d * zoom), height / (d * zoom))
    for ((key, box) in keys.zip(boxes)) {
      val k = d * zoom
      val x = (box.left * k).roundToInt(); val y = (box.top * k).roundToInt()
      val w = max(1, (box.width() * k).roundToInt()); val h = max(1, (box.height() * k).roundToInt())
      key.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
      key.layout(x, y, x + w, y + h)
    }
  }
}

/**
 * A key that has the focus (a hardware keyboard, a D-pad or TalkBack moved it there) lights the way the
 * controller's keys do when chosen, instead of Android's grey focus square.
 */
internal fun focusLikeAController(key: ControllerKey) {
  key.defaultFocusHighlightEnabled = false
  key.setOnFocusChangeListener { v, focused -> v.isSelected = focused }
}

/** Inside ENTER CODE's screen, in dp: the glass in its bezel, a heading when there is room, the message, and the six cells. */
internal object CodeScreenGeometry {
  const val BEZEL = 7f
  /** The smallest screen that still shows readable cells (beside the message on a wide screen). */
  const val MIN_HEIGHT = 64f
  /** A cell is a little taller than wide, like the digits of a real LCD. */
  private const val ASPECT = .84f
  private const val TALLEST = 96f
  /** Two lines at 10 dp. */
  private const val SENTENCE = 30f
  data class Parts(val glass: Box, val heading: Box?, val message: Box, val cells: List<Box>)

  private fun gap(width: Float) = max(4f, min(10f, width / 6 * .14f))

  /** How tall a screen [w] wide would like to be: a heading, two lines of message, cells as large as the width allows. */
  fun idealHeight(w: Float): Float {
    val inner = w - BEZEL * 2 - 22f
    val cell = min(TALLEST, (inner - 5 * gap(inner)) / 6 / ASPECT)
    return BEZEL * 2 + 11f + 14f + 4f + 34f + 10f + cell + 11f
  }

  /** [sentence]: the message says where a code is ([Newcomer]) and needs two lines at a readable size. */
  fun of(w: Float, h: Float, sentence: Boolean = false): Parts {
    val glass = Box(BEZEL, BEZEL, w - BEZEL, h - BEZEL)
    // At its full height the screen has its ENTER CODE heading and roomy margins; shorter (a phone
    // held sideways), it gives that room to the cells.
    val roomy = h >= idealHeight(w) - 1f
    val pad = if (roomy) 11f else if (h < 90f) 5f else 7f
    val inner = Box(glass.left + pad, glass.top + pad, glass.right - pad, glass.bottom - pad)
    val over = over(glass, inner, roomy, sentence)
    if (roomy || sentence && over.message.height() >= SENTENCE) return over
    // Cramped: the message beside the cells instead, when that gives larger cells and it a fair column.
    val beside = beside(glass, inner)
    return if (beside.message.width() >= 100f && beside.cells[0].height() > over.cells[0].height() + 1f) beside else over
  }

  /** The message over the cells. */
  private fun over(glass: Box, inner: Box, roomy: Boolean, sentence: Boolean): Parts {
    val heading = if (roomy) Box(inner.left, inner.top, inner.right, inner.top + 14f) else null
    val messageTop = heading?.let { it.bottom + 4f } ?: inner.top
    // Two lines of message; cramped, one when the width holds the longest at 8 or 9 sp (34 em, measured),
    // but both for a sentence while the cells stay 40 dp tall.
    val cramped = if (inner.width() < 280f) min(34f, max(16f, (inner.bottom - messageTop) * .36f))
      else if (sentence && inner.height() >= SENTENCE + 5f + 40f) SENTENCE else 20f
    val message = Box(inner.left, messageTop, inner.right, messageTop + if (roomy) 34f else cramped)
    val cellsTop = message.bottom + if (roomy) 10f else 5f
    val room = max(20f, inner.bottom - cellsTop)
    val gap = gap(inner.width())
    val widest = (inner.width() - 5 * gap) / 6
    val cellH = min(TALLEST, min(room, widest / ASPECT))
    // Short screens let the cells grow wider instead.
    val cellW = min(widest, max(cellH * ASPECT, min(cellH * 1.15f, widest)))
    val left = inner.centerX() - (cellW * 6 + gap * 5) / 2
    val y = cellsTop + (room - cellH) / 2
    return Parts(glass, heading, message, (0 until JoinCode.LENGTH).map { i -> val l = left + i * (cellW + gap); Box(l, y, l + cellW, y + cellH) })
  }

  /** A short, wide screen: the message on the left, the cells beside it at the glass's full height. */
  private fun beside(glass: Box, inner: Box): Parts {
    val tallest = min(TALLEST, inner.height())
    val wanted = tallest * ASPECT * 6 + gap(tallest * ASPECT * 6) * 5
    val messageW = max(inner.width() * .3f, inner.width() - wanted - 12f)
    val message = Box(inner.left, inner.top, inner.left + messageW, inner.bottom)
    val region = Box(message.right + 12f, inner.top, inner.right, inner.bottom)
    val gap = gap(region.width())
    val widest = (region.width() - 5 * gap) / 6
    val cellH = min(tallest, widest / ASPECT)
    val cellW = min(widest, max(cellH * ASPECT, min(cellH * 1.15f, widest)))
    val left = region.centerX() - (cellW * 6 + gap * 5) / 2
    val y = region.top + (region.height() - cellH) / 2
    return Parts(glass, null, message, (0 until JoinCode.LENGTH).map { i -> val l = left + i * (cellW + gap); Box(l, y, l + cellW, y + cellH) })
  }
}

/**
 * ENTER CODE's LCD: the message, then the code's six cells on the same olive glass. The next cell's
 * bar blinks while a code is being typed; a found code lights its cells. [zoom] draws it larger (tablets).
 */
internal class CodeScreen(context: Context) : View(context) {
  private val d = resources.displayMetrics.density
  private val ink = Colors.hex("#263721")
  private val glassTop = Colors.hex("#bac7a1"); private val glassBottom = Colors.hex("#a4b587")
  var zoom = 1f
    set(value) { if (field != value) { field = value; fitted = null; invalidate() } }
  var code = ""
    set(value) { if (field != value) { field = value; blinkOn = true; invalidate(); describe() } }
  var message = JoinCode.Message.PROMPT
    set(value) { if (field != value) { field = value; fitted = null; invalidate(); describe() } }
  /** The messages are whole sentences: they get two lines ([CodeScreenGeometry.of]). */
  var sentence = false
    set(value) { if (field != value) { field = value; fitted = null; invalidate() } }
  /** A code is being typed: the next cell's bar blinks. */
  var typing = false
    set(value) { if (field != value) { field = value; blinkOn = true; invalidate() } }
  /** The code was found: its cells light up. */
  var lit = false
    set(value) { if (field != value) { field = value; invalidate() } }
  private var blinkOn = true
  private val blinker = object : Runnable {
    override fun run() { blinkOn = !blinkOn; if (typing && code.length < JoinCode.LENGTH) invalidate(); postDelayed(this, 530) }
  }
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
  /** The message's paint. Only the fitting below changes it: its cached layout draws with it. */
  private val words = TextPaint(Paint.ANTI_ALIAS_FLAG)
  private val heading = Paint(Paint.ANTI_ALIAS_FLAG)
  private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
  private var fitted: StaticLayout? = null
  private var fittedWidth = 0f; private var fittedHeight = 0f
  private val bounds = Rect()

  init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES; describe() }
  override fun onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(blinker); postDelayed(blinker, 530) }
  override fun onDetachedFromWindow() { removeCallbacks(blinker); super.onDetachedFromWindow() }
  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); fitted = null }

  private fun describe() {
    val typed = if (code.isEmpty()) tr("nothing typed yet") else tr("{0}, {1} of {2}", code.toList().joinToString(" "), code.length, JoinCode.LENGTH)
    contentDescription = tr("{0}. Code: {1}.", message, typed)
  }

  /** A refused attempt: the glass gives a short shake. */
  fun shake() {
    if (!ValueAnimator.areAnimatorsEnabled()) return
    ObjectAnimator.ofFloat(this, TRANSLATION_X, 0f, -9 * d, 8 * d, -6 * d, 4 * d, -2 * d, 0f).setDuration(340).start()
  }

  /** The message as large as fits its box in at most three lines (pixel type, the LCD's own). */
  private fun message(box: Box, wide: Boolean): StaticLayout {
    fitted?.let { if (fittedWidth == box.width() && fittedHeight == box.height()) return it }
    words.typeface = Fonts.pixel(false); words.color = ink
    var size = if (wide) 13f else 11f
    var lines: StaticLayout
    while (true) {
      words.textSize = size
      lines = StaticLayout.Builder.obtain(message, 0, message.length, words, max(1, box.width().roundToInt()))
        .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(size * .3f, 1f).setIncludePad(false).setTextDirection(L10n.lineDirection).build()
      if (size <= 6.5f || lines.lineCount <= 3 && lines.height <= box.height()) break
      size -= .5f
    }
    fitted = lines; fittedWidth = box.width(); fittedHeight = box.height()
    return lines
  }

  override fun onDraw(c: Canvas) {
    // Drawn in dp at 1x and scaled by [zoom]: a tablet's screen is the phone's, larger.
    val k = d * zoom
    val w = width / k; val h = height / k
    if (w <= 1f || h <= 1f) return
    val parts = CodeScreenGeometry.of(w, h, sentence)
    c.save(); c.scale(k, k)
    // Bezel and glass, as on every LCD of the controller.
    paint.shader = null; paint.color = Colors.hex("#45434b")
    c.drawRoundRect(0f, 0f, w, h, 13f, 13f, paint)
    val g = parts.glass.rectF()
    paint.shader = LinearGradient(g.left, g.top, g.right, g.bottom, glassTop, glassBottom, Shader.TileMode.CLAMP)
    c.drawRoundRect(g, 6f, 6f, paint); paint.shader = null
    parts.heading?.let { box ->
      heading.typeface = Fonts.pixel(true); heading.textSize = 9f; heading.color = ink
      c.drawText(L10n.line(tr("ENTER CODE")), box.left, box.bottom - 3f, heading)
    }
    val text = message(parts.message, w >= 520f)
    // Beside the cells the message sits in the middle of its column; over them, at its top.
    val beside = parts.message.bottom > parts.cells[0].top
    val dy = if (beside) max(0f, (parts.message.height() - text.height) / 2) else 0f
    c.save(); c.translate(parts.message.left, parts.message.top + dy); text.draw(c); c.restore()
    // The six cells: a faint well each, a bar under it, the character on it.
    // The regular pixel face, like the keys: the bold's 4 and W fill in, its 2 and Z look alike.
    glyph.typeface = Fonts.keycap(false)
    for ((i, box) in parts.cells.withIndex()) {
      val r = box.rectF()
      val next = i == code.length && typing && !lit
      paint.color = if (lit) Colors.alpha(ink, .9f) else Colors.alpha(ink, .075f)
      c.drawRoundRect(r, 5f, 5f, paint)
      val bar = max(2f, r.height() * .045f); val inset = r.width() * .17f; val barY = r.bottom - r.height() * .13f
      paint.color = when { lit -> Colors.alpha(glassTop, .55f); next -> if (blinkOn) ink else Colors.alpha(ink, .16f); else -> Colors.alpha(ink, .24f) }
      c.drawRoundRect(r.left + inset, barY - bar, r.right - inset, barY, bar / 2, bar / 2, paint)
      if (i < code.length) {
        glyph.textSize = r.height() * .6f
        glyph.color = if (lit) glassTop else ink
        glyph.getTextBounds("H", 0, 1, bounds)
        val middle = (r.top + barY - bar) / 2
        c.drawText(code, i, i + 1, r.centerX(), middle + bounds.height() / 2f, glyph)
      }
    }
    // Scan lines, a soft gloss and the shadow under the bezel's lip, over everything on the glass.
    c.save(); c.clipRect(g)
    paint.color = Colors.alpha(ink, .055f)
    var y = g.top; while (y < g.bottom) { c.drawRect(g.left, y, g.right, y + .5f, paint); y += 3f }
    paint.shader = LinearGradient(g.left, g.top, g.right, g.bottom, intArrayOf(Colors.alpha(Color.WHITE, .08f), Color.TRANSPARENT, Colors.alpha(Color.WHITE, .035f)), null, Shader.TileMode.CLAMP)
    c.drawRect(g, paint); paint.shader = null
    paint.color = Colors.alpha(Color.BLACK, .12f); c.drawRect(g.left, g.top, g.right, g.top + 2f, paint)
    c.restore()
    c.restore()
  }
}

/** The moulded plastic behind ENTER CODE's screen and keys, with the brand pressed into it. */
internal class CodeShell(context: Context) : View(context) {
  private var shell = RectF()
  private var brand = true
  private var zoom = 1f
  init { setLayerType(LAYER_TYPE_SOFTWARE, null) }
  fun set(frame: Box, brand: Boolean, zoom: Float) {
    val next = frame.rectF()
    if (next == shell && brand == this.brand && zoom == this.zoom) return
    shell = next; this.brand = brand; this.zoom = zoom; invalidate()
  }
  override fun onDraw(c: Canvas) {
    if (shell.isEmpty) return
    val d = resources.displayMetrics.density
    val pen = Pen(Matrix().apply { setScale(d, d) }, d)
    val path = Kit.rect(shell, min(36f * zoom, shell.height() / 2))
    Kit.body(c, pen, path, PadTheme.classic)
    pen.stroke(c, path, Colors.alpha(Color.WHITE, .48f), 1.3f)
    if (brand) Kit.deboss(c, pen, Pen.glyphs("CONTROLLER+", Fonts.keycap(false), 8f * zoom, shell.centerX(), shell.bottom - 14 * zoom), Colors.hex("#716b70"), true)
  }
}

/** Lays ENTER CODE out on the screen it has, again whenever that changes (turning, split screen). */
internal class JoinCodeConsole(context: Context, private val shell: CodeShell, val screen: CodeScreen, val keyboard: CodeKeyboard, val back: ControllerKey, val join: ControllerKey) : FrameLayout(context) {
  private val d = resources.displayMetrics.density
  var frames: JoinCodeLayout.Frames? = null; private set
  init { setBackgroundColor(Color.BLACK); addView(shell); addView(screen); addView(keyboard); addView(back); addView(join) }
  override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets { requestLayout(); return super.onApplyWindowInsets(insets) }
  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val safe = if (Build.VERSION.SDK_INT >= 30) rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()) else null
    val f = JoinCodeLayout.of(width / d, height / d, (safe?.left ?: 0) / d, (safe?.top ?: 0) / d, (safe?.right ?: 0) / d, (safe?.bottom ?: 0) / d)
    frames = f
    put(shell, Box(0f, 0f, width / d, height / d)); shell.set(f.shell, f.brand, f.zoom)
    screen.zoom = f.zoom; keyboard.zoom = f.zoom
    for (key in listOf(back, join)) key.textSize = 12f * f.zoom
    put(screen, f.screen); put(keyboard, f.keyboard)
    put(back, f.back); put(join, f.join)
  }
  private fun put(v: View, box: Box) {
    val a = (box.left * d).roundToInt(); val b = (box.top * d).roundToInt()
    val w = max(1, (box.width() * d).roundToInt()); val h = max(1, (box.height() * d).roundToInt())
    v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    v.layout(a, b, a + w, b + h)
  }
}

/**
 * ENTER CODE: the person types the six characters their computer shows under its QR. The cells sit
 * on the controller's LCD and the controller's own keyboard types them: digits and capitals on one
 * board, 0, 1, I, L, O, S and Z dimmed. A hardware keyboard types too (its S as 5, its Z as 2). JOIN asks controller.plus for the
 * computer's join link and hands it to [onJoin] exactly as found, which treats it as a scanned QR
 * code with that link. BACK (or the system's Back) closes it, even while it says JOINING, and calls [onBack].
 */
class JoinCodePanel(activity: Activity, private val onBack: () -> Unit = {}, private val onJoin: (String) -> Unit) :
  Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen) {
  companion object {
    /** JOIN's moulded colour (a deep magenta, as on iPhone). */
    const val JOIN_COLOR = "#a2416a"
    /** How long the lit cells and JOINING show before the panel closes and the join starts. */
    const val JOIN_DELAY_MS = 450L
  }
  private val main = Handler(Looper.getMainLooper())
  private val haptics = Haptics.get(activity)
  internal val entry = JoinCodeEntry(
    lookup = { code, done -> JoinCodeLookup().ask(code, done) },
    // The same parsing a scanned QR code gets before the app uses it.
    accepts = { link -> runCatching { Pairing.parse(link) }.isSuccess },
    track = { name, props -> Analytics.track(name, props) },
  )
  // Focusable and first: a hardware keyboard's first key puts the focus on the screen it types into,
  // not on a key of the board.
  internal val screen = CodeScreen(activity).apply { tag = "join-code-screen"; isFocusable = true; defaultFocusHighlightEnabled = false }
  internal val keyboard = CodeKeyboard(activity, { type(it.toString()) }, { delete() }, { entry.edit("") })
  internal val back = ControllerKey(activity, tr("BACK")).apply { tag = "join-code-back"; contentDescription = tr("Back"); typeface = Fonts.pixel(true) }
  internal val join = ControllerKey(activity, tr("JOIN"), Colors.hex(JOIN_COLOR)).apply { tag = "join-code-join"; contentDescription = tr("Join"); typeface = Fonts.pixel(true) }
  internal val console = JoinCodeConsole(activity, CodeShell(activity), screen, keyboard, back, join).also { focusLikeAController(back); focusLikeAController(join) }
  private var found: String? = null
  private var joined = false
  private val joinNow = Runnable {
    val link = found ?: return@Runnable
    joined = true
    dismiss()
    onJoin(link)
  }

  override fun onCreate(state: Bundle?) {
    super.onCreate(state)
    back.setOnClickListener { dismiss() }
    join.setOnClickListener { submit() }
    entry.onChange = { refresh() }
    entry.onFailed = {
      haptics.play(Haptics.Kind.WARNING)
      screen.shake()
      @Suppress("DEPRECATION") screen.announceForAccessibility(entry.shownMessage)
    }
    entry.onFound = { link ->
      found = link
      haptics.play(Haptics.Kind.SUCCESS)
      @Suppress("DEPRECATION") screen.announceForAccessibility(entry.shownMessage)
      main.postDelayed(joinNow, JOIN_DELAY_MS)
    }
    setContentView(console)
    window?.apply {
      setBackgroundDrawableResource(android.R.color.black); setWindowAnimations(0); setLayout(-1, -1)
      // The controller's own keyboard types the code: the phone's never opens.
      setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
      decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
    setOnDismissListener {
      // BACK while JOINING cancels the join.
      main.removeCallbacks(joinNow)
      entry.close()
      if (!joined) onBack()
    }
    refresh()
  }

  /** Closed by a link opened from another app: that joins, so it is not a BACK. */
  fun leave() { joined = true; dismiss() }

  /** A hardware keyboard types letters and digits too; Delete removes the last one, Enter is JOIN. */
  override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
    when (keyCode) {
      KeyEvent.KEYCODE_DEL -> { delete(); return true }
      KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (currentFocus == null || currentFocus === join || currentFocus === screen) { submit(); return true } }
    }
    val ch = event.unicodeChar
    if (ch != 0 && Character.isLetterOrDigit(ch)) { type(String(Character.toChars(ch))); return true }
    return super.onKeyDown(keyCode, event)
  }

  private fun type(text: String) = entry.edit(entry.code + text)
  private fun delete() = entry.edit(entry.code.dropLast(1))

  private fun refresh() {
    screen.code = entry.code
    screen.sentence = Newcomer.here
    screen.message = entry.shownMessage
    screen.lit = entry.phase == JoinCodeEntry.Phase.FOUND
    screen.typing = entry.accepting
    join.isEnabled = entry.canJoin
    // JOIN lights when six are in: its moulded colour and a bright label; dim until then.
    join.setTextColor(if (join.isEnabled) Color.WHITE else Colors.alpha(Colors.hex("#f4edde"), .55f))
  }

  /** JOIN. With fewer than six characters the cells shake. */
  private fun submit() {
    if (entry.submit()) return
    if (entry.accepting) { haptics.play(Haptics.Kind.WARNING); screen.shake() }
  }
}
