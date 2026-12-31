package controller.plus

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A game's big button ([CockpitButton]) where it stands: its middle and its radius. */
internal data class BigKey(val button: CockpitButton, val x: Float, val y: Float, val r: Float) {
  val center get() = P(x, y)
  val rect get() = DesignRect(x - r, y - r, x + r, y + r)
}

/** What a touch lands on, on the wheel and the flight stick. */
internal sealed class SurfaceTarget {
  data class Key(val i: Int) : SurfaceTarget()
  /** A game's own big button, by its place in [SurfaceLayout.big]. */
  data class Big(val i: Int) : SurfaceTarget()
  /** L (0) and R (1), at the ends of the dash. */
  data class End(val i: Int) : SurfaceTarget()
  object Cross : SurfaceTarget()
  object Brake : SurfaceTarget()
  object Gas : SurfaceTarget()
  object Throttle : SurfaceTarget()
  object Fire : SurfaceTarget()
  object Menu : SurfaceTarget()
  object Select : SurfaceTarget()
  object Start : SurfaceTarget()
  /** CENTER on the wheel, LEVEL on the flight stick. */
  object Center : SurfaceTarget()
  /** The key that says DISCONNECT while the game is gone: START on a game's own dash, or else SELECT. */
  object Leave : SurfaceTarget()
  object Hub : SurfaceTarget()
  object Rim : SurfaceTarget()
  object Instrument : SurfaceTarget()
}

/**
 * Who holds what on the wheel and the flight stick: fingers, a phone's volume keys and a screen reader, each by a
 * number of its own. What several hold comes up with the last of them.
 */
internal class Holds {
  private val held = HashMap<Int, SurfaceTarget>()
  operator fun get(id: Int) = held[id]
  operator fun contains(t: SurfaceTarget) = held.containsValue(t)
  val ids get() = held.keys.toList()
  /** [id] goes down on [t]. True when nobody held it before. */
  fun down(id: Int, t: SurfaceTarget): Boolean {
    val first = t !in this
    // The pedals, the lever, the D-pad, the rim and the instrument follow the finger that has them.
    val follows = t == SurfaceTarget.Brake || t == SurfaceTarget.Gas || t == SurfaceTarget.Throttle || t == SurfaceTarget.Cross || t == SurfaceTarget.Rim || t == SurfaceTarget.Instrument
    if (first || !follows) held[id] = t
    return first
  }
  /** What comes up as [id] lets go: null while somebody else still holds it. */
  fun up(id: Int): SurfaceTarget? = held.remove(id)?.takeIf { it !in this }
  fun clear() = held.clear()
}

/**
 * Wheel and flight geometry in the native 460-unit canvas, shared by drawing and touch. Both are a
 * whole gamepad with a wheel or an instrument in its middle: the pedals or the throttle stand at
 * the edges, a D-pad and the four buttons lie where the thumbs rest, L and R are set into the ends
 * of the dash under the index fingers.
 *
 * With a [cockpit] the game says what it uses. Then its own big keys ([big]) take the places of the
 * D-pad and the four buttons, L, R and SELECT are not there, the display between the dash's three
 * keys is half as wide again and START is a round engine key.
 */
internal class SurfaceLayout(val fit: ScreenFit, val mode: ControllerMode, val lock: Float = 45f, val gasStays: Boolean = true, val cockpit: Cockpit? = null, practice: Boolean = false) {
  val handheld = if (practice) PracticeSurface(fit) else null
  val width = fit.width
  val height = fit.height
  val bounds = fit.hardware
  val controls = fit.controls
  private val wheel = mode == ControllerMode.WHEEL
  private val cx = width / 2
  private val edge = fit.side + 10
  private val dy = max(0f, (height - 460) / 2)
  /** Half the hump in the middle of the dash, and what is left of the dash on each side of it. */
  private val hump = if (cockpit != null) min(430f, bounds.width() - 344) / 2 else if (wheel) 154f else 170f
  private val wing = bounds.width() / 2 - hump
  // A game's own dash has three keys, which share the wings. MENU and START keep clear of the room
  // for gestures at the screen's edges.
  val menu = handheld?.key(0) ?: if (cockpit != null) P(max(bounds.left + wing * .31f, controls.left + 23), 70f) else P(cx - 260, 70f)
  /** Not there with a [cockpit]. */
  val select = handheld?.key(3) ?: P(cx - 192, 70f)
  val start = handheld?.key(2) ?: if (cockpit != null) P(min(bounds.right - wing * .5f, controls.right - 40), 80f) else P(cx + 192, 70f)
  val center = handheld?.key(1) ?: if (cockpit != null) P(bounds.left + wing * .72f, 70f) else P(cx + 260, 70f)
  val hood = handheld?.display?.bezel ?: DesignRect(cx - hump, 8f, cx + hump, 128f)
  /** The dash: one straight module across the top, with a hump for the shift lights or the lamps. */
  val wings = DesignRect(bounds.left, 32f, bounds.right, 128f)
  val bezel = handheld?.display?.bezel ?: (if (cockpit != null) hump - 20 else if (wheel) 134f else 138f).let { DesignRect(cx - it, if (wheel) 33f else 37f, cx + it, 119f) }

