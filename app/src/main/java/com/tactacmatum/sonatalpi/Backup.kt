package com.tactacmatum.sonatalpi

import org.json.JSONObject
import org.json.JSONArray

object Backup {
    private val journals=setOf("service","fills","trips","dtc_history","dtc_events")
    private val numbers=setOf("odo","capacity","avg","fuel","estimatedAvg","lpgFactor")
    private val strings=setOf("transport","mac","host","port","avgSource","drive_destination")
    private val flags=setOf("trustRate","trustLevel")
    fun export(st:Store):JSONObject = synchronized(Store.lock){
        val data=JSONObject()
        for(k in journals)data.put(k,st.rows(k))
        for(k in numbers)st.n(k)?.let{data.put(k,it.toString())}
        for(k in strings)if(st.p.contains(k))data.put(k,st.s(k))
        for(k in flags)if(st.p.contains(k))data.put(k,st.b(k))
        JSONObject().put("format","sonata-backup").put("version",2).put("data",data)
    }
    fun decode(raw:String):JSONObject{
        val root=JSONObject(raw)
        if(root.optString("format")=="sonata-backup")require(root.optInt("version") in 1..2)
        val src=root.optJSONObject("data")?:root
        val result=JSONObject()
        for(k in journals){
            if(!src.has(k))continue
            val a=when(val v=src.get(k)){is JSONArray->v;is String->JSONArray(v);else->throw IllegalArgumentException("Некоректний журнал "+k)}
            for(i in 0 until a.length()){
                val o=a.getJSONObject(i)
                if(k=="fills"){
                    val l=o.optDouble("litres");require(l.isFinite()&&l>0&&l<=85)
                    if(o.has("odo"))require(o.optDouble("odo").let{it.isFinite()&&it>=0})
                }
                if(k=="service"){require(o.optString("name").isNotBlank());java.time.LocalDate.parse(o.getString("date"))}
            }
            result.put(k,a)
        }
        for(k in numbers)if(src.has(k)){
            val n=src.get(k).toString().toDoubleOrNull()?:throw IllegalArgumentException("Некоректне число "+k)
            require(n.isFinite()&&n>=0&&(k!="capacity"||n in 1.0..85.0)&&(k!="avg"||n>0)&&(k!="fuel"||n<=85)&&(k!="lpgFactor"||n in .3..3.0))
            result.put(k,n.toString())
        }
        for(k in strings)if(src.has(k)){
            val v=src.getString(k);require(v.length<=2048)
            if(k=="transport")require(v in listOf("bt","wifi"))
            if(k=="port")require(v.toIntOrNull()?.let{it in 1..65535}==true)
            result.put(k,v)
        }
        for(k in flags)if(src.has(k))result.put(k,src.getBoolean(k))
        require(result.length()>0){"Файл не містить даних Sonata LPI"}
        return result
    }
    private fun canonical(o:JSONObject):String=o.keys().asSequence().sorted().joinToString("|"){k->JSONObject.quote(k)+":"+JSONObject.quote(o.opt(k).toString())}
    fun restore(st:Store,data:JSONObject,replace:Boolean)=synchronized(Store.lock){
        val e=st.p.edit()
        for(k in journals){
            if(!data.has(k))continue
            val incoming=data.getJSONArray(k);val items=mutableListOf<JSONObject>();val seen=mutableSetOf<String>()
            val old=if(replace)JSONArray() else st.rows(k)
            for(a in listOf(old,incoming))for(i in 0 until a.length()){
                val o=a.getJSONObject(i);if(seen.add(canonical(o)))items.add(o)
            }
            val sorted=if(k=="service"||k=="fills")items.sortedWith(compareBy<JSONObject>{it.optString("date")}.thenBy{it.optDouble("odo",0.0)}) else items
            val out=JSONArray();sorted.forEach{out.put(it)};e.putString(k,out.toString())
        }
        for(k in numbers+strings)if(data.has(k)&&(replace||!st.p.contains(k)))e.putString(k,data.getString(k))
        for(k in flags)if(data.has(k)&&(replace||!st.p.contains(k)))e.putBoolean(k,data.getBoolean(k))
        e.apply();st.refreshAverage()
    }
}
