package controller.plus

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.*
import android.widget.*
import kotlin.math.*

/**
 * The Get Pro page: a warm ivory handheld shell. A live controller in a graphite well shows a real
 * Pro finish (or the player's own mix, [previewLook]) with a one-line summary right under it. The
 * three whole-row plans, the chosen plan's terms and the gold Get Pro key form one group; Get Pro is
 * only held in view when the terms are too. Restore, Manage, Terms and Privacy follow the benefits.
 */
class ProView(context: Context, private val purchases: Purchases, capturePrice: String? = null) : FrameLayout(context) {
  private val density = resources.displayMetrics.density
  private fun dp(value: Float) = value * density
  private val moving get() = ValueAnimator.areAnimatorsEnabled()
  private var closed = false
  /** Runs once: the Close key, system back and any later call share one close. */
  var onClose: () -> Unit = {}
    set(value) { field = { if (!closed) { closed = true; value() } } }
  /** The player's own mix to preview. While set, the controller shows exactly this look. */
  var previewLook: ControllerLook? = null
    set(value) { field = value; showFinish(); refresh() }
  private val capturePrices = CaptureProPrices.forCapture(BuildConfig.DEBUG && capturePrice != null)
  internal var selectedPlan = ProPlan.MONTHLY; private set
  private var loading = false
  private var loaded = false
  internal var statusMessage: String? = null; private set
  private var celebration = 0L
  private val finishes = PadTheme.all.filter { it.pro }
  private var index = finishes.indexOfFirst { it.id == "gold" }.coerceAtLeast(0)

  private fun text(size: Float, weight: Int, color: Int) = TextView(context).apply {
    textSize = size; typeface = Fonts.rounded(weight); setTextColor(color); includeFontPadding = false
    textAlignment = View.TEXT_ALIGNMENT_VIEW_START; setLineSpacing(0f, 1.18f)
  }
  private fun key(label: String, action: () -> Unit) = ProKey(context, label).apply { setOnClickListener { action() } }

  // Header: wordmark, PRO badge and Close.
  internal val wordmark = text(22f, 900, ProPalette.ink).apply { text = "Controller+"; maxLines = 1; setLineSpacing(0f, 1f) }
  private val badge = text(13f, 900, ProPalette.goldInk).apply {
    text = "★ PRO"; maxLines = 1; contentDescription = "Pro"; setLineSpacing(0f, 1f)
    background = GradientDrawable().apply { setColor(ProPalette.gold); cornerRadius = dp(8f); setStroke(max(1, density.roundToInt()), ProPalette.goldRim) }
    setPadding(dp(9f).toInt(), dp(4f).toInt(), dp(9f).toInt(), dp(4f).toInt())
  }
  internal val closeKey = key("") { onClose() }.apply { glyph = "close"; contentDescription = tr("Close") }

