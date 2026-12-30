package controller.plus

import android.content.SharedPreferences
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.pow

/**
 * Values are phone-owned settings; a whole frame resolves to one candidate. [colours] are the
 * player's own colours ([LookColour.parse]: "" for the look's own) and [surface] is glossy or
 * matte; a look saved before they existed reads as its own colours, Glossy.
 */
data class ControllerLook(val body:String,val buttons:String,val screen:String,val effect:String,val colours:String="",val surface:String="glossy") {
  val finish:String get() = if(body==buttons && screen=="finish:$body" && PadTheme.all.any {it.id==body && it.fx.name.lowercase()==effect})body else "mix"
  /** A finish outside the free shelf, a Matte surface or any colour of your own needs Pro. */
  val needsPro get()=finish !in free || surface=="matte" || colours.isNotEmpty()
  val valid get()=fieldIDs.all {valid(it,this[it])}
  operator fun get(id:String)=when(id){"look-body"->body;"look-buttons"->buttons;"look-screen"->screen;"look-colours"->colours;"look-surface"->surface;else->effect}
  fun changed(id:String,value:String)=when(id){"look-body"->copy(body=value);"look-buttons"->copy(buttons=value);"look-screen"->copy(screen=value)
    "look-colours"->copy(colours=value);"look-surface"->copy(surface=value);else->copy(effect=value)}
  /** The colours row's value on the wire: "designed" for the look's own colours. */
  val coloursValue get()=colours.ifEmpty {LookColour.DESIGNED}
  /** A whole finish starts from its own colours and keeps the surface; a saved look is all of itself. */
  fun applying(set:JSONObject,saved:List<SavedLook> = emptyList()):ControllerLook? {
    var next=this
    if(set.has("finish")) {
      val id=set.opt("finish") as? String ?: return null
      next=saved.firstOrNull {it.id==id}?.look ?: when {id=="mix"->next;id=="classic_dual" || PadTheme.all.any {it.id==id}->matched(id).copy(surface=surface);else->return null}
    }
    for(id in fieldIDs)if(set.has(id)) {
      var value=set.opt(id) as? String ?: return null
      // On the wire the colours row is "designed" or four entries, never empty.
      if(id=="look-colours") {if(value.isEmpty())return null;if(value==LookColour.DESIGNED)value=""}
      if(!valid(id,value))return null
      next=next.changed(id,value)
    }
    return next.takeIf {it.valid}
  }
  val fields get()=mapOf("body" to body,"buttons" to buttons,"screen" to screen,"effect" to effect,"colours" to colours,"surface" to surface)
  fun json()=JSONObject(fields)
  fun options(id:String):List<Pair<String,String>> {
    val choices=when(id) {
      "look-body","look-buttons"->PadTheme.all.map {it.id to it.name}
      "look-screen"->screens.map {it.id to it.name}+PadTheme.all.map {"finish:${it.id}" to "${it.name} screen"}
      else->effectIDs.map {it to it.replaceFirstChar(Char::uppercase)}
    }
    return if(choices.any {it.first==this[id]})choices else choices+listOf(this[id] to if(id=="look-body")"Own colour" else "Own colours")
  }
  val theme:PadTheme get()=composed.copy(matte=surface=="matte")
  /** Each slot's colour recolours the part it belongs to ([LookColour]), before the parts are put together. */
  private val composed:PadTheme get() {
    val mine=LookColour.parse(colours)
    if(finish!="mix")return PadTheme.named(finish).recoloured(mine)
    fun only(slot:String)=mine[slot]?.let {mapOf(slot to it)}.orEmpty()
    var t=if(colour(body)) {
      val c=Colors.hex(body)
      Finishes.finish("mix","Mix",fx=PadTheme.FX.NONE,body=body to LookContrast.hex(Colors.shade(c,-.25f)),buttons=List(4){"#26262b"}).copy(bumper=c,dish=Colors.shade(c,-.24f),dpadRecess=Colors.shade(c,-.12f),rubber=Colors.shade(c,-.5f),rimLight=Colors.alpha(Color.WHITE,.6f))
    } else PadTheme.named(body)
    t=t.recoloured(only("body"),fixInk=false)
    val own=buttons.split(',')
    var set=PadTheme.named(buttons)
    if(own.size==4)own.map(Colors::hex).let {set=set.copy(buttons=it,dpad=it[0],stick=it[0],keyMetal=null)}
    set=set.recoloured(only("buttons"),fixInk=false).recoloured(only("dpad"),fixInk=false)
    val colours=set.buttons
    val fx=PadTheme.FX.entries.first {it.name.lowercase()==effect}
    val lit=(PadTheme.all.firstOrNull {it.fx==fx} ?: PadTheme.classic).recoloured(only("accent"),fixInk=false)
    val s=screens.firstOrNull {it.id==screen};val retained=PadTheme.named(screen.removePrefix("finish:"))
    t=t.copy(bodyID=body,buttonsID=buttons,screenID=screen,buttonFX=if(own.size==4)PadTheme.FX.NONE else set.fx,buttonAccent=if(own.size==4)emptyList()else set.accent,id="mix",name="Mix",pro=true,mixed=true,buttons=colours,labels=colours.map(LookContrast::ink),
      dpad=set.dpad,stick=set.stick,
      // Gold keys glint as the phone tilts wherever their buttons go (look-mix.mjs keyMetal).
      keyMetal=if(own.size==4)null else set.keyMetal,
      print=LookContrast.ink(Colors.mix(t.bodyTop,t.bodyBottom,.5f)),bodyFX=t.fx,fx=fx,accent=lit.accent,plus=lit.plus,ownColours=mine.keys,
      lcdBack=s?.let {Colors.hex(it.glass)} ?: retained.lcdBack,lcdInk=s?.let {Colors.hex(it.ink)} ?: retained.lcdInk,
      lcdGlow=if(s!=null)false else retained.lcdGlow,bezel=if(s!=null)Colors.hex("#35343e")else retained.bezel)
    if(LookContrast.ratio(t.lcdBack,t.lcdInk)<7)t=t.copy(lcdInk=LookContrast.ink(t.lcdBack))
    val surrounds=listOf(t.bodyTop,t.bodyBottom,t.dish,t.dpadRecess)
    return t.copy(buttonRims=colours.map {LookContrast.rim(it,surrounds) ?: LookContrast.ink(it)},dpadRim=LookContrast.rim(t.dpad,listOf(t.dpadRecess)+surrounds) ?: LookContrast.ink(t.dpad),stickRim=LookContrast.rim(t.stick,listOf(t.dpadRecess)+surrounds) ?: LookContrast.ink(t.stick))
  }
  companion object {
    val rowIDs=listOf("look-body","look-buttons","look-screen","look-effect")
    /** The two rows that change a look without changing its parts. */
    val extraIDs=listOf("look-colours","look-surface")
    val fieldIDs=rowIDs+extraIDs
    val free=listOf("classic","brick","graphite","snow","sand","slate","olive")
    val effectIDs=listOf("none","sheen","neon","crystal","afterglow","indigo","galaxy","lava","synthwave","aurora","rainbow")
    data class Screen(val id:String,val name:String,val glass:String,val ink:String)
    val screens=listOf(Screen("green","Green","#a9b88d","#132013"),Screen("brick-green","Brick green","#8bac0f","#080e00"),
      Screen("amber","Amber","#241600","#ffd36a"),Screen("ice","Ice","#071c29","#bfe8ff"),
      Screen("paper","Paper","#ffffff","#171717"),Screen("night","Night","#08090c","#f4f6ff"))
    val swatches=listOf("#e5484d" to "Cherry","#ff9330" to "Orange","#ffd23f" to "Yellow","#b6f23a" to "Lime",
      "#2f9b55" to "Green","#19c3c9" to "Lagoon","#3d6bff" to "Blue","#9b5cff" to "Purple",
      "#ff7ab8" to "Pink","#ddd3bd" to "Sand","#989c78" to "Olive","#8a94a3" to "Slate",
      "#ffffff" to "White","#b9b6ae" to "Warm grey","#4b4c55" to "Graphite","#171717" to "Black")
    /** A look row's value as the glass shows it: finish and effect names stay as they are; the
     *  plain screen colours, a finish's screen, None and Own colour(s) are the app's words. */
    fun shown(id:String,value:String,title:String?):String = when {
      title==null -> tr("Own colours")
      id=="look-screen" && value.startsWith("finish:") -> tr("{0} screen",PadTheme.named(value.removePrefix("finish:")).name)
      id=="look-screen" && screens.any {it.id==value} -> tr(title)
      id=="look-effect" && value=="none" -> tr("None")
      title=="Own colour" || title=="Own colours" -> tr(title)
      else -> title
    }
    fun matched(id:String):ControllerLook {val t=PadTheme.named(if(id=="classic_dual")"classic" else id);return ControllerLook(t.id,t.id,"finish:${t.id}",t.fx.name.lowercase())}
    fun colour(value:String)=value.matches(Regex("#[0-9a-f]{6}"))
    fun valid(id:String,value:String):Boolean=when(id) {
      "look-body"->PadTheme.all.any {it.id==value} || colour(value)
      "look-buttons"->PadTheme.all.any {it.id==value} || value.split(',').let {it.size==4 && it.all(::colour)}
      "look-screen"->screens.any {it.id==value} || PadTheme.all.any {"finish:${it.id}"==value}
      "look-effect"->value in effectIDs
      "look-colours"->LookColour.valid(value)
      "look-surface"->value in LookColour.SURFACES
      else->false
    }
    /** A stored look; one saved before colours and surfaces reads as its own colours, Glossy. */
    fun from(o:JSONObject?):ControllerLook? {
      o ?: return null
      val parts=listOf("body","buttons","screen","effect").map {o.opt(it)}.takeIf {it.all {v->v is String}} ?: return null
      fun extra(key:String,default:String):String? {val v=o.opt(key);return if(v==null || v==JSONObject.NULL)default else v as? String}
      val colours=extra("colours","") ?: return null;val surface=extra("surface","glossy") ?: return null
      return ControllerLook(parts[0] as String,parts[1] as String,parts[2] as String,parts[3] as String,colours,surface).takeIf {it.valid}
    }
    /** A random body, buttons, screen and effect in their own colours; the surface stays. */
    fun surprise(surface:String="glossy")=ControllerLook(PadTheme.all.random().id,PadTheme.all.random().id,screens.random().id,effectIDs.random(),surface=surface)
  }
}
object LookContrast {
  fun luminance(c:Int):Double {
    fun linear(v:Int):Double {val x=v/255.0*((c ushr 24)/255.0);return if(x<=.04045)x/12.92 else ((x+.055)/1.055).pow(2.4)}
    return .2126*linear((c ushr 16)and 255)+.7152*linear((c ushr 8)and 255)+.0722*linear(c and 255)
  }
  fun ratio(a:Int,b:Int):Double {val x=luminance(a);val y=luminance(b);return (maxOf(x,y)+.05)/(minOf(x,y)+.05)}
  fun ink(c:Int)=if(ratio(Color.BLACK,c)>=ratio(Color.WHITE,c))Color.BLACK else Color.WHITE
  /** The ink of a word on a cap that has no letter colour of its own (L, R and SELECT as a game's big keys). A
   *  see-through [cap] shows the [well] it lies in. */
  fun capInk(cap:Int,well:Int):Int {
    val a=(cap ushr 24)/255.0
    fun seen(shift:Int)=(((cap shr shift)and 255)*a+((well shr shift)and 255)*(1-a)).toInt() shl shift
    return if(ink((0xff shl 24)or seen(16)or seen(8)or seen(0))==Color.WHITE)Color.WHITE else 0xff26222e.toInt()
  }
  /** Whether [print] is lighter than the [shell] it stands on. Darkening it would make it harder to read. */
  fun printsLight(print:Int,shell:Int)=luminance(print)>luminance(shell)
  /** A picture's colour on a key of [ground]: its own, made lighter on a dark key and darker on a light
   *  one until it can be seen. A colour that cannot, such as white on a white key, is the [ink]. */
  fun legible(c:Int,ground:Int,ink:Int):Int {
    val bright=light(ground);var step=if(bright)0f else .12f
    while(step<=.601f) {
      fun mixed(v:Int)=(v+((if(bright)0 else 255)-v)*step).toInt()
      val k=(0xff shl 24)or(mixed((c shr 16)and 255)shl 16)or(mixed((c shr 8)and 255)shl 8)or mixed(c and 255)
      if(ratio(k,ground)>=3)return k
      step+=.12f
    }
    return ink
  }
  /** A colour that dark print reads better on. */
  fun light(c:Int)=(((c shr 16)and 255)*299+((c shr 8)and 255)*587+(c and 255)*114)/1000>165
  fun rim(c:Int,backgrounds:List<Int>):Int?=if(backgrounds.none {ratio(c,it)<1.6})null else ink(c)
  fun hex(c:Int)="#%06x".format(c and 0xffffff)
}
data class SavedLook(val id:String,val name:String,val look:ControllerLook) {
  fun metadata()=look.json().put("id",id).put("name",name)
}
class LookStore(private val prefs:SharedPreferences) {
  val committed:ControllerLook get()=runCatching {ControllerLook.from(JSONObject(prefs.getString("controller-look",null)!!))}.getOrNull() ?: ControllerLook.matched(prefs.getString("controller-skin","classic") ?: "classic")
  fun commit(look:ControllerLook) {if(look.valid)prefs.edit().putString("controller-look",look.json().toString()).putString("controller-skin",look.finish).apply()}
  val saved:List<SavedLook> get()=runCatching {
    val array=JSONArray(prefs.getString("controller-looks","[]"));val seen=mutableSetOf<String>()
    (0 until array.length()).mapNotNull {i->val o=array.optJSONObject(i) ?: return@mapNotNull null
      val id=o.optString("id");val name=o.optString("name");val look=ControllerLook.from(o) ?: return@mapNotNull null
      if(id !in (1..6).map {"saved-$it"} || name.isEmpty() || clean(name)!=name || !seen.add(id))null else SavedLook(id,name,look)
    }.take(6)
  }.getOrDefault(emptyList())
  fun save(look:ControllerLook,name:String,replacing:String?=null):Boolean {
    val clean=clean(name);if(!look.valid||clean.isEmpty())return false
    val list=saved.toMutableList();val id=replacing ?: (1..6).map {"saved-$it"}.firstOrNull {id->list.none {it.id==id}} ?: return false
    if(id !in (1..6).map {"saved-$it"} || replacing!=null && list.none {it.id==id})return false
    val slot=SavedLook(id,clean,look);val index=list.indexOfFirst {it.id==id};if(index>=0)list[index]=slot else list.add(slot)
    prefs.edit().putString("controller-looks",JSONArray(list.map {it.metadata()}).toString()).apply();return true
  }
  companion object {fun clean(name:String):String {val s=Plain.text(name,"",24).trim().take(24);return if(s.lastOrNull()?.isHighSurrogate()==true)s.dropLast(1)else s}}
}

val PadTheme.sourceBody get()=bodyID ?: id
val PadTheme.sourceButtons get()=buttonsID ?: id
val PadTheme.sourceScreen get()=screenID ?: "finish:$id"
/** Preserve Remote's original Classic stick and glass independently of the other three selections;
 *  colours of the player's own replace the mould's stick. Its keys have the gamepad's colours. */
val PadTheme.remotePalette:PadTheme get() {
  var t=this
  if(mixed && sourceButtons=="classic" && "buttons" !in ownColours)t=t.copy(buttonRims=buttons.map {LookContrast.ink(it)})
  if(sourceButtons=="classic" && "dpad" !in ownColours)
    t=t.copy(stick=Colors.hex("#615d68"),stickRim=if(mixed)LookContrast.ink(Colors.hex("#615d68"))else stickRim)
  if(sourceScreen=="finish:classic")t=t.copy(lcdBack=Colors.hex("#b8c6a2"),lcdInk=Colors.hex("#203323"),bezel=Colors.hex("#49464e"),lcdGlow=false)
  return t
}
