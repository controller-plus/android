package controller.plus

/** Event-key timing, independent of Android so the same boundaries can use a fake clock. */
class SurfaceKeyGestures(private val clock: Clock, private val onHold: () -> Unit) {
  interface Clock {
    fun now(): Long
    fun later(delay: Long, action: () -> Unit): Any
    fun cancel(token: Any)
  }
  private data class Tap(val deadline: Long, val send: (String?) -> Unit, var timer: Any? = null)
  private data class Press(val began: Long, val gestures: Set<String>, val send: (String?) -> Unit,
    var first: Tap?, var held: Boolean = false, var timer: Any? = null)
  private val pressed = mutableMapOf<String, Press>()
  private val pending = mutableMapOf<String, Tap>()

  fun down(id: String, gestures: Set<String>, send: (String?) -> Unit) {
    if (id in pressed) return
    val first = pending.remove(id)
    first?.timer?.let(clock::cancel)
    val second = first?.takeIf { clock.now() <= it.deadline }
    if (first != null && second == null) first.send(null)
    val press = Press(clock.now(), gestures, send, second)
    pressed[id] = press
    if ("hold" in gestures) press.timer = clock.later(450) { hold(id, press) }
  }
  private fun hold(id: String, press: Press) {
    if (pressed[id] !== press || press.held) return
    press.held = true
    press.timer?.let(clock::cancel)
    // Flush every tap waiting for its pair before a hold on any key.
    val taps = (pending.values + pressed.values.mapNotNull { it.first }).distinct().sortedBy { it.deadline }
    pending.clear()
    pressed.values.forEach { it.first = null }
    taps.forEach { it.timer?.let(clock::cancel); it.send(null) }
    press.send("hold")
    onHold()
  }
  fun up(id: String, inside: Boolean) {
    val press = pressed[id] ?: return
    if (inside && "hold" in press.gestures && clock.now() - press.began >= 450) hold(id, press)
    pressed.remove(id)
    press.timer?.let(clock::cancel)
    if (press.held) return
    if (!inside) { press.first?.send?.invoke(null); return }
    if (press.first != null) { press.send("double"); return }
    if ("double" !in press.gestures) { press.send(null); return }
    val tap = Tap(clock.now() + 280, press.send)
    pending[id] = tap
    tap.timer = clock.later(280) {
      if (pending.remove(id) === tap) tap.send(null)
    }
  }
  fun cancel(id: String) {
    pressed.remove(id)?.timer?.let(clock::cancel)
    pending.remove(id)?.timer?.let(clock::cancel)
  }
  fun cancel() { (pressed.keys + pending.keys).toSet().forEach(::cancel) }
}
