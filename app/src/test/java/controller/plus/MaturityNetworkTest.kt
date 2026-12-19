package controller.plus

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Received data exercises the production session without opening a network or store connection. */
class MaturityNetworkTest {
  private fun call(s: ControllerSession, name: String, vararg args: Any?) = s.javaClass.declaredMethods.first {
    it.name == name && it.parameterCount == args.size
  }.apply { isAccessible = true }.invoke(s, *args)
  private fun set(s: ControllerSession, key: String, value: Any?) = s.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(s, value)
  private fun ready(s: ControllerSession) = s.javaClass.getDeclaredField("ready").apply { isAccessible = true }.getBoolean(s)
  private fun session() = SessionTestContext().let { ControllerSession(it, it.computers()) }

  @Test fun helloLabelsTheExistingMotionFormat() {
    val s = session()
    try {
      val p = Pairing("ws://127.0.0.1:49581/ws", "MATURE", "t".repeat(24), "http://127.0.0.1:49581")
      val hello = call(s, "hello", p, false) as JSONObject
      assertEquals(1, hello.getInt("motionRevision"))
      assertEquals("android", hello.getJSONObject("app").getString("platform"))
      assertEquals(BuildConfig.VERSION_NAME, hello.getJSONObject("app").getString("version"))
    } finally { s.close() }
  }

  @Test fun malformedAndFutureFramesDoNotReachTheRendererOrDisconnect() {
    val s = session(); val seen = mutableListOf<String>()
    set(s, "closed", false); set(s, "ready", true)
    s.onFrame = { type, _ -> seen.add(type) }
    try {
      for (raw in listOf("{", "[]", "null", "true", "42", "{}", "{\"v\":true,\"type\":\"view\"}",
        "{\"v\":\"1\",\"type\":\"view\"}", "{\"v\":1.5,\"type\":\"view\"}", "{\"v\":2,\"type\":\"view\"}")) call(s, "receive", raw)
      assertTrue(seen.isEmpty()); assertTrue(ready(s))
      for (type in listOf("future-extension", "view", "settings", "surface-patch")) {
        call(s, "receive", JSONObject().put("v", 1).put("type", type).put("view", false).put("set", 7).put("patch", "future").toString())
      }
      assertTrue(ready(s))
      assertTrue(seen.contains("future-extension"))
    } finally { s.close() }
  }

  @Test fun updateRefusalStopsTheSessionAndShowsTheLocalUpdateLine() {
    val s = session(); set(s, "closed", false); set(s, "ready", true)
    try {
      s.controls.buttons[0] = 1.0
      call(s, "receive", """{"v":1,"type":"error","code":"app_update_required","message":"https://untrusted.invalid"}""")
      assertFalse(ready(s))
      assertEquals("V1", s.currentStatus?.code)
      assertTrue(s.currentStatus?.text?.contains("Update Controller+") == true)
      assertFalse(s.currentStatus?.text?.contains("untrusted") == true)
      assertTrue(s.controls.buttons.all { it == 0.0 })
    } finally { s.close() }
  }
}
