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
        assertEquals(emptySet<Topic>(), Topic.of("Concert tonight in Byblos"))
    }

    @Test fun realHeadlinesFromDecember2026() {
        fun has(t: Topic, s: String) = assertTrue("$t should match: $s -> ${Topic.of(s)}", t in Topic.of(s))
        has(Topic.CLOSURE, "Hezbollah blocks Beirut roads for hours")
        has(Topic.CLOSURE, "لبنان.. «حزب الله» يقطع طرقًا رئيسية في بيروت والبقاع")
        has(Topic.CLOSURE, "Lebanese army reopens major roads as Hezbollah protests enter 23rd day")
        has(Topic.CLOSURE, "التحكم المروري: إعادة فتح أوتوستراد زياد الرحباني بالاتجاهين")
        has(Topic.SECURITY, "Lebanon Erupts in Protests as Hezbollah Disarmament Row Escalates")
        assertFalse(Topic.TRAFFIC in Topic.of("Lebanese police bust drug trafficking ring"))

        val roads = Sources.FEEDS.first { it.id == "roads-ar" }
        fun kept(title: String, source: String) =
            Sources.toItems(roads, listOf(FeedParser.Entry("$title - $source", "https://a.test", source, now)), now).singleOrNull()
        assertNull(kept("حريق في ناقلة نفط شرق هرمز إثر اصطدامها بلغم", "Lebanon ON"))
        assertNull(kept("شرطة إمارة الشارقة: حادث سير يسفر عن وفاة 12 وإصابة 31", "annahar.com"))
        assertNull(kept("وفاة لاعب مغربي بحادث سير", "aljadeed"))
        assertNull(kept("Un jeune de 21 ans meurt dans un accident de la circulation", "Outre-mer La 1ère"))
        assertNotNull(kept("قطع طريق الحدث", "https://www.akhbaralyawm.com/"))
        assertEquals("akhbaralyawm.com", kept("قطع طريق الحدث", "https://www.akhbaralyawm.com/")!!.source)
        assertEquals("غارات على لبنان", kept("غارات على لبنان | تلفزيون سوريا", "تلفزيون سوريا")!!.title)
    }

    @Test fun lebaneseOutletsMustReportOnLebanon() {
        fun yes(title: String, source: String) = assertTrue(title, Place.isLebanon(title, source))
        fun no(title: String, source: String) = assertFalse(title, Place.isLebanon(title, source))
        no("43 Dead and Injured in UAE Traffic Accident", "Daily Beirut")
        no("قاض أميركي يوقف مؤقتاً ترحيل آلاف اللاجئين الصوماليين", "annahar.com")
        no("أفغانستان تعلن تنفيذ ضربات جوية لمنشأة داخل باكستان", "annahar.com")
        no("ترامب: على إيران أن تتصرف بعقلانية وإلا سنقضي عليها", "MTV Lebanon")
        no("عاصفة مطرية تهدد أوسع حركة سفر في الولايات المتحدة منذ 20 عاما | AlMada - أخبار لبنان والعالم", "Howl.link")
        no("Car crash in Israel kills two", "LBCI Lebanon")
        no("قتلى بغرق سفينة قبالة سواحل طرابلس الليبية", "MTV Lebanon")
        no("Clint Eastwood, géant de Hollywood, est mort à 96 ans", "L'Orient-Le Jour")
        yes("28 طريقاً مقطوعاً.. ومطار بيروت معزول!", "IMLebanon")
        yes("عدد من المحتجين قطعوا طريق الناعمة", "Elnashra")
        yes("قطع طريق الحدث", "akhbaralyawm.com")
        yes("ارتفاع بأسعار المحروقات...", "LBCI Lebanon")
        yes("قتيل بحادث سير على أوتوستراد الميناء – طرابلس", "Lebanon ON")
        yes("الدفاع المدني: إنقاذ شخصين سقطا عن سقالة", "IMLebanon")
        yes("غارة إسرائيلية على بلدة حدودية", "MTV Lebanon")
        yes("Lebanese family killed in Dubai crash", "Reuters")
    }

    private fun report(title: String, ageMin: Long, source: String, lang: String = "ar") =
        Item(title, "https://x.test/$source$ageMin", source, now - ageMin * 60_000, lang, Topic.of(title))

    @Test fun oneEventBecomesOneCard() {
        val filler = (1..40).map { report("خبر رقم مختلف تماما ${"ابتثجحخدذرزسشصضطظعغفقكلمنهوي"[it % 28]}$it", 200L + it, "X$it") }
        val stories = Stories.group(filler + listOf(
            report("موقع مطار رفيق الحريري الدولي يتعرض للقرصنة للمرة الثانية", 10, "VDL NEWS"),
            report("تعرّض موقع مطار رفيق الحريري الدولي للقرصنة للمرّة الثانية الليلة", 60, "MTV Lebanon")))
        val hacked = stories.first()
        assertEquals(listOf("VDL NEWS", "MTV Lebanon"), hacked.reports.map { it.source })
        assertEquals(1, hacked.others)
    }

    @Test fun differentRoadsStaySeparate() {
        fun apart(a: String, b: String, lang: String) =
            assertEquals("$a / $b", 2, Stories.group(listOf(report(a, 5, "A", lang), report(b, 9, "B", lang))).size)
        apart("قطع طريق قصقص احتجاجاً على توقيفات حادثة الكولا", "قطع طريق عائشة بكار وكورنيش المزرعة احتجاجاً على توقيفات حادثة الكولا", "ar")
        apart("Lebanese army reopens Beirut roads after Hezbollah supporters block them", "Hezbollah supporters block Beirut roads as protests expand", "en")
        apart("Two killed in car crash on Damour highway", "Two killed in car crash on Zahle highway", "en")
        apart("التحكم المروري: قتيل و10 جرحى في 9 حوادث سير", "التحكم المروري: قتيلان و9 جرحى في 7 حوادث سير", "ar")
    }

    @Test fun hidesWhatTheReaderAskedTo() {
        val crash = report("هل يتكرر حادث سير البترون؟", 5, "MTV Lebanon")
        val column = report("هل يدخل لبنان مرحلة جديدة؟", 5, "Annahar")
        assertTrue(Mutes().allows(column))
        assertFalse(Mutes(opinion = true).allows(column))
        assertTrue("hazards always stay", Mutes(opinion = true).allows(crash))
        assertFalse(Mutes(outlets = setOf("Annahar")).allows(column))
        assertFalse(Mutes(words = Alerts.parseWords("البترون")).allows(crash))
        assertFalse(Mutes(stories = setOf(column.key)).allows(column))
    }

    @Test fun findsStories() {
        val s = Story(listOf(report("قطع طريق المطار في بيروت", 5, "MTV Lebanon")))
        for (q in listOf("مطار", "المطار", "بيرو", "mtv", "طريق بيروت", "")) assertTrue(q, Stories.matches(s, Stories.query(q)))
        assertFalse(Stories.matches(s, Stories.query("طرابلس")))
    }

    @Test fun realHeadlinesFromBoxingDay2026() {
        fun yes(title: String, source: String) = assertTrue(title, Place.isLebanon(title, source))
        fun no(title: String, source: String) = assertFalse(title, Place.isLebanon(title, source))
        yes("تعرّض موقع مطار رفيق الحريري الدولي للقرصنة للمرّة الثانية الليلة", "MTV Lebanon")
        yes("\"الحزب\" في الشارع من جديد... ومحاولة لاستدراج الجيش للصدام معه!", "MTV Lebanon")
        yes("Two Bodies with Gunshot Wounds Found in Wadi Khaled", "Daily Beirut")
        yes("حرارة فوق معدلاتها اليوم… والطقس يتقلّب بدءاً من السبت", "Lebanon Debate")
        no("وفاة نجم برازيلي سابق بحادث سير", "aljadeed")
        no("السلطات السورية أعلنت توقيف نائب سابق لوزير الدفاع في عهد الأسد ونجله", "Elnashra")
        no("كتائب “حزب الله” تعلن استهداف قاعدة أميركية في الكويت", "IMLebanon")
        assertFalse(Topic.WEATHER in Topic.of("لبنان في عين العاصفة"))
        assertFalse(Topic.POLITICS in Topic.of("التهديد الرئيسي من الذكاء الاصطناعي"))
        assertEquals("لبنان الأغلى", Sources.cleanTitle("لبنان الأغلى | ليبانون فايلز - موقع مستقل - اخبار لبنان والعالم", "Lebanonfiles"))
    }

    @Test fun readsNewsSitemapsAndSections() {
        val map = """<?xml version="1.0"?><urlset xmlns:news="http://www.google.com/schemas/sitemap-news/0.9" xmlns:video="http://www.google.com/schemas/sitemap-video/1.1"
            xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"><url><loc>https://www.mtv.com.lb/news/1</loc><lastmod>2026-12-24T08:57:07+02:00</lastmod>
            <video:video><video:title>wrong</video:title></video:video>
            <news:news><news:publication><news:name>MTV</news:name></news:publication><news:publication_date>2026-12-24T08:57:07+02:00</news:publication_date>
            <news:title>قطع طريق الكولا</news:title></news:news></url></urlset>"""
        val e = FeedParser.parse(map.byteInputStream()).single()
        assertEquals("قطع طريق الكولا", e.title)
        assertEquals("https://www.mtv.com.lb/news/1", e.link)
        assertEquals(1798095427000L, e.time)
        val rss = """<rss><channel><item><title>A</title><link>https://a.test</link><category>لبنان</category><category>x</category></item></channel></rss>"""
        assertEquals(listOf("لبنان", "x"), FeedParser.parse(rss.byteInputStream()).single().sections)
    }

    @Test fun trustsTheOutletsOwnSections() {
        val feed = Sources.FEEDS.first { it.id == "imlebanon-ar" }
        fun kept(title: String, section: String, age: Long = 5) =
            Sources.toItems(feed, listOf(FeedParser.Entry(title, "https://a.test", "", now - age * 60_000, listOf(section))), now).singleOrNull()
        assertNotNull("filed under Lebanon", kept("محفوض: ساعة الحسم آتية", "لبنان"))
        assertNull(kept("حادث سير مروع يودي بحياة خمسة", "أخبار دولية"))
        assertNotNull("abroad, but about Lebanon", kept("ماكرون يستقبل الرئيس اللبناني", "أخبار دولية"))
        assertNull("too old", kept("محفوض: ساعة الحسم آتية", "لبنان", age = 25 * 60))
        // Google carries the same headline without the section.
        assertTrue(Sources.isAbroad(report("حادث سير مروع يودي بحياة خمسة", 1, "IMLebanon")))
        assertFalse(Sources.isAbroad(report("حادث سير مروع في جونية", 1, "IMLebanon")))
    }

    private fun places(title: String) = Spots.of(title).map { it.names.first() }.toSet()

    @Test fun placesAreInsideLebanon() {
        for (s in Spots.ALL) {
            // The outline is coarse at the coast and the borders, so allow two kilometres.
            val d = 0.02
            assertTrue("${s.names}", listOf(0.0 to 0.0, d to 0.0, -d to 0.0, 0.0 to d, 0.0 to -d).any { (a, b) -> Outline.contains(s.lat + a, s.lon + b) })
        }
        val all = Spots.ALL.flatMap { it.names }
        assertEquals("a name means one place", all.size, all.toSet().size)
        assertFalse("Damascus", Outline.contains(33.51, 36.29))
        assertFalse("the sea", Outline.contains(33.9, 35.3))
    }

    @Test fun findsWhereItHappened() {
        assertEquals(setOf("ضهر البيدر"), places("حادث سير مروع على طريق ضهر البيدر"))
        assertEquals("a suburb, not the capital as well", setOf("الطيونه"), places("قطع طريق الطيونة في بيروت"))
        assertEquals(setOf("مطار رفيق الحريري"), places("Beirut airport road blocked by protesters in Beirut"))
        assertEquals("joined-on words", setOf("البقاع"), places("انزلاق شاحنة بالبقاع"))
        assertEquals("a town, not its district as well", setOf("حلبا"), places("حريق في حلبا - عكار"))
        assertEquals(setOf("صيدا", "مدينه صور"), places("زحمة سير بين صيدا ومدينة صور"))
        assertEquals("with pictures, not in Tyre", emptySet<String>(), places("بالصور: حريق كبير"))
        assertEquals(setOf("بنت جبيل"), places("غارة على أطراف بنت جبيل"))
        for (t in listOf("مجلس الوزراء يقر الموازنة", "لبنان يسجل رقماً قياسياً بأكبر أرزة بشرية", "سرعة عالية وراء الحادث", "للمرة الأولى في لبنان",
            "تجاوز الخطوط الحمراء", "القوة الناعمة", "نازحون في الخيام", "نقل المصابين جواً وبراً")) assertEquals(t, emptySet<String>(), places(t))
    }

    @Test fun measuresHowNear() {
        val jounieh = Near(33.981, 35.618, 10)
        val zouk = Spots.of("حادث سير في زوق مصبح")
        assertTrue(jounieh.covers(zouk))
        assertEquals(3.1, jounieh.distance(zouk)!!, 0.3)
        assertFalse(jounieh.covers(Spots.of("حادث سير في طرابلس")))
        assertTrue("inside the district", jounieh.covers(Spots.of("عاصفة تضرب كسروان")))
        assertFalse("nowhere is not near", jounieh.covers(emptyList()))
        assertNull(jounieh.distance(emptyList()))
        // Known road distance aside, Beirut to Tripoli is about 68 km as the crow flies.
        assertEquals(68.0, Spots.of("بيروت")[0].distance(34.434, 35.844), 2.0)
    }

    @Test fun alertsOnlyForPlacesNearby() {
        val near = report("حادث سير في زوق مصبح", 5, "A")
        val far = report("حادث سير في طرابلس", 5, "A")
        val nowhere = report("حادث سير مروع اليوم", 5, "A")
        val here = Near(33.981, 35.618, 10)
        fun picked(words: List<String>, n: Near?) = Alerts.pick(listOf(near, far, nowhere), emptySet(), setOf(Topic.ACCIDENT), words, now, n).map { it.key }.toSet()
        assertEquals(setOf(near.key), picked(emptyList(), here))
        assertEquals("chosen words count anywhere", setOf(near.key, far.key), picked(Alerts.parseWords("طرابلس"), here))
        assertEquals(3, picked(emptyList(), null).size)
    }

    @Test fun quietTopicsSurviveBusyDays() {
        val m = LinkedHashMap<String, Item>()
        repeat(2000) { i -> item("Politics story $i", i.toLong()).copy(link = "https://x.test/p$i", topics = setOf(Topic.POLITICS)).let { m[it.key] = it } }
        val crash = item("Car crash in Zahle", 5000).copy(link = "https://x.test/crash").also { m[it.key] = it }
        Retention.trim(m, now)
        assertTrue(crash.key in m)
        assertTrue(m.size < 1000)
    }

    @Test fun oneEventAlertsOnce() {
        val a = item("قطع طريق قصقص احتجاجاً على توقيفات حادثة الكولا", 30)
        val b = item("بالفيديو: قطع طريق قصقص احتجاجاً على توقيفات الكولا!", 20)
        val c = item("قطع طريق المطار", 10)
        val topics = setOf(Topic.CLOSURE)
        assertEquals(listOf(c, a), Alerts.pick(listOf(a, b, c), emptySet(), topics, emptyList(), now))
        assertEquals(listOf(c), Alerts.pick(listOf(a, b, c), setOf(a.key), topics, emptyList(), now))
    }

    @Test fun differentEventsAreNeverMerged() {
        fun differ(x: String, y: String) = assertFalse("$x / $y", Topic.sameEvent(x, y))
        differ("Car crash in Batroun", "Car crash in Zahle")
        differ("Two killed in car crash on Damour highway", "Two killed in car crash on Jiyeh highway")
        differ("قتيل وجريحان في حادث سير على أوتوستراد جونية", "قتيل وجريحان في حادث سير على أوتوستراد الدامور")
        differ("غارة إسرائيلية تستهدف بلدة عيتا الشعب", "غارة إسرائيلية تستهدف بلدة كفركلا")
    }

    @Test fun waitsWhenASiteSaysItIsBusy() {
        val s = Schedule(90_000)
        s.failed(0, busy = true)
        s.hurry(1_000)
        assertFalse(s.isDue(Schedule.BUSY_MS - 1))
        assertTrue(s.isDue(Schedule.BUSY_MS))
    }

    @Test fun dropsAmericanTownsCalledLebanon() {
        assertFalse(Sources.isAboutTheCountry("Crash closes road in Lebanon County", "WGAL"))
        assertFalse(Sources.isAboutTheCountry("Lebanon, Pa. police seek suspect", "abc27"))
        assertFalse(Sources.isAboutTheCountry("Lebanon, Tennessee mayor speaks", "WSMV"))
        assertTrue(Sources.isAboutTheCountry("Lebanon's parliament meets", "Reuters"))
        assertTrue(Sources.isAboutTheCountry("Ohio senator visits Beirut", "AP"))
    }

    @Test fun futureDatesAreClamped() {
        val e = FeedParser.Entry("Cabinet meets in Lebanon", "https://a.test", "X", now + 9_000_000)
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

    private val table = "<p>وأما سعر المازوت فتراجع 29 ألفاً، وبقي سعر الغاز على حاله</p><p>البنزين 95 أوكتان: 2.134.000 ليرة</p><p>البنزين 98 أوكتان: 2.152.000 (+5000)</p>" +
        "<p>المازوت&nbsp;: 1,956,000 ليرة</p><p>&#x627;لغاز : 1.664.000 (0000)</p>"

    @Test fun readsFuelPrices() {
        val f = Fuel.parse("<script>var a='95: 9.999.999'</script>$table", now, "MTV Lebanon", "https://x.test/1")!!
        assertEquals(listOf(2_134_000L, 2_152_000L, 1_956_000L, 1_664_000L), listOf(f.petrol95, f.petrol98, f.diesel, f.gas))
        assertEquals(f.gas, Fuel.fromJson(f.toJson()).gas)
        // Anything incomplete or odd is refused rather than shown.
        assertNull(Fuel.parse(table.replace("1.664.000", "—"), now, "", ""))
        assertNull(Fuel.parse(table.replace("2.152.000", "2.052.000"), now, "", ""))
        assertNull(Fuel.parse(table.replace("1,956,000", "91,956,000"), now, "", ""))
        assertTrue(Fuel.isAbout("أسعارٌ جديدة للمحروقات... هكذا أصبحت"))
        assertTrue(Fuel.isAbout("ارتفاع البنزين وتراجع المازوت في لبنان"))
        assertFalse(Fuel.isAbout("Cabinet meets in Baabda"))
        assertTrue(Fuel.isCurrent(f, now + 13 * 24 * 3600_000L))
        assertFalse(Fuel.isCurrent(f, now + 15 * 24 * 3600_000L))
    }

    private fun page(name: String) = javaClass.classLoader!!.getResource("$name.html")!!.readText()

    @Test fun readsTheAirportBoard() {
        val a = Airport.parse(page("arrivals_en"))
        assertEquals(10, a.size)
        val f = a[0]
        assertEquals(listOf("2026-12-26", "08:00", "IA 1303", "Al Najaf", "Arrived", "07:35"), listOf(f.day, f.time, f.number, f.city, f.status, f.actual))
        assertEquals(-25, f.late)
        assertEquals(1798264800000L, f.done) // 08:00 in Beirut, two hours ahead of Greenwich.
        assertEquals("2026-12-27", a.last().day)
        assertEquals("", a.last().status)
        val d = Airport.parse(page("departures_ar"))
        assertEquals("جينيف", d[0].city)
        assertEquals("تم اغلاق البوابة", d[0].status)
        val board = Board(a, now)
        assertEquals(10, board.current(f.done).size)
        assertEquals(9, board.current(f.done + 31 * 60_000).size)
        assertEquals(40, Flight("2026-12-26", "23:50", "ME 1", "X", "", "00:30").late)
        assertEquals("Retardé", Airport.status("Delayed", "fr"))
        assertTrue(Airport.parse("<html>Down for maintenance</html>").isEmpty())
    }

    @Test fun recognisesElectricityNews() {
        for (t in listOf("كهرباء لبنان: زيادة ساعات التغذية", "رفع تسعيرة المولدات", "EDL announces longer power cuts", "Électricité du Liban : retour du courant", "Lebanon solar firm signs deal")) assertTrue(t, Power.isAbout(t))
        for (t in listOf("Cabinet meets in Baabda", "إقفال طريق ضهر البيدر", "Seven killed on the road", "هل يهرب اللبنانيون إلى السيارات الكهربائية؟")) assertFalse(t, Power.isAbout(t))
    }

    @Test fun widgetPutsUrgentAndRoadsFirst() {
        fun one(title: String, min: Long) = Story(listOf(report(title, min, "S")))
        val politics = one("مجلس الوزراء يجتمع في بعبدا لبحث الموازنة", 1)
        val oldCrash = one("حادث سير في صيدا يسفر عن جرحى", 20 * 60)
        val crash = one("حادث سير على أوتوستراد جونية يسفر عن جريحين", 90)
        val farCrash = one("حادث سير في صور يسفر عن جريحين", 30)
        val road = one("إقفال طريق ضهر البيدر بسبب الثلوج", 300)
        val gone = one("إقفال طريق ترشيش بسبب الثلوج", 25 * 60)
        val all = listOf(politics, farCrash, crash, road, oldCrash, gone)
        fun pick(n: Int, near: Near? = null, quiet: Set<Topic> = emptySet()) = NewsWidget.pick(all, near, quiet, now, n)
        assertEquals(listOf(farCrash, road, crash), pick(3))
        assertEquals(listOf(crash), pick(1, Near(33.98, 35.62, 10)))
        assertEquals(listOf(farCrash, road, crash, oldCrash, politics), pick(7))
        assertFalse(politics in pick(7, quiet = politics.topics.toSet() + Topic.POLITICS))
        val talk = one("تصعيد امني محتمل بعد تعثر المفاوضات ووقف اطلاق النار", 1)
        val raid = one("غارة اسرائيلية على بلدة الخيام", 40)
        assertTrue(Topic.SECURITY in talk.topics && Topic.SECURITY in raid.topics)
        assertEquals(raid, NewsWidget.pick(listOf(talk, raid), null, emptySet(), now, 1).single())
        val remark = one("خبير: غارة اسرائيلية على الخيام محتملة", 2)
        assertEquals(raid, NewsWidget.pick(listOf(remark, raid), null, emptySet(), now, 1).single())
        assertFalse(Stories.isRemark(report("عاجل: غارة على بلدة الخيام", 1, "S")))
        assertFalse(Place.isLebanon("Araghchi: No Serious Ceasefire Negotiations with the US", "MTV Lebanon"))
        assertTrue(Place.isLebanon("Araghchi arrives in Beirut for talks", "MTV Lebanon"))
        assertTrue(NewsWidget.pick(emptyList(), null, emptySet(), now, 3).isEmpty())
    }
}
