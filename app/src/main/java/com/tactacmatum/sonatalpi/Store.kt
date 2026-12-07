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
    fun avg() = n("avg")?.takeIf{it>0}
    fun fuel() = n("fuel")?.coerceIn(0.0,cap())
    fun range():Double? = fuel()?.let { f -> avg()?.let { f*100/it } }
    fun odo() = n("odo")
    fun rows(key:String) = runCatching { JSONArray(s(key,"[]")) }.getOrDefault(JSONArray())
    fun append(key:String,o:JSONObject) = synchronized(lock) {
        val a=rows(key); a.put(o); put(key,a.toString())
    }
    fun delete(key:String,index:Int) = synchronized(lock) { val a=rows(key); if(index in 0 until a.length()){a.remove(index);put(key,a.toString())} }
    fun serviceRows():List<JSONObject> {
        val a=rows("service"); val out=mutableListOf<JSONObject>(); for(i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }; return out
    }
    fun nextServices():List<JSONObject> = serviceRows().groupBy{it.optString("name").trim().lowercase(Locale.ROOT)}.values.map{it.last()}
    fun kmLeft(o:JSONObject):Double? = odo()?.let { now -> val interval=o.optDouble("interval",0.0); if(interval>0 && o.has("odo")) o.optDouble("odo")+interval-now else null }
    fun daysLeft(o:JSONObject):Long? = runCatching { val months=o.optLong("months",0); if(months<=0) null else java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(),LocalDate.parse(o.getString("date")).plusMonths(months)) }.getOrNull()
    fun dueKm() = nextServices().mapNotNull{kmLeft(it)}.minOrNull()
    fun dueText(o:JSONObject):String = listOfNotNull(kmLeft(o)?.let { if(it<0) "прострочено ${fmt(-it,0)} км" else "${fmt(it,0)} км" },daysLeft(o)?.let{if(it<0) "прострочено ${-it} дн." else "$it дн."}).joinToString(" · ").ifEmpty{"Без інтервалу"}
    fun fill(l:Double,price:Double,full:Boolean) = synchronized(lock) {
        val a=rows("fills")
        val od=odo()
        val o=JSONObject().put("date",LocalDate.now().toString()).put("litres",l).put("price",price).put("full",full)
        if(od!=null)o.put("odo",od)
        if(full && od!=null) {
            var sum=l
            for(i in a.length()-1 downTo 0) {
                val old=a.optJSONObject(i)?:continue
                if(old.optBoolean("full")) {
                    if(old.has("odo")) { val distance=od-old.optDouble("odo"); if(distance>0 && sum>0) number("avg",sum*100/distance) }
                    break
                }
                sum+=old.optDouble("litres",0.0)
            }
        }
        append("fills",o)
        if(full) number("fuel",cap()) else fuel()?.let { number("fuel",it+l.coerceAtMost(cap()-it)) }
    }
    fun sample(distance:Double,litres:Double?,level:Double?) = synchronized(lock) {
        val e=p.edit()
        fun putN(k:String,v:Double) { e.putString(k,v.toString()) }
        if(distance>0) { odo()?.let{putN("odo",it+distance)}; putN("tripKm",(n("tripKm")?:0.0)+distance) }
        val used=litres ?: avg()?.let{it*distance/100}
        if(used!=null && used>=0) { fuel()?.let{putN("fuel",max(0.0,it-used))}; putN("tripFuel",(n("tripFuel")?:0.0)+used) }
        if(level!=null && b("trustLevel")) putN("fuel",cap()*level.coerceIn(0.0,100.0)/100)
        e.apply()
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
        }
        fun intent(c:Context) = PendingIntent.getActivity(c,0,android.content.Intent(c,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
