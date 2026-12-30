package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** Wire-format v1. Kept independent of Canvas so the SDK's geometry can be tested on the JVM. */
object GameSurfaceModel {
  const val SURFACE_VERSION = 1
  private val tones = setOf("normal", "good", "bad", "alert", "dim")
  /** The pictures a deck's shortcuts need. Announced as `surface-icons-2`; a host sends them only then. */
  val SURFACE_ICONS_2 = listOf("search", "screenshot", "copy", "paste", "cut", "save", "folder", "windows", "desktop", "code", "slides", "hand", "share", "call-end", "globe", "settings", "trash", "music")
  /** Every icon this app draws: the SDK's original set and `surface-icons-2`. */
  val ICONS = listOf("undo", "clear", "check", "cross", "back", "next", "play", "pause", "up", "down", "left", "right", "star", "heart", "eye", "lock", "bell", "mic", "mic-off", "speaker", "speaker-off", "volume-up", "volume-down", "plus", "minus", "skip-next", "skip-prev", "refresh", "gamepad", "tab", "home", "camera", "chat", "dot", "keyboard", "trackpad") + SURFACE_ICONS_2
  private val icons = ICONS.toSet()
  fun color(v: Any?): String? = (v as? String)?.takeIf { Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?").matches(it) }
  private fun jsString(v: Any?): String = when(v) {
    null, JSONObject.NULL -> ""
    is JSONObject -> "[object Object]"
    is JSONArray -> (0 until v.length()).joinToString(",") { jsString(v.opt(it)) }
    is Number -> if(v.toDouble().isFinite() && v.toDouble() == floor(v.toDouble()) && abs(v.toDouble()) < 1e21) java.math.BigDecimal.valueOf(v.toDouble()).stripTrailingZeros().toPlainString() else v.toString()
    else -> v.toString()
  }
  private fun str(v: Any?, limit: Int = 120) = jsString(v).take(limit)
  private fun num(v: Any?, lo: Double, hi: Double, fallback: Double): Double = (v as? Number)?.toDouble()?.takeIf { it.isFinite() }?.coerceIn(lo, hi) ?: fallback
  private fun truth(v: Any?) = v != null && v !== JSONObject.NULL && v != false && v != "" && (!(v is Number) || v.toDouble() != 0.0)
  private fun integer(v: Any?) = v is Number && v.toDouble().isFinite() && v.toDouble() == floor(v.toDouble())

  fun normalizeSurface(input: JSONObject?): JSONObject? {
    if (input == null || input.opt("v") !is Number || input.optDouble("v") != SURFACE_VERSION.toDouble() || input.optJSONObject("root") == null) return null
    var budget = 160
    fun node(n: JSONObject?, depth: Int): JSONObject? {
      if (n == null || depth > 6 || --budget < 0) return null
      val type = n.optString("type")
      val out = JSONObject().put("type", type).put("weight", num(n.opt("weight"), 0.0, 50.0, 1.0))
      if (!n.isNull("size")) out.put("size", num(n.opt("size"), 8.0, 2000.0, 40.0))
      if (!n.isNull("id")) out.put("id", str(n.opt("id"), 40))
      when (type) {
        "row", "column" -> {
          val children = JSONArray()
          n.optJSONArray("children")?.let { a -> for (i in 0 until min(12, a.length())) node(a.optJSONObject(i), depth + 1)?.let { children.put(it) } }
          if (children.length() == 0) return null
          out.put("children", children).put("gap", num(n.opt("gap"), 0.0, 80.0, 14.0))
        }
        "spacer" -> {}
        "lcd" -> {
          out.put("title", str(n.opt("title"), 80)).put("text", str(n.opt("text"), 512)).put("sub", str(n.opt("sub"), 256))
          n.optJSONObject("timer")?.let { out.put("timer", JSONObject().put("left", num(it.opt("left"), 0.0, 86400.0, 0.0)).put("total", num(it.opt("total"), 1.0, 86400.0, 60.0))) }
          n.optJSONObject("meter")?.let { out.put("meter", JSONObject().put("label", str(it.opt("label"), 24)).put("value", num(it.opt("value"), 0.0, 1e9, 0.0)).put("max", num(it.opt("max"), 1.0, 1e9, 1.0))) }
          n.optJSONArray("tips")?.let { a -> out.put("tips", JSONArray((0 until min(12, a.length())).map { str(a.opt(it), 256) }.filter { it.isNotEmpty() })) }
          n.optJSONObject("flash")?.let { out.put("flash", JSONObject().put("text", str(it.opt("text"), 120)).put("tone", it.optString("tone").takeIf { t -> t in tones } ?: "normal").put("id", str(if (it.isNull("id")) it.opt("text") else it.opt("id"), 40))) }
          n.optJSONObject("quick")?.let { q ->
            if(q.opt("id") is String && q.opt("label") is String && q.opt("event") is String && q.optString("icon") in icons) out.put("quick",JSONObject().put("id",str(q.opt("id"),40)).put("label",str(q.opt("label"),80)).put("event",str(q.opt("event"),48)).put("icon",q.getString("icon")).put("payload",q.optJSONObject("payload")?:JSONObject()))
          }
          if (truth(n.opt("entry"))) out.put("entry", true)
          if (truth(n.opt("secret"))) out.put("secret", true).put("cover", str(n.opt("cover").takeIf { truth(it) } ?: L10n.upper(tr("Hold to see")), 80))
          n.optJSONObject("pages")?.let { out.put("pages", JSONObject().put("index", floor(num(it.opt("index"), 0.0, 63.0, 0.0) + .5).toInt()).put("count", floor(num(it.opt("count"), 1.0, 64.0, 1.0) + .5).toInt())) }
          if (n.optString("tone") in tones) out.put("tone", n.optString("tone"))
        }
        "keys" -> {
          val list = JSONArray()
          n.optJSONArray("keys")?.let { a -> for (i in 0 until min(32, a.length())) {
            val k = a.optJSONObject(i) ?: continue
            if (--budget < 0) continue
            val key = JSONObject().put("id", str(if (k.isNull("id")) "key-$i" else k.opt("id"), 40)).put("label", str(k.opt("label"), 96))
            if (k.optString("icon") in icons) key.put("icon", k.optString("icon"))
            color(k.opt("color"))?.let { key.put("color", it) }
            if (k.opt("event") is String) {
              key.put("event", str(k.opt("event"), 48))
              if (k.opt("payload") is JSONObject || k.opt("payload") is JSONArray) key.put("payload", k.opt("payload"))
            }
            if (integer(k.opt("button")) && k.optDouble("button") in 0.0..15.0) key.put("button", k.optInt("button"))
            if (k.optString("tool") in setOf("color", "width", "undo", "clear")) {
              key.put("tool", k.optString("tool"))
              key.put("value", if (k.optString("tool") == "color") color(k.opt("value")) ?: JSONObject.NULL else num(k.opt("value"), 1.0, 24.0, 4.0))
            }
            if (k.opt("toggle") is String) key.put("toggle", str(k.opt("toggle"), 20))
            if (!k.isNull("value") && !key.has("tool")) key.put("value", str(k.opt("value"), 40))
            if (k.opt("send") is String) key.put("send", str(k.opt("send"), 20))
            (k.opt("image") as? String)?.takeIf { it.length <= 90000 && Regex("data:image/(png|gif|jpeg|webp);base64,[A-Za-z0-9+/=]+").matches(it) }?.let { key.put("image", it) }
            if (k.opt("repeat") == true) key.put("repeat",true)
            if (k.opt("fill") == true && key.has("color")) key.put("fill", true)
            // Longer badges are cut to 12 characters (as the browser and iOS do), not dropped.
            (k.opt("badge") as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { key.put("badge", it.substring(0, it.offsetByCodePoints(0, minOf(12, it.codePointCount(0, it.length))))) }
            if (k.opt("badgeTone") in setOf("alert", "good")) key.put("badgeTone", k.opt("badgeTone"))
            k.optJSONArray("gestures")?.let { values ->
              val gestures = (0 until values.length()).mapNotNull { values.opt(it) as? String }
                .filter { it == "hold" || it == "double" }.distinct()
              if (gestures.isNotEmpty()) key.put("gestures", JSONArray(gestures))
            }
            if (truth(k.opt("selected"))) key.put("selected", true)
            if (truth(k.opt("disabled"))) key.put("disabled", true)
            if (!k.isNull("size")) key.put("size", num(k.opt("size"), 1.0, 24.0, 4.0))
            list.put(key)
          } }
          if (list.length() == 0) return null
          out.put("keys", list).put("shape", n.optString("shape").takeIf { it in setOf("round", "square", "tile", "screen", "paddle") } ?: "round")
          if (n.opt("fillWidth") == true) out.put("fillWidth", true)
          if (integer(n.opt("columns"))) out.put("columns", n.optDouble("columns").coerceIn(1.0, 8.0).toInt())
        }
        "canvas" -> {
          out.put("aspect", num(n.opt("aspect"), 0.5, 3.0, 1.5)).put("event", str(n.opt("event").takeIf { truth(it) } ?: "stroke", 32)).put("enabled", n.opt("enabled") != false)
          for (key in listOf("clearEvent", "undoEvent")) if (truth(n.opt(key))) out.put(key, str(n.opt(key), 32))
          out.put("ink", n.optJSONObject("ink")?.let { JSONObject().put("value", num(it.opt("value"), 0.0, 1e6, 0.0)).put("max", num(it.opt("max"), 1.0, 1e6, 1.0)) } ?: JSONObject.NULL)
        }
        "trackpad" -> {
          if(n.opt("touchEvent") is String && n.optString("touchEvent").isNotEmpty())out.put("touchEvent",str(n.opt("touchEvent"),32))
          for ((key, fallback) in mapOf("event" to "pointer", "clickEvent" to "click", "scrollEvent" to "scroll")) out.put(key, str(n.opt(key).takeIf { truth(it) } ?: fallback, 32))
          out.put("enabled", n.opt("enabled") != false)
        }
        "keyboard" -> {
          out.put("language", str(n.opt("language").takeIf { truth(it) } ?: "auto", 20)).put("charset", n.optString("charset").takeIf { it in setOf("letters", "text", "digits") } ?: "letters")
          out.put("maxLength", num(n.opt("maxLength"), 1.0, 64.0, 24.0)).put("enabled", n.opt("enabled") != false)
          if (!n.isNull("slots")) out.put("slots", num(n.opt("slots"), 1.0, 24.0, 6.0))
          n.optJSONObject("input")?.let { if(it.opt("event") is String)out.put("input",JSONObject().put("event",str(it.opt("event"),48))) }
          val submit = n.optJSONObject("submit")
          out.put("submit", JSONObject().put("event", str(submit?.opt("event").takeIf { truth(it) } ?: "submit", 32)).put("label", str(submit?.opt("label").takeIf { truth(it) } ?: tr("ENTER"), 10)))
        }
        else -> return null
      }
      return out
    }
    val root = node(input.optJSONObject("root"), 0) ?: return null
    val out = JSONObject().put("v", SURFACE_VERSION).put("id", str(input.opt("id"), 60)).put("root", root)
    input.optJSONObject("turn")?.let { out.put("turn", JSONObject().put("you", truth(it.opt("you"))).put("name", str(it.opt("name"), 24)).put("color", color(it.opt("color")) ?: "#5ee08a")) }
    color(input.opt("accent"))?.let { out.put("accent", it) }
    return out
  }

  data class Box(val x: Float, val y: Float, val w: Float, val h: Float) {
    val cx get() = x + w / 2; val cy get() = y + h / 2
    fun inside(p: P, slack: Float = 0f) = p.x >= x - slack && p.y >= y - slack && p.x <= x + w + slack && p.y <= y + h + slack
    fun design() = DesignRect(x, y, x + w, y + h)
  }
  data class Part(val node: JSONObject, val rect: Box, val path: String, var menu: Boolean = false)
  /** The body's edge around its parts. On the smallest phones it is thinner above and below, where
   *  five rows of a crowded alphabet need every unit for their 44 dp. */
  const val PLATE_X = 14f
  const val PLATE_Y = 13f
  const val SMALL_PLATE_Y = 11f
  /** [roomy]: a nearly square screen (a foldable opened), whose screen keys may be a little taller.
   *  [flows]: a deck there, whose keys take the number of columns that makes them largest. */
  data class Layout(val content: Box, val parts: List<Part>, val minimumKey: Float = 0f, val roomy: Boolean = false, val flows: Boolean = false, val edge: Float = PLATE_Y) {
    /** The body all parts stand on, with black around it. */
    val plate get() = Box(content.x - PLATE_X, content.y - edge, content.w + PLATE_X * 2, content.h + edge * 2)
    fun keyGrid(p: Part) = keyGrid(p.node, p.rect, minimumKey, roomy, flows)
    fun keyTray(p: Part) = keyTray(p.node, p.rect, minimumKey, roomy, flows)
  }
  data class Key(val key: JSONObject, val rect: Box)
  /** A single game action has the same presence as a face key: 64 dp. Palette, number and page keys
   *  still keep their full 44 dp faces on the smallest phone. [minimum] is 44 dp in design units. */
  private fun keyMinimum(n: JSONObject, minimum: Float) = n.objects("keys").let { keys ->
    if (keys.size == 1 && !keys[0].has("tool") && n.optString("shape") != "paddle") minimum * 64 / 44 else minimum
  }
  fun hasSecret(desc: JSONObject): Boolean {
    fun secret(node: JSONObject): Boolean = (node.optString("type") == "lcd" && node.optBoolean("secret")) || node.objects("children").any { secret(it) }
    return desc.optJSONObject("root")?.let { secret(it) } == true
  }
  /** Whether a display of the surface says something of its own. */
  fun hasWords(desc: JSONObject): Boolean {
    fun says(node: JSONObject): Boolean = (node.optString("type") == "lcd" && listOf("title", "text", "sub").any { node.optString(it).isNotEmpty() }) || node.objects("children").any { says(it) }
    return desc.optJSONObject("root")?.let { says(it) } == true
  }
  fun layoutSurface(desc: JSONObject, fit: ScreenFit, density: Float = 1f): Layout {
    // The screen is a controller of its own: a body with black all round it, clear of the cutout and
    // the corners, like the gamepad's. Its parts keep inside that body, and out of the edges where a
    // touch belongs to the system.
    val body = fit.hardware; val safe = fit.controls
    val minimum = 44f * density / fit.scale
    val edge = if (minimum > 70) SMALL_PLATE_Y else PLATE_Y
    val left = max(max(12f, body.left) + PLATE_X, safe.left); val top = body.top + edge
    val content = Box(left, top, fit.width - left * 2, min(body.bottom - edge, safe.bottom) - top)
    val parts = mutableListOf<Part>()
    val roomy = max(fit.width, fit.height) < min(fit.width, fit.height) * 1.6f
    val flows = roomy && desc.optString("id").startsWith("deck/")
    fun keyWidth(n: JSONObject, height: Float): Float {
      val count=n.objects("keys").size
      val unit=keyMinimum(n,minimum)
      val rows=max(1,floor((height-12)/(unit+12)).toInt())
      val columns=max(n.optInt("columns",1).coerceAtMost(count),ceil(count.toFloat()/rows).toInt())
      return 24+columns*unit+(columns-1)*12
    }
    fun minimumWidth(n: JSONObject, height: Float): Float = when(n.optString("type")) {
      "keys"->keyWidth(n,height)
      "column"->n.objects("children").maxOfOrNull {minimumWidth(it,height)}?:0f
      "row"->n.objects("children").let {kids->kids.sumOf {minimumWidth(it,height).toDouble()}.toFloat()+n.f("gap",14f)*(kids.size-1)}
      "lcd"->140*minimum/44
      "canvas","trackpad"->144*minimum/44
      else->0f
    }
    fun minimumHeight(n: JSONObject, width: Float, compact: Boolean = false): Float = when(n.optString("type")) {
      "keys"->{
        val count=n.objects("keys").size
        val unit=keyMinimum(n,minimum)
        val columns=if(n.has("columns") && !compact)min(count,n.optInt("columns").coerceAtLeast(1))else min(count,max(1,floor((width-12)/(unit+12)).toInt()))
        val rows=ceil(count.toFloat()/columns).toInt()
        24+rows*unit+(rows-1)*12
      }
      // Dense alphabets repack in the keyboard renderer; reserve four full-size rows.
      "keyboard"->{val rows=4;16+rows*minimum+(rows-1)*3.5f}
      "column"->n.objects("children").let {kids->kids.sumOf {minimumHeight(it,width,compact).toDouble()}.toFloat()+n.f("gap",14f)*(kids.size-1)}
      "row"->n.objects("children").let {kids->kids.maxOfOrNull {minimumHeight(it,(width-n.f("gap",14f)*(kids.size-1))/kids.size,compact)}?:0f}
      "lcd"->if(n.has("quick")) minimum*2+16f*minimum/44f else 54*minimum/44
      "canvas","trackpad"->96*minimum/44
      else->0f
    }
    /** The lowest height at which a row's children still fit side by side, its trays of tools using
     *  more columns than they prefer. Never lower than one whole key, or than what stands beside it. */
    fun foldedHeight(n: JSONObject, width: Float): Float {
      val kids=n.objects("children");val gaps=n.f("gap",14f)*(kids.size-1)
      var low=kids.maxOfOrNull {if(it.optString("type")=="keys")24+keyMinimum(it,minimum) else minimumHeight(it,width)}?:0f
      var high=max(low,kids.maxOfOrNull {minimumHeight(it,width)}?:0f)
      repeat(24) {
        val height=(low+high)/2
        if(kids.sumOf {minimumWidth(it,height).toDouble()}.toFloat()+gaps<=width) high=height else low=height
      }
      return high
    }
    // Flexible space belongs to the readout, never to a key's height. These are the same
    // natural dimensions used by keyGrid/boardKeys, in the surface's design coordinates.
    fun keyHeight(n: JSONObject, width: Float): Float {
      val grid = keyGrid(n, Box(0f, 0f, width, 4000f), roomy = roomy, flows = flows)
      return (grid.maxOfOrNull { it.rect.y + it.rect.h } ?: 0f) - (grid.minOfOrNull { it.rect.y } ?: 0f) + 24
    }
    fun wraps(n: JSONObject) = n.optString("type") == "row" && fit.height > fit.width * 1.15f &&
      n.objects("children").all { it.optString("type") == "keys" }
    fun naturalHeight(n: JSONObject, width: Float, height: Float): Float = when (n.optString("type")) {
      "keyboard" -> {
        val rows = if (n.optString("charset") == "text") 5 else 4
        val columns = if (n.optString("charset") == "digits") 3 else 10
        val unit = max(1f, (width - 20 - 7 * (columns - 1)) / columns)
        20 + rows * min(112f, unit * 1.3f) + 7 * (rows - 1)
      }
      "keys" -> keyHeight(n, width)
      "row" -> {
        val children = n.objects("children"); val gap = n.f("gap", 14f)
        if (children.any { it.optString("type") != "keys" }) height else {
          val groups = children.filter { !wraps(n) || it.objects("keys").size > 1 }
          val singles = children - groups.toSet()
          val weights = groups.sumOf { it.f("weight", 1f).toDouble() }.toFloat().coerceAtLeast(1f)
          val groupHeight = groups.maxOfOrNull { keyHeight(it, (width - gap * (groups.size - 1)) * it.f("weight", 1f) / weights) } ?: 0f
          groupHeight + singles.sumOf { (keyHeight(it, width) + gap).toDouble() }.toFloat()
        }
      }
      else -> height
    }
    fun place(n: JSONObject, r: Box, path: String) {
      if (n.optString("type") in setOf("row", "column")) {
        val horizontal = n.optString("type") == "row"; val kids = n.objects("children"); val gap = n.f("gap", 14f)
        fun childPath(i: Int) = if (path.isEmpty()) "$i" else "$path.$i"
        if (wraps(n)) {
          val groups = kids.indices.filter { kids[it].objects("keys").size > 1 }
          val singles = kids.indices - groups.toSet()
          val weights = groups.sumOf { kids[it].f("weight", 1f).toDouble() }.toFloat().coerceAtLeast(1f)
          val singlesHeight = singles.sumOf { (keyHeight(kids[it], r.w) + gap).toDouble() }.toFloat()
          val groupHeight = max(0f, r.h - singlesHeight)
          var x = r.x
          for (i in groups) {
            val width = (r.w - gap * (groups.size - 1)) * kids[i].f("weight", 1f) / weights
            place(kids[i], Box(x, r.y, width, groupHeight), childPath(i)); x += width + gap
          }
          var y = r.y + groupHeight + if (groups.isEmpty()) 0f else gap
          for (i in singles) { val h = min(keyHeight(kids[i], r.w), r.y + r.h - y); place(kids[i], Box(r.x, y, r.w, h), childPath(i)); y += h + gap }
          return
        }
        val free = max(0f, (if (horizontal) r.w else r.h) - gap * (kids.size - 1))
        var minimums=kids.map {if(horizontal)minimumWidth(it,r.h)else minimumHeight(it,r.w)}
        // Trays in a row take another column before a display gives up the height it asked for.
        if (!horizontal && fit.height <= fit.width * 1.15f && kids.indices.sumOf {max(minimums[it],kids[it].f("size")).toDouble()} > free)
          minimums=kids.mapIndexed {i,c->if(c.optString("type")=="row")min(minimums[i],foldedHeight(c,r.w))else minimums[i]}
        // A preferred column count must not squeeze the faces below their floor.
        // Use the available width for another column before compressing a short stack.
        if (!horizontal && minimums.sum() > free) minimums=kids.map {minimumHeight(it,r.w,true)}
        val floorTotal=minimums.sum()
        val floorScale=min(1f,free/max(1f,floorTotal))
        var rest=max(0f,free-floorTotal)
        val wanted=kids.mapIndexed {i,c->if(c.has("size"))max(0f,c.f("size")-minimums[i])else 0f}
        val share=min(1f,rest/max(1f,wanted.sum()))
        rest-=wanted.sum()*share
        val weights = kids.sumOf { if (it.has("size")) 0.0 else it.f("weight", 1f).toDouble() }.toFloat().let { if (it == 0f) 1f else it }
        val spans = kids.mapIndexed {i,c->minimums[i]*floorScale+wanted[i]*share+if(c.has("size"))0f else rest*c.f("weight",1f)/weights}.toMutableList()
        // Paper already fills its shape. Its unused width goes to the tools beside it, so roomy
        // phones also get larger palette keys.
        if (horizontal && floorScale == 1f) kids.indexOfFirst { it.optString("type") == "canvas" }.takeIf { it >= 0 }?.let { paper ->
          val tools = kids.indices.filter { kids[it].optString("type") == "keys" }
          val spare = max(0f, spans[paper] - r.h * kids[paper].f("aspect", 1.5f))
          if (tools.isNotEmpty()) { spans[paper] -= spare; for (i in tools) spans[i] += spare / tools.size }
        }
        if (!horizontal && fit.height > fit.width * 1.15f && kids.any { it.optString("type") == "lcd" }) {
          var extra = 0f
          kids.forEachIndexed { i, c -> if (!c.has("size") && c.optString("type") != "lcd") {
            val h = min(spans[i], naturalHeight(c, r.w, spans[i])); extra += spans[i] - h; spans[i] = h
          } }
          val displays = kids.indices.filter { kids[it].optString("type") == "lcd" }
          displays.forEach { spans[it] += extra / displays.size }
        }
        var at = if (horizontal) r.x else r.y
        kids.forEachIndexed { i, c ->
          val span = spans[i]
          place(c, if (horizontal) Box(at, r.y, span, r.h) else Box(r.x, at, r.w, span), childPath(i))
          at += span + gap
        }
      } else if (n.optString("type") != "spacer") {
        val rect = if (n.optString("type") == "canvas") {
          // The paper's frame ends where the key trays beside it end.
          val a = n.f("aspect", 1.5f); val w = min(r.w - 18, (r.h - 18) * a); val h = w / a
          Box(r.x + (r.w - w) / 2, r.y + (r.h - h) / 2, w, h)
        } else r
        n.optJSONObject("quick")?.put("minimum",minimum)
        parts.add(Part(n, rect, path))
      }
    }
    place(desc.getJSONObject("root"), content, "")
    val lcds = parts.filter { it.node.optString("type") == "lcd" }
    lcds.minOfOrNull { it.rect.y }?.let { top -> lcds.filter { it.rect.y - top < 1 }.maxByOrNull { it.rect.x }?.menu = true }
    return Layout(content, parts, minimum, roomy, flows, edge)
  }
  fun keyGrid(part: JSONObject, r: Box, minimum: Float = 0f, roomy: Boolean = false, flows: Boolean = false): List<Key> {
    val list = part.objects("keys"); val n = list.size
    if (n == 0) return emptyList()
    val iw = r.w - 24; val ih = r.h - 24; val gap = 12f
    var columns = part.optInt("columns")
    if(columns>0 && minimum>0) {
      val rows=ceil(n.toFloat()/columns).toInt()
      if(min((iw-gap*(columns-1))/columns,(ih-gap*(rows-1))/rows)<keyMinimum(part,minimum)-.01f)columns=0
    }
    if (columns == 0) {
      columns = 1; var best = 0f
      for (c in 1..n) { val rows = ceil(n.toFloat() / c).toInt(); val size = min((iw - gap * (c - 1)) / c, (ih - gap * (rows - 1)) / rows); if (size > best) { best = size; columns = c } }
    }
    val shape = part.optString("shape")
    /** A screen key on a nearly square screen: as big as its cell allows, up to a quarter taller than wide. */
    fun roomyKey(c: Int): Pair<Float, Float> {
      val rows = ceil(n.toFloat() / c).toInt(); val cell = (iw - gap * (c - 1)) / c
      val h = min((ih - gap * (rows - 1)) / rows, cell * 1.25f)
      return min(cell, h * 1.75f) to h
    }
    if (flows && shape == "screen") {
      fun area(c: Int) = roomyKey(c).let { (w, h) -> if (w > 0 && h > 0) w * h else 0f }
      val best = (1..n).maxByOrNull { area(it) }!!
      if (area(best) >= area(columns) * 1.1f) columns = best
    }
    val rows = ceil(n.toFloat() / columns).toInt()
    var cw = (iw - gap * (columns - 1)) / columns; var ch = (ih - gap * (rows - 1)) / rows
    // Keys fill the body: wide rather than square, never wider than a word needs.
    when {
      shape == "round" -> { cw = min(min(cw, ch), max(minimum, if (n == 1) 190f else 96f)); ch = cw }
      shape == "screen" && roomy -> roomyKey(columns).let { cw = it.first; ch = it.second }
      shape == "screen" -> { ch = min(ch, cw * 1.1f); cw = min(cw, ch * 1.75f) }
      shape == "paddle" -> { ch = min(ch, max(minimum, 100f)); cw = min(cw, ch * 3.5f) }
      shape == "square" -> { ch = min(min(ch, cw), max(minimum, 132f)); cw = min(cw, ch * if (list.any { it.has("icon") }) 1f else 1.9f) }
      n == 1 -> ch = min(ch, cw * 1.8f)
      else -> { ch = min(min(ch, cw), max(minimum, 132f)); if (!part.optBoolean("fillWidth")) cw = min(cw, ch * 3.6f) }
    }
    val bx = r.x + 12 + (iw - columns * cw - gap * (columns - 1)) / 2; val by = r.y + 12 + (ih - rows * ch - gap * (rows - 1)) / 2
    return list.mapIndexed { i, k -> val row = i / columns; val inRow = if (row == rows - 1) n - columns * (rows - 1) else columns
      Key(k, Box(bx + (columns - inRow) * (cw + gap) / 2 + i % columns * (cw + gap), by + row * (ch + gap), cw, ch)) }
  }
  fun keyTray(part: JSONObject, r: Box, minimum: Float = 0f, roomy: Boolean = false, flows: Boolean = false): Box {
    val grid = keyGrid(part, r, minimum, roomy, flows); if (grid.isEmpty()) return r
    val x = grid.minOf { it.rect.x }; val y = grid.minOf { it.rect.y }
    return Box(max(r.x, x - 12), max(r.y, y - 12), min(r.w, grid.maxOf { it.rect.x + it.rect.w } - x + 24), min(r.h, grid.maxOf { it.rect.y + it.rect.h } - y + 24))
  }
  fun timerLeft(timer: JSONObject, receivedAt: Long, now: Long) = max(0.0, timer.optDouble("left") - max(0L, now - receivedAt) / 1000.0)
}

internal fun JSONObject.f(key: String, fallback: Float = 0f) = optDouble(key, fallback.toDouble()).toFloat()
internal fun JSONObject.objects(key: String): List<JSONObject> = optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
