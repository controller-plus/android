package controller.plus

import org.json.JSONArray
import org.json.JSONObject

/** Validate the complete signal before changing either negotiation or native RTC.
 * Limits match the desktop adapter and iOS PeerSignal. No JSON type coercion. */
object PeerSignal {
  private fun epoch(value: Any?) = value is String && value.length in 1..64 && value.all {
    it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '-'
  }
  fun valid(data: JSONObject): Boolean {
    if (data.toString().toByteArray(Charsets.UTF_8).size > 6000 ||
      listOf("description", "candidate", "bye").count { data.has(it) } != 1) return false
    if (data.has("extensions")) {
      val extensions = data.opt("extensions") as? JSONArray ?: return false
      if (extensions.length() > 64 || (0 until extensions.length()).any {
          val value = extensions.opt(it); value !is String || value.isEmpty() || value.length > 64
        }) return false
    }
    if (data.has("peerDrain")) {
      val drain = data.opt("peerDrain") as? JSONObject ?: return false
      if (!epoch(drain.opt("epoch"))) return false
    }
    if (numbered(data) && !epoch(data.optJSONObject("peerDrain")?.opt("epoch"))) return false
    if (data.has("description")) {
      val description = data.opt("description") as? JSONObject ?: return false
      val sdp = description.opt("sdp") as? String ?: return false
      return description.opt("type") in listOf("offer", "answer") && sdp.isNotEmpty()
    }
    if (data.has("candidate")) {
      val candidate = data.opt("candidate") as? JSONObject ?: return false
      val text = candidate.opt("candidate") as? String ?: return false
      if (text.isEmpty() || text.toByteArray(Charsets.UTF_8).size >= 512) return false
      val mid = candidate.opt("sdpMid")
      if (mid != null && mid !== JSONObject.NULL && (mid !is String || mid.length > 256)) return false
      val index = candidate.opt("sdpMLineIndex")
      if (index != null && index !== JSONObject.NULL &&
        (index !is Number || !index.toDouble().isFinite() || index.toDouble() != index.toLong().toDouble() || index.toLong() !in 0..65535)) return false
      return true
    }
    return data.opt("bye") == true
  }
  fun numbered(data: JSONObject): Boolean = data.optJSONArray("extensions")?.let { values ->
    (0 until values.length()).any { values.opt(it) == "peer-drain" }
  } == true
}
