package com.trove.core.fs.utils

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.pm.ServiceInfo
import android.os.Build

/**
 * A listening server must be a foreground service: a plain background service is
 * stopped about a minute after the app leaves the screen, and the user should
 * be able to see that their files are being shared.
 */
object ServerForeground {
    private const val CHANNEL = "trove_servers"

    /** Call first thing in onStartCommand. */
    fun enter(service: Service, id: Int, title: String) {
        service.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "File servers", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(service, CHANNEL)
            .setContentTitle(title)
            .setContentText("Sharing storage on the local network. Stop it from Trove's Servers menu.")
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            service.startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            service.startForeground(id, notification)
        }
    }
}
