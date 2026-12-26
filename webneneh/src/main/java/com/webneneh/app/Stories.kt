package com.webneneh.app

import kotlin.math.ln

/** One event, with every report of it, newest first. */
class Story(val reports: List<Item>) {
    val lead get() = reports[0]
    val topics: Set<Topic> = reports.flatMapTo(LinkedHashSet()) { it.topics }.sortedBy { it.ordinal }.toCollection(LinkedHashSet())
    /** Outlets besides the one shown. */
    val others: Int = reports.mapTo(HashSet()) { it.source }.size - 1
    /** Where it happened, from the first report that says. */
    val spots: List<Spot> by lazy { reports.firstNotNullOfOrNull { r -> Spots.of(r.title).ifEmpty { null } }.orEmpty() }
    fun has(key: String) = reports.any { it.key == key }
}

/** What the reader has chosen not to see. */
class Mutes(
    val outlets: Set<String> = emptySet(),
    val words: List<String> = emptyList(),
    val stories: Set<String> = emptySet(),
    val opinion: Boolean = false
) {
    fun allows(i: Item) = i.source !in outlets && i.key !in stories && !(opinion && Stories.isOpinion(i)) &&
        (words.isEmpty() || !Alerts.mentions(i.title, words))
}

object Stories {
    private const val SAME_EVENT_MS = 8 * 60 * 60 * 1000L
    private val DIGITS = Regex("\\p{Nd}+")
    private val HAZARDS = setOf(Topic.ACCIDENT, Topic.CLOSURE, Topic.TRAFFIC, Topic.WEATHER)
    private val ROADS = setOf(Topic.ACCIDENT, Topic.CLOSURE, Topic.TRAFFIC)
    private val REOPENED = listOf(" reopen", " فتح ", " اعاده فتح ", " سالكه", " rouvr", " rouvert", " reouvert")
    private val OPINION = listOf(" بقلم ", " راي ", " مقال ", " opinion ", " op ed ", " editorial ", " tribune ", " chronique ", " analysis ", " analyse ")

    /** Comment rather than news: signed columns, and headlines that ask a question. Never applied to hazards. */
    fun isOpinion(i: Item) = i.topics.none { it in HAZARDS } &&
        ('?' in i.title || '؟' in i.title || " ${i.key} ".let { text -> OPINION.any { it in text } })

    private val LABELS = setOf("عاجل", "بالفيديو", "بالصور", "فيديو", "بالصوره", "breaking", "video", "photos", "urgent", "en images")

    /** "So-and-so: we will never accept this". A label such as "Breaking:" is not a speaker. */
    fun isRemark(i: Item) = i.title.substringBefore(':', "").let { it.isNotEmpty() && Topic.normalize(it).trim() !in LABELS }

    /** What a headline says, worked out once: this is the slow part, and most stories stay from one check to the next. */
    private class Facts(item: Item) {
        // The key is the headline already normalized.
        private val text = " ${item.key} "
        val words = Topic.tokensOf(text)
        val places = Place.exactPlaces(item.title)
        val onTheRoad = item.topics.any { it in ROADS }
        val reopened = REOPENED.any { it in text }
        val numbers = DIGITS.findAll(item.title).mapTo(HashSet()) { it.value.map(Character::getNumericValue).joinToString("") }
    }
    private val facts = HashMap<String, Facts>()

    private class Entry(val item: Item, val facts: Facts) {
        val words get() = facts.words
        val places get() = facts.places
        val numbers get() = facts.numbers
        val onTheRoad get() = facts.onTheRoad
        val reopened get() = facts.reopened
        var weight = 0.0
    }

    /**
     * Puts reports of the same event together. Rare words count for more than common ones, and two
     * headlines naming different places or different figures are always kept apart.
     */
    @Synchronized fun group(items: List<Item>): List<Story> {
        facts.keys.retainAll(items.mapTo(HashSet()) { it.key })
        val out = ArrayList<Pair<Entry, ArrayList<Item>>>()
        for ((_, sameLanguage) in items.sortedByDescending { it.time }.map { Entry(it, facts.getOrPut(it.key) { Facts(it) }) }.groupBy { it.item.lang }) {
            val seen = HashMap<String, Int>()
            for (e in sameLanguage) for (w in e.words) seen.merge(w, 1, Int::plus)
            fun rarity(w: String) = ln(1.0 + sameLanguage.size.toDouble() / seen.getValue(w))
            for (e in sameLanguage) e.weight = e.words.sumOf(::rarity)
            val groups = ArrayList<Pair<Entry, ArrayList<Item>>>()
            for (e in sameLanguage) {
                val home = groups.firstOrNull { (first, _) -> same(first, e, ::rarity) }
                if (home != null) home.second += e.item else groups += e to arrayListOf(e.item)
            }
            out += groups
        }
        return out.map { Story(it.second) }.sortedByDescending { it.lead.time }
    }

    /** Every item on its own, for showing something at once while [group] works. */
    fun ungrouped(items: List<Item>) = items.sortedByDescending { it.time }.map { Story(listOf(it)) }

    private fun same(a: Entry, b: Entry, rarity: (String) -> Double): Boolean {
        if (a.item.time - b.item.time > SAME_EVENT_MS) return false
        if (a.onTheRoad || b.onTheRoad) {
            // Which road it is matters most to a driver, so one that is named must never vanish into another's card.
            // Nor may "reopened" and "blocked" be taken for the same news.
            if (a.onTheRoad != b.onTheRoad || a.places != b.places || a.reopened != b.reopened) return false
        } else if (a.places.isNotEmpty() && b.places.isNotEmpty() && a.places.none { it in b.places }) return false
        if (a.numbers.isNotEmpty() && b.numbers.isNotEmpty() && !a.numbers.containsAll(b.numbers) && !b.numbers.containsAll(a.numbers)) return false
        val common = a.words.filter { it in b.words }
        if (common.size < 3) return false
        val shared = common.sumOf(rarity)
        val overlap = shared / (a.weight + b.weight - shared)
        if (a.onTheRoad) return overlap >= 0.45
        return overlap >= 0.33 || (common.size >= 4 && shared / minOf(a.weight, b.weight) >= 0.55)
    }

    /** Whether every word typed appears in one of the story's headlines or outlets. */
    fun matches(s: Story, query: List<String>) = query.isEmpty() || s.reports.any { i ->
        val text = " " + i.key + " " + Topic.normalize(i.source)
        val bare = Topic.withoutArabicPrefixes(text)
        query.all { " $it" in text || " $it" in bare }
    }

    fun query(s: String): List<String> = Topic.normalize(s).trim().split(' ').filter { it.isNotEmpty() }
}
