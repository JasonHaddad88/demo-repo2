package com.webneneh.app

/** Decides which stories deserve a notification. */
object Alerts {
    const val MAX_AGE_MS = 3 * 60 * 60 * 1000L
    private const val SAME_EVENT_MS = 6 * 60 * 60 * 1000L

    fun parseWords(s: String): List<String> =
        s.split(',', '،', '\n').map { Topic.normalize(it).trim() }.filter { it.length >= 2 }.distinct()

    /** With [near], topics only count for stories that name a place around the reader. */
    fun matches(item: Item, topics: Set<Topic>, words: List<String>, near: Near? = null): Boolean {
        if (item.topics.any { it in topics } && (near == null || near.covers(Spots.of(item.title)))) return true
        return mentions(item.title, words)
    }

    fun mentions(title: String, words: List<String>): Boolean {
        val t = Topic.normalize(title)
        return words.any { w ->
            // Latin words must start a word; Arabic ones may carry a prefix such as "in" or "the".
            if (w.first() in '\u0600'..'\u06FF') w in t else " $w" in t
        }
    }

    fun pick(items: List<Item>, known: Set<String>, topics: Set<Topic>, words: List<String>, now: Long, near: Near? = null): List<Item> {
        val recent = items.filter { now - it.time <= SAME_EVENT_MS }
        val told = recent.filter { it.key in known }.toMutableList()
        // Oldest first, so the outlet that broke the story is the one that notifies.
        return recent.filter { it.key !in known && now - it.time <= MAX_AGE_MS && matches(it, topics, words, near) }
            .sortedBy { it.time }
            .filter { new -> (told.none { Topic.sameEvent(it.title, new.title) }).also { if (it) told += new } }
            .sortedByDescending { it.time }
    }
}
