package org.vortexnotepad.app.plugins.tools

import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64

/** Line and encoding operations (the TextFX / MIME Tools side of Notepad++ plugins). */
object TextTools {

    /** Applies [op] to the lines of [text], preserving a trailing newline. */
    private fun lines(text: String, op: (List<String>) -> List<String>): String {
        val trailing = text.endsWith("\n")
        val body = if (trailing) text.dropLast(1) else text
        val out = op(body.split('\n')).joinToString("\n")
        return if (trailing) out + "\n" else out
    }

    fun sortLines(text: String, descending: Boolean = false, ignoreCase: Boolean = true): String = lines(text) { ls ->
        val cmp = if (ignoreCase) String.CASE_INSENSITIVE_ORDER.then(naturalOrder()) else naturalOrder()
        if (descending) ls.sortedWith(cmp.reversed()) else ls.sortedWith(cmp)
    }

    fun uniqueLines(text: String) = lines(text) { it.distinct() }
    fun removeEmptyLines(text: String) = lines(text) { ls -> ls.filter { it.isNotBlank() } }
    fun reverseLines(text: String) = lines(text) { it.reversed() }
    fun trimLines(text: String) = lines(text) { ls -> ls.map { it.trimEnd() } }
    fun sortLinesByLength(text: String) = lines(text) { ls -> ls.sortedWith(compareBy<String> { it.length }.then(String.CASE_INSENSITIVE_ORDER)) }

    /** Natural order: "file2" sorts before "file10". */
    fun sortLinesNatural(text: String) = lines(text) { ls -> ls.sortedWith(NATURAL) }

    val NATURAL: Comparator<String> = Comparator { a, b ->
        val ca = CHUNK.findAll(a.lowercase()).map { it.value }.toList()
        val cb = CHUNK.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(ca.size, cb.size)) {
            val x = ca[i]
            val y = cb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) {
                val nx = x.trimStart('0')
                val ny = y.trimStart('0')
                if (nx.length != ny.length) nx.length - ny.length else nx.compareTo(ny)
            } else x.compareTo(y)
            if (c != 0) return@Comparator c
        }
        if (ca.size != cb.size) ca.size - cb.size else a.compareTo(b)
    }
    private val CHUNK = Regex("\\d+|\\D+")

    fun shuffleLines(text: String, random: java.util.Random = java.security.SecureRandom()) =
        lines(text) { it.shuffled(random) }

    fun numberLines(text: String) = lines(text) { ls ->
        val w = ls.size.toString().length
        ls.mapIndexed { i, l -> (i + 1).toString().padStart(w) + ". " + l }
    }

    fun collapseBlankLines(text: String): String = text.replace(Regex("\\n[ \\t]*(?:\\n[ \\t]*)+\\n"), "\n\n")
    fun trimBothEnds(text: String) = lines(text) { ls -> ls.map { it.trim() } }

    /** The [top] most frequent words, case-insensitive. */
    fun wordFrequency(text: String, top: Int = 40): List<Pair<String, Int>> =
        Regex("[\\p{L}\\p{N}'’_-]+").findAll(text.lowercase())
            .map { it.value.trim('\'', '’', '-', '_') }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(top).map { it.key to it.value }

    fun joinLines(text: String) = text.trimEnd('\n').split('\n').joinToString(" ") { it.trim() }.trim()

    fun base64Encode(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
    fun base64Decode(text: String): String =
        String(Base64.getMimeDecoder().decode(text.trim()), Charsets.UTF_8)

    fun urlEncode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    fun urlDecode(text: String): String = URLDecoder.decode(text, "UTF-8")

    fun hash(text: String, algorithm: String): String =
        MessageDigest.getInstance(algorithm).digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    data class Stats(val characters: Int, val charactersNoSpaces: Int, val words: Int, val lines: Int, val paragraphs: Int)

    fun stats(text: String) = Stats(
        characters = text.length,
        charactersNoSpaces = text.count { !it.isWhitespace() },
        words = Regex("\\S+").findAll(text).count(),
        lines = if (text.isEmpty()) 0 else text.count { it == '\n' } + if (text.endsWith("\n")) 0 else 1,
        paragraphs = text.split(Regex("\\n\\s*\\n")).count { it.isNotBlank() },
    )
}
