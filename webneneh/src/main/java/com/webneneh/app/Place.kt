package com.webneneh.app

import java.util.Locale

/** Judges whether a story is about Lebanon. Lebanese outlets also report crashes, fires and politics from elsewhere. */
object Place {
    private fun split(s: String) = s.split(',').map { Topic.normalize(it).trim() }
    /** Matches at the start of a word, so that endings such as "Lebanon's" count too. */
    private fun starts(s: String) = split(s).map { " $it" }
    private fun whole(s: String) = split(s).map { " $it " }

    private val COUNTRY = (starts("لبنان,لبناني,lebanon,lebanese,liban,حزب الله,hezbollah,قوى الامن الداخلي,التحكم المروري,اليونيفيل,يونيفيل,unifil,finul")).toSet()

    private val TOWNS = starts(
        "بيروت,طرابلس,صيدا,مدينة صور,قضاء صور,زحلة,بعلبك,الهرمل,البقاع,عكار,جونية,جبيل,البترون,الكورة,زغرتا,بشري,المتن," +
        "كسروان,عاليه,الشوف,النبطية,مرجعيون,حاصبيا,جزين,الدامور,خلدة,الحازمية,ضهر البيدر,الضاحية الجنوبية,الاشرفية," +
        "نهر الكلب,قصقص,الكولا,الرينغ,القليعات,الناقورة,كفركلا,عيتا الشعب,صريفا,تبنين,جويا,العديسة,ميس الجبل,يارون,مارون الراس,عيترون," +
        "شبعا,كفرشوبا,الغازية,الزهراني,عدلون,الصرفند,حارة حريك,برج البراجنة,الغبيري,الشياح,المريجة,بعبدا,عين الرمانة,فرن الشباك," +
        "سن الفيل,برج حمود,انطلياس,ضبية,جل الديب,الزلقا,نهر الموت,برمانا,بكفيا,ضهور الشوير,بحمدون,صوفر,المديرج,شتورا,بر الياس," +
        "مجدل عنجر,تعلبايا,سعدنايل,اللبوة,عرسال,راشيا,جب جنين,مشغرة,القرعون,اميون,المنية,الضنية,القبيات,فنيدق,اهدن,فاريا,عيون السيمان," +
        "كفرذبيان,ريفون,عجلتون,المعاملتين,طبرجا,عمشيت,الناعمة,الجية,شحيم,بيت الدين,دير القمر,بعقلين,عرمون,بشامون,الشويفات,الاوزاعي," +
        "فردان,الجميزة,مار مخايل,الكرنتينا,السوديكو,بدارو,الطيونة,كورنيش المزرعة,الطريق الجديدة,بشارة الخوري,ساحة الشهداء,شارل الحلو,سليم سلام,زقاق البلاط,شارع الملا,وسط بيروت,بكركي,وادي خالد,زبقين,زوق مصبح,زوق مكايل,النقاش,جسر القصير," +
        "مطار رفيق الحريري,المطار القديمة,معبر العريضة,معبر المصنع,سينيق,اقليم الخروب,اقليم التفاح,جبل محسن,باب التبانة," +
        "ميرنا الشالوحي,جسر الصياد,المكلس,الفياضية,كفرشيما,غاليري سمعان,عائشة بكار,الليطاني,زوطر,كفرتبنيت,دير ميماس,القنطرة,بليدا,رميش,علما الشعب,طير حرفا,عين ابل,ياطر,برعشيت,مجدل سلم,الغندورية,قعقعية الجسر,النبي شيت,بريتال," +
        "beirut,beyrouth,sidon,saida,zahle,baalbek,bekaa,akkar,jounieh,byblos,jbeil,batroun,metn,keserwan,kesrouan," +
        "aley,chouf,nabatieh,nabatiye,hermel,damour,naqoura,tripoli,khiam,kfar kila,kfarkila,marjayoun,marjeyoun,hasbaya,jezzine,chtaura,antelias," +
        "dbayeh,baabda,dahiyeh,dahieh,litani,faraya,zgharta,koura,halba,arsal,broummana,bint jbeil,wadi khaled,qlayaat,zebqin,zibqin,zokak el blat,bkerki,bkerke,rafic hariri,rafik hariri,al malla street")

    // People and institutions that place a story in Lebanon without naming it.
    private val PEOPLE = whole(
        "عون,نواف سلام,نبيه بري,بري,جعجع,باسيل,جنبلاط,نعيم قاسم,قاسم,رجي,مرفأ بيروت,مصرف لبنان,عين التينة,القصر الجمهوري,المجلس النيابي,البطريرك الراعي,المفتي دريان,المفتي قبلان,سمير جعجع,الجميل,ريفي,ميقاتي,سعد الحريري,السنيورة,القاضي البيطار,قرار البيطار," +
        "aoun,nawaf salam,berri,geagea,bassil,jumblatt,qassem,joumblatt")

