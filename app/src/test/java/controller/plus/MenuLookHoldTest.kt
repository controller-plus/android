package controller.plus

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * A Pro mix chosen in the phone's own menu without Pro: held for the whole menu, asked about once
 * on Back or Close, kept only when Pro arrives during that question. A remote's look stays a
 * four-second preview.
 */
class MenuLookHoldTest {
  @Test fun heldThroughEditingAndAskedOnce() {
    val hold = MenuLookHold<String>()
    assertNull(hold.ask())
    hold.edit("mix-a"); hold.edit("mix-b")
    assertEquals("mix-b", hold.pending)
    assertEquals("mix-b", hold.ask())
    assertEquals("mix-b", hold.deciding)
    assertEquals("mix-b", hold.pending)
    // A second Back, Close or Get Pro while the page is open asks nothing new.
    assertNull(hold.ask())
    assertFalse(hold.drop())
    assertEquals("mix-b", hold.deciding)
  }

  @Test fun dismissedWithoutProGoesBackAndNeverAsksAgain() {
    val hold = MenuLookHold<String>()
    hold.edit("mix"); hold.ask()
    assertTrue(hold.dismissed())
    assertNull(hold.pending)
    // A redundant close callback, a late purchase update or a later close: nothing.
    assertFalse(hold.dismissed())
    assertNull(hold.unlocked())
    assertNull(hold.ask())
  }

  @Test fun proDuringTheQuestionKeepsThatExactLookOnce() {
    val hold = MenuLookHold<String>()
    hold.edit("mix"); hold.ask()
    assertEquals("mix", hold.unlocked())
    assertNull(hold.unlocked())
    // The page closing afterwards puts nothing back.
    assertFalse(hold.dismissed())
    assertNull(hold.pending)
  }

  @Test fun forcedExitDropsQuietlyAndOtherChoicesReplace() {
    val hold = MenuLookHold<String>()
    hold.edit("mix")
    assertTrue(hold.drop())
    assertNull(hold.pending)
    assertFalse(hold.drop())
    hold.edit("mix"); hold.replaced(); assertNull(hold.pending)
    hold.edit("mix"); hold.ask(); hold.replaced(); assertNull(hold.pending); assertFalse(hold.dismissed())
  }

  @Test fun proRestoredWhileStillEditingKeepsTheEditedLook() {
    val hold = MenuLookHold<String>()
    hold.edit("mix")
    assertEquals("mix", hold.unlocked())
    assertNull(hold.pending)
  }

  private val activity = File("src/main/java/controller/plus/MainActivity.kt").readText()
  private fun body(start: String, end: String): String {
    val from = activity.indexOf(start); assertTrue(start, from >= 0)
    val to = activity.indexOf(end, from + start.length); assertTrue(end, to > from)
    return activity.substring(from, to)
  }

  @Test fun menuEditsHoldWithoutTheTimerAndRemoteLooksKeepIt() {
    val choose = body("internal fun chooseLook(", "private val shownLook")
    val menuBranch = choose.substringAfter("if(previewingLook && inMenu && settingsMenu!=null) {").substringBefore("} else if(previewingLook) {")
    assertTrue(menuBranch.contains("menuLooks.edit(next)"))
    assertFalse("No four-second rollback while editing in the menu", menuBranch.contains("postDelayed"))
    val remoteBranch = choose.substringAfter("} else if(previewingLook) {").substringBefore("} else {")
    assertTrue("A remote's Pro look is still a timed preview", remoteBranch.contains("root.postDelayed(endLookPreview,4000)"))
    assertTrue(body("internal fun finishLookPreview()", "lcd.say(").contains("menuLooks.pending!=null)return"))
    // Every menu control that changes the look passes inMenu; the remote path (applyControllerSettings) does not.
    for (call in listOf("chooseLook(it,inMenu=true)", "chooseLook(pad.look.changed(id,value),inMenu=true)", "chooseLook(ControllerLook.surprise(pad.look.surface),inMenu=true)",
      "chooseLook(pad.look.copy(surface=value),inMenu=true)", "chooseLook(pad.look.copy(colours=LookColour.format(colours)),inMenu=true,quiet=quiet)",
      "chooseLook(pad.look.copy(body=ControllerLook.swatches[at].first),inMenu=true)", "chooseLook(pad.look.copy(buttons=colours.joinToString(\",\")),inMenu=true)"))
      assertTrue(call, activity.contains(call))
    assertTrue(body("private fun applyControllerSettings(", "internal fun chooseLook(").contains("?.let {chooseLook(it)}"))
  }

  @Test fun backAndCloseAskWhileForcedExitsRevert() {
    assertFalse("The main menu's Back closes through the question", Regex("""key ?= ?"Menu"\) ?\{ ?closeSettings\(\) ?\}""").containsMatchIn(activity))
    assertTrue(activity.contains("help = tr(\"Back to the controller.\")) { closeSettingsByPlayer() })"))
    assertTrue(activity.contains("if (settingsMenu != null) return closeSettingsByPlayer()"))
    // Scan and Disconnect leave without a paywall. Disconnect's row sets its title's parts after
    // its action (the name rule), so it is found by its key. Practice has a key of its own, not a row.
    assertTrue("Scan leaves without a paywall", activity.contains("{ closeSettings(); scan() })"))
    assertFalse("No Practice row in the menu", activity.contains("closeSettings(); startPractice()"))
    assertTrue("Disconnect leaves without a paywall", Regex("""key = "Disconnect"[^\n]*\{ closeSettings\(\); leave\(byPlayer = true\) \}""").containsMatchIn(activity))
    val byPlayer = body("private fun closeSettingsByPlayer()", "private fun keepUnlockedLook")
    assertTrue("Asked before the close drops it", byPlayer.indexOf("menuLooks.ask()") < byPlayer.indexOf("closeSettings()"))
    assertTrue(body("private fun endMenu()", "previewPixels=false").contains("if (menuLooks.drop())"))
  }

  @Test fun proPageShowsTheCandidateAndSettlesOnClose() {
    val show = body("private fun showPro(", "// Joining")
    assertTrue(show.indexOf("page.previewLook=asked") in 0 until show.indexOf("root.addView(page"))
    assertTrue(show.contains("settleAskedLook()"))
    assertTrue(show.contains("\"mix\""))
    assertTrue(activity.contains("showPro(askHeld = false)"))
    val changed = body("purchases.onChanged = {", "applySavedSkin()")
    assertTrue(changed.contains("proAvailable) menuLooks.unlocked()?.let(::keepUnlockedLook)"))
    val settle = body("private fun settleAskedLook()", "internal fun finishLookPreview()")
    assertTrue(settle.contains("if(!menuLooks.dismissed())return"))
    assertTrue(settle.contains("pad.look=keptLook"))
  }
}
