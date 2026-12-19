package controller.plus

import android.content.SharedPreferences
import java.security.SecureRandom

/**
 * What a child may share with other players, for Google Play's Families rules (the app's audience
 * includes children). A typed name, typed words and drawings reach the game and the other players,
 * so before the first of them is sent the phone asks a birth year once (the month too, only when
 * the year alone cannot tell): the first time someone types their own name, or a game asks them to
 * type or draw. Never at launch, and never for a nickname ("Blue Fox"), which says nothing about
 * who is playing. Under 13 the phone sends a nickname, typing and drawing stay off until an adult
 * turns Sharing on in Settings, usage data starts off and no campaign labels are sent. The answer
 * stays on this phone and is never sent.
 */
object Sharing {
  enum class Age { UNKNOWN, CHILD, OLDER }
  const val CHILD_UNDER = 13
  const val ADULT_FROM = 18

  /**
   * Whether someone born in [year] (and [month], 1 to 12, when known) is at least [years] old in
   * [nowYear]/[nowMonth]; null when only the birth month can tell. The day is not asked, so the
   * birthday's own month counts as not yet.
   */
  fun atLeast(years: Int, year: Int, month: Int?, nowYear: Int, nowMonth: Int): Boolean? {
    val full = nowYear - year
    return when {
      full > years -> true
      full < years -> false
      month == null -> null
      else -> month < nowMonth
    }
  }

  /** A year someone could have been born in, as typed (four digits). */
  fun year(text: String, nowYear: Int): Int? = text.trim().takeIf { it.length == 4 }?.toIntOrNull()?.takeIf { it in 1900..nowYear }
  fun month(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..12 }

  private val colours = listOf("Blue", "Red", "Green", "Gold", "Silver", "Orange", "Purple", "Teal", "Coral", "Mint", "Ruby", "Amber")
  private val animals = listOf("Fox", "Owl", "Otter", "Panda", "Tiger", "Falcon", "Wolf", "Koala", "Lynx", "Shark", "Turtle", "Dragon")
  private val random = SecureRandom()
  fun nickname(): String = colours[random.nextInt(colours.size)] + " " + animals[random.nextInt(animals.size)]
  /** A nickname from the list above, or the plain "Player": nothing personal, so no answer is needed. */
  fun isNickname(name: String): Boolean {
    val words = name.trim().split(" ")
    return name.trim() == "Player" || (words.size == 2 && words[0] in colours && words[1] in animals)
  }

  /** The answer kept on this phone (prefs: birth.year, birth.month, sharing.adult, nickname). */
  class State(private val prefs: SharedPreferences, private val now: () -> Pair<Int, Int>) {
    val age: Age get() {
      val year = prefs.getInt("birth.year", 0)
      if (year == 0) return Age.UNKNOWN
      val (nowYear, nowMonth) = now()
      val month = prefs.getInt("birth.month", 0).takeIf { it in 1..12 }
      return if (atLeast(CHILD_UNDER, year, month, nowYear, nowMonth) == true) Age.OLDER else Age.CHILD
    }
    /** An adult turned Sharing on for a child. */
    val adultAllowed get() = prefs.getBoolean("sharing.adult", false)
    /** Typed names, words and drawings may go to the game and the other players. */
    val allowed get() = when (age) { Age.OLDER -> true; Age.CHILD -> adultAllowed; Age.UNKNOWN -> false }
    fun answer(year: Int, month: Int?) { prefs.edit().putInt("birth.year", year).putInt("birth.month", month ?: 0).apply() }
    fun setAdultAllowed(on: Boolean) { prefs.edit().putBoolean("sharing.adult", on).apply() }
    /** This phone's own nickname, chosen once and kept, sent in place of a typed name until it may be. */
    fun nickname(): String = prefs.getString("nickname", null)?.takeIf { isNickname(it) }
      ?: Sharing.nickname().also { prefs.edit().putString("nickname", it).apply() }
    /** The name the game and other players get for a saved [name]. */
    fun shown(name: String?): String {
      val saved = name?.trim()?.takeIf { it.isNotEmpty() } ?: return "Player"
      return if (isNickname(saved) || allowed) saved else nickname()
    }
  }
}
