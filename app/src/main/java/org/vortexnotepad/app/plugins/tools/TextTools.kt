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
