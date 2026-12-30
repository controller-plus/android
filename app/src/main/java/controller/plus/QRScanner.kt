package controller.plus

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.*
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.*
import android.view.*
import android.widget.*
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import kotlin.math.*

/** [onProblem] gets the status to show, and null once the camera works again; [onNote] a line for the report.
 *  [onDesktop] opens the way to a computer over the camera, which stops reading until its `back` is called. */
class QRScanner(private val activity:Activity,private val onProblem:(String?)->Unit={},private val onNote:(String)->Unit={},private val onReport:()->Unit={},private val onDesktop:((back:()->Unit)->Unit)?=null,private val onShare:(()->Unit)?=null,private val onCode:((String)->Unit)?=null,private val onScan:(String)->Unit):Dialog(activity,android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen),TextureView.SurfaceTextureListener {
 private val thread=HandlerThread("tap-qr").apply{start()};private val worker=Handler(thread.looper);private val main=Handler(Looper.getMainLooper())
 // The camera belongs to the worker thread: opened, configured and closed there.
 private var camera:CameraDevice?=null;@Volatile private var capture:CameraCaptureSession?=null;private var reader:ImageReader?=null;@Volatile private var found=false;private var lastScan=0L
 /** The app is in front and wants the camera ([wake], [sleep]); Android has not answered yet; the scanner is gone. */
 @Volatile private var wanted=false;private var opening=false;private var ended=false
 /** Since when Android has refused the camera (0 while it works), and whether S4 says so already: [refused]. */
 private var refusedAt=0L;private var told=false
 private val again=Runnable{if(wanted)wake()}
 /** ENTER CODE or the way to a computer is open over the scanner: the camera stops reading until it comes back. */
 @Volatile private var paused=false;@Volatile private var repeating:CaptureRequest?=null
 private val preview=TextureView(activity)
 /**
  * The context the scanner's own views (its console, keys and screen) are made with. On a phone it is
  * the activity. On a bigger screen its density is [ScannerGeometry.scale] times the screen's, so the
  * views lay out the phone's scanner and draw it that many times larger, as sharp as at any size: on
  * a tablet its words and keys had stayed phone-sized in a screen-filling console (19 Dec 2026).
  */
 private val look:Context=run {
   val m=activity.resources.displayMetrics
   val (w,h)=if(Build.VERSION.SDK_INT>=30)activity.windowManager.currentWindowMetrics.bounds.let{it.width() to it.height()} else m.widthPixels to m.heightPixels
   val k=ScannerGeometry.scale(w/m.density,h/m.density)
   if(k<=1f)activity else ContextThemeWrapper(activity,R.style.AppTheme).apply {
     applyOverrideConfiguration(android.content.res.Configuration().apply{densityDpi=(m.densityDpi*k).roundToInt()})
   }
 }
 private val message=ControllerLCD(look).apply {
   title=tr("Scan QR")
   text=instructions()
 }
 /** Somebody without a code is told where it is, everybody else what to do with it. */
 private fun instructions()=if(Newcomer.here)L10n.upper(Newcomer.scan()) else tr("POINT THE CAMERA AT THE CODE ON YOUR COMPUTER OR GAME")
 override fun onCreate(state:Bundle?){
   super.onCreate(state)
   preview.surfaceTextureListener=this
   val screen=ScannerConsole(look,preview,message,{dismiss()},{dismiss();onReport()},onDesktop?.let{open->{pause();open(::unpause)}},onShare,onCode?.let{{enterCode()}})
   console=screen
   setContentView(screen)
   window?.apply {
     setBackgroundDrawableResource(android.R.color.black);setWindowAnimations(0);setLayout(-1,-1)
     decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
   }
   displays.registerDisplayListener(turned,main)
   setOnDismissListener{codePanel?.takeIf{it.isShowing}?.dismiss();displays.unregisterDisplayListener(turned);wanted=false;main.removeCallbacks(again);worker.post{release();ended=true;leave()}}
 }
 private var console:ScannerConsole?=null
 /**
  * The camera works only while the app is in front. Android takes it away in the background, so it is
  * given back on leaving ([sleep]) and opened again on return: from the website, from another app that
  * used it, or from Settings with the camera allowed.
  */
 fun wake(){wanted=true;val surface=preview.surfaceTexture?:return;worker.post{if(wanted&&!found&&camera==null&&!opening)open(surface)}}
 fun sleep(){wanted=false;main.removeCallbacks(again);worker.post{release();refusedAt=0L;told=false}}
 private fun release(){capture=null;repeating=null;camera?.close();camera=null;reader?.close();reader=null}
 /** The thread stays until a camera that is still opening has answered: only then can it be closed. */
 private fun leave(){if(ended&&!opening)thread.quitSafely()}
 // The camera turns its picture upright for the device's natural orientation (portrait on phones,
 // landscape on most tablets); the app turns it back by the screen's rotation, as Google's Camera2
 // sample and CameraX do (ScannerCamera.plan). 1.13.2 never turned it, so in landscape the picture
 // lay on its side (seen on a tablet, 12 Nov 2026). An emulator keeps its phone upright while the
 // app is in landscape, so there a correct preview looks sideways until the emulator is turned too.
 private var sensorOrientation=90;private var bufferW=1280;private var bufferH=720
 private val displays=activity.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
 private val turned=object:android.hardware.display.DisplayManager.DisplayListener{
   override fun onDisplayAdded(id:Int){};override fun onDisplayRemoved(id:Int){}
   override fun onDisplayChanged(id:Int){fit()}
 }
 private fun displayDegrees():Int{
   val rotation=(if(Build.VERSION.SDK_INT>=30)activity.display else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay)?.rotation?:Surface.ROTATION_0
   return when(rotation){Surface.ROTATION_90->90;Surface.ROTATION_180->180;Surface.ROTATION_270->270;else->0}
 }
 private fun fit(){
   val w=preview.width.toFloat();val h=preview.height.toFloat();if(w<=0f||h<=0f)return
   val plan=ScannerCamera.plan(w,h,bufferW,bufferH,sensorOrientation,displayDegrees())
   preview.setTransform(Matrix().apply{setScale(plan.sx,plan.sy,w/2,h/2);postRotate(plan.degrees,w/2,h/2);postScale(plan.scale,plan.scale,w/2,h/2)})
 }
 /**
  * ENTER CODE opens the code's LCD over the scanner. BACK comes back here and the camera reads
  * again; a found link closes both and goes where a scanned code's link goes ([onCode]).
  */
 private fun enterCode(){
   val joined=onCode?:return
   if(found)return
   pause()
   codePanel=JoinCodePanel(activity,::unpause){link->found=true;dismiss();joined(link)}.apply{show()}
 }
 /** Another page is over the camera: nothing is read until it closes. */
 private fun pause(){paused=true;runCatching{capture?.stopRepeating()}}
 private fun unpause(){paused=false;resume()}
 /** ENTER CODE over this scanner: it closes with the scanner (a link from the phone's camera closes both). */
 private var codePanel:JoinCodePanel?=null
 /** ENTER CODE is open over the camera. */
 val typing get()=codePanel?.isShowing==true
 private fun resume(){val session=capture?:return;val request=repeating?:return;runCatching{session.setRepeatingRequest(request,null,worker)}}
 private fun failed(code:String){if(wanted)main.post{
   // A newcomer's S2 already says where the right code is.
   if(code=="S1"||code=="S4"||Newcomer.here)message.text=StatusCatalog.of(code).shownLine
   else message.text=instructions()+"\n"+StatusCatalog.of(code).shownLine
   console?.cameraOff(code=="S1");onProblem(code)}}
 private fun working(){
   if(refusedAt!=0L){onNote("The camera opened after ${SystemClock.elapsedRealtime()-refusedAt} ms.");refusedAt=0L;told=false}
   main.post{message.text=instructions();console?.cameraOff(false);onProblem(null)}
 }
 /**
  * Android did not give the camera, or took it back. Right after it was allowed in Settings, or while
  * another app is still closing it, that lasts a moment, so the scanner asks again ([ScannerCamera.retry],
  * as Google's CameraX does). S4 shows only when it goes on; the scanner still asks then, so closing
  * the other app is enough.
  */
 private fun refused(why:String){
   if(!wanted)return
   val now=SystemClock.elapsedRealtime()
   if(refusedAt==0L){refusedAt=now;onNote("The camera did not open: $why. Controller+ tries again.")}
   val plan=ScannerCamera.retry(now-refusedAt,activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
   if(plan.tell&&!told){told=true;failed("S4")}
   main.removeCallbacks(again);plan.wait?.let{main.postDelayed(again,it)}
 }
 @SuppressLint("MissingPermission") private fun open(surface:SurfaceTexture){
   if(activity.checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){failed("S1");return}
   val manager=activity.getSystemService(Context.CAMERA_SERVICE) as CameraManager
   try{
     val id=manager.cameraIdList.firstOrNull{manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING)==CameraCharacteristics.LENS_FACING_BACK}?:manager.cameraIdList.first()
     val traits=manager.getCameraCharacteristics(id)
     sensorOrientation=traits.get(CameraCharacteristics.SENSOR_ORIENTATION)?:90
     // Continuous focus only where the camera has it: asking a fixed-focus camera for it can fail the request.
     val focus=traits.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)==true
     val map=traits.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);val screen=activity.resources.displayMetrics
     val tries=ScannerCamera.attempts(map?.getOutputSizes(ImageFormat.YUV_420_888)?.map{it.width to it.height}.orEmpty(),
       map?.getOutputSizes(SurfaceTexture::class.java)?.map{it.width to it.height}.orEmpty(),
       max(screen.widthPixels,screen.heightPixels),min(screen.widthPixels,screen.heightPixels))
     opening=true
     manager.openCamera(id,object:CameraDevice.StateCallback(){
       override fun onOpened(device:CameraDevice){opening=false;if(wanted){camera=device;configure(device,surface,tries,0,focus)}else{device.close();leave()}}
       override fun onDisconnected(device:CameraDevice)=lost(device,"taken by another app")
       override fun onError(device:CameraDevice,error:Int)=lost(device,ScannerCamera.refusal(error))
     },worker)
   }catch(e:Exception){opening=false;refused(if(e is CameraAccessException)"access error ${e.reason}" else e.javaClass.simpleName)}
 }
 private fun lost(device:CameraDevice,why:String){opening=false;if(camera===device)release() else device.close();refused(why);leave()}
 /** Starts the preview and the code reader at one size; when the camera refuses it, the next smaller one. */
 private fun configure(device:CameraDevice,surface:SurfaceTexture,tries:List<Pair<Pair<Int,Int>,Pair<Int,Int>>>,step:Int,focus:Boolean){
   if(camera!==device)return
   if(step>=tries.size){release();refused("no picture size worked");return}
   val (scan,view)=tries[step]
   bufferW=view.first;bufferH=view.second;main.post{fit()}
   reader?.close()
   surface.setDefaultBufferSize(view.first,view.second)
   val display=Surface(surface);val input=ImageReader.newInstance(scan.first,scan.second,ImageFormat.YUV_420_888,2);reader=input
   input.setOnImageAvailableListener({read(it)},worker)
   val next={display.release();configure(device,surface,tries,step+1,focus)}
   try{device.createCaptureSession(listOf(display,input.surface),object:CameraCaptureSession.StateCallback(){
     override fun onConfigured(session:CameraCaptureSession){if(camera!==device)return;capture=session
       try{val request=device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply{addTarget(display);addTarget(input.surface);if(focus)set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)}.build()
         repeating=request;if(!paused)session.setRepeatingRequest(request,null,worker);working()}catch(e:Exception){release();refused(e.javaClass.simpleName)}}
     override fun onConfigureFailed(session:CameraCaptureSession){next()}
   },worker)}catch(_:Exception){next()}
 }
 private fun read(r:ImageReader){
   val image=r.acquireLatestImage()?:return
   try{
     if(found||paused||SystemClock.elapsedRealtime()-lastScan<180)return
     lastScan=SystemClock.elapsedRealtime()
     val plane=image.planes[0]
     val text=ScannerCamera.decode(ScannerCamera.luminance(plane.buffer,image.width,image.height,plane.rowStride,plane.pixelStride),image.width,image.height)?:return
     try{Pairing.parse(text)}catch(_:Exception){failed("S2");return}
     found=true
     main.post{val uri=android.net.Uri.parse(text);val fields=android.net.Uri.parse("https://local/?"+(uri.fragment?:""));val name=fields.getQueryParameter("name")?:fields.getQueryParameter("title")?:JoinLink.computerHost(text)?:uri.host
      // The computer's or game's own name by the name rule (L10n.nameIsTheLanguages).
      message.show(listOf(name?.take(64)?.let(L10n::namePart)?:L10n.Part(tr("CODE FOUND"),true)));main.postDelayed({if(isShowing){dismiss();onScan(text)}},700)}
   }catch(_:Exception){}finally{image.close()}
 }
 override fun onSurfaceTextureAvailable(surface:SurfaceTexture,width:Int,height:Int){wake()}
 override fun onSurfaceTextureSizeChanged(surface:SurfaceTexture,width:Int,height:Int){fit()}
 override fun onSurfaceTextureDestroyed(surface:SurfaceTexture):Boolean{worker.post{release()};return true}
 override fun onSurfaceTextureUpdated(surface:SurfaceTexture){}
}

