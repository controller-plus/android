package controller.plus

import org.junit.Assert.*
import org.junit.Test

class RemoteTelemetryTest {
  private fun sample(t:Double,value:Double=1.0)=RemoteMotion.Result(DoubleArray(2),mapOf(
    "orientation" to doubleArrayOf(0.0,0.0,0.0,1.0),"gyro" to doubleArrayOf(value,-value,value/2),
    "accel" to doubleArrayOf(value/10,value/20,-value/10)),emptyList(),t)
  @Test fun tracesKeepAllMeasuredAxesAndARollingTimeWindow() {
    val telemetry=RemoteTelemetry()
    repeat(1000) {telemetry.sample(sample(it*10.0))}
    assertEquals(401,telemetry.readings.size)
    assertEquals(5990.0,telemetry.readings.first().t,0.0)
    assertArrayEquals(doubleArrayOf(1.0,-1.0,.5),telemetry.readings.last().gyro,0.0)
    assertArrayEquals(doubleArrayOf(.1,.05,-.1),telemetry.readings.last().accel,0.0)
    assertEquals(90.0,telemetry.range(false),0.0);assertEquals(.5,telemetry.range(true),0.0)
  }
  @Test fun centerDoesNotInventSamplesAndMotionOffClearsEveryTrace() {
    val telemetry=RemoteTelemetry();val original=sample(1.0)
    telemetry.sample(original);telemetry.sample(original.copy(pointer=doubleArrayOf(.1,.2)))
    assertEquals(1,telemetry.readings.size)
    telemetry.sample(null)
    assertNull(telemetry.current);assertTrue(telemetry.readings.isEmpty())
    telemetry.sample(sample(50.0));telemetry.sample(sample(400.0))
    assertEquals(2,telemetry.readings.size) // The renderer leaves a gap; real history still occupies its time window.
  }
  @Test fun degreesAreDisplayOnlyAndEveryRangeStepUsesAllAxes() {
    val telemetry=RemoteTelemetry()
    val original=sample(1.0,Math.PI/2)
    telemetry.sample(original)
    assertEquals(90.0,RemoteTelemetry.displayValue(Math.PI/2,false),1e-10)
    assertArrayEquals(original.motion.getValue("gyro"),telemetry.readings.last().gyro,0.0)
    for(acceleration in listOf(false,true)) {
      val ranges=if(acceleration)RemoteTelemetry.ACCEL_RANGES else RemoteTelemetry.RATE_RANGES
      for((i,range) in ranges.withIndex()) {
        val value=if(acceleration)range else Math.toRadians(range)
        val r=sample(1.0).copy(motion=mapOf("orientation" to doubleArrayOf(0.0,0.0,0.0,1.0),
          "gyro" to doubleArrayOf(0.0,0.0,-value),"accel" to doubleArrayOf(0.0,0.0,-value)))
        telemetry.sample(null);telemetry.sample(r)
        assertEquals(range,telemetry.range(acceleration),1e-8)
        if(i>0) {
          val abovePrevious=if(acceleration)ranges[i-1]+.001 else Math.toRadians(ranges[i-1]+.001)
          telemetry.sample(null);telemetry.sample(r.copy(motion=r.motion+((if(acceleration)"accel" else "gyro") to doubleArrayOf(abovePrevious,0.0,0.0))))
          assertEquals(range,telemetry.range(acceleration),1e-8)
        }
      }
    }
  }
  @Test fun pagesCycleAndHistoryIsBoundedAtHighRates() {
    val telemetry=RemoteTelemetry()
    assertEquals(RemoteTelemetry.Page.POSE,telemetry.page)
    repeat(3){telemetry.nextPage()};assertEquals(RemoteTelemetry.Page.POSE,telemetry.page)
    repeat(1000){telemetry.sample(sample(it.toDouble(),15.0))}
    assertEquals(512,telemetry.readings.size);assertEquals(1440.0,telemetry.range(false),0.0)
  }
}
