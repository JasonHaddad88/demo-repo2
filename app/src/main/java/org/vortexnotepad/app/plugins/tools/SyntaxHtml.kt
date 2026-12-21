package org.vortexnotepad.app.plugins.tools

import org.vortexnotepad.app.editor.EditorScheme
import org.vortexnotepad.app.editor.Language
import org.vortexnotepad.app.editor.Token
import org.vortexnotepad.theme.VortexPalette

/**
 * Renders a document as syntax-colored HTML with line numbers, for "Export as HTML",
 * "Copy as HTML" and printing (the NppExport plugin's job).
 */
object SyntaxHtml {

    /** Above this size the export is plain (uncolored) to keep the page light. */
    const val MAX_COLORED_CHARS = 400_000

    private val CLASS = mapOf(
        Token.KEYWORD to "kw", Token.TYPE to "ty", Token.STRING to "st", Token.NUMBER to "nu",
        Token.COMMENT to "co", Token.FUNCTION to "fn", Token.TAG to "tg", Token.ATTR to "at",
        Token.OPERATOR to "op", Token.HEADING to "hd",
    )

    /** Token runs as (start, end, token), in order and non-overlapping. */
    fun tokens(text: String, language: Language): List<Triple<Int, Int, Token>> {
        val pattern = language.pattern ?: return emptyList()
        if (text.length > MAX_COLORED_CHARS) return emptyList()
        val out = ArrayList<Triple<Int, Int, Token>>()
        try {
            val m = pattern.matcher(text)
            val n = language.tokens.size
            while (m.find()) {
                if (m.end() <= m.start()) continue
                for (g in 1..n) if (m.start(g) != -1) { out += Triple(m.start(), m.end(), language.tokens[g - 1]); break }
            }
        } catch (_: StackOverflowError) {
            return emptyList()
        }
        return out
    }

    /** The colored code as an HTML fragment: a table with one row per line. */
    fun body(text: String, language: Language, lineNumbers: Boolean = true): String {
        val lines = ArrayList<StringBuilder>()
        var cur = StringBuilder()
        lines += cur
        fun emit(segment: String, cls: String?) {
            val parts = segment.split('\n')
            parts.forEachIndexed { i, p ->
                if (i > 0) { cur = StringBuilder(); lines += cur }
                if (p.isEmpty()) return@forEachIndexed
                if (cls != null) cur.append("<span class=\"").append(cls).append("\">")
                cur.append(MarkdownRenderer.escape(p))
                if (cls != null) cur.append("</span>")
            }
        }
        var pos = 0
        for ((s, e, t) in tokens(text, language)) {
            if (s > pos) emit(text.substring(pos, s), null)
            emit(text.substring(s, e), CLASS[t])
            pos = e
        }
        if (pos < text.length) emit(text.substring(pos), null)
        if (text.endsWith("\n") && lines.size > 1) lines.removeAt(lines.size - 1)

        val sb = StringBuilder("<table class=\"code\">")
        lines.forEachIndexed { i, l ->
            sb.append("<tr>")
            if (lineNumbers) sb.append("<td class=\"ln\">").append(i + 1).append("</td>")
            sb.append("<td class=\"src\">").append(if (l.isEmpty()) "&#8203;" else l).append("</td></tr>")
        }
        return sb.append("</table>").toString()
    }

    fun css(scheme: EditorScheme): String {
        fun c(x: Int) = VortexPalette.css(x)
        val sb = StringBuilder()
        sb.append("body{background:${c(scheme.background)};color:${c(scheme.text)};margin:0;padding:12px}")
        sb.append("h1{font:600 15px sans-serif;margin:0 0 10px;color:${c(scheme.gutterTextActive)}}")
        sb.append("table.code{border-collapse:collapse;font:13px/1.5 monospace;tab-size:4;-moz-tab-size:4}")
        sb.append("td.ln{color:${c(scheme.gutterText)};background:${c(scheme.gutterBackground)};text-align:right;")
        sb.append("padding:0 10px 0 8px;border-right:1px solid ${c(scheme.gutterDivider)};user-select:none;vertical-align:top}")
        sb.append("td.src{white-space:pre-wrap;word-break:break-all;padding:0 0 0 12px}")
        for ((t, cls) in CLASS) {
            sb.append('.').append(cls).append("{color:").append(c(scheme.color(t))).append('}')
        }
        sb.append(".co{font-style:italic}.hd{font-weight:bold}")
        sb.append("@media print{body{padding:0}td.src{white-space:pre-wrap}}")
        return sb.toString()
    }

    /** A complete, self-contained HTML page. */
    fun page(text: String, language: Language, scheme: EditorScheme, title: String, lineNumbers: Boolean = true): String =
        "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>${MarkdownRenderer.escape(title)}</title><style>${css(scheme)}</style></head><body>" +
            "<h1>${MarkdownRenderer.escape(title)}</h1>${body(text, language, lineNumbers)}</body></html>\n"
}
