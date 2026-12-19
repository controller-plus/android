package controller.plus

import kotlin.math.abs

/** A four-second window of measured display samples, independent of controller input pacing. */
class RemoteTelemetry {
  enum class Page(val title:String) { POSE("PHONE 3D"), RATE("TURN SPEED °/s"), ACCEL("ACCELERATION g");
    /** The page's name in the player's language; the units stay as written. */
    val shown get() = when (this) { POSE -> tr("PHONE 3D"); RATE -> tr("TURN SPEED") + " °/s"; ACCEL -> tr("ACCELERATION") + " g" }
  }
  data class Reading(val t:Double,val gyro:DoubleArray,val accel:DoubleArray)
  private val history=ArrayDeque<Reading>()
  val readings:List<Reading> get()=history.toList()
  var current:RemoteMotion.Result?=null;private set
  var page=Page.POSE;private set
  fun selectPage(value:Page) {page=value}
  fun nextPage() {page=Page.entries[(page.ordinal+1)%Page.entries.size]}
  fun sample(result:RemoteMotion.Result?) {
    current=result
    if(result==null) {history.clear();return}
    val previous=history.lastOrNull()?.t
    if(previous!=null && result.t<previous)history.clear()
    // CENTER changes the pose at the same sensor timestamp, without adding a fake graph point.
    if(previous==result.t)return
    history.addLast(Reading(result.t,result.motion.getValue("gyro").copyOf(),result.motion.getValue("accel").copyOf()))
    while(history.size>512 || history.first().t<result.t-WINDOW_MS)history.removeFirst()
  }
  fun range(acceleration:Boolean):Double {
    val peak=history.maxOfOrNull {r->(if(acceleration)r.accel else r.gyro).maxOf {abs(displayValue(it,acceleration))}}?:0.0
    val steps=if(acceleration)ACCEL_RANGES else RATE_RANGES
    return steps.firstOrNull {it>=peak}?:steps.last()
  }
  companion object {
    const val WINDOW_MS=4000.0
    const val GAP_MS=250.0
    val RATE_RANGES=listOf(90.0,180.0,360.0,720.0,1440.0,2880.0,5760.0)
    val ACCEL_RANGES=listOf(.5,1.0,2.0,5.0,10.0,20.0,50.0,100.0)
    fun displayValue(value:Double,acceleration:Boolean)=if(acceleration)value else Math.toDegrees(value)
  }
}
