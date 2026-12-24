package com.webneneh.app

import java.net.URLEncoder

/** One live feed. [everySec] is how often it is checked while the app is on screen. */
class Feed(
    val id: String,
    val url: String,
    val lang: String,
    val name: String?,
    val everySec: Long,
    /** Only headlines on this topic are kept. */
    val topic: Topic? = null
)

object Sources {
    private val REGION = mapOf("ar" to "hl=ar&gl=LB&ceid=LB:ar", "en" to "hl=en&gl=US&ceid=US:en", "fr" to "hl=fr&gl=FR&ceid=FR:fr")

    private fun search(id: String, lang: String, everySec: Long, query: String, topic: Topic? = null) = Feed(
        "$id-$lang", "https://news.google.com/rss/search?q=${URLEncoder.encode(query, "UTF-8")}&${REGION[lang]}",
        lang, null, everySec, topic
    )

    // Google News covers the Lebanese outlets, including those without a feed of their own.
    val FEEDS = listOf(
        Feed("naharnet-en", "https://www.naharnet.com/tags/lebanon/en/feed.atom", "en", "Naharnet", 60),
        search("news", "ar", 90, "لبنان when:1d"),
        search("news", "en", 90, "Lebanon (Beirut OR Lebanese) when:1d"),
        search("news", "fr", 120, "Liban (Beyrouth OR libanais) when:1d"),
        search("roads", "ar", 90, "لبنان (\"حادث سير\" OR \"قطع طريق\" OR \"زحمة سير\" OR \"التحكم المروري\" OR \"إقفال طريق\") when:3d"),
        search("roads", "en", 180, "Lebanon Beirut (\"road closed\" OR \"traffic\" OR \"car crash\" OR \"road accident\") when:7d"),
        search("roads", "fr", 180, "Liban (\"accident de la route\" OR embouteillages OR \"route coupée\") when:7d"),
        search("alerts", "ar", 120, "لبنان (عاصفة OR حريق OR هزة OR الطقس OR المحروقات) when:2d"),
        search("records", "ar", 3600, "لبنان \"غينيس\"", Topic.RECORD),
        search("records", "en", 3600, "Lebanon Lebanese \"Guinness World Record\"", Topic.RECORD),
        search("records", "fr", 3600, "Liban libanais \"record du monde\"", Topic.RECORD)
    )

    private val AMERICAN = listOf(
        "pennsylvania", "tennessee", "tenn", "ohio", "oregon", "indiana", "missouri", "kentucky", "illinois",
        "new hampshire", "connecticut", "new jersey", "virginia", "lebanon pa", "lebanon county", "lebanon valley",
        "lebanon township", "lebanon high school", "wilson county", "boone county", "warren county", "south lebanon ohio",
        "west lebanon", "new lebanon", "mt lebanon", "lebtown", "lebanon daily news", "lebanon democrat",
        "lebanon reporter", "lebanon express", "wgal", "abc27", "wvlt", "wsmv", "wkrn", "wthr", "wlwt", "kval", "koin"
    ).map { " $it " }
    private val COUNTRY = listOf("beirut", "lebanese", "hezbollah", "israel", "tripoli", "bekaa", "lebanon s")
        .map { " $it" }

    /** English searches also return news from American towns and counties called Lebanon. */
    fun isAboutTheCountry(title: String, source: String): Boolean {
        val t = Topic.normalize("$title | $source")
        return AMERICAN.none { it in t } || COUNTRY.any { it in t }
    }

    /** Automatic pages that are not news. */
    private val JUNK = listOf("spaceref")

    /** Some outlets are listed by their web address. */
    private fun cleanSource(s: String) = s.trim().removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    /** Drops the outlet's own name from the end: "Headline | Outlet". */
    private fun cleanTitle(s: String, source: String): String {
        val t = s.trim()
        for (sep in listOf(" | ", " - ", " – ")) if (t.endsWith(sep + source)) return t.removeSuffix(sep + source).trim()
        return t
    }

    fun toItems(feed: Feed, entries: List<FeedParser.Entry>, now: Long): List<Item> = entries.mapNotNull { e ->
        val source = cleanSource(e.source.ifEmpty { feed.name ?: return@mapNotNull null })
        val title = cleanTitle(e.title.removeSuffix(" - ${e.source}"), source)
        if (title.isEmpty() || (feed.lang == "en" && !isAboutTheCountry(title, source))) return@mapNotNull null
        if (JUNK.any { it in source.lowercase() } || !Place.isLebanon(title, source)) {
            // The general news search is already about Lebanon, even when the headline does not say so.
            if (!feed.id.startsWith("news-") || JUNK.any { it in source.lowercase() }) return@mapNotNull null
        }
        // An undated item cannot be shown as "live", and a clock ahead of ours must not pin it on top.
        val time = minOf(e.time ?: return@mapNotNull null, now)
        // Never file a story from abroad under, say, accidents: that could set off an alert.
        val topics = if (Place.isLebanon(title, source)) Topic.of(title) else emptySet()
        if (feed.topic != null && feed.topic !in topics) return@mapNotNull null
        Item(title, e.link, source, time, feed.lang, topics)
    }
}
