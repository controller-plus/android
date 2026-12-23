package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class RemoteMotionTest {
  private fun JSONArray.vector() = DoubleArray(length()) { getDouble(it) }
  @Test fun sharedAlgorithmOneVectors() {
    val data=JSONObject(javaClass.getResource("/motion-vectors/vectors.json")!!.readText())
    assertEquals(1,data.getInt("algorithm"))
    val cases=data.getJSONArray("cases")
    for(i in 0 until cases.length()) {
      val case=cases.getJSONObject(i);val id=case.getString("id")
      val detector=RemoteMotion(case.getString("hand"));val events=JSONArray()
      val samples=case.getJSONArray("samples"); val checks=case.optJSONArray("pointerChecks") ?: JSONArray()
      for(j in 0 until samples.length()) {
        val sample=samples.getJSONObject(j)
        if(sample.has("center")) {
          val e=detector.center(sample.getDouble("center"));events.put(JSONObject().put("event",e.name).put("payload",JSONObject(e.payload)))
          continue
        }
        val result=detector.sample(sample.getDouble("t"),sample.getJSONArray("orientation").vector(),sample.getJSONArray("gyro").vector(),sample.getJSONArray("accel").vector())
        result?.events?.forEach { e ->events.put(JSONObject().put("event",e.name).put("payload",JSONObject(e.payload))) }
        for(k in 0 until checks.length()) {
          val check=checks.getJSONObject(k)
          if(check.getInt("index")==j) {
            val expected=check.optJSONArray("pointer")
            if(expected==null || expected===JSONObject.NULL)assertNull("$id sample $j",result)
            else { assertNotNull("$id sample $j",result);assertArrayEquals("$id sample $j",expected.vector(),result!!.pointer,1e-6) }
          }
        }
      }
      equalJson("$id events",case.getJSONArray("expectedEvents"),events)
    }
  }
  private fun equalJson(path:String,expected:Any,actual:Any) {
    when(expected) {
      is JSONObject -> { val a=actual as JSONObject;assertEquals(path,expected.keys().asSequence().toSet(),a.keys().asSequence().toSet());expected.keys().forEach { equalJson("$path.$it",expected.get(it),a.get(it)) } }
      is JSONArray -> { val a=actual as JSONArray;assertEquals(path,expected.length(),a.length());for(i in 0 until expected.length())equalJson("$path[$i]",expected.get(i),a.get(i)) }
      is Number -> assertEquals(path,expected.toDouble(),(actual as Number).toDouble(),1e-6)
      else -> assertEquals(path,expected,actual)
    }
  }
  @Test fun androidSensorConversionKeepsDeviceAxesAndG() {
    assertArrayEquals(doubleArrayOf(0.0,0.0,0.0,1.0),RemoteMotion.androidOrientation(floatArrayOf(0f,0f,0f)),1e-6)
    val q=RemoteMotion.androidOrientation(floatArrayOf(.5f,0f,0f,.8660254f))
    val forward=RemoteMotion.rotate(q,doubleArrayOf(0.0,1.0,0.0))
    assertArrayEquals(doubleArrayOf(0.0,.5,.8660254),forward,1e-6)
    assertArrayEquals(doubleArrayOf(1.0,-1.0,0.0),RemoteMotion.androidAcceleration(floatArrayOf(9.80665f,-9.80665f,0f)),1e-6)
  }
  /** The sensors stop in the background and start again with a new heading zero: the first reading
   *  is straight ahead, and the tilt the player centered stays. A gap alone moves nothing. */
  @Test fun sensorsThatStartAgainKeepTheTiltAndTakeANewHeading() {
    fun turned(heading:Double,pitch:Double):DoubleArray {
      val h=heading*PI/360;val p=pitch*PI/360
      return RemoteMotion.multiply(doubleArrayOf(0.0,0.0,sin(h),cos(h)),doubleArrayOf(sin(p),0.0,0.0,cos(p)))
    }
    val d=RemoteMotion();val still=DoubleArray(3)
    fun read(t:Double,heading:Double,pitch:Double)=d.sample(t,turned(heading,pitch),still,still)!!.pointer
    assertArrayEquals(doubleArrayOf(0.0,0.0),read(0.0,30.0,10.0),1e-6)
    assertEquals("nine degrees up",-.5,read(1000.0,30.0,19.0)[1],1e-6)
    assertEquals("a gap keeps the center",0.0,read(5000.0,30.0,10.0)[0],1e-6)
    d.restart()
    assertArrayEquals("straight ahead, still nine degrees above the center",doubleArrayOf(0.0,-.5),read(9000.0,-140.0,19.0),1e-6)
    // CENTER before the first reading: that reading is the center, in both directions.
    d.restart();d.center(9500.0)
    assertArrayEquals(doubleArrayOf(0.0,0.0),read(9600.0,77.0,40.0),1e-6)
  }
  @Test fun invalidSamplesAndBackwardsTimesCannotCreateGestures() {
    val d=RemoteMotion();val q=doubleArrayOf(0.0,0.0,0.0,1.0);val zero=DoubleArray(3)
    assertNotNull(d.sample(10.0,q,zero,zero));assertNull(d.sample(10.0,q,zero,zero));assertNull(d.sample(9.0,q,zero,zero))
    for(t in listOf(Double.NaN,-1.0,Double.POSITIVE_INFINITY))try { d.sample(t,q,zero,zero);fail() } catch(_:IllegalArgumentException){}
    try {d.sample(20.0,doubleArrayOf(0.0,0.0,0.0,.9),zero,zero);fail()}catch(_:IllegalArgumentException){}
    d.pause();assertTrue(d.sample(21.0,q,doubleArrayOf(0.0,0.0,7.5),zero)!!.events.isEmpty())
  }
  @Test fun centerRemovesOnlyYawAndPreservesGravityPitchAndRoll() {
    fun axis(axis:Int,radians:Double)=DoubleArray(4).apply {this[axis]=sin(radians/2);this[3]=cos(radians/2)}
    val tilt=RemoteMotion.multiply(axis(0,.6),axis(1,-.35))
    val pose=RemoteMotion.multiply(axis(2,-1.2),tilt)
    val d=RemoteMotion();val zero=DoubleArray(3)
    d.sample(1.0,doubleArrayOf(0.0,0.0,0.0,1.0),zero,zero)
    val before=d.sample(20.0,pose,doubleArrayOf(.1,.2,.3),doubleArrayOf(.2,.3,.4))!!
    assertTrue(abs(before.pointer[0])>.1)
    val event=d.center(21.0)
    assertEquals("remote-center",event.name);assertEquals(21.0,event.payload["t"])
    assertArrayEquals(tilt,d.centeredOrientation(),1e-10)
    val after=d.sample(22.0,pose,zero,zero)!!
    assertArrayEquals(DoubleArray(2),after.pointer,1e-10)
    assertArrayEquals(tilt,after.motion.getValue("orientation"),1e-10)
    fun down(q:DoubleArray)=RemoteMotion.rotate(doubleArrayOf(-q[0],-q[1],-q[2],q[3]),doubleArrayOf(0.0,0.0,-1.0))
    assertArrayEquals(down(pose),down(after.motion.getValue("orientation")),1e-10)
  }
  @Test fun sharedUprightCenterVectors() {
    val data=JSONObject(javaClass.getResource("/motion-vectors/center.json")!!.readText())
    val cases=data.getJSONArray("cases")
    for(i in 0 until cases.length()) {
      val c=cases.getJSONObject(i);val d=RemoteMotion();val zero=DoubleArray(3)
      d.sample(1.0,doubleArrayOf(0.0,0.0,0.0,1.0),zero,zero)
      val q=c.getJSONArray("orientation").vector()
      d.sample(10.0,q,zero,zero);d.center(11.0)
      assertArrayEquals(c.getString("id"),c.getJSONArray("centered").vector(),d.centeredOrientation(),data.getDouble("tolerance"))
      val next=d.sample(12.0,q,zero,zero)!!
      assertArrayEquals(c.getString("id"),DoubleArray(2),next.pointer,1e-10)
    }
  }
  @Test fun centerRemainsObservableThroughBothVerticalPoles() {
    fun axis(i:Int,angle:Double)=DoubleArray(4).apply {this[i]=sin(angle/2);this[3]=cos(angle/2)}
    fun down(q:DoubleArray)=RemoteMotion.rotate(doubleArrayOf(-q[0],-q[1],-q[2],q[3]),doubleArrayOf(0.0,0.0,-1.0))
    for(degrees in listOf(-100.0,-95.0,-90.001,-90.0,-89.999,-85.0,-80.0,80.0,85.0,89.999,90.0,90.001,95.0,100.0)) {
      val q=RemoteMotion.multiply(axis(2,1.2),axis(0,Math.toRadians(degrees)))
      val d=RemoteMotion();val zero=DoubleArray(3)
      d.sample(1.0,doubleArrayOf(0.0,0.0,0.0,1.0),zero,zero);d.sample(2.0,q,zero,zero);d.center(3.0)
      val centered=d.centeredOrientation()!!
      val f=RemoteMotion.rotate(centered,doubleArrayOf(0.0,1.0,0.0));val g=RemoteMotion.rotate(centered,doubleArrayOf(0.0,0.0,-1.0))
      val v=if(hypot(f[0],f[1])>=hypot(g[0],g[1]))f else g
      assertEquals("$degrees heading",0.0,atan2(v[0],v[1]),1e-10)
      assertArrayEquals("$degrees gravity",down(q),down(centered),1e-10)
      assertArrayEquals(DoubleArray(2),d.sample(4.0,q,zero,zero)!!.pointer,1e-10)
    }
  }
  @Test fun orientationIsOneToOneWithoutPointerClampingOrPositionIntegration() {
    val d=RemoteMotion();val zero=DoubleArray(3)
    d.center(0.0)
    d.sample(1.0,doubleArrayOf(0.0,0.0,0.0,1.0),zero,zero)
    val angle=2.0
    val q=doubleArrayOf(0.0,0.0,sin(angle/2),cos(angle/2))
    val result=d.sample(300.0,q,zero,doubleArrayOf(1.0,2.0,3.0))!!
    assertArrayEquals(q,result.motion.getValue("orientation"),1e-10)
    assertEquals(1.0,abs(result.pointer[0]),1e-10)
    assertEquals(setOf("orientation","gyro","accel"),result.motion.keys)
  }
}
