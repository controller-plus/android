package controller.plus

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import kotlin.math.*

/** The Get Pro page's colours: warm ivory plastic, charcoal print, one gold accent. */
internal object ProPalette {
  val ivory = Colors.hex("#f3f1e9")
  val ivoryRim = Colors.hex("#d9d4c5")
  val ink = Colors.hex("#1f1e1b")
  val body = Colors.hex("#3d3a33")
  val quiet = Colors.hex("#5f594c")
  val well = Colors.hex("#2c2d31")
  val wellEdge = Colors.hex("#18191c")
  val card = Colors.hex("#fbfaf5")
  val hairline = Colors.hex("#d6d0c0")
  val keyFace = Colors.hex("#fbfaf5")
  val keyLip = Colors.hex("#cdc6b4")
  val keyRim = Colors.hex("#b9b29f")
  val gold = Colors.hex("#f0bd45")
  val goldLip = Colors.hex("#b5841b")
  val goldRim = Colors.hex("#94690f")
  val goldInk = Colors.hex("#15120c")
  val selected = Colors.hex("#f8e6b0")
  val selectedEdge = Colors.hex("#d39a14")
  val star = Colors.hex("#c28a0c")
  val status = Colors.hex("#7a4a00")
}

/**
 * Where the page's fixed parts go, in dp. Short landscape puts the controller and benefits on the
 * leading ~43% and plans, terms and Get Pro on the rest; portrait, near-square and narrow windows
 * use one centred column. [arrange] decides what is held in view and what scrolls. Close stays in the safe area's top corner in both.
 */
internal object ProLayout {
  data class Box(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right get() = x + w
    val bottom get() = y + h
    fun mirrored(width: Float) = copy(x = width - x - w)
    fun intersects(o: Box) = x < o.right && o.x < right && y < o.bottom && o.y < bottom
  }
  data class Frame(val wide: Boolean, val compact: Boolean, val header: Box, val close: Box, val lead: Box, val side: Box?, val margin: Float) {
    /** Plan rows and Get Pro get shorter on a short landscape phone, still 48dp or more, so all three plans, the terms and Get Pro show. */
    val rowHeight get() = if (compact) 48f else 60f
    val ctaHeight get() = if (compact) 52f else 58f
    /** Space between the plans and the terms under them. */
    val termsGap get() = if (compact) 8f else 12f
  }
  /**
   * Heights in dp of the parts that decide the arrangement, each measured at the width it gets.
   * [money] is the chosen plan's terms, any status line and Get Pro, with the gaps between them.
   */
  data class Parts(val plans: Float, val money: Float, val aroundPad: Float, val benefits: Float, val account: Float)
  /**
   * [footer]: terms and Get Pro are held together at the bottom of their pane. Otherwise they follow
   * the plans in the same column, so Get Pro never shows while the terms it buys under are out of view.
   * [plansPinned]: the plans join that footer too (tall screens). [accountDocked]: the account keys hold
   * the bottom of the controller column while the benefits scroll above them.
   */
  data class Arrangement(val wide: Boolean, val footer: Boolean, val plansPinned: Boolean, val accountDocked: Boolean)

  fun arrange(f: Frame, p: Parts): Arrangement {
    val gap = if (f.compact) 8f else GAP
    if (f.wide) {
      val side = f.side!!
      // When the plans, terms and Get Pro all fit, they make one group from the top: no gap opens in between.
      val together = p.plans + (if (p.plans > 0 && p.money > 0) f.termsGap else 0f) + p.money <= side.h
      val footer = !together && p.money + 18f <= side.h * .5f
      // The account keys follow the benefits when the whole column fits; they dock only when the benefits must scroll.
      val leadFits = padHeight(f, f.lead.w) + p.aroundPad + 18f + p.benefits + 18f + p.account <= f.lead.h
      val docked = !leadFits && p.account <= 50f && f.lead.h - p.account - gap - p.aroundPad >= MIN_PAD
      return Arrangement(true, footer, false, docked)
    }
    val footer = p.money + 18f <= f.lead.h * .36f
    val pinned = footer && p.plans > 0 && p.plans + p.money + 10f <= f.lead.h * .62f &&
      f.lead.h - p.plans - p.money - 10f - gap - p.aroundPad >= MIN_PAD
    return Arrangement(false, footer, pinned, false)
  }
  /** The LCD on the Get Pro controller: the player's own look while previewing one, else every Pro finish. */
  fun screenLabel(ownLook: Boolean) = if (ownLook) "MY LOOK" else "EVERY FINISH"
  const val CLOSE = 48f
  const val GAP = 10f
  const val PANE_GAP = 24f
  const val COLUMN_MAX = 560f
  /** The smallest live controller the page lets the summary and plans squeeze it to. */
  const val MIN_PAD = 72f

