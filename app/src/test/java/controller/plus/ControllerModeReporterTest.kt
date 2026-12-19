package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ControllerModeReporterTest {
  private val modes=listOf("gamepad","wheel","flight","remote")
  private fun payload(mode:ControllerMode,hand:String="right") =
    if(mode==ControllerMode.REMOTE)mapOf("mode" to mode.id,"hand" to hand)else mapOf("mode" to mode.id)
  private fun fields(value:JSONObject?)=value?.let {json->json.keys().asSequence().associateWith {json.getString(it)}}

  @Test fun reportsSupportedChangesOnceAndAgainAfterWelcome() {
    val r=ControllerModeReporter()
    for(kind in listOf("gamepad","remote")) {
      r.joined()
      for(mode in ControllerMode.entries) {
        assertEquals(payload(mode),fields(r.next(true,kind,modes,mode)))
        repeat(5) {assertNull(r.next(true,kind,modes,mode))}
      }
      r.joined();assertEquals(payload(ControllerMode.REMOTE),fields(r.next(true,kind,modes,ControllerMode.REMOTE)))
      assertNull(r.next(true,kind,modes,ControllerMode.REMOTE))
    }
  }
  @Test fun ignoresDisconnectedUnlistedAndNonControllerViewsWithoutConsumingTheReport() {
    val r=ControllerModeReporter()
    assertNull(r.next(false,"remote",modes,ControllerMode.REMOTE))
    for(kind in listOf("waiting","surface","desktop","choices",""))assertNull(r.next(true,kind,modes,ControllerMode.REMOTE))
    assertNull(r.next(true,"remote",listOf("gamepad"),ControllerMode.REMOTE))
    assertNull(r.next(true,"remote",emptyList(),ControllerMode.REMOTE))
    assertEquals(payload(ControllerMode.REMOTE),fields(r.next(true,"remote",modes,ControllerMode.REMOTE)))
  }
  @Test fun remoteLeftAndRightPayloads() {
    for(kind in listOf("gamepad","remote"))for(hand in listOf("left","right")) {
      val r=ControllerModeReporter()
      assertEquals(payload(ControllerMode.REMOTE,hand),fields(r.next(true,kind,modes,ControllerMode.REMOTE,hand)))
    }
  }
  @Test fun remoteHandSettingResendsEachChangeOnceWhileConnected() {
    val r=ControllerModeReporter()
    var hand="right"
    val events=mutableListOf<JSONObject>()
    fun report() {r.next(true,"remote",modes,ControllerMode.REMOTE,hand)?.let(events::add)}
    val setting=ControllerSetting("remote-hand","Hand","Hand",listOf("right" to "Right","left" to "Left"),{hand}) {
      hand=it;report()
    }
    report()
    setting.step(1)
    setting.set("left")
    report()
    setting.set("right")
    assertEquals(listOf(payload(ControllerMode.REMOTE,"right"),payload(ControllerMode.REMOTE,"left"),payload(ControllerMode.REMOTE,"right")),events.map(::fields))
    assertNull(r.next(false,"remote",modes,ControllerMode.REMOTE,"left"))
    r.joined()
    assertEquals(payload(ControllerMode.REMOTE,"left"),fields(r.next(true,"remote",modes,ControllerMode.REMOTE,"left")))
  }
  @Test fun otherModesKeepTheirPayloadAndIgnoreHandChanges() {
    for(mode in listOf(ControllerMode.GAMEPAD,ControllerMode.WHEEL,ControllerMode.FLIGHT)) {
      val r=ControllerModeReporter()
      assertEquals(payload(mode),fields(r.next(true,"gamepad",modes,mode,"right")))
      assertNull(r.next(true,"gamepad",modes,mode,"left"))
      r.joined()
      assertEquals(payload(mode),fields(r.next(true,"gamepad",modes,mode,"left")))
      assertEquals(payload(ControllerMode.REMOTE,"left"),fields(r.next(true,"gamepad",modes,ControllerMode.REMOTE,"left")))
    }
  }
}