    private val HERE = COUNTRY + TOWNS + PEOPLE

    /** Every country but Lebanon, in the three languages, from the system's own list. */
    private val COUNTRIES: Set<String> by lazy {
        // Names that are also everyday words or Lebanese first names, or too close to home to rule a story out.
        val skip = mapOf("ar" to setOf("ML"), "en" to setOf("JO"), "fr" to setOf("MU"))
        val names = HashSet<String>()
        for (lang in listOf("ar", "en", "fr")) for (code in Locale.getISOCountries()) {
            if (code == "LB" || code == "PS" || code == "IL" || code in skip.getValue(lang)) continue
            val n = Topic.normalize(Locale("", code).getDisplayCountry(Locale(lang)))
            if (n.length < 5) continue
            names += n
            if (n.startsWith(" ال")) names += " " + n.substring(3)
        }
        names
    }
    private val ABROAD_WORDS = whole(
        "الامارات,امارات,ابوظبي,ابو ظبي,دبي,الشارقة,عجمان,الرياض,جدة,القاهرة,بغداد,اربيل,طهران,هرمز,مضيق هرمز,انقرة,اسطنبول,موسكو,كييف,لندن,باريس," +
        "برلين,مدريد,روما,بروكسل,نيويورك,كاليفورنيا,تكساس,لوس انجلوس,فلوريدا,بكين,طوكيو,الدوحة,المنامة,مسقط,صنعاء,عدن,الخرطوم,بنغازي,طرابلس الغرب," +
        "الرباط,الدار البيضاء,اميركا,امريكا,بريطانيا,روسيا,سوريا,غزة,رفح,خان يونس,الضفة الغربية,فلسطين,ترامب,ترمب,بوتين,زيلينسكي,ايزنكوت,نتنياهو,نتانياهو,بوكو حرام,الحوثي,الحوثيين,حوثيين,عهد الاسد,بشار الاسد,السلطات السورية,الخارجية السورية,صيدنايا,البنتاغون,الكرملين,البيت الابيض,واشنطن,هيغسيث,دمشق,حلب,حمص,السويداء,درعا," +
        "كوريا,هونغ كونغ,اوروبا,القارة الافريقية," +
        "uae,emirates,dubai,abu dhabi,sharjah,ksa,riyadh,jeddah,cairo,baghdad,tehran,hormuz,ankara,istanbul,moscow,kyiv,london,paris,berlin,madrid,rome," +
        "new york,california,texas,los angeles,florida,beijing,tokyo,doha,usa,u s,uk,britain,russia,syria,gaza,rafah,west bank,palestine,trump,putin,zelensky,eisenkot,netanyahu,houthi,houthis,pentagon,kremlin,white house,washington,damascus,aleppo,homs,jordan s,hong kong,korea," +
        "saydnaya,etats unis,emirats,arabie saoudite,le caire,teheran,ormuz,moscou,londres,mayotte,marseille,lyon,pekin,syrie,russie,damas,cisjordanie,californie,floride,coree")
    // Nationalities do not rule out a story that names Lebanon: "the Saudi ambassador visits Beirut".
    private val FOREIGN_PEOPLE = starts(
        "اماراتي,مغربي,تركي,هندي,صيني,روسي,باكستاني,بنغلادش,جزائري,تونسي,ليبي,يمني,كويتي,عماني,بحريني,سوداني,اميركي,امريكي,ايراني,فرنسي," +
        "بريطاني,الماني,ايطالي,اسباني,سعودي,مصري,عراقي,اردني,قطري,اوكراني,ياباني,صومالي,افغاني,كوري,اوروبي,برازيلي,ارجنتيني,مكسيكي,كندي,استرالي,سويدي,فنلندي,هولندي,بلجيكي,بولندي,يوناني,قبرصي,كوبي,فنزويلي,كولومبي,اثيوبي,نيجيري,تشادي,اندونيسي," +
        "american,indian,chinese,turkish,moroccan,emirati,pakistani,egyptian,iraqi,iranian,british,german,saudi,ukrainian,russian,european,brazilian,argentin,mexican,canadian,australian,swedish,finnish,dutch,polish,greek,cypriot,cuban,japanese,korean,yemeni,sudanese,afghan," +
        "americain,iranien,britannique,allemand,saoudien,ukrainien,russe,marocain,algerien,tunisien,turc,europeen")
    private val ISRAEL = starts("اسرائيل,israel")
    // Local services, which a Lebanese outlet mentions without saying whose they are.
    private val SERVICES = starts(
        "الدفاع المدني,الصليب الاحمر,السراي الحكومي,مخابرات الجيش,امن الدولة,شعبة المعلومات,الامن العام,وزارة الاشغال," +
        "civil defense,civil defence,red cross,defense civile,croix rouge")
    // Lebanese outlets rarely name the country in local stories on these, so their word is enough.
    private val LOCAL_TOPICS = Topic.entries.toSet() - Topic.SPORT
    private val LIBYA = starts("ليبيا,ليبي,بنغازي,طرابلس الغرب,libya,libyan,libye")