  fun frame(width: Float, height: Float, safeLeft: Float = 0f, safeTop: Float = 0f, safeRight: Float = 0f, safeBottom: Float = 0f): Frame {
    val margin = if (min(width, height) < 360f) 14f else 20f
    val left = safeLeft + margin; val right = width - safeRight - margin
    val wide = width >= height * 1.15f && right - left >= 520f
    val compact = wide && height - safeTop - safeBottom < 430f
    val top = max(safeTop, 0f) + if (compact) 8f else 10f
    val bottom = height - max(safeBottom, 0f) - if (compact) 10f else 12f
    val header = Box(left, top, max(0f, right - left), CLOSE)
    val close = Box(right - CLOSE, top, CLOSE, CLOSE)
    val bodyTop = top + CLOSE + if (compact) 8f else GAP
    val bodyHeight = max(1f, bottom - bodyTop)
    if (!wide) {
      val w = min(COLUMN_MAX, right - left)
      return Frame(false, false, header, close, Box(left + (right - left - w) / 2, bodyTop, w, bodyHeight), null, margin)
    }
    // Large windows keep comfortable line lengths: the pair is capped and centred.
    val inner = min(right - left, 1120f)
    val x = left + (right - left - inner) / 2
    val leadWidth = (inner - PANE_GAP) * .43f
    val lead = Box(x, bodyTop, leadWidth, bodyHeight)
    val side = Box(x + leadWidth + PANE_GAP, bodyTop, inner - leadWidth - PANE_GAP, bodyHeight)
    return Frame(true, compact, header, close, lead, side, margin)
  }

  /**
   * The live controller's height: it keeps the pad's proportions and leaves room for the rest.
   * [room] is what the column has left once the summary under the controller is counted.
   */
  fun padHeight(frame: Frame, wellWidth: Float, room: Float = Float.MAX_VALUE, inset: Float = 12f): Float {
    val natural = (wellWidth - inset * 2) / PAD_RATIO
    val cap = if (frame.wide) (frame.lead.h - 48f - GAP * 2) * .62f - inset * 2 else max(120f, frame.lead.h * .26f)
    return max(60f, minOf(natural, cap, max(MIN_PAD, room)))
  }
  const val PAD_RATIO = 2.1f
}

/** A scrolling column without fading text: a hairline marks the edge where more words continue. */
internal class ProScroll(context: Context) : ScrollView(context) {
  private val d = resources.displayMetrics.density
  private val paint = Paint().apply { color = ProPalette.hairline }
  init {
    isFillViewport = false; overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS; isVerticalScrollBarEnabled = true
    isVerticalFadingEdgeEnabled = false; setWillNotDraw(false)
  }
  override fun draw(c: Canvas) {
    super.draw(c)
    val w = width.toFloat(); val top = scrollY.toFloat(); val bottom = top + height
    if (canScrollVertically(-1)) c.drawRect(0f, top, w, top + max(1f, d), paint)
    if (canScrollVertically(1)) c.drawRect(0f, bottom - max(1f, d), w, bottom, paint)
  }
}

