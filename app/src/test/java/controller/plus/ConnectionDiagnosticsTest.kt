package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ConnectionDiagnosticsTest {
  @Test fun everyCanonicalCodeAndEveryServerAliasHasTheSharedMeaning() {
    val aliases=mapOf("S2" to "invalid_qr", "S3" to "unauthorized invalid_token invalid_resume token_rejected",
      "J1" to "pending approval_required waiting_approval", "J2" to "kicked removed", "J3" to "pairing_revoked unpaired",
      "J4" to "room_expired room_closed host_left closed", "J5" to "room_full", "J6" to "resumed_elsewhere seat_moved moved",
      "J7" to "approval_refused refused denied", "N5" to "computer_offline computer_not_found", "D6" to "secure_phone_required",
      "V1" to "app_update_required invalid_hello version_unsupported version_mismatch")
    aliases.forEach {(code,names)->names.split(' ').forEach {assertEquals(it,code,StatusCatalog.server(it))}}
    assertEquals("C1",StatusCatalog.server("new_reason"))
    val codes=(1..4).map{"S$it"}+(1..7).map{"J$it"}+(1..5).map{"L$it"}+(1..7).map{"N$it"}+
      (1..5).map{"R$it"}+(1..6).map{"D$it"}+(1..3).map{"V$it"}+(1..5).map{"M$it"}+listOf("G1","G2","C1")
    assertEquals(45,codes.size)
    codes.forEach {assertFalse(it,StatusCatalog.of(it).text.startsWith("The connection could not continue"))}
    assertEquals("J6",StatusCatalog.close(4005));assertEquals("J4",StatusCatalog.close(4004));assertEquals("V1",StatusCatalog.close(1009))
    assertNull(StatusCatalog.close(1001))
    assertTrue(StatusCatalog.of("N6").text.startsWith("Connecting"))
    assertTrue(StatusCatalog.of("N3").text.contains("Reconnecting"))
    assertTrue(StatusCatalog.of("G1").text.contains("game's controller"))
    assertTrue(StatusCatalog.of("G2").text.contains("game is not responding"))
    assertFalse(StatusCatalog.of("N2").text.contains("controller.plus"))
  }
  @Test fun approvalReadoutIncludesOnlyABoundedCodeAndKeepsItOutOfReports() {
    val status=StatusCatalog.approval("5829")
    assertTrue(StatusCatalog.lcd(status).contains("5829"))
    assertTrue(status.text.contains("Waiting for approval"))
    for(code in listOf("x".repeat(17),"5829\nFake message","https://example.test"))assertFalse(StatusCatalog.approval(code).text.contains("Code:"))
    val report=ProblemReport.body(ProblemContext("Controller+","Android","Phone","wifi","Game","1.0","Local","1","Gamepad"),status,ConnectionJournal())
    assertFalse(report.contains("5829"))
  }
  @Test fun waitingFullAndReconnectReadoutsSayWhatThePhoneIsDoing() {
    assertTrue(StatusCatalog.lcd(StatusCatalog.of("G2")).contains("Game not responding"))
    assertTrue(StatusCatalog.lcd(StatusCatalog.of("G2")).contains("Waiting for it to return"))
    assertTrue(StatusCatalog.lcd(StatusCatalog.of("J5")).contains("game is full"))
    assertEquals("Ask the person running the game to remove a phone, or try again later.",StatusCatalog.lcd(StatusCatalog.of("J5")).substringAfter('\n'))
    assertFalse(StatusCatalog.of("J5").text.contains("player to leave"))
    assertFalse(StatusCatalog.lcd(StatusCatalog.of("J5")).contains("Reconnecting"))
    assertTrue(StatusCatalog.lcd(StatusCatalog.of("N3")).contains("Reconnecting"))
    for(code in listOf("N3","N6")) {
      val text=StatusCatalog.lcd(StatusCatalog.of(code,9999,"trying the developer game server"))
      assertTrue(text.contains("attempt 9999"));assertTrue(text.contains("trying the developer game server"))
    }
  }
  /** PH-02: the Remote keeps CENTER; its VIEW key is the red DISCONNECT while the game is gone,
   *  where the other controllers use SELECT. Its glass names the key as theirs do. */
  @Test fun theRemoteSaysWhereDisconnectIsWhenTheGameStopsResponding() {
    val remote=StatusCatalog.lcd(StatusCatalog.of("G2"),remote=true)
    assertEquals("G2 · Game not responding.\nWaiting for it to return.\nDISCONNECT leaves the room.",remote)
    assertFalse(StatusCatalog.lcd(StatusCatalog.of("G2")).contains("MENU"))
    for(code in listOf("J5","J1","N3","N6","G1","L4","N4","V1","C1"))
      assertEquals(code,StatusCatalog.lcd(StatusCatalog.of(code)),StatusCatalog.lcd(StatusCatalog.of(code),remote=true))
    val computer=StatusCatalog.forComputer(StatusCatalog.of("G2"))
    assertEquals(StatusCatalog.lcd(computer),StatusCatalog.lcd(computer,remote=true))
  }
  @Test fun serverCodesKeepTheirSharedMeaning() {
    val cases=mapOf("unauthorized" to "S3","invalid_resume" to "S3","kicked" to "J2","pairing_revoked" to "J3",
      "room_closed" to "J4","room_full" to "J5","resumed_elsewhere" to "J6","computer_offline" to "N5","app_update_required" to "V1","secure_phone_required" to "D6")
    cases.forEach{(server,code)->assertEquals(code,StatusCatalog.server(server))}
    assertEquals("J6",StatusCatalog.close(4001))
    assertEquals("S3",StatusCatalog.close(4003))
    assertEquals("J2",StatusCatalog.close(4003,"Removed"))
    assertTrue(StatusCatalog.of("N3",3,"trying your computer on Wi-Fi").text.contains("attempt 3"))
    assertTrue(StatusCatalog.of("N3",3,"trying your computer on Wi-Fi").text.contains("trying your computer on Wi-Fi"))
    for(c in listOf("S1","S2","S3","J1","J2","J3","J4","J5","J6","L2","L3","L4","N1","N2","N3","N4","N5","V1","V2","M3","M4","M5")) {
      assertEquals(c,StatusCatalog.of(c).code);assertTrue(StatusCatalog.of(c).text.length>30)
    }
  }
  @Test fun newNoticesDisplayVerbatimButMalformedOnesDoNot() {
    val n=JSONObject().put("code","Z42").put("text","A newer game explains what to do.").put("level","warning").put("unknown",true)
    assertEquals("A newer game explains what to do.",StatusCatalog.notice(n)!!.text)
    for(code in listOf("no","D123","D1\n")){n.put("code",code);assertNull(StatusCatalog.notice(n))}
    n.put("code","D1").put("text","x".repeat(161));assertNull(StatusCatalog.notice(n))
    for(text in listOf("Line\nbreak","Tab\there","Delete\u007f","Control\u0085")) {
      n.put("text",text);assertNull(StatusCatalog.notice(n))
    }
  }
  @Test fun reportsOnlyContainTheAllowedContextAndSafeSteps() {
    var t=1000L;val j=ConnectionJournal {t++}
    repeat(125){j.add("Step $it on 192.168.1.4. token=shortSecret install_id=abc-123 https://example.test/#room=ABCD&token=hidden 8.8.8.8")}
    assertEquals(100,j.snapshot().size)
    val body=ProblemReport.body(ProblemContext("Controller+ 1.6.2 (18)","16","Test phone","wifi","Game https://example.test/#token=hidden",
      "1.2.3","Same Wi-Fi","1","Remote"),AppStatus("D1","pin=shortPin pairing=abcdef install ID: hiddenID resume=hide www.example.test/#token=x"),j)
    for(secret in listOf("shortSecret","abc-123","#room=","shortPin","abcdef","hiddenID","resume=hide","8.8.8.8","#token=","https://"))assertFalse(secret,body.contains(secret))
    assertTrue(body.contains("192.168.1.4"));assertTrue(body.contains("Wi-Fi"));assertTrue(body.contains("Steps to reproduce"));assertTrue(body.contains("screenshots or a screen recording"));assertTrue(body.contains("Player: 1"))
    assertEquals("hello@controller.plus",ProblemReport.EMAIL)
  }
  @Test fun aReportIsWrittenOnceItSaysSomethingAboveTheDetails() {
    val report=ProblemReport.body(ProblemContext("Controller+","16","Phone","wifi","Game","1.0","Local","1","Gamepad"),null,ConnectionJournal())
    assertFalse("only the questions",ProblemReport.written(report))
    assertFalse("a few empty lines more",ProblemReport.written(report.replaceFirst("\n","\n\n \n")))
    assertFalse("the questions deleted",ProblemReport.written(report.substring(report.indexOf(ProblemReport.DETAILS))))
    assertFalse("nothing at all",ProblemReport.written(""))
    assertTrue("an answer",ProblemReport.written(report.replaceFirst("\n","\nThe wheel turns the wrong way\n")))
    assertTrue("only an answer",ProblemReport.written("The wheel turns the wrong way"))
  }
  @Test fun publicEndpointsAndLongIdentifiersAreRemoved() {
    assertEquals("remote service",ReportPrivacy.destination("wss://8.8.8.8/path?token=secret#join"))
    assertEquals("remote service",ReportPrivacy.destination("wss://public.192.168.1.2/path"))
    assertEquals("192.168.1.2:48402",ReportPrivacy.destination("wss://192.168.1.2:48402/path?token=secret"))
    assertFalse(ReportPrivacy.clean("2001:db8::1234 token=hi aaaaaaaaaaaaaaaaaaaaaaaa").contains("2001:db8"))
    assertTrue(ReportPrivacy.clean("local 10.0.0.1").contains("10.0.0.1"))
  }
  @Test fun namesLearnedLaterAreRemovedFromEarlierStepsAndReports() {
    val j=ConnectionJournal();j.add("Other Player joined. Alice is ready.")
    j.hidePlayerNames(listOf("Other Player","Alice"))
    val body=ProblemReport.body(ProblemContext("Controller+","16","Phone","wifi","Other Player game","1.2.3","Local","1","Remote"),AppStatus("Z1","Alice is ready."),j)
    assertFalse(body.contains("Other Player"));assertFalse(body.contains("Alice"))
  }
}
