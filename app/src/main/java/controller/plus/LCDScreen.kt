package controller.plus

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A menu shown on the controller's LCD. Up and down pick a row; left and right change a choice.
 * The green check key (or START) accepts a choice and moves on, or opens a row that is not a
 * choice; the red back key goes back. Touch picks.
 */
class LCDMenu(
  var title: String,
  var rows: List<Row>,
  var footer: String? = null,
  /** The menu's identity in English ("Menu"); its title is what the glass shows. */
  val key: String = title,
  var back: (() -> Unit)? = null,
) {
  /** A question with its answers: no count beside it, and no OPEN beside an answer. */
  var asks = false
  /** The main menu's first page, whose bar shows the app's version. */
  var isMain = false
  enum class Tone { NORMAL, PRIMARY, DANGER, PRO }
  class Row(
    val title: String,
    val value: (() -> String)? = null,
    val tone: Tone = Tone.NORMAL,
    val help: String? = null,
    /** Only left and right change a choice. A and START accept its value. */
    val adjustable: Boolean = value != null,
    val setting: ControllerSetting? = null,
    /** The row's identity in English ("Shape"): sections, the cursor's place and lookups use it;
     *  [title] is what the glass shows, in the player's language. */
    val key: String = title,
    val action: (Int) -> Unit,
  ) {
    var section = ""; var swatches: (() -> List<Int>)? = null; var selectedSwatch: (() -> Int)? = null
    /** One colour before the value (a look's colour slot). */
    var swatch: (() -> Int)? = null
    /** A colour bar in the value's place: its colours left to right and where the choice is, 0 to 1. */
    var bar: (() -> Pair<List<Int>, Float>)? = null
    /** Holding left or right keeps stepping, faster after a while (the colour bars). */
    var repeats = false
    /** What the glass shows for [title] when it is or holds a computer's name: the app's words
     *  and the name by the name rule ([L10n.namePart]). [title] stays what TalkBack reads. */
    var titleParts: List<L10n.Part>? = null
    /** The value is the player's own name: the phone's language ([L10n.playerCapitals]). */
    var valueIsPlayerName = false
    /** The row is a game's ([LCDMenu.of]): its words keep English capitals. */
    var fromGame = false
    val shownTitle get() = if (fromGame) L10n.englishCapitals(title) else titleParts?.let { L10n.upper(it) } ?: L10n.upper(title)
    fun shownValue(): String? = value?.invoke()?.let { if (fromGame) L10n.englishCapitals(it) else if (valueIsPlayerName) L10n.playerCapitals(it) else L10n.upper(it) }
  }
  /** The title is a computer's name: capitals by the name rule ([L10n.nameCapitals]). */
  var titleIsName = false
  /** The title is a game's own word: English capitals. */
  var titleFromGame = false
  val shownTitle get() = if (titleFromGame) L10n.englishCapitals(title) else if (titleIsName) L10n.nameCapitals(title) else L10n.upper(title)
  /**
   * A game's own list ([of]): told the row a finger picked. The game owns the list and the chosen row,
   * so the arrows and the check key go to the game and the cursor here only follows it.
   */
  var onRow: ((Int) -> Unit)? = null
  val fromGame get() = onRow != null
  /** A finger picked a row of a game's list: it shows chosen at once and the game is told. The game
   *  answers with its next view. */
  fun pick(index: Int): Boolean {
    val told = onRow ?: return false
    if (index !in rows.indices) return false
    cursor = index
    told(index)
    return true
  }
  /**
   * The foot of the screen names the two keys by drawing them: the green accept key with its check
   * mark and the red back key with its arrow, whatever the buttons show in a game (Kaan, 18 Dec
   * 2026: "on the green one a confirm icon - on the red one a back / cancel icon"). A list on
   * shelves (the finishes) says that left and right jump a shelf.
   */
  val navigationPieces: List<LCDPiece> get() {
    // A game's list has nothing to change sideways, and its check key is OK as on the game's screen.
    if (fromGame) return listOf(LCDPiece.Words("▲︎▼︎ " + tr("MOVE") + "   "), LCDPiece.Key(LCDKey.menu(MenuKeyIcon.CONFIRM)), LCDPiece.Words(tr("OK") + "   "),
      LCDPiece.Key(LCDKey.menu(MenuKeyIcon.BACK)), LCDPiece.Words(tr("BACK")))
    val adjustable = rows.any { it.adjustable }
    val move = "▲︎▼︎ " + tr("MOVE") + "   "
    val lead = if (shelfNavigation) move + "◀︎▶︎ " + tr("SHELF") + "   " else if (adjustable) move + "◀︎▶︎ " + tr("CHANGE") + "   " else move
    val accept = (if (shelfNavigation || !adjustable) tr("CHOOSE") else tr("OK")) + "   "
    return listOf(LCDPiece.Words(lead), LCDPiece.Key(LCDKey.menu(MenuKeyIcon.CONFIRM)), LCDPiece.Words(accept),
      LCDPiece.Key(LCDKey.menu(MenuKeyIcon.BACK)), LCDPiece.Words(tr("BACK")))
  }
  /** The selected row's help, or how to open a row, naming the green key the way the foot does. A
   *  game's row without one says nothing. */
  val help get() = rows.getOrNull(cursor)?.help ?: if (fromGame) "" else tr("Choose a row, then press OK.")
  /** What a screen reader says of a row. In a game's list its help is part of it: the glass shows only the
   *  chosen row's. */
  fun spokenRow(index: Int) = rows[index].let { row ->
    "${index + 1}. " + listOfNotNull(row.title, row.value?.invoke(), row.help?.takeIf { fromGame }).joinToString(", ")
  }
  /** The hint as text, each key as its mark: "▲︎▼︎ MOVE   ◀︎▶︎ CHANGE   ✓ OK   ↩ BACK". */
  val navigationHint get() = LCDPiece.text(navigationPieces)
  /**
   * A long list in sections (the finishes on their shelves): left and right jump to the first
   * row of the previous or next section instead of changing a choice.
   */
  var shelfNavigation = false
  /**
   * Told the row whenever the highlight lands on another one, however it got there (the D-pad,
   * a touch, a drag, TalkBack): a list that previews what is highlighted.
   */
  var onHighlight: ((Int) -> Unit)? = null
  var cursor = 0
    set(value) { if (field != value) { field = value; onHighlight?.invoke(value) } }
  fun moveShelf(delta: Int): Boolean {
    if (!shelfNavigation || cursor !in rows.indices) return false
    val starts = rows.indices.filter { it == 0 || rows[it].section != rows[it - 1].section }
    val shelf = starts.indexOfLast { it <= cursor }.coerceAtLeast(0)
    val next = starts[Math.floorMod(shelf + if (delta < 0) -1 else 1, starts.size)]
    if (next == cursor) return false
    cursor = next
    return true
  }

  fun move(delta: Int): Boolean {
    if (rows.isEmpty()) return false
    val next = ((cursor + delta) % rows.size + rows.size) % rows.size
    if (next == cursor) return false
    cursor = next
    return true
  }

  /** Accept a choice unchanged and move down; open any other row. */
  fun confirm(beforeAction: () -> Unit = {}): Boolean {
    val row = rows.getOrNull(cursor) ?: return false
    return if (row.adjustable) move(1) else perform(row, 1, beforeAction)
  }

  fun adjust(delta: Int, beforeAction: () -> Unit = {}): Boolean {
    if (shelfNavigation) return moveShelf(delta)
    val row = rows.getOrNull(cursor)?.takeIf { it.adjustable } ?: return false
    return perform(row, delta, beforeAction)
  }

  /** A tap selects a row; the screen handles a second tap on the selected row. */
  fun choose(index: Int, beforeAction: () -> Unit = {}): Boolean {
    val row = rows.getOrNull(index) ?: return false
    cursor = index
    return true
  }

  private fun perform(row: Row, delta: Int, beforeAction: () -> Unit): Boolean {
    beforeAction()
    row.action(delta)
    return true
  }

  companion object {
    /** A game's open list on the glass, with the row the game has chosen. A tap on a row is told to [onRow]. */
    fun of(game: GameMenu, onRow: (Int) -> Unit) = LCDMenu(game.title ?: tr("Menu"), game.rows.map { row ->
      Row(row.label, value = row.value?.let { value -> { value } }, help = row.help, adjustable = false) {}.apply { fromGame = true }
    }).apply {
      titleFromGame = game.title != null
      cursor = game.at
      this.onRow = onRow
    }
  }
}

/**
 * A key drawn on the glass where the LCD names one (Kaan, 18 Dec 2026: "it says A to play on
 * COMPUTER_NAME - it should say X - and maybe have that digit coloured on the LCD"): a small
 * picture of the key itself, its cap colour printed under the glass and its own letter, shape or
 * icon in its own ink, so the glass never names a key the controller does not show.
 */
data class LCDKey(val cap: Int, val ink: Int, val legend: FaceLegend? = null, val icon: MenuKeyIcon? = null) {
  /** The key's name in words, for screen readers: "Cross", "A", "OK". */
  val name get() = icon?.shown ?: legend?.shownName.orEmpty()
  /** How the key is written where text stands for it (tests, logs): its letter or word, the
   *  shape's symbol, or the icon's mark. Never drawn as a character. */
  val token get() = icon?.token ?: legend?.shape?.let { SHAPE_TOKENS.getValue(it) } ?: legend?.text.orEmpty().uppercase()
  companion object {
    /** A menu key: the green check key or the red back key, white marks in every finish. */
    fun menu(icon: MenuKeyIcon) = LCDKey(icon.cap, Color.WHITE, icon = icon)
    private val SHAPE_TOKENS = mapOf(FaceShape.CROSS to "✕", FaceShape.CIRCLE to "○", FaceShape.SQUARE to "□", FaceShape.TRIANGLE to "△")
  }
}