/** A physical key moulded in the ivory shell, or the gold Get Pro key: a flat face on a short lip. */
internal class ProKey(context: Context, label: String, val gold: Boolean = false) : Button(context) {
  private val d = resources.displayMetrics.density
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
  /** Drawn symbol instead of text: "close", "previous" or "next". */
  var glyph: String? = null
    set(value) { field = value; invalidate() }
  private val lip get() = 3 * d
  init {
    text = label; isAllCaps = false; background = null; stateListAnimator = null
    minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
    typeface = Fonts.rounded(if (gold) 900 else 800); textSize = if (gold) 18f else 15f
    setTextColor(if (gold) ProPalette.goldInk else ProPalette.ink)
    gravity = Gravity.CENTER; includeFontPadding = false; maxLines = 2
    setPadding((16 * d).toInt(), 0, (16 * d).toInt(), lip.toInt())
    isFocusable = true
  }
  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (event.actionMasked == MotionEvent.ACTION_DOWN && isEnabled) PressFeedback.press(context, Haptics.Kind.BUTTON)
    return super.onTouchEvent(event)
  }
  override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
  override fun onDraw(c: Canvas) {
    val w = width.toFloat(); val h = height.toFloat()
    val down = if (isPressed) lip * .7f else 0f
    val r = min(14 * d, (h - lip) / 2)
    paint.style = Paint.Style.FILL
    paint.color = if (gold) ProPalette.goldLip else ProPalette.keyLip
    c.drawRoundRect(1f, lip, w - 1, h - 1, r, r, paint)
    val face = RectF(1f, 1f + down, w - 1, h - lip - 1 + down)
    paint.color = if (gold) (if (isPressed) Colors.shade(ProPalette.gold, -.06f) else ProPalette.gold) else (if (isPressed) Colors.hex("#efece2") else ProPalette.keyFace)
    c.drawRoundRect(face, r, r, paint)
    // One fine highlight along the top of the face, and a hairline rim.
    paint.style = Paint.Style.STROKE; paint.strokeWidth = max(1f, d)
    paint.color = Colors.alpha(Color.WHITE, if (gold) .55f else .9f)
    c.drawLine(face.left + r, face.top + d, face.right - r, face.top + d, paint)
    paint.color = if (gold) ProPalette.goldRim else ProPalette.keyRim
    c.drawRoundRect(RectF(1f, 1f + down, w - 1, h - 1).apply { inset(paint.strokeWidth / 2, paint.strokeWidth / 2) }, r, r, paint)
    if (isFocused) { paint.color = ProPalette.ink; paint.strokeWidth = 2 * d; c.drawRoundRect(RectF(-1f, -1f, w + 1, h + 1).apply { inset(d, d) }, r + 2 * d, r + 2 * d, paint) }
    val g = glyph
    if (g == null) { c.save(); c.translate(0f, down); super.onDraw(c); c.restore(); return }
    paint.color = ProPalette.ink; paint.strokeWidth = 2.6f * d; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
    val cx = face.centerX(); val cy = face.centerY(); val s = min(face.width(), face.height()) * .2f
    val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
    when (g) {
      "close" -> { c.drawLine(cx - s, cy - s, cx + s, cy + s, paint); c.drawLine(cx + s, cy - s, cx - s, cy + s, paint) }
      else -> {
        val dir = if ((g == "next") != rtl) 1f else -1f
        val p = Path().apply { moveTo(cx - dir * s * .5f, cy - s); lineTo(cx + dir * s * .5f, cy); lineTo(cx - dir * s * .5f, cy + s) }
        c.drawPath(p, paint)
      }
    }
  }
}

/** The plan's large selection mark: an empty ring, or a gold disc with a dark check. */
internal class PlanMark(context: Context) : View(context) {
  private val d = resources.displayMetrics.density
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
  var on = false
    set(value) { if (field != value) { field = value; invalidate() } }
  override fun onDraw(c: Canvas) {
    val r = min(width, height) / 2f - d; val cx = width / 2f; val cy = height / 2f
    paint.style = Paint.Style.FILL
    paint.color = if (on) ProPalette.gold else Color.WHITE
    c.drawCircle(cx, cy, r, paint)
    paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * d
    paint.color = if (on) ProPalette.goldRim else Colors.hex("#8a8373")
    c.drawCircle(cx, cy, r - d, paint)
    if (!on) return
    paint.color = ProPalette.goldInk; paint.strokeWidth = 2.6f * d; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
    val s = r * .5f
    c.drawPath(Path().apply { moveTo(cx - s, cy + s * .05f); lineTo(cx - s * .25f, cy + s * .75f); lineTo(cx + s, cy - s * .6f) }, paint)
  }
}

