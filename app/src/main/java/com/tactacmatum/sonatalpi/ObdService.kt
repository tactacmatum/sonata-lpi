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
    override fun onBind(i:Intent?):IBinder?=null
    override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int {
        if(i?.action=="STOP"){ stopSelf(); return START_NOT_STICKY }
        if(running) return START_NOT_STICKY
        st=Store(this); Store.channel(this)
        val stop=PendingIntent.getService(this,1,Intent(this,ObdService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(42,Notification.Builder(this,"obd").setContentTitle("Sonata LPI").setContentText("Запис діагностики та поїздки").setSmallIcon(android.R.drawable.ic_menu_compass).setContentIntent(Store.intent(this)).addAction(Notification.Action.Builder(null,"Зупинити",stop).build()).setOngoing(true).build())
        running=true; st.flag("running",true); st.flag("connected",false)
        worker=thread(name="obd"){ loop() }
        return START_NOT_STICKY
    }
    override fun onDestroy(){
        running=false; runCatching{link?.close()}; worker?.interrupt()
        if(::st.isInitialized){st.flag("connected",false);st.flag("running",false); SonataWidget.refresh(this)}
        super.onDestroy()
    }
    private class Elm(val input:InputStream,val output:OutputStream) {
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
            val raw=ask(command)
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
        fun errors():Pair<Boolean,String> {
            val raw=ask("03")
            val codes=linkedSetOf<String>(); var found=false; var remaining=0
            for(line in raw.linesOrCr()) {
                val compact=line.replace(" ","").uppercase()
                // ELM formatted CAN responses can use 0:, 1: prefixes. Do not guess multi-frame count.
                if(!compact.startsWith("43") || compact.length<4 || !compact.all{it in "0123456789ABCDEF"}) continue
                val bytes=compact.chunked(2).filter{it.length==2}.map{it.toInt(16)}
                if(bytes.size<2)continue
                found=true
                // ISO 15765 uses a DTC count byte following service 43.
                remaining=bytes[1]
                if(remaining*2>bytes.size-2){found=false;continue}
                for(j in 0 until remaining) {
                    val a=bytes[2+j*2];val b=bytes[3+j*2];if(a==0&&b==0)continue
                    codes.add("%s%d%X%02X".format("PCBU"[a shr 6],(a shr 4) and 3,a and 15,b))
                }
            }
            return found to if(found) codes.joinToString(", ") else "Неповна відповідь; див. журнал"
        }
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
                var last=0L; var lastSpeed=0.0; var lastRate:Double?=null; var count=0
                st.number("tripKm",0.0);st.number("tripFuel",null)
                while(running) {
                    val speed=e.pid("0D")?.firstOrNull()?.toDouble()
                    val rpm=e.pid("0C",2)?.let{(it[0]*256+it[1])/4.0}
                    if(speed==null && rpm==null) throw IOException("ЕБУ не відповідає на стандартні PID")
                    val now=SystemClock.elapsedRealtime();val dt=if(last>0)(now-last)/3600000.0 else 0.0
                    val rate=if(st.b("trustRate")) e.pid("5E",2)?.let{(it[0]*256+it[1])*0.05} else null
                    val level=if(count%5==0) e.pid("2F")?.firstOrNull()?.let{it*100.0/255} else null
                    val dist=if(speed!=null && dt<0.005) (lastSpeed+speed)*0.5*dt else 0.0
                    val fuel=if(rate!=null && lastRate!=null && dt<0.005) (rate+lastRate)*0.5*dt else null
                    st.sample(dist,fuel,level)
                    last=now; lastSpeed=speed?:0.0;lastRate=rate
                    st.number("speed",speed);st.number("rpm",rpm);st.number("rate",rate)
                    if(count%5==0){
                        st.number("temp",e.pid("05")?.firstOrNull()?.let{it-40.0})
                        st.number("volts",e.pid("42",2)?.let{(it[0]*256+it[1])/1000.0})
                        st.number("rawLevel",level)
                    }
                    if(count==0 || st.b("scan")) {
                        st.flag("scan",false)
                        val (valid,codes)=e.errors();st.flag("dtcValid",valid);st.put("dtc",codes)
                    }
                    st.number("last",System.currentTimeMillis().toDouble());st.flag("connected",true);hadSession=true
                    if(count++%5==0)SonataWidget.refresh(this)
                    Thread.sleep(850)
                }
            } catch(ex:Exception){ if(running)st.put("state","Повтор: "+(ex.message?:ex.javaClass.simpleName).take(90)) }
            finally {
                runCatching{link?.close()};link=null;st.flag("connected",false)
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
