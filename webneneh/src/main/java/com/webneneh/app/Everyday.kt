package com.webneneh.app

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val BEIRUT: ZoneId = ZoneId.of("Asia/Beirut")

/** The Energy Ministry's price table, in Lebanese pounds: petrol and diesel per 20 litres, gas per cylinder. */
class Fuel(val petrol95: Long, val petrol98: Long, val diesel: Long, val gas: Long, val time: Long, val source: String, val link: String) {
    fun toJson(): String = JSONObject().put("95", petrol95).put("98", petrol98).put("d", diesel).put("g", gas)
        .put("t", time).put("s", source).put("l", link).toString()

    companion object {
        /** A table this old has certainly been replaced since. */
        private const val MAX_AGE_MS = 14 * 24 * 3600_000L
        private val PLAUSIBLE = 300_000L..20_000_000L

        /** The table in force when this version was made, so that a new install does not start empty. */
        val AT_RELEASE = Fuel(2_134_000, 2_152_000, 1_956_000, 1_664_000, 1_798_096_885_000, "MTV Lebanon", "https://www.mtv.com.lb/news/1771202")

        fun fromJson(s: String): Fuel = JSONObject(s).run {
            Fuel(getLong("95"), getLong("98"), getLong("d"), getLong("g"), getLong("t"), getString("s"), getString("l"))
        }

        fun isCurrent(f: Fuel, now: Long) = now - f.time < MAX_AGE_MS

        /** Whether a headline could be about a new table. */
        fun isAbout(title: String) = Topic.normalize(title).let { "محروقات" in it || " البنزين" in it }

        /** Reads the table from a news page, or null unless all four prices are there and make sense. */
        fun parse(html: String, time: Long, source: String, link: String): Fuel? {
            val text = Html.text(html)
            // The unit is easy to mistake for a price, so a price must have at least six digits.
            fun price(label: String) = Regex("(?<![\\d.,])$label[^\\d]{0,25}(\\d[\\d.,]{6,10})(?![\\d])").find(text)
                ?.groupValues?.get(1)?.filter { it.isDigit() }?.toLongOrNull()?.takeIf { it in PLAUSIBLE }
            val p95 = price("95") ?: return null
            val p98 = price("98") ?: return null
            if (p98 < p95) return null
            return Fuel(p95, p98, price("المازوت") ?: return null, price("الغاز") ?: return null, time, source, link)
        }
    }
}

/** [day] is the date on the airport's board; [actual] is the real or expected time, or that of the latest step. */
class Flight(val day: String, val time: String, val number: String, val city: String, val status: String, val actual: String) {
    /** Minutes behind schedule. Negative when early. */
    val late: Int by lazy {
        val d = minutes(actual) - minutes(time)
        // Across midnight.
        if (d > 720) d - 1440 else if (d < -720) d + 1440 else d
    }

    /**
     * When the flight is through. Never before its scheduled time, because the board's second time for a
     * departure is that of its latest step, such as the start of boarding.
     */
    val done: Long by lazy {
        LocalDateTime.of(LocalDate.parse(day), LocalTime.parse(time)).atZone(BEIRUT).toInstant().toEpochMilli() + maxOf(late, 0) * 60_000L
    }

    private fun minutes(s: String) = s.split(':').let { it[0].toInt() * 60 + it[1].toInt() }
}

/** The flights on the airport's board when it was read, at [time]. */
class Board(val flights: List<Flight>, val time: Long) {
    /** From the flights of the last half hour onwards. */
    fun current(now: Long) = flights.filter { it.done > now - 30 * 60_000 }
}

/** Reads the official board of Beirut airport, which covers about two hours ago until the end of tomorrow. */
object Airport {
    const val PAGE = "https://www.beirutairport.gov.lb/_flight.php"

    fun url(departures: Boolean, arabic: Boolean) =
        "$PAGE?type=${if (departures) "dprtr" else "arivl"}${if (arabic) "" else "&lang=en"}"

    private val FRENCH = mapOf("arrived" to "Arrivé", "departed" to "Parti", "delayed" to "Retardé", "early" to "En avance", "boarding" to "Embarquement",
        "last call" to "Dernier appel", "gate closed" to "Porte fermée", "gate open" to "Porte ouverte", "gate opened" to "Porte ouverte", "cancelled" to "Annulé", "canceled" to "Annulé")

    /** The board comes in Arabic and English only. */
    fun status(s: String, lang: String) = if (lang == "fr") FRENCH[s.lowercase()] ?: s else s

    private val DAY = Regex("colspan='9'>\\s*(\\d{4}-\\d\\d-\\d\\d)")
    private val ROW = Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL)
    private val CELL = Regex("<td[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL)
    private val CLOCK = Regex("\\d\\d:\\d\\d")

    fun parse(html: String): List<Flight> {
        val days = DAY.findAll(html).map { it.range.first to it.groupValues[1] }.toList()
        return ROW.findAll(html).mapNotNull { r ->
            val c = CELL.findAll(r.groupValues[1]).map { Html.text(it.groupValues[1]).trim() }.toList()
            val day = days.lastOrNull { it.first < r.range.first }?.second
            if (c.size != 9 || day == null || !CLOCK.matches(c[1])) null
            else Flight(day, c[1], c[2], tidy(c[3]), c[7], if (CLOCK.matches(c[8])) c[8] else c[1])
        }.toList()
    }

    /** "AL NAJAF" reads better as "Al Najaf". */
    private fun tidy(s: String) = s.lowercase().split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
}

/** Electricity news: no outage schedule is published anywhere an app could read it. */
object Power {
    private val WORDS = listOf(
        " كهرباء", " الكهرباء", " للكهرباء", " بالكهرباء", " والكهرباء", " التيار الكهربايي", " الطاقه الشمسيه", " ساعات التغذيه", " المولدات",
        " electricity", " electricite", " edl ", " power cut", " power outage", " blackout", " solar ", " solaire", " coupures de courant"
    )
    fun isAbout(title: String) = Topic.normalize(title).let { t -> WORDS.any { it in t } }
}

/** Just enough to read the text of a page. */
object Html {
    private val HIDDEN = Regex("<(script|style)[^>]*>.*?</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TAG = Regex("<[^>]*>")
    private val ENTITY = Regex("&(#x[0-9a-fA-F]{1,6}|#\\d{1,7}|nbsp|amp|quot|lt|gt);")
    private val SPACE = Regex("[\\s\\u00A0]+")

    fun text(html: String): String = html.replace(HIDDEN, " ").replace(TAG, " ").replace(ENTITY) { m ->
        when (val e = m.groupValues[1]) {
            "nbsp" -> " "; "amp" -> "&"; "quot" -> "\""; "lt" -> "<"; "gt" -> ">"
            else -> (if (e[1] == 'x') e.drop(2).toInt(16) else e.drop(1).toInt()).let { if (Character.isValidCodePoint(it)) String(Character.toChars(it)) else " " }
        }
    }.replace(SPACE, " ")
}
