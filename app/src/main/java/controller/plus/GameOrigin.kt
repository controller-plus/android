package controller.plus

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.TextUtils
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import java.net.URI
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Where a game-drawn screen really comes from (docs/settings-consent.md). Shown by the phone,
 * outside the game's own content, on screens a game that is not trusted with settings
 * configures. The host is taken from the address the phone connected to, never from a name the
 * game supplied; paths, queries, fragments, tokens and user info are never shown.
 */
data class GameOrigin(
  /** The host (and a non-default port) the phone is connected to. */
  val host: String,
  /** A relay service carries this game: [game] is the name the game gave, shown as its claim. */
  val relay: Boolean,
  val game: String?,
) {
  /** The short line: "<host>" for a direct game, "<host> · "<name>"" for a relay game. */
  val target: String get() = if (relay && game != null) "$host · “$game”" else host

  /** "Connected to <target>", or "To: <target>" while a keyboard sends what is typed there. */
  fun line(typing: Boolean) = if (typing) tr("To: {0}", target) else tr("Connected to {0}", target)

  companion object {
    /** [endpoint]: the URL the socket opened. [relay]: it is a relay service (by its origin, not by the game's word). */
    fun of(endpoint: String?, relay: Boolean, gameName: String?): GameOrigin? {
      val host = host(endpoint) ?: return null
      val name = gameName?.let { Plain.text(it, "", 32) }?.trim()?.takeIf { it.isNotEmpty() }
      return GameOrigin(host, relay, if (relay) name else null)
    }

    /** host[:port] of [endpoint], lower case; null for anything that is not a plain network address. */
    fun host(endpoint: String?): String? {
      val uri = runCatching { URI(endpoint ?: return null) }.getOrNull() ?: return null
      val scheme = uri.scheme?.lowercase() ?: return null
      if (scheme !in setOf("ws", "wss", "http", "https")) return null
      val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() && it.length <= 253 } ?: return null
      if (!host.all { it.isLetterOrDigit() || it in ".-:[]" }) return null
      val defaultPort = if (scheme == "ws" || scheme == "http") 80 else 443
      return if (uri.port < 0 || uri.port == defaultPort) host else "$host:${uri.port}"
    }
  }
}

/** A thin LCD strip above a game-drawn screen: where it comes from and a way out that the game cannot hide. */
class GameOriginStrip(context: Context) : FrameLayout(context) {
  var onDisconnect: () -> Unit = {}
  private val d = resources.displayMetrics.density
  private val label = TextView(context).apply {
    setTextColor(Colors.hex("#1d2a1f")); textSize = 12f; typeface = Typeface.DEFAULT_BOLD
    maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE; gravity = android.view.Gravity.CENTER_VERTICAL
    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
  }
  private val leave = ControllerKey(context, tr("Disconnect")).apply { contentDescription = tr("Disconnect"); setOnClickListener { onDisconnect() } }
  private val glass = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Colors.hex("#9fb39a") }
  var origin: GameOrigin? = null; private set
  var typing = false; private set

  init {
    setWillNotDraw(false); setBackgroundColor(Color.BLACK)
    addView(label); addView(leave)
    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
  }

  fun show(next: GameOrigin?, typingNow: Boolean) {
    origin = next; typing = typingNow
    visibility = if (next == null) GONE else VISIBLE
    label.text = next?.line(typingNow) ?: ""
    label.contentDescription = label.text
  }

  /** The strip's height, which the game's screen gives up (40 dp: room for a 40 dp Disconnect key). */
  val stripHeight get() = (40 * d).roundToInt()

  override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), stripHeight)

  override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    // Cutouts and rounded corners: keep text and key inside the safe area.
    var left = 0; var right = 0
    if (Build.VERSION.SDK_INT >= 28) rootWindowInsets?.displayCutout?.let { left = it.safeInsetLeft; right = it.safeInsetRight }
    val pad = (12 * d).roundToInt(); val gap = (8 * d).roundToInt()
    val keyW = (112 * d).roundToInt(); val keyH = height - (4 * d).roundToInt()
    val keyX = width - right - pad - keyW
    leave.measure(MeasureSpec.makeMeasureSpec(keyW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(keyH, MeasureSpec.EXACTLY))
    leave.layout(keyX, (height - keyH) / 2, keyX + keyW, (height + keyH) / 2)
    val textX = left + pad + gap; val textW = max(1, keyX - gap - textX - gap)
    label.measure(MeasureSpec.makeMeasureSpec(textW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    label.layout(textX, 0, textX + textW, height)
  }

  override fun onDraw(c: Canvas) {
    var left = 0f
    if (Build.VERSION.SDK_INT >= 28) rootWindowInsets?.displayCutout?.let { left = it.safeInsetLeft.toFloat() }
    val keyX = (leave.left - 8 * d)
    c.drawRoundRect(left + 12 * d, 4 * d, max(left + 13 * d, keyX), height - 4 * d, 6 * d, 6 * d, glass)
  }
}
