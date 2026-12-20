package controller.plus

import java.net.URLDecoder
import java.util.Locale

/**
 * The computer's QR code as a controller.plus link (QR-LINK-CONTRACT, 12 Nov 2026):
 *
 *     https://controller.plus/j#v=1&local=<host>:<port>&room=…&token=…&tlsPort=…&pin=…&key=…&relay=<room>~<token>[&relayorigin=…]&name=…
 *
 * A phone without the app opens controller.plus's join screen. With the app, Android opens the app
 * (a verified link, [JoinLinkActivity]) and it joins exactly as a scan in the app does. Everything
 * after # stays on the phone; controller.plus never sees the tokens.
 *
 * `local` carries what the older link's origin carried (http://<host>:<port>), and every other field
 * keeps its meaning and spelling. So a /j link becomes that older link ([older]) and goes through the
 * same parsing, trust checks, pairing and fallbacks ([Pairing.parse]): local TLS first, then the
 * relay. It is never trusted more than the older link. The older link (desktops in people's hands,
 * and every computer's own /join page) keeps working unchanged.
 */
internal object JoinLink {
  const val HOST = "controller.plus"
  const val PATH = "/j"

  /** Not a /j link the phone can use: the scanner's and ENTER CODE's "not a Controller+ code" (S2). */
  private const val NOT_A_LINK = "This is not a Controller+ pairing link."

  /**
   * Everything before the query and fragment: https://controller.plus/j exactly. The scheme and host
   * in any case (they are case-insensitive), the default port allowed; the path exactly /j. A user,
   * another host, port or path is not this link.
   */
  private val ADDRESS = Regex("^(?i:https://controller\\.plus)(?::443)?/j$")
  private const val OCTET = "(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])"
  /** Four decimal numbers 0–255 without leading zeros (010 is not 8 or 10 here: it is refused). */
  private val IPV4 = Regex("^$OCTET(\\.$OCTET){3}$")
  /** A DNS label: letters, digits and inner hyphens, at most 63 characters. */
  private val LABEL = Regex("^[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?$")
  private val PORT = Regex("^[1-9][0-9]{0,4}$")

  /** True for a link to https://controller.plus/j, with or without its fields. */
  fun matches(raw: String): Boolean = invitationPath(raw) != null

  private fun invitationPath(raw: String): String? {
    val address = raw.substringBefore('#').substringBefore('?')
    return when {
      ADDRESS.matches(address) || address == "https://www.controller.plus/open/j" -> "/j"
      address == "https://controller.plus/g" || address == "https://www.controller.plus/open/g" -> "/g"
      else -> null
    }
  }

  /** A website handoff always joins the original game or desktop, never the link subdomain. */
  fun invitation(raw: String): String? {
    val path = invitationPath(raw) ?: return null
    if (raw.length >= 4096 || raw.count { it == '#' } != 1) return null
    val fields = raw.substringAfter('#').takeIf { it.isNotEmpty() } ?: return null
    return "https://$HOST$path#$fields"
  }

  /**
   * The older link a /j link stands for: http://<local>/join#<the same fragment>, or null when [raw] is
   * not a /j link (it is then read as it is). Throws for a /j link with no `local`, more than one, or
   * one that is not <host>:<port>, and for a fragment with a second #: those are not pairing links.
   */
  fun older(raw: String): String? {
    if (!ADDRESS.matches(raw.substringBefore('#').substringBefore('?'))) return null
    val fragment = raw.substringAfter('#', "")
    // A desktop writes its fields with URLSearchParams, which escapes #. Browsers and Android's
    // parser disagree on what follows a second one, so a link with one is refused.
    require('#' !in fragment) { NOT_A_LINK }
    val local = values(fragment, "local")
    require(local.size == 1) { NOT_A_LINK }
    val authority = authority(local[0]) ?: throw IllegalArgumentException(NOT_A_LINK)
    return "http://$authority/join#$fragment"
  }

  /** The computer's address a /j link names (its `local` host), for the scanner's "found" line; else null. */
  fun computerHost(raw: String): String? = runCatching { older(raw) }.getOrNull()?.removePrefix("http://")?.substringBefore('/')?.substringBeforeLast(':')

  /**
   * <host>:<port> from a `local` value (already unescaped), host lower-cased; null for anything else.
   * The host is an IPv4 address (what every desktop prints) or a DNS name such as kaans-mac.local;
   * the port 1–65535. No IPv6, brackets, user, path, query, fragment, spaces, escapes or non-ASCII.
   */
  fun authority(value: String): String? {
    if (value.length > 260) return null
    val colon = value.lastIndexOf(':')
    if (colon <= 0) return null
    val host = value.substring(0, colon)
    val port = value.substring(colon + 1)
    if (!PORT.matches(port) || port.toInt() > 65535) return null
    if (!IPV4.matches(host) && !dnsName(host)) return null
    return host.lowercase(Locale.ROOT) + ":" + port
  }

  /**
   * Letters, digits, hyphens and dots in labels of at most 63 characters, 253 in all. A name whose
   * last label is a number (decimal, or 0x hex) must be a whole IPv4 address: 1.2.3, 999.1.1.1 and
   * 0x7f000001 are refused, as URL parsers and Android's resolver read them as other addresses.
   */
  private fun dnsName(host: String): Boolean {
    if (host.isEmpty() || host.length > 253) return false
    val labels = host.split('.')
    if (!labels.all { LABEL.matches(it) }) return false
    val last = labels.last()
    return !last.all { it in '0'..'9' } && !HEX_NUMBER.matches(last)
  }
  private val HEX_NUMBER = Regex("^0[xX][0-9A-Fa-f]*$")

  /**
   * Every value of [key] in a fragment of name=value pairs joined by &, unescaped (+ is a space, as
   * URLSearchParams writes it). Names are compared as written, like Android's own parser does for
   * the other fields. A value with a broken escape is refused.
   */
  private fun values(fragment: String, key: String): List<String> = fragment.split('&')
    .filter { it.substringBefore('=') == key }
    .map { pair ->
      try { URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") } catch (_: IllegalArgumentException) { throw IllegalArgumentException(NOT_A_LINK) }
    }
}
