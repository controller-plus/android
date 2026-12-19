package controller.plus

import org.json.JSONObject
import java.util.ArrayDeque

/** Preserve a legacy computer's key/text/deck bursts within its action limit. */
class DesktopEventQueue {
  var interval=70.0
  private var next=0.0
  private val frames=ArrayDeque<JSONObject>()
  val pending get()=frames.isNotEmpty()
  fun reset(){frames.clear();next=0.0}
  fun delay(now:Double)=maxOf(1L,(next-now).toLong())
  fun offer(frame:JSONObject,now:Double,send:(JSONObject)->Unit):Boolean {
    if(frames.isEmpty()&&now>=next){send(frame);next=now+interval;return true}
    if(frames.size>=64)return false
    frames.addLast(JSONObject(frame.toString()));return true
  }
  fun flush(now:Double,send:(JSONObject)->Unit){if(frames.isNotEmpty()&&now>=next){send(frames.removeFirst());next=now+interval}}
}
