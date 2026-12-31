package controller.plus

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.view.*
import android.widget.*
import kotlin.math.*

/** A real key, including its pressed state and accessible text. No platform button skin. */
class ControllerKey(context: Context, label: String, private val accent: Int = Colors.hex("#514c59")) : Button(context) {
  private val d = resources.displayMetrics.density
  internal var remoteFace=false
  internal var practice=false
    set(value) {if (value != field) { field=value; invalidate() }}
  internal enum class Leave { BACK, DISCONNECT }
  internal var leave: Leave? = null
    set(value) {if(field!=value){field=value;invalidate()}}
  /** The Remote's SCAN QR before a game: lime, as SELECT is on the other controllers. */
  internal var scans=false
    set(value) {if(field!=value){field=value;invalidate()}}
  var moldedPill=false
    set(value) {
      field=value
      if(value) {typeface=Fonts.pixel(true);letterSpacing=0f;maxLines=1;setPadding((2*d).toInt(),0,(2*d).toInt(),0)}
      updateInk();invalidate()
    }
  /** The text size last asked for, in pixels: the largest a fitted label may print. */
  private var asked=0f
  /** On: the label prints on one line at its asked size or smaller, its ink shrunk evenly to sit
   *  inside the face clear of its round ends ([labelRoom]), in every language. Measured once per key
   *  size and text, never per frame. Off (the default) keeps the key's usual type. */
  internal var fitsFace=false
    set(value) {
      if(field==value)return
      field=value
      if(value){maxLines=1;setAutoSizeTextTypeWithDefaults(AUTO_SIZE_TEXT_TYPE_NONE)}
      fitted=null;requestLayout();invalidate()
    }
  private var fitted:Triple<String,Int,Int>?=null
  override fun onMeasure(widthSpec:Int,heightSpec:Int) {
    if(fitsFace&&MeasureSpec.getMode(widthSpec)==MeasureSpec.EXACTLY&&MeasureSpec.getMode(heightSpec)==MeasureSpec.EXACTLY)
      fitLabel(MeasureSpec.getSize(widthSpec),MeasureSpec.getSize(heightSpec))
    super.onMeasure(widthSpec,heightSpec)
  }
  private fun fitLabel(w:Int,h:Int) {
    val words=text.toString();val key=Triple(words+"|"+asked,w,h)
    if(key==fitted||asked<=0f||w<=0||h<=0)return
    fitted=key
    val probe=android.text.TextPaint(paint).apply{textSize=asked}
    val ink=RectF().also{b->Path().also{probe.getTextPath(words,0,words.length,0f,0f,it)}.computeBounds(b,true)}
    val room=labelRoom(w/d,h/d,moldedPill)
    val size=asked*Pen.shrinkToFit(ink.width(),ink.height(),room.x*d,room.y*d)
    if(abs(textSize-size)>.01f)super.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size)
  }
  private fun updateInk() {if(moldedPill)setTextColor(Colors.hex(if(isSelected)"#203323" else "#f4edde"))}
  override fun drawableStateChanged() {super.drawableStateChanged();updateInk();invalidate()}
  init {
    text=label; isAllCaps=false; typeface=Fonts.pixel(false); textSize=10f
    gravity=Gravity.CENTER; setTextColor(Colors.hex("#f4edde"))
    background=null; stateListAnimator=null; minWidth=0; minimumWidth=0; minHeight=0; minimumHeight=0
    setPadding((5*d).toInt(),0,(5*d).toInt(),0); maxLines=2
    setLayerType(LAYER_TYPE_SOFTWARE,null)
  }
  override fun onDraw(c:Canvas) {
    if(remoteFace) {
      c.save();c.scale(d,d);c.translate(3f,3f);RemoteFacePaint.pill(c,width/d-6,height/d-9,text.toString(),isSelected,isPressed,leave,scans,practice);c.restore();return
    }
    val pen=Pen(Matrix().apply {setScale(d,d)},d)
    val w=width/d; val h=height/d
    Kit.recess(c,pen,Kit.rect(RectF(1f,1f,w-1,h-1),if(moldedPill)h/2 else min(15f,h/2)),Colors.hex(if(moldedPill)"#34313a" else "#a19b99"),.5f)
    val dy=if(isPressed)2f else 0f
    val faceRect=if(moldedPill)RectF(4f,3f+dy,w-4,h-6+dy)else RectF(5f,4f+dy,w-5,h-7+dy)
    val face=Kit.rect(faceRect,if(moldedPill)h/2 else min(11f,h/2))
    val color=if(isSelected)Colors.mix(accent,Colors.hex("#e9c269"),.75f)else accent
    Kit.rubber(c,pen,face,if(isEnabled)color else Colors.mix(color,Colors.hex("#a19b99"),.5f),isPressed)
    pen.stroke(c,face,Colors.alpha(Color.BLACK,.25f),.8f)
    c.save();c.translate(0f,dy*d-1*d);super.onDraw(c);c.restore()
  }
  // A desktop key can still move when its command is blocked. Consume the whole
  // contact locally, even if the system enables this view before the finger lifts.
  private var localPress = false
  private var touchFeedback = false
  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
      localPress = !isEnabled
      PressFeedback.press(context, Haptics.Kind.SMALL)
      touchFeedback = true
      if (localPress) isPressed = true
    }
    if (!localPress) {
      val handled = super.onTouchEvent(event)
      // Button may post performClick from ACTION_UP. Let the posted click consume this tap.
      if (event.actionMasked == MotionEvent.ACTION_UP) post { touchFeedback = false }
      if (event.actionMasked == MotionEvent.ACTION_CANCEL) touchFeedback = false
      return handled
    }
    if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
      isPressed = false
      localPress = false
      touchFeedback = false
    }
    return true
  }
  override fun performClick():Boolean {
    if (!isEnabled || localPress) return false
    if (!touchFeedback) PressFeedback.press(context,Haptics.Kind.SMALL)
    touchFeedback = false
    return super.performClick()
  }
  /** A translated word can be longer than the English the key was sized for: outside English the
   *  size set is the largest, and the key's two lines shrink the type until the word fits. English
   *  keeps its exact size. */
  override fun setTextSize(unit:Int,size:Float) {
    val px=android.util.TypedValue.applyDimension(unit,size,resources.displayMetrics)
    asked=px
    if(fitsFace){fitted=null;requestLayout();return}
    if(L10n.tag=="en")return super.setTextSize(unit,size)
    setAutoSizeTextTypeUniformWithConfiguration(max(1,(px*.5f).roundToInt()),max(2,px.roundToInt()),1,android.util.TypedValue.COMPLEX_UNIT_PX)
  }
  override fun onTextChanged(text:CharSequence?,start:Int,before:Int,after:Int) {
    super.onTextChanged(text,start,before,after)
    if(fitsFace){fitted=null;requestLayout()}
  }
  companion object {
    /** The room, in dp, a fitted label's ink may fill on a key [w] by [h] dp: the face onDraw paints
     *  (5 dp in at the sides, 4 above and 7 below; a molded pill 4, 3 and 6), less an end margin of
     *  13% of the face's width but at least its corner radius and 2 dp, never more than a quarter
     *  of the face; and 42% of the face's height. */
    fun labelRoom(w:Float,h:Float,molded:Boolean=false):P {
      val faceW=max(0f,w-if(molded)8f else 10f);val faceH=max(0f,h-if(molded)9f else 11f)
      val corner=if(molded)h/2 else min(11f,h/2)
      val end=min(faceW*.25f,max(faceW*.13f,corner+2f))
      return P(faceW-2*end,faceH*.42f)
    }
  }
}

