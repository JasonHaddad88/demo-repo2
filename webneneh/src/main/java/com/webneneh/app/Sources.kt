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

    private fun outlets(id: String, lang: String, everySec: Long, period: String, vararg sites: String) =
        search(id, lang, everySec, sites.joinToString(" OR ", "(", ") when:$period") { "site:$it" })

    // Google News carries the Lebanese outlets. They are asked for in small groups because each
    // answer holds at most 100 stories, and because Google refuses too many separate requests.
    val FEEDS = listOf(
        Feed("naharnet-en", "https://www.naharnet.com/tags/lebanon/en/feed.atom", "en", "Naharnet", 60),
        outlets("tv", "ar", 90, "12h", "mtv.com.lb", "lbcgroup.tv", "aljadeed.tv", "otv.com.lb"),
        outlets("wire", "ar", 90, "12h", "nna-leb.gov.lb", "elnashra.com", "imlebanon.org", "vdlnews.com"),
        outlets("papers", "ar", 120, "6h", "annahar.com", "lebanondebate.com", "al-akhbar.com", "lebanon24.com"),
        outlets("press", "en", 180, "2d", "mtv.com.lb", "lbcgroup.tv", "today.lorientlejour.com", "the961.com"),
        outlets("press", "fr", 240, "2d", "lorientlejour.com", "icibeyrouth.com"),
        search("news", "ar", 90, "لبنان when:1d"),
        search("news", "en", 120, "Lebanon (Beirut OR Lebanese) when:1d"),
        search("news", "fr", 180, "Liban (Beyrouth OR libanais) when:1d"),
        search("roads", "ar", 90, "لبنان (\"حادث سير\" OR \"قطع طريق\" OR \"زحمة سير\" OR \"التحكم المروري\" OR \"إقفال طريق\") when:3d"),
        search("roads", "en", 300, "Lebanon Beirut (\"road closed\" OR \"traffic\" OR \"car crash\" OR \"road accident\") when:7d"),
        search("roads", "fr", 300, "Liban (\"accident de la route\" OR embouteillages OR \"route coupée\") when:7d"),
        search("alerts", "ar", 180, "لبنان (عاصفة OR حريق OR هزة OR الطقس OR المحروقات) when:2d"),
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

    /** Broadcast listings and author pages that outlets publish among their news. */
    private val LISTINGS = listOf(
        "النشره المسائيه", "نشره الاخبار", "عناوين النشره", "مقدمه النشره", "برامج حواريه", "برامج متنوعه", "تابعوا حلقه", "اخر اخبار", "نشره المساء", "نشره الظهر", "مقدمات نشرات", "مقدمه نشره", "خاص النشره", "النشره اخبار",
        "news bulletin", "talk shows", "midday news", "prime time news", "libanais d ailleurs", "en continu", "le carnet", "نشرات الاخبار"
    )
    private val EPISODE = Regex(" (season|saison|episode|الحلقه) \\d| الموسم (\\d|الاول|الثاني|الثالث|الرابع|الخامس)")
    private fun isListing(title: String): Boolean {
        val t = Topic.normalize(title)
        return LISTINGS.any { it in t } || EPISODE.containsMatchIn(t) || t.trim().count { it == ' ' } < 2
    }

    /** Some outlets are listed by their web address. */
    private fun cleanSource(s: String) = s.trim().removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    /** Drops the outlet's own name from the end: "Headline | Outlet". */
    fun cleanTitle(s: String, source: String): String {
        var t = s.trim()
        for (sep in listOf(" | ", " - ", " – ")) if (t.endsWith(sep + source)) t = t.removeSuffix(sep + source).trim()
        val slogan = Topic.normalize(t.substringAfterLast(" | ", ""))
        if (SLOGANS.any { it in slogan }) t = t.substringBeforeLast(" | ").trim()
        // "Here is Lebanon" is an outlet, not a place in the story.
        return t.removePrefix("هنا لبنان ").replace(CUT_OFF, "").trim()
    }
    /** Words that give away an outlet describing itself after the headline. */
    private val SLOGANS = listOf(" موقع", " الموقع", " اخبار", " نشره ", " news", " website", " site ", " actualites", " ليبانون", " lebanon files")
    private val CUT_OFF = Regex("\\s*[-–|]\\s*(\\.{2,}|…)?$")

    /** Raise this whenever headlines are cleaned differently. */
    const val RULES = 2

    /** A saved story by today's rules, or null when it no longer belongs. */
    fun rejudge(i: Item): Item? {
        val title = cleanTitle(i.title, i.source)
        if (isListing(title) || !Place.isLebanon(title, i.source)) return null
        return i.copy(title = title, topics = Topic.of(title))
    }

    /** Stories already judged, by headline and outlet. Feeds repeat nearly all of theirs at every check. */
    private val judged = object : LinkedHashMap<String, Item?>(512, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Item?>) = size > 4000
    }

    fun toItems(feed: Feed, entries: List<FeedParser.Entry>, now: Long): List<Item> = entries.mapNotNull { e ->
        // An undated item cannot be shown as "live", and a clock ahead of ours must not pin it on top.
        val time = minOf(e.time ?: return@mapNotNull null, now)
        val from = e.source.ifEmpty { feed.name ?: return@mapNotNull null }
        val id = "${feed.lang}|$from|${e.title}"
        val item = synchronized(judged) {
            if (id !in judged) judged[id] = judge(e, from, feed.lang, time)
            judged[id]
        } ?: return@mapNotNull null
        if (feed.topic != null && feed.topic !in item.topics) return@mapNotNull null
        if (item.time == time && item.link == e.link) item else item.copy(time = time, link = e.link)
    }

    /** The entry as a story, or null when it is not news about Lebanon. */
    private fun judge(e: FeedParser.Entry, from: String, lang: String, time: Long): Item? {
        val source = cleanSource(from)
        val title = cleanTitle(e.title.removeSuffix(" - ${e.source}"), source)
        if (title.isEmpty() || (lang == "en" && !isAboutTheCountry(title, source))) return null
        if (JUNK.any { it in source.lowercase() } || isListing(title) || !Place.isLebanon(title, source)) return null
        return Item(title, e.link, source, time, lang, Topic.of(title))
    }
}
