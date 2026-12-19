package controller.plus

/** Fixed hardware slots for the supported older desktop view, in dp. */
class DesktopLayout(width:Float,height:Float,safeLeft:Float=12f,top:Float=12f,safeRight:Float=width-12f,bottom:Float=height-12f,val textInput:Boolean=true) {
  val shell=DesignRect(safeLeft,top,safeRight,bottom)
  private val inset=if(shell.width()<360)12f else 20f
  private val left=shell.left+inset
  private val right=shell.right-inset
  private val start=shell.top+inset
  private val end=shell.bottom-inset
  val wide=right-left>(end-start)*1.15f
  private val split=(left+right)/2
  private val railRight=if(wide)split-8 else right
  private val controlLeft=if(wide)split+8 else left
  val lcd=DesignRect(left,start,railRight-90,start+96)
  val menu=DesignRect(railRight-78,start,railRight,start+44)
  val disconnect=DesignRect(railRight-78,start+52,railRight,start+96)
  private val actionsTop=end-104
  private val entryTop=if(wide)start else actionsTop-112
  val entry=DesignRect(controlLeft,entryTop,right-90,entryTop+96)
  val keyboardKey=DesignRect(right-78,entryTop,right,entryTop+44)
  val send=DesignRect(right-78,entryTop+52,right,entryTop+96)
  val trackpad=DesignRect(left,lcd.bottom+12,railRight,if(wide)end else if(textInput)entryTop-12 else actionsTop-12)
  val actions=(0..3).map {i->val gap=8f;val w=(right-controlLeft-gap)/2;val x=controlLeft+(i%2)*(w+gap);val y=actionsTop+(i/2)*56;DesignRect(x,y,x+w,y+48)}
}
