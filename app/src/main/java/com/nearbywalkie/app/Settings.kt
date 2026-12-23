package com.nearbywalkie.app

import android.content.Context
import android.os.Build

class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var name: String
        get() = p.getString("name", null)?.takeIf { it.isNotBlank() } ?: Build.MODEL
        set(v) = p.edit().putString("name", v.trim()).apply()
    var channel: Int
        get() = p.getInt("channel", 1).coerceIn(Channels.RANGE)
        set(v) = p.edit().putInt("channel", v).apply()
    var bridge: Boolean
        get() = p.getBoolean("bridge", false)
        set(v) = p.edit().putBoolean("bridge", v).apply()
    var voxLevel: Int
        get() = p.getInt("voxLevel", 50)
        set(v) = p.edit().putInt("voxLevel", v).apply()
    var keyTone: Boolean
        get() = p.getBoolean("keyTone", true)
        set(v) = p.edit().putBoolean("keyTone", v).apply()
}
