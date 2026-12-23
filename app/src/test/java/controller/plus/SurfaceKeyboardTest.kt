package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SurfaceKeyboardTest {
  private val keyboard = SurfaceKeyboard(JSONObject(File("src/main/assets/surfaces/keyboards.json").readText()))
  /** Test characters, including ill-formed UTF-16 and joiners, are built at runtime. */
  private fun decode(v: Any?): Any? = when(v) {
    is JSONObject -> if(v.has("codepoints")) StringBuilder().apply {val a=v.getJSONArray("codepoints");for(i in 0 until a.length())appendCodePoint(a.getInt(i))}.toString()
      else JSONObject().also { out ->v.keys().forEach {out.put(it,decode(v.opt(it)))} }
    is JSONArray -> JSONArray().also {out->for(i in 0 until v.length())out.put(decode(v.opt(i)))}
    else -> v
  }
  private fun state(s:JSONObject?): SurfaceKeyboard.State {
    val c=s?.optJSONObject("composing");val h=c?.optJSONObject("hangul")
    return SurfaceKeyboard.State(s?.optString("text")?:"",c?.optBoolean("shift")?:false,h?.let{SurfaceKeyboard.Hangul(it.optString("initial"),it.optString("medial"),it.optString("final"))})
  }
  @Test fun orderedLanguagesAndRegionalOverrides() {
    assertEquals("de-CH", keyboard.preferredLayout(listOf("xx", "de-CH-u-ca-iso8601", "en")))
    assertEquals("fr-CA", keyboard.preferredLayout(listOf("fr-Arab-CA", "fr-Latn-CA")))
    assertEquals("en", keyboard.preferredLayout(listOf("en-GB","tr")))
    assertEquals("zh", keyboard.preferredLayout(listOf("yue-HK")))
    assertEquals("de", keyboard.layoutFor("de-x-CH"))
    assertEquals("ro", keyboard.layoutFor("mo-MD"))
  }
  @Test fun sdkEditingCases() {
    val encoded=JSONArray(javaClass.getResource("/keyboard-editing.json")!!.readText())
    val cases=decode(encoded) as JSONArray
    assertTrue(cases.length()>200)
    for(i in 0 until cases.length()) {
      val c=cases.getJSONObject(i);val s=state(c.optJSONObject("state"));val k=c.optJSONObject("key")
      val key=k?.let {SurfaceKeyboard.Key(it.optString("kind"),it.optString("text"),it.optJSONArray("alt")?.let{a->(0 until a.length()).map{a.getString(it)}}?:emptyList())}
      val before=s.deepCopy();val next=keyboard.applyKey(s,key,c.optInt("maxLength",48));val expected=state(c.optJSONObject("output"))
      assertEquals("case $i: ${k}",keyboard.textOf(expected),keyboard.textOf(next))
      assertEquals("shift case $i",expected.shift,next.shift)
      assertEquals("composition case $i",expected.hangul,next.hangul)
      assertEquals("immutable case $i",before,s)
    }
  }
  @Test fun allLayoutsAndBoardPages() {
    assertEquals(90,keyboard.ids.size)
    for(id in keyboard.ids)for(charset in listOf("letters","text","digits"))for(page in listOf("letters","symbols"))for(shift in listOf(false,true)) {
      val n=JSONObject().put("language",id).put("charset",charset)
      val b=keyboard.boardRows(n,id,shift,page,"en")
      assertTrue("$id $charset $page",b.rows.isNotEmpty())
      assertTrue(b.rows.flatten().any{it.kind=="enter"})
      assertTrue(b.rows.flatten().any{it.kind=="delete"})
      b.rows.flatten().filter{it.kind=="char"}.forEach { assertEquals("$id ${it.text}",1,SurfaceKeyboard.graphemes(it.text).size) }
      val keys=keyboard.boardKeys(b,GameSurfaceModel.Box(20f,140f,940f,296f))
      assertTrue(keys.all{it.rect.w>0&&it.rect.h>0})
      // The full range of wide submit/space/delete keys must stay centred inside the tray.
      for (row in keys.groupBy { it.rect.y }.values) {
        val left = row.minOf { it.rect.x }; val right = row.maxOf { it.rect.x + it.rect.w }
        assertTrue("$id $charset $page overhang", left >= 30f - .01f && right <= 950f + .01f)
        assertEquals("$id $charset $page row centre", 490f, (left + right) / 2, .01f)
      }
      assertEquals(if(id in listOf("ar","fa","he","ur"))"rtl" else "ltr",b.direction)
    }
  }
  @Test fun eachLayoutPrintsItsLettersInItsCapitals() {
    // A game's keyboard paints key words in English capitals; letters arrive in their layout's
    // first, so the Turkish layout's i and ı print as İ and I, never as two I keys.
    val i = "i"; val dotless = String(Character.toChars(0x131)); val dotted = String(Character.toChars(0x130))
    assertEquals(dotted, SurfaceKeyboard.printedLetters(i, "tr"))
    assertEquals("I", SurfaceKeyboard.printedLetters(dotless, "tr"))
    assertEquals(dotted, SurfaceKeyboard.printedLetters(i, "az"))
    assertEquals("I", SurfaceKeyboard.printedLetters(i, "en"))
    assertEquals("I", SurfaceKeyboard.printedLetters(i, null))
  }
  @Test fun desktopVariantsAndIndicInput() {
    for (id in listOf("tr-x-f","en-dvorak","en-colemak","fr-CA","af","ca","ne","or"))
      assertEquals(id,keyboard.layoutFor(id))
    for (sample in listOf("କା", "କ୍ଷ", "କି", "ने", "कि")) {
      var typed = SurfaceKeyboard.State()
      for (c in sample) typed = keyboard.applyKey(typed, SurfaceKeyboard.Key("char", c.toString()))
      assertEquals(sample, keyboard.textOf(typed))
    }
    assertEquals("or", keyboard.layoutFor("or-IN"))
    assertEquals("ne", keyboard.layoutFor("ne-NP"))
  }
  @Test fun languageResolution() {
    val cases=mapOf("en-US" to "en","pt-BR" to "pt","tr-TR" to "tr","SR-lATN-rs" to "sr-Latn","sr-Cyrl-BA" to "sr","uz" to "uz-Latn","uz-Cyrl-UZ" to "en","az-Arab" to "en","zh-Hant" to "zh","ja-Hira-JP" to "ja","ko-Kore-KR" to "ko","pa-Guru" to "pa","pa-Arab" to "en","nb-NO" to "no","nn-NO" to "no","fil-PH" to "tl","iw-IL" to "he","in-ID" to "id","sh" to "sr-Latn","en-US-u-nu-arab" to "en","sr-x-latn" to "sr","pt_BR" to "pt"," de-DE " to "de","xx-Latn" to "en","en--US" to "en","" to "en")
    for((tag,id)in cases)assertEquals(tag,id,keyboard.layoutFor(tag))
    assertEquals("en",keyboard.layoutFor(null))
    keyboard.ids.forEach{assertEquals(it,keyboard.layoutFor(it))}
  }
  @Test fun boardPlacementControls() {
    fun board(id:String,charset:String="letters")=keyboard.boardRows(JSONObject().put("charset",charset).put("language",id),id,false,"letters","en")
    assertEquals(listOf(10,9,8,1),board("en").rows.map{it.size})
    assertEquals(listOf("delete","char","enter"),board("en","digits").rows.last().map{it.kind})
    assertEquals(6,board("ja").rows.size)
    assertTrue(board("ja").rows.take(5).flatten().any{it.kind=="gap"})
    assertEquals(listOf("page","language","delete","enter"),board("ja").rows.last().map{it.kind})
    val tr=board("tr").rows.flatten().first{it.text=="i"}
    assertEquals(0x130,tr.text.uppercase(java.util.Locale.forLanguageTag("tr")).codePointAt(0))
  }
}
