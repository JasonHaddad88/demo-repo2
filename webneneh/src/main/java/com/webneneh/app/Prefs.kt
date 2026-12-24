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
    /** Headlines already shown or notified. Null until the first successful check. */
    var known: Set<String>?
        get() = p.getStringSet("known", null)?.toSet()
        set(v) = p.edit().putStringSet("known", v).apply()
}
