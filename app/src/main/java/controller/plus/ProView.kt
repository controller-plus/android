package controller.plus

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.*
import java.util.Locale
import kotlin.math.*

/** A Pro controller console. The live finish preview, LCDs and physical keys share one shell. */
class ProView(context: Context, private val purchases: Purchases, capturePrice: String? = null) : AuroraView(context) {
  var onClose: () -> Unit = {}
  private val capturePrices = CaptureProPrices.forCapture(BuildConfig.DEBUG && capturePrice != null)
  private var selectedPlan = ProPlan.MONTHLY
  private var loading = false
  internal var page = 0; private set
  private var statusMessage: String? = null
  private var shell = RectF()
  private var shellBitmap: Bitmap? = null
  private val phone = PhoneFrame(context)
  private val showcase = ControllerPad(context).apply {
    ignoreSafeInsets = true; player = "PRO"; connectionText = tr("EVERY FINISH")
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    setOnTouchListener { _, _ -> true }
  }
  private fun display(title: String, compact: Boolean = false) = ControllerLCD(context).apply {
    this.title = title
    if (compact) compact()
  }
  private fun key(label: String, action: () -> Unit) = ControllerKey(context, label).apply { setOnClickListener { action() } }
  private val finishLCD = display(tr("PRO FINISH"), true)
  private val info = display("Controller+ Pro")
  private val up = key("▲") { info.move(-1) }.apply { contentDescription = tr("Scroll Pro text up") }
  private val down = key("▼") { info.move(1) }.apply { contentDescription = tr("Scroll Pro text down") }
  private val previousFinish = key("◀") { index = (index - 1).mod(finishes.size); showFinish() }.apply { contentDescription = tr("Previous finish") }
  private val nextFinish = key("▶") { index++; showFinish() }.apply { contentDescription = tr("Next finish") }
  private val prices = ProPlan.entries.associateWith { display(L10n.upper(ProPlanText.title(it)), true) }
  private val planKeys = ProPlan.entries.associateWith { plan -> key(L10n.upper(ProPlanText.title(plan))) { selectedPlan = plan; statusMessage = null; refresh() }.apply { textSize = 8f } }
  private val cta = ControllerKey(context, tr("GET PRO"), Colors.hex("#b28323")).apply {
    setOnClickListener {
      if (page != 1) { open(1); return@setOnClickListener }
      if (loading) return@setOnClickListener
      // Screenshot fixtures never supply a price to a real billing flow.
      if (capturePrices.isNotEmpty()) { status(tr("Preview prices. Purchases are off in this preview.")); return@setOnClickListener }
      Analytics.track("paywall_cta")
      if (purchases.price(selectedPlan) == null) load() else purchases.buy(selectedPlan)
    }
  }
  private val restore = key(tr("RESTORE")) {
    status(tr("Checking your purchases…"))
    purchases.restore { owned ->
      refresh()
      status(when (owned) { true -> tr("Purchase restored. Pro is active."); false -> tr("No purchase found on this Google account."); null -> tr("Could not check purchases. Try Restore again.") })
      if (owned == true) celebrate()
    }
  }
  private val manage = key(tr("MANAGE")) { ProPlanText.manageUrl(purchases.entitledProduct)?.let(::openLink) }
  private val terms = key(tr("TERMS")) { openLink(ProPlanText.TERMS_URL) }
  private val privacy = key(tr("PRIVACY")) { openLink(ProPlanText.PRIVACY_URL) }
  private val accountKeys get() = listOf(restore) + (if (purchases.isSubscription) listOf(manage) else emptyList()) + listOf(terms, privacy)
  private val tabs = listOf(key(tr("LOOKS")) { open(0) }, key(tr("PLANS")) { open(1) }, key(tr("ACCOUNT")) { open(2) }, key(tr("CLOSE")) { onClose() }).onEach { it.textSize = 8f }
  private var index = 0
  private var celebration = 0L
  private val finishes = PadTheme.all.filter { it.pro }
  private val cycle = object : Runnable { override fun run() {
    if (!isShown || !hasWindowFocus()) return
    if (moving) { index++; showFinish() }
    postDelayed(this, 2200)
  } }
  init {
    phone.content = showcase
    listOf(phone, finishLCD, info, up, down, previousFinish, nextFinish, cta, restore, manage, terms, privacy).forEach(::addView)
    prices.values.forEach(::addView); planKeys.values.forEach(::addView); tabs.forEach(::addView)
    showFinish(); refresh()
    if (capturePrices.isEmpty()) load()
  }
  internal fun open(value: Int) { page = value.coerceIn(0, 2); info.scroll.scrollTo(0, 0); refresh() }
  private fun openLink(url: String) {
    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    catch (_: android.content.ActivityNotFoundException) { status(tr("No app is available to open this link.")) }
  }
  private fun showFinish() {
    val theme = finishes[index.mod(finishes.size)]
    showcase.skinName = theme.id
    finishLCD.title = if (theme.fx != PadTheme.FX.NONE) "PRO · " + tr("ANIMATED") else tr("PRO FINISH")
    finishLCD.text = theme.name.uppercase(Locale.ROOT)
  }
  private fun load() {
    if (loading) return
    loading = true; status(tr("Connecting to Google Play…"))
    purchases.load {
      loading = false; statusMessage = null; refresh()
      if (purchases.price(selectedPlan) == null && capturePrices.isEmpty()) status(tr("Google Play is unavailable. Press GET PRO to try again."))
    }
  }
  fun refresh() {
    val available = ProPlan.entries.mapNotNull { plan -> (purchases.price(plan) ?: capturePrices[plan])?.let { plan to it } }.toMap()
    val active = purchases.entitled
    val plansVisible = page == 1 && !active
    for ((plan, lcd) in prices) {
      lcd.visibility = if (plansVisible) VISIBLE else GONE
      lcd.text = available[plan]?.formattedPrice ?: "…"
      lcd.contentDescription = listOfNotNull(ProPlanText.title(plan), available[plan]?.text(), ProPlanText.note(plan, available)).joinToString(", ")
      val selected = selectedPlan == plan
      lcd.style = if (selected) LCDScreen.Style(Colors.hex("#e5d48b"), Colors.hex("#3e321b"), false) else LCDScreen.Style(Colors.hex("#a9b88d"), Colors.hex("#1f3020"), false)
      planKeys.getValue(plan).apply { visibility = lcd.visibility; isSelected = selected; setTextColor(if (selected) Colors.hex("#2f2518") else Colors.hex("#f4edde")); invalidate() }
    }
    listOf(restore, manage, terms, privacy).forEach { it.visibility = if (page == 2 && it in accountKeys) VISIBLE else GONE }
    cta.visibility = if (active) GONE else VISIBLE
    tabs.forEachIndexed { i, tab -> tab.isSelected = i == page; tab.setTextColor(if (i == page) Colors.hex("#2f2518") else Colors.hex("#f4edde")); tab.invalidate() }
    info.title = when (page) { 0 -> "Controller+ Pro"; 1 -> if (active) tr("Pro is active") else ProPlanText.planTitle(selectedPlan); else -> tr("Your Pro account") }
    val owned = if (active) {
      if (purchases.isSubscription) tr("Pro is active. Thank you for supporting Controller+!\n\nEvery finish, effect and the Pro network are yours. Manage or cancel your plan in Google Play.")
      else tr("Pro is active for life. Thank you for supporting Controller+!\n\nEvery finish, effect and the Pro network are yours.")
    } else tr("Restore a purchase made on this Google account, or read the terms and privacy policy.")
    val body = when (page) {
      0 -> tr("Every finish & effect\nAnimated finishes, Button sparks and sound packs. Use the arrow keys to try each look.\n\nThe Pro network\nA worldwide relay network when a direct connection is unavailable.\n\nSupport Controller+\nYour purchase supports Controller+ and keeps the core controller free.")
      1 -> if (active) owned else listOfNotNull(available[selectedPlan]?.text(), ProPlanText.note(selectedPlan, available), ProPlanText.terms(selectedPlan, available[selectedPlan])).joinToString("\n\n")
      else -> owned
    }
    info.text = statusMessage?.let { "$it\n\n$body" } ?: body
    requestLayout()
  }
  fun status(message: String) { statusMessage = message; info.scroll.scrollTo(0, 0); refresh() }
  fun celebrate() { Haptics.get(context).play(Haptics.Kind.SUCCESS); if (moving) { celebration = SystemClock.uptimeMillis(); invalidate() } }
  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    val safe = if (Build.VERSION.SDK_INT >= 30) rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()) else null
    val left = max(dp(12f), (safe?.left ?: 0).toFloat()); val right = width - max(dp(12f), (safe?.right ?: 0).toFloat())
    val top = max(dp(12f), (safe?.top ?: 0).toFloat()); val bottom = height - max(dp(12f), (safe?.bottom ?: 0).toFloat())
    val nextShell = RectF(left, top, right, bottom)
    if(shell != nextShell || shellBitmap?.let {it.width!=width||it.height!=height}==true){shellBitmap?.recycle();shellBitmap=null}
    shell = nextShell
    val inset = dp(if (shell.width() < dp(360f) || shell.height() < dp(360f)) 12f else 20f)
    val x = left + inset; val end = right - inset; val y = top + inset; val gap = dp(8f)
    val keyHeight = dp(44f); val navY = bottom - dp(14f) - keyHeight
    val navWidth = (end - x - gap * 3) / 4
    tabs.forEachIndexed { i, tab -> val kw=min(dp(160f),navWidth);tab.place(x + i * (navWidth + gap)+(navWidth-kw)/2, navY, kw, keyHeight) }
    val contentBottom = navY - gap
    val wide = shell.width() > shell.height() * 1.2f
    var displayX = x; var displayY = y
    val previewWidth = if (wide) (end - x) * .38f - gap else end - x
    val previewHeight = min(previewWidth / 2.05f, if (wide) (contentBottom - y) - dp(120f) else shell.height() * .22f)
    val pw = previewHeight * 2.05f
    phone.place(x + (previewWidth - pw) / 2, y, pw, previewHeight)
    val finishY = y + previewHeight + gap
    if (wide) {
      finishLCD.place(x, finishY, previewWidth, dp(56f))
      val finishKeyWidth = min(dp(88f), (previewWidth - gap) / 2)
      previousFinish.place(x + previewWidth / 2 - finishKeyWidth - gap / 2, finishY + dp(64f), finishKeyWidth, keyHeight)
      nextFinish.place(x + previewWidth / 2 + gap / 2, finishY + dp(64f), finishKeyWidth, keyHeight)
      displayX = x + previewWidth + gap * 2
    } else {
      previousFinish.place(x, finishY + dp(6f), keyHeight, keyHeight)
      nextFinish.place(end - keyHeight, finishY + dp(6f), keyHeight, keyHeight)
      finishLCD.place(x + keyHeight + gap, finishY, end - x - (keyHeight + gap) * 2, dp(56f))
      displayY = finishY + dp(56f) + gap
    }
    val dw = end - displayX
    val actionY = if (cta.visibility == VISIBLE) contentBottom - keyHeight else contentBottom
    if (cta.visibility == VISIBLE) {val kw=min(dp(220f),dw);cta.place(displayX+(dw-kw)/2, actionY, kw, keyHeight)}
    var infoBottom = actionY - if (cta.visibility == VISIBLE) gap else 0f
    if (page == 1 && !purchases.entitled) {
      val priceHeight = min(dp(84f), max(dp(56f), (infoBottom - displayY) * .28f))
      val cell = (dw - gap * 2) / 3
      ProPlan.entries.forEachIndexed { i, plan ->
        prices.getValue(plan).place(displayX + i * (cell + gap), displayY, cell, priceHeight)
        val kw=min(dp(160f),cell)
        planKeys.getValue(plan).place(displayX + i * (cell + gap)+(cell-kw)/2, displayY + priceHeight + dp(4f), kw, keyHeight)
      }
      displayY += priceHeight + keyHeight + gap + dp(4f)
    }
    if (page == 2) {
      val columns = if (dw > dp(420f)) accountKeys.size else 2
      val rows = ceil(accountKeys.size.toFloat() / columns).toInt()
      val ky = infoBottom - rows * keyHeight - (rows - 1) * gap
      val kw = (dw - (columns - 1) * gap) / columns
      accountKeys.forEachIndexed { i, key ->val keyWidth=min(dp(160f),kw); key.place(displayX + (i % columns) * (kw + gap)+(kw-keyWidth)/2, ky + (i / columns) * (keyHeight + gap), keyWidth, keyHeight) }
      infoBottom = ky - gap
    }
    val short = infoBottom - displayY < dp(92f)
    info.compact(short,if(short)10f else if(resources.configuration.smallestScreenWidthDp>=600)13f else 11f)
    info.place(displayX, displayY, dw - dp(52f), max(dp(1f), infoBottom - displayY))
    val keyY = displayY + (infoBottom - displayY - keyHeight * 2 - gap) / 2
    if (infoBottom - displayY >= keyHeight * 2 + gap) {
      up.place(end - keyHeight, keyY, keyHeight, keyHeight); down.place(end - keyHeight, keyY + keyHeight + gap, keyHeight, keyHeight)
    } else {
      // The short landscape readout keeps its two scroll keys beside one another.
      val sw = dp(44f)
      info.place(displayX, displayY, dw - sw * 2 - gap * 2, max(dp(1f), infoBottom - displayY))
      up.place(end - sw * 2 - gap, displayY + (infoBottom - displayY - keyHeight) / 2, sw, keyHeight)
      down.place(end - sw, displayY + (infoBottom - displayY - keyHeight) / 2, sw, keyHeight)
    }
  }
  override fun onDraw(c: Canvas) {
    val pen = Pen(Matrix().apply { setScale(density, density) }, density)
    val box = RectF(shell.left / density, shell.top / density, shell.right / density, shell.bottom / density)
    val body = Kit.rect(box, 30f)
    // Plastic, grain and large shadows stay still while the colour wash moves.
    val bitmap=shellBitmap?:Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888).also {
      Kit.body(Canvas(it),pen,body,PadTheme.named("indigo"));shellBitmap=it
    }
    c.drawBitmap(bitmap,0f,0f,null)
    c.save(); c.clipPath(pen.dev(body)); super.onDraw(c); c.restore()
    pen.stroke(c, body, Colors.alpha(Colors.hex("#d9c8ff"), .65f), 1.3f)
    Kit.deboss(c, pen, Pen.glyphs("CONTROLLER+", Fonts.keycap(false), 6f, box.centerX(), box.bottom - 6), Colors.hex("#b8a3ca"), true)
  }
  override fun dispatchDraw(c: Canvas) {
    super.dispatchDraw(c)
    if (celebration == 0L || !moving) return
    val age = (SystemClock.uptimeMillis() - celebration) / 1000f
    if (age > 6) { celebration = 0; return }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val colors = listOf("#ff4f8b", "#ffe259", "#4dffb8", "#4dc3ff", "#a14dff").map(Colors::hex)
    c.save(); c.clipPath(Kit.rect(shell, dp(30f)))
    repeat(100) { i -> val time = age - (i % 12) / 10f; if (time >= 0) { val x = width * ((i * 73 % 101) / 100f) + sin(time * 2 + i) * dp(30f); val y = time * dp(130f + (i % 7) * 12f); paint.color = colors[i % colors.size]; c.drawRect(x, y, x + dp(6f), y + dp(3f), paint) } }
    c.restore(); postInvalidateDelayed(33)
  }
  override fun onAttachedToWindow() { super.onAttachedToWindow(); postDelayed(cycle, 2200) }
  override fun onDetachedFromWindow() { removeCallbacks(cycle);shellBitmap?.recycle();shellBitmap=null; super.onDetachedFromWindow() }
  override fun onWindowFocusChanged(hasWindowFocus: Boolean) { super.onWindowFocusChanged(hasWindowFocus); removeCallbacks(cycle); if (hasWindowFocus) postDelayed(cycle, 2200) }
}
