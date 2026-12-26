package com.webneneh.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri

object Notifier {
    private const val CHANNEL = "alerts"
    private const val MAX_AT_ONCE = 4
    /** True while the user is looking at the app and needs no notification. */
    @Volatile var onScreen = false

    @Synchronized
    fun check(c: Context) {
        val prefs = Prefs(c)
        val items = Repo.list()
        if (items.isEmpty()) return
        val known = prefs.known
        prefs.known = items.map { it.key }.toSet()
        // The first check only learns what is already out, instead of announcing all of it.
        if (known == null || !prefs.alerts || onScreen) return
        val mutes = prefs.mutes
        val picked = Alerts.pick(items.filter(mutes::allows), known, prefs.topics, Alerts.parseWords(prefs.words), System.currentTimeMillis(),
            if (prefs.nearOnly) prefs.near else null)
        if (picked.isEmpty()) return

        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH))
        for (i in picked.take(MAX_AT_ONCE)) {
            val open = PendingIntent.getActivity(c, i.key.hashCode(),
                Intent(Intent.ACTION_VIEW, Uri.parse(i.link)), PendingIntent.FLAG_IMMUTABLE)
            nm.notify(i.key.hashCode(), builder(c, CHANNEL)
                .setContentTitle(i.topics.firstOrNull()?.let { c.getString(it.label) } ?: i.source)
                .setContentText(i.title)
                .setSubText(i.source)
                .setStyle(Notification.BigTextStyle().bigText(i.title))
                .setWhen(i.time).setShowWhen(true)
                .setContentIntent(open)
                .setAutoCancel(true).build())
        }
        val more = picked.size - MAX_AT_ONCE
        if (more > 0) nm.notify(1, builder(c, CHANNEL)
            .setContentTitle(c.resources.getQuantityString(R.plurals.more_alerts, more, more))
            .setContentIntent(openApp(c)).setAutoCancel(true).build())
    }

    fun builder(c: Context, channel: String): Notification.Builder =
        Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_pulse).setColor(c.getColor(R.color.live))

    fun openApp(c: Context): PendingIntent =
        PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
}