/** A line on the glass: words, with key pictures among them. */
sealed class LCDPiece {
  data class Words(val text: String) : LCDPiece()
  data class Key(val key: LCDKey) : LCDPiece()
  companion object {
    /** The line as text, a key as its token: "✓ OK". */
    fun text(pieces: List<LCDPiece>) = pieces.joinToString("") { if (it is Key) it.key.token + " " else (it as Words).text }
    /** The same line laid out for a right-to-left language: read from the right, each key still
     *  before its word, the gaps kept as pieces of their own so no word's spaces change sides. */
    fun mirrored(pieces: List<LCDPiece>): List<LCDPiece> = pieces.flatMap { piece ->
      if (piece !is Words) listOf(piece) else {
        val core = piece.text.trim(); val before = piece.text.substring(0, piece.text.indexOf(core).coerceAtLeast(0))
        val after = piece.text.substring(before.length + core.length)
        listOfNotNull(before.takeIf { it.isNotEmpty() }?.let(::Words), core.takeIf { it.isNotEmpty() }?.let(::Words), after.takeIf { it.isNotEmpty() }?.let(::Words))
      }
    }.reversed()
  }
}

/**
 * What the LCD says when there is nothing to play yet: a few big words, and a steady arrow at the
 * key to press (Kaan, 18 Dec 2026: "the LCD font being too small"). It replaces the old pairing
 * list; the MENU key opens everything else.
 */
class LCDPrompt(
  val title: String,
  val detail: String = "",
  /** A last, smaller line (a remembered computer: "PLAY ON STUDIO MAC"). */
  val footer: String = "",
  /** Whether the footer starts with a picture of the key that does it (the controller showing the
   *  glass draws its own key: A, or Cross with shapes; FIRE on the flight; the Remote's main key). */
  val footerKey: Boolean = false,
  /** Whether an arrow points out of the glass at SCAN QR (the controller says where it is). */
  val pointsAtScanKey: Boolean = false,
  val pointsAtPracticeKey: Boolean = false,
  /** The title is a game's or computer's name: capitals by the name rule ([L10n.nameCapitals]). */
  val titleIsName: Boolean = false,
  /** What the glass shows for [footer] when it holds a computer's name: the app's words and the
   *  name by the name rule ([L10n.namePart]). [footer] stays what TalkBack reads. */
  val footerParts: List<L10n.Part>? = null,
  /** Tapping the words does what the key does. */
  val action: (() -> Unit)? = null,
) {
  /** Above or below the LCD at a fraction of its width, or beside it. */
  sealed class Toward {
    object None : Toward()
    data class Down(val x: Float) : Toward()
    data class Up(val x: Float) : Toward()
    object Left : Toward()
    object Right : Toward()
  }
  /** What a screen reader hears, with [key] (the key the footer draws) named before the footer:
   *  "Scan QR code, on your game or computer, Cross: play on Studio Mac". */
  fun spoken(key: LCDKey? = null): String {
    val last = if (footer.isNotEmpty() && footerKey && key != null) key.name + ": " + footer else footer
    return listOf(title, detail, last).filter { it.isNotEmpty() }.joinToString(", ")
  }
  override fun equals(other: Any?) = other is LCDPrompt && other.title == title && other.detail == detail &&
    other.footer == footer && other.footerKey == footerKey && other.pointsAtScanKey == pointsAtScanKey && other.pointsAtPracticeKey == pointsAtPracticeKey &&
    other.titleIsName == titleIsName && other.footerParts == footerParts
  override fun hashCode() = listOf(title, detail, footer, footerKey, pointsAtScanKey, pointsAtPracticeKey, titleIsName, footerParts).hashCode()
}

/**
 * The main menu's title bar also shows the app's version, so it is seen without scrolling or
 * opening a row: the title and the place ("MENU 3/12") from the start of the bar, a smaller
 * "v1.21.2" at its end (mirrored right to left). Other menus keep their centred title.
 */
internal object MenuBar {
  /** Read once: [AppVersion.name] is a build constant, so drawing never looks it up again. */
  val versionTag: String by lazy { "v" + AppVersion.name }
  /** The main menu's first page, never one of its lists or a computer that happens to be called "Menu". */
  fun showsVersion(m: LCDMenu) = m.isMain
  /** What a screen reader adds after the main menu's row, in the existing "Version" words. */
  fun spoken(versionWord: String) = versionWord + " " + AppVersion.name
  /**
   * The title slot and the version slot across a bar from [left] to [right], as start to end
   * pairs. The version takes its measured [versionWidth], at most 40 % of the bar, so a long
   * translated title keeps most of the room and shrinks inside its own slot instead of meeting
   * the version.
   */
  fun slots(left: Float, right: Float, versionWidth: Float, gap: Float, rtl: Boolean): Pair<Pair<Float, Float>, Pair<Float, Float>> {
    val vw = min(versionWidth, (right - left) * .4f)
    return if (rtl) (left + vw + gap to right) to (left to left + vw)
    else (left to right - vw - gap) to (right - vw to right)
  }
}

/** The wide display of a game's own wheel or flight stick, in numbers (the browser's paintDashReadout):
 *  one, two or three lines, the first the largest. */
internal object DashReadout {
  /** The room kept free at each side, as a share of the glass's width. */
  const val PAD = .035f
  private val shares = listOf(floatArrayOf(1f), floatArrayOf(.6f, .4f), floatArrayOf(.4f, .3f, .3f))
  private val most = listOf(floatArrayOf(.62f), floatArrayOf(.74f, .66f), floatArrayOf(.72f, .7f, .7f))
  /** The lines as drawn: at most three of twenty letters, without the space round them and without
   *  empty ones at the end. */
  fun rows(lines: List<String>) = lines.take(3).map { it.take(20).trim() }.dropLastWhile { it.isEmpty() }
  private val meter = Regex("(.+) \\[[#-]+]")
  /** The game's lines without a meter that a big button beside them shows as its ring already. Older phones
   *  have no ring, so games send the boost as a line too: "BOOST [####------]". */
  fun beside(cockpit: Cockpit?, charge: Map<Int, Double>?, lines: List<String>?): List<String>? {
    val rings = cockpit?.all.orEmpty().filter { it.look == CockpitButton.Look.BOOST && charge?.get(it.index) != null }
    val left = lines?.filter { line -> meter.matchEntire(line.trim())?.let { m -> rings.none { it.label.equals(m.groupValues[1], ignoreCase = true) } } ?: true }
    // A game that sent nothing else gets the phone's own readout and not an empty glass.
    return left?.takeIf { it.isNotEmpty() || lines.isEmpty() }
  }
  /** Line [i]'s share of the glass's height, of [count] lines. */
  fun share(count: Int, i: Int) = shares[count - 1][i]
  /** Its letters at most, as a share of its row. */
  fun most(count: Int, i: Int) = most[count - 1][i]
  /** The letters' size: [base], or smaller until the line is no wider than [room]. */
  fun size(base: Float, room: Float, width: (Float) -> Float): Float {
    var size = base
    repeat(4) { val wide = width(size); if (wide <= room) return size; size *= room / wide * .99f }
    return size
  }
}

/**
 * A finger on a game's list. It picks the row it went down on if it lifts there, and only while the list is
 * still the same: the same rows in the same places. A value, a help text or the cursor may have changed.
 */
internal class RowTap {
  private var row = -1
  private var began: Any? = null
  fun down(row: Int, titles: List<String>, scroll: Int) { this.row = row; began = titles to scroll }
  fun cancel() { row = -1 }
  /** The row that was picked, or null. */
  fun up(row: Int, titles: List<String>, scroll: Int): Int? =
    this.row.takeIf { it >= 0 && it == row && began == titles to scroll }.also { cancel() }
}

/** How large a menu's help is: all of it stands in its room, however long the game wrote it. */
internal object HelpSize {
  /** [size], or as many [step]s less as it takes until its [height] keeps to the [room]. */
  fun fit(size: Float, step: Float, room: Float, height: (Float) -> Float): Float {
    var s = size
    while (s > step && height(s) > room) s -= step
    return s
  }
}

/** The player line's words and capitals, apart from the view so JVM tests can check them. */
internal object PlayerLine {
  /** [player] as the glass shows it: by the name rule when it [isName] (a name from elsewhere, or
   *  this phone's nickname), otherwise in the phone's language (the app's words, the player's own
   *  name: [L10n.playerPart]). */
  fun capitals(player: String, isName: Boolean) = if (isName) L10n.nameCapitals(player) else L10n.upper(player)
  /** The Remote's line: the game's [label] for the player, else the player's [name] (Player when
   *  there is none), with the player number while [playing]; and whether it takes the name rule
   *  (the game's label, or the nickname). The player's own name follows the phone's language. */
  fun remote(label: String?, name: String, playing: Boolean, playerId: String): Pair<String, Boolean> {
    if (label != null) return label to true
    val shown = name.ifEmpty { tr("Player") }
    return (if (playing) shown + " · P" + playerId.removePrefix("p") else shown) to Sharing.isNickname(name)
  }
}

/**
 * The LCD built into the controller: in-game status, messages and menus, in pixel type. Touches
 * reach it through the pad ([touch]), so a thumb on the D-pad and one on the screen never fight
 * over the same gesture.
 */
class LCDScreen(context: Context) : View(context) {
  data class Style(val back: Int, val ink: Int, val glow: Boolean)

