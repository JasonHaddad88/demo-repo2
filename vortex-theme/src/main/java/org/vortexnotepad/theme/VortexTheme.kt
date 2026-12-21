package org.vortexnotepad.theme

import android.app.Activity
import android.content.Context
import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import androidx.appcompat.app.AppCompatDelegate

/** The Vortex theme family. */
enum class VortexVariant(
    val id: String,
    @StringRes val label: Int,
    val nightMode: Int,
    @StyleRes val style: Int,
) {
    SYSTEM("system", R.string.vortex_theme_system, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, R.style.Theme_Vortex),
    DEEP_VORTEX("deep_vortex", R.string.vortex_theme_deep_vortex, AppCompatDelegate.MODE_NIGHT_YES, R.style.Theme_Vortex),
    EVENT_HORIZON("event_horizon", R.string.vortex_theme_event_horizon, AppCompatDelegate.MODE_NIGHT_NO, R.style.Theme_Vortex),
    SINGULARITY("singularity", R.string.vortex_theme_singularity, AppCompatDelegate.MODE_NIGHT_YES, R.style.Theme_Vortex_Singularity);

    companion object {
        fun fromId(id: String?): VortexVariant? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Applies the Vortex theme to any app in this repository.
 *
 * ```
 * override fun onCreate(savedInstanceState: Bundle?) {
 *     VortexTheme.applyBeforeCreate(this)
 *     super.onCreate(savedInstanceState)
 *     ...
 * }
 * ```
 */
object VortexTheme {
    private const val PREFS = "vortex_theme"
    private const val KEY = "variant"

    /** The default look when the user hasn't chosen one. */
    var defaultVariant: VortexVariant = VortexVariant.DEEP_VORTEX

    fun current(context: Context): VortexVariant =
        VortexVariant.fromId(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
            ?: defaultVariant

    /** Call before `super.onCreate()` so the right theme and day/night mode are used. */
    fun applyBeforeCreate(activity: Activity) {
        val v = current(activity)
        AppCompatDelegate.setDefaultNightMode(v.nightMode)
        activity.setTheme(v.style)
    }

    /** Saves [variant] and restyles [activity] (and, via night mode, the rest of the app). */
    fun select(activity: Activity, variant: VortexVariant) {
        val previous = current(activity)
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, variant.id).apply()
        if (previous.nightMode != variant.nightMode) {
            AppCompatDelegate.setDefaultNightMode(variant.nightMode) // AppCompat recreates activities
        } else if (previous != variant) {
            activity.recreate()
        }
    }
}
