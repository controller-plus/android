package controller.plus

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Wheel and flight geometry in the native 460-unit canvas, shared by drawing and touch. */
internal class SurfaceLayout(val fit: ScreenFit, val mode: ControllerMode, val lock: Float = 45f) {
  val width = fit.width
  val height = fit.height
  val bounds = fit.hardware
  val controls = fit.controls
  private val wheel = mode == ControllerMode.WHEEL
  private val cx = width / 2
  private val edge = fit.side + 10
  private val dy = max(0f, (height - 460) / 2)
  private val row = if (wheel) 62f else 60f
  val menu = P(cx - 260, row)
  val select = P(cx - 192, row)
  val start = P(cx + 192, row)
  val center = P(cx + 260, row)
  val hood = if (wheel) DesignRect(cx - 154, 8f, cx + 154, 148f) else DesignRect(cx - 170, 8f, cx + 170, 134f)
  val wings = DesignRect(bounds.left, 32f, bounds.right, 108f)
  val bezel = if (wheel) DesignRect(cx - 128, 32f, cx + 128, 124f) else DesignRect(cx - 138, 38f, cx + 138, 120f)

  val pedalBottom = min(min(432 + dy, bounds.bottom - 38), controls.bottom)
  val brake = DesignRect(edge + 10, pedalBottom - 254, edge + 116, pedalBottom)
  val gas = DesignRect(width - edge - 116, pedalBottom - 266, width - edge - 10, pedalBottom)
  val leftKeysX = edge + 198
  val rightKeysX = width - edge - 198
  private val nominal = min(182f,max(118f,cx - (leftKeysX + 32 + 14) - 10 - 24))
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
  val hub get() = P(cx,max(bezel.bottom + 6 + sweptTop,min(306 + dy,bounds.bottom - sweptBottom)))
  // Include the throttle grip's 24-unit half-height at the bottom of its travel.
  private val leverBottom = min(min(404 + dy, bounds.bottom - 52), controls.bottom - 24)
  val lever = DesignRect(edge + 88, leverBottom - 232, edge + 122, leverBottom)
  val keyShift = min(min(0f, bounds.bottom - 24 - (438 + dy)), controls.bottom - (438 + dy))
  private val wheelKeyShift = min(0f, controls.bottom - (372 + dy))
  /** Where the FIRE console's B X Y, their dish and the console's left side hang from. */
  private val console = width - edge - 116
  val keys = if (wheel) listOf(P(rightKeysX, 340 + dy + wheelKeyShift) to 0, P(rightKeysX, 246 + dy + wheelKeyShift) to 1,
    P(leftKeysX, 340 + dy + wheelKeyShift) to 2, P(leftKeysX, 246 + dy + wheelKeyShift) to 3)
  else listOf(P(console - 112, max(192f, 200 + dy + keyShift)) to 3,
    P(console - 138, 304 + dy + keyShift) to 2, P(console - 112, 408 + dy + keyShift) to 1)
  /** The flight's dish under B X Y (keys 30 units in radius). */
  val dish = DesignRect(console - 138 - 48, keys[0].first.y - 44, console - 138 - 48 + 122, keys[2].first.y + 44)
  private val cockpitMin = lever.right + 164
  private val cockpitMax = console - 138 - 30 - 32
  val instrument = P((cockpitMin + cockpitMax) / 2, 292 + dy)
  val plateSize = min(min(300f, max(200f, cockpitMax - cockpitMin)), 2 * (bounds.bottom - 6 - instrument.y))
  val plate = DesignRect(instrument.x - plateSize / 2, instrument.y - plateSize / 2,
    instrument.x + plateSize / 2, instrument.y + plateSize / 2)
  val screwOffset = plateSize / 2 - 26
  val pods = if (wheel) listOf(DesignRect(bounds.left, 114f, leftKeysX + 54, bounds.bottom),
    DesignRect(rightKeysX - 54, 114f, bounds.right, bounds.bottom))
  else listOf(DesignRect(bounds.left, 114f, min(lever.right + 150, hood.left - 8), bounds.bottom),
    DesignRect(console - 196, 142f, bounds.right, bounds.bottom))
  /** FIRE sits in the middle of its console's room right of the dish, so its guard collar stands
   *  clear of the dish and of the console's edge by the same gap. */
  val fire = P((dish.right + bounds.right) / 2, 304 + dy + keyShift)

  fun dashHits(minimum: Float): List<DesignRect> = touchRects(listOf(menu,select,start,center).mapIndexed { i,c ->
    val w = if(i == 1 || i == 2)60f else 40f; val h = if(i == 1 || i == 2)24f else 40f
    DesignRect(c.x-w/2,c.y-h/2,c.x+w/2,c.y+h/2)
  },minimum,DesignRect(0f,0f,width,height))
  fun traceDash(p: BodyContour) = traceDash(p, hood, wings)
  fun tracePod(index: Int, p: BodyContour) = tracePod(p, pods[index], index == 1, width, hood)

  companion object {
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
