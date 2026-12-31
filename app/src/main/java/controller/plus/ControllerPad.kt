package controller.plus

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// The thumb uses the whole well, independently of the painted cap travel.
// Match the radial response of the iOS and browser controllers.
internal fun touchStickVector(dx: Float, dy: Float, radius: Float): FloatArray {
  val length = hypot(dx, dy)
  if (!radius.isFinite() || radius <= 0f || !length.isFinite() || length <= radius * .04f) return floatArrayOf(0f, 0f)
  val t = min(1f, (length / radius - .04f) / .92f)
  val gain = t * (.8f + .2f * t) / length
  return floatArrayOf(dx * gain, dy * gain)
}

/**
 * The controller, drawn natively: body, D-pad, face buttons, shoulders, sticks, Select, Start, a
 * MENU key and an LCD built into the body. Pro finishes add animated effects. A port of the iOS
 * ControllerPad: the same geometry, finishes, feel and touch rules.
 */
class ControllerPad(context: Context) : FrameLayout(context) {
  private companion object { const val FLAP_TRAVEL = 3f }
  var ignoreSafeInsets = false
  var compact: CompactPad? = null
    set(value) { if (field != value) { val renamed = field != null && field?.controls == value?.controls; field = value; rebuild(renamed) } }
  /** A built controller (GamepadParts): the parts the game or the player chose, on the grip or the
   *  compact handheld. Its buttons fill the ordinary input where they have a gamepad button to
   *  send; [onParts] reports the held ones that have none. */
  data class PartsChoice(val parts: GamepadParts.Parts, val compact: Boolean = false, val start: Boolean = false) {
    /** The choice without its names and colours. One that has some keeps an empty list of them: a
     *  built-in combination is drawn from parts only then. */
    val controls get() = copy(parts = if (parts.names == null && parts.colors == null) parts.plain else parts.plain.copy(names = emptyMap()))
  }
  var parts: PartsChoice? = null
    set(value) { if (field != value) { val renamed = field != null && field?.controls == value?.controls; field = value; rebuild(renamed) } }
  /** The part buttons held now that have no gamepad button of their own, in control order: called
   *  every time that list changes (an empty list when they are all let go). */
  var onParts: (List<String>) -> Unit = {}
  /** Those buttons, held now. */
  var heldParts: List<String> = emptyList(); private set
  var captions: Map<String, String> = emptyMap()
    set(value) { if (field != value) { field = value; clearSprites(); invalidate(); sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) } }
  var completeControls = false
    set(value) { if (field != value) { field = value; reset(); rebuild() } }
  internal var onFacesChanged: (() -> Unit)? = null
  /** How the face buttons are marked: A at the bottom, B at the bottom, or the four shapes. */
  var labelSet = FaceLabelSet.CLASSIC
    set(value) {
      if (field != value) {
        field = value
        clearSprites()
        invalidate()
        // Accessibility names follow the printed letters or shapes (a game can switch them).
        sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        // The home's footer draws the key that plays, which can change with the marking.
        screen.keysChanged()
        onFacesChanged?.invoke()
      }
      mirror?.labelSet = value
    }
  /** For callers that only tell A at the bottom from B at the bottom. Shapes count as A at the
   *  bottom: the bottom button confirms in menus. */
  var standardLabels: Boolean
    get() = labelSet.confirmsAtBottom
    set(value) { labelSet = if (value) FaceLabelSet.STANDARD else FaceLabelSet.CLASSIC }
  /** Pixel checks compare a face button with and without its letter or shape. */
  internal var legendsHidden = false
    set(value) { if (field != value) { field = value; clearSprites(); invalidate() } }
  var faceLabels: List<String>? = null
    set(value) {
      if (field != value) {
        field = value
        clearSprites(); invalidate()
        sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
      }
      mirror?.faceLabels = value
    }
  var instruments = GamepadInstruments.NONE
    set(value) { field = value; screen.gameLines = value.lcd; mirror?.instruments = value }
  /** The big buttons a game has on the Wheel and the Flight stick. The gamepad itself has none. */
  var cockpit: Cockpit? = null
    set(value) { field = value; mirror?.cockpit = value }
  /** The game's colour for this phone's player ([BodyGlow.player]): the edge around the controller glows in it. Null leaves the finish's own grey. */
  var playerColor: Int? = null
    set(value) { if (field != value) { field = value; glow.player = value; invalidate() }; mirror?.playerColor = value }
  var twoButtons = false
    set(value) { if (field != value) { field = value; reset(); rebuild() } }
  var analog = false
    set(value) { if (field != value) { field = value; reset(); rebuild() } }
  /** While a menu is open the controller becomes a wide handheld with a big screen. */
  var console = false
    set(value) { if (field != value) { field = value; reset(); rebuild() } }
  internal var practiceSticks: Boolean? = null
    set(value) { if (field != value) { field = value; reset(); rebuild() } }
  private var shownGameMenu: GameMenu? = null
  /**
   * The list a game has open ([GameMenu]). While there is one the pad is the menu's hardware with that
   * list on its glass; MENU stays the phone's own, and the app's menu covers the list and gives it
   * back. The game moves its own cursor, so the keys only say what is held.
   */
  var gameMenu: GameMenu?
    get() = shownGameMenu
    set(value) {
      if (shownGameMenu == value) return
      val turns = (shownGameMenu == null) != (value == null)
      shownGameMenu = value
      screen.gameMenu = value?.let { LCDMenu.of(it, ::rowPicked) }
      if (turns && !console) { reset(); rebuild() }
    }
  /** A finger picked this row of the game's list. */
  var onGameRow: (Int) -> Unit = {}
  private fun rowPicked(row: Int) {
    // The list as it stands on the glass, so a view that puts the cursor back counts as a change.
    shownGameMenu = shownGameMenu?.copy(at = row)
    onGameRow(row)
  }
  /** The menu's hardware is on the screen, for the app's menu or for a game's list. */
  private val menuPad get() = layout.kind == PadLayout.Kind.CONSOLE
  /** Re-reads the trigger placement setting. */
  fun refreshLayout() { reset(); rebuild() }
  var look = ControllerLook.matched("classic")
    set(value) {
      if (field == value) return
      val wasShiny = shiny
      field = value
      theme = value.theme
      screen.style = LCDScreen.Style(theme.lcdBack, theme.lcdInk, theme.lcdGlow)
      clearSprites()
      invalidate()
      mirror?.theme = theme
      onFacesChanged?.invoke()
      if (wasShiny != shiny) onShinyChange?.invoke()
    }
  var skinName: String
    get()=look.finish
    set(value) {look=ControllerLook.matched(value)}
  /** Pro effects on or off (and always off when the system removes animations). */
  var animation = true
    set(value) { if (field != value) { field = value; clearSprites(); invalidate(); onShinyChange?.invoke() }; mirror?.effects = value }
  /** Before a game is joined the face buttons light up in turn, like an arcade attract loop. */
  var attract = false
    set(value) { if (field != value) { field = value; attractStart = now(); invalidate() }; mirror?.attract = value }
  var selectCloses = false
    set(value) {
      if (field != value) { field = value; clearSprites(); invalidate(); sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) }
      mirror?.selectCloses = value
    }
  var selectDisconnects = false
    set(value) {
      if (field != value) { field = value; clearSprites(); invalidate(); sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) }
      compactLeave.visibility=if(value && layout.kind==PadLayout.Kind.COMPACT && !console)VISIBLE else INVISIBLE
      mirror?.selectDisconnects = value
    }
  /** Before a game is joined SELECT is the SCAN QR key (lit lime, the only light breathing on the
   *  controller) and START reads ENTER CODE (Kaan, 18 Dec 2026). */
  var scansOnSelect = false
    set(value) {
      if (field != value) { field = value; invalidate(); sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) }
      mirror?.scansOnSelect = value
    }
  /** Where SCAN QR sits, seen from the LCD, for the arrow the home's words point with. */
  val scanToward: LCDPrompt.Toward
    get() {
      if (!layout.hasSelect || layout.kind == PadLayout.Kind.CONSOLE || screen.width <= 0) return LCDPrompt.Toward.None
      val key = floatArrayOf(layout.select.x, layout.select.y).also { mapping.mapPoints(it) }
      return if (key[1] > screen.bottom) LCDPrompt.Toward.Down(((key[0] - screen.left) / screen.width).coerceIn(0.1f, 0.9f))
        else if (key[0] < screen.left) LCDPrompt.Toward.Left else LCDPrompt.Toward.None
    }
  /** The ring round SCAN QR breathes before a game, where the face buttons used to light in turn. */
  private val scanRingShown get() = scansOnSelect && layout.hasSelect && layout.kind != PadLayout.Kind.CONSOLE && !selectCloses && !selectDisconnects
  var onInput: (Controls) -> Unit = {}
  /** The MENU key on the body. */
  var onMenu: () -> Unit = {}
  var onPractice: () -> Unit = {}
  var offersPractice = false
    set(value) {
      if (value != field) { field = value; invalidate(); sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) }
      mirror?.offersPractice = value
    }
  private val showsCartridge get() = offersPractice && !menuPad && !selectCloses
  /** SELECT while it says DISCONNECT ([selectDisconnects]): a key of the phone's own, which no game's button is. */
  var onDisconnect: () -> Unit = {}
  var onPro: () -> Unit = {}
  /** The settings' WEBSITE / APP and SHARE keys: where to get the desktop app. */
  var onLanguage: () -> Unit = {}
  var onWebsite: () -> Unit = {}
  var onShare: () -> Unit = {}
  /** The menu console's printed contact address: a plain email to it. */
  var onContact: () -> Unit = {}
  var proActive = false
    set(value) { if (field != value) { field = value; clearSprites(); invalidate() } }
  var pixelFX = PixelFX.OFF
    set(value) { if (field != value) { field = value; pixelBursts.clear(); invalidate() }; mirror?.pixelFX = value }
  private val pixelBursts = PixelBursts()
  private var languageDown = false
  private var proDown = false
  private var websiteDown = false
  private var shareDown = false
  var player = tr("PLAYER")
    set(value) { field = value; screen.player = value; mirror?.screen?.player = value }
  /** [player] is a name (a game's label for this player): capitals by the name rule. */
  var playerIsName = false
    set(value) { field = value; screen.playerIsName = value; mirror?.screen?.playerIsName = value }
  var connectionText = tr("Not connected") + " · —"
    set(value) { field = value; screen.connection = value; mirror?.screen?.connection = value }
  var hint = tr("READY")
    set(value) { field = value; screen.hint = value; mirror?.screen?.hint = value }
  /** The hint came from the computer or game (its own words, English capitals). */
  var hintFromGame = false
    set(value) { field = value; screen.hintFromGame = value; mirror?.screen?.hintFromGame = value }
  enum class Light { OFF, CONNECTED, BUSY, SLOW, LOST;
    val color get() = ConnectionIndicator.Light.valueOf(name).color
    val meaning get() = ConnectionIndicator.Light.valueOf(name).meaning
  }
  fun showConnection(value: ConnectionIndicator) {
    light = Light.valueOf(value.light.name)
    signalDots = value.dots
  }
  var signalDots = 0
    set(value) { if (field != value) { field = value; invalidate() }; mirror?.signalDots = value }
  /** The connection light beside the screen. */
  var light = Light.OFF
    set(value) { if (field != value) { field = value; invalidate() }; screen.linkMeaning = ConnectionIndicator.Light.valueOf(value.name).shown; mirror?.light = value }
  /** Mobile data colours the bezel dots orange. */
  var cellular = false
    set(value) { field = value; screen.cellular = value; invalidate(); mirror?.cellular = value }
  /**
   * The wheel or flight surface showing instead of the pad: it gets the same status, finish and
   * effects, so every mode shows one controller's state.
   */
  var mirror: DrawnSurface? = null
    set(value) {
      field = value
      value?.let { m ->
        m.theme = theme
        m.effects = animation
        m.pixelFX = pixelFX
        m.labelSet = labelSet
        m.faceLabels = faceLabels
        m.cockpit = cockpit
        m.instruments = instruments
        m.playerColor = playerColor
        m.selectCloses = selectCloses
        m.selectDisconnects = selectDisconnects
        m.scansOnSelect = scansOnSelect
        m.offersPractice = offersPractice
        m.attract = attract
        m.light = light
        m.signalDots = signalDots
        m.cellular = cellular
        m.screen.player = player
        m.screen.playerIsName = playerIsName
        m.screen.connection = connectionText
        m.screen.hint = hint
        m.screen.hintFromGame = hintFromGame
        m.screen.cellular = cellular
      }
    }

  /** The LCD built into the body. */
  val screen = LCDScreen(context)
  /** Compact gamepads have no SELECT. Their centre gap holds a leave key when needed. */
  private val compactLeave=ControllerKey(context,tr("DISCONNECT")).apply {
    visibility=INVISIBLE;textSize=8f;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
  }
  var theme = PadTheme.classic; private set
  /** The phone's tilt for a shiny look (LookTilt.kt): the metal's light, the sheen and gold keys follow it. */
  var shine = LookLight.REST; private set
  /** The look's light follows the phone's tilt. */
  val shiny get() = LookTilt.reacts(theme)
  /** Called when the look or the effects switch changes whether the light follows the tilt. */
  var onShinyChange: (() -> Unit)? = null
  fun setShine(next: LookLight) {
    if (next == shine) return
    shine = next
    // Gold keys are drawn with their glint: their sprites go, and are drawn again with the new light.
    if (theme.keyMetal != null) sprites.keys.removeAll { it.startsWith("dpad:") || it.startsWith("face:") }
    invalidate()
  }
  var layout = PadLayout.make(complete = false, twoButtons = false, analog = false); private set

  private val haptics = Haptics.get(context)
  private val density = resources.displayMetrics.density
  private var scale = 1f
  private val mapping = Matrix()
  private val inverse = Matrix()
  private var fit = ScreenFit()
  private var mappedFor: ScreenFit? = null

  private class Sprite(val bitmap: Bitmap, val left: Float, val top: Float)
  private val sprites = HashMap<String, Sprite>()
  private val blit = Paint(Paint.FILTER_BITMAP_FLAG)
  private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)

  private var pressed = Controls()
  private var menuDown = false
  private val stickValues = arrayOf(floatArrayOf(0f, 0f), floatArrayOf(0f, 0f))
  private var dpadDirections = setOf<Int>()

  private sealed class Target {
    data class Button(val index: Int) : Target()
    object Dpad : Target()
    data class Stick(val index: Int) : Target()
    object Language : Target()
    object Menu : Target()
    object Practice : Target()
    /** SELECT, or the key in a compact gamepad's gap, while it says DISCONNECT. */
    object Leave : Target()
    object Pro : Target()
    object Website : Target()
    object Share : Target()
    object Contact : Target()
    object Screen : Target()
    /** A part's button or D-pad, by the control's id. */
    data class PartButton(val id: String) : Target()
    data class PartDpad(val id: String) : Target()
  }
  private class Touch(var target: Target, var x: Float, var y: Float, val began: Long, var vertical: Boolean = false, var landing: P? = null, var slop: Float = 0f, var held: Boolean = false, var sector: Int? = null, var origin: P? = null, var triggerY: Float? = null, var away: Boolean = false, var tick: Boolean = false)
  private val feel = MotionSettings(context)
  private val touches = HashMap<Int, Touch>()
  private val lastTap = mutableMapOf<Int,Long>()
  private val pulses = HashMap<Int, Long>()

  private class Burst(val x: Float, val y: Float, val color: Int, val radius: Float, val start: Long, val long: Boolean, val sparks: List<FloatArray>)
  private val bursts = mutableListOf<Burst>()
  private var attractStart = 0L
  private var outline: Path? = null
  private var outlineMeasure: PathMeasure? = null

  init {
    setBackgroundColor(Color.BLACK)
    setWillNotDraw(false)
    clipChildren = false
    addView(screen)
    screen.scanKeyDirection = { scanToward }
    screen.homeKey = { playKey }
    addView(compactLeave)
    // The provider exposes the LCD as one virtual readout, alongside the controls.
    screen.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    contentDescription = tr("Controller+ gamepad")
    haptics.view = this
    setOnApplyWindowInsetsListener { _, insets -> requestLayout(); insets }
    rebuild()
  }

  /** Fixed animation time for debug captures; ignored in release builds. */
  internal var captureTime: Long? = null
  private fun now() = if(BuildConfig.DEBUG) captureTime ?: SystemClock.uptimeMillis() else SystemClock.uptimeMillis()

  // Building

  /** Other names or colours on the same controls are printed in place, so a stick or a button the
   *  player holds stays held. Other controls are another pad, and everything is let go. */
  private fun rebuild(renamed: Boolean) {
    if (!renamed) reset()
    rebuild()
    if (renamed) sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
  }

  private fun rebuild() {
    layout = makeLayout()
    screen.style = LCDScreen.Style(theme.lcdBack, theme.lcdInk, theme.lcdGlow)
    clearSprites()
    mappedFor = null
    requestLayout()
    invalidate()
  }

  private fun makeLayout() = when {
    console -> PadLayout.console(fit)
    gameMenu != null -> PadLayout.console(fit, game = true)
    else -> practiceSticks?.let { practicePad(fit, it, FaceButtonLabels.acceptIndex(labelSet) == 1) }
      ?: ownLayout()
  }
  /** The gamepad's own layout, also while the menu's hardware is on the screen. */
  private fun ownLayout() = parts?.let { partsLayout(it) }
      ?: if (compact != null) PadLayout.compact(compact!!, fit)
      else PadLayout.make(completeControls, twoButtons && !completeControls, analog && !completeControls, PadLayout.Triggers.saved(context), fit)

  /** A built controller on this screen. A built-in combination keeps its own layout: on its own
   *  path when nothing on it is renamed or recoloured, else with the same numbers, as parts. */
  private fun partsLayout(choice: PartsChoice): PadLayout {
    val triggers = PadLayout.Triggers.saved(context); val p = choice.parts
    val named = if (choice.compact) null else GamepadParts.namedLayout(p)
    if (named != null) {
      val built = PadLayout.make(named == "full", named == "two", named == "stick", triggers, fit)
      if (p.names == null && p.colors == null) return built
      return PadLayout.parts(GamepadParts.fromBuiltIn(built.builtInParts(), p, built.partsScreen(density)), fit)
    }
    return PadLayout.parts(GamepadParts.layout(p, fit.partsScreen(choice.compact, density), triggers.id, if (choice.compact) "compact" else "grip", choice.start), fit)
  }

  private fun clearSprites() {
    sprites.values.forEach { it.bitmap.recycle() }
    sprites.clear()
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    haptics.view = this
  }

  override fun onDetachedFromWindow() {
    if (haptics.view === this) haptics.view = null
    later.cancel()
    touches.clear(); pulses.clear(); partPulses.clear()
    clearSprites()
    glow.clear()
    pixelBursts.clear()
    super.onDetachedFromWindow()
  }

  override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
    // A gamepad keeps a real pad's proportions on a tablet; the menu's handheld fills the screen.
    val minAspect = if (console || gameMenu != null) 0f else ScreenFit.PAD_MIN_ASPECT
    val next = if(ignoreSafeInsets)ScreenFit.fitting(width.toFloat(),height.toFloat(),450f,minAspect=minAspect) else ScreenFit.fitting(this, 450f, minAspect = minAspect)
    if (next != mappedFor) {
      mappedFor = next
      fit = next
      layout = makeLayout()
      scale = layout.screen.scale
      mapping.setScale(scale, scale)
      mapping.postTranslate(0f, layout.screen.offset)
      mapping.invert(inverse)
      clearSprites()
      outline = layout.outlinePath().apply { transform(mapping) }
      outlineMeasure = PathMeasure(outline, true)
      attractStart = now()
    }
    // The screen sits in the bezel's glass.
    val glass = layout.practiceGlass?.rect() ?: RectF(layout.lcd.left + 12, layout.lcd.top + 12, layout.lcd.right - 12, layout.lcd.bottom - 12)
    mapping.mapRect(glass)
    fun pixel(value: Float) = if (layout.practiceGlass != null) value.roundToInt() else value.toInt()
    val gl = pixel(glass.left)
    val gt = pixel(glass.top)
    val gw = max(1, pixel(glass.width()))
    val gh = max(1, pixel(glass.height()))
    screen.measure(MeasureSpec.makeMeasureSpec(gw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(gh, MeasureSpec.EXACTLY))
    screen.layout(gl, gt, gl + gw, gt + gh)
    val key=RectF(layout.width/2-64,layout.menu.y-102,layout.width/2+64,layout.menu.y-38).also {mapping.mapRect(it)}
    compactLeave.measure(MeasureSpec.makeMeasureSpec(max(1,key.width().toInt()),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(max(1,key.height().toInt()),MeasureSpec.EXACTLY))
    compactLeave.layout(key.left.toInt(),key.top.toInt(),key.right.toInt(),key.bottom.toInt())
    compactLeave.visibility=if(selectDisconnects && layout.kind==PadLayout.Kind.COMPACT && !console)VISIBLE else INVISIBLE
  }

  /** The drawn body inside the view (for overlays and tests). */
  val drawnRect: RectF get() = RectF(0f, 0f, layout.width, layout.height).also { mapping.mapRect(it) }

  /** Centre of a face button in view coordinates; position: 0 north, 1 east, 2 south, 3 west. */
  fun faceCenter(position: Int): FloatArray? {
    val c = layout.facePositions.getOrNull(position) ?: partSending(FACE_IDS.getOrNull(position))?.center?.p() ?: return null
    return floatArrayOf(c.x, c.y).also { mapping.mapPoints(it) }
  }

  // Sprites: each part rendered once per state on a software canvas, from vector paths.

  private fun sprite(key: String, design: RectF, padDesign: Float, draw: (Canvas, Pen) -> Unit): Sprite? {
    sprites[key]?.let { return it }
    if (width == 0 || height == 0 || scale <= 0f) return null
    val r = RectF(design.left - padDesign, design.top - padDesign, design.right + padDesign, design.bottom + padDesign)
    mapping.mapRect(r)
    val left = floor(r.left)
    val top = floor(r.top)
    val w = max(1, (ceil(r.right) - left).toInt())
    val h = max(1, (ceil(r.bottom) - top).toInt())
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val m = Matrix(mapping)
    m.postTranslate(-left, -top)
    draw(canvas, Pen(m, scale))
    return Sprite(bitmap, left, top).also { sprites[key] = it }
  }

  private fun drawSprite(c: Canvas, s: Sprite?, dx: Float = 0f, dy: Float = 0f, alpha: Int = 255) {
    if (s == null) return
    blit.alpha = alpha
    c.drawBitmap(s.bitmap, s.left + dx, s.top + dy, blit)
  }

  private fun bounds(p: Path) = RectF().also { p.computeBounds(it, true) }

  override fun onDraw(c: Canvas) {
    super.onDraw(c)
    if (scale <= 0f) return
    drawStack(c, null)
    if (light == Light.BUSY) postInvalidateOnAnimation()
  }

  /**
   * Paints the whole controller straight through [pen], with no sprites: the same stack as the
   * screen's, at any scale (a supersampled reference for edge checks). The pen's matrix is the
   * design mapping followed by whatever the caller scaled and moved the canvas by.
   */
  internal fun paintStack(c: Canvas, pen: Pen) = drawStack(c, pen)

  /** One part of the stack: from its sprite on the screen, or straight through [direct]. */
  private fun part(c: Canvas, direct: Pen?, key: String, design: RectF, pad: Float, dx: Float = 0f, dy: Float = 0f, alpha: Int = 255, paint: (Canvas, Pen) -> Unit) {
    if (direct == null) return drawSprite(c, sprite(key, design, pad, paint), dx, dy, alpha)
    val k = direct.s / scale
    if (alpha < 255) c.saveLayerAlpha(null, alpha) else c.save()
    c.translate(dx * k, dy * k)
    paint(c, direct)
    c.restore()
  }

  /** The glow under the body (see [BodyGlow]): the shell with its shoulders and top triggers. */
  internal val glow = BodyGlow()
  internal fun glowSilhouette(): List<Path> {
    val l = layout
    val paths = mutableListOf(l.bodyPath())
    if (l.hasShoulders) for (left in listOf(true, false)) {
      paths.add(l.shoulderPath(left, false))
      if (l.triggers && !l.innerTriggers) paths.add(l.shoulderPath(left, true))
    }
    return paths
  }

  /** The flaps behind the shell, back to front, as (left, trigger): the bumpers, and behind them the triggers when those are stacked above. */
  private fun flaps(l: PadLayout = layout): List<Pair<Boolean, Boolean>> =
    if (!l.hasShoulders) emptyList()
    else (if (l.triggers && !l.innerTriggers) listOf(true, false) else listOf(false)).flatMap { trigger -> listOf(true to trigger, false to trigger) }
  private fun flapHeld(left: Boolean, trigger: Boolean) = pressed.buttons[(if (left) 4 else 5) + if (trigger) 2 else 0] > 0.5
  /** A flap where it is now: a held one sinks 3 units. */
  private fun placedFlap(left: Boolean, trigger: Boolean) = Path(layout.shoulderPath(left, trigger)).apply { if (flapHeld(left, trigger)) offset(0f, FLAP_TRAVEL) }
  private val backing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }

  /** Everything the controller is made of, bottom to top. */
  private fun drawStack(c: Canvas, direct: Pen?) {
    val l = layout
    val onView = direct?.m ?: mapping
    // On a tablet the glow reaches into the empty glass above and below the centred canvas.
    val reach = if (l.screen.offset > 0f) ceil(min(l.screen.offset / l.screen.scale, BodyGlow.EXTENT + 2f)) else 0f
    if (reach == 0f) glow.draw(c, l, l.width, l.height, onView, theme, retain = direct == null, seeThrough = { listOf(l.bodyPath()) }) { glowSilhouette() }
    else glow.draw(c, l, l.width, l.height + 2 * reach, Matrix(onView).apply { preTranslate(0f, -reach) }, theme, retain = direct == null,
      seeThrough = { listOf(Path(l.bodyPath()).apply { offset(0f, reach) }) }) { glowSilhouette().map { Path(it).apply { offset(0f, reach) } } }
    // A see-through flap keeps the black screen behind it wherever a press puts it. Every
    // backing goes down before any flap: a bumper's would hide the trigger a clear bumper shows.
    if (BodyGlow.seeThrough(theme)) for ((left, trigger) in flaps(l)) c.drawPath(Path(placedFlap(left, trigger)).apply { transform(onView) }, backing)
    // Top triggers and shoulders peek over the grips from behind the body.
    if (l.triggers && !l.innerTriggers) for (left in listOf(true, false)) {
      val down = pressed.buttons[(if (left) 4 else 5) + 2] > 0.5
      part(c, direct, "trigger:$left:$down", bounds(l.shoulderPath(left, true)), 20f) { cv, pen -> paintShoulder(cv, pen, left, true, down) }
    }
    if (l.hasShoulders) for (left in listOf(true, false)) {
      val down = pressed.buttons[if (left) 4 else 5] > 0.5
      // A bumper shades the trigger behind it, wherever that trigger is.
      val under = l.triggers && !l.innerTriggers && flapHeld(left, true)
      part(c, direct, "shoulder:$left:$down:$under", bounds(l.shoulderPath(left, false)), 20f) { cv, pen -> paintShoulder(cv, pen, left, false, down) }
    }
    if (showsCartridge) {
      val box = l.cartridge.rect()
      val down = touches.values.any { it.target == Target.Practice && l.cartridgeHit.contains(design(it.x, it.y)) }
      part(c, direct, "practice-ring", box, 3f + Kit.scanRingMargin(Kit.SCAN_RING_GLOW), alpha = PracticeKey.alpha(now())) { cv, pen ->
        if (BodyGlow.seeThrough(theme)) cv.clipOutPath(pen.dev(l.bodyPath()))
        PracticeKey.cartridgeLight(cv, pen, box)
      }
      part(c, direct, "practice:$down", box, 10f) { cv, pen ->
        if (BodyGlow.seeThrough(theme)) cv.clipOutPath(pen.dev(l.bodyPath()))
        PracticeKey.cartridge(cv, pen, box, l.topDip, down)
      }
    }
    part(c, direct, "body", RectF(0f, 0f, l.width, l.height), 0f) { cv, pen -> paintBody(cv, pen) }
    if (direct == null) drawBodyEffects(c) else {
      // The effect pass works in view pixels: carry it into the caller's space.
      c.save()
      c.concat(Matrix(direct.m).apply { preConcat(inverse) })
      drawBodyEffects(c)
      c.restore()
    }
    // SCAN QR's light runs round its key's well, under the fittings as on iPhone: the well covers
    // the band's inner half, so it reads as a thin pipe at the well's edge, glowing outward.
    if (attract && scanRingShown) drawScanRing(c, direct)
    part(c, direct, "fittings", RectF(0f, 0f, l.width, l.height), 0f) { cv, pen -> paintFittings(cv, pen) }
    // A press's light: over the fittings, under every cap and the screen.
    if (direct == null) drawPressLight(c) else {
      c.save()
      c.concat(Matrix(direct.m).apply { preConcat(inverse) })
      drawPressLight(c)
      c.restore()
    }
    // Inner L2 / R2 sit in the body beside the screen.
    if (l.innerTriggers) for (left in listOf(true, false)) {
      val down = pressed.buttons[if (left) 6 else 7] > 0.5
      part(c, direct, "inner-trigger:$left:$down", bounds(l.innerTriggerPath(left)), 20f) { cv, pen -> paintInnerTrigger(cv, pen, left, down) }
    }
    if (l.hasDpad) {
      val dirs = dpadDirections.sorted()
      part(c, direct, "dpad:${dirs.joinToString(",")}", bounds(l.dpadPath()), 16f) { cv, pen -> paintDpad(cv, pen, dirs.toSet()) }
    }
    for (position in 0 until 4) {
      val p = l.facePositions[position] ?: continue
      val r = l.faceButtonRadius
      val down = pressed.buttons[faceIndex(position)] > 0.5
      part(c, direct, "face:$position:$down", RectF(p.x - r, p.y - r, p.x + r, p.y + r), 18f) { cv, pen -> paintFace(cv, pen, position, down) }
    }
    l.parts?.let { drawParts(c, direct, it) }
    val selectDown = pressed.buttons[8] > 0.5 || leaveDown
    val startDown = pressed.buttons[9] > 0.5
    if (l.hasSelect) part(c, direct, "select:$selectDown:$selectCloses:$selectDisconnects:$scansOnSelect", keyBox(true), 8f) { cv, pen -> paintKey(cv, pen, true, selectDown) }
    if (l.hasStart) part(c, direct, "start:$startDown:$scansOnSelect", keyBox(false), 8f) { cv, pen -> paintKey(cv, pen, false, startDown) }
    val mr = l.menuRadius
    if (!console) part(c, direct, "menu:$menuDown", RectF(l.menu.x - mr, l.menu.y - mr, l.menu.x + mr, l.menu.y + mr), 10f) { cv, pen -> paintMenu(cv, pen, menuDown) }
    l.languageKey?.let { center ->
      val size = l.languageSize
      val r = RectF(center.x-size.x/2, center.y-size.y/2, center.x+size.x/2, center.y+size.y/2)
      part(c, direct, "language:$languageDown", r, 12f*l.linkScale) { canvas, pen ->
        paintLinkKey(canvas, pen, r, false, languageDown, l.linkScale, language = true)
      }
    }
    l.proKey?.let { center ->
      val r=RectF(center.x-l.proSize.x/2,center.y-l.proSize.y/2,center.x+l.proSize.x/2,center.y+l.proSize.y/2)
      val k=l.proScale
      val glow=if(animation && ValueAnimator.areAnimatorsEnabled()) .55f+.35f*sin(now()/1100f) else .7f
      part(c, direct, "pro-glow", r, 20f*k, alpha = (glow * 255).toInt()) { cv, pen ->
        // The key's light stays on the console's plastic: the screen around it is the glow's.
        pen.drop(cv,Path().apply { addRoundRect(r,r.height()/2,r.height()/2,Path.Direction.CW) },0f,0f,18f*k,Colors.hex("#ffb300"),l.bodyPath())
      }
      part(c, direct, "pro:$proDown:$proActive", r, 12f*k) { cv, pen -> paintPro(cv, pen, r, k) }
    }
    for ((center, size, website) in listOf(Triple(l.websiteKey, l.websiteSize, true), Triple(l.shareKey, l.shareSize, false))) {
      if (center == null) continue
      val r=RectF(center.x-size.x/2,center.y-size.y/2,center.x+size.x/2,center.y+size.y/2)
      val down=if(website)websiteDown else shareDown
      part(c, direct, "link:$website:$down", r, 12f*l.linkScale) { cv, pen -> paintLinkKey(cv, pen, r, website, down, l.linkScale) }
    }
    val lr = lightRect
    val lightKey = light
    val lightAlpha = if (light == Light.BUSY) (0.625 + 0.375 * cos((now() % 1200) / 1200.0 * 2 * PI)).toFloat() else 1f
    part(c, direct, "light:$lightKey", lr, 10f, alpha = (lightAlpha * 255).toInt()) { cv, pen -> paintLight(cv, pen, lightKey) }
    val dots = RectF(l.lcd.right - 8.6f, l.lcd.top + 14.9f, l.lcd.right - 3.4f, l.lcd.top + 36.1f)
    part(c, direct, "signal:$signalDots:$cellular", dots, 6f) { cv, pen ->
      Kit.signalDots(cv, pen, l.lcd.right - 6f, l.lcd.top + 25.5f, signalDots, cellular)
    }
    // Sticks, on top: the cap travels in its well.
    for (i in 0..1) {
      val center = if (i == 0) l.leftStick else l.rightStick
      if (center == null) continue
      val v = stickValues[i]
      val moved = hypot(v[0], v[1]) > 0.05f && effectsOn
      val r = l.stickCap + 22
      val travel = (l.stickWell - l.stickCap * 0.92f) * scale
      part(c, direct, "stick:$i:$moved:${pressed.buttons[10 + i] > .5}", RectF(center.x - r, center.y - r, center.x + r, center.y + r), 6f, v[0] * travel, v[1] * travel) { cv, pen -> paintStick(cv, pen, i, moved) }
    }
    l.parts?.let { drawPartSticks(c, direct, it) }
  }

  // A built controller's parts: each one painted by the pad's own painters, at its own place.

  private fun partControl(id: String) = layout.parts?.controls?.firstOrNull { it.id == id }
  /** The part button that holds a standard button down, if one sends it. */
  private fun partSending(id: String?) = if (id == null) null else layout.parts?.controls?.firstOrNull { it.kind == "button" && it.sends == id }
  /** A part's stick by the gamepad stick it is (0 left, 1 right). */
  private fun partStick(i: Int) = layout.parts?.controls?.firstOrNull { it.kind == "stick" && it.sends == if (i == 0) "stick.left" else "stick.right" }
  /** Part buttons shown held without input (captures and pixel checks). */
  private var shownParts = setOf<String>()
  private fun partHeld(p: GamepadParts.Placed): Boolean {
    val i = GamepadParts.buttonIndex(p.sends)
    return if (i >= 0) pressed.buttons[i] > .5 else p.id in heldParts || p.id in shownParts
  }
  /** The arms a part's D-pad shows held: the D-pad buttons, or for one that steers the right
   *  stick, that stick's push. */
  private fun partArms(p: GamepadParts.Placed): Set<Int> =
    if (p.sends != "stick.right") (12..15).filter { pressed.buttons[it] > .5 }.toSet()
    else { val x = pressed.axes[2]; val y = pressed.axes[3]; listOf(12 to (y < -.35), 13 to (y > .35), 14 to (x < -.35), 15 to (x > .35)).filter { it.second }.map { it.first }.toSet() }
  /** What a part button's cap shows: its own name (A B C, 1 to 9, a game's), else the letter or
   *  shape of the face button it sends, else the short name of what it sends, else nothing. */
  private fun partLegend(p: GamepadParts.Placed): FaceLegend? {
    p.control.name?.let { return FaceLegend.text(it) }
    val face = listOf("face.south", "face.east", "face.west", "face.north").indexOf(p.sends)
    if (face >= 0) return legend(face)
    return GamepadParts.TARGET_NAMES[p.sends]?.let { FaceLegend.text(it) }
  }
  private fun drawParts(c: Canvas, direct: Pen?, pl: GamepadParts.Layout) {
    for (p in pl.controls.filter { it.kind == "dpad" }) {
      val dirs = partArms(p); val center = p.center.p(); val arm = p.arm!!.toFloat()
      part(c, direct, "part:${p.id}:${dirs.sorted().joinToString(",")}", bounds(layout.dpadPath(arm, center)), 16f) { cv, pen -> paintCross(cv, pen, center, arm, dirs) }
    }
    // Buttons from the top row down, so a cap always covers the shadow of the one above it.
    for (p in pl.controls.filter { it.kind == "button" }.sortedWith(compareBy({ it.center.y }, { it.center.x }))) {
      val down = partHeld(p); val center = p.center.p(); val r = p.cap!!.toFloat()
      part(c, direct, "part:${p.id}:$down", RectF(center.x - r, center.y - r, center.x + r, center.y + r), 18f) { cv, pen ->
        paintCap(cv, pen, p.control.color ?: 0, center, r, down, partLegend(p), CapPrint.PART)
      }
    }
  }
  /** Sticks on top, as on every pad: the cap travels in its well. */
  private fun drawPartSticks(c: Canvas, direct: Pen?, pl: GamepadParts.Layout) {
    for (p in pl.controls.filter { it.kind == "stick" }) {
      val i = if (p.sends == "stick.right") 1 else 0; val v = stickValues[i]
      val moved = hypot(v[0], v[1]) > 0.05f && effectsOn
      val center = p.center.p(); val cap = p.cap!!.toFloat(); val r = cap + 22
      val travel = (p.radius!!.toFloat() - cap * 0.92f) * scale; val held = pressed.buttons[10 + i] > .5
      part(c, direct, "part:${p.id}:$moved:$held", RectF(center.x - r, center.y - r, center.x + r, center.y + r), 6f, v[0] * travel, v[1] * travel) { cv, pen ->
        paintStickCap(cv, pen, center, cap, held, moved)
      }
    }
  }
  /** A part's recess, dish, plate, grooves and wells, moulded into the shell. */
  private fun paintPod(c: Canvas, pen: Pen, e: GamepadParts.Element) {
    val t = theme; val l = layout; val cen = e.center.p()
    when {
      e.type == "dpad" -> recess(c, pen, l.circle(cen, e.recess!!.toFloat()), t.dpadRecess, 1f)
      e.type == "stick" -> recess(c, pen, l.circle(cen, e.well!!.toFloat()), Colors.shade(t.dpadRecess, -0.1f), 1.2f)
      e.shape == "six" -> {
        recess(c, pen, l.circle(cen, e.dish!!.toFloat()), t.dish, 1f)
        for (row in e.rows) recess(c, pen, arcBand(row), Colors.shade(t.dish, -0.12f), 0.8f)
      }
      e.shape == "nine" -> {
        val h = e.plate!!.half.toFloat(); val k = e.plate.corner.toFloat()
        recess(c, pen, Path().apply { addRoundRect(RectF(cen.x - h, cen.y - h, cen.x + h, cen.y + h), k, k, Path.Direction.CW) }, t.dish, 1f)
        for (cap in e.caps) recess(c, pen, l.circle(cap.center.p(), e.well!!.toFloat()), Colors.shade(t.dish, -0.12f), 0.8f)
      }
      else -> {
        // The diamond's or the pair's dish, and its grooves (left with top, bottom with right).
        recess(c, pen, l.circle(cen, e.dish!!.toFloat()), t.dish, 1f)
        val r = e.cap!!.toFloat()
        val pairs = if (e.shape == "two") listOf(e.caps[0] to e.caps[1]) else listOf(e.caps[2] to e.caps[3], e.caps[0] to e.caps[1])
        for ((a0, b0) in pairs) {
          val a = a0.center.p(); val b = b0.center.p()
          recess(c, pen, l.pill(P((a.x + b.x) / 2, (a.y + b.y) / 2), hypot(b.x - a.x, b.y - a.y) + r * 2.5f, r * 2.5f, Pen.angleDeg(b.x - a.x, b.y - a.y)), Colors.shade(t.dish, -0.12f), 0.8f)
        }
      }
    }
  }
  /** A band along an arc with round ends: the groove one of the six's rows sits in. */
  private fun arcBand(row: GamepadParts.Row): Path {
    val p = Path(); val cx = row.pivot.x.toFloat(); val cy = row.pivot.y.toFloat(); val r = row.radius.toFloat(); val h = row.half.toFloat()
    val from = Math.toDegrees(row.from).toFloat(); val to = Math.toDegrees(row.to).toFloat(); val sweep = to - from
    fun oval(x: Float, y: Float, radius: Float) = RectF(x - radius, y - radius, x + radius, y + radius)
    fun end(a: Double) = P(cx + cos(a).toFloat() * r, cy + sin(a).toFloat() * r)
    val e1 = end(row.from); val e2 = end(row.to)
    p.arcTo(oval(cx, cy, r + h), from, sweep, true)
    p.arcTo(oval(e2.x, e2.y, h), to, 180f, false)
    p.arcTo(oval(cx, cy, r - h), to, -sweep, false)
    p.arcTo(oval(e1.x, e1.y, h), from + 180f, 180f, false)
    p.close()
    return p
  }

  // Painting (design units, through the pen)

  /** The connection light sits in the screen bezel, beside the glass. */
  private val lightRect get() = RectF(layout.lcd.left + 2.5f, layout.lcd.top + 22, layout.lcd.left + 9.5f, layout.lcd.top + 29)

  private fun paintBody(c: Canvas, pen: Pen) {
    val t = theme
    val l = layout
    val path = l.bodyPath()
    val none = t.materialFX == PadTheme.FX.NONE
    // The shell lights and shades the flaps behind it, wherever a press puts them. Nothing of it
    // falls on the screen: that is where the glow is.
    val flaps = flaps(l)
    if (flaps.isNotEmpty()) {
      val behind = Path()
      for ((left, trigger) in flaps) { val flap = l.shoulderPath(left, trigger); behind.op(flap, Path.Op.UNION); behind.op(Path(flap).apply { offset(0f, FLAP_TRAVEL) }, Path.Op.UNION) }
      pen.drop(c, path, 0f, 0f, 22f, Colors.alpha(t.rimLight, if (none) 0.10f else 0.28f), behind)
      pen.drop(c, path, 0f, 7f, 14f, Colors.alpha(Color.BLACK, 0.7f), behind)
    }
    if (t.split?.size == 2) for ((i,color) in t.split.withIndex()) {
      c.save()
      val clip=RectF(if(i==0)-10f else l.width/2,-10f,if(i==0)l.width/2 else l.width+10,l.height+10)
      pen.m.mapRect(clip);c.clipRect(clip)
      pen.linear(c,path,intArrayOf(Colors.shade(color,.12f),color,Colors.shade(color,-.22f)),0f,0f,0f,l.height,floatArrayOf(0f,.55f,1f))
      c.restore()
    } else pen.linear(c, path, intArrayOf(t.bodyTop, Colors.mix(t.bodyTop, t.bodyBottom, 0.55f), t.bodyBottom), 0f, 0f, 0f, l.height, floatArrayOf(0f, 0.55f, 1f))
    FinishPaint.texture(c,pen,l,t)
    // Matte keeps a soft light from above and drops the shine (LookColour).
    pen.radial(c, path, intArrayOf(Colors.alpha(Color.WHITE, (if (none) 0.22f else 0.10f) * if (t.matte) LookColour.MATTE_HIGHLIGHT else 1f), Color.TRANSPARENT), l.width / 2, l.height * 0.18f, l.width * 0.42f)
    for (g in l.grips) {
      val r = max(g.base.y - g.peak.y, abs(g.peak.x - g.side.x) * 2) * 0.65f
      pen.radial(c, path, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Colors.alpha(Color.BLACK, 0.16f)), g.peak.x, g.side.y - r * 0.15f, r, floatArrayOf(0f, 0.72f, 1f))
    }
    if (t.materialFX == PadTheme.FX.CRYSTAL) paintCircuit(c, pen, path)
    grain(c, pen, path)
    if (t.matte) LookColour.paintGrain(c, pen, path)
    // Moulded edges: light catches the top, the bottom falls into shade.
    pen.inner(c, path, 0f, 5f, 6f, if (t.matte) Colors.alpha(t.rimLight, Color.alpha(t.rimLight) / 255f * LookColour.MATTE_EDGE) else t.rimLight)
    pen.inner(c, path, 0f, -6f, 10f, Colors.alpha(Color.BLACK, 0.32f))
  }

  private fun paintFittings(c: Canvas, pen: Pen) {
    val t=theme;val l=layout
    // The light rim inside the outline, where a dark shell would meet the glow (LookColour).
    val shell = l.bodyPath(); val span = bounds(shell)
    LookColour.paintRim(c, pen, listOf(shell), t, span.top, span.bottom)
    // Recesses.
    val built = l.parts
    if (built != null) for (e in built.pods) paintPod(c, pen, e) else {
    if (l.hasDpad) recess(c, pen, l.circle(l.dpad, l.dpadRecess), t.dpadRecess, 1f)
    if (l.rightStick != l.face) recess(c, pen, Path().apply { addOval(l.faceDishBox.rect(), Path.Direction.CW) }, t.dish, 1f)
    val f = l.facePositions
    val r = l.faceButtonRadius
    if (l.compact != null) f.filterNotNull().forEach { recess(c, pen, l.circle(it, r + 12), Colors.shade(t.dish, -.12f), .8f) }
    val pairs = if (l.compact != null) emptyList() else if (l.twoButtons) listOf(f[2]!! to f[1]!!) else listOf(f[3]!! to f[0]!!, f[2]!! to f[1]!!)
    for ((a, b) in pairs) {
      val mid = P((a.x + b.x) / 2, (a.y + b.y) / 2)
      val length = hypot(b.x - a.x, b.y - a.y) + r * 2.5f
      val angle = Pen.angleDeg(b.x - a.x, b.y - a.y)
      recess(c, pen, l.pill(mid, length, r * 2.5f, angle), Colors.shade(t.dish, -0.12f), 0.8f)
    }
    for (center in listOfNotNull(l.leftStick, l.rightStick)) recess(c, pen, l.circle(center, l.stickWell), Colors.shade(t.dpadRecess, -0.1f), 1.2f)
    }
    // SELECT, MENU and START sit in shallow wells moulded into the shell, 3 units larger all round,
    // as a real pad's keys do (Kaan, 18 Dec 2026: they did not "look natural - like they would
    // look on a controller").
    val keyWell = Colors.shade(t.dpadRecess, -0.06f)
    if (l.hasSelect) recess(c, pen, l.pill(l.select, l.pillLength + 6, l.pillThickness + 6, l.pillAngle), keyWell, 0.6f)
    if (l.hasStart) recess(c, pen, l.pill(l.start, l.pillLength + 6, l.pillThickness + 6, l.pillAngle), keyWell, 0.6f)
    if (!console) recess(c, pen, l.circle(l.menu, l.menuRadius + 3), keyWell, 0.6f)
    // The screen bezel and its glass.
    val bezel = Path().apply { addRoundRect(l.lcd.rect(), 18f, 18f, Path.Direction.CW) }
    pen.linear(c, bezel, intArrayOf(Colors.shade(t.bezel, 0.25f), t.bezel, Colors.shade(t.bezel, -0.25f)), 0f, l.lcd.top, 0f, l.lcd.bottom, floatArrayOf(0f, 0.4f, 1f))
    pen.inner(c, bezel, 0f, 3f, 4f, Colors.alpha(Color.BLACK, 0.6f))
    val glassRect = l.practiceGlass?.rect() ?: RectF(l.lcd.left + 12, l.lcd.top + 12, l.lcd.right - 12, l.lcd.bottom - 12)
    val glass = Path().apply { addRoundRect(glassRect, 6f, 6f, Path.Direction.CW) }
    pen.fillPath(c, glass, t.lcdBack)
    pen.inner(c, glass, 0f, 2f, 4f, Colors.alpha(Color.BLACK, 0.55f))
    // Printing on the plastic.
    val brand = Pen.glyphs("Controller", Fonts.rounded(800), l.brandSize, 0f, 0f)
    val plus = Pen.glyphs("+", Fonts.rounded(900), l.brandSize * 1.05f, 0f, 0f)
    val bw = bounds(brand).width()
    val pw = bounds(plus).width()
    val gap = l.brandSize * 0.08f
    val mark = l.brandMark
    val left = mark.x - (bw + gap + pw) / 2
    brand.offset(left + bw / 2, mark.y)
    plus.offset(left + bw + gap + pw / 2, mark.y - l.brandSize * 0.05f)
    deboss(c, pen, brand, t.print)
    deboss(c, pen, plus, LookColour.plusColour(t))
    if (!console) {
      val name = l.menuNameCenter
      printName(c, pen, Pen.glyphsFit(L10n.upper(tr("MENU")), "MENU", Fonts.rounded(700), l.menuNameSize,
        name.x, name.y, tracking = 0.5f * l.nameScale), t.print)
    }
    // The contact address, printed in full under the console's screen, never translated or cased;
    // it shrinks evenly only if its strip is narrower than the words.
    l.contact?.let { at ->
      val words = Pen.glyphs(ProblemReport.EMAIL, Fonts.rounded(700), l.contactSize, at.x, at.y, tracking = 0.3f * l.nameScale)
      val room = (l.contactBox?.width() ?: 0f) - 16 * l.nameScale; val ink = bounds(words).width()
      if (ink > room && room > 0) words.transform(Matrix().apply { setScale(room / ink, room / ink, at.x, at.y) })
      printName(c, pen, words, t.print)
    }
    if (l.complete && built == null) {
      for ((word, at) in listOf("L3" to l.leftStick!!, "R3" to l.rightStick!!)) {
        val g = Pen.glyphs(word, Fonts.rounded(800), 11f, at.x + l.stickWell * 0.82f, at.y + l.stickWell * 0.86f)
        deboss(c, pen, g, Colors.alpha(t.print, 0.8f))
      }
    }
    // A part's stick that clicks says which click it is, as on the Two sticks layout.
    for (s in built?.controls.orEmpty()) if (s.kind == "stick" && s.control.press != null) {
      val well = s.radius!!.toFloat()
      val g = Pen.glyphs(if (s.sends == "stick.right") "R3" else "L3", Fonts.rounded(800), 11f, s.center.x.toFloat() + well * 0.82f, s.center.y.toFloat() + well * 0.86f)
      deboss(c, pen, g, Colors.alpha(t.print, 0.8f))
    }
    captionBoxes().forEach { (id, box) ->
      val word = captions[id] ?: return@forEach
      // The key already says it: the same word under it is noise.
      if (printedName(id)?.trim().equals(word.trim(), ignoreCase = true)) return@forEach
      // A stick's caption takes the clear stretch beside its stick, on up to three lines.
      if (id.startsWith("stick.")) {
        for (line in captionLines(id, word.uppercase())) {
          val glyph = Pen.glyphs(line.text, Fonts.rounded(800), line.size, 0f, 0f)
          val squeeze = min(1f, line.room / max(1f, bounds(glyph).width()))
          glyph.transform(Matrix().apply { setScale(squeeze, 1f); postTranslate(line.center.x, line.center.y) })
          deboss(c, pen, glyph, t.print)
        }
        return@forEach
      }
      val size = if (id.startsWith("face.") || box.height() >= 18) 16f else if (box.height() <= 12) 10f else 14f
      val glyph = Pen.glyphs(word.uppercase(), Fonts.rounded(800), size, 0f, 0f)
      val b = bounds(glyph); val squeeze = min(1f, box.width() / max(1f, b.width())); val squash = min(1f, box.height() / max(1f, b.height()))
      // Moved sideways only where its ink would meet something printed beside it.
      val x = captionCenter(id, word, box, b.width() * squeeze, b.height() * squash)
      glyph.transform(Matrix().apply { setScale(squeeze, squash); postTranslate(x, box.centerY()) })
      deboss(c, pen, glyph, t.print)
    }
  }

  /** The letter or word on the key that [id] captions, if it shows one. */
  private fun printedName(id: String): String? {
    layout.parts?.let { built -> return built.controls.firstOrNull { it.kind == "button" && it.target == id }?.let { partLegend(it)?.text } }
    return FACE_IDS.indexOf(id).takeIf { layout.facePositions.getOrNull(it) != null }?.let { faceLegend(it).text }
  }

  /** In the menu the buttons work the menu, so the game's names for them are not printed. */
  internal fun captionBoxes(): Map<String, DesignRect> = if (menuPad) emptyMap() else layout.captionBoxes()
  // Where each caption goes is worked out once per layout, language and word, not on every frame.
  private var captionFor: Pair<PadLayout, Int>? = null
  private val captionPlaced = HashMap<String, Any>()
  private fun <T : Any> captionCached(key: String, make: () -> T): T {
    val now = layout to L10n.generation
    if (captionFor?.let { it.first === now.first && it.second == now.second } != true) { captionPlaced.clear(); captionFor = now }
    @Suppress("UNCHECKED_CAST") return captionPlaced.getOrPut(key, make) as T
  }
  private fun captionLines(id: String, word: String): List<CaptionLine> =
    captionCached("$id\u0000$word") { layout.stickCaption(id, word, ::captionWidth, ::printedInk) }
  private fun captionCenter(id: String, word: String, box: DesignRect, w: Float, h: Float): Float =
    captionCached("$id\u0001$word") { layout.captionCenterX(id, box, w, h, ::printedInk) }
  /** A caption line's ink width at a size, in the face the pad prints captions in. */
  private fun captionWidth(text: String, size: Float) = bounds(Pen.glyphs(text, Fonts.rounded(800), size, 0f, 0f)).width()
  /** A printed word's ink (width, height) in the rounded face, for the places captions keep clear of. */
  private fun printedInk(text: String, weight: Int, size: Float, tracking: Float) =
    bounds(Pen.glyphs(text, Fonts.rounded(weight), size, 0f, 0f, tracking = tracking)).let { P(it.width(), it.height()) }

  /** A well in the shell. See-through finishes show the moulded plastic through their wells. */
  private fun recess(c: Canvas, pen: Pen, path: Path, color: Int, depth: Float) =
    Kit.recess(c, pen, path, color, depth, lift = 0.22f) { cv, p -> paintShell(cv, p) }

  /** The shell as it was already rendered for the screen, or painted afresh at any other scale. */
  private fun paintShell(c: Canvas, pen: Pen) {
    val shell = sprites["body"]
    if (shell == null || shell.bitmap.isRecycled || pen.s != scale) return paintBody(c, pen)
    // The sprite's corner is in view pixels; the design origin is not at the view's corner when a
    // tablet's canvas sits centred.
    val origin = pen.pt(0f, 0f); val onView = floatArrayOf(0f, 0f).also { mapping.mapPoints(it) }
    c.drawBitmap(shell.bitmap, origin.x + shell.left - onView[0], origin.y + shell.top - onView[1], null)
  }

  /** A key's name, pad-printed: flat ink on the plastic, no highlight and no shadow. */
  private fun printName(c: Canvas, pen: Pen, path: Path, color: Int) = pen.fillPath(c, path, color)

  private fun deboss(c: Canvas, pen: Pen, path: Path, color: Int) {
    val shifted = Path(path).apply { offset(0f, 1.2f) }
    pen.fillPath(c, shifted, Colors.alpha(Color.WHITE, if (theme.controlFX == PadTheme.FX.NONE) 0.55f else 0.12f))
    pen.fillPath(c, path, color)
    pen.inner(c, path, 0f, 1f, 1f, Colors.alpha(Color.BLACK, 0.45f))
  }

  /** Wrapping 32-bit linear congruential generator, the same sequence as the iOS app. */
  private class Lcg(var seed: Int, val a: Int, val c: Int) {
    fun next(): Long { seed = seed * a + c; return seed.toLong() and 0xffffffffL }
  }

  private fun grain(c: Canvas, pen: Pen, path: Path) {
    c.save()
    c.clipPath(pen.dev(path))
    val g = Lcg(7, 1_664_525, 1_013_904_223)
    val b = bounds(path)
    val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    val white = Colors.alpha(Color.WHITE, 0.035f)
    val black = Colors.alpha(Color.BLACK, 0.035f)
    val r = 0.7f * pen.s
    repeat(2600) {
      val x = b.left + (g.next() % 10_000) / 10_000f * b.width()
      val n = g.next()
      val y = b.top + (n % 10_000) / 10_000f * b.height()
      dot.color = if (n % 2 == 0L) white else black
      val p = pen.pt(x + 0.7f, y + 0.7f)
      c.drawCircle(p.x, p.y, r, dot)
    }
    c.restore()
  }

  private fun paintCircuit(c: Canvas, pen: Pen, path: Path) {
    c.save()
    c.clipPath(pen.dev(path))
    val g = Lcg(3, 1_103_515_245, 12345)
    fun next(n: Int) = (g.next() % n).toFloat()
    repeat(52) {
      var px = next(max(1, layout.width.toInt()))
      var py = next(max(1, layout.height.toInt()))
      val trace = Path().apply { moveTo(px, py) }
      repeat(3) {
        if (next(2) == 0f) px += next(120) - 60 else py += next(90) - 45
        trace.lineTo(px, py)
      }
      pen.stroke(c, trace, Colors.alpha(Colors.hex("#bfe8ff"), 0.16f), 2f)
      pen.fillPath(c, Path().apply { addCircle(px, py, 3f, Path.Direction.CW) }, Colors.alpha(Colors.hex("#bfe8ff"), 0.22f))
    }
    c.restore()
  }

  private fun paintShoulder(c: Canvas, pen: Pen, left: Boolean, trigger: Boolean, down: Boolean) {
    val l = layout
    if (trigger && l.triggerStyle == PadLayout.Triggers.INNER) return paintInnerTrigger(c, pen, left, down)
    if (l.grips.size != 2) return
    val path = l.shoulderPath(left, trigger); val f = l.shoulderFlap(left, trigger)
    val base = if (trigger) Colors.shade(theme.bumper, -.16f) else theme.bumper
    val top = f.top; val bottom = l.grips[if (left) 0 else 1].peak.y + 16
    val depth = l.flapDepth(f) - if (down) 6 else 0
    // A bumper shades the trigger behind it; no flap shades the screen.
    if (!trigger && l.triggers && !l.innerTriggers) pen.drop(c, path, 0f, if (down) 2f else 6f, if (down) 3f else 10f, Colors.alpha(Color.BLACK, .5f), placedFlap(left, true))
    c.save()
    if (down) {
      // A held flap sinks into the body: nothing of it reaches past the silhouette at rest, so
      // the screen around the pad does not change while a shoulder is held.
      c.clipPath(pen.dev(Path(l.bodyPath()).apply { for ((left2, trigger2) in flaps(l)) op(l.shoulderPath(left2, trigger2), Path.Op.UNION) }))
      c.translate(0f, 3 * pen.s)
    }
    // The slab's darker front face, and its lit top face above a copy shifted by the depth.
    pen.linear(c, path, intArrayOf(Colors.shade(base, if (down) -.24f else -.14f), Colors.shade(base, if (down) -.5f else -.44f)), 0f, top + depth, 0f, bottom)
    val under = Path(path).apply { offset(0f, depth) }
    c.save()
    c.clipPath(pen.dev(path)); c.clipOutPath(pen.dev(under))
    pen.linear(c, path, intArrayOf(Colors.shade(base, if (down) .04f else .26f), Colors.shade(base, if (down) -.06f else .08f)), 0f, top, 0f, top + depth + 10)
    c.restore()
    // The crease between the two faces and the highlight along the outer edge.
    c.save(); c.clipPath(pen.dev(path))
    pen.stroke(c, under, Colors.alpha(Colors.shade(base, -.5f), .6f), 1.4f)
    c.restore()
    pen.inner(c, path, 0f, 2f, 2f, Colors.alpha(Color.WHITE, if (down) .12f else .65f))
    val glow = theme.controlAccent.firstOrNull()
    if (theme.controlFX != PadTheme.FX.NONE && animation && down && glow != null) pen.inner(c, path, 0f, 0f, 10f, Colors.alpha(glow, .8f))
    if (down) {
      // The flap runs on behind the shell (and a top trigger behind its bumper): light only
      // what shows, or a see-through shell would carry a bright line across its middle.
      c.save()
      c.clipOutPath(pen.dev(Path(l.bodyPath()).apply { offset(0f, -3f) }))
      if (trigger) c.clipOutPath(pen.dev(Path(l.shoulderPath(left, false)).apply { offset(0f, -3f) }))
      Kit.heldLight(c, pen, path, base)
      c.restore()
    }
    val span = bounds(l.bodyPath())
    LookColour.paintRim(c, pen, listOf(path), theme, span.top, span.bottom)
    val label = l.shoulderLabel(left, trigger)
    val g = Pen.glyphs((if (left) "L" else "R") + if (trigger) "2" else "", Fonts.rounded(900), l.shoulderLabelSize(left, trigger), label.x, label.y)
    deboss(c, pen, g, Colors.shade(theme.print, -.1f))
    c.restore()
  }

  /** L2 / R2 inside the body: firm rubber pads with their name, pressed into the plastic. */
  private fun paintInnerTrigger(c: Canvas, pen: Pen, left: Boolean, down: Boolean) {
    val l = layout
    val path = l.innerTriggerPath(left)
    val b = bounds(path)
    recess(c, pen, l.innerTriggerWell(left), Colors.shade(theme.dpadRecess, -0.05f), 0.8f)
    c.save()
    if (down) c.translate(0f, 3 * pen.s)
    val base = Colors.shade(theme.bumper, if (down) -0.28f else -0.12f)
    pen.drop(c, path, 0f, if (down) 1f else 4f, if (down) 2f else 6f, Colors.alpha(Color.BLACK, 0.5f))
    pen.linear(c, path, intArrayOf(Colors.shade(base, 0.22f), base, Colors.shade(base, -0.18f)), 0f, b.top, 0f, b.bottom)
    pen.inner(c, path, 0f, 2f, 2f, Colors.alpha(Color.WHITE, if (down) 0.12f else 0.45f))
    val glow = theme.controlAccent.firstOrNull()
    if (theme.controlFX != PadTheme.FX.NONE && animation && down && glow != null) pen.inner(c, path, 0f, 0f, 10f, Colors.alpha(glow, 0.85f))
    if (down) Kit.heldLight(c, pen, path, Colors.shade(theme.bumper, -0.12f))
    val g = Pen.glyphs(if (left) "L2" else "R2", Fonts.rounded(900), 17f, b.centerX(), b.centerY())
    deboss(c, pen, g, Colors.shade(theme.print, -0.1f))
    c.restore()
  }

  private fun paintDpad(c: Canvas, pen: Pen, dirs: Set<Int>) = paintCross(c, pen, layout.dpad, layout.dpadArm, dirs)
  /** A D-pad at [cen] with arms [a] long: the built-in one and every part's. */
  private fun paintCross(c: Canvas, pen: Pen, cen: P, a: Float, dirs: Set<Int>) {
    val l = layout
    val path = l.dpadPath(a, cen)
    val sx = (if (15 in dirs) 3.5f else 0f) - (if (14 in dirs) 3.5f else 0f)
    val sy = (if (13 in dirs) 3.5f else 0f) - (if (12 in dirs) 3.5f else 0f)
    // The cross stays in its well; only its shadow deepens toward the pressed arm.
    pen.drop(c, path, sx*.6f, 6+sy*.6f, if(dirs.isEmpty())8f else 6f, Colors.alpha(Color.BLACK, if(dirs.isEmpty()).55f else .6f))
    c.save()
    val d = theme.dpad
    pen.linear(c, path, intArrayOf(Colors.shade(d, 0.9f), Colors.shade(d, 0.2f), d), cen.x, cen.y - a, cen.x, cen.y + a, floatArrayOf(0f, 0.35f, 1f))
    pen.inner(c, path, 0f, 2.5f, 2.5f, Colors.alpha(Color.WHITE, 0.28f))
    pen.inner(c, path, 0f, -3f, 5f, Colors.alpha(Color.BLACK, 0.55f))
    // Pressed arms sink into shadow.
    for ((i, angle) in listOf(12 to -90f, 13 to 90f, 14 to 180f, 15 to 0f)) {
      if (i !in dirs) continue
      val tip = cen.at(angle, a)
      pen.radial(c, path, intArrayOf(Colors.alpha(Color.BLACK, 0.6f), Color.TRANSPARENT), tip.x, tip.y, a * 0.95f)
      val glow = theme.controlAccent.firstOrNull()
      if (theme.controlFX != PadTheme.FX.NONE && animation && glow != null) pen.radial(c, path, intArrayOf(Colors.alpha(glow, 0.5f), Color.TRANSPARENT), tip.x, tip.y, a * 0.8f)
    }
    if (theme.controlFX == PadTheme.FX.NEON) pen.stroke(c, path, Colors.alpha(theme.controlAccent[0], 0.85f), 2.5f, theme.controlAccent[0], 8f)
    LookPattern.keyGlint(c, pen, path, cen.x, cen.y, a, theme.keyMetal, shine)
    theme.dpadRim?.let {pen.stroke(c,path,it,2.5f)}
    // A held direction lights its own arm: nothing at the hub, full from the arm's root to its tip.
    for ((i, x, y) in listOf(Triple(12, 0f, -1f), Triple(13, 0f, 1f), Triple(14, -1f, 0f), Triple(15, 1f, 0f))) {
      if (i !in dirs) continue
      val h = a * 0.355f + 1
      val near = min(x, 0f) * (a + 1) - abs(y) * h
      val top = min(y, 0f) * (a + 1) - abs(x) * h
      val arm = RectF(cen.x + near, cen.y + top, cen.x + near + abs(x) * (a + 1) + abs(y) * h * 2, cen.y + top + abs(y) * (a + 1) + abs(x) * h * 2)
      c.save()
      c.clipRect(arm.also { pen.m.mapRect(it) })
      Kit.heldLight(c, pen, path, d, P(cen.x + x * a * 0.18f, cen.y + y * a * 0.18f), P(cen.x + x * a * 0.5f, cen.y + y * a * 0.5f))
      c.restore()
    }
    // The dimple and the arrows.
    val dimple = l.circle(cen, a * 0.26f)
    pen.radial(c, dimple, intArrayOf(Colors.shade(d, -0.4f), Colors.shade(d, 0.35f)), cen.x, cen.y - a * 0.06f, a * 0.3f)
    pen.inner(c, dimple, 0f, 2f, 3f, Colors.alpha(Color.BLACK, 0.6f))
    for (angle in listOf(-90f, 90f, 180f, 0f)) {
      val rad = Math.toRadians(angle.toDouble())
      val ca = cos(rad).toFloat()
      val sa = sin(rad).toFloat()
      val tip = P(cen.x + ca * a * 0.8f, cen.y + sa * a * 0.8f)
      val s = a * 0.11f
      val px = cos(rad + PI / 2).toFloat()
      val py = sin(rad + PI / 2).toFloat()
      val arrow = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(tip.x - ca * s * 1.6f + px * s, tip.y - sa * s * 1.6f + py * s)
        lineTo(tip.x - ca * s * 1.6f - px * s, tip.y - sa * s * 1.6f - py * s)
        close()
      }
      pen.fillPath(c, arrow, Colors.alpha(Color.BLACK, 0.55f))
      pen.inner(c, arrow, 0f, 1f, 1f, Colors.alpha(Color.WHITE, 0.25f))
    }
    c.restore()
  }

  /** Button index for a face position (north, east, south, west). */
  private fun faceIndex(position: Int) = intArrayOf(3, 1, 0, 2)[position]
  /** The name a compact pad's game gave the button, if it gave one. */
  private fun ownName(position: Int) = layout.compact?.buttons?.get(FACE_IDS[position])?.takeIf { it.isNotEmpty() }
  /** A compact pad's button carries the game's own name, as written. Any other face button
   *  carries its letter or shape. */
  private fun faceLegend(position: Int) = ownName(position)?.let { FaceLegend.text(it) } ?: legend(faceIndex(position))
  /** What the button at a standard index (0 bottom, 1 right, 2 left, 3 top) shows. */
  fun legend(index: Int) = FaceButtonLabels.legend(index, labelSet, faceLabels, menu = menuPad)
  /** In the menu the console's two keys are a green accept key with a check mark and a red back key
   *  with a back arrow, whatever the buttons show in a game (Kaan, 18 Dec 2026: "don't have X O -
   *  have YES / BACK etc. - or maybe icons"). Positions: north 0, east 1, south 2, west 3. */
  internal fun menuIcon(position: Int): MenuKeyIcon? =
    if (layout.kind != PadLayout.Kind.CONSOLE || layout.facePositions.getOrNull(position) == null) null
    else FaceButtonLabels.menuIcon(faceIndex(position), labelSet)
  /** The key that plays on the last computer from the home (the menus' accept key: the bottom one
   *  unless B is printed there), as this controller paints it, for the LCD to draw. */
  val playKey: LCDKey get() {
    val index = FaceButtonLabels.acceptIndex(labelSet); val position = FaceButtonLabels.colourPosition(index)
    return LCDKey(theme.buttons[position], theme.labels[position], FaceButtonLabels.legend(index, labelSet, null, menu = true))
  }

  private fun paintFace(c: Canvas, pen: Pen, position: Int, down: Boolean) {
    val cpos = layout.facePositions[position] ?: return
    paintCap(c, pen, position, cpos, layout.faceButtonRadius, down, faceLegend(position), if (layout.compact != null) CapPrint.COMPACT else CapPrint.FACE, menuIcon(position))
  }
  /** How a cap's name is sized: a face button's letter or a game's word, a compact pad's word, or
   *  a part's name (up to three characters). */
  private enum class CapPrint { FACE, COMPACT, PART }
  /** A button cap in the finish's button colour [position] (0 top, 1 right, 2 bottom, 3 left):
   *  every face button and every part button. [legend] null leaves the cap blank. A menu [icon]
   *  takes the cap's colour and mark (white) in the finish's own treatment. */
  private fun paintCap(c: Canvas, pen: Pen, position: Int, cpos: P, r: Float, down: Boolean, legend: FaceLegend?, print: CapPrint, icon: MenuKeyIcon? = null) {
    val rubber = position == GamepadParts.RUBBER
    val own = if (rubber) Colors.shade(theme.dpad, .12f) else theme.buttons[position]
    val letters = if (!rubber) theme.labels[position] else Colors.hex(if (LookContrast.light(own)) "#26232c" else "#f3efe6")
    val color = icon?.cap ?: own
    val circle = layout.circle(cpos, r)
    pen.drop(c, circle, 0f, if (down) 1f else 6f, if (down) 2f else 8f, Colors.alpha(Color.BLACK, 0.55f))
    c.save()
    if (down) c.translate(0f, 4 * pen.s)
    val neon = theme.controlFX == PadTheme.FX.NEON && !theme.mixed
    if(theme.mixed) {pen.fillPath(c,circle,color)} else if (neon) {
      pen.radial(c, circle, intArrayOf(Colors.alpha(color, if (down) 0.65f else 0.22f), Colors.hex("#0b0b10")), cpos.x, cpos.y, r)
      // A rubber cap has no light of its own: its line is the D-pad's.
      val line = if (rubber) theme.controlAccent.firstOrNull() ?: color else color
      pen.stroke(c, circle, line, 4f, line, if (down) 18f else 9f)
    } else {
      val base = if (down) Colors.shade(color, -0.24f) else color
      pen.radial(c, circle, intArrayOf(Colors.shade(base, if (down) 0.12f else 0.35f), base, Colors.shade(base, -0.3f)), cpos.x - r * 0.3f, cpos.y - r * 0.35f, r * 1.45f, floatArrayOf(0f, 0.45f, 1f))
      pen.inner(c, circle, 0f, -3f, 5f, Colors.alpha(Color.BLACK, 0.35f))
      if (down) pen.inner(c, circle, 0f, 5f, 7f, Colors.alpha(Color.BLACK, 0.45f))
      pen.stroke(c, circle, Colors.alpha(Colors.shade(base, -0.45f), 0.8f), 1.6f)
      val gloss = Path().apply { addOval(RectF(cpos.x - r * 0.62f, cpos.y - r * 0.86f, cpos.x + r * 0.62f, cpos.y - r * 0.14f), Path.Direction.CW) }
      pen.linear(c, gloss, intArrayOf(Colors.alpha(Color.WHITE, if (down) 0.25f else 0.55f), Colors.alpha(Color.WHITE, 0f)), cpos.x, cpos.y - r * 0.86f, cpos.x, cpos.y - r * 0.14f)
    }
    if (icon == null && !neon) LookPattern.keyGlint(c, pen, circle, cpos.x, cpos.y, r, theme.keyMetal, shine)
    // A mixed look rims its caps in their ink: a menu key's is white, as its mark is.
    theme.buttonRims.getOrNull(position)?.let {pen.stroke(c,circle,if (icon != null) Color.WHITE else it,2.5f)}
    // The held light is part of the cap, so a check that hides the legend still sees it.
    if (down) Kit.heldLight(c, pen, circle, color)
    if (legendsHidden || icon == null && (legend == null || legend.shape == null && legend.text.isNullOrEmpty())) { c.restore(); return }
    val word = legend?.text
    val nominal = when (print) {
      CapPrint.COMPACT -> min(30f, r * .5f)
      // As the browser prints a name: half size from three characters on.
      CapPrint.FACE -> r * if (legend?.isWord == true) .5f else if (word?.length == 2) .72f else 1.02f
      CapPrint.PART -> r * if (legend?.isWord == true) .5f else 1.02f
    }
    // The letter, word, shape or menu icon as a filled outline, so every finish inks them all the
    // same way. A shape or icon is sized and weighted like the letter it replaces.
    val letter = icon?.outline(cpos.x, cpos.y, r, FaceShapePaths.stem(Fonts.rounded(800), r * 1.02f))
      ?: legend?.shape?.let { FaceShapePaths.outline(it, cpos.x, cpos.y, Fonts.rounded(800), nominal) }
      ?: if (print != CapPrint.COMPACT) Pen.keyName(word.orEmpty(), Fonts.rounded(800), nominal, cpos.x, cpos.y, r)
      else Pen.glyphs(word.orEmpty(), Fonts.rounded(800), nominal, 0f, 0f).also { glyphs ->
        val width = max(1f, bounds(glyphs).width()); val ratio = min(1f, r * 1.65f / width)
        val shrink = max(.6f, ratio)
        glyphs.transform(Matrix().apply { setScale(min(shrink, ratio), shrink) })
        glyphs.offset(cpos.x, cpos.y)
      }
    val ink = Colors.alpha(if (neon || icon != null) Color.WHITE else letters, if(theme.mixed)1f else 0.94f)
    if (neon) pen.fillGlow(c, letter, ink, color, 6f) else pen.fillPath(c, letter, ink)
    if(!theme.mixed)pen.inner(c, letter, 0f, 1.2f, 1f, Colors.alpha(Color.BLACK, 0.35f))
    c.restore()
  }

  private fun keyBox(select: Boolean): RectF {
    val at = layout.labelCenter(if (select) layout.select else layout.start, layout.nameGap)
    return bounds(if (select) layout.selectPath else layout.startPath).apply { union(RectF(at.x - 48, at.y - 22, at.x + 48, at.y + 22)) }
  }

  private fun paintKey(c: Canvas, pen: Pen, select: Boolean, down: Boolean) {
    val l = layout
    val center = if (select) l.select else l.start
    val disconnecting = select && selectDisconnects && l.kind != PadLayout.Kind.CONSOLE
    // BACK and DISCONNECT are the red key that leaves, as on the iPhone and the Remote.
    val closing = select && (selectCloses || selectDisconnects) && l.kind != PadLayout.Kind.CONSOLE
    // Before a game is joined SELECT is SCAN QR: lime rubber with a QR viewfinder moulded into its
    // cap, a light round its well (Kaan, 18 Dec 2026: the scan key on the controller, more noticeable).
    val scanning = select && scansOnSelect && !closing && l.kind != PadLayout.Kind.CONSOLE
    val entering = !select && scansOnSelect && l.kind != PadLayout.Kind.CONSOLE
    val path = if (select) l.selectPath else l.startPath
    paintRubber(c, pen, path, down, if (closing) Colors.hex("#d93a3f") else if (scanning) Kit.scanLime else theme.rubber)
    if (scanning) Kit.scanCap(c, pen, center, l.pillThickness, l.pillAngle, down)
    if (closing) Kit.leaveMark(c, pen, center, l.pillThickness * .27f, disconnecting, down)
    // Printed flat on the plastic in one ink, all at one size, below the key's well along its lean
    // (Kaan, 18 Dec 2026: the embossed names had "a weird effect").
    val at = l.labelCenter(center, l.nameGap)
    val word = if (disconnecting) "DISCONNECT" else if (closing) "BACK" else if (scanning) "SCAN QR" else if (entering) "ENTER CODE" else if (select) "SELECT" else "START"
    val size = if (disconnecting) 9f else l.keyNameSize
    // Printed in the phone's language like SCAN QR and ENTER CODE, as on iPhone; [word] stays the English slot.
    val shown = L10n.upper(if (disconnecting) tr("DISCONNECT") else if (closing) tr("BACK") else if (scanning) tr("SCAN QR") else if (entering) tr("ENTER CODE") else if (select) tr("SELECT") else tr("START"))
    val label = Pen.glyphsFit(shown, word, Fonts.rounded(700), size, 0f, 0f, tracking = 0.5f)
    label.transform(Matrix().apply { postRotate(l.pillAngle); postTranslate(at.x, at.y) })
    printName(c, pen, label, theme.print)  // the key turns red for BACK and DISCONNECT; red print vanished on dark and mid-tone finishes
  }

  private fun paintRubber(c: Canvas, pen: Pen, path: Path, down: Boolean, tint: Int = theme.rubber) {
    val b = bounds(path)
    val base = if (down) Colors.shade(tint, -0.2f) else tint
    // A key sits in its well: a short contact shadow, not a float above the shell.
    pen.drop(c, path, 0f, if (down) 0.5f else 1.5f, if (down) 1.5f else 2.5f, Colors.alpha(Color.BLACK, 0.45f))
    pen.linear(c, path, intArrayOf(Colors.shade(base, 0.3f), base, Colors.shade(base, -0.2f)), 0f, b.top, 0f, b.bottom)
    pen.inner(c, path, 0f, 2f, 2f, Colors.alpha(Color.WHITE, if (down) 0.1f else 0.35f))
    if (down) Kit.heldLight(c, pen, path, tint)
  }

  private fun paintMenu(c: Canvas, pen: Pen, down: Boolean) {
    val r = layout.menuRadius
    val cen = layout.menu
    paintRubber(c, pen, layout.circle(cen, r), down)
    // A gear, engraved.
    val gear = Path()
    val teeth = 8
    val outer = r * 0.62f
    val inner = r * 0.46f
    for (i in 0 until teeth * 2) {
      val a = i * PI / teeth - PI / 2
      val rr = if (i % 2 == 0) outer else inner
      val a1 = a - PI / teeth * 0.36
      val a2 = a + PI / teeth * 0.36
      val x1 = cen.x + cos(a1).toFloat() * rr
      val y1 = cen.y + sin(a1).toFloat() * rr
      if (i == 0) gear.moveTo(x1, y1) else gear.lineTo(x1, y1)
      gear.lineTo(cen.x + cos(a2).toFloat() * rr, cen.y + sin(a2).toFloat() * rr)
    }
    gear.close()
    gear.addCircle(cen.x, cen.y, r * 0.2f, Path.Direction.CW)
    pen.fillEvenOdd(c, gear, Colors.shade(theme.print, 0.25f))
  }

  private fun paintStick(c: Canvas, pen: Pen, i: Int, moved: Boolean) {
    val cen = (if (i == 0) layout.leftStick else layout.rightStick) ?: return
    paintStickCap(c, pen, cen, layout.stickCap, pressed.buttons[10 + i] > .5, moved)
  }
  /** A stick's cap of radius [r] at [cen] (the sprite carries it along its travel); [held] lights its click. */
  private fun paintStickCap(c: Canvas, pen: Pen, cen: P, r: Float, held: Boolean, moved: Boolean) {
    val circle = layout.circle(cen, r)
    pen.drop(c, circle, 0f, 7f, 10f, Colors.alpha(Color.BLACK, 0.6f))
    val s = theme.stick
    pen.radial(c, circle, intArrayOf(Colors.shade(s, 1.2f), Colors.shade(s, 0.3f), s), cen.x - r * 0.25f, cen.y - r * 0.35f, r * 1.3f)
    // The concave top with its grip ring.
    val top = layout.circle(cen, r * 0.7f)
    pen.radial(c, top, intArrayOf(Colors.shade(s, -0.3f), Colors.shade(s, 0.6f)), cen.x, cen.y - r * 0.1f, r * 0.75f)
    pen.inner(c, top, 0f, 3f, 4f, Colors.alpha(Color.BLACK, 0.7f))
    val ticks = Path()
    for (k in 0 until 24) {
      val a = k * PI / 12
      ticks.moveTo(cen.x + cos(a).toFloat() * r * 0.74f, cen.y + sin(a).toFloat() * r * 0.74f)
      ticks.lineTo(cen.x + cos(a).toFloat() * r * 0.94f, cen.y + sin(a).toFloat() * r * 0.94f)
    }
    pen.stroke(c, ticks, Colors.alpha(Color.WHITE, 0.08f), 1.4f)
    theme.stickRim?.let {pen.stroke(c,circle,it,2.5f)}
    val glow = theme.controlAccent.firstOrNull()
    if (held) Kit.heldLight(c, pen, circle, s)
    if (moved && glow != null) pen.stroke(c, circle, glow, 3f, glow, 12f)
  }

  /** The gold Get Pro key in its moulded well; [k] scales it (2 on the upright console, whose units are smaller on screen). */
  private fun paintPro(c: Canvas, pen: Pen, box: RectF, k: Float = 1f) {
    val well=RectF(box).apply { inset(-7f*k,-6f*k) }
    recess(c,pen,Path().apply { addRoundRect(well,well.height()/2,well.height()/2,Path.Direction.CW) },theme.dpadRecess,.9f)
    val r=RectF(box).apply { if(proDown)offset(0f,2f*k) }
    val path=Path().apply { addRoundRect(r,r.height()/2,r.height()/2,Path.Direction.CW) }
    pen.drop(c,path,0f,(if(proDown)1f else 4f)*k,(if(proDown)2f else 7f)*k,Colors.alpha(Color.BLACK,.45f))
    pen.linear(c,path,intArrayOf(Colors.hex("#fff1a8"),Colors.hex("#ffd23f"),Colors.hex("#ffa000")),0f,r.top,0f,r.bottom,floatArrayOf(0f,.45f,1f))
    pen.inner(c,path,0f,2f*k,2f*k,Colors.alpha(Color.WHITE,if(proDown).2f else .7f))
    pen.inner(c,path,0f,-3f*k,4f*k,Colors.alpha(Colors.hex("#8a4b00"),.45f))
    // The star is drawn, not translated, and Pro is a name: ★ PRO is as before. GET PRO is the Pro
    // page's own translation, shrunk evenly to stay inside the pill clear of its round ends (English as before).
    // Star and lettering ink sit dead centre on the moved face.
    val word=if(proActive)Pen.glyphs("★ PRO",Fonts.rounded(900),20f*k,r.centerX(),r.centerY())
      else pillWord("★ "+L10n.upper(tr("GET PRO")),"★ GET PRO",17f*k,r,max(12f*k,r.height()*.32f))
    pen.fillPath(c,word,Colors.hex("#4a2a00"))
  }

  /** [text]'s ink centred on pill [r], shrunk evenly (only outside English) to the pill's width less [end] at each round end. */
  private fun pillWord(text: String, english: String, size: Float, r: RectF, end: Float): Path {
    val typeface=Fonts.rounded(900)
    val ink=RectF().also { Pen.glyphs(english,typeface,size,0f,0f).computeBounds(it,true) }.width()
    val room=r.width()-2*end
    return Pen.glyphsFit(text,english,typeface,size,r.centerX(),r.centerY(),slack=if(ink>0f&&room>0f)room/ink else 1.15f)
  }

  /** WEBSITE / APP (its own teal, white lettering), SHARE or LANGUAGE (the look's rubber), each in a moulded well like Get Pro's. [k] scales it. */
  private fun paintLinkKey(c: Canvas, pen: Pen, box: RectF, website: Boolean, down: Boolean, k: Float = 1f, language: Boolean = false) {
    val well=RectF(box).apply { inset(-7f*k,-6f*k) }
    recess(c,pen,Path().apply { addRoundRect(well,well.height()/2,well.height()/2,Path.Direction.CW) },theme.dpadRecess,.9f)
    val r=RectF(box).apply { if(down)offset(0f,2f*k) }
    val path=Path().apply { addRoundRect(r,r.height()/2,r.height()/2,Path.Direction.CW) }
    val base=if(website)Colors.hex(DesktopLink.TEAL) else theme.rubber
    // Dark print on a light look's rubber.
    val print=if(!website&&(Color.red(base)*299+Color.green(base)*587+Color.blue(base)*114)/1000>150)Colors.hex("#2a2410") else Color.WHITE
    pen.drop(c,path,0f,(if(down)1f else 3f)*k,(if(down)2f else 5f)*k,Colors.alpha(Color.BLACK,.45f))
    pen.linear(c,path,intArrayOf(Colors.shade(base,if(down).05f else .28f),Colors.shade(base,if(down)-.2f else 0f),Colors.shade(base,-.3f)),0f,r.top,0f,r.bottom,floatArrayOf(0f,.5f,1f))
    pen.inner(c,path,0f,2f*k,2f*k,Colors.alpha(Color.WHITE,if(down).1f else .35f))
    if (language) {
      val x = r.left + 21*k
      val y = r.centerY()+k
      val globe = Path().apply {
        addCircle(x,y,8*k,Path.Direction.CW)
        addOval(x-3.5f*k,y-8*k,x+3.5f*k,y+8*k,Path.Direction.CW)
        moveTo(x-8*k,y); lineTo(x+8*k,y)
      }
      pen.stroke(c,globe,print,1.4f*k)
      val label = Pen.glyphsInside(L10n.upper(tr("Language")),Fonts.rounded(900),13*k,r.centerX()+10*k,y,r.width()-50*k,r.height()*.42f)
      pen.fillPath(c,label,print)
      return
    }
    // Every language, English included: the word's ink shrinks evenly about the key's centre (k
    // lower, as the keys always drew it) into a smaller room clear of the round ends; 12 is its largest.
    val room=layout.linkInkRoom(website,r.width(),r.height())
    val word=Pen.glyphsInside(L10n.upper(if(website)tr("WEBSITE / APP") else tr("SHARE")),Fonts.rounded(900),12f*k,r.centerX(),r.centerY()+k,room.x,room.y)
    pen.fillPath(c,word,print)
  }

  private fun paintLight(c: Canvas, pen: Pen, state: Light) {
    val r = lightRect
    val color = state.color
    val dot = Path().apply { addOval(r, Path.Direction.CW) }
    if (state != Light.OFF) pen.drop(c, dot, 0f, 0f, 10f, color)
    pen.radial(c, dot, intArrayOf(Colors.shade(color, 0.6f), color, Colors.shade(color, -0.4f)), r.centerX() - 2, r.centerY() - 2, r.width())
    pen.inner(c, dot, 0f, 1f, 1.5f, Colors.alpha(Color.BLACK, 0.5f))
  }

  // One body-only pass beneath every fitting, control and child LCD.
  internal var bodyEffectsVisible = true
  private val effectsOn get() = animation && theme.fx != PadTheme.FX.NONE && ValueAnimator.areAnimatorsEnabled()

  private fun drawBodyEffects(c: Canvas) {
    if (!bodyEffectsVisible) return
    val time = now()
    val shell = Path(layout.bodyPath()).apply { transform(mapping) }
    val pass = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
    c.clipPath(shell)
    var animating = false
    // Polished metal's light, still or following the tilt, above the body and beneath every fitting.
    if (theme.texture == PadTheme.Texture.METAL) { c.save(); c.concat(mapping); LookPattern.metal(c, RectF(0f, 0f, layout.width, layout.height), layout.bodyPath(), theme, shine); c.restore() }
    if (effectsOn) {
      FinishPaint.body(c, shell, theme, width.toFloat(), height.toFloat(), time / 1000f)
      FinishPaint.shell(c, shell, theme, width.toFloat(), height.toFloat(), time, density, mapping, layout.width, shine)
      animating = layout.practiceGlass == null
    }
    // Before a game the one light is SCAN QR's ([drawScanRing]); otherwise the face buttons light in turn.
    if (attract && !scanRingShown && ValueAnimator.areAnimatorsEnabled()) { drawAttract(c, time); animating = true }
    c.restoreToCount(pass)
    if (animating && isShown) postInvalidateOnAnimation()
  }

  /** The shell and its flaps in view pixels, with the layout and mapping it was made for. */
  private var pressOutline: Triple<PadLayout, String, Path>? = null
  /**
   * A press's light (sparks and pixel bits), as iPhone's PadStack.pressLight (Kaan, 21 Dec 2026:
   * "when I press a button - the effects should radiate from under the buttons - over the
   * controller - ... includin the buttonpad"): it starts under the pressed cap and spreads over
   * the wells, the button pad and the shell, inside the shell and its flaps; every cap and the
   * screen are drawn over it.
   */
  private fun drawPressLight(c: Canvas) {
    if (bursts.isEmpty() && pixelBursts.count == 0) return
    val time = now()
    val placed = mapping.toShortString()
    val outline = pressOutline?.takeIf { it.first === layout && it.second == placed }?.third
      ?: glowSilhouette().fold(Path()) { all, part -> all.apply { op(part, Path.Op.UNION) } }.apply { transform(mapping) }.also { pressOutline = Triple(layout, placed, it) }
    val pass = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
    c.clipPath(outline)
    var animating = false
    if (bursts.isNotEmpty()) { drawBursts(c, time); animating = true }
    if (pixelBursts.draw(c, time)) animating = true
    c.restoreToCount(pass)
    if (animating && isShown) postInvalidateOnAnimation()
  }

  /**
   * One light on the whole controller before a game, where the face buttons used to light in turn:
   * a lime light pipe round SCAN QR's well that breathes (steady when the system removes
   * animations). Drawn over the well and under the key; its centre line is the well's edge, so the
   * name printed below stays clear of it (Kaan, 18 Dec 2026).
   */
  private fun drawScanRing(c: Canvas, direct: Pen?) {
    val l = layout
    val out = Kit.SCAN_RING_OUT * 2
    val ring = l.pill(l.select, l.pillLength + out, l.pillThickness + out, l.pillAngle)
    // The glow shortens where the names had to come closer (PadLayout.scanGlow).
    val glow = l.scanGlow
    part(c, direct, "scan-ring:$glow", bounds(ring), Kit.scanRingMargin(glow), alpha = (Kit.scanRingAlpha(now()) * 255).roundToInt()) { cv, pen ->
      Kit.scanRingLight(cv, pen, ring, glow)
    }
    if (direct == null && ValueAnimator.areAnimatorsEnabled() && isShown) postInvalidateOnAnimation()
  }

  private fun drawAttract(c: Canvas, time: Long) {
    for ((n, position) in listOf(0, 1, 2, 3).withIndex()) {
      val part = partSending(FACE_IDS.getOrNull(position))
      val p = layout.facePositions[position] ?: part?.center?.p() ?: continue
      val since = (time - attractStart) / 1000f - (0.6f + n * 0.32f)
      if (since < 0) continue
      val phase = (since % 3.6f) / 3.6f
      val opacity = when {
        phase < 0.07f -> 0.9f * phase / 0.07f
        phase < 0.24f -> 0.9f * (1 - (phase - 0.07f) / 0.17f)
        else -> 0f
      }
      if (opacity <= 0.01f) continue
      val center = floatArrayOf(p.x, p.y).also { mapping.mapPoints(it) }
      val r = (part?.cap?.toFloat() ?: layout.faceButtonRadius) * scale
      val glow = capColour(part?.control?.color ?: position)
      fxPaint.reset()
      fxPaint.isAntiAlias = true
      fxPaint.shader = RadialGradient(center[0], center[1], r + 14 * density, intArrayOf(Colors.alpha(glow, opacity), Colors.alpha(glow, opacity * 0.6f), Color.TRANSPARENT), floatArrayOf(0f, r / (r + 14 * density), 1f), Shader.TileMode.CLAMP)
      c.drawCircle(center[0], center[1], r + 14 * density, fxPaint)
      fxPaint.shader = null
      fxPaint.color = Colors.alpha(Color.WHITE, 0.35f * opacity)
      c.drawCircle(center[0], center[1], r, fxPaint)
    }
  }

  /** A ring and a spray of sparks where a button was pressed (Pro effects). */
  private fun burst(x: Float, y: Float, color: Int, radius: Float) {
    if (!effectsOn) return
    val crystal = theme.fx == PadTheme.FX.CRYSTAL
    val count = if (crystal) 10 else 18
    val sparks = List(count) {
      val a = Random.nextFloat() * 2 * PI.toFloat()
      val d = Random.nextFloat() * radius
      val dir = Random.nextFloat() * 2 * PI.toFloat()
      val speed = radius * 4 + (Random.nextFloat() * 2 - 1) * radius * 2
      floatArrayOf(x + cos(a) * d, y + sin(a) * d, cos(dir) * speed, sin(dir) * speed, Random.nextFloat() * 0.08f)
    }
    bursts.add(Burst(x, y, color, radius, now(), theme.fx == PadTheme.FX.AFTERGLOW, sparks))
    invalidate()
  }

  private fun drawBursts(c: Canvas, time: Long) {
    val iterator = bursts.iterator()
    while (iterator.hasNext()) {
      val b = iterator.next()
      val age = (time - b.start) / 1000f
      if (age > 1.3f) { iterator.remove(); continue }
      val duration = if (b.long) 1.1f else 0.4f
      val k = min(1f, age / duration)
      val eased = 1 - (1 - k).pow(2)
      val grow = 1 + (if (b.long) 1.6f else 1f) * eased
      val crystal = !b.long && theme.fx == PadTheme.FX.CRYSTAL
      for (s in b.sparks) {
        val t = age - s[4]
        if (t < 0 || t > 0.45f) continue
        val alpha = max(0f, 1 - 2.2f * t)
        val size = max(0f, (if (crystal) 0.5f else 0.35f) - 0.6f * t) * 24 * density / 2
        if (alpha <= 0 || size <= 0) continue
        val px = s[0] + s[2] * t
        val py = s[1] + s[3] * t
        fxPaint.reset()
        fxPaint.isAntiAlias = true
        if (Build.VERSION.SDK_INT >= 29) fxPaint.blendMode = BlendMode.PLUS else fxPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        fxPaint.shader = RadialGradient(px, py, size, intArrayOf(Colors.alpha(b.color, alpha), Colors.alpha(b.color, 0f)), null, Shader.TileMode.CLAMP)
        c.drawCircle(px, py, size, fxPaint)
      }
      fxPaint.shader = null
      fxPaint.xfermode = null
    }
  }

  private fun burst(button: Int) {
    if (!effectsOn) return
    partSending(GamepadParts.BUTTONS.getOrNull(button))?.let { return burstPart(it) }
    if (button < 4) {
      val position = intArrayOf(2, 1, 3, 0)[button]
      val p = layout.facePositions[position] ?: return
      val center = floatArrayOf(p.x, p.y).also { mapping.mapPoints(it) }
      burst(center[0], center[1], menuIcon(position)?.cap ?: theme.buttons[position], layout.faceButtonRadius * scale)
    } else if (button < 8) {
      val glow = theme.accent.firstOrNull() ?: return
      val left = button % 2 == 0
      val at = if (button >= 6 && layout.innerTriggers) bounds(layout.innerTriggerPath(left)).let { P(it.centerX(), it.centerY()) }
      else layout.shoulderLabel(left, button >= 6)
      val p = floatArrayOf(at.x, at.y).also { mapping.mapPoints(it) }
      burst(p[0], p[1], glow, 18 * scale)
    }
  }

  // Touch

  override fun onInterceptTouchEvent(ev: MotionEvent) = true

  private fun design(x: Float, y: Float): P {
    val a = floatArrayOf(x, y)
    inverse.mapPoints(a)
    return P(a[0], a[1])
  }

  private fun onScreen(x: Float, y: Float) = x >= screen.left && x <= screen.right && y >= screen.top && y <= screen.bottom

  private val saysDisconnect get() = selectDisconnects && !menuPad
  private val leaveDown get() = touches.values.any { it.target == Target.Leave }

  private fun target(x: Float, y: Float) = keyAt(x, y).let { if (it == Target.Button(8) && saysDisconnect) Target.Leave else it }
  private fun keyAt(x: Float, y: Float): Target? {
    if(compactLeave.visibility==VISIBLE && x>=compactLeave.left && x<compactLeave.right && y>=compactLeave.top && y<compactLeave.bottom)return Target.Button(8)
    if (onScreen(x, y)) return Target.Screen
    val p = design(x, y)
    val l = layout
    if (showsCartridge && l.cartridgeHit.contains(p)) return Target.Practice
    if (l.parts != null) {
      // A built controller's targets: part buttons, then MENU, SELECT, START and L2 and R2 beside
      // the screen, then D-pads and sticks, then the shoulder row (the browser controller's order).
      val hit = GamepadParts.hit(l.partTargets, GamepadParts.Pt(p.x.toDouble(), p.y.toDouble())) ?: return null
      val c = hit.control
      return when {
        c?.kind == "button" -> Target.PartButton(c.id)
        c?.kind == "stick" -> Target.Stick(if (c.sends == "stick.right") 1 else 0)
        c != null -> Target.PartDpad(c.id)
        hit.id == "options" -> Target.Menu
        else -> GamepadParts.buttonIndex(hit.id).takeIf { it >= 0 }?.let { Target.Button(it) }
      }
    }
    fun within(c: P?, r: Float) = c != null && hypot(p.x - c.x, p.y - c.y) <= r
    l.languageKey?.let {
      val hx = l.languageSize.x/2 + 5*l.linkScale
      val hy = l.languageSize.y/2 + 8*l.linkScale
      if (RectF(it.x-hx, it.y-hy, it.x+hx, it.y+hy).contains(p.x,p.y)) return Target.Language
    }
    if (!console && l.menuHit(16,44 * resources.displayMetrics.density).contains(p)) return Target.Menu
    l.proKey?.let { val hx=l.proSize.x/2+12*l.proScale;val hy=l.proSize.y/2+12*l.proScale;if(RectF(it.x-hx,it.y-hy,it.x+hx,it.y+hy).contains(p.x,p.y))return Target.Pro }
    // The two link keys share a row: each takes its own half of the plastic between them.
    val ks=l.linkScale
    l.websiteKey?.let { val hy=l.websiteSize.y/2+6*ks;if(RectF(it.x-l.websiteSize.x/2-10*ks,it.y-hy,it.x+l.websiteSize.x/2+2*ks,it.y+hy).contains(p.x,p.y))return Target.Website }
    l.shareKey?.let { val hy=l.shareSize.y/2+6*ks;if(RectF(it.x-l.shareSize.x/2-2*ks,it.y-hy,it.x+l.shareSize.x/2+10*ks,it.y+hy).contains(p.x,p.y))return Target.Share }
    if (l.contactBox?.contains(p) == true) return Target.Contact
    listOf(l.leftStick, l.rightStick).forEachIndexed { i, c -> if (within(c, l.stickWell * if(l.compact != null) 1f else 1.15f)) return Target.Stick(i) }
    for (position in 0 until 4) if (within(l.facePositions[position], l.faceButtonRadius * l.faceReach)) return Target.Button(faceIndex(position))
    if (l.dpadTakes(p, 44*resources.displayMetrics.density)) return Target.Dpad
    if (l.hasSelect && l.menuHit(8,44 * resources.displayMetrics.density).contains(p)) return Target.Button(8)
    if (l.hasStart && l.menuHit(9,44 * resources.displayMetrics.density).contains(p)) return Target.Button(9)
    if (l.innerTriggers) for (left in listOf(true, false)) {
      if (bounds(l.innerTriggerPath(left)).apply { inset(-10f, -10f) }.contains(p.x, p.y)) return Target.Button(if (left) 6 else 7)
    }
    if (!l.hasShoulders) return null
    // Over the grips' tops, generous toward the screen edges.
    for (left in listOf(true, false)) {
      if (l.triggers && l.triggerStyle == PadLayout.Triggers.STACKED && l.shoulderHit(left, true).contains(p)) return Target.Button(if (left) 6 else 7)
      if (l.shoulderHit(left, false).contains(p)) return Target.Button(if (left) 4 else 5)
    }
    return null
  }

  private fun menuDirections(set: Set<Int>, touch: Touch): Set<Int> {
    val (out, vertical) = menuDirections(set, touch.vertical)
    touch.vertical = vertical
    return out
  }
  private fun directions(touch: Touch, center: P, arm: Float): Set<Int> {
    val p = design(touch.x,touch.y)
    val dx = p.x-center.x; val dy = p.y-center.y
    val previous = touch.sector
    val threshold = if (previous != null) .14f else if (layout.compact != null) .2f else .16f
    if (hypot(dx,dy) <= arm * threshold) { touch.sector = null; return emptySet() }
    val angle = Pen.angleDeg(dx,dy)
    if (menuPad) return dpadDirections(angle,true)
    if (previous != null && abs(Motion.wrapDegrees(angle.toDouble() - previous*45)) <= 26) return dpadDirections(previous*45f,false)
    touch.sector = (angle/45f).roundToInt()
    return dpadDirections(angle,false)
  }

  /** A stick's centre and how far a thumb moves it to full push: the built-in one or a part's. */
  private fun stickGeometry(i: Int): Pair<P, Float>? {
    partStick(i)?.let { return it.center.p() to it.radius!!.toFloat() }
    val c = (if (i == 0) layout.leftStick else layout.rightStick) ?: return null
    return c to layout.stickWell
  }
  /** Whether a stick clicks (L3 or R3) when tapped. */
  private fun stickClicks(i: Int) = layout.parts?.let { partStick(i)?.control?.press != null } ?: (layout.compact == null)
  private fun stick(i: Int, x: Float, y: Float): FloatArray {
    val (c, radius) = stickGeometry(i) ?: return floatArrayOf(0f, 0f)
    val p = design(x, y)
    return touchStickVector(p.x - c.x, p.y - c.y, radius)
  }

  private fun Touch.quiet(x:Float,y:Float):Boolean {
    val start=landing ?: return false
    val point=design(x,y)
    return hypot(point.x-start.x,point.y-start.y) <= slop
  }
  private fun screenTouch(action: Int, x: Float, y: Float) = screen.touch(action, x - screen.left, y - screen.top)

  override fun onTouchEvent(e: MotionEvent): Boolean {
    // The key that closes the settings takes this pad off the screen while it is still going down, and Android tells
    // the pad when it lifts, too. By then the wheel or the flight stick speaks to the game: a lift that said "nothing
    // is held" would put its throttle to zero.
    if (!isAttachedToWindow) return false
    when (e.actionMasked) {
      MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
        val i = e.actionIndex
        val x = e.getX(i)
        val y = e.getY(i)
        val t = target(x, y)
        if (t != null) {
          if (t == Target.Menu) {
            menuDown = true
            PressFeedback.press(context, Haptics.Kind.SMALL)
          }
          if (t == Target.Leave || t == Target.Practice) PressFeedback.press(context, Haptics.Kind.SMALL)
          if (t == Target.Language) { languageDown = true; PressFeedback.press(context,Haptics.Kind.SMALL) }
          if (t == Target.Pro) { proDown = true; PressFeedback.press(context,Haptics.Kind.BUTTON) }
          if (t == Target.Website || t == Target.Share) { if (t == Target.Website) websiteDown = true else shareDown = true; PressFeedback.press(context,Haptics.Kind.BUTTON) }
          if (t == Target.Contact) PressFeedback.press(context, Haptics.Kind.SMALL)
          if (t == Target.Screen) screenTouch(0, x, y)
          val touch = Touch(t,x,y,e.eventTime)
          if (t is Target.Button && t.index in 6..7 && feel.analogTrigger) touch.triggerY = design(x,y).y
          if (t is Target.Stick) {
            touch.tick = feel.centerTick
            if (t.index == 0 && layout.parts == null && feel.relativeStick) layout.leftStick?.let { c ->
              val at = design(x,y)
              if (hypot(at.x-c.x,at.y-c.y) <= layout.stickWell * .35f) touch.origin = at
            }
            if (touches.values.any { (it.target as? Target.Stick)?.index == t.index }) return true
            val previous = lastTap.remove(t.index)
            if (stickClicks(t.index)) stickGeometry(t.index)?.let { (center,radius) ->
              val start=design(x,y)
              if (touch.origin!=null || hypot(start.x-center.x,start.y-center.y)<=radius*.20f) {
                touch.landing=start;touch.slop=radius*.04f
                touch.held = previous != null && e.eventTime - previous <= 300
              }
            }
            if (touch.held) pulses.remove(10+t.index)
          }
          touches[e.getPointerId(i)] = touch
        }
      }
      MotionEvent.ACTION_MOVE -> {
        for (i in 0 until e.pointerCount) {
          val id = e.getPointerId(i)
          val touch = touches[id] ?: continue
          val x = e.getX(i)
          val y = e.getY(i)
          if (touch.landing != null && (!touch.quiet(x,y) || (0 until e.historySize).any { h ->
              !touch.quiet(e.getHistoricalX(i,h),e.getHistoricalY(i,h))
          })) touch.landing = null
          when (val tg = touch.target) {
            is Target.Button -> if (tg.index < 4) {
              // Roll across the face buttons; slide off to let go.
              val next = target(x, y)
              if (next is Target.Button && next.index < 4) touch.target = next
              else {
                val c = layout.facePositions[intArrayOf(2, 1, 3, 0)[tg.index]]
                val p = design(x, y)
                if (c != null && hypot(p.x - c.x, p.y - c.y) > layout.faceButtonRadius * 2.2f) { touches.remove(id); continue }
              }
            }
            Target.Dpad -> {
              val p = design(x, y)
              if (hypot(p.x - layout.dpad.x, p.y - layout.dpad.y) > layout.dpadArm * 2.2f) { touches.remove(id); continue }
            }
            is Target.PartButton -> {
              // Roll across the parts' buttons; slide off to let go.
              val next = target(x, y)
              if (next is Target.PartButton) touch.target = next
              else {
                val c = partControl(tg.id); val p = design(x, y)
                if (c != null && hypot(p.x - c.center.x.toFloat(), p.y - c.center.y.toFloat()) > c.cap!!.toFloat() * 2.2f) { touches.remove(id); continue }
              }
            }
            is Target.PartDpad -> {
              val c = partControl(tg.id); val p = design(x, y)
              if (c != null && hypot(p.x - c.center.x.toFloat(), p.y - c.center.y.toFloat()) > c.arm!!.toFloat() * 2.2f) { touches.remove(id); continue }
            }
            Target.Screen -> screenTouch(1, x, y)
            else -> {}
          }
          touch.x = x
          touch.y = y
        }
      }
      MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
        val i = e.actionIndex
        val x = e.getX(i)
        val y = e.getY(i)
        touches.remove(e.getPointerId(i))?.let { touch -> release(touch, x, y, e.eventTime) }
      }
      MotionEvent.ACTION_CANCEL -> {
        for (touch in touches.values) cancelTouch(touch)
        touches.clear()
      }
    }
    update(e.eventTime.toDouble())
    return true
  }

  private fun cancelTouch(touch: Touch) {
    if (touch.target == Target.Screen) screen.touch(3, 0f, 0f)
    if (touch.target == Target.Menu) menuDown = false
    if (touch.target == Target.Language) languageDown = false
    if (touch.target == Target.Pro) proDown = false
    if (touch.target == Target.Website) websiteDown = false
    if (touch.target == Target.Share) shareDown = false
  }

  private fun release(touch: Touch, x: Float, y: Float, end: Long) {
    val tg = touch.target
    if (tg == Target.Menu) {
      menuDown = false
      if (target(x, y) == Target.Menu) post { onMenu() }
    }
    if (tg == Target.Practice && target(x, y) == Target.Practice) post { onPractice() }
    if (tg == Target.Leave && target(x, y) == Target.Leave) post { onDisconnect() }
    if (tg == Target.Language) { languageDown = false; if (target(x,y) == Target.Language) post { onLanguage() } }
    if (tg == Target.Pro) { proDown = false; if(target(x,y)==Target.Pro)post { onPro() } }
    if (tg == Target.Website) { websiteDown = false; if(target(x,y)==Target.Website)post { onWebsite() } }
    if (tg == Target.Share) { shareDown = false; if(target(x,y)==Target.Share)post { onShare() } }
    if (tg == Target.Contact && target(x, y) == Target.Contact) post { onContact() }
    if (tg == Target.Screen) screenTouch(2, x, y)
    // A quick tap on a stick clicks it (L3 / R3).
    if (tg is Target.Stick && !touch.held && end - touch.began < 220 && touch.quiet(x,y)) {
      lastTap[tg.index] = end
      pulses[10 + tg.index] = now() + 90
      later.after(100) { update() }
    }
  }

  /** Each part D-pad's held directions, for its press feel and sparks. */
  private var partDirs = mapOf<String, Set<Int>>()
  /** Part buttons without a gamepad button, pressed for a moment (accessibility). */
  private val partPulses = HashMap<String, Long>()
  private fun update(at: Double? = null) {
    val c = Controls(at = at)
    val dirs = HashSet<Int>()
    val sticksNow = arrayOf(floatArrayOf(0f, 0f), floatArrayOf(0f, 0f))
    val extrasNow = HashSet<String>()
    val dirsNow = HashMap<String, MutableSet<Int>>()
    // A second D-pad that steers the right stick: a full push in the pressed directions.
    var pushX = 0f; var pushY = 0f
    for (touch in touches.values) {
      when (val tg = touch.target) {
        is Target.Button -> {
          val value = touch.triggerY?.let { (1.0 - (design(touch.x,touch.y).y-it)/100).coerceIn(0.0,1.0) } ?: 1.0
          c.buttons[tg.index] = max(c.buttons[tg.index],value)
        }
        is Target.PartButton -> { val i = GamepadParts.buttonIndex(partControl(tg.id)?.sends); if (i >= 0) c.buttons[i] = 1.0 else extrasNow += tg.id }
        is Target.PartDpad -> partControl(tg.id)?.let { pad ->
          val set = directions(touch, pad.center.p(), pad.arm!!.toFloat())
          dirsNow.getOrPut(pad.id) { HashSet() }.addAll(set)
          if (pad.sends == "stick.right") for (d in set) when (d) { 12 -> pushY -= 1; 13 -> pushY += 1; 14 -> pushX -= 1; 15 -> pushX += 1 }
          else dirs.addAll(set)
        }
        Target.Dpad -> {
          val set = directions(touch, layout.dpad, layout.dpadArm)
          dirs.addAll(if (menuPad) menuDirections(set, touch) else set)
        }
        is Target.Stick -> {
          if (touch.held) c.buttons[10+tg.index] = 1.0
          val v = if (touch.landing != null) floatArrayOf(0f,0f) else touch.origin?.let { c ->
            val at = design(touch.x,touch.y)
            touchStickVector(at.x-c.x,at.y-c.y,layout.stickWell)
          } ?: stick(tg.index, touch.x, touch.y)
          if (touch.tick) {
            if (hypot(v[0],v[1]) > .5f) touch.away = true
            if (touch.away && v[0]==0f && v[1]==0f) { touch.away = false; haptics.tick() }
          }
          sticksNow[tg.index] = v
          c.axes[tg.index * 2] = v[0].toDouble()
          c.axes[tg.index * 2 + 1] = v[1].toDouble()
        }
        else -> {}
      }
    }
    val time = now()
    pulses.entries.removeAll { it.value <= time }
    for (i in pulses.keys) c.buttons[i] = 1.0
    for (i in keyHolds.values) c.buttons[i] = 1.0
    for (i in dirs) c.buttons[i] = 1.0
    for (i in pulses.keys.filter { it >= 12 }) dirs.add(i)
    for (i in listOf(12,14)) if (c.buttons[i] > 0 && c.buttons[i+1] > 0) {
      c.buttons[i] = 0.0; c.buttons[i+1] = 0.0; dirs.remove(i); dirs.remove(i+1)
    }
    partPulses.entries.removeAll { it.value <= time }
    extrasNow += partPulses.keys
    if (pushX != 0f || pushY != 0f) { val m = max(1f, hypot(pushX, pushY)); c.axes[2] = (pushX / m).toDouble(); c.axes[3] = (pushY / m).toDouble() }
    if (layout.parts != null) {
      // Each part D-pad presses with the D-pad's own feel, and throws its sparks from its own arm.
      var fresh = false
      for ((id, set) in dirsNow) for (d in set - (partDirs[id] ?: emptySet())) {
        fresh = true
        if (pixelFX != PixelFX.OFF) partControl(id)?.let { pad ->
          val at = pad.center.p().at(when (d) { 12 -> -90f; 13 -> 90f; 14 -> 180f; else -> 0f }, pad.arm!!.toFloat() * .72f)
          val point = floatArrayOf(at.x, at.y).also { mapping.mapPoints(it) }
          pixelBursts.emit(point[0], point[1], theme.buttons[PixelBurst.dpadColour(d)], pixelFX, max(.5f * density, scale), now())
        }
      }
      if (fresh) PressFeedback.press(context, Haptics.Kind.DPAD)
      partDirs = dirsNow
    }
    // Feel and look follow the change.
    if (dirs != dpadDirections) {
      if (layout.parts == null && (dirs - dpadDirections).isNotEmpty()) PressFeedback.press(context, Haptics.Kind.DPAD)
      if (layout.parts == null) (dirs - dpadDirections).forEach(::pixelBurst)
      dpadDirections = dirs
    }
    var pressedKey = false
    for (i in 0 until 12) {
      val down = c.buttons[i] > 0.5
      if (down == pressed.buttons[i] > 0.5) continue
      if (down) { PressFeedback.press(context, if (i < 4) Haptics.Kind.BUTTON else if (i < 8) Haptics.Kind.SHOULDER else Haptics.Kind.SMALL); pressedKey = true }
      else if (i < 4) haptics.play(Haptics.Kind.RELEASE)
      if (down) { burst(i); pixelBurst(i) }
    }
    // Part buttons with no gamepad button of their own: held in control order, pressed with a
    // button's sound and vibration, and lit with its burst and sparks.
    val extras = layout.parts?.controls?.filter { it.kind == "button" && it.sends == null && it.id in extrasNow }?.map { it.id } ?: emptyList()
    val freshExtras = extras.filter { it !in heldParts }
    if (freshExtras.isNotEmpty()) {
      if (!pressedKey) PressFeedback.press(context, Haptics.Kind.BUTTON)
      for (id in freshExtras) partControl(id)?.let { burstPart(it); pixelBurstPart(it) }
    } else if (extras.size < heldParts.size) haptics.play(Haptics.Kind.RELEASE)
    val extrasChanged = extras != heldParts
    heldParts = extras
    for (i in 0..1) {
      val was = stickValues[i]
      val now = sticksNow[i]
      if (was[0] == now[0] && was[1] == now[1]) continue
      val wasEdge = hypot(was[0], was[1]) > 0.97f
      val isEdge = hypot(now[0], now[1]) > 0.97f
      if (isEdge && !wasEdge) haptics.play(Haptics.Kind.EDGE)
      if (was[0] == 0f && was[1] == 0f && (now[0] != 0f || now[1] != 0f)) haptics.play(Haptics.Kind.RELEASE)
      stickValues[i] = now
    }
    pressed = c
    compactLeave.isPressed=leaveDown
    invalidate()
    onInput(c.copy())
    if (extrasChanged) onParts(extras)
  }

  /** The colour of a round button's light and sparks: one of the finish's four, or the D-pad's for dark rubber. */
  private fun capColour(position: Int) = if (position == GamepadParts.RUBBER) theme.dpad else theme.buttons[position]
  /** A part button's own burst and sparks, in its colour. */
  private fun burstPart(p: GamepadParts.Placed) {
    val point = floatArrayOf(p.center.x.toFloat(), p.center.y.toFloat()).also { mapping.mapPoints(it) }
    val color = capColour(p.control.color ?: 0)
    if (effectsOn) burst(point[0], point[1], color, p.cap!!.toFloat() * scale)
  }
  private fun pixelBurstPart(p: GamepadParts.Placed) {
    if (pixelFX == PixelFX.OFF) return
    val point = floatArrayOf(p.center.x.toFloat(), p.center.y.toFloat()).also { mapping.mapPoints(it) }
    pixelBursts.emit(point[0], point[1], capColour(p.control.color ?: 0), pixelFX, max(.5f * density, scale), now())
  }
  private fun pixelBurst(button: Int) {
    if(pixelFX == PixelFX.OFF) return
    partSending(GamepadParts.BUTTONS.getOrNull(button))?.let { return pixelBurstPart(it) }
    val l=layout
    val position=if(button in 0..3)intArrayOf(2,1,3,0)[button] else -1
    val color=if(position>=0)menuIcon(position)?.cap ?: theme.buttons[position] else if(button in 12..15)theme.buttons[PixelBurst.dpadColour(button)] else theme.accent.firstOrNull() ?: Color.WHITE
    val at=when {
      position>=0 -> l.facePositions[position]
      button in 6..7 && l.innerTriggers -> bounds(l.innerTriggerPath(button==6)).let { P(it.centerX(),it.centerY()) }
      button in 4..7 -> l.shoulderLabel(button%2==0,button>=6)
      button==8 -> l.select
      button==9 -> l.start
      button==10 -> l.leftStick ?: partStick(0)?.center?.p()
      button==11 -> l.rightStick ?: partStick(1)?.center?.p()
      button in 12..15 && l.hasDpad -> l.dpad.at(when(button){12 -> -90f;13 -> 90f;14 -> 180f;else -> 0f},l.dpadArm*.72f)
      button in 12..15 -> l.parts?.controls?.firstOrNull { it.kind == "dpad" }?.let { it.center.p().at(when(button){12 -> -90f;13 -> 90f;14 -> 180f;else -> 0f},it.arm!!.toFloat()*.72f) }
      else -> null
    } ?: return
    val point=floatArrayOf(at.x,at.y).also { mapping.mapPoints(it) }
    pixelBursts.emit(point[0],point[1],color,pixelFX,max(.5f*density,scale),now())
  }

  /** Shows buttons as pressed without sending input (screenshots of pressed states and effects). */
  /** Shows part buttons that have no gamepad button as held, without sending anything (captures and pixel checks). */
  fun showPartsHeld(ids: List<String>) { shownParts = ids.toSet(); invalidate() }
  fun showPressed(buttons: List<Int>) {
    if (16 in buttons) menuDown = true
    for (i in buttons) if (i in 0..15) pressed.buttons[i] = 1.0
    dpadDirections = buttons.filter { it in 12..15 }.toSet()
    for (i in buttons) { if (i in 0..11) burst(i); pixelBurst(i) }
    invalidate()
  }

  /** Releases only the demo keys, without sending game input. */
  fun showReleased(buttons: List<Int>) {
    if (16 in buttons) menuDown = false
    for (i in buttons) if(i in 0..15)pressed.buttons[i]=0.0
    dpadDirections=dpadDirections-buttons.toSet()
    invalidate()
  }

  /** A stick's well: the built-in one or a part's. */
  private fun stickWell(i: Int) = partStick(i)?.radius?.toFloat() ?: layout.stickWell
  /** Presses and releases a part's button (accessibility and tests). */
  internal fun tapPart(p: GamepadParts.Placed) {
    val i = GamepadParts.buttonIndex(p.sends)
    if (i >= 0) return tap(i)
    partPulses[p.id] = now() + 120
    update()
    later.after(140) { update() }
  }
  /** Holds one direction of a part's D-pad for a moment, as a thumb on that arrow would. */
  private fun pressPartDirection(pad: GamepadParts.Placed, d: GamepadParts.Direction, slot: Int) {
    val point = floatArrayOf(d.center.x.toFloat(), d.center.y.toFloat()).also { mapping.mapPoints(it) }
    val key = -(70 + slot)
    touches[key] = Touch(Target.PartDpad(pad.id), point[0], point[1], now()); update()
    later.after(160) { touches.remove(key); update() }
  }
  /** Buttons a phone's volume keys hold down, by the key's own number. */
  private val keyHolds = HashMap<Int, Int>()
  /** A phone's volume key presses the drawn button at a standard index (0 to 9) as another finger
   *  on it would: [pointer] is the key's own number. False when this pad has no such button. */
  fun volumeDown(pointer: Int, button: Int, at: Long): Boolean {
    if (!draws(button)) return false
    keyHolds[pointer] = button
    update(at.toDouble())
    return true
  }
  /** The volume key is up again: what it holds here, if anything, is let go. */
  fun volumeUp(pointer: Int, at: Long) { if (keyHolds.remove(pointer) != null) update(at.toDouble()) }
  /** Whether the button at a standard index (0 to 9) is on this pad. */
  fun draws(button: Int) = partSending(GamepadParts.BUTTONS.getOrNull(button)) != null || when (button) {
    in 0..3 -> layout.facePositions[intArrayOf(2, 1, 3, 0)[button]] != null
    4, 5 -> layout.hasShoulders
    6, 7 -> layout.hasShoulders && layout.triggers
    8 -> layout.hasSelect
    9 -> layout.hasStart
    else -> false
  }
  /** What is printed on that button, in the player's language. */
  fun printedName(button: Int) = partSending(GamepadParts.BUTTONS.getOrNull(button))?.let { partLegend(it)?.shownName }
    ?: if (button < 4) legend(button).shownName else FaceButtonLabels.printed(button)
  /** Presses and releases a button (Android's Back, accessibility and tests). */
  fun tap(button: Int) {
    pulses[button] = now() + 120
    update()
    later.after(140) { update() }
  }
  /** The keys pressed for a moment come up by themselves, but never after [reset] or once this pad is gone. */
  private val later = LateReleases()

  fun reset() {
    later.cancel()
    touches.clear(); keyHolds.clear()
    pulses.clear(); lastTap.clear()
    partPulses.clear()
    partDirs = emptyMap()
    shownParts = emptySet()
    val heldExtras = heldParts.isNotEmpty()
    heldParts = emptyList()
    dpadDirections = emptySet()
    stickValues[0] = floatArrayOf(0f, 0f)
    stickValues[1] = floatArrayOf(0f, 0f)
    menuDown = false
    languageDown = false
    proDown = false
    websiteDown = false; shareDown = false
    pressed = Controls()
    compactLeave.isPressed=false
    invalidate()
    onInput(Controls())
    if (heldExtras) onParts(emptyList())
  }

  // Accessibility: controls and menu actions are buttons; menu choices support adjustment.
  private var accessibilityFocus = View.NO_ID
  private var hoverFocus = View.NO_ID
  private fun accessEvent(id: Int, type: Int) {
    val event=AccessibilityEvent.obtain(type);event.packageName=context.packageName;event.setSource(this,id)
    parent?.requestSendAccessibilityEvent(this,event)
  }
  override fun dispatchHoverEvent(e: MotionEvent): Boolean {
    val manager=context.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
    if(!manager.isTouchExplorationEnabled)return super.dispatchHoverEvent(e)
    val id=if(e.actionMasked==MotionEvent.ACTION_HOVER_EXIT)View.NO_ID else nodes.at(e.x,e.y)
    if(id!=hoverFocus){if(hoverFocus!=View.NO_ID)accessEvent(hoverFocus,AccessibilityEvent.TYPE_VIEW_HOVER_EXIT);hoverFocus=id;if(id!=View.NO_ID)accessEvent(id,AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)}
    return id!=View.NO_ID
  }

  private inner class Nodes : AccessibilityNodeProvider() {
    private inner class Item(val id: Int, val label: String, val name: String, val rect: RectF,
      val adjustable: Boolean = false, val selected: Boolean = false, val action: () -> Unit)
    private fun disconnect() { PressFeedback.press(context, Haptics.Kind.SMALL); onDisconnect() }
    private fun items(): List<Item> {
      val out = mutableListOf<Item>()
      val captions = if (menuPad) emptyMap() else this@ControllerPad.captions
      for (position in 0 until 4) {
        val c = layout.facePositions[position] ?: continue
        val r = layout.faceButtonRadius
        val id=FACE_IDS[position];val own=faceLegend(position);val caption=captions[id]?.takeUnless{it.equals(own.name,true)}
        // A game's own name, or "Button A", or the shape's own name ("Cross"); then the caption.
        // In the menu the console's two keys are OK and Back.
        val spoken = menuIcon(position)?.shown ?: ((ownName(position) ?: own.spokenName)+(caption?.let {", $it"}?:""))
        out.add(Item(1 + position, spoken, id, RectF(c.x - r, c.y - r, c.x + r, c.y + r).also { mapping.mapRect(it) }) { tap(faceIndex(position)) })
      }
      if (layout.hasDpad) {
        val hits=layout.dpadHits(44*resources.displayMetrics.density)
        val spokenDirections=listOf(tr("D-pad up"),tr("D-pad down"),tr("D-pad left"),tr("D-pad right"))
        listOf("up","down","left","right").forEachIndexed { k,name -> out.add(Item(10+k,spokenDirections[k]+(captions["dpad"]?.let{", $it"}?:""),"dpad.$name",hits[k].rect().also{mapping.mapRect(it)}){tap(12+k)}) }
      }
      for ((button, at) in listOf(8 to layout.selectPath, 9 to layout.startPath)) {
        if (button == 8 && !layout.hasSelect || button == 9 && !layout.hasStart) continue
        val label = if (button == 8) (if (selectDisconnects && !menuPad) tr("Disconnect") else if (selectCloses && !menuPad) tr("Back") else if (scansOnSelect && !menuPad) tr("Scan QR code") else tr("Select"))
          else if (scansOnSelect && !menuPad) tr("Enter code") else tr("Start")
        val caption = captions[if (button == 8) "menu.select" else "menu.start"]?.takeUnless { scansOnSelect || button == 8 && (selectDisconnects || selectCloses) }
        out.add(Item(30 + button, label + (caption?.let { ", $it" } ?: ""), if (button == 8) "controller.select" else "controller.start", layout.menuHit(button,44 * resources.displayMetrics.density).rect().also { mapping.mapRect(it) }) { if (button == 8 && saysDisconnect) disconnect() else tap(button) })
      }
      if(compactLeave.visibility==VISIBLE)out.add(Item(38,tr("Disconnect"),"controller.select",RectF(compactLeave.left.toFloat(),compactLeave.top.toFloat(),compactLeave.right.toFloat(),compactLeave.bottom.toFloat())) { disconnect() })
      if (!console && layout.hasShoulders) for (button in 4..7) {
        if (button >= 6 && !layout.triggers) continue
        val left = button % 2 == 0
        val label = (if (left) "L" else "R") + if (button >= 6) "2" else ""
        val caption = captions[(if (button >= 6) "trigger." else "shoulder.") + if (left) "left" else "right"]
        val box = (if (button >= 6 && layout.innerTriggers) bounds(layout.innerTriggerPath(left))
          else layout.shoulderHit(left, button >= 6).rect()).apply { intersect(0f, 0f, layout.width, layout.height) }
        out.add(Item(30 + button, label + (caption?.let { ", $it" } ?: ""), "controller.$label", box.also { mapping.mapRect(it) }) { tap(button) })
      }
      for (i in 0..1) {
        val caption=captions["stick.${if(i==0)"left"else"right"}"]
        val center = stickGeometry(i)?.first ?: continue
        val well = stickWell(i)
        out.add(Item(50 + i, (caption?.let{"$it, "}?:"")+(if (i == 0) tr("Left stick") else tr("Right stick"))+(if(stickClicks(i))if(i==0)", L3"else", R3"else""), "controller.stick$i",
          RectF(center.x - well, center.y - well, center.x + well, center.y + well).also { mapping.mapRect(it) }) { if (stickClicks(i)) tap(10 + i) })
      }
      // A built controller's buttons and D-pads: each by its printed name, then the game's caption.
      layout.parts?.let { pl ->
        var pads = 0
        for ((k, p) in pl.controls.withIndex()) {
          if (p.kind == "button") {
            val legend = partLegend(p); val caption = captions[p.target]?.takeUnless { legend != null && it.equals(legend.name, true) }
            val name = legend?.spokenName ?: (GamepadParts.PART_NAMES[p.control.part]?.let { tr(it) } + " " + p.control.slot)
            val half = (p.radius ?: (p.width!! / 2)).toFloat(); val cx = p.center.x.toFloat(); val cy = p.center.y.toFloat()
            out.add(Item(200 + k, name + (caption?.let { ", $it" } ?: ""), "part.${p.id}", RectF(cx - half, cy - half, cx + half, cy + half).also { mapping.mapRect(it) }) { tapPart(p) })
          } else if (p.kind == "dpad") {
            val first = p.target == "dpad"; val spoken = if (first) listOf(tr("D-pad up"), tr("D-pad down"), tr("D-pad left"), tr("D-pad right"))
              else if (p.side == "left") listOf(tr("Left D-pad up"), tr("Left D-pad down"), tr("Left D-pad left"), tr("Left D-pad right"))
              else listOf(tr("Right D-pad up"), tr("Right D-pad down"), tr("Right D-pad left"), tr("Right D-pad right"))
            for ((d, dir) in p.directions.withIndex()) {
              val half = (dir.size / 2).toFloat(); val cx = dir.center.x.toFloat(); val cy = dir.center.y.toFloat()
              out.add(Item(240 + pads * 4 + d, spoken[d] + (if (first) captions["dpad"]?.let { ", $it" } ?: "" else ""),
                if (first) "dpad.${listOf("up", "down", "left", "right")[d]}" else "${p.id}.${listOf("up", "down", "left", "right")[d]}",
                RectF(cx - half, cy - half, cx + half, cy + half).also { mapping.mapRect(it) }) { pressPartDirection(p, dir, pads * 4 + d) })
            }
            pads++
          }
        }
      }
      layout.languageKey?.let { center ->
        val size = layout.languageSize
        val box = RectF(center.x-size.x/2,center.y-size.y/2,center.x+size.x/2,center.y+size.y/2)
        mapping.mapRect(box)
        out.add(0, Item(25, tr("Language")+" · "+LanguageOptions.nativeName(L10n.tag), "language", box) {
          PressFeedback.press(context, Haptics.Kind.SMALL)
          onLanguage()
        })
      }
      if (!console) out.add(Item(20, tr("Menu"), "controller.options", layout.menuHit(16,44 * resources.displayMetrics.density).rect().also { mapping.mapRect(it) }) { PressFeedback.press(context, Haptics.Kind.SMALL); onMenu() })
      layout.proKey?.let { center ->
        out.add(0,Item(21,if(proActive)tr("Pro is active") else tr("Get Pro"),"get-pro",
          RectF(center.x-layout.proSize.x/2,center.y-layout.proSize.y/2,center.x+layout.proSize.x/2,center.y+layout.proSize.y/2).also { mapping.mapRect(it) }) { PressFeedback.press(context,Haptics.Kind.BUTTON);onPro() })
      }
      for ((index, key) in listOf(Triple(layout.websiteKey, layout.websiteSize, true), Triple(layout.shareKey, layout.shareSize, false)).withIndex()) {
        val (center, size, website) = key; if (center == null) continue
        out.add(1 + index, Item(22 + index, if (website) tr("Website and app") else tr("Share the app link"), if (website) "website-app" else "share-link",
          RectF(center.x-size.x/2,center.y-size.y/2,center.x+size.x/2,center.y+size.y/2).also { mapping.mapRect(it) }) { PressFeedback.press(context,Haptics.Kind.BUTTON);if (website) onWebsite() else onShare() })
      }
      layout.contactBox?.let { box ->
        out.add(Item(24, tr("Email {0}.", ProblemReport.EMAIL), "console-contact", box.rect().also { mapping.mapRect(it) }) { PressFeedback.press(context, Haptics.Kind.SMALL); onContact() })
      }
      if (showsCartridge) {
        out.add(Item(26, tr("Practice"), "controller.practice", layout.cartridgeHit.rect().also { mapping.mapRect(it) }) {
          PressFeedback.press(context, Haptics.Kind.SMALL)
          onPractice()
        })
      }
      val m = screen.shownMenu
      if (m != null) for ((index, r) in screen.rowRects) {
        val row = m.rows.getOrNull(index) ?: continue
        out.add(Item(100 + index, m.spokenRow(index), "lcd-row",
          RectF(r).apply { offset(screen.left.toFloat(), screen.top.toFloat()) }, row.adjustable, index == m.cursor) { screen.choose(index) })
      } else out.add(Item(99, screen.readoutActionLabel + ". " + (screen.contentDescription?.toString() ?: tr("Screen")), "lcd", RectF(screen.left.toFloat(), screen.top.toFloat(), screen.right.toFloat(), screen.bottom.toFloat())) { screen.activateReadout() })
      val safe = layout.screen.controls.rect().also { mapping.mapRect(it) }
      return out.filter { it.rect.intersect(safe) }
    }
    fun at(x: Float,y: Float)=items().firstOrNull {it.rect.contains(x,y)}?.id?:View.NO_ID

    override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
      val host = this@ControllerPad
      if (virtualViewId == View.NO_ID) {
        val info = AccessibilityNodeInfo.obtain(host)
        host.onInitializeAccessibilityNodeInfo(info)
        items().forEach { info.addChild(host, it.id) }
        return info
      }
      val item = items().firstOrNull { it.id == virtualViewId } ?: return null
      val info = AccessibilityNodeInfo.obtain(host, virtualViewId)
      info.setParent(host)
      info.setSource(host, virtualViewId)
      info.packageName = context.packageName
      info.className = if (item.adjustable) android.widget.SeekBar::class.java.name else Button::class.java.name
      info.contentDescription = item.label
      if (item.name == "controller.practice") info.hintText = tr("Small games on this phone")
      info.viewIdResourceName = item.name
      info.isClickable = true
      info.isScrollable = item.adjustable
      info.isSelected = item.selected
      info.isEnabled = true
      info.isVisibleToUser = host.isShown
      info.isFocusable = true
      info.isAccessibilityFocused = accessibilityFocus == virtualViewId
      val location = IntArray(2)
      host.getLocationOnScreen(location)
      val r = Rect(item.rect.left.toInt(), item.rect.top.toInt(), item.rect.right.toInt(), item.rect.bottom.toInt())
      @Suppress("DEPRECATION") info.setBoundsInParent(r)
      r.offset(location[0], location[1])
      info.setBoundsInScreen(r)
      info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
      info.addAction(if(accessibilityFocus==virtualViewId)AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS else AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)
      if(virtualViewId in 50..51)for(i in 0..3)info.addAction(AccessibilityNodeInfo.AccessibilityAction(0x01030000+i,"Move ${listOf("up","down","left","right")[i]}"))
      if (item.adjustable) {
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
      }
      return info
    }

    override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
      if (virtualViewId == View.NO_ID) return this@ControllerPad.performAccessibilityAction(action, arguments)
      val item = items().firstOrNull { it.id == virtualViewId } ?: return false
      when (action) {
        AccessibilityNodeInfo.ACTION_CLICK -> if(layout.compact!=null && virtualViewId==50) { touches.remove(-50);update() } else item.action()
        AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> { accessibilityFocus=virtualViewId;accessEvent(virtualViewId,AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) }
        AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> { accessibilityFocus=View.NO_ID;accessEvent(virtualViewId,AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED) }
        in 0x01030000..0x01030003 -> {
          if(virtualViewId !in 50..51)return false
          val i=virtualViewId-50;val center=stickGeometry(i)?.first?:return false
          val p=center.at(listOf(-90f,90f,180f,0f)[action-0x01030000],stickWell(i))
          val point=floatArrayOf(p.x,p.y);mapping.mapPoints(point)
          touches[-50-i]=Touch(Target.Stick(i),point[0],point[1],now());update()
          later.after(160) {touches.remove(-50-i);update()}
        }
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> {
          if (!item.adjustable) return false
          screen.choose(virtualViewId - 100)
          screen.adjust(if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) 1 else -1)
        }
        else -> return false
      }
      return true
    }
    override fun findFocus(focus: Int): AccessibilityNodeInfo? = if(focus==AccessibilityNodeInfo.FOCUS_ACCESSIBILITY && accessibilityFocus!=View.NO_ID)createAccessibilityNodeInfo(accessibilityFocus)else null
  }

  private val nodes = Nodes()
  override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = nodes
}
