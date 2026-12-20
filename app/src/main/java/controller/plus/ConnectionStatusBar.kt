package controller.plus

import android.content.Context
import android.graphics.*
import android.view.View
import android.widget.FrameLayout
import kotlin.math.*

/** A second hardware module for notices on the landscape controllers. Remote has its own LCD. */
class ConnectionStatusBar(context:Context) : FrameLayout(context) {
  var onDetails:()->Unit={}
  var onReport:()->Unit={}
  var onAction:(String)->Unit={}
  private val readout=RemoteReadout(context)
  private val details=ControllerKey(context,tr("Details")).apply {setOnClickListener {onDetails()}}
  private val report=ControllerKey(context,tr("Report")).apply {contentDescription=tr("Report a problem");setOnClickListener {onReport()}}
  private val action=ControllerKey(context,tr("Settings"))
  private val d=resources.displayMetrics.density
  init {
    setWillNotDraw(false);setBackgroundColor(Color.BLACK);setLayerType(LAYER_TYPE_SOFTWARE,null)
    addView(readout);addView(details);addView(report);addView(action)
    visibility=GONE;accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
  }
  fun show(value:AppStatus?,secondary:AppStatus?=null) {
    visibility=if(value==null)GONE else VISIBLE
    value?:return
    readout.lcd.title="${value.code} · "+tr("Connection")
    // A computer's or game's own words keep English capitals; the app's take its language's, and
    // a computer's name in them follows the name rule (L10n.nameIsTheLanguages).
    readout.lcd.show(value.shownParts+(secondary?.takeIf {it!=value}
      ?.let {listOf(L10n.Part("\n\n",true))+it.shownLineParts}?:emptyList()))
    val label=when(value.code){"S1"->tr("Settings");"S2","S3","J2","J3","J4","L3","L5"->tr("Scan a code");"V1","V2"->tr("Update");"M3","M4","M5"->tr("Settings");else->null}
    action.visibility=if(label==null)GONE else VISIBLE;action.text=label
    action.setOnClickListener {onAction(value.code)}
  }
  override fun onMeasure(w:Int,h:Int) {
    val width=MeasureSpec.getSize(w)
    setMeasuredDimension(width,((if(width/d>600)128 else 174)*d).roundToInt())
  }
  override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
    val w=width/d;val h=height/d;val module=min(960f,w-24);val x=(w-module)/2;val wide=w>600
    fun put(v:View,x:Float,y:Float,w:Float,h:Float) {
      val a=(x*d).roundToInt();val b=(y*d).roundToInt();val ww=max(1,(w*d).roundToInt());val hh=max(1,(h*d).roundToInt())
      v.measure(MeasureSpec.makeMeasureSpec(ww,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(hh,MeasureSpec.EXACTLY));v.layout(a,b,a+ww,b+hh)
    }
    val keyCount=if(action.visibility==VISIBLE)3 else 2
    if(wide) {
      val kw=100f;val keys=keyCount*kw+(keyCount-1)*8
      put(readout,x+14,12f,module-42-keys,h-24)
      listOf(details,report,action).filter {it.visibility==VISIBLE}.forEachIndexed {i,key->put(key,x+module-14-keys+i*(kw+8),(h-52)/2,kw,52f)}
    } else {
      put(readout,x+12,10f,module-24,92f)
      val kw=(module-24-(keyCount-1)*8)/keyCount
      listOf(details,report,action).filter {it.visibility==VISIBLE}.forEachIndexed {i,key->put(key,x+12+i*(kw+8),110f,kw,50f)}
    }
  }
  override fun onDraw(c:Canvas) {
    val w=width/d;val h=height/d;val module=min(960f,w-24);val pen=Pen(Matrix().apply {setScale(d,d)},d)
    Kit.body(c,pen,Kit.rect(RectF((w-module)/2,2f,(w+module)/2,h-3),24f),PadTheme.classic)
  }
}
