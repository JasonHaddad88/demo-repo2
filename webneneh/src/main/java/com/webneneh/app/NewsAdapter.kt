package com.webneneh.app

import android.content.Context
import android.content.res.ColorStateList
import android.text.BidiFormatter
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import java.util.Calendar
import kotlin.math.roundToInt

/** The Live list: story cards under headings that say when they came out. */
class NewsAdapter(private val onMore: (Story) -> Unit, private val onOthers: (Story) -> Unit) : BaseAdapter() {
    /** A heading has no story. */
    private class Row(val heading: Int, val story: Story?, val type: Int)

    private var rows: List<Row> = emptyList()
    var stories: List<Story> = emptyList()
        private set
    private var read: Set<String> = emptySet()
    private var near: Near? = null

    /**
     * The first story gets a large card, but only if it is urgent and really recent, and [allowLead] is set.
     * Those in [close] go first, under a heading of their own.
     */
    fun show(list: List<Story>, readKeys: Set<String>, allowLead: Boolean, near: Near? = null, close: List<Story> = emptyList()) {
        this.near = near
        val rest = if (close.isEmpty()) list else list - close.toSet()
        val out = ArrayList<Row>(list.size + 6)
        val now = System.currentTimeMillis()
        val midnight = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val today = midnight.timeInMillis
        val yesterday = midnight.apply { add(Calendar.DAY_OF_MONTH, -1) }.timeInMillis
        var last = 0
        fun card(s: Story, first: Boolean) = Row(0, s, if (first && allowLead && isUrgent(s, now)) LEAD else CARD)
        if (close.isNotEmpty()) out += Row(R.string.near_you, null, HEADING)
        close.forEachIndexed { i, s -> out += card(s, i == 0) }
        rest.forEachIndexed { i, s ->
            val heading = when {
                now - s.lead.time < DateUtils.HOUR_IN_MILLIS -> R.string.when_hour
                s.lead.time >= today -> R.string.when_today
                s.lead.time >= yesterday -> R.string.when_yesterday
                now - s.lead.time < DateUtils.WEEK_IN_MILLIS -> R.string.when_week
                else -> R.string.when_older
            }
            if (heading != last) { out += Row(heading, null, HEADING); last = heading }
            out += card(s, i == 0 && close.isEmpty())
        }
        stories = close + rest
        read = readKeys
        rows = out
        notifyDataSetChanged()
    }

    fun storyAt(position: Int) = rows.getOrNull(position)?.story
    fun positionOf(key: String) = rows.indexOfFirst { it.story?.has(key) == true }

    override fun getCount() = rows.size
    override fun getItem(i: Int): Any = rows[i]
    override fun getItemId(i: Int) = rows[i].let { (it.story?.lead?.key?.hashCode() ?: it.heading).toLong() }
    override fun hasStableIds() = true
    override fun getViewTypeCount() = 3
    override fun getItemViewType(i: Int) = rows[i].type
    override fun areAllItemsEnabled() = false
    override fun isEnabled(i: Int) = rows[i].story != null

    private fun isUrgent(s: Story, now: Long) =
        s.topics.any { it == Topic.ACCIDENT || it == Topic.CLOSURE || it == Topic.SECURITY } &&
            // A headline asking a question is comment, not breaking news.
            '?' !in s.lead.title && '؟' !in s.lead.title && now - s.lead.time < DateUtils.HOUR_IN_MILLIS

    override fun getView(i: Int, old: View?, parent: ViewGroup): View {
        val row = rows[i]
        val v = old ?: LayoutInflater.from(parent.context).inflate(when (row.type) {
            HEADING -> R.layout.row_when
            LEAD -> R.layout.row_lead
            else -> R.layout.row
        }, parent, false)
        val s = row.story ?: return v.also { (it as TextView).setText(row.heading) }
        val lead = row.type == LEAD
        val item = s.lead
        val c = parent.context
        val t = s.topics.firstOrNull()
        v.findViewById<TextView>(R.id.title).apply {
            text = item.title
            if (!lead) setTextColor(c.getColor(if (item.key in read) R.color.ink_soft else R.color.ink))
        }
        v.findViewById<TextView>(R.id.meta).text = near?.distance(s.spots)?.let { km ->
            c.getString(R.string.source_time, sourceAndTime(c, item),
                if (km < 1) c.getString(R.string.dist_here) else c.getString(R.string.dist, km.roundToInt()))
        } ?: sourceAndTime(c, item)
        v.findViewById<TextView>(R.id.others).apply {
            visibility = if (s.others > 0) View.VISIBLE else View.GONE
            text = c.resources.getQuantityString(R.plurals.other_outlets, s.others, s.others)
            setOnClickListener { onOthers(s) }
        }
        v.findViewById<View>(R.id.more).setOnClickListener { onMore(s) }
        v.findViewById<ImageView>(R.id.icon).apply {
            setImageResource(t?.icon ?: R.drawable.ic_news)
            if (!lead) {
                val color = c.getColor(t?.color ?: R.color.ink_soft)
                imageTintList = ColorStateList.valueOf(color)
                backgroundTintList = ColorStateList.valueOf((color and 0xFFFFFF) or (c.resources.getInteger(R.integer.badge_alpha) shl 24))
            }
        }
        v.findViewById<TextView>(R.id.topic).apply {
            visibility = if (t == null) View.GONE else View.VISIBLE
            if (t != null) { setText(t.label); if (!lead) setTextColor(c.getColor(t.color)) }
        }
        return v
    }

    companion object {
        private const val CARD = 0
        private const val LEAD = 1
        private const val HEADING = 2

        /** Keeps an Arabic name from shuffling the English around it, and the other way round. */
        fun isolate(s: String): String = BidiFormatter.getInstance().unicodeWrap(s)

        fun sourceAndTime(c: Context, i: Item): String = c.getString(R.string.source_time, isolate(i.source), ago(c, i.time))

        fun ago(c: Context, time: Long): CharSequence {
            val now = System.currentTimeMillis()
            if (now - time < DateUtils.MINUTE_IN_MILLIS) return c.getString(R.string.just_now)
            return DateUtils.getRelativeTimeSpanString(minOf(time, now), now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
        }
    }
}
