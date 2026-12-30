package controller.plus

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** What a touch lands on, on the wheel and the flight stick. */
internal sealed class SurfaceTarget {
  data class Key(val i: Int) : SurfaceTarget()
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
  object Hub : SurfaceTarget()
  object Rim : SurfaceTarget()
  object Instrument : SurfaceTarget()
}

/**
 * Wheel and flight geometry in the native 460-unit canvas, shared by drawing and touch. Both are a
 * whole gamepad with a wheel or an instrument in its middle: the pedals or the throttle stand at
 * the edges, a D-pad and the four buttons lie where the thumbs rest, L and R are set into the ends
 * of the dash under the index fingers.
 */
internal class SurfaceLayout(val fit: ScreenFit, val mode: ControllerMode, val lock: Float = 45f, val gasStays: Boolean = true) {
  val width = fit.width
  val height = fit.height
  val bounds = fit.hardware
  val controls = fit.controls
  private val wheel = mode == ControllerMode.WHEEL
  private val cx = width / 2
  private val edge = fit.side + 10
  private val dy = max(0f, (height - 460) / 2)
  val menu = P(cx - 260, 70f)
  val select = P(cx - 192, 70f)
  val start = P(cx + 192, 70f)
  val center = P(cx + 260, 70f)
  val hood = if (wheel) DesignRect(cx - 154, 8f, cx + 154, 128f) else DesignRect(cx - 170, 8f, cx + 170, 128f)
  /** The dash: one straight module across the top, with a hump for the shift lights or the lamps. */
  val wings = DesignRect(bounds.left, 32f, bounds.right, 128f)
  val bezel = if (wheel) DesignRect(cx - 134, 33f, cx + 134, 119f) else DesignRect(cx - 138, 37f, cx + 138, 119f)

  /** From the plastic's edge to a pedal: 14 units, or as far as the room for gestures reaches in,
   *  where the plastic runs under it (Android keeps every control out of that room). The flight
   *  lever's grip stands 6 units out of its well. */
  private val inset = max(14f, controls.left - bounds.left + if (wheel) 3 else 6)
  /** The wheel is a picture to steer by; the thumbs get the room beside it. */
  private val podW = min(280 + inset, cx - bounds.left - 130)
  /** The round recesses under the D-pad and the four buttons. */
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
  /** The lever's middle from zero (the bottom) up to full; below zero is the brake it springs back from. */
  val track = DesignRect(well.left, well.top + 28, well.right, well.bottom - 28 - BRAKE_ROOM)