  /** From the plastic's edge to a pedal: 14 units, or as far as the room for gestures reaches in,
   *  where the plastic runs under it (Android keeps every control out of that room). The flight
   *  lever's grip stands 6 units out of its well. */
  private val inset = max(14f, controls.left - bounds.left + if (wheel) 3 else 6)
  /** The wheel is a picture to steer by; the thumbs get the room beside it. */
  private val podW = min((if (cockpit != null) 296 else 280) + inset, cx - bounds.left - 130)
  /** The field beside the pedal, where the thumb rests: the D-pad's recess on one side and the four
   *  buttons' on the other, or a game's big keys. */
  val dishR = (podW - 100 - inset) / 2
  private val left = P(bounds.left + podW - 8 - dishR, (136 + bounds.bottom) / 2)
  private val right = P(width - left.x, left.y)
  /** The four buttons lie under the thumb that is free: the right one while the gas stays, the left
   *  one while it springs back. The D-pad takes the other side. The flight stick's is on the left. */
  val cross = if (!wheel || gasStays) left else right
  val buttons = if (gasStays) right else left
  val arm = dishR * 0.83f
  /** The pedals end where their printed names still fit below them (a 12-unit lip, then 6). */
  val pedalBottom = min(min(432 + dy, bounds.bottom - 38), controls.bottom)
  val brake = DesignRect(bounds.left + inset, pedalBottom - PEDAL_HEIGHT, bounds.left + inset + PEDAL_WIDTH, pedalBottom)
  val gas = DesignRect(width - brake.right, brake.top, width - brake.left, brake.bottom)
  /** The flight's throttle: its well by the edge, as high as the wheel's pedals. */
  val well = brake
  /** Where BRAKE and GAS, or THROTTLE, are printed: a word is at most as wide as its plate, which stays
   *  plain where the shell has a pattern. */
  val namePlates = (if (wheel) listOf(brake, gas) else listOf(well)).map { DesignRect(it.left - 9, it.bottom + 12, it.right + 9, it.bottom + 32) }
  /** The lever's middle from zero (the bottom) up to full; below zero is the brake it springs back from. */
  val track = DesignRect(well.left, well.top + 28, well.right, well.bottom - 28 - BRAKE_ROOM)