/** Olive glass, a dark bezel, pixel type and an actual scrollable text viewport. */
class ControllerLCD(context:Context, editable:Boolean=false) : FrameLayout(context) {
  private val d=resources.displayMetrics.density
  private var ink=Colors.hex("#263721")
  private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
  private val column=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL}
  private val heading=TextView(context).apply {
    typeface=Fonts.pixel(true);textSize=10f;setTextColor(Colors.hex("#b6c69a"))
    gravity=Gravity.CENTER_VERTICAL;setPadding(dp(9),0,dp(9),0);setBackgroundColor(ink);maxLines=1
  }
  val words:TextView=if(editable)EditText(context).apply {
    inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    showSoftInputOnFocus=false;setSelectAllOnFocus(false)
    background=null;setHorizontallyScrolling(false)
  } else TextView(context)
  /** [show] is writing the page: what changes then is not typed. */
  private var showing=false
  init {
    // The app's own words in its language's letter forms whatever the phone's first language is
    // (Turkish dots its small i); English runs are marked by the page ([show]).
    if(L10n.marksLetterForms){heading.textLocale=L10n.locale;words.textLocale=L10n.locale}
    // The glass reads in the app's language wherever it sits: the guide's and the scanner's are in
    // layouts that keep the hardware's own left and right.
    column.followLanguage()
    // A line that is only an address or a number starts at the page's side, like the lines around it.
    if(L10n.rtl)for(v in listOf(heading,words))v.textAlignment=View.TEXT_ALIGNMENT_VIEW_START
    // What the person types follows the app's language, even typed inside an English run (a name,
    // the report's details): they type in their own.
    if(editable)words.addTextChangedListener(object:android.text.TextWatcher {
      private var typed:IntRange?=null
      override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
      override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){typed=if(showing||count<=0)null else start until start+count}
      override fun afterTextChanged(s:android.text.Editable){typed?.let{L10n.typedInTheLanguage(s,it)};typed=null}
    })
  }
  val scroll=ScrollView(context).apply {isFillViewport=true;isVerticalScrollBarEnabled=false;overScrollMode=OVER_SCROLL_NEVER;clipToPadding=true}
  var title=""
    set(value){field=value;heading.text=value;heading.contentDescription=value}
  /** The app's own words (English names and addresses in them aside: see [show]). */
  var text:String
    get()=words.text.toString()
    set(value){show(listOf(L10n.Part(value,true)))}
  private var shownParts=listOf<L10n.Part>()
  /**
   * The app's own words and English as written (a support log, a name, a game's or computer's
   * words), in order: in Turkish the pixel face dots the small i of the app's words only. Copied
   * or mailed text is the text as written.
   */
  fun show(parts:List<L10n.Part>) {
    val whole=parts.joinToString("") {it.text}
    if(text==whole&&parts==shownParts)return
    shownParts=parts
    showing=true;try{words.text=L10n.pixelPage(parts)}finally{showing=false}
    if(!keepReadingPosition)scroll.scrollTo(0,0)
  }
  /** The words in capitals as the paged glass shows them: the app's in its language's capitals, a
   *  computer's or game's in English ones. */
  private val shownCapitals get()=if(shownParts.joinToString("") {it.text}!=text)L10n.upper(text) else L10n.upper(shownParts)
  var keepReadingPosition=false
  internal val noticeReader=NoticeReader()
  private val pageNotice=Runnable {invalidate()}
  var onDetails:()->Unit={}
  fun activateReadout(){if(!noticeReader.advance())onDetails();invalidate()}
  var paged=false
    set(value){field=value;column.visibility=if(value)INVISIBLE else VISIBLE;isClickable=value;invalidate()}
  var style=LCDScreen.Style(Colors.hex("#a9b88d"),ink,false)
    set(value) {
      if(field==value)return
      field=value;ink=value.ink
      heading.setBackgroundColor(ink);heading.setTextColor(value.back);words.setTextColor(ink)
      column.background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(Colors.shade(value.back,.08f),Colors.shade(value.back,-.04f))).apply {cornerRadius=dp(6).toFloat()}
      words.setShadowLayer(if(value.glow)3*d else 0f,0f,0f,ink)
      invalidate()
    }
  init {
    setWillNotDraw(false);dp(RIM.toInt()).let{setPadding(it,it,it,it)};clipToOutline=true
    background=GradientDrawable().apply {setColor(Colors.hex("#45434b"));cornerRadius=dp(13).toFloat()}
    column.background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(Colors.hex("#bac7a1"),Colors.hex("#a4b587"))).apply {cornerRadius=dp(6).toFloat()}
    words.apply {
      typeface=Fonts.pixel(false);textSize=11f;setTextColor(ink);gravity=Gravity.TOP
      includeFontPadding=false
      minWidth=dp(480);maxWidth=dp(480)
      setPadding(dp(10),dp(9),dp(10),dp(10));setLineSpacing(dp(3).toFloat(),1f)
    }
    // On a wide screen the lines keep a readable length and start under their heading.
    scroll.addView(words,FrameLayout.LayoutParams(-2,-2).apply {gravity=Gravity.TOP or Gravity.START})
    column.addView(heading,LinearLayout.LayoutParams(-1,dp(25)))
    column.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
    addView(column,LayoutParams(-1,-1))
    setOnClickListener {if(paged)activateReadout()}
  }
  private fun dp(n:Int)=(n*d).roundToInt()
  /** A drawing on the glass in place of a heading and words. */
  fun picture(view:View){column.removeAllViews();column.addView(view,LinearLayout.LayoutParams(-1,-1))}
  fun compact(value:Boolean=true,bodySize:Float=if(value)9f else 11f){
    heading.textSize=if(value)8f else 10f;heading.layoutParams.height=dp(if(value)18 else 25)
    words.textSize=bodySize
    words.setPadding(dp(if(value)8 else 10),dp(if(value)5 else 9),dp(if(value)8 else 10),dp(if(value)6 else 10))
    words.setLineSpacing(dp(if(value)2 else 3).toFloat(),1f)
  }
  override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
    super.onLayout(changed,l,t,r,b)
    if(paged)return
    // A resting screen shows whole lines; the spare pixels stay as a small glass margin.
    val layout=words.layout?:return
    if(layout.height+words.paddingTop+words.paddingBottom<=scroll.height)return
    val last=(0 until layout.lineCount).lastOrNull {words.paddingTop+layout.getLineBottom(it)<=scroll.height}?:0
    // Bottom padding belongs to the end of the document, not every visible page. Adding it
    // here exposed the top of the next line in a long notice.
    val h=min(scroll.height,words.paddingTop+layout.getLineBottom(last))
    scroll.measure(MeasureSpec.makeMeasureSpec(scroll.width,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(max(1,h),MeasureSpec.EXACTLY))
    scroll.layout(scroll.left,scroll.top,scroll.right,scroll.top+h)
  }
  fun move(direction:Int) {
    if(paged){noticeReader.advance(direction);invalidate();return}
    val line=max(1,words.lineHeight)
    val rows=max(1,(scroll.height-words.paddingTop-words.paddingBottom)/line-1)
    scroll.smoothScrollTo(0,max(0,(scroll.scrollY.toFloat()/line).roundToInt()+rows*direction)*line)
  }
  override fun dispatchDraw(c:Canvas) {
    super.dispatchDraw(c)
    // All text and all scan lines remain inside the glass, including when it scrolls.
    val r=RectF(paddingLeft.toFloat(),paddingTop.toFloat(),(width-paddingRight).toFloat(),(height-paddingBottom).toFloat())
    if(paged) {
      val badge=title.substringBefore(" · ").takeIf {it.matches(Regex("[A-Z][0-9]{1,3}"))}
      noticeReader.show(shownCapitals,badge)
      paint.color=style.back;c.drawRoundRect(r,6*d,6*d,paint)
      NoticeGlass.draw(c,r,noticeReader,style,d)
      contentDescription="$title. $text. ${noticeReader.actionLabel}"
      removeCallbacks(pageNotice)
      if(isShown&&hasWindowFocus())noticeReader.nextDelay(android.os.SystemClock.uptimeMillis())?.let {postDelayed(pageNotice,it)}
    }
    c.save();c.clipPath(Kit.rect(r,6*d))
    paint.color=Colors.alpha(ink,.055f)
    var y=r.top;while(y<r.bottom){c.drawRect(r.left,y,r.right,y+.5f*d,paint);y+=3*d}
    paint.shader=LinearGradient(r.left,r.top,r.right,r.bottom,intArrayOf(Colors.alpha(Color.WHITE,.08f),Color.TRANSPARENT,Colors.alpha(Color.WHITE,.035f)),null,Shader.TileMode.CLAMP)
    c.drawRect(r,paint);paint.shader=null
    paint.color=Colors.alpha(Color.BLACK,.12f);c.drawRect(r.left,r.top,r.right,r.top+2*d,paint)
    c.restore()
  }
  override fun onDetachedFromWindow(){removeCallbacks(pageNotice);noticeReader.pause();super.onDetachedFromWindow()}
  override fun onWindowFocusChanged(hasWindowFocus:Boolean){super.onWindowFocusChanged(hasWindowFocus);if(!hasWindowFocus){removeCallbacks(pageNotice);noticeReader.pause()}else invalidate()}
  companion object {
    /** The dark frame around the glass, in dp. */
    const val RIM=7f
  }
}

