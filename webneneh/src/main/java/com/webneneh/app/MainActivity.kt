package com.webneneh.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.UiModeManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AbsListView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.text.NumberFormat
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private val main = Handler(Looper.getMainLooper())
    private val adapter = NewsAdapter(::showMenu, ::showReports)
    private var filter: Topic? = null
    /** The "Near me" button is chosen instead of a topic. */
    private var nearOnly = false
    private var tab = 0
    /** Whether the airport section shows departures. */
    private var departing = false
    private var unseen = 0
    private var searching = false
    private var query: List<String> = emptyList()
    /** True from tapping refresh until that check is done. */
    private var checking = false
    private lateinit var topicChips: List<Pair<Topic?, TextView>>
    private var mapCity: City? = null
    private var mapFailed = false
    private var waze = false

    private val list by lazy { findViewById<ListView>(R.id.list) }
    private val status by lazy { findViewById<TextView>(R.id.status) }
    private val pill by lazy { findViewById<TextView>(R.id.newItems) }
    private val pulse by lazy {
        ObjectAnimator.ofFloat(findViewById(R.id.dot), View.ALPHA, 1f, 0.25f).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
    }
    private val map by lazy { findViewById<WebView>(R.id.web) }
    private val pins by lazy { findViewById<PinMap>(R.id.pins) }
    private val panels by lazy { listOf(R.id.livePanel, R.id.mapPanel, R.id.infoPanel, R.id.settingsPanel).map { findViewById<View>(it) } }
    private val tabs by lazy { listOf(R.id.tabLive, R.id.tabMap, R.id.tabInfo, R.id.tabSettings).map { findViewById<View>(it) } }

    /** Applies the chosen theme on every Android version, leaving the phone's other settings alone. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val night = when (Prefs(base).theme) {
            "dark" -> Configuration.UI_MODE_NIGHT_YES
            "light" -> Configuration.UI_MODE_NIGHT_NO
            else -> return
        }
        applyOverrideConfiguration(Configuration().apply {
            fontScale = 0f // 0 means "not overridden"; the default of 1 would undo larger text.
            uiMode = (base.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        applyTestRoute()
        setContentView(R.layout.main)
        // Android 8.0 cannot draw dark buttons on a light bar.
        if (Build.VERSION.SDK_INT < 27) window.navigationBarColor = Color.BLACK

        tabs.forEachIndexed { i, t -> t.setOnClickListener { showTab(i) } }
        list.adapter = adapter
        list.emptyView = findViewById(R.id.empty)
        list.setOnItemClickListener { _, _, i, _ -> adapter.storyAt(i)?.let { read(it.lead) } }
        list.setOnItemLongClickListener { _, _, i, _ -> adapter.storyAt(i)?.let { showMenu(it) } != null }
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: AbsListView, state: Int) {}
            override fun onScroll(v: AbsListView, first: Int, visible: Int, total: Int) {
                if (first == 0 && unseen > 0 && atTop()) { unseen = 0; pill.visibility = View.GONE }
            }
        })
        pill.setOnClickListener { list.setSelection(0) }
        findViewById<View>(R.id.statusRow).setOnClickListener { checkNow() }
        findViewById<View>(R.id.refresh).setOnClickListener { if (tab == 1 && waze) showCity(mapCity ?: City.BEIRUT); checkNow() }
        buildSearch()

        buildChips()
        buildMap()
        buildEmergency()
        buildSettings()
        buildNear()
        buildWidget()
        showTab(savedInstanceState?.getInt("tab") ?: 0)
        savedInstanceState?.getString("search")?.let { setSearching(true); findViewById<EditText>(R.id.search).setText(it) }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tab)
        if (searching) out.putString("search", findViewById<EditText>(R.id.search).text.toString())
    }

    override fun onStart() {
        super.onStart()
        Notifier.onScreen = true
        Repo.listener = ::render
        // The switch may have been turned off from the notification meanwhile.
        findViewById<Switch>(R.id.watch).isChecked = prefs.watch
        if (prefs.watch) WatchService.set(this, true)
        if (prefs.place == AUTO && Whereabouts.allowed(this)) locate(quiet = true)
        render()
        main.post(tick)
        if (tab == 1 && waze) map.onResume()
    }

    override fun onStop() {
        Notifier.onScreen = false
        Repo.listener = null
        main.removeCallbacks(tick)
        pulse.cancel()
        map.onPause()
        super.onStop()
    }

    override fun onDestroy() {
        map.destroy()
        super.onDestroy()
    }

    /** Android 13 and up: takes over the back gesture only while there is a tab to go back from. */
    private var backCallback: Any? = null

    private fun updateBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val old = backCallback as OnBackInvokedCallback?
        val wanted = tab != 0 || searching
        if (wanted && old == null) {
            backCallback = OnBackInvokedCallback { goBack() }.also {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
            }
        } else if (!wanted && old != null) {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(old)
            backCallback = null
        }
    }

    @SuppressLint("GestureBackNavigation") // updateBack covers the versions that no longer call this.
    @Deprecated("Used below Android 13")
    override fun onBackPressed() {
        if (tab != 0 || searching) goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun goBack() { if (tab != 0) showTab(0) else setSearching(false) }

    /** Keeps the news and the "updated" clock moving while the app is open. */
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            renderStatus()
            main.postDelayed(this, 5_000)
        }
    }

    private fun refresh() {
        thread(name = "refresh") {
            Repo.refresh()
            Notifier.check(applicationContext)
        }
    }

    private fun checkNow() {
        if (checking) return
        checking = true
        renderStatus()
        thread(name = "check-now") {
            val start = SystemClock.elapsedRealtime()
            Repo.hurry()
            Repo.refresh()
            Notifier.check(applicationContext)
            // Long enough to be seen, even when there was nothing to fetch.
            val left = maxOf(0, 700 - (SystemClock.elapsedRealtime() - start))
            main.postDelayed({ checking = false; if (!isDestroyed) renderStatus() }, left)
        }
    }

    private fun showTab(i: Int) {
        tab = i
        if (i != 0 && searching) setSearching(false)
        if (i == 3) renderHidden()
        updateBack()
        panels.forEachIndexed { n, p -> p.visibility = if (n == i) View.VISIBLE else View.GONE }
        tabs.forEachIndexed { n, t -> t.isSelected = n == i }
        if (i == 1) showMap(waze) else map.onPause()
        if (i == 3) renderPlace()
        if (i != 3) currentFocus?.let {
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0)
        }
    }

    private fun atTop() = list.childCount == 0 || (list.firstVisiblePosition == 0 && list.getChildAt(0).top >= list.paddingTop)

    private fun render() {
        val all = Repo.stories
        val near = prefs.near
        val quiet = if (query.isEmpty()) prefs.quietTopics else emptySet()
        val fresh = all.filter { s ->
            (if (nearOnly) near != null && near.covers(s.spots) else if (filter == null) s.topics.isEmpty() || s.topics.any { it !in quiet } else filter in s.topics) && Stories.matches(s, query)
        }
        val since = System.currentTimeMillis() - NEAR_YOU_MS
        // Fresh trouble around the reader comes before everything else.
        val close = if (near == null || nearOnly || filter != null || query.isNotEmpty()) emptyList()
            else fresh.filter { s -> s.lead.time >= since && s.topics.any { it in PinMap.ON_MAP } && near.covers(s.spots) }.take(3)
        renderCounts(all)
        if (tab == 1) renderPins()
        val top = atTop()
        val before = adapter.stories
        // Hold the reader's place when stories arrive above it.
        val held = (0 until list.childCount).firstOrNull { adapter.storyAt(list.firstVisiblePosition + it) != null }
        val anchor = held?.let { adapter.storyAt(list.firstVisiblePosition + it)?.lead?.key }
        val offset = held?.let { list.getChildAt(it).top } ?: 0
        adapter.show(fresh, prefs.read, allowLead = !searching, near = near, close = close)
        if (!top && anchor != null) {
            val at = adapter.positionOf(anchor)
            if (at >= 0) list.setSelectionFromTop(at, offset - list.paddingTop)
            val had = before.flatMapTo(HashSet()) { s -> s.reports.map { it.key } }
            unseen += adapter.stories.takeWhile { !it.has(anchor) }.count { s -> s.reports.none { it.key in had } }
        } else unseen = 0
        pill.visibility = if (unseen > 0) View.VISIBLE else View.GONE
        pill.text = resources.getQuantityString(R.plurals.new_items, unseen, unseen)
        renderStatus()
        renderInfo()
    }

    private fun renderStatus() {
        val last = Repo.lastNews
        val age = System.currentTimeMillis() - last
        val live = Repo.online && last > 0 && age < 5 * 60_000
        findViewById<View>(R.id.statusRow).isActivated = live
        if (live != pulse.isStarted) { if (live) pulse.start() else { pulse.cancel(); findViewById<View>(R.id.dot).alpha = 1f } }
        status.text = when {
            checking -> getString(R.string.checking)
            live && age < 60_000 -> getString(R.string.live_now)
            live -> getString(R.string.live_updated, NewsAdapter.ago(this, last))
            last > 0 && !Repo.online -> getString(R.string.offline_from, NewsAdapter.ago(this, last))
            !Repo.online -> getString(R.string.offline)
            else -> getString(R.string.connecting)
        }
        findViewById<TextView>(R.id.empty).setText(when {
            !Repo.online && last == 0L -> R.string.empty_offline
            last == 0L || !Repo.ready -> R.string.empty_loading
            query.isNotEmpty() -> R.string.empty_search
            Repo.allHidden || (filter == null && !nearOnly && Repo.stories.isNotEmpty()) -> R.string.empty_hidden
            nearOnly -> R.string.empty_near
            filter != null -> R.string.empty_topic
            else -> R.string.empty_none
        })
    }

    private fun chip(parent: ViewGroup, text: Int, icon: Int = 0): TextView {
        val v = LayoutInflater.from(this).inflate(R.layout.chip, parent, false) as TextView
        v.setText(text)
        v.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
        parent.addView(v)
        return v
    }

    private fun buildChips() {
        val row = findViewById<ViewGroup>(R.id.chips)
        // Right to left, the row starts at its far end, so it must follow when the counts change its width.
        row.addOnLayoutChangeListener { v, l, _, r, _, oldL, _, oldR, _ ->
            val grown = (r - l) - (oldR - oldL)
            if (grown != 0 && oldR > oldL && v.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                val scroller = v.parent as View
                scroller.post { scroller.scrollBy(grown, 0) }
            }
        }
        val options = listOf<Topic?>(null) + Topic.entries
        val views = options.map { t -> chip(row, t?.label ?: R.string.topic_all, t?.icon ?: 0) }
        topicChips = options.zip(views)
        views.forEachIndexed { i, v -> v.setOnClickListener { choose(options[i], near = false) } }
        nearChip = chip(row, R.string.near_me, R.drawable.ic_near)
        row.removeView(nearChip)
        row.addView(nearChip, 1)
        nearChip.setOnClickListener { withPlace { choose(null, near = true) } }
        markChips()
    }

    private lateinit var nearChip: TextView

    private fun choose(topic: Topic?, near: Boolean) {
        filter = topic
        nearOnly = near
        markChips()
        render()
        list.setSelection(0)
    }

    private fun markChips() {
        for ((topic, chip) in topicChips) chip.isSelected = topic == filter && !nearOnly
        nearChip.isSelected = nearOnly
    }

    /** How many stories each topic had in the past day, so a tap on an empty one is never wasted. */
    private fun renderCounts(all: List<Story>) {
        val since = System.currentTimeMillis() - 24 * 3600_000L
        for ((topic, chip) in topicChips) {
            if (topic == null) continue
            val n = all.count { topic in it.topics && it.lead.time >= since }
            val label = getString(topic.label)
            chip.text = if (n == 0) label else getString(R.string.topic_count, label, NumberFormat.getIntegerInstance().format(n))
        }
    }

    // --- Search and story menu -------------------------------------------------------------

    private fun buildSearch() {
        val field = findViewById<EditText>(R.id.search)
        findViewById<View>(R.id.searchOpen).setOnClickListener {
            if (tab != 0) showTab(0)
            if (searching) setSearching(false) else {
                setSearching(true)
                field.requestFocus()
                getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
            }
        }
        findViewById<View>(R.id.searchClose).setOnClickListener { setSearching(false) }
        field.onChange { text ->
            query = Stories.query(text)
            render()
            list.setSelection(0)
        }
        field.setOnEditorActionListener { v, _, _ -> hideKeyboard(v); true }
    }

    private fun setSearching(on: Boolean) {
        searching = on
        findViewById<View>(R.id.searchRow).visibility = if (on) View.VISIBLE else View.GONE
        if (!on) findViewById<EditText>(R.id.search).let { hideKeyboard(it); it.setText("") }
        updateBack()
    }

    private fun hideKeyboard(v: View) {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
        v.clearFocus()
    }

    private fun read(i: Item) {
        prefs.read = (if (prefs.read.size > 2000) emptySet() else prefs.read) + i.key
        open(i.link)
        render()
    }

    /** Several stories from one pin on the map. */
    private fun showList(found: List<Story>) {
        val lines = found.map { s ->
            (s.topics.firstOrNull()?.let { getString(it.label) + "\n" }.orEmpty()) + s.lead.title + "\n" + NewsAdapter.sourceAndTime(this, s.lead) + "\n"
        }
        AlertDialog.Builder(this).setItems(lines.toTypedArray()) { _, i -> read(found[i].lead) }.show()
    }

    private fun showMenu(s: Story) {
        val options = ArrayList<Pair<String, () -> Unit>>()
        options += getString(R.string.share) to { share(s.lead) }
        if (s.reports.size > 1) options += getString(R.string.all_reports) to { showReports(s) }
        options += getString(R.string.hide_story) to {
            prefs.hiddenStories = (if (prefs.hiddenStories.size > 1000) emptySet() else prefs.hiddenStories) + s.reports.map { it.key }
            Repo.rearrange()
            Toast.makeText(this, R.string.story_hidden, Toast.LENGTH_SHORT).show()
        }
        options += getString(R.string.hide_outlet, NewsAdapter.isolate(s.lead.source)) to {
            prefs.hiddenOutlets += s.lead.source
            Repo.rearrange()
            Toast.makeText(this, getString(R.string.outlet_hidden, NewsAdapter.isolate(s.lead.source)), Toast.LENGTH_LONG).show()
        }
        AlertDialog.Builder(this).setItems(options.map { it.first }.toTypedArray()) { _, i -> options[i].second() }.show()
    }

    private fun showReports(s: Story) {
        val lines = s.reports.map { it.title + "\n" + NewsAdapter.sourceAndTime(this, it) + "\n" }
        AlertDialog.Builder(this).setItems(lines.toTypedArray()) { _, i -> read(s.reports[i]) }.show()
    }

    private fun share(i: Item) = launch(Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, i.title + "\n" + i.link), null))

    // --- Map -------------------------------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled") // The Waze live map is a web page and needs it.
    private fun buildMap() {
        val row = findViewById<ViewGroup>(R.id.cities)
        chip(row, R.string.map_whole).setOnClickListener { showCity(null) }
        City.entries.forEach { c -> chip(row, c.label).setOnClickListener { showCity(c) } }
        row.getChildAt(0).isSelected = true
        val modes = findViewById<ViewGroup>(R.id.mapModes)
        for ((label, web) in listOf(R.string.map_incidents to false, R.string.map_waze to true)) chip(modes, label).apply {
            (layoutParams as LinearLayout.LayoutParams).let { it.width = 0; it.weight = 1f }
            setOnClickListener { showMap(web) }
        }
        pins.onPin = { found -> showList(found) }
        findViewById<View>(R.id.mapIn).setOnClickListener { pins.zoomBy(1.7f) }
        findViewById<View>(R.id.mapOut).setOnClickListener { pins.zoomBy(1 / 1.7f) }
        findViewById<View>(R.id.mapMe).setOnClickListener { withPlace { n -> markCity(null); pins.lookAt(n.lat, n.lon, 4f) } }
        findViewById<View>(R.id.mapRetry).setOnClickListener { showCity(mapCity) }
        map.setBackgroundColor(getColor(R.color.page))
        map.settings.javaScriptEnabled = true
        map.settings.domStorageEnabled = true
        map.settings.allowFileAccess = false
        map.settings.allowContentAccess = false
        map.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                if (!r.isForMainFrame || r.url.host == MAP_HOST) return false
                open(r.url.toString())
                return true
            }
            override fun onPageStarted(v: WebView, url: String, icon: Bitmap?) { mapFailed = false }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) mapState(failed = true)
            }
            override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, e: android.webkit.WebResourceResponse) {
                if (r.isForMainFrame) mapState(failed = true)
            }
            override fun onPageFinished(v: WebView, url: String) { if (!mapFailed) mapState(failed = false) }
        }
    }

    private fun mapState(failed: Boolean) {
        mapFailed = failed
        if (!waze) return
        map.visibility = if (failed) View.INVISIBLE else View.VISIBLE
        findViewById<View>(R.id.mapError).visibility = if (failed) View.VISIBLE else View.GONE
    }

    private fun showMap(web: Boolean) {
        waze = web
        val modes = findViewById<ViewGroup>(R.id.mapModes)
        modes.getChildAt(0).isSelected = !web
        modes.getChildAt(1).isSelected = web
        findViewById<View>(R.id.pinPanel).visibility = if (web) View.GONE else View.VISIBLE
        if (web) {
            map.onResume()
            map.visibility = View.VISIBLE
            if (map.url == null || mapFailed) showCity(mapCity)
        } else {
            map.onPause()
            map.visibility = View.GONE
            findViewById<View>(R.id.mapError).visibility = View.GONE
            renderPins()
        }
    }

    private fun renderPins() {
        val since = System.currentTimeMillis() - PinMap.MAP_HOURS * 3600_000L
        pins.show(Repo.stories.filter { s -> s.lead.time >= since && s.topics.any { it in PinMap.ON_MAP } && s.spots.isNotEmpty() }, prefs.near)
    }

    private fun markCity(c: City?) {
        mapCity = c
        val row = findViewById<ViewGroup>(R.id.cities)
        row.getChildAt(0).isSelected = c == null
        City.entries.forEachIndexed { i, x -> row.getChildAt(i + 1).isSelected = x == c }
    }

    /** Null is the whole country. */
    private fun showCity(c: City?) {
        markCity(c)
        if (!waze) return if (c == null) pins.whole() else pins.lookAt(c.lat, c.lon, 6f)
        val (lat, lon) = if (c == null) 33.87 to 35.85 else c.lat to c.lon
        map.loadUrl("https://$MAP_HOST/iframe?zoom=${if (c == null) 9 else 13}&lat=$lat&lon=$lon&ct=livemap")
    }

    // --- Info ------------------------------------------------------------------------------

    private fun infoRow(parent: ViewGroup, left: CharSequence, right: CharSequence, onClick: (() -> Unit)? = null) {
        val v = LayoutInflater.from(this).inflate(R.layout.info_row, parent, false)
        v.findViewById<TextView>(R.id.left).text = left
        v.findViewById<TextView>(R.id.right).text = right
        v.background = if (onClick == null) null else v.background
        if (onClick != null) v.setOnClickListener { onClick() }
        parent.addView(v)
    }

    private fun tile(parent: ViewGroup, label: String, value: String, detail: String, onClick: (() -> Unit)? = null) {
        val v = LayoutInflater.from(this).inflate(R.layout.tile, parent, false)
        v.findViewById<TextView>(R.id.label).text = label
        v.findViewById<TextView>(R.id.value).text = value
        v.findViewById<TextView>(R.id.detail).apply { text = detail; visibility = if (detail.isEmpty()) View.GONE else View.VISIBLE }
        if (onClick != null) v.setOnClickListener { onClick() }
        parent.addView(v)
    }

    private fun renderInfo() {
        val waiting = getString(if (Repo.infoFailed) R.string.unavailable else R.string.loading)
        findViewById<LinearLayout>(R.id.rate).apply {
            removeAllViews()
            val r = Repo.rate
            if (r == null) infoRow(this, waiting, "")
            else tile(this, getString(R.string.lbp_note), NumberFormat.getIntegerInstance().format(r.lbpPerUsd), "") {
                open("https://www.exchangerate-api.com")
            }
        }
        findViewById<TextView>(R.id.rateNote).text = Repo.rate?.let { getString(R.string.rate_note, NewsAdapter.ago(this, it.time)) }.orEmpty()
        renderFuel(waiting)
        renderFlights(waiting)
        findViewById<LinearLayout>(R.id.power).apply {
            removeAllViews()
            val about = Repo.stories.filter { Power.isAbout(it.lead.title) }.take(3)
            for (s in about) infoRow(this, s.lead.title, NewsAdapter.ago(context, s.lead.time)) { open(s.lead.link) }
            if (about.isEmpty()) infoRow(this, getString(if (Repo.ready && Repo.lastNews > 0) R.string.no_power_news else R.string.loading), "")
        }
        findViewById<LinearLayout>(R.id.weather).apply {
            removeAllViews()
            val w = Repo.weather
            if (w == null) infoRow(this, waiting, "")
            else for (x in w) tile(this, getString(x.city.label), getString(R.string.degrees, x.temp.roundToInt()),
                getString(R.string.wind_value, getString(Info.weatherText(x.code)), x.wind.roundToInt()))
        }
        findViewById<LinearLayout>(R.id.quakes).apply {
            removeAllViews()
            val q = Repo.quakes
            when {
                q == null -> infoRow(this, waiting, "")
                q.isEmpty() -> infoRow(this, getString(R.string.no_quakes), "")
                else -> for (x in q) infoRow(this, "%.1f · %s".format(x.magnitude, x.place), NewsAdapter.ago(context, x.time)) { open(x.url) }
            }
        }
    }

    private fun renderFuel(waiting: String) {
        val box = findViewById<LinearLayout>(R.id.fuel)
        box.removeAllViews()
        val f = Repo.fuel
        if (f == null) infoRow(box, waiting, "")
        else for ((label, pounds) in listOf(R.string.fuel_95 to f.petrol95, R.string.fuel_98 to f.petrol98, R.string.fuel_diesel to f.diesel, R.string.fuel_gas to f.gas)) {
            val price = getString(R.string.pounds, NumberFormat.getIntegerInstance().format(pounds))
            infoRow(box, getString(label), Repo.rate?.let { getString(R.string.price_both, price, "%.2f".format(pounds / it.lbpPerUsd)) } ?: price) { open(f.link) }
        }
        findViewById<TextView>(R.id.fuelNote).text = f?.let {
            getString(R.string.fuel_note, DateUtils.formatDateTime(this, it.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY), NewsAdapter.isolate(it.source))
        }.orEmpty()
    }

    private fun renderFlights(waiting: String) {
        val chips = findViewById<LinearLayout>(R.id.directions)
        if (chips.childCount == 0) for ((label, isDeparture) in listOf(R.string.arrivals to false, R.string.departures to true)) chip(chips, label).apply {
            (layoutParams as LinearLayout.LayoutParams).let { it.width = 0; it.weight = 1f }
            setOnClickListener { departing = isDeparture; renderInfo() }
        }
        chips.getChildAt(0).isSelected = !departing
        chips.getChildAt(1).isSelected = departing
        val box = findViewById<LinearLayout>(R.id.flights)
        box.removeAllViews()
        val board = if (departing) Repo.departures else Repo.arrivals
        val current = board?.current(System.currentTimeMillis()).orEmpty()
        for (f in current.take(FLIGHTS)) {
            infoRow(box, getString(R.string.flight, f.time, NewsAdapter.isolate(f.city), NewsAdapter.isolate(f.number)), when {
                f.status.isNotEmpty() -> getString(R.string.flight_status, NewsAdapter.isolate(Airport.status(f.status, Locale.getDefault().language)), f.actual)
                abs(f.late) >= 15 -> getString(R.string.expected, f.actual)
                else -> ""
            })
            if (f.late >= 15) box.getChildAt(box.childCount - 1).findViewById<TextView>(R.id.right).setTextColor(getColor(R.color.road))
        }
        if (current.isEmpty()) infoRow(box, if (board == null) waiting else getString(R.string.unavailable), "")
        infoRow(box, getString(R.string.all_flights), "") { open(Airport.url(departing, Locale.getDefault().language == "ar")) }
        findViewById<TextView>(R.id.flightsNote).text = board?.let { getString(R.string.flights_note, NewsAdapter.ago(this, it.time)) }.orEmpty()
    }

    private fun buildWidget() {
        val widgets = getSystemService(AppWidgetManager::class.java)
        if (widgets == null || !widgets.isRequestPinAppWidgetSupported) {
            findViewById<View>(R.id.widgetPart).visibility = View.GONE
            return
        }
        infoRow(findViewById<LinearLayout>(R.id.widgetRow), getString(R.string.widget_about), getString(R.string.widget_add)) {
            widgets.requestPinAppWidget(ComponentName(this, NewsWidget::class.java), null, null)
        }
    }

    private fun buildEmergency() {
        val box = findViewById<LinearLayout>(R.id.emergency)
        listOf(R.string.em_police to "112", R.string.em_red_cross to "140", R.string.em_civil_defence to "125", R.string.em_fire to "175")
            .forEach { (name, number) ->
                tile(box, getString(name), number, "") { launch(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))) }
            }
        val records = findViewById<LinearLayout>(R.id.records)
        listOf(
            R.string.record_hummus to "https://www.npr.org/2010/06/30/128195004/give-chickpeas-a-chance",
            R.string.record_tabbouleh to "https://www.zawya.com/en/business/lebanon-breaks-hummus-tabbouleh-guinness-record-eyfqhw7j"
        ).forEach { (text, url) -> infoRow(records, getString(text), "") { open(url) } }
    }

    // --- Settings --------------------------------------------------------------------------

    private fun buildSettings() {
        val themes = findViewById<LinearLayout>(R.id.themes)
        for ((code, label) in listOf("auto" to R.string.theme_auto, "light" to R.string.theme_light, "dark" to R.string.theme_dark)) {
            chip(themes, label).apply {
                (layoutParams as LinearLayout.LayoutParams).let { it.width = 0; it.weight = 1f }
                isSelected = prefs.theme == code
                setOnClickListener { if (prefs.theme != code) { prefs.theme = code; tellSystem(code); NewsWidget.update(this@MainActivity); recreate() } }
            }
        }
        val options = findViewById<View>(R.id.alertOptions)
        fun showOptions() { options.visibility = if (prefs.alerts) View.VISIBLE else View.GONE }
        val watch = findViewById<Switch>(R.id.watch)
        findViewById<Switch>(R.id.alerts).apply {
            isChecked = prefs.alerts
            setOnCheckedChangeListener { _, on ->
                prefs.alerts = on
                AlertJob.schedule(applicationContext)
                if (on && Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                if (!on) watch.isChecked = false
                showOptions()
            }
        }
        watch.isChecked = prefs.watch
        watch.setOnCheckedChangeListener { _, on ->
            if (on != prefs.watch) { prefs.watch = on; WatchService.set(this, on) }
        }
        showOptions()

        val topics = findViewById<LinearLayout>(R.id.alertTopics)
        for (t in Topic.entries) check(topics, getString(t.label), t in prefs.topics) { on ->
            prefs.topics = if (on) prefs.topics + t else prefs.topics - t
        }
        findViewById<EditText>(R.id.words).apply {
            setText(prefs.words)
            onChange { prefs.words = it }
        }
        findViewById<Switch>(R.id.opinion).apply {
            isChecked = prefs.hideOpinion
            setOnCheckedChangeListener { _, on -> prefs.hideOpinion = on; Repo.rearrange() }
        }
        findViewById<EditText>(R.id.hideWords).apply {
            setText(prefs.hideWords)
            onChange { if (it != prefs.hideWords) { prefs.hideWords = it; Repo.rearrange() } }
        }
        val quiet = findViewById<LinearLayout>(R.id.quiet)
        for (t in Topic.entries) check(quiet, getString(t.label), t !in prefs.quietTopics) { on ->
            prefs.quietTopics = if (on) prefs.quietTopics - t else prefs.quietTopics + t
            render()
        }
        val langs = findViewById<LinearLayout>(R.id.langs)
        val boxes = HashMap<String, CheckBox>()
        for ((code, name) in listOf("ar" to "العربية", "en" to "English", "fr" to "Français")) {
            boxes[code] = check(langs, name, code in prefs.langs) { on ->
                val next = if (on) prefs.langs + code else prefs.langs - code
                if (next.isEmpty()) {
                    boxes[code]?.isChecked = true
                    Toast.makeText(this, R.string.one_language, Toast.LENGTH_SHORT).show()
                } else if (next != prefs.langs) { prefs.langs = next; Repo.rearrange(); refresh() }
            }
        }
    }

    private fun EditText.onChange(then: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
        override fun afterTextChanged(s: Editable) = then(s.toString())
        override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) {}
    })

    // --- Near me ---------------------------------------------------------------------------

    /** Runs [then] with the reader's place, asking for it first when it is not known yet. */
    private fun withPlace(then: (Near) -> Unit) {
        val n = prefs.near
        if (n != null) then(n) else { afterPlace = then; askPlace() }
    }
    private var afterPlace: ((Near) -> Unit)? = null

    private fun askPlace() {
        val options = arrayListOf(getString(R.string.use_location) to {
            if (Whereabouts.allowed(this)) locate() else requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), ASK_LOCATION)
        })
        for (c in City.entries) options += getString(c.label) to { placeChosen(c.name, c.lat, c.lon) }
        if (prefs.place != null) options += getString(R.string.stop_near) to { prefs.forgetPlace(); nearOnly = false; markChips(); renderPlace(); render() }
        AlertDialog.Builder(this).setTitle(R.string.where).setItems(options.map { it.first }.toTypedArray()) { _, i -> options[i].second() }
            .setOnCancelListener { afterPlace = null }.show()
    }

    /** [quiet] when only bringing a known position up to date, which must not disturb anyone. */
    private fun locate(quiet: Boolean = false) {
        if (!quiet) Toast.makeText(this, R.string.finding, Toast.LENGTH_SHORT).show()
        Whereabouts.find(applicationContext) { l ->
            if (isDestroyed) return@find
            when {
                l != null && l.latitude in 32.9..34.9 && l.longitude in 34.9..36.8 -> {
                    // The reader may have picked a town while the phone was still looking.
                    if (!quiet || prefs.place == AUTO) placeChosen(AUTO, l.latitude, l.longitude)
                }
                !quiet -> {
                    Toast.makeText(this, if (l == null) R.string.no_location else R.string.outside, Toast.LENGTH_LONG).show()
                    askPlace()
                }
            }
        }
    }

    private fun placeChosen(name: String, lat: Double, lon: Double) {
        prefs.setPlace(name, lat, lon)
        NewsWidget.update(this)
        renderPlace()
        render()
        val then = afterPlace
        afterPlace = null
        prefs.near?.let { then?.invoke(it) }
    }

    private fun renderPlace() {
        val row = findViewById<LinearLayout>(R.id.placeRow)
        row.removeAllViews()
        val name = when (val p = prefs.place) {
            null -> R.string.no_place
            AUTO -> R.string.my_location
            else -> City.entries.firstOrNull { it.name == p }?.label ?: R.string.no_place
        }
        infoRow(row, getString(name), getString(if (prefs.place == null) R.string.choose else R.string.change)) { askPlace() }
        findViewById<View>(R.id.nearOptions).visibility = if (prefs.place == null) View.GONE else View.VISIBLE
        val chips = findViewById<ViewGroup>(R.id.distances)
        DISTANCES.forEachIndexed { i, km -> chips.getChildAt(i).isSelected = km == prefs.nearKm }
        findViewById<Switch>(R.id.nearOnly).isChecked = prefs.nearOnly
    }

    private fun buildNear() {
        val chips = findViewById<LinearLayout>(R.id.distances)
        for (km in DISTANCES) chip(chips, R.string.km).apply {
            text = getString(R.string.km, km)
            (layoutParams as LinearLayout.LayoutParams).let { it.width = 0; it.weight = 1f }
            setPadding(0, paddingTop, 0, paddingBottom)
            setOnClickListener { prefs.nearKm = km; renderPlace(); render() }
        }
        findViewById<Switch>(R.id.nearOnly).setOnCheckedChangeListener { v, on ->
            if (on == prefs.nearOnly) return@setOnCheckedChangeListener
            if (on && prefs.near == null) {
                v.isChecked = false
                withPlace { prefs.nearOnly = true; renderPlace() }
            } else prefs.nearOnly = on
        }
    }

    /** Lists what was hidden from a story's menu, each with a way back. */
    private fun renderHidden() {
        val box = findViewById<LinearLayout>(R.id.hidden)
        box.removeAllViews()
        val back = getString(R.string.show_again)
        for (o in prefs.hiddenOutlets.sorted()) infoRow(box, o, back) { prefs.hiddenOutlets -= o; Repo.rearrange(); renderHidden() }
        val n = prefs.hiddenStories.size
        if (n > 0) infoRow(box, resources.getQuantityString(R.plurals.hidden_stories, n, n), back) {
            prefs.hiddenStories = emptySet(); Repo.rearrange(); renderHidden()
        }
        val any = if (box.childCount > 0) View.VISIBLE else View.GONE
        box.visibility = any
        findViewById<View>(R.id.hiddenHead).visibility = any
    }

    /** Lets Android 12 and up draw the opening screen in the chosen theme too. */
    private fun tellSystem(theme: String) {
        if (Build.VERSION.SDK_INT >= 31) getSystemService(UiModeManager::class.java).setApplicationNightMode(when (theme) {
            "dark" -> UiModeManager.MODE_NIGHT_YES
            "light" -> UiModeManager.MODE_NIGHT_NO
            else -> UiModeManager.MODE_NIGHT_AUTO
        })
    }

    private fun check(parent: ViewGroup, text: String, on: Boolean, change: (Boolean) -> Unit): CheckBox {
        val v = LayoutInflater.from(this).inflate(R.layout.check, parent, false) as CheckBox
        v.text = text
        v.isChecked = on
        v.isSaveEnabled = false // They have no ids of their own; the saved settings are the truth.
        v.setOnCheckedChangeListener { _, c -> change(c) }
        parent.addView(v)
        return v
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (code == ASK_LOCATION) {
            if (results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED) locate() else askPlace()
            return
        }
        if (results.isNotEmpty() && results[0] != PackageManager.PERMISSION_GRANTED) {
            findViewById<Switch>(R.id.alerts).isChecked = false
            Toast.makeText(this, R.string.notifications_blocked, Toast.LENGTH_LONG).show()
        }
    }

    // --- Shared ----------------------------------------------------------------------------

    private fun open(url: String) {
        val uri = Uri.parse(url)
        if (uri.scheme == "https" || uri.scheme == "http") launch(Intent(Intent.ACTION_VIEW, uri))
    }

    private fun launch(i: Intent) {
        try { startActivity(i) } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyTestRoute() = TestRoute.configure(intent)

    private companion object {
        const val FLIGHTS = 6
        const val MAP_HOST = "embed.waze.com"
        const val AUTO = "auto"
        const val ASK_LOCATION = 2
        const val NEAR_YOU_MS = 6 * 3600_000L
        val DISTANCES = listOf(5, 10, 25, 50)
    }
}
