package com.webneneh.app

import org.json.JSONArray
import org.json.JSONObject

data class Item(
    val title: String,
    val link: String,
    val source: String,
    val time: Long,
    val lang: String,
    val topics: Set<Topic>
) {
    /** The same story from two feeds has the same key. */
    val key: String = Topic.normalize(title).trim()

    fun toJson(): JSONObject = JSONObject().put("t", title).put("l", link).put("s", source)
        .put("d", time).put("g", lang).put("o", JSONArray(topics.map { it.name }))

    companion object {
        fun fromJson(o: JSONObject): Item {
            val names = o.getJSONArray("o")
            return Item(
                o.getString("t"), o.getString("l"), o.getString("s"), o.getLong("d"), o.getString("g"),
                (0 until names.length()).mapNotNull { i ->
                    Topic.entries.firstOrNull { it.name == names.getString(i) }
                }.toSet()
            )
        }
    }
}
