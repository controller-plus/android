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
  data class Layout(val content: Box, val parts: List<Part>, val minimumKey: Float = 0f)
  data class Key(val key: JSONObject, val rect: Box)
  private fun keyMinimum(n: JSONObject, minimum: Float) =
    if (n.objects("keys").let { keys -> keys.size == 1 || keys.any { it.optString("toggle") == "target" } }) max(96f,minimum) else minimum
  fun hasSecret(desc: JSONObject): Boolean {
    fun secret(node: JSONObject): Boolean = (node.optString("type") == "lcd" && node.optBoolean("secret")) || node.objects("children").any { secret(it) }
    return desc.optJSONObject("root")?.let { secret(it) } == true
  }
  fun layoutSurface(desc: JSONObject, fit: ScreenFit, density: Float = 1f): Layout {
    val left = fit.side + 12; val content = Box(left, 14f, fit.width - left * 2, fit.height - 14 - fit.bottom - 12)
    val parts = mutableListOf<Part>()
    val minimum = 44f * density / fit.scale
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
      "lcd"->120f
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
      "lcd"->if(n.has("quick")) minimum*2+16f*minimum/44f else 76f
      else->0f
    }
    // Flexible space belongs to the readout, never to a key's height. These are the same
    // natural dimensions used by keyGrid/boardKeys, in the surface's design coordinates.
    fun keyHeight(n: JSONObject, width: Float): Float {
      val grid = keyGrid(n, Box(0f, 0f, width, 4000f))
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
          val a = n.f("aspect", 1.5f); val w = min(r.w, r.h * a); val h = w / a
          Box(r.x + (r.w - w) / 2, r.y + (r.h - h) / 2, w, h)
        } else r
        n.optJSONObject("quick")?.put("minimum",minimum)
        parts.add(Part(n, rect, path))
      }
    }
    place(desc.getJSONObject("root"), content, "")
    val lcds = parts.filter { it.node.optString("type") == "lcd" }
    lcds.minOfOrNull { it.rect.y }?.let { top -> lcds.filter { it.rect.y - top < 1 }.maxByOrNull { it.rect.x }?.menu = true }
    return Layout(content, parts, minimum)
  }
  fun keyGrid(part: JSONObject, r: Box, minimum: Float = 0f): List<Key> {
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
    val rows = ceil(n.toFloat() / columns).toInt()
    var cw = (iw - gap * (columns - 1)) / columns; var ch = (ih - gap * (rows - 1)) / rows
    if (part.optString("shape") == "round") { cw = min(min(cw, ch), max(minimum,if(n == 1) 190f else 96f)); ch = cw }
    else if (part.optString("shape") == "screen") { cw = min(min(cw, ch), max(minimum,132f)); ch = cw }
    else if (part.optString("shape") == "square") { cw = min(min(cw, ch), max(minimum,132f)); ch = cw }
    else if (part.optString("shape") == "paddle") { cw = min(cw, max(minimum,280f)); ch = min(ch, max(minimum,96f)) }
    else { if (!part.optBoolean("fillWidth")) cw = min(cw, max(minimum,200f)); ch = min(ch, max(minimum,min(132f, max(cw * .9f, 56f)))) }
    val bx = r.x + 12 + (iw - columns * cw - gap * (columns - 1)) / 2; val by = r.y + 12 + (ih - rows * ch - gap * (rows - 1)) / 2
    return list.mapIndexed { i, k -> val row = i / columns; val inRow = if (row == rows - 1) n - columns * (rows - 1) else columns
      Key(k, Box(bx + (columns - inRow) * (cw + gap) / 2 + i % columns * (cw + gap), by + row * (ch + gap), cw, ch)) }
  }
  fun keyTray(part: JSONObject, r: Box, minimum: Float = 0f): Box {
    val grid = keyGrid(part, r, minimum); if (grid.isEmpty()) return r
    val x = grid.minOf { it.rect.x }; val y = grid.minOf { it.rect.y }
    return Box(max(r.x, x - 12), max(r.y, y - 12), min(r.w, grid.maxOf { it.rect.x + it.rect.w } - x + 24), min(r.h, grid.maxOf { it.rect.y + it.rect.h } - y + 24))
  }
  fun timerLeft(timer: JSONObject, receivedAt: Long, now: Long) = max(0.0, timer.optDouble("left") - max(0L, now - receivedAt) / 1000.0)
}

internal fun JSONObject.f(key: String, fallback: Float = 0f) = optDouble(key, fallback.toDouble()).toFloat()
internal fun JSONObject.objects(key: String): List<JSONObject> = optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
