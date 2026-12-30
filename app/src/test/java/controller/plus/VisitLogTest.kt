package controller.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Usage data's visits and games. The iPhone app has the same cases (VisitLogTests.swift). */
class VisitLogTest {
  private var now = 100_000.0
  private val sent = ArrayList<Pair<String, Map<String, Any>>>()
  private fun make() = VisitLog({ name, fields -> sent.add(name to fields) }, { now })
  private fun wait(seconds: Double) { now += seconds * 1000 }
  private fun wait(seconds: Int) = wait(seconds.toDouble())
  private fun fields(name: String, index: Int = 0) = sent.filter { it.first == name }[index].second
  private fun check(got: Map<String, Any>, vararg wanted: Pair<String, Any>) {
    got["rid"]?.let { assertTrue(Regex("^[A-Za-z0-9_-]{8,32}$").matches(it as String)) }
    assertEquals(mapOf(*wanted), got - "rid")
  }

  @Test fun aFirstVisitThatOnlyLooksAround() {
    val log = make()
    log.opened(newInstall = true)
    for (screen in listOf("home", "home", "scanner", "scanner", "home", "nonsense")) { log.see(screen); wait(2) }
    log.closed("home")
    check(fields("visit_end"), "s" to 12, "last" to "home", "first" to true, "joins" to 0, "path" to "home>scanner>home")
    // A second report of the same end adds nothing, and the next visit is not the first.
    log.closed("home"); assertEquals(1, sent.size)
    log.opened(newInstall = true); log.closed("menu")
    check(fields("visit_end", 1), "s" to 0, "last" to "menu", "first" to false, "joins" to 0, "path" to "menu")
  }

  @Test fun aLongPathKeepsItsStartAndItsEnd() {
    val log = make()
    log.opened()
    for (i in 0 until 30) log.see(if (i % 2 == 0) "home" else "menu")
    log.closed("guide")
    val path = (fields("visit_end")["path"] as String).split(">")
    assertEquals(VisitLog.LONGEST_PATH, path.size)
    assertEquals(listOf("home", "menu", "home"), path.take(3)); assertEquals("guide", path.last())
  }

  @Test fun aKeyThatOpensTheWebsiteIsTheLastStep() {
    val log = make()
    log.opened(newInstall = true); log.see("scanner"); log.leaves("site"); wait(1)
    log.closed("scanner")
    check(fields("visit_end"), "s" to 1, "last" to "site", "first" to true, "joins" to 0, "path" to "scanner>site")
    log.opened(); log.leaves("site"); wait(60); log.closed("home")
    assertEquals("a minute later the app was closed, not left for the site", "home", fields("visit_end", 1)["last"])
  }

  @Test fun aScanThatWorksAndAGameThatIsLeft() {
    val log = make()
    log.opened(); log.trying(VisitLog.Way.QR, desktop = false); now += 841.2
    log.ready("gamepad")
    check(log.joined("relay"), "route" to "relay", "kind" to "game", "by" to "qr", "ms" to 841L)
    log.see("wheel"); log.pressed(); wait(90)
    log.left(); wait(1); log.closed("home")
    check(fields("play_end"), "mode" to "wheel", "kind" to "game", "s" to 90, "why" to "left", "back" to 0, "input" to true)
    assertEquals(1, fields("visit_end")["joins"])
    assertTrue(sent.none { it.first == "join_fail" })
  }

  /** "Did it work?" is about the game that has just ended, and only that one. */
  @Test fun anAnswerNamesTheGameThatHasJustEnded() {
    val log = make()
    log.opened(newInstall = true); log.worked(true)
    assertTrue("there was no game to answer for", sent.isEmpty())
    log.trying(VisitLog.Way.QR, desktop = true); log.ready("gamepad"); log.joined("direct"); log.see("flight"); wait(30)
    log.left(); log.worked(false)
    check(fields("worked"), "mode" to "flight", "kind" to "desktop", "yes" to false)
  }

  /** The page that shows how to play on a computer is a step of a visit. */
  @Test fun theComputerPageIsAStep() {
    val log = make()
    log.opened(newInstall = true); log.see("scanner"); log.see("computer"); wait(5)
    log.closed("computer")
    check(fields("visit_end"), "s" to 5, "last" to "computer", "first" to true, "joins" to 0, "path" to "scanner>computer")
  }

