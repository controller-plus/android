package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.net.URLEncoder
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The computer's QR code as a controller.plus link (QR-LINK-CONTRACT sections 1 and 2):
 * https://controller.plus/j#v=1&local=<host>:<port>&… becomes the older link http://<local>/join#…
 * with the same fields, so the app's one parser (Pairing.parse, checked on the device by
 * QRLinkInstrumentation) gives both forms the same checks. Here: which links are /j links, the
 * rewrite, hostile `local` values, the verified link filter in the manifest and where the opened
 * link goes in the app.
 */
class JoinLinkTest {
  private val token = "k".repeat(43)
  private val pin = "a1".repeat(32)
  private val key = "Q".repeat(43)
  private val relayToken = "r".repeat(43)

  /** Fields as a desktop writes them (URLSearchParams: ':' as %3A, '~' as %7E, ' ' as '+'). */
  private fun fragment(vararg fields: Pair<String, String>) = fields.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
  private fun desktop(local: String = "192.168.1.23:47612") = fragment("v" to "1", "local" to local, "room" to "C093C0", "token" to token,
    "tlsPort" to "47613", "pin" to pin, "key" to key, "relay" to "RELAY9~$relayToken", "name" to "Kaan's MacBook")
  private fun j(fragment: String) = "https://controller.plus/j#$fragment"
  /** Characters outside ASCII, written as code points so every hostile one is visible here. */
  private fun cp(vararg codes: Int) = String(codes, 0, codes.size)
  private fun refused(raw: String) {
    try { JoinLink.older(raw); fail("accepted: $raw") } catch (_: IllegalArgumentException) {}
  }

  // Which links are /j links

  @Test fun onlyControllerPlusSlashJIsTheLink() {
    for (raw in listOf("https://controller.plus/j#v=1", "https://controller.plus/j", "HTTPS://Controller.PLUS/j#v=1",
      "https://controller.plus:443/j#v=1", "https://controller.plus/j?from=share#v=1", "https://controller.plus/j?x"))
      assertTrue(raw, JoinLink.matches(raw))
    for (raw in listOf("http://controller.plus/j#v=1", "https://www.controller.plus/j#v=1", "https://controller.plus/j/#v=1",
      "https://controller.plus/J#v=1", "https://controller.plus/join#v=1", "https://controller.plus/jx#v=1", "https://controller.plus//j#v=1",
      "https://controller.plus/#/j", "https://controller.plus./j#v=1", "https://controller.plus.evil.example/j#v=1", "https://evil.example/j#v=1",
      "https://user@controller.plus/j#v=1", "https://controller.plus@evil.example/j#v=1", "https://controller.plus:8443/j#v=1",
      "https://controller.plus:0443/j#v=1", "https://evil.example/#https://controller.plus/j", "https://evil.example/?https://controller.plus/j",
      "https://controller.plus/j@evil.example#v=1", "controller.plus/j#v=1", " https://controller.plus/j#v=1", "",
      "http://192.168.1.23:47612/join#v=1&room=C093C0&token=$token"))
      assertFalse(raw, JoinLink.matches(raw))
  }

  @Test fun otherLinksAreReadAsTheyAre() {
    // The older link a desktop prints today, a computer's own /join page and a game's link: unchanged.
    for (raw in listOf("http://192.168.1.23:47612/join#v=1&room=C093C0&token=$token&tlsPort=47613&pin=$pin",
      "https://game.example/#v=1&room=ABCD&token=${"t".repeat(24)}", "http://controller.plus/j#" + desktop(), "https://www.controller.plus/j#" + desktop()))
      assertNull(raw, JoinLink.older(raw))
  }

  // The rewrite