/** The Remote's second screen. It owns its touch gestures, independently of the aim glass. */
class RemoteReadout(context:Context) : FrameLayout(context) {
  var leftHand=false
    set(value){if(field!=value){field=value;requestLayout()}}
  val lcd=ControllerLCD(context).apply {compact();paged=true}
  val up=ControllerKey(context,"▲").apply {contentDescription=tr("Scroll notice up");setOnClickListener {lcd.move(-1)}}
  val down=ControllerKey(context,"▼").apply {contentDescription=tr("Scroll notice down");setOnClickListener {lcd.move(1)}}
  init {addView(lcd);addView(up);addView(down)}
  override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
    val d=resources.displayMetrics.density;val key=(44*d).toInt();val gap=(6*d).toInt()
    fun place(v:View,x:Int,y:Int,w:Int,h:Int){v.measure(MeasureSpec.makeMeasureSpec(max(1,w),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(max(1,h),MeasureSpec.EXACTLY));v.layout(x,y,x+w,y+h)}
    val keys=if(leftHand)0 else width-key
    place(lcd,if(leftHand)key+gap else 0,0,width-key-gap,height)
    place(up,keys,0,key,height/2);place(down,keys,height/2,key,height-height/2)
  }
}

/** A page's words read in the app's language: its blocks start at that side, and in a right-to-left
 *  language a line with any of its letters runs that way even when it begins with a Latin word
 *  ([L10n.line]). The controllers draw their own fixed hardware layout. */
