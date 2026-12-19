package controller.plus

import android.os.SystemClock
import android.view.View
import org.json.JSONObject
import kotlin.math.*

internal interface TrackpadRuntime {
  fun now(): Long
  fun later(task: Runnable, delay: Long)
  fun frame(task: Runnable)
  fun remove(task: Runnable)
}

// A ready transport must still deliver cleanup while its surface is covered.
internal fun isSurfaceRelease(payload:Any?):Boolean = (payload as? JSONObject)?.let {
  it.opt("down") == false || it.opt("cancelled") == true && it.opt("fingers") == 0
} ?: false

/** Same state machine, logical-point distances and millisecond boundaries as iOS/the SDK.
 * The shared trackpad-vectors.json exercises production code with a deterministic runtime. */
internal class SurfaceTrackpad(host: View?, private val scale: () -> Float, private val emit: (String,JSONObject)->Unit,
  private val press:()->Unit, private val changed:()->Unit, private val runtime: TrackpadRuntime = object: TrackpadRuntime {
    override fun now()=SystemClock.uptimeMillis()
    override fun later(task:Runnable,delay:Long){host!!.postDelayed(task,delay)}
    override fun frame(task:Runnable){host!!.postOnAnimation(task)}
    override fun remove(task:Runnable){host!!.removeCallbacks(task)}
  }) {
  private data class Finger(val start:P,var at:P)
  private val fingers=mutableMapOf<Int,Finger>()
  val touches get()=fingers.values.map{it.at}
  var dragging=false;private set
  private var dx=0.0;private var dy=0.0;private var sx=0.0;private var sy=0.0
  private var node:JSONObject?=null
  private var queued=false
  private var began=0L;private var lastTap:Long?=null;private var contactsUsed=0
  private var moved=false;private var didDrag=false;private var candidate=false
  private val hold=Runnable { recognizeHold() }
  private val frame=Runnable { flush() }
  private fun stopHold()=runtime.remove(hold)
  private fun stopFrame(){runtime.remove(frame);queued=false}
  private fun touch(cancelled:Boolean=false) {
    val name=node?.optString("touchEvent")?.takeIf{it.isNotEmpty()}?:return
    val payload=JSONObject().put("fingers",min(5,fingers.size))
    if(cancelled)payload.put("cancelled",true)
    emit(name,payload)
  }
  private fun button(down:Boolean){node?.let{emit(it.optString("clickEvent"),JSONObject().put("button",0).put("down",down))}}
  private fun release(){if(dragging){dragging=false;button(false)}}
  private fun drag(){if(!dragging){candidate=false;didDrag=true;dragging=true;press();button(true)}}
  fun down(id:Int,n:JSONObject,p:P) {
    if(fingers.containsKey(id))return
    flush(true);stopHold()
    val now=runtime.now()
    if(fingers.isEmpty()){
      node=n;began=now;contactsUsed=0;moved=false;didDrag=false
      candidate=lastTap?.let{now-it<300}?:false;lastTap=null
    }
    fingers[id]=Finger(p,p);contactsUsed++
    if(fingers.size>1){candidate=false;release()}
    // Each contact's at-position is its own baseline across count changes.
    if(fingers.size==1){sx=0.0;sy=0.0;runtime.later(hold,450)}else{dx=0.0;dy=0.0}
    touch();changed()
  }
  private fun recognizeHold() {
    stopHold()
    if(fingers.size==1&&contactsUsed==1&&!moved&&runtime.now()-began>=450){drag();flush(true);changed()}
  }
  fun move(id:Int,p:P) {
    val f=fingers[id]?:return
    val factor=scale().toDouble()
    val x=(p.x.toDouble()-f.at.x)*factor*1.7;val y=(p.y.toDouble()-f.at.y)*factor*1.7;f.at=p
    if(hypot(p.x.toDouble()-f.start.x,p.y.toDouble()-f.start.y)*factor>=6){
      moved=true;stopHold()
      if(candidate&&fingers.size==1&&contactsUsed==1)drag()
    }
    if(fingers.size>=2){sx+=x/fingers.size/3;sy+=y/fingers.size/3}else{dx+=x;dy+=y}
    if(!queued){queued=true;runtime.frame(frame)};changed()
  }
  private fun flush(force:Boolean=false) {
    stopFrame();val n=node?:return
    if(candidate&&!force)return
    // Subtract each bounded packet. Fractions and excess totals never disappear.
    while(dx!=0.0||dy!=0.0){
      val x=dx.coerceIn(-200.0,200.0);val y=dy.coerceIn(-200.0,200.0);dx-=x;dy-=y
      emit(n.optString("event"),JSONObject().put("dx",x).put("dy",y))
    }
    while(sx!=0.0||sy!=0.0){
      val x=sx.coerceIn(-50.0,50.0);val y=sy.coerceIn(-50.0,50.0);sx-=x;sy-=y
      emit(n.optString("scrollEvent"),JSONObject().put("dx",x).put("dy",y))
    }
  }
  fun up(id:Int,cancelled:Boolean) {
    if(!fingers.containsKey(id))return
    if(cancelled){cancel();return}
    flush(true);stopHold();fingers.remove(id)
    if(fingers.size==1){sx=0.0;sy=0.0}else{dx=0.0;dy=0.0}
    touch()
    if(fingers.isEmpty()){
      val now=runtime.now();val elapsed=now-began
      if(dragging)release()
      else if(!didDrag&&!moved&&(contactsUsed==1&&elapsed<260||contactsUsed==2&&elapsed<320)){
        val b=if(contactsUsed==2)2 else 0;press()
        node?.let{emit(it.optString("clickEvent"),JSONObject().put("button",b).put("down",true));emit(it.optString("clickEvent"),JSONObject().put("button",b).put("down",false))}
        if(b==0)lastTap=now
      }
      node=null;candidate=false
    }
    changed()
  }
  fun cancel() {
    stopHold();stopFrame();val active=fingers.isNotEmpty()||dragging;val wasDragging=dragging;val old=node
    fingers.clear();dragging=false;node=null;lastTap=null;candidate=false
    dx=0.0;dy=0.0;sx=0.0;sy=0.0
    SurfaceSteps.run(listOf(
      {if(active)old?.optString("touchEvent")?.takeIf{it.isNotEmpty()}?.let{emit(it,JSONObject().put("fingers",0).put("cancelled",true))};Unit},
      {if(wasDragging)old?.let{emit(it.optString("clickEvent"),JSONObject().put("button",0).put("down",false))};Unit},
      {changed()}
    ))
  }
}
