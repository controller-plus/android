package controller.plus

import org.json.JSONObject

/** Validate the whole packet before mutating existing nodes. Layout and input state never change. */
internal object SurfacePatch {
  private val reserved = setOf("__proto__", "prototype", "constructor")
  private val fields = mapOf("parts" to setOf("title", "text", "sub", "meter", "flash"),
    "keys" to setOf("label", "badge", "badgeTone", "selected", "disabled", "color"))
  private val limits = mapOf("title" to 80, "text" to 512, "sub" to 256, "label" to 96, "badge" to 12)
  private data class Change(val target: JSONObject, val field: String, val value: Any?)
  private fun keys(o: JSONObject) = o.keys().asSequence().toList()
  private fun number(v: Any?, lo: Double, hi: Double) = v is Number && v.toDouble().isFinite() && v.toDouble() in lo..hi
  private fun string(v: Any?, max: Int) = v is String && v.length <= max
  private fun valid(field: String, value: Any): Boolean {
    if (value === JSONObject.NULL) return true
    if (field in limits) return string(value, limits.getValue(field))
    return when (field) {
      "selected", "disabled" -> value is Boolean
      "badgeTone" -> value in setOf("normal", "alert", "good")
      "color" -> GameSurfaceModel.color(value) != null
      "meter" -> value is JSONObject && keys(value).all { it in setOf("label", "value", "max") } &&
        (!value.has("label") || string(value.opt("label"), 24)) &&
        (!value.has("value") || number(value.opt("value"), 0.0, 1e9)) &&
        (!value.has("max") || number(value.opt("max"), 1.0, 1e9))
      "flash" -> value is JSONObject && keys(value).all { it in setOf("text", "tone", "id") } &&
        (!value.has("text") || string(value.opt("text"), 120)) &&
        (!value.has("id") || string(value.opt("id"), 40)) &&
        (!value.has("tone") || value.opt("tone") in setOf("normal", "good", "bad", "alert", "dim"))
      else -> false
    }
  }
  fun apply(surface: JSONObject, patch: JSONObject): Boolean {
    if (patch.opt("surface") !is String || patch.optString("surface").length !in 1..60 ||
      patch.optString("surface") in reserved ||
      patch.optString("surface") != surface.optString("id") || patch.toString().toByteArray().size > 14000 ||
      keys(patch).any { it !in setOf("surface", "parts", "keys") }) return false
    val parts = mutableMapOf<String, MutableList<JSONObject>>(); val keyTargets = mutableMapOf<String, MutableList<JSONObject>>()
    fun walk(n: JSONObject) {
      if (n.optString("type") == "lcd" && n.has("id")) parts.getOrPut(n.optString("id")) { mutableListOf() }.add(n)
      n.objects("keys").forEach { k -> keyTargets.getOrPut(k.optString("id")) { mutableListOf() }.add(k) }
      n.objects("children").forEach(::walk)
    }
    walk(surface.optJSONObject("root") ?: return false)
    val changes = mutableListOf<Change>(); var count = 0
    for ((group, allowed) in fields) {
      if (!patch.has(group)) continue
      val targets = patch.optJSONObject(group) ?: return false
      for (id in keys(targets)) {
        if (++count > 160 || id.length !in 1..40 || id in reserved) return false
        val target = (if (group == "parts") parts else keyTargets)[id]?.singleOrNull() ?: return false
        val update = targets.optJSONObject(id) ?: return false
        for (field in keys(update)) {
          val value = update.opt(field) ?: return false
          if (field !in allowed || !valid(field, value)) return false
          val normalized = if (value is JSONObject) {
            GameSurfaceModel.normalizeSurface(JSONObject().put("v", 1).put("root", JSONObject().put("type", "lcd").put(field, value)))
              ?.optJSONObject("root")?.opt(field) ?: return false
          } else value
          changes.add(Change(target, field, normalized))
        }
      }
    }
    // The host bounds the raw merged view. Normalization adds defaults, so measuring the
    // display tree here could wrongly reject a valid dense view near the wire byte budget.
    changes.forEach { if (it.value === JSONObject.NULL) it.target.remove(it.field) else it.target.put(it.field, it.value) }
    return true
  }
}