  var style = Style(Colors.hex("#a9b88d"), Colors.hex("#1f3020"), false)
    set(value) { field = value; invalidate() }
  var player = tr("PLAYER")
    set(value) { if (field != value) { field = value; invalidate(); announce() } }
  /** The player line is a name from elsewhere (a game's label for the player, the computer's) or
   *  the phone's nickname: capitals by the name rule ([L10n.nameCapitals]). Otherwise it is the
   *  app's words or the player's own name, in the phone's language ([L10n.playerPart]). */
  var playerIsName = false
    set(value) { if (field != value) { field = value; invalidate() } }
  private val shownPlayer get() = PlayerLine.capitals(player, playerIsName)
  var connection = ""
    set(value) { if (field != value) { field = value; invalidate(); announce() } }
  var hint = ""
    set(value) { if (field != value) { field = value; invalidate(); announce() } }
  /** The hint is the computer's or game's own words: English capitals, as sent. */
  var hintFromGame = false
    set(value) { if (field != value) { field = value; invalidate() } }
  private val shownHint get() = if (hintFromGame) L10n.englishCapitals(hint) else L10n.upper(hint)
  var menu: LCDMenu? = null
    set(value) { field = value; scroll = 0; hold(0); invalidate(); announce() }
  /** The list a game has open ([LCDMenu.of]). The app's own menu covers it and leaves it waiting. */
  var gameMenu: LCDMenu? = null
    set(value) {
      if (field === value) return
      if (value == null) rowTap.cancel()
      field = value; invalidate(); announce()
    }
  /** The list on the glass now: the app's menu, or else the game's. */
  val shownMenu get() = menu ?: gameMenu
  /**
   * Holding left or right on a bar keeps stepping it: the first repeat after a moment, then
   * quickly, and five steps at a time once held a while ([LookColour.REPEAT_DELAY]). 0 lets go.
   */
  fun hold(delta: Int) {
    removeCallbacks(repeatStep); repeatDelta = 0
    val m = menu ?: return
    if (delta == 0 || m.rows.getOrNull(m.cursor)?.repeats != true) return
    repeatDelta = delta; repeatSince = android.os.SystemClock.uptimeMillis()
    postDelayed(repeatStep, LookColour.REPEAT_DELAY)
  }
  private var repeatDelta = 0
  private var repeatSince = 0L
  private val repeatStep = object : Runnable {
    override fun run() {
      val m = menu; val row = m?.rows?.getOrNull(m.cursor)
      if (repeatDelta == 0 || row?.repeats != true) { hold(0); return }
      val fast = android.os.SystemClock.uptimeMillis() - repeatSince >= LookColour.REPEAT_AFTER
      row.action(repeatDelta * if (fast) LookColour.REPEAT_FAST else 1)
      invalidate()
      postDelayed(this, LookColour.REPEAT_EVERY)
    }
  }
  /** The home's big words (when no menu, message or practice game is on the glass). */
  var prompt: LCDPrompt? = null
    set(value) { val changed = field != value; field = value; if (changed) { invalidate(); announce() } }
  /** Where SCAN QR sits on the controller this glass is set in, asked when the words are drawn
   *  (after the controller has laid itself out). */
  var scanKeyDirection: (() -> LCDPrompt.Toward)? = null
  var practiceKeyDirection: (() -> LCDPrompt.Toward)? = null
  /** The key that plays on the last computer from the home, as the controller this glass is set
   *  in paints it (asked when the words are drawn and spoken). */
  var homeKey: (() -> LCDKey?)? = null
  /** The controller's marking changed: the key pictures redraw and screen readers hear the new names. */
  fun keysChanged() { invalidate(); announce() }
  /** The selected row's help, or how to open a row (see [LCDMenu.help]). */
  fun menuHelp(m: LCDMenu) = m.help
  /**
   * A live readout drawn as segmented bars (the wheel's steering and pedals, the flight's
   * attitude and throttle), shown instead of the status lines; messages and menus still win.
   */
  data class Gauge(val label: String, /** -1..1 when signed (a centre notch), 0..1 otherwise. */ val value: Double, val signed: Boolean = false)
  var gauges: List<Gauge>? = null
    set(value) { if (field != value) { field = value; invalidate() } }
  /** Game text replaces gauges/status. Menus and local messages still take priority. */
  var gameLines: List<String>? = null
    set(value) { if (field != value) { field = value; invalidate(); announce() } }
  /** The wide display of a game's own wheel or flight stick ([Cockpit]): the game's lines fill it, the
   *  first the largest. */
  var dash = false
    set(value) { if (field != value) { field = value; invalidate() } }
  var keepsConnectionHeader=false
    set(value) {if(field!=value){field=value;invalidate();announce()}}
  private var centreArrow=false
  var centre=RemoteCentreResult()
    set(value){
      val previous=field;val previousArrow=centreArrow
      centreArrow=!value.centred && value.tiltOff <= (if(centreArrow)18 else 12) && value.still;field=value
      if(previous.centred!=value.centred || previousArrow!=centreArrow || (previous.headingOff>0)!=(value.headingOff>0))invalidate()
    }
  var centrePrompt=""
    set(value){field=value;invalidate()}
  /** No CENTER lamp: the game has the phone pointed at the screen, not held upright. */
  var hidesCentre=false
    set(value){if(field!=value){field=value;invalidate()}}
  var remoteConnected=false
    set(value) {if(field!=value){field=value;invalidate();announce()}}
  var remoteSummary:AppStatus?=null
    set(value) {if(field!=value){field=value;invalidate();announce()}}
  /** Small text at the top right of the gauges (for example TILT or DRAG). */
  var gaugeTag = ""
    set(value) { if (field != value) { field = value; invalidate() } }
  /** Kept in the accessible status; the signal dots are drawn on the parent bezel. */
  var cellular = false
    set(value) { if (field != value) { field = value; announce() } }
  var linkMeaning = tr("Not connected")
    set(value) { if (field != value) { field = value; announce() } }
  /** A practice game drawn on the screen (no computer needed); its owner redraws it every frame. */
  internal var practice: PracticeGame? = null
    set(value) { field = value; touchStart = null; invalidate(); announce() }
  internal fun practiceChanged() = announce()
  /** Called when the visible content changes (accessibility). */
  var onContentChanged: () -> Unit = {}
  var onStatusTap: () -> Unit = {}
  /** Persistent local state shares the glass; it never changes controller geometry. */
  var status: AppStatus? = null
    set(value) { if (field != value) { field = value; invalidate(); announce() } }
  var statusOverMenu = false
    set(value) { if(field!=value) {field=value;invalidate()} }

  var message: String? = null; private set
  private var messageOverMenu = false
  internal val noticeReader = NoticeReader()
  private var messageDeadline = 0L
  private val pageNotice = Runnable { invalidate() }
  private val expireMessage = Runnable { expireIfRead() }
  private fun expireIfRead() {
    if (message == null || status != null && (shownMenu == null || statusOverMenu) || !noticeReader.allRead || !isShown || !hasWindowFocus()) return
    val remaining = max(messageDeadline, noticeReader.readThroughAt ?: return) - SystemClock.uptimeMillis()
    if (remaining > 0) handler.postDelayed(expireMessage, remaining)
    else clearMessage()
  }
  /** Touch and TalkBack can advance before the automatic page turn. */
  fun activateReadout() {
    if (shownMenu == null) practice?.let { it.tap(width / 2f, height / 2f, width, height); return }
    // The Remote's status rows open Connection details; a notice on its glass pages like any other.
    if(keepsConnectionHeader && status == null && message == null) {onStatusTap();return}
    if ((status != null || message != null) && noticeReader.advance()) {
      if (message != null) messageDeadline = max(messageDeadline, SystemClock.uptimeMillis() + NoticeReader.PAGE_MS)
      invalidate(); announce()
    } else onStatusTap()
  }
  val readoutActionLabel get() = if (practice != null && shownMenu == null) tr("PLAY") else if (status != null || message != null) noticeReader.actionLabel else tr("Connection details")
  private var scroll = 0
  private val handler = Handler(Looper.getMainLooper())
  private val density = resources.displayMetrics.density
  /** Visible menu rows by index, in view coordinates. */
  val rowRects = HashMap<Int, RectF>()
  private val haptics = Haptics.get(context)

  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
  private val glyphPath=android.graphics.Path()
  internal data class Ink(val text: String, val bounds: RectF, val slot: RectF, val noticeBody: Boolean = false, val size: Float = 0f)
  internal val drawnInk = mutableListOf<Ink>()
  /** The key pictures drawn last time (debug builds), with where they were drawn. */
  internal val drawnKeys = mutableListOf<Pair<LCDKey, RectF>>()

  private val blinker = object : Runnable {
    override fun run() {
      // The app's own rows ask for their values as they are drawn. A game's list says when it changes, and a
      // message waits under it.
      if (menu != null || message != null && gameMenu == null) invalidate()
      handler.postDelayed(this, 500)
    }
  }

  init {
    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    contentDescription = tr("Controller screen")
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    handler.removeCallbacks(blinker)
    handler.postDelayed(blinker, 500)
  }

  override fun onDetachedFromWindow() {
    handler.removeCallbacks(blinker)
    handler.removeCallbacks(expireMessage)
    handler.removeCallbacks(pageNotice)
    noticeReader.pause()
    super.onDetachedFromWindow()
  }