  // Hero: the live controller and the finish it wears.
  internal val showcase = ControllerPad(context).apply {
    ignoreSafeInsets = true; player = "PRO"; connectionText = tr(ProLayout.screenLabel(false))
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    setOnTouchListener { _, _ -> true }
  }
  private val well = HeroWell(context, showcase)
  internal val finishCaption = text(12f, 900, ProPalette.quiet).apply { letterSpacing = .08f; maxLines = 1; gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }
  internal val finishName = text(18f, 900, ProPalette.ink).apply { maxLines = 2; gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }
  internal val previousFinish = key("") { index = (index - 1).mod(finishes.size); showFinish() }.apply { glyph = "previous"; contentDescription = tr("Previous finish") }
  internal val nextFinish = key("") { index = (index + 1).mod(finishes.size); showFinish() }.apply { glyph = "next"; contentDescription = tr("Next finish") }
  internal val finishRow = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    addView(previousFinish, LinearLayout.LayoutParams(dp(48f).toInt(), dp(48f).toInt()))
    addView(LinearLayout(context).apply {
      orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
      addView(finishCaption, LinearLayout.LayoutParams(-1, -2))
      addView(finishName, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2f).toInt() })
      accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8f).toInt(); marginEnd = dp(8f).toInt() })
    addView(nextFinish, LinearLayout.LayoutParams(dp(48f).toInt(), dp(48f).toInt()))
    minimumHeight = dp(48f).toInt()
  }
  private val hero = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    addView(well, LinearLayout.LayoutParams(-1, -2))
    addView(finishRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f).toInt() })
  }

  // The summary under the controller, then the benefits: existing words only.
  internal val summary = text(16f, 600, ProPalette.body).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
  private fun benefit(heading: String, body: String) = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    addView(text(17f, 900, ProPalette.star).apply { text = "★"; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
      LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10f).toInt(); topMargin = dp(1f).toInt() })
    addView(LinearLayout(context).apply {
      orientation = LinearLayout.VERTICAL
      addView(text(13f, 900, ProPalette.ink).apply { text = heading; letterSpacing = .06f })
      addView(text(15f, 500, ProPalette.body).apply { text = body }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4f).toInt() })
    }, LinearLayout.LayoutParams(0, -2, 1f))
    isFocusable = true; contentDescription = "$heading. $body"
  }
  internal val benefits = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    listOf(
      tr("EVERY FINISH") to tr("Animated finishes, Button sparks, sound packs and custom controller and LCD colours."),
      tr("THE PRO NETWORK") to tr("Direct play comes first. When it cannot connect, Pro can use the Pro relay network."),
      tr("SUPPORT CONTROLLER+") to tr("Pro helps keep the base controller free. All controller modes and SDK games stay free."),
    ).forEachIndexed { i, (h, b) -> addView(benefit(h, b), LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(14f).toInt() }) }
  }

  // Plans, the chosen plan's terms and the gold key.
  internal val rows = ProPlan.entries.map { plan -> PlanRow(context, plan).apply { name.text = ProPlanText.title(plan); setOnClickListener { choose(plan) } } }
  private val plans = PlanGroup(context, rows)
  internal val terms = text(15f, 600, ProPalette.body)
  internal val statusText = text(15f, 800, ProPalette.status).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
  internal val cta = ProKey(context, tr("★ GET PRO"), gold = true).apply {
    maxLines = 1
    setAutoSizeTextTypeUniformWithConfiguration(12, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    setOnClickListener { buy() }
  }
  private val footer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

  // Ownership and the account keys.
  internal val ownedTitle = text(21f, 900, ProPalette.ink).apply { text = tr("Pro is active") }
  internal val ownedBody = text(16f, 500, ProPalette.body)
  private val owned = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    background = GradientDrawable().apply { setColor(ProPalette.card); cornerRadius = dp(16f); setStroke(max(1, density.roundToInt()), ProPalette.hairline) }
    setPadding(dp(18f).toInt(), dp(16f).toInt(), dp(18f).toInt(), dp(18f).toInt())
    addView(ownedTitle); addView(ownedBody, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f).toInt() })
  }
  private fun accountKey(label: String, action: () -> Unit) = key(label, action).apply { val d = dp(12f).toInt(); setPadding(d, paddingTop, d, paddingBottom) }
  internal val restore = accountKey(tr("Restore")) {
    status(tr("Checking your purchases…"))
    purchases.restore { found ->
      refresh()
      status(when (found) { true -> tr("Purchase restored. Pro is active."); false -> tr("No purchase found on this Google account."); null -> tr("Could not check purchases. Try Restore again.") })
      if (found == true) celebrate()
    }
  }
  internal val manage = accountKey(tr("Manage")) { ProPlanText.manageUrl(purchases.entitledProduct)?.let(::openLink) }
  internal val termsKey = accountKey(tr("Terms")) { openLink(ProPlanText.TERMS_URL) }
  internal val privacy = accountKey(tr("Privacy")) { openLink(ProPlanText.PRIVACY_URL) }
  private val account = KeyFlow(context).apply { listOf(restore, manage, termsKey, privacy).forEach(::addView) }
  /** Holds the account keys under the controller column on wide screens when they fit on one line. */
  private val dock = FrameLayout(context)

  // Two scrolling columns; portrait uses only the first. No fades: a hairline marks more below.
  private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
  private val leadColumn = column()
  private val sideColumn = column()
  private fun scroller(content: View) = ProScroll(context).apply { addView(content, LayoutParams(-1, -2)) }
  internal val leadScroll = scroller(leadColumn)
  internal val sideScroll = scroller(sideColumn)
  private var frame = ProLayout.frame(0f, 0f)
  private var arranged: ProLayout.Arrangement? = null

  init {
    setWillNotDraw(false); setBackgroundColor(ProPalette.ivory); isClickable = true
    clipChildren = true
    listOf(leadScroll, sideScroll, dock, footer, wordmark, badge, closeKey).forEach { addView(it) }
    setOnApplyWindowInsetsListener { _, insets -> requestLayout(); insets }
    showFinish(); refresh()
    if (capturePrices.isEmpty()) load()
  }

  private fun choose(plan: ProPlan) {
    if (selectedPlan == plan && statusMessage == null) return
    selectedPlan = plan; statusMessage = null; refresh()
  }
  private fun buy() {
    if (purchases.entitled || loading) return
    // Screenshot fixtures never supply a price to a real billing flow.
    if (capturePrices.isNotEmpty()) { status(tr("Preview prices. Purchases are off in this preview.")); return }
    Analytics.track("paywall_cta")
    if (purchases.price(selectedPlan) == null) load() else purchases.buy(selectedPlan)
  }
  private fun openLink(url: String) {
    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    catch (_: android.content.ActivityNotFoundException) { status(tr("No app is available to open this link.")) }
  }
  private fun showFinish() {
    val mix = previewLook
    if (mix != null) {
      showcase.look = mix; showcase.connectionText = tr(ProLayout.screenLabel(true))
      finishCaption.visibility = GONE; finishName.text = tr("Mix and match")
      previousFinish.visibility = GONE; nextFinish.visibility = GONE; finishRow.minimumHeight = 0
    } else {
      val theme = finishes[index.mod(finishes.size)]
      showcase.skinName = theme.id; showcase.connectionText = tr(ProLayout.screenLabel(false))
      finishCaption.visibility = VISIBLE
      finishCaption.text = if (theme.fx != PadTheme.FX.NONE) tr("PRO · ANIMATED") else tr("PRO FINISH")
      finishName.text = theme.name
      previousFinish.visibility = VISIBLE; nextFinish.visibility = VISIBLE; finishRow.minimumHeight = dp(48f).toInt()
    }
  }
  private fun load() {
    if (loading) return
    loading = true; status(tr("Connecting to Google Play…"))
    purchases.load {
      loading = false; loaded = true; statusMessage = null; refresh()
      if (purchases.price(selectedPlan) == null && capturePrices.isEmpty() && !purchases.entitled) status(tr("Google Play is unavailable. Press GET PRO to try again."))
    }
  }
  private fun available() = ProPlan.entries.mapNotNull { plan -> (purchases.price(plan) ?: capturePrices[plan])?.let { plan to it } }.toMap()
  fun refresh() {
    val prices = available()
    val active = purchases.entitled
    for (row in rows) {
      val price = prices[row.plan]
      row.chosen = row.plan == selectedPlan
      row.price.text = price?.text() ?: if (loaded || capturePrices.isNotEmpty()) "—" else "…"
      val note = when (row.plan) { ProPlan.LIFETIME -> tr("One payment"); else -> ProPlanText.note(row.plan, prices) }
      row.note.text = note.orEmpty(); row.note.visibility = if (note == null) GONE else VISIBLE
      row.contentDescription = listOfNotNull(ProPlanText.title(row.plan), price?.text(), note).joinToString(", ")
    }
    plans.visibility = if (active) GONE else VISIBLE
    cta.visibility = if (active) GONE else VISIBLE
    terms.visibility = if (active) GONE else VISIBLE
    owned.visibility = if (active) VISIBLE else GONE
    manage.visibility = if (purchases.isSubscription) VISIBLE else GONE
    summary.text = ProPlanText.summary(active, previewLook)
    cta.text = ProPlanText.button(prices[selectedPlan])
    cta.isEnabled = !loading
    terms.text = ProPlanText.terms(selectedPlan, prices[selectedPlan])
    ownedBody.text = if (purchases.isSubscription) tr("Pro is active. Thank you for supporting Controller+!\n\nEvery finish, effect and the Pro network are yours. Manage or cancel your plan in Google Play.")
      else tr("Pro is active for life. Thank you for supporting Controller+!\n\nEvery finish, effect and the Pro network are yours.")
    statusText.text = statusMessage.orEmpty(); statusText.visibility = if (statusMessage == null) GONE else VISIBLE
    requestLayout(); invalidate()
  }
  fun status(message: String) { statusMessage = message; refresh() }
  fun celebrate() { Haptics.get(context).play(Haptics.Kind.SUCCESS); if (moving) { celebration = SystemClock.uptimeMillis(); invalidate() } }

  /**
   * Puts each part in its place. Wide: controller, summary, benefits and account keys on the leading
   * side; plans on the other side with the terms and Get Pro right under them, or held at the bottom
   * while the plans scroll. Tall: controller and summary scroll with the benefits; plans, terms and
   * Get Pro stay together at the bottom when they fit, else follow one another in the scroll.
   */
  private fun arrange(a: ProLayout.Arrangement) {
    if (arranged == a) return
    arranged = a
    listOf(hero, summary, plans, owned, benefits, account, terms, statusText, cta).forEach { (it.parent as? ViewGroup)?.removeView(it) }
    fun LinearLayout.put(v: View, gap: Float) = addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (childCount == 0) 0 else dp(gap).toInt() })
    leadColumn.removeAllViews(); sideColumn.removeAllViews(); footer.removeAllViews(); dock.removeAllViews()
    leadColumn.put(hero, 0f); leadColumn.put(summary, 12f)
    // The terms, any status line and Get Pro always travel together, in this order.
    fun money(into: LinearLayout, gap: Float) {
      into.put(terms, gap); into.put(statusText, 8f)
      into.addView(cta, LinearLayout.LayoutParams(-1, dp(frame.ctaHeight).toInt()).apply { topMargin = if (into.childCount == 0) 0 else dp(8f).toInt() })
    }
    if (a.wide) {
      leadColumn.put(benefits, 18f)
      if (a.accountDocked) dock.addView(account, LayoutParams(-1, -2)) else leadColumn.put(account, 18f)
      sideColumn.put(plans, 0f); sideColumn.put(owned, 0f)
      if (a.footer) money(footer, 0f) else money(sideColumn, frame.termsGap)
    } else {
      if (a.plansPinned) footer.put(plans, 0f) else leadColumn.put(plans, 16f)
      leadColumn.put(owned, 16f)
      if (a.footer) money(footer, 10f) else money(leadColumn, frame.termsGap)
      leadColumn.put(benefits, 24f); leadColumn.put(account, 20f)
    }
    sideScroll.visibility = if (a.wide) VISIBLE else GONE
    dock.visibility = if (a.accountDocked) VISIBLE else GONE
  }

  /** System bars and cutout, in pixels (none before Android 11, where the window is not edge to edge). */
  private fun safe(): Rect? = if (Build.VERSION.SDK_INT >= 30) rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())?.let { Rect(it.left, it.top, it.right, it.bottom) } else null

  override fun onMeasure(widthSpec: Int, heightSpec: Int) {
    val w = MeasureSpec.getSize(widthSpec); val h = MeasureSpec.getSize(heightSpec)
    setMeasuredDimension(w, h)
    val s = safe()
    frame = ProLayout.frame(w / density, h / density, (s?.left ?: 0) / density, (s?.top ?: 0) / density, (s?.right ?: 0) / density, (s?.bottom ?: 0) / density)
    val pane = frame.side ?: frame.lead
    rows.forEach { it.compact(frame.compact); it.height(frame.rowHeight) }
    (cta.layoutParams as? LinearLayout.LayoutParams)?.let { if (it.height != dp(frame.ctaHeight).toInt()) it.height = dp(frame.ctaHeight).toInt() }
    terms.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, if (frame.compact) 14f else 15f)
    terms.setLineSpacing(0f, if (frame.compact) 1f else 1.18f)
    summary.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, if (frame.compact) 15f else 16f)
    val exactly = { v: Float -> MeasureSpec.makeMeasureSpec(max(0, dp(v).toInt()), MeasureSpec.EXACTLY) }
    val any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
    fun shown(v: View) = if (v.visibility == GONE) 0f else v.measuredHeight / density
    // Each deciding part is measured on its own at the width it will have, so the parts move
    // between places once for a size, text scale and language, never back and forth.
    terms.measure(exactly(pane.w), any); statusText.measure(exactly(pane.w), any); plans.measure(exactly(pane.w), any)
    summary.measure(exactly(frame.lead.w), any); finishRow.measure(exactly(frame.lead.w), any)
    // Terms, status and Get Pro as they stack: each gap only between parts that show.
    val money = listOf(shown(terms), shown(statusText), if (cta.visibility == GONE) 0f else frame.ctaHeight)
      .filter { it > 0 }.let { parts -> parts.sum() + 8f * max(0, parts.size - 1) }
    val gap = if (frame.compact) 8f else ProLayout.GAP
    // Everything in the controller column except the pad itself: the summary stays right under it.
    val aroundPad = 24f + 8f + shown(finishRow) + 12f + shown(summary)
    if (frame.wide) { account.measure(exactly(frame.lead.w), any); benefits.measure(exactly(frame.lead.w), any) }
    val arrangement = ProLayout.arrange(frame, ProLayout.Parts(shown(plans), money, aroundPad,
      if (frame.wide) shown(benefits) else 0f, if (frame.wide) shown(account) else 0f))
    arrange(arrangement)
    footer.measure(exactly(pane.w), any)
    val footerHeight = if (footer.measuredHeight > 0) footer.measuredHeight / density + gap else 0f
    val dockHeight = if (arrangement.accountDocked) account.measuredHeight / density else 0f
    val leadHeight = when {
      frame.wide -> frame.lead.h - if (dockHeight > 0) dockHeight + gap else 0f
      else -> frame.lead.h - footerHeight
    }
    well.maxPadHeight = dp(ProLayout.padHeight(frame, frame.lead.w, leadHeight - aroundPad))
    leadScroll.measure(exactly(frame.lead.w), exactly(leadHeight))
    frame.side?.let { sideScroll.measure(exactly(it.w), exactly(it.h - footerHeight)) }
    if (dockHeight > 0) dock.measure(exactly(frame.lead.w), exactly(dockHeight))
    closeKey.measure(exactly(ProLayout.CLOSE), exactly(ProLayout.CLOSE))
    badge.measure(any, any)
    val room = frame.header.w - ProLayout.CLOSE - 12f - badge.measuredWidth / density - 10f
    wordmark.measure(MeasureSpec.makeMeasureSpec(max(0, dp(room).toInt()), MeasureSpec.AT_MOST), any)
  }

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
    val width = (r - l) / density
    fun place(v: View, box: ProLayout.Box) {
      val m = if (rtl) box.mirrored(width) else box
      v.layout(dp(m.x).roundToInt(), dp(m.y).roundToInt(), dp(m.x).roundToInt() + v.measuredWidth, dp(m.y).roundToInt() + v.measuredHeight)
    }
    val header = frame.header
    val wordH = wordmark.measuredHeight / density; val wordW = wordmark.measuredWidth / density
    place(wordmark, ProLayout.Box(header.x, header.y + (header.h - wordH) / 2, wordW, wordH))
    val badgeH = badge.measuredHeight / density
    place(badge, ProLayout.Box(header.x + wordW + 10f, header.y + (header.h - badgeH) / 2, badge.measuredWidth / density, badgeH))
    place(closeKey, frame.close)
    val pane = frame.side ?: frame.lead
    place(leadScroll, ProLayout.Box(frame.lead.x, frame.lead.y, frame.lead.w, leadScroll.measuredHeight / density))
    frame.side?.let { place(sideScroll, ProLayout.Box(it.x, it.y, it.w, sideScroll.measuredHeight / density)) }
    if (dock.visibility != GONE) { val dh = dock.measuredHeight / density; place(dock, ProLayout.Box(frame.lead.x, frame.lead.bottom - dh, frame.lead.w, dh)) }
    val fh = footer.measuredHeight / density
    place(footer, ProLayout.Box(pane.x, pane.bottom - fh, pane.w, fh))
  }

  override fun onDraw(c: Canvas) {
    super.onDraw(c)
    // A few small inset screws at the shell's corners, clear of the controls.
    val s = safe(); val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val inset = dp(11f); val r = dp(4f)
    val left = (s?.left ?: 0) + inset; val right = width - (s?.right ?: 0) - inset
    val top = (s?.top ?: 0) + inset; val bottom = height - (s?.bottom ?: 0) - inset
    for ((x, y) in listOf(left to top, right to top, left to bottom, right to bottom)) {
      if (y == top && closeKey.left - dp(4f) < x + r && x - r < closeKey.right + dp(4f)) continue
      p.style = Paint.Style.FILL; p.color = Colors.alpha(Color.WHITE, .9f); c.drawCircle(x, y + dp(.8f), r, p)
      p.color = Colors.hex("#c9c3b3"); c.drawCircle(x, y, r, p)
      p.color = Colors.hex("#e4e0d4"); c.drawCircle(x, y, r - dp(1.2f), p)
      p.style = Paint.Style.STROKE; p.strokeWidth = dp(1.2f); p.color = Colors.hex("#8f887a")
      c.drawLine(x - r * .55f, y + r * .55f, x + r * .55f, y - r * .55f, p)
    }
  }
  override fun dispatchDraw(c: Canvas) {
    super.dispatchDraw(c)
    if (celebration == 0L || !moving) return
    val age = (SystemClock.uptimeMillis() - celebration) / 1000f
    if (age > 6) { celebration = 0; return }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val colors = listOf("#f0bd45", "#c28a0c", "#2c2d31", "#d4603a", "#7fa36b").map(Colors::hex)
    repeat(100) { i -> val time = age - (i % 12) / 10f; if (time >= 0) { val x = width * ((i * 73 % 101) / 100f) + sin(time * 2 + i) * dp(30f); val y = time * dp(130f + (i % 7) * 12f); paint.color = colors[i % colors.size]; c.drawRect(x, y, x + dp(6f), y + dp(3f), paint) } }
    postInvalidateDelayed(33)
  }
}
