package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.*

internal object SurfaceSteps {
  fun run(steps: List<() -> Unit>) { for(step in steps)try {step()}catch(_:Exception) { /* Finish the other old-screen steps. */ } }
}

/** Data comes from the SDK export, never a second, hand-maintained set of keyboards. */
class SurfaceKeyboard(data: JSONObject) {
  data class Key(val kind: String, val text: String = "", val alt: List<String> = emptyList(), val width: Float = 1f) {
    val id get() = "$kind:$text"
  }
  data class Board(val rows: List<List<Key>>, val direction: String, val pages: List<String>)
  data class PlacedKey(val key: Key, val rect: GameSurfaceModel.Box)
  /**
   * Painted alternate keys, anchored above the source key and clamped to the screen. They may lie
   * over the LCD and the tray above the keyboard, as a phone keyboard's accents lie over what is
   * above it, but never over a control in `avoid` (the two round keys beside the LCD): those must
   * stay reachable while the chooser is open. The chooser slides sideways past them, in more and
   * shorter rows when one long row cannot get past; with no clear place at all it stays centred.
   * Matches accentKeys in the SDK's src/keyboard-input.mjs.
   */
  fun alternates(key: Key, rect: GameSurfaceModel.Box, bounds: GameSurfaceModel.Box, minimum: Float = 44f, avoid: List<GameSurfaceModel.Box> = emptyList()): List<PlacedKey> {
    val choices=key.alt.distinct().filter{it.isNotEmpty()&&it!=key.text}
    if(choices.isEmpty())return emptyList()
    val gap=6f;val margin=8f;val size=min(min(max(minimum,rect.w),64f),bounds.w-margin*2)
    val widest=max(1,min(choices.size,((bounds.w-margin*2+gap)/(size+gap)).toInt()))
    class Spot(val columns:Int,val x:Float,val y:Float,val clear:Boolean)
    fun place(columns:Int):Spot {
      val rows=ceil(choices.size.toFloat()/columns).toInt();val width=columns*(size+gap)-gap;val height=rows*(size+gap)-gap
      val left=bounds.x+margin;val right=bounds.x+bounds.w-margin-width
      val x=max(left,min(right,rect.cx-width/2))
      val y=max(bounds.y+margin,min(bounds.y+bounds.h-margin-height,rect.y-2*gap-height))
      fun blocked(at:Float)=avoid.any{at<it.x+it.w+gap&&at+width>it.x-gap&&y<it.y+it.h+gap&&y+height>it.y-gap}
      if(!blocked(x))return Spot(columns,x,y,true)
      val sides=avoid.flatMap{listOf(it.x-gap-width,it.x+it.w+gap)}.filter{it>=left&&it<=right&&!blocked(it)}
      return if(sides.isEmpty())Spot(columns,x,y,false) else Spot(columns,sides.reduce{best,at->if(abs(at-x)<abs(best-x))at else best},y,true)
    }
    var spot=place(widest);var columns=widest-1
    while(!spot.clear&&columns>=1) {val next=place(columns);if(next.clear)spot=next;columns--}
    return choices.mapIndexed{i,text->PlacedKey(Key("char",text),GameSurfaceModel.Box(spot.x+(i%spot.columns)*(size+gap),spot.y+(i/spot.columns)*(size+gap),size,size))}
  }
  private val layouts = data.objects("layouts").associateBy { it.getString("id").lowercase(Locale.ROOT) }
  val ids get() = layouts.values.map { it.getString("id") }
  init { require(data.optInt("version") == 1) }

