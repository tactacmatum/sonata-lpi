package com.tactacmatum.sonatalpi

import android.app.*
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.os.IBinder
import android.os.SystemClock
import java.io.*
import java.net.*
import java.util.UUID
import org.json.JSONObject
import java.time.LocalDateTime
import kotlin.concurrent.thread

class ObdService:Service() {
    @Volatile private var running=false
    @Volatile private var link:Closeable?=null
    private lateinit var st:Store
    private var worker:Thread?=null
    private val clearRequested=java.util.concurrent.atomic.AtomicLong(0)
    override fun onBind(i:Intent?):IBinder?=null
    override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int {
        if(i?.action=="STOP"){ stopSelf(); return START_NOT_STICKY }
        if(i?.action=="CLEAR_DTC"){
            if(running && ::st.isInitialized && st.connected())clearRequested.set(SystemClock.elapsedRealtime())
            else if(::st.isInitialized)st.clearEvent("Скидання не виконано: немає зв’язку")
            if(!running)stopSelf()
            return START_NOT_STICKY
        }
        if(running) return START_NOT_STICKY
        st=Store(this); Store.channel(this)
        val stop=PendingIntent.getService(this,1,Intent(this,ObdService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(42,Notification.Builder(this,"obd").setContentTitle("Sonata LPI").setContentText("Запис діагностики та поїздки").setSmallIcon(android.R.drawable.ic_menu_compass).setContentIntent(Store.intent(this)).addAction(Notification.Action.Builder(null,"Зупинити",stop).build()).setOngoing(true).build())
        running=true; st.flag("running",true); st.flag("connected",false)
        worker=thread(name="obd"){ loop() }
        return START_NOT_STICKY
    }
    override fun onDestroy(){
        running=false; clearRequested.set(0); runCatching{link?.close()}; worker?.interrupt()
        if(::st.isInitialized){st.flag("connected",false);st.flag("running",false); SonataWidget.refresh(this)}
        super.onDestroy()
    }
    private class Elm(val input:InputStream,val output:OutputStream) {
        var lastRaw=""
            private set
        fun ask(command:String,timeout:Long=3500):String {
            output.write((command+"\r").toByteArray(Charsets.US_ASCII)); output.flush()
            val sb=StringBuilder(); val until=SystemClock.elapsedRealtime()+timeout
            while(SystemClock.elapsedRealtime()<until) {
                if(Thread.currentThread().isInterrupted) throw InterruptedIOException()
                if(input.available()>0) { val b=input.read(); if(b<0)throw EOFException(); if(b==62)return sb.toString(); sb.append(b.toChar()); if(sb.length>16000)throw IOException("ELM: надто довга відповідь") } else Thread.sleep(15)
            }
            throw IOException("ELM: немає відповіді ($command)")
        }
        fun bytes(command:String,marker:String,count:Int):List<Int>? {
            val raw=ask(command);lastRaw=raw
            for(line in raw.linesOrCr()) {
                val h=line.replace(" ","").uppercase()
                if(h.startsWith(marker) && h.length>=marker.length+count*2) {
                    val part=h.substring(marker.length,marker.length+count*2)
                    return runCatching{part.chunked(2).map{it.toInt(16)}}.getOrNull()
                }
            }
            return null
        }
        fun String.linesOrCr()=split('\r','\n').map{it.trim()}
        fun pid(id:String,count:Int=1)=bytes("01$id","41$id",count)
        fun errors(mode:String)=Dtc.parse(ask(mode),mode)
    }
    private fun scanErrors(e:Elm){
        val newly=linkedSetOf<String>()
        for(mode in Dtc.modes){newly.addAll(st.recordDtc(mode,e.errors(mode)))}
        if(newly.isNotEmpty() && (Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)){
            val message=newly.joinToString("; "){it+" — "+Dtc.explain(it)}
            try{getSystemService(NotificationManager::class.java).notify(44,Notification.Builder(this,"dtc").setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle("Sonata LPI · Нові коди OBD2").setContentText(message).setStyle(Notification.BigTextStyle().bigText(message)).setContentIntent(Store.intent(this)).setAutoCancel(true).build())}catch(_:SecurityException){}
        }
    }
    private fun clearErrors(e:Elm,requested:Long){
        if(SystemClock.elapsedRealtime()-requested>15000){st.clearEvent("Скидання не виконано: минув час підтвердження");return}
        try{
            // Read immediately before writing, not from cached preferences.
            val speed=e.pid("0D")?.firstOrNull()
            val rpm=e.pid("0C",2)?.let{(it[0]*256+it[1])/4.0}
            if(speed!=0||rpm!=0.0){st.clearEvent("Скидання заблоковано: потрібні 0 км/год, 0 об/хв і увімкнене запалювання");return}
            scanErrors(e)
            val s2=e.pid("0D")?.firstOrNull();val r2=e.pid("0C",2)?.let{(it[0]*256+it[1])/4.0}
            if(s2!=0||r2!=0.0||SystemClock.elapsedRealtime()-requested>15000){st.clearEvent("Скидання заблоковано: стан авто змінився або минув час підтвердження");return}
            st.clearEvent("Команду 04 надіслано; результат перевіряється")
            val ack=Dtc.clearAck(e.ask("04",5000))
            st.invalidateDtc()
            scanErrors(e)
            val result=when{
                !ack->"ЕБУ не підтвердив очищення; перевірте повторним зчитуванням"
                !st.dtcValid("03")->"ЕБУ підтвердив команду, але повторне зчитування не вдалося"
                st.currentCodes("03").isNotEmpty()->"ЕБУ підтвердив команду; збережені коди залишилися: "+st.currentCodes("03").joinToString(", ")
                else->"ЕБУ підтвердив очищення; збережених кодів 03 не виявлено. Постійні коди можуть залишатися."
            }
            st.clearEvent(result)
        }catch(ex:Exception){st.invalidateDtc();st.clearEvent("Результат скидання невідомий: "+(ex.message?:"втрата зв’язку"));throw ex}
        finally{SonataWidget.refresh(this)}
    }
    private fun connect():Elm {
        if(st.s("transport","bt")=="wifi") {
            val socket=Socket();link=socket
            socket.connect(InetSocketAddress(st.s("host","192.168.0.10"),st.s("port","35000").toInt()),5000)
            socket.tcpNoDelay=true
            return Elm(socket.getInputStream(),socket.getOutputStream())
        }
        if(Build.VERSION.SDK_INT>=31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED) throw SecurityException("Надайте дозвіл Bluetooth")
        val manager=getSystemService(BluetoothManager::class.java)
        val adapter=manager.adapter ?: throw IOException("Bluetooth недоступний")
        val addr=st.s("mac"); if(addr.isEmpty())throw IOException("Виберіть адаптер")
        try {
            val socket=adapter.getRemoteDevice(addr).createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
            link=socket;socket.connect()
            return Elm(socket.inputStream,socket.outputStream)
        } catch(e:SecurityException) { throw IOException("Дозвіл Bluetooth відкликано",e) }
    }
    private fun loop(){
        while(running) {
            var hadSession=false
            try {
                st.put("state","Підключення…")
                val e=connect()
                e.ask("ATZ",7000); e.ask("ATE0");e.ask("ATL0");e.ask("ATS0");e.ask("ATH0");e.ask("ATSP6")
                var last=0L; var lastSpeed:Double?=null; var lastRate:Double?=null; var count=0; var lastScan=0L; var directSupported=true
                st.number("tripKm",0.0);st.number("tripFuel",null);st.number("tripRateKm",0.0);st.number("tripRateFuel",0.0)
                while(running) {
                    val speedBytes=e.pid("0D")
                    st.put("pid_010D_reply",e.lastRaw.trim().take(500))
                    val speed=speedBytes?.firstOrNull()?.toDouble()
                    val rpm=e.pid("0C",2)?.let{(it[0]*256+it[1])/4.0}
                    if(speed==null && rpm==null) throw IOException("ЕБУ не відповідає на стандартні PID")
                    val map=e.pid("0B")?.firstOrNull()?.toDouble()
                    st.put("pid_010B_reply",e.lastRaw.trim().take(500))
                    val iat=e.pid("0F")?.firstOrNull()?.let{it-40.0}
                    st.put("pid_010F_reply",e.lastRaw.trim().take(500))
                    st.number("mapKpa",map);st.number("iatC",iat)
                    val rawRate=if(directSupported||count%30==0){
                        val value=e.pid("5E",2)?.let{(it[0]*256+it[1])*0.05}
                        st.put("pid_015E_reply",e.lastRaw.trim().take(500))
                        directSupported=value!=null;value
                    }else null
                    st.number("rawRate",rawRate)
                    val direct=rawRate?.takeIf{st.b("trustRate")}
                    val rate=direct?:LpgEstimate.litresPerHour(rpm,map,iat,st.lpgFactor())
                    st.put("rateSource",if(direct!=null)"pid" else if(rate!=null)"map" else "")
                    val level=if(count%5==0){
                        val value=e.pid("2F")?.firstOrNull()?.let{it*100.0/255}
                        st.put("pid_012F_reply",e.lastRaw.trim().take(500));value
                    }else null
                    if(count==0){
                        for(pid in listOf("00","20","40","60","0D","10","03","44","51")){
                            val reply=e.ask("01"+pid)
                            st.put("pid_01"+pid+"_reply",reply.trim().take(500))
                        }
                        st.put("pid_protocol",e.ask("ATDP").trim().take(100))
                    }
                    val now=SystemClock.elapsedRealtime()
                    val dt=if(last>0)(now-last)/3600000.0 else 0.0
                    val validInterval=dt>0&&dt<=10.0/3600
                    val dist=if(speed!=null&&lastSpeed!=null&&validInterval)(lastSpeed+speed)*0.5*dt else 0.0
                    val fuel=if(rate!=null&&lastRate!=null&&validInterval)(rate+lastRate)*0.5*dt else null
                    st.sample(dist,fuel,level)
                    last=now;lastSpeed=speed;lastRate=rate
                    st.number("speed",speed);st.number("rpm",rpm);st.number("rate",rate)
                    if(count%5==0){
                        st.number("temp",e.pid("05")?.firstOrNull()?.let{it-40.0})
                        st.number("volts",e.pid("42",2)?.let{(it[0]*256+it[1])/1000.0})
                        st.number("rawLevel",level)
                    }
                    val requested=clearRequested.getAndSet(0)
                    if(requested!=0L){clearErrors(e,requested);lastScan=SystemClock.elapsedRealtime()}
                    else if(lastScan==0L || SystemClock.elapsedRealtime()-lastScan>=60000 || st.b("scan")) {
                        st.flag("scan",false);scanErrors(e);lastScan=SystemClock.elapsedRealtime()
                    }
                    st.number("last",System.currentTimeMillis().toDouble());st.flag("connected",true);hadSession=true
                    if(count++%5==0)SonataWidget.refresh(this)
                    Thread.sleep(850)
                }
            } catch(ex:Exception){ if(running)st.put("state","Повтор: "+(ex.message?:ex.javaClass.simpleName).take(90)) }
            finally {
                runCatching{link?.close()};link=null;st.flag("connected",false);if(clearRequested.getAndSet(0)!=0L)st.clearEvent("Скидання скасовано: втрачено зв’язок")
                if(hadSession && (st.n("tripKm")?:0.0)>0.02) {
                    val o=JSONObject().put("date",LocalDateTime.now().toString()).put("km",st.n("tripKm"))
                    st.n("tripFuel")?.let{o.put("fuel",it)}
                    st.append("trips",o)
                }
                SonataWidget.refresh(this)
            }
            if(running)try{Thread.sleep(5000)}catch(_:InterruptedException){break}
        }
    }
}
