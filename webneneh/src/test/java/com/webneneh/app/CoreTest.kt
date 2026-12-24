package com.webneneh.app

import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private val now = 1_800_000_000_000L
    private fun item(title: String, ageMin: Long = 1) =
        Item(title, "https://x.test/a", "S", now - ageMin * 60_000, "en", Topic.of(title))

    @Test fun readsGoogleNewsRss() {
        val rss = """<?xml version="1.0"?><rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/"><channel><title>Feed</title><link>https://f.test</link>
            <item><title>Beirut highway reopens - L'Orient Today</title><link>https://news.google.com/rss/articles/abc?oc=5</link><guid>abc</guid>
            <pubDate>Thu, 24 Dec 2026 08:15:00 GMT</pubDate><description>&lt;a href="x"&gt;y&lt;/a&gt;</description><source url="https://today.lorientlejour.com">L'Orient Today</source>
            <media:group><media:title>Wrong</media:title></media:group></item>
            <item><title>No date - X</title><link>https://a.test</link><source url="u">X</source></item>
            <item><title>Bad link</title><link>javascript:alert(1)</link></item></channel></rss>"""
        val e = FeedParser.parse(rss.byteInputStream())
        assertEquals(2, e.size)
        val items = Sources.toItems(Sources.FEEDS.first { it.id == "news-en" }, e, now)
        assertEquals(1, items.size)
        assertEquals("Beirut highway reopens", items[0].title)
        assertEquals("L'Orient Today", items[0].source)
        assertEquals(1798100100000L, FeedParser.parseDate("Thu, 24 Dec 2026 08:15:00 GMT"))
    }

    @Test fun readsAtom() {
        val atom = """<feed xmlns="http://www.w3.org/2005/Atom"><title>Naharnet</title>
            <entry><title>Storm hits Bekaa</title><link rel="enclosure" href="https://n.test/i.jpg"/><link rel="alternate" href="https://n.test/1"/>
            <published>2026-12-24T10:15:00+02:00</published><updated>2026-12-24T11:00:00+02:00</updated></entry></feed>"""
        val e = FeedParser.parse(atom.byteInputStream()).single()
        assertEquals("https://n.test/1", e.link)
        assertEquals(1798100100000L, e.time)
        val i = Sources.toItems(Sources.FEEDS.first { it.id == "naharnet-en" }, listOf(e), now).single()
        assertEquals("Naharnet", i.source)
        assertEquals(setOf(Topic.WEATHER), i.topics)
    }

    @Test fun externalEntitiesAreNotLoaded() {
        val evil = """<!DOCTYPE r [<!ENTITY x SYSTEM "file:///etc/passwd">]><rss><channel><item><title>A &x;</title><link>https://a.test</link></item></channel></rss>"""
        val titles = try { FeedParser.parse(evil.byteInputStream()).map { it.title } } catch (_: Exception) { emptyList() }
        assertTrue(titles.none { "root:" in it })
    }

    @Test fun sortsHeadlinesInThreeLanguages() {
        fun has(t: Topic, s: String) = assertTrue("$t should match: $s -> ${Topic.of(s)}", t in Topic.of(s))
        has(Topic.ACCIDENT, "قتيل وجريحان في حادث سير على أوتوستراد جونية")
        has(Topic.ACCIDENT, "Two killed in car crash on Damour highway")
        has(Topic.ACCIDENT, "Un mort dans un accident de la route à Jbeil")
        has(Topic.CLOSURE, "محتجون يقطعون السير: قطع الطريق عند جسر الرينغ")
        has(Topic.CLOSURE, "إعادة فتح الطريق الدولية في ضهر البيدر")
        has(Topic.CLOSURE, "Routes coupées par la neige au Liban-Nord")
        has(Topic.TRAFFIC, "التحكّم المروري: زحمة سير خانقة على الدورة")
        has(Topic.TRAFFIC, "Heavy traffic at Nahr el-Kalb")
        has(Topic.WEATHER, "عاصفة قوية والأمطار تتسبب بسيول")
        has(Topic.WEATHER, "Tempête: le Liban se prépare")
        has(Topic.SECURITY, "غارة إسرائيلية على جنوب لبنان")
        has(Topic.ECONOMY, "ارتفاع أسعار المحروقات والبنزين")
        has(Topic.RECORD, "لبنان يدخل موسوعة غينيس بأكبر صحن حمص")
        assertEquals(emptySet<Topic>(), Topic.of("Cabinet meets in Baabda"))
    }

    @Test fun dropsAmericanTownsCalledLebanon() {
        assertFalse(Sources.isAboutTheCountry("Crash closes road in Lebanon County", "WGAL"))
        assertFalse(Sources.isAboutTheCountry("Lebanon, Pa. police seek suspect", "abc27"))
        assertFalse(Sources.isAboutTheCountry("Lebanon, Tennessee mayor speaks", "WSMV"))
        assertTrue(Sources.isAboutTheCountry("Lebanon's parliament meets", "Reuters"))
        assertTrue(Sources.isAboutTheCountry("Ohio senator visits Beirut", "AP"))
    }

    @Test fun futureDatesAreClamped() {
        val e = FeedParser.Entry("Lebanon news", "https://a.test", "X", now + 9_000_000)
        assertEquals(now, Sources.toItems(Sources.FEEDS.first { it.id == "news-en" }, listOf(e), now)[0].time)
    }

    @Test fun alertsOnlyForNewRecentMatches() {
        val crash = item("Car crash in Batroun")
        val old = item("Car crash in Aley", ageMin = 300)
        val seen = item("Car crash in Zahle")
        val other = item("Concert in Tripoli tonight")
        val all = listOf(crash, old, seen, other)
        assertEquals(listOf(crash), Alerts.pick(all, setOf(seen.key), setOf(Topic.ACCIDENT), emptyList(), now))
        assertEquals(setOf(crash, other), Alerts.pick(all, setOf(seen.key), setOf(Topic.ACCIDENT), Alerts.parseWords("tripoli, x"), now).toSet())
    }

    @Test fun alertWordsWorkInArabic() {
        val i = item("انقطاع المياه في طرابلس وبيروت")
        assertTrue(Alerts.matches(i, emptySet(), Alerts.parseWords("بيروت")))
        assertTrue(Alerts.matches(i, emptySet(), Alerts.parseWords("صيدا، طرابلس")))
        assertFalse(Alerts.matches(i, emptySet(), Alerts.parseWords("زحلة")))
        assertFalse(Alerts.matches(item("Entire city"), emptySet(), Alerts.parseWords("tire")))
    }

    @Test fun readsLiveFigures() {
        val one = """{"current":{"time":"2026-12-24T10:00","temperature_2m":17.4,"weather_code":61,"wind_speed_10m":12.0}}"""
        val w = Info.weather("[" + List(City.entries.size) { one }.joinToString(",") + "]")
        assertEquals(City.entries.size, w.size)
        assertEquals(17.4, w[0].temp, 0.0)
        assertEquals(R.string.sky_rain, Info.weatherText(w[0].code))
        val q = Info.quakes("""{"features":[{"properties":{"mag":3.1,"place":"8 km E of X","time":5,"url":"https://u"}},{"properties":{"mag":null}}]}""")
        assertEquals(3.1, q.single().magnitude, 0.0)
        assertEquals(89500.0, Info.rate("""{"result":"success","time_last_update_unix":10,"rates":{"USD":1,"LBP":89500}}""").lbpPerUsd, 0.0)
    }

    @Test fun itemsSurviveSaving() {
        val i = item("غارة على الجنوب")
        assertEquals(i, Item.fromJson(org.json.JSONObject(i.toJson().toString())))
    }
}
