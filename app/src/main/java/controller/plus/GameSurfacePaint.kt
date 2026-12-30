package controller.plus

import android.graphics.*
import controller.plus.GameSurfaceModel.Box
import controller.plus.GameSurfaceModel.Layout
import org.json.JSONObject
import java.util.Locale
import kotlin.math.*

/** Canvas port of SDK web/surface-paint.mjs. All coordinates are the same design units. */
internal class GameSurfacePaint(private val c: Canvas, private val pen: Pen, private val t: PadTheme) {
  companion object {
    /** A game's rotating tip under its LCD: the app's TIP in the player's language (its capitals
     *  are in the catalog), the game's words as it wrote them. English as before: "TIP: " and the tip. */
    fun tipLine(tip: String) = if (tip.isEmpty()) "" else tr("TIP: {0}", tip)
    data class LCD(val strip: Boolean, val glass: Box, val menu: P, val radius: Float, val quick: P? = null, val targetSize: Float = 44f)
    /** The body all of a game's parts stand on. */
    fun plate(box: Box): Path = Kit.rect(box.design().rect(), min(44f, min(box.w, box.h) / 2))
    fun lcdPadding(glass: Box) = max(8f, min(glass.h * .12f, glass.w * .06f))
    /** The bottom of the LCD meter's cells. Beside a timer in a strip's side column the timer's bar sits at mid-height,
     *  so the meter takes the bottom row under it (Ink Heist's drawing screen put its INK row on the bar). */
    fun meterBaseline(g: Box, pad: Float, stacked: Boolean, side: Float, timer: Boolean, statsTop: Float, timerBlock: Float, small: Float) =
      if (stacked) statsTop + timerBlock + small * 1.05f else if (side > 0 && timer) g.y + g.h - pad else g.y + g.h - pad - if (timer) 15 else 5
    fun lcdGeometry(r: Box, withMenu: Boolean = true, quick: JSONObject? = null): LCD {
      val strip=r.w>=r.h*1.6f;val minimum=quick?.optDouble("minimum",44.0)?.toFloat()?:44f
      val gear=if(!withMenu)0f else if(quick!=null)max(58f,minimum+8f) else min(58f,max(44f,if(strip)r.h*.62f else r.w*.3f));val cx=r.x+r.w-12-gear/2+4
      val edge=if(strip&&r.h<96)8f else 12f
      return LCD(strip,if(strip||quick!=null)Box(r.x+12,r.y+edge,r.w-24-gear,r.h-edge*2)else Box(r.x+12,r.y+12,r.w-24,r.h-24-gear),
        if(quick!=null)P(cx,r.cy-minimum/2)else if(strip)P(cx,r.cy)else P(r.cx,r.y+r.h-12-gear/2+4),if(quick!=null)min(16f,minimum*.32f)else min(19f,gear*.34f),if(withMenu&&quick!=null)P(cx,r.cy+minimum/2)else null,minimum)
    }
    /** Touch targets of the round MENU and quick keys beside every LCD; `minimum` is the smallest target in design units. */
    fun roundKeys(layout: Layout, minimum: Float): List<Box> = layout.parts.filter { it.menu && it.node.optString("type") == "lcd" }.flatMap { part ->
      val g = lcdGeometry(part.rect, true, part.node.optJSONObject("quick")); val s = if (g.quick != null) g.targetSize else max(g.radius * 2 + 20, minimum)
      listOfNotNull(g.menu, g.quick).map { Box(it.x - s / 2, it.y - s / 2, s, s) }
    }
    fun disconnectBox(r: Box, menu: Boolean): Box {
      val g=lcdGeometry(r,menu).glass
      return if(g.w>=g.h*1.6f) {
        val w=min(140f,g.w*.38f);val h=min(44f,g.h-8)
        Box(g.x+g.w-w-4,g.cy-h/2,w,h)
      } else {
        val w=min(180f,g.w-16);val h=min(44f,g.h*.32f)
        Box(g.cx-w/2,g.y+g.h-h-4,w,h)
      }
    }
    /** Wire colours are CSS RRGGBBAA, Android colours are AARRGGBB. */
    fun color(s: String): Int = if (s.length == 9) Color.parseColor("#" + s.substring(7) + s.substring(1, 7)) else Color.parseColor(s)
    /** The LCD's room beside its text: a timer's and a meter's column in a strip. */
    private fun statsWidth(g: LCD, n: JSONObject) = if (g.strip && g.glass.h <= 170 && (n.has("timer") || n.has("meter"))) min(g.glass.w * .26f, 190f) else 0f
    private fun textWidth(g: LCD, n: JSONObject) = statsWidth(g, n).let { max(1f, g.glass.w - lcdPadding(g.glass) * 2 - it - if (it > 0) 16 else 0) }
    /** A strip is one row: the word as large as the glass allows, its note beside it, the pages at the end. */
    private fun oneRow(g: LCD, n: JSONObject) = g.strip && g.glass.h <= 170 && !n.optBoolean("entry")
    data class PageDot(val rect: Box, val selected: Boolean)
    fun pageDots(r: Box, n: JSONObject, menu: Boolean = true): List<PageDot> {
      val geometry = lcdGeometry(r, menu, n.optJSONObject("quick")); val g = geometry.glass
      val pages = n.optJSONObject("pages") ?: return emptyList()
      val count = pages.optInt("count")
      if (count <= 1) return emptyList()
      val pad = lcdPadding(g); val width = textWidth(geometry, n)
      val step = min(width * .3f, count * 14f) / count; val size = min(8f, step * .6f)
      val right = g.x + pad + width; val y = if (oneRow(geometry, n)) g.cy - size / 2 else g.y + pad + 3
      return List(count) { PageDot(Box(right - (count - it) * step, y, size, size), it == pages.optInt("index")) }
    }
    /** One size for all labels of a grid with pictures: the largest at which each fits its key on one line. */
    fun gridLabel(keys: List<GameSurfaceModel.Key>, measure: (String, Float) -> Float): Float {
      var size = 19f
      for ((k, r) in keys) if (k.optString("label").isNotEmpty() && k.has("icon"))
        while (size > 12 && measure(k.optString("label").uppercase(Locale.ROOT), size) > r.w - 16) size -= .5f
      return size
    }
  }
  private var opacity = 1f
  private fun opacityColor(k:Int) = if(opacity == 1f) k else Color.argb((Color.alpha(k)*opacity).toInt(),Color.red(k),Color.green(k),Color.blue(k))
  private fun gradient(c:Canvas,p:Path,colors:IntArray,x1:Float,y1:Float,x2:Float,y2:Float) = pen.linear(c,p,colors.map { opacityColor(it) }.toIntArray(),x1,y1,x2,y2)
  private fun radial(c:Canvas,p:Path,colors:IntArray,x:Float,y:Float,r:Float) = pen.radial(c,p,colors.map { opacityColor(it) }.toIntArray(),x,y,r)
  private fun stroke(c:Canvas,p:Path,k:Int,width:Float,glow:Int?=null,blur:Float=0f) = pen.stroke(c,p,opacityColor(k),width,glow?.let {opacityColor(it)},blur)
  private fun shade(k: Int, n: Float) = Colors.shade(k, n)
  private fun alpha(k: Int, a: Float) = Colors.alpha(k, a)
  private fun rr(r: Box, radius: Float) = Kit.rect(r.design().rect(), max(0f, min(radius, min(r.w, r.h) / 2)))
  private fun circle(x: Float, y: Float, r: Float) = Kit.circle(x, y, r)
  private fun fill(p: Path, k: Int) = pen.fillPath(c, p, opacityColor(k))
  private fun rect(x: Float, y: Float, w: Float, h: Float, k: Int) = fill(Kit.rect(RectF(x, y, x + w, y + h), 0f), k)
  private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
  /** Blur the shadow mask itself. A black source fill at the clip edge leaves a hairline on
   * Android's software canvas; it is not part of the web material. */
  private fun shadow(p: Path, blur: Float, dy: Float, k: Int, inside: Boolean) {
    val d = pen.dev(p)
    val mask = if (inside) {
      val b = RectF(); d.computeBounds(b, true)
      val pad = blur * pen.s * 4 + abs(dy) * pen.s * 2 + 4
      Path().apply {
        fillType = Path.FillType.EVEN_ODD
        addRect(b.left - pad, b.top - pad, b.right + pad, b.bottom + pad, Path.Direction.CW)
        addPath(d)
      }
    } else Path(d)
    mask.offset(0f, dy * pen.s)
    shadowPaint.color = opacityColor(k)
    shadowPaint.maskFilter = BlurMaskFilter(max(.01f, blur * pen.s * .87f), BlurMaskFilter.Blur.NORMAL)
    c.save()
    if (inside) c.clipPath(d) else c.clipOutPath(d)
    c.drawPath(mask, shadowPaint)
    c.restore()
    shadowPaint.maskFilter = null
  }
  private fun inner(p: Path, blur: Float, dy: Float, k: Int) = shadow(p, blur, dy, k, true)
  private fun drop(p: Path, blur: Float, dy: Float, k: Int = color("#00000099")) {
    shadow(p, blur, dy, k, false)
    if(opacity < 1f) fill(p,Color.BLACK)
  }
  private fun linear(p: Path, colors: IntArray, y: Float, h: Float) = gradient(c, p, colors, 0f, y, 0f, y + h)
  private fun recess(p: Path, k: Int, y: Float, h: Float, depth: Float = 1f) {
    linear(p, intArrayOf(shade(k, -.1f * depth), k, shade(k, .06f * depth)), y, h)
    inner(p, 7 * depth, 5 * depth, color("#0000006b")); inner(p, 4f, -3 * depth, color("#ffffff38"))
  }
  private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
  private fun font(size: Float, pixel: Boolean) { textPaint.typeface = if (pixel) Fonts.pixel(true) else Fonts.rounded(900); textPaint.textSize = size }
  private fun fitSize(word: String, width: Float, size: Float, minimum: Float = 8f, pixel: Boolean = true): Float {
    var s = size
    while (s > minimum) { font(s, pixel); if (textPaint.measureText(word) <= width) return s; s-- }
    return minimum
  }
  private fun measured(word: String, size: Float, pixel: Boolean): Float { font(size, pixel); return textPaint.measureText(word) }
  fun gridLabel(keys: List<GameSurfaceModel.Key>) = gridLabel(keys) { word, size -> measured(word, size, false) }
  private fun wrapped(word: String, r: Box, size: Float, ink: Int, pixel: Boolean = false,
                      maxLines: Int = Int.MAX_VALUE, align: String = "center", deboss: Boolean = false, least: Float? = null) {
    val fitted = WrappedText.fit(word, r.w, r.h, size, maxLines, breakLongWords = true, least = least) { text, at -> measured(text, at, pixel) }
    val top = r.y + (r.h - fitted.height) / 2
    // Scale each line around its alignment origin, keeping the whole block inside its slot.
    fitted.lines.forEachIndexed { i, line ->
      font(fitted.size, pixel)
      label(line, if (align == "left") r.x else r.cx, top + fitted.lineHeight * (i + .5f), fitted.size,
        ink, align, pixel, textPaint.measureText(line) * fitted.scaleX, deboss)
    }
  }
  private fun badgeBox(k: JSONObject, gw: Float, gh: Float): Box? {
    val word = k.optString("badge").takeIf { it.isNotEmpty() } ?: return null
    val h = max(12f, gh * .24f)
    font(h * .62f, true)
    return Box(0f, 0f, min(gw + h * .4f, textPaint.measureText(word.uppercase(Locale.ROOT)) + h * 1.2f), h)
  }
  private fun badge(k: JSONObject, cx: Float, top: Float, gw: Float, gh: Float) {
    val b = badgeBox(k, gw, gh) ?: return
    val pill = rr(Box(cx-b.w/2, top-b.h/2, b.w, b.h), b.h/2)
    fill(pill, color(when(k.optString("badgeTone")){"alert"->"#e5383b";"good"->"#22b46b";else->"#000000b8"}))
    stroke(c, pill, color("#ffffff40"), 1f)
    label(k.optString("badge").uppercase(Locale.ROOT), cx, top, b.h*.62f, Color.WHITE, pixel=true, maxWidth=b.w-b.h*.6f)
  }
  private fun label(word: String, x: Float, y: Float, size: Float, ink: Int, align: String = "center", pixel: Boolean = false, maxWidth: Float = Float.POSITIVE_INFINITY, deboss: Boolean = false): Float {
    if (word.isEmpty()) return 0f
    font(size, pixel)
    val width = textPaint.measureText(word); val squeeze = if (width > maxWidth && maxWidth > 0) maxWidth / width else 1f
    val shown = width * squeeze; val b = Rect(); textPaint.getTextBounds(word, 0, word.length, b)
    val dy = if (b.height() > 0) -(b.top + b.bottom) / 2f else size * .375f
    val x0 = when (align) { "left" -> x; "right" -> x - shown; else -> x - shown / 2 }
    c.save(); c.concat(pen.m); c.translate(x0, y + dy); c.scale(squeeze, 1f)
    if (deboss) { textPaint.color = opacityColor(color("#ffffff55")); c.drawText(word, 0f, 1.2f, textPaint) }
    textPaint.color = opacityColor(ink); c.drawText(word, 0f, 0f, textPaint); c.restore()
    return shown
  }
  fun shell(layout: Layout) {
    // The gamepad's own body: the finish with its pattern, light and grain, black all round it.
    Kit.body(c, pen, plate(layout.plate), t, under = emptyList())
    var seed = 7
    fun next(n: Float): Float { seed = seed * 1664525 + 1013904223; return ((seed.toLong() and 0xffffffffL) % 10000) / 10000f * n }
    for (part in layout.parts) { val (node, r, _, menu) = part; when (node.optString("type")) {
      "lcd" -> {
        val bezel = rr(r, 18f); linear(bezel, intArrayOf(shade(t.bezel, .25f), t.bezel, shade(t.bezel, -.25f)), r.y, r.h); inner(bezel, 4f, 3f, color("#00000099"))
        val g = rr(lcdGeometry(r, menu, node.optJSONObject("quick")).glass, 7f); fill(g, t.lcdBack); inner(g, 5f, 2f, color("#000000aa"))
      }
      "keys" -> { val tray = layout.keyTray(part); recess(rr(tray, if (node.optString("shape") == "round") min(30f, tray.w / 2) else 22f), t.dpadRecess, tray.y, tray.h) }
      "keyboard" -> recess(rr(r, 22f), t.dpadRecess, r.y, r.h)
      "trackpad" -> {
        recess(rr(r,24f),shade(t.dpadRecess,-.1f),r.y,r.h,1.2f)
        val pad = rr(Box(r.x+10,r.y+10,r.w-20,r.h-20),16f)
        linear(pad,intArrayOf(color("#2a2d36"),color("#1b1d24"),color("#15171d")),r.y,r.h)
        radial(c,pad,intArrayOf(color("#ffffff14"),Color.TRANSPARENT),r.cx,r.y+r.h*.15f,max(r.w,r.h)*.6f)
        inner(pad,6f,3f,color("#000000aa"));inner(pad,2f,-1f,color("#ffffff1f"))
        c.save();c.clipPath(pen.dev(pad));var x=r.x+34
        while(x<r.x+r.w-20) {var y=r.y+34;while(y<r.y+r.h-20){rect(x,y,1.6f,1.6f,color("#ffffff0d"));y+=24};x+=24};c.restore()
      }
      "canvas" -> {
        recess(rr(Box(r.x - 10, r.y - 10, r.w + 20, r.h + 20), 22f), shade(t.dpadRecess, -.12f), r.y - 10, r.h + 20, 1.3f)
        val sheet = rr(r, 10f); val paper = color("#f4ecd9"); drop(sheet, 6f, 3f, color("#00000066"))
        linear(sheet, intArrayOf(shade(paper, .03f), paper, shade(paper, -.04f)), r.y, r.h)
        c.save(); c.clipPath(pen.dev(sheet)); seed = 11
        repeat(ceil(r.w * r.h / 60).toInt().coerceAtLeast(0)) { rect(r.x + next(r.w), r.y + next(r.h), 1.2f, 1.2f, color(if (it % 2 == 1) "#ffffff30" else "#8a6d3a12")) }; c.restore()
        inner(sheet, 6f, 2f, color("#5a46262e")); stroke(c, sheet, color("#e3d6bb"), 1f)
      }
    } }
  }
  private fun light(k: Int) = LookContrast.light(k)
  /** [labelSize]: the size every label of the key's grid has ([gridLabel]), so neighbours never differ. */
  fun key(k: JSONObject, r: Box, shape: String, down: Boolean, selected: Boolean = false, labelSize: Float = 0f) {
    c.save()
    val oldOpacity = opacity
    if (k.optBoolean("disabled")) opacity *= if (k.optString("label").isEmpty()) .42f else .68f
    val cx = r.cx; val cy = r.cy
    if (shape == "round") {
      val radius = min(r.w, r.h) / 2; val p = circle(cx, cy, radius)
      if (selected) stroke(c, circle(cx, cy, radius + 5.5f), color("#ffc94a"), 3.2f, color("#ffc94a"), 10f)
      val base = shade(k.optString("color").takeIf { it.isNotEmpty() }?.let { color(it) } ?: if (k.optString("tool") == "width") t.dpad else t.rubber, if (down) -.24f else 0f)
      drop(p, if (down) 2f else 7f, if (down) 1f else 5f)
      if (down) c.translate(0f, 3 * pen.s)
      radial(c, p, intArrayOf(shade(base, if (down) .12f else .35f), base, shade(base, -.3f)), cx - radius * .3f, cy - radius * .35f, radius * 1.45f)
      inner(p, 5f, -3f, color("#00000059")); if (down) inner(p, 7f, 5f, color("#00000077"))
      stroke(c, p, shade(base, -.45f), 1.4f)
      val gloss = Kit.oval(RectF(cx - radius * .6f, cy - radius * .84f, cx + radius * .6f, cy - radius * .16f))
      linear(gloss, intArrayOf(color(if (down) "#ffffff38" else "#ffffff80"), Color.TRANSPARENT), cy - radius * .86f, radius * .72f)
      val ink = if (light(base)) color("#2a2410") else Color.WHITE
      when {
        k.optString("tool") == "width" -> glyph("dot", cx, cy, max(4f, min(radius * .9f, k.f("size", 4f) * 2.2f)), color("#f4ecd9"))
        k.has("icon") -> glyph(k.optString("icon"), cx, cy, radius * .95f, ink)
        else -> wrapped(k.optString("label"), Box(cx-radius*.73f,cy-radius*.65f,radius*1.46f,radius*1.3f), min(32f,radius*.8f), ink, maxLines=2)
      }
    } else if (shape == "screen") {
      if(k.optBoolean("disabled") && k.optString("label").isEmpty() && !k.has("icon") && !k.has("image")) {
        val well=rr(Box(r.x+3,r.y+3,r.w-6,r.h-6),min(14f,r.w*.14f))
        fill(well,shade(t.rubber,-.5f));inner(well,5f,3f,color("#000000bb"));stroke(c,well,color("#ffffff22"),1f)
        opacity=oldOpacity;c.restore();return
      }
      if(k.optBoolean("fill")&&k.has("color")&&!k.has("image")) {
        rubberKey(k,r,down,selected,labelSize)
        opacity=oldOpacity;c.restore();return
      }
      val bezel=rr(r,min(16f,r.w*.16f));val inset=max(5f,r.w*.075f)
      val glass=rr(Box(r.x+inset,r.y+inset,r.w-inset*2,r.h-inset*2),min(10f,r.w*.1f))
      val lit=k.optString("color").takeIf{it.isNotEmpty()}?.let{color(it)}?:color("#e9edf5")
      if(selected)stroke(c,rr(Box(r.x-3,r.y-3,r.w+6,r.h+6),min(18f,r.w*.18f)),if(k.has("color"))lit else color("#ffc94a"),3.5f,if(k.has("color"))lit else color("#ffc94a"),14f)
      drop(bezel,if(down)2f else 7f,if(down)1f else 5f);if(down)c.translate(0f,3*pen.s)
      linear(bezel,intArrayOf(shade(t.rubber,.25f),t.rubber,shade(t.rubber,-.25f)),r.y,r.h);inner(bezel,2f,2f,color(if(down)"#ffffff14" else "#ffffff40"))
      val gw=r.w-inset*2;val gh=r.h-inset*2;val hasLabel=k.optString("label").isNotEmpty()
      val filled=k.optBoolean("fill")&&k.has("color")
      val ink=if(filled) {if(light(lit))color("#1d1a24") else Color.WHITE} else lit
      if(filled) {
        linear(glass,intArrayOf(shade(lit,.32f),lit,shade(lit,-.32f)),r.y+inset,gh)
        radial(c,glass,intArrayOf(color("#ffffff55"),Color.TRANSPARENT),cx-gw*.2f,r.y+inset+gh*.15f,gw*.7f)
        inner(glass,3f,-2f,color("#0000004d"));inner(glass,2f,2f,color("#ffffff59"))
      } else {
        linear(glass,intArrayOf(color("#1b1e27"),color("#0f1117")),r.y,r.h)
        radial(c,glass,intArrayOf(alpha(lit,.2f),alpha(lit,0f)),cx,cy-r.h*.1f,r.w*.55f);inner(glass,4f,2f,color("#000000cc"))
      }
      val pill = badgeBox(k,gw,gh)
      val inline = pill != null && gw > gh * 1.6f && gh < pill.h * 4 && gw - (pill.w + 10) >= max(24f, gw * .45f)
      val room = if(inline) pill!!.w + 10 else 0f; val gcx = cx-room/2; val cgw = max(1f,gw-room)
      if(k.has("icon"))glyph(k.optString("icon"),gcx,r.y+inset+gh*if(hasLabel).34f else .5f,min(cgw,gh)*.42f,ink,monochrome=filled)
      val below = if(pill != null && !inline && !k.has("icon")) max(0f,pill.h*.55f+2-gh*.12f) else 0f
      if(hasLabel) wrapped(k.optString("label").uppercase(Locale.ROOT),
        Box(gcx-cgw*.43f,r.y+inset+gh*(if(k.has("icon")) .60f else .12f)+below,cgw*.86f,gh*(if(k.has("icon")) .34f else .76f)-below),
        if(k.has("icon"))max(11f,gh*.20f)else max(10f,gh*.42f),ink,pixel=false,maxLines=2)
      val glare=Path().apply{moveTo(r.x+inset,r.y+inset);lineTo(r.x+inset+gw*.6f,r.y+inset);lineTo(r.x+inset,r.y+inset+gh*.45f);close()}
      c.save();c.clipPath(pen.dev(glass));fill(glare,color("#ffffff0d"));c.restore()
      badge(k, if(inline)r.x+inset+gw-5-pill!!.w/2 else cx, if(inline)cy else r.y+inset, gw, gh)
    } else if(shape == "paddle") {
      // A long side key, moulded like the shoulders: its icon above its name, with tall names along its length.
      val radius=min(r.w/2,22f);val p=rr(r,radius)
      val base=shade(k.optString("color").takeIf { it.isNotEmpty() }?.let { color(it) } ?: t.bumper,if(down)-.24f else -.04f)
      if (selected) stroke(c, rr(Box(r.x - 4, r.y - 4, r.w + 8, r.h + 8), radius + 4), color("#ffc94a"), 3f, color("#ffc94a"), 10f)
      drop(p,if(down)2f else 7f,if(down)1f else 5f,color("#00000080"));if(down)c.translate(0f,3*pen.s)
      gradient(c,p,intArrayOf(shade(base,.14f),base,shade(base,-.16f)),r.x,0f,r.x+r.w,0f)
      inner(p,3f,2f,color(if(down)"#ffffff1a" else "#ffffff80"));inner(p,5f,-3f,color("#00000033"))
      val ink = if (k.has("color")) { if (light(base)) color("#2a2410") else Color.WHITE } else t.print
      val tall = r.h > r.w * 1.4f; val both = k.has("icon") && k.optString("label").isNotEmpty()
      // A short paddle has no room for a pill across its top edge and its name: the badge sits at the
      // right end when enough width stays for the icon and name, otherwise the name moves below the pill
      // (as the browser does; a long badge on narrow keys must never leave negative room).
      val pill = badgeBox(k,r.w-8,min(r.h,r.w))
      val short = pill != null && !tall && r.h < pill.h*4
      val inline = short && r.w - (pill!!.w + 12) >= max(24f, r.w * .45f)
      val room = if(inline) pill!!.w+12 else 0f; val ccx=cx-room/2;val cw=max(1f,r.w-room)
      val top = if(short && !inline) pill!!.h*.55f+2 else 0f; val ch = r.h - top; val ccy = r.y + top + ch/2
      val iconSize = max(0f,min(min(cw*.55f,ch*.32f),28f)); val iconY = if(both)r.y+top+(if(tall)max(iconSize*.75f+12,ch*.22f) else ch*.3f) else ccy
      if(k.has("icon") && iconSize >= 4f)glyph(k.optString("icon"),ccx,iconY,iconSize,ink)
      if (k.optString("label").isNotEmpty()) {
        val along = if (tall) {if(both)ch*.56f else ch} else cw; val across = if(tall)r.w else if(both)ch*.45f else ch
        val labelY = if(both)r.y+top+ch*(if(tall).65f else .77f) else ccy
        c.save(); if (tall) { val pivot = floatArrayOf(ccx, labelY); pen.m.mapPoints(pivot); c.rotate(-90f, pivot[0], pivot[1]) }
        wrapped(k.optString("label"),Box(ccx-along*.41f,labelY-across*.38f,along*.82f,across*.76f),min(across*.46f,26f),ink,maxLines=2,deboss=!k.has("color"))
        c.restore()
      }
      badge(k,if(inline)r.x+r.w-6-pill!!.w/2 else cx,if(inline)cy else r.y+6,r.w-8,min(r.h,r.w))
    } else {
      val radius = if (shape == "tile") 16f else min(12f, min(r.w, r.h) * .22f); val p = rr(r, radius)
      if (selected) stroke(c, rr(Box(r.x - 4, r.y - 4, r.w + 8, r.h + 8), radius + 4), color("#ffc94a"), 3f, color("#ffc94a"), 10f)
      // A key in its own colour is glossy like the face buttons; one that cannot be pressed now loses it.
      val candy = k.optString("color").takeIf { it.isNotEmpty() && !k.optBoolean("disabled") }?.let { color(it) }
      val base = shade(candy ?: t.bumper, if (down) -.22f else 0f)
      drop(p, if (down) 2f else 6f, if (down) 1f else 4f, color("#00000080")); if (down) c.translate(0f, 3 * pen.s)
      if (candy != null) {
        linear(p, intArrayOf(shade(base, .3f), base, shade(base, -.26f)), r.y, r.h)
        inner(p, 5f, -3f, color("#00000059")); stroke(c, p, shade(base, -.45f), 1.4f)
        val gloss = rr(Box(r.x + 6, r.y + 4, r.w - 12, r.h * .4f), radius * .8f)
        linear(gloss, intArrayOf(color(if (down) "#ffffff30" else "#ffffff73"), color("#ffffff00")), r.y + 4, r.h * .4f)
      } else {
        linear(p, intArrayOf(shade(base, .16f), base, shade(base, -.14f)), r.y, r.h)
        inner(p, 2f, 2f, color(if (down) "#ffffff1f" else "#ffffff8c")); inner(p, 4f, -3f, color("#00000033"))
      }
      val ink = if (candy != null) { if (light(base)) color("#2a2410") else Color.WHITE } else t.print
      if (k.has("icon")) glyph(k.optString("icon"), cx, cy, min(r.w, r.h) * .5f, ink)
      else wrapped(k.optString("label"), Box(r.x+r.w*.09f,r.y+r.h*.12f,r.w*.82f,r.h*.76f),min(r.h*.46f,if(shape=="tile")36f else 32f),ink,maxLines=2,deboss=!k.has("color"))
    }
    opacity = oldOpacity
    c.restore()
  }
  /** A dark rubber key. Its picture says the kind in colour; the whole key lights up while what it
   *  stands for is on, so colour always means something. */
  private fun rubberKey(k: JSONObject, r: Box, down: Boolean, selected: Boolean, labelSize: Float) {
    val lit = color(k.optString("color")); val d = t.dpad; val cap = rr(r, min(16f, min(r.w, r.h) * .17f))
    val ink = if (selected) { if (light(lit)) color("#1d1a24") else Color.WHITE } else color(if (light(d)) "#26232c" else "#f3efe6")
    if (selected) drop(cap, 16f, 0f, lit)
    drop(cap, if (down) 2f else 6f, if (down) 1f else 4f, color("#000000a6")); if (down) c.translate(0f, 3 * pen.s)
    linear(cap, if (selected) intArrayOf(shade(lit, .32f), lit, shade(lit, -.28f)) else intArrayOf(shade(d, if (down) .2f else .7f), shade(d, .15f), shade(d, -.05f)), r.y, r.h)
    inner(cap, 2.5f, 2f, color(if (down) "#ffffff1f" else "#ffffff4d")); inner(cap, 4f, -3f, color("#00000073"))
    val label = k.optString("label").uppercase(Locale.ROOT); val words = label.isNotEmpty(); val icon = k.has("icon")
    if (icon) glyph(k.optString("icon"), r.cx, if (words) r.y + r.h * .37f else r.cy, min(r.w * .42f, r.h * if (words) .42f else .52f),
      if (selected) ink else LookContrast.legible(lit, d, ink), monochrome = selected)
    if (words) wrapped(label, if (icon) Box(r.x + 6, r.y + r.h * .64f, r.w - 12, r.h * .29f) else Box(r.x + 8, r.y + 8, r.w - 16, r.h - 16),
      if (icon) (if (labelSize > 0) labelSize else 16f) else min(24f, r.h * .3f), ink, maxLines = if (icon) 1 else 2)
    badge(k, r.cx, r.y + 2, r.w - 14, r.h * .8f)
  }
  private fun glyph(icon: String, cx: Float, cy: Float, s: Float, ink: Int, monochrome: Boolean = false) {
    val p = Path(); var width = max(2f, s * .16f)
    fun move(x: Float, y: Float) = p.moveTo(cx + x * s, cy + y * s)
    fun line(x: Float, y: Float) = p.lineTo(cx + x * s, cy + y * s)
    when (icon) {
      "keyboard", "trackpad" -> {
        stroke(c,rr(Box(cx-s*.48f,cy-s*.34f,s*.96f,s*.68f),s*.09f),ink,max(1.5f,s*.08f))
        if(icon=="keyboard"){for(row in 0..1)for(col in 0..3)rect(cx+s*(-.34f+col*.21f),cy+s*(-.21f+row*.22f),s*.12f,s*.1f,ink);rect(cx-s*.25f,cy+s*.2f,s*.5f,s*.07f,ink)}
        else {move(-.43f,.12f);line(.43f,.12f);move(0f,.12f);line(0f,.32f)}
      }

      "undo" -> {
        p.addArc(RectF(cx - s * .34f, cy - s * .34f, cx + s * .5f, cy + s * .5f), 189f, 225f)
        stroke(c, p, ink, width)
        val ax = cx + s * .08f + cos(PI * 1.05).toFloat() * s * .42f; val ay = cy + s * .08f + sin(PI * 1.05).toFloat() * s * .42f
        val head = Path().apply { moveTo(ax - s * .2f, ay - s * .02f); lineTo(ax + s * .02f, ay + s * .22f); lineTo(ax + s * .16f, ay - s * .12f); close() }; fill(head, ink); return
      }
      "clear", "cross" -> { move(-.36f,-.36f); line(.36f,.36f); move(.36f,-.36f); line(-.36f,.36f) }
      "check" -> { move(-.4f,0f); line(-.1f,.32f); line(.42f,-.34f) }
      "back", "left", "next", "right", "up", "down" -> {
        p.moveTo(-s * .2f,-s * .36f); p.lineTo(s * .22f,0f); p.lineTo(-s * .2f,s * .36f)
        p.transform(Matrix().apply { setRotate(when (icon) { "back", "left" -> 180f; "up" -> -90f; "down" -> 90f; else -> 0f }); postTranslate(cx,cy) })
      }
      "dot" -> { fill(circle(cx,cy,s * .5f),ink); return }
      "play" -> { move(-.26f,-.36f); line(.38f,0f); line(-.26f,.36f); p.close(); fill(p,ink); return }
      "delete" -> {
        move(-.5f,0f); line(-.2f,-.34f); line(.5f,-.34f); line(.5f,.34f); line(-.2f,.34f); p.close()
        move(-.02f,-.14f); line(.26f,.14f); move(.26f,-.14f); line(-.02f,.14f); width = max(1.6f,s * .12f)
      }
      "shift" -> { move(0f,-.42f); line(.4f,.02f); line(.18f,.02f); line(.18f,.38f); line(-.18f,.38f); line(-.18f,.02f); line(-.4f,.02f); p.close(); width = max(1.6f,s * .11f) }
      "globe" -> { p.addCircle(cx,cy,s * .4f,Path.Direction.CW); move(-.4f,0f); line(.4f,0f); p.addOval(RectF(cx-s*.17f,cy-s*.4f,cx+s*.17f,cy+s*.4f),Path.Direction.CW); width=max(1.4f,s*.09f) }
      "pause" -> { rect(cx-s*.3f,cy-s*.34f,s*.2f,s*.68f,ink); rect(cx+s*.1f,cy-s*.34f,s*.2f,s*.68f,ink); return }
      "mic", "mic-off" -> {
        fill(rr(Box(cx-s*.16f,cy-s*.46f,s*.32f,s*.56f),s*.16f),ink)
        p.addArc(RectF(cx-s*.3f,cy-s*.42f,cx+s*.3f,cy+s*.18f),27f,126f)
        move(0f,.18f);line(0f,.36f);move(-.18f,.38f);line(.18f,.38f);width=max(1.8f,s*.1f)
        if(icon=="mic-off") {val cross=Path().apply{moveTo(cx-s*.42f,cy-s*.42f);lineTo(cx+s*.42f,cy+s*.42f)};stroke(c,p,ink,width);stroke(c,cross,if(monochrome)ink else color("#ff5a5a"),max(2.4f,s*.13f));return}
      }
      "speaker", "speaker-off", "volume-up", "volume-down" -> {
        move(-.46f,-.14f);line(-.24f,-.14f);line(0f,-.38f);line(0f,.38f);line(-.24f,.14f);line(-.46f,.14f);p.close();fill(p,ink);p.reset();width=max(1.8f,s*.09f)
        when(icon) {
          "speaker-off"->{move(.14f,-.16f);line(.46f,.16f);move(.46f,-.16f);line(.14f,.16f)}
          "volume-up", "volume-down"->{move(.16f,0f);line(.48f,0f);if(icon=="volume-up"){move(.32f,-.16f);line(.32f,.16f)}}
          else->{p.addArc(RectF(cx-s*.18f,cy-s*.22f,cx+s*.26f,cy+s*.22f),-54f,108f);p.addArc(RectF(cx-s*.34f,cy-s*.38f,cx+s*.42f,cy+s*.38f),-54f,108f)}
        }
      }
      "plus", "minus"->{move(-.36f,0f);line(.36f,0f);if(icon=="plus"){move(0f,-.36f);line(0f,.36f)}}
      "skip-next", "skip-prev"->{val k=if(icon=="skip-prev")-1 else 1;move(-.4f*k,-.32f);line(.12f*k,0f);line(-.4f*k,.32f);p.close();fill(p,ink);rect(cx+(if(k==1).18f else -.32f)*s,cy-s*.32f,s*.14f,s*.64f,ink);return}
      "refresh"->{p.addArc(RectF(cx-s*.34f,cy-s*.34f,cx+s*.34f,cy+s*.34f),-27f,297f);stroke(c,p,ink,max(1.8f,s*.11f));val ax=cx+cos(-PI*.15).toFloat()*s*.34f;val ay=cy+sin(-PI*.15).toFloat()*s*.34f;p.reset();p.moveTo(ax-s*.06f,ay-s*.26f);p.lineTo(ax+s*.16f,ay+s*.04f);p.lineTo(ax-s*.2f,ay+s*.04f);p.close();fill(p,ink);return}
      "gamepad"->{width=max(1.8f,s*.09f);stroke(c,rr(Box(cx-s*.48f,cy-s*.24f,s*.96f,s*.5f),s*.24f),ink,width);move(-.3f,0f);line(-.1f,0f);move(-.2f,-.1f);line(-.2f,.1f);fill(circle(cx+s*.2f,cy-s*.06f,s*.055f),ink);fill(circle(cx+s*.32f,cy+s*.06f,s*.055f),ink)}
      "tab"->{width=max(1.6f,s*.09f);stroke(c,rr(Box(cx-s*.44f,cy-s*.3f,s*.88f,s*.62f),s*.08f),ink,width);move(-.44f,-.12f);line(.44f,-.12f)}
      "home"->{width=max(1.6f,s*.09f);move(-.42f,-.02f);line(0f,-.4f);line(.42f,-.02f);move(-.28f,-.12f);line(-.28f,.36f);line(.28f,.36f);line(.28f,-.12f)}
      "camera"->{fill(rr(Box(cx-s*.46f,cy-s*.24f,s*.6f,s*.48f),s*.08f),ink);move(.18f,-.08f);line(.46f,-.24f);line(.46f,.24f);line(.18f,.08f);p.close();fill(p,ink);return}
      "chat"->{fill(rr(Box(cx-s*.44f,cy-s*.34f,s*.88f,s*.56f),s*.14f),ink);move(-.2f,.2f);line(-.3f,.42f);line(0f,.2f);p.close();fill(p,ink);return}
      "star"->{repeat(10){i->val a=-PI/2+i*PI/5;val r=s*if(i%2==1).2f else .46f;val x=cx+cos(a).toFloat()*r;val y=cy+sin(a).toFloat()*r;if(i==0)p.moveTo(x,y)else p.lineTo(x,y)};p.close();fill(p,ink);return}
      "heart"->{move(0f,.38f);p.cubicTo(cx-s*.6f,cy-s*.02f,cx-s*.3f,cy-s*.52f,cx,cy-s*.18f);p.cubicTo(cx+s*.3f,cy-s*.52f,cx+s*.6f,cy-s*.02f,cx,cy+s*.38f);fill(p,ink);return}
      "lock"->{fill(rr(Box(cx-s*.32f,cy-s*.06f,s*.64f,s*.46f),s*.08f),ink);p.addArc(RectF(cx-s*.22f,cy-s*.3f,cx+s*.22f,cy+s*.14f),180f,180f);width=max(1.8f,s*.1f)}
      "bell"->{move(-.36f,.22f);p.quadTo(cx-s*.3f,cy-s*.4f,cx,cy-s*.4f);p.quadTo(cx+s*.3f,cy-s*.4f,cx+s*.36f,cy+s*.22f);p.close();fill(p,ink);fill(circle(cx,cy+s*.32f,s*.08f),ink);return}
      "eye"->{move(-.48f,0f);p.quadTo(cx,cy-s*.42f,cx+s*.48f,cy);p.quadTo(cx,cy+s*.42f,cx-s*.48f,cy);width=max(1.8f,s*.09f);fill(circle(cx,cy,s*.14f),ink)}
      // surface-icons-2: the pictures a deck's shortcuts need, as the SDK's painter draws them
      // (qa/deck-redo/ICONS-CONTRACT.md). Strokes are 0.1 s wide with round ends unless stated.
      in GameSurfaceModel.SURFACE_ICONS_2 -> { width = max(1.8f, s * .1f); if (newGlyph(icon, p, cx, cy, s, ink, width)) return }
    }
    stroke(c,p,ink,width)
  }
  /** Draws the parts of a `surface-icons-2` picture that are not [p]'s plain stroke; true when it is complete. */
  private fun newGlyph(icon: String, p: Path, cx: Float, cy: Float, s: Float, ink: Int, width: Float): Boolean {
    fun move(x: Float, y: Float) = p.moveTo(cx + x * s, cy + y * s)
    fun line(x: Float, y: Float) = p.lineTo(cx + x * s, cy + y * s)
    fun box(x: Float, y: Float, w: Float, h: Float, radius: Float) = rr(Box(cx + x * s, cy + y * s, w * s, h * s), radius * s)
    /** A shape drawn around the origin, turned by [radians] and placed at (x, y). */
    fun placed(shape: Path, x: Float, y: Float, radians: Double) = shape.apply {
      transform(Matrix().apply { setRotate(Math.toDegrees(radians).toFloat()); postTranslate(cx + x * s, cy + y * s) })
    }
    when (icon) {
      "search" -> { stroke(c, circle(cx - s * .08f, cy - s * .08f, s * .28f), ink, width); val handle = Path().apply { moveTo(cx + s * .13f, cy + s * .13f); lineTo(cx + s * .4f, cy + s * .4f) }; stroke(c, handle, ink, max(2.2f, s * .15f)); return true }
      "screenshot" -> {
        val e = .4f; val l = .17f
        for ((sx, sy) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) { move(sx * e, sy * (e - l)); line(sx * e, sy * e); line(sx * (e - l), sy * e) }
        stroke(c, p, ink, width); fill(circle(cx, cy, s * .12f), ink); return true
      }
      "copy" -> { move(-.36f, .26f); line(-.36f, -.4f); line(.16f, -.4f); line(.16f, -.24f); stroke(c, p, ink, width); stroke(c, box(-.18f, -.14f, .54f, .58f, .07f), ink, width); return true }
      "paste" -> { stroke(c, box(-.32f, -.32f, .64f, .76f, .08f), ink, width); fill(box(-.17f, -.45f, .34f, .2f, .06f), ink); return true }
      "cut" -> { for (x in listOf(-.2f, .2f)) stroke(c, circle(cx + s * x, cy + s * .26f, s * .13f), ink, width); move(-.12f, .14f); line(.26f, -.42f); move(.12f, .14f); line(-.26f, -.42f) }
      "save" -> { stroke(c, box(-.4f, -.4f, .8f, .8f, .1f), ink, width); fill(box(-.2f, -.4f, .34f, .24f, .03f), ink); fill(box(-.24f, .08f, .48f, .24f, .04f), ink); return true }
      "folder" -> { move(-.44f, -.3f); line(-.12f, -.3f); line(-.02f, -.18f); line(.44f, -.18f); line(.44f, .34f); line(-.44f, .34f); p.close(); fill(p, ink); return true }
      "windows" -> { for ((x, y) in listOf(-.44f to -.34f, .06f to -.34f, -.44f to .06f, .06f to .06f)) fill(box(x, y, .38f, .28f, .05f), ink); return true }
      "desktop" -> { stroke(c, box(-.44f, -.36f, .88f, .56f, .06f), ink, width); move(0f, .2f); line(0f, .36f); move(-.2f, .38f); line(.2f, .38f) }
      "code" -> { move(-.16f, -.28f); line(-.44f, 0f); line(-.16f, .28f); move(.16f, -.28f); line(.44f, 0f); line(.16f, .28f); move(.07f, -.36f); line(-.07f, .36f) }
      "slides" -> {
        stroke(c, box(-.44f, -.38f, .88f, .56f, .05f), ink, width); move(0f, .18f); line(0f, .42f)
        fill(Path().apply { moveTo(cx - s * .08f, cy - s * .22f); lineTo(cx + s * .14f, cy - s * .1f); lineTo(cx - s * .08f, cy + s * .02f); close() }, ink)
      }
      "hand" -> {
        fill(box(-.26f, -.04f, .5f, .46f, .17f), ink)
        for ((x, top) in listOf(-.25f to -.24f, -.12f to -.38f, .01f to -.42f, .14f to -.34f)) fill(box(x, top, .11f, .12f - top, .055f), ink)
        fill(placed(Path().apply { addRoundRect(RectF(-s * .32f, -s * .06f, 0f, s * .06f), s * .06f, s * .06f, Path.Direction.CW) }, -.24f, .14f, -.7), ink)
        return true
      }
      "share" -> { stroke(c, box(-.44f, -.32f, .88f, .62f, .07f), ink, width); move(0f, .16f); line(0f, -.14f); move(-.14f, 0f); line(0f, -.15f); line(.14f, 0f) }
      "call-end" -> {
        move(-.4f, .06f); p.quadTo(cx, cy - s * .3f, cx + s * .4f, cy + s * .06f); stroke(c, p, ink, max(2.4f, s * .16f))
        for (side in listOf(-1f, 1f)) fill(placed(Path().apply { addRoundRect(RectF(-s * .1f, -s * .05f, s * .1f, s * .12f), s * .05f, s * .05f, Path.Direction.CW) }, side * .38f, .1f, side * .5), ink)
        return true
      }
      "settings" -> {
        val gear = Path()
        for (i in 0 until 16) {
          val a = i * PI / 8 - PI / 2; val r = s * if (i % 2 == 1) .3f else .44f
          for (o in listOf(-.36, .36)) { val x = cx + cos(a + PI / 8 * o).toFloat() * r; val y = cy + sin(a + PI / 8 * o).toFloat() * r; if (i == 0 && o < 0) gear.moveTo(x, y) else gear.lineTo(x, y) }
        }
        gear.close(); gear.addCircle(cx, cy, s * .14f, Path.Direction.CW)
        pen.fillEvenOdd(c, gear, opacityColor(ink)); return true
      }
      "trash" -> { move(-.38f, -.28f); line(.38f, -.28f); move(-.12f, -.28f); line(-.1f, -.4f); line(.1f, -.4f); line(.12f, -.28f); move(-.28f, -.18f); line(-.22f, .42f); line(.22f, .42f); line(.28f, -.18f) }
      "music" -> {
        move(-.16f, .22f); line(-.16f, -.3f); line(.3f, -.4f); line(.3f, .14f); stroke(c, p, ink, width)
        for ((x, y) in listOf(-.27f to .25f, .19f to .17f)) fill(placed(Path().apply { addOval(RectF(-s * .14f, -s * .1f, s * .14f, s * .1f), Path.Direction.CW) }, x, y, -.35), ink)
        return true
      }
      else -> return false
    }
    return false
  }
  fun menu(at: P, r: Float, down: Boolean) {
    c.save(); if (down) c.translate(0f,2 * pen.s)
    val p = circle(at.x,at.y,r); val base = shade(t.rubber, if (down) -.2f else 0f)
    drop(p,if(down) 2f else 5f,if(down) 1f else 3.5f,color("#00000080"))
    linear(p,intArrayOf(shade(base,.3f),base,shade(base,-.2f)),at.y-r,r*2)
    inner(p,2f,2f,alpha(Color.WHITE,if(down) .1f else .35f))
    Kit.gear(c,pen,at.x,at.y,r,if(r<=17f){if(light(t.rubber))color("#2a2410")else color("#f4f0ff")}else shade(t.print,.25f)); c.restore()
  }
  data class Live(val turn: JSONObject?, val blink: Boolean, val entry: List<String>?, val slots: Int?, val tip: String, val seconds: Double?, val flash: JSONObject?, val flashAge: Float)
  private fun tone(s: String) = when (s) { "good" -> color("#1d6b2a"); "bad" -> color("#8a1d16"); "alert" -> color("#8a5a00"); else -> t.lcdInk }
  fun quick(g: LCD, key: JSONObject, down: Boolean) {
    val center=g.quick?:return;val y=center.y+if(down)2f else 0f
    val shape=circle(center.x,y,g.radius);drop(shape,if(down)2f else 5f,if(down)1f else 3.5f)
    val base=shade(t.rubber,if(down)-.2f else 0f);linear(shape,intArrayOf(shade(base,.3f),base,shade(base,-.2f)),y-g.radius,g.radius*2)
    inner(shape,2f,2f,alpha(Color.WHITE,if(down).1f else .35f))
    glyph(key.optString("icon"),center.x,y,g.radius*1.25f,if(light(t.rubber))color("#2a2410")else color("#f4f0ff"))
  }
  private fun segments(x: Float,y: Float,w: Float,h: Float,fraction: Float,ink: Int,cells: Int=12) {
    val gap=max(1.5f,w/cells*.18f);val cw=(w-gap*(cells-1))/cells;val on=floor(fraction*cells+.5f).toInt()
    repeat(cells) { rect(x+it*(cw+gap),y,cw,h,if(it<on) ink else alpha(ink,34/255f)) }
  }
  private fun time(left: Int) = "${left / 60}:${(left % 60).toString().padStart(2,'0')}"
  /** Local connection state replaces only glass pixels; game layout and MENU stay fixed. */
  fun notice(r: Box, reader: NoticeReader, density: Float, menu: Boolean, disconnect: Boolean, down: Boolean): List<NoticeGlass.Ink> {
    val g=lcdGeometry(r,menu).glass
    c.save();c.clipPath(pen.dev(rr(g,7f)))
    rect(g.x,g.y,g.w,g.h,t.lcdBack)
    val key=if(disconnect)disconnectBox(r,menu) else null
    val area=if(key==null)Box(g.x+8,g.y+4,g.w-16,g.h-8)
      else if(g.w>=g.h*1.6f)Box(g.x+8,g.y+4,key.x-g.x-16,g.h-8)
      else Box(g.x+8,g.y+4,g.w-16,key.y-g.y-8)
    val pixels = area.design().rect().also { pen.m.mapRect(it) }
    val ink = NoticeGlass.draw(c, pixels, reader, LCDScreen.Style(t.lcdBack, t.lcdInk, t.lcdGlow), density)
    var y=g.y;while(y<g.y+g.h) {rect(g.x,y,g.w,.65f,color("#0000000c"));y+=2}
    c.restore()
    key?.let { key(JSONObject().put("label",tr("DISCONNECT")),it,"square",down) }
    return ink
  }

