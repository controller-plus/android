package controller.plus

import kotlin.math.*

/** Portable Remote algorithm 1; kept in step with the SDK's docs/remote.md and shared vectors. */
class RemoteMotion(hand: String = "right") {
  data class Event(val name: String, val payload: Map<String, Any>)
  data class Result(val pointer: DoubleArray, val motion: Map<String, DoubleArray>, val events: List<Event>, val t: Double, val centre:RemoteCentreResult?=null)
  private data class Candidate(val start: Double, var peak: Double, var t: Double, var dir: String, var low: Double? = null)
  @Volatile var autoCentre=false
  private var centreState=RemoteCentreState()
  var hand = hand; private set
  private var raw: DoubleArray? = null
  private var anchor: DoubleArray? = null
  private var newHeading = false
  private var pointer = doubleArrayOf(0.0, 0.0)
  private var lastT: Double? = null
  private var blockUntil = Double.NEGATIVE_INFINITY
  private var calmSince: Double? = null
  private var armed = true
  private var swing: Candidate? = null
  private var flick: Candidate? = null
  init { require(hand in listOf("left", "right")) }
  @Synchronized fun setHand(value: String) {
    require(value in listOf("left", "right"))
    if (value != hand) { hand = value; cancel() }
  }
  private fun cancel() { swing = null; flick = null }
  /** Backgrounding and stopped samples require quiet before another gesture. The center stays. */
  @Synchronized fun pause() { cancel(); armed = false; calmSince = null }
  /** The sensors start again, and their heading with a new, arbitrary zero: the next sample is
   *  straight ahead. Gravity holds the tilt, so its center stays. */
  @Synchronized fun restart() { pause(); raw = null; newHeading = anchor != null }
  @Synchronized fun center(t: Double): Event {
    require(t.isFinite() && t >= 0)
    centreState=RemoteCentreState()
    anchor = raw?.let { angles(it) }
    pointer.fill(0.0)
    block(t)
    return Event("remote-center", mapOf("t" to t))
  }
  /** Heading only: retaining pitch and roll keeps gravity down after CENTER. */
  @Synchronized fun centeredOrientation(): DoubleArray? = raw?.let { pose ->
    val yaw = anchor?.get(0) ?: angles(pose)[0]
    unit(multiply(doubleArrayOf(0.0, 0.0, sin(yaw / 2), cos(yaw / 2)), pose))
  }
  private fun block(t: Double) { cancel(); armed = false; calmSince = null; blockUntil = t + 300 }