  private val nominal = min(182f, max(112f, cx - (bounds.left + podW) - 12))
  private val up = sin(Math.toRadians(min(90f,16 + lock).toDouble())).toFloat()
  private val down = sin(Math.toRadians(max(0f,min(90f,lock - 16)).toDouble())).toFloat()
  private fun above(r: Float) = max(r,up * (r + 20) + 18)
  private fun below(r: Float) = max(r,down * (r + 20) + 18)
  val outer: Float = run {
    val available = bounds.bottom - bezel.bottom - 6
    if (above(nominal) + below(nominal) <= available) nominal else {
      var lo = 0f; var hi = nominal
      repeat(40) { val r = (lo + hi) / 2; if (above(r) + below(r) <= available) lo = r else hi = r }; lo
    }
  }
  val sweptTop = above(outer)
  val sweptBottom = below(outer)
  val hub get() = P(cx,max(bezel.bottom + 6 + sweptTop,min(298 + dy,bounds.bottom - sweptBottom)))
  val keyShift = min(min(0f, bounds.bottom - 24 - (438 + dy)), controls.bottom - (438 + dy))
  /** Where the FIRE console's B X Y, their dish and the console's left side hang from. */
  private val console = width - edge - 116
  val keyR = if (wheel) dishR * 0.335f else 30f
  /** Centre and standard button index (0 bottom, 1 right, 2 left, 3 top), as on the gamepad; the flight's FIRE is 0. */
  val keys = if (wheel) (dishR * 0.55f).let { d -> listOf(P(buttons.x, buttons.y + d) to 0, P(buttons.x + d, buttons.y) to 1, P(buttons.x - d, buttons.y) to 2, P(buttons.x, buttons.y - d) to 3) }
  else listOf(P(console - 112, max(192f, 200 + dy + keyShift)) to 3,
    P(console - 138, 304 + dy + keyShift) to 2, P(console - 112, 408 + dy + keyShift) to 1)
  /** The flight's dish under B X Y (keys 30 units in radius). */
  val dish = DesignRect(console - 138 - 48, keys[0].first.y - 44, console - 138 - 48 + 122, keys[2].first.y + 44)
  private val cockpitMin = bounds.left + podW + 10
  private val cockpitMax = console - 138 - 30 - 32
  val instrument = P((cockpitMin + cockpitMax) / 2, 292 + dy)
  /** As large as the room between the consoles, which a cutout on a short screen makes narrow. */
  val plateSize = min(min(300f, max(160f, cockpitMax - cockpitMin)), 2 * (bounds.bottom - 6 - instrument.y))
  val plate = DesignRect(instrument.x - plateSize / 2, instrument.y - plateSize / 2,
    instrument.x + plateSize / 2, instrument.y + plateSize / 2)
  /** The instrument is drawn for a plate of 300 and scaled as one: ring, screws, ladder, aircraft. */
  val plateScale = plateSize / 300
  val screwOffset = 124 * plateScale
  /** The side consoles: separate modules below the dash, inside the screen. */
  val pods = listOf(DesignRect(bounds.left, 136f, bounds.left + podW, bounds.bottom),
    DesignRect(if (wheel) bounds.right - podW else console - 196, 136f, bounds.right, bounds.bottom))
  /** FIRE sits in the middle of its console's room right of the dish, so its guard collar stands
   *  clear of the dish and of the console's edge by the same gap. */
  val fire = P((dish.right + bounds.right) / 2, 304 + dy + keyShift)
  /** L and R, set into the ends of the dash. They end clear of the round keys' wells on the narrowest screens. */
  val ends = (bounds.left + inset - 3).let { from ->
    val length = min(122f, cx - 295 - from)
    listOf(DesignRect(from, 45f, from + length, 115f), DesignRect(width - from - length, 45f, width - from, 115f))
  }

  /**
   * What a touch at a design point lands on. A drawn control always answers itself; the room round
   * it goes to the nearest: the round keys, the dash's small keys ([dash], see [dashHits]), L and R
   * out to the corner of the screen (where the index finger comes over the edge), the D-pad's whole
   * recess, then [dragged] (the wheel or the instrument, when it is turned by hand) and last the
   * pedals or the throttle, which reach furthest.
   */
  fun target(p: P, dash: List<DesignRect>, dragged: (P) -> SurfaceTarget? = { null }): SurfaceTarget? {
    if (!wheel && hypot(p.x - fire.x, p.y - fire.y) < FIRE_RADIUS + 18) return SurfaceTarget.Fire
    // The nearest key: the rooms round four close keys overlap, and each key's own cap stays its own.
    keys.indices.minByOrNull { keys[it].first.let { at -> hypot(p.x - at.x, p.y - at.y) } }?.let { i ->
      if (keys[i].first.let { at -> hypot(p.x - at.x, p.y - at.y) } < keyR + 14) return SurfaceTarget.Key(i)
    }
    if (dash[2].contains(p)) return SurfaceTarget.Start
    if (dash[1].contains(p)) return SurfaceTarget.Select
    if (dash[0].contains(p)) return SurfaceTarget.Menu
    if (dash[3].contains(p)) return SurfaceTarget.Center
    if (p.y < 126) {
      if (p.x < ends[0].right + 6) return SurfaceTarget.End(0)
      if (p.x > ends[1].left - 6) return SurfaceTarget.End(1)
    }
    if (hypot(p.x - cross.x, p.y - cross.y) < dishR + 8) return SurfaceTarget.Cross
    if (wheel) dragged(p)?.let { return it }
    fun near(r: DesignRect, x: Float) = p.x >= r.left - x && p.x < r.right + x && p.y >= r.top - 26 && p.y < r.bottom + 26
    if (wheel) {
      if (near(brake, 24f)) return SurfaceTarget.Brake
      if (near(gas, 24f)) return SurfaceTarget.Gas
    } else if (near(well, 26f)) return SurfaceTarget.Throttle
    return if (wheel) null else dragged(p)
  }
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

  fun dashHits(minimum: Float): List<DesignRect> = touchRects(listOf(menu,select,start,center).mapIndexed { i,c ->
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
