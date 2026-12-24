package com.tactacmatum.sonatalpi

import android.Manifest
import android.app.*
import android.bluetooth.BluetoothManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.provider.Settings
import android.content.res.ColorStateList
import android.util.TypedValue
import android.os.*
import android.text.InputType
import android.view.*
import android.widget.*
import androidx.work.*
import org.json.JSONObject
import org.json.JSONArray
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class MainActivity:Activity(){
    private lateinit var st:Store
    private lateinit var body:LinearLayout
    private var tab=0
    private var live:TextView?=null
    private val homeValues=mutableMapOf<String,TextView>()
    private var fuelBar:ProgressBar?=null
    private var homeMusicCover:ImageView?=null
    private fun ink(id:Int)=getColor(id)
    private fun shape(color:Int,radius:Int=16)=GradientDrawable().apply{setColor(color);cornerRadius=dp(radius).toFloat()}
    private fun textView(s:String,size:Float,color:Int,bold:Boolean=false)=TextView(this).apply{text=s;textSize=size;setTextColor(color);includeFontPadding=false;if(bold)setTypeface(Typeface.DEFAULT,Typeface.BOLD)}
    private val handler=Handler(Looper.getMainLooper())
    private val tick=object:Runnable{override fun run(){if(tab==0)updateHome() else if(tab==3)live?.text=diagnostic();handler.postDelayed(this,1500)}}
    private fun dp(x:Int)=(x*resources.displayMetrics.density).toInt()
    override fun onCreate(b:Bundle?){
        super.onCreate(b);window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);st=Store(this);st.refreshAverage();Store.channel(this)
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),11)
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("maintenance",ExistingPeriodicWorkPolicy.KEEP,PeriodicWorkRequestBuilder<ReminderWorker>(12,TimeUnit.HOURS).build())
        show(intent.getIntExtra("start_tab",0).coerceIn(0,4))
    }
    override fun onResume(){super.onResume();handler.post(tick)}
    override fun onPause(){handler.removeCallbacks(tick);super.onPause()}
    private fun fmt(x:Double?,d:Int=1)=Store.fmt(x,d)
    private fun show(page:Int){
        tab=page;live=null;homeValues.clear();fuelBar=null
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(12),dp(8),dp(12),dp(6));setBackgroundColor(ink(R.color.sonata_bg))}
        val scroll=ScrollView(this).apply{isFillViewport=false;clipToPadding=false}
        body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(0,dp(4),0,dp(12))}
        scroll.addView(body);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val nav=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;background=shape(ink(R.color.sonata_card),18);setPadding(dp(2),dp(5),dp(2),dp(5))}
        val icons=listOf(R.drawable.nav_car,R.drawable.nav_fuel,R.drawable.nav_obd,R.drawable.nav_service,R.drawable.nav_map,R.drawable.nav_settings)
        val labels=listOf("Авто","Газ","OBD2","ТО","Мапа","Опції")
        val destinations=listOf(0,2,3,1,-1,4)
        labels.forEachIndexed{i,s->
            val item=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;isClickable=true;isFocusable=true;setPadding(0,dp(5),0,dp(5));setOnClickListener{if(i==4)startActivity(Intent(this@MainActivity,DriveActivity::class.java)) else show(destinations[i])}}
            val tint=if((i==4&&page==5)||(i!=4&&page==destinations[i]))ink(R.color.sonata_green) else ink(R.color.sonata_muted)
            item.addView(ImageView(this).apply{setImageResource(icons[i]);imageTintList=ColorStateList.valueOf(tint);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(23),dp(23)))
            item.addView(textView(s,12f,tint,true).apply{gravity=Gravity.CENTER;setPadding(0,dp(4),0,0)})
            nav.addView(item,LinearLayout.LayoutParams(0,-2,1f))
        }
        root.addView(nav);setContentView(root)
        window.statusBarColor=ink(R.color.sonata_bg);window.navigationBarColor=ink(R.color.sonata_bg)
        val light=(resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK)!=android.content.res.Configuration.UI_MODE_NIGHT_YES
        window.decorView.systemUiVisibility=if(light) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0
        when(page){0->home();1->maintenance();2->gas();3->obd();4->settings();5->dtcJournal();6->fillJournal()}
    }
    private fun label(s:String,size:Float=16f):TextView{
        val t=textView(s,size,ink(R.color.sonata_text)).apply{setPadding(dp(4),dp(8),dp(4),dp(8))}
        body.addView(t);return t
    }
    private fun button(s:String,action:()->Unit){
        val t=textView(s,16f,ink(R.color.sonata_text),true).apply{gravity=Gravity.CENTER_VERTICAL;minHeight=dp(48);setPadding(dp(16),dp(12),dp(16),dp(12));background=android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x2263D5A2),shape(ink(R.color.sonata_card),14),null);isClickable=true;isFocusable=true;setOnClickListener{action()}}
        body.addView(t,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})
    }
    private fun refresh(){SonataWidget.refresh(this);show(tab)}
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    private fun num(s:String)=s.trim().replace(',','.').toDoubleOrNull()?.takeIf{it.isFinite() && it>=0}
    private fun edit(title:String,fields:List<Pair<String,String>>,save:(List<String>)->Boolean){
        val l=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(4),dp(20),dp(4))}
        val inputs=fields.map{(hint,value)->
            l.addView(textView(hint,13f,ink(R.color.sonata_muted)).apply{setPadding(dp(4),dp(8),dp(4),0)})
            EditText(this).apply{this.hint=hint;setText(value);setSingleLine(true);inputType=InputType.TYPE_CLASS_TEXT;l.addView(this)}
        }
        val scroll=ScrollView(this);scroll.addView(l)
        val d=AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null).create()
        d.setOnShowListener{d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{if(save(inputs.map{it.text.toString()})){d.dismiss();refresh()}else toast("Перевірте введені значення")}}
        d.show()
    }
    private fun panel():LinearLayout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;background=shape(ink(R.color.sonata_card));setPadding(dp(14),dp(12),dp(14),dp(12))}
    private fun addPanel(v:View){body.addView(v,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(10)})}
    private fun value(k:String,size:Float=36f):TextView=textView("—",size,ink(R.color.sonata_text)).apply{typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD);setSingleLine(true);setAutoSizeTextTypeUniformWithConfiguration(20,size.toInt(),1,TypedValue.COMPLEX_UNIT_SP);homeValues[k]=this}
    private fun metric(k:String,title:String,unit:String,action:()->Unit):LinearLayout=panel().apply{
        addView(textView(title,13f,ink(R.color.sonata_muted),true))
        addView(value(k),LinearLayout.LayoutParams(-1,dp(44)))
        addView(textView(unit,12f,ink(R.color.sonata_muted)).also{homeValues[k+"Unit"]=it})
        isClickable=true;isFocusable=true;setOnClickListener{action()}
    }
    private fun pair(a:View,b:View){
        val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        row.addView(a,LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(5)})
        row.addView(b,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(5)})
        addPanel(row)
    }
    private fun home(){
        val head=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(3),dp(6),dp(3),dp(14))}
        val heading=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        heading.addView(textView("Hyundai Sonata",27f,ink(R.color.sonata_text),true))
        heading.addView(textView("YF · 2013 · 2.0 LPI",14f,ink(R.color.sonata_muted)).apply{setPadding(0,dp(3),0,dp(5))})
        heading.addView(textView("OBD2 • відключено",12f,ink(R.color.sonata_muted)).also{homeValues["status"]=it;it.setOnClickListener{show(3)}})
        head.addView(heading,LinearLayout.LayoutParams(0,-2,1f))
        head.addView(ImageView(this).apply{setImageResource(R.drawable.hyundai_launcher);contentDescription="Hyundai"},LinearLayout.LayoutParams(dp(62),dp(62)))
        addPanel(head)
        addHomeMusic()
        pair(metric("odo","Одометр","км"){odoDialog()},metric("homeSpeed","Швидкість","км/год"){show(3)})
        pair(metric("range","Запас ходу","км"){show(2)},metric("fuel","Залишок газу","л"){show(2)})
        val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=100;progressBackgroundTintList=ColorStateList.valueOf(ink(R.color.sonata_track));progressTintList=ColorStateList.valueOf(ink(R.color.sonata_green))}
        fuelBar=bar;body.addView(bar,LinearLayout.LayoutParams(-1,dp(6)).apply{bottomMargin=dp(10);marginStart=dp(4);marginEnd=dp(4)})
        pair(metric("avg","Середня витрата","л/100 км"){show(2)},metric("instant","Миттєва витрата","л/100 км"){show(3)})
        pair(metric("temp","Температура","°C"){show(3)},metric("volts","Напруга","В"){show(3)})
        val diag=panel();diag.addView(textView("Діагностика двигуна",13f,ink(R.color.sonata_muted),true));diag.addView(textView("Не перевірено",19f,ink(R.color.sonata_muted),true).also{homeValues["errors"]=it}.apply{setPadding(0,dp(6),0,0)});diag.setOnClickListener{show(3);dtcJournal()};addPanel(diag)
        val due=panel();due.addView(textView("Наступне ТО",14f,ink(R.color.sonata_muted),true));due.addView(textView("Не задано",16f,ink(R.color.sonata_text)).also{homeValues["service"]=it}.apply{setPadding(0,dp(5),0,0)});due.addView(value("due",36f),LinearLayout.LayoutParams(-1,dp(44)));due.addView(textView("км",12f,ink(R.color.sonata_muted)));due.setOnClickListener{show(1)};addPanel(due)
        label("Паливо й запас ходу — оцінки. Поза з’єднанням показані останні дані.",12f)
        val obdButton=textView("Підключення OBD2",16f,ink(R.color.sonata_green),true).apply{
            gravity=Gravity.CENTER;minHeight=dp(50);setPadding(dp(16),dp(12),dp(16),dp(12))
            background=GradientDrawable().apply{setColor(ink(R.color.sonata_card));cornerRadius=dp(14).toFloat();setStroke(dp(2),ink(R.color.sonata_green))}
            isClickable=true;isFocusable=true;setOnClickListener{show(3)}
        }
        body.addView(obdButton,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})
        updateHome()
    }
    private fun updateHome(){
        fun set(k:String,v:Double?,d:Int=1){homeValues[k]?.text=fmt(v,d)}
        set("odo",st.odo(),0);set("range",st.range(),0)
        val obdFresh=st.connected() && System.currentTimeMillis()-(st.n("last")?:0.0)<4000.0
        val obdSpeed=if(obdFresh)st.n("speed")?.takeIf{it.isFinite()&&it in 0.0..250.0}else null
        val gpsPrefs=getSharedPreferences("sonata",MODE_PRIVATE)
        val gpsTime=gpsPrefs.getLong("home_gps_time",0L)
        val gpsSpeed=gpsPrefs.getString("home_gps_speed",null)?.toDoubleOrNull()?.takeIf{it.isFinite()&&it in 0.0..250.0&&System.currentTimeMillis()-gpsTime in 0L..5000L}
        set("homeSpeed",obdSpeed?:gpsSpeed,0)
        homeValues["homeSpeedUnit"]?.text=if(obdSpeed!=null)"км/год · OBD2" else if(gpsSpeed!=null)"км/год · GPS" else "км/год · немає даних"
        updateHomeMusic();set("fuel",st.fuel());set("avg",st.avg());set("temp",st.n("temp"),0);set("volts",st.n("volts"))
        val speed=st.n("speed");val rate=st.n("rate")
        val hourly=speed!=null&&speed<3.0
        set("instant",if(st.connected()&&speed!=null&&rate!=null)if(hourly)rate else rate*100/speed else null,if(hourly)2 else 1)
        homeValues["instantUnit"]?.text=(if(hourly)"л/год" else "л/100 км")+(if(st.s("rateSource")=="map")" · оцінка" else "")
        homeValues["avgUnit"]?.text="л/100 км · "+st.averageSource()
        homeValues["fuelUnit"]?.text="л · розрахунок"
        val percent=st.fuel()?.let{100*it/st.cap()};val gasColor=when{percent==null->ink(R.color.sonata_muted);percent<10->ink(R.color.sonata_red);percent<25->ink(R.color.sonata_amber);else->ink(R.color.sonata_green)}
        fuelBar?.progress=(percent?:0.0).toInt();fuelBar?.progressTintList=ColorStateList.valueOf(gasColor)
        homeValues["status"]?.apply{text=if(st.connected())"● OBD2 підключено" else "○ OBD2 офлайн · останні дані";setTextColor(if(st.connected())ink(R.color.sonata_green) else ink(R.color.sonata_muted))}
        val valid=st.dtcValid("03");val codes=st.allCodes();val error=codes.isNotEmpty()
        homeValues["errors"]?.apply{text=if(error)"Виявлено: "+codes.joinToString(", ") else if(!valid)"Помилки не перевірено" else "Збережених кодів немає";setTextColor(if(error)ink(R.color.sonata_red) else if(!valid)ink(R.color.sonata_muted) else ink(R.color.sonata_green))}
        val due=st.dueKm();set("due",due,0)
        val next=st.nextServices().filter{st.kmLeft(it)!=null}.minByOrNull{st.kmLeft(it)?:Double.MAX_VALUE}
        homeValues["service"]?.text=next?.optString("name")?:"Не задано"
        homeValues["due"]?.setTextColor(if(due!=null&&due<=0)ink(R.color.sonata_red) else if(due!=null&&due<1000)ink(R.color.sonata_amber) else ink(R.color.sonata_text))
    }
    private fun addHomeMusic(){
        val card=panel()
        val top=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        val cover=ImageView(this).apply{
            scaleType=ImageView.ScaleType.CENTER_CROP;contentDescription="Обкладинка YouTube Music"
            background=GradientDrawable().apply{setColor(ink(R.color.sonata_green));cornerRadius=dp(10).toFloat()}
            setImageResource(android.R.drawable.ic_media_play)
        }
        homeMusicCover=cover
        top.addView(cover,LinearLayout.LayoutParams(dp(54),dp(54)))
        val labels=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(10),0,0,0)}
        labels.addView(textView("YouTube Music",15f,ink(R.color.sonata_text),true).also{homeValues["musicTitle"]=it})
        labels.addView(textView("Немає активної композиції",12f,ink(R.color.sonata_muted)).also{homeValues["musicArtist"]=it}.apply{setPadding(0,dp(4),0,0)})
        top.addView(labels,LinearLayout.LayoutParams(0,-2,1f))
        top.setOnClickListener{musicOptions()};cover.setOnClickListener{musicOptions()}
        card.addView(top)
        val controls=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER;setPadding(0,dp(5),0,0)}
        fun musicButton(label:String,action:()->Unit):TextView=textView(label,22f,ink(R.color.sonata_text),true).apply{
            gravity=Gravity.CENTER;minHeight=dp(42);isClickable=true;isFocusable=true;setOnClickListener{action()}
        }
        controls.addView(musicButton("◀|"){musicControl(0)},LinearLayout.LayoutParams(0,-2,1f))
        controls.addView(musicButton("▶"){musicControl(1)}.also{homeValues["musicPlay"]=it},LinearLayout.LayoutParams(0,-2,1f))
        controls.addView(musicButton("|▶"){musicControl(2)},LinearLayout.LayoutParams(0,-2,1f))
        card.addView(controls);addPanel(card)
    }
    private fun updateHomeMusic(){
        val controller=MusicAccess.controller(this);val metadata=controller?.metadata
        homeValues["musicTitle"]?.text=metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?:metadata?.description?.title?.toString()?:"YouTube Music"
        homeValues["musicArtist"]?.text=metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?:metadata?.description?.subtitle?.toString()
            ?:if(!MusicAccess.allowed(this))"Натисніть, щоб надати доступ" else if(controller==null)"Запустіть композицію" else "YouTube Music"
        homeMusicCover?.setImageBitmap(metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?:metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)?:metadata?.description?.iconBitmap)
        val playing=controller?.playbackState?.state==PlaybackState.STATE_PLAYING
        homeValues["musicPlay"]?.text=if(playing)"Ⅱ" else "▶"
    }
    private fun musicControl(action:Int){
        val controller=MusicAccess.controller(this)
        if(controller==null){musicOptions();return}
        try{
            when(action){
                0->controller.transportControls.skipToPrevious()
                1->if(controller.playbackState?.state==PlaybackState.STATE_PLAYING)controller.transportControls.pause() else controller.transportControls.play()
                2->controller.transportControls.skipToNext()
            }
            handler.postDelayed({if(tab==0)updateHomeMusic()},250)
        }catch(_:Exception){toast("Команда YouTube Music недоступна")}
    }
    private fun musicOptions(){
        if(!MusicAccess.allowed(this)){
            AlertDialog.Builder(this).setTitle("Доступ до YouTube Music")
                .setMessage("Для назви треку, обкладинки та керування потрібен системний доступ до сповіщень Sonata LPI. Використовується лише медіасесія YouTube Music.")
                .setNegativeButton("Скасувати",null)
                .setPositiveButton("Надати доступ"){_,_->startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))}.show()
        }else{
            MusicAccess.reconnect(this)
            AlertDialog.Builder(this).setTitle("YouTube Music")
                .setItems(arrayOf("Оновити підключення","Відкрити YouTube Music","Дозволи медіа")){_,i->when(i){
                    0->{MusicAccess.reconnect(this);updateHomeMusic();if(MusicAccess.controller(this)==null)toast("Запустіть композицію в YouTube Music")}
                    1->{val launch=packageManager.getLaunchIntentForPackage("com.google.android.apps.youtube.music");if(launch!=null)startActivity(launch)else toast("Встановіть YouTube Music")}
                    2->startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }}.show()
        }
    }
    private fun odoDialog()=edit("Поточний одометр",listOf("Пробіг (км)" to (st.odo()?.toString()?:""))){v->val x=num(v[0]);if(x==null)false else{st.number("odo",x);true}}
    private fun maintenance(){
        label("Сервісна книжка",23f)
        label("Нагадування за пробігом та датою. Інтервали встановлюються за регламентом вашого автомобіля.")
        button("Додати виконане ТО"){serviceEditor()}
        val allEntries=ServicePlan.build(st.serviceRows())
        label("Остання заміна мастила та фільтрів",19f)
        val lastChanges=panel()
        val changeIds=listOf("oil","air","cabin","lpgfilter")
        for(id in changeIds){
            val entry=allEntries.firstOrNull{it.rule?.id==id}?:continue
            val last=entry.last
            val date=last?.optString("date")?.let{raw->
                runCatching{LocalDate.parse(raw).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))}.getOrDefault(raw)
            }
            val odo=last?.optDouble("odo")?.takeIf{it.isFinite()&&it>=0}
            val item=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(0,dp(7),0,dp(7))}
            item.addView(textView(entry.title,15f,ink(R.color.sonata_text),true))
            item.addView(textView(if(last==null)"Дата — · Пробіг —" else (date?:"—")+" · "+fmt(odo,0)+" км",16f,ink(if(last==null)R.color.sonata_muted else R.color.sonata_green)))
            item.setOnClickListener{serviceEditor(entry.rule)}
            lastChanges.addView(item)
        }
        addPanel(lastChanges)
        label("План наступного ТО",21f)
        val entries=allEntries.sortedWith(compareBy<ServicePlan.Entry>{it.urgency(st.odo())}.thenBy{it.kmLeft(st.odo())?:Double.MAX_VALUE}.thenBy{it.daysLeft()?:Long.MAX_VALUE})
        val current=st.odo()
        val lastOdo=st.serviceRows().mapNotNull{it.optDouble("odo").takeIf{v->v.isFinite()&&v>=0}}.maxOrNull()
        if(current!=null&&lastOdo!=null&&current<lastOdo)label("Увага: поточний пробіг менший за пробіг в історії ТО. Уточніть одометр; залишок км для таких записів не розраховується.",14f)
        label("Орієнтовний план YF 2.0 LPI. Мастило та масляний фільтр — 10 000 км або 12 місяців. Огляди не означають обов’язкової заміни.",13f)
        for(e in entries){
            val card=panel()
            val urgency=e.urgency(current)
            val color=ink(when(urgency){0->R.color.sonata_red;1->R.color.sonata_amber;2->R.color.sonata_muted;else->R.color.sonata_green})
            card.addView(textView(e.title,17f,ink(R.color.sonata_text),true))
            val status=when(urgency){0->"Термін настав";1->"Незабаром";2->"Уточнити історію";else->"Заплановано"}
            card.addView(textView(status,15f,color,true).apply{setPadding(0,dp(5),0,dp(3))})
            val interval=listOfNotNull(e.km.takeIf{it>0}?.let{fmt(it,0)+" км"},e.months.takeIf{it>0}?.let{"$it міс."}).joinToString(" або ")
            card.addView(textView((if(e.custom)"Власний інтервал: " else "Орієнтир: ")+interval,13f,ink(R.color.sonata_muted)))
            val last=e.last
            if(last!=null){
                val lastDate=runCatching{LocalDate.parse(last.optString("date")).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))}.getOrDefault(last.optString("date"))
                val lastLabel=if(e.rule?.inspection==true)"Останній огляд" else if(e.rule?.id in listOf("oil","air","cabin","lpgfilter","plugs","coolant","brakefluid"))"Остання заміна" else "Останнє ТО"
                card.addView(textView(lastLabel+": "+lastDate+" · "+fmt(last.optDouble("odo"),0)+" км",14f,ink(R.color.sonata_muted)))
                val due=listOfNotNull(e.nextKm()?.let{"до "+fmt(it,0)+" км"},e.nextDate()?.let{"до "+it.toString()}).joinToString(" або ")
                val left=listOfNotNull(e.kmLeft(current)?.let{if(it<0)"прострочено "+fmt(-it,0)+" км" else "залишилось "+fmt(it,0)+" км"},e.daysLeft()?.let{if(it<0)"прострочено "+(-it)+" дн." else "залишилось "+it+" дн."}).joinToString(" · ")
                card.addView(textView(due,16f,color,true))
                if(left.isNotBlank())card.addView(textView(left,13f,color))
            }else card.addView(textView("Немає підтвердженого запису. Уточніть дату й пробіг останньої роботи або огляду.",13f,ink(R.color.sonata_muted)))
            if(e.rule!=null){
                val action=textView(if(e.rule.inspection)"Записати огляд" else "Записати виконання",15f,ink(R.color.sonata_green),true).apply{setPadding(0,dp(10),0,dp(2));setOnClickListener{serviceEditor(e.rule)}}
                card.addView(action)
            }
            addPanel(card)
        }
        label("Мастило АКПП — уточніть тип коробки та умови експлуатації; інтервал можна задати вручну. Колодки замінюють за станом.",13f)
        val sources=textView("Джерела регламенту YF LPG",13f,ink(R.color.sonata_green)).apply{setPadding(dp(4),dp(8),dp(4),dp(8));setOnClickListener{startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://charok.page/maintenance/hyundai/sonata-yf")))}}
        body.addView(sources)
        label("Історія",19f)
        history("service"){o->
            val breakdown=if(o.has("partsCost")&&o.has("laborCost"))"\nЗапчастини: ${fmt(o.optDouble("partsCost"),2)} грн · Робота: ${fmt(o.optDouble("laborCost"),2)} грн" else ""
            "${o.optString("date")} · ${o.optString("name")}\n${fmt(o.optDouble("odo"),0)} км · Сума: ${fmt(o.optDouble("price"),2)} грн"+breakdown+"\n"+o.optString("note")
        }
    }
    private fun serviceEditor(rule:ServicePlan.Rule?=null){
        val l=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(4),dp(20),dp(8))}
        fun field(title:String,value:String="",numeric:Boolean=false):EditText{
            l.addView(textView(title,13f,ink(R.color.sonata_muted)).apply{setPadding(dp(4),dp(8),dp(4),0)})
            return EditText(this).apply{hint=title;setText(value);setSingleLine(true);inputType=if(numeric)InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else InputType.TYPE_CLASS_TEXT;l.addView(this)}
        }
        val name=field("Назва ТО",rule?.title?:"")
        val date=field("Дата (РРРР-ММ-ДД)",LocalDate.now().toString())
        val od=field("Пробіг, км",st.odo()?.let{fmt(it,0)}?:"",true)
        val km=field("Інтервал ТО, км (0 — без нагадування)",rule?.km?.toString()?:"0",true)
        val months=field("Інтервал ТО, місяців (0 — без нагадування)",rule?.months?.toString()?:"0",true)
        val parts=field("Запчастини, грн","0",true)
        val labor=field("Робота, грн","0",true)
        val total=textView("Сума: 0,00 грн",22f,ink(R.color.sonata_green),true).apply{setPadding(dp(4),dp(12),dp(4),dp(8))};l.addView(total)
        val note=field("Запчастини / примітка")
        val watcher=object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){
                val p=num(parts.text.toString());val w=num(labor.text.toString())
                total.text=if(p!=null&&w!=null)"Сума: ${fmt(p+w,2)} грн" else "Сума: —"
            }
            override fun afterTextChanged(s:android.text.Editable?){}
        }
        parts.addTextChangedListener(watcher);labor.addTextChangedListener(watcher)
        val scroll=ScrollView(this);scroll.addView(l)
        val dialog=AlertDialog.Builder(this).setTitle("Запис ТО").setView(scroll).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null).create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val day=runCatching{LocalDate.parse(date.text.toString().trim())}.getOrNull();val mileage=num(od.text.toString());val interval=num(km.text.toString());val mo=months.text.toString().trim().toLongOrNull()
            val p=num(parts.text.toString());val w=num(labor.text.toString())
            if(name.text.isBlank()||day==null||day>LocalDate.now()||mileage==null||interval==null||mo==null||mo !in 0L..120L||p==null||w==null||!(p+w).isFinite()){toast("Перевірте введені значення");return@setOnClickListener}
            st.append("service",JSONObject().put("name",name.text.toString().trim()).put("date",day.toString()).put("odo",mileage).put("interval",interval).put("months",mo).put("partsCost",p).put("laborCost",w).put("price",p+w).put("note",note.text.toString()).apply{if(rule!=null&&name.text.toString().trim()==rule.title)put("planId",rule.id)})
            if(st.odo()==null)st.number("odo",mileage)
            dialog.dismiss();refresh()
        }}
        dialog.show()
    }
    private fun importService(raw:String){
        val obj=JSONObject(raw)
        val rows=when(val value=obj.opt("service")){is JSONArray->value;is String->JSONArray(value);else->throw IllegalArgumentException("Файл не містить журналу ТО")}
        val valid=mutableListOf<JSONObject>()
        for(i in 0 until rows.length()){
            val o=rows.getJSONObject(i)
            val day=LocalDate.parse(o.getString("date"))
            require(o.optString("name").isNotBlank()&&day<=LocalDate.now())
            require(o.optDouble("odo").let{it.isFinite()&&it>=0})
            require(o.optDouble("price").let{it.isFinite()&&it>=0})
            require(o.optDouble("interval",0.0).let{it.isFinite()&&it>=0})
            require(o.optLong("months",0) in 0L..120L)
            if(o.has("partsCost")||o.has("laborCost")){
                val p=o.getDouble("partsCost");val w=o.getDouble("laborCost")
                require(p.isFinite()&&w.isFinite()&&p>=0&&w>=0&&(p+w).isFinite())
                o.put("price",p+w)
            }
            valid.add(o)
        }
        AlertDialog.Builder(this).setTitle("Імпорт журналу ТО").setMessage("Записів у файлі: "+valid.size+". Наявні записи не видаляються; однакові записи пропускаються.")
            .setNegativeButton("Скасувати",null).setPositiveButton("Об’єднати"){_,_->
                val count=st.mergeService(valid);refresh();toast("Додано записів: "+count)
            }.show()
    }
    private fun gas(){
        label("Газ та поїздки",23f)
        label("Балон 85 л · розрахункова місткість ${fmt(st.cap(),0)} л\nЗалишок ${fmt(st.fuel())} л · запас ${fmt(st.range(),0)} км\nСередня ${fmt(st.avg())} л/100 км")
        button("Додати заправку"){addFill()}
        button("Калібрувати залишок і витрату"){
            edit("Розрахункові параметри",listOf("Залишок газу, л" to (st.fuel()?.toString()?:""),"Середня витрата, л/100 км" to (st.avg()?.toString()?:""))){v->
                val f=num(v[0]);val a=num(v[1]);if(f==null||f>st.cap()||a==null||a<=0)false else{st.number("fuel",f);st.number("avg",a);st.put("avgSource","manual");st.refreshAverage();true}
            }
        }
        label(if(st.measuredAverage()!=null)"Середня витрата: за завершеними циклами повних заправок" else "Для фактичної середньої витрати потрібні дві повні заправки з пробігом. Часткові між ними враховуються.",14f)
        label("Середня за поїздку (оцінка OBD2): "+fmt(st.tripAverage())+" л/100 км")
        button("Коефіцієнт калібрування LPG"){edit("Коефіцієнт MAP",listOf("Коефіцієнт (0,3–3,0)" to st.lpgFactor().toString())){v->val f=num(v[0]);if(f==null||f !in .3..3.0)false else{st.number("lpgFactor",f);true}}}
        button("Журнал заправок"){fillJournal()}
        label("Поїздки",19f)
        history("trips"){o->"${o.optString("date").replace('T',' ').take(16)} · ${fmt(o.optDouble("km"))} км · ${fmt(o.optDouble("fuel"))} л"}
    }
    private fun addFill(){
        edit("Заправка",listOf("Літри" to "","Пробіг на одометрі, км" to (st.odo()?.let{fmt(it,0)}?:""),"Ціна грн/л" to "","Повна заправка? 1 = так, 0 = ні" to "0","АЗС (необов’язково)" to "","Примітка (необов’язково)" to "")){v->
            val l=num(v[0]);val od=num(v[1]);val price=num(v[2])
            if(l==null||l<=0||l>85||price==null||price<0||v[3] !in listOf("0","1")||od==null)false
            else{st.fill(l,price,v[3]=="1",v[4].trim(),v[5].trim(),od);true}
        }
    }
    private fun fillJournal(){
        tab=6;live=null;body.removeAllViews()
        label("Журнал заправок",25f)
        button("Назад до газу"){show(2)}
        button("Додати заправку"){addFill()}
        val a=st.rows("fills")
        var litres=0.0;var cost=0.0;var monthLitres=0.0;var monthCost=0.0
        val month=java.time.YearMonth.now().toString()
        for(i in 0 until a.length()){
            val o=a.optJSONObject(i)?:continue
            val l=o.optDouble("litres",0.0);val sum=l*o.optDouble("price",0.0)
            litres+=l;cost+=sum
            if(o.optString("date").startsWith(month)){monthLitres+=l;monthCost+=sum}
        }
        label("Цього місяця: ${fmt(monthLitres)} л · ${fmt(monthCost,2)} грн")
        label("Усього: ${a.length()} заправок · ${fmt(litres)} л · ${fmt(cost,2)} грн")
        if(litres>0)label("Середня ціна: ${fmt(cost/litres,2)} грн/л")
        if(a.length()==0)label("Поки немає заправок")
        for(i in a.length()-1 downTo 0){
            val o=a.optJSONObject(i)?:continue
            val c=panel()
            val date=runCatching{java.time.LocalDate.parse(o.optString("date")).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))}.getOrDefault(o.optString("date"))
            c.addView(textView(date+" · "+o.optString("station").ifBlank{"АЗС не вказано"},17f,ink(R.color.sonata_text),true))
            val l=o.optDouble("litres");val price=o.optDouble("price")
            c.addView(textView("${fmt(l)} л     ${fmt(l*price,2)} грн",23f,ink(R.color.sonata_green),true))
            c.addView(textView("${fmt(price,2)} грн/л · "+if(o.optBoolean("full"))"Повна заправка" else "Часткова заправка",14f,ink(R.color.sonata_muted)))
            val od=o.optDouble("odo").takeIf{it.isFinite()&&it>=0}
            val previous=if(i>0)a.optJSONObject(i-1)?.optDouble("odo")?.takeIf{it.isFinite()&&it>=0}else null
            val km=if(od!=null&&previous!=null&&od>=previous)od-previous else null
            c.addView(textView("Пробіг: ${fmt(od,0)} км · Від заправки: ${fmt(km,0)} км",14f,ink(R.color.sonata_muted)))
            if(o.optBoolean("full")&&od!=null){
                var used=l
                for(j in i-1 downTo 0){
                    val old=a.optJSONObject(j)?:break
                    if(old.optBoolean("full")){
                        val oldOdo=old.optDouble("odo")
                        if(oldOdo.isFinite()&&oldOdo>=0&&od>oldOdo&&used.isFinite()&&used>0)c.addView(textView("Від повної до повної: ${fmt(od-oldOdo,0)} км · ${fmt(used*100/(od-oldOdo))} л/100 км",14f,ink(R.color.sonata_muted)))
                        break
                    }
                    val added=old.optDouble("litres");if(!added.isFinite()||added<=0)break
                    used+=added
                }
            }
            if(o.optString("note").isNotBlank())c.addView(textView(o.optString("note"),14f,ink(R.color.sonata_text)))
            addPanel(c)
            c.setOnLongClickListener{
                AlertDialog.Builder(this).setMessage("Видалити запис? Розрахунковий залишок газу автоматично не зміниться.").setNegativeButton("Ні",null).setPositiveButton("Так"){_,_->st.delete("fills",i);fillJournal()}.show();true
            }
        }
    }
    private fun history(key:String,format:(JSONObject)->String){
        val a=st.rows(key);if(a.length()==0)label("Немає записів")
        for(i in a.length()-1 downTo maxOf(0,a.length()-100)){
            val o=a.optJSONObject(i)?:continue
            val t=label(format(o));t.setOnLongClickListener{
                AlertDialog.Builder(this).setMessage("Видалити запис?").setNegativeButton("Ні",null).setPositiveButton("Так"){_,_->st.delete(key,i);refresh()}.show();true
            }
        }
    }
    private fun diagnostic():String {
        val result=Dtc.modes.joinToString("\n\n"){mode->
            val codes=st.currentCodes(mode)
            Dtc.name(mode)+" · "+mode+": "+if(!st.dtcValid(mode))"немає підтвердженої відповіді" else if(codes.isEmpty())"кодів немає" else codes.joinToString("\n","\n"){it+" — "+Dtc.explain(it)}
        }
        return "${st.status()}\n\n$result\n\nШвидкість: ${fmt(st.n("speed"),0)} км/год\nОберти: ${fmt(st.n("rpm"),0)} об/хв\nТемпература: ${fmt(st.n("temp"),0)} °C\nНапруга: ${fmt(st.n("volts"))} В\nРівень PID 012F: ${fmt(st.n("rawLevel"))}%\nПаливна витрата PID 015E: ${fmt(st.n("rawRate"))} л/год\nMAP: ${fmt(st.n("mapKpa"))} кПа · IAT: ${fmt(st.n("iatC"))} °C\nВитрата LPG: ${fmt(st.n("rate"),2)} л/год · ${st.s("rateSource","—")}\n\n${if(st.connected())"Поточне опитування" else "Останні отримані дані"}\n\n${st.s("dtc_clear_result")}"
    }
    private fun dtcDate(ms:Long):String=if(ms<=0)"—" else java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"))
    private fun dtcJournal(){
        tab=5;live=null;body.removeAllViews()
        label("Журнал помилок OBD2",25f)
        button("Назад до OBD2"){show(3)}
        label("Збережені, очікувані та постійні коди. Історія зберігається після скидання. Статус «не виявлено» не означає підтверджений ремонт.",14f)
        button("Оновити журнал"){dtcJournal()}
        val a=st.rows("dtc_history")
        if(a.length()==0)label("Поки немає записів")
        for(i in a.length()-1 downTo maxOf(0,a.length()-200)){
            val o=a.optJSONObject(i)?:continue
            val code=o.optString("code");val mode=o.optString("mode");val present=o.optBoolean("present")
            val card=panel()
            card.addView(textView(code,29f,ink(if(present)R.color.sonata_red else R.color.sonata_muted),true))
            val status=if(!present)"Не виявлено повторним скануванням" else if(!st.connected()||!st.dtcValid(mode))"Була виявлена · поточний стан невідомий" else "Виявлена"
            card.addView(textView(Dtc.name(mode)+" • "+status,13f,ink(R.color.sonata_muted)).apply{setPadding(0,dp(4),0,dp(6))})
            card.addView(textView(Dtc.explain(code),17f,ink(R.color.sonata_text),true))
            card.addView(textView("Вперше: "+dtcDate(o.optLong("first"))+"\nОстаннє виявлення: "+dtcDate(o.optLong("last"))+(if(o.has("ended"))"\nНе виявлено: "+dtcDate(o.optLong("ended")) else "")+(if(o.has("odo"))"\nПробіг: "+fmt(o.optDouble("odo"),0)+" км" else ""),13f,ink(R.color.sonata_muted)).apply{setPadding(0,dp(8),0,dp(8))})
            card.addView(textView(Dtc.advice(code),14f,ink(R.color.sonata_text)))
            addPanel(card)
        }
        label("Історія скидань",19f)
        val events=st.rows("dtc_events")
        if(events.length()==0)label("Скидань не було")
        for(i in events.length()-1 downTo maxOf(0,events.length()-100)){
            val o=events.optJSONObject(i)?:continue
            label(dtcDate(o.optLong("time"))+"\n"+o.optString("message"),14f)
        }
    }
    private fun confirmClear(){
        if(!st.connected()){toast("Підключіть ELM327 та увімкніть запалювання");return}
        AlertDialog.Builder(this).setTitle("Скинути коди OBD2?")
            .setMessage("Лише на припаркованому автомобілі: двигун вимкнений, запалювання увімкнене. Команда 04 очищає збережені та очікувані коди всіх блоків, які підтримують стандартне OBD2, стоп-кадр і готовність моніторів. Постійні коди можуть залишитися. Це не усуває несправність. Журнал у застосунку збережеться.")
            .setNegativeButton("Скасувати",null)
            .setPositiveButton("Скинути"){_,_->
                if(!st.connected()){toast("Зв’язок втрачено");return@setPositiveButton}
                try{startService(Intent(this,ObdService::class.java).setAction("CLEAR_DTC"));toast("Запит передано. Дочекайтесь результату в OBD2.")}catch(e:Exception){toast("Не вдалося передати запит")}
            }.show()
    }
    private fun pidReport(){
        val ids=listOf("00","20","40","60","0B","0C","0D","0F","10","03","44","51","2F","5E")
        val report="Sonata YF 2.0 LPI · діагностика PID\nПротокол: "+st.s("pid_protocol","—")+"\n"+ids.joinToString("\n"){id->"01"+id+": "+st.s("pid_01"+id+"_reply","ще не опитано").replace('\r',' ').replace('\n',' ')}
        AlertDialog.Builder(this).setTitle("Відповіді ELM327").setMessage(report)
            .setNeutralButton("Копіювати"){_,_->getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("LPG PID",report));toast("Звіт скопійовано")}
            .setPositiveButton("Закрити",null).show()
    }
    private fun obd(){
        label("Діагностика ELM327",23f)
        button("Журнал помилок"){dtcJournal()}
        button("Повторно зчитати DTC"){if(st.connected()){st.flag("scan",true);toast("Запит передано")}else toast("Спочатку підключіть OBD2")}
        button("Скинути помилки OBD2"){confirmClear()}
        live=label(diagnostic())
        button("Звіт підтримки PID LPG"){pidReport()}
        button("Підключити"){connect()}
        button("Відключити"){stopService(Intent(this,ObdService::class.java));st.flag("running",false);st.flag("connected",false);refresh()}
        button("Налаштування адаптера"){show(4)}
        label("Стандартні коди CAN; специфічні блоки Hyundai LPI потребують окремої перевірки. Не користуйтеся під час керування.")
    }
    private fun btPermission():Boolean{
        if(Build.VERSION.SDK_INT>=31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT),12);return false};return true
    }
    private fun chooseBt(){
        if(!btPermission())return
        if(Build.VERSION.SDK_INT>=31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)return
        try{
            val devices=getSystemService(BluetoothManager::class.java).adapter?.bondedDevices?.toList()?:emptyList()
            if(devices.isEmpty()){toast("Спочатку спарте ELM327 у налаштуваннях Bluetooth");return}
            AlertDialog.Builder(this).setTitle("Спарені адаптери").setItems(devices.map{(it.name?:"Bluetooth")+" · "+it.address}.toTypedArray()){_,i->st.put("mac",devices[i].address);st.put("transport","bt");refresh()}.show()
        }catch(e:SecurityException){toast("Надайте дозвіл Bluetooth у налаштуваннях")}
        catch(e:Exception){toast(e.message?:"Bluetooth недоступний")}
    }
    private fun connect(){
        if(st.s("transport","bt")=="bt"){if(!btPermission())return;if(st.s("mac").isEmpty()){chooseBt();return}}
        try{startForegroundService(Intent(this,ObdService::class.java));toast("Запущено підключення")}catch(e:Exception){toast(e.message?:"Не вдалося підключитися")}
    }
    private fun settings(){
        label("Налаштування",23f)
        label("Адаптер: "+if(st.s("transport","bt")=="bt")"Bluetooth Classic · "+st.s("mac","не вибрано") else "Wi-Fi · "+st.s("host")+":"+st.s("port"))
        button("Bluetooth ELM327"){chooseBt()}
        button("Wi-Fi ELM327"){
            edit("Wi-Fi TCP",listOf("IP або ім’я хоста" to st.s("host","192.168.0.10"),"Порт" to st.s("port","35000"))){v->
                val port=v[1].toIntOrNull();if(v[0].isBlank()||port==null||port !in 1..65535)false else{st.put("host",v[0].trim());st.put("port",port.toString());st.put("transport","wifi");true}
            }
        }
        label("Для Wi-Fi спочатку з’єднайте телефон з мережею адаптера. Після зміни транспорту перепідключіть OBD2.")
        button("Розрахункова місткість балона"){
            edit("Місткість",listOf("Літри (не більше 85)" to st.cap().toString())){v->val n=num(v[0]);if(n==null||n<=0||n>85)false else{st.number("capacity",n);true}}
        }
        fun check(text:String,key:String){body.addView(CheckBox(this).apply{this.text=text;isChecked=st.b(key);setOnCheckedChangeListener{_,v->st.flag(key,v)}})}
        check("Використовувати PID рівня 012F після калібрування", "trustLevel")
        check("Використовувати PID 015E як витрату LPG після перевірки", "trustRate")
        label("Увімкніть ці параметри тільки після перевірки, що ЕБУ передає коректні дані саме LPG. Без них використовуються заправки та середня витрата.")
        button("Змінити пробіг"){odoDialog()}
        button("Експорт усіх даних"){startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"sonata-lpi-backup.json"),51)}
        button("Імпорт усіх даних"){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE),52)}
        label("Версія 1.0.0-alpha12 · Дані локальні")
    }
    @Deprecated("Activity result API")
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data);if(result!=RESULT_OK)return
        val uri=data?.data?:return
        try{
            if(request==61){
                val json=JSONObject().put("format","sonata-service").put("version",1).put("service",st.rows("service"))
                contentResolver.openOutputStream(uri)?.use{it.write(json.toString(2).toByteArray(Charsets.UTF_8))}?:throw java.io.IOException("Не відкрито файл")
                toast("Журнал ТО експортовано")
            } else if(request==62){
                val raw=contentResolver.openInputStream(uri)?.use{input->
                    val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192)
                    while(true){val n=input.read(buf);if(n<0)break;if(out.size()+n>5*1024*1024)throw java.io.IOException("Файл завеликий");out.write(buf,0,n)}
                    out.toString("UTF-8")
                }?:throw java.io.IOException("Не відкрито файл")
                importService(raw)
            } else if(request==51){
                val json=Backup.export(st)
                contentResolver.openOutputStream(uri)?.use{it.write(json.toString(2).toByteArray(Charsets.UTF_8))}?:throw java.io.IOException("Не відкрито файл")
                toast("Усі дані експортовано")
            } else if(request==52){
                if(st.b("running")||TrackService.active){toast("Зупиніть OBD2 та запис маршруту перед імпортом");return}
                val raw=contentResolver.openInputStream(uri)?.use{input->
                    val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192)
                    while(true){val n=input.read(buf);if(n<0)break;if(out.size()+n>20*1024*1024)throw java.io.IOException("Файл завеликий");out.write(buf,0,n)}
                    out.toString("UTF-8")
                }?:throw java.io.IOException("Не відкрито файл")
                val json=Backup.decode(raw)
                fun restore(replace:Boolean){
                    if(st.b("running")||TrackService.active){toast("Зупиніть OBD2 та запис маршруту");return}
                    Backup.restore(st,json,replace);refresh();toast("Дані імпортовано")
                }
                AlertDialog.Builder(this).setTitle("Імпорт усіх даних").setMessage("Об’єднати — зберегти наявні записи та налаштування. Замінити — перезаписати лише розділи, присутні у файлі.")
                    .setNegativeButton("Скасувати",null).setPositiveButton("Об’єднати"){_,_->restore(false)}
                    .setNeutralButton("Замінити"){_,_->AlertDialog.Builder(this).setTitle("Замінити наявні дані?").setNegativeButton("Ні",null).setPositiveButton("Так"){_,_->restore(true)}.show()}.show()
            }
        }catch(ex:Exception){toast("Помилка: "+ex.message)}
    }
}
