package com.webneneh.app

import java.text.Normalizer

/** What a headline is about. Judged from its words in Arabic, English and French. */
enum class Topic(
    private val words: List<String>,
    /** Also matches when a word from each list appears, in any order: "blocks" with "roads". */
    private val pairs: Pair<List<String>, List<String>>? = null
) {
    ACCIDENT(listOf(
        "حادث سير", "حوادث سير", "حادث مروع", "حادث صدم", "تصادم", "انقلاب سياره", "انقلاب شاحنه", "دهس", "اصطدام",
        "car crash", "road crash", "traffic accident", "road accident", "car accident", "bus crash", "collision",
        "pileup", "run over", "hit and run", "overturned", "road deaths",
        "accident de la route", "accident de voiture", "accident de la circulation", "accident mortel", "carambolage", "renverse par"
    )),
    CLOSURE(listOf(
        "قطع طريق", "قطع الطريق", "قطع السير", "قطعوا الطريق", "اقفال طريق", "اقفال الطريق", "اغلاق طريق", "اغلاق الطريق",
        "الطريق مقطوع", "الطرق المقطوعه", "طرق مقطوعه", "تحويل السير", "اعاده فتح الطريق", "الطرقات الجبليه",
        "road closed", "roads closed", "road closure", "road block", "roadblock", "blocked road", "block road",
        "blocking road", "closed to traffic", "road reopen", "highway closed",
        "route coupee", "routes coupees", "route fermee", "routes fermees", "route bloquee", "routes bloquees",
        "fermeture de la route", "bloquent la route", "coupent la route"
    ), listOf(
        "block", "blocks", "blocked", "blocking", "reopen", "reopens", "reopened", "reopening", "roadblock",
        "قطع", "يقطع", "يقطعون", "قطعوا", "اقفال", "اغلاق", "فتح", "مقطوع", "مقطوعه",
        "bloque", "bloquent", "bloquee", "bloquees", "coupee", "coupees", "coupent", "fermee", "fermees", "rouvre", "rouverte"
    ) to listOf(
        "road", "roads", "highway", "highways", "street", "streets", "motorway",
        "طريق", "طرق", "طرقا", "طرقات", "الطرقات", "اوتوستراد", "السير", "جسر", "نفق",
        "route", "routes", "autoroute"
    )),
    TRAFFIC(listOf(
        "زحمه سير", "زحمه خانقه", "ازدحام", "حركه المرور", "حركه السير", "التحكم المروري", "عجقه",
        "traffic jam", "heavy traffic", "traffic congestion", "gridlock", "traffic", "tailback",
        "embouteillage", "bouchon", "circulation dense", "trafic routier"
    )),
    SECURITY(listOf(
        "غاره", "غارات", "قصف", "مسيره اسرائيليه", "اطلاق نار", "انفجار", "اشتباك", "جريمه", "توقيف", "الجيش اللبناني", "قوي الامن", "سرقه", "خطف", "احتجاج", "محتج", "تظاهر", "متظاهر", "اعتصام", "مواجهات", "تمشيط", "تفجير", "رشاش", "مدفعي", "قنبله", "متفجرات", "حقيبه مشبوهه", "مفرقعات", "شغب", "مسيرات", "اقتحام",
        "airstrike", "air strike", "israeli strike", "drone strike", "shelling", "shooting", "gunfire", "explosion",
        "clashes", "arrested", "murder", "kidnap", "lebanese army", "ceasefire", "evacuation", "protest", "demonstrat", "sit in", "riot$", "riots$", "gunshot", "suspicious bag", "bombing", "blast",
        "frappe", "bombardement", "tirs", "explosion", "fusillade", "affrontements", "arrete", "meurtre", "armee libanaise", "cessez le feu", "manifestation", "manifestant", "mobilisation", "heurts", "emeute", "colis suspect"
    )),
    WEATHER(listOf(
        "الطقس", "عاصفه", "منخفض جوي", "امطار", "ثلوج", "سيول", "فيضان", "موجه حر", "حريق", "حرائق", "زلزال", "هزه ارضيه", "انهيار صخور", "درجات الحراره", "حراره فوق", "تقلبات جويه", "الثلوج",
        "weather", "storm", "rainfall", "heavy rain", "snowfall", "flood", "heatwave", "wildfire", "forest fire", "earthquake", "landslide",
        "meteo", "tempete", "inondation", "neige", "canicule", "incendie", "seisme", "tremblement de terre"
    )),
    ECONOMY(listOf(
        "الدولار", "سعر الصرف", "المحروقات", "البنزين", "المازوت", "مصرف لبنان", "المصارف", "اقتصاد", "الكهرباء", "الموازنه", "رواتب", "المودعين", "مصارف", "استثمارات",
        "dollar", "exchange rate", "fuel price", "gasoline", "diesel", "central bank", "banque du liban", "banks", "economy", "economic", "electricity", "budget", "inflation", "imf$", "depositors", "hotel occupancy", "investment",
        "taux de change", "carburant", "prix de l essence", "banques", "economie", "economique", "electricite", "fmi"
    )),
    RECORD(listOf(
        "غينيس", "رقم قياسي", "رقما قياسيا", "الارقام القياسيه",
        "guinness", "world record", "record breaking", "breaks record", "sets record",
        "record du monde", "record mondial", "livre des records"
    )),
    SPORT(listOf(
        "كره القدم", "كره السله", "سله لبنان", "الرياضه اللبنانيه", "مباراه", "بطوله", "منتخب", "الدوري",
        "football", "basketball", "fiba", "fifa", "championship", "olympic", "tournament",
        "basket", "championnat", "tournoi", "olympique"
    )),
    // Last, so that a more specific topic is the one shown.
    POLITICS(listOf(
        "حزب الله", "الحكومه", "حكومه", "مجلس النواب", "النواب", "وزير", "وزراء", "رئيس$", "رئيسا$", "الرئيس$", "الرئيسين$", "الرئيسان$", "رئاسي", "بكركي", "انتخابات", "عون$", "نبيه بري", "سفير", "سفراء", "السياده$", "سياده$", "مفاوضات", "دبلوماسي", "الاممي",
        "hezbollah", "parliament", "cabinet", "minister", "president", "government", "election", "diplomat", "ambassador", "negotiation", "normalization", "disarmament", "sovereignty", "salam$", "aoun", "berri", "indictment",
        "parlement", "gouvernement", "ministre", "elections", "diplomatie", "ambassadeur", "negociations", "desarmement", "souverainete"
    ));

    private val first by lazy { Phrases(pairs?.first.orEmpty().map { " ${normalize(it).trim()} " }) }
    private val second by lazy { Phrases(pairs?.second.orEmpty().map { " ${normalize(it).trim()} " }) }
    /** A word matches with any ending, unless marked with a $: "رئيس" is a president but "رئيسي" means main. */
    private val needles by lazy { Phrases(words.map { " " + normalize(it).trim() + if (it.endsWith('$')) " " else "" }) }

    companion object {
        // و ف ب ل ك, optionally followed by the article ال
        private val ARABIC_PREFIX = Regex(" (?:[وفبلك]?ال|[وفبلك])(?=[\\u0621-\\u064A]{3})")

        /**
         * Lower case, no accents or vowel marks, one spelling per Arabic letter, single spaces.
         * A plain loop, because this runs on every headline and patterns are slow on Android.
         */
        fun normalize(s: String): String {
            // Alef with hamza or madda decomposes into a plain alef plus a mark, removed below.
            val t = Normalizer.normalize(s, Normalizer.Form.NFD).lowercase()
            val out = StringBuilder(t.length + 2).append(' ')
            var i = 0
            while (i < t.length) {
                val c = t.codePointAt(i)
                i += Character.charCount(c)
                when {
                    c == 0x640 || Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> {}
                    c == 'ى'.code -> out.append('ي')
                    c == 'ة'.code -> out.append('ه')
                    Character.isLetter(c) || Character.isDigit(c) -> out.appendCodePoint(c)
                    out.last() != ' ' -> out.append(' ')
                }
            }
            if (out.length == 1 || out.last() != ' ') out.append(' ')
            return out.toString()
        }

        fun withoutArabicPrefixes(normalized: String) = normalized.replace(ARABIC_PREFIX, " ")

        /** Figures of speech that would otherwise read as storms, earthquakes and closed roads. */
        private val FIGURES = Regex(
            "(عين|قلب) العاصفه|بين عاصفتين|(تثير|اثار|يثير) (ال)?عاصفه|عاصفه (سياسيه|الداخل|من الردود|ردود|انتقادات)|زلزال (سياسي|ال \\d+)|" +
            "الطريق علي (الفتنه|المشروع|مشروع|محاوله|محاولات|اي|كل|من|الحرب|الاصلاح|المخطط)|" +
            "(eye|perfect) of the storm|political (storm|earthquake)|storm of (criticism|protest)|tempete (politique|mediatique)|seisme politique"
        )

        fun tokens(s: String) = tokensOf(normalize(s))
        fun tokensOf(normalized: String) = withoutArabicPrefixes(normalized).trim().split(' ').filter { it.length >= 3 }.toSet()

        /** Words that many unrelated headlines share: "crash", "road", "killed". */
        private val COMMON by lazy {
            entries.flatMap { t -> (t.words + t.pairs?.first.orEmpty() + t.pairs?.second.orEmpty()).flatMap(::tokens) }.toSet() + tokens(
                "killed dead injured wounded people one two three four five after near morning evening breaking video " +
                "قتيل قتلى قتيلان جريح جرحى جريحان وفاة عاجل بالفيديو بالصور على الى قرب بعد نتيجة صباح مساء اليوم " +
                "mort morts blesse blesses deux trois apres pres dans sur une des les"
            )
        }

        /**
         * True when two headlines clearly report one event. Errs towards false, because a repeated
         * alert is a nuisance but a missing one could matter.
         */
        fun sameEvent(a: String, b: String): Boolean {
            val placesA = Place.namedIn(a)
            val placesB = Place.namedIn(b)
            if (placesA.isNotEmpty() && placesB.isNotEmpty() && placesA.none { it in placesB }) return false
            val x = tokens(a) - COMMON
            val y = tokens(b) - COMMON
            val short = minOf(x.size, y.size)
            return short >= 3 && x.count { it in y } >= 0.75 * short
        }

        fun of(title: String): Set<Topic> {
            val t = normalize(title).replace(" traffick", " smuggl").replace(FIGURES, "")
            // Arabic glues "and", "in", "the" onto words, so look at the bare forms as well.
            val bare = withoutArabicPrefixes(t)
            return entries.filterTo(LinkedHashSet()) { topic ->
                topic.needles.isIn(t) || topic.needles.isIn(bare) ||
                    ((topic.first.isIn(t) || topic.first.isIn(bare)) && (topic.second.isIn(t) || topic.second.isIn(bare)))
            }
        }
    }
}