  private val nominal = min(182f, max(112f, cx - (bounds.left + podW) - 12))
  private val up = sin(Math.toRadians(min(90f,16 + lock).toDouble())).toFloat()
  private val down = sin(Math.toRadians(max(0f,min(90f,lock - 16)).toDouble())).toFloat()
  private fun above(r: Float) = max(r,up * (r + 20) + 18)
  private fun below(r: Float) = max(r,down * (r + 20) + 18)
  val outer: Float = handheld?.outer ?: run {
    val available = bounds.bottom - bezel.bottom - 6
    if (above(nominal) + below(nominal) <= available) nominal else {
      var lo = 0f; var hi = nominal
      repeat(40) { val r = (lo + hi) / 2; if (above(r) + below(r) <= available) lo = r else hi = r }; lo
    }
  }
  val sweptTop = above(outer)
  val sweptBottom = below(outer)
  val hub get() = handheld?.hub ?: P(cx,max(bezel.bottom + 6 + sweptTop,min(298 + dy,bounds.bottom - sweptBottom)))
  /** Where the lowest key may end: 8 units inside its console, and above the room for gestures. */
  private val floor = min(bounds.bottom - 8, controls.bottom)
  val keyShift = min(min(0f, bounds.bottom - 24 - (438 + dy)), controls.bottom - (450 + dy))
  /** Where the FIRE console's B X Y, their dish and the console's left side hang from. */
  private val console = width - edge - 116
  /** Its three keys stand in a bow, the middle one halfway. */
  private val top = max(192f, 200 + dy + keyShift)
  private val low = 408 + dy + keyShift
  private val mid = (top + low) / 2
  /** How far the wheel's keys of radius [r] stand from the middle of their diamond: to the sides, and up and down. */
  private fun keyRun(r: Float) = dishR - r - KEY_RIM
  private fun keyRise(r: Float) = min(dishR * 1.08f, min(bounds.bottom - 8 - KEY_RIM, controls.bottom) - buttons.y - r)
  /** Four keys in a tall diamond on the wheel: each is wider than a thumb, and the whole console is theirs. On a
   *  short screen the keys get smaller, so that four units always stay between two of them. */
  val keyR = if (wheel) {
    var r = min(dishR * 0.45f, (dishR - KEY_RIM) / 2 - 1)
    while (r >= 8 && min(hypot(keyRun(r), keyRise(r)), 2 * min(keyRun(r), keyRise(r))) < 2 * r + 4 - .001f) r -= .5f
    r
  } else min(42f, hypot(26f, (low - top) / 2) / 2 - 2)
  /** Centre and standard button index (0 bottom, 1 right, 2 left, 3 top), as on the gamepad; the
   *  flight's FIRE is 0. None with a [cockpit]. */
  val keys: List<Pair<P, Int>> = if (cockpit != null) emptyList()
  else if (wheel) listOf(P(buttons.x, buttons.y + keyRise(keyR)) to 0, P(buttons.x + keyRun(keyR), buttons.y) to 1, P(buttons.x - keyRun(keyR), buttons.y) to 2, P(buttons.x, buttons.y - keyRise(keyR)) to 3)
  else listOf(P(console - 112, top) to 3, P(console - 138, mid) to 2, P(console - 112, low) to 1)
  /** The dish under those keys, with [dishRadius] at its corners: upright round the wheel's diamond,
   *  round the flight's B X Y. */
  val dish = if (wheel) (keyRise(keyR) + keyR + KEY_RIM).let { DesignRect(buttons.x - dishR, buttons.y - it, buttons.x + dishR, buttons.y + it) }
    else (keyR + KEY_RIM).let { DesignRect(console - 138 - it, top - it, console - 112 + it, low + it) }
  val dishRadius = if (wheel) dishR else keyR + KEY_RIM + 2
  /** How wide the side consoles are. Without a button of the game beside it, a pedal's is as wide as the
   *  pedal needs; without one under the right thumb the flight stick has no right console. */
  private val leftW = if (cockpit != null && cockpit.left.isEmpty()) inset + 90 else podW
  private val rightW = if (cockpit == null) (if (wheel) podW else bounds.right - console + 196)
    else if (wheel) (if (cockpit.right.isEmpty()) inset + 90 else podW)
    else if (cockpit.right.isEmpty()) 0f else podW - 20
  /** A game's own big keys: the left side's, then the right side's, the main one first. */
  val big: List<BigKey> = if (cockpit == null) emptyList()
    else if (handheld != null) handheld.big(cockpit, wheel, brake.right + 8 - bounds.left)
    else side(cockpit.left, left.x, dishR, false) +
    (if (wheel) side(cockpit.right, right.x, dishR, true)
      // Flight's right thumb has the whole console, up to the room for gestures: no pedal stands there.
      else min(bounds.right - 10, controls.right).let { end -> (bounds.right - rightW + 10).let { from -> side(cockpit.right, (from + end) / 2, (end - from) / 2, true) } })
  /** One key stands in the middle of its console, level with the pedal; two share the field from top to bottom. */
  private fun side(list: List<CockpitButton>, x: Float, a: Float, right: Boolean) =
    if (list.size < 2) bigKeys(list, P(x, left.y), a, floor - left.y, right)
    else bigKeys(list, P(x, (144 + floor) / 2), a, (floor - 144) / 2, right)
  private val plateMin = bounds.left + leftW + 10
  private val plateMax = if (cockpit != null) bounds.right - rightW - 10 else console - 200
  val instrument = handheld?.instrument ?: P((plateMin + plateMax) / 2, 292 + dy)
  /** As large as the room between the consoles, which a cutout on a short screen makes narrow. */
  val plateSize = handheld?.plateSize ?: min(min(300f, max(160f, plateMax - plateMin)), 2 * (bounds.bottom - 6 - instrument.y))
  val plate = DesignRect(instrument.x - plateSize / 2, instrument.y - plateSize / 2,
    instrument.x + plateSize / 2, instrument.y + plateSize / 2)
  /** The instrument is drawn for a plate of 300 and scaled as one: ring, screws, ladder, aircraft. */
  val plateScale = plateSize / 300
  val screwOffset = 124 * plateScale
  /** The side consoles: separate modules below the dash, inside the screen. */
  val pods = handheld?.pods ?: listOfNotNull(DesignRect(bounds.left, 136f, bounds.left + leftW, bounds.bottom),
    if (rightW > 0) DesignRect(bounds.right - rightW, 136f, bounds.right, bounds.bottom) else null)
  /** FIRE sits in the middle of its console's room right of the dish, so its guard collar stands
   *  clear of the dish and of the console's edge by the same gap. */
  val fire = P((dish.right + bounds.right) / 2, mid)
  /** L and R, set into the ends of the dash. They end clear of the round keys' wells on the narrowest
   *  screens. None with a [cockpit]. */
  val ends: List<DesignRect> = if (cockpit != null) emptyList() else (bounds.left + inset - 3).let { from ->
    val length = min(122f, cx - 295 - from)
    listOf(DesignRect(from, 45f, from + length, 115f), DesignRect(width - from - length, 45f, width - from, 115f))
  }