/** One whole-row choice: mark, plan name (and a short note), and the store's full price. */
internal class PlanRow(context: Context, val plan: ProPlan) : LinearLayout(context) {
  private val d = resources.displayMetrics.density
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
  val mark = PlanMark(context)
  val name = text(17f, 800, ProPalette.ink)
  val note = text(14f, 700, ProPalette.status)
  val price = text(17f, 800, ProPalette.ink).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_END; maxLines = 2 }
  var chosen = false
    set(value) { if (field != value) { field = value; mark.on = value; invalidate() } }
  /** Outer corner radius in px for the group's first and last rows, so the selected fill follows the card. */
  var topRadius = 0f
  var bottomRadius = 0f
  private val shape = Path()
  private fun text(size: Float, weight: Int, color: Int) = TextView(context).apply {
    textSize = size; typeface = Fonts.rounded(weight); setTextColor(color); includeFontPadding = false
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
  }
  init {
    orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setWillNotDraw(false)
    height(60f)
    isClickable = true; isFocusable = true
    mark.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    addView(mark, LayoutParams((26 * d).toInt(), (26 * d).toInt()).apply { marginEnd = (14 * d).toInt() })
    val words = LinearLayout(context).apply { orientation = VERTICAL; addView(name); addView(note, LayoutParams(-2, -2).apply { topMargin = (3 * d).toInt() }) }
    addView(words, LayoutParams(0, -2, 1f))
    addView(price, LayoutParams(-2, -2).apply { marginStart = (12 * d).toInt() })
    accessibilityDelegate = object : AccessibilityDelegate() {
      override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.className = RadioButton::class.java.name; info.isCheckable = true; info.isChecked = chosen
      }
    }
  }
  /** Slightly smaller words on a short landscape phone, never under 15sp for the name and price. */
  private var compacted: Boolean? = null
  fun compact(on: Boolean) {
    if (compacted == on) return
    compacted = on
    val big = if (on) 15f else 17f
    name.textSize = big; price.textSize = big; note.textSize = if (on) 13f else 14f
    (note.layoutParams as? LayoutParams)?.topMargin = ((if (on) 1 else 3) * d).toInt()
  }
  /** Row height in dp: at least this tall, more when the words need it. */
  fun height(dp: Float) {
    val pad = ((dp - 40f) / 2).coerceIn(6f, 12f)
    if (minimumHeight == (dp * d).toInt()) return
    minimumHeight = (dp * d).toInt(); setPadding((16 * d).toInt(), (pad * d).toInt(), (16 * d).toInt(), (pad * d).toInt())
  }
  override fun onMeasure(widthSpec: Int, heightSpec: Int) {
    // A long localized price wraps onto a second line before it would crowd out the plan name.
    val most = (MeasureSpec.getSize(widthSpec) * .5f).toInt()
    if (price.maxWidth != most) price.maxWidth = most
    super.onMeasure(widthSpec, heightSpec)
  }
  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (event.actionMasked == MotionEvent.ACTION_DOWN && isEnabled) PressFeedback.press(context, Haptics.Kind.TICK)
    return super.onTouchEvent(event)
  }
  override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
  private fun outline(inset: Float): Path {
    val t = max(0f, topRadius - inset); val b = max(0f, bottomRadius - inset)
    shape.reset()
    shape.addRoundRect(RectF(inset, inset, width - inset, height - inset), floatArrayOf(t, t, t, t, b, b, b, b), Path.Direction.CW)
    return shape
  }
  override fun onDraw(c: Canvas) {
    if (chosen) {
      paint.style = Paint.Style.FILL; paint.color = ProPalette.selected
      c.drawPath(outline(0f), paint)
      paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * d; paint.color = ProPalette.selectedEdge
      c.drawPath(outline(d), paint)
    } else if (isPressed) { paint.style = Paint.Style.FILL; paint.color = Colors.hex("#f1ede2"); c.drawPath(outline(0f), paint) }
    if (isFocused) { paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * d; paint.color = ProPalette.ink; c.drawPath(outline(3 * d), paint) }
    super.onDraw(c)
  }
}

/** The three plans as one card with hairline separators; the end rows round their outer corners to match. */
internal class PlanGroup(context: Context, rows: List<PlanRow>) : LinearLayout(context) {
  private val d = resources.displayMetrics.density
  init {
    orientation = VERTICAL
    val rim = max(1, d.roundToInt())
    background = GradientDrawable().apply { setColor(ProPalette.card); cornerRadius = 16 * d; setStroke(rim, ProPalette.hairline) }
    clipToOutline = true
    // The rows sit inside the rim, so the chosen row's edge lines up with the card's rounded corners.
    setPadding(rim, rim, rim, rim)
    rows.firstOrNull()?.topRadius = 16 * d - rim; rows.lastOrNull()?.bottomRadius = 16 * d - rim
    dividerDrawable = GradientDrawable().apply { setColor(ProPalette.hairline); setSize(1, max(1, d.roundToInt())) }
    showDividers = SHOW_DIVIDER_MIDDLE
    rows.forEach { addView(it, LayoutParams(-1, -2)) }
  }
}

