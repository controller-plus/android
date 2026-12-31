package controller.plus

import android.content.Context
import org.json.JSONObject
import kotlin.math.min
import kotlin.math.max
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

/** `stickApart`: the stick is for the other thumb (a view's stickHand: "other") and sits apart
 *  from the keys, at the top corner of the far end of a phone held sideways. */
data class RemoteConfig(val hand: String = "right", val buttons: Int = 2, val stick: Boolean = false, val labels: List<String> = listOf("A", "B"), val stickApart: Boolean = false) {
  companion object {
    fun view(v: JSONObject?): RemoteConfig {
      if (v?.optString("kind") != "remote") return RemoteConfig()
      val b = v.optJSONArray("buttons")
      val labels = if (b != null && b.length() in 1..2) (0 until b.length()).map { i ->
        val item = b.optJSONObject(i)
        if (item?.optString("id") != listOf("face.south","face.east")[i]) return RemoteConfig()
        val label = item.opt("label") as? String ?: return RemoteConfig()
        if (label.isBlank() || label.length > 12 || label.any { Character.isISOControl(it) }) return RemoteConfig()
        label
      } else return RemoteConfig()
      return RemoteConfig(v.optString("hand").takeIf { it in listOf("left","right") } ?: "right", labels.size, v.optBoolean("stick"), labels,
        v.optBoolean("stick") && v.optString("stickHand") == "other")
    }
  }
}

class RemotePreferences(context: Context) {
  private val prefs = context.getSharedPreferences("modes", Context.MODE_PRIVATE)
  var motion: Boolean
    get() = prefs.getBoolean("remote.motion", true)
    set(value) { prefs.edit().putBoolean("remote.motion", value).apply() }
  fun resolve(view: JSONObject?): RemoteConfig {
    val suggested = RemoteConfig.view(view)
    // The player's saved Remote settings (one or two keys, a stick) apply to any Remote, with one
    // exception: a game that puts the stick under the other thumb needs that stick and its keys
    // as it names them, so they are shown as asked. The hand is always the player's own.
    if (suggested.stickApart) return suggested.copy(hand = prefs.getString("remote.hand", null) ?: suggested.hand)
    return suggested.copy(hand = prefs.getString("remote.hand", null) ?: suggested.hand,
      buttons = if (prefs.contains("remote.buttons")) prefs.getInt("remote.buttons", 2) else suggested.buttons,
      stick = if (prefs.contains("remote.stick")) prefs.getBoolean("remote.stick", false) else suggested.stick)
  }
  fun hand(value: String) { require(value in listOf("left","right")); prefs.edit().putString("remote.hand", value).apply() }
  fun buttons(value: Int) { require(value in 1..2); prefs.edit().putInt("remote.buttons", value).apply() }
  fun stick(value: Boolean) { prefs.edit().putBoolean("remote.stick", value).apply() }
}

