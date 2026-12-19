package controller.plus
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject

class DrawingBoard(context:Context):View(context){var strokes=JSONArray();set(v){field=v;invalidate()};var editable=false;var ink="#292d37";var onStroke:(JSONArray,String)->Unit={_,_->};private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND};private var pending=JSONArray();private var local=Path();private var last:JSONArray?=null
 init{setBackgroundColor(Color.rgb(244,234,213));contentDescription=tr("Drawing board")}
 override fun onDraw(canvas:Canvas){for(i in 0 until strokes.length()){val s=strokes.optJSONObject(i)?:continue;val points=s.optJSONArray("points")?:continue;val path=Path();for(j in 0 until points.length()){val p=points.getJSONArray(j);val x=(p.getDouble(0)*width).toFloat();val y=(p.getDouble(1)*height).toFloat();if(j==0)path.moveTo(x,y)else path.lineTo(x,y)};paint.color=try{Color.parseColor(s.optString("color"))}catch(_:Exception){Color.BLACK};paint.strokeWidth=(s.optDouble("width",4.0)*width/700).toFloat();canvas.drawPath(path,paint)};paint.color=Color.parseColor(ink);paint.strokeWidth=4f*width/700;canvas.drawPath(local,paint)}
 private fun flush(){if(pending.length()>0){onStroke(pending,ink);pending=JSONArray()}}
 override fun onTouchEvent(e:MotionEvent):Boolean{if(!editable)return true;val p=JSONArray(listOf((e.x/width).coerceIn(0f,1f).toDouble(),(e.y/height).coerceIn(0f,1f).toDouble()));when(e.actionMasked){MotionEvent.ACTION_DOWN->{pending=JSONArray().put(p);last=p;local=Path();local.moveTo(e.x,e.y)};MotionEvent.ACTION_MOVE->{if(pending.length()==0)last?.let{pending.put(it)};pending.put(p);last=p;local.lineTo(e.x,e.y);if(pending.length()>=10)flush()};MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{flush();local=Path();last=null}};invalidate();return true}
}