  @Test fun aDesktopsLinkBecomesTheOlderLinkWithTheSameFields() {
    val f = desktop()
    assertEquals("http://192.168.1.23:47612/join#$f", JoinLink.older(j(f)))
    // The same as the link desktops print today, plus the fields it moved (the parser ignores local and name).
    assertTrue(f.contains("local=192.168.1.23%3A47612"))
    // Written by hand, ':' unescaped, the host in capitals, a query and the default port: the same.
    assertEquals("http://kaans-macbook.local:4317/join#v=1&local=Kaans-MacBook.local:4317", JoinLink.older("https://controller.plus/j#v=1&local=Kaans-MacBook.local:4317"))
    assertEquals("http://10.0.2.2:49360/join#local=10.0.2.2%3A49360", JoinLink.older("HTTPS://CONTROLLER.PLUS:443/j?from=share#local=10.0.2.2%3A49360"))
    // An offline computer (no relay fields) and a computer without its secure port (no tlsPort, pin or key).
    val offline = fragment("v" to "1", "local" to "192.168.1.23:47612", "room" to "C093C0", "token" to token, "tlsPort" to "47613", "pin" to pin, "key" to key)
    assertEquals("http://192.168.1.23:47612/join#$offline", JoinLink.older(j(offline)))
    val plain = fragment("v" to "1", "local" to "192.168.1.23:47612", "room" to "C093C0", "token" to token, "relay" to "RELAY9~$relayToken")
    assertEquals("http://192.168.1.23:47612/join#$plain", JoinLink.older(j(plain)))
  }

  @Test fun theComputersAddressComesFromLocalOnly() {
    for ((local, authority) in listOf("192.168.1.5:4317" to "192.168.1.5:4317", "10.0.2.2:49360" to "10.0.2.2:49360", "127.0.0.1:1" to "127.0.0.1:1",
      "255.255.255.255:65535" to "255.255.255.255:65535", "0.0.0.0:80" to "0.0.0.0:80", "Kaans-MacBook.local:4317" to "kaans-macbook.local:4317",
      "localhost:8080" to "localhost:8080", "a1.b-2.c3:9" to "a1.b-2.c3:9", "${"a".repeat(63)}.local:80" to "${"a".repeat(63)}.local:80",
      // Hex-looking labels that are not the last one, and a last label that only starts like hex.
      "0x1.example:80" to "0x1.example:80", "box.0xbeefy:80" to "box.0xbeefy:80"))
      assertEquals(local, authority, JoinLink.authority(local))
    // 253 characters is the longest name.
    val longest = List(4) { "b".repeat(62) }.joinToString(".") + ".c"
    assertEquals(253, longest.length)
    assertEquals("$longest:80", JoinLink.authority("$longest:80"))
    assertEquals("192.168.1.23", JoinLink.computerHost(j(desktop())))
    assertEquals("kaans-mac.local", JoinLink.computerHost(j(desktop("Kaans-Mac.local:4317"))))
    assertNull(JoinLink.computerHost("http://192.168.1.23:47612/join#v=1"))
    assertNull(JoinLink.computerHost(j(desktop("192.168.1.23"))))
  }

  @Test fun aMissingRepeatedOrMalformedLocalIsNotAPairingLink() {
    val rest = "v=1&room=C093C0&token=$token&tlsPort=47613&pin=$pin"
    refused(j(rest))
    refused(j("$rest&local=192.168.1.5%3A4317&local=192.168.1.5%3A4317"))
    refused(j("local=10.0.0.9%3A80&$rest&local=192.168.1.5%3A4317"))
    refused(j("$rest&local="))
    refused(j("$rest&local"))
    refused(j(""))
    refused("https://controller.plus/j")
    // A second # (desktops escape it): browsers and Android's parser read what follows differently.
    refused(j("$rest&local=192.168.1.5%3A4317#&room=OTHER1"))
    refused(j("$rest#&local=192.168.1.5%3A4317"))
    // A broken escape.
    refused(j("$rest&local=192.168.1.5%3"))
    refused(j("$rest&local=192.168.1.5%3G4317"))
    // A name spelt with an escape is another field (Android's parser compares names as written): no local.
    refused(j("$rest&loc%61l=192.168.1.5%3A4317"))
  }

