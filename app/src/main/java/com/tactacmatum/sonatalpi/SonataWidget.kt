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
    override fun onAppWidgetOptionsChanged(c:Context,m:AppWidgetManager,id:Int,options:android.os.Bundle){refresh(c)}
    companion object {
        fun refresh(c:Context){
            val st=Store(c);val m=AppWidgetManager.getInstance(c)
            val ids=m.getAppWidgetIds(ComponentName(c,SonataWidget::class.java))
            val green=c.getColor(R.color.sonata_green);val red=c.getColor(R.color.sonata_red);val amber=c.getColor(R.color.sonata_amber);val muted=c.getColor(R.color.sonata_muted);val fg=c.getColor(R.color.sonata_text)
            val fuel=st.fuel();val pct=fuel?.let{(100*it/st.cap()).toInt()}?:0
            val fuelColor=if(fuel==null)muted else if(pct<10)red else if(pct<25)amber else green
            val due=st.dueKm();val valid=st.dtcValid("03");val codes=st.allCodes();val errors=codes.isNotEmpty()
            for(id in ids){
                val opts=m.getAppWidgetOptions(id)
                val height=opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,80).takeIf{it>0}?:80
                val width=opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,300).takeIf{it>0}?:300
                val scale=c.resources.displayMetrics.scaledDensity/c.resources.displayMetrics.density
                val h=height/scale
                val showUnits=h>=100
                val showHeader=h>=82
                val showFooter=h>=67
                val compact=!showUnits
                val values=listOf(Store.fmt(st.range(),0),Store.fmt(fuel,1),Store.fmt(st.avg(),1),Store.fmt(due,0))
                val paint=android.graphics.Paint().apply{typeface=android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD);textSize=100f}
                val longest=values.maxOf{paint.measureText(it)}.coerceAtLeast(100f)/100f
                val spare=h-8f-12f-(if(showUnits)12f else 0f)-(if(showHeader)13f else 0f)-(if(showFooter)13f else 0f)-6f
                val numSize=minOf(38f,spare/1.12f,((width-16f)/4f-3f)/longest/scale).coerceAtLeast(17f)
                val rv=RemoteViews(c.packageName,R.layout.widget)
                fun size(view:Int,n:Float){rv.setTextViewTextSize(view,android.util.TypedValue.COMPLEX_UNIT_SP,n)}
                val columns=listOf(Triple(R.id.w_range,R.id.l_range,R.id.u_range),Triple(R.id.w_fuel,R.id.l_fuel,R.id.u_fuel),Triple(R.id.w_avg,R.id.l_avg,R.id.u_avg),Triple(R.id.w_due,R.id.l_due,R.id.u_due))
                columns.forEach{(v,l,u)->size(v,numSize);size(l,if(compact)10f else 11f);size(u,10f);rv.setViewVisibility(u,if(showUnits)android.view.View.VISIBLE else android.view.View.GONE)}
                rv.setViewVisibility(R.id.w_header,if(showHeader)android.view.View.VISIBLE else android.view.View.GONE)
                rv.setViewVisibility(R.id.w_footer,if(showFooter)android.view.View.VISIBLE else android.view.View.GONE)
                val captions=if(showUnits)listOf("Запас ходу","Залишок","Витрата","До ТО") else listOf("Запас · км","Газ · л","л/100 км","ТО · км")
                columns.forEachIndexed{i,(_,l,_)->rv.setTextViewText(l,captions[i])}
                rv.setTextViewText(R.id.w_range,Store.fmt(st.range(),0));rv.setTextViewText(R.id.w_fuel,Store.fmt(fuel,1));rv.setTextViewText(R.id.w_avg,Store.fmt(st.avg(),1));rv.setTextViewText(R.id.w_due,Store.fmt(due,0))
                rv.setTextColor(R.id.w_due,if(due!=null && due<=0)red else if(due!=null && due<1000)amber else fg)
                rv.setProgressBar(R.id.w_bar,100,pct,false)
                listOf(R.id.w_bar,R.id.w_bar_amber,R.id.w_bar_red).forEach{barId->rv.setProgressBar(barId,100,pct,false);rv.setViewVisibility(barId,if(barId==(if(fuelColor==red)R.id.w_bar_red else if(fuelColor==amber)R.id.w_bar_amber else R.id.w_bar))android.view.View.VISIBLE else android.view.View.GONE)}
                rv.setTextViewText(R.id.w_status,if(errors)"DTC: "+codes.size else if(!valid)"Не перевірено" else "DTC 03: 0")
                rv.setTextColor(R.id.w_status,if(errors)red else if(!valid)muted else green)
                rv.setTextViewText(R.id.w_temp,Store.fmt(st.n("temp"),0)+"°");rv.setTextViewText(R.id.w_volt,Store.fmt(st.n("volts"))+" В")
                rv.setInt(R.id.w_bt,"setColorFilter",if(st.connected())green else muted)
                rv.setInt(R.id.w_check,"setColorFilter",if(errors)red else if(!valid)muted else green)
                rv.setContentDescription(R.id.w_bt,if(st.connected())"OBD2 підключено" else "OBD2 відключено; останні дані")
                rv.setOnClickPendingIntent(R.id.widget_root,Store.intent(c))
                m.updateAppWidget(id,rv)
            }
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