/** Public browser Remote geometry, in logical units. Shell insets follow remote.css. */
class RemoteLayout(val width: Float, val height: Float, safeLeft: Float = if(width>height)24f else 20f, val top: Float = 12f,
  safeRight: Float = width - if(width>height)24f else 20f, val bottom: Float = height - 12f, val config: RemoteConfig = RemoteConfig(), practiceScale: Float? = null) {
  companion object {
    /** The sculpted body in a box of [w] by [h], as the browser page draws it (`remoteOutline`): where it starts,
     *  then a line (2 numbers), a quadratic curve (4) or a cubic curve (6) at a time. Its waist leaves the thumb
     *  deck and the screens, 26 dp from the box, clear of the bright rim. Sideways the lower corners are tighter,
     *  because a screen reaches into one of them. */
    fun outline(w:Float,h:Float):List<FloatArray> {
      val corner=if(w>h*1.12f)50f else 72f;val bend=corner*7/12
      return listOf(floatArrayOf(44f,3f),
        floatArrayOf(w-44,3f),floatArrayOf(w-3,3f,w-3,48f),floatArrayOf(w-3,h*.31f),
        floatArrayOf(w-3,h*.43f,w-22,h*.47f,w-19,h*.58f),floatArrayOf(w-12,h*.84f),
        floatArrayOf(w-9,h*.96f,w-bend,h-3,w-corner,h-3),floatArrayOf(corner,h-3),
        floatArrayOf(bend,h-3,9f,h*.96f,12f,h*.84f),floatArrayOf(19f,h*.58f),
        floatArrayOf(22f,h*.47f,3f,h*.43f,3f,h*.31f),floatArrayOf(3f,48f),floatArrayOf(3f,3f,44f,3f))
    }
  }
  val h=max(1f,bottom-top)
  val w=min(safeRight-safeLeft,if(width>height)1120f else 520f)
  val left=(safeLeft+safeRight-w)/2
  val right=left+w
  val wide=w>h*1.12f
  /** `tight`: a trigger keeps only the least margin of the deck around it (30 units, 16 pixels
   *  at its smallest), so it reaches for the edge. */
  private data class Control(val id:String,val x:Float,val y:Float,val size:Float,val rim:Float,val tight:Boolean=false) {
    val clearance=size/2+rim+if(tight)30f else size*.31f+5
  }
  // Two keys and no stick is a trigger and a second key (a light gun's FIRE): the first key is
  // larger and sits by the edge of the hand that holds the phone, low, where that thumb lands
  // without stretching; the second is further in.
  private val trigger=config.buttons==2&&!config.stick
  private val sizeA=if(trigger)150f else 124f
  private data class Pack(val controls:List<Control>) {
    val left=controls.minOf {it.x-it.clearance};val top=controls.minOf {it.y-it.clearance}
    val width=controls.maxOf {it.x+it.clearance}-left;val height=controls.maxOf {it.y+it.clearance}-top
  }
  // `high`: the first key is the upper one (a trigger on a phone held sideways like a gun: the
  // thumb comes over the top edge at the hand's end).
  private fun pack(dx:Float,dy:Float,horizontal:Boolean=false,compact:String="",high:Boolean=false)=Pack(buildList {
    if(config.stick)add(Control("stick",0f,0f,108f,6f))
    val ax=if(horizontal&&config.stick)when(compact){"narrow"->106f;"short"->114f;else->if(config.buttons==2)132f else 148f}else 0f
    val ay=if(config.stick)if(horizontal)when(compact){"narrow"->43f;"short"->20f;else->24f}else 148f else 0f
    add(Control("a",ax+if(config.buttons==2)dx else 0f,ay+if(config.buttons==2&&!high)dy else 0f,sizeA,10f,trigger))
    if(config.buttons==2)add(Control("b",ax,ay+if(high)dy else 0f,80f,10f))
  })
  private data class Placement(val packed:Pack,val scale:Float,val deckX:Float,val deckY:Float,val railX:Float,val railWidth:Float,val aimHeight:Float)
  private val headerTop=if(wide)10f else 14f
  private val headerHeight=if(h<600)100f else 104f
  private val sideTriggers = if (wide && trigger) listOf(
    pack(if (h < 330) 150f else 92f, if (h < 330) 58f else 138f, high = true),
    pack(104f,120f,true,high=true), pack(118f,104f,true,high=true),
    pack(150f,30f,true,high=true), pack(154f,22f,true,high=true),
  ) else emptyList()
  private val rail = if (!wide) w - 52 else run {
    val normal = min(450f, max(234f, w * .45f))
    // A short sideways Remote can yield some of its screen rail to keep A at least 100 across.
    val least = 100 / sizeA
    val deck = if (practiceScale != null) sideTriggers.filter { it.height * least <= h - 64 }.minOfOrNull { it.width } else null
    if (deck == null) normal else min(normal, w - 58 - deck * least)
  }
  private val railLeft = if (wide && config.hand == "left") w - 26 - rail else 26f
  private val display = practiceScale?.let {
    val footer = if (wide) 14f else 14 + 230 * 100 / 150f + 38
    PracticeDisplay(left + railLeft + rail / 2, top + headerTop, rail - 14,
      h - headerTop - 14 - 8 - 44 - footer, it, 7f, 7f, 160, 144)
  }
  private val buttonRowTop = (display?.bezel?.bottom?.minus(top) ?: (headerTop + headerHeight)) + 8
  private val deckTop = display?.let { buttonRowTop + 44 + 14 }
  private val aimTop=buttonRowTop+44+8
  private fun arrange():Placement {
    var scale=if (display != null) 1.24f else min(1.24f,min(w/330,h/760))
    var aimHeight=if(wide)min(320f,h-aimTop-12)else min(290f,max(144f,h*.30f))
    val sign=if(config.hand=="left")-1 else 1
    if(wide) {
      val railWidth=rail
      val portraitWidth=min(520f,h-16)
      val minimumScale=if (display != null) 100f/sizeA else 44f/if(config.buttons==2)80f else if(config.stick)108f else 124f
      val portraitScale=max(minimumScale,RemoteLayout(portraitWidth,w+24,0f,0f,portraitWidth,w+24,config).scale)
      val candidates = if (trigger) sideTriggers.toMutableList() else mutableListOf(
        pack(if(h<330)132f else 82f,if(h<330)58f else 132f,!(config.stick&&h<330&&config.buttons==2)),
        pack(96f,112f,true), pack(110f,100f,true), pack(136f,32f,true), pack(140f,24f,true))
      if(config.stick)candidates.add(pack(68f,107f,true))
      if(config.stick&&config.buttons==2){candidates.add(pack(86f,93f,true,"short"));candidates.add(pack(70f,106f,true,"narrow"))}
      if(config.stick){candidates.add(pack(136f,32f));candidates.add(pack(140f,24f))}
      fun fit(candidate:Pack)=min(portraitScale,min((w-railWidth-58)/candidate.width,(h-64)/candidate.height))
      val packed=candidates.firstOrNull {fit(it)>=portraitScale-.001f}?:candidates.reduce {best,candidate->if(fit(candidate)>fit(best))candidate else best}
      scale=fit(packed)
      val railX=if(config.hand=="right")26f else w-26-railWidth
      val areaLeft=if(config.hand=="right")railX+railWidth+6 else 26f
      val areaRight=if(config.hand=="right")w-26 else railX-6
      // A trigger's deck sits at the top and against the end the hand holds; the others in the middle.
      return Placement(packed,scale,if(trigger)(if(config.hand=="right")areaRight-packed.width*scale else areaLeft)else (areaLeft+areaRight-packed.width*scale)/2,
        if(trigger)min(12f,(h-packed.height*scale)/2)else (h-packed.height*scale)/2,railX,railWidth,aimHeight)
    }
    val availableBottom=h-if(h>=650 && (deckTop == null || h-deckTop > 260))72 else 38
    val candidates=if(trigger)mutableListOf(pack(92f,138f),pack(104f,120f),pack(118f,104f),pack(150f,30f),pack(154f,22f))
      else if(config.buttons==2)mutableListOf(pack(82f,132f),pack(96f,112f),pack(110f,100f),pack(136f,32f),pack(140f,24f))else mutableListOf(pack(0f,0f))
    if(config.stick) {candidates.add(pack(82f,132f,true));candidates.add(pack(68f,107f,true))}
    if(config.stick&&config.buttons==2){candidates.add(pack(86f,93f,true,"short"));candidates.add(pack(70f,106f,true,"narrow"))}
    var best:Triple<Pack,Float,Float>?=null
    for(motionHeight in if (deckTop == null) listOf(aimHeight,128f) else listOf(deckTop - aimTop - 14)) {
      for(candidate in candidates) {
        val size=min(scale,min((w-52)/candidate.width,(availableBottom-aimTop-motionHeight-14)/candidate.height))
        if(candidate.controls.minOf {it.size*size}<44)continue
        if(best==null||size>best.second+.001f)best=Triple(candidate,size,motionHeight)
        if(size>=scale-.001f)break
      }
      if(best!=null)break
    }
    val chosen=best?:candidates.last().let {Triple(it,min(scale,min((w-52)/it.width,(availableBottom-aimTop-142)/it.height)),128f)}
    val packed=chosen.first;scale=chosen.second;aimHeight=chosen.third
    val availableTop=aimTop+aimHeight+14
    // A trigger's deck sits low and against the side of the hand; the others high and in the middle,
    // a little toward the hand, as far as the deck keeps the screens' own margin.
    val side=(w-packed.width*scale)/2
    return Placement(packed,scale,if(trigger)(if(sign==1)w-26-packed.width*scale else 26f)else side+sign*min(8f,min(w*.015f,max(0f,side-26))),
      availableTop+max(0f,availableBottom-availableTop-packed.height*scale)*(if(trigger).8f else .22f),26f,w-52,aimHeight)
  }
  // The stick for the other thumb, sideways: a controller's stick as large as one (a well of 150
  // at full size) in the very corner of the far end, where that thumb lands. Nothing comes within
  // 40 of its well: the status rail and its small keys move over and narrow to make room, to 200
  // at the least, and the keys keep their layout without a stick. On a shorter phone everything
  // shrinks together; where the keys would fall under 44 or the well under 100 it stays on the
  // deck. The numbers are the kit's (web/remote-layout.mjs).
  private val apart:Placement? = if(!(config.stick&&config.stickApart&&wide))null else RemoteLayout(width,height,safeLeft,top,safeRight,bottom,config.copy(stick=false,stickApart=false)).placement.let {k->
    val s=min(k.scale,(w-26-14-28-40-200)/(150f+k.packed.width))
    if(k.packed.controls.minOf {it.size*s}<44f||150f*s<100f)null else {
      val r=75f*s;val deckWidth=k.packed.width*s;val right=config.hand=="right";val deckX=if(right)w-26-deckWidth else 26f
      val from=if(right)28+2*r+40 else deckX+deckWidth+14;val to=if(right)deckX-14 else w-28-2*r-40;val railWidth=min(330f,to-from)
      Placement(k.packed,s,deckX,min(12f,(h-k.packed.height*s)/2),(from+to-railWidth)/2,railWidth,k.aimHeight)
    }
  }
  // Upright (Kaan, 13 November 2026: the top left corner, "and a regular size joystick"): the
  // stick in the top corner too, a well of up to 150, the four small keys two by two beside it
  // (CENTER, VIEW; MOTION, MENU), 40 clear of its well; the status screen keeps its whole width 40
  // under it, then the aim glass, then FIRE and CALIBRATE low by the hand, as without the stick on
  // a shell shorter by the stick's row. Where the shell is too narrow for a 100 well and two 52
  // keys it stays on the deck. The kit's numbers (web/remote-layout.mjs).
  private class Upright(val placement:Placement,val radius:Float,val headerY:Float,val headerHeight:Float,val aimTop:Float)
  private val upright:Upright? = if(!(config.stick&&config.stickApart&&!wide))null else {
    val s=min(1f,(w-26-28-40-2*52f-8)/150f)
    if(150f*s<100f)null else {
      val r=75f*s;val headerY=24+max(2*r,96f)+40;val shift=headerY-66
      val below=RemoteLayout(width,height,safeLeft,top,safeRight,bottom-shift,config.copy(stick=false,stickApart=false))
      val p=below.placement
      Upright(p.copy(deckY=p.deckY+shift),r,headerY,below.headerHeight,below.aimTop+shift)
    }
  }
  val stickApart=apart!=null||upright!=null
  private val placement=apart?:upright?.placement?:arrange()
  val scale=placement.scale
  private fun box(x:Float,y:Float,width:Float,height:Float)=DesignRect(left+x,top+y,left+x+width,top+y+height)
  val lcd=display?.glass ?: if(upright!=null)box(26f+7,upright.headerY+7,w-52-14,upright.headerHeight-14) else box(placement.railX+7,headerTop+7,placement.railWidth-14,headerHeight-14)
  private val keyRowWidth=if(stickApart || display != null)placement.railWidth else max(252f,placement.railWidth)
  private val keyX=if(wide)if(config.hand=="left")placement.railX+placement.railWidth-keyRowWidth else placement.railX else placement.railX-(keyRowWidth-placement.railWidth)/2
  private val columns = if (display == null) 4 else 3
  private val keyWidth=(keyRowWidth-6*(columns-1))/columns
  private fun key(index:Int):DesignRect {
    upright?.let {u->
      val keysX=if(config.hand=="right")28+2*u.radius+40 else 26f;val keyW=(w-26-28-2*u.radius-40-8)/2
      return box(keysX+(index%2)*(keyW+8),24+u.radius-48+(index/2)*52f,keyW,44f)
    }
    val i=if(config.hand=="left")columns-1-index else index;return box(keyX+i*(keyWidth+6),buttonRowTop,keyWidth,44f)
  }
  val centerKey=key(0);val pageKey=key(1);val motionKey=key(2);val menuKey=key(columns-1)
  val center=P(centerKey.centerX(),centerKey.centerY());val menu=P(menuKey.centerX(),menuKey.centerY())
  val aim=box(placement.railX,upright?.aimTop?:aimTop,placement.railWidth,placement.aimHeight)
  val notice=lcd
  private fun control(id:String):Pair<P,Float> {
    val p=placement;val c=p.packed.controls.firstOrNull {it.id==id}?:return P((left+right)/2,top+h/2) to 0f
    val xx=if(config.hand=="left")p.packed.width-(c.x-p.packed.left)else c.x-p.packed.left
    return P(left+p.deckX+xx*scale,top+p.deckY+(c.y-p.packed.top)*scale) to c.size*scale/2
  }
  private val apartRadius=upright?.radius?:75f*scale
  /** Where a touch takes a stick that sits apart in its corner (half way across its clear gap); null otherwise. */
  val pad:DesignRect? = if(stickApart)box(if(config.hand=="right")4f else w-28-2*apartRadius-20,4f,24+2*apartRadius+20,2*apartRadius+46)else null
  val a=control("a").first;val b=control("b").first
  val rest=if(stickApart)P(left+(if(config.hand=="right")28+apartRadius else w-28-apartRadius),top+24+apartRadius)else control("stick").first
  val aRadius=control("a").second;val bRadius=control("b").second;val stickRadius=if(stickApart)apartRadius else control("stick").second
  val wells=placement.packed.controls.map {val (at,r)=control(it.id);at to r+it.rim*scale}+if(stickApart)listOf(rest to stickRadius+6*scale)else emptyList()
  val deck=box(placement.deckX,placement.deckY,placement.packed.width*scale,placement.packed.height*scale)
  val deckRadius=60*scale
  val deckOutline:List<P> = listOf(
    P(deck.right-deckRadius,deck.top+deckRadius) to -90,
    P(deck.right-deckRadius,deck.bottom-deckRadius) to 0,
    P(deck.left+deckRadius,deck.bottom-deckRadius) to 90,
    P(deck.left+deckRadius,deck.top+deckRadius) to 180
  ).flatMap {(at,start)->(0..24).map {i->val a=(start+i*90f/24)*PI/180;P(at.x+cos(a).toFloat()*deckRadius,at.y+sin(a).toFloat()*deckRadius)}}
}
