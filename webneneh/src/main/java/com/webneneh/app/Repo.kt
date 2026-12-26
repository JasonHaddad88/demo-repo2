package com.webneneh.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread

/** Everything the app knows, shared by the screen and the background checks. */
object Repo {
    private lateinit var file: File
    private lateinit var prefs: Prefs
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(5)
    private val refreshing = ReentrantLock()
    private val schedules = HashMap<String, Schedule>()
    private val items = LinkedHashMap<String, Item>()

    /** Wall-clock time of the last successful news check, or 0. */
    @Volatile var lastNews = 0L
        private set
    /** False after a round in which no news source answered. */
    @Volatile var online = true
        private set
    @Volatile var weather: List<Weather>? = null
        private set
    @Volatile var quakes: List<Quake>? = null
        private set
    @Volatile var rate: Rate? = null
        private set
    /** The prices last read, or null when they are too old to trust. */
    val fuel: Fuel? get() = latestFuel.takeIf { Fuel.isCurrent(it, System.currentTimeMillis()) }
    @Volatile private var latestFuel = Fuel.AT_RELEASE
    /** Pages already read for prices, whatever they turned out to hold. */
    private val readForFuel: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @Volatile var arrivals: Board? = null
        private set
    @Volatile var departures: Board? = null
        private set
    @Volatile var infoFailed = false
        private set

    /** Main thread. Called after anything changes. */
    var listener: (() -> Unit)? = null

    fun init(c: Context) {
        file = File(c.filesDir, "news.json")
        prefs = Prefs(c)
        app = c.applicationContext
        prefs.fuel?.let { if (it.time > latestFuel.time) latestFuel = it }
        try {
            if (file.exists()) {
                val o = JSONObject(file.readText())
                lastNews = o.getLong("time")
                val a = o.getJSONArray("items")
                // Judged again when an update of the app has learned better since.
                val rejudge = prefs.rules != Sources.RULES
                for (i in 0 until a.length()) Item.fromJson(a.getJSONObject(i)).let {
                    (if (rejudge) Sources.rejudge(it) else it)?.let { i -> items[i.key] = i }
                }
            }
        } catch (e: Exception) {
            Log.w("Repo", "Saved news unreadable, starting fresh", e)
            items.clear()
        }
        if (prefs.rules != Sources.RULES) {
            // Cleaner headlines look like new ones. Learn them quietly instead of alerting for them all again.
            prefs.known = null
            prefs.rules = Sources.RULES
        }
        rearrange()
    }

    /** False until the saved news has been put in order after starting. */
    @Volatile var ready = false
        private set

    /** [arrange] in the background, then tells the screen. */
    fun rearrange() {
        thread(name = "arrange") {
            arrange()
            NewsWidget.update(app)
            main.post { listener?.invoke() }
        }
    }

    /** True when there is news, but the reader's own filters leave none of it. */
    @Volatile var allHidden = false
        private set

    /** Everything in the chosen languages, including what the reader has hidden. */
    fun list(): List<Item> {
        val langs = prefs.langs
        return synchronized(items) { items.values.filter { it.lang in langs && !Sources.isAbroad(it) } }.sortedByDescending { it.time }
    }

    /** What the screen shows: hidden stories left out, and reports of one event put together. */
    @Volatile var stories: List<Story> = emptyList()
        private set

    /** Call after the news or any of the reader's filters change. Takes a moment; not for the main thread. */
    fun arrange() = synchronized(this) {
        val mutes = prefs.mutes
        val shown = list().filter(mutes::allows)
        if (!ready && shown.isNotEmpty()) {
            // Just started: show the saved news at once, then tidy it.
            stories = Stories.ungrouped(shown).onEach { if (prefs.near != null) it.spots }
            ready = true
            main.post { listener?.invoke() }
        }
        val start = SystemClock.elapsedRealtime()
        // Looks up the places here, where there is time, rather than while drawing.
        stories = Stories.group(shown).onEach { it.spots }
        Log.i("Repo", "Arranged ${shown.size} in ${SystemClock.elapsedRealtime() - start} ms")
        allHidden = shown.isEmpty() && list().isNotEmpty()
        ready = true
    }

    private class Task(val id: String, val everyMs: Long, val isNews: Boolean, val url: String, val apply: (ByteArray) -> Unit)

    private fun tasks(): List<Task> {
        val langs = prefs.langs
        return Sources.FEEDS.filter { it.lang in langs }.map { f ->
            Task(f.id, f.everySec * 1000, true, f.url) { body ->
                merge(Sources.toItems(f, FeedParser.parse(body.inputStream()), System.currentTimeMillis()))
            }
        } + listOf(
            Task("weather", 10 * 60_000, false, Info.WEATHER_URL) { weather = Info.weather(String(it)) },
            Task("quakes", 5 * 60_000, false, Info.QUAKES_URL) { quakes = Info.quakes(String(it)) },
            Task("rate", 60 * 60_000, false, Info.RATE_URL) { rate = Info.rate(String(it)) },
            // Two outlets that reprint the ministry's table, in case one is late or changes its pages.
            fuelTask("mtv-ar", "MTV Lebanon"),
            fuelTask("annahar-ar", "Annahar"),
            // The airport renews its board every three minutes.
            Task("arrivals", 3 * 60_000, false, Airport.url(false, arabic)) { arrivals = board(it) },
            Task("departures", 3 * 60_000, false, Airport.url(true, arabic)) { departures = board(it) }
        )
    }

