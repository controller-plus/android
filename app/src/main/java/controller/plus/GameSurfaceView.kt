package controller.plus

import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import controller.plus.GameSurfaceModel.Box
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.*

internal data class SurfaceStroke(val points: MutableList<P>, val color: String, val width: Float, val stroke: Int? = null, var sentUpTo: Int = 0)

/** A full-screen native surface. Only the live layer is invalidated; shell and key sprites persist. */
class GameSurfaceView(context: Context) : View(context) {
  var onGameAction: () -> Unit = {}
  var onEvent: (String, Any) -> Unit = { _, _ -> }
  var onMenu: () -> Unit = {}
  var onDisconnect: () -> Unit = {}
  var onDetails: () -> Unit = {}
  var status: AppStatus? = null
    set(value) { if(field!=value) {field=value;rebuildTargets();invalidate();notifyAccessibility()} }
  var disconnectAvailable = false
    set(value) { if(field!=value) {field=value;rebuildTargets();invalidate();notifyAccessibility()} }
  var actionsSuspended = false
    set(value) {
      if (field == value) return
      field = value
      if (value) {
        val down = pointers.filterValues { it.isCap }.mapValues { it.value.id }
        drawing = null
        cancelTouches()
        localPresses.putAll(down)
        removeCallbacks(tick)
      }
      rebuildTargets(); invalidate(); notifyAccessibility()
    }
  var message: String? = null; private set
  /** The message by parts: the app's words, the computer's or game's own (English capitals), and
   *  a name in the app's by the name rule ([L10n.Name]). */
  private var messageParts = listOf<L10n.Part>()
  /** The message in capitals as the glass shows it: the app's words in its language's capitals. */
  private val shownMessage get() = message?.let { L10n.upper(messageParts) }
  internal val noticeReaders = mutableMapOf<String, NoticeReader>()
  internal val noticeInk = mutableListOf<NoticeGlass.Ink>()
  private var messageDeadline = 0L
  private val clearMessage = object : Runnable { override fun run() {
    if (status != null || actionsSuspended || !isShown || !hasWindowFocus()) return
    val readThrough = noticeReaders.values.filter { it.source == shownMessage }.mapNotNull { it.readThroughAt }.minOrNull() ?: return
    val remaining = max(messageDeadline, readThrough) - SystemClock.uptimeMillis()
    if (remaining > 0) postDelayed(this, remaining) else clearNotice()
  } }
  /** A message over the game's LCD for a while: the app's words, or the computer's or game's own ([fromGame]). */
  fun say(value: String, seconds: Double = 3.5, fromGame: Boolean = false) = say(listOf(L10n.Part(value, !fromGame)), seconds)
  /** As [say], by parts: the app's line with a player's or computer's name in it. */
  fun say(parts: List<L10n.Part>, seconds: Double = 3.5) {
    noticeReaders.values.forEach {it.reset()}
    message=parts.joinToString("") { it.text };messageParts=parts;messageDeadline=SystemClock.uptimeMillis()+(seconds*1000).toLong();removeCallbacks(clearMessage);rebuildTargets();invalidate();notifyAccessibility()
  }
  fun clearNotice() {removeCallbacks(clearMessage);message=null;rebuildTargets();invalidate();notifyAccessibility()}
  var onButton: (Int, Boolean) -> Unit = { _, _ -> }
  /** Typed words and drawings reach the game and the other players: whether they may now
   *  (Google Play's Families rules, see Sharing), and what a touch on a keyboard or paper does when not. */
  var sharingAllowed: () -> Boolean = { true }
  var sharingBlocked: () -> Unit = {}
  var inputAt: Double? = null; private set
  var theme: PadTheme = PadTheme.classic
    set(value) { if(field.id != value.id) {field=value; clearPaint(); invalidate()} }
  /** Deterministic pixels for debug captures; ordinary demo interaction may still run in real time. */
  var captureElapsed: Long? = null
    set(value) { field = if(BuildConfig.DEBUG) value else null; invalidate() }
  var captureInsets = false
  private val keyboard = SurfaceKeyboard(JSONObject(context.assets.open("surfaces/keyboards.json").bufferedReader().use { it.readText() }))
  private var desc: JSONObject? = null
  internal var layout: GameSurfaceModel.Layout? = null; private set
  private var fit = ScreenFit()
  private var viewport = SurfaceViewport(0,0)
  private val mapping = Matrix()
  private var shell: Bitmap? = null
  /** The glow round the body, as the gamepad has it; the outline is replaced only when it changes. */
  private val glow = BodyGlow()
  private var outline: Pair<Box, Path>? = null
  private var liveBitmap: Bitmap? = null
  private val blit = Paint(Paint.FILTER_BITMAP_FLAG)
  private data class Sprite(val bitmap: Bitmap, val x: Float, val y: Float)
  private val sprites = LinkedHashMap<String,Sprite>()
  private var receivedAt = 0L
  private var tipStart = 0L
  private var flash: JSONObject? = null
  private var flashAt = 0L
  private val flashSeen = mutableSetOf<String>()
  private var text = SurfaceKeyboard.State()
  private var page = "letters"
  private var layoutId: String? = null
  var language = keyboard.preferredLayout(L10n.keyboardLanguages)
    set(value) {
      if (field == value) return
      field = value
      if (keyboardRequest(desc) != null) { resetBoard(); rebuildTargets(); invalidate(); notifyAccessibility() }
    }
  fun refreshKeyboardLanguage() { language = keyboard.preferredLayout(L10n.keyboardLanguages) }
  private fun keyboardRequest(surface: JSONObject?): String? {
    var result: String? = null
    surface?.optJSONObject("root")?.let { root ->
      walk(root) { n -> if (result == null && n.optString("type") == "keyboard") result = n.optString("language", "auto") }
    }
    return result
  }
  private fun resetBoard() {
    cancelTouches()
    text = keyboard.applyKey(text, SurfaceKeyboard.Key("language"))
    text.shift = false
    layoutId = null
    page = "letters"
  }
  private val boards = mutableMapOf<String,List<SurfaceKeyboard.PlacedKey>>()
  private val toggles = mutableMapOf<String,String>()
  internal val strokes = mutableListOf<SurfaceStroke>()
  private var drawing: SurfaceStroke? = null
  private var strokeId = 0
  internal data class Target(val kind: String, val id: String, val rect: Box, val node: JSONObject, val key: JSONObject? = null, val board: SurfaceKeyboard.Key? = null, val label: String = "", val enabled: Boolean = true, val hit: Box = rect, val sheet: String = "") {
    /** The same letter key with another letter: Shift turns itself off after one, under a finger that is already on the next. */
    fun renamed(now: Target) = kind == "board" && now.kind == "board" && board?.kind == "char" && now.board?.kind == "char" && sheet == now.sheet && rect == now.rect
    /** What the accent chooser types: its own key or the chosen alternate, as a board key however the chooser was opened (by holding the key, or through its spoken control). */
    fun typed(choice: SurfaceKeyboard.Key? = null) = copy(kind = "board", board = choice ?: board)
  }
  private val pointers = mutableMapOf<Int,Target>()
  // Keep a paused key down until lift without owning an action, timer or text gesture.
  private val localPresses = mutableMapOf<Int, String>()
  private val Target.isCap get() = kind == "key" || kind == "board" || kind == "quick"
  private data class Accent(val source:Target,val pointer:Int?,var selected:String?=null)
  private var accent:Accent?=null
  // The round MENU and quick keys beside each LCD stay clear of the accent chooser.
  private fun alternateKeys()=accent?.let{val minimum=44*resources.displayMetrics.density/max(fit.scale,.001f)
    keyboard.alternates(it.source.board!!,it.source.rect,Box(0f,0f,fit.width,fit.height),minimum,layout?.let{l->GameSurfacePaint.roundKeys(l,minimum)}.orEmpty())}?:emptyList()
  private fun openAlternates(source:Target,pointer:Int?=null) {accent=Accent(source,pointer);rebuildTargets();invalidate();notifyAccessibility()}
  private val accessibleReleases = mutableMapOf<Int,Runnable>()
  private var drawingPointer: Int? = null
  private var targets = listOf<Target>()
  private var focusedId = View.NO_ID
  private var hoverId = View.NO_ID
  private val revealed = mutableSetOf<String>()
  private var accessibleContent = ""
  private val haptics = Haptics.get(context)
  private val gestures = SurfaceKeyGestures(object : SurfaceKeyGestures.Clock {
    override fun now() = SystemClock.uptimeMillis()
    override fun later(delay: Long, action: () -> Unit): Any = Runnable(action).also { postDelayed(it, delay) }
    override fun cancel(token: Any) { removeCallbacks(token as Runnable) }
  }) { haptics.play(Haptics.Kind.TICK) }
  private fun gestureKey(t: Target) = t.kind == "key" && t.key?.has("event") == true &&
    !t.key.has("button") && t.key.has("gestures")
  private val repeaters = mutableMapOf<Int,Runnable>()
  private val firedOnPress = mutableSetOf<Int>()
  private val tick = Runnable { invalidate() }
  private val trackpad = SurfaceTrackpad(this, { fit.scale / resources.displayMetrics.density }, { name, payload -> emit(name, payload) }, { PressFeedback.press(context,Haptics.Kind.BUTTON) }, { invalidate() })
  init {
    setBackgroundColor(Color.BLACK)
    importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES
    isFocusable=true
    setOnApplyWindowInsetsListener { _, insets -> resize(); insets }
  }
  private fun now() = captureElapsed?.let { receivedAt + it } ?: SystemClock.uptimeMillis()
  internal val enteredText get() = if(layout?.parts?.any {it.node.optString("type")=="keyboard" && it.node.has("input")}==true)keyboard.displayText(text)else keyboard.textOf(text)
  val hasSecret: Boolean get() = desc?.let { GameSurfaceModel.hasSecret(it) } == true
  /** Whether a glass of the game's own says something: the controller's name shown over it would hide that. */
  val hasWords: Boolean get() = ownGlass && desc?.let { GameSurfaceModel.hasWords(it) } == true
  private var ownGlass = true
  internal val shellGeneration get() = generations
  private var generations = 0

