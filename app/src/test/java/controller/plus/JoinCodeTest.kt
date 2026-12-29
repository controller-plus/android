package controller.plus

import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * controller.plus's join-code lookup exactly as JOIN-CODE-CONTRACT section 2 gives it, on
 * 127.0.0.1: GET /api/join-codes/<CODE> answers 200 {"link"} or a 404 that never says why; an
 * address gets 10 lookups a minute and 60 an hour, a wrong code counting double, then 429 with
 * Retry-After; every answer is Cache-Control: no-store with open CORS. Codes in [hang] are read and
 * never answered (the phone's five seconds run out); [status] answers everything with that status.
 */
internal class JoinCodeStub(port: Int, private val codes: Map<String, String> = emptyMap(), private val hang: Set<String> = emptySet(),
  private val status: Int? = null, private val body: String? = null) {
  /** Each request's first line and headers, as received. */
  val requests = CopyOnWriteArrayList<List<String>>()
  private var minute = 0; private var hour = 0
  private val socket = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress("127.0.0.1", port)) }
  private val pool = Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
  private val held = CopyOnWriteArrayList<Socket>()
  init { pool.execute { while (!socket.isClosed) { val c = try { socket.accept() } catch (_: Exception) { break }; pool.execute { answer(c) } } } }

  private fun answer(c: Socket) {
    try {
      val reader = c.getInputStream().bufferedReader()
      val lines = mutableListOf<String>()
      while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break; lines.add(line) }
      requests.add(lines)
      val path = lines.firstOrNull()?.split(' ')?.getOrNull(1) ?: ""
      val raw = java.net.URLDecoder.decode(path.removePrefix("/api/join-codes/"), "UTF-8")
      val code = raw.replace(Regex("[\\s-]"), "").uppercase().takeIf { it.matches(Regex("^[${JoinCode.ALPHABET}]{6}$")) }
      if (code != null && code in hang) { held.add(c); return }
      val (s, text) = when {
        status != null -> status to (body ?: "{\"error\":\"unavailable\"}")
        !path.startsWith("/api/join-codes/") -> 404 to "{\"error\":\"not_found\"}"
        else -> synchronized(this) {
          minute++; hour++
          when {
            minute > 10 || hour > 60 -> 429 to "{\"error\":\"rate_limited\"}"
            code != null && code in codes -> 200 to JSONObject().put("link", codes.getValue(code)).toString()
            else -> { minute++; hour++; 404 to "{\"error\":\"not_found\"}" }
          }
        }
      }
      val bytes = text.toByteArray()
      val head = "HTTP/1.1 $s X\r\nContent-Type: application/json; charset=utf-8\r\nCache-Control: no-store\r\nAccess-Control-Allow-Origin: *\r\n" +
        (if (s == 429) "Retry-After: 60\r\n" else "") + "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
      c.getOutputStream().apply { write(head.toByteArray()); write(bytes); flush() }
      c.close()
    } catch (_: Exception) { runCatching { c.close() } }
  }
  fun stop() { socket.close(); held.forEach { runCatching { it.close() } }; pool.shutdownNow() }
}

class JoinCodeTest {
  /** A desktop's join link as its QR carries it (local address with its keys, and the relay room). */
  private val link = "http://192.168.1.20:49155/#v=1&room=ABCD2345&token=" + "t".repeat(32) + "&tlsPort=49156&pin=" + "a".repeat(64) +
    "&key=" + "K".repeat(43) + "&relay=RELAY234~" + "r".repeat(24) + "&relayorigin=https%3A%2F%2Fcontroller.plus"

