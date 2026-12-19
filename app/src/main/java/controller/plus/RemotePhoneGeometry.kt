package controller.plus

import kotlin.math.*

/** Shared orthographic model. Coordinates are device to world; screen Y points down. */
internal object RemotePhoneGeometry {
  const val HALF_WIDTH=.43
  const val HALF_HEIGHT=.86
  const val HALF_THICKNESS=.075
  const val AXIS_LENGTH=1.35
  const val FLOOR_Z=-1.0
  val vertices=listOf(
    doubleArrayOf(-HALF_WIDTH,-HALF_HEIGHT,-HALF_THICKNESS),doubleArrayOf(HALF_WIDTH,-HALF_HEIGHT,-HALF_THICKNESS),
    doubleArrayOf(HALF_WIDTH,HALF_HEIGHT,-HALF_THICKNESS),doubleArrayOf(-HALF_WIDTH,HALF_HEIGHT,-HALF_THICKNESS),
    doubleArrayOf(-HALF_WIDTH,-HALF_HEIGHT,HALF_THICKNESS),doubleArrayOf(HALF_WIDTH,-HALF_HEIGHT,HALF_THICKNESS),
    doubleArrayOf(HALF_WIDTH,HALF_HEIGHT,HALF_THICKNESS),doubleArrayOf(-HALF_WIDTH,HALF_HEIGHT,HALF_THICKNESS))
  val directions=listOf(doubleArrayOf(1.0,0.0,0.0),doubleArrayOf(0.0,1.0,0.0),doubleArrayOf(0.0,0.0,1.0))
  fun camera(v:DoubleArray)=doubleArrayOf(.8660254*v[0]+.5*v[1],.25*v[0]-.4330127*v[1]-.8660254*v[2],.4330127*v[0]-.75*v[1]+.5*v[2])
  fun project(q:DoubleArray,v:DoubleArray)=camera(RemoteMotion.rotate(q,v))
  const val BACK=0
  const val FRONT=5
  val sides=listOf(listOf(0,3,2,1),listOf(0,1,5,4),listOf(1,2,6,5),listOf(2,3,7,6),listOf(3,0,4,7),listOf(4,5,6,7))
  private val outward=listOf(doubleArrayOf(0.0,0.0,-1.0),doubleArrayOf(0.0,-1.0,0.0),doubleArrayOf(1.0,0.0,0.0),doubleArrayOf(0.0,1.0,0.0),doubleArrayOf(-1.0,0.0,0.0),doubleArrayOf(0.0,0.0,1.0))
  /** A convex box: draw only the sides facing the camera, with their printed details. */
  fun visibleSides(q:DoubleArray)=sides.indices.map {it to project(q,outward[it])[2]}
    .filter {it.second>1e-9}.sortedBy {it.second}.map {it.first}
  /** Continuous browser placement: x, y and opacity. Short projections fade in place. */
  fun browserLabels(q:DoubleArray,scale:Double,w:Double,h:Double):List<DoubleArray> {
    val cx=w/2;val cy=22+1.35*scale
    fun clamp(value:Double,low:Double,high:Double):Double {
      fun ease(d:Double)=if(d<=-2)0.0 else if(d>=2)d else (d+2)*(d+2)/8
      return low+ease(value-low)-ease(value-high)
    }
    return directions.map {v->
      val tip=project(q,DoubleArray(3){v[it]*AXIS_LENGTH})
      val dx=tip[0]*scale;val dy=tip[1]*scale;val length=hypot(dx,dy)
      // Below the invisible threshold, keep the direction bounded even at zero length.
      val reach=1+11/max(11.0,length)
      val fade=((length-8)/14).coerceIn(0.0,1.0)
      doubleArrayOf(clamp(cx+dx*reach,11.0,w-11),clamp(cy+dy*reach,27.0,h-27),fade*fade*(3-2*fade))
    }
  }
}
