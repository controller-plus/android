package controller.plus

import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import java.text.Normalizer
import java.util.Locale

/** Keep self-names visible even when a player has selected a language they cannot read. */
internal object LanguageOptions {
  const val KEY = "controller.interface-language"
  fun nativeName(tag: String): String {
    val locale = Locale.forLanguageTag(tag)
    return locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
  }
  private val accents = Regex("\\p{M}+")
  private fun fold(word: String) = Normalizer.normalize(word.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(accents, "")
  class Entry(val tag: String?, system: String) {
    private val code = tag ?: system
    private val locale = Locale.forLanguageTag(code)
    val name = if (tag == null) tr("Auto") else nativeName(code)
    val detail = if (tag == null) nativeName(code) else locale.getDisplayName(L10n.locale).takeUnless { it.equals(name, true) } ?: code
    private val keywords = fold("$name $detail $code " + locale.getDisplayName(Locale.ENGLISH))
    fun matches(query: String) = fold(query.trim()) in keywords
  }
}

/** One tap applies a catalog in place, without an Activity restart or a lost game session. */
internal class LanguagePicker(
  host: Activity, selected: String?, choose: (String?) -> Unit
) : Dialog(host) {
  init {
    requestWindowFeature(Window.FEATURE_NO_TITLE)
    val available = context.assets.list(L10n.FOLDER).orEmpty().toSet()
    val system = L10n.preferred(context.resources.configuration, available, null)
    val options = listOf(LanguageOptions.Entry(null, system)) + LocaleMatch.TAGS
      .filter { it == "en" || L10n.file(it) in available }
      .map { LanguageOptions.Entry(it, system) }.sortedBy { it.name }
    var shown = options
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (density * value).toInt()
    val box = LinearLayout(context).apply {
      orientation = LinearLayout.VERTICAL
      layoutDirection = if (L10n.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
      setPadding(dp(14), dp(6), dp(14), dp(4))
    }
    val search = EditText(context).apply {
      hint = tr("Language")
      setSingleLine()
      imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
      minHeight = dp(48)
      importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
      setCompoundDrawablesRelativeWithIntrinsicBounds(android.R.drawable.ic_menu_search, 0, 0, 0)
    }
    val cancel = Button(context).apply { text = tr("Cancel"); isAllCaps = false; setOnClickListener { dismiss() } }
    val header = LinearLayout(context).apply {
      addView(search, LinearLayout.LayoutParams(0, -2, 1f))
      addView(cancel)
    }
    box.addView(header, -1, -2)
    val rows = object : BaseAdapter() {
      override fun getCount() = shown.size
      override fun getItem(position: Int) = shown[position]
      override fun getItemId(position: Int) = position.toLong()
      override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val entry = getItem(position)
        return (convertView as? CheckedTextView ?: CheckedTextView(context).apply {
          setPadding(dp(10), dp(9), dp(10), dp(9))
          textSize = 17f
          minHeight = dp(56)
          setCheckMarkDrawable(android.R.drawable.btn_radio)
          gravity = android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
        }).apply {
          text = entry.name + "  ·  " + entry.detail
          isChecked = entry.tag == selected
          setTypeface(Typeface.DEFAULT, if (isChecked) Typeface.BOLD else Typeface.NORMAL)
        }
      }
    }
    val list = ListView(context).apply {
      adapter = rows
      setOnItemClickListener { _, _, index, _ ->
        val choice = rows.getItem(index).tag
        dismiss()
        if (choice != selected) choose(choice)
      }
    }
    box.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
    search.addTextChangedListener(object : TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
      override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
      override fun afterTextChanged(s: Editable?) {
        shown = options.filter { it.matches(s.toString()) }
        rows.notifyDataSetChanged()
        list.setSelection(0)
      }
    })
    setContentView(box)
    setTitle(tr("Language"))
    window?.apply {
      setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
      setLayout(minOf(context.resources.displayMetrics.widthPixels, dp(540)), minOf(context.resources.displayMetrics.heightPixels, dp(680)))
    }
  }
}