  @Test fun hostileLocalValuesAreRefused() {
    val hostile = listOf(
      // No port, no host, or a port out of range or spelt oddly.
      "192.168.1.5", ":4317", "192.168.1.5:", "192.168.1.5:0", "192.168.1.5:65536", "192.168.1.5:99999", "192.168.1.5:123456",
      "192.168.1.5:04317", "192.168.1.5:+80", "192.168.1.5:-1", "192.168.1.5:80:81", "192.168.1.5:8 0", "192.168.1.5:0x50",
      // Anything beyond host:port: user info, path, query, fragment, whitespace and control characters.
      "evil@192.168.1.5:80", "user:pass@192.168.1.5:80", "192.168.1.5:80@evil.example:80", "192.168.1.5:80/", "192.168.1.5:80/ws",
      "192.168.1.5:80?x=1", "192.168.1.5:80#x", "192.168.1.5:80\\evil", " 192.168.1.5:80", "192.168.1.5:80 ", "192.168.1.5 :80",
      "192.168.1.5:80\n", "192.168.1.5:80\r\nHost: evil", "192.168.1.5\t:80", "192.168.1.5\u0000:80", "http://192.168.1.5:80",
      "//192.168.1.5:80", "192.168.1.5%3A80",
      // IPv6 and brackets (no desktop prints them).
      "[::1]:80", "[fe80::1%en0]:80", "::1:80", "[192.168.1.5]:80", "fe80::1:80",
      // Numbers that are not a whole dotted IPv4 address.
      "256.1.1.1:80", "1.2.3:80", "1.2.3.4.5:80", "01.2.3.4:80", "1.2.3.04:80", "0x7f.0.0.1:80", "2130706433:80", "1..2.3:80",
      "0x7f000001:80", "0X7F000001:80", "evil.0x1:80", "evil.0x:80", "192.168.01.5:80",
      // Names outside letters, digits, hyphens and dots, or too long.
      "-evil.example:80", "evil-.example:80", "evil..example:80", ".evil.example:80", "evil.example.:80", "evil_example:80",
      cp(0xE9) + "vil.example:80", "evil.exampl" + cp(0x435) + ":80", cp(0x212A) + "aan.local:80", "${"a".repeat(64)}.local:80",
      // 254 characters, one too many.
      List(4) { "b".repeat(62) }.joinToString(".") + ".cc:80",
      // Digits from other scripts (Kotlin's toInt would read these).
      cp(0x661, 0x662, 0x667) + ".0.0.1:80", "127.0.0.1:" + cp(0x668, 0x660), "127.0.0.1:" + cp(0xFF18, 0xFF10),
      // Longer than any address.
      "a".repeat(300) + ":80",
    )
    for (value in hostile) {
      assertNull("authority accepted ${value.map { if (it.code in 33..126) it.toString() else "\\u%04x".format(it.code) }.joinToString("")}", JoinLink.authority(value))
      refused(j("v=1&room=C093C0&token=$token&local=" + URLEncoder.encode(value, "UTF-8")))
    }
    // Escaped twice: one unescape leaves "%3A", which is not a colon.
    refused(j("v=1&room=C093C0&token=$token&local=192.168.1.5%253A80"))
  }

  // The verified link filter