  /**
   * What a touch at a design point lands on. A drawn control always answers itself; the room round
   * it goes to the nearest: the round keys, the dash's small keys ([dash], see [dashHits]), L and R
   * out to the corner of the screen (where the index finger comes over the edge), the D-pad's whole
   * recess, then [dragged] (the wheel or the instrument, when it is turned by hand) and last the
   * pedals or the throttle, which reach furthest. A game's big keys get all of their console beside
   * the pedal, so a thumb never has to aim. Above and below a pedal nothing answers: there a tall
   * tablet's edge rests in the hand. While the game is [gone] one of the dash's keys says DISCONNECT.
   */
  fun target(p: P, dash: List<DesignRect>, gone: Boolean = false, dragged: (P) -> SurfaceTarget? = { null }): SurfaceTarget? {
    if (!wheel && cockpit == null && hypot(p.x - fire.x, p.y - fire.y) < FIRE_RADIUS + 18) return SurfaceTarget.Fire
    // The flight lever's grip comes as near as 10 units to a big key.
    nearestBig(p) { true }?.let { if (away(p, it) < 10) return SurfaceTarget.Big(it) }
    // The nearest key: the rooms round four close keys overlap, and each key's own cap stays its own.
    keys.indices.minByOrNull { keys[it].first.let { at -> hypot(p.x - at.x, p.y - at.y) } }?.let { i ->
      if (keys[i].first.let { at -> hypot(p.x - at.x, p.y - at.y) } < keyR + 14) return SurfaceTarget.Key(i)
    }
    if (dash[2].contains(p)) return if (gone && cockpit != null) SurfaceTarget.Leave else SurfaceTarget.Start
    if (dash[1].contains(p)) return if (gone) SurfaceTarget.Leave else SurfaceTarget.Select
    if (dash[0].contains(p)) return SurfaceTarget.Menu
    if (dash[3].contains(p)) return SurfaceTarget.Center
    if (ends.isNotEmpty() && p.y < 126) {
      if (p.x < ends[0].right + 6) return SurfaceTarget.End(0)
      if (p.x > ends[1].left - 6) return SurfaceTarget.End(1)
    }
    if (cockpit == null && hypot(p.x - cross.x, p.y - cross.y) < dishR + 8) return SurfaceTarget.Cross
    if (wheel) dragged(p)?.let { return it }
    fun near(r: DesignRect, x: Float) = p.x >= r.left - x && p.x < r.right + x && p.y >= r.top - 26 && p.y < r.bottom + 26
    if (wheel) {
      if (near(brake, 24f)) return SurfaceTarget.Brake
      if (near(gas, 24f)) return SurfaceTarget.Gas
    } else if (near(well, 26f)) return SurfaceTarget.Throttle
    if (!wheel) dragged(p)?.let { return it }
    // The rest of a console beside its pedal is its big key's. The flight stick's right one has no
    // pedal, so there it goes out to the screen's edge.
    if (p.y < 130) return null
    val right = p.x > cx
    val console = if (!right) p.x >= brake.right + 24 && p.x < pods[0].right else pods.size > 1 && p.x >= pods[1].left && (!wheel || p.x < gas.left - 24)
    return if (console) nearestBig(p) { (it.x > cx) == right }?.let { SurfaceTarget.Big(it) } else null
  }
  /** How far [p] is from the edge of big key [i]; negative on it. */
  private fun away(p: P, i: Int) = big[i].let { hypot(p.x - it.x, p.y - it.y) - it.r }
  private fun nearestBig(p: P, among: (BigKey) -> Boolean) = big.indices.filter { among(big[it]) }.minByOrNull { away(p, it) }
  /** The D-pad directions under a thumb at [p]: none at the dead centre, two on a diagonal. */
  fun directions(p: P): Set<Int> {
    val x = p.x - cross.x; val y = p.y - cross.y
    return if (hypot(x, y) < dishR * 0.16f) emptySet() else dpadDirections(Math.toDegrees(atan2(y, x).toDouble()).toFloat(), false)
  }
  /** The D-pad's four arms (up, down, left, right), each at least [minimum] units across. */
  fun arms(minimum: Float): List<DesignRect> {
    val side = max(arm * 0.7f, minimum)
    val reach = max(arm * 0.66f, side)
    return listOf(P(0f, -1f), P(0f, 1f), P(-1f, 0f), P(1f, 0f)).map { d ->
      val x = cross.x + d.x * reach; val y = cross.y + d.y * reach
      DesignRect(x - side / 2, y - side / 2, x + side / 2, y + side / 2)
    }
  }