  private class Recorder {
    val events = mutableListOf<Pair<String, Map<String, Any>>>()
    val asked = mutableListOf<String>()
    var answer: ((JoinCode.Outcome) -> Unit)? = null
    val found = mutableListOf<String>()
    val failed = mutableListOf<JoinCode.Outcome>()
    val accepted = mutableListOf<String>()
    var accepts = true
    var cancelled = 0
    fun entry() = JoinCodeEntry({ code, done -> asked.add(code); answer = done; { cancelled++ } }, { accepted.add(it); accepts }, { n, p -> events.add(n to p) })
      .also { e -> e.onFound = { found.add(it) }; e.onFailed = { failed.add(it) } }
  }

  // Typing

  @Test fun theCellsTakeCapitalLettersAndDigitsOnly() {
    assertEquals("ABCDEFGHJKMNPQRTUVWXY23456789", JoinCode.ALPHABET)
    assertEquals(29, JoinCode.ALPHABET.toSet().size)
    assertEquals(setOf('0', '1', 'I', 'L', 'O', 'S', 'Z'), JoinCode.DIMMED.toSet())
    for (gone in JoinCode.DIMMED) assertFalse("$gone is never in a code", gone in JoinCode.ALPHABET)
    assertEquals("the alphabet and the seven make every capital and digit", (('A'..'Z') + ('0'..'9')).toSet(), (JoinCode.ALPHABET + JoinCode.DIMMED).toSet())
    assertEquals("AB2C34", JoinCode.normalize("ab-2 c3\t4"))
    assertEquals("HJ59B2", JoinCode.normalize("hj59b2"))
    assertEquals("HJ59B2", JoinCode.normalize(" HJ5-9B2 "))
    assertEquals("ABCDEF", JoinCode.normalize("abcdefgh"))
    assertEquals("spaces, dashes, marks and other scripts are dropped", "AB", JoinCode.normalize("a.-_ b!Жé"))
    // S counts as 5 and Z as 2, in either case, wherever they are typed.
    assertEquals("5522", JoinCode.normalize("s5z2"))
    assertEquals("HJ59B2", JoinCode.normalize("hjs9bz"))
    assertEquals("HJ59B2", JoinCode.normalize("HJ S9B-Z"))
    // A hardware keyboard can type 0, 1, I, L and O: they show, so the person sees what they typed.
    assertEquals("C093C0", JoinCode.normalize("C093C0"))
    assertEquals("O0I1LO", JoinCode.normalize("O0I1Lol i"))
    for (ch in JoinCode.ALPHABET) { assertEquals("$ch", JoinCode.normalize("$ch")); assertEquals("$ch", JoinCode.normalize(ch.lowercase())) }
    assertTrue(JoinCode.valid("HJ59B2")); assertFalse(JoinCode.valid("HJ59B")); assertFalse(JoinCode.valid("HJ59B0")); assertFalse(JoinCode.valid("hj59b2"))
    assertFalse("S is never in a code", JoinCode.valid("HJS9B2")); assertFalse("Z is never in a code", JoinCode.valid("ZJ59B2"))
  }

  @Test fun aTypedSOrZIsSentAs5Or2() {
    val r = Recorder(); val e = r.entry()
    e.edit("hjs9bz")
    assertEquals("the cells show what will be sent", "HJ59B2", e.code)
    assertTrue(e.submit())
    assertEquals(listOf("HJ59B2"), r.asked)
    assertFalse("never an S or a Z", r.asked.single().any { it == 'S' || it == 'Z' })
  }

  @Test fun aCodeWith01ILOIsNeverSentAndIsNotFoundAtOnce() {
    for (typed in listOf("HJ59B0", "1J59B2", "HI59B2", "HJ5LB2", "OJ59B2")) {
      val r = Recorder(); val e = r.entry()
      e.edit(typed)
      assertEquals(typed, e.code)
      assertTrue("$typed: JOIN lights at six", e.canJoin)
      assertTrue(e.submit())
      assertTrue("$typed: never sent", r.asked.isEmpty())
      assertEquals(JoinCode.Message.NOT_FOUND, e.message)
      assertEquals(JoinCodeEntry.Phase.FAILED, e.phase)
      assertEquals(listOf(miss()), r.events)
    }
  }
  /** A code that was not found also says what it looked like, never what it was. */
  private fun miss(shape: String = "mixed") = "join_code" to mapOf<String, Any>("result" to "miss", "len" to 6, "shape" to shape)