  fun show(view: JSONObject): Boolean {
    val next = GameSurfaceModel.normalizeSurface(view.optJSONObject("surface")) ?: return false
    var hasLCD=false
    walk(next.getJSONObject("root")) { if(it.optString("type")=="lcd")hasLCD=true }
    ownGlass=hasLCD
    if(!hasLCD) {
      // A game can omit a display. Give it a fixed local LCD from its first frame, so later
      // connection notices have somewhere to go without moving any control.
      next.put("root",JSONObject().put("type","column").put("gap",14).put("children",JSONArray()
        .put(JSONObject().put("type","lcd").put("size",112).put("title","Controller+").put("text",L10n.surfaceCapitals(tr("Ready"))))
        .put(next.getJSONObject("root"))))
    }
    val fresh = desc?.optString("id") != next.optString("id")
    if (!fresh && keyboardRequest(desc) != keyboardRequest(next)) resetBoard()
    val wasTurn = desc?.optJSONObject("turn")?.optBoolean("you") == true
    if(fresh) {
      noticeReaders.clear()
      revealed.clear(); flash=null; flashSeen.clear()
      cancelTouches(); text=SurfaceKeyboard.State();page="letters";layoutId=null;strokes.clear();strokeId=0;toggles.clear();tipStart=SystemClock.uptimeMillis()
      walk(next.getJSONObject("root")) { n -> n.objects("keys").forEach { k -> if(k.has("toggle")&&k.optBoolean("selected")) toggles[k.getString("toggle")]=k.getString("id") } }
    }
    val previousTargets=targets.filter { gestureKey(it) }
    desc=next;receivedAt=SystemClock.uptimeMillis()
    if(!wasTurn && next.optJSONObject("turn")?.optBoolean("you")==true) haptics.play(Haptics.Kind.WARNING)
    walk(next.getJSONObject("root")) { n -> n.optJSONObject("flash")?.let { f -> if(flashSeen.add(f.optString("id"))) {flash=f;flashAt=receivedAt} } }
    resize(); rebuildTargets()
    fun actionKey(t:Target)=t.key?.let { listOf(it.opt("event"),it.opt("payload")?.toString(),it.opt("gestures")?.toString(),it.opt("send")) }
    if(pointers.values.any { old -> old.kind=="pad" && targets.none { next -> next.kind=="pad" && next.id==old.id && next.enabled && listOf("event","clickEvent","scrollEvent","touchEvent").all { next.node.opt(it)==old.node.opt(it) } } })cancelTouches()
    previousTargets.forEach { old ->
      if(targets.none { it.id==old.id && it.enabled && actionKey(it)==actionKey(old) }) {
        gestures.cancel(old.id);pointers.entries.removeAll { it.value.id==old.id }
      }
    }
    invalidate(); notifyAccessibility()
    return true
  }
  fun patch(patch: JSONObject): Boolean {
    val d = desc ?: return false
    if (!SurfacePatch.apply(d, patch)) return false
    walk(d.getJSONObject("root")) { n ->
      n.objects("keys").forEach { k ->
        val changed = patch.optJSONObject("keys")?.optJSONObject(k.optString("id"))
        if (k.has("toggle") && changed?.has("selected") == true) {
          val group = k.optString("toggle")
          if (k.optBoolean("selected")) toggles[group] = k.optString("id")
          else if (toggles[group] == k.optString("id")) toggles.remove(group)
        }
      }
      val changed = patch.optJSONObject("parts")?.optJSONObject(n.optString("id"))
      if (changed?.has("flash") == true) {
        val f = n.optJSONObject("flash")
        if (f == null) flash = null
        else if (flashSeen.add(f.optString("id"))) { flash=f;flashAt=SystemClock.uptimeMillis() }
      }
    }
    rebuildTargets(); invalidate(); notifyAccessibility()
    return true
  }
  internal fun surfaceSnapshot() = desc?.let { JSONObject(it.toString()) }
  private fun walk(n:JSONObject, fn:(JSONObject)->Unit) {fn(n);n.objects("children").forEach {walk(it,fn)}}
  /** The game's picture. A phone that only watches shows it as it is now; one that draws takes it
   *  once, for the strokes made before it joined, and keeps its own from there. */
  fun sharedState(shared:JSONObject,watching:Boolean=false) {
    val a=shared.optJSONArray("canvas")?:return
    if(drawing!=null)return
    if((watching||strokes.isEmpty())&&a.length()>0) {
      strokes.clear()
      for(i in 0 until a.length()) {
        val s=a.optJSONObject(i)?:continue;val points=s.optJSONArray("points")?:continue
        val list=(0 until points.length()).mapNotNull { j ->points.optJSONArray(j)?.takeIf {it.length()==2&&it.optDouble(0).isFinite()&&it.optDouble(1).isFinite()}?.let {P(it.optDouble(0).toFloat().coerceIn(0f,1f),it.optDouble(1).toFloat().coerceIn(0f,1f))} }.toMutableList()
        strokes.add(SurfaceStroke(list,GameSurfaceModel.color(s.opt("color"))?:"#292d37",s.f("width",4f).coerceIn(1f,24f),if(s.has("stroke"))s.optInt("stroke") else null))
      }
      strokeId=max(strokeId,strokes.maxOfOrNull {it.stroke?:0}?:0);invalidate()
    } else if(strokes.isNotEmpty()&&a.length()==0) {strokes.clear();invalidate()}
  }
  private fun clearPaint() {
    val old=listOfNotNull(shell)+sprites.values.map{it.bitmap};shell=null;sprites.clear()
    SurfaceSteps.run(old.map{bitmap->{bitmap.recycle()}})
  }
  private fun geometryKey(l: GameSurfaceModel.Layout?) = l?.parts?.joinToString("|") { p ->
    p.path+":"+p.menu+":"+p.node.has("quick")+":"+p.node.optString("type")+":"+p.rect+":"+if(p.node.optString("type")=="keys") l.keyTray(p).toString()+p.node.optString("shape") else ""
  }
  override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {super.onSizeChanged(w,h,oldw,oldh);resize()}
  private fun resize() {
    val d=desc?:return
    if(width<2||height<2)return
    val nextViewport=SurfaceViewport(width,height)
    if(viewport!=nextViewport)cancelTouches()
    viewport=nextViewport
    val density=resources.displayMetrics.density
    val next=if(captureInsets&&BuildConfig.DEBUG) {
      ScreenFit.fitting(viewport.landscapeWidth.toFloat(),viewport.landscapeHeight.toFloat(),left=24*density,right=24*density,corner=52*density)
    } else ScreenFit.fitting(this,450f,landscape=true)
    val nextLayout=GameSurfaceModel.layoutSurface(d,next,density)
    if(next!=fit||geometryKey(layout)!=geometryKey(nextLayout)) clearPaint()
    fit=next;layout=nextLayout;mapping.setScale(fit.scale,fit.scale)
    if(outline?.first!=nextLayout.plate)outline=nextLayout.plate.let {it to GameSurfacePaint.plate(it)}
    if(liveBitmap?.width!=viewport.landscapeWidth||liveBitmap?.height!=viewport.landscapeHeight) {liveBitmap?.recycle();liveBitmap=null}
    rebuildTargets();invalidate()
  }
  private fun board(n:JSONObject):List<SurfaceKeyboard.PlacedKey> {
    if(layoutId==null)layoutId=keyboard.languages(n,language).first()
    val rect=layout?.parts?.firstOrNull {it.node===n}?.rect?:return emptyList()
    val key = "$layoutId/${text.shift}/$page/$language/${n.optString("charset")}/${n.optString("language")}/$rect"
    if(boards.size > 12) boards.clear()
    return boards.getOrPut(key) { keyboard.boardKeys(keyboard.boardRows(n,layoutId!!,text.shift,page,language),rect,layout!!.minimumKey) }
  }
  /** The key as painted: a letter in its layout's capitals ([SurfaceKeyboard.printedLetters]). */
  private fun printed(look:JSONObject,k:SurfaceKeyboard.Key)=if(k.kind=="char")look.put("label",SurfaceKeyboard.printedLetters(k.text,layoutId)) else look
  private fun boardLook(k:SurfaceKeyboard.Key,n:JSONObject):JSONObject {
    val out=JSONObject().put("disabled",actionsSuspended||!n.optBoolean("enabled",true))
    when(k.kind) {
      "char"->out.put("label",if(n.optString("charset")=="letters") k.text.uppercase(Locale.forLanguageTag(layoutId?:"en")) else k.text)
      "enter"->out.put("label",SurfaceKeyboard.enterLabel(n)).put("color",desc?.optString("accent")?.takeIf{it.isNotEmpty()}?:"#2f9b55")
      "delete","shift"->out.put("icon",k.kind)
      "language"->out.put("icon","globe")
      "page"->out.put("label",if(page=="letters") {if(n.optString("charset")=="text") "?123" else "\u2192"} else "ABC")
      else->out.put("label","")
    };return out
  }
  private fun rebuildTargets() {
    val out=mutableListOf<Target>()
    layout?.parts?.forEach { part -> val (n,r,path,menu)=part;when(n.optString("type")) {
      "lcd"->{val g=GameSurfacePaint.lcdGeometry(r,menu,n.optJSONObject("quick"));if(menu)out.add(Target("menu","$path/menu",if(g.quick!=null)Box(g.menu.x-g.targetSize/2,g.menu.y-g.targetSize/2,g.targetSize,g.targetSize)else Box(g.menu.x-g.radius,g.menu.y-g.radius,g.radius*2,g.radius*2),n,label=tr("Menu")))
        if(menu) { val quick=n.optJSONObject("quick");val center=g.quick
          if(quick!=null && center!=null)out.add(Target("quick","$path/"+quick.optString("id"),Box(center.x-g.targetSize/2,center.y-g.targetSize/2,g.targetSize,g.targetSize),n,key=quick,label=quick.optString("label"))) }
        val turn=desc?.optJSONObject("turn");val title=n.optString("title").ifEmpty {turn?.let {if(it.optBoolean("you"))tr("Your turn") else tr("{0}'s turn",it.optString("name"))}?:""}
        out.add(Target(if(n.optBoolean("secret") && status==null && message==null && !actionsSuspended)"reveal" else "lcd","$path/lcd",g.glass,n,label=title))
        if(n.has("timer")) out.add(Target("timer","$path/timer",g.glass,n))
        if(menu && disconnectAvailable && !hasSelectKey())out.add(Target("disconnect","$path/disconnect",GameSurfacePaint.disconnectBox(r,menu),n,label=tr("Disconnect")))}
      "keys"->layout!!.keyGrid(part).forEach {(k,kr)->val label=k.optString("label").ifEmpty {when(k.optString("tool")){"color"->tr("Ink {0}",k.optString("color"));"width"->tr("Brush width {0}",k.optInt("value"));else->k.optString("icon").ifEmpty{k.optString("id")}}};out.add(Target("key","$path/"+k.optString("id"),kr,n,k,label=label,enabled=(disconnectAvailable&&k.optInt("button",-1)==8)||(!k.optBoolean("disabled")&&(!k.has("send")||toggles.containsKey(k.optString("send"))))))}
      "trackpad"->out.add(Target("pad","$path/trackpad",r,n,label=tr("Trackpad"),enabled=n.optBoolean("enabled",true)))
      "canvas"->out.add(Target("draw","$path/paper",r,n,label=tr("Drawing paper"),enabled=n.optBoolean("enabled",true)&&n.optJSONObject("ink")?.let{it.f("value")<=0}!=true))
      "keyboard"->board(n).filter{it.key.kind!="gap"}.forEach {(k,kr)->out.add(Target("board","$path/"+k.id,kr,n,board=k,sheet="$language/$page",label=when(k.kind){"char"->k.text;"enter"->if(n.has("input"))tr("Enter") else n.getJSONObject("submit").optString("label");"page"->if(page=="letters")tr("Next keyboard page") else tr("Letters");"language"->tr("Language");"shift"->tr("Shift");"delete"->tr("Delete");"space"->tr("Space");else->k.kind.replaceFirstChar {it.uppercase() }},enabled=n.optBoolean("enabled",true)))}
    }}
    out.filter{it.kind=="board"&&it.board?.alt?.isNotEmpty()==true}.toList().forEach {out.add(it.copy(kind="alternates",id=it.id+"/alternates",label=tr("Alternates for {0}",it.board!!.text)))}
    accent?.let{a->alternateKeys().forEach{(key,rect)->out.add(Target("alternate","alternate:"+key.text,rect,a.source.node,board=key,label=key.text))}}
    targets=out.map { original ->
      val local = original.kind in listOf("menu", "disconnect", "lcd") ||
        disconnectAvailable && original.kind == "key" && original.key?.optInt("button", -1) == 8
      val t = if (actionsSuspended && !local) original.copy(enabled = false) else original
      if(t.kind in listOf("key","board")) {
        val group=out.filter { it.node===t.node && it.kind==t.kind }
        val part=layout!!.parts.first { it.node===t.node }.rect
        fun Box.design()=DesignRect(x,y,x+w,y+h)
        val hits=touchRects(group.map{it.rect.design()},44*resources.displayMetrics.density/max(fit.scale,.001f),part.design(),if(t.kind=="key")8f else 3.5f)
        val h=hits[group.indexOf(original)];t.copy(hit=Box(h.left,h.top,h.width(),h.height()))
      } else if(t.kind=="menu" && !t.node.has("quick")) {
        val radius=max(t.rect.w/2+10,22*resources.displayMetrics.density/max(fit.scale,.001f));t.copy(hit=Box(t.rect.cx-radius,t.rect.cy-radius,radius*2,radius*2))
      } else t
    }
  }
  private fun isRevealed(n: JSONObject, path: String? = null) = (path?.let { "$it/lcd" in revealed } == true) ||
    targets.any { it.node === n && it.id in revealed } || pointers.values.any { it.kind == "reveal" && it.node === n }
  private fun liveLabel(t: Target): String {
    val n=t.node
    if(disconnectAvailable && t.kind=="key" && t.key?.optInt("button",-1)==8)return tr("Disconnect")
    if(t.kind in listOf("lcd","reveal")) ((status ?: if(actionsSuspended)StatusCatalog.of("N3")else null)?.let(StatusCatalog::lcd) ?: message)?.let {return it + ". " + (noticeReaders[t.id.substringBeforeLast('/')]?.actionLabel ?: tr("Connection details"))}
    if(t.kind=="timer") return if(actionsSuspended) tr("Timer paused") else tr("{0} seconds remaining",ceil(GameSurfaceModel.timerLeft(n.getJSONObject("timer"),receivedAt,now())).toInt())
    if(t.kind in listOf("lcd","reveal")) {
      if(t.kind=="reveal" && !isRevealed(n)) return tr("Reveal secret")
      val tips=n.optJSONArray("tips")
      val tip=if(tips!=null&&tips.length()>0)tips.optString(((max(0,now()-tipStart)/4500)%tips.length()).toInt())else ""
      val sub=n.optString("sub").ifEmpty {if(tip.isNotEmpty())"Tip: $tip"else""}
      val value=listOf(t.label,n.optString("text"),if(n.optBoolean("entry"))enteredText else "",sub,
        n.optJSONObject("meter")?.let { "${it.optString("label")}, ${it.optDouble("value")} of ${it.optDouble("max")}" }?:"",
        flash?.takeIf { now()-flashAt<=1400 }?.optString("text")?:"").filter {it.isNotEmpty()}.joinToString(". ")
      return if(t.kind=="reveal")tr("Hide secret. {0}",value)else value
    }
    return if(t.kind=="key")listOf(t.label,t.key?.optString("badge")?:"").filter {it.isNotEmpty()}.joinToString(", ")else t.label
  }
  private fun sprite(key:String,r:Box,padding:Float=16f,paint:(Canvas,Pen)->Unit):Sprite {
    sprites[key]?.let{return it}
    val left=floor((r.x-padding)*fit.scale);val top=floor((r.y-padding)*fit.scale)
    val b=Bitmap.createBitmap(max(1,ceil((r.w+padding*2)*fit.scale+2).toInt()),max(1,ceil((r.h+padding*2)*fit.scale+2).toInt()),Bitmap.Config.ARGB_8888)
    val m=Matrix(mapping).apply {postTranslate(-left,-top)};paint(Canvas(b),Pen(m,fit.scale))
    val s=Sprite(b,left,top);sprites[key]=s
    while(sprites.size>240) sprites.remove(sprites.keys.first())?.bitmap?.recycle()
    return s
  }
  private fun blit(c:Canvas,s:Sprite) {c.drawBitmap(s.bitmap,s.x,s.y,blit)}
  override fun onDraw(canvas:Canvas) {
    super.onDraw(canvas)
    val d=desc?:return;val l=layout?:return
    if(width<2||height<2)return
    canvas.save()
    if(viewport.rotated){canvas.translate(width.toFloat(),0f);canvas.rotate(90f)}
    if(shell==null) {shell=Bitmap.createBitmap(viewport.landscapeWidth,viewport.landscapeHeight,Bitmap.Config.ARGB_8888).also {GameSurfacePaint(Canvas(it),Pen(mapping,fit.scale),theme).shell(l)};generations++}
    outline?.let {(box,path)->glow.draw(canvas,box,fit.width,fit.height,mapping,theme,seeThrough={listOf(path)}) {listOf(path)}}
    canvas.drawBitmap(shell!!,0f,0f,blit)
    val bitmap=liveBitmap?:Bitmap.createBitmap(viewport.landscapeWidth,viewport.landscapeHeight,Bitmap.Config.ARGB_8888).also {liveBitmap=it};bitmap.eraseColor(Color.TRANSPARENT)
    val c=Canvas(bitmap);val painter=GameSurfacePaint(c,Pen(mapping,fit.scale),theme);val now=now();val blink=captureElapsed!=null||floor(now/480.0).toLong()%2==0L
    val turn=d.optJSONObject("turn");var delay=Long.MAX_VALUE
    noticeInk.clear()
    if(!actionsSuspended && turn?.optBoolean("you")==true) {painter.turnGlow(l,turn.optString("color"),(captureElapsed?:now)/380f);delay=33}
    val pressed=pointers.values.mapTo(mutableSetOf()){it.id}.apply { addAll(localPresses.values) };val keyboardNode=l.parts.firstOrNull{it.node.optString("type")=="keyboard"}?.node
    if(flash!=null&&now-flashAt>1400)flash=null
    for(part in l.parts) {val (n,r,path,menu)=part;when(n.optString("type")) {
      "lcd"->{
        val tips=n.optJSONArray("tips");val tip=if(tips!=null&&tips.length()>0)tips.optString(((max(0,now-tipStart)/4500)%tips.length()).toInt()) else ""
        val entry=if(n.optBoolean("entry")&&keyboardNode!=null)SurfaceKeyboard.graphemes(enteredText) else null
        val timer=n.optJSONObject("timer");val seconds=timer?.let {GameSurfaceModel.timerLeft(it,receivedAt,now)}
        val notice = (status ?: if(actionsSuspended)StatusCatalog.of("N3") else null)?.let(StatusCatalog::lcd) ?: message
        if (notice != null) {
          val issue = status ?: if(actionsSuspended)StatusCatalog.of("N3") else null
          val reader = noticeReaders.getOrPut(path) { NoticeReader() }
          // The app's words in its language's capitals, a computer's or game's in English ones, a
          // computer's name in the app's by the name rule.
          reader.show(if (issue == null) shownMessage.orEmpty() else L10n.upper(StatusCatalog.lcdParts(issue)), issue?.code)
          noticeInk.addAll(painter.notice(r,reader,resources.displayMetrics.density,menu,menu&&disconnectAvailable&&!hasSelectKey(),"$path/disconnect" in pressed))
        }
        else {
          painter.lcd(r,n,GameSurfacePaint.Live(turn,blink,entry,keyboardNode?.takeIf{it.has("slots")}?.optInt("slots"),tip,seconds,flash,(now-flashAt)/1000f),menu)
          if(n.optBoolean("secret")&&!isRevealed(n,path))painter.secretCover(r,n.optString("cover"),menu)
        }
        val g=GameSurfacePaint.lcdGeometry(r,quick=n.optJSONObject("quick"));val down="$path/menu" in pressed
        if(menu) { blit(c,sprite("menu:$path:$down",Box(g.menu.x-g.radius,g.menu.y-g.radius,g.radius*2,g.radius*2)){cv,p->GameSurfacePaint(cv,p,theme).menu(g.menu,g.radius,down)})
          n.optJSONObject("quick")?.let {painter.quick(g,it,"$path/"+it.optString("id") in pressed)} }
        if(seconds!=null&&seconds>0)delay=min(delay,100)
        if(entry!=null)delay=min(delay,480-now%480)
        if(tips!=null&&tips.length()>1)delay=min(delay,4500-max(0,now-tipStart)%4500)
        if(flash!=null)delay=min(delay,33)
      }
      "keys"->{val grid=l.keyGrid(part);val shape=n.optString("shape");val labelSize=if(shape=="screen")painter.gridLabel(grid) else 0f;grid.forEach {(k,kr)->val selected=if(k.has("toggle"))toggles[k.optString("toggle")]==k.optString("id") else k.optBoolean("selected");val down=("$path/"+k.optString("id")) in pressed
        val look=if(disconnectAvailable&&k.optInt("button",-1)==8)JSONObject(k.toString()).put("label",tr("DISCONNECT")).apply {remove("icon");remove("image");remove("disabled")}
          else if(actionsSuspended)JSONObject(k.toString()).put("disabled",true)
          else if(k.has("send")&&!toggles.containsKey(k.optString("send")))JSONObject(k.toString()).put("disabled",true) else k
        blit(c,sprite("key:$path:$look:$kr:$down:$selected:$labelSize",kr,22f){cv,p->GameSurfacePaint(cv,p,theme).key(look,kr,shape,down,selected,labelSize)})}}
      "keyboard"->board(n).filter{it.key.kind!="gap"}.forEach {(k,kr)->val look=printed(boardLook(k,n),k)
        // A letter that Shift renamed stays down until its finger lifts.
        val down=("$path/"+k.id) in pressed||pointers.values.any{it.renamed(Target("board","$path/"+k.id,kr,n,board=k,sheet="$language/$page"))}
        blit(c,sprite("board:$path:$look:$kr:$down",kr){cv,p->GameSurfacePaint(cv,p,theme).key(look,kr,"square",down)})}
      "trackpad"->painter.trackpadTouches(r,trackpad.touches,trackpad.dragging)
      "canvas"->{if(!actionsSuspended)painter.strokes(r,strokes+listOfNotNull(drawing));if(actionsSuspended||!n.optBoolean("enabled",true))painter.paperNote(r,"") else if(n.optJSONObject("ink")?.let{it.f("value")<=0}==true)painter.paperNote(r,L10n.upper(tr("Out of ink")))}
    }}
    accent?.let{a->alternateKeys().forEach{(key,rect)->
      c.save();c.concat(mapping);c.drawRoundRect(RectF(rect.x,rect.y,rect.x+rect.w,rect.y+rect.h),6f,6f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=theme.bodyTop or Color.BLACK});c.restore()
      painter.key(printed(boardLook(key,a.source.node),key),rect,"square",a.selected==key.text)
    }}
    canvas.drawBitmap(bitmap,0f,0f,blit)
    val semantic=targets.filter {it.kind!="timer"}.joinToString("|"){liveLabel(it)}
    if(semantic!=accessibleContent){accessibleContent=semantic;notifyAccessibility()}
    if(focusedId in 1..targets.size) {val r=targets[focusedId-1].rect;val p=Paint().apply{color=Color.CYAN;style=Paint.Style.STROKE;strokeWidth=2*resources.displayMetrics.density};canvas.drawRect(r.x*fit.scale,r.y*fit.scale,(r.x+r.w)*fit.scale,(r.y+r.h)*fit.scale,p)}
    canvas.restore()
    removeCallbacks(tick)
    if(actionsSuspended||captureElapsed!=null)delay=Long.MAX_VALUE
    if(isShown&&hasWindowFocus()) {
      val now=SystemClock.uptimeMillis()
      if(message!=null&&status==null&&!actionsSuspended)noticeReaders.values.filter {it.source==shownMessage}.mapNotNull {it.readThroughAt}.minOrNull()?.let {readThrough->
        removeCallbacks(clearMessage);postDelayed(clearMessage,max(0,max(messageDeadline,readThrough)-now))
      }
      if(status!=null||message!=null||actionsSuspended)noticeReaders.values.mapNotNull {it.nextDelay(now)}.minOrNull()?.let {delay=min(delay,it)}
    }
    if(delay!=Long.MAX_VALUE&&isShown&&hasWindowFocus()&&(status!=null||message!=null||actionsSuspended||captureElapsed==null))postDelayed(tick,max(16,delay))
  }
  private fun target(p:P, includePausedKeys:Boolean=false):Target? {
    if(!actionsSuspended)targets.firstOrNull{it.kind=="alternate"&&it.rect.inside(p)}?.let{return it}
    for(part in layout?.parts.orEmpty()) {
      val candidates=targets.filter {
        it.node===part.node && (it.enabled || includePausedKeys && actionsSuspended && it.isCap &&
          it.key?.optBoolean("disabled") != true && it.node.optBoolean("enabled",true) &&
          (it.key?.has("send") != true || toggles.containsKey(it.key.optString("send"))))
      }
      when(part.node.optString("type")) {
        "lcd"->{candidates.firstOrNull{it.kind=="disconnect"&&it.rect.inside(p)}?.let{return it};candidates.firstOrNull{it.kind in listOf("menu","quick") && (if(it.node.has("quick"))it.hit.inside(p)else hypot(p.x-it.rect.cx,p.y-it.rect.cy)<=it.hit.w/2)}?.let{return it};candidates.firstOrNull{it.kind in listOf("lcd","reveal")&&clickable(it)&&it.rect.inside(p,4f)}?.let{return it}}
        "keys"->if(part.rect.inside(p,6f))candidates.filter{it.hit.inside(p)}.minByOrNull{hypot(p.x-it.rect.cx,p.y-it.rect.cy)}?.let{return it}
        "canvas", "trackpad"->candidates.firstOrNull{it.rect.inside(p,4f)}?.let{return it}
        "keyboard"->if(part.rect.inside(p,4f))candidates.firstOrNull{it.kind=="board"&&it.hit.inside(p)}?.let{return it}
      }
    };return null
  }
  private fun design(x:Float,y:Float)=viewport.landscape(P(x,y)).let {P(it.x/fit.scale,it.y/fit.scale)}
  private fun norm(p:P,r:Box)=P(floor(((p.x-r.x)/r.w).coerceIn(0f,1f)*1000+.5f)/1000,floor(((p.y-r.y)/r.h).coerceIn(0f,1f)*1000+.5f)/1000)
  private fun toolValue(tool:String):Any?=layout?.parts.orEmpty().flatMap{it.node.objects("keys")}.firstOrNull {it.optString("tool")==tool&&it.has("toggle")&&toggles[it.optString("toggle")]==it.optString("id")}?.opt("value")?.takeIf{it!==JSONObject.NULL}
  override fun onTouchEvent(e:MotionEvent):Boolean {
    if(desc==null)return false
    inputAt=e.eventTime.toDouble()
    try {
    // Pointer transitions carry the latest coordinates of every old contact. Consume them
    // with the old count before a landing/lift changes pointer versus scroll routing.
    if(e.actionMasked in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP)) {
      for(i in 0 until e.pointerCount)if(pointers[e.getPointerId(i)]?.kind=="pad")trackpad.move(e.getPointerId(i),design(e.getX(i),e.getY(i)))
    }
    when(e.actionMasked) {
      MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN->{val i=e.actionIndex;val p=design(e.getX(i),e.getY(i));press(e.getPointerId(i),target(p,includePausedKeys=true)?:return true,p)}
      MotionEvent.ACTION_MOVE->{for(i in 0 until e.pointerCount) {
        val id=e.getPointerId(i);val t=pointers[id]?:continue
        if(accent?.pointer==id){accent?.selected=target(design(e.getX(i),e.getY(i)))?.takeIf{it.kind=="alternate"}?.board?.text;invalidate();continue}
        if(id in firedOnPress && target(design(e.getX(i),e.getY(i)))?.id!=t.id)repeaters.remove(id)?.let{removeCallbacks(it)}
        if(t.kind=="pad"){
          for(h in 0 until e.historySize)trackpad.move(id,design(e.getHistoricalX(i,h),e.getHistoricalY(i,h)))
          trackpad.move(id,design(e.getX(i),e.getY(i)));continue
        }
        val stroke=drawing?:continue
        if(t.kind!="draw"||id!=drawingPointer)continue
        fun point(x:Float,y:Float) {val q=norm(design(x,y),t.rect);val last=stroke.points.last();if(hypot(q.x-last.x,q.y-last.y)>=.004f)stroke.points.add(q)}
        for(h in 0 until e.historySize)point(e.getHistoricalX(i,h),e.getHistoricalY(i,h))
        point(e.getX(i),e.getY(i));if(stroke.points.size-stroke.sentUpTo>=16)sendStroke(t.node,false)
      };invalidate()}
      MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP->{val i=e.actionIndex;lift(e.getPointerId(i),design(e.getX(i),e.getY(i)))}
      MotionEvent.ACTION_CANCEL->cancelTouches()
    };return true
    } finally { inputAt=null }
  }
  /** Finger [id] lands on [t] at [p]. */
  private fun press(id:Int,t:Target,p:P) {
    if (!t.enabled) {
      localPresses[id] = t.id
      PressFeedback.press(context, if (t.kind == "board") Haptics.Kind.SMALL else Haptics.Kind.BUTTON)
      invalidate()
      return
    }
    if((t.kind=="draw"||t.kind=="board")&&!sharingAllowed()){sharingBlocked();return}
    if(t.kind=="pad") {pointers[id]=t;trackpad.down(id,t.node,p);invalidate();return}
    if(t.kind=="draw") {if(drawingPointer!=null)return;drawingPointer=id;drawing=SurfaceStroke(mutableListOf(norm(p,t.rect)),toolValue("color") as? String?:"#292d37",(toolValue("width") as? Number)?.toFloat()?:4f,++strokeId)}
    else if(t.kind!="reveal")PressFeedback.press(context,if(t.kind=="board")Haptics.Kind.SMALL else Haptics.Kind.BUTTON)
    if(t.kind=="key"&&t.key?.has("button")==true)onButton(t.key.optInt("button"),true)
    if(gestureKey(t) && pointers.values.none { it.id == t.id }) {
      val values=t.key!!.optJSONArray("gestures")!!
      gestures.down(t.id,(0 until values.length()).map { values.getString(it) }.toSet()) { gesture -> activate(t,gesture) }
    }
    // One intentional press or stroke, independent of move samples or key repeat.
    if ((t.kind=="key" || t.kind=="draw") && !actionsSuspended) onGameAction()
    pointers[id]=t
    if(t.kind=="board" && t.board?.alt?.isNotEmpty()==true) {
      val timer=Runnable{if(pointers[id]?.id==t.id)openAlternates(t,id)};repeaters[id]=timer;postDelayed(timer,450)
    } else if(t.kind=="board" && t.node.has("input") || t.key?.optBoolean("repeat")==true) {
      activate(t);firedOnPress.add(id)
      if(t.board?.kind=="delete" || t.key?.optBoolean("repeat")==true) {
        val repeat=object:Runnable {override fun run(){if(pointers[id]?.id!=t.id || actionsSuspended)return;activate(t);postDelayed(this,60)}}
        repeaters[id]=repeat;postDelayed(repeat,400)
      }
    }
    rebuildTargets();invalidate()
  }
  /** Finger [id] lifts at [p]. */
  private fun lift(id:Int,p:P) {
    if (localPresses.remove(id)!=null) {invalidate();return}
    val t=pointers.remove(id)?:return
    repeaters.remove(id)?.let{removeCallbacks(it)}
    if(accent?.pointer==id){val chosen=accent?.selected;accent=null;activate(t.typed(chosen?.let{SurfaceKeyboard.Key("char",it)}));rebuildTargets();invalidate();return}
    if(firedOnPress.remove(id)){rebuildTargets();invalidate();return}
    if(t.kind=="pad"){trackpad.move(id,p);trackpad.up(id,false)}
    else if(t.kind=="key"&&t.key?.has("button")==true){if(pointers.values.none{it.key?.optInt("button",-1)==t.key.optInt("button")})onButton(t.key.optInt("button"),false)}
    else if(gestureKey(t)) { if(pointers.values.none { it.id == t.id }) gestures.up(t.id,target(p)?.id==t.id) }
    // A finger on a secret shows it only while it stays down; the lasting toggle is for TalkBack.
    else if(t.kind=="draw")finishStroke(t.node) else if(t.kind!="reveal"){val now=target(p);if(now?.id==t.id)activate(t) else if(now!=null&&t.renamed(now))activate(now)}
    rebuildTargets();invalidate()
  }
  private fun keyTarget(id:String)=targets.firstOrNull{it.kind=="key"&&it.key?.optString("id")==id}
  /** The game's key [id] on this screen, by the words on it, or null when the screen has none. */
  fun keyName(id:String):String?=keyTarget(id)?.label
  /** The key of this screen that sends the standard gamepad's button [index]. */
  fun keySending(index:Int):String?=targets.firstOrNull{it.kind=="key"&&it.key?.optInt("button",-1)==index}?.key?.optString("id")
  /** A phone's volume key presses the game's key [id] as another finger on its middle would:
   *  [pointer] is the volume key's own number, never a finger's. False when the screen has no such key. */
  fun volumeDown(pointer:Int,id:String,at:Long):Boolean {
    val t=keyTarget(id)?:return false
    inputAt=at.toDouble()
    try {press(pointer,t,P(t.rect.cx,t.rect.cy))} finally {inputAt=null}
    return true
  }
  /** The volume key is up again, on the middle of the key it holds here, wherever that is by now. */
  fun volumeUp(pointer:Int,at:Long) {
    val held=pointers[pointer]?.key?.optString("id")?.let(::keyTarget)?.rect
    inputAt=at.toDouble()
    try {lift(pointer,held?.let{P(it.cx,it.cy)}?:P(-1f,-1f))} finally {inputAt=null}
  }
  fun cancelTouches() {
    val old=pointers.values.toList();val releases=accessibleReleases.toMap()
    repeaters.values.forEach{removeCallbacks(it)};repeaters.clear();firedOnPress.clear()
    releases.values.forEach{removeCallbacks(it)};accessibleReleases.clear()
    accent=null;revealed.clear();pointers.clear();localPresses.clear();drawingPointer=null
    SurfaceSteps.run(listOf({gestures.cancel()},{trackpad.cancel()}, {old.firstOrNull{it.kind=="draw"}?.let{finishStroke(it.node)};Unit}) +
      (old.mapNotNull{it.key?.takeIf{it.has("button")}?.optInt("button")}+releases.keys).distinct().map{button->{onButton(button,false)}})
    rebuildTargets();invalidate()
  }
  private fun emit(name:String,payload:Any) { if(!actionsSuspended || isSurfaceRelease(payload))onEvent(name,payload) }
  private fun sendStroke(node:JSONObject,final:Boolean) {
    val s=drawing?:return;val points=s.points.drop(max(0,s.sentUpTo-1))
    if(points.isNotEmpty()&&(points.size>1||final)) {
      var i=0
      while(i<points.size) {emit(node.optString("event"),JSONObject().put("points",JSONArray(points.drop(i).take(20).map{listOf(it.x,it.y)})).put("color",s.color).put("width",s.width).put("stroke",s.stroke));i+=19}
      s.sentUpTo=s.points.size
    }
  }
  private fun finishStroke(node:JSONObject) {drawing?.let {sendStroke(node,true);strokes.add(it)};drawing=null;drawingPointer=null}
  private fun activate(t:Target, gesture:String? = null) {
    if (actionsSuspended && t.kind !in listOf("menu", "disconnect", "lcd") &&
      !(disconnectAvailable && t.kind == "key" && t.key?.optInt("button", -1) == 8)) return
    fun payload(key:JSONObject):Any {
      val original=key.opt("payload")?:JSONObject()
      if(gesture==null)return original
      val result=if(original is JSONObject)JSONObject(original.toString()) else JSONObject().apply {
        if(original is JSONArray)for(i in 0 until original.length())put(i.toString(),original.opt(i))
      }
      return result.put("gesture",gesture)
    }
    when(t.kind) {
      "disconnect"->onDisconnect()
      "menu"->onMenu()
      "quick"->t.key?.let {cancelTouches();emit(it.optString("event"),it.optJSONObject("payload")?:JSONObject())}
      "alternates"->openAlternates(t)
      "alternate"->{val source=accent?.source;accent?.pointer?.let{id->pointers.remove(id);repeaters.remove(id)?.let{removeCallbacks(it)}};accent=null;if(source!=null)activate(source.typed(t.board));Unit}
      "lcd"->{
        if(status==null&&message==null&&!actionsSuspended)return
        val reader=noticeReaders[t.id.substringBeforeLast('/')]
        if((status!=null||message!=null||actionsSuspended)&&reader?.advance()==true) {
          if(message!=null)messageDeadline=max(messageDeadline,SystemClock.uptimeMillis()+NoticeReader.PAGE_MS)
        } else onDetails()
      }
      "reveal"->{if(!revealed.add(t.id))revealed.remove(t.id)}
      "key"->{val k=t.key!!
        val input=layout?.parts?.firstOrNull {it.node.optString("type")=="keyboard" && it.node.optJSONObject("input")?.optString("event")==k.optString("event") }?.node?.optJSONObject("input")
        if(input!=null && k.optJSONObject("payload")?.has("key")==true) {
          val value=k.getJSONObject("payload").getString("key");val (next,edit)=keyboard.liveKey(text,SurfaceKeyboard.Key(mapOf("Backspace" to "delete","Enter" to "enter")[value]?:value));text=next;if(edit!=null)emit(input.getString("event"),edit);rebuildTargets();invalidate();return
        };val canvas=layout?.parts?.firstOrNull{it.node.optString("type")=="canvas"}?.node
        if(disconnectAvailable && k.optInt("button",-1)==8) {onDisconnect();return}
        if(k.has("button")) {
          val button=k.optInt("button")
          accessibleReleases.remove(button)?.let { removeCallbacks(it) }
          onButton(button,true)
          // A finger that still holds the same key keeps it down.
          val release=Runnable { accessibleReleases.remove(button);if(pointers.values.none{it.key?.optInt("button",-1)==button})onButton(button,false) }
          accessibleReleases[button]=release;postDelayed(release,120)
        }
        if(k.has("toggle"))toggles[k.optString("toggle")]=k.optString("id")
        when {
          k.optString("tool")=="undo"&&canvas!=null->{val last=strokes.removeLastOrNull();if(last!=null) {if(last.stroke!=null)strokes.removeAll{it.stroke==last.stroke};emit(canvas.optString("undoEvent","undo"),JSONObject().put("stroke",last.stroke?:JSONObject.NULL))}}
          k.optString("tool")=="clear"&&canvas!=null->{strokes.clear();emit(canvas.optString("clearEvent","clear"),JSONObject())}
          k.has("event")&&k.has("send")->{
            val chosen=layout?.parts.orEmpty().flatMap{it.node.objects("keys")}.firstOrNull{it.optString("toggle")==k.optString("send")&&it.optString("id")==toggles[k.optString("send")]}
            if(chosen!=null)emit(k.optString("event"),JSONObject((payload(k) as? JSONObject)?.toString()?:"{}").put("target",chosen.opt("value")?:chosen.optString("id")))
          }
          k.has("event")->emit(k.optString("event"),payload(k))
        }
      }
      "board"->{val k=t.board!!;val n=t.node
        if(n.has("input") && k.kind !in listOf("page","language")) {val (next,payload)=keyboard.liveKey(text,k);text=next;if(payload!=null)emit(n.getJSONObject("input").getString("event"),payload)} else when(k.kind) {
          "enter"->{val value=enteredText.trim();if(value.isNotEmpty()){emit(n.getJSONObject("submit").optString("event"),JSONObject().put("text",value));text=SurfaceKeyboard.State()}}
          "page"->page=if(page=="letters")"symbols" else "letters"
          "language"->{val languages=keyboard.languages(n,language);text=keyboard.applyKey(text,k);layoutId=languages[(languages.indexOf(layoutId)+1)%languages.size];page="letters"}
          else->text=keyboard.applyKey(text,k,if(n.has("slots"))n.optInt("slots")else n.optInt("maxLength",24))
        }
      }
    }
    rebuildTargets();invalidate();notifyAccessibility()
  }
  internal fun targetCenter(id:String):FloatArray?=targets.firstOrNull{it.id==id||it.id.endsWith("/$id") }?.let {
    viewport.screen(P(it.rect.cx*fit.scale,it.rect.cy*fit.scale)).let {p->floatArrayOf(p.x,p.y)}
  }
  private fun hasSelectKey()=layout?.parts.orEmpty().any {it.node.objects("keys").any {key->key.optInt("button",-1)==8}}
  private fun notifyAccessibility() {sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)}
  override fun onAttachedToWindow(){super.onAttachedToWindow();haptics.view=this;invalidate()}
  override fun onDetachedFromWindow(){removeCallbacks(tick);removeCallbacks(clearMessage);message=null;cancelTouches();clearPaint();liveBitmap?.recycle();liveBitmap=null;if(haptics.view===this)haptics.view=null;super.onDetachedFromWindow()}
  override fun onWindowFocusChanged(hasWindowFocus:Boolean){super.onWindowFocusChanged(hasWindowFocus);if(!hasWindowFocus){removeCallbacks(tick);removeCallbacks(clearMessage);noticeReaders.values.forEach{it.pause()};cancelTouches()}else invalidate()}
  override fun onVisibilityChanged(changedView:View,visibility:Int){super.onVisibilityChanged(changedView,visibility);if(visibility==VISIBLE)invalidate()else {removeCallbacks(tick);cancelTouches()}}

  private fun accessEvent(id:Int,type:Int) {val event=AccessibilityEvent.obtain(type);event.packageName=context.packageName;event.setSource(this,id);parent?.requestSendAccessibilityEvent(this,event)}
  override fun dispatchHoverEvent(e:MotionEvent):Boolean {
    val manager=context.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
    if(!manager.isTouchExplorationEnabled)return super.dispatchHoverEvent(e)
    val id=if(e.actionMasked==MotionEvent.ACTION_HOVER_EXIT)View.NO_ID else targets.indexOfFirst{it.hit.inside(design(e.x,e.y))}.let{if(it<0)View.NO_ID else it+1}
    if(id!=hoverId){if(hoverId!=View.NO_ID)accessEvent(hoverId,AccessibilityEvent.TYPE_VIEW_HOVER_EXIT);hoverId=id;if(id!=View.NO_ID)accessEvent(id,AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)}
    return id!=View.NO_ID
  }
  private fun accessibleTarget(t: Target) = t.kind != "timer" || !actionsSuspended && (!t.node.optBoolean("secret") || isRevealed(t.node))
  private fun clickable(t: Target) = t.kind in listOf("key","board","menu","quick","reveal","lcd","disconnect","alternate","alternates") &&
    (t.kind!="lcd"||status!=null||message!=null||actionsSuspended)
  private val nodes=object:AccessibilityNodeProvider(){
    override fun createAccessibilityNodeInfo(id:Int):AccessibilityNodeInfo? {
      if(id==View.NO_ID)return AccessibilityNodeInfo.obtain(this@GameSurfaceView).also{onInitializeAccessibilityNodeInfo(it);targets.indices.filter { i -> accessibleTarget(targets[i]) }.forEach {i->it.addChild(this@GameSurfaceView,i+1)}}
      val t=targets.getOrNull(id-1)?.takeIf { accessibleTarget(it) }?:return null
      return AccessibilityNodeInfo.obtain(this@GameSurfaceView,id).also{n->
        n.setSource(this@GameSurfaceView,id);n.setParent(this@GameSurfaceView);n.packageName=context.packageName;n.className=if(clickable(t))"android.widget.Button" else "android.view.View"
        n.contentDescription=liveLabel(t);n.viewIdResourceName=t.id;n.isEnabled=t.enabled;n.isVisibleToUser=isShown;n.isFocusable=true;n.isAccessibilityFocused=focusedId==id
        val key=t.key
        n.isSelected=if(key?.has("toggle")==true)toggles[key.optString("toggle")]==key.optString("id") else key?.optBoolean("selected")==true
        n.isCheckable=key?.has("toggle")==true;n.isChecked=n.isCheckable&&n.isSelected
        n.liveRegion=if(t.kind=="lcd")View.ACCESSIBILITY_LIVE_REGION_POLITE else View.ACCESSIBILITY_LIVE_REGION_NONE
        if(t.kind=="timer")n.text=liveLabel(t)
        n.isClickable=t.enabled&&clickable(t)
        val bounds=viewport.screen(DesignRect(t.hit.x*fit.scale,t.hit.y*fit.scale,(t.hit.x+t.hit.w)*fit.scale,(t.hit.y+t.hit.h)*fit.scale))
        val r=Rect(floor(bounds.left).toInt(),floor(bounds.top).toInt(),ceil(bounds.right).toInt(),ceil(bounds.bottom).toInt())
        @Suppress("DEPRECATION") n.setBoundsInParent(r)
        val location=IntArray(2);getLocationOnScreen(location);r.offset(location[0],location[1]);n.setBoundsInScreen(r)
        if(n.isClickable)n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
        if(t.enabled&&gestureKey(t)) {
          val gestures=t.key!!.optJSONArray("gestures")!!
          if((0 until gestures.length()).any { gestures.optString(it)=="hold" })n.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK,"Hold ${t.label}"))
          if((0 until gestures.length()).any { gestures.optString(it)=="double" })n.addAction(AccessibilityNodeInfo.AccessibilityAction(DOUBLE_ACTION,tr("Double tap {0}",t.label)))
        }
        n.addAction(if(focusedId==id)AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS else AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)
      }
    }
    override fun performAction(id:Int,action:Int,args:Bundle?):Boolean {
      if(id==View.NO_ID)return performAccessibilityAction(action,args)
      val t=targets.getOrNull(id-1)?:return false
      when(action){
        AccessibilityNodeInfo.ACTION_CLICK->{if(!t.enabled||!clickable(t))return false;PressFeedback.press(context,if(t.kind=="board")Haptics.Kind.SMALL else Haptics.Kind.BUTTON);activate(t);accessEvent(id,AccessibilityEvent.TYPE_VIEW_CLICKED)}
        AccessibilityNodeInfo.ACTION_LONG_CLICK,DOUBLE_ACTION->{val gesture=if(action==DOUBLE_ACTION)"double"else"hold";val a=t.key?.optJSONArray("gestures");if(!t.enabled||!gestureKey(t)||a==null||(0 until a.length()).none{a.optString(it)==gesture})return false;activate(t,gesture);accessEvent(id,AccessibilityEvent.TYPE_VIEW_CLICKED)}
        AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS->{
          targets.getOrNull(focusedId-1)?.takeIf{it.kind=="reveal"&&focusedId!=id}?.let{revealed.remove(it.id)}
          focusedId=id;rebuildTargets();accessEvent(id,AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED);invalidate()
        }
        AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS->{focusedId=View.NO_ID;if(t.kind=="reveal"){revealed.remove(t.id);rebuildTargets()};accessEvent(id,AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED);invalidate()}
        else->return false
      };return true
    }
    override fun findFocus(focus:Int):AccessibilityNodeInfo?=if(focus==AccessibilityNodeInfo.FOCUS_ACCESSIBILITY&&focusedId!=View.NO_ID)createAccessibilityNodeInfo(focusedId)else null
  }
  override fun getAccessibilityNodeProvider():AccessibilityNodeProvider=nodes
  companion object { const val DOUBLE_ACTION = 0x01020001 }
}
