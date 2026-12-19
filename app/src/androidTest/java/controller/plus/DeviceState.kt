package controller.plus

import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Context
import java.io.FileInputStream

/**
 * What a runner changes on the device, read before it starts and put back when it ends, even when
 * it fails: display size and density, rotation, animation scales, sound settings, media volume
 * and the app's own stored settings. A disposable emulator then stays as its owner left it.
 */
internal class DeviceState(private val test: Instrumentation, private val preferences: List<String> = emptyList()) {
  private fun shell(command: String) = test.uiAutomation.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }.trim()
  private val settings = listOf("global" to "animator_duration_scale", "global" to "transition_animation_scale", "global" to "window_animation_scale",
    "system" to "accelerometer_rotation", "system" to "user_rotation", "system" to "sound_effects_enabled", "secure" to "immersive_mode_confirmations")
  private val savedSettings = settings.associateWith { (table, key) -> shell("settings get $table $key") }
  private val size = Regex("Override size: (\\d+x\\d+)").find(shell("wm size"))?.groupValues?.get(1)
  private val density = Regex("Override density: (\\d+)").find(shell("wm density"))?.groupValues?.get(1)
  private val rotation = shell("wm user-rotation").lines().firstOrNull()?.trim()?.takeIf { Regex("free|lock [0-3]").matches(it) }
  // Android 14 and later name the volume tool `cmd media_session`; older images have `media`.
  private val volumeTool = listOf("cmd media_session", "media").firstOrNull { Regex("volume is \\d+").containsMatchIn(shell("$it volume --stream 3 --get")) }
  private val volume = volumeTool?.let { Regex("volume is (\\d+)").find(shell("$it volume --stream 3 --get"))?.groupValues?.get(1) }
  /** Every settings file the app has now (the named ones even when empty): runs also create files of their own. */
  private fun preferenceFiles() = (java.io.File(test.targetContext.dataDir, "shared_prefs").list().orEmpty().filter { it.endsWith(".xml") }.map { it.removeSuffix(".xml") }).toSet()
  private val existing = preferenceFiles()
  private val savedPreferences = (existing + preferences).associateWith { name -> test.targetContext.getSharedPreferences(name, Context.MODE_PRIVATE).all.toMap() }

  /** What [restore] puts back, for a runner's report. */
  val summary get() = "size ${size ?: "default"}, density ${density ?: "default"}, rotation ${rotation ?: "unknown"}, " +
    savedSettings.entries.joinToString { "${it.key.second} ${it.value}" } + ", media volume ${volume ?: "unknown"}, settings files ${existing.sorted().joinToString().ifEmpty { "none" }}"

  fun restore() {
    runCatching { test.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE) }
    rotation?.let { shell("wm user-rotation $it") }
    for ((setting, value) in savedSettings) {
      val (table, key) = setting
      shell(if (value.isEmpty() || value == "null") "settings delete $table $key" else "settings put $table $key $value")
    }
    shell(if (size != null) "wm size $size" else "wm size reset")
    shell(if (density != null) "wm density $density" else "wm density reset")
    if (volumeTool != null && volume != null) shell("$volumeTool volume --stream 3 --set $volume")
    for ((name, values) in savedPreferences) {
      val editor = test.targetContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
      for ((key, value) in values) when (value) {
        is String -> editor.putString(key, value)
        is Boolean -> editor.putBoolean(key, value)
        is Int -> editor.putInt(key, value)
        is Long -> editor.putLong(key, value)
        is Float -> editor.putFloat(key, value)
        is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
      }
      editor.commit()
      if (name !in existing) test.targetContext.deleteSharedPreferences(name)
    }
    // Files the run created (a joined seat, a settings group it touched) go again.
    for (name in preferenceFiles() - savedPreferences.keys) { test.targetContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit(); test.targetContext.deleteSharedPreferences(name) }
  }
}
