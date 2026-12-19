package controller.plus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*

class TrackpadGestureTest {
  private class Runtime:TrackpadRuntime {
    var time=0L
    val timers=mutableMapOf<Runnable,Long>();val frames=mutableSetOf<Runnable>()
    override fun now()=time
    override fun later(task:Runnable,delay:Long){timers[task]=time+delay}
    override fun frame(task:Runnable){frames.add(task)}
    override fun remove(task:Runnable){timers.remove(task);frames.remove(task)}
    fun tick(){timers.toMap().filterValues{it<=time}.keys.forEach{timers.remove(it);it.run()}}
    fun flush(){val pending=frames.toList();frames.clear();pending.forEach{it.run()}}
  }
  @Test fun touchEventIsOptionalAndTyped() {
    fun clean(value:Any?=null):JSONObject {
      val root=JSONObject().put("type","trackpad")
      if(value!=null)root.put("touchEvent",value)
      return GameSurfaceModel.normalizeSurface(JSONObject().put("v",1).put("id","pad").put("root",root))!!.getJSONObject("root")
    }
    assertFalse(clean().has("touchEvent"))
    for(value in listOf("",JSONObject.NULL,42,false,JSONObject()))assertFalse(clean(value).has("touchEvent"))
    assertEquals("trackpad-touch",clean("trackpad-touch").getString("touchEvent"))
    assertEquals("x".repeat(32),clean("x".repeat(40)).getString("touchEvent"))
  }
  @Test fun recordedTrackpadSequences() {
    val data=JSONObject(javaClass.getResource("/trackpad-vectors.json")!!.readText()).getJSONArray("cases")
    val failures=mutableListOf<String>()
    for(i in 0 until data.length()) {
      val case=data.getJSONObject(i);val runtime=Runtime();val events=JSONArray()
      val node=JSONObject().put("event","pointer").put("clickEvent","click").put("scrollEvent","scroll")
      if(!case.optBoolean("legacy"))node.put("touchEvent","touch")
      val pad=SurfaceTrackpad(null,{1f},{e,p->events.put(JSONArray().put(runtime.time).put(e).put(p))},{},{},runtime)
      val steps=case.getJSONArray("steps")
      for(j in 0 until steps.length()) {val s=steps.getJSONArray(j);runtime.time=s.getLong(0)
        when(s.getString(1)) {
          "down"->pad.down(s.getInt(2),node,P(s.getDouble(3).toFloat(),s.getDouble(4).toFloat()))
          "move"->pad.move(s.getInt(2),P(s.getDouble(3).toFloat(),s.getDouble(4).toFloat()))
          "up"->pad.up(s.getInt(2),false)
          "tick"->runtime.tick()
          "flush"->runtime.flush()
          else->pad.cancel()
        }
      }
      try {compare(events,case.getJSONArray("events"),case.getString("id"))}catch(e:AssertionError){failures.add(case.getString("id")+": "+e.message)}
      pad.cancel()
    }
    assertTrue(failures.joinToString("\n"),failures.isEmpty())
  }
  private fun compare(a:JSONArray,b:JSONArray,id:String) {
    assertEquals("$id $a",b.length(),a.length())
    for(i in 0 until b.length()) {
      val x=a.getJSONArray(i);val y=b.getJSONArray(i)
      assertEquals(id,y.getLong(0),x.getLong(0));assertEquals(id,y.getString(1),x.getString(1))
      val p=x.getJSONObject(2);val q=y.getJSONObject(2);assertEquals(id,q.keys().asSequence().toSet(),p.keys().asSequence().toSet())
      for(k in q.keys().asSequence().toSet())if(q.get(k) is Number)assertEquals("$id $k",q.getDouble(k),p.getDouble(k),0.0001)else assertEquals(id,q.get(k),p.get(k))
    }
  }
}
