package com.tactacmatum.sonatalpi

object LpgEstimate {
    // Four-stroke speed-density approximation, 2.0 L. VE starting points
    // from the supplied Car Scanner settings; not a factory ECU map.
    private val ve=doubleArrayOf(.70,.75,.80,.85,.85,.85,.80,.75)
    fun litresPerHour(rpm:Double?,mapKpa:Double?,iatC:Double?,factor:Double=1.0):Double?{
        if(rpm==null||!rpm.isFinite()||rpm !in 0.0..8500.0)return null
        if(rpm==0.0)return 0.0
        if(mapKpa==null||iatC==null||!mapKpa.isFinite()||!iatC.isFinite()||mapKpa !in 5.0..125.0||iatC !in -40.0..120.0||factor !in .3..3.0)return null
        val x=(rpm/1000.0-1).coerceIn(0.0,7.0)
        val i=x.toInt();val efficiency=ve[i]+(ve[(i+1).coerceAtMost(7)]-ve[i])*(x-i)
        val airKgHour=mapKpa*1000*.002*rpm/120*efficiency/(287.05*(iatC+273.15))*3600
        // Approximate LPG composition: stoichiometric AFR 15.6 and liquid density .54 kg/L.
        // No unverified deceleration fuel-cut inference; calibration against actual fills is required.
        return (airKgHour/15.6/.54*factor).takeIf{it.isFinite()&&it in 0.0..100.0}
    }
}
