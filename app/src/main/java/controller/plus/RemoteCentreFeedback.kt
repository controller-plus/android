package controller.plus

/** Display and hold feedback only. RemoteCentre remains the source of the centre decision. */
internal class RemoteCentreFeedback {
  enum class Cue(val text:String) {
    CENTRED("CENTERED"), LEFT("← TURN, OR TAP CENTER"), RIGHT("TURN, OR TAP CENTER →"), UPRIGHT("HOLD UPRIGHT TO CENTER");
    /** [text] in the player's language. The arrows stay outside the words, pointing the way to turn. */
    val shown get() = when (this) {
      CENTRED -> tr("CENTERED"); LEFT -> "← " + tr("TURN, OR TAP CENTER"); RIGHT -> tr("TURN, OR TAP CENTER") + " →"; UPRIGHT -> tr("HOLD UPRIGHT TO CENTER")
    }
  }
  var cue=Cue.UPRIGHT; private set
  private var since:Double?=null
  private var last:Double?=null
  private var ticked=false

  companion object {
    /** The line under the 3D phone. A game that has the phone pointed at the screen like a TV
     *  remote (the Remote view's hold: "point") gets nothing about the upright pose. */
    fun footer(cue:Cue,demonstration:Boolean,pointing:Boolean)=if(demonstration)tr("PREVIEW / SENSORS OFF") else if(pointing)"" else cue.shown
  }

  /** `pointing`: the upright pose is not asked for, so holding it does not tick either. */
  fun update(centre:RemoteCentreResult,t:Double?,demonstration:Boolean=false,haptics:Boolean=true,pointing:Boolean=false):Boolean {
    val upright=centre.tiltOff <= if(cue==Cue.UPRIGHT)RemoteCentre.ENTER else RemoteCentre.LEAVE
    cue=when {t==null || demonstration->Cue.UPRIGHT;centre.centred->Cue.CENTRED;!upright->Cue.UPRIGHT;centre.headingOff>0->Cue.LEFT;else->Cue.RIGHT}
    if(t==null || !t.isFinite() || demonstration || pointing || !centre.centred) {since=null;last=null;ticked=false;return false}
    if(last?.let {t<it || t-it>250}==true) {since=null;ticked=false}
    last=t
    if(since==null)since=t
    if(!ticked && t-since!!>=150) {ticked=true;return haptics}
    return false
  }
}
