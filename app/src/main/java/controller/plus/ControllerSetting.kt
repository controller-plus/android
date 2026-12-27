package controller.plus

import org.json.JSONArray
import org.json.JSONObject

/** One choice shared by the LCD menu and a computer's settings panel. */
class ControllerSetting(
  val id: String,
  val title: String,
  val help: String,
  val options: List<Pair<String, String>>,
  val value: () -> String,
  private val offered: () -> List<Pair<String, String>> = { options },
  private val reportedValue: () -> String = value,
  val custom: String? = null,
  val looks: (() -> List<JSONObject>)? = null,
  private val change: (String) -> Unit,
) {
  fun titleOfValue() = options.firstOrNull { it.first == value() }?.second ?: options.first().second

  fun step(delta: Int) {
    val index = options.indexOfFirst { it.first == value() }.coerceAtLeast(0)
    change(options[Math.floorMod(index + if (delta < 0) -1 else 1, options.size)].first)
  }

  /** Untrusted values never coerce to strings or select a locked finish. Own colours arrive as
   *  their four entries; "designed" (an option) puts the look's own back. */
  fun set(next: Any?) {
    if (next is String && next != "own" && (offered().any { it.first == next } || customRow && next.isNotEmpty() && ControllerLook.valid(id,next)) && (next != value() || id in listOf("look-surprise","look-save"))) change(next)
  }
  private val customRow get() = id=="look-body" && custom=="color" || id=="look-buttons" && custom=="colors4" || id=="look-colours" && custom=="slots"

  /** Local preview includes Pro choices; computer changes still use the offered choices. */
  fun preview(next: String) { if (options.any { it.first == next }) change(next) }

  fun report(): JSONObject? {
    val choices = offered().filter { it.first != "own" }
    val current = reportedValue()
    if (!id.matches(Regex("[a-z][a-z0-9-]{0,31}")) || !printable(title, 32) ||
      choices.size !in 1..96 || choices.any { !printable(it.first, 32) || !printable(it.second, 48) } ||
      choices.none { it.first == current }) return null
    return JSONObject().put("id", id).put("title", title).put("value", current)
      .put("options", JSONArray(choices.map { JSONArray(listOf(it.first, it.second)) }))
       .apply {
        if(printable(help,160))put("help",help)
        if(customRow)put("custom",custom)
        if(id=="finish" && looks!=null)put("looks",JSONArray(looks.invoke()))
      }
  }

  companion object {
    private fun printable(text: String, max: Int) = text.isNotEmpty() && text.length <= max &&
      text.codePoints().allMatch { Character.getType(it) !in setOf(Character.CONTROL.toInt(), Character.FORMAT.toInt(),
        Character.SURROGATE.toInt(), Character.PRIVATE_USE.toInt(), Character.UNASSIGNED.toInt()) }

    fun reports(settings: List<ControllerSetting>) = JSONArray(settings.distinctBy { it.id }.take(32).mapNotNull { it.report() })

    /** Mode and layout can change which rows exist, so resolve each row after those changes. */
    fun apply(set: JSONObject?, settings: () -> List<ControllerSetting>) {
      if (set == null) return
      for (id in listOf("mode", "layout")) if (set.has(id)) settings().firstOrNull { it.id == id }?.set(set.opt(id))
      for (row in settings().take(32)) if (row.id != "mode" && row.id != "layout" && set.has(row.id)) row.set(set.opt(row.id))
    }
  }
}
