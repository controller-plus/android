package controller.plus

import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.WindowInsets
import android.view.MotionEvent
import android.view.ViewOutlineProvider
import kotlin.math.*

/** Sculpted 3DoF Remote. Only the motion glass redraws for sensor samples. */
/** The word on the Remote's VIEW key: DISCONNECT while the game of its room is gone. */
internal fun exitKeyWord(gameGone:Boolean)=if(gameGone)"DISCONNECT" else "VIEW"
/** [exitKeyWord] as the key shows it. */
internal fun exitKeyShown(gameGone:Boolean)=if(gameGone)tr("DISCONNECT") else tr("VIEW")
/** What a finished press on that key does. A press keeps the meaning it began with: "leave" or
 *  "page" when the key reads the same as when the finger came down, nothing ("") when the game
 *  went or came back in between. */
internal fun exitKeyPress(beganGone:Boolean,gameGone:Boolean)=if(beganGone!=gameGone)"" else if(gameGone)"leave" else "page"
class RemoteSurface(context: Context) : DrawnSurface(context) {
  override val mode = ControllerMode.REMOTE
  var config = RemoteConfig()
    set(value) { if(field != value) { reset(); field = value; clearSprites(); refreshGeometry(); redraw() } }
  var onCenter: () -> RemoteMotion.Result? = { null }
  var onMotion: () -> Unit = {}
  var onClosePractice: () -> Unit = {}
  var onPageChanged: (RemoteTelemetry.Page) -> Unit = {}
  var motionEnabled=false
    set(value) {field=value;aim.invalidate()}
  private var layout = RemoteLayout(390f,844f)
  internal val remoteLayout get() = layout
  private fun moldedKey(label:String)=ControllerKey(context,label).apply {moldedPill=true;remoteFace=true;setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,10f);isClickable=false;isFocusable=false;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
  private val centerButton=moldedKey(tr("CENTER"))
  private val menuButton=moldedKey(tr("MENU"))
  private val pageButton=moldedKey(tr("VIEW"))
  private val motionButton=moldedKey(tr("MOTION"))
  private var centerPointer:Int?=null
  private var centerFired=false
  private val centerHold=Runnable {
    if(centerPointer?.let {held[it]=="center"}==true && !centerFired) {centerFired=true;centerAim()}
  }
  /** The game is gone (its page was closed or reloaded) while the phone is still in its room.
   *  VIEW becomes the way out then, red and reading DISCONNECT, as SELECT does on the other
   *  controllers. CENTER stays CENTER: a Remote has its reset key in every state. */
  var disconnects=false
    set(value) {
      if(field==value)return
      field=value;showViewKey()
    }
  /** Before a game is joined VIEW is the SCAN QR key: lime, lit, with a ring that breathes, as
   *  SELECT is on the other controllers (Kaan, 18 Dec 2026). */
  override val scanning get() = scansOnSelect && !disconnects
  override fun scanChanged() = showViewKey()
  private fun showViewKey() {
    motionButton.practice=offersPractice
    motionButton.text=if(offersPractice)tr("PRACTICE") else tr("MOTION")
    pageButton.text=if(selectCloses)tr("BACK") else if(scanning)tr("SCAN QR") else exitKeyShown(disconnects)
    pageButton.leave = when {
      selectCloses -> ControllerKey.Leave.BACK
      disconnects -> ControllerKey.Leave.DISCONNECT
      else -> null
    }
    pageButton.scans=scanning
    invalidate();sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
  }
  var onScan: () -> Unit = {}
  override val scanPill: RectF get() = layout.pageKey.rect()
  /** The row's keys stand close together: a glow of 2 keeps the gaps beside its neighbours clear. */
  override val scanGlow get() = Kit.REMOTE_SCAN_GLOW
  /** Where SCAN QR sits, seen from the top LCD: under it, over the second key of the row. */
  override val scanToward: LCDPrompt.Toward get() {
    val g=glass
    return LCDPrompt.Toward.Down(((layout.pageKey.centerX()-g.left)/max(1f,g.width())).coerceIn(.1f,.9f))
  }
  /** What the VIEW key read when the finger came down on it. A press keeps the meaning it began
   *  with: one that began as VIEW never leaves the room, and one that began as DISCONNECT does
   *  nothing if the game came back before the finger lifted. */
  private var pageBegan=false
  // A real child target lets Android split held controls between fingers.
  private val controlsTouch=object:View(context) {
    override fun onTouchEvent(event:MotionEvent)=this@RemoteSurface.onTouchEvent(event)
  }.apply {importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
  private var primary:AppStatus?=null
  private var secondary:AppStatus?=null
  override val glass get() = layout.lcd.rect()
  private val controls = Controls()
  private val held = mutableMapOf<Int,String>()
  var receiving = false; private set
  internal val telemetry=RemoteTelemetry()
  internal val motionGlass=RemoteMotionGlass(context,telemetry)
  private val centreFeedback=RemoteCentreFeedback()
  var isDemonstration=false
    set(value) {field=value;motionGlass.isDemonstration=value;updateCentre(telemetry.current)}
  /** The game's Remote view says hold: "point": the phone is pointed at the screen like a TV
   *  remote, so no lamp, cue or tick asks for the upright pose. */
  var pointing=false
    set(value) {if(field!=value){field=value;motionGlass.pointing=value;screen.hidesCentre=value;updateCentre(telemetry.current)}}
  /** The game's line-up target (the Remote view's aimAt): the aim glass shows a person aiming at it. */
  var aimAt:DoubleArray?
    get()=motionGlass.aimAt
    set(value) {motionGlass.aimAt=value}
  private fun updateCentre(result:RemoteMotion.Result?) {
    val centre=result?.centre ?: RemoteCentre.evaluate(result?.motion,screen.centre.centred)
    screen.centre=if(isDemonstration)RemoteCentreResult() else centre
    val haptics=Haptics.get(context)
    if(centreFeedback.update(centre,result?.t,isDemonstration,haptics.enabled,pointing))haptics.play(Haptics.Kind.SMALL)
    motionGlass.centreCue=centreFeedback.cue
  }
  private val aim get()=motionGlass
  private val clearFlash=Runnable {aim.flash="";aim.invalidate()}
  init {
    contentDescription=tr("Remote controller");addPart(aim);addView(centerButton);addView(menuButton);addView(pageButton);addView(motionButton)
    addView(controlsTouch,0)
    setMotionEventSplittingEnabled(true)
    screen.keepsConnectionHeader=true
    screen.clipToOutline=true
    screen.outlineProvider=object:ViewOutlineProvider() {
      override fun getOutline(view:View,outline:Outline){outline.setRoundRect(0,0,view.width,view.height,7*density)}
    }
    themeChanged();updateReadout()
  }
  fun showStatus(value:AppStatus?,other:AppStatus?=null) {
    primary=value;secondary=other;updateReadout()
  }
  private val palette get()=theme.remotePalette
  override fun themeChanged(){
    screen.style=LCDScreen.Style(palette.lcdBack,palette.lcdInk,palette.lcdGlow)
    aim.usesCustomGlass=theme.sourceScreen!="finish:classic";aim.glassStyle=screen.style;aim.invalidate()
  }
  private fun updateReadout() {
    screen.remoteSummary=primary ?: secondary
    motionButton.isSelected=receiving
  }
  fun selectPage(page:RemoteTelemetry.Page) {telemetry.selectPage(page);aim.invalidate()}
  override fun fitForView(): ScreenFit {
    val insets = rootWindowInsets
    val safe = if(Build.VERSION.SDK_INT>=30) insets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.systemGestures()) else null
    val side = max(if(width>height)24f else 20f, max(safe?.left ?: 0,safe?.right ?: 0)/density)
    return ScreenFit(width/density,height/density,density,side,max(12f,(safe?.bottom ?: 0)/density))
  }
  override fun laidOut() {
    val safeTop=if(Build.VERSION.SDK_INT>=30)rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())?.top
      else if(Build.VERSION.SDK_INT>=28)rootWindowInsets?.displayCutout?.safeInsetTop else null
    val top=max(12f,(safeTop?:0)/density)
    layout=RemoteLayout(canvasW,canvasH,fit.side,top,canvasW-fit.side,canvasH-fit.bottom,config,if (selectCloses) scale else null)
  }
  override fun layoutParts() {
    // Config can change without a viewport change.
    laidOut()
    aim.visibility = if (selectCloses) INVISIBLE else VISIBLE
    motionButton.visibility = aim.visibility
    screen.clipToOutline = !selectCloses
    val r=layout.aim.rect().apply { inset(7f,7f); mapping.mapRect(this) }
    place(aim,r.left.toInt(),r.top.toInt(),r.width().toInt(),r.height().toInt())
    for((part,box) in listOf(centerButton to layout.centerKey,menuButton to layout.menuKey,pageButton to layout.pageKey,motionButton to layout.motionKey)) {
      val key=box.rect().apply {inset(-3f,-3f);bottom+=3f;mapping.mapRect(this)}
      place(part,key.left.roundToInt(),key.top.roundToInt(),key.width().roundToInt(),key.height().roundToInt())
    }
    place(controlsTouch,0,0,width,height)
    updateReadout()
  }
  override fun onInterceptTouchEvent(ev:MotionEvent)=false
  internal fun deckPath():Path {
    // The raised deck stays inside the painted mould, including its six-dp rim.
    val shell=Path();Paint().apply {style=Paint.Style.FILL_AND_STROKE;strokeWidth=6f}.getFillPath(shellPath(),shell)
    return Kit.rect(layout.deck.rect(),layout.deckRadius).apply {op(shell,Path.Op.INTERSECT)}
  }
  internal fun shellPath():Path {
    val l=layout;val x=l.left;val y=l.top
    return Path().apply {
      RemoteLayout.outline(l.w,l.h).forEachIndexed {i,p->when(p.size) {
        2->if(i==0)moveTo(x+p[0],y+p[1])else lineTo(x+p[0],y+p[1])
        4->quadTo(x+p[0],y+p[1],x+p[2],y+p[3])
        else->cubicTo(x+p[0],y+p[1],x+p[2],y+p[3],x+p[4],y+p[5])
      }}
      close()
    }
  }
  override val bodyPaths get() = listOf(shellPath())
  /** The mould as painted, with its six-dp rim and the half dp its antialiased outer edge reaches. */
  override val glowPaths get() = listOf(Path().also { Paint().apply { style = Paint.Style.FILL_AND_STROKE; strokeWidth = 7f }.getFillPath(shellPath(), it) })
  override val glowShape: Any get() = layout
  /** One glow point is one unit of the Remote's own layout scale. */
  override val glowUnit: Float get() = layout.scale
  override val glowCut get() = glowPaths
  override fun paintBodyShells(c: Canvas, pen: Pen) {
    val shell=shellPath();RemoteFacePaint.shell(c,pen,layout,shell,palette);LookMaterial.paint(c,pen,shell,theme)
    // The light rim where a dark shell would meet the glow (LookColour), in the Remote's own scale.
    val span=RectF().also {shell.computeBounds(it,true)}
    LookColour.paintRim(c,pen,listOf(shell),theme,span.top,span.bottom,layout.scale)
  }
  override fun paintBodyFittings(c: Canvas, pen: Pen) {
      RemoteFacePaint.deck(c,pen,layout,deckPath(),palette)
      // The stick, as every controller draws it: a well moulded into the plastic.
      if(config.stick)Kit.recess(c,pen,Kit.circle(layout.rest.x,layout.rest.y,layout.stickRadius),palette.dpadRecess,1.2f)
      RemoteFacePaint.bezel(c,pen,glass.apply {inset(-7f,-7f)},palette.bezel)
      if (!selectCloses) RemoteFacePaint.bezel(c,pen,layout.aim.rect(),palette.bezel)
      val footer=layout.bottom-layout.deck.bottom
      val mid=if(layout.wide)layout.deck.centerX()else (layout.left+layout.right)/2
      pen.fillPath(c,Pen.glyphs("CONTROLLER+",Fonts.keycap(false),9f,mid,layout.bottom-16.5f,.45f),if(theme.mixed || "body" in theme.ownColours)theme.print else Colors.hex("#77716f"))
      if(!layout.wide&&footer>=72) {
        val ribs=Kit.rect(RectF(layout.left+57*layout.scale,layout.bottom-64,layout.right-57*layout.scale,layout.bottom-36),14f)
        c.save();c.clipPath(pen.dev(ribs))
        for(i in 0..4) {
          val yy=layout.bottom-64+i*7
          val opacity=if(i==0||i==4).25f else if(i==1||i==3).7f else 1f
          pen.fillPath(c,Kit.rect(RectF(layout.left,yy,layout.right,yy+1),0f),Colors.alpha(Colors.hex("#77716b"),.15f*opacity))
          pen.fillPath(c,Kit.rect(RectF(layout.left,yy+1,layout.right,yy+2),0f),Colors.alpha(Colors.hex("#f2eae3"),.267f*opacity))
        }
        c.restore()
      }
  }
  override fun onDraw(c: Canvas) {
    val pen=Pen(mapping,scale)
    super.onDraw(c)
    drawSprite(c,sprite("remote-fittings",RectF(0f,0f,canvasW,canvasH),0f) { cv,p -> paintBodyFittings(cv,p) })
    drawPressLight(c)
    drawScanRing(c)
    if (!selectCloses) {
      val lamp=RectF(glass.right-4,glass.top+3,glass.right+1,glass.top+10)
      Kit.lamp(c,pen,lamp,light.color,light!=ControllerPad.Light.OFF,false)
    }
    key(c,layout.a,layout.aRadius,0)
    if(config.buttons==2) key(c,layout.b,layout.bRadius,1)
    if(config.stick) {
      // ...and a dark cap with a dished top and a ring of ridges for the thumb (as ControllerPad's
      // paintStickCap). It moves as far as its well lets it.
      val at=layout.rest; val r=layout.stickRadius
      val x=at.x+(controls.axes[0]*r*.4).toFloat(); val y=at.y+(controls.axes[1]*r*.4).toFloat()
      val down=held.containsValue("stick")
      drawSprite(c,sprite("stick-$down",RectF(at.x-r,at.y-r,at.x+r,at.y+r),18f,slot="stick",keep=2) {canvas,p ->
        val cr=r*.62f;val cap=Kit.circle(at.x,at.y,cr);val s=palette.stick
        p.drop(canvas,cap,0f,cr*.16f,cr*.22f,Colors.alpha(Color.BLACK,.6f))
        p.radial(canvas,cap,intArrayOf(Colors.shade(s,1.2f),Colors.shade(s,.3f),s),at.x-cr*.25f,at.y-cr*.35f,cr*1.3f)
        val dish=Kit.circle(at.x,at.y,cr*.7f)
        p.radial(canvas,dish,intArrayOf(Colors.shade(s,-.3f),Colors.shade(s,.6f)),at.x,at.y-cr*.1f,cr*.75f)
        p.inner(canvas,dish,0f,3f,4f,Colors.alpha(Color.BLACK,.7f))
        val ridges=Path()
        for(k in 0 until 24){val a=k*PI/12;ridges.moveTo(at.x+cos(a).toFloat()*cr*.74f,at.y+sin(a).toFloat()*cr*.74f);ridges.lineTo(at.x+cos(a).toFloat()*cr*.94f,at.y+sin(a).toFloat()*cr*.94f)}
        p.stroke(canvas,ridges,Colors.alpha(Color.WHITE,.1f),1.4f)
        palette.stickRim?.let {p.stroke(canvas,cap,it,2.5f)}
        if(down)Kit.heldLight(canvas,p,cap,s)
      },(x-at.x)*scale,(y-at.y)*scale)
    }
  }
  /** The key's own name: what the game calls it, or A (the main key) and B. */
  private fun keyLabel(index:Int)=config.labels.getOrElse(index){if(index==0)"A" else "B"}
  /** What the main key (0) and the second key (1) show. With shapes shown, a key that carries A
   *  or B is drawn as Cross or Circle; a game's own word stays as written. */
  fun keyLegend(index:Int)=FaceLegend.of(keyLabel(index),labelSet)
  /** The key that plays on the last computer from the home: the main key, A or Cross, whatever the
   *  letters setting (the Remote's keys are A and B for both letter choices). */
  override val playKey: LCDKey get() = RemoteFacePaint.slot(0).let { LCDKey(palette.buttons[it], palette.labels[it], keyLegend(0)) }
  private fun key(c:Canvas,at:P,r:Float,index:Int) {
    val label=keyLabel(index);val shape=keyLegend(index).shape
    val down=controls.buttons[index]>0
    drawSprite(c,sprite("key-$index-$down",RectF(at.x-r,at.y-r,at.x+r,at.y+r),24*layout.scale,slot="key-$index",keep=2) {canvas,pen->drawKey(canvas,pen,at,r,index,label,shape,down)})
  }
  private fun drawKey(c:Canvas,pen:Pen,at:P,r:Float,index:Int,label:String,shape:FaceShape?,down:Boolean) {
    RemoteFacePaint.face(c,pen,at,r,layout.scale,index,label,down,palette,shape,legendsHidden)
  }
  val handlingTouch get() = inputAt != null

  fun sample(result: RemoteMotion.Result?) {
    val active=result!=null
    if(active!=receiving) { receiving=active;updateReadout(); invalidate() }
    updateCentre(result)
    telemetry.sample(result)
    controls.motion=result?.motion
    if(result!=null) {
      controls.axes[2]=result.pointer[0]; controls.axes[3]=result.pointer[1]; controls.at=result.t
      aim.pointer=doubleArrayOf(controls.axes[2],controls.axes[3]);aim.invalidate(); onInput(controls.copy())
    } else {
      if (held.containsValue("aim")) return
      controls.axes[2]=0.0;controls.axes[3]=0.0;aim.pointer=DoubleArray(2)
      aim.invalidate();controls.at=SystemClock.uptimeMillis().toDouble();onInput(controls.copy()) }
  }
  fun gesture(event:RemoteMotion.Event) {
    if(event.name!="swing")return
    aim.flash=tr("SWING {0}%",((event.payload["power"] as Double)*100).roundToInt())
    aim.removeCallbacks(clearFlash); aim.postDelayed(clearFlash,350); aim.invalidate()
  }
  private fun emit() { controls.at=inputAt ?: SystemClock.uptimeMillis().toDouble(); onInput(controls.copy()); invalidate() }
  override fun recenter() {
    PressFeedback.press(context,Haptics.Kind.SMALL)
    centerAim()
  }
  private fun centerAim() {
    val result=onCenter()
    if (selectCloses) return
    controls.axes[2]=0.0;controls.axes[3]=0.0;controls.motion=result?.motion
    updateCentre(result)
    telemetry.sample(result);receiving=result!=null
    aim.pointer=DoubleArray(2);aim.flash=""
    aim.removeCallbacks(clearFlash);aim.postDelayed(clearFlash,350)
    updateReadout();aim.invalidate();emit()
  }
  fun showMotionState(code:String?) {if(aim.offCode!=code){aim.offCode=code;updateReadout();aim.invalidate()}}
  private fun nextPage() {
    telemetry.nextPage();onPageChanged(telemetry.page);aim.invalidate()
    sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
  }

  override fun motion(g:DeviceGravity,time:Double) {}
  override fun reset() { removeCallbacks(centerHold);centerPointer=null;centerFired=false;held.clear();centerButton.isPressed=false;menuButton.isPressed=false;pageButton.isPressed=false;motionButton.isPressed=false;telemetry.sample(null);aim.flash="";aim.removeCallbacks(clearFlash);controls.axes.fill(0.0);controls.buttons.fill(0.0);controls.motion=null;receiving=false;updateCentre(null);updateReadout();emit();aim.invalidate() }
  private fun near(p:P,at:P,r:Float) = hypot(p.x-at.x,p.y-at.y)<=max(22f,r+10*layout.scale)
  override fun touchDown(id:Int,p:P) {
    when {
      near(p,layout.a,layout.aRadius) -> held[id]="a"
      config.buttons==2 && near(p,layout.b,layout.bRadius) -> held[id]="b"
      // A touch anywhere in the corner of a stick that sits apart takes it.
      config.stick && (near(p,layout.rest,layout.stickRadius) || layout.pad?.contains(p)==true) && !held.containsValue("stick") -> held[id]="stick"
      layout.centerKey.contains(p) && centerPointer==null -> {
        PressFeedback.press(context,Haptics.Kind.SMALL);held[id]="center";centerPointer=id;centerFired=false;centerButton.isPressed=true;postDelayed(centerHold,500);return
      }
      layout.pageKey.contains(p) -> {PressFeedback.press(context,Haptics.Kind.SMALL);held[id]="page";pageBegan=disconnects;pageButton.isPressed=true;return}
      !selectCloses && layout.motionKey.contains(p) -> {PressFeedback.press(context,Haptics.Kind.SMALL);held[id]="motion";motionButton.isPressed=true;return}
      layout.menuKey.contains(p) -> {PressFeedback.press(context,Haptics.Kind.SMALL);held[id]="menu";menuButton.isPressed=true;return}
      !selectCloses && !receiving && layout.aim.contains(p) && !held.containsValue("aim") -> held[id]="aim"
      else -> return // No touch begins on the body: palm rejection.
    }
    if(held[id] in listOf("a","b")) {
      PressFeedback.press(context,Haptics.Kind.BUTTON)
      val first = held[id] == "a"
      pixelBurst(if(first)layout.a else layout.b,theme.buttons[RemoteFacePaint.slot(if(first)0 else 1)])
    }
    updateButtons();touchMove(id,p)
  }
  override fun draws(index:Int) = index==0 || index==1 && config.buttons==2
  override fun printedName(index:Int) = keyLegend(index).shownName
  override fun pressKey(pointer:Int,index:Int) = touchDown(pointer,if(index==0)layout.a else layout.b)
  override fun touchMove(id:Int,p:P) {
    when(held[id]) {
      "center" -> {
        if(!layout.centerKey.contains(p)) {removeCallbacks(centerHold);centerPointer=null;held.remove(id);centerButton.isPressed=false}
        return
      }
      "page","menu","motion" -> return
      "stick" -> {
        val v = touchStickVector(p.x-layout.rest.x,p.y-layout.rest.y,layout.stickRadius)
        controls.axes[0]=v[0].toDouble();controls.axes[1]=v[1].toDouble()
      }
      "aim" -> if(!receiving) {
        controls.axes[2]=((p.x-layout.aim.left)/layout.aim.width()*2-1).toDouble().coerceIn(-1.0,1.0)
        controls.axes[3]=((p.y-layout.aim.top)/layout.aim.height()*2-1).toDouble().coerceIn(-1.0,1.0);aim.pointer=doubleArrayOf(controls.axes[2],controls.axes[3]);aim.invalidate()
      }
      null -> return
    }
    // Button ownership stays captured through slides, until release or cancellation.
    emit()
  }
  private fun updateButtons(){controls.buttons[0]=if(held.containsValue("a"))1.0 else 0.0;controls.buttons[1]=if(held.containsValue("b"))1.0 else 0.0}
  override fun touchUp(id:Int,p:P,cancelled:Boolean) {
    when(held.remove(id) ?: return) {
      "stick"->{controls.axes[0]=0.0;controls.axes[1]=0.0}
      "center"->{
        removeCallbacks(centerHold);centerPointer=null;centerButton.isPressed=false
        if(!cancelled&&!centerFired&&layout.centerKey.contains(p)) centerAim()
        centerFired=false
      }
      "menu"->{menuButton.isPressed=false;if(!cancelled&&layout.menuKey.contains(p)){onMenu()}}
      "page"->{pageButton.isPressed=false;if(!cancelled&&layout.pageKey.contains(p)) when(exitKeyPress(pageBegan,disconnects)) {
        "leave"->{onDisconnect()}
        "page"->{if(selectCloses)onClosePractice() else if(scanning)onScan() else nextPage()}
      }}
      "motion"->{motionButton.isPressed=false;if(!cancelled&&layout.motionKey.contains(p)){if (offersPractice) onPractice() else onMotion()}}
    }
    updateButtons();emit()
  }
  override fun touchCancelAll()=reset()
  override fun accessItems(): List<AccessItem> {
    fun box(at:P,r:Float)=max(22f,r).let {RectF(at.x-it,at.y-it,at.x+it,at.y+it)}
    // A finger of its own (-1), so a thumb that holds the key keeps it.
    fun tap(index:Int){held[-1]=if(index==0)"a" else "b";updateButtons();emit();postDelayed({held.remove(-1);updateButtons();emit()},120)}
    return buildList {
      add(AccessItem(keyLegend(0).shownName,"face.south",box(layout.a,layout.aRadius)){tap(0)})
      if(config.buttons==2)add(AccessItem(keyLegend(1).shownName,"face.east",box(layout.b,layout.bRadius)){tap(1)})
      add(AccessItem(tr("Center heading"),"calibrate",layout.centerKey.rect()){recenter()})
      if (selectCloses) {
        add(AccessItem(tr("Back"),"remote.close",layout.pageKey.rect()){onClosePractice()})
        add(AccessItem(tr("Menu"),"controller.options",layout.menuKey.rect()){onMenu()})
        return@buildList
      }
      if(scanning)add(AccessItem(tr("Scan QR code"),"remote.view",layout.pageKey.rect()){onScan()})
      else add(AccessItem(tr("View motion: {0}. Show next page",telemetry.page.shown),"remote.view",layout.pageKey.rect()){nextPage()})
      if (offersPractice) add(AccessItem(tr("Practice"),"controller.practice",layout.motionKey.rect()){onPractice()})
      else add(AccessItem(if(receiving)tr("Motion on. Turn motion off") else tr("Motion. Turn on or retry motion"),"remote.motion.toggle",layout.motionKey.rect()){onMotion()})
      add(AccessItem(tr("Menu"),"controller.options",layout.menuKey.rect()){onMenu()})
      val current=telemetry.current
      val details=if(current==null)aim.offText else when(telemetry.page) {
        RemoteTelemetry.Page.RATE->tr("Turn speed in degrees per second:")+" "+current.motion.getValue("gyro").joinToString {String.format(java.util.Locale.US,"%+.1f",Math.toDegrees(it))}
        RemoteTelemetry.Page.ACCEL->tr("Acceleration in g:")+" "+current.motion.getValue("accel").joinToString {String.format(java.util.Locale.US,"%+.2f",it)}
        RemoteTelemetry.Page.POSE->tr("Phone orientation, relative to CENTER. X red, Y green, Z blue. CENTER sets forward and keeps tilt.")
      }
      val centre=if(pointing)"" else if(aim.showsCentred)". "+tr("Centered") else ". "+tr("Not centered")
      add(AccessItem(tr("{0}. Page {1} of {2}.",telemetry.page.shown,telemetry.page.ordinal+1,3)+" ${details.trimEnd('.')}$centre","remote.motion",layout.aim.rect()){nextPage()})
      if(config.stick)for((i,d) in listOf("up","down","left","right").withIndex()) {
        add(AccessItem(listOf(tr("Move up"),tr("Move down"),tr("Move left"),tr("Move right"))[i],"stick.$d",box(layout.rest,layout.stickRadius)){
          controls.axes[if(i<2)1 else 0]=if(i==0||i==2)-1.0 else 1.0;emit();postDelayed({controls.axes[0]=0.0;controls.axes[1]=0.0;emit()},160)
        })
      }
      if(!receiving)add(AccessItem(tr("Center touch aim"),"remote.aim",layout.aim.rect()){recenter()})
    }
  }
  override fun onDetachedFromWindow(){removeCallbacks(centerHold);aim.removeCallbacks(clearFlash);super.onDetachedFromWindow()}
}
