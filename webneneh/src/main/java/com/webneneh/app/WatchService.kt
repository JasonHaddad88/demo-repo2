package com.webneneh.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import kotlin.concurrent.thread

/** Optional live watch: checks every two minutes for as long as the user leaves it on. */
class WatchService : Service() {
    private val lock = Object()
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs(this).watch = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_STICKY
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_watch), NotificationManager.IMPORTANCE_LOW))
        val stop = android.app.PendingIntent.getService(this, 1,
            Intent(this, WatchService::class.java).setAction(ACTION_STOP), android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = Notifier.builder(this, CHANNEL)
            .setContentTitle(getString(R.string.watch_title))
            .setContentText(getString(R.string.watch_text))
            .setContentIntent(Notifier.openApp(this))
            .setOngoing(true)
            .addAction(android.app.Notification.Action.Builder(null, getString(R.string.turn_off), stop).build())
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ID, n)
        } catch (e: Exception) {
            Log.w("WatchService", "Not allowed to start now", e)
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        thread(name = "watch") { loop() }
        return START_STICKY
    }

    private fun loop() {
        val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "webneneh:watch")
        wake.acquire()
        try {
            while (synchronized(lock) { running }) {
                Repo.refresh(newsOnly = true)
                Notifier.check(this)
                synchronized(lock) { if (running) lock.wait(EVERY_MS) }
            }
        } finally { wake.release() }
    }

    override fun onDestroy() {
        synchronized(lock) { running = false; lock.notifyAll() }
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "stop"
        private const val CHANNEL = "watch"
        private const val ID = 2
        private const val EVERY_MS = 120_000L

        fun set(c: Context, on: Boolean) {
            val i = Intent(c, WatchService::class.java)
            if (on) c.startForegroundService(i) else c.stopService(i)
        }
    }
}
