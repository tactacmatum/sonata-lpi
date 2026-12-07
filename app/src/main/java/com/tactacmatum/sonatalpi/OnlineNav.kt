package com.tactacmatum.sonatalpi

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.*

object OnlineNav {
    data class Place(val title:String,val point:GeoPoint)
    data class Step(val instruction:String,val points:List<GeoPoint>,val metres:Double,val seconds:Double)
    data class Route(val steps:List<Step>,val points:List<GeoPoint>,val metres:Double,val seconds:Double)
    data class Progress(val metres:Double,val seconds:Double,val instruction:String,val offRoute:Boolean)
    private fun get(url:String):String{
        val conn=URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout=12000;conn.readTimeout=18000
        conn.setRequestProperty("User-Agent","SonataLPI/1.0 (https://github.com/tactacmatum/sonata-lpi)")
        conn.setRequestProperty("Accept","application/json")
        try{
            require(conn.responseCode==200){"HTTP "+conn.responseCode}
            return conn.inputStream.bufferedReader().use{it.readText()}
        }finally{conn.disconnect()}
    }
    fun search(query:String):List<Place>{
        val a=JSONObject(get("https://photon.komoot.io/api/?limit=8&q="+Uri.encode(query))).getJSONArray("features")
        return (0 until a.length()).mapNotNull{i->
            val o=a.getJSONObject(i);val c=o.getJSONObject("geometry").getJSONArray("coordinates");val p=o.getJSONObject("properties")
            val title=listOf("name","street","housenumber","city","state","country").map{p.optString(it)}.filter{it.isNotBlank()}.distinct().joinToString(", ")
            if(title.isBlank())null else Place(title,GeoPoint(c.getDouble(1),c.getDouble(0)))
        }
    }
    private fun points(a:JSONArray)= (0 until a.length()).map{i->val c=a.getJSONArray(i);GeoPoint(c.getDouble(1),c.getDouble(0))}
    private fun instruction(o:JSONObject):String{
        val m=o.getJSONObject("maneuver");val type=m.optString("type");val mod=m.optString("modifier")
        val turn=when(mod){"left","sharp left"->"Ліворуч";"right","sharp right"->"Праворуч";"slight left"->"Трохи ліворуч";"slight right"->"Трохи праворуч";"uturn"->"Розворот";else->"Прямо"}
        val base=when(type){"depart"->"Почати рух";"arrive"->"Прибуття";"roundabout","rotary"->"Кільце · виїзд "+m.optInt("exit",0).takeIf{it>0}.let{it?:"—"};"merge"->"Злиття · "+turn;else->turn}
        return listOf(base,o.optString("name")).filter{it.isNotBlank()}.joinToString(" · ")
    }
    fun route(from:GeoPoint,to:GeoPoint):Route{
        val coords="${from.longitude},${from.latitude};${to.longitude},${to.latitude}"
        val o=JSONObject(get("https://routing.openstreetmap.de/routed-car/route/v1/driving/"+coords+"?overview=full&geometries=geojson&steps=true"))
        require(o.optString("code")=="Ok"){"Маршрут не знайдено"}
        val r=o.getJSONArray("routes").getJSONObject(0);val legs=r.getJSONArray("legs");val steps=mutableListOf<Step>()
        for(i in 0 until legs.length()){
            val a=legs.getJSONObject(i).getJSONArray("steps")
            for(j in 0 until a.length()){val st=a.getJSONObject(j);steps.add(Step(instruction(st),points(st.getJSONObject("geometry").getJSONArray("coordinates")),st.getDouble("distance"),st.getDouble("duration")))}
        }
        return Route(steps,points(r.getJSONObject("geometry").getJSONArray("coordinates")),r.getDouble("distance"),r.getDouble("duration"))
    }
    private fun distance(p:GeoPoint,a:GeoPoint,b:GeoPoint):Pair<Double,Double>{
        val k=cos(Math.toRadians(p.latitude))*111320.0
        val ax=(a.longitude-p.longitude)*k;val ay=(a.latitude-p.latitude)*111320.0
        val bx=(b.longitude-p.longitude)*k;val by=(b.latitude-p.latitude)*111320.0
        val dx=bx-ax;val dy=by-ay;val len=dx*dx+dy*dy
        val f=if(len>0)(-(ax*dx+ay*dy)/len).coerceIn(0.0,1.0)else 0.0
        return hypot(ax+dx*f,ay+dy*f) to f
    }
    fun progress(route:Route,p:GeoPoint):Progress{
        var best=Double.MAX_VALUE;var index=0;var fraction=0.0
        for((i,step) in route.steps.withIndex()){
            val seg=step.points.zipWithNext();val lengths=seg.map{it.first.distanceToAsDouble(it.second)};val total=lengths.sum();var prefix=0.0
            for(j in seg.indices){
                val (d,f)=distance(p,seg[j].first,seg[j].second)
                if(d<best){best=d;index=i;fraction=if(total>0)(prefix+lengths[j]*f)/total else 0.0}
                prefix+=lengths[j]
            }
        }
        if(best>100||route.steps.isEmpty())return Progress(route.metres,route.seconds,"Поза маршрутом · перебудуйте",true)
        val s=route.steps[index];val tail=route.steps.drop(index+1)
        val m=s.metres*(1-fraction)+tail.sumOf{it.metres};val t=s.seconds*(1-fraction)+tail.sumOf{it.seconds}
        val next=tail.firstOrNull()?.instruction?:s.instruction
        return Progress(m,t,if(m<30)"Прибуття" else next,false)
    }
    // Only explicit user lookup; conflicting or distant candidates yield unknown.
    fun speedLimit(p:GeoPoint):Int?{
        val payload=JSONObject().put("verbose",true).put("costing","auto").put("locations",JSONArray().put(JSONObject().put("lat",p.latitude).put("lon",p.longitude)))
        val root=JSONArray(get("https://valhalla1.openstreetmap.de/locate?json="+Uri.encode(payload.toString())))
        val edges=root.getJSONObject(0).optJSONArray("edges")?:return null
        val candidates=(0 until edges.length()).map{edges.getJSONObject(it)}.filter{it.optDouble("distance",999.0)<=25.0}
        if(candidates.isEmpty())return null
        val limits=candidates.map{it.optJSONObject("edge_info")?.optInt("speed_limit",0)?:0}.distinct()
        return limits.singleOrNull()?.takeIf{it in 5..150}
    }
}
