package controller.plus

import android.app.Activity
import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.*
import okhttp3.*
import org.json.*
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class FeedbackPlayer(private val context:Context) {
 var result:(JSONObject)->Unit={}
 private val prefs=GameFeedbackPreferences(context.getSharedPreferences("feedback",Context.MODE_PRIVATE))
 private val warnings=GameFeedbackWarnings()
 private val rumbleGate=GameRumbleGate()
 /** Says in the player's language that the game's sound or rumble is off. */
 var notice:(String)->Unit={}
 fun view(view:JSONObject){warnings.view(view,vibration,sound)?.let(notice)}
 var sound:Boolean
  get()=prefs.sound
  set(value){stop();prefs.sound=value}
 var vibration:Boolean
  get()=prefs.vibration
  set(value){stop();prefs.vibration=value}
 private val builtin=JSONObject(context.assets.open("feedback/catalog.json").bufferedReader().use{it.readText()})
 private val queuedLoads=mutableSetOf<String>()
 private var pendingCatalog:Runnable?=null
 @Volatile private var disposed=false
 private var catalog=mapOf<String,JSONObject>();private var scope="";private var origin:URI?=null;private var pin:String?=null
 private val handler=Handler(Looper.getMainLooper());private val executor=Executors.newSingleThreadExecutor()
 private val vibrator=if(Build.VERSION.SDK_INT>=31)(context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
 private val folder=File(context.cacheDir,"controller-plus-feedback").apply{mkdirs()};private val pool=SoundPool.Builder().setMaxStreams(4).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
 private data class Sample(val id:Int,val bytes:Int,var at:Long=0,var until:Long=0)
 private val samples=linkedMapOf<String,Sample>();private val loaded=mutableSetOf<Int>();private val streams=mutableSetOf<Int>()
 init {
  pool.setOnLoadCompleteListener{_,sample,status->if(status==0)loaded.add(sample)}
  executor.execute{for(name in builtin.keys()){val spec=builtin.getJSONObject(name).getJSONObject("sound");try{val data=context.assets.open("feedback/"+spec.getString("file")).use{it.readBytes()};if(wav(data)&&hash(data)==spec.getString("sha256")){val target=File(folder,"builtin-"+spec.getString("sha256")+".wav");target.writeBytes(data);handler.post{loadSample("builtin:"+name,target,data.size)}}}catch(_:Exception){}}}
 }
 // SoundPool needs a file descriptor only while loading. Keep the generated samples in
 // the same pool as game feedback, without adding them to the downloaded catalog.
 private var practiceIds = IntArray(0)
 private val practiceStreams = IntArray(4)
 private var voice = 0
 internal fun preparePractice() {
   if (disposed || practiceIds.isNotEmpty()) return
   val count = Pocket.soundCount()
   practiceIds = IntArray(count)
   executor.execute {
     val data = java.nio.ByteBuffer.allocateDirect(KeyWaveform.RATE * 4).order(java.nio.ByteOrder.nativeOrder())
     for (id in 0 until count) {
       if (disposed) break
       val size = Pocket.sound(id, data, KeyWaveform.RATE)
       val samples = FloatArray(size)
       data.asFloatBuffer().get(samples)
       runCatching {
         val file = File.createTempFile("practice", ".wav", context.cacheDir)
         try {
           file.writeBytes(KeyWaveform.wav(samples))
           val sample = pool.load(file.path, 1)
           handler.post { if (!disposed) practiceIds[id] = sample }
         } finally { file.delete() }
       }
     }
   }
 }
 internal fun practiceSound(id: Int) {
   if (disposed || !sound) return
   val sample = practiceIds.getOrNull(id) ?: return
   if (sample in loaded) {
     practiceStreams[voice] = pool.play(sample, 1f, 1f, 1, 0, 1f)
     voice = (voice + 1) % practiceStreams.size
   }
 }
 private val impacts by lazy { arrayOf(VibrationEffect.createOneShot(14, 70),
   VibrationEffect.createOneShot(28, 155), VibrationEffect.createOneShot(52, 255)) }
 internal fun practiceBuzz(strength: Int) {
   if (!disposed && vibration && vibrator.hasVibrator()) impacts.getOrNull(strength - 1)?.let { vibrator.vibrate(it) }
 }
 private fun loadSample(key:String,file:File,bytes:Int){
  if(disposed||samples.containsKey(key))return
  var total=samples.values.sumOf{it.bytes};val now=SystemClock.elapsedRealtime()
  for(entry in samples.entries.sortedBy{it.value.at}){if(total+bytes<=8388608)break;if(!entry.key.startsWith("builtin:")&&entry.value.until<=now){pool.unload(entry.value.id);loaded.remove(entry.value.id);samples.remove(entry.key);total-=entry.value.bytes}}
  if(total+bytes<=8388608){val id=pool.load(file.path,1);samples[key]=Sample(id,bytes)}
 }
 @Volatile private var generation=0;@Volatile private var active=true;@Volatile private var call:Call?=null;private var tokens=20.0;private var last=SystemClock.elapsedRealtime();private var catalogAt=Long.MIN_VALUE/2
 private val base=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).cookieJar(CookieJar.NO_COOKIES).callTimeout(5,TimeUnit.SECONDS).build()
 fun connect(pairing:Pairing){if(Looper.myLooper()!=Looper.getMainLooper()){handler.post{connect(pairing)};return};if(disposed)return;warnings.reset();pendingCatalog?.let{handler.removeCallbacks(it)};pendingCatalog=null;cancelDownloads();stop();catalog=emptyMap();catalogAt=Long.MIN_VALUE/2;origin=URI(pairing.endpoint.replaceFirst("ws","http")).let{URI(it.scheme,null,it.host,it.port,"/",null,null)};pin=pairing.fingerprint;scope=pairing.room;active=true}
 fun setActive(value:Boolean){if(Looper.myLooper()!=Looper.getMainLooper()){handler.post{setActive(value)};return};if(disposed&&value)return;active=value;stop();if(value)catalog.values.forEach{queueLoad(it)}else cancelDownloads()}
 fun stop(channel:String="all"){if(Looper.myLooper()!=Looper.getMainLooper()){handler.post{stop(channel)};return};if(channel!="vibration"){streams.forEach{pool.stop(it)};streams.clear();practiceStreams.forEach{if(it!=0)pool.stop(it)};practiceStreams.fill(0)};if(channel!="sound"){rumbleGate.clear();vibrator.cancel()}}
 fun clearCache(){if(Looper.myLooper()!=Looper.getMainLooper()){handler.post{clearCache()};return};cancelDownloads();stop();for(key in samples.keys.filter{!it.startsWith("builtin:")}){samples.remove(key)?.let{pool.unload(it.id);loaded.remove(it.id)}};folder.listFiles()?.filter{!it.name.startsWith("builtin-")}?.forEach{it.delete()}}
 fun close(){if(Looper.myLooper()!=Looper.getMainLooper()){handler.post{close()};return};pendingCatalog?.let{handler.removeCallbacks(it)};disposed=true;cancelDownloads();setActive(false);executor.shutdownNow();handler.removeCallbacksAndMessages(null);pool.release()}
 private fun id(s:String)=s.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}"))
 private fun hash(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
 private fun pattern(a:JSONArray?):Boolean {if(a==null||a.length()>16)return false;for(i in 0 until a.length()){val e=a.optJSONObject(i)?:return false;val at=e.optDouble("atMs");val d=e.optDouble("durationMs");val intensity=e.optDouble("intensity");val sharp=e.optDouble("sharpness",.5);if(!at.isFinite()||!d.isFinite()||!intensity.isFinite()||!sharp.isFinite()||at<0||d<=0||at+d>2000||intensity !in 0.0..1.0||sharp !in 0.0..1.0)return false};return true}
 private fun url(s:JSONObject):URI? {
  return try {
   val o=origin?:return null
   val u=o.resolve(s.getString("url"))
   fun port(v:URI):Int = if(v.port>=0)v.port else if(v.scheme=="https")443 else 80
   if(u.scheme!=o.scheme||u.host!=o.host||port(u)!=port(o)||u.userInfo!=null||u.fragment!=null||s.optString("mime")!="audio/wav"||!s.optString("sha256").matches(Regex("[a-f0-9]{64}"))||s.optInt("maxBytes") !in 44..2097152)null else u
  } catch(_:Exception){null}
 }
 private fun file(e:JSONObject)=File(folder,hash(((origin?.toString()?:"")+(pin?:"system-trust")+scope+e.optString("id")+e.optJSONObject("sound")?.optString("sha256")).toByteArray())+".wav")
 fun register(a:JSONArray?){if(Looper.myLooper()!=Looper.getMainLooper()){handler.post{register(a)};return};val now=SystemClock.elapsedRealtime();if(a==null||a.length()>32)return;if(now-catalogAt<1000){pendingCatalog?.let{handler.removeCallbacks(it)};val task=Runnable{if(!disposed)register(a)};pendingCatalog=task;handler.postDelayed(task,1001-(now-catalogAt));return;};val next=mutableMapOf<String,JSONObject>();var total=0L;for(i in 0 until a.length()){val e=a.optJSONObject(i)?:return;val name=e.optString("id");if(!id(name)||next.containsKey(name)||builtin.has(name)||!builtin.has(e.optString("fallback")))return;if(e.has("pattern")&&!pattern(e.optJSONArray("pattern")))return;e.optJSONObject("sound")?.let{if(url(it)==null)return;total+=it.optInt("maxBytes")};next[name]=e};if(total>33554432)return;catalogAt=now;cancelDownloads();stop();catalog=next;next.values.forEach{queueLoad(it)}
 }
 private fun cancelDownloads(){generation++;call?.cancel();call=null;queuedLoads.clear()}
 private fun queueLoad(entry:JSONObject){if(disposed||!active||!entry.has("sound"))return;val key=file(entry).name;if(!queuedLoads.add(key))return;val current=generation;executor.execute{try{if(current==generation&&active)download(entry,current)}catch(_:Exception){}finally{handler.post{if(current==generation)queuedLoads.remove(key)}}}}
 private fun download(e:JSONObject,current:Int){if((context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).restrictBackgroundStatus==android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)return;val s=e.optJSONObject("sound")?:return;val u=url(s)?:return;val target=file(e);if(target.exists()){val data=target.readBytes();if(wav(data)&&hash(data)==s.getString("sha256")){handler.post{if(current==generation&&active)loadSample(target.name,target,data.size)};return}else target.delete()}
  try{val fingerprint=pin;val client=if(fingerprint==null)base else PinnedConnection.client(base,fingerprint);val request=client.newCall(Request.Builder().url(u.toString()).header("User-Agent","ControllerPlus-Audio/1").build());call=request;request.execute().use{response->if(response.code!=200||response.body?.contentType()?.let{it.type+"/"+it.subtype} !in listOf("audio/wav","audio/x-wav","audio/wave","audio/vnd.wave"))return;val body=response.body?:return;val input=body.byteStream();val bytes=java.io.ByteArrayOutputStream();val block=ByteArray(8192);val limit=s.getInt("maxBytes");while(true){val n=input.read(block);if(n<0)break;if(bytes.size()+n>limit||current!=generation)return;bytes.write(block,0,n)};val data=bytes.toByteArray();if(current!=generation||!active||hash(data)!=s.getString("sha256")||!wav(data))return;val temp=File(folder,target.name+".part");try{temp.writeBytes(data);if(current==generation&&active)temp.renameTo(target);handler.post{if(current==generation&&active)loadSample(target.name,target,data.size)}}finally{temp.delete()};evict()}}catch(_:Exception){}finally{call=null}
 }
 private fun evict(){val files=folder.listFiles()?.filter{it.extension=="wav"}?.sortedBy{it.lastModified()}?:return;var size=files.sumOf{it.length()};for(f in files){if(size<=33554432)break;size-=f.length();f.delete()}}
 private fun wav(a:ByteArray):Boolean {
  try {
   fun u16(p:Int):Int = (a[p].toInt() and 255) or ((a[p+1].toInt() and 255) shl 8)
   fun u32(p:Int):Long = u16(p).toLong() or (u16(p+2).toLong() shl 16)
   fun str(p:Int):String = String(a,p,4,Charsets.US_ASCII)
   if(a.size !in 44..2097152||str(0)!="RIFF"||str(8)!="WAVE"||u32(4)+8!=a.size.toLong())return false
   var p=12;var channels=0;var rate=0L;var block=0;var bytes=-1L;var formatted=false
   while(p+8<=a.size){
    val n=u32(p+4);val start=p+8
    if(start+n>a.size)return false
    if(str(p)=="fmt "){
     if(formatted||n<16||u16(start)!=1||u16(start+14)!=16)return false
     formatted=true;channels=u16(start+2);rate=u32(start+4);block=u16(start+12)
    }
    if(str(p)=="data"){if(bytes>=0||channels==0)return false;bytes=n}
    p=(start+n+n%2).toInt()
   }
   return channels in 1..2&&rate in 8000..48000&&block==channels*2&&bytes>=0&&bytes%maxOf(1,block)==0L&&bytes<=rate*block*5
  } catch(_:Exception){return false}
 }
 private fun haptic(events:JSONArray):Boolean {if(!vibration||!vibrator.hasVibrator())return false;var duration=0;for(i in 0 until events.length()){val e=events.getJSONObject(i);duration=maxOf(duration,(e.optDouble("atMs")+e.optDouble("durationMs")).toInt())};if(duration<=0)return false;val timings=mutableListOf<Long>();val amplitudes=mutableListOf<Int>();var at=0;while(at<duration){val end=minOf(duration,at+5);var intensity=0.0;for(i in 0 until events.length()){val e=events.getJSONObject(i);if(at>=e.optDouble("atMs")&&at<e.optDouble("atMs")+e.optDouble("durationMs"))intensity=maxOf(intensity,e.optDouble("intensity"))};val amp=if(intensity<=0)0 else if(vibrator.hasAmplitudeControl())(intensity*255).toInt().coerceAtLeast(1) else VibrationEffect.DEFAULT_AMPLITUDE;if(amplitudes.lastOrNull()==amp)timings[timings.lastIndex]+=end-at else {timings.add((end-at).toLong());amplitudes.add(amp)};at=end};vibrator.vibrate(VibrationEffect.createWaveform(timings.toLongArray(),amplitudes.toIntArray(),-1));return true}
 fun play(f:JSONObject){if(Looper.myLooper()!=Looper.getMainLooper()){
   val arrived=SystemClock.elapsedRealtime()
   handler.post {
     if(f.optString("mode")!="rumble" || f.optDouble("durationMs")<=0 ||
        maxOf(f.optDouble("low"),f.optDouble("high"))<=0 || SystemClock.elapsedRealtime()-arrived<=120) play(f)
     else if(id(f.optString("id"))) result(JSONObject().put("id",f.optString("id")).put("status","rate_limited"))
   };return
  };val mode=f.optString("mode");if(mode=="stop"){val channel=f.optString("channel","all");if(channel in listOf("all","sound","vibration"))stop(channel);return};if(!active||disposed)return;val now=SystemClock.elapsedRealtime();tokens=minOf(20.0,tokens+(now-last)*.01);last=now;fun report(value:String){val request=f.optString("id");if(id(request))result(JSONObject().put("id",request).put("status",value))}
  if(mode=="rumble"){
    val low=f.optDouble("low");val high=f.optDouble("high");val ms=f.optDouble("durationMs")
    if(!low.isFinite()||!high.isFinite()||!ms.isFinite()||low !in 0.0..1.0||high !in 0.0..1.0||ms !in 0.0..5000.0)return
    val power=maxOf(low,high)
    if(ms==0.0||power==0.0){stop("vibration");report("played");return}
    if(tokens<1||!rumbleGate.allow(now,ms,power)){report("rate_limited");return}
    tokens--
    warnings.cue(true,false,vibration,sound)?.let(notice)
    val played=haptic(JSONArray().put(JSONObject().put("atMs",0).put("durationMs",ms).put("intensity",power)))
    report(if(played)"played" else "unavailable")
    return
  }
  if(tokens<1){report("rate_limited");return};tokens--
  val name=f.optString("cue");val volume=f.optDouble("volume",1.0);if(mode!="cue"||!id(name)||!volume.isFinite()||volume !in 0.0..1.0)return;val custom=catalog[name];val fallback=builtin.optJSONObject(custom?.optString("fallback")?:name)?:builtin.getJSONObject("ui.tap");val selected=custom?:fallback;val pattern=f.optJSONArray("pattern")?:selected.optJSONArray("pattern")?:fallback.getJSONArray("pattern");if(!pattern(pattern))return;var played=haptic(pattern);var usedFallback=custom==null&&!builtin.has(name)
  warnings.cue((0 until pattern.length()).any{pattern.getJSONObject(it).optDouble("intensity")>0},volume>0,vibration,sound)?.let(notice)
  if(sound){
   val customSample=custom?.optJSONObject("sound")?.let{samples[file(custom).name]}?.takeIf{loaded.contains(it.id)}
   val fallbackName=custom?.optString("fallback")?:if(builtin.has(name))name else "ui.tap"
   val sample=customSample?:samples["builtin:"+fallbackName]?.takeIf{loaded.contains(it.id)}
   if(custom?.has("sound")==true){usedFallback=customSample==null;if(customSample==null)queueLoad(custom)}
   if(sample!=null){val stream=pool.play(sample.id,volume.toFloat(),volume.toFloat(),1,0,1f);if(stream!=0){played=true;streams.add(stream);sample.at=now;sample.until=now+5000;handler.postDelayed({streams.remove(stream)},5000)}}
  };report(if(usedFallback)"fallback"else if(played)"played"else"unavailable")
 }
}
