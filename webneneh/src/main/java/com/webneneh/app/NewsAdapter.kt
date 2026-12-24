package com.webneneh.app

import android.content.Context
import android.content.res.ColorStateList
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView

class NewsAdapter : BaseAdapter() {
    var items: List<Item> = emptyList()

    override fun getCount() = items.size
    override fun getItem(i: Int) = items[i]
    override fun getItemId(i: Int) = items[i].key.hashCode().toLong()
    override fun hasStableIds() = true

    // The newest story gets a large card, but only if it is urgent and really recent.
    override fun getViewTypeCount() = 2
    override fun getItemViewType(i: Int) = if (i == 0 && isUrgent(items[0])) 1 else 0

    private fun isUrgent(item: Item) =
        item.topics.any { it == Topic.ACCIDENT || it == Topic.CLOSURE || it == Topic.SECURITY } &&
            // A headline asking a question is comment, not breaking news.
            '?' !in item.title && '؟' !in item.title &&
            System.currentTimeMillis() - item.time < 60 * 60_000

    override fun getView(i: Int, old: View?, parent: ViewGroup): View {
        val lead = getItemViewType(i) == 1
        val v = old ?: LayoutInflater.from(parent.context).inflate(if (lead) R.layout.row_lead else R.layout.row, parent, false)
        val item = items[i]
        val c = parent.context
        val t = item.topics.firstOrNull()
        v.findViewById<TextView>(R.id.title).text = item.title
        v.findViewById<TextView>(R.id.meta).text = c.getString(R.string.source_time, item.source, ago(c, item.time))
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
        fun ago(c: Context, time: Long): CharSequence {
            val now = System.currentTimeMillis()
            if (now - time < DateUtils.MINUTE_IN_MILLIS) return c.getString(R.string.just_now)
            return DateUtils.getRelativeTimeSpanString(minOf(time, now), now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
        }
    }
}
