package com.tactacmatum.sonatalpi

import android.content.ComponentName
import android.content.Context
import android.app.Notification
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.os.Build

// Only YouTube Music's media session token is used; no notification text is collected.
class MusicAccess:NotificationListenerService(){
    override fun onListenerConnected(){
        super.onListenerConnected()
        bound=true
        refreshToken()
    }
    override fun onListenerDisconnected(){
        bound=false;token=null
        super.onListenerDisconnected()
    }
    override fun onNotificationPosted(sbn:StatusBarNotification){
        if(sbn.packageName==PKG)refreshToken()
    }
    override fun onNotificationRemoved(sbn:StatusBarNotification){
        if(sbn.packageName==PKG)refreshToken()
    }
    override fun onDestroy(){bound=false;token=null;super.onDestroy()}
    private fun refreshToken(){
        token=runCatching{
            activeNotifications?.asSequence()?.filter{it.packageName==PKG}?.mapNotNull{
                val e=it.notification.extras
                if(Build.VERSION.SDK_INT>=33)e.getParcelable(Notification.EXTRA_MEDIA_SESSION,MediaSession.Token::class.java)
                else{
                    @Suppress("DEPRECATION")
                    val t=e.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
                    t
                }
            }?.firstOrNull()
        }.getOrNull()
    }
    companion object{
        private const val PKG="com.google.android.apps.youtube.music"
        @Volatile private var token:MediaSession.Token?=null
        @Volatile private var bound=false
        fun allowed(c:Context):Boolean=runCatching{
            val component=ComponentName(c,MusicAccess::class.java)
            if(Build.VERSION.SDK_INT>=27){
                c.getSystemService(android.app.NotificationManager::class.java).isNotificationListenerAccessGranted(component)
            }else{
                android.provider.Settings.Secure.getString(c.contentResolver,"enabled_notification_listeners")
                    .orEmpty().split(':').any{ComponentName.unflattenFromString(it)==component}
            }
        }.getOrDefault(false)
        fun connected()=bound
        fun reconnect(c:Context){
            if(allowed(c)&&!bound)runCatching{NotificationListenerService.requestRebind(ComponentName(c,MusicAccess::class.java))}
        }
        fun controller(c:Context):MediaController?{
            if(!allowed(c))return null
            val sessions=runCatching{
                c.getSystemService(MediaSessionManager::class.java).getActiveSessions(ComponentName(c,MusicAccess::class.java)).filter{it.packageName==PKG}
            }.getOrDefault(emptyList())
            val fallback=token?.let{runCatching{MediaController(c,it)}.getOrNull()}?.takeIf{it.packageName==PKG}
            return (sessions+listOfNotNull(fallback)).maxByOrNull{
                (if(it.playbackState?.state==PlaybackState.STATE_PLAYING)4 else 0)+(if(it.metadata!=null)2 else 0)+(if(it.playbackState!=null)1 else 0)
            }
        }
    }
}
