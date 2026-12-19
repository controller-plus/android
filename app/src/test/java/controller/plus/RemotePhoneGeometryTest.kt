package controller.plus

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import kotlin.math.*

class RemotePhoneGeometryTest {
  @Test fun labelsMatchActualBrowserSvgPositionsAndOpacity() {
    val cases=JSONObject(javaClass.getResource("/remote-v5-phone.json")!!.readText()).getJSONArray("cases")
    for(i in 0 until cases.length()) {
      val f=cases.getJSONObject(i);val w=f.getDouble("width");val h=f.getDouble("height")
      val q=f.getJSONArray("q").let {a->DoubleArray(4){a.getDouble(it)}}
      RemotePhoneGeometry.browserLabels(q,min((w-36)/2.7,(h-44)/2.9),w,h).forEachIndexed {axis,p->
        val expected=f.getJSONArray("labels").getJSONArray(axis)
        for(component in 0..2)assertEquals("Case $i axis $axis component $component",expected.getDouble(component),p[component],1e-6)
      }
    }
  }
  @Test fun noisySlowTurnsNeverTeleportAxisLabels() {
    var largest=0.0
    for((w,h)in listOf(284.0 to 232.0,306.0 to 114.0,216.0 to 128.0)) {
      val scale=min((w-36)/2.7,(h-44)/2.9)
      for(turn in 0..2) {
        var previous:List<DoubleArray>?=null
        for(frame in 0..3600) {
          // 60 Hz, 6 degrees/second, with deterministic +/-0.3 degree noise.
          val angle=Math.toRadians(frame*.1+.3*sin(frame*2.399963))
          val q=RemoteMotion.multiply(axis(turn,angle),axis((turn+1)%3,.37))
          val labels=RemotePhoneGeometry.browserLabels(q,scale,w,h)
          previous?.let {old->labels.forEachIndexed {i,p->
            val step=hypot(p[0]-old[i][0],p[1]-old[i][1]);largest=max(largest,step)
            assertTrue("Axis $i teleported $step units at frame $frame ($w x $h)",step<=3.0)
          }}
          previous=labels
        }
      }
    }
    assertTrue(largest>0.0)
  }
  @Test fun sharedAxesExtendOnePointThreeFiveUnitsFromThePhoneCentre() {
    assertEquals(1.35,RemotePhoneGeometry.AXIS_LENGTH,0.0)
  }
  private fun clamp(v:Double,lo:Double,hi:Double):Double {
    fun ease(d:Double)=if(d<=-2)0.0 else if(d>=2)d else (d+2)*(d+2)/8
    return lo+ease(v-lo)-ease(v-hi)
  }
  private fun axis(i:Int,a:Double)=DoubleArray(4).apply{this[i]=sin(a/2);this[3]=cos(a/2)}
  @Test fun commonCameraAndModelAreOrthographic() {
    assertArrayEquals(doubleArrayOf(.8660254,.25,.4330127),RemotePhoneGeometry.camera(doubleArrayOf(1.0,0.0,0.0)),1e-10)
    assertArrayEquals(doubleArrayOf(.5,-.4330127,-.75),RemotePhoneGeometry.camera(doubleArrayOf(0.0,1.0,0.0)),1e-10)
    assertArrayEquals(doubleArrayOf(0.0,-.8660254,.5),RemotePhoneGeometry.camera(doubleArrayOf(0.0,0.0,1.0)),1e-10)
    for(v in RemotePhoneGeometry.vertices) {
      assertEquals(.43,abs(v[0]),0.0);assertEquals(.86,abs(v[1]),0.0);assertEquals(.075,abs(v[2]),0.0)
    }
    // Moving along the viewing direction changes depth, never screen size or position.
    val a=RemotePhoneGeometry.camera(doubleArrayOf(.4,.2,.1))
    val b=RemotePhoneGeometry.camera(doubleArrayOf(.4+.4330127,.2-.75,.1+.5))
    assertEquals(a[0],b[0],1e-7);assertEquals(a[1],b[1],1e-7)
  }
  @Test fun fullRotationsKeepPhoneTipsAndLabelsInsideTheGlass() {
    for(x in 0..24)for(y in 0..12)for(z in 0..12) {
      val q=RemoteMotion.multiply(axis(2,z*PI/6),RemoteMotion.multiply(axis(0,x*PI/12),axis(1,y*PI/6)))
      val radius=24.0;val size=radius/1.5
      val labels=RemotePhoneGeometry.browserLabels(q,60.0,284.0,232.0)
      for(p in RemotePhoneGeometry.vertices.map{RemotePhoneGeometry.project(q,it)}) {
        assertTrue(hypot(p[0],p[1])*size<radius-7)
      }
      for(p in labels) {
        assertTrue(p[0] in 11.0..273.0);assertTrue(p[1] in 27.0..205.0)
      }
      for(v in RemotePhoneGeometry.directions) {
        val p=RemotePhoneGeometry.project(q,DoubleArray(3){v[it]*RemotePhoneGeometry.AXIS_LENGTH})
        assertTrue(hypot(p[0],p[1])*size<=radius)
      }
    }
  }
  @Test fun labelsFollowTheirOwnTipsAndFadeAtTheViewingAxis() {
    val fixtures=JSONObject(javaClass.getResource("/remote-v4-phone.json")!!.readText()).getJSONArray("cases")
    for(i in 0 until fixtures.length()) {
      val f=fixtures.getJSONObject(i);val w=f.getDouble("width");val h=f.getDouble("height")
      val q=f.getJSONArray("q").let {a->DoubleArray(4){a.getDouble(it)}}
      val labels=RemotePhoneGeometry.browserLabels(q,min((w-36)/2.7,(h-44)/2.9),w,h)
      labels.forEachIndexed {axis,p->
        val scale=min((w-36)/2.7,(h-44)/2.9)
        val tip=RemotePhoneGeometry.project(q,DoubleArray(3){if(it==axis)1.35 else 0.0})
        val dx=tip[0]*scale;val dy=tip[1]*scale;val length=hypot(dx,dy)
        if(length>=11) {
          assertEquals("Case $i axis $axis X",clamp(w/2+dx+11*dx/length,11.0,w-11),p[0],1e-6)
          assertEquals("Case $i axis $axis Y",clamp(22+1.35*scale+dy+11*dy/length,27.0,h-27),p[1],1e-6)
        }
        val fade=((length-8)/14).coerceIn(0.0,1.0)
        assertEquals(fade*fade*(3-2*fade),p[2],1e-10)
      }
    }
  }
  @Test fun opacityIsZeroAtEightAndFullAtTwentyTwoWithASmoothMiddle() {
    // The identity X projection has a known length in this fixed camera.
    val length=1.35*hypot(.8660254,.25)
    for((pixels,alpha)in listOf(4.0 to 0.0,8.0 to 0.0,15.0 to .5,22.0 to 1.0,40.0 to 1.0)) {
      val label=RemotePhoneGeometry.browserLabels(doubleArrayOf(0.0,0.0,0.0,1.0),pixels/length,284.0,232.0)[0]
      assertEquals(alpha,label[2],1e-10)
    }
  }
}
