package controller.plus

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.view.View
import android.view.WindowInsets
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A point in design units. */
data class P(val x: Float, val y: Float) {
  fun at(angleDeg: Float, r: Float) = P(x + r * cos(Math.toRadians(angleDeg.toDouble())).toFloat(), y + r * sin(Math.toRadians(angleDeg.toDouble())).toFloat())
}

/** A rectangle in design units, independent of Android so layout rules can be unit tested. */
data class DesignRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
  fun width() = right - left
  fun height() = bottom - top
  fun centerX() = (left + right) / 2
  fun centerY() = (top + bottom) / 2
  fun rect() = RectF(left, top, right, bottom)
  fun contains(p: P) = p.x >= left && p.x < right && p.y >= top && p.y < bottom
}

/** The body contour, shared by the native path and geometry checks without Android stubs. */
interface BodyContour {
  fun move(p: P)
  fun line(p: P) { curve(p, p, p) }
  fun arc(c: P, radius: Float, start: Float, sweep: Float)
  fun curve(control1: P, control2: P, end: P)
  fun roundedRect(rect: DesignRect, radius: Float)
  fun close()
}

/** Separate the physical screen edge from the bars and gestures reserved for input. [offset] is how
 *  many view pixels the design canvas sits below the view's top: zero unless a tablet's 16:9 canvas
 *  sits centred (see [PAD_MIN_ASPECT]). */
data class ScreenFit(
  val width: Float = 1000f, val height: Float = 450f, val scale: Float = 1f,
  val side: Float = 12f, val bottom: Float = 8f, val corner: Float = 0f,
  val plasticSide: Float = side, val plasticBottom: Float = bottom,
  val offset: Float = 0f,
) {
  // Reserving the corner radius at each side also clears the rounded top/bottom corners.
  val hardware: DesignRect get() {
    val edge = max(8f, max(plasticSide, corner))
    return DesignRect(edge, 8f, width - edge, height - max(8f, plasticBottom))
  }
  val controls: DesignRect get() = DesignRect(side, 0f, width - side, height - bottom)
  /** This canvas for a parts layout (GamepadParts): its size, the controls' room, where the shell
   *  may go (the hardware edge, or for the compact handheld its built-in sides) and its scale in
   *  points (dp) per unit, which keeps every part's touch target at 44 points or more. */
  fun partsScreen(compact: Boolean = false, density: Float = 1f): GamepadParts.Screen {
    val b = if (compact) DesignRect(max(8f, side), 8f, width - max(8f, side), height - max(8f, bottom)) else hardware
    return GamepadParts.Screen(width.toDouble(), height.toDouble(), scale.toDouble() / density, side.toDouble(), bottom.toDouble(),
      GamepadParts.Bounds(b.left.toDouble(), b.top.toDouble(), b.right.toDouble(), b.bottom.toDouble()))
  }

  companion object {
    /** A gamepad keeps a real pad's proportions (Kaan, 11 November 2026): on a view squarer than
     *  16:9 (a tablet) its design canvas stays 16:9, fills the width and sits centred, the glass
     *  above and below it empty, instead of stretching the grips to the screen's height. Phones fill
     *  their screen as before. The SDK's PAD_MIN_ASPECT. */
    const val PAD_MIN_ASPECT = 16f / 9f

    /** With [minAspect], a view squarer than that gets a canvas of that shape across its full width,
     *  centred [ScreenFit.offset] pixels below the view's top; a bottom inset that falls in the empty
     *  glass under it, and rounded display corners it never reaches, keep nothing out. */
    fun fitting(width: Float, height: Float, designHeight: Float = 450f, minWidth: Float = 940f,
                left: Float = 0f, right: Float = 0f, bottom: Float = 0f, corner: Float = 0f,
                plasticLeft: Float? = null, plasticRight: Float? = null, plasticBottom: Float? = null,
                minAspect: Float = 0f): ScreenFit {
      if (width <= 1 || height <= 1) return ScreenFit(width = max(minWidth, designHeight * 2.2f), height = designHeight)
      val centred = width / height < minAspect
      val aspect = if (centred) minAspect else width / height
      val w = max(minWidth, designHeight * aspect)
      val h = w / aspect
      val scale = if (centred) width / w else height / h
      val offset = if (centred) (height - h * scale) / 2 else 0f
      val below = { inset: Float -> max(0f, inset - offset) }
      val controlSide = max(12f, max(left, right) / scale)
      val controlBottom = max(8f, below(bottom) / scale)
      // Omitted plastic insets keep the previous arithmetic for callers and geometry fixtures.
      val shellSide = if (plasticLeft == null && plasticRight == null) controlSide
        else max(plasticLeft ?: left, plasticRight ?: right) / scale
      return ScreenFit(w, h, scale, controlSide, controlBottom, (if (offset >= corner) 0f else corner) / scale,
        shellSide, plasticBottom?.let { below(it) / scale } ?: controlBottom, offset)
    }

    fun fitting(view: View, designHeight: Float, landscape: Boolean = false, minAspect: Float = 0f): ScreenFit {
      val insets = view.rootWindowInsets
      val cutout = if (Build.VERSION.SDK_INT >= 28) insets?.displayCutout else null
      var left = cutout?.safeInsetLeft ?: 0
      var right = cutout?.safeInsetRight ?: 0
      var top = cutout?.safeInsetTop ?: 0
      var bottom = cutout?.safeInsetBottom ?: 0
      if (Build.VERSION.SDK_INT >= 30 && insets != null) {
        val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.systemGestures() or WindowInsets.Type.displayCutout())
        left = max(left, safe.left); right = max(right, safe.right); top = max(top, safe.top); bottom = max(bottom, safe.bottom)
      } else if (insets != null) {
        @Suppress("DEPRECATION")
        bottom = max(bottom, insets.stableInsetBottom)
        if (Build.VERSION.SDK_INT >= 29) {
          val gestures = insets.systemGestureInsets
          left = max(left, gestures.left); right = max(right, gestures.right); bottom = max(bottom, gestures.bottom)
        }
      }
      val corner = if (Build.VERSION.SDK_INT >= 31 && insets != null) (0..3).maxOf { insets.getRoundedCorner(it)?.radius ?: 0 } else 0
      if(landscape && view.height>view.width) return fitting(view.height.toFloat(),view.width.toFloat(),designHeight,
        left=top.toFloat(),right=bottom.toFloat(),bottom=left.toFloat(),corner=corner.toFloat(),
        plasticLeft=(cutout?.safeInsetTop?:0).toFloat(),plasticRight=(cutout?.safeInsetBottom?:0).toFloat(),plasticBottom=(cutout?.safeInsetLeft?:0).toFloat(),minAspect=minAspect)
      return fitting(view.width.toFloat(), view.height.toFloat(), designHeight, left = left.toFloat(), right = right.toFloat(), bottom = bottom.toFloat(), corner = corner.toFloat(),
        plasticLeft = (cutout?.safeInsetLeft ?: 0).toFloat(), plasticRight = (cutout?.safeInsetRight ?: 0).toFloat(),
        plasticBottom = (cutout?.safeInsetBottom ?: 0).toFloat(), minAspect = minAspect)
    }
  }
}

