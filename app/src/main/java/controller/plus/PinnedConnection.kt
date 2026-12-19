package controller.plus

import okhttp3.OkHttpClient
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

object PinnedConnection {
  class IdentityMismatch : CertificateException("The certificate does not match the computer's QR.")
  fun identityMismatch(error: Throwable): Boolean = generateSequence(error) { it.cause }.any { it is IdentityMismatch }
  fun client(base: OkHttpClient, fingerprint: String, keyPin: String? = null): OkHttpClient {
    val trust = object : X509TrustManager {
      override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
      override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {
        throw CertificateException("Client certificates are not accepted here.")
      }
      override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("No server certificate.")
        leaf.checkValidity()
        val sha256 = MessageDigest.getInstance("SHA-256")
        val actual = sha256.digest(leaf.encoded).joinToString("") { "%02x".format(it.toInt() and 255) }
        val spki = Base64.getUrlEncoder().withoutPadding().encodeToString(sha256.digest(leaf.publicKey.encoded))
        if (actual != fingerprint && (keyPin == null || spki != keyPin))
          throw IdentityMismatch()
      }
    }
    val context = SSLContext.getInstance("TLS")
    context.init(null, arrayOf<TrustManager>(trust), null)
    // OkHttp still checks the hostname against the certificate's subject alternative names.
    return base.newBuilder().sslSocketFactory(context.socketFactory, trust).build()
  }
}