  fun preferredLayout(preferred: List<String>): String {
    for (tag in preferred) {
      val id = layoutFor(tag)
      if (id != "en" || tag.substringBefore('-').substringBefore('_').equals("en",true)) return id
    }
    return "en"
  }
  fun layoutFor(language: String?): String {
    val tag = language?.trim()?.replace('_', '-')?.lowercase(Locale.ROOT) ?: return "en"
    layouts[tag]?.let { return it.getString("id") }
    val parts = tag.split('-'); var base = parts[0]
    if (!Regex("[a-z]{2,3}").matches(base) || parts.drop(1).any { !Regex("[a-z0-9]{1,8}").matches(it) }) return "en"
    val core = parts.drop(1).takeWhile { it.length != 1 }
    val script = core.firstOrNull { Regex("[a-z]{4}").matches(it) }
    base = mapOf("nb" to "no", "nn" to "no", "fil" to "tl", "iw" to "he", "in" to "id", "sh" to "sr", "mo" to "ro", "yue" to "zh")[base] ?: base
    val region = core.firstOrNull { it.length == 2 }
    if (region != null) layouts["$base-$region"]?.let { regional ->
      if (script == null || regional.optString("script").equals(script,true)) return regional.getString("id")
    }
    if (script != null) {
      layouts["$base-$script"]?.let { return it.getString("id") }
      if (base == "sr") return if (script == "cyrl") "sr" else "en"
      if (base == "zh" && script in listOf("hans", "hant", "hani", "latn")) return "zh"
      if (base == "ja" && script in listOf("jpan", "hira", "kana")) return "ja"
      if (base == "ko" && script in listOf("hang", "kore")) return "ko"
      return layouts[base]?.takeIf { it.optString("script").lowercase(Locale.ROOT) == script }?.getString("id") ?: "en"
    }
    if (base == "uz") return "uz-Latn"
    if (parts[0] == "sh") return "sr-Latn"
    return layouts[base]?.getString("id") ?: "en"
  }
  fun languages(node: JSONObject, language: String) = listOfNotNull(node.optString("language", "auto").takeIf { it != "auto" }?.let { layoutFor(it) }, layoutFor(language), "en").distinct()
  private fun unpack(a: JSONArray): List<List<Key>> = (0 until a.length()).map { ri -> val row = a.getJSONArray(ri)
    (0 until row.length()).map { ci -> row.optJSONObject(ci)?.let { k -> Key("char", k.getString("t"), k.optJSONArray("a")?.let { al -> (0 until al.length()).map { al.getString(it) } } ?: emptyList()) } ?: Key("gap") }
  }
  /** Matches boardRows in web/surface.mjs, including its deliberately preserved kana gaps. */
  fun boardRows(node: JSONObject, layoutId: String, shift: Boolean, page: String, language: String): Board {
    val layout = layouts[layoutFor(layoutId).lowercase(Locale.ROOT)]!!
    val direction = layout.optString("direction", "ltr")
    if (node.optString("charset") == "digits") {
      val rows = unpack(layout.getJSONArray("digits")).map { it.toMutableList() }
      rows[3][0] = Key("delete"); rows[3][2] = Key("enter")
      return Board(rows, direction, listOf("letters"))
    }
    val symbols = page == "symbols"
    val pagesObject = layout.getJSONObject("pages")
    val pageData = pagesObject.optJSONObject("${if (symbols) "text" else "letters"}/$page") ?: pagesObject.getJSONObject("letters/letters")
    val raw = unpack(pageData.getJSONArray(if (shift) "upper" else "lower"))
    val table = raw.filter { it.size == 5 && it.any { k -> k.kind == "char" } }
    val kana = table.size >= 6
    val rows = if (kana) (0..4).map { i -> table.map { it[i] }.toMutableList() }.toMutableList()
      else raw.map { r -> r.filter { it.kind == "char" }.toMutableList() }.filter { it.isNotEmpty() }.toMutableList()
    val text = node.optString("charset") == "text"
    if (!kana) {
      if (!symbols && text) rows.last().add(0, Key("shift", width = 1.5f))
      rows.last().add(Key("delete", width = 1.5f))
    }
    val pages = pageData.getJSONArray("pages").let { a -> (0 until a.length()).map { a.getString(it) } }
    val bottom = mutableListOf<Key>()
    if (text || pages.size > 1) bottom.add(Key("page", width = 1.5f))
    if (languages(node, language).size > 1) bottom.add(Key("language", width = 1.2f))
    if (text) bottom.addAll(listOf(Key("char", ","), Key("space", width = 4.5f), Key("char", ".")))
    if (kana) bottom.add(Key("delete", width = 1.5f))
    bottom.add(Key("enter", width = if (text) 2.2f else 4f)); rows.add(bottom)
    return Board(rows, direction, pages)
  }
  fun boardKeys(board: Board, r: GameSurfaceModel.Box, minimum: Float = 0f): List<PlacedKey> {
    val originalUnits=board.rows.maxOf {row->row.sumOf {it.width.toDouble()}.toFloat()}
    // Preserve the familiar rows whenever they fit. On small phones, carry overflowing
    // keys into the next row rather than reducing their physical size or losing letters.
    val rows=if(minimum>0 && (originalUnits*minimum>r.w || board.rows.size*minimum>r.h)) {
      val capacity=max(1f,floor(r.w/minimum))
      fun pack(keys:List<Key>):List<List<Key>> {
        val packed=mutableListOf<MutableList<Key>>();var used=0f
        for(key in keys) {
          if(packed.isEmpty() || used+key.width>capacity+.001f){packed.add(mutableListOf());used=0f}
          packed.last().add(key);used+=key.width
        }
        return packed
      }
      val keys=board.rows.flatten().filter {it.kind!="gap"};val preferred=pack(keys)
      // Space/Enter may give up their extra width; every key keeps its full touch size.
      if(preferred.size*minimum<=r.h)preferred else pack(keys.map {it.copy(width=1f)})
    } else board.rows
    val units = rows.maxOf { row -> row.sumOf { it.width.toDouble() }.toFloat() }
    val px=min(10f,max(0f,(r.w-units*minimum)/2));val py=min(10f,max(0f,(r.h-rows.size*minimum)/2))
    val gap = min(7f,min(max(0f,(r.w-2*px-units*minimum)/max(1f,units-1)),max(0f,(r.h-2*py-rows.size*minimum)/max(1,rows.size-1))))
    val unit = (r.w - 2*px - gap * (units - 1)) / units
    val kh = min((r.h - 2*py - gap * (rows.size - 1)) / rows.size, max(minimum,min(112f, unit * 1.3f)))
    val top = r.y + (r.h - rows.size * kh - gap * (rows.size - 1)) / 2
    val out = mutableListOf<PlacedKey>()
    rows.forEachIndexed { ri, row ->
      // Wide keys span their internal gaps too; centre the true row width.
      val rowUnits = row.sumOf { it.width.toDouble() }.toFloat(); val rowWidth = rowUnits * unit + gap * (rowUnits - 1)
      var x = r.x + (r.w - rowWidth) / 2
      for (key in if (board.direction == "rtl") row.reversed() else row) {
        val kw = key.width * unit + gap * (key.width - 1)
        out.add(PlacedKey(key, GameSurfaceModel.Box(x, top + ri * (kh + gap), kw, kh))); x += kw + gap
      }
    }
    return out
  }
  fun characters(id: String, charset: String = "letters", page: String = "letters", shift: Boolean = false): List<Key> {
    val l = layouts[layoutFor(id).lowercase(Locale.ROOT)]!!
    val pages = l.getJSONObject("pages")
    val p = pages.optJSONObject("$charset/$page") ?: pages.getJSONObject("$charset/letters")
    return unpack(p.getJSONArray(if (shift) "upper" else "lower")).flatten().filter { it.kind == "char" }
  }