  @Test fun theShapeOfACodeSaysOnlyWhatItIsMadeOf() {
    assertEquals(listOf("digits", "letters", "mixed"), listOf("482915", "KXQWMB", "K7QX4M").map(JoinCode::shape))
  }

  @Test fun joinLightsWhenSixAreIn() {
    val r = Recorder(); val e = r.entry()
    var changes = 0; e.onChange = { changes++ }
    e.edit("hj5")
    assertEquals("HJ5", e.code); assertFalse(e.canJoin)
    assertFalse("JOIN does nothing before six are in", e.submit()); assertTrue(r.asked.isEmpty())
    e.edit("HJ5-9B")
    assertEquals("HJ59B", e.code); assertFalse(e.canJoin)
    e.edit("HJ59B2")
    assertTrue(e.canJoin); assertEquals(JoinCode.Message.PROMPT, e.message)
    e.edit("HJ59B2X")
    assertEquals("a seventh character is not taken", "HJ59B2", e.code)
    assertTrue(changes >= 3)
  }

  @Test fun whileACodeIsCheckedNothingChangesIt() {
    val r = Recorder(); val e = r.entry()
    e.edit("HJ59B2"); assertTrue(e.submit())
    assertEquals(listOf("HJ59B2"), r.asked)
    assertEquals(JoinCode.Message.CHECKING, e.message); assertEquals(JoinCodeEntry.Phase.CHECKING, e.phase)
    assertFalse(e.canJoin); assertFalse(e.accepting)
    e.edit("ABCDEF"); assertEquals("HJ59B2", e.code)
    assertFalse("a second JOIN waits for the first answer", e.submit()); assertEquals(1, r.asked.size)
  }

  // The LCD's words and usage data

  @Test fun theLcdSaysTheContractsWordsWordForWord() {
    assertEquals("TYPE THE CODE UNDER THE QR", JoinCode.Message.PROMPT)
    assertEquals("CODE NOT FOUND. CHECK IT ON YOUR COMPUTER.", JoinCode.Message.NOT_FOUND)
    assertEquals("TOO MANY TRIES. WAIT A MINUTE.", JoinCode.Message.LIMITED)
    assertEquals("NO INTERNET. SCAN THE QR INSTEAD.", JoinCode.Message.OFFLINE)
    for (words in listOf(JoinCode.Message.PROMPT, JoinCode.Message.NOT_FOUND, JoinCode.Message.LIMITED, JoinCode.Message.OFFLINE, JoinCode.Message.CHECKING, JoinCode.Message.UNAVAILABLE))
      assertEquals("capitals, as the LCD prints them", words.uppercase(), words)
  }

  @Test fun eachAnswerShowsItsMessageAndCountsOnlyOkMissAndLimited() {
    val cases = listOf(
      Triple(JoinCode.Outcome.NotFound, JoinCode.Message.NOT_FOUND, "miss"),
      Triple(JoinCode.Outcome.Limited, JoinCode.Message.LIMITED, "limited"),
      Triple(JoinCode.Outcome.Offline, JoinCode.Message.OFFLINE, null),
      Triple(JoinCode.Outcome.Unavailable, JoinCode.Message.UNAVAILABLE, null),
    )
    for ((outcome, words, result) in cases) {
      val r = Recorder(); val e = r.entry()
      e.edit("HJ59B2"); e.submit(); r.answer!!(outcome)
      assertEquals(words, e.message)
      assertEquals(JoinCodeEntry.Phase.FAILED, e.phase)
      assertEquals(listOf(outcome), r.failed)
      assertTrue("$outcome: nothing joins", r.found.isEmpty())
      assertEquals("$outcome: usage data", result?.let { listOf(if (it == "miss") miss() else "join_code" to mapOf<String, Any>("result" to it)) } ?: emptyList<Pair<String, Map<String, Any>>>(), r.events)
      assertTrue("$outcome: JOIN lights again for another try", e.canJoin)
      e.edit("HJ59B")
      assertEquals("$outcome: a changed code asks for it again", JoinCode.Message.PROMPT, e.message)
    }
  }

