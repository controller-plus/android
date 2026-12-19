package controller.plus

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Google Play's Families rules in this app: the age question, what a child's phone sends, and the
 * Bluetooth pairing through Android's own device list. The rules themselves are summarised in
 * Sharing.kt; the policy pages were read on 12 November 2026.
 */
class SharingTest {
  private val prefs = MemoryPreferences()
  private var now = 2026 to 11
  private val state = Sharing.State(prefs) { now }

  @Test fun theYearAloneDecidesExceptInTheBoundaryYear() {
    assertEquals(true, Sharing.atLeast(13, 2012, null, 2026, 11))
    assertEquals(false, Sharing.atLeast(13, 2014, null, 2026, 11))
    assertNull(Sharing.atLeast(13, 2013, null, 2026, 11))
    // Born 13 years ago: the month tells; the birthday's own month counts as not yet (the day is not asked).
    assertEquals(true, Sharing.atLeast(13, 2013, 10, 2026, 11))
    assertEquals(false, Sharing.atLeast(13, 2013, 11, 2026, 11))
    assertEquals(false, Sharing.atLeast(13, 2013, 12, 2026, 11))
    assertEquals(true, Sharing.atLeast(18, 1990, null, 2026, 11))
  }

  @Test fun onlyPlausibleYearsAndMonthsAreTaken() {
    assertEquals(1990, Sharing.year("1990", 2026))
    assertEquals(1990, Sharing.year(" 1990 ", 2026))
    assertNull(Sharing.year("90", 2026))
    assertNull(Sharing.year("2030", 2026))
    assertNull(Sharing.year("1899", 2026))
    assertNull(Sharing.year("19a0", 2026))
    assertEquals(12, Sharing.month("12"))
    assertNull(Sharing.month("0"))
    assertNull(Sharing.month("13"))
  }

  @Test fun nicknamesNeedNoAnswerAndTypedNamesWaitForOne() {
    repeat(50) { assertTrue(Sharing.isNickname(Sharing.nickname())) }
    assertTrue(Sharing.isNickname("Player"))
    assertFalse(Sharing.isNickname("Kaan"))
    assertFalse(Sharing.isNickname("Blue Fox Smith"))

    // Nobody has answered: a typed name is not sent, the phone's own nickname is, and it stays the same.
    assertEquals(Sharing.Age.UNKNOWN, state.age)
    assertFalse(state.allowed)
    val nickname = state.shown("Ada Lovelace")
    assertTrue(Sharing.isNickname(nickname))
    assertEquals(nickname, state.shown("Ada Lovelace"))
    assertEquals("Red Owl", state.shown("Red Owl"))
    assertEquals("Player", state.shown(null))

    // 13 or over: the typed name goes.
    state.answer(1990, null)
    assertEquals(Sharing.Age.OLDER, state.age)
    assertEquals("Ada Lovelace", state.shown("Ada Lovelace"))
  }

  @Test fun aChildSharesOnlyAfterAnAdultTurnsItOn() {
    state.answer(2016, null)
    assertEquals(Sharing.Age.CHILD, state.age)
    assertFalse(state.allowed)
    assertTrue(Sharing.isNickname(state.shown("Ada")))
    state.setAdultAllowed(true)
    assertTrue(state.allowed)
    assertEquals("Ada", state.shown("Ada"))
    state.setAdultAllowed(false)
    assertFalse(state.allowed)
  }

  @Test fun theAnswerGrowsUpWithThePlayer() {
    state.answer(2013, 12)
    assertEquals(Sharing.Age.CHILD, state.age)
    now = 2027 to 1
    assertEquals(Sharing.Age.OLDER, state.age)
  }

  private fun source(path: String) = listOf(File(path), File("app/$path"), File("../app/$path")).first { it.exists() }.readText()

  @Test fun bluetoothGoesThroughAndroidsDeviceListOnly() {
    val manifest = source("src/main/AndroidManifest.xml")
    assertFalse("the phone is never made visible to everyone nearby", manifest.contains("BLUETOOTH_ADVERTISE"))
    assertFalse(manifest.contains("BLUETOOTH_SCAN"))
    assertTrue(manifest.contains("""<uses-feature android:name="android.software.companion_device_setup" android:required="false"/>"""))
    val activity = source("src/main/java/controller/plus/MainActivity.kt")
    assertTrue(activity.contains("CompanionDeviceManager"))
    assertFalse(activity.contains("ACTION_REQUEST_DISCOVERABLE"))
    val gamepad = source("src/main/java/controller/plus/BluetoothGamepad.kt")
    assertFalse("only the computers picked in Android's list are known", gamepad.contains("bondedDevices") || activity.contains("bondedDevices"))
  }

  @Test fun campaignLabelsWaitForTheAnswer() {
    val analytics = source("src/main/java/controller/plus/Analytics.kt")
    assertTrue(analytics.contains("if (!enabled || !attributionAllowed()) return"))
    assertTrue(source("src/main/java/controller/plus/MainActivity.kt").contains("Analytics.attributionAllowed = { s.age == Sharing.Age.OLDER }"))
  }
}
