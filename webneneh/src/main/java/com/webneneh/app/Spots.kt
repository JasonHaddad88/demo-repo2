package com.webneneh.app

import kotlin.math.cos
import kotlin.math.hypot

/** A town, neighbourhood or district. [radius] is its rough size in kilometres. */
class Spot(val names: List<String>, val lat: Double, val lon: Double, val radius: Double) {
    /** Kilometres to the middle. */
    fun distance(toLat: Double, toLon: Double) =
        hypot((toLat - lat) * KM_PER_DEGREE, (toLon - lon) * KM_PER_DEGREE * cos(Math.toRadians(lat)))

    private companion object { const val KM_PER_DEGREE = 111.2 }
}

/** Where the reader is, and how far around counts as near. */
class Near(val lat: Double, val lon: Double, val km: Int) {
    /** Kilometres to the closest place named, 0 when inside it, or null when there is none. */
    fun distance(spots: List<Spot>): Double? = spots.minOfOrNull { s ->
        s.distance(lat, lon).let { if (it <= s.radius) 0.0 else it }
    }

    fun covers(spots: List<Spot>) = spots.any { it.distance(lat, lon) - it.radius <= km }
}

/**
 * The places the app recognises, in every spelling the feeds use. The larger towns come from
 * GeoNames (CC BY 4.0); the rest are set by hand and good to about a kilometre, which suits
 * headlines that never say more than a town or a street. Names that are also everyday words
 * ("high", "soft", "tents") only count with a word such as "town of" before them.
 */
