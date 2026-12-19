package controller.plus

/** A game screen always has one landscape layout, including on a portrait-locked phone. */
internal data class SurfaceViewport(val width: Int, val height: Int) {
  val rotated get() = height > width
  val landscapeWidth get() = maxOf(width,height)
  val landscapeHeight get() = minOf(width,height)
  fun landscape(p: P) = if(rotated) P(p.y,width-p.x) else p
  fun screen(p: P) = if(rotated) P(width-p.y,p.x) else p
  fun screen(r: DesignRect): DesignRect {
    val a=screen(P(r.left,r.top));val b=screen(P(r.right,r.bottom))
    return DesignRect(minOf(a.x,b.x),minOf(a.y,b.y),maxOf(a.x,b.x),maxOf(a.y,b.y))
  }
}
