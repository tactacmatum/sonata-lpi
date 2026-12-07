package com.tactacmatum.sonatalpi

import android.Manifest
import android.app.*
import android.bluetooth.BluetoothManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.*
import android.text.InputType
import android.view.*
import android.widget.*
import androidx.work.*
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class MainActivity:Activity(){
    private lateinit var st:Store
    private lateinit var body:LinearLayout
    private var tab=0
    private var live:TextView?=null
    private val handler=Handler(Looper.getMainLooper())
    private val tick=object:Runnable{override fun run(){live?.text=when(tab){0->dashboard();3->diagnostic();else->""};handler.postDelayed(this,1500)}}
    private fun dp(x:Int)=(x*resources.displayMetrics.density).toInt()
    override fun onCreate(b:Bundle?){
        super.onCreate(b);st=Store(this);Store.channel(this)
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),11)
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("maintenance",ExistingPeriodicWorkPolicy.KEEP,PeriodicWorkRequestBuilder<ReminderWorker>(12,TimeUnit.HOURS).build())
        show(0)
    }
    override fun onResume(){super.onResume();handler.post(tick)}
    override fun onPause(){handler.removeCallbacks(tick);super.onPause()}
    private fun fmt(x:Double?,d:Int=1)=Store.fmt(x,d)
    private fun show(page:Int){
        tab=page;live=null
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(14),dp(10),dp(14),dp(8));setBackgroundColor(Color.parseColor("#121619"))}
        root.addView(TextView(this).apply{text="SONATA  LPI";textSize=25f;setTextColor(Color.WHITE);setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);setPadding(0,dp(6),0,dp(12))})
        val nav=HorizontalScrollView(this);val row=LinearLayout(this)
        listOf("Авто","ТО","Газ","OBD2","Опції").forEachIndexed{i,s->row.addView(Button(this).apply{text=s;isAllCaps=false;alpha=if(page==i)1f else .65f;setOnClickListener{show(i)}})}
        nav.addView(row);root.addView(nav)
        val scroll=ScrollView(this);body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(0,dp(8),0,dp(20))}
        scroll.addView(body);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));setContentView(root)
        when(page){0->home();1->maintenance();2->gas();3->obd();4->settings()}
    }
    private fun label(s:String,size:Float=16f):TextView{
        val t=TextView(this).apply{text=s;textSize=size;setTextColor(Color.parseColor("#E9EFF0"));setPadding(dp(4),dp(8),dp(4),dp(8))}
        body.addView(t);return t
    }
    private fun button(s:String,action:()->Unit){body.addView(Button(this).apply{text=s;isAllCaps=false;setOnClickListener{action()}})}
    private fun refresh(){SonataWidget.refresh(this);show(tab)}
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    private fun num(s:String)=s.trim().replace(',','.').toDoubleOrNull()?.takeIf{it.isFinite() && it>=0}
    private fun edit(title:String,fields:List<Pair<String,String>>,save:(List<String>)->Boolean){
        val l=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(4),dp(20),dp(4))}
        val inputs=fields.map{(hint,value)->EditText(this).apply{this.hint=hint;setText(value);setSingleLine(true);inputType=InputType.TYPE_CLASS_TEXT;l.addView(this)}}
        val scroll=ScrollView(this);scroll.addView(l)
        val d=AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null).create()
        d.setOnShowListener{d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{if(save(inputs.map{it.text.toString()})){d.dismiss();refresh()}else toast("Перевірте введені значення")}}
        d.show()
    }
    private fun dashboard()="Hyundai Sonata YF · 2013 · 2.0 LPI\n\n${st.status()}\n\nЗапас ходу     ${fmt(st.range(),0)} км\nЗалишок газу     ${fmt(st.fuel())} л\nСередня витрата     ${fmt(st.avg())} л/100 км\nДо ТО     ${fmt(st.dueKm(),0)} км\n\nПробіг     ${fmt(st.odo(),0)} км\nТемпература     ${fmt(st.n("temp"),0)} °C\nНапруга     ${fmt(st.n("volts"))} В\n\nПаливо й запас ходу — оцінки. Дані OBD2 при відключенні збережені, не поточні."
    private fun home(){live=label(dashboard(),19f);button("Підключити OBD2"){show(3)};button("Встановити пробіг"){odoDialog()};button("Найближче ТО"){show(1)}}
    private fun odoDialog()=edit("Поточний одометр",listOf("Пробіг (км)" to (st.odo()?.toString()?:""))){v->val x=num(v[0]);if(x==null)false else{st.number("odo",x);true}}
    private fun maintenance(){
        label("Сервісна книжка",23f)
        label("Нагадування за пробігом та датою. Інтервали встановлюються за регламентом вашого автомобіля.")
        button("Додати виконане ТО"){
            edit("Запис ТО",listOf("Робота (наприклад, мастило двигуна)" to "","Дата РРРР-ММ-ДД" to LocalDate.now().toString(),"Пробіг, км" to (st.odo()?.toString()?:""),"Інтервал, км (0 — без)" to "0","Інтервал, місяців (0 — без)" to "0","Вартість, грн" to "0","Запчастини / примітка" to "")){v->
                val date=runCatching{LocalDate.parse(v[1])}.getOrNull();val od=num(v[2]);val km=num(v[3]);val mo=v[4].toLongOrNull();val price=num(v[5])
                if(v[0].isBlank()||date==null||date>LocalDate.now()||od==null||km==null||mo==null||mo !in 0L..120L||price==null) false else{
                    st.append("service",JSONObject().put("name",v[0].trim()).put("date",date.toString()).put("odo",od).put("interval",km).put("months",mo).put("price",price).put("note",v[6]))
                    if(st.odo()==null)st.number("odo",od)
                    true
                }
            }
        }
        label("Найближче обслуговування",19f)
        st.nextServices().sortedBy{st.kmLeft(it)?:Double.MAX_VALUE}.forEach{label(it.optString("name")+" • "+st.dueText(it))}
        label("Історія",19f)
        history("service"){o->"${o.optString("date")} · ${o.optString("name")}\n${fmt(o.optDouble("odo"),0)} км · ${fmt(o.optDouble("price"),0)} грн\n${o.optString("note")}"}
    }
    private fun gas(){
        label("Газ та поїздки",23f)
        label("Балон 85 л · розрахункова місткість ${fmt(st.cap(),0)} л\nЗалишок ${fmt(st.fuel())} л · запас ${fmt(st.range(),0)} км\nСередня ${fmt(st.avg())} л/100 км")
        button("Додати заправку"){
            edit("Заправка",listOf("Літри" to "","Ціна грн/л" to "","Повна заправка? 1 = так, 0 = ні" to "0")){v->
                val l=num(v[0]);val p=num(v[1]);if(l==null||l<=0||l>85||p==null||v[2] !in listOf("0","1"))false else{st.fill(l,p,v[2]=="1");true}
            }
        }
        button("Калібрувати залишок і витрату"){
            edit("Розрахункові параметри",listOf("Залишок газу, л" to (st.fuel()?.toString()?:""),"Середня витрата, л/100 км" to (st.avg()?.toString()?:""))){v->
                val f=num(v[0]);val a=num(v[1]);if(f==null||f>st.cap()||a==null||a<=0)false else{st.number("fuel",f);st.number("avg",a);true}
            }
        }
        label("Заправки",19f)
        history("fills"){o->"${o.optString("date")} · ${fmt(o.optDouble("litres"))} л · ${fmt(o.optDouble("litres")*o.optDouble("price"),0)} грн"+if(o.optBoolean("full"))" · повна" else ""}
        label("Поїздки",19f)
        history("trips"){o->"${o.optString("date").replace('T',' ').take(16)} · ${fmt(o.optDouble("km"))} км · ${fmt(o.optDouble("fuel"))} л"}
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
        val error=if(!st.b("dtcValid")) "Не перевірено / неповна відповідь" else if(st.s("dtc").isEmpty())"Збережених DTC двигуна немає" else st.s("dtc")
        return "${st.status()}\n\nШвидкість: ${fmt(st.n("speed"),0)} км/год\nОберти: ${fmt(st.n("rpm"),0)} об/хв\nТемпература: ${fmt(st.n("temp"),0)} °C\nНапруга: ${fmt(st.n("volts"))} В\nРівень PID 012F: ${fmt(st.n("rawLevel"))}%\nПаливна витрата PID 015E: ${fmt(st.n("rate"))} л/год\n\nDTC: $error\n${decode(st.s("dtc"))}\n\n${if(st.connected())"Поточне опитування" else "Показники можуть бути застарілими"}"
    }
    private fun decode(s:String):String {
        val m=mapOf("P0300" to "Випадкові/множинні пропуски запалювання","P0301" to "Пропуски у циліндрі 1","P0302" to "Пропуски у циліндрі 2","P0303" to "Пропуски у циліндрі 3","P0304" to "Пропуски у циліндрі 4","P0171" to "Збіднена суміш","P0172" to "Збагачена суміш","P0420" to "Низька ефективність каталізатора","P0118" to "Високий сигнал датчика температури ОР","P0442" to "Малий витік системи EVAP")
        return s.split(", ").mapNotNull{m[it]?.let{d->"$it — $d"}}.joinToString("\n")
    }
    private fun obd(){
        label("Діагностика ELM327",23f);live=label(diagnostic())
        button("Підключити"){connect()}
        button("Відключити"){stopService(Intent(this,ObdService::class.java));st.flag("running",false);st.flag("connected",false);refresh()}
        button("Повторно зчитати DTC"){if(st.connected()){st.flag("scan",true);toast("Запит передано")}else toast("Спочатку підключіть OBD2")}
        button("Налаштування адаптера"){show(4)}
        label("Читання стандартних CAN PID; розширені параметри LPI потребують перевірки. Не користуйтеся під час керування.")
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
        button("Експорт резервної копії"){startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"sonata-lpi-backup.json"),51)}
        button("Імпорт резервної копії"){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE),52)}
        label("Версія 1.0.0-alpha02 · Дані локальні")
    }
    @Deprecated("Activity result API")
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data);if(result!=RESULT_OK)return
        val uri=data?.data?:return
        try{
            if(request==51){
                val json=JSONObject();st.p.all.forEach{(k,v)->if(k !in listOf("running","connected","scan","state"))json.put(k,v)}
                contentResolver.openOutputStream(uri)?.use{it.write(json.toString(2).toByteArray(Charsets.UTF_8))}?:throw java.io.IOException("Не відкрито файл");toast("Копію збережено")
            } else if(request==52){
                if(st.b("running")){toast("Спочатку відключіть OBD2");return}
                val raw=contentResolver.openInputStream(uri)?.use{it.bufferedReader().readText()}?:throw java.io.IOException("Не відкрито файл")
                val json=JSONObject(raw);val e=st.p.edit().clear()
                json.keys().forEach{k->if(k !in listOf("running","connected","scan","state"))when(val v=json.get(k)){is String->e.putString(k,v);is Boolean->e.putBoolean(k,v)}}
                e.apply();refresh();toast("Копію імпортовано")
            }
        }catch(ex:Exception){toast("Помилка: "+ex.message)}
    }
}
