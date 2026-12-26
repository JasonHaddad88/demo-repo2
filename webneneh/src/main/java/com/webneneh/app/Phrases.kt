package com.webneneh.app

/**
 * A list of phrases to look for in normalized text, each starting with a space so that it only
 * matches at the start of a word. Indexed by first letters: hundreds of phrases cost about as much
 * as a handful, which matters when every headline is checked against all of them.
 */
class Phrases(phrases: Collection<String>) {
    private val byStart = phrases.groupBy { it.substring(0, KEY) }

    fun isIn(text: String): Boolean {
        each(text) { return true }
        return false
    }

    fun findAll(text: String, into: MutableSet<String>) = each(text) { into += it }

    private inline fun each(text: String, found: (String) -> Unit) {
        var at = text.indexOf(' ')
        while (at >= 0 && at + KEY <= text.length) {
            byStart[text.substring(at, at + KEY)]?.forEach { if (text.startsWith(it, at)) found(it) }
            at = text.indexOf(' ', at + 1)
        }
    }

    private companion object { const val KEY = 3 }
}