/** The camera is a recessed part of the controller; instructions and failures stay on glass. */
internal class ScannerConsole(context:Context,preview:View,private val lcd:ControllerLCD,onClose:()->Unit,private val onReport:()->Unit={},onDesktop:(()->Unit)?=null,onShare:(()->Unit)?=null,onCode:(()->Unit)?=null):FrameLayout(context) {
 private val d=resources.displayMetrics.density
 private val camera=FrameLayout(context).apply {
   setBackgroundColor(Color.BLACK);clipToOutline=true
   outlineProvider=object:ViewOutlineProvider(){override fun getOutline(v:View,o:Outline){o.setRoundRect(0,0,v.width,v.height,10*d)}}
   addView(preview,LayoutParams(-1,-1))
 }
 private val close=ControllerKey(context,tr("BACK")).apply {setOnClickListener{onClose()}}
 private val report=ControllerKey(context,tr("REPORT A PROBLEM")).apply{setOnClickListener{onReport()}}
 /** While the camera is off for the app, REPORT A PROBLEM's key opens its settings instead. */
 internal fun cameraOff(off:Boolean){
   report.text=if(off)L10n.upper(tr("Open Settings")) else tr("REPORT A PROBLEM")
   report.setOnClickListener{if(off)context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+context.packageName)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) else onReport()}
 }
 /** Typing the code the computer shows under its QR, for a phone whose camera cannot read it (12 Nov 2026: in the paste key's old place). */
 internal val code=onCode?.let{open->ControllerKey(context,tr("ENTER CODE")).apply{contentDescription=tr("Enter code");tag="scanner-enter-code";setOnClickListener{open()}}}
 /** Until a computer is saved: WEBSITE / APP and SHARE, under a line printed on the plastic. */
 internal val desktop=onDesktop?.let { open -> ControllerKey(context,tr("WEBSITE / APP"),Colors.hex(DesktopLink.TEAL)).apply{contentDescription=tr("Website and app");tag="scanner-website-app";setTextColor(Color.WHITE);fitsFace=true;setOnClickListener{open()}} }
 internal val share=onShare?.let { send -> ControllerKey(context,tr("SHARE")).apply{contentDescription=tr("Share the app link");tag="scanner-share-link";fitsFace=true;setOnClickListener{send()}} }
 private var line=RectF()
 /** The printed line's words and size, for its text and strip ([ScannerGeometry.printedLine]). */
 private var printed:Pair<String,Pair<List<String>,Float>>?=null
 private val up=ControllerKey(context,"▲").apply {contentDescription=tr("Scroll instructions up");setOnClickListener{lcd.move(-1)}}
 private val down=ControllerKey(context,"▼").apply {contentDescription=tr("Scroll instructions down");setOnClickListener{lcd.move(1)}}
 private var body=RectF()
 private var well=RectF()
 init {setBackgroundColor(Color.BLACK);setWillNotDraw(false);addView(camera);addView(lcd);addView(close);code?.let{addView(it)};addView(report);desktop?.let{addView(it)};share?.let{addView(it)}}
 override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
   val safe=if(Build.VERSION.SDK_INT>=30)rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())else null
   val g=ScannerGeometry.of(width/d,height/d,(safe?.left?:0)/d,(safe?.top?:0)/d,(safe?.right?:0)/d,(safe?.bottom?:0)/d,desktop!=null)
   body=g.body.rectF();well=g.well.rectF();line=g.line?.rectF()?:RectF()
   desktop?.let{key->g.desktop?.let{put(key,it.left,it.top,it.width(),it.height())}}
   share?.let{key->g.share?.let{put(key,it.left,it.top,it.width(),it.height())}}
   put(lcd,g.lcd.left,g.lcd.top,g.lcd.width(),g.lcd.height())
   val enter=code
   if(enter!=null){put(enter,g.code.left,g.code.top,g.code.width(),g.code.height());put(report,g.report.left,g.report.top,g.report.width(),g.report.height())}
   else {
     // A scanner without ENTER CODE: REPORT A PROBLEM takes its slot, and the whole row when the two
     // would stand side by side, so no gap is left.
     val row=g.code.top==g.report.top
     put(report,g.code.left,g.code.top,if(row)g.report.right-g.code.left else g.code.width(),g.code.height())
   }
   put(close,g.close.left,g.close.top,g.close.width(),g.close.height())
   put(camera,well.left+8,well.top+8,well.width()-16,well.height()-16)
 }
 private fun put(v:View,x:Float,y:Float,w:Float,h:Float){val a=(x*d).roundToInt();val b=(y*d).roundToInt();val ww=max(1,(w*d).roundToInt());val hh=max(1,(h*d).roundToInt());v.measure(MeasureSpec.makeMeasureSpec(ww,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(hh,MeasureSpec.EXACTLY));v.layout(a,b,a+ww,b+hh)}
 override fun dispatchDraw(c:Canvas) {
   super.dispatchDraw(c)
   val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Colors.hex("#a9b88d");strokeWidth=3*d;style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND }
   val inset=18*d;val length=22*d
   for((x,sx) in listOf(well.left*d+inset to 1f,well.right*d-inset to -1f))for((y,sy) in listOf(well.top*d+inset to 1f,well.bottom*d-inset to -1f)) {
     c.drawLine(x,y,x+length*sx,y,p);c.drawLine(x,y,x,y+length*sy,p)
   }
 }
 override fun onDraw(c:Canvas) {
   val p=Pen(Matrix().apply{setScale(d,d)},d)
   Kit.body(c,p,Kit.rect(body,36f),PadTheme.classic)
   Kit.recess(c,p,Kit.rect(well,16f),Colors.hex("#45434b"),1.3f)
   Kit.deboss(c,p,Pen.glyphs("CONTROLLER+",Fonts.keycap(false),8f,body.centerX(),body.bottom-13),Colors.hex("#716b70"),true)
   if(desktop!=null&&!line.isEmpty) {
     // Printed on the plastic, as large as fits: one line, or two that never end on a word alone.
     val font=Fonts.rounded(800);val text=DesktopLink.scannerLine();val key="$text ${line.width()} ${line.height()}"
     val (words,size)=printed?.takeIf{it.first==key}?.second?:ScannerGeometry.printedLine(text,line.width(),line.height()){s,at->RectF().also{Pen.glyphs(s,font,at,0f,0f).computeBounds(it,true)}.width()}.also{printed=key to it}
     Kit.deboss(c,p,Pen.glyphLines(words,font,size,line.centerX(),line.centerY()),Colors.hex("#4a4650"),true)
   }
 }
}

