package controller.plus

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import org.json.JSONObject
import java.util.Locale
import kotlin.math.*

/** The bundled multilingual keyboard, as physical keys, for the local report editor. */
class ControllerKeyboard(context:Context,private val editor:EditText,digits:Boolean=false) : FrameLayout(context) {
  private val keyboard=SurfaceKeyboard(JSONObject(context.assets.open("surfaces/keyboards.json").bufferedReader().use {it.readText()}))
  private val language=keyboard.preferredLayout(L10n.keyboardLanguages)
  private val node=JSONObject().put("charset",if(digits)"digits" else "text").put("language","auto")
  private val languages=keyboard.languages(node,language)
  private var languageIndex=0
  private var page="letters"
  private var state=SurfaceKeyboard.State()
  private var prefix=""
  private var rows=listOf<List<Pair<SurfaceKeyboard.Key,View>>>()
  private val layoutLocale get()=Locale.forLanguageTag(languages[languageIndex])
  init {rebuild()}
  private fun rebuild() {
    removeAllViews()
    val board=keyboard.boardRows(node,languages[languageIndex],state.shift,page,language)
    rows=board.rows.map {row->row.map {key->
      val label=when(key.kind){"shift"->if(state.shift)"⇧ "+tr("ON") else "⇧";"delete"->tr("DEL");"enter"->"↵";"page"->if(page=="letters")"123" else "ABC";"space"->tr("SPACE");"language"->languages[languageIndex].uppercase();else->key.text}
      val button=ControllerKey(context,label).apply {
        // An arrow on its own is drawn as large as a letter looks; a word (SPACE, DEL) is smaller.
        textSize=if(key.kind=="char")12f else if(label=="⇧"||label=="↵")18f else 8f
        // A layout's letters in that layout's language: the English layout's i never looks dotted on
        // a Turkish phone (the pixel face's Turkish form dots it). The app's own key words keep its.
        if(key.kind=="char")textLocale=layoutLocale
        contentDescription=when(key.kind){"delete"->tr("Delete");"enter"->if(editor.maxLines==1)tr("Done") else tr("New line");"shift"->tr("Shift");"language"->tr("Change language");else->label}
        visibility=if(key.kind=="gap")INVISIBLE else VISIBLE
        setOnClickListener {press(key,board.pages)}
        if(key.alt.isNotEmpty())setOnLongClickListener {press(key.copy(text=key.alt.first(),alt=emptyList()),board.pages);true}
      }
      addView(button);key to button
    }}
    requestLayout()
  }
  private fun press(key:SurfaceKeyboard.Key,pages:List<String>) {
    if(key.kind=="enter"&&editor.maxLines==1) {editor.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);return}
    when(key.kind) {
      "language"->{languageIndex=(languageIndex+1)%languages.size;state=SurfaceKeyboard.State();prefix="";page="letters";rebuild();return}
      "page"->{page=pages[(pages.indexOf(page)+1).mod(pages.size)];rebuild();return}
      "shift"->{state.shift=!state.shift;rebuild();return}
    }
    val from=min(editor.selectionStart,editor.selectionEnd).coerceAtLeast(0)
    val to=max(editor.selectionStart,editor.selectionEnd).coerceAtLeast(0)
    val before=editor.text.substring(0,from)
    val after=editor.text.substring(to)
    if(before!=prefix || from!=to)state=SurfaceKeyboard.State(before,state.shift)
    val next=if(key.kind=="enter")SurfaceKeyboard.State(before+"\n",state.shift)
      else if(key.kind=="delete"&&from!=to)SurfaceKeyboard.State(before,state.shift)
      else keyboard.applyKey(state,key,Int.MAX_VALUE)
    val nextPrefix=keyboard.textOf(next)
    // Only what the key changed is replaced, so the marks on the rest stay (a name's or the report's
    // English letter forms); what is typed takes the app's language (ControllerLCD).
    val kept=SurfaceKeyboard.keptPrefix(before,nextPrefix)
    editor.text.replace(kept,to,nextPrefix,kept,nextPrefix.length)
    val cursor=min(nextPrefix.length,editor.length())
    editor.setSelection(cursor)
    prefix=editor.text.substring(0,cursor)
    state=if(prefix==nextPrefix)next else SurfaceKeyboard.State(prefix,next.shift)
    if(key.kind=="char")rebuild()
  }
  override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
    val d=resources.displayMetrics.density;val gap=3*d
    val units=rows.maxOf {row->row.sumOf {it.first.width.toDouble()}.toFloat()}
    val unit=(width-gap*(units-1))/units
    val kh=(height-gap*(rows.size-1))/rows.size
    rows.forEachIndexed {ri,row->
      val n=row.sumOf {it.first.width.toDouble()}.toFloat()
      var x=(width-(n*unit+(n-1)*gap))/2
      row.forEach {(key,v)->
        val kw=key.width*unit+(key.width-1)*gap
        val ww=max(1,kw.roundToInt());val hh=max(1,kh.roundToInt());val y=(ri*(kh+gap)).roundToInt()
        v.measure(MeasureSpec.makeMeasureSpec(ww,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(hh,MeasureSpec.EXACTLY))
        v.layout(x.roundToInt(),y,x.roundToInt()+ww,y+hh);x+=kw+gap
      }
    }
  }
}
