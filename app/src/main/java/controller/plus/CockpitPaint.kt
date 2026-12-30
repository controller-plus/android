package controller.plus

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.max

/**
 * The big buttons of a game's own Wheel and Flight (a view's `cockpit`), and its engine START key: the
 * browser's cockpit-paint.mjs with the same numbers. Each button is painted in a square of its own, 100
 * units from its middle to its edge ([pen]), in the order of the functions here. What turns, burns or
 * smokes is a picture of its own, so nothing is painted again while it moves.
 */
internal object CockpitPaint {
  /** The charge ring's lights. */
  const val LIGHTS = 24
  /** How far a button's light and smoke reach from its middle, in its own units. */
  const val REACH = 140f
  /** A held button is this much smaller and [SINK] lower: it has gone down. */
  const val HELD = .975f
  const val SINK = 2f

  /** A pen for [key]'s own square. The pen turns units into pixels itself, so the pen is scaled and never the canvas. */
  fun pen(pen: Pen, key: BigKey, down: Boolean = false): Pen {
    val k = key.r / 100 * if (down) HELD else 1f
    return Pen(Matrix(pen.m).apply { preTranslate(key.x, key.y + if (down) SINK else 0f); preScale(k, k) }, pen.s * k)
  }

  private fun hex(s: String) = Colors.hex(s)
  private fun white(a: Float) = Colors.alpha(Color.WHITE, a)
  private fun black(a: Float) = Colors.alpha(Color.BLACK, a)
  private fun at(r: Float, degrees: Float) = P(0f, 0f).at(degrees, r)
  private fun box(r: Float) = RectF(-r, -r, r, r)
  private fun circle(r: Float) = Kit.circle(0f, 0f, r)
  private fun arc(r: Float, from: Float, sweep: Float) = Path().apply { arcTo(box(r), from, sweep, true) }
  /** A flat ring from radius [a] to [b]. */
  private fun ring(a: Float, b: Float) = Path().apply { addCircle(0f, 0f, b, Path.Direction.CW); addCircle(0f, 0f, a, Path.Direction.CCW) }
  private fun line(a: P, b: P) = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y) }

  /** The words on both racing buttons are stickers: heavy, slanted, white with a dark edge. */
  private fun sticker(c: Canvas, pen: Pen, word: String, room: Float, ink: Int = Color.WHITE, edge: Int = hex("#0b0b0e"), glow: Int? = null) {
    if (Pen.hasPictures(word)) return pen.pictured(c, word, Fonts.rounded(900), 54f, 0f, 0f, room, ink, slant = .16f, edge, glow, 16f)
    val wide = Kit.box(Pen.glyphs(word, Fonts.rounded(900), 54f, 0f, 0f)).width()
    val size = if (wide > room) 54f * room / wide else 54f
    val letters = Pen.glyphs(word, Fonts.rounded(900), size, 0f, 0f).apply { transform(Matrix().apply { setSkew(-.16f, 0f) }) }
    pen.stroke(c, letters, edge, size * .24f, glow, 16f)
    pen.fillPath(c, letters, ink)
  }
  /** The light from above on the whole upper half: no edge of its own across what is under it. */
  private fun gloss(c: Canvas, pen: Pen, r: Float) =
    pen.linear(c, circle(r), intArrayOf(white(.28f), white(.07f), white(0f), black(.22f)), 0f, -r, 0f, r, floatArrayOf(0f, .3f, .52f, 1f))
  /** The round body a button's parts lie on, with the shadow it throws into its well. */
  private fun body(c: Canvas, pen: Pen, r: Float, color: Int, down: Boolean) {
    pen.drop(c, circle(r), 0f, if (down) 2f else 7f, if (down) 5f else 11f, black(.65f))
    pen.fillPath(c, circle(r), color)
  }

  // DRIFT: a tyre that turns, glows and smokes

  fun tire(c: Canvas, pen: Pen, down: Boolean) = body(c, pen, 90f, hex("#141418"), down)

  /** The part of the tyre that turns: tread, red band, rim and spokes. */
  fun tireWheel(c: Canvas, pen: Pen) {
    val blocks = 40; val step = 360f / blocks
    val tread = Path(); val grooves = Path()
    for (i in 0 until blocks) {
      val a = i * step
      tread.arcTo(box(94f), a, step * .66f, i == 0); tread.arcTo(box(88.5f), a + step * .72f, step * .22f, false)
      grooves.addPath(line(at(93f, a + step * .33f), at(83f, a + step * .33f + 4)))
    }
    tread.close()
    pen.fillPath(c, tread, hex("#1d1d22")); pen.stroke(c, grooves, black(.55f), 1.6f, cut = true)
    pen.radial(c, ring(56f, 87f), intArrayOf(hex("#0d0d10"), hex("#26262c"), hex("#303037"), hex("#1c1c21"), hex("#0f0f12")), 0f, 0f, 87f, floatArrayOf(.64f, .72f, .84f, .95f, 1f))
    pen.stroke(c, circle(83f), white(.08f), 1.2f); pen.stroke(c, circle(60f), white(.12f), 1.4f)
    for (from in listOf(24f, 204f)) pen.stroke(c, arc(71.5f, from, 132f), hex("#e23b41"), 7f, cut = true)
    // Behind the spokes: the dark drum, a steel disc and its red caliper.
    pen.fillPath(c, circle(56f), hex("#0e0e11")); pen.fillPath(c, ring(20f, 43f), hex("#4a4c54")); pen.stroke(c, circle(36f), hex("#2c2d33"), 2f)
    pen.stroke(c, arc(37f, -62f, 52f), hex("#b3262d"), 13f, cut = true)
    for (k in 0 until 5) {
      val a = k * 72f - 90; val end = at(53f, a); val half = at(6.5f, a - 90); val from = at(8f, a - 90); val to = at(8f, a + 90)
      val spoke = Path().apply { moveTo(from.x, from.y); lineTo(end.x + half.x, end.y + half.y); lineTo(end.x - half.x, end.y - half.y); lineTo(to.x, to.y); close() }
      pen.fillPath(c, spoke, hex("#c3c5cc")); pen.stroke(c, spoke, black(.35f), 1.2f)
      pen.stroke(c, line(at(20f, a), at(47f, a)), hex("#6d6f78"), 3.4f)
    }
    pen.stroke(c, circle(53.5f), hex("#d5d7dc"), 5f); pen.stroke(c, circle(50.6f), hex("#7b7d86"), 1.4f); pen.stroke(c, circle(56.4f), black(.55f), 1.6f)
    pen.fillPath(c, circle(13f), hex("#d93a3f")); pen.stroke(c, circle(13f), hex("#7c1a1e"), 2f)
  }
  /** Over the turning part: the red light while it slides, the shine and the word. */
  fun tireOver(c: Canvas, pen: Pen, word: String?, down: Boolean) {
    val red = hex("#ff4238")
    if (down) pen.stroke(c, circle(71.5f), Colors.alpha(hex("#ff6a5c"), .85f), 6f, red, 16f)
    gloss(c, pen, 90f)
    word?.let { sticker(c, pen, it, 168f, glow = if (down) red else null) }
  }
  /** One puff of the smoke off the tread, [PUFF] units in radius, at its strongest. */
  fun puff(c: Canvas, pen: Pen) = pen.radial(c, circle(PUFF), intArrayOf(Color.WHITE, white(0f)), 0f, 0f, PUFF)
  const val PUFF = 34f
  const val PUFFS = 7
  /** Where puff [i] is at [time] (milliseconds): its middle, its radius and how strong it is. */
  fun puffAt(i: Int, time: Long): FloatArray {
    val k = ((time % 620_000L) / 620.0 + i / PUFFS.toDouble()).rem(1.0).toFloat()
    return floatArrayOf((if (i % 2 == 1) 1 else -1) * (26 + k * 74), 84 - k * 26 + (i % 3) * 5, 9 + k * 25, (1 - k) * .42f)
  }

  // BOOST: a turbine in a ring of lights that shows its charge

  fun boost(c: Canvas, pen: Pen, down: Boolean, burning: Boolean) {
    body(c, pen, 97f, hex("#0b0c10"), down)
    if (burning) pen.stroke(c, circle(90f), Colors.alpha(hex("#38b6ff"), .5f), 10f, hex("#38b6ff"), 26f)
  }
  /** The charge ring starts at the bottom and runs clockwise: light [i]'s middle, in degrees. */
  private fun light(i: Int) = 90 + (i + .5f) * 360 / LIGHTS
  private fun lamp(i: Int) = arc(90f, light(i) - 5.4f, 10.8f)
  /** The dark track with its lights off, the metal ring that holds the turbine, and the duct with the
   *  light behind the blades. [ready]: there is enough charge. */
  fun boostBase(c: Canvas, pen: Pen, ready: Boolean) {
    val track = ring(83f, 97f)
    pen.fillPath(c, track, hex("#0b0c10")); pen.inner(c, track, 0f, 2f, 4f, black(.85f))
    val off = Path().apply { for (i in 0 until LIGHTS) addPath(lamp(i)) }
    pen.stroke(c, off, white(.09f), 7.5f, cut = true)
    pen.linear(c, ring(71f, 82f), intArrayOf(hex("#f1f2f5"), hex("#a4a7b0"), hex("#5d6069"), hex("#b4b7bf")), 0f, -82f, 0f, 82f, floatArrayOf(0f, .38f, .68f, 1f))
    pen.stroke(c, circle(82f), black(.65f), 1.6f); pen.stroke(c, circle(71f), black(.75f), 2f)
    pen.radial(c, circle(71f), if (ready) intArrayOf(hex("#0b2b52"), hex("#0a1c38"), hex("#050b16")) else intArrayOf(hex("#11151c"), hex("#0c0f15"), hex("#07090d")), 0f, 0f, 71f, floatArrayOf(0f, .6f, 1f))
  }
  /** Every light of the ring on; the button shows the part of this picture that its charge has reached. They
   *  shine once the button is [ready]. Until then they only show how far it is, in grey. Their glow stays off
   *  the metal ring, which stands over them. */
  fun chargeLights(c: Canvas, pen: Pen, ready: Boolean) {
    c.save()
    c.clipOutPath(pen.dev(circle(82.8f)))
    for (i in 0 until LIGHTS) (if (ready) Colors.mix(hex("#1f8dff"), hex("#7deaff"), i / (LIGHTS - 1f)) else hex("#8792a1"))
      .let { pen.stroke(c, lamp(i), it, 7.5f, it.takeIf { ready }, 6f, cut = true) }
    c.restore()
  }
  /** The turbine's blades, which turn. */
  fun blades(c: Canvas, pen: Pen, ready: Boolean) {
    val blue = hex("#2f95ff")
    val colors = if (ready) intArrayOf(Colors.mix(blue, Color.WHITE, .1f), Colors.mix(blue, Color.WHITE, .55f), Colors.mix(blue, hex("#0a1626"), .25f))
      else intArrayOf(hex("#262b33"), hex("#5a6370"), hex("#333a44"))
    for (k in 0 until 12) {
      val a = k * 30f; val root = at(15f, a); val bend = at(44f, a - 6); val tip = at(69f, a + 24); val back = at(44f, a + 14); val end = at(15f, a + 17)
      val blade = Path().apply { moveTo(root.x, root.y); quadTo(bend.x, bend.y, tip.x, tip.y); arcTo(box(69f), a + 24, 17f, false); quadTo(back.x, back.y, end.x, end.y); close() }
      pen.radial(c, blade, colors, 0f, 0f, 69f, floatArrayOf(.15f, .62f, 1f))
      pen.stroke(c, Path().apply { moveTo(root.x, root.y); quadTo(bend.x, bend.y, tip.x, tip.y) }, white(if (ready) .55f else .17f), 1.3f, cut = true)
    }
  }
  /** The fire in the turbine at its widest; it breathes between that and [flameAt]. */
  fun flame(c: Canvas, pen: Pen) = pen.radial(c, circle(71f), intArrayOf(white(.92f), Colors.alpha(hex("#c9f7ff"), .92f), Colors.alpha(hex("#38b6ff"), .92f), Colors.alpha(hex("#1f6dff"), .37f), Colors.alpha(hex("#1f6dff"), 0f)), 0f, 0f, 71f, floatArrayOf(0f, .2f, .52f, .8f, 1f))
  fun flameAt(time: Long) = .92f + .08f * kotlin.math.sin((time % 238_761L) / 38.0).toFloat()
  /** Over the turbine: the mark where the button starts to work ([needs], 0 for none), a cone over the
   *  blades' roots, the shine and the word. */
  fun boostOver(c: Canvas, pen: Pen, word: String?, needs: Float, ready: Boolean, burning: Boolean) {
    if (needs > 0 && needs < 1) (90 + needs * 360).let { pen.stroke(c, line(at(82f, it), at(98f, it)), white(.85f), 2.6f, cut = true) }
    if (!burning) {
      pen.radial(c, circle(17f), intArrayOf(hex("#e8eaee"), hex("#8b8f99"), hex("#3a3d45")), -5f, -6f, 24f)
      pen.stroke(c, circle(17f), black(.55f), 1.4f)
    }
    gloss(c, pen, 71f)
    word?.let {
      if (burning) sticker(c, pen, it, 158f, edge = hex("#04245c"), glow = Color.WHITE)
      else if (ready) sticker(c, pen, it, 158f, edge = hex("#06142b"))
      else sticker(c, pen, it, 158f, ink = hex("#a9b6c6"), edge = hex("#0b0e14"))
    }
  }

  // START as a car's engine key

  /** A red cap in a metal ring at [at]. It says DISCONNECT when the game is gone ([missing]). */
  fun engineKey(c: Canvas, surface: Pen, at: P, down: Boolean, missing: Boolean) {
    val r = SurfaceLayout.ENGINE_RADIUS
    val pen = Pen(Matrix(surface.m).apply { preTranslate(at.x, at.y + if (down) 1.5f else 0f) }, surface.s)
    pen.drop(c, circle(r), 0f, if (down) 1f else 4f, if (down) 2f else 6f, black(.6f))
    pen.linear(c, circle(r), intArrayOf(hex("#f3f4f6"), hex("#9b9ea7"), hex("#565962"), hex("#b9bcc4")), 0f, -r, 0f, r, floatArrayOf(0f, .4f, .7f, 1f))
    val cap = circle(r - 5.5f); val base = Colors.shade(hex("#d8242c"), if (down) -.24f else 0f)
    pen.radial(c, cap, intArrayOf(Colors.shade(base, .38f), base, Colors.shade(base, -.42f)), -r * .25f, -r * .35f, r * 1.5f, floatArrayOf(0f, .45f, 1f))
    pen.inner(c, cap, 0f, -3f, 5f, black(.37f)); pen.stroke(c, cap, hex("#4a0b0f"), 1.6f)
    pen.linear(c, Kit.oval(RectF(-r * .56f, -r * .72f, r * .56f, -r * .12f)), intArrayOf(white(if (down) .19f else .5f), white(0f)), 0f, -r * .74f, 0f, -r * .1f)
    // In the player's language, as every name on the dash: a longer word gets smaller, then narrower.
    val word = Pen.glyphs(L10n.upper(if (missing) tr("DISCONNECT") else tr("START")), Fonts.rounded(800), 15f, 0f, .5f)
    val k = r * 1.5f / max(1f, Kit.box(word).width())
    if (k < 1) word.transform(Matrix().apply { setScale(k, max(k, .75f), 0f, .5f) })
    pen.fillPath(c, word, Color.WHITE)
  }
}
