package com.tactacmatum.sonatalpi

import org.json.JSONArray

object FuelHistory {
    // Full-to-full: exclude litres at the first full fill, include intermediate fills and next full.
    // Sum valid cycles by distance, never average their averages.
    fun average(rows:JSONArray):Double?{
        var anchor:Double?=null
        var lastOdo:Double?=null
        var used=0.0
        var totalLitres=0.0
        var totalKm=0.0
        for(i in 0 until rows.length()){
            val o=rows.optJSONObject(i)
            val od=o?.optDouble("odo")?.takeIf{it.isFinite()&&it>=0}
            val l=o?.optDouble("litres")?.takeIf{it.isFinite()&&it>0&&it<=85}
            if(od==null||l==null||(lastOdo!=null&&od<lastOdo)){
                anchor=null;lastOdo=null;used=0.0
                if(od==null||l==null)continue
            }
            lastOdo=od
            if(anchor!=null)used+=l
            if(o?.optBoolean("full")==true){
                val previous=anchor
                if(previous!=null&&od>previous&&used>0){totalKm+=od-previous;totalLitres+=used}
                anchor=od;used=0.0
            }
        }
        return if(totalKm>0)(100*totalLitres/totalKm).takeIf{it.isFinite()&&it>0}else null
    }
}