/** Full-screen geometry, using exactly the iOS design units. */
data class PadLayout(
  val kind: Kind, val screen: ScreenFit,
  val dpad: P, val dpadArm: Float, val dpadRecess: Float,
  val face: P, val faceSpread: Float, val faceRadius: Float, val faceDish: Float, val twoButtons: Boolean,
  val leftStick: P?, val rightStick: P?, val stickWell: Float, val stickCap: Float,
  val lcd: DesignRect, val brand: P, val brandSize: Float,
  val select: P, val start: P, val menu: P, val triggers: Boolean,
  val triggerStyle: Triggers = Triggers.INNER,
  val grips: List<Grip> = emptyList(), val topDip: Float = 0f, val waist: Float = 0f,
  val bodyRadius: Float = 84f,
  val compact: CompactPad? = null,
  /** A built controller (GamepadParts): its parts' elements, controls and touch targets. The
   *  screen, small keys, triggers and shell are this layout's own fields, drawn as ever. */
  val parts: GamepadParts.Layout? = null,
  /** Set where the design's name gap had to close: [placeCenterKeys], and a parts layout's own
   *  (the SDK's l.nameGap). Null: the design's [centreNameGap]. */
  val closedNameGap: Float? = null,
  /** The menu's hardware with a game's own list on it ([GameMenu]): START goes to the game, there is no
   *  SELECT, the small round key is the phone's MENU, and the settings' keys and address are away. */
  val gameMenu: Boolean = false,
  val practiceGlass: DesignRect? = null, val acceptEast: Boolean = true,
  /** How far the top and the bottom key stand from the middle. Null: as far as the two at the sides.
   *  More makes a tall diamond for a narrow place, and its dish an oval. */
  val faceRise: Float? = null,
) {
  data class Grip(val peak: P, val side: P, val base: P)
  enum class Kind { CLASSIC, COMPLETE, CONSOLE, COMPACT }
  enum class Triggers(val title: String) {
    INNER("Beside the screen"), STACKED("Above the shoulders"), OFF("Hidden");
    val id get() = name.lowercase()
    companion object {
      private fun prefs(context: Context) = context.getSharedPreferences("controller", Context.MODE_PRIVATE)
      fun saved(context: Context) = entries.firstOrNull { it.id == prefs(context).getString("controller.triggers", null) } ?: INNER
      fun save(context: Context, value: Triggers) = prefs(context).edit().putString("controller.triggers", value.id).apply()
    }
  }
  private val portraitConsole get()=kind==Kind.CONSOLE && screen.height>screen.width
  /** Language stays on the left and Pro on the right, in place of the duplicate Back. */
  val languageKey: P? get() = when {
    kind != Kind.CONSOLE || gameMenu -> null
    portraitConsole -> P(uprightPro.first, menu.y)
    else -> P(dpad.x, max(44f, brand.y - 44))
  }
  val languageSize get() = websiteSize
  val proKey: P? get() = when {
    kind != Kind.CONSOLE || gameMenu -> null
    portraitConsole -> P(width - uprightPro.first, menu.y)
    else -> menu
  }
  /** The upright console's units are about half as large on screen, so its key is drawn twice as
   *  large (the same size to the eye), and only narrower when a very wide safe edge leaves less room. */
  val proScale get() = if (portraitConsole) uprightPro.second else 1f
  val proSize get() = P(136f * proScale, 44f * proScale)
  private val uprightPro: Pair<Float, Float> get() {
    // The key with its moulded well (7 units wider each side at scale 1) sits between the screen's
    // left edge and MENU, inside the body (which rounded display corners narrow) and at least 24
    // units clear of MENU, centred in that space when it fits.
    val left = max(lcd.left, bounds.left + 14); val menuLeft = menu.x - menuRadius; val right = menuLeft - 24
    val scale = min(2f, max(.5f, (right - left) / 150f))
    val half = 75f * scale
    return min((left + menuLeft) / 2, right - half).coerceAtLeast(left + half) to scale
  }
  /** WEBSITE / APP (teal) and SHARE (dark rubber), each in its own well, in a row centred under
   *  Language (4 units of plastic between the wells, the D-pad's recess 8 below). Settings only. */
  val websiteSize get() = P(112f * linkScale, 36f * linkScale)
  val shareSize get() = P(56f * linkScale, 36f * linkScale)
  /** The room the printed word may fill on WEBSITE / APP ([website]) or SHARE, a key [w] by [h]:
   *  74% (about 14.5 units clear at each round end at scale 1) or 63% (about 10.4) of its width and
   *  42% of its height, centred on the key. */
  fun linkInkRoom(website: Boolean, w: Float, h: Float) = P(w * (if (website) LINK_INK_WIDE else LINK_INK_SHARE), h * LINK_INK_HIGH)
  /** On the upright console the row has its own band directly under the screen (the screen gave up
   *  [UPRIGHT_LINK_BAND] units for it), centred, at Get Pro's scale: (left well edge, scale). MENU's
   *  sides are too narrow for it on phones with large rounded corners. */
  private val uprightLinks: Pair<Float, Float>? get() = if (!portraitConsole || proKey == null) null else {
    val k = min(proScale, lcd.width() / 200f)
    width / 2 - 100f * k to k
  }
  val linkScale get() = uprightLinks?.second ?: 1f
  /** The row's left well edge: centred under Language, nudged to stay on the body and off the screen. */
  private val linkRowLeft: Float? get() = uprightLinks?.first ?: if (portraitConsole) null else languageKey?.let { language ->
    val row = websiteSize.x + 14 + 4 + shareSize.x + 14
    (language.x - row / 2).coerceAtMost(lcd.left - 6 - row).coerceAtLeast(bounds.left + 6)
  }
  private val linkRowY: Float? get() = if (portraitConsole) proKey?.let { lcd.bottom + UPRIGHT_CONTACT_BAND + UPRIGHT_LINK_BAND / 2 } else languageKey?.let { it.y + 56f }
  val websiteKey: P? get() = linkRowLeft?.let { P(it + 7 * linkScale + websiteSize.x / 2, linkRowY!!) }
  val shareKey: P? get() = linkRowLeft?.let { P(it + websiteSize.x + 25 * linkScale + shareSize.x / 2, linkRowY!!) }
  /** The menu console's printed contact address, centred under the screen in a strip of its own
   *  (between the screen and the link row upright); null on the playing pads. A tap writes to it. */
  val contact: P? get() = when {
    kind != Kind.CONSOLE || gameMenu -> null
    portraitConsole -> P(lcd.centerX(), lcd.bottom + UPRIGHT_CONTACT_BAND / 2)
    else -> P(lcd.centerX(), (lcd.bottom + height - screen.bottom) / 2)
  }
  /** The address's print size: as large to the eye on both consoles. */
  val contactSize get() = CONTACT_SIZE * nameScale
  /** Where a tap on the address lands: the words and a margin, the strip's height. */
  val contactBox: DesignRect? get() = contact?.let { c ->
    val w = min(lcd.width(), CONTACT_WIDTH * nameScale); val h = if (portraitConsole) UPRIGHT_CONTACT_BAND - 4 else height - screen.bottom - lcd.bottom - 4
    DesignRect(c.x - w / 2, c.y - h / 2, c.x + w / 2, c.y + h / 2)
  }
  /** Where the console prints its name: above Get Pro, across from the Language key. */
  val brandMark: P get() = if (kind == Kind.CONSOLE && websiteKey != null && !portraitConsole) P(menu.x, menu.y - menuRadius - 24) else brand
  val bounds get() = parts?.bounds?.let { DesignRect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }
    ?: if (compact != null) DesignRect(max(8f, screen.side), dpad.y - 204, width - max(8f, screen.side), dpad.y + 204) else screen.hardware
  val hasSelect get() = if (parts != null) parts.select != null else compact == null && !portraitConsole && !gameMenu
  val hasStart get() = if (parts != null) parts.start != null else compact?.start != false && (gameMenu || !portraitConsole)
  /** Shoulder keys stand behind the shell: not on the handhelds, nor on a built controller without them. */
  val hasShoulders get() = parts?.hasShoulders ?: (practiceGlass == null && kind != Kind.CONSOLE && kind != Kind.COMPACT)
  /** A built controller's touch targets, in hit order. */
  val partTargets: List<GamepadParts.Target> by lazy { parts?.let { GamepadParts.targets(it) } ?: emptyList() }
  val complete get() = kind == Kind.COMPLETE
  val width get() = screen.width
  val height get() = screen.height

  companion object {
    const val PLASTIC_CLEARANCE = 6f
    const val LINK_INK_WIDE = .74f
    const val LINK_INK_SHARE = .63f
    const val LINK_INK_HIGH = .42f
    /** How far the edges between the grips curve inward, as a share of the span between the grips'
     *  peaks (top) and between their bases (bottom), and at most how many units: a third of the old
     *  14-unit dip and a quarter of the old 62-unit waist at most. The SDK's numbers. */
    const val TOP_DIP = .007f
    const val WAIST_RISE = .024f
    const val MOST_DIP = 4.5f
    const val MOST_RISE = 15f
    /** The upright console's band under its screen for WEBSITE / APP and SHARE. */
    const val UPRIGHT_LINK_BAND = 108f
    /** The menu console's printed contact address: the strip the screen gives up for it (the
     *  upright console's units are about half as large), its print size and its touch width. */
    const val CONTACT_ROOM = 22f
    const val UPRIGHT_CONTACT_BAND = 60f
    const val CONTACT_SIZE = 14f
    const val CONTACT_WIDTH = 220f
    /** The design's gap from SELECT's and START's edge to their printed names' centre (the SDK's
     *  centreNameGap): past the key's 3-unit well and SCAN QR's light round it. */
    fun centreNameGap(kind: Kind) = if (kind == Kind.COMPLETE) 12f else 14f
    /** The closest a name may come to its key: where it sat before the keys had wells (the SDK's
     *  MIN_NAME_GAP). */
    const val MIN_NAME_GAP = 9f

    fun compact(c: CompactPad, screen: ScreenFit): PadLayout {
      val w = screen.width; val cy = (8 + screen.height - screen.bottom) / 2; val edge = screen.side + 10
      val move = P(edge + 152, cy)
      return PadLayout(Kind.COMPACT, screen, move, 100f, 126f, P(w - edge - 160, cy), 96f,
        when (c.buttons.size) { 1 -> 76f; 2 -> 62f; else -> 50f }, 160f, false,
        if (c.dpad) null else move, null, 126f, 74f,
        DesignRect(w / 2 - 92, cy - 116, w / 2 + 92, cy - 28), P(w / 2, cy - 146), 23f,
        P(0f, 0f), P(w / 2 + 55, cy + 114), P(w / 2 - if (c.start) 44 else 0, cy + 110), false, compact = c)
    }

    fun make(complete: Boolean, twoButtons: Boolean, analog: Boolean, triggers: Triggers = Triggers.INNER, screen: ScreenFit = ScreenFit()): PadLayout {
      val w = screen.width; val h = screen.height; val edge = screen.side + 10; val floor = h - screen.bottom
      if (complete) {
        val top = max(202f, h * 0.45f); val low = min(floor - 90, top + 160)
        val left = P(edge + 84 + 4, top); val face = P(w - edge - 132 - 4, top)
        // 9 units above the sticks' row and 93 tall, as in the SDK: a clear gap under the screen.
        val lcd = DesignRect(w / 2 - 80, top - 93, w / 2 + 80, top)
        return PadLayout(
          Kind.COMPLETE, screen, P(left.x + 160, low), 62f, 80f,
          face, 84f, 42f, 132f, false, left, P(face.x - 174, low), 84f, 52f,
          lcd, P(w / 2, lcd.top - 22), 21f,
          // SELECT and START larger and further apart, MENU between them (the SDK's numbers).
          P(w / 2 - 59, lcd.bottom + 28), P(w / 2 + 59, lcd.bottom + 28), P(w / 2, lcd.bottom + 29),
          triggers != Triggers.OFF, triggers,
        ).placeCenterKeys(w / 2, lcd.bottom).shapeShell()
      }
      val cy = min(floor - 152, max(250f, h * 0.56f))
      var dpad = P(edge + 140, cy); var face = P(w - edge - 150, cy)
      val room = (face.x - 164) - (dpad.x + 154)
      val lw = min(236f, room); val lh = min(160f, lw * 0.68f)
      val y = max(98f, h * 0.43f - lh / 2)
      val lcd = DesignRect(w / 2 - lw / 2, y, w / 2 + lw / 2, y + lh)
      var select = P(w / 2 - 70, lcd.bottom + 44); var start = P(w / 2 + 70, lcd.bottom + 44)
      if (lw < 200) {
        val shift = min(15f, (200 - lw) / 2)
        select = select.copy(x = select.x + shift); start = start.copy(x = start.x - shift)
        if (lw < 180) { dpad = dpad.copy(x = dpad.x - 4); face = face.copy(x = face.x + 4) }
      }
      return PadLayout(
        Kind.CLASSIC, screen, dpad, 112f, 140f, face, 92f, 46f, 150f, twoButtons,
        if (analog) dpad else null, null, 122f, 74f,
        lcd, P(w / 2, lcd.top - 26), 26f, select, start, P(w / 2, lcd.bottom + 38), false,
      ).shapeShell()
    }

    /** A built controller: the parts' layout, with the screen, small keys, triggers and shell in
     *  this layout's own fields so they are drawn and pressed exactly as on every other pad. */
    fun parts(l: GamepadParts.Layout, screen: ScreenFit): PadLayout {
      val zero = P(0f, 0f)
      val kind = when (l.kind) { "compact" -> Kind.COMPACT; "complete" -> Kind.COMPLETE; else -> Kind.CLASSIC }
      return PadLayout(
        kind, screen,
        zero, 0f, 0f, zero, 0f, 0f, 0f, false, null, null, 0f, 0f,
        l.lcd.rect(), l.brand.p(), l.brandSize.toFloat(), l.select?.p() ?: zero, l.start?.p() ?: zero, l.menu.p(), l.triggers,
        triggerStyle = if (l.triggerStyle == "inner") Triggers.INNER else Triggers.STACKED,
        grips = l.grips.map { Grip(it.peak.p(), it.side.p(), it.base.p()) }, topDip = l.topDip.toFloat(), waist = l.waist.toFloat(),
        bodyRadius = l.bodyRadius.toFloat(), parts = l,
        // The names print at the parts layout's gap where its small keys needed it closed.
        closedNameGap = l.nameGap?.toFloat()?.takeIf { it != centreNameGap(kind) })
    }

    /** The menu's hardware: a big screen between a D-pad and two keys. For a [game]'s own list the
     *  screen also takes the room of the settings' keys and address, which are not there. */
    fun console(screen: ScreenFit = ScreenFit(), game: Boolean = false): PadLayout {
      val w = screen.width; val h = screen.height; val edge = screen.side + 10; val floor = h - screen.bottom
      if(h>w) {
        val cy=floor-220
        val dpad=P(edge+236,cy);val face=P(w-edge-236,cy)
        val bands=if(game)0f else UPRIGHT_LINK_BAND+UPRIGHT_CONTACT_BAND
        return PadLayout(Kind.CONSOLE,screen,dpad,140f,160f,face,62f,56f,154f,true,
          null,null,0f,0f,DesignRect(edge+24,32f,w-edge-24,floor-560-bands),P(w/2,floor-365),20f,
          P(dpad.x,floor-80),if(game)P(w/2,floor-80) else P(face.x,floor-80),P(w/2,floor-485),false,gameMenu=game)
      }
      val cy = h * 0.5f + 10
      val dpad = P(edge + 104, cy); val face = P(w - edge - 116, cy)
      val lcd = DesignRect(dpad.x + 100 + 18 - 6, 20f, face.x - 112 - 18 - 6, floor - 16 - if (game) 0f else CONTACT_ROOM)
      return PadLayout(
        Kind.CONSOLE, screen, dpad, 76f, 100f, face.copy(x = face.x - 6), 62f, 42f, 112f, true,
        null, null, 0f, 0f, lcd, P(dpad.x, cy - 100 - 44), 20f,
        P(dpad.x, min(floor - 34, cy + 100 + 40)), P(face.x - 6, min(floor - 34, cy + 112 + 30)), P(face.x - 6, cy - 112 - 40), false,
        gameMenu = game,
      )
    }
  }

  /** Shape the grips without shrinking controls; the edges between them curve inward gently
   *  ([gentleCurves]); the waist only drops, a unit at a time, while the lower wells need plastic. */
  private fun shapeShell(): PadLayout {
    val b = bounds; val top = if (complete) 58f else 64f
    val leftRow = if (complete) leftStick ?: dpad else dpad
    var l = gentleCurves(listOf(
      Grip(P(if (complete) leftRow.x + 42 else dpad.x, top), P(b.left, leftRow.y), P(dpad.x, b.bottom)),
      Grip(P(face.x, top), P(b.right, face.y), P(if (complete) (rightStick ?: face).x else face.x, b.bottom)),
    ))
    if (complete) while (l.waist < b.bottom - 8 && l.lowerWellsCrossBody()) l = l.copy(waist = l.waist + 1)
    return l
  }

  /** The grips, with the bridge's dip ([topDip], the top edge's height in the middle) and the waist
   *  (the bottom edge's): a mild, natural arc like a real pad's, the same on every layout (Kaan,
   *  11 November 2026: never a deep dip or a pinched waist). The SDK's gentleCurves. */
  private fun gentleCurves(grips: List<Grip>): PadLayout {
    val (left, right) = grips
    return copy(grips = grips,
      topDip = max(left.peak.y, right.peak.y) + min(MOST_DIP, abs(right.peak.x - left.peak.x) * TOP_DIP),
      waist = bounds.bottom - min(MOST_RISE, abs(right.base.x - left.base.x) * WAIST_RISE))
  }

  private fun lowerWellsCrossBody(): Boolean {
    val outline = bodyOutline()
    return listOfNotNull(dpad to dpadRecess, rightStick?.let { it to stickWell }).any { (c, r) ->
      (0 until 180).any { !outline.encloses(c.at(it * 2f, r + PLASTIC_CLEARANCE + 0.1f)) }
    }
  }

  /** Both trigger keys rise together until the right recess clears the face dish. */
  fun innerTriggerCenter(left: Boolean): P {
    parts?.partTriggers?.let { return it[if (left) 0 else 1].center.p() }
    // L2 / R2 slightly longer and larger than they were (as in the SDK).
    val dx = lcd.width() / 2 + 52; var y = lcd.top - 2; var k = 0
    while (k < 20 && dishGap(P(width / 2 + dx, y), 90f, 36f, innerTriggerAngle(false)) < 0) { y -= 1; k++ }
    k = 0
    while (k < 20 && dishGap(P(width / 2 + dx, y), 102f, 48f, innerTriggerAngle(false)) < 2) { y -= 1; k++ }
    return P(width / 2 + (if (left) -1 else 1) * dx, y)
  }
  internal fun dishGap(c: P, length: Float, thickness: Float, angle: Float): Float {
    val a = Math.toRadians(-angle.toDouble()); val dx = face.x - c.x; val dy = face.y - c.y
    val x = dx * cos(a).toFloat() - dy * sin(a).toFloat(); val y = dx * sin(a).toFloat() + dy * cos(a).toFloat()
    return hypot(max(0f, abs(x) - (length - thickness) / 2), y) - thickness / 2 - faceDish
  }
  fun innerTriggerPath(left: Boolean) = pill(innerTriggerCenter(left), 90f, 36f, innerTriggerAngle(left))
  fun innerTriggerWell(left: Boolean) = pill(innerTriggerCenter(left), 102f, 48f, innerTriggerAngle(left))
  fun innerTriggerAngle(left: Boolean) = if (left) 8f else -8f
  val innerTriggers get() = triggers && triggerStyle == Triggers.INNER

  /** A flap follows the grip's upper quarter and the bridge, behind the shell. */
  data class Flap(val T: Float, val end: P, val te: Float, val cap: Float, val innerX: Float, val labelDx: Float, val top: Float)
  fun shoulderFlap(left: Boolean, trigger: Boolean): Flap {
    if (grips.size != 2) return Flap(0f, P(0f, 0f), 0f, 0f, if (left) 0f else width, 0f, 0f)
    val g = grips[if (left) 0 else 1]; val py = g.peak.y
    val stacked = triggers && triggerStyle == Triggers.STACKED
    val t = if (trigger) py - 10 else if (stacked) py - 30 else min(42f, py - 18)
    val end = bridgePoint(left, if (trigger) .44f else .5f)
    val te = t * if (trigger) .6f else .7f; val cap = te * .9f; val sign = if (left) 1 else -1
    return Flap(t, end, te, cap, end.x + sign * cap, abs(end.x - g.peak.x) * if (trigger) .06f else .22f, py - t)
  }
  fun flapDepth(f: Flap) = min(15f, f.T * .36f)

  /** The cartridge slides behind the bridge, between both rows of shoulder flaps. */
  internal val cartridge: DesignRect by lazy {
    fun gap(trigger: Boolean) = shoulderFlap(false, trigger).innerX - shoulderFlap(true, trigger).innerX
    val room = if (triggers && triggerStyle == Triggers.STACKED) min(gap(false), gap(true)) else gap(false)
    val half = min(172f, room - 24f) / 2
    DesignRect(width / 2 - half, max(10f, topDip - 42f), width / 2 + half, topDip + 10f)
  }

  /** Include the glass above a centred tablet canvas. Keep the shoulders' strips free. */
  internal val cartridgeHit get() = cartridge.copy(top = -screen.offset / screen.scale)

  /** The bridge from a grip's peak (u=0) to the central dip (u=1). */
  fun bridgePoint(left: Boolean, u: Float): P {
    val peak = grips[if (left) 0 else 1].peak; val mid = width / 2; val span = mid - peak.x; val v = 1 - u
    val p1 = P(peak.x + span * .35f, peak.y); val p2 = P(mid - span * .25f, topDip)
    val a = v*v*v; val b = 3*v*v*u; val c = 3*v*u*u; val d = u*u*u
    return P(a*peak.x + b*p1.x + c*p2.x + d*mid, a*peak.y + b*p1.y + c*p2.y + d*topDip)
  }
  fun bridgeY(left: Boolean, x: Float): Float {
    val toward = if (width / 2 >= grips[if (left) 0 else 1].peak.x) 1 else -1
    var lo = 0f; var hi = 1f
    repeat(40) {
      val m = (lo + hi) / 2
      if ((bridgePoint(left, m).x - x) * toward < 0) lo = m else hi = m
    }
    return bridgePoint(left, (lo + hi) / 2).y
  }

  /** The lower portion runs inside the shell, which hides it. */
  fun traceShoulder(p: BodyContour, left: Boolean, trigger: Boolean) {
    if (grips.size != 2) return
    val k = .5522847498307936f; val g = grips[if (left) 0 else 1]
    val f = shoulderFlap(left, trigger); val sign = if (left) 1 else -1
    val px = g.peak.x; val py = g.peak.y; val sx = g.side.x; val sy = g.side.y
    val b = sy - py + f.T; val top = py - f.T
    val q = P(f.end.x, f.end.y - f.te); val dq = abs(q.x - px)
    val r = P(q.x + sign * f.cap, bridgeY(left, q.x + sign * f.cap) + 12)
    p.move(P(sx + sign * 12, sy + 10)); p.line(P(sx, sy))
    p.curve(P(sx, sy - b * k), P(px + (sx - px) * k, top), P(px, top))
    p.curve(P(px + sign * dq * .4f, top), P(q.x - sign * dq * .35f, q.y), q)
    p.curve(P(q.x + sign * f.cap * k, q.y), P(r.x, r.y - (r.y - q.y) * k), r)
    p.line(P(px + sign * dq * .3f, py + 60)); p.close()
  }
  fun flapPath(left: Boolean, trigger: Boolean) = contourPath { traceShoulder(it, left, trigger) }
  fun bumperPath(left: Boolean) = flapPath(left, false)
  fun topTriggerPath(left: Boolean) = flapPath(left, true)

  /** Generous strips from beyond the screen edge to the flap's inner end, clear of the wells. */
  fun shoulderHit(left: Boolean, trigger: Boolean): DesignRect {
    parts?.let { return GamepadParts.shoulderHit(it, left, trigger).rect() }
    val edge = shoulderFlap(left, false).innerX
    // As on iOS: the strip reaches 20 units past the screen's edge, so a thumb at the corner presses it.
    val x = if (left) -20f else edge
    val right = if (left) edge else width + 20
    val wells = listOf(face to faceDish) + listOfNotNull(leftStick, rightStick).map { it to stickWell } +
      if (hasDpad) listOf(dpad to dpadRecess) else emptyList()
    var bottom = (grips.getOrNull(if (left) 0 else 1)?.peak?.y ?: 64f) + 36
    for ((c, r) in wells) {
      val dx = max(max(x - c.x, c.x - right), 0f)
      if (dx < r) bottom = min(bottom, c.y - sqrt(r * r - dx * dx) - 2)
    }
    if(innerTriggers) {
      val a = Math.toRadians(kotlin.math.abs(innerTriggerAngle(left)).toDouble())
      val top = innerTriggerCenter(left).y - (kotlin.math.sin(a)*80 + kotlin.math.cos(a)*32).toFloat()/2 - 10
      bottom = min(bottom,top-2)
    }
    if (triggers && triggerStyle == Triggers.STACKED) return if (trigger) DesignRect(x, -20f, right, 32f) else DesignRect(x, 32f, right, max(32f, bottom))
    return DesignRect(x, -20f, right, bottom)
  }
  fun shoulderPath(left: Boolean, trigger: Boolean) = if (!trigger) bumperPath(left) else if (triggerStyle == Triggers.INNER) innerTriggerPath(left) else topTriggerPath(left)
  /** Bumper names sit on the front face; top-trigger names sit on their exposed top face. */
  fun shoulderLabel(left: Boolean, trigger: Boolean): P {
    if (trigger && triggerStyle == Triggers.INNER) return innerTriggerCenter(left)
    if (grips.size != 2) return P(0f, 0f)
    val f = shoulderFlap(left, trigger); val g = grips[if (left) 0 else 1]; val sign = if (left) 1 else -1
    val x = g.peak.x + sign * f.labelDx; val along = f.labelDx / max(1f, abs(f.end.x - g.peak.x))
    val thick = f.T + (f.te - f.T) * along; val edge = bridgeY(left, x)
    return P(x, if (trigger) edge - thick + flapDepth(f) / 2 else edge - (thick - flapDepth(f)) / 2)
  }
  fun shoulderLabelSize(left: Boolean, trigger: Boolean): Float {
    if (grips.size != 2) return 18f
    val f = shoulderFlap(left, trigger)
    val along = f.labelDx / max(1f, abs(f.end.x - grips[if (left) 0 else 1].peak.x))
    val face = if (trigger) flapDepth(f) else f.T + (f.te - f.T) * along - flapDepth(f)
    return min(if (trigger) 17f else 22f, face * if (trigger) 1.25f else .95f)
  }

  val facePositions: List<P?>
    get() = if (parts != null) listOf(null, null, null, null) else if (compact != null) {
      val ids = FACE_IDS.filter { it in compact.buttons }
      FACE_IDS.mapIndexed { i, id -> if (id !in ids) null else when (ids.size) {
        1 -> face
        2 -> P(face.x + if (ids.indexOf(id) == 0) 70 else -70, face.y + if (ids.indexOf(id) == 0) -62 else 62)
        else -> listOf(P(face.x, face.y - faceSpread), P(face.x + faceSpread, face.y), P(face.x, face.y + faceSpread), P(face.x - faceSpread, face.y))[i]
      } }
    } else if (twoButtons && practiceGlass != null) {
      val dx = if (acceptEast) 42 else -42
      listOf(null, P(face.x + dx, face.y - 140), P(face.x - dx, face.y - 140), null)
    } else if (twoButtons) listOf(null, P(face.x + 62, face.y - 40), P(face.x - 62, face.y + 40), null)
    else (faceRise ?: faceSpread).let { rise -> listOf(P(face.x, face.y - rise), P(face.x + faceSpread, face.y), P(face.x, face.y + rise), P(face.x - faceSpread, face.y)) }
  val faceDishBox: DesignRect
    get() = (faceDish + (faceRise?.let { it - faceSpread } ?: 0f)).let { up -> DesignRect(face.x - faceDish, face.y - up, face.x + faceDish, face.y + up) }
  /** How far round a face button a touch still counts, in radii. */
  val faceReach get() = if (compact != null) 1.12f else if (practiceGlass != null) 1.3f else 1.22f
  val faceButtonRadius get() = if (practiceGlass != null && twoButtons) 27f else if (twoButtons) faceRadius * 1.18f else faceRadius
  val hasDpad get() = parts == null && (leftStick == null || complete)
  fun dpadHits(minimum: Float = 44f): List<DesignRect> {
    val side = max(dpadArm*.7f,minimum/max(screen.scale,.001f));val reach=max(dpadArm*.66f,side)
    return listOf(P(0f,-1f),P(0f,1f),P(-1f,0f),P(1f,0f)).map { d -> val x=dpad.x+d.x*reach;val y=dpad.y+d.y*reach;DesignRect(x-side/2,y-side/2,x+side/2,y+side/2) }
  }
  fun dpadHitRadius(minimum: Float = 44f) = max(dpadRecess,dpadHits(minimum).maxOf{hypot(abs(it.centerX()-dpad.x)+it.width()/2,abs(it.centerY()-dpad.y)+it.height()/2)})
  /** Whether a touch at [p] is the D-pad's: anywhere in its well, and as far round it as a thumb needs, but
   *  not where SELECT or START answers. */
  fun dpadTakes(p: P, minimum: Float = 44f): Boolean {
    if (!hasDpad) return false
    val away = hypot(p.x - dpad.x, p.y - dpad.y)
    return away <= dpadRecess || away <= dpadHitRadius(minimum) &&
      !(hasSelect && menuHit(8, minimum).contains(p)) && !(hasStart && menuHit(9, minimum).contains(p))
  }
  val menuRadius get() = parts?.menuRadius?.toFloat() ?: if(portraitConsole)64f else if (compact != null) 23f else if (complete) 18f else 20f
  fun menuHit(id: Int, minimum: Float = 44f): DesignRect {
    // A built controller's MENU, SELECT and START boxes are its own (they give way to the parts).
    if (parts != null) return partTargets.firstOrNull { it.id == when (id) { 8 -> "menu.select"; 9 -> "menu.start"; else -> "options" } }?.rect?.rect() ?: DesignRect(0f, 0f, 0f, 0f)
    if (compact != null) {
      val c = if (id == 9) start else menu
      val half = max(23f, minimum / 2 / max(screen.scale, .001f))
      val middle = (menu.x + start.x) / 2
      return DesignRect(if (id == 9) max(middle, c.x - max(34f, half)) else c.x - half, c.y - half,
        if (id == 16 && hasStart) min(middle, c.x + half) else c.x + max(if (id == 9) 34f else 23f, half), c.y + half)
    }
    val half = max(menuRadius * 1.5f,minimum / 2 / max(screen.scale,.001f)); val c = if (id == 8) select else if (id == 9) start else menu
    val a = menu.x - menuRadius; val b = menu.x + menuRadius
    val reach = if (id == 16) half else max(pillLength + 16,half * 2) / 2
    var left = c.x - reach; var right = c.x + reach
    if (kind != Kind.CONSOLE) { if (id == 8) right = min(right,a) else if (id == 9) left = max(left,b) else { left = max(left,a); right = min(right,b) } }
    return DesignRect(left,max(0f,c.y-half),right,min(height,c.y+half))
  }
  /** Tangent curves through each grip's peak, side and base, joined by the bridge and waist: the
   *  same gentle curve on top and below, with horizontal tangents at the grips and the middle. */
  fun traceBody(p: BodyContour) {
    val b = bounds
    if (kind == Kind.CONSOLE || grips.size != 2) { p.roundedRect(b, bodyRadius); return }
    val (left, right) = grips; val k = 0.5522847498307936f; val mid = width / 2
    p.move(left.peak)
    var span = mid - left.peak.x
    p.curve(P(left.peak.x + span * 0.35f, left.peak.y), P(mid - span * 0.25f, topDip), P(mid, topDip))
    span = mid - right.peak.x
    p.curve(P(mid - span * 0.25f, topDip), P(right.peak.x + span * 0.35f, right.peak.y), right.peak)
    val (peak, side, base) = right
    p.curve(P(peak.x + (side.x - peak.x) * k, peak.y), P(side.x, side.y - (side.y - peak.y) * k), side)
    p.curve(P(side.x, side.y + (base.y - side.y) * k), P(base.x + (side.x - base.x) * k, base.y), base)
    val rs = base.x - mid; val ls = mid - left.base.x
    p.curve(P(base.x - rs * 0.35f, b.bottom), P(mid + rs * 0.25f, waist), P(mid, waist))
    p.curve(P(mid - ls * 0.25f, waist), P(left.base.x + ls * 0.35f, b.bottom), left.base)
    val (lp, sp, bp) = left
    p.curve(P(bp.x + (sp.x - bp.x) * k, bp.y), P(sp.x, sp.y + (bp.y - sp.y) * k), sp)
    p.curve(P(sp.x, sp.y - (sp.y - lp.y) * k), P(lp.x + (sp.x - lp.x) * k, lp.y), lp)
    p.close()
  }
  fun bodyOutline(): List<P> = contourPoints(::traceBody)
  fun bodyPath() = contourPath(::traceBody)
  fun outlinePath() = bodyPath()

  fun dpadPath(arm: Float = dpadArm, c: P = dpad): Path = Kit.crossPath(c, arm)

  fun pill(c: P, length: Float, thickness: Float, angleDeg: Float): Path {
    val p = Path()
    p.addRoundRect(RectF(-length / 2, -thickness / 2, length / 2, thickness / 2), thickness / 2, thickness / 2, Path.Direction.CW)
    val m = Matrix()
    m.postRotate(angleDeg)
    m.postTranslate(c.x, c.y)
    p.transform(m)
    return p
  }

  val pillAngle get() = -22f
  val pillLength get() = parts?.pillLength?.toFloat() ?: if (compact != null) 68f else if (complete) 64f else 74f
  val pillThickness get() = parts?.pillThickness?.toFloat() ?: if (complete) 25f else 26f
  val selectPath get() = pill(select, pillLength, pillThickness, pillAngle)
  val startPath get() = pill(start, pillLength, pillThickness, pillAngle)
  /** The full pad's SELECT, MENU and START, as in the SDK: as low and as far apart as looks right
   *  (dx 59..66, dy 28..35 from the screen's centre line and bottom edge), never closer than the
   *  minimum, and only while each key's name and caption stay clear of the other controls. */
  fun placeCenterKeys(cx: Float, screenBottom: Float): PadLayout {
    // The spot is chosen with the names at the design's gap.
    val design = if (closedNameGap == null) this else copy(closedNameGap = null)
    var best: Triple<Float, Float, Float>? = null
    for (dyStep in 35 downTo 28) for (dxStep in 66 downTo 59) {
      val dx = dxStep.toFloat(); val dy = dyStep.toFloat()
      val s = P(cx - dx, screenBottom + dy); val e = P(cx + dx, screenBottom + dy)
      if (design.nameClearance(s, dpad, dpadRecess) < 4f) continue
      val right = rightStick
      if (right != null && design.nameClearance(e, right, stickWell) < 4f) continue
      if (!captionClear(s) || !captionClear(e)) continue
      val score = (dy - 28f) / 7f + (dx - 59f) / 7f
      if (best == null || score > best.third) best = Triple(dx, dy, score)
    }
    val dx = best?.first ?: 59f; val dy = best?.second ?: 28f
    var placed = design.copy(select = P(cx - dx, screenBottom + dy), start = P(cx + dx, screenBottom + dy), menu = P(cx, screenBottom + dy + 1))
    // Where the keys had to take the closest spot (a notched phone), START's name can meet the
    // right stick's well at the design's gap: there the gap closes only as far as keeps both names
    // clear, never under the gap they had before the keys sat in wells (as in the SDK and on iPhone).
    while (placed.nameGap > MIN_NAME_GAP && placed.namesCrowded()) placed = placed.copy(closedNameGap = placed.nameGap - 0.5f)
    return placed
  }
  /** SELECT's name within 4 units of the D-pad's recess, or START's within 4 of the right stick's well. */
  private fun namesCrowded(): Boolean =
    nameClearance(select, dpad, dpadRecess) < 4f || rightStick?.let { nameClearance(start, it, stickWell) < 4f } == true
  /** How far a key's printed name (about 32 x 7.5 units, along the lean) stays outside a round well. */
  fun nameClearance(key: P, well: P, radius: Float): Float {
    val a = Math.toRadians(pillAngle.toDouble()); val at = labelCenter(key, nameGap)
    var closest = Double.MAX_VALUE
    var i = -16.0
    while (i <= 16.0) {
      for (j in doubleArrayOf(-3.75, 3.75)) {
        val px = at.x + i * Math.cos(a) - j * Math.sin(a); val py = at.y + i * Math.sin(a) + j * Math.cos(a)
        closest = minOf(closest, Math.hypot(px - well.x, py - well.y))
      }
      i += 0.5
    }
    return (closest - radius).toFloat()
  }
  private fun captionClear(key: P): Boolean {
    val x = key.x - 21f; val y = key.y + 43f; val w = 42f; val h = 12f
    val circles = facePositions.filterNotNull().map { it to faceButtonRadius } + listOfNotNull(dpad to dpadArm, leftStick?.let { it to stickWell }, rightStick?.let { it to stickWell })
    return circles.all { (c, r) -> Math.hypot(maxOf(x - c.x, c.x - x - w, 0f).toDouble(), maxOf(y - c.y, c.y - y - h, 0f).toDouble()) >= r }
  }
  /** How far below a pill's edge its printed name is centred: past the key's 3-unit well and
   *  SCAN QR's light round it, so the light never touches the letters (Kaan, 18 Dec 2026). On a
   *  screen too tight for that (the keys took their closest spot) it closes only as far as keeps
   *  the names clear, never under [MIN_NAME_GAP] (the SDK's keyNameGap). */
  val nameGap get() = closedNameGap ?: centreNameGap(kind)
  /** SCAN QR's glow round its light pipe, in design units: 3.5 at the design's gap, shorter where
   *  the gap closed (never under 1), so the light keeps clear of the name's capitals (18 Dec 2026,
   *  as on iPhone). The wheel and flight stick keep [Kit.SCAN_RING_GLOW]; the Remote's is
   *  [Kit.REMOTE_SCAN_GLOW]. */
  val scanGlow get() = min(Kit.SCAN_RING_GLOW, max(1f, nameGap - 8f))
  /** The size of SELECT's, MENU's and START's printed names (and what they read before a game). */
  val keyNameSize get() = if (complete) 10f else 11f
  /** How much larger than [keyNameSize] this layout prints in its own units, so its names look the
   *  size the gamepad prints them: 1, except on the upright console (the Remote's menu), whose
   *  units are smaller on screen by the same phone's landscape units over its upright ones (2.09
   *  on a tall phone, 1.78 at 16:9). */
  val nameScale get() = if (portraitConsole) screen.width / ScreenFit.fitting(screen.height, screen.width).height else 1f
  /** MENU's printed name (BACK on the console, where the key steps back): its size, and its centre
   *  under the key, past the key's well. */
  val menuNameSize get() = keyNameSize * nameScale
  val menuNameCenter get() = P(menu.x, menu.y + menuRadius + (if (complete) 11f else 13f) * nameScale)
  fun labelCenter(below: P, gap: Float): P {
    val a = Math.toRadians(pillAngle.toDouble()); val d = pillThickness / 2 + gap
    return P(below.x - sin(a).toFloat() * d, below.y + cos(a).toFloat() * d)
  }

  fun circle(c: P, r: Float) = Path().apply { addCircle(c.x, c.y, r, Path.Direction.CW) }

  /** This canvas, for a parts layout. */
  fun partsScreen(density: Float = 1f) = screen.partsScreen(kind == Kind.COMPACT, density)
  /** This built-in layout's numbers, for a parts layout that keeps them (a game named or coloured
   *  the buttons of a built-in combination: [GamepadParts.fromBuiltIn]). */
  fun builtInParts(): GamepadParts.BuiltIn {
    fun pt(p: P) = GamepadParts.Pt(p.x.toDouble(), p.y.toDouble())
    val inner = triggers && triggerStyle == Triggers.INNER
    return GamepadParts.BuiltIn(if (complete) "complete" else "classic", pt(dpad), dpadRecess.toDouble(), dpadArm.toDouble(), pt(face), faceDish.toDouble(),
      faceButtonRadius.toDouble(), faceSpread.toDouble(), twoButtons, facePositions.map { it?.let(::pt) }, leftStick?.let(::pt), rightStick?.let(::pt),
      stickWell.toDouble(), stickCap.toDouble(), GamepadParts.Box(lcd.left.toDouble(), lcd.top.toDouble(), lcd.width().toDouble(), lcd.height().toDouble()),
      pt(brand), brandSize.toDouble(), pt(select), pt(start), pt(menu), menuRadius.toDouble(), pillLength.toDouble(), pillThickness.toDouble(),
      triggers, triggerStyle.id, grips.map { GamepadParts.Grip(pt(it.peak), pt(it.side), pt(it.base)) }, topDip.toDouble(), waist.toDouble(),
      if (inner) listOf(true, false).map { GamepadParts.Trigger(pt(innerTriggerCenter(it)), 90.0, 36.0, innerTriggerAngle(it).toDouble()) } else null,
      closedNameGap?.toDouble())
  }
}

