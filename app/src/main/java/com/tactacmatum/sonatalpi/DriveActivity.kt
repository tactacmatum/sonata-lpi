package com.tactacmatum.sonatalpi

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import java.io.File
import java.time.Instant
import kotlin.math.*

class DriveActivity:Activity(){
    private lateinit var st:Store
    private lateinit var body:LinearLayout
    private lateinit var speed:TextView
    private lateinit var summary:TextView
    private lateinit var status:TextView
    private lateinit var music:TextView
    private lateinit var cover:ImageView
    private lateinit var toggle:Button
    private lateinit var trace:TraceView
    private val handler=Handler(Looper.getMainLooper())
    private var selected:File?=null
    private var exportFile:File?=null
    private var lastLoaded=""
    private var lastSize=-1L
    private val tick=object:Runnable{override fun run(){update();handler.postDelayed(this,1500)}}
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    private fun t(s:String,size:Float=16f)=TextView(this).apply{text=s;textSize=size;setTextColor(getColor(R.color.sonata_text));setPadding(dp(4),dp(5),dp(4),dp(5))}
    private fun box()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(12),dp(10),dp(12),dp(10));background=GradientDrawable().apply{setColor(getColor(R.color.sonata_card));cornerRadius=dp(16).toFloat()}}
    private fun add(v:View){body.addView(v,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})}
    private fun button(parent:LinearLayout,s:String,click:()->Unit)=Button(this).apply{text=s;isAllCaps=false;setOnClickListener{click()};parent.addView(this,LinearLayout.LayoutParams(-1,-2))}
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    override fun onCreate(b:Bundle?){
        super.onCreate(b);window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);st=Store(this)
        val scroll=ScrollView(this);body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(12),dp(10),dp(12),dp(12));setBackgroundColor(getColor(R.color.sonata_bg))}
        scroll.addView(body);setContentView(scroll)
        add(t("Карта та поїздки",26f))
        val panel=box()
        speed=t("—",54f).apply{typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD);gravity=Gravity.CENTER}
        panel.addView(speed);status=t("GPS —",14f);panel.addView(status);summary=t("Відстань —",16f);panel.addView(summary)
        toggle=button(panel,"Почати запис"){if(TrackService.active){stopService(Intent(this,TrackService::class.java))}else startTrack()}
        add(panel)
        val route=box();route.addView(t("Записаний трек",19f));trace=TraceView(this);route.addView(trace,LinearLayout.LayoutParams(-1,dp(210)))
        route.addView(t("Схема GPS-точок, не дорожня карта. Розриви не з’єднуються.",12f))
        button(route,"Історія маршрутів / GPX"){chooseTrack()}
        button(route,"Поточний трек"){selected=null;lastLoaded="";update()}
        add(route)
        val nav=box();nav.addView(t("Навігація",21f))
        val dest=EditText(this).apply{hint="Адреса або населений пункт";setSingleLine(true)};nav.addView(dest)
        button(nav,"Відкрити маршрут у Waze"){val q=dest.text.toString().trim();if(q.isEmpty())toast("Введіть адресу") else launchWaze(q)}
        button(nav,"Відкрити адресу в OsmAnd"){val q=dest.text.toString().trim();if(q.isEmpty())toast("Введіть адресу") else openOsm("geo:0,0?q="+Uri.encode(q))}
        button(nav,"Офлайн-карти України · OsmAnd"){openOsm(null)}
        nav.addView(t("Завантажуйте карти в OsmAnd: Меню → Карти та ресурси. Затори й дорожні події доступні у Waze, не всередині Sonata LPI.",13f))
        add(nav)
        val media=box();media.addView(t("YouTube Music",21f))
        val line=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        cover=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP;contentDescription="Обкладинка композиції"}
        line.addView(cover,LinearLayout.LayoutParams(dp(60),dp(60)))
        music=t("Музика не відтворюється",17f);line.addView(music,LinearLayout.LayoutParams(0,-2,1f));media.addView(line)
        val controls=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        listOf("◀◀","▶ / Ⅱ","▶▶").forEachIndexed{i,s->controls.addView(Button(this).apply{text=s;contentDescription=listOf("Попередня композиція","Відтворити або призупинити","Наступна композиція")[i];setOnClickListener{control(i)}},LinearLayout.LayoutParams(0,-2,1f))}
        media.addView(controls)
        button(media,"Надати доступ до керування музикою"){startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))}
        button(media,"Відкрити YouTube Music"){val i=packageManager.getLaunchIntentForPackage("com.google.android.apps.youtube.music");if(i!=null)startActivity(i)else toast("Встановіть YouTube Music")}
        add(media)
        button(body,"Повернутися до авто"){finish()}
    }
    override fun onResume(){super.onResume();handler.post(tick)}
    override fun onPause(){handler.removeCallbacks(tick);super.onPause()}
    private fun startTrack(){
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION),91);return
        }
        try{startForegroundService(Intent(this,TrackService::class.java));selected=null;lastLoaded=""}catch(e:Exception){toast("Не вдалося запустити GPS: "+e.message)}
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==91&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)startTrack()
    }
    private fun launchWaze(q:String){
        val url="https://waze.com/ul?q="+Uri.encode(q)+"&navigate=yes"
        try{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).setPackage("com.waze"))}
        catch(_:ActivityNotFoundException){try{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}catch(_:Exception){toast("Waze недоступний")}}
    }
    private fun openOsm(uri:String?){
        for(pkg in listOf("net.osmand","net.osmand.plus")){
            try{
                val i=if(uri==null)packageManager.getLaunchIntentForPackage(pkg) else Intent(Intent.ACTION_VIEW,Uri.parse(uri)).setPackage(pkg)
                if(i!=null){startActivity(i);return}
            }catch(_:ActivityNotFoundException){}
        }
        try{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id=net.osmand")))}catch(_:Exception){toast("Встановіть OsmAnd для офлайн-карт")}
    }
    private fun control(i:Int){
        val c=MusicAccess.controller(this)?:run{toast("Увімкніть YouTube Music та надайте доступ до сповіщень");return}
        try{when(i){0->c.transportControls.skipToPrevious();1->if(c.playbackState?.state==PlaybackState.STATE_PLAYING)c.transportControls.pause()else c.transportControls.play();2->c.transportControls.skipToNext()}}catch(_:Exception){toast("Команда недоступна")}
    }
    private fun update(){
        val p=Tracks.prefs(this)
        val liveSpeed=if(st.connected())st.n("speed") else null
        speed.text=Store.fmt(liveSpeed,0)+" км/год · OBD2"
        status.text=if(TrackService.active)p.getString("state","Очікування GPS") else "GPS · запис вимкнено"
        status.setTextColor(getColor(if(TrackService.active&&SystemClock.elapsedRealtime()-p.getLong("good",0L) in 0L..6000L&&p.getLong("good",0L)>0L)R.color.sonata_green else R.color.sonata_muted))
        val duration=p.getLong("duration",0L)/1000
        summary.text="GPS: "+Store.fmt(p.getString("km","0")?.toDoubleOrNull())+" км  •  "+String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",duration/3600,(duration/60)%60,duration%60)+"\nОцінка OBD2 без GPS: "+Store.fmt(p.getString("gapKm","0")?.toDoubleOrNull())+" км"
        toggle.text=if(TrackService.active)"Завершити запис" else "Почати запис"
        val file=selected?:p.getString("file",null)?.let{File(Tracks.dir(this),it)}
        if(file!=null&&file.isFile&&(file.path!=lastLoaded||file.length()!=lastSize)){trace.load(file);lastLoaded=file.path;lastSize=file.length()}
        val controller=MusicAccess.controller(this)
        val m=controller?.metadata
        music.text=if(m==null)"YouTube Music · немає активної сесії" else (m.getString(MediaMetadata.METADATA_KEY_TITLE)?:"—")+"\n"+(m.getString(MediaMetadata.METADATA_KEY_ARTIST)?:"")
        cover.setImageBitmap(m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)?:m?.getBitmap(MediaMetadata.METADATA_KEY_ART))
    }
    private fun chooseTrack(){
        val files=Tracks.list(this);if(files.isEmpty()){toast("Маршрутів ще немає");return}
        val names=files.map{f->runCatching{Instant.ofEpochMilli(f.nameWithoutExtension.toLong()).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))}.getOrDefault(f.name)}.toTypedArray()
        AlertDialog.Builder(this).setTitle("Маршрути").setItems(names){_,i->
            selected=files[i];lastLoaded="";update()
            AlertDialog.Builder(this).setTitle(names[i]).setItems(arrayOf("Переглянути схему","Експорт GPX")){_,action->
                if(action==1){exportFile=files[i];startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/gpx+xml").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"sonata-"+files[i].nameWithoutExtension+".gpx"),92)}
            }.show()
        }.show()
    }
    @Deprecated("Activity result API") override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==92&&resultCode==RESULT_OK){
            val uri=data?.data?:return;val f=exportFile?:return
            Thread{try{contentResolver.openOutputStream(uri)?.let{Tracks.export(f,it)}?:throw java.io.IOException("Файл недоступний");runOnUiThread{toast("GPX збережено")}}catch(e:Exception){runOnUiThread{toast("Помилка експорту")}}}.start()
        }
    }
    private class TraceView(c:Context):View(c){
        private val paths=mutableListOf<MutableList<Pair<Double,Double>>>()
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        fun load(f:File){
            paths.clear();var segment=mutableListOf<Pair<Double,Double>>()
            var n=0
            Tracks.read(f){o->
                if(o.optString("kind")=="point"){
                    if(n++%2==0)segment.add(o.optDouble("lon") to o.optDouble("lat"))
                }else if(segment.isNotEmpty()){paths.add(segment);segment=mutableListOf()}
            }
            if(segment.isNotEmpty())paths.add(segment);invalidate()
        }
        override fun onDraw(canvas:Canvas){
            super.onDraw(canvas);canvas.drawColor(context.getColor(R.color.sonata_bg))
            val pts=paths.flatten();if(pts.isEmpty())return
            val minX=pts.minOf{it.first};val maxX=pts.maxOf{it.first};val minY=pts.minOf{it.second};val maxY=pts.maxOf{it.second}
            val cosLat=cos(Math.toRadians((minY+maxY)/2)).coerceAtLeast(.1)
            val scale=minOf((width-24).coerceAtLeast(1)/maxOf((maxX-minX)*cosLat,.00001),(height-24).coerceAtLeast(1)/maxOf(maxY-minY,.00001))
            fun x(p:Pair<Double,Double>)=(width/2.0+(p.first-(minX+maxX)/2)*cosLat*scale).toFloat()
            fun y(p:Pair<Double,Double>)=(height/2.0-(p.second-(minY+maxY)/2)*scale).toFloat()
            paint.color=context.getColor(R.color.sonata_green);paint.style=Paint.Style.STROKE;paint.strokeWidth=5f;paint.strokeCap=Paint.Cap.ROUND
            for(seg in paths){val path=Path();seg.forEachIndexed{i,p->if(i==0)path.moveTo(x(p),y(p))else path.lineTo(x(p),y(p))};canvas.drawPath(path,paint)}
            paint.style=Paint.Style.FILL;canvas.drawCircle(x(pts.last()),y(pts.last()),7f,paint)
        }
    }
}
