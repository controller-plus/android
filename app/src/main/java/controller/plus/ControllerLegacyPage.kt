package controller.plus

import android.content.Context
import android.graphics.*
import android.os.Build
import android.view.*
import android.widget.*
import android.text.InputFilter
import org.json.JSONObject
import kotlin.math.*

/** Old wire views retain their local status LCD. Desktop uses a complete drawn controller. */
class ControllerLegacyPage(context: Context) : LinearLayout(context) {
  val screen=LCDScreen(context)
  var onMenu: () -> Unit = {}
  var onDisconnect: () -> Unit = {}
  var disconnectAvailable=false
    set(value) {field=value;disconnect.visibility=if(value)View.VISIBLE else View.INVISIBLE}
  private var desktopEnded=false
  var actionsSuspended=false
    set(value) {
      val paused=value||desktopEnded
      if(field==paused)return
      if(paused)trackpad.cancel()
      field=paused
      desktopParts.forEach {it.isEnabled=!paused;it.alpha=if(paused).45f else 1f}
      (entry.words as EditText).isEnabled=!paused
      keyboard?.let {board->for(i in 0 until board.childCount)board.getChildAt(i).isEnabled=!paused;board.alpha=if(paused).45f else 1f}
    }
  private val menu=ControllerKey(context,tr("MENU")).apply {textSize=8f;setOnClickListener {onMenu()}}
  private val disconnect=ControllerKey(context,tr("DISCONNECT")).apply {textSize=7f;visibility=View.INVISIBLE;setOnClickListener {onDisconnect()}}
  private val d=resources.displayMetrics.density
  private var desktop=false
  private var textInput=true
  private var sendEvent:(String,JSONObject)->Unit={_,_->}
  private val desktopParts=mutableListOf<View>()
  private var keyboard:ControllerKeyboard?=null
  private var desktopLayout:DesktopLayout?=null
  internal val layout get()=desktopLayout
  private val entry=ControllerLCD(context,true).apply {compact();title=tr("Text");text=""}
  private val keyboardKey=ControllerKey(context,tr("KEYBOARD")).apply {textSize=7f;setOnClickListener {toggleKeyboard()}}
  private val send=ControllerKey(context,tr("SEND")).apply {textSize=8f;setOnClickListener {sendText()}}
  private val actions=listOf(tr("ENTER") to "Enter",tr("PLAY / PAUSE") to "MediaPlayPause",tr("MUTE") to "VolumeMute",tr("GAMEPAD") to "")
    .map {(title,key)->ControllerKey(context,title).apply {textSize=8f;setOnClickListener {
      if(key.isEmpty())sendEvent("desktop-mode",JSONObject().put("enabled",false))
      else for(down in listOf(true,false))system(JSONObject().put("action","key").put("key",key).put("down",down))
    }}}
  private val touchNode=JSONObject().put("event","move").put("clickEvent","click").put("scrollEvent","scroll")
  private val track:View=object:View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    init {contentDescription=tr("Trackpad. Drag to move, tap to click, hold to drag, two fingers to scroll.");isClickable=true;isFocusable=true}
    override fun onDraw(c:Canvas) {
      val p=paint;p.style=Paint.Style.STROKE;p.strokeWidth=d;p.color=Colors.alpha(Colors.hex("#c4d4b1"),.14f)
      c.drawLine(width/2f,12*d,width/2f,height-12*d,p);c.drawLine(12*d,height/2f,width-12*d,height/2f,p)
      c.drawRoundRect(12*d,12*d,width-12*d,height-12*d,10*d,10*d,p)
      p.style=Paint.Style.FILL;p.color=Colors.hex("#b6c99b")
      for(point in trackpad.touches)c.drawCircle(point.x*d,point.y*d,6*d,p)
    }
    override fun performClick():Boolean {super.performClick();if(!actionsSuspended){PressFeedback.press(context,Haptics.Kind.BUTTON);for(down in listOf(true,false))system(JSONObject().put("action","click").put("button",0).put("down",down))};return true}
    override fun onTouchEvent(e:MotionEvent):Boolean {
      if(actionsSuspended)return false
      val i=e.actionIndex;val id=e.getPointerId(i);val point=P(e.getX(i)/d,e.getY(i)/d)
      when(e.actionMasked){
        MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN->{parent?.requestDisallowInterceptTouchEvent(true);trackpad.down(id,touchNode,point)}
        MotionEvent.ACTION_MOVE->for(j in 0 until e.pointerCount)trackpad.move(e.getPointerId(j),P(e.getX(j)/d,e.getY(j)/d))
        MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP->{for(j in 0 until e.pointerCount)trackpad.move(e.getPointerId(j),P(e.getX(j)/d,e.getY(j)/d));trackpad.up(id,false)}
        MotionEvent.ACTION_CANCEL->trackpad.cancel()
      }
      return true
    }
  }
  private val trackpad:SurfaceTrackpad=SurfaceTrackpad(track,{d*1.4f/1.7f},{name,payload->
    system(if(name=="move")JSONObject().put("action","move").put("x",payload.optInt("dx")).put("y",payload.optInt("dy"))
      else JSONObject(payload.toString()).put("action",name))
  },{PressFeedback.press(context,Haptics.Kind.BUTTON)},{track.invalidate()})
  private fun system(payload:JSONObject){if(!actionsSuspended||payload.opt("down")==false)sendEvent("system",payload)}
  fun cancelTouches(){trackpad.cancel()}
  private fun sendText() {
    val editor=entry.words as EditText
    system(JSONObject().put("action","text").put("text",editor.text.toString().take(256)));editor.setText("")
  }
  private fun toggleKeyboard() {
    if(keyboard==null)keyboard=ControllerKeyboard(context,entry.words as EditText).also {hardware.addView(it)}
    else {hardware.removeView(keyboard);keyboard=null}
    track.visibility=if(keyboard==null)View.VISIBLE else View.INVISIBLE
    keyboardKey.isSelected=keyboard!=null;hardware.requestLayout();hardware.invalidate()
  }
  fun showDesktop(view:JSONObject,event:(String,JSONObject)->Unit) {
    desktop=true;textInput=view.optBoolean("textInput",true);desktopEnded=view.optString("phase")=="end";sendEvent=event
    // The computer's own title is a name: capitals by the name rule.
    screen.playerIsName=view.has("title")
    screen.player=if(view.has("title"))view.optString("title") else tr("Computer")
    screen.hint=if(desktopEnded)tr("Round finished. See the result on your computer.") else tr("Drag to move · tap to click")
    screen.onStatusTap={onMenu()}
    (entry.words as EditText).apply {
      setSingleLine(true);filters=arrayOf(InputFilter.LengthFilter(256));contentDescription=tr("Text to send to your computer")
      setOnEditorActionListener {_,_,_->sendText();true}
    }
    desktopParts.add(track);desktopParts.addAll(actions)
    if(textInput)desktopParts.addAll(listOf(entry,keyboardKey,send))
    desktopParts.forEach {hardware.addView(it)}
    removeAllViews();addView(hardware,LayoutParams(-1,-1))
    requestLayout()
  }
  val hardware=object:FrameLayout(context) {
    init {setWillNotDraw(false);setLayerType(View.LAYER_TYPE_SOFTWARE,null);setMotionEventSplittingEnabled(true);addView(screen);addView(menu);addView(disconnect)}
    private val module get()=min(960f,width/d-16)
    private fun put(v:View,box:DesignRect) {
      val left=(box.left*d).roundToInt();val top=(box.top*d).roundToInt();val w=max(1,(box.width()*d).roundToInt());val h=max(1,(box.height()*d).roundToInt())
      v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));v.layout(left,top,left+w,top+h)
    }
    override fun onLayout(changed: Boolean,l: Int,t: Int,r: Int,b: Int) {
      if(desktop) {
        val safe=if(Build.VERSION.SDK_INT>=30)rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.systemGestures())else null
        val g=DesktopLayout(width/d,height/d,max(12f,(safe?.left?:0)/d),max(12f,(safe?.top?:0)/d),width/d-max(12f,(safe?.right?:0)/d),height/d-max(12f,(safe?.bottom?:0)/d),textInput)
        desktopLayout=g
        put(screen,g.lcd);put(menu,g.menu);put(disconnect,g.disconnect);put(track,g.trackpad)
        if(textInput){put(entry,g.entry);put(keyboardKey,g.keyboardKey);put(send,g.send)}
        actions.forEachIndexed {i,key->put(key,g.actions[i])}
        keyboard?.let {put(it,g.trackpad)}
      } else {
        val x=(width/d-module)/2;val h=height/d
        put(screen,DesignRect(x+20,20f,x+module-102,h-20))
        put(menu,DesignRect(x+module-90,12f,x+module-12,60f));put(disconnect,DesignRect(x+module-90,68f,x+module-12,116f))
      }
    }
    override fun onDraw(c: Canvas) {
      val p=Pen(Matrix().apply {setScale(d,d)},d)
      val g=desktopLayout
      if(desktop&&g!=null) {
        Kit.body(c,p,Kit.rect(g.shell.rect(),if(g.wide)36f else 28f),PadTheme.classic)
        Kit.recess(c,p,Kit.rect(g.lcd.rect().apply {inset(-5f,-5f)},10f),Colors.hex("#45434b"))
        if(keyboard==null)Kit.recess(c,p,Kit.rect(g.trackpad.rect(),18f),Colors.hex("#293c32"))
        Kit.deboss(c,p,Pen.glyphs("CONTROLLER+",Fonts.keycap(false),6f,g.shell.centerX(),g.shell.bottom-7),PadTheme.classic.print,true)
      } else {
        val x=(width/d-module)/2;val h=height/d
        Kit.body(c,p,Kit.rect(RectF(x,2f,x+module,h-2),22f),PadTheme.classic)
        Kit.recess(c,p,Kit.rect(RectF(x+12,12f,x+module-94,h-12),10f),Colors.hex("#45434b"))
      }
    }
  }
  init {orientation=VERTICAL;setBackgroundColor(Color.BLACK);screen.setOnClickListener {screen.activateReadout()}}
  override fun onDetachedFromWindow(){cancelTouches();super.onDetachedFromWindow()}
}
