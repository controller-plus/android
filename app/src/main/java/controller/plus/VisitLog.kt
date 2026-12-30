package controller.plus

import android.os.SystemClock
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * How a visit to the app went, for Usage data: which screens were open and for how long, how the
 * phone got into a game or why it did not, and why the game was over. Screens, modes and reasons
 * come from fixed lists. Never a game's name, an address, a typed code or anything a person wrote.
 * Main thread only. Every event and its fields: docs/reference.md, Visits and games.
 */
internal class VisitLog(
  private val send: (String, Map<String, Any>) -> Unit,
  /** Milliseconds that go on while the phone sleeps. */
  private val now: () -> Double,
) {
  /** How a connection began: a scanned code, a typed code, a link, or a computer this phone knows. */
  enum class Way(val id: String) { QR("qr"), CODE("code"), LINK("link"), AGAIN("again") }

  private class Visit(val since: Double, val first: Boolean) {
    val path = ArrayList<String>()
    var joins = 0
    var outside: Pair<String, Double>? = null
  }
  /** From the scan, the typed code or the tap until the controller is up. */
  private class Attempt(val way: Way, val desktop: Boolean, val asks: String?, var since: Double) {
    var code: String? = asks
    var told = false
  }
  private class Play(val desktop: Boolean, var mode: String, var since: Double?, var pressed: Boolean) {
    var played = 0.0
    var dropped = false
    var hostGone = false
    var back = 0
  }
  private var visit: Visit? = null
  private var visits = 0
  private var attempt: Attempt? = null
  private var play: Play? = null
  /** The last connection was to a computer: a game that goes on after the background has no new scan. */
  private var desktop = false
  /** Something was pressed in that game before the app was put away. */
  private var pressedBefore = false
  /** The status code on the screen now. */
  private var shown: String? = null
  /** The mode of the game that ended last, and whether it was a computer. */
  private var last: Pair<String, Boolean>? = null

  // The visit

  /** The app came to the front. [newInstall]: this process is the install's first, and so is its first visit. */
  fun opened(newInstall: Boolean = false) {
    if (visit != null) return
    visit = Visit(now(), newInstall && visits == 0)
    visits++
    attempt?.since = now()
  }
  /** The screen that is open. Called a few times a second; only a change is kept. */
  fun see(screen: String) {
    if (screen !in SCREENS) return
    if (screen in MODES) play?.mode = screen
    val path = visit?.path ?: return
    if (path.lastOrNull() == screen) return
    if (path.size == LONGEST_PATH) path.removeAt(path.size - 1)
    if (path.lastOrNull() != screen) path.add(screen)
  }
  /** A key opens something outside the app. An app that goes to the background now went there. */
  fun leaves(screen: String) { visit?.outside = screen to now() }
  /** The app goes to the background or is being closed. */
  fun closed(screen: String) {
    val v = visit ?: return
    see(screen)
    v.outside?.let { (outside, at) -> if (now() - at < 5_000) see(outside) }
    finish("app")
    giveUp(forGood = false)
    visit = null
    send("visit_end", mapOf("rid" to PerfContext.rid(), "s" to seconds(now() - v.since), "last" to (v.path.lastOrNull() ?: "unknown"),
      "first" to v.first, "joins" to v.joins, "path" to v.path.joinToString(">")))
  }

  // Getting in

  /**
   * A code was read or found, a link opened, or a known computer tapped. [asks]: the phone asks for a
   * "name" or an "age" before it connects, and calls this again with the answer.
   */
  fun trying(way: Way, desktop: Boolean, asks: String? = null) {
    if (attempt?.asks != null) attempt = null
    left()
    this.desktop = desktop
    pressedBefore = false
    attempt = Attempt(way, desktop, asks, now())
  }
  /** The status code on the screen, or null when there is none. */
  fun status(code: String?) {
    shown = code
    if (code != null) attempt?.code = code
  }
  /** The controller is up: the fields of the `join` event. */
  fun joined(route: String): Map<String, Any> {
    visit?.let { it.joins++ }
    val fields = linkedMapOf<String, Any>("route" to route, "kind" to kind(desktop))
    attempt?.let { fields["by"] = it.way.id; fields["ms"] = max(0.0, now() - it.since).roundToLong() }
    attempt = null
    return fields
  }
  /** Tried and never got in, with the last status code on the screen. Told once. */
  private fun giveUp(forGood: Boolean) {
    val a = attempt ?: return
    if (!a.told) send("join_fail", mapOf("rid" to PerfContext.rid(), "by" to a.way.id, "kind" to kind(a.desktop),
      "code" to (a.code ?: "none"), "s" to seconds(now() - a.since)))
    // Back in front, the same attempt may still succeed.
    if (forGood) attempt = null else a.told = true
  }

  // The game

  /** The game or computer answers: a new game, or the same one after a break. */
  fun ready(mode: String) {
    val p = play
    if (p == null) { play = Play(desktop, if (mode in MODES) mode else "gamepad", now(), pressedBefore); return }
    if (p.dropped) { p.dropped = false; p.back++ }
    if (p.since == null && !p.hostGone) p.since = now()
  }
  /** The connection broke and the phone keeps trying. */
  fun dropped() { pause(); play?.dropped = true }
  /** The game or computer left its room, or came back to it. */
  fun host(present: Boolean) {
    val p = play ?: return
    if (!present) { pause(); p.hostGone = true }
    else if (p.hostGone) { p.hostGone = false; p.back++; if (!p.dropped) p.since = now() }
  }
  /** A button, key or stroke went to the game. */
  fun pressed() { play?.pressed = true }
  /** The other side ended it: the game closed, or the computer removed this phone. */
  fun ended() = finish("closed")
  /** The player left, or went on to something else. */
  fun left() { finish("left"); giveUp(forGood = true) }
  /** The answer to "Did it work?" about the game that ended last. Skip says nothing. */
  fun worked(yes: Boolean) {
    val (mode, desktop) = last ?: return
    send("worked", mapOf("rid" to PerfContext.rid(), "mode" to mode, "kind" to kind(desktop), "yes" to yes))
  }

  private fun pause() {
    val p = play ?: return
    p.since?.let { p.played += max(0.0, now() - it); p.since = null }
  }
  /** A game that was already gone was not left by the player, whatever closes it now. */
  private fun finish(why: String) {
    pause()
    val p = play ?: return
    play = null
    last = p.mode to p.desktop
    pressedBefore = p.pressed
    val fields = linkedMapOf<String, Any>("rid" to PerfContext.rid(), "mode" to p.mode, "kind" to kind(p.desktop), "s" to seconds(p.played),
      "why" to (if (p.hostGone) "closed" else if (p.dropped) "lost" else why), "back" to p.back, "input" to p.pressed)
    shown?.let { fields["code"] = it }
    send("play_end", fields)
  }
  private fun kind(desktop: Boolean) = if (desktop) "desktop" else "game"
  private fun seconds(ms: Double) = (max(0.0, ms) / 1000).roundToInt()

  companion object {
    val MODES = setOf("gamepad", "wheel", "flight", "remote", "game", "trackpad", "keyboard", "deck")
    val SCREENS = MODES + setOf("home", "scanner", "code", "name", "menu", "practice", "pro", "guide", "support", "computer", "bluetooth", "desktop", "site", "unknown")
    /** A path keeps its first screens and always ends on the last one. */
    const val LONGEST_PATH = 12
    /** The app's own word for how a link arrived (a link handed over by the phone says so itself). */
    fun way(method: String) = when (method) { "qr" -> Way.QR; "code" -> Way.CODE; else -> Way.LINK }
    val shared by lazy { VisitLog({ name, fields -> Analytics.track(name, fields) }, { SystemClock.elapsedRealtime().toDouble() }) }
  }
}
