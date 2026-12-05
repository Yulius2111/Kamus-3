package com.kamus.notif

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Layanan latar permanen supaya proses app tidak dimatikan sistem. */
class KeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("keep", "Kamus aktif", NotificationManager.IMPORTANCE_MIN)
        )
        val n = Notification.Builder(this, "keep")
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Kamus aktif")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
        if (Prefs.load(this).preload) Thread { MlKit.warmUp() }.start()
        return START_STICKY
    }

    companion object {
        fun start(c: Context) {
            try {
                c.startForegroundService(Intent(c, KeepAliveService::class.java))
            } catch (ignored: Exception) {
            }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, KeepAliveService::class.java))
        }
    }
}

/** Jalan otomatis saat HP menyala dan setelah app diperbarui. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (Prefs.load(c).keepAlive) KeepAliveService.start(c)
    }
}
