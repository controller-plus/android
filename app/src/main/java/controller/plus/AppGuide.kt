package controller.plus

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.SystemClock
import android.view.*
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** Seven controller panels. The live demos, explanations and navigation share one shell. */
class AppGuide(context:Context, private val pro:Boolean, scan:Boolean, private val labels:FaceLabelSet=FaceLabelSet.CLASSIC) : FrameLayout(context) {
  var onClose:()->Unit={}
  var onPro:()->Unit={}
  var onScan:()->Unit={}
  private val density=resources.displayMetrics.density
  private fun dp(value:Float)=value*density
  private val moving get()=ValueAnimator.areAnimatorsEnabled()
  private val pages=mutableListOf<Page>()
  private var current=0
  private val started=SystemClock.uptimeMillis()
  private var shell=RectF()
  // The pages run left to right in every language: paging is by scroll position, and the phones on
  // each page are pictures of the physical controller.
  private val strip=LinearLayout(context).apply {orientation=LinearLayout.HORIZONTAL;layoutDirection=View.LAYOUT_DIRECTION_LTR}
  private val pager=object:HorizontalScrollView(context) {
    private var downX=0f;private var downPage=0
    init {layoutDirection=View.LAYOUT_DIRECTION_LTR;isHorizontalScrollBarEnabled=false;isFillViewport=true;overScrollMode=OVER_SCROLL_NEVER;setBackgroundColor(Color.TRANSPARENT)}
    override fun dispatchTouchEvent(e:MotionEvent):Boolean {
      if(e.actionMasked==MotionEvent.ACTION_DOWN){downX=e.x;downPage=current}
      return super.dispatchTouchEvent(e)
    }
    override fun fling(velocityX:Int) {}
    override fun onTouchEvent(e:MotionEvent):Boolean {
      val result=super.onTouchEvent(e)
      if(e.actionMasked==MotionEvent.ACTION_UP||e.actionMasked==MotionEvent.ACTION_CANCEL) {
        val dx=e.x-downX
        open(if(abs(dx)>dp(45f))downPage+if(dx<0)1 else -1 else (scrollX.toFloat()/max(1,width)).roundToInt(),true)
      }
      return result
    }
  }
  private val back=ControllerKey(context,tr("BACK")).apply {contentDescription=tr("Previous guide page");setOnClickListener {open(current-1,true)}}
  private val next=ControllerKey(context,tr("NEXT")).apply {setOnClickListener {if(current==6)onClose() else open(current+1,true)}}
  private val close=ControllerKey(context,tr("CLOSE")).apply {contentDescription=tr("Close the guide");setOnClickListener {onClose()}}
  private val step=object:Runnable {override fun run() {
    if(!isShown||!hasWindowFocus())return
    if(moving)pages[current].tick?.invoke((SystemClock.uptimeMillis()-started)/1000.0)
    postDelayed(this,33)
  }}
  init {
    setBackgroundColor(Color.BLACK);setWillNotDraw(false);isClickable=true
    pages.addAll(listOf(welcome(scan),modes(),finishes(),computer(),together(),proPage(),reference()))
    pages.forEach {strip.addView(it,LinearLayout.LayoutParams(1,1))}
    pager.addView(strip);addView(pager);addView(back);addView(next);addView(close)
    open(0)
  }
  fun open(page:Int,animated:Boolean=false) {
    current=page.coerceIn(0,6)
    pages.forEachIndexed {i,p->p.visibility=if(abs(i-current)<=1)View.VISIBLE else View.INVISIBLE;p.lcd.title="${i+1}/7 · ${tr(p.label)}"}
    back.isEnabled=current>0
    next.text=if(current==6)tr("DONE") else tr("NEXT")
    next.contentDescription=if(current==6)tr("Done") else tr("Next page")
    if(animated&&moving)pager.smoothScrollTo(current*width,0) else pager.scrollTo(current*width,0)
    if(animated)announceForAccessibility(pages[current].title)
  }
  override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
    val safe=if(Build.VERSION.SDK_INT>=30)rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())else null
    val left=max(dp(12f),(safe?.left?:0).toFloat());val right=width-max(dp(12f),(safe?.right?:0).toFloat())
    val top=max(dp(12f),(safe?.top?:0).toFloat());val bottom=height-max(dp(12f),(safe?.bottom?:0).toFloat())
    shell=RectF(left,top,right,bottom)
    val inset=if(width>height)dp(22f)else dp(16f)
    for(page in pages) {
      page.area=RectF(left+inset,top+inset,right-inset,bottom-dp(78f))
      if(page.layoutParams.width!=width||page.layoutParams.height!=height)page.layoutParams=LinearLayout.LayoutParams(width,height)
    }
    pager.place(0f,0f,width.toFloat(),height.toFloat())
    strip.measure(MeasureSpec.makeMeasureSpec(width*7,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));strip.layout(0,0,width*7,height)
    val gap=dp(8f);val kw=min(dp(160f),(shell.width()-inset*2-gap*2)/3)
    back.place(left+inset,bottom-dp(66f),kw,dp(48f))
    next.place(right-inset-kw,bottom-dp(66f),kw,dp(48f))
    close.place(shell.centerX()-kw/2,bottom-dp(66f),kw,dp(48f))
    pager.scrollTo(current*width,0)
  }
  override fun onDraw(c:Canvas) {
    val pen=Pen(Matrix().apply {setScale(density,density)},density)
    val box=RectF(shell.left/density,shell.top/density,shell.right/density,shell.bottom/density)
    val body=Kit.rect(box,if(width>height)38f else 30f)
    Kit.body(c,pen,body,PadTheme.classic);pen.stroke(c,body,Colors.alpha(Color.WHITE,.45f),1.2f)
    Kit.deboss(c,pen,Pen.glyphs("CONTROLLER+",Fonts.keycap(false),6f,box.centerX(),box.bottom-8),PadTheme.classic.print,true)
  }
  private inner class Page(val label:String,val title:String,body:String) : FrameLayout(context) {
    var area=RectF()
    var controllerOnly=false
    var portraitDemo=false
    var tick:((Double)->Unit)?=null
    var arrange:((RectF)->Unit)?=null
    val visual=object:FrameLayout(context) {override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {}}
    val lcd=ControllerLCD(context).apply {text="${this@Page.title}\n\n$body"}
    private val up=ControllerKey(context,"▲").apply {contentDescription=tr("Scroll guide up");setOnClickListener {lcd.move(-1)}}
    private val down=ControllerKey(context,"▼").apply {contentDescription=tr("Scroll guide down");setOnClickListener {lcd.move(1)}}
    var actions:List<ControllerKey> = emptyList()
      set(value){field.forEach(::removeView);field=value;value.forEach(::addView);requestLayout()}
    init {addView(visual);addView(lcd);addView(up);addView(down)}
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
      val rect=area;val wide=rect.width()>rect.height()*1.25f;val gap=dp(10f)
      val words=if(controllerOnly)RectF(rect)else if(wide) {
        val split=rect.left+rect.width()*.53f
        visual.place(rect.left,rect.top,split-rect.left-gap,rect.height())
        RectF(split+gap,rect.top,rect.right,rect.bottom)
      } else {
        val vh=min(rect.height()*.4f,rect.width()*.6f)
        visual.place(rect.left,rect.top,rect.width(),vh)
        RectF(rect.left,rect.top+vh+gap,rect.right,rect.bottom)
      }
      visual.visibility=if(controllerOnly)GONE else VISIBLE
      val columns=if(actions.size>4)4 else if(actions.size>1)2 else 1
      val rows=ceil(actions.size.toFloat()/columns).toInt()
      val actionHeight=if(rows==0)0f else rows*dp(44f)+(rows-1)*dp(6f)+gap
      val end=words.bottom-actionHeight
      lcd.place(words.left,words.top,words.width()-dp(50f),max(dp(72f),end-words.top))
      val keyY=(words.top+end)/2-dp(48f)
      up.place(words.right-dp(44f),keyY,dp(44f),dp(44f));down.place(words.right-dp(44f),keyY+dp(52f),dp(44f),dp(44f))
      val kw=(words.width()-(columns-1)*dp(6f))/columns
      actions.forEachIndexed {i,key->key.place(words.left+(i%columns)*(kw+dp(6f)),end+gap+(i/columns)*dp(50f),kw,dp(44f))}
      arrange?.invoke(RectF(0f,0f,visual.width.toFloat(),visual.height.toFloat()))
    }
  }
  private fun pad(skin:String,player:String,connection:String)=ControllerPad(context).apply {
    ignoreSafeInsets=true;skinName=skin;labelSet=labels;this.player=player;connectionText=connection;light=ControllerPad.Light.CONNECTED
    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;setOnTouchListener {_,_->true}
  }
  private fun phone(page:Page,view:View)=PhoneFrame(context).also {frame->
    frame.content=view;page.visual.addView(frame)
    page.arrange={r->val box=PhoneFrame.fit(RectF(r).apply {inset(dp(4f),dp(8f))},if(page.portraitDemo)390f/844f else 2.17f);frame.place(box.left,box.top,box.width(),box.height())}
  }
  private fun presser(pad:ControllerPad,every:Double=.42,offset:Double=0.0):(Double)->Unit {
    var held=emptyList<Int>();var last=-10.0
    return {t->val u=t+offset;if(u-last>=every){pad.showReleased(held);held=listOf(listOf(0,1,2,3,12,15,13,14,0,3)[(u/every).toInt()%10]);pad.showPressed(held);last=u}
      else if(u-last>.2&&held.isNotEmpty()){pad.showReleased(held);held=emptyList()}}
  }
  private fun select(key:ControllerKey,on:Boolean){key.isSelected=on;key.setTextColor(Colors.hex(if(on)"#ffd875" else "#f4edde"))}
  private fun key(title:String,action:(ControllerKey)->Unit)=ControllerKey(context,title).apply {setOnClickListener {action(this)}}
  private fun welcome(scan:Boolean):Page {
    val page=Page("Welcome",tr("Your phone is a controller."),listOf("1. "+Newcomer.home(),
      "2. "+tr("Press SCAN QR and point your phone at the QR code on that page."),"3. "+tr("Play. Friends scan the same code to join the game."),"",
      tr("For all your other games: the free app for Mac, Windows and Linux."),"controller.plus/downloads").joinToString("\n"))
    val p=pad("classic",tr("PLAYER {0}",1),tr("SAME WI-FI")+" · 4 MS");phone(page,p);page.tick=presser(p)
    if(scan)page.actions=listOf(key(tr("SCAN QR")){onClose();onScan()})
    return page
  }
  private fun modes():Page {
    // The guide's controllers and words carry the player's own letters or shapes.
    val keys=FaceButtonLabels.menuKeys(labels)
    val page=Page("Modes",tr("Four controller modes"),tr("Use Gamepad for buttons, Wheel to steer, or Flight to fly. Remote lets you point and swing with one hand, with {0}, {1} and an optional stick. Choose a mode in MENU > Mode.",FaceButtonLabels.shownKey(keys.first),FaceButtonLabels.shownKey(keys.second)))
    val gamepad=pad("classic",tr("GAMEPAD"),tr("ANY GAME"))
    val wheel=WheelSurface(context).apply {ignoreSafeInsets=true;labelSet=labels;light=ControllerPad.Light.CONNECTED;screen.player=tr("WHEEL");screen.connection=tr("TILT TO STEER");setOnTouchListener {_,_->true}}
    val flight=FlightSurface(context).apply {ignoreSafeInsets=true;labelSet=labels;light=ControllerPad.Light.CONNECTED;screen.player=tr("FLIGHT");screen.connection=tr("TILT TO FLY");setOnTouchListener {_,_->true}}
    val remote=RemoteSurface(context).apply {isDemonstration=true;labelSet=labels;light=ControllerPad.Light.CONNECTED;screen.player=tr("REMOTE");screen.connection=tr("POINT AND SWING");setOnTouchListener {_,_->true}}
    val views=listOf(gamepad,wheel,flight,remote);val frame=phone(page,gamepad)
    var shown=0;var pinnedUntil=0.0;var now=0.0
    fun show(i:Int){if(shown!=i){shown=i;page.portraitDemo=i==3;frame.designHeight=if(i==3)844f else null;frame.content=views[i];page.actions.forEachIndexed {j,v->select(v,j==i)};page.requestLayout()}}
    page.actions=listOf(tr("GAMEPAD"),tr("WHEEL"),tr("FLIGHT"),tr("REMOTE")).mapIndexed {i,name->key(name){pinnedUntil=now+6;show(i)}.also {select(it,i==0)}}
    val press=presser(gamepad)
    page.tick={t->now=t;if(t>pinnedUntil)show((t/3.2).toInt()%4)
      when(shown){1->wheel.pose(.65*sin(t*1.6),.55+.45*sin(t*.9),max(0.0,-sin(t*.9))*.8)
        2->flight.pose(.55*sin(t*1.3),.35*sin(t*.9+.5),.6+.4*sin(t*.5))
        3->remote.showMotionState("M5")
        else->press(t)}}
    wheel.pose(.35,.6,0.0);flight.pose(.3,.15,.7)
    return page
  }
  private fun finishes():Page {
    val page=Page("Looks",tr("Make it yours."),tr("Try colour schemes, see-through plastics, gold, wood, camo and moving finishes. Change the look in MENU > Finish. The keys below preview Button sparks and button sounds."))
    val showcase=pad("classic","CLASSIC",tr("FREE FINISH"));phone(page,showcase)
    val packs=listOf(PressFeedback.Sound.CLICK,PressFeedback.Sound.RETRO,PressFeedback.Sound.COIN,PressFeedback.Sound.LASER,PressFeedback.Sound.CHIPTUNE,PressFeedback.Sound.DRUMS)
    page.actions=listOf(key(tr("PIXEL FX")){b->showcase.pixelFX=PixelFX.entries[(showcase.pixelFX.ordinal+1)%PixelFX.entries.size];b.text=if(showcase.pixelFX==PixelFX.OFF)tr("PIXEL FX") else L10n.upper(tr(showcase.pixelFX.title));select(b,showcase.pixelFX!=PixelFX.OFF)}.apply {textSize=7f})+
      packs.map {pack->key(L10n.upper(tr(pack.title))){KeySounds.get(context).play(Haptics.Kind.BUTTON,pack)}.apply {textSize=7f}}
    var index=-1;val press=presser(showcase,.5)
    page.tick={t->press(t);val i=(t/2.2).toInt()%PadTheme.all.size;if(i!=index){index=i;val theme=PadTheme.all[i];showcase.skinName=theme.id;showcase.player=theme.name.uppercase();showcase.connectionText=if(theme.pro)tr("PRO FINISH") else tr("FREE FINISH")}}
    return page
  }
  private fun computer():Page {
    val page=Page("Computer",tr("Play on your computer."),tr("Install Controller+ for Mac, Windows or Linux from controller.plus/downloads. Scan its QR code, then play a game that takes a controller or game keys. Your phone can also be a button deck, trackpad or keyboard."))
    val deck=GameSurfaceView(context);deck.show(deckDemo());phone(page,deck).designHeight=402f
    return page
  }
  private fun together():Page {
    val page=Page("8 phones",tr("Play together."),tr("Everyone scans the same code. Games can give each phone a private screen: a secret role, a hand of cards or a drawing pad. Try the demo games at controller.plus/play."))
    val ticks=mutableListOf<(Double)->Unit>()
    val phones=listOf("brick","indigo","snow","afterglow").mapIndexed {i,skin->val p=pad(skin,tr("PLAYER {0}",i+1),tr("READY")).apply {animation=false};ticks.add(presser(p,.55+i*.07,i*.31));phone(page,p)}
    page.arrange={r->val w=(r.width()-dp(10f))/2;val h=(r.height()-dp(10f))/2
      phones.forEachIndexed {i,frame->val x=(i%2)*(w+dp(10f));val y=(i/2)*(h+dp(10f));val box=PhoneFrame.fit(RectF(x+dp(4f),y+dp(4f),x+w-dp(4f),y+h-dp(4f)));frame.place(box.left,box.top,box.width(),box.height())}}
    page.tick={t->ticks.forEach {it(t)}}
    return page
  }
  private fun proPage():Page {
    val page=Page("Pro",tr("Go Pro."),tr("Unlock more finishes, effects, Button sparks, sound packs and the Pro relay network. Pro also supports Controller+.")+if(pro)"\n\n"+tr("You have Pro. Thank you!")else "")
    val themes=PadTheme.all.filter {it.pro&&it.fx!=PadTheme.FX.NONE};val showcase=pad(themes.first().id,"PRO",tr("EVERY FINISH"));phone(page,showcase)
    var index=0;page.tick={t->val i=(t/2.6).toInt()%themes.size;if(i!=index){index=i;showcase.skinName=themes[i].id}}
    if(!pro)page.actions=listOf(key(tr("GET PRO")){onPro()})
    return page
  }
  private fun reference():Page = Page("Settings",tr("Settings help"),SettingsGuide.sections.joinToString("\n\n") {section->tr(section.title)+"\n\n"+section.items.joinToString("\n\n") {(name,description)->tr(name)+"\n"+tr(description)}}).apply {controllerOnly=true}
  override fun onAttachedToWindow(){super.onAttachedToWindow();post(step)}
  override fun onDetachedFromWindow(){removeCallbacks(step);super.onDetachedFromWindow()}
  override fun onWindowFocusChanged(hasWindowFocus:Boolean){super.onWindowFocusChanged(hasWindowFocus);removeCallbacks(step);if(hasWindowFocus)post(step)}

  companion object {
    /** The tour's own local deck; no computer action is sent. */
    fun deckDemo():JSONObject {
      val items=listOf(
        Triple("Mic off","mic-off","#ef4444"),Triple("Scene 1","camera","#3b82f6"),Triple("Scene 2","camera","#6366f1"),Triple("Clip","star","#f59e0b"),Triple("Chat","chat","#8b5cf6"),
        Triple("Play","play","#22b46b"),Triple("Next","skip-next","#22b46b"),Triple("Vol -","volume-down","#f97316"),Triple("Vol +","volume-up","#f97316"),Triple("Sound","speaker","#ec4899"),
        Triple("Steam","gamepad","#66c0f4"),Triple("New tab","tab","#14b8a6"),Triple("Reload","refresh","#14b8a6"),Triple("Like","heart","#d946ef"),Triple("Desktop","home","#64748b"))
      val keys=JSONArray(items.mapIndexed {i,(label,icon,color)->JSONObject().put("id",('a'+i).toString()).put("label",label).put("icon",icon).put("color",color).put("fill",true).put("event","deck-key")})
      val surface=JSONObject().put("v",1).put("id","guide-deck").put("root",JSONObject().put("type","column").put("children",JSONArray()
        .put(JSONObject().put("type","lcd").put("size",86).put("title","Stream deck").put("text","Live").put("sub","Your keys, your apps"))
        .put(JSONObject().put("type","keys").put("shape","screen").put("columns",5).put("keys",keys))))
      return JSONObject().put("kind","surface").put("surface",surface)
    }
  }
}
