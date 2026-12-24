package com.webneneh.app

/** Judges whether a story is about Lebanon. Searches also return crashes and fires from elsewhere. */
object Place {
    private fun words(s: String) = s.split(',').map { " " + Topic.normalize(it).trim() }

    private val HERE = words(
        "لبنان,لبناني,بيروت,طرابلس,صيدا,مدينة صور,قضاء صور,زحلة,بعلبك,الهرمل,البقاع,عكار,جونية,جبيل,البترون,الكورة,زغرتا,بشري,المتن," +
        "كسروان,عاليه,الشوف,النبطية,مرجعيون,حاصبيا,جزين,الدامور,خلدة,الحازمية,ضهر البيدر,الضاحية,الاشرفية,حزب الله,قوى الامن الداخلي," +
        "التحكم المروري,نهر الكلب,الدورة,قصقص,الكولا,الرينغ,القليعات,الناقورة," +
        "lebanon,lebanese,liban,beirut,beyrouth,sidon,saida,zahle,baalbek,bekaa,akkar,jounieh,byblos,jbeil,batroun,metn,keserwan," +
        "aley,chouf,nabatieh,nabatiye,hezbollah,hermel,damour,naqoura")
    private val ELSEWHERE = words(
        "ايران,هرمز,الشارقة,دبي,الامارات,اماراتي,مغربي,المغرب,مصر,السعودية,تركيا,تركي,فرنسا,العراق,سوريا,الاردن,الهند,الصين,ليبيا,تونس,الجزائر," +
        "اليمن,الكويت,قطر,غزة,روسيا,اوكرانيا,اميركا,امريكا,الولايات المتحدة,المانيا,باكستان," +
        "united states,iran,egypt,turkey,india,china,libya,syria,iraq,france,mayotte,pekin,paris,gaza,ukraine,sharjah,dubai,marseille,maroc,algerie,tunisie")
    private val LOCAL_PRESS = words(
        "لبنان,بيروت,الديار,جنوبية,المدن,جريدة اللواء,جريدة البناء,نداء الوطن,الوكالة الوطنية,النشرة," +
        "lebanon,liban,beirut,beyrouth,aljadeed,akhbaralyawm,elnashra,annahar,lbci,vdl,naharnet,l orient,libnanews,the961,mtv lebanon,nna,howl link,alkalima online")

    private fun List<String>.foundIn(s: String): Boolean {
        val t = Topic.normalize(s)
        val bare = Topic.withoutArabicPrefixes(t)
        return any { it in t || it in bare }
    }

    private val COUNTRY = words("لبنان,لبناني,lebanon,lebanese,liban,حزب الله,hezbollah,قوى الامن الداخلي,التحكم المروري").toSet()

    /** Towns and districts mentioned, leaving out words for the country as a whole. */
    fun namedIn(title: String): Set<String> {
        val t = Topic.normalize(title)
        val bare = Topic.withoutArabicPrefixes(t)
        return HERE.filterTo(HashSet()) { it !in COUNTRY && (it in t || it in bare) }
    }

    fun isLebanon(title: String, source: String) =
        HERE.foundIn(title) || (LOCAL_PRESS.foundIn(source) && !ELSEWHERE.foundIn(title))
}
