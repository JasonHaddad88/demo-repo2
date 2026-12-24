package com.webneneh.app

import android.content.Intent
import java.net.URLEncoder

/** Debug builds can go through a relay on the computer running the emulator. */
object TestRoute {
    @Volatile private var relay: String? = null
    fun of(url: String) = relay?.let { it + URLEncoder.encode(url, "UTF-8") } ?: url
    fun configure(intent: Intent) { intent.getStringExtra("relay")?.let { relay = it } }
}
