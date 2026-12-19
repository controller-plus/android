package controller.plus
import android.app.Instrumentation
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import java.io.File
import kotlin.math.*
/** Capture the production Remote and sensor adapter on the emulator, without a connection. */
class RacketCentreInstrumentation:Instrumentation(){
 override fun onCreate(args:Bundle?){super.onCreate(args);start()}
 override fun onStart(){
  try{
   runOnMainSync {
    Fonts.init(targetContext.assets)
    for((w,h)in listOf(390 to 844,844 to 390))for(name in listOf("lit","arrow","dark")){
     val v=RemoteSurface(targetContext);v.config=RemoteConfig(labels=listOf("Swing","Feed"),stick=true)
     v.screen.player="PLAYER";v.screen.gameLines=listOf("TOP UP SCREEN TO YOU","FACE TV, TAP CENTER","FOREHAND")
     val detector=RemoteMotion();val ready=doubleArrayOf(sqrt(.5),0.0,0.0,sqrt(.5));detector.sample(0.0,ready,DoubleArray(3),DoubleArray(3))
     val yaw=if(name=="arrow")25*PI/180 else 0.0;val tilt=if(name=="dark")50*PI/180 else PI/2
     val q=RemoteMotion.multiply(doubleArrayOf(0.0,0.0,sin(yaw/2),cos(yaw/2)),doubleArrayOf(sin(tilt/2),0.0,0.0,cos(tilt/2)))
     v.sample(detector.sample(10.0,q,DoubleArray(3),DoubleArray(3)))
     val density=v.resources.displayMetrics.density
     v.measure(View.MeasureSpec.makeMeasureSpec((w*density).roundToInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((h*density).roundToInt(),View.MeasureSpec.EXACTLY));v.layout(0,0,v.measuredWidth,v.measuredHeight)
     val image=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);v.draw(Canvas(image))
     File(targetContext.filesDir,"android-${w}x${h}-$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
   }
   finish(Activity.RESULT_OK,Bundle().apply{putString("result","six native Remote captures passed")})
  }catch(t:Throwable){finish(Activity.RESULT_CANCELED,Bundle().apply{putString("error",t.stackTraceToString())})}
 }
}