internal fun View.followLanguage() {
  layoutDirection=if(L10n.rtl)View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
  textDirection=if(L10n.rtl)View.TEXT_DIRECTION_ANY_RTL else View.TEXT_DIRECTION_INHERIT
}

/** A controller console for help, diagnostics and a report. The Dialog supplies focus and Back;
 * every visible part, including the editor's keyboard, is drawn in the controller's materials.
 * With a [picture] the words stand in the window over it and the keys beside it ([ComputerPage]). */
class ControllerPanel(activity:Activity,title:String,body:String,editable:Boolean=false,private val picture:View?=null) {
  /** [ink] is the word's own colour on a key that is not dark: such a key's word is bold, as GO's. */
  data class Action(val title:String,val color:Int=Colors.hex("#514c59"),val enabled:Boolean=true,val ink:Int?=null,val run:()->Unit) {
    /** The key that goes ahead (Play, Save, OK): the controller's green, so it stands out from the rest. */
    companion object { val GO=Colors.hex("#1f883d") }
  }
  val dialog=Dialog(activity,android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
  val lcd=ControllerLCD(activity,editable).apply {
    this.title=title;text=body
    if(activity.resources.configuration.smallestScreenWidthDp>=600)words.textSize=13f
  }
  val note=ControllerLCD(activity).apply {compact();visibility=View.GONE}
  private val up=ControllerKey(activity,"▲").apply {contentDescription=tr("Scroll up");setOnClickListener {lcd.move(-1)}}
  private val down=ControllerKey(activity,"▼").apply {contentDescription=tr("Scroll down");setOnClickListener {lcd.move(1)}}
  private var actions=listOf<ControllerKey>()
  private var keyboard:ControllerKeyboard?=null
  private var noteBody=""
  /** The page with the way to a computer. */
  internal val pictured get()=picture!=null
  val view=object:FrameLayout(activity) {
    private val d=resources.displayMetrics.density
    private var shell=RectF()
    init {setBackgroundColor(Color.BLACK);setWillNotDraw(false);setLayerType(View.LAYER_TYPE_SOFTWARE,null)}
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
      val safe=if(Build.VERSION.SDK_INT>=30)rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()) else null
      if(picture!=null) {
        val g=ComputerPage.of(width/d,height/d,(safe?.left?:0)/d,(safe?.top?:0)/d,(safe?.right?:0)/d,(safe?.bottom?:0)/d,actions.size)
        shell=g.body.rectF()
        for((v,box) in listOf(note to g.header,lcd to g.picture)+actions.zip(g.keys))put(v,box.left,box.top,box.width(),box.height())
        return
      }
      val x=max(12f,(safe?.left?:0)/d);val right=width/d-max(12f,(safe?.right?:0)/d)
      val top=max(12f,(safe?.top?:0)/d);val bottom=height/d-max(12f,(safe?.bottom?:0)/d)
      val w=min(right-x,if(width>height)960f else 560f);val h=min(bottom-top,1040f)
      shell=RectF((x+right-w)/2,(top+bottom-h)/2,(x+right+w)/2,(top+bottom+h)/2)
      val inset=if(w<360)16f else 24f;val left=shell.left+inset;val end=shell.right-inset
      val gap=if(h<400)8f else 12f
      val landscape=w>h
      val columns=if(landscape)min(5,max(1,actions.size)) else min(2,max(1,actions.size))
      val rows=ceil(actions.size.toFloat()/columns).toInt()
      val actionTop=shell.bottom-28-rows*52-(rows-1).coerceAtLeast(0)*gap
      var screenTop=shell.top+inset
      if(note.visibility==VISIBLE) {
        note.text=if(h<360)noteBody.replace('\n',' ') else noteBody
        // The heading and at least two whole lines.
        val nh=if(h<360)68f else if(h<420)76f else 108f
        put(note,left,screenTop,end-left,nh);screenTop+=nh+gap
      }
      val contentBottom=actionTop-gap
      if(keyboard!=null&&landscape) {
        val split=left+(end-left)*.42f
        display(left,screenTop,split-gap,contentBottom)
        val kh=min(320f,contentBottom-screenTop)
        put(keyboard!!,split+gap,screenTop+(contentBottom-screenTop-kh)/2,end-split-gap,kh)
      } else {
        val kh=if(keyboard==null)0f else min(250f,max(130f,h*.35f))
        val screenBottom=contentBottom-kh-(if(kh>0)gap else 0f)
        display(left,screenTop,end,screenBottom)
        keyboard?.let {put(it,left,screenBottom+gap,end-left,kh)}
      }
      val kw=(end-left-(columns-1)*gap)/columns
      actions.forEachIndexed { i,key ->put(key,left+(i%columns)*(kw+gap),actionTop+(i/columns)*(52+gap),kw,52f)}
    }
    private fun display(left:Float,top:Float,right:Float,bottom:Float) {
      val h=bottom-top
      if(h>=104) {
        put(lcd,left,top,right-left-56,h)
        val y=(top+bottom)/2-52
        put(up,right-44,y,44f,48f);put(down,right-44,y+56,44f,48f)
      } else {
        put(lcd,left,top,right-left-108,h)
        val y=(top+bottom)/2-24
        put(up,right-96,y,44f,48f);put(down,right-44,y,44f,48f)
      }
    }
    private fun put(v:View,x:Float,y:Float,w:Float,h:Float){val a=(x*d).roundToInt();val b=(y*d).roundToInt();val ww=max(1,(w*d).roundToInt());val hh=max(1,(h*d).roundToInt());v.measure(MeasureSpec.makeMeasureSpec(ww,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(hh,MeasureSpec.EXACTLY));v.layout(a,b,a+ww,b+hh)}
    override fun onDraw(c:Canvas) {
      val pen=Pen(Matrix().apply {setScale(d,d)},d)
      val path=Kit.rect(shell,if(shell.width()>shell.height())46f else 38f)
      Kit.body(c,pen,path,PadTheme.classic)
      pen.stroke(c,path,Colors.alpha(Color.WHITE,.48f),1.3f)
      val brand=Pen.glyphs("CONTROLLER+",Fonts.keycap(false),8f,shell.centerX(),shell.bottom-13)
      Kit.deboss(c,pen,brand,Colors.hex("#716b70"),true)
      for(x in listOf(shell.left+10,shell.right-10)) {
        val line=Path().apply {moveTo(x,shell.top+shell.height()*.35f);lineTo(x,shell.bottom-shell.height()*.24f)}
        pen.stroke(c,line,Colors.alpha(Color.BLACK,.1f),1f)
      }
    }
  }
  init {
    view.addView(lcd);view.addView(note)
    if(picture==null){view.addView(up);view.addView(down)}else{lcd.picture(picture);note(title,body)}
    dialog.setContentView(view)
    // Words read in the app's language direction; the console's shape stays as built.
    view.followLanguage()
    dialog.window?.apply {
      setBackgroundDrawableResource(android.R.color.black)
      setWindowAnimations(0)
      setLayout(-1,-1);setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
      decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
  }
  fun actions(vararg values:Action) {
    actions.forEach {view.removeView(it)}
    actions=values.map {action->ControllerKey(view.context,action.title,action.color).apply {(if(action.color==Action.GO)Color.WHITE else action.ink)?.let{typeface=Fonts.pixel(true);setTextColor(it)};if(picture!=null){typeface=Fonts.pixel(true);textSize=13f;fitsFace=true};isEnabled=action.enabled;setOnClickListener {action.run()};view.addView(this)}}
    view.requestLayout()
  }
  fun note(title:String,text:String){noteBody=text;note.title=title;note.text=text;note.visibility=View.VISIBLE;view.requestLayout()}
  fun edit(digits:Boolean=false) {
    val editor=lcd.words as? EditText ?: return
    if(keyboard!=null){view.removeView(keyboard);keyboard=null} else {
      keyboard=ControllerKeyboard(view.context,editor,digits).also {view.addView(it)}
      editor.requestFocus();editor.setSelection(0)
    }
    view.requestLayout()
  }
  fun show():ControllerPanel {dialog.show();return this}
  fun close(){dialog.dismiss()}
}
