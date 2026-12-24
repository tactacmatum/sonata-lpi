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
import android.location.*
import android.content.res.ColorStateList
import android.media.AudioManager
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay

class DriveActivity:Activity(),LocationListener{
    private lateinit var st:Store
    private lateinit var body:LinearLayout
    private lateinit var speed:TextView
    private lateinit var summary:TextView
    private lateinit var status:TextView
    private lateinit var music:TextView
    private lateinit var cover:ImageView
    private lateinit var range:TextView
    private lateinit var obd:TextView
    private lateinit var artist:TextView
    private lateinit var play:TextView
    private lateinit var progress:ProgressBar
    private lateinit var map:MapView
    private lateinit var marker:Marker
    private lateinit var signText:TextView
    private val navValues=mutableListOf<TextView>()
    private lateinit var navHint:TextView
    private var destinationPoint:OnlineNav.Place?=null
    private var destinationMarker:Marker?=null
    private var routeLine:Polyline?=null
    private var activeRoute:OnlineNav.Route?=null
    private var navBusy=false
    private var navRevision=0
    private var limitPoint:GeoPoint?=null
    private var limitTime=0L
    private var limitBusy=false
    private lateinit var lm:LocationManager
    private var fix:Location?=null
    private var satelliteCount=0
    private var usedSatellites=0
    private var gnssRegistered=false
    private var gpsStarted=false
    private val gnss=object:GnssStatus.Callback(){
        override fun onSatelliteStatusChanged(state:GnssStatus){
            satelliteCount=state.satelliteCount
            usedSatellites=(0 until state.satelliteCount).count{state.usedInFix(it)}
        }
        override fun onStopped(){satelliteCount=0;usedSatellites=0}
    }
    private fun hasFine()=checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
    private fun hasLocation()=hasFine()||checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
    private fun enabled(provider:String)=runCatching{lm.isProviderEnabled(provider)}.getOrDefault(false)
    private fun locationEnabled()=if(Build.VERSION.SDK_INT>=28)lm.isLocationEnabled else enabled(LocationManager.GPS_PROVIDER)||enabled(LocationManager.NETWORK_PROVIDER)
    private fun age(l:Location)=SystemClock.elapsedRealtime()-l.elapsedRealtimeNanos/1000000L
    private fun freshFix()=fix?.takeIf{age(it) in 0L..30000L}
    private fun recenter(){
        selected=null;lastLoaded="";revision++;follow=true;centered=false
        freshFix()?.let{map.controller.setZoom(16.0);map.controller.setCenter(GeoPoint(it.latitude,it.longitude));centered=true}
        if(!hasLocation()||!locationEnabled())requestGps() else startGps()
    }
    private var follow=true
    private var centered=false
    private var trackLines=mutableListOf<Polyline>()
    private var loading=false
    private var revision=0
    private var alive=true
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
    private fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun col()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun fg()=getColor(R.color.sonata_text)
    private fun muted()=getColor(R.color.sonata_muted)
    private fun green()=getColor(R.color.sonata_green)
    private fun bg(c:Int,r:Int)=GradientDrawable().apply{setColor(c);cornerRadius=dp(r).toFloat()}
    private fun txt(s:String,size:Float,bold:Boolean=false,c:Int=fg())=TextView(this).apply{
        text=s;textSize=size;setTextColor(c);gravity=Gravity.CENTER;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END
        if(bold)typeface=Typeface.create("sans-serif",Typeface.BOLD)
    }
    private fun act(s:String,desc:String,click:()->Unit)=txt(s,16f).apply{contentDescription=desc;isClickable=true;isFocusable=true;minHeight=dp(44);setOnClickListener{click()}}
    private fun slot(p:LinearLayout,v:View){p.addView(v,LinearLayout.LayoutParams(0,-1,1f))}
    private fun line(p:LinearLayout,v:View,h:Int){p.addView(v,LinearLayout.LayoutParams(-1,dp(h)))}
    private fun metric(label:String):Pair<LinearLayout,TextView>{
        val c=col();val value=txt("—",35f,true).apply{setAutoSizeTextTypeUniformWithConfiguration(16,35,1,android.util.TypedValue.COMPLEX_UNIT_SP)}
        c.addView(value,LinearLayout.LayoutParams(-1,0,1f));line(c,txt(label,12f,false,muted()),22);return c to value
    }
    override fun onCreate(b:Bundle?){
        super.onCreate(b);window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);st=Store(this)
        lm=getSystemService(LocationManager::class.java)
        val land=resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val dark=resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK==android.content.res.Configuration.UI_MODE_NIGHT_YES
        val root=col().apply{setPadding(dp(12),dp(4),dp(12),dp(4));setBackgroundColor(getColor(R.color.sonata_bg))}
        setContentView(root)
        window.statusBarColor=getColor(R.color.sonata_bg);window.navigationBarColor=getColor(R.color.sonata_bg)
        window.decorView.systemUiVisibility=if(dark)0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val head=row()
        head.addView(act("☰","Меню поїздок"){options()},LinearLayout.LayoutParams(dp(44),-1))
        obd=txt("● OBD2",12f,false,muted());slot(head,obd)
        status=txt("GPS —",12f,false,muted());slot(head,status)
        head.addView(act("⋮","Налаштування"){options()},LinearLayout.LayoutParams(dp(44),-1))
        line(root,head,44)
        val content=LinearLayout(this).apply{orientation=if(land)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL}
        root.addView(content,LinearLayout.LayoutParams(-1,0,1f))
        val left=col();val right=if(land)col().apply{setPadding(dp(10),0,0,0)}else left
        if(land){content.addView(left,LinearLayout.LayoutParams(0,-1,1.2f));content.addView(right,LinearLayout.LayoutParams(0,-1,1f))}
        else content.addView(left,LinearLayout.LayoutParams(-1,-1))
        val gauges=row();val sp=metric("км/год · OBD2 / GPS");speed=sp.second;slot(gauges,sp.first)
        val sign=FrameLayout(this)
        signText=txt("—",28f,true,Color.rgb(28,28,28)).apply{
            background=GradientDrawable().apply{setColor(Color.WHITE);shape=GradientDrawable.OVAL;setStroke(dp(5),Color.rgb(218,55,59))}
            contentDescription="Перевірити обмеження швидкості за картою";setOnClickListener{lookupLimit()}
        }
        sign.addView(signText,FrameLayout.LayoutParams(dp(62),dp(62),Gravity.CENTER));slot(gauges,sign)
        val rg=metric("Запас ходу, км");range=rg.second;slot(gauges,rg.first);line(left,gauges,if(land)70 else 88)
        val cfg=Configuration.getInstance()
        cfg.load(this,getSharedPreferences("map_config",MODE_PRIVATE))
        cfg.userAgentValue="SonataLPI/1.0 (https://github.com/tactacmatum/sonata-lpi)"
        cfg.osmdroidBasePath=File(cacheDir,"osm").apply{mkdirs()}
        cfg.osmdroidTileCache=File(cacheDir,"osm/tiles").apply{mkdirs()}
        val frame=FrameLayout(this).apply{background=bg(getColor(R.color.sonata_card),14);clipToOutline=true}
        map=MapView(this).apply{setTileSource(TileSourceFactory.MAPNIK);setMultiTouchControls(true);controller.setZoom(6.0);controller.setCenter(GeoPoint(49.0,31.0))
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            setOnTouchListener{_,e->if(e.actionMasked==MotionEvent.ACTION_MOVE)follow=false;false}
        }
        frame.addView(map,FrameLayout.LayoutParams(-1,-1))
        marker=Marker(map).apply{setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_CENTER);title="Поточне місцеположення";setIcon(arrowIcon());setVisible(false)}
        map.overlays.add(marker)
        map.overlays.add(0,MapEventsOverlay(object:MapEventsReceiver{
            override fun singleTapConfirmedHelper(p:GeoPoint):Boolean=false
            override fun longPressHelper(p:GeoPoint):Boolean{confirmDestination(OnlineNav.Place("Точка на карті",p));return true}
        }))
        summary=txt("Очікування GPS",13f,true).apply{setPadding(dp(10),dp(8),dp(10),dp(8));background=bg(getColor(R.color.sonata_card),10);setOnClickListener{if(hasLocation()&&!hasFine())requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION),93)else requestGps()}}
        frame.addView(summary,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.START).apply{setMargins(dp(8),dp(8),0,0)})
        val mapControls=col().apply{gravity=Gravity.END}
        val locate=ImageButton(this).apply{
            setImageDrawable(locationIcon());contentDescription="Моє місцеположення — центрувати карту"
            background=bg(getColor(R.color.sonata_card),14);scaleType=ImageView.ScaleType.CENTER;setOnClickListener{recenter()}
        }
        mapControls.addView(locate,LinearLayout.LayoutParams(dp(48),dp(48)).apply{bottomMargin=dp(6)})
        mapControls.addView(act("+","Збільшити карту"){follow=false;map.controller.zoomIn()}.apply{textSize=26f;background=bg(getColor(R.color.sonata_card),12)},LinearLayout.LayoutParams(dp(48),dp(44)).apply{bottomMargin=dp(4)})
        mapControls.addView(act("−","Зменшити карту"){follow=false;map.controller.zoomOut()}.apply{textSize=26f;background=bg(getColor(R.color.sonata_card),12)},LinearLayout.LayoutParams(dp(48),dp(44)))
        frame.addView(mapControls,FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.END).apply{setMargins(0,0,dp(10),dp(28))})
        frame.addView(txt("© OpenStreetMap contributors",10f,false,Color.WHITE).apply{setBackgroundColor(0xCC202020.toInt());setPadding(dp(4),dp(3),dp(4),dp(3));setOnClickListener{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.openstreetmap.org/copyright")))}},FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.END))
        left.addView(frame,LinearLayout.LayoutParams(-1,0,1f))
        val navStats=row()
        listOf("Прибуття","Залишилось","Час").forEach{val c=col();line(c,txt(it,12f,false,muted()),22);val value=txt("—",21f,true);navValues.add(value);line(c,value,29);slot(navStats,c)}
        navHint=txt("Пошук адреси або довге натискання на карті",13f,false,muted()).apply{setOnClickListener{destination(false)}}
        navHint.setOnClickListener{val dest=destinationPoint;if(dest!=null&&navHint.text.toString().startsWith("Поза маршрутом"))buildRoute(dest)else destination(false)};line(right,navHint,28);line(right,navStats,56)
        val media=col().apply{background=bg(getColor(R.color.sonata_card),14);setPadding(dp(9),dp(7),dp(9),dp(5))}
        val meta=row();val art=FrameLayout(this).apply{background=bg(Color.rgb(185,44,53),11);clipToOutline=true}
        art.addView(txt("♫",26f,true,Color.WHITE),FrameLayout.LayoutParams(-1,-1))
        cover=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP;contentDescription="Обкладинка композиції"};art.addView(cover,FrameLayout.LayoutParams(-1,-1));meta.addView(art,LinearLayout.LayoutParams(dp(48),dp(48)))
        val labels=col().apply{setPadding(dp(9),0,0,0);gravity=Gravity.CENTER_VERTICAL}
        music=txt("YouTube Music",15f,true).apply{gravity=Gravity.START or Gravity.CENTER_VERTICAL}
        artist=txt("Немає активної сесії",12f,false,muted()).apply{gravity=Gravity.START or Gravity.CENTER_VERTICAL}
        line(labels,music,25);line(labels,artist,20);labels.setOnClickListener{musicOptions()};cover.setOnClickListener{musicOptions()};meta.addView(labels,LinearLayout.LayoutParams(0,-1,1f));line(media,meta,50)
        progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=1000;progressTintList=ColorStateList.valueOf(green());progressBackgroundTintList=ColorStateList.valueOf(muted())}
        line(media,progress,10)
        val controls=row()
        slot(controls,act("◖))","Гучність"){getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_SAME,AudioManager.FLAG_SHOW_UI)})
        slot(controls,act("◀|","Попередня композиція"){control(0)}.apply{textSize=21f})
        val pf=FrameLayout(this);play=act("▶","Відтворити або призупинити"){control(1)}.apply{textSize=21f;setTextColor(Color.rgb(28,28,28));background=bg(Color.WHITE,100)}
        pf.addView(play,FrameLayout.LayoutParams(dp(44),dp(44),Gravity.CENTER));slot(controls,pf)
        slot(controls,act("|▶","Наступна композиція"){control(2)}.apply{textSize=21f})
        slot(controls,act("☷","Медіасесія YouTube Music"){musicOptions()}.apply{textSize=21f})
        line(media,controls,46);right.addView(media,LinearLayout.LayoutParams(-1,-2))
        if(land)right.addView(View(this),LinearLayout.LayoutParams(-1,0,1f))
        val nav=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;background=bg(getColor(R.color.sonata_card),18);setPadding(dp(2),dp(4),dp(2),dp(4))}
        val navIcons=listOf(R.drawable.nav_car,R.drawable.nav_fuel,R.drawable.nav_obd,R.drawable.nav_service,R.drawable.nav_map,R.drawable.nav_settings)
        val navTitles=listOf("Авто","Газ","OBD2","ТО","Мапа","Опції")
        val destinations=listOf(0,2,3,1,-1,4)
        navTitles.forEachIndexed{i,title->
            val item=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;isClickable=true;isFocusable=true;setPadding(0,dp(3),0,dp(3))}
            val tint=if(i==4)green()else muted()
            item.addView(ImageView(this).apply{setImageResource(navIcons[i]);imageTintList=ColorStateList.valueOf(tint)},LinearLayout.LayoutParams(dp(21),dp(21)))
            item.addView(txt(title,10f,true,tint))
            item.setOnClickListener{
                if(i==4)return@setOnClickListener
                startActivity(Intent(this@DriveActivity,MainActivity::class.java).putExtra("start_tab",destinations[i]))
                finish()
            }
            nav.addView(item,LinearLayout.LayoutParams(0,-2,1f))
        }
        line(root,nav,54)
        requestGps()
    }
    private fun locationIcon():android.graphics.drawable.BitmapDrawable{
        val n=dp(28);val b=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888);val c=Canvas(b)
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=green();strokeWidth=dp(2).toFloat();strokeCap=Paint.Cap.ROUND;style=Paint.Style.STROKE}
        val mid=n/2f;val r=n*.32f;c.drawCircle(mid,mid,r,p)
        c.drawLine(mid,0f,mid,mid-r,p);c.drawLine(mid,mid+r,mid,n.toFloat(),p);c.drawLine(0f,mid,mid-r,mid,p);c.drawLine(mid+r,mid,n.toFloat(),mid,p)
        p.style=Paint.Style.FILL;c.drawCircle(mid,mid,n*.13f,p)
        return android.graphics.drawable.BitmapDrawable(resources,b)
    }
    private fun arrowIcon():android.graphics.drawable.BitmapDrawable{
        val n=dp(34);val b=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888);val c=Canvas(b);val p=Paint(Paint.ANTI_ALIAS_FLAG)
        val path=Path().apply{moveTo(n*.5f,n*.06f);lineTo(n*.93f,n*.93f);lineTo(n*.5f,n*.68f);lineTo(n*.07f,n*.93f);close()}
        p.color=green();c.drawPath(path,p);p.color=Color.WHITE;p.style=Paint.Style.STROKE;p.strokeWidth=dp(2).toFloat();c.drawPath(path,p)
        return android.graphics.drawable.BitmapDrawable(resources,b)
    }
    private fun openMusic(){val i=packageManager.getLaunchIntentForPackage("com.google.android.apps.youtube.music");if(i!=null)startActivity(i)else toast("Встановіть YouTube Music")}
    private fun musicOptions(){
        if(!MusicAccess.allowed(this)){
            AlertDialog.Builder(this).setTitle("Доступ до YouTube Music").setMessage("Для назви треку, обкладинки та керування потрібен системний доступ до сповіщень Sonata LPI. Застосунок використовує лише медіасесію YouTube Music.")
                .setNegativeButton("Скасувати",null).setPositiveButton("Надати доступ"){_,_->startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))}.show()
        }else{
            MusicAccess.reconnect(this)
            AlertDialog.Builder(this).setTitle("YouTube Music").setItems(arrayOf("Оновити підключення","Відкрити YouTube Music","Дозволи медіа")){_,i->when(i){
                0->{MusicAccess.reconnect(this);update();if(MusicAccess.controller(this)==null)toast("Запустіть композицію в YouTube Music та поверніться до карти")}
                1->openMusic()
                2->startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }}.show()
        }
    }
    private fun options(){
        val items=arrayOf(if(TrackService.active)"Завершити запис" else "Почати запис","Історія маршрутів / GPX","Поточний трек","Статистика запису","Офлайн-карти · OsmAnd","Доступ до керування музикою","Відкрити YouTube Music")
        AlertDialog.Builder(this).setItems(items){_,i->when(i){
            0->if(TrackService.active)stopService(Intent(this,TrackService::class.java))else startTrack()
            1->chooseTrack()
            2->{selected=null;lastLoaded="";revision++;follow=true;update()}
            3->{val p=Tracks.prefs(this);val d=p.getLong("duration",0L)/1000;AlertDialog.Builder(this).setTitle("Статистика запису").setMessage("GPS: "+Store.fmt(p.getString("km","0")?.toDoubleOrNull())+" км\nЧас: "+String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",d/3600,(d/60)%60,d%60)+"\nОцінка OBD2 без GPS: "+Store.fmt(p.getString("gapKm","0")?.toDoubleOrNull())+" км").setPositiveButton("OK",null).show()}
            4->openOsm(null)
            5->startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            6->openMusic()
        }}.show()
    }
    private fun destination(waze:Boolean){
        if(waze&&destinationPoint!=null){val p=destinationPoint!!.point;val url="https://waze.com/ul?ll="+p.latitude+","+p.longitude+"&navigate=yes"
            try{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).setPackage("com.waze"))}catch(_:ActivityNotFoundException){startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))};return}
        val e=EditText(this).apply{hint="Адреса, місто або назва місця";setSingleLine(true);setText(st.s("drive_destination"))}
        val d=AlertDialog.Builder(this).setTitle("Навігація").setView(e)
            .setMessage("Пошук Photon та маршрути OSRM використовують інтернет. Координати початку й кінця передаються сервісу маршрутизації. Довге натискання на карті вибирає точку.")
            .setNegativeButton("Закрити",null).setPositiveButton(if(waze)"Waze" else "Знайти",null)
        if(!waze)d.setNeutralButton(if(activeRoute!=null)"Скасувати маршрут" else "Вибрати на карті"){_,_->if(activeRoute!=null)clearRoute()else toast("Натисніть і утримуйте точку на карті")}
        val dialog=d.create();dialog.setOnShowListener{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                val q=e.text.toString().trim();if(q.isBlank()){e.error="Введіть адресу або назву";return@setOnClickListener}
                st.put("drive_destination",q);dialog.dismiss();if(waze)launchWaze(q)else searchDestination(q)
            }
        };dialog.show()
    }
    private fun searchDestination(query:String){
        if(navBusy){toast("Зачекайте на завершення запиту");return}
        navBusy=true;val rev=++navRevision;navHint.text="Пошук…"
        Thread{
            val result=runCatching{OnlineNav.search(query)}
            runOnUiThread{
                navBusy=false
                if(!alive||rev!=navRevision)return@runOnUiThread
                val places=result.getOrNull()
                if(places.isNullOrEmpty()){navHint.text="Місце не знайдено або немає мережі";return@runOnUiThread}
                navHint.text="Виберіть пункт призначення"
                AlertDialog.Builder(this).setTitle("Результати пошуку").setItems(places.map{it.title}.toTypedArray()){_,i->confirmDestination(places[i])}.setNegativeButton("Закрити",null).show()
            }
        }.start()
    }
    private fun confirmDestination(place:OnlineNav.Place){
        if(navBusy){toast("Триває запит");return}
        AlertDialog.Builder(this).setTitle("Пункт призначення").setMessage(place.title+"\nПобудувати маршрут від поточного GPS-місцеположення?")
            .setPositiveButton("Побудувати"){_,_->buildRoute(place)}.setNegativeButton("Скасувати",null).show()
    }
    private fun buildRoute(place:OnlineNav.Place){
        val l=freshFix()
        if(l==null||l.accuracy>100f){toast("Потрібне точніше актуальне місцеположення GPS");requestGps();return}
        if(navBusy)return
        navBusy=true;val rev=++navRevision;navHint.text="Побудова маршруту…"
        val origin=GeoPoint(l.latitude,l.longitude)
        Thread{
            val result=runCatching{OnlineNav.route(origin,place.point)}
            runOnUiThread{
                navBusy=false
                if(!alive||rev!=navRevision)return@runOnUiThread
                val route=result.getOrNull()
                if(route==null||route.points.size<2){navHint.text="Не вдалося побудувати маршрут";toast("Перевірте інтернет або виберіть іншу точку");return@runOnUiThread}
                routeLine?.let{map.overlays.remove(it)};destinationMarker?.let{map.overlays.remove(it)}
                destinationPoint=place;activeRoute=route
                routeLine=Polyline(map).apply{setPoints(route.points);outlinePaint.color=Color.rgb(55,132,245);outlinePaint.strokeWidth=dp(6).toFloat();map.overlays.add(this)}
                destinationMarker=Marker(map).apply{position=place.point;title=place.title;setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_BOTTOM);map.overlays.add(this)}
                selected=null;follow=true;map.controller.setZoom(16.0);map.controller.setCenter(origin);map.invalidate()
                refreshNavigation()
            }
        }.start()
    }
    private fun clearRoute(){
        navRevision++;activeRoute=null;destinationPoint=null;routeLine?.let{map.overlays.remove(it)};destinationMarker?.let{map.overlays.remove(it)}
        routeLine=null;destinationMarker=null;navValues.forEach{it.text="—"};navHint.text="Пошук адреси або довге натискання на карті";map.invalidate()
    }
    private fun refreshNavigation(){
        val route=activeRoute?:return
        if(navBusy)return
        val l=freshFix()
        if(l==null||l.accuracy>100f){navValues.forEach{it.text="—"};navHint.text="Очікування точного GPS";return}
        val p=OnlineNav.progress(route,GeoPoint(l.latitude,l.longitude))
        if(p.offRoute){navValues.forEach{it.text="—"};navHint.text="Поза маршрутом · натисніть для перебудови";return}
        navValues[0].text=java.time.LocalTime.now().plusSeconds(p.seconds.toLong()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        navValues[1].text=Store.fmt(p.metres/1000)+" км"
        val minutes=kotlin.math.ceil(p.seconds/60).toInt();navValues[2].text=if(minutes>=60)"${minutes/60}:${(minutes%60).toString().padStart(2,'0')}" else "$minutes хв"
        navHint.text=p.instruction
    }
    private fun lookupLimit(){
        val l=freshFix()
        if(l==null||l.accuracy>25f){toast("Для перевірки потрібен точний GPS");return}
        if(limitBusy)return
        val point=GeoPoint(l.latitude,l.longitude)
        AlertDialog.Builder(this).setTitle("Обмеження швидкості").setMessage("Перевірити дані OpenStreetMap через Valhalla? Поточні координати передаються серверу. Дані можуть бути неповними — дотримуйтеся дорожніх знаків.")
            .setNegativeButton("Ні",null).setPositiveButton("Перевірити"){_,_->
                limitBusy=true;signText.text="…"
                Thread{val result=runCatching{OnlineNav.speedLimit(point)}.getOrNull();runOnUiThread{
                    limitBusy=false;if(!alive)return@runOnUiThread
                    limitPoint=point;limitTime=SystemClock.elapsedRealtime()
                    signText.text=result?.toString()?:"—"
                    if(result==null)toast("Немає однозначного обмеження на карті")
                }}.start()
            }.show()
    }
    override fun onResume(){super.onResume();map.onResume();startGps();MusicAccess.reconnect(this);handler.removeCallbacks(tick);handler.post(tick)}
    override fun onPause(){handler.removeCallbacks(tick);stopGps();map.onPause();super.onPause()}
    override fun onDestroy(){alive=false;revision++;stopGps();map.onDetach();super.onDestroy()}
    private fun stopGps(){
        runCatching{lm.removeUpdates(this)}
        if(gnssRegistered)runCatching{lm.unregisterGnssStatusCallback(gnss)}
        gnssRegistered=false;gpsStarted=false
    }
    private fun requestGps(){
        if(!hasLocation()){
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION),93)
        }else if(!locationEnabled()){
            AlertDialog.Builder(this).setTitle("Геолокація вимкнена").setMessage("Увімкніть місцеположення телефона, щоб знайти автомобіль на карті.")
                .setNegativeButton("Скасувати",null).setPositiveButton("Налаштування"){_,_->startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))}.show()
        }else startGps()
    }
    private fun startGps(){
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED&&
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED)return
        if(!locationEnabled()||gpsStarted)return
        val providers=mutableListOf<String>()
        if(hasFine()&&enabled(LocationManager.GPS_PROVIDER))providers.add(LocationManager.GPS_PROVIDER)
        if(enabled(LocationManager.NETWORK_PROVIDER))providers.add(LocationManager.NETWORK_PROVIDER)
        if(Build.VERSION.SDK_INT>=31&&enabled("fused"))providers.add("fused")
        for(provider in providers.distinct()){
            try{
                lm.requestLocationUpdates(provider,1000L,0f,this,Looper.getMainLooper())
                gpsStarted=true
                lm.getLastKnownLocation(provider)?.takeIf{age(it) in 0L..30000L}?.let{onLocationChanged(it)}
                if(Build.VERSION.SDK_INT>=30){
                    lm.getCurrentLocation(provider,null,mainExecutor){l->if(alive&&gpsStarted&&l!=null)onLocationChanged(l)}
                }
            }catch(_:SecurityException){
                // Permission may be revoked between check and request.
            }catch(_:IllegalArgumentException){
                // Provider may become unavailable while starting.
            }
        }
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED&&enabled(LocationManager.GPS_PROVIDER)&&!gnssRegistered){
            try{gnssRegistered=lm.registerGnssStatusCallback(gnss,handler)}
            catch(_:SecurityException){gnssRegistered=false}
        }
    }
    override fun onLocationChanged(l:Location){
        if(l.hasSpeed()&&l.accuracy<=35f&&l.speed.isFinite()&&l.speed in 0f..69.4f){
            getSharedPreferences("sonata",MODE_PRIVATE).edit().putString("home_gps_speed",(l.speed*3.6f).toString()).putLong("home_gps_time",System.currentTimeMillis()).apply()
        }

        val validation=LocationGuard.validate(l,fix,maxAccuracyMetres=100f)
        if(!validation.accepted)return
        val prev=freshFix()
        if(prev!=null&&age(prev)<10000L&&l.accuracy>prev.accuracy*2)return
        fix=Location(l);marker.position=GeoPoint(l.latitude,l.longitude);marker.setVisible(selected==null)
        marker.rotation=if(l.hasBearing())-l.bearing else 0f
        if(follow&&selected==null){if(!centered){map.controller.setZoom(if(l.accuracy>500f)13.0 else 16.0);centered=true};map.controller.setCenter(marker.position)}
        map.invalidate()
    }
    override fun onProviderEnabled(provider:String){stopGps();startGps()}
    override fun onProviderDisabled(provider:String){stopGps();startGps()}
    @Deprecated("Legacy callback") override fun onStatusChanged(provider:String?,status:Int,extras:Bundle?){}
    private fun startTrack(){
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION),91);return
        }
        try{startForegroundService(Intent(this,TrackService::class.java));selected=null;lastLoaded="";revision++;follow=true}catch(e:Exception){toast("Не вдалося запустити GPS: "+e.message)}
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==91&&hasFine())startTrack();if(requestCode==93){stopGps();if(hasLocation())startGps()else toast("Надайте дозвіл на місцеположення") }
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
        val c=MusicAccess.controller(this)?:run{musicOptions();return}
        try{when(i){0->c.transportControls.skipToPrevious();1->if(c.playbackState?.state==PlaybackState.STATE_PLAYING)c.transportControls.pause()else c.transportControls.play();2->c.transportControls.skipToNext()}}catch(_:Exception){toast("Команда недоступна")}
    }
    private fun update(){
        val p=Tracks.prefs(this)
        val connected=st.connected() && System.currentTimeMillis()-(st.n("last")?:0.0)<4000.0
        val obdSpeed=if(connected)st.n("speed")?.takeIf{it.isFinite()&&it in 0.0..250.0} else null
        val loc=freshFix();val fresh=loc!=null
        val gpsSpeed=loc?.takeIf{
            age(it) in 0L..5000L && it.accuracy<=35f &&
            (it.provider==LocationManager.GPS_PROVIDER || it.provider=="fused") &&
            it.hasSpeed() && it.speed.isFinite() && it.speed in 0f..69.4f
        }?.speed?.toDouble()?.times(3.6)
        speed.text=Store.fmt(obdSpeed?:gpsSpeed,0)
        range.text=Store.fmt(st.range(),0)
        obd.text=when{
            connected&&obdSpeed!=null->"● OBD2"
            connected->"● OBD2 · PID 010D —"
            else->"○ OBD2"
        };obd.setTextColor(if(connected)green()else muted())
        val satFix=fresh&&loc?.provider==LocationManager.GPS_PROVIDER
        status.text=if(satFix)"GPS ●" else "GPS "+usedSatellites+"/"+satelliteCount
        status.setTextColor(if(satFix)green()else muted())
        marker.setVisible(fresh&&selected==null);map.invalidate()
        summary.text=when{
            selected!=null->"Збережений трек"
            !hasLocation()->"Надати дозвіл GPS"
            !locationEnabled()->"Увімкнути геолокацію"
            fresh->(if(satFix)"GPS" else "Місцеположення")+(if(TrackService.active)" · запис" else "")+" · ±"+loc!!.accuracy.toInt()+" м"
            !hasFine()->"Потрібна точна геолокація"
            else->"Пошук GPS · "+usedSatellites+"/"+satelliteCount+" супутників"
        }
        val file=selected?:p.getString("file",null)?.let{File(Tracks.dir(this),it)}
        if(file!=null&&file.isFile&&!loading&&(file.path!=lastLoaded||file.length()!=lastSize))loadTrack(file)
        refreshNavigation()
        val lp=limitPoint;if(!limitBusy&&(lp==null||loc==null||SystemClock.elapsedRealtime()-limitTime>60000||lp.distanceToAsDouble(GeoPoint(loc.latitude,loc.longitude))>35)){signText.text="—";limitPoint=null}
        val controller=MusicAccess.controller(this);val m=controller?.metadata
        music.text=m?.getString(MediaMetadata.METADATA_KEY_TITLE)?:m?.description?.title?.toString()?:"YouTube Music"
        artist.text=m?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.let{it+" · YouTube Music"}?:m?.description?.subtitle?.toString()?:when{!MusicAccess.allowed(this)->"Натисніть, щоб надати доступ";!MusicAccess.connected()&&controller==null->"Підключення медіасесії";controller==null->"Запустіть композицію";else->"YouTube Music"}
        cover.setImageBitmap(m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)?:m?.getBitmap(MediaMetadata.METADATA_KEY_ART)?:m?.description?.iconBitmap)
        val state=controller?.playbackState;val playing=state?.state==PlaybackState.STATE_PLAYING
        play.text=if(playing)"Ⅱ" else "▶"
        val duration=m?.getLong(MediaMetadata.METADATA_KEY_DURATION)?:0L
        val pos=(state?.position?:0L)+if(playing&&state!=null&&state.lastPositionUpdateTime>0L)((SystemClock.elapsedRealtime()-state.lastPositionUpdateTime).coerceAtLeast(0L)*state.playbackSpeed).toLong() else 0L
        progress.progress=if(duration>0)(1000.0*pos/duration).toInt().coerceIn(0,1000)else 0
    }
    private fun loadTrack(f:File){
        loading=true;val rev=revision;val size=f.length()
        Thread{
            val result=runCatching{
                val segments=mutableListOf<List<GeoPoint>>();var part=mutableListOf<GeoPoint>()
                Tracks.read(f){o->if(o.optString("kind")=="point"){val lat=o.optDouble("lat");val lon=o.optDouble("lon");if(lat in -90.0..90.0&&lon in -180.0..180.0)part.add(GeoPoint(lat,lon))}else if(part.isNotEmpty()){segments.add(part);part=mutableListOf()}}
                if(part.isNotEmpty())segments.add(part);segments
            }.getOrNull()
            runOnUiThread{
                loading=false
                if(alive&&rev==revision&&result!=null){
                    map.overlays.removeAll(trackLines);trackLines.clear()
                    for(points in result){if(points.size<2)continue;val line=Polyline(map);line.setPoints(points);line.outlinePaint.color=green();line.outlinePaint.strokeWidth=dp(4).toFloat();map.overlays.add(0,line);trackLines.add(line)}
                    if(selected!=null){follow=false;result.lastOrNull()?.lastOrNull()?.let{map.controller.setZoom(15.0);map.controller.setCenter(it)}}
                    lastLoaded=f.path;lastSize=size;map.invalidate()
                }
            }
        }.start()
    }
    private fun chooseTrack(){
        val files=Tracks.list(this);if(files.isEmpty()){toast("Маршрутів ще немає");return}
        val names=files.map{f->runCatching{Instant.ofEpochMilli(f.nameWithoutExtension.toLong()).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))}.getOrDefault(f.name)}.toTypedArray()
        AlertDialog.Builder(this).setTitle("Маршрути").setItems(names){_,i->
            selected=files[i];lastLoaded="";revision++;update()
            AlertDialog.Builder(this).setTitle(names[i]).setItems(arrayOf("Переглянути на карті","Експорт GPX")){_,action->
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
}