  @Test fun aTryThatNeverGetsInSaysWhatThePhoneShowed() {
    val log = make()
    log.opened(); log.trying(VisitLog.Way.CODE, desktop = true); wait(4); log.status("N6"); wait(8); log.status("N1"); log.status(null); wait(3)
    log.trying(VisitLog.Way.QR, desktop = true)
    check(fields("join_fail"), "by" to "code", "kind" to "desktop", "code" to "N1", "s" to 15)
    wait(2); log.closed("home")
    check(fields("join_fail", 1), "by" to "qr", "kind" to "desktop", "code" to "none", "s" to 2)
    // Told once. Back in front the same try may still get in, and the time away does not count.
    wait(500); log.opened(); wait(1.5); log.closed("home"); assertEquals(2, sent.count { it.first == "join_fail" })
    wait(500); log.opened(); wait(0.25); log.ready("gamepad")
    check(log.joined("local"), "route" to "local", "kind" to "desktop", "by" to "qr", "ms" to 250L)
  }

  @Test fun theQuestionsBeforeAGameAreStepsOfTheirOwn() {
    val log = make()
    log.opened(); log.trying(VisitLog.Way.QR, desktop = false, asks = "name"); wait(20)
    log.trying(VisitLog.Way.QR, desktop = false, asks = "age"); wait(5)
    log.trying(VisitLog.Way.QR, desktop = false); wait(1); log.ready("gamepad")
    check(log.joined("relay"), "route" to "relay", "kind" to "game", "by" to "qr", "ms" to 1000L)
    assertTrue("answering is not a failed try", sent.isEmpty())
    log.left(); sent.clear(); log.trying(VisitLog.Way.LINK, desktop = false, asks = "name"); wait(7); log.left()
    check(fields("join_fail"), "by" to "link", "kind" to "game", "code" to "name", "s" to 7)
  }

  @Test fun aBrokenConnectionThatComesBack() {
    val log = make()
    log.trying(VisitLog.Way.AGAIN, desktop = true); log.ready("remote"); log.joined("local"); wait(30)
    log.dropped(); log.status("N3"); wait(10); log.ready("remote"); log.status(null); wait(5)
    log.ended()
    check(fields("play_end"), "mode" to "remote", "kind" to "desktop", "s" to 35, "why" to "closed", "back" to 1, "input" to false)
  }

  @Test fun aConnectionThatStaysBrokenWasLostNotLeft() {
    val log = make()
    log.ready("flight"); wait(30); log.dropped(); log.status("N5"); wait(40); log.left()
    check(fields("play_end"), "mode" to "flight", "kind" to "game", "s" to 30, "why" to "lost", "back" to 0, "input" to false, "code" to "N5")
  }

  @Test fun aGameThatWentAwayWasClosedNotLeft() {
    val log = make()
    log.ready("gamepad"); wait(10); log.host(present = true); wait(10)
    log.host(present = false); wait(60); log.host(present = true); wait(5)
    log.host(present = false); wait(100); log.closed("gamepad"); log.left()
    // The visit had not been opened, so only leaving ends the game here.
    check(fields("play_end"), "mode" to "gamepad", "kind" to "game", "s" to 25, "why" to "closed", "back" to 1, "input" to false)
    assertEquals(1, sent.count { it.first == "play_end" })
  }

  @Test fun leavingTheAppEndsTheGameAndComingBackStartsAnother() {
    val log = make()
    log.opened(); log.trying(VisitLog.Way.QR, desktop = true); log.ready("gamepad"); log.joined("local"); log.see("trackpad"); wait(12)
    log.closed("trackpad"); log.dropped(); wait(300)
    log.opened(); log.ready("gamepad"); log.see("trackpad"); wait(3); log.closed("trackpad")
    check(fields("play_end"), "mode" to "trackpad", "kind" to "desktop", "s" to 12, "why" to "app", "back" to 0, "input" to false)
    check(fields("play_end", 1), "mode" to "trackpad", "kind" to "desktop", "s" to 3, "why" to "app", "back" to 0, "input" to false)
    // Something pressed before the app was put away still counts afterwards, and never for the next game.
    log.opened(); log.ready("trackpad"); log.pressed(); log.closed("trackpad")
    log.opened(); log.ready("trackpad"); log.ended()
    assertEquals(true, fields("play_end", 3)["input"])
    log.trying(VisitLog.Way.QR, desktop = false); log.ready("gamepad"); log.joined("relay"); log.left()
    assertEquals(false, fields("play_end", 4)["input"])
    assertEquals("the same game again is not a new join", 0, fields("visit_end", 1)["joins"])
  }
}