  fun lcd(r: Box, n: JSONObject, live: Live, menu: Boolean = true) {
    val geometry=lcdGeometry(r,menu,n.optJSONObject("quick"));val g=geometry.glass;val strip=geometry.strip;val ink=t.lcdInk
    c.save();c.clipPath(pen.dev(rr(g,7f)))
    val pad=lcdPadding(g);var titleX=g.x+pad
    live.turn?.let { turn ->
      val lit=!turn.optBoolean("you")||live.blink; val k=color(turn.optString("color","#5ee08a"));val lamp=circle(g.x+pad+5,g.y+pad+6,5.2f)
      radial(c,lamp,if(lit) intArrayOf(shade(k,.6f),k,shade(k,-.4f)) else intArrayOf(alpha(ink,.2f),alpha(ink,34/255f)),g.x+pad+4,g.y+pad+4,8f)
      if(lit) {
        drop(lamp,8f,0f,k)
        radial(c,lamp,intArrayOf(shade(k,.6f),k,shade(k,-.4f)),g.x+pad+4,g.y+pad+4,8f)
      }
      titleX+=16
    }
    // A game's own title and a player's name are capitalised as before; the app's words come capitalised in the player's language.
    val title=n.optString("title").takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT) ?: live.turn?.let { if(it.optBoolean("you")) L10n.upper(tr("YOUR TURN")) else it.optString("name").uppercase(Locale.ROOT).let { name -> if(name.isEmpty()) L10n.upper(tr("PLAYER'S TURN")) else tr("{0}'S TURN",name) } } ?: ""
    val large=g.h>170;val timer=n.optJSONObject("timer");val meter=n.optJSONObject("meter");val stats=timer!=null||meter!=null
    val side=statsWidth(geometry,n);val textWidth=textWidth(geometry,n)
    val small=min(if(large)20f else 14f,g.h*.2f)
    val pageRoom=n.optJSONObject("pages")?.let{min(textWidth*.3f,it.optInt("count")*14f+10)}?:0f
    val titleRoom=textWidth-(titleX-g.x-pad)-(if(large&&timer!=null)130 else 0)-pageRoom
    wrapped(title,Box(titleX,g.y+pad-2,max(1f,titleRoom),small*1.2f),small,ink,pixel=true,maxLines=1,align="left")
    val row=oneRow(geometry,n)
    for((dot,on) in pageDots(r,n,menu))rect(dot.x,dot.y,dot.w,dot.h,if(on)ink else alpha(ink,.25f))
    val sub=n.optString("sub").ifEmpty{tipLine(live.tip)}
    val subHeight=if(sub.isNotEmpty()&&!row)min(small*2.4f,g.h*.24f)else 0f
    val stacked=side==0f&&!large;val timerSize=if(side>0)min(38f,g.h*.44f)else min(26f,g.h*if(stacked).14f else .25f);val barHeight=max(3f,min(6f,g.h*.06f))
    val timerBlock=if(timer!=null)timerSize*1.4f+barHeight+6 else 0f;val meterBlock=if(meter!=null)small*1.3f+4 else 0f
    val bottomStats=if(stacked)timerBlock+meterBlock else if(large&&stats)30f else 0f
    val statsTop=g.y+g.h-pad-bottomStats
    val mainTop=if(title.isEmpty()&&!large)g.y+pad*.6f else g.y+pad+small*1.2f+3;val subTop=g.y+g.h-(if(row)pad*.6f else pad)-bottomStats-subHeight
    val mainHeight=max(1f,subTop-mainTop-if(sub.isNotEmpty()&&!row)5 else 0);val mainSize=max(12f,if(large)min(100f,g.h*.3f)else min(48f,mainHeight*.98f))
    // A long name goes down to the size it always had before its letters are made narrower.
    val least=(if(large)min(78f,g.h*.2f)else min(34f,g.h*.34f))*.6f
    val text=n.optString("text").uppercase(Locale.ROOT);val textInk=tone(n.optString("tone"))
    if(n.optBoolean("entry")&&live.entry!=null)entry(g.x+pad,mainTop+mainHeight/2,textWidth,min(mainSize,mainHeight*.8f),live.entry,live.slots,ink,live.blink)
    else if(row) {
      val whole=textWidth-pageRoom
      val main=if(sub.isEmpty())whole else if(text.isEmpty())0f else min(measured(text,mainSize,true),whole*.62f);val note=whole-main-if(main>0)22 else 0
      if(main>0)wrapped(text,Box(g.x+pad,mainTop,main+1,mainHeight),mainSize,textInk,pixel=true,align="left",least=least)
      if(sub.isNotEmpty()&&note>90)wrapped(sub.uppercase(Locale.ROOT),Box(g.x+pad+whole-note,mainTop,note,mainHeight),if(main>0)13f else 20f,ink,pixel=true,maxLines=3,align="left")
    }
    else wrapped(text,Box(g.x+pad,mainTop,textWidth,mainHeight),mainSize,textInk,pixel=true,align=if(large)"center"else"left",least=least)
    if(sub.isNotEmpty()&&!row)wrapped(sub.uppercase(Locale.ROOT),Box(g.x+pad,subTop,textWidth,subHeight),small,ink,pixel=true,maxLines=2,align=if(large)"center"else"left")
    if(timer!=null) {
      val seconds=live.seconds?:timer.optDouble("left");val left=ceil(seconds).toInt();val low=left in 1..10
      val sx=if(side>0)g.x+g.w-pad-side else g.x+pad;val sw=if(side>0)side else g.w-pad*2
      val ty=if(large)g.y+pad+10 else if(side>0)g.y+pad+g.h*.16f else statsTop+timerSize*.6f
      if(!low||live.blink)label(time(left),if(large)g.x+g.w-pad else if(side>0)sx+sw else sx+sw/2,ty,if(large)min(40f,g.h*.25f)else timerSize,if(low)tone("bad")else ink,if(large||side>0)"right"else"center",true,if(large)130f else sw)
      segments(sx,if(large)g.y+g.h-pad-6 else if(side>0)g.y+g.h*.5f else statsTop+timerSize*1.4f,sw,barHeight,min(1f,(seconds/timer.optDouble("total")).toFloat()),ink,14)
    }
    if(meter!=null) {
      val sx=if(side>0)g.x+g.w-pad-side else g.x+pad;val sw=if(side>0)side else g.w-pad*2
      val y=meterBaseline(g,pad,stacked,side,timer!=null,statsTop,timerBlock,small)
      val lw=label(meter.optString("label").uppercase(Locale.ROOT),sx,y-small*.4f,small,ink,"left",true,sw*.45f)
      segments(sx+lw+8,y-small*.8f,max(1f,sw-lw-8),max(3f,small*.8f),meter.f("value")/meter.f("max"),ink,10)
    }
    scanlines(g,live);c.restore()
  }
  private fun scanlines(g: Box,live: Live) {
    live.flash?.let { flash ->
      val a=((1.4f-live.flashAge)/.25f).coerceIn(0f,1f)
      if(a>0) {c.saveLayerAlpha(null,(a*255).toInt());rect(g.x,g.y,g.w,g.h,tone(flash.optString("tone")));val word=flash.optString("text").uppercase(Locale.ROOT);wrapped(word,Box(g.x+12,g.y+8,g.w-24,g.h-16),min(if(g.h>170)72f else 36f,g.h*.42f),t.lcdBack,pixel=true);c.restore()}
    }
    var y=g.y;while(y<g.y+g.h) {rect(g.x,y,g.w,.65f,color("#0000000c"));y+=2}
  }
  /** What the player types, in the app's language's capitals (they type in their own). */
  private fun entry(x:Float,y:Float,width:Float,size:Float,chars:List<String>,slots:Int?,ink:Int,blink:Boolean) {
    if(slots!=null&&slots>0) {
      val gap=max(4f,size*.22f);val cell=min(size*1.05f,(width-gap*(slots-1))/slots)
      repeat(slots) { i ->val cx=x+i*(cell+gap);val top=y-cell*.55f;val ch=cell*1.1f;val line=max(2.5f,cell*.1f)
        rect(cx,top,cell,ch,alpha(ink,20/255f));rect(cx,top+ch-line,cell,line,if(i==chars.size&&blink) ink else alpha(ink,102/255f))
        chars.getOrNull(i)?.let {label(L10n.typedCapitals(it),cx+cell/2,y-cell*.04f,cell*.72f,ink,pixel=true)}
      };return
    }
    val word=L10n.typedCapitals(chars.joinToString(""));val s=fitSize(word+"M",width,size,10f);val w=label(word,x,y,s,ink,"left",true,max(1f,width-8))
    if(blink) rect(x+w+3,y-s*.5f,max(2f,s*.12f),s,ink)
  }
  fun strokes(r: Box, strokes: List<SurfaceStroke>) {
    c.save();c.clipPath(pen.dev(rr(r,10f)))
    for(s in strokes) {
      val first=s.points.firstOrNull()?:continue;val p=Path().apply{moveTo(r.x+first.x*r.w,r.y+first.y*r.h)}
      if(s.points.size==1) p.lineTo(r.x+first.x*r.w+.01f,r.y+first.y*r.h)
      else s.points.drop(1).forEach {p.lineTo(r.x+it.x*r.w,r.y+it.y*r.h)}
      stroke(c,p,color(s.color),s.width*r.w/700)
    };c.restore()
  }
  fun paperNote(r:Box,text:String) {fill(rr(r,10f),color("#f4ecd9b3"));label(text.uppercase(Locale.ROOT),r.cx,r.cy,min(22f,r.h*.09f),color("#6b5a3a"),pixel=true,maxWidth=r.w*.8f)}

  fun secretCover(r:Box,cover:String,menu:Boolean) {
    val g=lcdGeometry(r,menu).glass;val ink=t.lcdInk
    c.save();c.clipPath(pen.dev(rr(g,7f)));rect(g.x,g.y,g.w,g.h,t.lcdBack)
    var x=g.x-g.h
    while(x<g.x+g.w){val p=Path().apply{moveTo(x,g.y+g.h);lineTo(x+g.h,g.y)};stroke(c,p,alpha(ink,31/255f),3f);x+=14}
    val size=max(11f,min(22f,g.h*.12f));glyph("eye",g.cx,g.cy-size*1.3f,size*1.6f,ink)
    wrapped(cover.uppercase(Locale.ROOT),Box(g.x+15,g.cy,g.w-30,g.h*.35f),size,ink,pixel=true)
    var y=g.y;while(y<g.y+g.h){rect(g.x,y,g.w,.65f,color("#0000000c"));y+=2};c.restore()
  }
  fun trackpadTouches(r:Box,touches:List<P>,dragging:Boolean) {
    val k=color(if(dragging)"#ffc94a" else "#9fd0ff")
    c.save();c.clipPath(pen.dev(rr(Box(r.x+10,r.y+10,r.w-20,r.h-20),16f)))
    for(p in touches)radial(c,circle(p.x,p.y,38f),intArrayOf(alpha(k,85/255f),alpha(k,0f)),p.x,p.y,38f)
    c.restore()
  }
  /** Whose turn it is: the body's edge in that player's colour. */
  fun turnGlow(layout:Layout,k:String,phase:Float) {
    val edge=plate(layout.plate);val lit=alpha(color(k),.55f+.35f*(.5f+.5f*sin(phase)))
    inner(edge,14f,0f,lit);stroke(c,edge,lit,3f)
  }
}