  @Test fun aFoundLinkJoinsOnceAndIsCountedOk() {
    val r = Recorder(); val e = r.entry()
    e.edit("HJ59B2"); e.submit(); r.answer!!(JoinCode.Outcome.Found(link))
    assertEquals(listOf(link), r.accepted)
    assertEquals(listOf(link), r.found)
    assertEquals(JoinCodeEntry.Phase.FOUND, e.phase)
    assertEquals("COMPUTER FOUND. JOINING…", e.message)
    assertEquals(listOf("join_code" to mapOf<String, Any>("result" to "ok")), r.events)
    assertFalse(e.accepting); e.edit("ABCDEF"); assertEquals("HJ59B2", e.code)
    // A late second answer changes nothing.
    r.answer!!(JoinCode.Outcome.NotFound); assertEquals(1, r.found.size); assertEquals(1, r.events.size)
  }

  @Test fun aLinkAScannedQrWouldRefuseNeverJoins() {
    val r = Recorder().apply { accepts = false }; val e = r.entry()
    e.edit("HJ59B2"); e.submit(); r.answer!!(JoinCode.Outcome.Found("https://example.test/"))
    assertTrue(r.found.isEmpty()); assertTrue(r.events.isEmpty())
    assertEquals(JoinCode.Message.UNAVAILABLE, e.message)
  }

  @Test fun theCodeIsNeverInUsageData() {
    for (outcome in listOf(JoinCode.Outcome.Found(link), JoinCode.Outcome.NotFound, JoinCode.Outcome.Limited)) {
      val r = Recorder(); val e = r.entry()
      e.edit("HJ59B2"); e.submit(); r.answer!!(outcome)
      for ((name, props) in r.events) {
        assertEquals("join_code", name)
        assertEquals(if (outcome == JoinCode.Outcome.NotFound) setOf("result", "len", "shape") else setOf("result"), props.keys)
        assertFalse(props.values.any { it.toString().contains("HJ59B2") || it.toString().contains("192.168") })
      }
    }
  }

  @Test fun backDropsAnAnswerStillOnItsWay() {
    val r = Recorder(); val e = r.entry()
    e.edit("HJ59B2"); e.submit(); val late = r.answer!!
    e.close()
    assertEquals(1, r.cancelled)
    assertEquals(JoinCode.Message.PROMPT, e.message)
    late(JoinCode.Outcome.Found(link)); late(JoinCode.Outcome.NotFound)
    assertTrue(r.found.isEmpty()); assertTrue(r.events.isEmpty()); assertTrue(r.failed.isEmpty())
  }

  @Test fun theJoiningLineNamesAGameThatNamesItself() {
    assertNull(JoinCode.name(link))
    assertEquals("Bumper Circuit", JoinCode.name("https://game.example/#v=1&room=ABCD&token=${"t".repeat(24)}&name=Bumper%20Circuit"))
    assertEquals("JOINING BUMPER CIRCUIT…", JoinCode.Message.joining("Bumper Circuit"))
    assertEquals("COMPUTER FOUND. JOINING…", JoinCode.Message.joining(null))
    assertEquals(32, JoinCode.name("https://g.example/#title=" + "x".repeat(80))!!.length)
    assertNull(JoinCode.name("https://g.example/#name=%0A%0A"))
  }

  // controller.plus's answers

