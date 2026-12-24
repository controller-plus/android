package controller.plus

import org.json.JSONArray
import org.json.JSONObject

/** Older public view packets use the same bounded controller parts as modern surfaces. */
internal object LegacySurface {
  val kinds = setOf("secret-role", "drawing", "keypad", "choices")
  const val SELECT = "legacy-select-dial"
  const val DIGIT = "legacy-digit"
  const val PAGE = "legacy-choice-page"

  private fun node(type: String) = JSONObject().put("type", type)
  private fun group(type: String, vararg children: JSONObject) = node(type).put("gap", 14).put("children", JSONArray(children.toList()))
  private fun lcd(id: String, title: String, text: String, sub: String = "") = node("lcd").put("id", id).put("title", title).put("text", text).put("sub", sub)
  private fun key(id: String, label: String, event: String, payload: JSONObject = JSONObject()) = JSONObject().put("id",id).put("label",label).put("event",event).put("payload",payload)
  private fun keys(values: List<JSONObject>, columns: Int = 0, shape: String = "tile") = node("keys").put("keys",JSONArray(values)).put("shape",shape)
    .apply { if(columns>0)put("columns",columns) }

  /** The sketch game's prompt for the artist: English exactly as before ("Draw: kite"). */
  internal fun drawPrompt(prompt: String) = L10n.surfaceCapitals(tr("Draw: {0}", if (L10n.tag == "en") prompt else L10n.englishCapitals(prompt)))

  fun adapt(v: JSONObject, shared: JSONObject = JSONObject(), selectedDial: Int = 0, choicePage: Int = 0): JSONObject? {
    val kind = v.optString("kind")
    if (kind !in kinds) return null
    val title = v.optString("title", "Controller+")
    val phase = v.optString("phase")
    val display = lcd("message", title, v.optString("text"), v.optString("feedback"))
    val root: JSONObject
    // The app's own words arrive in the language's capitals: the surface paints in English ones.
    if (phase == "end") root = lcd("end", title, L10n.surfaceCapitals(tr("Round finished.")), L10n.surfaceCapitals(tr("See the result on your computer.")))
    else when (kind) {
      "secret-role", "choices" -> {
        val choices = v.objects("choices").take(64)
        val pages = ((choices.size + 2) / 3).coerceAtLeast(1)
        val page = choicePage.coerceIn(0, pages - 1)
        // An event left empty is none: engines write every field of a choice.
        fun named(o: JSONObject) = o.optString("event").takeIf { it.isNotEmpty() }
        val usual = named(v) ?: if (kind == "choices") "choice" else "choose"
        if (kind == "choices" && v.optBoolean("submitted")) display.put("sub", v.optString("status"))
        val controls = choices.drop(page * 3).take(3).map { c ->
          key("choice-${c.optString("id")}", c.optString("label"), named(c) ?: usual,
            JSONObject().put("target",c.optString("id"))).put("disabled",v.optBoolean("submitted"))
        }
        val navigation = mutableListOf<JSONObject>()
        if (pages > 1) {
          navigation.add(key("previous", tr("BACK"), PAGE, JSONObject().put("page",page-1)).put("disabled",page==0))
          navigation.add(key("next", tr("NEXT"), PAGE, JSONObject().put("page",page+1)).put("disabled",page==pages-1))
          display.put("pages",JSONObject().put("index",page).put("count",pages))
        }
        val readouts = if (kind == "secret-role") group("column",
          lcd("role",title,listOf(v.optString("role"),v.optString("clue")).filter { it.isNotEmpty() }.joinToString("\n"))
            .put("secret",true).put("cover",L10n.upper(tr("Hold to view"))), display) else display
        val choiceKeys = keys(controls,2).put("fillWidth",true).put("weight",2)
        root = when {
          controls.isEmpty() -> readouts
          navigation.isEmpty() -> group("column",readouts.put("weight",1.2),choiceKeys)
          else -> group("column",readouts.put("weight",1.2),choiceKeys,keys(navigation,2,"paddle").put("weight",.5))
        }
      }
      "drawing" -> {
        val artist = v.optBoolean("artist")
        val active = phase == "play"
        // The app's "Draw:" in the language's capitals, the game's word in English ones (ÇİZ: KITE).
        display.put("text",if(artist)drawPrompt(v.optString("prompt")) else v.optString("text"))
        val paper = node("canvas").put("id","paper").put("event","stroke").put("clearEvent","clear").put("enabled",artist && active).put("weight",2)
        root = if (artist && active) {
          val palette = listOf("#292d37", "#e7604e", "#eebc42", "#4c9a75", "#417ac5", "#9867b5").mapIndexed { i, color ->
            JSONObject().put("id","ink-$i").put("color",color).put("tool","color").put("value",color).put("toggle","ink").put("selected",i==0)
          } + JSONObject().put("id","clear").put("icon","clear").put("label",tr("CLEAR")).put("tool","clear")
          group("column",display.put("size",92),group("row",
            keys(palette.take(6),2,"round").put("size",118),paper,
            keys(palette.drop(6),1,"round").put("size",108)))
        } else if(active && !v.optBoolean("submitted")) {
          display.put("entry",true)
          group("column",group("row",display,paper).put("weight",1.2),
            node("keyboard").put("id","guess").put("charset","text").put("maxLength",48)
              .put("submit",JSONObject().put("event","guess").put("label",tr("GUESS"))).put("weight",2))
        } else group("column",display,paper)
      }
      else -> {
        val fragment = v.optJSONObject("fragment")
        val clues = fragment?.optJSONArray("order")?.let { a -> (0 until a.length()).joinToString("\n") { "${it+1}. ${a.optString(it)}" } }
          ?: fragment?.objects("pairs")?.joinToString("\n") { "${it.optString("glyph")} = ${it.optInt("digit")}" }.orEmpty()
        if(clues.isNotEmpty())display.put("text",listOf(v.optString("text"),clues).filter { it.isNotEmpty() }.joinToString("\n"))
        if(phase=="sync") root=group("column",display,keys(listOf(JSONObject().put("id","pulse").put("label",tr("HOLD")).put("button",0)),1,"paddle"))
        else {
          val values = shared.optJSONArray("dials")
          val dials = keys((0..3).map { i -> key("dial-$i",(values?.optInt(i)?:0).toString(),SELECT,JSONObject().put("index",i)).put("selected",i==selectedDial) },2,"square")
          val digits = keys((1..9).plus(0).map { n -> key("digit-$n",n.toString(),DIGIT,JSONObject().put("value",n)) },3,"square")
          val submit = keys(listOf(key("open",tr("OPEN"),"submit").put("color","#eebc42")),1,"paddle")
          root=group("column",display,group("row",dials,digits.put("weight",1.4),submit.put("weight",.65)).put("weight",2))
        }
      }
    }
    // Preserve text/tools on routine updates, but cancel actions across a round, phase or secret change.
    val identity = listOf(kind,v.optString("id",title),phase,v.optString("round"),v.optBoolean("artist"),v.optString("role"),v.optString("clue")).joinToString("/").hashCode()
    return JSONObject(v.toString()).put("kind","surface").put("surface",JSONObject().put("v",1).put("id","legacy-$identity").put("root",root))
  }
}
