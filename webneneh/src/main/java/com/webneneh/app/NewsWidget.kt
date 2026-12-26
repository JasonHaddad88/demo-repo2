package com.webneneh.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.View
import android.widget.RemoteViews
import java.util.Date

/** The home screen widget: the latest urgent story, then road closures, then other incidents. */
class NewsWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        AlertJob.schedule(c)
        update(c)
    }

    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) = update(c)

    override fun onDisabled(c: Context) = AlertJob.schedule(c)

    override fun onReceive(c: Context, i: Intent) {
        if (i.action == REFRESH) {
            // A tap may arrive when the app is not running, and fetching outlasts a broadcast.
            val online = c.getSystemService(ConnectivityManager::class.java).activeNetwork != null
            update(c, checking = online)
            if (online) AlertJob.now(c)
        } else super.onReceive(c, i)
    }

    companion object {
        private const val REFRESH = "com.webneneh.app.WIDGET_REFRESH"
        private const val HEADER_DP = 60
        private const val ROW_DP = 66
        private const val DAY_MS = 24 * 3600_000L
        private const val URGENT_MS = 6 * 3600_000L
        private val URGENT = setOf(Topic.ACCIDENT, Topic.CLOSURE)
        private val ROADS = setOf(Topic.CLOSURE, Topic.TRAFFIC)

        private fun ids(c: Context) = AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, NewsWidget::class.java))
        fun isPlaced(c: Context) = ids(c).isNotEmpty()

        /** What to show in [count] lines. With [near], what happened around the reader comes first. */
        fun pick(stories: List<Story>, near: Near?, quiet: Set<Topic>, now: Long, count: Int): List<Story> {
            val day = stories.filter { now - it.lead.time < DAY_MS }
            fun Story.on(topics: Set<Topic>) = this.topics.any { it in topics }
            // Much security news is only talk. What happens somewhere in Lebanon names the place, and quotes nobody.
            fun Story.isUrgent() = on(URGENT) || (Topic.SECURITY in topics && spots.isNotEmpty() && !Stories.isRemark(lead))
            val out = LinkedHashSet<Story>()
            val urgent = day.filter { it.isUrgent() && now - it.lead.time < URGENT_MS && !Stories.isOpinion(it.lead) }
            (urgent.firstOrNull { near != null && near.covers(it.spots) } ?: urgent.firstOrNull())?.let { out += it }
            out += day.filter { it.on(ROADS) }.take((count + 1) / 2)
            out += day.filter { it.isUrgent() || (it.on(PinMap.ON_MAP) && Topic.SECURITY !in it.topics) }.take(count)
            out += day.filter { s -> s.topics.isEmpty() || s.topics.any { it !in quiet } }.take(count)
            return out.take(count)
        }

        /** Safe to call from any thread. Does nothing when there is no widget. */
        fun update(c: Context, checking: Boolean = false) {
            // Just started; this is called again once the saved news is in order.
            if (!Repo.ready) return
            val m = AppWidgetManager.getInstance(c)
            for (id in ids(c)) m.updateAppWidget(id, draw(c, m.getAppWidgetOptions(id), checking))
        }

        private fun draw(c: Context, o: Bundle, checking: Boolean): RemoteViews {
            val prefs = Prefs(c)
            val night = when (prefs.theme) {
                "dark" -> true
                "light" -> false
                else -> c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            // The widget follows the theme chosen in the app, not the home screen's.
            val look = c.createConfigurationContext(Configuration(c.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            })
            val v = RemoteViews(c.packageName, R.layout.widget)
            v.setInt(android.R.id.background, "setBackgroundResource", if (night) R.drawable.widget_dark else R.drawable.widget_light)
            v.setTextColor(R.id.name, look.getColor(R.color.ink))
            v.setTextColor(R.id.updated, look.getColor(R.color.ink_soft))
            v.setInt(R.id.refresh, "setColorFilter", look.getColor(R.color.ink))
            v.setOnClickPendingIntent(R.id.header, Notifier.openApp(c))
            v.setOnClickPendingIntent(R.id.refresh, PendingIntent.getBroadcast(c, 0,
                Intent(c, NewsWidget::class.java).setAction(REFRESH), PendingIntent.FLAG_IMMUTABLE))
            val last = Repo.lastNews
            v.setTextViewText(R.id.updated, when {
                checking -> c.getString(R.string.checking_short)
                last == 0L -> ""
                // Just the time: with more words, a narrow widget would cut off the end.
                else -> clock(c, last)
            })
            v.setContentDescription(R.id.updated, if (checking || last == 0L) null else c.getString(R.string.updated_at, clock(c, last)))

            // The height in the direction the phone is held; a guess when the home screen does not say.
            val portrait = c.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            val height = o.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            val lines = if (height == 0) 3 else ((height - HEADER_DP) / ROW_DP).coerceIn(1, 7)
            val picked = pick(Repo.stories, prefs.near, prefs.quietTopics, System.currentTimeMillis(), lines)
            v.removeAllViews(R.id.rows)
            for (s in picked) v.addView(R.id.rows, row(c, look, s))
            v.setViewVisibility(R.id.nothing, if (picked.isEmpty()) View.VISIBLE else View.GONE)
            v.setTextColor(R.id.nothing, look.getColor(R.color.ink_soft))
            v.setTextViewText(R.id.nothing, c.getString(if (last == 0L) R.string.empty_loading else R.string.empty_widget))
            return v
        }

        private fun row(c: Context, look: Context, s: Story): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.widget_row)
            val topic = s.topics.firstOrNull()
            v.setImageViewResource(R.id.icon, topic?.icon ?: R.drawable.ic_news)
            v.setInt(R.id.icon, "setColorFilter", look.getColor(topic?.color ?: R.color.ink_soft))
            v.setTextViewText(R.id.title, s.lead.title)
            v.setTextColor(R.id.title, look.getColor(R.color.ink))
            v.setTextViewText(R.id.meta, c.getString(R.string.source_time, NewsAdapter.isolate(s.lead.source), clock(c, s.lead.time)))
            v.setTextColor(R.id.meta, look.getColor(R.color.ink_soft))
            v.setOnClickPendingIntent(R.id.row, PendingIntent.getActivity(c, s.lead.key.hashCode(),
                Intent(Intent.ACTION_VIEW, Uri.parse(s.lead.link)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            return v
        }

        /** The hour rather than "5 minutes ago", which would be wrong soon after. */
        private fun clock(c: Context, time: Long): String =
            if (DateUtils.isToday(time)) DateFormat.getTimeFormat(c).format(Date(time))
            else DateUtils.formatDateTime(c, time, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)
    }
}