/**
 * Where the scanner's parts go, in dp. On a wide screen (a tablet held sideways) the console fills
 * the screen, the camera window takes most of it and stays at least as wide as it is tall, and the
 * instructions screen is only as tall as it needs to be, centred with its keys beside the camera.
 */
internal object ScannerGeometry {
  /** The largest iPhone's shorter side and a small phone's longer side, in dp, and the largest factor (the iPhone app's ScannerLayout uses the same). */
  const val PHONE_SHORT=440f;const val PHONE_LONG=640f;const val LARGEST=2f
  /**
   * How many times larger than on a phone the scanner draws on a screen of [width] x [height] dp: its
   * shorter side over the largest iPhone's, held to its longer side over a small phone's (so the
   * layout always has at least a phone's room across), from 1 to [LARGEST]. Every phone gets exactly
   * 1. A bigger screen gets the phone's layout ([of] for the screen that many times smaller), drawn
   * that many times larger ([QRScanner]'s context). It depends on the screen's size alone, so turning
   * a tablet round never resizes anything.
   */
  fun scale(width:Float,height:Float):Float=min(LARGEST,max(1f,min(min(width,height)/PHONE_SHORT,max(width,height)/PHONE_LONG)))
  /** A plain rectangle (JVM tests cannot use Android's RectF). */
  data class Box(val left:Float,val top:Float,val right:Float,val bottom:Float) {
    fun width()=right-left
    fun height()=bottom-top
    fun centerX()=(left+right)/2
    fun rectF()=RectF(left,top,right,bottom)
  }
  /** [code] is ENTER CODE's slot, [report] REPORT A PROBLEM's; [desktop] (WEBSITE / APP), [share] and [line] (printed above them) only while no computer is saved. */
  data class Frames(val body:Box,val well:Box,val lcd:Box,val code:Box,val report:Box,val close:Box,val desktop:Box?=null,val line:Box?=null,val share:Box?=null)
  /**
   * The line printed above WEBSITE / APP while no computer is saved ([Frames.line]), as large as
   * fits [width]: one line, from 13 dp down to 8. Where one line would be smaller than two can be
   * in [height] (9 dp in the 20 dp strip), or does not fit at all (in Turkish it ran 34 dp past a
   * 360 dp phone's strip at 8 dp, in Polish past the screen), it takes two lines of about equal
   * width ([halves]), so it never ends on a word alone. [ink] is a line's ink width at a size.
   */
  fun printedLine(text:String,width:Float,height:Float,ink:(String,Float)->Float):Pair<List<String>,Float> {
    fun largest(lines:List<String>,top:Float):Float? {
      var size=top
      while(size>=8f){if(lines.all{ink(it,size)<=width})return size;size-=.5f}
      return null
    }
    val one=largest(listOf(text),13f)
    val two=halves(text.keepingLastWordsTogether,ink)
    // Two lines' ink, accents to descenders with baselines 1.15 sizes apart, is about 2.15 sizes.
    val twoSize=two?.let{largest(it,min(13f,floor(height/2.15f*2f)/2f))}
    return when {
      one!=null&&(twoSize==null||one>=twoSize) -> listOf(text) to one
      two!=null&&twoSize!=null -> two to twoSize
      else -> (two?:listOf(text)) to 8f
    }
  }
  /** [text] in two lines of about equal ink, broken where its language lets a line end (the line
   *  breaker's rules), after a space or inside Chinese, Japanese or Thai, so never at a no-break
   *  space; null when it cannot break. */
  fun halves(text:String,ink:(String,Float)->Float):List<String>? {
    val breaks=java.text.BreakIterator.getLineInstance(L10n.locale).apply{setText(text)}
    var best:List<String>?=null;var widest=Float.MAX_VALUE
    var at=breaks.next()
    while(at!=java.text.BreakIterator.DONE&&at<text.length) {
      val before=text.codePointBefore(at)
      if(before==' '.code||LineBreaks.spaceless(before)||LineBreaks.spaceless(text.codePointAt(at))) {
        val lines=listOf(text.substring(0,at).trimEnd(' '),text.substring(at).trimStart(' '))
        val w=lines.maxOf{ink(it,8f)}
        if(lines.none{it.isEmpty()}&&w<widest){best=lines;widest=w}
      }
      at=breaks.next()
    }
    return best
  }
  /** WEBSITE / APP and the smaller SHARE beside it, across [row]. */
  private fun linkKeys(row:Box):Pair<Box,Box> {val shareW=min(120f,max(76f,row.width()*.3f));return Box(row.left,row.top,row.right-shareW-8,row.bottom) to Box(row.right-shareW,row.top,row.right,row.bottom)}
  fun of(width:Float,height:Float,safeLeft:Float=0f,safeTop:Float=0f,safeRight:Float=0f,safeBottom:Float=0f,desktop:Boolean=false):Frames {
    val left=max(12f,safeLeft);val right=width-max(12f,safeRight)
    val top=max(12f,safeTop);val bottom=height-max(12f,safeBottom)
    val w=min(right-left,1400f);val h=min(bottom-top,1000f)
    val body=Box((left+right-w)/2,(top+bottom-h)/2,(left+right+w)/2,(top+bottom+h)/2)
    val x=body.left+20;val end=body.right-20;val y=body.top+20;val base=body.bottom-30
    return if(w>h) {
      val wide=w>900f
      // A wide console gives the camera a window at least as wide as it is tall.
      val split=if(wide) max(x+(end-x)*.6f,min(x+(base-y)+12,end-340f)) else x+(end-x)*.52f
      val well=Box(x,y,split-12,base)
      val col=split+12;val colW=end-col
      if(desktop) {
        // The printed line and WEBSITE / APP with SHARE across the column, then ENTER CODE and REPORT A PROBLEM side by side.
        val keys=6f+20f+6f+48f+8f+48f
        val lcdH=if(wide) min(300f,base-y-keys) else max(64f,base-y-keys)
        val top0=if(wide) y+(base-y-(lcdH+keys))/2 else y
        val lineTop=top0+lcdH+6;val keyTop=lineTop+26;val pairTop=keyTop+56;val half=(colW-8)/2
        val (site,send)=linkKeys(Box(col,keyTop,end,keyTop+48))
        return Frames(body,well,Box(col,top0,end,top0+lcdH),Box(col,pairTop,col+half,pairTop+48),Box(end-half,pairTop,end,pairTop+48),
          Box(well.centerX()-32,well.bottom-64,well.centerX()+32,well.bottom-20),site,Box(col,lineTop,end,lineTop+20),send)
      }
      val lcdH=if(wide) min(300f,base-y-124) else max(64f,base-y-124)
      val top0=if(wide) y+(base-y-(lcdH+116))/2 else y
      Frames(body,well,Box(col,top0,end,top0+lcdH),Box(col,top0+lcdH+12,end,top0+lcdH+60),
        Box(col,top0+lcdH+68,end,top0+lcdH+116),Box(well.centerX()-32,well.bottom-64,well.centerX()+32,well.bottom-20))
    } else {
      val screenH=min(180f,max(112f,h*.26f));val screenY=base-64-screenH-if(desktop)76f else 0f
      // The camera window ends above the instructions screen (it used to run 40 dp under it, BACK included).
      val well=Box(x,y,end,screenY-68)
      Frames(body,well,Box(x,screenY-56,end,screenY-56+screenH),Box(x,base-108,end,base-60),Box(x,base-52,end,base-4),
        Box(well.centerX()-32,well.bottom-64,well.centerX()+32,well.bottom-20),
        if(desktop)linkKeys(Box(x,base-164,end,base-116)).first else null,if(desktop)Box(x,base-190,end,base-170) else null,
        if(desktop)linkKeys(Box(x,base-164,end,base-116)).second else null)
    }
  }
}

