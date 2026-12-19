package controller.plus

import org.json.JSONObject

/**
 * Apply the same rules to new events and queues saved by older releases: attribution keeps
 * campaign labels only, and a health record (perf_*) keeps only the contract's fields, each in
 * its range or enum. Anything else in a health record (text, a URL, a code, a stack) is dropped;
 * a record without its required fields is dropped whole.
 */
object AnalyticsEvent {
  private val campaignFields = setOf("source", "medium", "campaign", "content", "term")

  private sealed class Rule {
    class Count(val min: Long, val max: Long) : Rule()
    class OneOf(val values: Set<String>) : Rule()
    class Pattern(val regex: Regex) : Rule()
  }

  private val million = Rule.Count(0, 1_000_000)
  private val common = mapOf(
    "build" to Rule.Pattern(Regex("^[0-9]{1,18}$")),
    "env" to Rule.OneOf(setOf("appstore", "play", "testflight", "debug", "simulator", "emulator", "sideload", "test", "production", "unknown")),
    "os" to Rule.OneOf(setOf("ios", "android", "windows", "mac", "linux", "browser")),
    "osMajor" to Rule.Count(1, 100),
    "device" to Rule.OneOf(setOf("phone", "tablet", "computer", "other")),
    "lang" to Rule.Pattern(Regex("^[a-z]{2,3}(-[A-Z][a-z]{3})?(-([A-Z]{2}|[0-9]{3}))?$")),
    "screen" to Rule.OneOf(PerfScreen.ALL),
    "rid" to Rule.Pattern(Regex("^[A-Za-z0-9_-]{8,64}$")),
  )
  private val version = Rule.Pattern(Regex("^\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}$"))
  private val perf = mapOf(
    "perf_launch" to mapOf("ms" to Rule.Count(1, 180_000)),
    "perf_frames" to mapOf(
      "frames" to Rule.Count(1, 1_000_000), "late" to million, "slow" to million, "frozen" to million, "missed" to million,
      "stalls" to million, "maxMs" to million, "elapsedMs" to million, "dropped" to million,
    ),
    "perf_exit" to mapOf(
      "cause" to Rule.OneOf(setOf("crash", "native", "hang", "anr", "memory", "cpu", "disk", "js_error", "promise", "uncaught")),
      "count" to Rule.Count(1, 1000), "durationMs" to Rule.Count(0, 3_600_000), "affectedBuild" to Rule.Pattern(Regex("^[0-9]{1,18}$")),
      "affectedVersion" to version, "signal" to Rule.Count(0, 255),
    ),
    "perf_link" to mapOf(
      "route" to Rule.OneOf(setOf("local", "direct", "relay", "pro", "game", "bluetooth", "unknown")),
      "samples" to Rule.Count(1, 1_000_000), "totalMs" to Rule.Count(0, 1_000_000_000), "maxMs" to Rule.Count(0, 1_000_000_000),
      "slow" to million, "reconnects" to million,
    ),
    "perf_visit" to mapOf("activeMs" to Rule.Count(1, 3_600_000), "reason" to Rule.OneOf(setOf("background", "close", "interval"))),
  )
  private val required = mapOf(
    "perf_launch" to setOf("ms"), "perf_frames" to setOf("frames"), "perf_exit" to setOf("cause", "rid"),
    "perf_link" to setOf("route", "samples"), "perf_visit" to setOf("activeMs", "reason"),
  )
  /** Opens carry the common fields too; their other props are left as they are. */
  private val opens = setOf("first_open", "app_open")

  /** The fields a health record of this [name] may carry (its own and the common ones). */
  fun perfFields(name: String): Set<String>? = perf[name]?.let { it.keys + common.keys }

  fun clean(event: JSONObject): JSONObject? {
    val name = event.optString("n")
    if (name == "attribution") return attribution(event)
    if (name.startsWith("perf_")) return health(event, name)
    if (name in opens) return opens(event)
    return event
  }

  private fun attribution(event: JSONObject): JSONObject? {
    val old = event.optJSONObject("p") ?: return null
    val props = JSONObject()
    for (key in campaignFields) {
      val value = old.opt(key) as? String ?: continue
      if (value.isNotEmpty()) props.put(key, Plain.text(value, "", 256))
    }
    if (props.length() == 0) return null
    return JSONObject(event.toString()).put("p", props)
  }

  private fun health(event: JSONObject, name: String): JSONObject? {
    val rules = perf[name] ?: return null
    val old = event.optJSONObject("p") ?: return null
    val props = JSONObject()
    for (key in old.keys()) {
      val rule = rules[key] ?: common[key] ?: continue
      valid(rule, old.opt(key))?.let { props.put(key, it) }
    }
    if (!required.getValue(name).all { props.has(it) }) return null
    if (name == "perf_exit" && !props.has("count")) props.put("count", 1)
    if (name == "perf_frames") {
      val frames = props.getLong("frames")
      for (key in listOf("late", "slow", "frozen")) if (props.optLong(key, 0) > frames) return null
    }
    if (name == "perf_link" && props.optLong("slow", 0) > props.getLong("samples")) return null
    return JSONObject().put("n", name).put("t", event.opt("t") ?: 0).put("p", props)
  }

  private fun opens(event: JSONObject): JSONObject {
    val old = event.optJSONObject("p") ?: return event
    var changed = false
    val props = JSONObject()
    for (key in old.keys()) {
      val rule = common[key]
      val value = if (rule == null) old.opt(key) else valid(rule, old.opt(key))
      if (value == null) changed = true else props.put(key, value)
    }
    return if (changed) JSONObject(event.toString()).put("p", props) else event
  }

  private fun valid(rule: Rule, value: Any?): Any? = when (rule) {
    is Rule.Count -> whole(value)?.takeIf { it in rule.min..rule.max }
    is Rule.OneOf -> (value as? String)?.takeIf { it in rule.values }
    is Rule.Pattern -> (value as? String)?.takeIf { rule.regex.matches(it) }
  }

  private fun whole(value: Any?): Long? = when (value) {
    is Int -> value.toLong()
    is Long -> value
    is Number -> value.toDouble().takeIf { it.isFinite() && it == Math.floor(it) && Math.abs(it) < 1e15 }?.toLong()
    else -> null
  }
}
