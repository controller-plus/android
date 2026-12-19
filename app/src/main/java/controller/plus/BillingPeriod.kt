package controller.plus

/** Google Play billing periods are ISO 8601 durations, independent of currency or locale. */
object BillingPeriod {
  fun unit(period:String,short:Boolean=false):String = when(period) {
    "P1M" -> if(short)"mo" else "month"
    "P1Y" -> if(short)"yr" else "year"
    "P1W", "P7D" -> if(short)"wk" else "week"
    "P1D" -> "day"
    else -> phrase(period)?.removePrefix("every ")?.removePrefix("a ") ?: "billing period"
  }
  fun phrase(period:String):String? {
    val match=Regex("P(?:(\\d+)Y)?(?:(\\d+)M)?(?:(\\d+)W)?(?:(\\d+)D)?").matchEntire(period)?:return null
    val parts=listOf("year","month","week","day").mapIndexedNotNull {i,unit->
      val count=match.groupValues[i+1].toIntOrNull()?.takeIf {it>0}?:return@mapIndexedNotNull null
      if(unit=="day"&&count==7)1 to "week" else count to unit
    }
    if(parts.isEmpty())return null
    if(parts.size==1&&parts[0].first==1)return "a ${parts[0].second}"
    return "every "+parts.joinToString(" "){(count,unit)->"$count $unit"+if(count==1)"" else "s"}
  }
  fun price(formattedPrice:String,period:String?)=if(period.isNullOrEmpty())formattedPrice else
    "$formattedPrice ${phrase(period)?:"per billing period"}"
}