/** The scanner's camera arithmetic and decoding, apart from Android so JVM tests can check them. */
internal object ScannerCamera {
  /** What follows a refused camera: ask again after [wait] ms (null: never), and [tell] the player (S4). */
  data class Retry(val wait:Long?,val tell:Boolean)
  /** Quickly for the first three seconds and without a word, then every two seconds under S4. A device without any camera is told at once. */
  fun retry(refusedFor:Long,hasCamera:Boolean=true):Retry =
    if(!hasCamera)Retry(null,true) else if(refusedFor<3000)Retry(700,false) else Retry(2000,true)
  /** Android's reason in words, for the report (CameraDevice.StateCallback's numbers). */
  fun refusal(error:Int):String = when(error) {
    CameraDevice.StateCallback.ERROR_CAMERA_IN_USE -> "in use by another app"
    CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE -> "too many cameras are open"
    CameraDevice.StateCallback.ERROR_CAMERA_DISABLED -> "not allowed by the phone right now"
    CameraDevice.StateCallback.ERROR_CAMERA_DEVICE -> "the camera reported a fault"
    CameraDevice.StateCallback.ERROR_CAMERA_SERVICE -> "the phone's camera service reported a fault"
    else -> "error $error"
  }
  data class Plan(val sx:Float,val sy:Float,val degrees:Float,val scale:Float)
  /**
   * TextureView stretches the camera picture over the view. The camera has already turned the
   * picture upright for the device's natural orientation, so its shape is the buffer's with the
   * sides swapped when the sensor sits at 90 or 270 degrees. Undo the stretch, turn it back by the
   * screen's rotation (as Google's Camera2 sample and CameraX do), then scale it to cover the view
   * with its shape kept.
   */
  fun plan(viewW:Float,viewH:Float,bufW:Int,bufH:Int,sensor:Int,display:Int):Plan {
    val swap=((sensor%360+360)%360)%180==90
    val cw=(if(swap)bufH else bufW).toFloat();val ch=(if(swap)bufW else bufH).toFloat()
    val degrees=(360-((display%360+360)%360))%360
    val turned=degrees%180==90
    val rw=if(turned)ch else cw;val rh=if(turned)cw else ch
    return Plan(cw/viewW,ch/viewH,degrees.toFloat(),max(viewW/rw,viewH/rh))
  }
  /**
   * Largest first. The screen's size limits each one too: every camera must run a preview and an
   * analysis stream together at the screen's size (up to 1920 x 1080); larger can be refused.
   */
  val CAPS=listOf(1920 to 1080,1280 to 720,640 to 480)
  /** The (analysis, preview) sizes to try in turn, largest first, without repeats. */
  fun attempts(yuv:List<Pair<Int,Int>>,views:List<Pair<Int,Int>>,screenLong:Int,screenShort:Int):List<Pair<Pair<Int,Int>,Pair<Int,Int>>> =
    CAPS.map{(w,h)->min(w,screenLong) to min(h,screenShort)}
      .map{cap->val scan=scanSize(yuv,cap);scan to previewSize(views,scan.first,scan.second,cap)}
      .distinct()
  /** The largest landscape size within [cap]: a dense code needs more than 640 x 480 from across a desk. */
  fun scanSize(sizes:List<Pair<Int,Int>>,cap:Pair<Int,Int> =1920 to 1080):Pair<Int,Int> =
    sizes.filter{(w,h)->w>=h&&w<=cap.first&&h<=cap.second}.maxByOrNull{(w,h)->w*h}
      ?:sizes.minByOrNull{(w,h)->w*h}?:(640 to 480)
  /** A preview size of the scan size's shape within [cap]. */
  fun previewSize(sizes:List<Pair<Int,Int>>,scanW:Int,scanH:Int,cap:Pair<Int,Int> =1920 to 1080):Pair<Int,Int> {
    val aspect=scanW.toFloat()/scanH
    return sizes.filter{(w,h)->w<=cap.first&&h<=cap.second&&abs(w.toFloat()/h-aspect)<.02f}.maxByOrNull{(w,h)->w*h}?:(scanW to scanH)
  }
  /** A camera image's brightness plane as one tight array (its rows can be padded, its pixels spaced). */
  fun luminance(buffer:java.nio.ByteBuffer,width:Int,height:Int,rowStride:Int,pixelStride:Int):ByteArray {
    val bytes=ByteArray(width*height)
    if(pixelStride==1)for(y in 0 until height){buffer.position(y*rowStride);buffer.get(bytes,y*width,width)}
    else for(y in 0 until height){val row=y*rowStride;for(x in 0 until width)bytes[y*width+x]=buffer.get(row+x*pixelStride)}
    return bytes
  }
  /** Where to look: the middle three quarters first (quicker), then the whole frame. */
  fun regions(width:Int,height:Int):List<IntArray> {
    val w=width*3/4;val h=height*3/4
    return listOf(intArrayOf((width-w)/2,(height-h)/2,w,h),intArrayOf(0,0,width,height))
  }
  private val hints=mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),DecodeHintType.TRY_HARDER to true)
  /** The QR text in one frame of luminance bytes, or null. */
  fun decode(bytes:ByteArray,width:Int,height:Int):String? {
    val reader=MultiFormatReader().apply{setHints(hints)}
    for(r in regions(width,height)) {
      try{return reader.decodeWithState(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(bytes,width,height,r[0],r[1],r[2],r[3],false)))).text}
      catch(_:ReaderException){}finally{reader.reset()}
    }
    return null
  }
}
