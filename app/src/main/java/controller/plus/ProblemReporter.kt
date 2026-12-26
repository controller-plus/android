package controller.plus

import android.app.Activity
import android.content.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import android.widget.EditText
import androidx.core.content.FileProvider
import java.io.File

/** An email to hello@controller.plus, only ever started by a tap: the phone's mail app with the
 *  address and a subject, nothing else (no text, report or picture). When no app takes it,
 *  [unavailable] shows the address with Copy email. Separate from Report a problem, which prepares
 *  details. */
object SupportEmail {
  /** Says where the email comes from. Without it one short sentence arrives as an email about nothing. */
  val subject get() = "Controller+ Android question · " + AppVersion.name
  val uri get() = "mailto:" + ProblemReport.EMAIL + "?subject=" + java.net.URLEncoder.encode(subject, "UTF-8").replace("+", "%20")
  /** [launch] opens [uri] and says whether an app took it; tests pass their own. */
  fun start(launch: (String) -> Boolean, unavailable: () -> Unit) { if (!launch(uri)) unavailable() }
  fun open(activity: Activity): Boolean = try {
    activity.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse(uri)).putExtra(Intent.EXTRA_EMAIL, arrayOf(ProblemReport.EMAIL)).putExtra(Intent.EXTRA_SUBJECT, subject)); true
  } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
}

/** Reviewable draft, with app-only screenshot opt-in. Nothing is sent by Controller+. */
class ProblemReporter(private val activity: Activity) {
  /** [parts] is the report ([ProblemReport.parts]). */
  fun show(subject:String,parts:List<L10n.Part>,screenshot:Bitmap?):ControllerPanel {
    val mailQuery=Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:${ProblemReport.EMAIL}"))
    val mailApps=activity.packageManager.queryIntentActivities(mailQuery,0).distinctBy { it.activityInfo.packageName }
    val panel=ControllerPanel(activity,tr("Report a problem"),parts.joinToString("") {it.text},editable=true)
    // The questions in the app's language, the details English for support (English letter forms,
    // a computer's name in them by the name rule). What the player types takes the app's language.
    panel.lcd.show(parts)
    var attach=false
    var editing=false
    fun note(title:String=tr("Review your report")) {
      // Somebody who has never played is most often here for want of a code: where it is comes first.
      panel.note(title,(if(Newcomer.here)Newcomer.scan()+"\n\n" else "")+tr("To: {0}",ProblemReport.EMAIL)+"\n"+tr("Add what happened with Edit.")+"\n"+
        (if(screenshot==null)tr("Controller picture unavailable.") else if(attach)tr("Controller picture on. LCD text hidden.") else tr("Controller picture off. LCD text hidden."))+
        "\n"+(if(mailApps.isEmpty())tr("No mail app. Use Copy report.") else tr("Email opens a draft to review.")))
    }
    fun email() {
      try {
        val text=panel.lcd.text
        val uri=if(attach && screenshot!=null) {
          val directory=File(activity.cacheDir,"reports").apply {mkdirs()}
          directory.listFiles()?.forEach {it.delete()}
          val file=File(directory,"controller.png")
          file.outputStream().use {screenshot.compress(Bitmap.CompressFormat.PNG,100,it)}
          FileProvider.getUriForFile(activity,"${activity.packageName}.reports",file)
        } else null
        val targets=mailApps.map {info ->
          (if(uri==null)Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:${ProblemReport.EMAIL}?subject=${Uri.encode(subject)}&body=${Uri.encode(text)}"))
           else Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM,uri)
             .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply {clipData=ClipData.newUri(activity.contentResolver,"Controller screenshot",uri)})
            .setPackage(info.activityInfo.packageName).putExtra(Intent.EXTRA_EMAIL,arrayOf(ProblemReport.EMAIL))
            .putExtra(Intent.EXTRA_SUBJECT,subject).putExtra(Intent.EXTRA_TEXT,text)
        }
        activity.startActivity(Intent.createChooser(targets.first(),tr("Email report")).apply {putExtra(Intent.EXTRA_INITIAL_INTENTS,targets.drop(1).toTypedArray())})
        panel.close()
      } catch(_:Exception) {panel.note(tr("Mail could not open"),tr("Use Copy report, then paste it into an email to {0}.",ProblemReport.EMAIL))}
    }
    fun keys() {
      val written=ProblemReport.written(panel.lcd.text)
      fun edit() {
        editing=!editing;panel.edit()
        // Nothing written yet: the cursor waits on the line under the first question.
        if(editing && !written)(panel.lcd.words as? EditText)?.let {it.setSelection((it.text.indexOf('\n')+1).coerceIn(0,it.length()))}
        panel.note.visibility=if(editing)View.GONE else View.VISIBLE
        keys()
      }
      // The green key is the next step: write, then send. A report nobody wrote in tells nothing and
      // the mail app sends it with one tap, so Email report opens it for writing until something is
      // written.
      panel.actions(*buildList {
        add(if(editing || written)ControllerPanel.Action(if(editing)tr("Done editing") else tr("Edit report")){edit()}
          else ControllerPanel.Action(tr("Edit report"),ControllerPanel.Action.GO){edit()})
        if(!editing) {
          add(ControllerPanel.Action(if(attach)tr("Picture: On") else tr("Picture: Off"),enabled=screenshot!=null){attach=!attach;note();keys()})
        add(ControllerPanel.Action(tr("Copy report")) {
          (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Controller+ problem report",panel.lcd.text))
          panel.note(tr("Report copied"),tr("Paste it into an email to {0}.",ProblemReport.EMAIL))
        })
        if(mailApps.isNotEmpty())add(if(written)ControllerPanel.Action(tr("Email report"),ControllerPanel.Action.GO){email()}
          else ControllerPanel.Action(tr("Email report")){edit()})
        }
        add(ControllerPanel.Action(tr("Cancel")){panel.close()})
      }.toTypedArray())
    }
    note();keys()
    panel.dialog.setOnDismissListener {screenshot?.recycle()}
    return panel.show()
  }
  companion object {
    /** Capture the controls only. Hide every LCD: games can put names, private text or links there. */
    fun screenshot(controller:View?,lcd:View):Bitmap? {
      if(controller==null || !controller.isShown || controller.width<=0 || controller.height<=0)return null
      val visibility=lcd.visibility
      val second=(controller as? RemoteSurface)?.motionGlass
      val secondVisibility=second?.visibility
      return try {
        lcd.visibility=View.INVISIBLE
        second?.visibility=View.INVISIBLE
        Bitmap.createBitmap(controller.width,controller.height,Bitmap.Config.ARGB_8888).also { controller.draw(Canvas(it)) }
      } catch (_: RuntimeException) { null } finally {lcd.visibility=visibility;if(secondVisibility!=null)second?.visibility=secondVisibility}
    }
  }
}