/** A closed polygon whose corners are rounded with the given radii (90 degree corners: exact quarter circles). */
fun roundedPolygon(points: List<P>, radii: List<Float>): Path {
  val n = points.size
  val p = Path()
  val k = 0.5523f
  fun towards(from: P, to: P, d: Float): P {
    val len = hypot(to.x - from.x, to.y - from.y)
    return if (len == 0f) from else P(from.x + (to.x - from.x) / len * d, from.y + (to.y - from.y) / len * d)
  }
  for (i in 0 until n) {
    val prev = points[(i - 1 + n) % n]
    val corner = points[i]
    val next = points[(i + 1) % n]
    val r = radii[i]
    val a = towards(corner, prev, r)
    val b = towards(corner, next, r)
    if (i == 0) p.moveTo(a.x, a.y) else p.lineTo(a.x, a.y)
    p.cubicTo(a.x + (corner.x - a.x) * k, a.y + (corner.y - a.y) * k, b.x + (corner.x - b.x) * k, b.y + (corner.y - b.y) * k, b.x, b.y)
  }
  p.close()
  return p
}

/** Colour helpers matching UIColor.shade / mix on iOS. */
object Colors {
  fun hex(s: String): Int = Color.parseColor(s)
  fun alpha(c: Int, a: Float): Int = Color.argb((a.coerceIn(0f, 1f) * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))
  /** Scale brightness by (1 + amount), like UIColor.shade. */
  fun shade(c: Int, amount: Float): Int {
    val hsv = FloatArray(3)
    Color.colorToHSV(c, hsv)
    hsv[2] = (hsv[2] * (1 + amount)).coerceIn(0f, 1f)
    return Color.HSVToColor(Color.alpha(c), hsv)
  }
  fun mix(a: Int, b: Int, t: Float): Int = Color.argb(
    (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(),
    (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
    (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
  )
  val WHITE = Color.WHITE
  val BLACK = Color.BLACK
  const val CLEAR = Color.TRANSPARENT
}

/** Controller finishes: seven free looks, plus Pro colours, materials and animation. */
data class PadTheme(
  val id: String,
  val name: String,
  val pro: Boolean,
  val fx: FX,
  val bodyTop: Int,
  val bodyBottom: Int,
  val rimLight: Int,
  val dish: Int,
  val dpadRecess: Int,
  val dpad: Int,
  /** Face colours by position: north, east, south, west. */
  val buttons: List<Int>,
  val labels: List<Int>,
  val rubber: Int,
  val print: Int,
  val bumper: Int,
  val stick: Int,
  val bezel: Int,
  val lcdBack: Int,
  val lcdInk: Int,
  val lcdGlow: Boolean,
  val accent: List<Int>,
  val split: List<Int>? = null,
  val texture: Texture = Texture.NONE,
  val bodyID: String? = null, val buttonsID: String? = null, val screenID: String? = null,
  val buttonFX: FX? = null,
  val buttonAccent: List<Int>? = null,
  val bodyFX: FX? = null,
  val mixed: Boolean = false,
  val buttonRims: List<Int?> = List(4) { null },
  val dpadRim: Int? = null,
  val stickRim: Int? = null,
  /** Camo: the patches' colours (their alpha included). Metal: its light and its shadow. */
  val pattern: List<Int>? = null,
  /** Gold keys: the buttons and D-pad glint in this colour as the phone tilts (null: plain keys). */
  val keyMetal: Int? = null,
  /** Matte (LookColour): no sheen sweep, a softer highlight and edge light, a weaker and slower
   *  metal light, and a fine fixed grain. Glossy is the look as designed. */
  val matte: Boolean = false,
  /** The + in the logo when the accent slot has the player's own colour (null: as designed). */
  val plus: Int? = null,
  /** The colour slots the player recoloured ([LookColour.SLOTS]), so a part drawn its own way for
   *  Classic (the Remote's mould) shows the colour instead. */
  val ownColours: Set<String> = emptySet(),
) {
  val controlFX get() = buttonFX ?: fx
  val controlAccent get() = buttonAccent ?: accent
  val materialFX get() = bodyFX ?: fx
  enum class FX { NONE, NEON, CRYSTAL, AFTERGLOW, INDIGO, SHEEN, GALAXY, LAVA, SYNTHWAVE, AURORA, RAINBOW }
  /** Wood, carbon weave, camo patches, camo in square pixels (DIGITAL), or polished metal (its light is drawn in the effect pass, and follows the tilt). */
  enum class Texture { NONE, WOOD, CARBON, CAMO, DIGITAL, METAL }

  companion object {
    private fun h(s: String) = Colors.hex(s)
    private fun ha(s: String, a: Float) = Colors.alpha(Colors.hex(s), a)

    val classic = PadTheme(
      "classic", "Classic", false, FX.NONE,
      h("#dedcd6"), h("#b9b6ae"), Colors.alpha(Color.WHITE, 0.7f),
      h("#a8a3b6"), h("#c6c3bd"), h("#26262b"),
      listOf(h("#3f6fd9"), h("#d93a3f"), h("#f2b51d"), h("#2f9b55")),
      listOf(Color.WHITE, Color.WHITE, h("#4a3605"), Color.WHITE),
      h("#6c6976"), h("#625e76"), h("#cfccc6"), h("#2a2a30"),
      h("#4a4856"), h("#a9b88d"), h("#1f3020"), false, emptyList(),
    )
    val neon = PadTheme(
      "neon", "Neon", true, FX.NEON,
      h("#1d1c26"), h("#0d0c12"), ha("#7df9ff", 0.35f),
      h("#15141c"), h("#16151d"), h("#0b0b10"),
      listOf(h("#1fd4ff"), h("#ff3ea5"), h("#ffb020"), h("#5cff7a")),
      listOf(Color.WHITE, Color.WHITE, h("#2a1800"), h("#062a10")),
      h("#24222e"), h("#8c88a8"), h("#22212c"), h("#121118"),
      h("#08080c"), h("#03070a"), h("#5ff3ff"), true,
      listOf(h("#22d3ee"), h("#a855f7"), h("#f472b6"), h("#22d3ee")),
    )
    val crystal = PadTheme(
      "crystal", "Crystal", true, FX.CRYSTAL,
      ha("#9fb4c8", 0.55f), ha("#3c4a5a", 0.7f), Colors.alpha(Color.WHITE, 0.85f),
      ha("#2c3846", 0.6f), ha("#56677a", 0.5f), h("#1d2530"),
      listOf(h("#6ea8ff"), h("#ff6b81"), h("#ffd166"), h("#5ee0a0")),
      listOf(Color.WHITE, Color.WHITE, h("#4a3605"), h("#06311e")),
      h("#33404e"), h("#c4d3e2"), ha("#8ea3b8", 0.7f), h("#1d2530"),
      h("#1a222c"), h("#0d1a24"), h("#bfe8ff"), true,
      // The browser's order: its + and press light are the ice blue (look-colour accent slot).
      listOf(h("#bfe8ff"), Color.WHITE),
    )
    val afterglow = PadTheme(
      "afterglow", "Afterglow", true, FX.AFTERGLOW,
      h("#43246b"), h("#e2603a"), ha("#ffd2a8", 0.7f),
      h("#2a1640"), h("#5a2e6e"), h("#1c1024"),
      listOf(h("#8ec5ff"), h("#ff5c7a"), h("#ffc857"), h("#7ee8a2")),
      listOf(h("#0f2440"), Color.WHITE, h("#4a3000"), h("#0a3018")),
      h("#2a1736"), h("#ffd9c0"), h("#5b2d78"), h("#1c1024"),
      h("#1a0d22"), h("#1a0b14"), h("#ffb38a"), true,
      listOf(h("#ff8a4c"), h("#ff4f8b"), h("#a855f7")),
    )
    val indigo = PadTheme(
      "indigo", "Indigo", true, FX.INDIGO,
      h("#3a3c9a"), h("#22236a"), ha("#c7c9ff", 0.6f),
      h("#2a2b78"), h("#30318a"), h("#14143a"),
      listOf(h("#e7e6ff"), h("#b9b6ff"), h("#e7e6ff"), h("#b9b6ff")),
      listOf(h("#2a2b78"), h("#2a2b78"), h("#2a2b78"), h("#2a2b78")),
      h("#1d1e55"), h("#b9bbf5"), h("#4a4cb0"), h("#14143a"),
      h("#141540"), h("#0c0d2a"), h("#c9cbff"), true,
      listOf(h("#8b8dff"), h("#e0e1ff")),
    )
    val all: List<PadTheme> get() = FinishCatalog.shelves.flatMap { it.finishes }
    fun named(id: String): PadTheme = all.firstOrNull { it.id == id } ?: classic
  }
}

/** The bundled typefaces: Nunito (OFL) stands in for SF Rounded, Silkscreen (OFL) for the LCD. */
object Fonts {
  private var assets: AssetManager? = null
  private val rounded = HashMap<Int, Typeface>()
  private var pixelRegular: Typeface? = null
  private var pixelBold: Typeface? = null

  fun init(manager: AssetManager) {
    assets = manager
  }

  /** Rounded type at a weight (800 heavy, 900 black), like SF Rounded on iOS. */
  fun rounded(weight: Int): Typeface = rounded.getOrPut(weight) {
    val a = assets ?: return@getOrPut Typeface.DEFAULT_BOLD
    try {
      Typeface.Builder(a, "fonts/Nunito.ttf").setFontVariationSettings("'wght' $weight").build()
    } catch (_: Exception) {
      Typeface.DEFAULT_BOLD
    }
  }

  /** The pixel face whatever the language: key legends, codes and the moulded brand, which are
   *  Latin by design. */
  fun keycap(bold: Boolean): Typeface {
    val a = assets ?: return Typeface.MONOSPACE
    if (bold) { pixelBold = pixelBold ?: runCatching { Typeface.createFromAsset(a, "fonts/Silkscreen-Bold.ttf") }.getOrDefault(Typeface.MONOSPACE); return pixelBold!! }
    pixelRegular = pixelRegular ?: runCatching { Typeface.createFromAsset(a, "fonts/Silkscreen-Regular.ttf") }.getOrDefault(Typeface.MONOSPACE)
    return pixelRegular!!
  }
  private var scriptRegular: Typeface? = null
  private var scriptBold: Typeface? = null
  fun pixel(bold: Boolean): Typeface {
    val a = assets ?: return Typeface.MONOSPACE
    // Keep a readable fallback if a future catalog needs characters outside the bundled LCD faces.
    if (!L10n.catalog.pixelSafe) {
      if (bold) return scriptBold ?: Typeface.create("sans-serif-condensed", Typeface.BOLD).also { scriptBold = it }
      return scriptRegular ?: Typeface.create("sans-serif-condensed", Typeface.NORMAL).also { scriptRegular = it }
    }
    if (bold) {
      pixelBold = pixelBold ?: runCatching { Typeface.createFromAsset(a, "fonts/Silkscreen-Bold.ttf") }.getOrDefault(Typeface.MONOSPACE)
      return pixelBold!!
    }
    pixelRegular = pixelRegular ?: runCatching { Typeface.createFromAsset(a, "fonts/Silkscreen-Regular.ttf") }.getOrDefault(Typeface.MONOSPACE)
    return pixelRegular!!
  }
}

/**
 * Painting helpers for modeled plastic, in device space: paths come in design units and are mapped
 * through [m]; every length (blur, offset, radius) is scaled by [s]. Drawing in device space keeps
 * soft shadows exact whatever the canvas does with its matrix. Use on a software canvas (a cached
 * bitmap) so shadows render on every Android version.
 */
class Pen(val m: Matrix, val s: Float) {
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
  private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

  fun dev(p: Path): Path = Path(p).apply { transform(m) }
  fun pt(x: Float, y: Float): PointF {
    val a = floatArrayOf(x, y)
    m.mapPoints(a)
    return PointF(a[0], a[1])
  }
  fun pt(p: P) = pt(p.x, p.y)

  /** Core Graphics blur to an Android shadow radius (both Gaussian; matched by eye on device). */
  private fun radius(blur: Float) = max(0.01f, blur * s * 0.87f)

  fun linear(c: Canvas, path: Path, colors: IntArray, fx: Float, fy: Float, tx: Float, ty: Float, positions: FloatArray? = null) {
    val a = pt(fx, fy)
    val b = pt(tx, ty)
    // A shader still takes the paint's alpha: reset it after any translucent fill.
    fill.color = Color.BLACK
    fill.shader = LinearGradient(a.x, a.y, if (a.x == b.x && a.y == b.y) b.x + 0.01f else b.x, b.y, colors, positions, Shader.TileMode.CLAMP)
    c.drawPath(dev(path), fill)
    fill.shader = null
  }

  fun radial(c: Canvas, path: Path, colors: IntArray, cx: Float, cy: Float, r: Float, positions: FloatArray? = null) {
    val a = pt(cx, cy)
    fill.color = Color.BLACK
    fill.shader = RadialGradient(a.x, a.y, max(0.01f, r * s), colors, positions, Shader.TileMode.CLAMP)
    c.drawPath(dev(path), fill)
    fill.shader = null
  }

  fun fillPath(c: Canvas, path: Path, color: Int) {
    fill.shader = null
    fill.color = color
    c.drawPath(dev(path), fill)
  }

  /** Even-odd fill (a gear with a hole, for example). */
  fun fillEvenOdd(c: Canvas, path: Path, color: Int) {
    val d = dev(path).apply { fillType = Path.FillType.EVEN_ODD }
    fill.shader = null
    fill.color = color
    c.drawPath(d, fill)
  }

  /** A shadow cast inside the path (a recess, or the inside edge of a lit rim). */
  fun inner(c: Canvas, path: Path, dx: Float, dy: Float, blur: Float, color: Int) {
    val d = dev(path)
    val b = RectF()
    d.computeBounds(b, true)
    val pad = blur * s * 4 + max(abs(dx), abs(dy)) * s * 2 + 4
    // The frame around the shape, cut with a real difference: glyphs from variable fonts have
    // overlapping contours, which an even-odd hole would turn into seams.
    val frame = Path().apply { addRect(b.left - pad, b.top - pad, b.right + pad, b.bottom + pad, Path.Direction.CW) }
    val hole = Path()
    if (!hole.op(frame, d, Path.Op.DIFFERENCE)) {
      hole.fillType = Path.FillType.EVEN_ODD
      hole.addPath(frame)
      hole.addPath(d)
    }
    // The frame is drawn well off to the side and only its shadow is brought back. Drawn in
    // place, the frame's own antialiased edge, under the shape's antialiased clip, left a
    // one-pixel dark line just inside every inner-shadowed edge.
    val away = b.width() + 2 * pad + 64
    hole.offset(away, 0f)
    c.save()
    c.clipPath(d)
    shadow.color = Color.BLACK
    shadow.setShadowLayer(radius(blur), dx * s - away, dy * s, color)
    c.drawPath(hole, shadow)
    shadow.clearShadowLayer()
    c.restore()
  }

  /** A shadow cast outside the path only (the shape itself is not filled). */
  /**
   * A shadow cast by [path]. With [on], it falls only on those parts (design units): a body's
   * shadow never falls on the screen around the controller, which is where its glow is.
   */
  fun drop(c: Canvas, path: Path, dx: Float, dy: Float, blur: Float, color: Int, on: Path? = null) {
    val d = dev(path)
    c.save()
    c.clipOutPath(d)
    if (on != null) c.clipPath(dev(on))
    shadow.color = Color.BLACK
    shadow.setShadowLayer(radius(blur), dx * s, dy * s, color)
    c.drawPath(d, shadow)
    shadow.clearShadowLayer()
    c.restore()
  }

  /** A stroked path; with a glow colour it gets a soft halo of that colour. Its ends are round, or cut
   *  straight with [cut] (a light in a ring keeps clear of the next). */
  fun stroke(c: Canvas, path: Path, color: Int, width: Float, glow: Int? = null, glowBlur: Float = 0f, dash: FloatArray? = null, cut: Boolean = false) =
    strokeLit(c, path, color, width, glow, radius(glowBlur), dash, cut)

  /**
   * A stroke [width] units wide with a halo like a Core Animation shape layer's shadow: [glowRadius]
   * is that layer's shadowRadius in units, which blurs as a Gaussian of that deviation. A Core
   * Graphics blur ([stroke]'s glowBlur) spreads about half as far for the same number. The halo is
   * the stroke's own shadow, never a wider stroke, so the band stays [width] wide.
   */
  fun strokeLayerGlow(c: Canvas, path: Path, color: Int, width: Float, glow: Int, glowRadius: Float, cut: Boolean = false) =
    strokeLit(c, path, color, width, glow, layerShadowRadius(glowRadius, s), null, cut)

  private fun strokeLit(c: Canvas, path: Path, color: Int, width: Float, glow: Int?, shadowRadius: Float, dash: FloatArray?, cut: Boolean = false) {
    line.color = color
    line.strokeWidth = width * s
    line.strokeCap = if (cut) Paint.Cap.BUTT else Paint.Cap.ROUND
    line.strokeJoin = Paint.Join.ROUND
    line.pathEffect = dash?.let { android.graphics.DashPathEffect(FloatArray(it.size) { i -> it[i] * s }, 0f) }
    if (glow != null) line.setShadowLayer(shadowRadius, 0f, 0f, glow) else line.clearShadowLayer()
    c.drawPath(dev(path), line)
    line.clearShadowLayer()
    line.pathEffect = null
  }

  /** Fill with a soft glow of the fill's colour around it (neon letters). */
  fun fillGlow(c: Canvas, path: Path, color: Int, glow: Int, blur: Float) {
    fill.shader = null
    fill.color = color
    fill.setShadowLayer(radius(blur), 0f, 0f, glow)
    c.drawPath(dev(path), fill)
    fill.clearShadowLayer()
  }

  /**
   * A word with an emoji in it ([hasPictures]), centred on what is seen of it, at [size] or smaller until it is
   * no wider than [room]. An emoji has no outline, so this is drawn as text and not as a path.
   */
  fun pictured(c: Canvas, word: String, typeface: Typeface, size: Float, cx: Float, cy: Float, room: Float, ink: Int) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.typeface = typeface; paint.textSize = size * s
    val wide = paint.measureText(word)
    if (wide > room * s) paint.textSize *= room * s / wide
    val seen = Rect().also { paint.getTextBounds(word, 0, word.length, it) }
    val at = pt(cx, cy); val x = at.x - seen.exactCenterX(); val y = at.y - seen.exactCenterY()
    paint.color = ink
    c.drawText(word, x, y, paint)
  }

  companion object {
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Whether a letter of [text] has no outline, as an emoji: a path of it would be empty. */
    fun hasPictures(text: String) = Graphemes.of(text).any { it.isNotBlank() && textPath(it, Fonts.rounded(800), 100f, 0f).isEmpty }

    /** The deviation, in pixels, of the Gaussian that Skia blurs a shadow radius of [radius]
     *  pixels with (Android's setShadowLayer, in software and on the GPU). */
    fun shadowSigma(radius: Float) = if (radius > 0f) SKIA_SIGMA_PER_RADIUS * radius + 0.5f else 0f
    private const val SKIA_SIGMA_PER_RADIUS = 0.57735f

    /** A Core Animation shadowRadius of [r] units, at [s] pixels a unit, as an Android shadow radius:
     *  Core Animation blurs as a Gaussian of deviation r (measured on iPhone: SCAN QR's ring, radius
     *  3.5, fades as a deviation of 3.3 units), so this is the radius Skia blurs as r * s pixels. */
    fun layerShadowRadius(r: Float, s: Float) = max(0.01f, (r * s - 0.5f) / SKIA_SIGMA_PER_RADIUS)

    /** [text] printed in the slot drawn for [english]: a longer translation shrinks about its centre to
     *  the English ink width (plus [slack]), so a printed name never runs into the next part. [slot]
     *  is the longest English word the same place prints, when that is wider than [english]. */
    fun glyphsFit(text: String, english: String, typeface: Typeface, size: Float, cx: Float, cy: Float, tracking: Float = 0f, slack: Float = 1.15f, slot: String = english): Path {
      val path = glyphs(text, typeface, size, cx, cy, tracking)
      if (text == english) return path
      fun ink(word: String) = RectF().also { glyphs(word, typeface, size, cx, cy, tracking).computeBounds(it, true) }.width()
      val room = max(ink(english), if (slot == english) 0f else ink(slot)) * slack
      val ink = RectF().also { path.computeBounds(it, true) }
      if (ink.width() > room && room > 0f) path.transform(android.graphics.Matrix().apply { setScale(room / ink.width(), room / ink.width(), cx, cy) })
      return path
    }

    /** The even scale, never above 1, that brings ink [w] by [h] inside [roomW] by [roomH]. */
    fun shrinkToFit(w: Float, h: Float, roomW: Float, roomH: Float): Float =
      if (w <= 0f || h <= 0f) 1f else min(1f, min(max(0f, roomW) / w, max(0f, roomH) / h))

    /** [text] at [size] (its largest), centred by its ink on ([cx], [cy]) and shrunk evenly about that
     *  centre until its ink fits [roomW] by [roomH]. Short words keep [size]. */
    fun glyphsInside(text: String, typeface: Typeface, size: Float, cx: Float, cy: Float, roomW: Float, roomH: Float, tracking: Float = 0f): Path {
      val path = glyphs(text, typeface, size, cx, cy, tracking)
      val ink = RectF().also { path.computeBounds(it, true) }
      val k = shrinkToFit(ink.width(), ink.height(), roomW, roomH)
      if (k < 1f) path.transform(android.graphics.Matrix().apply { setScale(k, k, cx, cy) })
      return path
    }

    /** A name on a round key of radius [r], centred on ([cx], [cy]) and never wider than 1.65 radii,
     *  as in the browser: a long one gets a little smaller, then narrower. */
    fun keyName(text: String, typeface: Typeface, size: Float, cx: Float, cy: Float, r: Float): Path {
      val path = glyphs(text, typeface, size, cx, cy)
      val width = RectF().also { path.computeBounds(it, true) }.width()
      val k = if (width > 0f) r * 1.65f / width else 1f
      if (k < 1f) path.transform(android.graphics.Matrix().apply { setScale(k, max(k, 0.75f), cx, cy) })
      return path
    }

    /** Text as a glyph path in design units, centred on its visible ink (so letters sit dead centre).
     *  Up and down it centres on the letters without their accents, so a Ş's cedilla or an İ's dot
     *  hangs outside the centring like a descender instead of lifting or dropping the word (PAYLAŞ
     *  sat high on SHARE). */
    fun glyphs(text: String, typeface: Typeface, size: Float, cx: Float, cy: Float, tracking: Float = 0f): Path {
      val path = textPath(text, typeface, size, tracking)
      val b = RectF()
      path.computeBounds(b, true)
      val letters = withoutAccents(text)
      val middle = if (letters == text || letters.isBlank()) b.centerY()
        else RectF().also { textPath(letters, typeface, size, tracking).computeBounds(it, true) }.let { if (it.isEmpty) b.centerY() else it.centerY() }
      path.offset(cx - b.centerX(), cy - middle)
      return path
    }
    private fun textPath(text: String, typeface: Typeface, size: Float, tracking: Float): Path {
      glyphPaint.typeface = typeface
      glyphPaint.textSize = size
      glyphPaint.letterSpacing = tracking / size
      return Path().also { glyphPaint.getTextPath(text, 0, text.length, 0f, 0f, it) }
    }
    private val accents = Regex("\\p{Mn}+")
    /** [text] without its combining accents (Ş is S, İ is I), recomposed so Hangul and the like stay whole. */
    fun withoutAccents(text: String): String =
      java.text.Normalizer.normalize(accents.replace(java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD), ""), java.text.Normalizer.Form.NFC)

    /** [lines] as one glyph path at [size], their baselines [pitch] sizes apart: each line centred
     *  on [cx] by its ink, the block on [cy]. One line is [glyphs]. */
    fun glyphLines(lines: List<String>, typeface: Typeface, size: Float, cx: Float, cy: Float, pitch: Float = 1.15f): Path {
      if (lines.size == 1) return glyphs(lines[0], typeface, size, cx, cy)
      glyphPaint.typeface = typeface
      glyphPaint.textSize = size
      glyphPaint.letterSpacing = 0f
      val block = Path()
      val b = RectF()
      lines.forEachIndexed { i, line ->
        val path = Path()
        glyphPaint.getTextPath(line, 0, line.length, 0f, i * size * pitch, path)
        path.computeBounds(b, true)
        path.offset(cx - b.centerX(), 0f)
        block.addPath(path)
      }
      block.computeBounds(b, true)
      block.offset(0f, cy - b.centerY())
      return block
    }

    fun angleDeg(dx: Float, dy: Float) = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
    fun clamp01(v: Float) = min(1f, max(0f, v))
  }
}

/** The caption places, in design units: ControllerPad prints a desktop's captions there. */
fun PadLayout.captionBoxes(): Map<String, DesignRect> {
  // The standalone handheld has no desktop captions or shoulder bridge.
  if (practiceGlass != null) return emptyMap()
  val l = this; val out = linkedMapOf<String, DesignRect>()
  // A built controller's slots: a game's caption is printed at the part control that sends it.
  l.parts?.let { pl -> GamepadParts.captionBoxes(pl).forEach { (id, b) -> out[id] = b.rect() }; return out }
  fun box(id: String, x: Float, y: Float, w: Float, h: Float) { out[id] = DesignRect(x, y, x + w, y + h) }
  l.facePositions.forEachIndexed { i, p -> if (p != null) box(FACE_IDS[i], p.x - l.faceButtonRadius * .9f, p.y + l.faceButtonRadius + 7, l.faceButtonRadius * 1.8f, 18f) }
  if (l.hasDpad) box("dpad", l.dpad.x - 70, l.dpad.y + if (l.complete) -l.dpadRecess - 25 else l.dpadRecess + 8, 140f, 16f)
  listOf(l.leftStick, l.rightStick).forEachIndexed { i, p -> if (p != null) box("stick.${if(i == 0) "left" else "right"}", p.x - 75, p.y + if (i == 1) -l.stickWell - 25 else l.stickWell + 8, 150f, 16f) }
  if (l.kind !in listOf(PadLayout.Kind.CONSOLE, PadLayout.Kind.COMPACT)) {
    for (left in listOf(true, false)) {
      val p = l.shoulderLabel(left, false); val x = p.x + if (left) 24 else -104
      val y = max(l.bridgeY(left, x), l.bridgeY(left, x + 80)) + 6
      // As tall as a face button's caption: a key name here was printed at about half that size.
      box("shoulder.${if(left) "left" else "right"}", x, y, 80f, 18f)
      if (l.triggers) { val t = l.shoulderLabel(left, true); box("trigger.${if(left) "left" else "right"}", if(l.innerTriggers) t.x - 38 else x, if(l.innerTriggers) t.y + 24 else y + 22, if(l.innerTriggers) 76f else 80f, 18f) }
    }
    box("menu.select", l.select.x - 21, l.select.y + 43, 42f, 12f)
    box("menu.start", l.start.x - 21, l.start.y + 43, 42f, 12f)
  }
  return out
}

// Stick captions (the iPhone's PadDesign.swift: PrintedShape and stickCaption).

/** Something printed or pressed that a caption keeps clear of, in design units: a round well or
 *  button, or a straight-edged shape (a key along its lean, a printed name, a box). */
sealed class PrintedShape {
  data class Circle(val c: P, val r: Float) : PrintedShape()
  data class Polygon(val points: List<P>) : PrintedShape()

