package controller.plus

import android.content.SharedPreferences
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.pow

/** Values are phone-owned settings; a whole frame resolves to one candidate. */
data class ControllerLook(val body:String,val buttons:String,val screen:String,val effect:String) {
  val finish:String get() = if(body==buttons && screen=="finish:$body" && PadTheme.all.any {it.id==body && it.fx.name.lowercase()==effect})body else "mix"
  val needsPro get()=finish !in free
  val valid get()=rowIDs.all {valid(it,this[it])}
  operator fun get(id:String)=when(id){"look-body"->body;"look-buttons"->buttons;"look-screen"->screen;else->effect}
  fun changed(id:String,value:String)=when(id){"look-body"->copy(body=value);"look-buttons"->copy(buttons=value);"look-screen"->copy(screen=value);else->copy(effect=value)}
  fun applying(set:JSONObject,saved:List<SavedLook> = emptyList()):ControllerLook? {
    var next=this
    if(set.has("finish")) {
      val id=set.opt("finish") as? String ?: return null
      next=saved.firstOrNull {it.id==id}?.look ?: when {id=="mix"->next;id=="classic_dual" || PadTheme.all.any {it.id==id}->matched(id);else->return null}
    }
    for(id in rowIDs)if(set.has(id)) {
      val value=set.opt(id) as? String ?: return null
      if(!valid(id,value))return null
      next=next.changed(id,value)
    }
    return next.takeIf {it.valid}
  }
  val fields get()=mapOf("body" to body,"buttons" to buttons,"screen" to screen,"effect" to effect)
  fun json()=JSONObject(fields)
  fun options(id:String):List<Pair<String,String>> {
    val choices=when(id) {
      "look-body","look-buttons"->PadTheme.all.map {it.id to it.name}
      "look-screen"->screens.map {it.id to it.name}+PadTheme.all.map {"finish:${it.id}" to "${it.name} screen"}
      else->effectIDs.map {it to it.replaceFirstChar(Char::uppercase)}
    }
    return if(choices.any {it.first==this[id]})choices else choices+listOf(this[id] to if(id=="look-body")"Own colour" else "Own colours")
  }
  val theme:PadTheme get() {
    if(finish!="mix")return PadTheme.named(finish)
    var t=if(colour(body)) {
      val c=Colors.hex(body)
      Finishes.finish("mix","Mix",fx=PadTheme.FX.NONE,body=body to LookContrast.hex(Colors.shade(c,-.25f)),buttons=List(4){"#26262b"}).copy(bumper=c,dish=Colors.shade(c,-.24f),dpadRecess=Colors.shade(c,-.12f),rubber=Colors.shade(c,-.5f),rimLight=Colors.alpha(Color.WHITE,.6f))
    } else PadTheme.named(body)
    val set=PadTheme.named(buttons);val own=buttons.split(',');val colours=if(own.size==4)own.map(Colors::hex)else set.buttons
    val fx=PadTheme.FX.entries.first {it.name.lowercase()==effect}
    val s=screens.firstOrNull {it.id==screen};val retained=PadTheme.named(screen.removePrefix("finish:"))
    t=t.copy(bodyID=body,buttonsID=buttons,screenID=screen,buttonFX=if(own.size==4)PadTheme.FX.NONE else set.fx,buttonAccent=if(own.size==4)emptyList()else set.accent,id="mix",name="Mix",pro=true,mixed=true,buttons=colours,labels=colours.map(LookContrast::ink),
      dpad=if(own.size==4)colours[0]else set.dpad,stick=if(own.size==4)colours[0]else set.stick,
      // Gold keys glint as the phone tilts wherever their buttons go (look-mix.mjs keyMetal).
      keyMetal=if(own.size==4)null else set.keyMetal,
      print=LookContrast.ink(Colors.mix(t.bodyTop,t.bodyBottom,.5f)),bodyFX=t.fx,fx=fx,accent=PadTheme.all.firstOrNull {it.fx==fx}?.accent.orEmpty(),
      lcdBack=s?.let {Colors.hex(it.glass)} ?: retained.lcdBack,lcdInk=s?.let {Colors.hex(it.ink)} ?: retained.lcdInk,
      lcdGlow=if(s!=null)false else retained.lcdGlow,bezel=if(s!=null)Colors.hex("#35343e")else retained.bezel)
    if(LookContrast.ratio(t.lcdBack,t.lcdInk)<7)t=t.copy(lcdInk=LookContrast.ink(t.lcdBack))
    val surrounds=listOf(t.bodyTop,t.bodyBottom,t.dish,t.dpadRecess)
    return t.copy(buttonRims=colours.map {LookContrast.rim(it,surrounds) ?: LookContrast.ink(it)},dpadRim=LookContrast.rim(t.dpad,listOf(t.dpadRecess)+surrounds) ?: LookContrast.ink(t.dpad),stickRim=LookContrast.rim(t.stick,listOf(t.dpadRecess)+surrounds) ?: LookContrast.ink(t.stick))
  }
  companion object {
    val rowIDs=listOf("look-body","look-buttons","look-screen","look-effect")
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
      else->false
    }
    fun from(o:JSONObject?):ControllerLook?=o?.let {o-> listOf("body","buttons","screen","effect").map {o.opt(it)}.takeIf {it.all {v->v is String}}?.let {ControllerLook(it[0] as String,it[1] as String,it[2] as String,it[3] as String)} }?.takeIf {it.valid}
    fun surprise()=ControllerLook(PadTheme.all.random().id,PadTheme.all.random().id,screens.random().id,effectIDs.random())
  }
}
object LookContrast {
  fun luminance(c:Int):Double {
    fun linear(v:Int):Double {val x=v/255.0*((c ushr 24)/255.0);return if(x<=.04045)x/12.92 else ((x+.055)/1.055).pow(2.4)}
    return .2126*linear((c ushr 16)and 255)+.7152*linear((c ushr 8)and 255)+.0722*linear(c and 255)
  }
  fun ratio(a:Int,b:Int):Double {val x=luminance(a);val y=luminance(b);return (maxOf(x,y)+.05)/(minOf(x,y)+.05)}
  fun ink(c:Int)=if(ratio(Color.BLACK,c)>=ratio(Color.WHITE,c))Color.BLACK else Color.WHITE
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
/** Preserve Remote's original Classic parts independently of the other three selections. */
val PadTheme.remotePalette:PadTheme get() {
  var t=this
  if(sourceButtons=="classic") {
    val face=buttons.toMutableList();face[2]=Colors.hex("#a32c59");face[1]=Colors.hex("#3d64a2")
    val ink=labels.toMutableList();for(i in listOf(1,2))ink[i]=if(mixed)LookContrast.ink(face[i])else Colors.hex("#fff8ef")
    t=t.copy(buttons=face,labels=ink,stick=Colors.hex("#615d68"),buttonRims=if(mixed)face.map {LookContrast.ink(it)}else buttonRims,
      stickRim=if(mixed)LookContrast.ink(Colors.hex("#615d68"))else stickRim)
  }
  if(sourceScreen=="finish:classic")t=t.copy(lcdBack=Colors.hex("#b8c6a2"),lcdInk=Colors.hex("#203323"),bezel=Colors.hex("#49464e"),lcdGlow=false)
  return t
}
