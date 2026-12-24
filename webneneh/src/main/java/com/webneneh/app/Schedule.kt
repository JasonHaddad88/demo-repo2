package com.webneneh.app

/** When one source is next due. Backs off while it fails, so a broken site is not hammered. */
class Schedule(private val everyMs: Long) {
    private var due = 0L
    private var failures = 0
    var etag: String? = null
    var modified: String? = null

    @Synchronized fun isDue(now: Long) = now >= due
    @Synchronized fun succeeded(now: Long) { failures = 0; due = now + everyMs }
    @Synchronized fun failed(now: Long) {
        failures++
        due = now + (RETRY_MS shl minOf(failures - 1, 6)).coerceAtMost(MAX_RETRY_MS)
    }
    /** For pull-to-refresh style requests; still spares a source checked moments ago. */
    @Synchronized fun hurry(now: Long) { due = minOf(due, maxOf(now, due - everyMs + MIN_GAP_MS)) }

    companion object {
        const val RETRY_MS = 20_000L
        const val MAX_RETRY_MS = 15 * 60_000L
        const val MIN_GAP_MS = 15_000L
    }
}