  private data class Indic(val consonants: MutableSet<String> = mutableSetOf(), val vowels: MutableSet<String> = mutableSetOf(), val signs: MutableMap<String, String> = mutableMapOf())
  private val indicSigns: Map<String, Pair<Indic, String>> by lazy {
    val scripts = mutableMapOf<String, Indic>()
    val viramas = setOf(0x94d, 0x9cd, 0xb4d, 0xbcd, 0xc4d, 0xacd, 0xa4d, 0xccd, 0xd4d)
    val nuktas = setOf(0x93c, 0x9bc, 0xb3c, 0xabc, 0xa3c, 0xcbc)
    for (id in listOf("hi", "mr", "ne", "or", "bn", "ta", "te", "gu", "pa", "kn", "ml")) {
      val info = scripts.getOrPut((layouts[id] ?: continue).getString("script")) { Indic() }
      info.consonants.addAll(characters(id).map { it.text })
      for (key in characters(id, page = "symbols")) {
        if (isMark(key.text.codePointAt(0))) info.signs[key.text] = when (key.text.codePointAt(0)) { in viramas -> "virama"; in nuktas -> "nukta"; else -> "mark" }
        else {
          info.vowels.add(key.text)
          key.alt.filter { isMark(it.codePointAt(0)) }.forEach { info.signs[it] = "vowel" }
        }
      }
    }
    buildMap { for (info in scripts.values) for ((sign, kind) in info.signs) put(sign, info to kind) }
  }
  private fun attachIndic(text: String, sign: String, info: Indic, kind: String): String {
    val points = codepoints(text); var index = points.lastIndex
    while (index >= 0 && isMark(points[index].codePointAt(0))) index--
    val base = points.getOrNull(index) ?: return text
    if (base !in info.consonants && !(kind == "mark" && base in info.vowels)) return text
    var tail = points.drop(index + 1)
    if (kind == "vowel" || kind == "virama") {
      tail = tail.filter { info.signs[it] !in listOf("vowel", "virama") }
      val nukta = tail.filter { info.signs[it] == "nukta" }; val other = tail.filter { info.signs[it] != "nukta" }
      if (kind == "virama" && other.isNotEmpty()) return text
      tail = nukta + sign + other
    } else if (kind == "nukta") tail = listOf(sign) + tail.filter { info.signs[it] != "nukta" }
    else { if (tail.any { info.signs[it] == "virama" }) return text; tail = tail.filter { info.signs[it] != "mark" } + sign }
    return points.take(index).joinToString("") + Normalizer.normalize((listOf(base) + tail).joinToString(""), Normalizer.Form.NFC)
  }