/** The dark graphite well the live controller sits in, on the controller's own colour so no bars show. */
internal class HeroWell(context: Context, val pad: View) : FrameLayout(context) {
  private val d = resources.displayMetrics.density
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
  /** Largest pad height in pixels; set by the page from the layout frame. */
  var maxPadHeight = Float.MAX_VALUE
  private val inset get() = 12 * d
  init { setWillNotDraw(false); pad.setBackgroundColor(ProPalette.well); addView(pad) }
  override fun onMeasure(widthSpec: Int, heightSpec: Int) {
    val w = MeasureSpec.getSize(widthSpec).toFloat()
    val ph = min((w - inset * 2) / ProLayout.PAD_RATIO, maxPadHeight)
    val pw = ph * ProLayout.PAD_RATIO
    pad.measure(MeasureSpec.makeMeasureSpec(pw.toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ph.toInt(), MeasureSpec.EXACTLY))
    setMeasuredDimension(w.toInt(), (ph + inset * 2).toInt())
  }
  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val x = (width - pad.measuredWidth) / 2; val y = (height - pad.measuredHeight) / 2
    pad.layout(x, y, x + pad.measuredWidth, y + pad.measuredHeight)
  }
  override fun onDraw(c: Canvas) {
    val r = 18 * d; val w = width.toFloat(); val h = height.toFloat()
    // Set into the shell: a light lip below, a dark rim inside, a flat graphite floor.
    paint.style = Paint.Style.FILL
    paint.color = Colors.alpha(Color.WHITE, .8f); c.drawRoundRect(0f, d, w, h, r, r, paint)
    paint.color = ProPalette.wellEdge; c.drawRoundRect(0f, 0f, w, h - d, r, r, paint)
    paint.color = ProPalette.well; c.drawRoundRect(d * 1.5f, d * 2.5f, w - d * 1.5f, h - d * 2.5f, r - d, r - d, paint)
  }
}

/** Keys that share one line evenly when they fit, and wrap onto further lines when a language needs the room. */
internal class KeyFlow(context: Context) : ViewGroup(context) {
  private val gap = 8 * resources.displayMetrics.density
  override fun onMeasure(widthSpec: Int, heightSpec: Int) {
    val w = MeasureSpec.getSize(widthSpec); var x = 0f; var y = 0f; var line = 0f
    val keyHeight = MeasureSpec.makeMeasureSpec((48 * resources.displayMetrics.density).toInt(), MeasureSpec.EXACTLY)
    val keys = children()
    for (v in keys) {
      v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), keyHeight)
      if (x > 0 && x + v.measuredWidth > w) { x = 0f; y += line + gap; line = 0f }
      x += v.measuredWidth + gap; line = max(line, v.measuredHeight.toFloat())
    }
    if (y == 0f && keys.isNotEmpty()) {
      // One line: the spare width is shared out, so the keys are easy to hit and evenly spaced.
      val spare = (w - (x - gap)) / keys.size
      if (spare >= 1) keys.forEach { it.measure(MeasureSpec.makeMeasureSpec((it.measuredWidth + spare).toInt(), MeasureSpec.EXACTLY), keyHeight) }
    }
    setMeasuredDimension(w, (y + line).toInt())
  }
  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val w = r - l; var x = 0f; var y = 0f; var line = 0f
    val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
    for (v in children()) {
      if (x > 0 && x + v.measuredWidth > w) { x = 0f; y += line + gap; line = 0f }
      val left = if (rtl) w - x - v.measuredWidth else x
      v.layout(left.toInt(), y.toInt(), left.toInt() + v.measuredWidth, y.toInt() + v.measuredHeight)
      x += v.measuredWidth + gap; line = max(line, v.measuredHeight.toFloat())
    }
  }
  private fun children() = (0 until childCount).map(::getChildAt).filter { it.visibility != View.GONE }
}
