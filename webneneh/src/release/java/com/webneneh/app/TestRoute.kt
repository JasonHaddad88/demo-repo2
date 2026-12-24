package com.webneneh.app

import android.content.Intent

/** Release builds always talk straight to the real sites. */
object TestRoute {
    fun of(url: String) = url
    fun configure(@Suppress("UNUSED_PARAMETER") intent: Intent) {}
}