  data class Hangul(var initial: String = "", var medial: String = "", var final: String = "")
  data class State(var text: String = "", var shift: Boolean = false, var hangul: Hangul? = null, var recent: String = "") {
    fun deepCopy() = copy(hangul = hangul?.copy())
  }
  fun liveKey(state: State, key: Key): Pair<State,JSONObject?> {
    if(key.kind in listOf("enter","Tab","Escape","ArrowLeft","ArrowRight","ArrowUp","ArrowDown"))return State(recent=displayText(state)) to JSONObject().put("key",if(key.kind=="enter")"Enter" else key.kind)
    val next=applyKey(state,key,256);val a=graphemes(textOf(state));val b=graphemes(textOf(next));var i=0
    while(i<a.size && i<b.size && a[i]==b[i])i++
    val deleted=a.size-i;val added=b.drop(i).joinToString("")
    next.text=graphemes(next.text).takeLast(64).joinToString("")
    if(key.kind=="delete" && textOf(state).isEmpty())next.recent=graphemes(state.recent).dropLast(1).joinToString("")
    val payload=if(key.kind=="delete" && added.isEmpty())JSONObject().put("key","Backspace") else if(deleted>0 || added.isNotEmpty())JSONObject().put("deleteBefore",deleted).put("text",added) else null
    return next to payload
  }
  fun displayText(state: State) = graphemes(state.recent+textOf(state)).takeLast(64).joinToString("")
  fun textOf(state: State) = state.text + hangulText(state.hangul)
  private fun commit(s: State) { s.text = textOf(s); s.hangul = null }
  private fun typeJamo(s: State, letter: String) {
    val h = s.hangul; val vowel = letter in medials
    if (h == null) {
      if (!vowel && letter !in initials) s.text += letter
      else s.hangul = if (vowel) Hangul(medial = letter) else Hangul(initial = letter)
      return
    }
    if (vowel) {
      if (h.final.isNotEmpty()) {
        val pair = splitFinal[h.final] ?: listOf("", h.final); h.final = pair[0]
        commit(s); s.hangul = Hangul(pair[1], letter)
      } else if (h.medial.isEmpty()) h.medial = letter
      else if (medialPairs.containsKey(h.medial + letter)) h.medial = medialPairs.getValue(h.medial + letter)
      else { commit(s); s.hangul = Hangul(medial = letter) }
    } else if (h.initial.isNotEmpty() && h.medial.isNotEmpty() && h.final.isEmpty() && letter in finals) h.final = letter
    else if (h.final.isNotEmpty() && finalPairs.containsKey(h.final + letter)) h.final = finalPairs.getValue(h.final + letter)
    else { commit(s); if (letter in initials) s.hangul = Hangul(initial = letter) else s.text += letter }
  }
  private fun erase(s: State) {
    val h = s.hangul
    if (h != null && h.final.isNotEmpty()) h.final = splitFinal[h.final]?.first() ?: ""
    else if (h != null && h.medial.isNotEmpty()) { h.medial = splitMedial[h.medial]?.first() ?: ""; if (h.initial.isEmpty() && h.medial.isEmpty()) s.hangul = null }
    else if (h != null) s.hangul = null
    else s.text = graphemes(s.text).dropLast(1).joinToString("")
  }
  private val kanaGroups: List<List<String>> by lazy {
    // Exported alternates are the ordered cycles used by modifyKana, in both scripts.
    listOf("letters", "symbols").flatMap { characters("ja", page = it) }.filter { it.alt.isNotEmpty() && it.text != "\u309b" }.map { listOf(it.text) + it.alt }.distinct()
  }
  private fun modifyKana(text: String, modifier: String): String {
    val parts = graphemes(text).toMutableList(); val last = parts.lastOrNull()?.let { Normalizer.normalize(it, Normalizer.Form.NFC) } ?: return text
    val group = kanaGroups.firstOrNull { last in it } ?: return text
    val replacement = if (modifier == "\u309c") {
      if (group[0].codePointAt(0) !in setOf(0x306f,0x3072,0x3075,0x3078,0x307b,0x30cf,0x30d2,0x30d5,0x30d8,0x30db)) return text
      if (last == group[2]) group[0] else group[2]
    } else group[(group.indexOf(last) + 1) % group.size]
    parts[parts.lastIndex] = replacement; return parts.joinToString("")
  }
  private fun append(s: State, text: String) {
    jamo(text)?.let { typeJamo(s, it); return }
    commit(s)
    if (text == "\u309b" || text == "\u309c") s.text = modifyKana(s.text, text)
    else if (indicSigns.containsKey(text)) { val (info, kind) = indicSigns.getValue(text); s.text = attachIndic(s.text, text, info, kind) }
    else if (isMark(text.codePointAt(0))) {
      val last = codepoints(s.text).dropLastWhile { isMark(it.codePointAt(0)) }.lastOrNull()?.codePointAt(0)
      if (last != null && Character.isLetter(last) && (Character.UnicodeScript.of(text.codePointAt(0)) != Character.UnicodeScript.THAI || Character.UnicodeScript.of(last) == Character.UnicodeScript.THAI)) s.text += text
    } else s.text += text
  }
  fun applyKey(state: State, key: Key?, maxLength: Int = 48): State {
    val next = state.deepCopy(); if (key == null) return next
    when (key.kind) {
      "shift" -> { next.shift = !next.shift; return next }
      "delete" -> { erase(next); return next }
      "enter", "page", "language" -> { commit(next); next.shift = false; return next }
    }
    var text = when (key.kind) { "space" -> " "; "char" -> key.text; else -> "" }
    if (text.isEmpty() || !wellFormed(text)) return next
    val letter = text.codePoints().anyMatch { Character.isLetter(it) }
    if (next.shift && letter) text = koreanShift[text] ?: upper(text, "\u0130" in key.alt)
    append(next, text)
    val length = graphemes(textOf(next)).size
    if (length > max(0, maxLength) && length > graphemes(textOf(state)).size) return state.deepCopy()
    if (letter && textOf(next) != textOf(state)) next.shift = false
    return next
  }

