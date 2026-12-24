package com.webneneh.app

import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView

class NewsAdapter : BaseAdapter() {
    var items: List<Item> = emptyList()

    override fun getCount() = items.size
    override fun getItem(i: Int) = items[i]
    override fun getItemId(i: Int) = items[i].key.hashCode().toLong()
    override fun hasStableIds() = true

    override fun getView(i: Int, old: View?, parent: ViewGroup): View {
        val v = old ?: LayoutInflater.from(parent.context).inflate(R.layout.row, parent, false)
        val item = items[i]
        val c = parent.context
        v.findViewById<TextView>(R.id.title).text = item.title
        v.findViewById<TextView>(R.id.meta).text = c.getString(R.string.source_time, item.source, ago(item.time))
        v.findViewById<TextView>(R.id.topic).apply {
            val t = item.topics.firstOrNull()
            visibility = if (t == null) View.GONE else View.VISIBLE
            if (t != null) { setText(t.label); setTextColor(c.getColor(t.color)) }
        }
        return v
    }

    companion object {
        fun ago(time: Long): CharSequence {
            val now = System.currentTimeMillis()
            return DateUtils.getRelativeTimeSpanString(minOf(time, now), now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
        }
    }
}