  private fun manifest(): Element = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
    .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement
  private val android = "http://schemas.android.com/apk/res/android"
  private fun Element.children(tag: String): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }.filter { it.tagName == tag }
  private fun Element.a(name: String) = getAttributeNS(android, name)

  @Test fun theManifestVerifiesControllerPlusSlashJOnly() {
    val activities = manifest().children("application").single().children("activity")
    val viewers = activities.filter { a -> a.children("intent-filter").any { f -> f.children("action").any { it.a("name") == "android.intent.action.VIEW" } } }
    assertEquals("one activity takes links", listOf(".JoinLinkActivity"), viewers.map { it.a("name") })
    val link = viewers.single()
    assertEquals("true", link.a("exported"))
    assertEquals("@android:style/Theme.NoDisplay", link.a("theme"))
    assertEquals("", link.a("taskAffinity"))
    assertTrue(link.hasAttributeNS(android, "taskAffinity"))
    assertEquals("true", link.a("excludeFromRecents"))
    val routes = link.children("intent-filter").map { filter ->
      assertEquals("true", filter.a("autoVerify"))
      assertEquals(listOf("android.intent.action.VIEW"), filter.children("action").map { it.a("name") })
      assertEquals(setOf("android.intent.category.DEFAULT", "android.intent.category.BROWSABLE"), filter.children("category").map { it.a("name") }.toSet())
      val data = filter.children("data").single()
      assertEquals(setOf("scheme", "host", "path"), (0 until data.attributes.length).map { data.attributes.item(it).localName }.toSet())
      assertEquals("https", data.a("scheme"))
      data.a("host") + data.a("path")
    }
    assertEquals(setOf("controller.plus/j", "controller.plus/g", "www.controller.plus/open/j", "www.controller.plus/open/g"), routes.toSet())
    assertEquals(4, routes.size)
  }

  @Test fun openingFromTheJoinPageKeepsTheOriginalInvitation() {
    val fields = "#v=1&room=ABCD&token=" + "t".repeat(24) + "&path=%2Frelay%2Fws"
    for (p in listOf("g", "j")) {
      val original = "https://controller.plus/$p$fields"
      assertEquals(original, JoinLink.invitation(original))
      assertEquals(original, JoinLink.invitation("https://www.controller.plus/open/$p$fields"))
    }
    for (url in listOf("https://controller.plus/", "https://controller.plus/join", "http://controller.plus/g", "https://www.controller.plus/j", "https://example.com/g"))
      assertNull(JoinLink.invitation(url + fields))
  }

  // Where the opened link goes

  @Test fun everyBuildJoinsAnOpenedLinkThroughTheScansJoin() {
    val main = File("src/main/java/controller/plus/MainActivity.kt").readText()
    val forward = File("src/main/java/controller/plus/JoinLinkActivity.kt").readText()
    val session = File("src/main/java/controller/plus/ControllerSession.kt").readText()
    fun body(name: String) = main.substringAfter(name).let { it.substring(0, it.indexOf("\n  }\n")) }
    // Opened by the link (a new controller) and while running (onNewIntent), in release builds too.
    assertTrue(body("override fun onCreate(").contains("openLink(intent, restored = state != null)"))
    assertTrue(body("override fun onNewIntent(").contains("openLink(next, restored = false)"))
    val open = body("private fun openLink(")
    assertFalse("not for debug builds only", open.contains("BuildConfig"))
    assertTrue("only the /j link from outside", open.contains("!JoinLink.matches(link)"))
    assertTrue("once: not from a recreated screen or Recents", open.contains("restored ||") && open.contains("FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY") && open.contains("i.data = null"))
    // The very join() a scan in the app calls, counted as a QR read. Only the visit says that it was a link.
    val joins = body("private fun joinFromLink(")
    assertTrue(joins.contains("Analytics.track(\"qr_scan\", mapOf(\"via\" to \"link\"))"))
    assertTrue(joins.contains("join(link, \"qr\", way = VisitLog.Way.LINK)"))
    assertTrue(main.contains("Analytics.track(\"qr_scan\");join(it,\"qr\")"))
    // The forwarding activity hands the link to the running controller instead of opening a second one.
    assertTrue(forward.contains("Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP"))
    assertTrue(forward.contains("JoinLink.matches(it.toString())"))
    assertTrue(forward.contains("finish()"))
    // One parser: a /j link becomes the older link before every check.
    assertTrue(session.contains("return fromLink(JoinLink.older(raw) ?: raw)"))
  }

  /** When a link started the app, its task does not begin with the icon's own intent. In launch mode
   *  standard the icon then opened a second, empty controller on top of the one in the game. */
  @Test fun theIconComesBackToTheRunningController() {
    val controller = File("src/main/AndroidManifest.xml").readText().substringAfter("android:name=\".MainActivity\"").substringBefore(">")
    assertTrue(controller.contains("android:launchMode=\"singleTop\""))
  }
}