    private val arabic get() = Locale.getDefault().language == "ar"

    private fun board(page: ByteArray) = Airport.parse(String(page)).let {
        if (it.isEmpty()) throw IOException("no flights on the board")
        Board(it, System.currentTimeMillis())
    }

    /** Looks through an outlet's recent headlines for a new price table, whatever languages the reader chose. */
    private fun fuelTask(feed: String, source: String) = Task("fuel-$feed", 30 * 60_000, false, Sources.FEEDS.first { it.id == feed }.url) { body ->
        FeedParser.parse(body.inputStream())
            .filter { (it.time ?: 0) > latestFuel.time && it.link !in readForFuel && Fuel.isAbout(it.title) }
            .sortedByDescending { it.time }.take(3)
            .firstNotNullOfOrNull { e ->
                val page = Http.get(e.link).body
                readForFuel += e.link
                page?.let { Fuel.parse(String(it), e.time!!, source, e.link) }
            }?.let(::keepFuel)
    }

    @Synchronized private fun keepFuel(f: Fuel) {
        if (f.time > latestFuel.time) { latestFuel = f; prefs.fuel = f }
    }

    private fun schedule(t: Task) = synchronized(schedules) { schedules.getOrPut(t.id) { Schedule(t.everyMs) } }

    /** Asks for fresh news now rather than at the next due time. */
    fun hurry() {
        val now = SystemClock.elapsedRealtime()
        tasks().forEach { schedule(it).hurry(now) }
    }

    /** Checks every source that is due and waits for the answers. Not for the main thread. */
    fun refresh(newsOnly: Boolean = false) {
        if (!refreshing.tryLock()) return
        try {
            val now = SystemClock.elapsedRealtime()
            val due = tasks().filter { (it.isNews || !newsOnly) && schedule(it).isDue(now) }
            if (due.isEmpty()) return
            val results = pool.invokeAll(due.map { t -> Callable { t to run(t) } }).map { it.get() }
            val news = results.filter { it.first.isNews }
            if (news.isNotEmpty()) {
                online = news.any { it.second }
                if (online) { arrange(); lastNews = System.currentTimeMillis(); save(); NewsWidget.update(app) }
            }
            results.filter { !it.first.isNews }.let { r -> if (r.isNotEmpty()) infoFailed = r.any { !it.second } }
            main.post { listener?.invoke() }
        } finally { refreshing.unlock() }
    }

    private fun run(t: Task): Boolean {
        val s = schedule(t)
        return try {
            val r = Http.get(t.url, s.etag, s.modified)
            if (r.body != null) {
                t.apply(r.body)
                s.etag = r.etag
                s.modified = r.modified
            }
            s.succeeded(SystemClock.elapsedRealtime())
            true
        } catch (e: Exception) {
            Log.w("Repo", "${t.id}: $e")
            s.failed(SystemClock.elapsedRealtime(), e is Http.Busy)
            false
        }
    }

    private const val GOOGLE = "//news.google.com/"

    private fun merge(fresh: List<Item>) = synchronized(items) {
        for (i in fresh) {
            val old = items[i.key]
            // Prefer the outlet's own address to a detour through Google.
            val link = if (old == null || GOOGLE in old.link) i.link else old.link
            items[i.key] = if (old == null) i else old.copy(topics = old.topics + i.topics, link = link)
        }
        Retention.trim(items, System.currentTimeMillis())
    }

    private fun save() {
        val a = JSONArray()
        synchronized(items) { items.values.forEach { a.put(it.toJson()) } }
        try {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(JSONObject().put("time", lastNews).put("items", a).toString())
            tmp.renameTo(file)
        } catch (e: Exception) { Log.w("Repo", "Could not save news", e) }
    }
}

object Retention {
    private const val WEEK = 7 * 24 * 3600_000L
    private const val MAX_NEWS = 700
    private const val MIN_PER_TOPIC = 60
    private const val MAX_RECORDS = 80

    /**
     * Keeps a week of news. Busy topics must not push out quiet ones such as accidents, so each keeps
     * its own latest stories. Records are rare, so those are kept regardless of age.
     */
    fun trim(items: MutableMap<String, Item>, now: Long) {
        val sorted = items.values.sortedByDescending { it.time }
        val (records, news) = sorted.partition { Topic.RECORD in it.topics }
        val week = news.filter { now - it.time < WEEK }
        val perTopic = Topic.entries.flatMap { t -> week.filter { t in it.topics }.take(MIN_PER_TOPIC) }
        val keep = (week.take(MAX_NEWS) + perTopic + records.take(MAX_RECORDS)).map { it.key }.toSet()
        items.keys.retainAll(keep)
    }
}