  override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
    super.onWindowFocusChanged(hasWindowFocus)
    if (!hasWindowFocus) {
      handler.removeCallbacks(pageNotice); handler.removeCallbacks(expireMessage); noticeReader.pause()
    } else invalidate()
  }

  // A layout switch (classic to dual-stick) resizes the glass: redraw at once so text never spills.
  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    invalidate()
  }

  /** Shows a message for a moment, over whatever the screen was showing. A game's or computer's
   *  own words ([fromGame]) keep English capitals; the app's take its language's. [overMenu]: the
   *  open menu's own row answers a press with it (a choice it cannot make yet), so it shows over
   *  the menu at once, as on iPhone; other messages wait for the menu to close. */
  fun say(value: String, seconds: Double = 2.6, fromGame: Boolean = false, overMenu: Boolean = false) =
    sayCapitals(if (fromGame) L10n.englishCapitals(value) else L10n.upper(value), seconds, overMenu)
  /** As [say], for the app's line with a computer's or player's name in it ("Forgot {0}"): each
   *  part in its capitals, the name by the name rule ([L10n.formatParts] with an [L10n.Name]). */
  fun say(parts: List<L10n.Part>, seconds: Double = 2.6) = sayCapitals(L10n.upper(parts), seconds)
  private fun sayCapitals(capitals: String, seconds: Double, overMenu: Boolean = false) {
    message = capitals
    messageOverMenu = overMenu && menu != null
    noticeReader.reset()
    messageDeadline = SystemClock.uptimeMillis() + (seconds * 1000).toLong()
    handler.removeCallbacks(expireMessage)
    flash()
    invalidate()
    announce()
  }

  fun clearMessage() {
    handler.removeCallbacks(expireMessage)
    message = null
    messageOverMenu = false
    invalidate()
    announce()
  }

  fun flash() {
    if (!ValueAnimator.areAnimatorsEnabled()) return
    ObjectAnimator.ofFloat(this, ALPHA, 0.35f, 1f).setDuration(250).start()
  }

  private fun announce() {
    if (shownMenu == null) practice?.let { contentDescription = it.description; onContentChanged(); return }
    // TalkBack reads what the glass shows: the Remote's status rows, or the notice covering them.
    val words=prompt?.takeIf { shownMenu == null && practice == null }?.spoken(homeKey?.invoke())
    val remote=if(keepsConnectionHeader&&shownMenu==null&&status==null&&message==null&&words==null)listOfNotNull(tr("Remote"),if(remoteConnected)"$player, $connection" else tr("No game connected. Menu, Scan QR"),remoteSummary?.shownLine,gameLines?.joinToString(", ")).joinToString(", ")else null
    val content = remote ?: status?.shownLine ?: message ?: shownMenu?.let { it.title + ", " + (it.rows.getOrNull(it.cursor)?.let { row -> row.title + (if (it.fromGame) row.value?.let { value -> ", " + value() } ?: "" else "") + (row.help?.let { help -> ", " + help } ?: "") } ?: "") + (if (MenuBar.showsVersion(it)) ", " + MenuBar.spoken(tr("Version")) else "") } ?: words ?: gameLines?.joinToString(", ") ?: "$player, $connection"
    contentDescription = listOfNotNull(content, if(status!=null||message!=null)noticeReader.actionLabel else null, linkMeaning, if (cellular) tr("Mobile data") else null).joinToString(", ")
    onContentChanged()
    sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
  }

  // Navigation (from the controller's buttons)

  private fun updateSelection(change: (LCDMenu) -> Boolean) {
    val m = menu ?: return
    val previous = m.cursor
    if (!change(m)) return
    if (m.cursor != previous) haptics.tick()
    invalidate()
    announce()
  }

  fun move(delta: Int) = updateSelection { it.move(delta) }

  /** Clear an old message and play feedback before an action can display a new message. */
  private fun beforeAction(feedback: Boolean) {
    if (message != null) clearMessage()
    if (feedback) PressFeedback.press(context, Haptics.Kind.SMALL)
  }

  /** A or START accepts a choice unchanged and moves down, or opens a non-choice row. */
  fun confirm(feedback: Boolean = true) {
    val m = menu ?: return
    if (m.cursor !in m.rows.indices) return
    if (message != null) clearMessage()
    updateSelection { it.confirm { beforeAction(feedback) } }
  }

  /** Left and right change only adjustable rows. */
  fun adjust(delta: Int, feedback: Boolean = true) = updateSelection {
    it.adjust(delta) { beforeAction(feedback) }
  }

  fun goBack(feedback: Boolean = true) {
    val back = menu?.back ?: return
    if (feedback) PressFeedback.press(context, Haptics.Kind.SMALL)
    back()
  }

  /** Touch and TalkBack select a row; activating the selected action opens it. In a game's list a
   *  row is picked at once. */
  fun choose(index: Int) {
    if (menu == null && gameMenu != null) return pickRow(index)
    updateSelection {
      val selected = it.cursor == index
      val changed = it.choose(index)
      if (selected && it.rows.getOrNull(index)?.adjustable == false) it.confirm { beforeAction(true) }
      changed
    }
  }
  private fun pickRow(index: Int) {
    val m = gameMenu ?: return
    if (index !in m.rows.indices) return
    PressFeedback.press(context, Haptics.Kind.SMALL)
    m.pick(index)
    invalidate()
    announce()
  }

  // Touch (forwarded by the pad, in this view's coordinates)

  private var touchStart: Pair<Float, Float>? = null
  private var dragged = 0f
  private var dragMoves = 0
  private var lastY = 0f
  private var lastT = 0L
  private var velocity = 0f

  private val rowTap = RowTap()
  private fun rowAt(x: Float, y: Float) = rowRects.entries.firstOrNull { it.value.contains(x, y) }?.key ?: -1
  /** The game owns the chosen row: a finger that goes down and lifts on the same row picks it, and
   *  dragging moves nothing. */
  private fun touchGameMenu(action: Int, x: Float, y: Float) {
    val titles = gameMenu?.rows.orEmpty().map { it.title }
    when (action) {
      0 -> rowTap.down(rowAt(x, y), titles, scroll)
      1 -> {}
      2 -> rowTap.up(rowAt(x, y), titles, scroll)?.let(::pickRow)
      else -> rowTap.cancel()
    }
  }

  fun touch(action: Int, x: Float, y: Float) {
    if (menu == null && gameMenu != null && !(status != null && statusOverMenu)) return touchGameMenu(action, x, y)
    val now = SystemClock.uptimeMillis()
    when (action) {
      0 -> { // down
        touchStart = x to y
        dragged = 0f
        dragMoves = 0
        lastY = y
        lastT = now
        velocity = 0f
      }
      1 -> { // move
        if (menu == null) return
        val dy = y - lastY
        val dt = max(1L, now - lastT)
        velocity = velocity * 0.6f + dy / dt * 1000f * 0.4f
        lastY = y
        lastT = now
        dragged += dy
        val notch = line * 0.6f
        while (abs(dragged) >= notch) {
          move(if (dragged < 0) 1 else -1)
          dragMoves++
          dragged += if (dragged < 0) notch else -notch
        }
      }
      2 -> { // up
        val start = touchStart ?: return
        touchStart = null
        // A quick flick that never reached a notch still moves a couple of rows.
        if (menu != null && dragMoves == 0 && abs(velocity) > 150 * density) {
          move(if (velocity < 0) 2 else -2)
          return
        }
        // Only a tap picks a row; a drag scrolls.
        if (hypot(x - start.first, y - start.second) >= 10 * density || dragMoves > 0) return
        if (menu == null) practice?.let { it.tap(x, y, width, height); return }
        if(status!=null && (menu==null || statusOverMenu)) {activateReadout();return}
        if (message != null) { activateReadout(); return }
        if (menu == null && practice == null) prompt?.action?.let { PressFeedback.press(context, Haptics.Kind.SMALL); it(); return }
        if (menu == null) { onStatusTap(); return }
        val row = rowRects.entries.firstOrNull { it.value.contains(x, y) }?.key ?: return
        val selected = menu?.cursor == row
        choose(row)
        if (selected && menu?.rows?.getOrNull(row)?.adjustable == true) adjust(if (x < width/2f) -1 else 1)
      }
      else -> touchStart = null
    }
  }

  // Drawing

  /** Menu rows: big enough to read at arm's length (Kaan, 18 Dec 2026: "the LCD font being too
   *  small"), and still four to a glass; the list scrolls for the rest. */
  // A finger's 44 dp or more where the screen has room; a small screen (the full pad's LCD) still
  // fits the title bar and the selected row.
  private val line get() = shownMenu.let { m -> if (m == null) max(13 * density, height / 4.2f)
    // A game's list is short, so its rows are taller and fill the glass (the browser's consoleRows, fill).
    else if (m.fromGame) min(max(62 * density, height / 9f), height / max(5.4f, min(8.2f, m.rows.size + 3.15f)))
    else min(50 * density, height / 7.6f) }

  private fun font(size: Float, bold: Boolean = true) {
    text.typeface = Fonts.pixel(bold)
    text.textSize = size
    text.isSubpixelText=keepsConnectionHeader
    text.isLinearText=keepsConnectionHeader
  }

  /** The size, at most [base] and at least 60 % of it, at which [s] fits [width], so a long line
   *  ("NEARBY SERVER · 120 MS") shrinks before it is squeezed. */
  private fun fitted(s: String, base: Float, width: Float): Float {
    font(base)
    val natural = text.measureText(s)
    return if (natural <= width) base else maxOf(base * 0.6f, base * width * 0.99f / natural)
  }

  /** One line of a menu, whole: a long value shrinks (down to 60 %) and then narrows to fit its
   *  slot, as on iPhone; it is never cut short or run past its slot. [english]: a game's words. */
  private fun drawFit(c: Canvas, value: String, r: RectF, size: Float, align: Paint.Align = Paint.Align.LEFT, color: Int? = null, bold: Boolean = true, english: Boolean = false): WrappedText.Fit {
    if (english) L10n.letterForms(text, true)
    font(size, bold); val metric = max(1.2f, text.fontSpacing / max(.001f, size))
    val fit = WrappedText.fit(value, r.width(), r.height() * 1.2f / metric, size, maxLines = 1) { line, at -> font(at, bold); text.measureText(line) }
    drawLine(c, fit.lines.joinToString(" "), r, fit.size, align, color, bold, squeeze = true, english = english)
    return fit
  }

  /** Draws one line, vertically centred in the rect, truncated to fit. [english]: a game's or
   *  computer's words, in English letter forms (in Turkish the pixel face dots only the app's i). */
  private fun drawLine(c: Canvas, value: String, r: RectF, size: Float, align: Paint.Align = Paint.Align.LEFT, color: Int? = null, bold: Boolean = true, ellipsis: Boolean = true, squeeze: Boolean = false, english: Boolean = false) {
    font(size, bold)
    L10n.letterForms(text, english)
    text.textScaleX=1f
    val ink = color ?: style.ink
    text.color = ink
    if (style.glow) text.setShadowLayer(4.4f * density, 0f, 0f, Colors.alpha(ink, 0.8f)) else text.clearShadowLayer()
    var shown = value
    val natural = text.measureText(shown)
    if (natural > r.width() && !squeeze) {
        val mark = if (ellipsis) "…" else ""
        while (shown.isNotEmpty() && text.measureText("$shown$mark") > r.width()) shown = Graphemes.dropLast(shown)
        shown = "$shown$mark"
    }
    val fm = text.fontMetrics
    val baseline = r.centerY() - (fm.ascent + fm.descent) / 2
    text.textAlign = align
    if(shown.isBlank()) { text.textScaleX=1f; return }
    val line=if(english)shown else L10n.line(shown)
    val bounds=RectF()
    fun outlines() {
      glyphPath.reset();text.getTextPath(line,0,line.length,0f,baseline,glyphPath);glyphPath.computeBounds(bounds,true)
      // Bitmap fallback glyphs (such as emoji in a name) may have no vector outline.
      if(bounds.isEmpty) {
        val advance=text.measureText(shown)
        val left=when(align){Paint.Align.CENTER->-advance/2;Paint.Align.RIGHT->-advance;else->0f}
        bounds.set(left,baseline+fm.ascent,left+advance,baseline+fm.descent)
      }
    }
    outlines()
    val scaleX=min(1f,r.width()*.98f/max(.01f,bounds.width()))
    val x = when (align) {
      Paint.Align.CENTER -> r.centerX()-bounds.centerX()*scaleX
      Paint.Align.RIGHT -> r.right-bounds.right*scaleX
      else -> r.left-bounds.left*scaleX
    }
    c.save();c.translate(x,0f);c.scale(scaleX,1f);c.drawText(line,0f,baseline,text);c.restore()
    if(BuildConfig.DEBUG) {
      bounds.left*=scaleX;bounds.right*=scaleX
      bounds.offset(x,0f)
      drawnInk.add(Ink(shown,bounds,RectF(r),size=size))
    }
    text.clearShadowLayer()
    text.textScaleX = 1f
  }

  /** A key picture is this many times the size of the words beside it (as on iPhone), with this
   *  much room after it, in font sizes. */
  private val keySpan = 1.3f
  private val keyGap = 0.35f
  private class KeyArt(val cap: android.graphics.Path, val mark: android.graphics.Path, val width: Float)

  /**
   * A key's picture [d] tall, centred on ([cx], [cy]): its cap (a circle, or a capsule round a long
   * word such as the flight's FIRE, as wide as the word and 0.6 [d]) and its mark, in proportion to
   * the real key: a letter, a word or a shape as the cap's letter (rounded heavy at 1.02 of its
   * radius), an icon at the letter's weight.
   */
  private fun keyArt(key: LCDKey, cx: Float, cy: Float, d: Float): KeyArt {
    val r = d / 2; val face = Fonts.rounded(800)
    val word = key.legend?.text.orEmpty()
    val mark = key.icon?.outline(cx, cy, r, FaceShapePaths.stem(face, r * 1.02f))
      ?: key.legend?.shape?.let { FaceShapePaths.outline(it, cx, cy, face, r * 1.02f) }
      ?: Pen.glyphs(word, face, r * 1.02f, cx, cy)
    val b = RectF(); mark.computeBounds(b, true)
    val wide = max(d, if (word.length > 2) b.width() + d * 0.6f else d)
    val cap = android.graphics.Path().apply { addRoundRect(RectF(cx - wide / 2, cy - r, cx + wide / 2, cy + r), r, r, android.graphics.Path.Direction.CW) }
    return KeyArt(cap, mark, wide)
  }

  /** Paints a key's picture: its cap colour as if printed under the glass (15 % of the glass's own
   *  colour in it), a hairline of ink round it and its own mark in its own ink. On a backlit glass
   *  it glows in its colour. */
  private fun drawKey(c: Canvas, key: LCDKey, cx: Float, cy: Float, d: Float) {
    val art = keyArt(key, cx, cy, d)
    fill.shader = null; fill.style = Paint.Style.FILL
    fill.color = Colors.mix(key.cap, style.back, 0.15f)
    if (style.glow) fill.setShadowLayer(d * 0.4f, 0f, 0f, Colors.alpha(key.cap, 0.8f))
    c.drawPath(art.cap, fill)
    fill.clearShadowLayer()
    fill.style = Paint.Style.STROKE; fill.strokeWidth = max(0.5f * density, d * 0.05f); fill.color = Colors.alpha(style.ink, 0.35f)
    c.drawPath(art.cap, fill)
    fill.style = Paint.Style.FILL; fill.color = key.ink
    c.drawPath(art.mark, fill)
    if (BuildConfig.DEBUG) drawnKeys.add(key to RectF().also { art.cap.computeBounds(it, true) })
  }

  /**
   * A centred line of words and key pictures (Kaan, 18 Dec 2026: the glass draws the keys it
   * names), fitted as a line of words is: the wide gaps close, the letters get smaller (down to
   * 60 %), then narrower; nothing is cut. The keys sit on the middle of the capitals.
   */
  private fun drawPieces(c: Canvas, given: List<LCDPiece>, r: RectF, base: Float, bold: Boolean = true) {
    var pieces = if (L10n.rtl) LCDPiece.mirrored(given) else given
    // Key hints are the app's own words: its language's letter forms, measured as drawn.
    L10n.letterForms(text, false)
    fun advances(size: Float): List<Float> {
      font(size, bold)
      return pieces.map { if (it is LCDPiece.Key) keyArt(it.key, 0f, 0f, size * keySpan).width + size * keyGap else text.measureText((it as LCDPiece.Words).text) }
    }
    var size = base
    var total = advances(size).sum()
    if (total > r.width()) { pieces = pieces.map { if (it is LCDPiece.Words) LCDPiece.Words(it.text.replace("   ", "  ")) else it }; total = advances(size).sum() }
    if (total > r.width()) { size = max(base * 0.6f, base * r.width() * 0.99f / total); total = advances(size).sum() }
    val widths = advances(size)
    val squeeze = min(1f, r.width() * 0.99f / max(1f, total))
    text.textScaleX = 1f; text.textAlign = Paint.Align.LEFT; text.color = style.ink
    if (style.glow) text.setShadowLayer(4.4f * density, 0f, 0f, Colors.alpha(style.ink, 0.8f)) else text.clearShadowLayer()
    val caps = android.graphics.Rect(); text.getTextBounds("H", 0, 1, caps)
    val baseline = r.centerY() - (caps.top + caps.bottom) / 2f
    val left = r.centerX() - total * squeeze / 2
    var x = left
    var top = r.centerY() + caps.top / 2f; var bottom = r.centerY() - caps.top / 2f
    for ((piece, width) in pieces.zip(widths)) {
      if (piece is LCDPiece.Words) {
        c.save(); c.translate(x, 0f); c.scale(squeeze, 1f); c.drawText(L10n.line(piece.text), 0f, baseline, text); c.restore()
      } else {
        // The gap is on the side of the key's word.
        val d = size * keySpan; val gap = size * keyGap * squeeze; val wide = width * squeeze - gap
        drawKey(c, (piece as LCDPiece.Key).key, x + (if (L10n.rtl) gap else 0f) + wide / 2, r.centerY(), d)
        top = min(top, r.centerY() - d / 2); bottom = max(bottom, r.centerY() + d / 2)
      }
      x += width * squeeze
    }
    text.clearShadowLayer(); text.textScaleX = 1f
    // Recorded as text with each key as its token, the gaps single: "✕ PLAY ON STUDIO MAC".
    if (BuildConfig.DEBUG) drawnInk.add(Ink(LCDPiece.text(pieces).trim().replace(Regex(" +"), " "), RectF(left, top, left + total * squeeze, bottom), RectF(r), size = size))
  }

  override fun onDraw(c: Canvas) {
    val w = width.toFloat()
    val h = height.toFloat()
    if (w <= 0 || h <= 0) return
    if (shownMenu == null) practice?.let { it.draw(c, width, height); return }
    c.save()
    if(keepsConnectionHeader)c.clipPath(android.graphics.Path().apply {addRoundRect(RectF(0f,0f,w,h),7*density,7*density,android.graphics.Path.Direction.CW)})
    // The pad lets its parts spill (shadows, glows); the screen keeps to its glass.
    c.clipRect(0f, 0f, w, h)
    // Backlight.
    fill.shader = null
    fill.color = style.back
    c.drawRect(0f, 0f, w, h, fill)
    fill.shader = LinearGradient(0f, 0f, 0f, if(keepsConnectionHeader)h*.4f else h, Colors.alpha(Color.WHITE, if (keepsConnectionHeader) 10f/255 else if (style.glow) 0.04f else 0.12f), Color.TRANSPARENT, Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, w, h, fill)
    fill.shader = null
    if(keepsConnectionHeader)RemoteFacePaint.glass(c,w,h,density,style.back,style.ink)
    rowRects.clear()
    drawnInk.clear()
    drawnKeys.clear()
    val m = shownMenu
    val msg = message
    when {
      // The Remote reads a connection or game notice in full on its glass, what happened and what
      // to do, as the other controllers do; its status rows never stand in for it. (Motion
      // problems are not in `status`: the motion LCD spells them out.)
      keepsConnectionHeader && m==null && msg==null && status==null && prompt==null -> drawRemoteStatus(c)
      status != null && (m == null || statusOverMenu) -> status!!.let { s ->
        // A computer's or game's own words keep English capitals; the app's take its language's,
        // and a computer's name in them follows the name rule.
        drawMessage(c, L10n.upper(StatusCatalog.lcdParts(s, remote = keepsConnectionHeader)), s.code)
      }
      msg != null && messageOverMenu -> drawMessage(c, msg)
      m != null && (m.key == "Menu" || m.fromGame) -> drawMenu(c, m)
      msg != null -> drawMessage(c, msg)
      m != null -> drawMenu(c, m)
      prompt != null -> drawPrompt(c, prompt!!)
      else -> drawStatus(c)
    }
    // Pixel grid.
    fill.color = Colors.alpha(style.ink, if (keepsConnectionHeader) 0.055f else if (style.glow) 0.05f else 0.07f)
    var y = 0f
    val step = (if(keepsConnectionHeader)3 else 2) * density
    while (!keepsConnectionHeader && y < h) {
      c.drawRect(0f, y, w, y + 0.5f * density, fill)
      y += step
    }
    // Glass reflection.
    if(!keepsConnectionHeader) {
      fill.shader = LinearGradient(0f, 0f, w, h, intArrayOf(Colors.alpha(Color.WHITE, 0.10f), Colors.alpha(Color.WHITE, 0f), Colors.alpha(Color.WHITE, 0.04f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
      c.drawRect(0f, 0f, w, h, fill)
    }
    fill.shader = null
    c.restore()
  }

  /**
   * Segmented bars, like a racing dash: signed gauges take a row each (with a centre notch), plain
   * gauges share the last row. Unlit segments stay faintly visible, as on a real LCD.
   */
  private fun drawGauges(c: Canvas, list: List<Gauge>) {
    val w = width.toFloat()
    val h = height.toFloat()
    val pad = w * 0.05f
    val signed = list.filter { it.signed }
    val plain = list.filter { !it.signed }
    val header = if (connection.isEmpty()) 1 else 2
    val rows = header + signed.size + if (plain.isEmpty()) 0 else 1
    val rowH = h / rows
    val label = max(7 * density,rowH * if (rows <= 3) 0.5f else 0.42f)
    font(label,false)
    val tagWidth=if(gaugeTag.isEmpty())0f else min(w*.3f,text.measureText(L10n.upper(gaugeTag))+4*density)
    val nameRight=w-pad-if(tagWidth>0)tagWidth+4*density else 0f
    // The player and the connection start where the bars do; right to left they start at the right.
    val start=if(L10n.rtl)Paint.Align.RIGHT else Paint.Align.LEFT
    drawFit(c,shownPlayer,RectF(pad,0f,nameRight,rowH),label*1.1f,start)
    if(gaugeTag.isNotEmpty())drawWrapped(c,L10n.upper(gaugeTag),RectF(w-pad-tagWidth,0f,w-pad,rowH),label,bold=false)
    if(header==2)drawFit(c,L10n.upper(connection),RectF(pad,rowH,w-pad,rowH*2),label,start)
    fun bar(g: Gauge, frame: RectF) {
      font(label)
      val labelW = if (g.label.isEmpty()) 0f else max(frame.width() * if (g.signed) 0.2f else 0.3f,text.measureText(L10n.upper(g.label)) + 4 * density)
      if (labelW > 0) drawLine(c, L10n.upper(g.label), RectF(frame.left, frame.top, frame.left + labelW, frame.bottom), label)
      val track = RectF(frame.left + labelW, frame.centerY() - frame.height() * 0.24f, frame.right, frame.centerY() + frame.height() * 0.24f)
      val count = if (g.signed) 21 else 12
      val gap = max(1.5f * density, track.width() * 0.012f)
      val seg = (track.width() - gap * (count - 1)) / count
      if (style.glow) fill.setShadowLayer(3.5f * density, 0f, 0f, Colors.alpha(style.ink, 0.7f)) else fill.clearShadowLayer()
      for (i in 0 until count) {
        val lit = if (g.signed) {
          val centre = count / 2
          val reach = Math.round(kotlin.math.abs(g.value) * centre).toInt()
          i == centre || (if (g.value < 0) i < centre && i >= centre - reach else i > centre && i <= centre + reach)
        } else i < Math.round(g.value * count).toInt()
        val notch = g.signed && i == count / 2
        val top = track.top - if (notch) track.height() * 0.25f else 0f
        val bottom = top + track.height() * if (notch) 1.5f else 1f
        fill.color = Colors.alpha(style.ink, if (lit) 1f else 0.1f)
        val x = track.left + i * (seg + gap)
        c.drawRect(x, top, x + seg, bottom, fill)
      }
      fill.clearShadowLayer()
    }
    var y = rowH * header
    for (g in signed) {
      bar(g, RectF(pad, y, w - pad, y + rowH))
      y += rowH
    }
    if (plain.isNotEmpty()) {
      val each = (w - pad * 2 - pad * (plain.size - 1)) / plain.size
      plain.forEachIndexed { i, g -> bar(g, RectF(pad + i * (each + pad), y, pad + i * (each + pad) + each, y + rowH)) }
    }
  }

  private fun drawRemoteStatus(c:Canvas) {
    val pad=5*density;val row=12*density;val top=3*density
    val heading=RectF(pad,top,width-pad,top+row)
    font(10*density,true)
    val remoteWord=tr("REMOTE")
    // The mode's word sets its own slot (EL KUMANDASI needs twice REMOTE's), at most 40 % of the
    // glass as on iPhone, so the CENTER lamp and the player that follow it always keep their room.
    val headingWidth=min(heading.width()*.4f,text.measureText(remoteWord)+8*density)
    drawLine(c,remoteWord,RectF(heading.left,heading.top,heading.left+headingWidth,heading.bottom),10*density,bold=true,ellipsis=false,squeeze=true)
    drawLine(c,shownPlayer,RectF(heading.left+headingWidth+70*density,heading.top,heading.right-7*density,heading.bottom),
      10*density,Paint.Align.RIGHT,bold=true,squeeze=true,ellipsis=false)
    val arrow=centreArrow
    val word=if(centre.centred)tr("CENTERED") else if(arrow)if(centre.headingOff>0)"← "+tr("CENTER?") else tr("CENTER?")+" →" else tr("CENTER")
    if(centre.centred && !hidesCentre) {
      font(9*density,true)
      fill.color=style.ink
      c.drawRect(pad+headingWidth-4*density,top-2*density,pad+headingWidth+min(65*density,text.measureText(word))+4*density,top+row+2*density,fill)
    }
    val centreInk=if(centre.centred)style.back else if(arrow)style.ink else Colors.alpha(style.ink,.18f)
    if(!hidesCentre)drawLine(c,word,RectF(pad+headingWidth,top,pad+headingWidth+65*density,top+row),9*density,Paint.Align.LEFT,color=centreInk,bold=true,squeeze=true,ellipsis=false)
    val lines=if(remoteConnected)buildList {
      // A known route does not depend on having received the first ping.
      val route=L10n.upper(connection).trim()
      val routeLine=if(route.substringAfterLast(" · ") in setOf("—","--",""))route.substringBeforeLast(" · ") else route
      if(routeLine.isNotBlank())add(routeLine)
      // The game's own lines: English capitals, as on iPhone.
      addAll(gameLines.orEmpty().map {L10n.englishCapitals(it)})
      if(hint.isNotBlank())add(shownHint)
    }.toMutableList() else mutableListOf(tr("NO GAME CONNECTED"),tr("MENU")+" → "+tr("SCAN QR"))
    val summary=remoteSummary?.let {it.code+" · "+when(it.code) {
      "M3"->tr("NO MOTION SENSOR");"M4"->tr("MOTION STOPPED");"M5"->tr("MOTION OFF")
      "G1"->tr("WAITING FOR GAME");"G2"->tr("GAME NOT RESPONDING");"N3"->tr("RECONNECTING");"N6"->tr("CONNECTING")
      else->tr("MENU FOR DETAILS")
    }}
    if(summary!=null&&remoteConnected&&lines.size<4)lines.add(summary)
    if(!centre.centred && centrePrompt.isNotEmpty() && summary==null && lines.size<5) {
      // The game's own prompt, as it wrote it.
      drawLine(c,centrePrompt,RectF(pad,top+row*5+4*density,width-pad,top+row*6+4*density),10*density,bold=false,squeeze=true,ellipsis=false,english=true)
    }
    lines.forEachIndexed {i,value->
      val y=top+row+2*density+i*row+if(i>0)2*density else 0f
      drawLine(c,value,RectF(pad,y,width-pad,y+row),
      10*density,Paint.Align.LEFT,bold=false,squeeze=true,ellipsis=false)}
  }

  /** A game's lines on its wide display, each as large as its share of the glass and the width allow
   *  (the browser's paintDashReadout). */
  private fun drawDash(c: Canvas, lines: List<String>) {
    val rows = DashReadout.rows(lines)
    val w = width.toFloat(); val h = height.toFloat(); val pad = w * DashReadout.PAD; val room = w - 2 * pad
    L10n.letterForms(text, true)
    var top = 0f
    rows.forEachIndexed { i, line ->
      val row = h * DashReadout.share(rows.size, i)
      val size = DashReadout.size(row * DashReadout.most(rows.size, i), room) { at -> font(at); text.measureText(line) }
      // The pixel letters sit a hair under the middle, as in the browser.
      drawLine(c, line, RectF(pad, top + size * .04f, w - pad, top + row + size * .04f), size, Paint.Align.CENTER, squeeze = true, english = true)
      top += row
    }
  }

  private fun drawStatus(c: Canvas) {
    gameLines?.let { lines ->
      if (dash) return drawDash(c, lines)
      val w = width.toFloat(); val row = height / 3f; val pad = w * 0.05f
      // The game's own lines, as it wrote them (no Turkish İ in them).
      lines.take(3).forEachIndexed { i, line ->
        drawWrapped(c, line, RectF(pad, i * row, w - pad, (i + 1) * row), row * .58f, english = true)
      }
      return
    }
    gauges?.takeIf { it.isNotEmpty() }?.let { return drawGauges(c, it) }
    val w = width.toFloat()
    val h = height.toFloat()
    val pad = w * 0.06f
    val name = shownPlayer
    val route = L10n.upper(connection)
    // A wide, low glass (the flight stick's dash) has room for two lines, and both are large.
    if (w > h * 3) {
      drawWrapped(c, name, RectF(pad, h * .08f, w - pad, h * .54f), h * .36f)
      drawWrapped(c, route, RectF(pad, h * .56f, w - pad, h * .88f), h * .2f)
      return
    }
    drawWrapped(c, name, RectF(pad, h * 0.06f, w - pad, h * 0.42f), h * .2f)
    drawWrapped(c, route, RectF(pad, h * 0.43f, w - pad, h * 0.69f), h * .115f)
    // The third line: the app's hint in its language's capitals, the computer's or game's in English ones.
    if (hint.isNotEmpty()) drawWrapped(c, shownHint, RectF(pad, h * .7f, w-pad, h * .94f), h * .095f, bold=false)
  }

  /** Fit complete words within a fixed glass slot; never ellipsize a game or route readout.
   *  [english]: a game's or computer's words, drawn in English letter forms. */
  private fun drawWrapped(c: Canvas, value: String, area: RectF, base: Float, bold: Boolean = true, english: Boolean = false) {
    val fit = WrappedText.fit(value, area.width()*.98f, area.height()*.92f, base) { line, size ->
      font(size,bold); text.measureText(line)
    }
    val top = area.centerY()-fit.height/2
    fit.lines.forEachIndexed { i,line ->
      drawLine(c,line,RectF(area.left,top+i*fit.lineHeight,area.right,top+(i+1)*fit.lineHeight),fit.size,
        Paint.Align.CENTER,bold=bold,squeeze=true,english=english)
    }
  }

  /**
   * The home's words: the title as large as one line of the glass allows, the detail at 70 % of it
   * on up to two even lines, an optional footer, all centred; and a steady arrow pointing out of
   * the glass at the key to press (the key's own ring is what moves).
   */
  private fun drawPrompt(c: Canvas, p: LCDPrompt) {
    val w = width.toFloat(); val h = height.toFloat()
    val inset = if (keepsConnectionHeader) 8 * density else 0f
    val pad = max(6 * density, w * 0.05f)
    val toward = when {
      p.pointsAtPracticeKey -> practiceKeyDirection?.invoke()
      p.pointsAtScanKey -> scanKeyDirection?.invoke()
      else -> null
    } ?: LCDPrompt.Toward.None
    val right = toward == LCDPrompt.Toward.Right
    val below = (toward as? LCDPrompt.Toward.Down)?.x
    val above = (toward as? LCDPrompt.Toward.Up)?.x
    val arrowRoom = if (right || toward == LCDPrompt.Toward.Left) min(w * 0.13f, 30 * density) else 0f
    val arrowH = if (below == null && above == null) 0f else max(9 * density, min(h * 0.14f, 16 * density))
    val box = RectF(pad + (if (right) 0f else arrowRoom), inset + h * 0.05f + (if (above != null) arrowH else 0f),
      w - pad - (if (right) arrowRoom else 0f), h - inset - h * 0.05f - (if (below != null) arrowH else 0f))
    val title = if (p.titleIsName) L10n.nameCapitals(p.title) else L10n.upper(p.title); val detail = L10n.upper(p.detail)
    val footer = p.footerParts?.let { L10n.upper(it) } ?: L10n.upper(p.footer)
    var t = fitted(title, min(30 * density, box.height() * 0.36f), box.width())
    var detailLines = listOf<String>()
    fun stack(): Float {
      val d = t * 0.7f
      detailLines = TwoLines.split(detail, box.width()) { line -> font(d, false); text.measureText(line) }
      return t * 1.2f + (if (detailLines.isNotEmpty()) t * 0.3f + detailLines.size * d * 1.3f else 0f) +
        (if (footer.isEmpty()) 0f else t * 0.4f + t * 0.6f * 1.4f)
    }
    var total = stack()
    while (total > box.height() && t > 7 * density) { t -= 0.5f * density; total = stack() }
    var y = box.top + (box.height() - total) / 2
    drawLine(c, title, RectF(box.left, y, box.right, y + t * 1.2f), t, Paint.Align.CENTER, squeeze = true)
    val titleMid = y + t * 0.6f
    y += t * 1.2f
    if (detailLines.isNotEmpty()) {
      val d = t * 0.7f
      y += t * 0.3f
      // One sentence, one size: the longer line's, where a language needs more than the width.
      font(d, false)
      val widest = detailLines.maxOf { text.measureText(it) }
      val size = if (widest > box.width()) d * box.width() * 0.99f / widest else d
      for (line in detailLines) {
        drawLine(c, line, RectF(box.left, y, box.right, y + d * 1.3f), size, Paint.Align.CENTER, bold = false, squeeze = true)
        y += d * 1.3f
      }
    }
    if (footer.isNotEmpty()) {
      y += t * 0.4f
      fill.shader = null; fill.color = Colors.alpha(style.ink, 0.3f)
      c.drawRect(box.left + box.width() * 0.1f, y - t * 0.2f, box.left + box.width() * 0.9f, y - t * 0.2f + density, fill)
      val slot = RectF(box.left, y, box.right, y + t * 0.6f * 1.4f)
      // The key that plays is drawn before the words, as the controller showing the glass paints it.
      val key = if (p.footerKey) homeKey?.invoke() else null
      if (key != null) drawPieces(c, listOf(LCDPiece.Key(key), LCDPiece.Words(footer)), slot, t * 0.6f)
      else drawLine(c, footer, slot, t * 0.6f, Paint.Align.CENTER, squeeze = true)
    }
    if (toward == LCDPrompt.Toward.None) return
    val s = max(5 * density, min(if (arrowRoom > 0) arrowRoom * 0.3f else arrowH * 0.45f, 9 * density))
    val arrow = android.graphics.Path()
    if (below != null) {
      // Under the words, straight above the key, pointing down at it.
      val x = min(w - pad - s, max(pad + s, w * below)); val cy = box.bottom + arrowH * 0.5f
      arrow.moveTo(x, cy + s * 0.75f); arrow.lineTo(x - s, cy - s * 0.5f); arrow.lineTo(x + s, cy - s * 0.5f)
    } else if (above != null) {
      val x = min(w - pad - s, max(pad + s, w * above)); val cy = box.top - arrowH * .45f
      arrow.moveTo(x, cy - s * .75f); arrow.lineTo(x - s, cy + s * .5f); arrow.lineTo(x + s, cy + s * .5f)
    } else {
      val x = if (right) w - pad - arrowRoom * .4f else pad + arrowRoom * .4f
      val dx = if (right) -s else s
      arrow.moveTo(x - dx * 0.75f, titleMid); arrow.lineTo(x + dx * 0.5f, titleMid - s); arrow.lineTo(x + dx * 0.5f, titleMid + s)
    }
    arrow.close()
    fill.shader = null; fill.color = style.ink
    if (style.glow) fill.setShadowLayer(5 * density, 0f, 0f, Colors.alpha(style.ink, 0.8f))
    c.drawPath(arrow, fill)
    fill.clearShadowLayer()
  }

  private fun drawMessage(c: Canvas, msg: String, code: String? = null) {
    val oldPage = noticeReader.page
    noticeReader.show(msg, code)
    NoticeGlass.draw(c, RectF(0f, 0f, width.toFloat(), height.toFloat()), noticeReader, style, density, smallestWhole = if (keepsConnectionHeader) 11f else null)
      .forEach { drawnInk.add(Ink(it.text, it.bounds, it.slot, it.body, it.size)) }
    if (oldPage != noticeReader.page) announce()
    val now = SystemClock.uptimeMillis()
    handler.removeCallbacks(pageNotice)
    if (isShown && hasWindowFocus()) noticeReader.nextDelay(now)?.let { handler.postDelayed(pageNotice, it) }
    if (message != null && code == null && noticeReader.allRead && isShown && hasWindowFocus()) {
      handler.removeCallbacks(expireMessage)
      handler.postDelayed(expireMessage, max(0, max(messageDeadline, noticeReader.readThroughAt ?: now) - now))
    }
  }

  /** A colour bar on the glass (the look's colour pages): its colours left to right and a marker
   *  at [at] (0 to 1), framed in the row's ink; the marker's body is the row's background. */
  private fun drawBar(c: Canvas, r: RectF, stops: List<Int>, at: Float, ink: Int, glass: Int) {
    if (r.width() <= 0 || stops.size < 2) return
    val radius = r.height() * .25f
    // A shader still takes the paint's alpha: opaque first.
    fill.color = Color.BLACK
    fill.shader = LinearGradient(r.left, 0f, r.right, 0f, stops.toIntArray(), FloatArray(stops.size) { it / (stops.size - 1f) }, Shader.TileMode.CLAMP)
    c.drawRoundRect(r, radius, radius, fill)
    fill.shader = null
    fill.color = ink; fill.style = Paint.Style.STROKE; fill.strokeWidth = max(density, r.height() * .1f)
    c.drawRoundRect(r, radius, radius, fill)
    val x = r.left + at.coerceIn(0f, 1f) * r.width()
    for ((width, colour) in listOf(max(1.5f * density, r.height() * .16f) to glass, max(density, r.height() * .08f) to ink)) {
      fill.color = colour; fill.strokeWidth = width
      c.drawLine(x, r.top - r.height() * .3f, x, r.bottom + r.height() * .3f, fill)
    }
    fill.style = Paint.Style.FILL
  }
  private fun drawMenu(c: Canvas, m: LCDMenu) {
    val w=width.toFloat();val h=height.toFloat();val l=line;val pad=max(6*density,w*.025f)
    // Seventeen characters across the glass: longer titles shrink or wrap rather than all rows
    // being small.
    val size=min(l*.52f,(w-pad*2)/17);val footer=h-l*2.1f
    data class Item(val index:Int,val y:Float,val heading:String?)
    fun place(start:Int):List<Item> {
      var y=l;var section="";val items=mutableListOf<Item>()
      for(index in start until m.rows.size) {
        val row=m.rows[index];val heading=row.section.takeIf { it.isNotEmpty() && it!=section }
        val extra=if(heading==null)0f else l*.5f
        if(y+extra+l>footer+.1f)break
        items.add(Item(index,y,heading));y+=extra+l;section=row.section
      }
      return items
    }
    scroll=max(0,m.cursor-3);var items=place(scroll)
    while(scroll<m.cursor && items.none{it.index==m.cursor})items=place(++scroll)
    // A game's list is in the game's words, read from the left as on its own screen. While all of it
    // is on the glass it has no count and no scroll bar.
    val game=m.fromGame;val whole=game&&items.size==m.rows.size
    fill.color=style.ink;c.drawRect(0f,0f,w,l,fill)
    val heading=if(m.asks||whole)m.shownTitle else "${m.shownTitle} ${m.cursor+1}/${m.rows.size}"
    if(MenuBar.showsVersion(m)) {
      val small=size*.82f;val rtl=L10n.rtl;font(small,false)
      val (head,tag)=MenuBar.slots(pad,w-pad,text.measureText(MenuBar.versionTag)+2,8*density,rtl)
      drawFit(c,heading,RectF(head.first,0f,head.second,l),size,if(rtl)Paint.Align.RIGHT else Paint.Align.LEFT,style.back)
      drawFit(c,MenuBar.versionTag,RectF(tag.first,0f,tag.second,l),small,if(rtl)Paint.Align.LEFT else Paint.Align.RIGHT,style.back,bold=false)
    } else drawFit(c,heading,RectF(pad,0f,w-pad,l),size,Paint.Align.CENTER,style.back,english=m.titleFromGame)
    for(item in items) {
      val index=item.index;val row=m.rows[index];var y=item.y
      item.heading?.let { key ->
        // Section names are the app's own (PLAY, LOOK, the finish shelves).
        val heading=L10n.upper(key.split(" · ").joinToString(" · ") { part -> if (part == "PRO") part else tr(part) });val rtl=L10n.rtl
        val fit=drawFit(c,heading,RectF(pad,y,w-pad,y+l*.5f),size*.72f,if(rtl)Paint.Align.RIGHT else Paint.Align.LEFT)
        fill.color=Colors.alpha(style.ink,.25f)
        // English keeps its rule where it always started; other scripts measure their words.
        font(fit.size);val x=pad+(if(L10n.tag=="en")heading.length*size*.7f else min(w-pad*2,text.measureText(heading)*fit.scaleX))+8*density
        if(rtl)c.drawRect(pad+8*density,y+l*.25f,w-x,y+l*.25f+density,fill)
        else c.drawRect(x,y+l*.25f,w-pad-8*density,y+l*.25f+density,fill)
        y+=l*.5f
      }
      val r=RectF(0f,y,w,y+l);rowRects[index]=r
      val selected=index==m.cursor;val ink=if(selected)style.back else style.ink
      if(selected){fill.color=style.ink;c.drawRect(2*density,y+density,w-10*density,y+l-density,fill)}
      val value=row.shownValue()?:if(m.asks||game)"" else tr("OPEN")
      val shown=if(selected&&row.adjustable)"‹ $value ›" else value
      val right=w-pad-10*density;val room=right-pad;val gap=8*density
      font(size*.92f,false);val vw=min(text.measureText(shown)+2,(room-gap)*.44f)
      val swatches=row.swatches?.invoke().orEmpty();val title="${index+1} ${row.shownTitle}"
      // Right to left, the row reads from the right: its name there, its value at the left. The
      // glass itself (scroll bar, swatch order, a colour bar) keeps its place.
      val rtl=L10n.rtl&&!game
      fun across(a:Float,b:Float)=if(rtl)RectF(pad+right-b,y,pad+right-a,y+l) else RectF(a,y,b,y+l)
      val bar=row.bar?.invoke()
      if(bar!=null) {
        // A bar takes the value's place, between the arrows when the row is chosen.
        val bw=(room-gap)*.5f;val arrow=if(selected)size*.9f else 0f
        drawFit(c,title,across(pad,pad+room-bw-gap),size,if(rtl)Paint.Align.RIGHT else Paint.Align.LEFT,color=ink)
        val area=across(right-bw,right)
        if(selected) {
          drawFit(c,"‹",RectF(area.left,y,area.left+arrow,y+l),size*.92f,Paint.Align.LEFT,ink,bold=false)
          drawFit(c,"›",RectF(area.right-arrow,y,area.right,y+l),size*.92f,Paint.Align.RIGHT,ink,bold=false)
        }
        drawBar(c,RectF(area.left+arrow,y+l*.3f,area.right-arrow,y+l*.7f),bar.first,bar.second,ink,if(selected)style.ink else style.back)
        continue
      }
      val swatch=row.swatch?.invoke()
      // A row with one swatch (a look's colour slot) keeps the swatch's room beside its value.
      font(size,true);val titleWidth=if(swatches.isEmpty())room-vw-gap-(if(swatch==null)0f else l*.5f+gap) else min(room*.28f,text.measureText(title)+2)
      drawFit(c,title,across(pad,pad+titleWidth),size,if(rtl)Paint.Align.RIGHT else Paint.Align.LEFT,color=ink,english=game)
      if(swatch!=null) {
        // The slot's colour, just before its value.
        val side=l*.5f;val shownWidth=if(value.isEmpty())0f else vw
        val end=right-shownWidth-(if(shownWidth>0)gap else 0f);val at=across(end-side,end)
        val box=RectF(at.left,y+(l-side)/2,at.right,y+(l+side)/2)
        fill.color=swatch;c.drawRoundRect(box,side*.2f,side*.2f,fill)
        fill.color=ink;fill.style=Paint.Style.STROKE;fill.strokeWidth=max(density,side*.08f);c.drawRoundRect(box,side*.2f,side*.2f,fill);fill.style=Paint.Style.FILL
        if(shownWidth>0)drawFit(c,shown,across(right-shownWidth,right),size*.92f,if(rtl)Paint.Align.LEFT else Paint.Align.RIGHT,ink,bold=false)
        continue
      }
      if(swatches.isNotEmpty()) {
        val start=if(rtl)pad+vw+gap else pad+titleWidth+gap;val available=max(1f,if(rtl)right-titleWidth-gap-start else right-vw-gap-start);val step=available/swatches.size;val side=min(size,step*.78f)
        swatches.forEachIndexed {i,colour->val box=RectF(start+i*step,y+(l-side)/2,start+i*step+side,y+(l+side)/2)
          fill.color=colour;c.drawRect(box,fill);fill.color=ink;fill.style=Paint.Style.STROKE;fill.strokeWidth=if(row.selectedSwatch?.invoke()==i)2*density else .5f*density;c.drawRect(box,fill);fill.style=Paint.Style.FILL}
      }
      drawFit(c,shown,across(right-vw,right),size*.92f,if(rtl)Paint.Align.LEFT else Paint.Align.RIGHT,ink,bold=false,english=game)
    }
    if(!whole) {
      val track=h-l*3.1f
      fill.color=Colors.alpha(style.ink,.2f);c.drawRect(w-5*density,l,w-2*density,l+track,fill)
      fill.color=style.ink;val thumb=l+track*scroll/max(1,m.rows.size)
      c.drawRect(w-5*density,thumb,w-2*density,thumb+max(4*density,track*items.size/max(1,m.rows.size)),fill)
    }
    fill.color=Colors.alpha(style.ink,.35f);c.drawRect(pad,footer,w-pad,footer+density,fill)
    val help=if(game)L10n.englishCapitals(m.help) else L10n.upper(menuHelp(m))
    val area=RectF(pad,footer+l*.15f,w-pad,footer+l*1.27f)
    // A long help text gets smaller letters until all of it fits above the key hints; it is never cut off.
    fun helpBlock(s:Float):StaticLayout{font(s,false);L10n.letterForms(text,game);text.color=style.ink;text.textAlign=Paint.Align.LEFT;text.clearShadowLayer()
      return StaticLayout.Builder.obtain(help,0,help.length,text,max(1,area.width().toInt())).setIncludePad(false).setAlignment(Layout.Alignment.ALIGN_CENTER).setTextDirection(L10n.lineDirection).build()}
    val block=helpBlock(HelpSize.fit(size*if(game).85f else .78f,.5f*density,area.height()+.5f){helpBlock(it).height.toFloat()})
    // A game's help stands in the middle of its room, between the rule and the key hints.
    val drop=if(game)max(0f,(area.height()-block.height)/2) else 0f
    c.save();c.clipRect(area);c.translate(area.left,area.top+drop);block.draw(c);c.restore()
    // The foot draws the two keys it names, the green check key and the red back key; a narrow
    // glass closes the gaps, then shrinks and narrows the line, so it never loses a word.
    val foot=RectF(pad,h-l*.82f,w-pad,h-l*.06f)
    drawPieces(c,m.navigationPieces,foot,size*.82f,bold=false)
  }
}
