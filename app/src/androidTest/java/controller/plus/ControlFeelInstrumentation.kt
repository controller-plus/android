package controller.plus

import android.app.Activity
import android.app.Instrumentation
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/** Isolated view tests. Use -PtestRunner=controller.plus.ControlFeelInstrumentation. */
class ControlFeelInstrumentation : Instrumentation() {
  override fun onCreate(args: Bundle?) { super.onCreate(args); start() }

  override fun onStart() {
    var error: Throwable? = null
    runOnMainSync { error = runCatching { checkControls() }.exceptionOrNull() }
    finish(if (error == null) Activity.RESULT_OK else Activity.RESULT_CANCELED,
      Bundle().apply { putString("stream",error?.stackTraceToString() ?: "PASS stick, pedal, loss, fallback and throttle") })
  }

  private fun checkControls() {
    val ctx = targetContext.createConfigurationContext(Configuration(targetContext.resources.configuration).apply { densityDpi = 160 })
    Fonts.init(ctx.assets)
    val audio = PressFeedback.get(ctx)
    val previous = audio.sound
    val settings = MotionSettings(ctx)
    val origin = settings.relativeStick
    val alias = settings.triggerThrottle
    val wheelTilt = settings.tiltSteering
    val flightTilt = settings.tiltFlight
    val gasStays = settings.gasStays
    var state = Controls()
    fun size(v: View) {
      v.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(450,View.MeasureSpec.EXACTLY))
      v.layout(0,0,1000,450)
    }
    var time = SystemClock.uptimeMillis()
    fun touch(v:View, action:Int, xy:FloatArray, elapsed:Long) {
      val event=MotionEvent.obtain(time,time+elapsed,action,xy[0],xy[1],0)
      try { v.onTouchEvent(event) } finally { event.recycle() }
    }
    try {
      audio.sound=PressFeedback.Sound.OFF
      settings.relativeStick=false
      val pad=ControllerPad(ctx);pad.completeControls=true;size(pad)
      pad.onInput={state=it}
      val well=checkNotNull(pad.layout.leftStick)
      val k=pad.drawnRect.width()/pad.layout.width
      fun point(dx:Float)=floatArrayOf((well.x+dx)*k,well.y*k+pad.drawnRect.top)
      for(steps in listOf(3,6,12,24)) {
        time+=500
        touch(pad,MotionEvent.ACTION_DOWN,point(0f),0)
        for(i in 1..steps)touch(pad,MotionEvent.ACTION_MOVE,point(72f*i/steps),100L*i/steps)
        check(state.axes[0]>.7)
        touch(pad,MotionEvent.ACTION_UP,point(72f),100)
        check(state.axes[0]==0.0 && state.buttons[10]==0.0) { "drag clicked at $steps steps" }
      }
      touch(pad,MotionEvent.ACTION_DOWN,point(0f),0)
      touch(pad,MotionEvent.ACTION_CANCEL,point(0f),50)
      check(state.buttons[10]==0.0)
      touch(pad,MotionEvent.ACTION_DOWN,point(0f),0)
      touch(pad,MotionEvent.ACTION_UP,point(0f),50)
      check(state.buttons[10]==1.0)
      time+=120
      touch(pad,MotionEvent.ACTION_DOWN,point(0f),0)
      touch(pad,MotionEvent.ACTION_MOVE,point(72f),55)
      check(state.buttons[10]==1.0 && state.axes[0]>.7)
      touch(pad,MotionEvent.ACTION_UP,point(72f),80)
      check(state.buttons[10]==0.0)
      settings.relativeStick=true
      touch(pad,MotionEvent.ACTION_DOWN,point(15f),0)
      check(state.axes[0]==0.0)
      touch(pad,MotionEvent.ACTION_MOVE,point(15f+pad.layout.stickWell/2),50)
      check(abs(state.axes[0]-.45)<.005)
      touch(pad,MotionEvent.ACTION_UP,point(60f),90)
      settings.tiltSteering=true; settings.tiltFlight=true
      settings.gasStays=false
      val wheel=WheelSurface(ctx);size(wheel);wheel.onInput={state=it}
      val moving=DeviceGravity(.45,-.8,-.25)
      val flat=DeviceGravity(.0001,.001,-1.0)
      for (button in 6..7) {
        val track=if(button==6)wheel.geometry.brake.rect() else wheel.geometry.gas.rect()
        fun pedal(f:Float)=wheel.view(P(track.centerX(),track.top+track.height()*f))
        touch(wheel,MotionEvent.ACTION_DOWN,pedal(.001f),0)
        check(state.buttons[button]>.99)
        for(i in listOf(25,50,75,90)){
          touch(wheel,MotionEvent.ACTION_MOVE,pedal(i/100f),i.toLong())
          check(abs(state.buttons[button]-(1-i/100.0))<.005)
        }
        wheel.motion(moving,1.0);check(state.axes[0]!=0.0)
        wheel.motion(flat,1.1);check(state.axes[0]==0.0 && abs(state.buttons[button]-.1)<.005)
        touch(wheel,MotionEvent.ACTION_CANCEL,pedal(.9f),110)
        check(state.buttons[button]==0.0)
      }
      // The gas that stays: the thumb leaves, the level does not; the brake wins and gives it back.
      settings.gasStays=true;wheel.refreshGeometry()
      val gas=wheel.geometry.gas;val brake=wheel.geometry.brake
      fun slide(level:Float)=wheel.view(P(gas.centerX(),gas.bottom-42-level*(gas.height()-84)))
      fun tap(id:Long,at:P,action:Int)=touch(wheel,action,wheel.view(at),id)
      fun pushGas(level:Float){touch(wheel,MotionEvent.ACTION_DOWN,slide(.1f),0);touch(wheel,MotionEvent.ACTION_MOVE,slide(level),40);touch(wheel,MotionEvent.ACTION_UP,slide(level),60)}
      pushGas(.7f);check(abs(state.buttons[7]-.7)<.005){"the gas went back to ${state.buttons[7]}"}
      tap(0,P(brake.centerX(),brake.top+4),MotionEvent.ACTION_DOWN);check(state.buttons[6]>.95 && state.buttons[7]==0.0){"the brake must win"}
      tap(50,P(brake.centerX(),brake.top+4),MotionEvent.ACTION_UP);check(state.buttons[6]==0.0 && abs(state.buttons[7]-.7)<.005){"the level must come back"}
      pushGas(.2f);check(abs(state.buttons[7]-.2)<.005){"slid down to slow"}
      wheel.dropGas();check(state.buttons[7]==0.0){"a lost game drops it"}
      pushGas(.9f);wheel.reset();check(state.neutral){"a menu or a pause drops it"}
      pushGas(.9f);val start=wheel.geometry.start
      tap(0,start,MotionEvent.ACTION_DOWN);check(state.buttons[9]==1.0 && state.buttons[7]==0.0){"START is a pause menu"}
      tap(50,start,MotionEvent.ACTION_UP);check(state.neutral)
      // The D-pad under the left thumb: one direction, then a slide to the diagonal, then nothing.
      val cross=wheel.geometry.cross;val r=wheel.geometry.arm*.8f
      tap(0,cross.at(-90f,r),MotionEvent.ACTION_DOWN);check((12..15).map{state.buttons[it]}==listOf(1.0,0.0,0.0,0.0))
      tap(20,cross.at(-45f,r),MotionEvent.ACTION_MOVE);check((12..15).map{state.buttons[it]}==listOf(1.0,0.0,0.0,1.0))
      tap(40,cross.at(-45f,r),MotionEvent.ACTION_UP);check(state.neutral)
      for((i,end) in wheel.geometry.ends.withIndex()) {
        val at=P(end.centerX(),end.centerY())
        tap(0,at,MotionEvent.ACTION_DOWN);check(state.buttons[4+i]==1.0 && state.buttons[5-i]==0.0)
        tap(30,at,MotionEvent.ACTION_UP);check(state.neutral)
      }
      val flight=FlightSurface(ctx);size(flight);flight.onInput={state=it}
      settings.triggerThrottle=true;flight.restoreThrottle(.75)
      flight.motion(moving,1.0);flight.loseMotion()
      check(state.axes.contentEquals(doubleArrayOf(0.0,0.0,0.0,-.75)) && state.buttons[7]==.75)
      settings.triggerThrottle=false;flight.restoreThrottle(.75)
      check(state.axes[3]==-.75 && state.buttons[7]==0.0)
      // Below zero the lever is the brake, and it springs back to zero.
      val way=flight.geometry.track
      touch(flight,MotionEvent.ACTION_DOWN,flight.view(P(way.centerX(),way.top)),0);check(state.axes[3]==-1.0)
      touch(flight,MotionEvent.ACTION_MOVE,flight.view(P(way.centerX(),way.bottom+60)),30);check(state.axes[3]==0.0 && state.buttons[6]==1.0)
      touch(flight,MotionEvent.ACTION_UP,flight.view(P(way.centerX(),way.bottom+60)),60);check(state.axes[3]==0.0 && state.buttons[6]==0.0)
    } finally {
      settings.relativeStick=origin;settings.triggerThrottle=alias
      settings.tiltSteering=wheelTilt;settings.tiltFlight=flightTilt;settings.gasStays=gasStays;audio.sound=previous
    }
  }
}
