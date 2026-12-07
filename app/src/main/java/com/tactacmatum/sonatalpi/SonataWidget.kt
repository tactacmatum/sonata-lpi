package com.tactacmatum.sonatalpi

import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.widget.RemoteViews
import androidx.work.Worker
import androidx.work.WorkerParameters
import android.app.Notification
import android.app.NotificationManager
import android.Manifest
import android.os.Build
import android.content.pm.PackageManager

class SonataWidget:AppWidgetProvider(){
    override fun onUpdate(c:Context,m:AppWidgetManager,ids:IntArray){refresh(c)}
    companion object {
        fun refresh(c:Context){
            val st=Store(c);val m=AppWidgetManager.getInstance(c)
            val rv=RemoteViews(c.packageName,R.layout.widget)
            rv.setTextViewText(R.id.w_range,Store.fmt(st.range(),0));rv.setTextViewText(R.id.w_fuel,Store.fmt(st.fuel(),1))
            rv.setTextViewText(R.id.w_avg,Store.fmt(st.avg(),1));rv.setTextViewText(R.id.w_due,Store.fmt(st.dueKm(),0))
            val due=st.dueKm()
            rv.setTextColor(R.id.w_due,if(due!=null && due<=0) Color.parseColor("#FF6961") else if(due!=null && due<1000)Color.parseColor("#F6B957") else Color.WHITE)
            val fuel=st.fuel();rv.setProgressBar(R.id.w_bar,100,if(fuel==null)0 else (100*fuel/st.cap()).toInt(),false)
            val err=if(!st.b("dtcValid"))"DTC —" else if(st.s("dtc").isEmpty())"DTC 0" else "DTC !"
            val status=if(st.connected())"OBD • $err" else "OBD офлайн • останні дані"
            rv.setTextViewText(R.id.w_status,"$status  ·  ${Store.fmt(st.n("temp"),0)}°  ·  ${Store.fmt(st.n("volts"))} В")
            rv.setOnClickPendingIntent(R.id.widget_root,Store.intent(c))
            m.updateAppWidget(ComponentName(c,SonataWidget::class.java),rv)
        }
    }
}
class ReminderWorker(c:Context,p:WorkerParameters):Worker(c,p){
    override fun doWork():Result{
        val st=Store(applicationContext)
        val due=st.nextServices().filter { (st.kmLeft(it)?:Double.MAX_VALUE)<=500 || (st.daysLeft(it)?:Long.MAX_VALUE)<=14 }
        if(due.isNotEmpty()){
            Store.channel(applicationContext)
            val text=due.joinToString("; "){it.optString("name")+": "+st.dueText(it)}
            if(Build.VERSION.SDK_INT<33 || applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) try{applicationContext.getSystemService(NotificationManager::class.java).notify(43,Notification.Builder(applicationContext,"maintenance").setSmallIcon(android.R.drawable.ic_menu_agenda).setContentTitle("Sonata LPI · Наближається ТО").setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(Store.intent(applicationContext)).setAutoCancel(true).build())}catch(_:SecurityException){}
        }
        SonataWidget.refresh(applicationContext);return Result.success()
    }
}