    private val LOCAL_PRESS = starts(
        "لبنان,بيروت,الديار,جنوبية,المدن,جريدة اللواء,جريدة البناء,نداء الوطن,الوكالة الوطنية,النشرة," +
        "lebanon,liban,beirut,beyrouth,aljadeed,al jadeed,akhbaralyawm,elnashra,annahar,lbc,vdl,naharnet,l orient,libnanews,the961,mtv lebanon,otv lebanon,nna," +
        "howl link,alkalima online,imlebanon,al akhbar")

    private val KATAIB = Regex(" (${Topic.normalize("كتائب").trim()} حزب الله|kataib hezbollah)")

    /** The headline as written, and again with Arabic's glued-on "and", "in" and "the" removed. */
    private class Text(s: String) {
        // Kataib Hezbollah is an Iraqi group.
        val plain = Topic.normalize(s).replace(KATAIB, " iraqi group")
        val bare = Topic.withoutArabicPrefixes(plain)
        fun has(word: String) = word in plain || word in bare
        fun hasAny(words: Collection<String>) = words.any(::has)
    }

    /** Lebanese outlets write "the Party" in quotation marks for Hezbollah. */
    private val THE_PARTY = Regex("[\"“”«'‘’]\\s?الحزب\\s?[\"“”»'‘’]")
    /** To a Lebanese outlet "the South" is southern Lebanon, whoever else is in the headline. */
    private val SOUTH = whole("الجنوب,جنوبا,البلدات الجنوبية,القرى الحدودية,القرى الجنوبية")

    private fun Text.isHere(): Boolean {
        if (hasAny(COUNTRY) || hasAny(PEOPLE)) return true
        // Libya has a Tripoli as well.
        return hasAny(TOWNS) && !hasAny(LIBYA)
    }

    private fun Text.isForeign(topics: Set<Topic>) =
        hasAny(ABROAD_WORDS) || hasAny(LIBYA) || hasAny(FOREIGN_PEOPLE) || namesCountry(plain) || namesCountry(bare) ||
            // Israeli strikes are Lebanese news; a road accident in Israel is not.
            (hasAny(ISRAEL) && Topic.SECURITY !in topics)

    /** Looks up runs of up to three words, which is far quicker than trying 700 names one by one. */
    private fun namesCountry(text: String): Boolean {
        val w = text.trim().split(' ')
        for (i in w.indices) {
            var run = ""
            for (j in i until minOf(i + 3, w.size)) {
                run += " " + w[j]
                if ("$run " in COUNTRIES) return true
            }
        }
        return false
    }

    private val CAPITAL = starts("بيروت,وسط بيروت,beirut,beyrouth").toSet()

    /** Like [namedIn], without the capital itself: "a street in Beirut" and "Beirut" may be one event. */
    fun exactPlaces(title: String) = namedIn(title) - CAPITAL

    /** Towns and districts mentioned, leaving out words for the country as a whole. */
    fun namedIn(title: String): Set<String> = Text(title).let { t -> TOWNS.filterTo(HashSet(), t::has) }

    /**
     * True when the headline names Lebanon, or a place or leader there. A Lebanese outlet may also
     * leave that out, as long as the story is on a local topic and nothing in it is foreign.
     */
    fun isLebanon(title: String, source: String): Boolean {
        // "Storm in the United States | News of Lebanon and the world": the last part is the outlet talking.
        val headline = title.substringBeforeLast(" | ")
        val t = Text(headline)
        if (t.isHere()) return true
        if (!Text(source).hasAny(LOCAL_PRESS)) return false
        if (THE_PARTY.containsMatchIn(headline) || SOUTH.any { it in t.plain }) return true
        val topics = Topic.of(headline)
        return (topics.any { it in LOCAL_TOPICS } || t.hasAny(SERVICES)) && !t.isForeign(topics)
    }
}