object Spots {
    private const val TABLE = """
بيروت,beirut,beyrouth|33.893,35.502|4
طرابلس,tripoli|34.434,35.844|3
صيدا,sidon,saida|33.558,35.371|2
مدينة صور,قضاء صور,منطقة صور,طريق صور,اوتوستراد صور,شاطئ صور,صيدا وصور,صور وصيدا,in tyre,tyre s,near tyre,a tyr|33.273,35.194|2
زحلة,zahle|33.847,35.902|2.5
بعلبك,baalbek|34.006,36.218|3
الهرمل,hermel|34.394,36.385|3
البقاع,bekaa|33.850,35.950|25
عكار,akkar|34.540,36.150|18
جونية,jounieh|33.981,35.618|2.5
جبيل,byblos,jbeil|34.121,35.648|2
البترون,batroun|34.255,35.658|2
الكورة,koura|34.320,35.820|7
اميون,amioun|34.300,35.809|1.5
زغرتا,zgharta|34.397,35.895|2
بلدة بشري,قضاء بشري,في بشري,مدينة بشري,bsharri,bcharre|34.251,36.011|2
المتن,metn|33.910,35.660|10
كسروان,keserwan,kesrouan|34.020,35.720|11
قضاء عاليه,مدينة عاليه,في عاليه,طريق عاليه,بلدة عاليه,منطقة عاليه,aley|33.805,35.600|2
الشوف,chouf|33.690,35.580|11
النبطية,nabatieh,nabatiye|33.379,35.484|2
مرجعيون,marjayoun,marjeyoun|33.360,35.591|1.5
حاصبيا,hasbaya|33.398,35.685|1.5
جزين,jezzine|33.542,35.584|1.5
الدامور,damour|33.730,35.455|1.5
خلدة,khalde,khaldeh|33.784,35.478|1.5
الحازمية,hazmieh|33.855,35.542|1
ضهر البيدر,dahr el baidar|33.814,35.772|2
الضاحية الجنوبية,dahiyeh,dahieh,southern suburb|33.852,35.507|2.5
الاشرفية,achrafieh,ashrafieh|33.888,35.520|1
نهر الكلب,nahr el kalb|33.955,35.596|1
قصقص,qasqas|33.874,35.508|0.5
الكولا,cola bridge,cola roundabout|33.880,35.498|0.5
الرينغ,ring bridge|33.892,35.505|0.5
القليعات,qlayaat|34.589,36.011|2
الناقورة,naqoura|33.118,35.140|2
كفركلا,kfar kila,kfarkila|33.277,35.552|1
عيتا الشعب,aita al shaab|33.097,35.334|1
صريفا,srifa|33.281,35.396|1
تبنين,tebnine|33.194,35.410|1
بلدة جويا,في جويا,jouaiya|33.237,35.322|1
العديسة,adaisseh|33.256,35.545|1
ميس الجبل,mais al jabal,mays al jabal|33.170,35.525|1.5
يارون,yaroun|33.079,35.421|1
مارون الراس,maroun al ras,maroun el ras|33.106,35.446|1
عيترون,aitaroun|33.117,35.472|1.5
شبعا,shebaa,chebaa|33.350,35.748|2
كفرشوبا,kfarchouba,kfar shouba|33.333,35.692|1.5
بلدة الغازية,في الغازية,منطقة الغازية,طريق الغازية,ghazieh|33.517,35.369|1
الزهراني,zahrani|33.495,35.340|2
عدلون,adloun|33.405,35.272|1
الصرفند,sarafand|33.449,35.299|1
حارة حريك,haret hreik|33.853,35.510|0.7
برج البراجنة,bourj el barajneh,burj al barajneh|33.844,35.505|0.7
الغبيري,ghobeiry|33.860,35.503|0.7
الشياح,chiyah|33.864,35.517|0.7
المريجة,mreijeh|33.840,35.515|0.7
بعبدا,baabda|33.834,35.544|1.5
عين الرمانة,ain el remmaneh|33.866,35.524|0.7
فرن الشباك,furn el chebbak|33.870,35.527|0.7
سن الفيل,sin el fil|33.875,35.541|1
برج حمود,bourj hammoud|33.894,35.540|1
انطلياس,antelias|33.913,35.587|1
ضبية,dbayeh|33.934,35.590|1
جل الديب,jal el dib|33.908,35.581|0.7
الزلقا,zalka|33.903,35.572|0.7
نهر الموت,nahr el mout|33.895,35.566|0.7
برمانا,broummana|33.883,35.624|1
بكفيا,bikfaya|33.920,35.679|1
ضهور الشوير,dhour el choueir|33.906,35.709|1
بحمدون,bhamdoun|33.802,35.655|1
صوفر,sofar,sawfar|33.799,35.703|1
المديرج,mdeirej|33.808,35.737|1
شتورا,chtaura|33.816,35.851|1
بر الياس,bar elias|33.774,35.903|1.5
مجدل عنجر,majdal anjar|33.707,35.907|1.5
عنجر,anjar|33.728,35.931|1.5
تعلبايا,taalabaya|33.815,35.873|1
سعدنايل,saadnayel|33.826,35.877|1
اللبوة,labweh|34.197,36.353|1.5
عرسال,arsal|34.179,36.421|3
راشيا,rachaya,rashaya|33.501,35.844|2
جب جنين,jeb jannine|33.627,35.784|1.5
مشغرة,machghara|33.528,35.651|1
القرعون,qaraoun|33.565,35.719|1.5
المنية,minieh|34.473,35.940|2
الضنية,danniyeh|34.385,36.031|7
القبيات,qobayat|34.568,36.280|2
فنيدق,fneidek|34.488,36.202|1.5
حلبا,halba|34.543,36.080|1.5
اهدن,ehden|34.307,35.985|1.5
فاريا,faraya|34.011,35.818|1.5
عيون السيمان|33.993,35.850|2
كفرذبيان,kfardebian|33.984,35.785|2
ريفون|33.975,35.705|1
عجلتون,ajaltoun|33.965,35.683|1
المعاملتين,maameltein|34.007,35.640|0.7
طبرجا,tabarja|34.030,35.625|1
عمشيت,amchit|34.149,35.643|1.5
حارة الناعمة,في الناعمة,اوتوستراد الناعمة,طريق الناعمة,بلدة الناعمة,منطقة الناعمة,مطمر الناعمة,naameh|33.745,35.458|1
الجية,jiyeh|33.664,35.422|1
شحيم,chhim|33.621,35.484|1.5
بيت الدين,beiteddine|33.694,35.581|1
دير القمر,deir el qamar|33.698,35.563|1
بعقلين,baakline|33.680,35.558|1
عرمون,aramoun|33.763,35.509|1.5
بشامون,bchamoun|33.782,35.516|1.5
الشويفات,choueifat|33.810,35.511|1.5
الاوزاعي,ouzai|33.850,35.487|0.7
فردان,verdun street,rue verdun|33.885,35.483|0.5
الجميزة,gemmayze|33.895,35.515|0.4
مار مخايل,mar mikhael|33.897,35.526|0.5
الكرنتينا,karantina|33.900,35.534|0.5
السوديكو,sodeco|33.886,35.510|0.4
بدارو,badaro|33.875,35.516|0.5
الطيونة,tayouneh|33.869,35.512|0.5
كورنيش المزرعة,corniche mazraa|33.880,35.495|0.7
الطريق الجديدة,tariq jdideh,tarik jdideh|33.874,35.498|0.7
بشارة الخوري|33.888,35.507|0.4
ساحة الشهداء,martyrs square|33.896,35.507|0.4
شارل الحلو,charles helou|33.900,35.518|0.5
سليم سلام,salim slam|33.884,35.500|0.5
زقاق البلاط,zokak el blat|33.890,35.497|0.4
شارع الملا,al malla street|33.885,35.491|0.4
وسط بيروت,وسط العاصمة,downtown beirut|33.897,35.504|0.7
شارع الحمرا,منطقة الحمرا,hamra street,rue hamra|33.896,35.482|0.6
الروشة,raouche|33.888,35.472|0.5
الرملة البيضاء|33.878,35.481|0.6
منطقة الجناح,محلة الجناح,طريق الجناح,jnah|33.863,35.487|0.7
مستديرة الدورة,منطقة الدورة,اوتوستراد الدورة|33.897,35.553|0.7
جديدة المتن|33.891,35.566|1
بكركي,bkerki,bkerke|33.966,35.632|0.7
حريصا,notre dame du liban|33.982,35.651|1
وادي خالد,wadi khaled|34.627,36.392|5
زبقين,zebqin,zibqin|33.176,35.262|1
زوق مصبح,zouk mosbeh|33.953,35.615|1
زوق مكايل,zouk mikael|33.971,35.613|1
النقاش|33.923,35.591|0.7
مطار رفيق الحريري,مطار بيروت,طريق المطار,rafic hariri,rafik hariri,beirut airport,airport road,aeroport de beyrouth|33.821,35.488|1.5
اوتوستراد زياد الرحباني,جادة زياد الرحباني,شارع زياد الرحباني|33.855,35.492|1.5
المطار القديمة|33.856,35.497|0.7
معبر العريضة,arida crossing|34.634,35.976|1
معبر المصنع,المصنع الحدودي,masnaa|33.700,35.932|1
سينيق|33.537,35.367|0.7
اقليم الخروب|33.630,35.460|7
اقليم التفاح|33.470,35.500|8
جبل محسن,jabal mohsen|34.443,35.852|0.5
باب التبانة,bab al tabbaneh|34.443,35.847|0.5
البداوي,beddawi|34.452,35.868|1
نهر البارد,nahr al bared|34.513,35.960|1
عين الحلوة,ain al hilweh|33.541,35.380|0.7
نهر الاولي,جسر الاولي|33.589,35.390|1
الرميلة,rmeileh|33.610,35.400|1
ميرنا الشالوحي|33.876,35.545|0.5
جسر الصياد,مستديرة الصياد|33.852,35.537|0.5
المكلس|33.868,35.552|0.7
الفياضية|33.844,35.556|0.7
كفرشيما,kfarshima|33.816,35.533|1
غاليري سمعان|33.852,35.527|0.5
عائشة بكار|33.885,35.488|0.4
زوطر|33.335,35.473|1.5
كفرتبنيت|33.356,35.518|1
دير ميماس,deir mimas|33.301,35.546|1
القنطرة|33.277,35.458|1
بليدا,blida|33.140,35.515|1
رميش,rmeish|33.078,35.369|1.5
علما الشعب,alma al shaab|33.105,35.182|1
طير حرفا|33.128,35.221|1
عين ابل,ain ebel|33.110,35.403|1
ياطر,yater|33.152,35.334|1
برعشيت|33.177,35.441|1
مجدل سلم|33.224,35.463|1
الغندورية|33.264,35.424|1
قعقعية الجسر|33.322,35.432|1
قانا,qana|33.209,35.299|1
بلدة الخيام,مدينة الخيام,سهل الخيام,معتقل الخيام,khiam|33.328,35.611|1.5
بنت جبيل,bint jbeil|33.119,35.433|1.5
النبي شيت|33.878,36.115|1.5
بريتال,brital|33.934,36.149|1.5
بلدة شكا,نفق شكا,chekka|34.332,35.728|1.5
نهر ابراهيم|34.066,35.643|1
بيت مري,beit mery|33.861,35.598|1
تنورين,tannourine|34.208,35.925|2
"""
    val ALL: List<Spot> = TABLE.trim().lines().map { line ->
        val (names, at, radius) = line.split('|')
        val (lat, lon) = at.split(',').map { it.toDouble() }
        Spot(names.split(',').map { Topic.normalize(it).trim() }, lat, lon, radius.toDouble())
    }

    /** Stories about its suburbs and airport usually mention it too. */
    private val BEIRUT = ALL.first { "beirut" in it.names }

    /** Every spelling, ready for [Phrases]: "in the Bekaa" and "and the Bekaa" are single words in Arabic. */
    private val byName: Map<String, Spot> = HashMap<String, Spot>().apply {
        for (s in ALL) for (n in s.names) {
            put(" $n", s)
            if (n.startsWith("ال")) { for (p in "وبف") put(" $p$n", s); put(" لل" + n.drop(2), s) }
        }
    }
    val names: Set<String> get() = byName.keys

    /** The places a headline names. A district gives way to a town inside it, and Beirut to its neighbourhoods. */
    fun of(title: String): List<Spot> {
        val named = Place.namedIn(title).let { found ->
            // "Bint Jbeil" is not also Jbeil.
            found.filter { n -> found.none { it.length > n.length && n in it } }
        }.mapNotNullTo(LinkedHashSet()) { byName[it] }
        return named.filter { s -> named.none { it.radius < s.radius && it.distance(s.lat, s.lon) <= s.radius + if (s === BEIRUT) 5 else 1 } }
    }
}
