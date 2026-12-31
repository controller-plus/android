package controller.plus

import org.json.JSONObject

/**
 * How the four face buttons are marked: A at the bottom, B at the bottom, or the four shapes.
 * The ids are the stored choice, the settings value and a view's `labels`.
 */
enum class FaceLabelSet(val id: String) {
  STANDARD("standard"), CLASSIC("classic"), PLAYSTATION("playstation");
  /** Menus confirm with the bottom button unless B is printed there. */
  val confirmsAtBottom get() = this != CLASSIC
  companion object {
    fun of(id: String?) = entries.firstOrNull { it.id == id }
    /**
     * The player's own choice wins. Follow the game ("auto") takes what the game or computer
     * suggests in its view; anything unknown counts as classic, as it always has.
     */
    fun active(preference: String?, suggested: String?): FaceLabelSet =
      of(preference) ?: if (preference == "auto") of(suggested) ?: CLASSIC else CLASSIC
  }
}

/** The four shapes, each standing for the gamepad button that the letter beside it names. */
enum class FaceShape(val title: String) {
  CROSS("Cross"), CIRCLE("Circle"), SQUARE("Square"), TRIANGLE("Triangle");
  /** The shape's name in the player's language, for words on screen and screen readers. */
  val shown get() = when (this) { CROSS -> tr("Cross"); CIRCLE -> tr("Circle"); SQUARE -> tr("Square"); TRIANGLE -> tr("Triangle") }
  companion object {
    fun of(letter: String) = when (letter) { "A" -> CROSS; "B" -> CIRCLE; "X" -> SQUARE; "Y" -> TRIANGLE; else -> null }
  }
}

/** What one face button shows: a letter or word, or one of the four shapes. */
data class FaceLegend(val text: String?, val shape: FaceShape?) {
  /** A game's word such as PRIZE, printed smaller than a letter or a short name such as L2. */
  val isWord get() = shape == null && letters > 2
  /** How many letters it has. An emoji is one. */
  val letters get() = text.orEmpty().let { it.codePointCount(0, it.length) }
  /** The button's name in words. A shape is never spelled with a typed symbol. */
  val name get() = shape?.title ?: text.orEmpty()
  /** Spoken by TalkBack: "Button A", or the shape's own name. */
  val spokenName get() = shape?.shown ?: tr("Button {0}", text.orEmpty())
  /** The name in words as shown: a shape's name translated, a letter or a game's word as written. */
  val shownName get() = shape?.shown ?: text.orEmpty()
  companion object {
    fun text(value: String) = FaceLegend(value, null)
    fun shape(value: FaceShape) = FaceLegend(null, value)
    /**
     * A key's own word or letter. With shapes shown, the letters A, B, X and Y become shapes;
     * anything else (a game's word, L2, OFF) stays as written.
     */
    fun of(label: String, set: FaceLabelSet) =
      (if (set == FaceLabelSet.PLAYSTATION) FaceShape.of(label) else null)?.let { shape(it) } ?: text(label)
  }
}

/** Validated in standard gamepad button order: south, east, west, north. */
object FaceButtonLabels {
  private val faces = listOf("face.south", "face.east", "face.west", "face.north")
  /** The Button letters setting: the stored values, in menu order, with the names shown. */
  val options = listOf("auto" to "Follow the game", "standard" to "A at the bottom (Xbox style)",
    "classic" to "B at the bottom (Nintendo style)", "playstation" to "Shapes (PlayStation style)")
  /** Letters the computer or game sets (a computer that swaps A and B) say what each button now
   *  sends, so they win over the player's own lettering. A game can also use words of up to eight
   *  characters from A to Z, digits, spaces and hyphens, exactly as in the browser. */
  fun from(view: JSONObject): List<String>? {
    if (view.optString("kind") != "gamepad") return null
    val labels = view.optJSONObject("faceLabels") ?: return null
    return faces.map { labels.opt(it) }.takeIf { values -> values.all { it is String && it.matches(Regex("[A-Z0-9][A-Z0-9 -]{0,7}")) } }
      ?.mapNotNull { it as? String }
  }
  fun letter(index: Int, standard: Boolean, labels: List<String>?, menu: Boolean = false) =
    (if (menu) null else labels)?.getOrNull(index) ?: (if (standard) listOf("A", "B", "X", "Y") else listOf("B", "A", "Y", "X"))[index]
  /**
   * What the button at a standard index (0 bottom, 1 right, 2 left, 3 top) shows. Letters the
   * computer or game sets are the standard gamepad's letters; with shapes shown each of them is
   * drawn as its shape. Menus use the player's own marking, never the game's.
   */
  fun legend(index: Int, set: FaceLabelSet, labels: List<String>?, menu: Boolean = false): FaceLegend {
    val own = (if (menu) null else labels)?.takeIf { it.size == 4 }?.get(index)
    if (set == FaceLabelSet.PLAYSTATION) return FaceLegend.of(own ?: listOf("A", "B", "X", "Y")[index], set)
    return FaceLegend.text(own ?: (if (set == FaceLabelSet.STANDARD) listOf("A", "B", "X", "Y") else listOf("B", "A", "Y", "X"))[index])
  }
  /** What a gamepad prints on the buttons at the standard indices 4 to 9, in the player's language. */
  fun printed(index: Int) = when (index) { 4 -> "L"; 5 -> "R"; 6 -> "L2"; 7 -> "R2"; 8 -> tr("SELECT"); 9 -> tr("START"); else -> "" }
  /** A game can name Flight's guarded key. With no full set, keep the translated FIRE key. */
  fun flightAction(set: FaceLabelSet, labels: List<String>?): FaceLegend? =
    if (labels?.size == 4) legend(0, set, labels) else null

  /** The names of the Remote's two keys (its main key and the second one): A and B, or Cross and
   *  Circle when the buttons show shapes. */
  fun menuKeys(set: FaceLabelSet) = if (set == FaceLabelSet.PLAYSTATION) FaceShape.CROSS.title to FaceShape.CIRCLE.title else "A" to "B"
  /** A key name from [menuKeys] as words on screen: a shape's name translated, a letter as it is. */
  fun shownKey(name: String) = FaceShape.entries.firstOrNull { it.title == name }?.shown ?: name
  /** The standard index (0 bottom, 1 right) of the key that accepts in a menu and plays from the
   *  home: the bottom one, unless B is printed there. */
  fun acceptIndex(set: FaceLabelSet) = if (set.confirmsAtBottom) 0 else 1

  /** Theme colours run clockwise from the top. Standard buttons start at the bottom. */
  private val positions = intArrayOf(2, 1, 3, 0)
  fun colourPosition(index: Int) = positions[index]
  /**
   * What the console's two keys show while a menu is open (Kaan, 18 Dec 2026: "don't have X O -
   * have YES / BACK etc."): the key that accepts is the green check key, the other the red back
   * key, whatever the buttons show in a game. Null for the keys a menu does not use.
   */
  fun menuIcon(index: Int, set: FaceLabelSet): MenuKeyIcon? = when (index) {
    acceptIndex(set) -> MenuKeyIcon.CONFIRM
    1 - acceptIndex(set) -> MenuKeyIcon.BACK
    else -> null
  }
}
