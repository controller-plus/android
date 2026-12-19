package controller.plus

import org.json.JSONArray
import org.json.JSONObject

/**
 * Who may change the player's own settings from the other end of a connection (see
 * docs/settings-consent.md).
 *
 * A game may ask for a controller shape while it is connected: that request is temporary and
 * ends with the game. Everything else in the settings panel (sound, vibration, motion, finish,
 * labels, sharing) belongs to the player. Only a computer this phone already remembers (the
 * player approved its pairing) or a local grant from the player on this phone may change those
 * rows or read them. A welcome that says "settings: 1", "computer" or "desktop" is the host
 * describing itself and is never taken as the player's consent.
 */
class SettingsConsent {
  /** The peer the player allowed on this phone, or null. A different peer never inherits it. */
  private var grantedPeer: String? = null

  /** The player allowed [peer] here, by a local action outside any game-drawn screen. */
  fun grant(peer: String?) { grantedPeer = peer?.takeIf { it.isNotEmpty() } }

  /** The player left, or connected somewhere new: any local grant ends. */
  fun reset() { grantedPeer = null }

  fun granted(peer: String?) = peer != null && peer.isNotEmpty() && peer == grantedPeer

  /** [rememberedComputer]: the session is talking to a computer the player paired before. */
  fun trusted(rememberedComputer: Boolean, peer: String?) = rememberedComputer || granted(peer)

  companion object {
    /** The menu row that asks the player (MainActivity.askSettingsConsent). */
    const val MENU_KEY = "Allow settings"

    /**
     * What the phone-owned Allow / Not now panel says. It names the host this phone opened
     * ([GameOrigin.target]), never a name the host sent alone; [fallback] is used only without one.
     */
    fun question(origin: GameOrigin?, fallback: String): String =
      tr("Let {0} change this phone's sound, vibration, motion and looks until you disconnect?", origin?.target ?: fallback)

    /** Allow applies only to the peer the panel was opened for, while it still offers settings. */
    fun sameOffer(asked: String?, current: String?, offered: Boolean) = offered && asked != null && asked.isNotEmpty() && asked == current

    /** Rows a game may ask for. They last for that game only and never change saved choices. */
    val GAME_REQUESTS = setOf("mode")

    /** The temporary part of an untrusted [set]: game requests only, as strings. */
    fun gameRequests(set: JSONObject?): JSONObject {
      val out = JSONObject()
      if (set == null) return out
      for (id in GAME_REQUESTS) (set.opt(id) as? String)?.let { out.put(id, it) }
      return out
    }

    /** What the other end may read: everything for a trusted peer, the game requests otherwise. */
    fun reports(rows: JSONArray, trusted: Boolean): JSONArray {
      if (trusted) return rows
      val out = JSONArray()
      for (i in 0 until rows.length()) rows.optJSONObject(i)?.takeIf { it.optString("id") in GAME_REQUESTS }?.let { out.put(it) }
      return out
    }
  }
}
