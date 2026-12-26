package com.webneneh.app

import android.content.Context

class Prefs(c: Context) {
    private val p = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** "auto" follows the phone; otherwise "light" or "dark". */
    var theme: String
        get() = p.getString("theme", null) ?: "auto"
        set(v) = p.edit().putString("theme", v).apply()
    var alerts: Boolean
        get() = p.getBoolean("alerts", false)
        set(v) = p.edit().putBoolean("alerts", v).apply()
    /** Check every two minutes in the background instead of about every fifteen. */
    var watch: Boolean
        get() = p.getBoolean("watch", false)
        set(v) = p.edit().putBoolean("watch", v).apply()
    var topics: Set<Topic>
        get() = p.getStringSet("topics", null)?.mapNotNull { n -> Topic.entries.firstOrNull { it.name == n } }?.toSet()
            ?: setOf(Topic.ACCIDENT, Topic.CLOSURE, Topic.SECURITY)
        set(v) = p.edit().putStringSet("topics", v.map { it.name }.toSet()).apply()
    var words: String
        get() = p.getString("words", "").orEmpty()
        set(v) = p.edit().putString("words", v).apply()
    var langs: Set<String>
        get() = p.getStringSet("langs", null)?.toSet() ?: setOf("ar", "en", "fr")
        set(v) = p.edit().putStringSet("langs", v.toSet()).apply()
    var hideOpinion: Boolean
        get() = p.getBoolean("hideOpinion", false)
        set(v) = p.edit().putBoolean("hideOpinion", v).apply()
    var hideWords: String
        get() = p.getString("hideWords", "").orEmpty()
        set(v) = p.edit().putString("hideWords", v).apply()
    var hiddenOutlets: Set<String>
        get() = p.getStringSet("hiddenOutlets", null)?.map(Sources::cleanSource)?.toSet().orEmpty()
        set(v) = p.edit().putStringSet("hiddenOutlets", v.toSet()).apply()
    var hiddenStories: Set<String>
        get() = p.getStringSet("hiddenStories", null)?.toSet().orEmpty()
        set(v) = p.edit().putStringSet("hiddenStories", v.toSet()).apply()
    /** Topics left out of "All". They still have their own button. */
    var quietTopics: Set<Topic>
        get() = p.getStringSet("quietTopics", null)?.mapNotNull { n -> Topic.entries.firstOrNull { it.name == n } }?.toSet().orEmpty()
        set(v) = p.edit().putStringSet("quietTopics", v.map { it.name }.toSet()).apply()
    val mutes get() = Mutes(hiddenOutlets, Alerts.parseWords(hideWords), hiddenStories, hideOpinion)
    /** "auto" for the phone's own position, the name of a [City], or null when the reader has not said. */
    val place: String?
        get() = p.getString("place", null)
    val near: Near?
        get() = if (place == null || !p.contains("lat")) null
            else Near(p.getFloat("lat", 0f).toDouble(), p.getFloat("lon", 0f).toDouble(), nearKm)
    fun setPlace(name: String, lat: Double, lon: Double) =
        p.edit().putString("place", name).putFloat("lat", lat.toFloat()).putFloat("lon", lon.toFloat()).apply()
    fun forgetPlace() = p.edit().remove("place").remove("lat").remove("lon").remove("nearOnly").apply()
    var nearKm: Int
        get() = p.getInt("nearKm", 10)
        set(v) = p.edit().putInt("nearKm", v).apply()
    /** Alert only for stories near [near]. Chosen words still count anywhere. */
    var nearOnly: Boolean
        get() = p.getBoolean("nearOnly", false)
        set(v) = p.edit().putBoolean("nearOnly", v).apply()
    /** The last fuel prices found. */
    var fuel: Fuel?
        get() = p.getString("fuel", null)?.let { runCatching { Fuel.fromJson(it) }.getOrNull() }
        set(v) = p.edit().putString("fuel", v?.toJson()).apply()
    /** Stories already opened. */
    var read: Set<String>
        get() = p.getStringSet("read", null)?.toSet().orEmpty()
        set(v) = p.edit().putStringSet("read", v.toSet()).apply()
    /** Which edition of the headline clean-up the saved [known] list was made with. */
    var rules: Int
        get() = p.getInt("rules", 0)
        set(v) = p.edit().putInt("rules", v).apply()

    /** Headlines already shown or notified. Null until the first successful check. */
    var known: Set<String>?
        get() = p.getStringSet("known", null)?.toSet()
        set(v) = p.edit().putStringSet("known", v).apply()
}
