package controller.plus

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class GameFeedbackTest {
  @Test fun shortRumblesDoNotRenewUntilQuiet() {
    val gate = GameRumbleGate()
    assertTrue(gate.allow(0,115.0,0.6))
    for (tick in 1..360) assertFalse(gate.allow(tick * 2000L / 360,115.0,0.6))
    assertTrue(gate.allow(2010,170.0,1.0))
    assertTrue(gate.allow(2020,0.0,0.0))
    assertTrue(gate.allow(2030,95.0,0.4))
    assertTrue(gate.allow(2300,95.0,0.4))
    assertTrue(gate.allow(2310,250.0,0.4))
    assertTrue(gate.allow(2435,250.0,0.4))
  }
  private fun prefs(initial: Map<String,Boolean> = emptyMap()): SharedPreferences {
    val values=initial.toMutableMap()
    val editor=Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences.Editor::class.java)) {p,m,a->
      when(m.name) {
        "putBoolean"->{values[a!![0] as String]=a[1] as Boolean;p}
        "apply"->null
        "commit"->true
        else->p
      }
    } as SharedPreferences.Editor
    return Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences::class.java)) {_,m,a->
      when(m.name) {"getBoolean"->values[a!![0]]?:a[1];"edit"->editor;else->null}
    } as SharedPreferences
  }
  @Test fun freshInstallEnablesBothGameChannels() {
    val settings=GameFeedbackPreferences(prefs())
    assertTrue(settings.vibration);assertTrue(settings.sound)
  }
  @Test fun oldOffSettingsMigrateOnceAndLaterChoicesSurviveRelaunch() {
    val storage=prefs(mapOf("sound" to false,"vibration" to false))
    val settings=GameFeedbackPreferences(storage)
    assertTrue(settings.sound);assertTrue(settings.vibration)
    settings.sound=false;settings.vibration=false
    val relaunched=GameFeedbackPreferences(storage)
    assertFalse(relaunched.sound);assertFalse(relaunched.vibration)
  }
  private fun view(title:String="Racket",vararg feedback:Any)=JSONObject().put("kind","remote").put("title",title).put("feedback",JSONArray(feedback.toList()))
  @Test fun hintsWarnOnlyForDisabledChannelsAndOnlyOncePerGame() {
    val warnings=GameFeedbackWarnings()
    assertEquals("RUMBLE IS OFF\nMENU > SOUND AND VIBRATION TO TURN ON",warnings.view(view("Racket","rumble","sound"),false,true))
    assertNull(warnings.view(view("Racket","rumble","sound"),false,true))
    assertEquals("SOUND IS OFF\nMENU > SOUND AND VIBRATION TO TURN ON",warnings.view(view("Racket","rumble","sound"),false,false))
    assertNotNull(warnings.view(view("Plane","rumble"),false,false))
    assertNull(warnings.view(view("Racket","rumble","sound"),false,false))
    warnings.reset()
    assertNotNull(warnings.view(view("Racket","rumble"),false,true))
  }
  @Test fun optionalHintsAreStrictAndDoNotWarnForAvailableFeedback() {
    val warnings=GameFeedbackWarnings()
    assertNull(warnings.view(JSONObject().put("kind","gamepad"),false,false))
    assertNull(warnings.view(view("Racket",7,"unknown","RUMBLE",JSONObject()),false,false))
    assertNull(warnings.view(view("Racket","sound","rumble"),true,true))
    assertNull(warnings.view(view("Waiting","sound").put("kind","waiting"),false,false))
    assertEquals("RUMBLE IS OFF\nSOUND IS OFF\nMENU > SOUND AND VIBRATION TO TURN ON",warnings.view(view("Racket","sound","rumble"),false,false))
  }
  @Test fun actualCuesCoverOldGamesWithoutRepeatingHintWarnings() {
    val warnings=GameFeedbackWarnings()
    assertNull(warnings.cue(false,false,false,false))
    assertNotNull(warnings.cue(true,false,false,false))
    assertNull(warnings.cue(true,false,false,false))
    assertNotNull(warnings.cue(false,true,false,false))
    assertNull(warnings.cue(true,true,false,false))
  }
  @Test fun surfacePhaseChangesShareTheGameWarning() {
    val warnings=GameFeedbackWarnings()
    fun surface(id:String)=view("","sound").put("kind","surface").put("surface",JSONObject().put("id",id))
    assertNotNull(warnings.view(surface("ink/draw"),true,false))
    assertNull(warnings.view(surface("ink/guess"),true,false))
    assertNotNull(warnings.view(surface("vault/dials"),true,false))
  }
}
