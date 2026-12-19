package controller.plus

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import java.lang.reflect.Proxy

/** Preferences and pairing secrets kept in memory; real session, store and retry handlers. */
class SessionTestContext : ContextWrapper(null) {
  private val files = mutableMapOf<String, SharedPreferences>()
  override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = files.getOrPut(name) {
    val values = mutableMapOf<String, String>()
    val editor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
      when (method.name) {
        "putString" -> { values[args!![0] as String] = args[1] as String; proxy }
        "remove" -> { values.remove(args!![0]); proxy }
        "commit" -> true
        "apply" -> null
        else -> proxy
      }
    } as SharedPreferences.Editor
    Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
      when (method.name) { "getString" -> values[args!![0]] ?: args[1]; "edit" -> editor; else -> null }
    } as SharedPreferences
  }
  fun computers(): ComputerStore {
    val secrets = object : SeatStore(this) {
      private val values = mutableMapOf<String, String>()
      override fun read(id: String) = values[id]
      override fun write(id: String, value: String?) { if (value == null) values.remove(id) else values[id] = value }
    }
    return ComputerStore(this, secrets, secrets)
  }
}