  /** The dash's small keys: MENU, SELECT, START and CENTER or LEVEL. Each of the three on a game's own
   *  dash has the whole of its wing, up to the corner of the screen. */
  fun dashHits(minimum: Float): List<DesignRect> = if (handheld != null) {
    listOf(menu, select, start, center).map { at ->
      val half = max(32f, minimum / 2)
      DesignRect(at.x - half, at.y - half, at.x + half, at.y + half)
    }
  } else if (cockpit != null) ((menu.x + center.x) / 2).let { cut ->
    listOf(DesignRect(0f, 0f, cut, 130f), DesignRect(0f, 0f, 0f, 0f), DesignRect(hood.right, 0f, width, 130f), DesignRect(cut, 0f, hood.left, 130f))
  } else touchRects(listOf(menu,select,start,center).mapIndexed { i,c ->
    val w = if(i == 1 || i == 2)60f else 40f; val h = if(i == 1 || i == 2)24f else 40f
    DesignRect(c.x-w/2,c.y-h/2,c.x+w/2,c.y+h/2)
  },minimum,DesignRect(0f,0f,width,height))
  fun traceDash(p: BodyContour) = traceDash(p, hood, wings)
  fun tracePod(index: Int, p: BodyContour) = tracePod(p, pods[index], index == 1, width, hood)