  @Synchronized fun sample(t: Double, orientation: DoubleArray, gyro: DoubleArray, accel: DoubleArray): Result? {
    require(t.isFinite() && t in 0.0..9007199254740991.0 && valid(orientation, 4, 1.0) &&
      abs(norm(orientation) - 1) <= .01 && valid(gyro, 3, 100.0) && valid(accel, 3, 100.0)) { "Invalid Remote motion sample" }
    val previous = lastT
    if (previous != null && t <= previous) return null
    val dt = previous?.let { t - it } ?: 0.0
    val gap = dt > 250
    val pose = unit(orientation)
    raw = pose
    val angles = angles(pose)
    val center = anchor ?: angles.copyOf().also { anchor = it }
    if (newHeading) { center[0] = angles[0]; centreState = RemoteCentreState(); newHeading = false }
    var q = centeredOrientation()!!
    val correction=RemoteCentre.ease(centreState,mapOf("orientation" to q,"gyro" to gyro,"accel" to accel),t,autoCentre)
    if(correction!=0.0){val yaw=center[0]+correction*PI/180;center[0]=atan2(sin(yaw),cos(yaw));q=centeredOrientation()!!}
    val delta = angles[0] - center[0]
    val target = doubleArrayOf((atan2(sin(delta), cos(delta)) / (25 * PI / 180)).coerceIn(-1.0, 1.0),
      (-(angles[1] - center[1]) / (18 * PI / 180)).coerceIn(-1.0, 1.0))
    val k = if (previous == null || gap) 1.0 else 1 - exp(-dt / 25)
    for (i in 0..1) pointer[i] += k * (target[i] - pointer[i])
    lastT = t
    if (gap) pause()
    val speed = norm(gyro)
    val aw = rotate(q, accel); val gw = rotate(q, gyro); val f = rotate(q, doubleArrayOf(0.0, 1.0, 0.0))
    val vx = gw[1] * f[2] - gw[2] * f[1]
    val vz = gw[0] * f[1] - gw[1] * f[0]
    val strengths = doubleArrayOf(max(0.0, aw[1]), max(0.0, aw[2]), max(0.0, -aw[2]))
    val strength = strengths.max()
    val flickDir = listOf("forward", "up", "down")[strengths.indexOfFirst { it == strength }]
    val swingDir = if (abs(vx) >= abs(vz)) {
      if ((vx < 0) == (hand == "right")) "forehand" else "backhand"
    } else if (vz < 0) "overhead" else "underhand"
    val events = mutableListOf<Event>()
    fun finish(event: Event) { events.add(event); block(t) }
    if (!armed) {
      if (speed < 2 && strength < .35) { if (calmSince == null) calmSince = t } else calmSince = null
      if (t >= blockUntil && calmSince?.let { t - it >= 100 } == true) armed = true
    }
    if (armed) {
      if (swing == null && speed >= 3 && hypot(vx, vz) >= 2) {
        swing = Candidate(t, speed, t, swingDir); flick = null
      }
      val s = swing
      if (s != null) {
        if (speed > s.peak) { s.peak = speed; s.t = t; s.dir = swingDir }
        if (speed < 2) { if (s.low == null) s.low = t } else s.low = null
        if (t - s.start > 500) block(t)
        else s.low?.let { low -> if (t - low >= 40) {
          if (low - s.start >= 40 && s.peak >= 4.5) finish(Event("swing", mapOf("power" to ((s.peak - 3) / 9).coerceIn(0.0, 1.0),
            "speed" to s.peak, "dir" to s.dir, "hand" to hand, "t" to s.t))) else cancel()
        } }
      } else {
        if (flick == null && speed < 3 && strength >= .8) flick = Candidate(t, strength, t, flickDir)
        flick?.let { c ->
          if (strength > c.peak) { c.peak = strength; c.t = t; c.dir = flickDir }
          if (strength < .35) { if (c.low == null) c.low = t } else c.low = null
          if (t - c.start > 180 || speed >= 3) flick = null
          else c.low?.let { low -> if (t - low >= 20) {
            if (low - c.start >= 20 && c.peak >= 1.2) finish(Event("flick", mapOf("power" to ((c.peak - .8) / 2.2).coerceIn(0.0, 1.0),
              "dir" to c.dir, "t" to c.t))) else flick = null
          } }
        }
      }
    }
    return Result(pointer.copyOf(), mapOf("orientation" to q, "gyro" to gyro.copyOf(), "accel" to accel.copyOf()), events, t,RemoteCentre.evaluate(mapOf("orientation" to q,"gyro" to gyro,"accel" to accel),centreState.centred))
  }

  companion object {
    private fun valid(v: DoubleArray, n: Int, limit: Double) = v.size == n && v.all { it.isFinite() && abs(it) <= limit }
    private fun norm(v: DoubleArray) = sqrt(v.sumOf { it * it })
    private fun unit(v: DoubleArray) = norm(v).let { n -> DoubleArray(v.size) { v[it] / n } }
    fun multiply(q: DoubleArray, p: DoubleArray): DoubleArray {
      val (x,y,z,w) = q; val (a,b,c,d) = p
      return doubleArrayOf(w*a+x*d+y*c-z*b, w*b-x*c+y*d+z*a, w*c+x*b-y*a+z*d, w*d-x*a-y*b-z*c)
    }
    fun rotate(q: DoubleArray, v: DoubleArray) = multiply(multiply(q, doubleArrayOf(v[0],v[1],v[2],0.0)), doubleArrayOf(-q[0],-q[1],-q[2],q[3])).copyOf(3)
    private fun angles(q: DoubleArray): DoubleArray {
      val f = rotate(q, doubleArrayOf(0.0,1.0,0.0))
      val g = rotate(q, doubleArrayOf(0.0,0.0,-1.0))
      val horizontal = hypot(f[0],f[1])
      // The flatter body axis gives an observable heading even in an upright grip.
      // Pitch still comes from the top edge. Keep this convention identical on all ports.
      val v = if (horizontal >= hypot(g[0],g[1])) f else g
      return doubleArrayOf(atan2(v[0],v[1]), atan2(f[2],horizontal))
    }
    /** Android game rotation vector is an active device-to-world quaternion, xyzw. */
    fun androidOrientation(v: FloatArray): DoubleArray {
      require(v.size >= 3)
      val q = doubleArrayOf(v[0].toDouble(),v[1].toDouble(),v[2].toDouble(),
        if (v.size >= 4) v[3].toDouble() else sqrt(max(0.0,1.0-v.take(3).sumOf { it.toDouble()*it })))
      require(valid(q,4,1.0) && abs(norm(q)-1) <= .01)
      return unit(q)
    }
    fun androidAcceleration(v: FloatArray) = DoubleArray(3) { v[it].toDouble() / 9.80665 }
  }
}