  @Test fun eachHttpAnswerMeansWhatTheContractSays() {
    assertEquals(JoinCode.Outcome.Found(link), JoinCode.outcome(200, JSONObject().put("link", link).toString()))
    for (bad in listOf("{}", "not json", "{\"link\":5}", "{\"link\":\"\"}", JSONObject().put("link", "x".repeat(4096)).toString(), null))
      assertEquals("200 $bad", JoinCode.Outcome.Unavailable, JoinCode.outcome(200, bad))
    for (s in listOf(404, 400, 410)) assertEquals(JoinCode.Outcome.NotFound, JoinCode.outcome(s, "{\"error\":\"not_found\"}"))
    assertEquals(JoinCode.Outcome.Limited, JoinCode.outcome(429, null))
    for (s in listOf(500, 502, 503, 302, 401, 403)) assertEquals("$s", JoinCode.Outcome.Unavailable, JoinCode.outcome(s, null))
    assertEquals(JoinCode.Outcome.Offline, JoinCode.outcome(null, null))
  }

  @Test fun theLookupAddressIsControllerPlusUnlessADebugStubIsNamed() {
    assertEquals("https://controller.plus", JoinCode.ORIGIN)
    assertEquals("https://controller.plus/api/join-codes/HJ59B2", JoinCode.endpoint("HJ59B2", JoinCode.ORIGIN))
    assertEquals("http://127.0.0.1:49551/api/join-codes/HJ59B2", JoinCode.endpoint("HJ59B2", "http://127.0.0.1:49551/"))
    for (bad in listOf("HJ59B", "HJ59B0", "hj59b2", "HJ59B2/../x", "", "HJS9B2", "ZJ59B2")) assertNull(bad, JoinCode.endpoint(bad, JoinCode.ORIGIN))
    assertEquals("http://127.0.0.1:49551", JoinCode.testOrigin("http://127.0.0.1:49551"))
    assertEquals("http://10.0.2.2:49560", JoinCode.testOrigin("http://10.0.2.2:49560/"))
    assertEquals("http://localhost:49552", JoinCode.testOrigin("http://localhost:49552"))
    for (bad in listOf(null, "", "https://controller.plus", "http://192.168.1.2:49551", "http://127.0.0.1.evil.test", "http://127.0.0.1:49551/api",
      "http://user@127.0.0.1:49551", "javascript:alert(1)", "file:///etc/hosts", "http://127.0.0.1:49551/#x"))
      assertNull("$bad", JoinCode.testOrigin(bad))
  }

  // The real request, against the stub

  private fun ask(origin: String, code: String, client: OkHttpClient = JoinCodeLookup.shared): Pair<JoinCode.Outcome?, Long> {
    val answers = LinkedBlockingQueue<JoinCode.Outcome>()
    val began = System.nanoTime()
    JoinCodeLookup({ origin }, client, { it() }).ask(code) { answers.add(it) }
    val outcome = answers.poll(15, TimeUnit.SECONDS)
    return outcome to (System.nanoTime() - began) / 1_000_000
  }

  @Test fun aFoundLinkComesBackExactlyAsTheServerSentIt() {
    val stub = JoinCodeStub(49551, mapOf("HJ59B2" to link))
    try {
      val (outcome, _) = ask("http://127.0.0.1:49551", "HJ59B2")
      assertEquals(JoinCode.Outcome.Found(link), outcome)
      val request = stub.requests.single()
      assertEquals("GET /api/join-codes/HJ59B2 HTTP/1.1", request.first())
      assertTrue(request.any { it.equals("Accept: application/json", ignoreCase = true) })
      assertFalse("no cookies, no install ID", request.any { it.startsWith("Cookie", true) || it.contains("install", true) })
    } finally { stub.stop() }
  }

