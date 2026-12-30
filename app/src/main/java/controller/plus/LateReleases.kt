package controller.plus

/**
 * A screen reader and Android's Back press a key for a moment, so it comes up by itself a little later. When the
 * controller lets go of everything or leaves the screen, what still waits here never happens: its game would
 * hear a release after another controller has taken over.
 */
internal class LateReleases(private val timers: PacerTimers = HandlerTimers()) {
  private val waiting = mutableSetOf<Runnable>()

  fun after(ms: Long, letGo: () -> Unit) {
    val run = object : Runnable { override fun run() { waiting.remove(this); letGo() } }
    waiting += run
    timers.post(ms, run)
  }

  fun cancel() { waiting.forEach(timers::cancel); waiting.clear() }
}
