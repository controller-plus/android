package controller.plus

import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Actual session/encoder; every transport and secret store is local to this test. */
class CompatibilityReplayTest {
  private fun call(s:ControllerSession,name:String,vararg args:Any?) = s.javaClass.declaredMethods.first { it.name==name&&it.parameterCount==args.size }.apply {isAccessible=true}.invoke(s,*args)
  private fun set(s:ControllerSession,key:String,value:Any?) = s.javaClass.getDeclaredField(key).apply {isAccessible=true}.set(s,value)
  private fun ready(s:ControllerSession)=s.javaClass.getDeclaredField("ready").apply {isAccessible=true}.getBoolean(s)
  private class Socket(val frames:JSONArray):WebSocket {
    override fun request()=Request.Builder().url("http://127.0.0.1:49581").build()
    override fun queueSize()=0L
    override fun send(text:String)=true.also {frames.put(JSONObject().put("direction","client").put("json",JSONObject(text)))}
    override fun send(bytes:ByteString)=true.also {frames.put(JSONObject().put("direction","client").put("hex",bytes.hex()))}
    override fun close(code:Int,reason:String?)=true
    override fun cancel(){}
  }
  private fun fixture(frames:JSONArray):ControllerSession {
    val context=SessionTestContext();val s=ControllerSession(context,context.computers())
    val seats=object:SeatStore(context){val values=mutableMapOf<String,String>();override fun read(id:String)=values[id];override fun write(id:String,value:String?){if(value==null)values.remove(id)else values[id]=value}}
    set(s,"store",seats);set(s,"pairing",Pairing("ws://127.0.0.1:49581/ws","MATURE","t".repeat(24),"http://127.0.0.1:49581"))
    set(s,"socket",Socket(frames));set(s,"closed",false);set(s,"network","wifi")
    return s
  }
  private fun host(s:ControllerSession,frames:JSONArray,value:JSONObject){frames.put(JSONObject().put("direction","host").put("json",value));call(s,"receive",value.toString())}
  @Test fun replayRecordedDesktopConversations(){
    val names=javaClass.classLoader!!.getResourceAsStream("compatibility-hosts/hosts.list")?.bufferedReader()?.readLines().orEmpty()
    assertTrue("Desktop recordings must be bundled",names.isNotEmpty())
    for(name in names){
      val capture=JSONObject(javaClass.classLoader!!.getResourceAsStream("compatibility-hosts/"+name)!!.bufferedReader().readText())
      val frames=JSONArray();val s=fixture(frames);val views=mutableListOf<String>();s.onFrame={type,_->views.add(type)}
      try{
        val list=capture.getJSONArray("frames")
        for(i in 0 until list.length()){val frame=list.getJSONObject(i);if(frame.optString("direction")=="host")frame.optJSONObject("json")?.let {call(s,"receive",it.toString())}}
        assertTrue(name,views.contains("view"));assertTrue(name,views.contains("update-required"));assertFalse(name,ready(s));assertEquals(name,"V1",s.currentStatus?.code)
      }finally{s.close()}
    }
  }
}
