package controller.plus

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper

/** The phone's network as games see it: "wifi", "cellular", "ethernet", "other" or "unknown". */
object NetworkKind {
  fun of(connected: Boolean, wifi: Boolean, ethernet: Boolean, cellular: Boolean): String = when {
    !connected -> "unknown"
    wifi -> "wifi"
    ethernet -> "ethernet"
    cellular -> "cellular"
    else -> "other"
  }

  fun of(caps: NetworkCapabilities?): String = if (caps == null) "unknown" else of(
    true, // Local Wi-Fi can carry a direct controller connection without internet access.
    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
  )
}

/**
 * Watches the default network (the one apps use) and reports its kind on the main thread when it
 * changes. Games see it on the player list, and on mobile data the controller shows a quiet mark.
 */
class NetworkWatch(context: Context, private val onChange: (String) -> Unit) {
  private val connectivity = context.getSystemService(ConnectivityManager::class.java)
  private val main = Handler(Looper.getMainLooper())
  var kind = "unknown"; private set
  private var watching = false

  /** A lost network is reported after a moment, so a handover (Wi-Fi to mobile data) is one change. */
  private val lost = Runnable { report(NetworkKind.of(connectivity?.getNetworkCapabilities(connectivity.activeNetwork))) }

  private val callback = object : ConnectivityManager.NetworkCallback() {
    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
      main.removeCallbacks(lost)
      report(NetworkKind.of(caps))
    }

    override fun onLost(network: Network) {
      main.removeCallbacks(lost)
      main.postDelayed(lost, 1500)
    }
  }

  private fun report(next: String) {
    if (next == kind) return
    kind = next
    onChange(next)
  }

  fun start() {
    if (watching) return
    try {
      report(NetworkKind.of(connectivity?.getNetworkCapabilities(connectivity.activeNetwork)))
      connectivity?.registerDefaultNetworkCallback(callback, main)
      watching = true
    } catch (_: RuntimeException) {}
  }

  fun stop() {
    if (!watching) return
    watching = false
    main.removeCallbacks(lost)
    try { connectivity?.unregisterNetworkCallback(callback) } catch (_: RuntimeException) {}
  }
}
