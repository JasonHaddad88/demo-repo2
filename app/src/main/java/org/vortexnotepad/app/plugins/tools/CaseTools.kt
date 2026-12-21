package org.vortexnotepad.app.plugins.tools

import java.util.Locale

/** Case conversions, including identifier styles (camelCase, snake_case, …). */
object CaseTools {

    fun titleCase(text: String): String =
        Regex("\\p{L}[\\p{L}\\p{M}'’]*").replace(text) { m ->
            m.value.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
        }

    fun sentenceCase(text: String): String {
        val lower = text.lowercase(Locale.ROOT)
        val sb = StringBuilder(lower)
        var start = true
        for (i in sb.indices) {
            val c = sb[i]
            if (start && c.isLetter()) { sb.setCharAt(i, c.uppercaseChar()); start = false }
            else if (c == '.' || c == '!' || c == '?' || c == '\n') start = true
            else if (!c.isWhitespace()) start = false
        }
        return sb.toString()
    }

    fun invertCase(text: String): String = buildString(text.length) {
        for (c in text) append(if (c.isUpperCase()) c.lowercaseChar() else if (c.isLowerCase()) c.uppercaseChar() else c)
    }

    /** Splits "parseHTTPResponse_code-v2" into [parse, HTTP, Response, code, v2]. */
    fun words(text: String): List<String> =
        text.split(Regex("[^\\p{L}\\p{N}]+"))
            .flatMap { it.split(Regex("(?<=[\\p{Ll}\\p{N}])(?=\\p{Lu})|(?<=\\p{Lu})(?=\\p{Lu}\\p{Ll})")) }
            .filter { it.isNotEmpty() }

    private fun perLine(text: String, f: (List<String>) -> String): String =
        text.split('\n').joinToString("\n") { line ->
            val lead = line.takeWhile { it.isWhitespace() }
            val w = words(line)
            if (w.isEmpty()) line else lead + f(w)
        }

    private fun cap(w: String) = w.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }

    fun camelCase(text: String) = perLine(text) { w -> w.first().lowercase(Locale.ROOT) + w.drop(1).joinToString("") { cap(it) } }
    fun pascalCase(text: String) = perLine(text) { w -> w.joinToString("") { cap(it) } }
    fun snakeCase(text: String) = perLine(text) { w -> w.joinToString("_") { it.lowercase(Locale.ROOT) } }
    fun constantCase(text: String) = perLine(text) { w -> w.joinToString("_") { it.uppercase(Locale.ROOT) } }
    fun kebabCase(text: String) = perLine(text) { w -> w.joinToString("-") { it.lowercase(Locale.ROOT) } }
    fun dotCase(text: String) = perLine(text) { w -> w.joinToString(".") { it.lowercase(Locale.ROOT) } }
}
