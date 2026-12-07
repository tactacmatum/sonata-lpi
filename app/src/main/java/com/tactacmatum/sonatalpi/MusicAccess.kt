package com.tactacmatum.sonatalpi

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.service.notification.NotificationListenerService

// Only the active YouTube Music media session is inspected. No notification contents are read or stored.
class MusicAccess:NotificationListenerService(){
    companion object{
        fun controller(c:Context):MediaController?=try{
            c.getSystemService(MediaSessionManager::class.java).getActiveSessions(ComponentName(c,MusicAccess::class.java)).firstOrNull{it.packageName=="com.google.android.apps.youtube.music"}
        }catch(_:SecurityException){null}
    }
}