  companion object {
    const val PEDAL_WIDTH = 76f
    const val PEDAL_HEIGHT = 243f
    /** The flight lever's way below zero. */
    const val BRAKE_ROOM = 46f
    const val FIRE_RADIUS = 58f
    /** START as an engine key, on a game's own dash. */
    const val ENGINE_RADIUS = 36f
    /** From the wheel's four keys, or the flight's three, to the edge of their dish. */
    private const val KEY_RIM = 6f

    /**
     * One or two big keys in a field that reaches [a] to each side of its middle [at] and [b] up and
     * down. Beside a pedal two are equally large and stand on the arc the thumb draws from the corner of
     * the phone. With a whole console the main one fills the thumb's place and the second is smaller,
     * above it and further in.
     */
    fun bigKeys(list: List<CockpitButton>, at: P, a: Float, b: Float, right: Boolean): List<BigKey> {
      val out = if (right) 1 else -1
      if (list.size < 2) return list.map { BigKey(it, at.x, at.y, min(min(a, b), 112f)) }
      if (a > 120) {
        val r = min(a * .7f, b * .68f); val q = min(a * .4f, b * .4f)
        return listOf(BigKey(list[0], at.x + out * (a - r), at.y + (b - r) * .8f, r), BigKey(list[1], at.x - out * (a - q), at.y - (b - q) * .94f, q))
      }
      val r = min(a * .7f, b * .48f); val dx = a - r; val dy = min(b - r, r + 14)
      return listOf(BigKey(list[0], at.x - out * dx, at.y + dy, r), BigKey(list[1], at.x + out * dx, at.y - dy, r))
    }
    fun traceDash(p: BodyContour, h: DesignRect, w: DesignRect, r: Float = 20f) {
      val hr = 24f; val bottom = w.bottom
      p.move(P(w.left + r, w.top)); p.line(P(h.left - 12, w.top))
      p.curve(P(h.left, w.top), P(h.left, h.top), P(h.left + hr, h.top))
      p.line(P(h.right - hr, h.top))
      p.curve(P(h.right, h.top), P(h.right, w.top), P(h.right + 12, w.top))
      p.line(P(w.right - r, w.top)); p.arc(P(w.right - r, w.top + r), r, -90f, 90f)
      p.line(P(w.right, bottom - r)); p.arc(P(w.right - r, bottom - r), r, 0f, 90f)
      p.line(P(h.right + 12, bottom))
      p.curve(P(h.right, bottom), P(h.right, h.bottom), P(h.right - hr, h.bottom))
      p.line(P(h.left + hr, h.bottom))
      p.curve(P(h.left, h.bottom), P(h.left, bottom), P(h.left - 12, bottom))
      p.line(P(w.left + r, bottom)); p.arc(P(w.left + r, bottom - r), r, 90f, 90f)
      p.line(P(w.left, w.top + r)); p.arc(P(w.left + r, w.top + r), r, 180f, 90f)
      p.close()
    }

    fun tracePod(p: BodyContour, b: DesignRect, mirror: Boolean, width: Float, hood: DesignRect, r: Float = 30f) {
      val k = 0.5522847498307936f
      val outer = if (mirror) width - b.right else b.left; val inner = outer + b.width()
      val top = b.top; val bottom = b.bottom; val cut = hood.left - 8; val low = hood.bottom + 8
      if (inner <= cut || top >= low) { p.roundedRect(b, r); return }
      fun pt(x: Float, y: Float) = P(if (mirror) width - x else x, y)
      val cr = min(20f, min((cut - outer) / 2, (low - top) / 2))
      p.move(pt(outer + r, top)); p.line(pt(cut - cr, top))
      p.curve(pt(cut - cr + k * cr, top), pt(cut, top + cr - k * cr), pt(cut, top + cr))
      p.line(pt(cut, low - 8)); p.curve(pt(cut, low), pt(inner, low), pt(inner, low + cr))
      p.line(pt(inner, bottom - r)); p.curve(pt(inner, bottom - r + k * r), pt(inner - r + k * r, bottom), pt(inner - r, bottom))
      p.line(pt(outer + r, bottom)); p.curve(pt(outer + r - k * r, bottom), pt(outer, bottom - r + k * r), pt(outer, bottom - r))
      p.line(pt(outer, top + r)); p.curve(pt(outer, top + r - k * r), pt(outer + r - k * r, top), pt(outer + r, top))
      p.close()
    }
  }
}


internal fun touchRects(rects: List<DesignRect>, minimum: Float, bounds: DesignRect, slop: Float = 0f): List<DesignRect> {
  val wanted=rects.map { r -> DesignRect(max(bounds.left,r.centerX()-max(r.width()+2*slop,minimum)/2),max(bounds.top,r.centerY()-max(r.height()+2*slop,minimum)/2),min(bounds.right,r.centerX()+max(r.width()+2*slop,minimum)/2),min(bounds.bottom,r.centerY()+max(r.height()+2*slop,minimum)/2)) }
  return wanted.mapIndexed { i,a ->
    val r=rects[i];var left=a.left;var right=a.right;var top=a.top;var bottom=a.bottom
    rects.forEachIndexed { j,s -> if(i != j) {
      val b=wanted[j]
      if(a.right>b.left && b.right>a.left && a.bottom>b.top && b.bottom>a.top) {
        val gx=max(s.left-r.right,r.left-s.right);val gy=max(s.top-r.bottom,r.top-s.bottom)
        if(gx>=0 && (gy<0 || gx>=gy)) {
          if(s.centerX()>r.centerX())right=min(right,max(r.right,min(s.left,(a.right+b.left)/2))) else left=max(left,max(s.right,min(r.left,(b.right+a.left)/2)))
        } else if(gy>=0) {
          if(s.centerY()>r.centerY())bottom=min(bottom,max(r.bottom,min(s.top,(a.bottom+b.top)/2))) else top=max(top,max(s.bottom,min(r.top,(b.bottom+a.top)/2)))
        }
      }
    } }
    DesignRect(left,top,max(left,right),max(top,bottom))
  }
}