  companion object {
    /** What a letter key prints on a game's keyboard: the painter draws key words in English
     *  capitals, so a layout's letters arrive in that layout's capitals first. The Turkish layout's
     *  i and ı then print İ and I, never two I keys; the English layout's i prints I on a Turkish
     *  phone too. Screen readers keep the key's own letter. */
    fun printedLetters(text: String, layout: String?): String = text.uppercase(Locale.forLanguageTag(layout ?: "en"))
    /** The big Enter key's word. On a keyboard that types on a computer ("input") it is the phone's own
     *  word, in the player's language as on iOS; a game's keyboard shows the game's own submit label. */
    fun enterLabel(part: JSONObject): String = if (part.has("input")) tr("ENTER") else part.getJSONObject("submit").optString("label")
    /** How much of the text before the cursor, [old], a key press leaves as it was at the start of
     *  [new], never cutting a character in two: an editor replaces only the rest, so the marks on
     *  what was already written (a name's or the report's English letter forms) stay. */
    fun keptPrefix(old: String, new: String): Int {
      val max = minOf(old.length, new.length)
      var n = 0
      while (n < max && old[n] == new[n]) n++
      if (n in 1 until old.length && Character.isHighSurrogate(old[n - 1])) n--
      return n
    }
    private fun codepoints(text: String) = text.codePoints().toArray().map { String(Character.toChars(it)) }
    private fun isMark(cp: Int) = Character.getType(cp) in listOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt())
    private val clusters = Pattern.compile("\\X")
    private val viramas = setOf(0x94d,0x9cd,0xbcd,0xc4d,0xacd,0xa4d,0xccd,0xd4d)
    /** ICU/Java extended graphemes, with the modern Indic-conjunct rule on older runtimes too. */
    fun graphemes(text: String): List<String> {
      val m = clusters.matcher(text); val out = mutableListOf<String>()
      while (m.find()) {
        val part = m.group(); val prev = out.lastOrNull()
        val tail = prev?.codePoints()?.toArray()?.toList()?.dropLastWhile { it == 0x200d || it == 0x200c }
        val linked = tail?.lastOrNull() in viramas && part.isNotEmpty() && Character.isLetter(part.codePointAt(0)) && Character.UnicodeScript.of(tail!!.last()) == Character.UnicodeScript.of(part.codePointAt(0))
        if (linked) out[out.lastIndex] += part else out.add(part)
      }
      return out
    }
    private fun wellFormed(s: String): Boolean {
      var i = 0
      while (i < s.length) { val c = s[i++]; if (Character.isHighSurrogate(c)) { if (i >= s.length || !Character.isLowSurrogate(s[i++])) return false } else if (Character.isLowSurrogate(c)) return false }
      return true
    }
    private fun upper(s: String, turkic: Boolean): String {
      if (s == "\u00df") return "\u1e9e"
      val mapped = s.uppercase(if (turkic) Locale.forLanguageTag("tr") else Locale.ENGLISH)
      return if (graphemes(mapped).size == 1) mapped else s
    }
    private val initials = codepoints("\u3131\u3132\u3134\u3137\u3138\u3139\u3141\u3142\u3143\u3145\u3146\u3147\u3148\u3149\u314a\u314b\u314c\u314d\u314e")
    private val medials = (0x314f..0x3163).map { it.toChar().toString() }
    private val finals = listOf("") + codepoints("\u3131\u3132\u3133\u3134\u3135\u3136\u3137\u3139\u313a\u313b\u313c\u313d\u313e\u313f\u3140\u3141\u3142\u3144\u3145\u3146\u3147\u3148\u314a\u314b\u314c\u314d\u314e")
    private fun pairs(triples: List<List<Int>>) = triples.associate { it[0].toChar().toString() + it[1].toChar() to it[2].toChar().toString() }
    private val medialPairs = pairs(listOf(listOf(0x3157,0x314f,0x3158),listOf(0x3157,0x3150,0x3159),listOf(0x3157,0x3163,0x315a),listOf(0x315c,0x3153,0x315d),listOf(0x315c,0x3154,0x315e),listOf(0x315c,0x3163,0x315f),listOf(0x3161,0x3163,0x3162)))
    private val finalPairs = pairs(listOf(listOf(0x3131,0x3145,0x3133),listOf(0x3134,0x3148,0x3135),listOf(0x3134,0x314e,0x3136),listOf(0x3139,0x3131,0x313a),listOf(0x3139,0x3141,0x313b),listOf(0x3139,0x3142,0x313c),listOf(0x3139,0x3145,0x313d),listOf(0x3139,0x314c,0x313e),listOf(0x3139,0x314d,0x313f),listOf(0x3139,0x314e,0x3140),listOf(0x3142,0x3145,0x3144)))
    private val splitMedial = medialPairs.entries.associate { it.value to codepoints(it.key) }
    private val splitFinal = finalPairs.entries.associate { it.value to codepoints(it.key) }
    private val koreanShift = mapOf(0x3142 to 0x3143,0x3148 to 0x3149,0x3137 to 0x3138,0x3131 to 0x3132,0x3145 to 0x3146,0x3150 to 0x3152,0x3154 to 0x3156).mapKeys { it.key.toChar().toString() }.mapValues { it.value.toChar().toString() }
    private fun jamo(text: String): String? {
      if (text.codePointCount(0, text.length) != 1) return null
      val cp = text.codePointAt(0)
      return when (cp) { in 0x1100..0x1112 -> initials[cp - 0x1100]; in 0x1161..0x1175 -> medials[cp - 0x1161]; in 0x11a8..0x11c2 -> finals[cp - 0x11a7]; else -> text.takeIf { it in initials || it in medials || it in finals } }
    }
    private fun hangulText(h: Hangul?): String {
      if (h == null) return ""
      if (h.initial.isNotEmpty() && h.medial.isNotEmpty()) return (0xac00 + (initials.indexOf(h.initial) * 21 + medials.indexOf(h.medial)) * 28 + finals.indexOf(h.final)).toChar().toString()
      return h.initial.ifEmpty { h.medial.ifEmpty { h.final } }
    }
  }
}
