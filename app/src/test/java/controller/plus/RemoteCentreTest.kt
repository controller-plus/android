package controller.plus
import org.json.JSONArray
import org.junit.Test
import org.junit.Assert.*
class RemoteCentreTest {
 @Test fun fullSensorPathEasesHeading(){
  val detector=RemoteMotion();detector.autoCentre=true;var last:RemoteMotion.Result?=null
  for(i in 0..220){
   val heading=if(i<30)0.0 else 8*Math.PI/180;val tilt=if(i<30)60*Math.PI/180 else Math.PI/2
   val q=RemoteMotion.multiply(doubleArrayOf(0.0,0.0,kotlin.math.sin(-heading/2),kotlin.math.cos(heading/2)),doubleArrayOf(kotlin.math.sin(tilt/2),0.0,0.0,kotlin.math.cos(tilt/2)))
   last=detector.sample(i*10.0,q,DoubleArray(3),DoubleArray(3))
  }
  assertTrue(kotlin.math.abs(last!!.centre!!.headingOff)<.1)
 }
 @Test fun sharedVectors() {
  val rows=JSONArray(javaClass.classLoader!!.getResource("remote-centre-vectors.json")!!.readText())
  for(i in 0 until rows.length()){
   val row=rows.getJSONObject(i);val p=row.getJSONObject("pose")
   val pose=listOf("orientation","gyro","accel").associateWith {key->p.getJSONArray(key).let {a->DoubleArray(a.length()){a.getDouble(it)}}}
   val result=RemoteCentre.evaluate(pose,row.getJSONObject("options").optBoolean("centred"));val want=row.getJSONObject("expected")
   assertEquals(row.getString("name"),want.getBoolean("centred"),result.centred);assertEquals(want.getBoolean("still"),result.still)
   assertEquals(want.getDouble("tiltOff"),result.tiltOff,1e-6);assertEquals(want.getDouble("headingOff"),result.headingOff,1e-6)
  }
 }
 @Test fun sharedSequences(){
  val cases=JSONArray(javaClass.classLoader!!.getResource("remote-centre-sequences.json")!!.readText())
  for(i in 0 until cases.length()){
   val row=cases.getJSONObject(i);val state=RemoteCentreState();val samples=row.getJSONArray("samples");var total=0.0
   for(j in 0 until samples.length()){
    val step=samples.getJSONObject(j);val p=step.getJSONObject("pose")
    val pose=listOf("orientation","gyro","accel").associateWith{key->p.getJSONArray(key).let{a->DoubleArray(a.length()){a.getDouble(it)}}}
    val correction=RemoteCentre.ease(state,pose,step.getDouble("t"),true)
    assertEquals(row.getString("name"),step.getDouble("correction"),correction,1e-7);assertTrue(correction==0.0||state.centred);total+=correction
   }
   assertEquals(row.getDouble("reference"),total,1e-7)
  }
 }
 @Test fun slowTurnsAndHeldAimNeverEase(){
  val state=RemoteCentreState()
  for(i in 0..300){val q=doubleArrayOf(kotlin.math.sqrt(.5),0.0,0.0,kotlin.math.sqrt(.5));val pose=mapOf("orientation" to q,"gyro" to doubleArrayOf(0.0,0.0,1.5*Math.PI/180),"accel" to DoubleArray(3));assertEquals(0.0,RemoteCentre.ease(state,pose,i*10.0,true),0.0)}
 }
}