// Shared algorithm: SDK src/remote-center.mjs. Degrees, quaternion xyzw, world Z up.
data class RemoteCentreResult(val centred:Boolean=false,val tiltOff:Double=180.0,val headingOff:Double=180.0,val still:Boolean=false)
class RemoteCentreState(var centred:Boolean=false,var readySince:Double?=null,var settleHeading:Double=0.0,var lastT:Double?=null,var used:Boolean=false)
object RemoteCentre {
  const val ENTER=12.0
  const val LEAVE=18.0
  private fun norm(v:DoubleArray)=sqrt(v.sumOf {it*it})
  private fun valid(v:DoubleArray?)=v!=null && v.size==3 && v.all {it.isFinite()}
  fun evaluate(pose:Map<String,DoubleArray>?,centred:Boolean=false):RemoteCentreResult {
    val raw=pose?.get("orientation")?:return RemoteCentreResult()
    if(raw.size!=4 || raw.any {!it.isFinite()} || abs(norm(raw)-1)>.01)return RemoteCentreResult()
    val q=raw.map {it/norm(raw)}.toDoubleArray()
    val top=rotate(q,doubleArrayOf(0.0,1.0,0.0));val back=rotate(q,doubleArrayOf(0.0,0.0,-1.0))
    val tilt=acos(top[2].coerceIn(-1.0,1.0))*180/PI;val heading=atan2(back[0],back[1])*180/PI
    val limit=if(centred)LEAVE else ENTER
    val gyro=pose["gyro"];val accel=pose["accel"]
    val still=valid(gyro)&&valid(accel)&&norm(gyro!!)<15*PI/180&&norm(accel!!)<.065
    return RemoteCentreResult(tilt<=limit+1e-7&&abs(heading)<=limit+1e-7,tilt,heading,still)
  }
  fun ease(state:RemoteCentreState,pose:Map<String,DoubleArray>,t:Double,enabled:Boolean):Double {
    val dt=state.lastT?.let {(t-it)/1000}?:0.0
    val result=evaluate(pose,state.centred);state.centred=result.centred;state.lastT=t
    val speed=pose["gyro"]?.let {norm(it)}?:Double.POSITIVE_INFINITY
    if(result.tiltOff>=18 || speed>=15*PI/180)state.used=false
    val ready=enabled&&!state.used&&dt>0&&dt<=.25&&result.centred&&result.tiltOff<=10&&result.still&&speed<.8*PI/180
    if(!ready){state.readySince=null;return 0.0}
    if(state.readySince==null||abs(result.headingOff-state.settleHeading)>.5){state.readySince=t;state.settleHeading=result.headingOff;return 0.0}
    if(t-state.readySince!!<600)return 0.0
    val correction=result.headingOff.coerceIn(-20*dt,20*dt);state.settleHeading-=correction
    if(abs(result.headingOff)<.05)state.used=true
    return correction
  }
  private fun rotate(q:DoubleArray,v:DoubleArray):DoubleArray {
    val(x,y,z,w)=q;val(a,b,c)=v
    return doubleArrayOf((1-2*(y*y+z*z))*a+2*(x*y-w*z)*b+2*(x*z+w*y)*c,
      2*(x*y+w*z)*a+(1-2*(x*x+z*z))*b+2*(y*z-w*x)*c,
      2*(x*z-w*y)*a+2*(y*z+w*x)*b+(1-2*(x*x+y*y))*c)
  }
}
