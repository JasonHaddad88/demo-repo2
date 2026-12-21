package org.vortexnotepad.app.editor

/** One Function List entry. [line] is 1-based; [depth] is the nesting level used for indenting the list. */
data class CodeSymbol(val name: String, val kind: SymbolKind, val line: Int, val offset: Int, val depth: Int)

/**
 * Builds the Function List (classes, functions, sections, headings) from a language's
 * [SymbolRule]s. Matches inside strings, and (except sections) inside comments, are ignored.
 */
object SymbolScanner {
    const val MAX_SYMBOLS = 5_000

    fun scan(text: String, language: Language): List<CodeSymbol> {
        if (language.symbols.isEmpty() || text.isEmpty() || text.length > Highlighter.MAX_CHARS) return emptyList()
        val strings = maskedRanges(text, language, Token.STRING)
        val comments = maskedRanges(text, language, Token.COMMENT)
        val byOffset = java.util.TreeMap<Int, Pair<String, SymbolKind>>()
        for (rule in language.symbols) {
            val m = rule.pattern.matcher(text)
            while (byOffset.size < MAX_SYMBOLS && m.find()) {
                if (m.groupCount() < 1 || m.start(1) < 0) continue
                val raw = m.group(1).trim()
                val name = raw.replace(Regex("\\s+"), " ")
                if (name.isEmpty() || name in Languages.NOT_SYMBOLS) continue
                val off = m.start(1)
                // Section markers are often written as comments ("// MARK:", "# === Setup ==="), so only they may live in one.
                if (isMasked(strings, off) || (rule.kind != SymbolKind.SECTION && isMasked(comments, off)) || byOffset.containsKey(off)) continue
                byOffset[off] = name to rule.kind
            }
        }
        if (byOffset.isEmpty()) return emptyList()

        // Line numbers and indentation in one pass over the text.
        val raw = ArrayList<Triple<Int, Int, Int>>(byOffset.size) // offset, line, indent columns
        var line = 1
        var pos = 0
        var lineStart = 0
        for (off in byOffset.keys) {
            while (pos < off) {
                if (text[pos] == '\n') { line++; lineStart = pos + 1 }
                pos++
            }
            var col = 0
            var i = lineStart
            while (i < text.length && (text[i] == ' ' || text[i] == '\t')) {
                col += if (text[i] == '\t') 4 else 1
                i++
            }
            raw += Triple(off, line, col)
        }
        val unit = raw.map { it.third }.filter { it > 0 }.minOrNull() ?: 4
        return raw.map { (off, ln, indent) ->
            val (name, kind) = byOffset.getValue(off)
            val depth = when {
                kind == SymbolKind.HEADING && language.id == Languages.MARKDOWN.id ->
                    text.substring(lineStartOf(text, off), off).count { it == '#' } - 1
                kind == SymbolKind.HEADING -> headingLevel(text, off) - 1
                else -> indent / unit
            }
            CodeSymbol(name, kind, ln, off, depth.coerceIn(0, 8))
        }
    }

    private fun lineStartOf(text: String, off: Int): Int {
        var s = off
        while (s > 0 && text[s - 1] != '\n') s--
        return s
    }

    /** For `<h3>Title` returns 3. */
    private fun headingLevel(text: String, off: Int): Int {
        val lt = text.lastIndexOf('<', off)
        return if (lt >= 0 && lt + 2 < text.length && (text[lt + 1] == 'h' || text[lt + 1] == 'H')) text[lt + 2].digitToIntOrNull() ?: 1 else 1
    }

    /** Sorted [start, end) pairs of [kind] tokens. */
    private fun maskedRanges(text: String, language: Language, kind: Token): IntArray {
        val pattern = language.pattern ?: return IntArray(0)
        val tokens = language.tokens
        var out = IntArray(256)
        var n = 0
        try {
            val m = pattern.matcher(text)
            while (m.find()) {
                if (m.end() <= m.start()) continue
                var tok: Token? = null
                for (g in 1..tokens.size) if (m.start(g) != -1) { tok = tokens[g - 1]; break }
                if (tok != kind) continue
                if (n + 2 > out.size) out = out.copyOf(out.size * 2)
                out[n++] = m.start(); out[n++] = m.end()
            }
        } catch (_: StackOverflowError) {
            return IntArray(0)
        }
        return out.copyOf(n)
    }

    private fun isMasked(r: IntArray, off: Int): Boolean {
        var lo = 0
        var hi = r.size / 2
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (r[mid * 2 + 1] <= off) lo = mid + 1 else hi = mid
        }
        return lo < r.size / 2 && r[lo * 2] <= off
    }
}
