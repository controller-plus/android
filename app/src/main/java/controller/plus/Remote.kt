package controller.plus

import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** How long the desktop's local link may take before the session tries its relay room instead. */
const val FALLBACK_MS = 2500L

/**
 * The desktop QR's relay fallback: relay=<room>~<token>, plus relayorigin when the relay is not
 * controller.plus. A phone that cannot reach the computer's local address joins
 * wss://<relay>/relay/ws with that room and token (the desktop app keeps the room open).
 */
data class RemoteLink(val room: String, val token: String, val origin: String) {
  companion object {
    const val DEFAULT_RELAY = "https://controller.plus"

    /** The fields from a QR, or null when absent or malformed (the local link still works). */
    fun fields(relay: String?, relayOrigin: String?): RemoteLink? {
      if (relay == null) return null
      val parts = relay.split('~')
      if (parts.size != 2) return null
      val (room, token) = parts
      if (!room.matches(Regex("[A-Z0-9]{4,12}")) || !token.matches(Regex("[A-Za-z0-9_-]{20,128}"))) return null
      val origin = if (relayOrigin == null) DEFAULT_RELAY else normalizeOrigin(relayOrigin) ?: return null
      return RemoteLink(room, token, origin)
    }

    /** scheme://host[:port] for an http(s) origin with no path, query or credentials (the default port
     *  left out, as browsers write origins); else null. */
    fun normalizeOrigin(raw: String): String? = try {
      val u = URI(raw.trim())
      val scheme = u.scheme?.lowercase()
      val host = u.host?.lowercase()
      if ((scheme != "https" && scheme != "http") || host.isNullOrEmpty() || u.rawUserInfo != null || u.rawQuery != null || u.rawFragment != null ||
        (u.rawPath ?: "") !in listOf("", "/") || u.port > 65535 || u.port == 0) null
      else scheme + "://" + (if (host.contains(':') && !host.startsWith("[")) "[$host]" else host) +
        if (u.port < 0 || u.port == (if (scheme == "https") 443 else 80)) "" else ":${u.port}"
    } catch (_: Exception) {
      null
    }

    /** controller.plus is the app's own relay; any other must be in the relay directory (RelayDirectory)
     *  or listed at build time in TRUSTED_RELAY_ORIGINS. */
    fun allowed(origin: String, trustedList: String = BuildConfig.TRUSTED_RELAY_ORIGINS, directory: Collection<String> = RelayDirectory.sharedOrigins()): Boolean {
      val o = normalizeOrigin(origin) ?: return false
      if (o == DEFAULT_RELAY || o in directory) return true
      return trustedList.split(',').mapNotNull { normalizeOrigin(it) }.contains(o)
    }

    fun endpoint(origin: String) = origin.replaceFirst("http", "ws") + "/relay/ws"
  }
}

/** A remembered computer asked for by its relay address: id, pairing id and the pairing key. */
data class ComputerJoin(val computer: String, val pairing: String, val secret: String)

/**
 * The challenge in both directions of a computer join (the desktop's remote.mjs computerProof):
 * HMAC-SHA256 keyed by SHA-256 of the pairing key's text, over the role, both ids and both nonces,
 * as unpadded base64url. The computer proves itself first; the relay only sees nonces and proofs.
 */
object ComputerProof {
  private val random = SecureRandom()

  fun key(secret: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(Charsets.UTF_8))

  fun proof(key: ByteArray, role: String, computer: String, pairing: String, phoneNonce: String, computerNonce: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    val message = listOf("controller.plus computer join v1", role, computer, pairing, phoneNonce, computerNonce).joinToString("\n")
    return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(message.toByteArray(Charsets.UTF_8)))
  }

  fun keyProof(key: ByteArray, computer: String, pairing: String, phoneNonce: String, computerNonce: String, keyPin: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    val message = listOf("controller.plus key pin v1", computer, pairing, phoneNonce, computerNonce, keyPin).joinToString("\n")
    return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(message.toByteArray(Charsets.UTF_8)))
  }

  /** 16 random bytes, base64url: 22 characters. */
  fun nonce(): String = ByteArray(16).also { random.nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

  /** Constant-time comparison of two proofs. */
  fun same(a: String, b: String) = a.length == b.length && MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
}
