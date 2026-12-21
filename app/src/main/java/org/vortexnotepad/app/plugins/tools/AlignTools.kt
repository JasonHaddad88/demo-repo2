package org.vortexnotepad.app.plugins.tools

/** Lines up assignments, colons or columns (like the Notepad++ "Code alignment" plugin). */
object AlignTools {

    /** `=` but not `==`, `<=`, `>=`, `!=` or `=>`; compound operators (`+=`, `:=`, `??=`) count as one. */
    private val ASSIGN = Regex("(?<![=!<>])[-+*/%&|^.?:]*=(?![=>~])")

    /**
     * Aligns the first occurrence of [token] on every line that has it.
     * - `=` (and compound assignments) are padded *before* the operator, which is right-aligned.
     * - `:` stays attached to the key; the values after it are lined up.
     * - `,` aligns every column, as a table.
     * - Anything else is padded before the token.
     */
    fun align(block: String, token: String): String = when (token) {
        "=" -> alignOperator(block, ASSIGN)
        ":" -> alignAfter(block, ":")
        "," -> alignColumns(block, ',')
        else -> alignOperator(block, Regex(Regex.escape(token)))
    }

    private fun lines(block: String) = block.split('\n')

    private fun alignOperator(block: String, op: Regex): String {
        val ls = lines(block)
        val matches = ls.map { l -> op.find(l)?.takeIf { it.range.first > 0 && l.substring(0, it.range.first).isNotBlank() } }
        val prefixW = matches.zip(ls).filter { it.first != null }.maxOfOrNull { (m, l) -> l.substring(0, m!!.range.first).trimEnd().length } ?: return block
        val opW = matches.filterNotNull().maxOf { it.value.length }
        return ls.zip(matches).joinToString("\n") { (l, m) ->
            if (m == null) l
            else {
                val prefix = l.substring(0, m.range.first).trimEnd()
                val rest = l.substring(m.range.last + 1).trimStart()
                prefix.padEnd(prefixW) + " " + m.value.padStart(opW) + (if (rest.isEmpty()) "" else " $rest")
            }
        }
    }

    private fun alignAfter(block: String, token: String) : String {
        val ls = lines(block)
        val idx = ls.map { l -> l.indexOf(token).takeIf { it > 0 && l.substring(0, it).isNotBlank() && !l.startsWith(token, it + 1) } }
        val keyW = ls.zip(idx).filter { it.second != null }.maxOfOrNull { (l, i) -> l.substring(0, i!!).trimEnd().length } ?: return block
        return ls.zip(idx).joinToString("\n") { (l, i) ->
            if (i == null) l
            else {
                val rest = l.substring(i + token.length).trimStart()
                if (rest.isEmpty()) l
                else (l.substring(0, i).trimEnd() + token).padEnd(keyW + token.length) + " " + rest
            }
        }
    }

    private fun alignColumns(block: String, sep: Char): String {
        val ls = lines(block)
        val rows = ls.map { l ->
            if (sep !in l) null
            else {
                val indent = l.takeWhile { it == ' ' || it == '\t' }
                indent to l.substring(indent.length).split(sep).map { it.trim() }
            }
        }
        val cols = rows.filterNotNull().maxOfOrNull { it.second.size } ?: return block
        val widths = IntArray(cols) { c -> rows.filterNotNull().maxOf { r -> (r.second.getOrNull(c)?.length ?: 0) } }
        return ls.zip(rows).joinToString("\n") { (l, r) ->
            if (r == null) l
            else r.first + r.second.mapIndexed { c, v -> if (c == r.second.size - 1) v else (v + sep).padEnd(widths[c] + 1) }.joinToString(" ").trimEnd()
        }
    }
}
