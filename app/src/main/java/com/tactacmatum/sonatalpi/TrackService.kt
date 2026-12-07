package com.tactacmatum.sonatalpi

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.*
import android.os.*
import org.json.JSONObject
import java.io.File
import java.time.Instant
import kotlin.math.*

object Tracks {
    fun dir(c:Context)=File(c.filesDir,"gps_tracks").apply{mkdirs()}
    fun prefs(c:Context)=c.getSharedPreferences("gps_tracking",Context.MODE_PRIVATE)
    fun list(c:Context)=dir(c).listFiles{f->f.isFile&&f.name.endsWith(".jsonl")}?.sortedByDescending{it.name}?:emptyList()
    fun append(file:File,o:JSONObject){file.appendText(o.toString()+"\n",Charsets.UTF_8)}
    fun read(file:File, action:(JSONObject)->Unit){file.useLines{lines->lines.forEach{line->runCatching{JSONObject(line)}.getOrNull()?.let(action)}}}
    fun export(file:File,out:java.io.OutputStream){
        out.bufferedWriter(Charsets.UTF_8).use{w->
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\" creator=\"Sonata LPI\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>Sonata LPI</name>")
            var segment=false
            read(file){o->
                if(o.optString("kind")=="point"){
                    if(!segment){w.write("<trkseg>");segment=true}
                    w.write("<trkpt lat=\""+o.getDouble("lat")+"\" lon=\""+o.getDouble("lon")+"\"><time>"+Instant.ofEpochMilli(o.getLong("time"))+"</time></trkpt>")
                }else if(segment){w.write("</trkseg>");segment=false}
            }
            if(segment)w.write("</trkseg>")
            w.write("</trk></gpx>")
        }
    }
}
class TrackService:Service(),LocationListener{
    companion object {@Volatile var active=false}
    private lateinit var lm:LocationManager
    private lateinit var file:File
    private lateinit var st:Store
    private val handler=Handler(Looper.getMainLooper())
    private var last:Location?=null
    private var lastGood=0L
    private var lastTick=0L
    private var gpsKm=0.0
    private var obdGapKm=0.0
    private var maxSpeed=0.0
    private var start=0L
    private var gap=true
    private var lastDistanceObd=false
    private val pulse=object:Runnable{
        override fun run(){
            if(!active)return
            val now=SystemClock.elapsedRealtime()
            val lost=lastGood==0L||now-lastGood>6000L
            if(lost&&!gap){Tracks.append(file,JSONObject().put("kind","gap").put("time",System.currentTimeMillis()));gap=true;last=null}
            val speed=st.n("speed")
            val fresh=st.connected()&&System.currentTimeMillis()-(st.n("last")?:0.0)<4000.0
            if(lost&&fresh&&speed!=null&&speed in 0.0..250.0&&lastDistanceObd&&lastTick>0L&&now-lastTick in 1L..3000L)obdGapKm+=speed*(now-lastTick)/3600000.0
            lastDistanceObd=lost&&fresh&&speed!=null
            lastTick=now
            publish(if(lost)"GPS недостовірний / відсутній" else "GPS · прийнятний сигнал")
            handler.postDelayed(this,1000)
        }
    }
    override fun onBind(i:Intent?):IBinder?=null
    override fun onStartCommand(i:Intent?,flags:Int,id:Int):Int{
        if(i?.action=="STOP"){stopSelf();return START_NOT_STICKY}
        if(active)return START_NOT_STICKY
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){stopSelf();return START_NOT_STICKY}
        lm=getSystemService(LocationManager::class.java);st=Store(this)
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("gps_track","Запис GPS-маршруту",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,82,Intent(this,TrackService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open=PendingIntent.getActivity(this,83,Intent(this,DriveActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try{
            startForeground(82,Notification.Builder(this,"gps_track").setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentTitle("Sonata LPI · Запис маршруту").setContentText("GPS-трек зберігається локально").setContentIntent(open).addAction(Notification.Action.Builder(null,"Завершити",stop).build()).setOngoing(true).build())
            start=System.currentTimeMillis()
            file=File(Tracks.dir(this),"$start.jsonl")
            Tracks.append(file,JSONObject().put("kind","start").put("time",start))
            active=true;gap=true;last=null;lastGood=0;lastTick=0;gpsKm=0.0;obdGapKm=0.0;maxSpeed=0.0;lastDistanceObd=false
            Tracks.prefs(this).edit().clear().putLong("start",start).putString("file",file.name).apply()
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000L,0f,this,Looper.getMainLooper())
            handler.post(pulse)
        }catch(e:Exception){Tracks.prefs(this).edit().putString("state","GPS: "+(e.message?:"помилка запуску")).apply();stopSelf()}
        return START_NOT_STICKY
    }
    private fun publish(state:String){
        Tracks.prefs(this).edit().putString("state",state).putString("km",gpsKm.toString()).putString("gapKm",obdGapKm.toString()).putString("max",maxSpeed.toString()).putLong("good",lastGood).putLong("duration",System.currentTimeMillis()-start).apply()
    }
    override fun onLocationChanged(loc:Location){
        if(!active)return
        val now=SystemClock.elapsedRealtime()
        val age=now-loc.elapsedRealtimeNanos/1000000L
        @Suppress("DEPRECATION") val mock=loc.isFromMockProvider
        if(mock||!loc.hasAccuracy()||loc.accuracy>35f||age !in 0L..5000L)return
        val previous=last
        if(previous!=null){
            val dt=(loc.elapsedRealtimeNanos-previous.elapsedRealtimeNanos)/1e9
            val m=previous.distanceTo(loc).toDouble()
            if(dt<=0||m/dt>85.0)return
            if(dt>10.0){Tracks.append(file,JSONObject().put("kind","gap").put("time",loc.time));gap=true}
            else if(m>=maxOf(3.0,loc.accuracy/3.0))gpsKm+=m/1000
        }
        if(loc.hasSpeed())maxSpeed=maxOf(maxSpeed,loc.speed*3.6)
        if(gap){Tracks.append(file,JSONObject().put("kind","segment").put("time",loc.time));gap=false}
        Tracks.append(file,JSONObject().put("kind","point").put("lat",loc.latitude).put("lon",loc.longitude).put("time",loc.time).put("accuracy",loc.accuracy.toDouble()))
        last=Location(loc);lastGood=now
        publish("GPS · точність ±"+loc.accuracy.toInt()+" м")
    }
    override fun onProviderEnabled(provider:String){}
    override fun onProviderDisabled(provider:String){lastGood=0L}
    @Deprecated("Legacy callback") override fun onStatusChanged(provider:String?,status:Int,extras:Bundle?){}
    override fun onDestroy(){
        handler.removeCallbacks(pulse)
        if(::lm.isInitialized)runCatching{lm.removeUpdates(this)}
        if(active&&::file.isInitialized){Tracks.append(file,JSONObject().put("kind","end").put("time",System.currentTimeMillis()).put("gpsKm",gpsKm).put("obdGapKm",obdGapKm).put("maxSpeed",maxSpeed));publish("Запис завершено")}
        active=false;super.onDestroy()
    }
}
