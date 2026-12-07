package com.tactacmatum.sonatalpi

import android.content.Context
import android.app.*
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import kotlin.math.max

class Store(val c: Context) {
    val p = c.getSharedPreferences("sonata", Context.MODE_PRIVATE)
    fun n(k:String):Double? = p.getString(k,null)?.toDoubleOrNull()?.takeIf { it.isFinite() }
    fun s(k:String, d:String="") = p.getString(k,d) ?: d
    fun b(k:String) = p.getBoolean(k,false)
    fun put(k:String,v:String) { p.edit().putString(k,v).apply() }
    fun number(k:String,v:Double?) { if(v==null) p.edit().remove(k).apply() else put(k,v.toString()) }
    fun flag(k:String,v:Boolean) { p.edit().putBoolean(k,v).apply() }
    fun cap() = n("capacity")?.takeIf{it>0 && it<=85} ?: 68.0
    fun lpgFactor()=n("lpgFactor")?.takeIf{it in .3..3.0}?:1.0
    fun avg() = n("avg")?.takeIf{it>0}?:n("estimatedAvg")?.takeIf{it>0}
    fun averageSource()=if(n("avg")!=null){if(s("avgSource")=="journal")"За заправками" else "Задана середня"}else if(n("estimatedAvg")!=null)"Оцінка OBD2" else "Немає даних"
    fun tripAverage():Double? {val km=n("tripRateKm")?:0.0;val fuel=n("tripRateFuel")?:0.0;return if(km>=1&&fuel>0)fuel*100/km else null}
    fun measuredAverage() = FuelHistory.average(rows("fills"))
    fun refreshAverage(){val v=measuredAverage();if(v!=null){number("avg",v);put("avgSource","journal")}else if(s("avgSource")=="journal"){number("avg",null);put("avgSource","")}}
    fun fuel() = n("fuel")?.coerceIn(0.0,cap())
    fun range():Double? = fuel()?.let { f -> avg()?.let { f*100/it } }
    fun odo() = n("odo")
    fun rows(key:String) = runCatching { JSONArray(s(key,"[]")) }.getOrDefault(JSONArray())
    fun append(key:String,o:JSONObject) = synchronized(lock) {
        val a=rows(key); a.put(o); put(key,a.toString())
    }
    fun delete(key:String,index:Int) = synchronized(lock) { val a=rows(key); if(index in 0 until a.length()){a.remove(index);put(key,a.toString());if(key=="fills")refreshAverage()} }
    fun serviceRows():List<JSONObject> {
        val a=rows("service"); val out=mutableListOf<JSONObject>(); for(i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }; return out
    }
    fun mergeService(incoming:List<JSONObject>):Int = synchronized(lock){
        val existing=serviceRows().toMutableList()
        fun key(o:JSONObject)=listOf(o.optString("name").trim(),o.optString("date"),o.optDouble("odo").toString(),o.optDouble("interval",0.0).toString(),o.optLong("months",0).toString(),o.optDouble("price").toString(),o.optString("note"),o.optDouble("partsCost").toString(),o.optDouble("laborCost").toString())
        val seen=existing.map{key(it)}.toMutableSet()
        var added=0
        for(o in incoming)if(seen.add(key(o))){existing.add(o);added++}
        val a=JSONArray();existing.sortedWith(compareBy<JSONObject>{it.optString("date")}.thenBy{it.optDouble("odo",0.0)}).forEach{a.put(it)}
        put("service",a.toString());added
    }
    fun nextServices():List<JSONObject> = ServicePlan.scheduled(serviceRows())
    fun kmLeft(o:JSONObject):Double? = odo()?.let { now -> val interval=o.optDouble("interval",0.0); if(interval>0 && o.has("odo") && now>=o.optDouble("odo")) o.optDouble("odo")+interval-now else null }
    fun daysLeft(o:JSONObject):Long? = runCatching { val months=o.optLong("months",0); if(months<=0) null else java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(),LocalDate.parse(o.getString("date")).plusMonths(months)) }.getOrNull()
    fun dueKm() = nextServices().mapNotNull{kmLeft(it)}.minOrNull()
    fun dueText(o:JSONObject):String = listOfNotNull(kmLeft(o)?.let { if(it<0) "прострочено ${fmt(-it,0)} км" else "${fmt(it,0)} км" },daysLeft(o)?.let{if(it<0) "прострочено ${-it} дн." else "$it дн."}).joinToString(" · ").ifEmpty{"Без інтервалу"}
    fun fill(l:Double,price:Double,full:Boolean,station:String="",note:String="",recordedOdo:Double?=odo()) = synchronized(lock) {
        val a=rows("fills")
        val od=recordedOdo?.takeIf{it.isFinite()&&it>=0}
        val o=JSONObject().put("date",LocalDate.now().toString()).put("litres",l).put("price",price).put("full",full).put("station",station).put("note",note)
        if(od!=null)o.put("odo",od)
        append("fills",o)
        refreshAverage()
        if(od!=null)number("odo",od)
        if(full) number("fuel",cap()) else fuel()?.let { number("fuel",it+l.coerceAtMost(cap()-it)) }
    }
    fun sample(distance:Double,litres:Double?,level:Double?) = synchronized(lock) {
        val e=p.edit()
        fun putN(k:String,v:Double) { e.putString(k,v.toString()) }
        if(distance>0) { odo()?.let{putN("odo",it+distance)}; putN("tripKm",(n("tripKm")?:0.0)+distance) }
        val used=litres ?: avg()?.let{it*distance/100}
        if(used!=null && used>=0) { fuel()?.let{putN("fuel",max(0.0,it-used))}; putN("tripFuel",(n("tripFuel")?:0.0)+used) }
        if(litres!=null&&litres>=0){
            val km=(n("tripRateKm")?:0.0)+distance;val usedTotal=(n("tripRateFuel")?:0.0)+litres
            putN("tripRateKm",km);putN("tripRateFuel",usedTotal)
            if(km>=1&&usedTotal>0)putN("estimatedAvg",usedTotal*100/km)
        }
        if(level!=null && b("trustLevel")) putN("fuel",cap()*level.coerceIn(0.0,100.0)/100)
        e.apply()
    }
    fun dtcKey(mode:String)=when(mode){"03"->"dtc";"07"->"dtc_pending";else->"dtc_permanent"}
    fun dtcValid(mode:String)=b(if(mode=="03")"dtcValid" else dtcKey(mode)+"Valid")
    fun currentCodes(mode:String):Set<String> = if(!dtcValid(mode))emptySet() else s(dtcKey(mode)).split(", ").filter{it.matches(Regex("[PCBU][0-3][0-9A-F]{3}"))}.toSet()
    fun allCodes()=Dtc.modes.flatMap{currentCodes(it)}.toSet()
    fun recordDtc(mode:String,scan:Dtc.Scan):Set<String> = synchronized(lock){
        val key=dtcKey(mode);val validKey=if(mode=="03")"dtcValid" else key+"Valid"
        if(!scan.valid){flag(validKey,false);return@synchronized emptySet()}
        val a=rows("dtc_history");val now=System.currentTimeMillis()
        val new=linkedSetOf<String>();val seen=mutableSetOf<String>()
        for(i in 0 until a.length()){
            val o=a.optJSONObject(i)?:continue
            if(o.optString("mode")!=mode||!o.optBoolean("present"))continue
            val code=o.optString("code")
            if(code in scan.codes){o.put("last",now);seen.add(code)}
            else{o.put("present",false);o.put("ended",now)}
        }
        for(code in scan.codes-seen){
            val o=JSONObject().put("mode",mode).put("code",code).put("first",now).put("last",now).put("present",true)
            odo()?.let{o.put("odo",it)}
            a.put(o);new.add(code)
        }
        // Keep all currently present entries plus the latest historical episodes (max 2000 inactive).
        var inactive=0
        for(i in a.length()-1 downTo 0){
            if(a.optJSONObject(i)?.optBoolean("present")!=true){inactive++;if(inactive>2000)a.remove(i)}
        }
        p.edit().putString("dtc_history",a.toString()).putString(key,scan.codes.joinToString(", ")).putBoolean(validKey,true).putString(key+"Time",now.toString()).apply()
        new
    }
    fun invalidateDtc(){Dtc.modes.forEach{flag(if(it=="03")"dtcValid" else dtcKey(it)+"Valid",false)}}
    fun clearEvent(message:String){
        put("dtc_clear_result",message)
        append("dtc_events",JSONObject().put("time",System.currentTimeMillis()).put("message",message))
    }
    fun connected() = b("connected") && System.currentTimeMillis()-(n("last")?:0.0)<20000
    fun status():String = if(connected()) "OBD2 • підключено" else if(s("state").isNotEmpty() && b("running")) s("state") else "OBD2 • відключено"
    companion object {
        val lock=Any()
        fun fmt(v:Double?,digits:Int=1):String = if(v==null || !v.isFinite()) "—" else String.format(Locale.forLanguageTag("uk-UA"),"%.${digits}f",v)
        fun channel(c:Context) {
            val m=c.getSystemService(NotificationManager::class.java)
            m.createNotificationChannel(NotificationChannel("obd","OBD2",NotificationManager.IMPORTANCE_LOW))
            m.createNotificationChannel(NotificationChannel("maintenance","Нагадування ТО",NotificationManager.IMPORTANCE_DEFAULT))
            m.createNotificationChannel(NotificationChannel("dtc","Помилки OBD2",NotificationManager.IMPORTANCE_DEFAULT))
        }
        fun intent(c:Context) = PendingIntent.getActivity(c,0,android.content.Intent(c,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