  @Test fun wrongCodesCountDoubleUntilTooManyTries() {
    val stub = JoinCodeStub(49552, mapOf("HJ59B2" to link))
    try {
      // Section 2: ten lookups a minute, a wrong code counting double. Five wrong codes use them up.
      repeat(5) { assertEquals("wrong code ${it + 1}", JoinCode.Outcome.NotFound, ask("http://127.0.0.1:49552", "AAAAA${JoinCode.ALPHABET[it + 2]}").first) }
      assertEquals(JoinCode.Outcome.Limited, ask("http://127.0.0.1:49552", "HJ59B2").first)
      // The same answers through ENTER CODE: the LCD's words and the usage data.
      val events = mutableListOf<Pair<String, Map<String, Any>>>()
      val answers = LinkedBlockingQueue<String>()
      val e = JoinCodeEntry(JoinCodeLookup({ "http://127.0.0.1:49552" }, JoinCodeLookup.shared, { it() })::ask, { true }, { n, p -> events.add(n to p) })
      e.onChange = { if (e.phase == JoinCodeEntry.Phase.FAILED || e.phase == JoinCodeEntry.Phase.FOUND) answers.add(e.message) }
      e.edit("HJ59B2"); e.submit()
      assertEquals(JoinCode.Message.LIMITED, answers.poll(10, TimeUnit.SECONDS))
      assertEquals(listOf("join_code" to mapOf<String, Any>("result" to "limited")), events)
    } finally { stub.stop() }
  }

  @Test fun aMissThroughTheRealRequestSaysCodeNotFound() {
    val stub = JoinCodeStub(49553, mapOf("HJ59B2" to link))
    try {
      val events = mutableListOf<Pair<String, Map<String, Any>>>()
      val answers = LinkedBlockingQueue<String>()
      val e = JoinCodeEntry(JoinCodeLookup({ "http://127.0.0.1:49553" }, JoinCodeLookup.shared, { it() })::ask, { true }, { n, p -> events.add(n to p) })
      e.onChange = { if (e.phase == JoinCodeEntry.Phase.FAILED || e.phase == JoinCodeEntry.Phase.FOUND) answers.add(e.message) }
      e.edit("HJ59B3"); e.submit()
      assertEquals(JoinCode.Message.NOT_FOUND, answers.poll(10, TimeUnit.SECONDS))
      assertEquals(listOf(miss()), events)
    } finally { stub.stop() }
  }

  @Test fun serverErrorsAndBrokenAnswersCannotBeChecked() {
    for ((port, status, body) in listOf(Triple(49554, 503, "{\"error\":\"unavailable\"}"), Triple(49555, 200, "{\"no\":\"link\"}"), Triple(49556, 200, "<html>"))) {
      val stub = JoinCodeStub(port, status = status, body = body)
      try { assertEquals("$status $body", JoinCode.Outcome.Unavailable, ask("http://127.0.0.1:$port", "HJ59B2").first) } finally { stub.stop() }
    }
  }

  @Test fun noConnectionMeansNoInternet() {
    // Nothing listens on 49559 (checked by binding it first, then letting it go).
    ServerSocket().use { it.reuseAddress = true; it.bind(InetSocketAddress("127.0.0.1", 49559)) }
    val (outcome, ms) = ask("http://127.0.0.1:49559", "HJ59B2")
    assertEquals(JoinCode.Outcome.Offline, outcome)
    assertTrue("refused at once, not after the timeout: $ms ms", ms < 4000)
  }