  /** The stretch of x it covers between the heights [y0] and [y1] (null when wholly above or below). */
  fun span(y0: Float, y1: Float): ClosedFloatingPointRange<Float>? = when (this) {
    is Circle -> {
      val dy = maxOf(0f, y0 - c.y, c.y - y1)
      if (dy >= r) null else kotlin.math.sqrt(r * r - dy * dy).let { (c.x - it)..(c.x + it) }
    }
    is Polygon -> {
      val xs = mutableListOf<Float>()
      points.forEachIndexed { i, a ->
        val b = points[(i + 1) % points.size]
        if (a.y in y0..y1) xs += a.x
        for (y in listOf(y0, y1)) if ((a.y - y) * (b.y - y) < 0) xs += a.x + (b.x - a.x) * (y - a.y) / (b.y - a.y)
      }
      if (xs.isEmpty()) null else xs.min()..xs.max()
    }
  }
  /** Whether it overlaps a rectangle (touching is not overlapping). Polygons here are convex. */
  fun meets(rect: DesignRect): Boolean = when (this) {
    is Circle -> {
      val dx = maxOf(rect.left - c.x, c.x - rect.right, 0f); val dy = maxOf(rect.top - c.y, c.y - rect.bottom, 0f)
      dx * dx + dy * dy < r * r
    }
    is Polygon -> span(rect.top, rect.bottom)?.let { it.endInclusive > rect.left && it.start < rect.right } ?: false
  }
  companion object {
    fun box(r: DesignRect): PrintedShape = Polygon(listOf(P(r.left, r.top), P(r.right, r.top), P(r.right, r.bottom), P(r.left, r.bottom)))
    /** A pill [length] x [thickness] centred on [c] and turned by [degrees]: SELECT's and START's wells, L2's and R2's inside the body. */
    fun capsule(c: P, length: Float, thickness: Float, degrees: Float): PrintedShape {
      val r = thickness / 2; val reach = max(0f, length / 2 - r)
      val ends = (0..8).map { P(reach + r * kotlin.math.cos(Math.toRadians(-90.0 + it * 22.5)).toFloat(), r * kotlin.math.sin(Math.toRadians(-90.0 + it * 22.5)).toFloat()) }
      val outline = ends + ends.map { P(-it.x, -it.y) }
      val a = Math.toRadians(degrees.toDouble()); val cs = kotlin.math.cos(a).toFloat(); val sn = kotlin.math.sin(a).toFloat()
      return Polygon(outline.map { P(c.x + it.x * cs - it.y * sn, c.y + it.x * sn + it.y * cs) })
    }
    fun oval(r: DesignRect): PrintedShape = Polygon((0 until 32).map { val a = it * Math.PI / 16
      P(r.centerX() + kotlin.math.cos(a).toFloat() * r.width() / 2, r.centerY() + kotlin.math.sin(a).toFloat() * r.height() / 2) })
    /** A [w] x [h] box centred on [c] and turned by [degrees], as SELECT and START lean with their names. */
    fun turned(c: P, w: Float, h: Float, degrees: Float): PrintedShape {
      val a = Math.toRadians(degrees.toDouble()); val cs = kotlin.math.cos(a).toFloat(); val sn = kotlin.math.sin(a).toFloat()
      return Polygon(listOf(-w / 2 to -h / 2, w / 2 to -h / 2, w / 2 to h / 2, -w / 2 to h / 2).map { (x, y) -> P(c.x + x * cs - y * sn, c.y + x * sn + y * cs) })
    }
  }
}

/** One line of a stick's caption as the pad prints it: centred on [center], at [size], in a stretch
 *  [room] wide (squeezed to it only when nothing smaller was left, which no shipped caption needs). */
data class CaptionLine(val text: String, val center: P, val size: Float, val room: Float)

/** A printed word's ink, as (width, height), at a size in the rounded face of a weight with a tracking. */
fun interface InkMeasure { fun ink(text: String, weight: Int, size: Float, tracking: Float): P }

/** How far a stick's caption keeps from the printed names, keys and wells round it, and the body's edge. */
const val CAPTION_CLEARANCE = 4f
/** A stick's caption shrinks no smaller than the printed SELECT, MENU and START (the same rounded face). */
val PadLayout.captionFloor get() = keyNameSize

private fun PadLayout.captionStick(id: String): Pair<P, Float>? {
  parts?.let { pl ->
    val c = pl.controls.firstOrNull { it.kind == "stick" && it.target == id } ?: return null
    return P(c.center.x.toFloat(), c.center.y.toFloat()) to (c.element.well ?: c.radius ?: 0.0).toFloat()
  }
  return (if (id == "stick.left") leftStick else if (id == "stick.right") rightStick else null)?.let { it to stickWell }
}

/** What is printed or pressed on the plastic: the face buttons (and their dish unless [dish] is false:
 *  their own captions sit in it), the D-pad's and the sticks' wells, the screen, SELECT, MENU and START
 *  with the longest name each prints, L3 and R3, the shoulders' names, L2 and R2 inside the body and
 *  the brand; with [captions], every caption's place but [besides]'s. [measure] gives a word's ink. */
fun PadLayout.printedShapes(besides: String, measure: InkMeasure, dish: Boolean = true, captions: Boolean = true): List<PrintedShape> {
  val out = mutableListOf<PrintedShape>()
  fun ink(text: String, weight: Int, size: Float, at: P, tracking: Float = 0f) {
    val m = measure.ink(text, weight, size, tracking)
    if (m.x > 0) out += PrintedShape.box(DesignRect(at.x - m.x / 2, at.y - m.y / 2, at.x + m.x / 2, at.y + m.y / 2))
  }
  // A translated name narrowed to its English slot (Pen.glyphsFit's slack).
  fun fitted(english: String, size: Float, tracking: Float): P {
    val m = measure.ink(L10n.upper(tr(english)), 700, size, tracking); val e = measure.ink(english, 700, size, tracking)
    val k = if (e.x > 0 && m.x > e.x * 1.15f) e.x * 1.15f / m.x else 1f
    return P(m.x * k, m.y * k)
  }
  val pl = parts
  if (pl != null) {
    for (e in pl.pods) {
      val c = P(e.center.x.toFloat(), e.center.y.toFloat())
      if (dish && (e.dish ?: 0.0) > 0) out += PrintedShape.Circle(c, e.dish!!.toFloat())
      if (dish) e.plate?.let { val h = it.half.toFloat(); out += PrintedShape.box(DesignRect(c.x - h, c.y - h, c.x + h, c.y + h)) }
      if (e.type == "dpad") out += PrintedShape.Circle(c, (e.recess ?: 0.0).toFloat())
      if (e.type == "stick") out += PrintedShape.Circle(c, (e.well ?: 0.0).toFloat())
    }
    for (p in pl.controls) if (p.kind == "button") {
      val c = P(p.center.x.toFloat(), p.center.y.toFloat())
      if (p.radius != null) out += PrintedShape.Circle(c, (p.cap ?: p.radius).toFloat())
      else p.width?.let { w -> val h = w.toFloat() / 2; out += PrintedShape.box(DesignRect(c.x - h, c.y - h, c.x + h, c.y + h)) }
    }
  } else {
    if (dish && faceDish > 0) out += if (faceRise == null) PrintedShape.Circle(face, faceDish) else PrintedShape.oval(faceDishBox)
    facePositions.filterNotNull().forEach { out += PrintedShape.Circle(it, faceButtonRadius) }
    if (hasDpad) out += PrintedShape.Circle(dpad, dpadRecess)
    listOfNotNull(leftStick, rightStick).forEach { out += PrintedShape.Circle(it, stickWell) }
  }
  out += PrintedShape.box(DesignRect(lcd.left - 8, lcd.top - 8, lcd.right + 8, lcd.bottom + 8))
  val word = measure.ink("Controller", 800, brandSize, 0f); val plus = measure.ink("+", 900, brandSize * 1.05f, 0f)
  val brandWidth = word.x + brandSize * 0.08f + plus.x; val mark = brandMark
  out += PrintedShape.box(DesignRect(mark.x - brandWidth / 2, mark.y - word.y / 2 - brandSize * 0.05f, mark.x + brandWidth / 2, mark.y + word.y / 2 + brandSize * 0.05f))
  if (kind != PadLayout.Kind.CONSOLE) {
    for ((key, isSelect, shown) in listOf(Triple(select, true, hasSelect), Triple(start, false, hasStart))) {
      if (!shown) continue
      // The key in its well, and the widest name it prints (SCAN QR, ENTER CODE...) along its lean.
      out += PrintedShape.capsule(key, pillLength + 6, pillThickness + 6, pillAngle)
      val names = if (isSelect) listOf("SELECT" to keyNameSize, "SCAN QR" to keyNameSize, "BACK" to keyNameSize, "DISCONNECT" to 9f)
        else listOf("START" to keyNameSize, "ENTER CODE" to keyNameSize)
      var w = 0f; var h = 0f
      for ((english, size) in names) { val m = fitted(english, size, 0.5f); w = max(w, m.x); h = max(h, m.y) }
      out += PrintedShape.turned(labelCenter(key, nameGap), w, h, pillAngle)
    }
    out += PrintedShape.Circle(menu, menuRadius + 3)
    val m = fitted("MENU", menuNameSize, 0.5f * nameScale); val at = menuNameCenter
    out += PrintedShape.box(DesignRect(at.x - m.x / 2, at.y - m.y / 2, at.x + m.x / 2, at.y + m.y / 2))
  }
  if (kind != PadLayout.Kind.COMPACT && kind != PadLayout.Kind.CONSOLE && grips.size == 2) {
    for (left in listOf(true, false)) {
      for (trigger in if (triggers) listOf(false, true) else listOf(false)) {
        ink((if (left) "L" else "R") + if (trigger) "2" else "", 900, shoulderLabelSize(left, trigger), shoulderLabel(left, trigger))
      }
      if (innerTriggers) out += PrintedShape.capsule(innerTriggerCenter(left), 102f, 48f, innerTriggerAngle(left))
    }
  }
  if (complete && pl == null) {
    for ((name, c) in listOf("L3" to leftStick, "R3" to rightStick)) if (c != null) ink(name, 800, 11f, P(c.x + stickWell * 0.82f, c.y + stickWell * 0.86f))
  }
  for (s in pl?.controls.orEmpty()) if (s.kind == "stick" && s.control.press != null) {
    val r = (s.radius ?: 0.0).toFloat()
    ink(if (s.sends == "stick.right") "R3" else "L3", 800, 11f, P(s.center.x.toFloat() + r * 0.82f, s.center.y.toFloat() + r * 0.86f))
  }
  if (captions) captionBoxes().forEach { (other, b) -> if (other != besides && !other.startsWith("stick.")) out += PrintedShape.box(b) }
  return out
}

/** How far the body ([outline]) reaches either side of [x] at the heights [y0], [y1] and between, [margin] inside its edge. */
fun bodySpan(outline: List<P>, x: Float, y0: Float, y1: Float, margin: Float): ClosedFloatingPointRange<Float>? {
  var lo = Float.NEGATIVE_INFINITY; var hi = Float.POSITIVE_INFINITY
  for (y in listOf(y0, (y0 + y1) / 2, y1)) {
    val xs = ArrayList<Float>()
    for (i in outline.indices) {
      val a = outline[i]; val b = outline[(i + 1) % outline.size]
      if ((a.y > y) != (b.y > y)) xs += a.x + (b.x - a.x) * (y - a.y) / (b.y - a.y)
    }
    xs.sort()
    val k = (0 until xs.size - 1 step 2).firstOrNull { x >= xs[it] && x <= xs[it + 1] } ?: return null
    lo = max(lo, xs[k] + margin); hi = min(hi, xs[k + 1] - margin)
  }
  return if (lo < hi) lo..hi else null
}

/** The clear stretch of the band [y0]..[y1] that holds [x], else the widest one that reaches into
 *  [near] (the stick's own width), inside [within] and at least [gap] from every shape. */
fun clearSpan(x: Float, y0: Float, y1: Float, within: ClosedFloatingPointRange<Float>, shapes: List<PrintedShape>, gap: Float,
              near: ClosedFloatingPointRange<Float> = within): ClosedFloatingPointRange<Float>? {
  val blocked = shapes.mapNotNull { it.span(y0 - gap, y1 + gap) }.map { (it.start - gap) to (it.endInclusive + gap) }.sortedBy { it.first }
  val free = mutableListOf<ClosedFloatingPointRange<Float>>(); var at = within.start
  for ((lo, hi) in blocked) {
    if (at >= within.endInclusive) break
    if (lo > at) free += at..min(lo, within.endInclusive)
    at = max(at, hi)
  }
  if (at < within.endInclusive) free += at..within.endInclusive
  val wide = free.filter { it.endInclusive - it.start > 1 && it.endInclusive > near.start && it.start < near.endInclusive }
  return wide.firstOrNull { x in it } ?: wide.maxByOrNull { it.endInclusive - it.start }
}

/** [word] on [lines] lines, or null when it has too few breaks. Without [spaces], it breaks only where
 *  a " · " stands (dropped at the break), grouping the pieces so the widest line is shortest. With
 *  [spaces], used only when the dots give fewer lines: each piece on a line of its own, then the
 *  widest line broken between its words where that leaves the longer half shortest. */
internal fun captionBreaks(word: String, lines: Int, spaces: Boolean, width: (String) -> Float): List<String>? {
  if (lines == 1) return if (spaces) null else listOf(word)
  val pieces = word.split(" · ").filter { it.isNotBlank() }
  if (!spaces) {
    if (pieces.size < lines) return null
    var best: List<String>? = null; var bestWidth = Float.MAX_VALUE
    fun choose(from: Int, left: Int, done: List<String>) {
      if (left == 1) {
        val all = done + pieces.subList(from, pieces.size).joinToString(" · ")
        val w = all.maxOf(width); if (w < bestWidth - 0.01f) { best = all; bestWidth = w }
        return
      }
      for (to in from + 1..pieces.size - left + 1) choose(to, left - 1, done + pieces.subList(from, to).joinToString(" · "))
    }
    choose(0, lines, emptyList())
    return best
  }
  if (pieces.size >= lines) return null
  val out = pieces.toMutableList()
  while (out.size < lines) {
    val i = out.indices.filter { ' ' in out[it] }.maxByOrNull { width(out[it]) } ?: return null
    val words = out[i].split(" ").filter { it.isNotEmpty() }
    if (words.size < 2) return null
    val cut = (1 until words.size).minBy { max(width(words.subList(0, it).joinToString(" ")), width(words.subList(it, words.size).joinToString(" "))) }
    out[i] = words.subList(0, cut).joinToString(" "); out.add(i + 1, words.subList(cut, words.size).joinToString(" "))
  }
  return out
}

/** The most lines a stick's caption takes: past three it would read as a paragraph. */
const val CAPTION_MOST_LINES = 3

/** A stick's caption, printed in the clear stretch beside its stick: above the lower stick, below the
 *  upper one, as before, now bounded by the printed names, keys and wells round it and the body's
 *  edge as this layout places them, instead of a fixed 150 units. One line shrinks no smaller than
 *  the printed names; then it breaks into two lines at a " · " (the break that leaves the longer
 *  line shortest), then three; then between words as well; only then smaller. A person's own words
 *  are never cut. [width] measures a line's ink at a size; [measure] the printed words'. */
fun PadLayout.stickCaption(id: String, word: String, width: (String, Float) -> Float, measure: InkMeasure): List<CaptionLine> {
  val box = captionBoxes()[id] ?: return emptyList()
  val base = 14f; val last = base * 0.6f; val floor = min(base, max(last, captionFloor)); val gap = CAPTION_CLEARANCE
  // A line's height for its size: the earlier box held one line at the base size.
  val lead = box.height() / base
  val earlier = listOf(CaptionLine(word, P(box.centerX(), box.centerY()), base, box.width()))
  val (center, well) = captionStick(id) ?: return earlier
  val above = box.centerY() < center.y; val shapes = printedShapes(id, measure); val outline = bodyOutline()
  val reach = (center.x - well)..(center.x + well)
  // The clear stretch for the line [i] places from the stick (0 nearest), lines [step] apart.
  fun span(i: Int, step: Float): ClosedFloatingPointRange<Float>? {
    val near = if (above) box.bottom - i * step else box.top + i * step
    val y0 = if (above) near - step else near; val y1 = if (above) near else near + step
    val inside = bodySpan(outline, center.x, y0, y1, gap) ?: return null
    return clearSpan(center.x, y0, y1, inside, shapes, gap, reach)
  }
  // The lines at a size, read from the top, each centred on the stick as far as its stretch allows;
  // null if one does not fit (or, [squeeze], only if one has no stretch at all).
  fun place(lines: List<String>, size: Float, squeeze: Boolean = false): List<CaptionLine>? {
    val step = size * lead
    return lines.mapIndexed { j, text ->
      val i = if (above) lines.size - 1 - j else j
      val s = span(i, step) ?: return null
      val room = s.endInclusive - s.start; val w = width(text, size)
      if (w > room && !squeeze) return null
      val half = min(w, room) / 2
      CaptionLine(text, P(min(max(center.x, s.start + half), s.endInclusive - half), if (above) box.bottom - (i + 0.5f) * step else box.top + (i + 0.5f) * step), size, room)
    }
  }
  // The largest size from [top] down to [bottom], in quarter steps, at which the lines fit.
  fun fit(lines: List<String>, top: Float, bottom: Float): List<CaptionLine>? {
    var size = top
    while (size >= bottom - 0.001f) { place(lines, size)?.let { return it }; size -= 0.25f }
    return null
  }
  val ways = (1..CAPTION_MOST_LINES).mapNotNull { captionBreaks(word, it, false) { t -> width(t, base) } } +
    (2..CAPTION_MOST_LINES).mapNotNull { captionBreaks(word, it, true) { t -> width(t, base) } }
  for (lines in ways.distinct()) fit(lines, base, floor)?.let { return it }
  // Nothing fits at the printed names' size: the largest size below it, then squeezed into the stretch.
  ways.distinct().mapNotNull { fit(it, floor - 0.25f, last) }.maxByOrNull { it.first().size }?.let { return it }
  for (lines in ways.distinct().reversed()) place(lines, last, squeeze = true)?.let { return it }
  return earlier
}

/** Where a caption in a fixed place is centred across: its place's middle, moved sideways only as far
 *  as it takes for its ink ([w] x [h], centred in [box]) to clear what is printed or pressed beside it,
 *  at most half its place's width. Touching (half a unit) is not overlapping: L2's and R2's captions
 *  sit against their wells by design. */
fun PadLayout.captionCenterX(id: String, box: DesignRect, w: Float, h: Float, measure: InkMeasure): Float {
  val cy = box.centerY()
  val spans = printedShapes(id, measure, dish = !id.startsWith("face."), captions = false).mapNotNull { it.span(cy - h / 2 + 0.5f, cy + h / 2 - 0.5f) }
  fun clear(x: Float) = spans.none { it.endInclusive > x - w / 2 + 0.5f && it.start < x + w / 2 - 0.5f }
  if (clear(box.centerX())) return box.centerX()
  for (d in 1..(box.width() / 2).toInt() * 4) for (x in listOf(box.centerX() - d / 4f, box.centerX() + d / 4f)) if (clear(x)) return x
  return box.centerX()
}
