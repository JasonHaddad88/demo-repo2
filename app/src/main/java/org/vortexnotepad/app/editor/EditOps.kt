package org.vortexnotepad.app.editor

/** A single replacement of [start, end) by [text], with the selection to apply afterwards. */
data class TextEdit(val start: Int, val end: Int, val text: String, val selStart: Int, val selEnd: Int)

/** Line-oriented editing commands, kept free of Android types so they can be unit tested. */
object EditOps {

    /**
     * The [start, end) range of the full lines touched by the selection [a, b], without the final
     * newline. A selection that ends at the very start of a line doesn't include that line.
     */
    fun lineRange(text: CharSequence, a: Int, b: Int): Pair<Int, Int> {
        val lo = minOf(a, b).coerceIn(0, text.length)
        var hi = maxOf(a, b).coerceIn(0, text.length)
        if (hi > lo && text[hi - 1] == '\n') hi--
        var s = lo
        while (s > 0 && text[s - 1] != '\n') s--
        var e = hi
        while (e < text.length && text[e] != '\n') e++
        return s to e
    }

    /** Toggle Comment (Ctrl+Q): line comments where the language has them, otherwise a block comment. */
    fun toggleComment(text: String, a: Int, b: Int, language: Language): TextEdit? {
        language.lineComment?.let { return toggleLineComment(text, a, b, it) }
        val block = language.blockComment ?: return null
        return toggleBlockComment(text, a, b, block.first, block.second, wholeLines = true)
    }

    fun toggleLineComment(text: String, a: Int, b: Int, token: String): TextEdit {
        val (s, e) = lineRange(text, a, b)
        val lines = text.substring(s, e).split('\n')
        val nonBlank = lines.filter { it.isNotBlank() }
        val uncomment = nonBlank.isNotEmpty() && nonBlank.all { it.trimStart().startsWith(token) }
        val out = if (uncomment) {
            lines.joinToString("\n") { line ->
                val i = line.indexOf(token)
                if (line.isBlank() || i < 0) line
                else {
                    var j = i + token.length
                    if (j < line.length && line[j] == ' ') j++
                    line.substring(0, i) + line.substring(j)
                }
            }
        } else {
            val indent = nonBlank.minOfOrNull { l -> l.takeWhile { it == ' ' || it == '\t' }.length } ?: 0
            lines.joinToString("\n") { line ->
                if (line.isBlank() && nonBlank.isNotEmpty()) line
                else line.substring(0, minOf(indent, line.length)) + token + " " + line.substring(minOf(indent, line.length))
            }
        }
        return finish(s, e, out, a, b)
    }

    /** Toggle Block Comment (Ctrl+Shift+Q): wraps the selection (or the current lines) in [open]/[close]. */
    fun toggleBlockComment(text: String, a: Int, b: Int, open: String, close: String, wholeLines: Boolean = false): TextEdit {
        var s = minOf(a, b).coerceIn(0, text.length)
        var e = maxOf(a, b).coerceIn(0, text.length)
        if (s == e || wholeLines) {
            val r = lineRange(text, a, b)
            s = r.first; e = r.second
            // Comment the text of the lines, not their indentation.
            while (s < e && (text[s] == ' ' || text[s] == '\t')) s++
            while (e > s && text[e - 1].isWhitespace()) e--
        }
        val region = text.substring(s, e)
        val out = if (region.startsWith(open) && region.endsWith(close) && region.length >= open.length + close.length) {
            var inner = region.substring(open.length, region.length - close.length)
            if (inner.startsWith(" ")) inner = inner.substring(1)
            if (inner.endsWith(" ")) inner = inner.substring(0, inner.length - 1)
            inner
        } else "$open $region $close"
        return TextEdit(s, e, out, s, s + out.length)
    }

    /** Move Line Up / Down (Ctrl+Shift+↑/↓): returns null at the start / end of the document. */
    fun moveLines(text: String, a: Int, b: Int, up: Boolean): TextEdit? {
        val (s, e) = lineRange(text, a, b)
        val block = text.substring(s, e)
        val lo = minOf(a, b)
        val hi = maxOf(a, b)
        return if (up) {
            if (s == 0) return null
            var ps = s - 1
            while (ps > 0 && text[ps - 1] != '\n') ps--
            val prev = text.substring(ps, s - 1)
            val shift = prev.length + 1
            TextEdit(ps, e, block + "\n" + prev, lo - shift, hi - shift)
        } else {
            if (e >= text.length) return null
            var ne = e + 1
            while (ne < text.length && text[ne] != '\n') ne++
            val next = text.substring(e + 1, ne)
            val shift = next.length + 1
            TextEdit(s, ne, next + "\n" + block, lo + shift, hi + shift)
        }
    }

    private fun finish(s: Int, e: Int, out: String, a: Int, b: Int): TextEdit {
        val delta = out.length - (e - s)
        return if (a == b) {
            val caret = (a + delta).coerceIn(s, s + out.length)
            TextEdit(s, e, out, caret, caret)
        } else TextEdit(s, e, out, s, s + out.length)
    }

    private val PAIRS = mapOf('(' to ')', '[' to ']', '{' to '}', '"' to '"', '\'' to '\'', '`' to '`')
    val CLOSERS = setOf(')', ']', '}', '"', '\'', '`')

    /**
     * The character to insert after a just-typed [c], or null. Brackets close unless the caret is
     * right before a word; quotes close only between "neutral" characters, so `it's` stays alone.
     */
    fun autoCloser(c: Char, before: Char?, after: Char?): Char? {
        val close = PAIRS[c] ?: return null
        val afterOk = after == null || after.isWhitespace() || after in ")]},;:"
        if (!afterOk) return null
        if (c == '"' || c == '\'' || c == '`') {
            if (before != null && (before.isLetterOrDigit() || before == '_' || before == c || before == '\\')) return null
        }
        return close
    }
}