  @Test fun theLookupGivesUpAfterFiveSeconds() {
    assertEquals(5000, JoinCodeLookup.shared.callTimeoutMillis)
    assertTrue(JoinCodeLookup.shared.connectTimeoutMillis <= 5000)
    val stub = JoinCodeStub(49557, hang = setOf("HJ59B2"))
    try {
      // The five seconds are the shared client's own setting (above). The same client with its
      // limit cut to 300 ms shows that a hung answer ends as Offline when the limit passes,
      // without the test waiting five seconds for it.
      val quick = JoinCodeLookup.shared.newBuilder().callTimeout(300, TimeUnit.MILLISECONDS).build()
      val (outcome, ms) = ask("http://127.0.0.1:49557", "HJ59B2", quick)
      assertEquals(JoinCode.Outcome.Offline, outcome)
      assertTrue("about the limit: $ms ms", ms in 250..2500)
      // ENTER CODE then says the contract's words for it.
      val answers = LinkedBlockingQueue<String>()
      val e = JoinCodeEntry(JoinCodeLookup({ "http://127.0.0.1:49557" }, OkHttpClient.Builder().callTimeout(300, TimeUnit.MILLISECONDS).build(), { it() })::ask, { true }, { _, _ -> })
      e.onChange = { if (e.phase == JoinCodeEntry.Phase.FAILED || e.phase == JoinCodeEntry.Phase.FOUND) answers.add(e.message) }
      e.edit("HJ59B2"); e.submit()
      assertEquals(JoinCode.Message.OFFLINE, answers.poll(5, TimeUnit.SECONDS))
    } finally { stub.stop() }
  }

  @Test fun aCancelledLookupNeverAnswers() {
    val stub = JoinCodeStub(49558, hang = setOf("HJ59B2"))
    try {
      val answers = LinkedBlockingQueue<JoinCode.Outcome>()
      val cancel = JoinCodeLookup({ "http://127.0.0.1:49558" }, OkHttpClient.Builder().callTimeout(400, TimeUnit.MILLISECONDS).build(), { it() }).ask("HJ59B2") { answers.add(it) }
      Thread.sleep(100); cancel()
      assertNull(answers.poll(1500, TimeUnit.MILLISECONDS))
    } finally { stub.stop() }
  }

  // Where a found link goes

  @Test fun aLookedUpLinkTakesTheScannedLinksPath() {
    val stub = JoinCodeStub(49550, mapOf("HJ59B2" to link))
    try {
      // From the real answer to the app's hand-off, the link is never rewritten, and it passes the
      // same check a scanned QR code passes (Pairing.parse in the app) before it goes on.
      val checked = mutableListOf<String>(); val found = LinkedBlockingQueue<String>()
      val e = JoinCodeEntry(JoinCodeLookup({ "http://127.0.0.1:49550" }, JoinCodeLookup.shared, { it() })::ask, { checked.add(it); true }, { _, _ -> })
      e.onFound = { found.add(it) }
      e.edit("hj5 9b2"); e.submit()
      assertEquals(link, found.poll(10, TimeUnit.SECONDS))
      assertEquals(listOf(link), checked)
    } finally { stub.stop() }
    // The app hands it to the very function a scanned code's link goes to.
    val main = File("src/main/java/controller/plus/MainActivity.kt").readText()
    val scanner = File("src/main/java/controller/plus/QRScanner.kt").readText()
    val panel = File("src/main/java/controller/plus/JoinCodePanel.kt").readText()
    assertTrue("a scanned code's link", main.contains("Analytics.track(\"qr_scan\");join(it,\"qr\")"))
    assertTrue("a typed code's link: the same join()", main.contains("private fun joinByCode(link: String) = join(link, \"code\")"))
    assertTrue("the scanner's ENTER CODE hands it on", Regex("""QRScanner\(this,[^\n]*\{ joinByCode\(it\) \}\)""").containsMatchIn(main))
    assertTrue("the pairing menu's Enter code hands it on", Regex("""JoinCodePanel\(this, onBack = \{[^\n]*\}\) \{ joinByCode\(it\) \}""").containsMatchIn(main))
    assertTrue("the scanner closes and passes the link as found", scanner.contains("JoinCodePanel(activity,{paused=false;resume()}){link->found=true;dismiss();joined(link)}"))
    assertTrue("the panel checks it with the scanner's own parser", panel.contains("accepts = { link -> runCatching { Pairing.parse(link) }.isSuccess }"))
    assertTrue("a scanned link is parsed the same way", scanner.contains("try{Pairing.parse(text)}catch(_:Exception){failed(\"S2\");return}"))
  }
}
