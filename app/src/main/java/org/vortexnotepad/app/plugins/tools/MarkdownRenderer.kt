package org.vortexnotepad.app.plugins.tools

/**
 * A compact CommonMark/GFM-flavoured Markdown → HTML renderer for previews.
 *
 * Supports headings (ATX + setext), paragraphs, emphasis, strong, strikethrough, inline code,
 * fenced and indented code blocks, block quotes, nested ordered/unordered/task lists, tables,
 * horizontal rules, links, images and autolinks. Raw HTML is escaped and unsafe link schemes
 * are neutralised, so previews can't run script.
 */
object MarkdownRenderer {

    private val FENCE = Regex("^ {0,3}(`{3,}|~{3,})\\s*([^`\\s]*).*$")
    private val ATX = Regex("^ {0,3}(#{1,6})(?:[ \\t]+(.*?))?(?:[ \\t]+#+)?[ \\t]*$")
    private val HR = Regex("^ {0,3}(?:(?:-[ \\t]*){3,}|(?:\\*[ \\t]*){3,}|(?:_[ \\t]*){3,})$")
    private val QUOTE = Regex("^ {0,3}> ?(.*)$")
    private val LIST = Regex("^( *)([-*+]|\\d{1,9}[.)])(?:[ \\t]+(.*))?$")
    private val TABLE_SEP = Regex("^\\s*\\|?\\s*:?-{1,}:?\\s*(?:\\|\\s*:?-{1,}:?\\s*)*\\|?\\s*$")
    private val SETEXT1 = Regex("^ {0,3}=+[ \\t]*$")
    private val SETEXT2 = Regex("^ {0,3}-+[ \\t]*$")

    fun render(markdown: String): String {
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ").split('\n')
        val sb = StringBuilder()
        blocks(lines, sb)
        return sb.toString()
    }

    /** A full standalone HTML page. Colors are CSS values (e.g. `#0E0C20`). */
    fun page(title: String, body: String, colors: PageColors, extraCss: String = ""): String = """
        |<!DOCTYPE html><html><head><meta charset="utf-8">
        |<meta name="viewport" content="width=device-width, initial-scale=1">
        |<title>${escape(title)}</title><style>
        |body{background:${colors.background};color:${colors.text};font:16px/1.6 sans-serif;margin:0;padding:16px 18px 48px;word-wrap:break-word}
        |h1,h2,h3,h4,h5,h6{color:${colors.heading};line-height:1.25;margin:1.4em 0 .5em}
        |h1,h2{border-bottom:1px solid ${colors.border};padding-bottom:.25em}
        |a{color:${colors.link}} img{max-width:100%}
        |code,pre{font-family:monospace;background:${colors.codeBackground};border-radius:6px}
        |code{padding:.15em .35em;font-size:.9em} pre{padding:12px 14px;overflow-x:auto;line-height:1.45}
        |pre code{padding:0;background:none}
        |blockquote{margin:1em 0;padding:.1em 1em;border-left:4px solid ${colors.accent};color:${colors.muted}}
        |table{border-collapse:collapse;display:block;overflow-x:auto} th,td{border:1px solid ${colors.border};padding:6px 12px}
        |th{background:${colors.codeBackground}} hr{border:0;height:2px;background:linear-gradient(90deg,#FF3D9A,#7C4DFF,#00E5FF)}
        |li>p{margin:.2em 0} ul.task{list-style:none;padding-left:1.2em}
        |details{margin-left:.2em} summary{cursor:pointer} .ch{margin-left:1.2em;border-left:1px solid ${colors.border};padding-left:.6em}
        |.k{color:${colors.accent}} .s{color:${colors.string}} .n{color:${colors.number}} .w{color:${colors.heading}} .c,.b{color:${colors.muted}}
        |$extraCss
        |</style></head><body>
        |$body
        |</body></html>
    """.trimMargin()

    data class PageColors(
        val background: String,
        val text: String,
        val heading: String,
        val link: String,
        val accent: String,
        val muted: String,
        val border: String,
        val codeBackground: String,
        val string: String,
        val number: String,
    )

    // ---- Blocks ---------------------------------------------------------------------------

    private fun blocks(lines: List<String>, sb: StringBuilder) {
        var i = 0
        val n = lines.size
        while (i < n) {
            val line = lines[i]
            if (line.isBlank()) { i++; continue }

            val fenceMatch = FENCE.matchEntire(line)
            if (fenceMatch != null) {
                val fence = fenceMatch.groupValues[1]
                val lang = fenceMatch.groupValues[2]
                val code = StringBuilder()
                var j = i + 1
                while (j < n) {
                    val t = lines[j].trim()
                    if (t.length >= fence.length && t.all { it == fence[0] }) break
                    code.append(lines[j]).append('\n'); j++
                }
                sb.append("<pre><code")
                if (lang.isNotEmpty()) sb.append(" class=\"language-").append(escape(lang)).append('"')
                sb.append('>').append(escape(code.toString())).append("</code></pre>\n")
                i = j + 1
                continue
            }

            val atx = ATX.matchEntire(line)
            if (atx != null) {
                val level = atx.groupValues[1].length
                val text = atx.groupValues[2]
                sb.append("<h").append(level).append(" id=\"").append(slug(text)).append("\">")
                    .append(inline(text)).append("</h").append(level).append(">\n")
                i++
                continue
            }

            if (HR.matches(line)) { sb.append("<hr>\n"); i++; continue }

            if (QUOTE.matches(line)) {
                val inner = ArrayList<String>()
                while (i < n && lines[i].isNotBlank()) {
                    val q = QUOTE.matchEntire(lines[i])
                    inner += q?.groupValues?.get(1) ?: lines[i]
                    i++
                }
                sb.append("<blockquote>\n")
                blocks(inner, sb)
                sb.append("</blockquote>\n")
                continue
            }

            if (i + 1 < n && '|' in line && TABLE_SEP.matches(lines[i + 1]) && '-' in lines[i + 1]) {
                i = table(lines, i, sb)
                continue
            }

            if (LIST.matches(line) && LIST.matchEntire(line)!!.groupValues[3].isNotBlank()) {
                i = list(lines, i, sb)
                continue
            }

            if (line.startsWith("    ")) {
                val code = StringBuilder()
                while (i < n && (lines[i].startsWith("    ") || lines[i].isBlank())) {
                    code.append(lines[i].removePrefix("    ")).append('\n'); i++
                }
                sb.append("<pre><code>").append(escape(code.toString().trimEnd('\n') + "\n")).append("</code></pre>\n")
                continue
            }

            // Paragraph (possibly a setext heading).
            val para = ArrayList<String>()
            while (i < n && lines[i].isNotBlank()) {
                val l = lines[i]
                if (para.isNotEmpty() && (SETEXT1.matches(l) || SETEXT2.matches(l))) {
                    val level = if (SETEXT1.matches(l)) 1 else 2
                    val text = para.joinToString(" ") { it.trim() }
                    sb.append("<h").append(level).append(" id=\"").append(slug(text)).append("\">")
                        .append(inline(text)).append("</h").append(level).append(">\n")
                    para.clear()
                    i++
                    break
                }
                if (para.isNotEmpty() && startsBlock(l)) break
                para += l
                i++
            }
            if (para.isNotEmpty()) {
                sb.append("<p>").append(inline(para.joinToString("\n") { it.trimStart() })).append("</p>\n")
            }
        }
    }

    private fun startsBlock(l: String) =
        FENCE.matches(l) || ATX.matches(l) || HR.matches(l) || QUOTE.matches(l) ||
            (LIST.matchEntire(l)?.groupValues?.get(3)?.isNotBlank() == true)

    private fun indentOf(s: String) = s.length - s.trimStart(' ').length

    private fun list(lines: List<String>, start: Int, sb: StringBuilder): Int {
        val first = LIST.matchEntire(lines[start])!!
        val indent = first.groupValues[1].length
        val ordered = first.groupValues[2][0].isDigit()
        val startNum = if (ordered) first.groupValues[2].dropLast(1).toIntOrNull() ?: 1 else 1
        val items = ArrayList<MutableList<String>>()
        var contentIndent = indent + first.groupValues[2].length + 1
        var loose = false
        var i = start
        while (i < lines.size) {
            val l = lines[i]
            val m = LIST.matchEntire(l)
            if (m != null && m.groupValues[1].length == indent && m.groupValues[2][0].isDigit() == ordered) {
                items += mutableListOf(m.groupValues[3])
                contentIndent = indent + m.groupValues[2].length + 1
                i++; continue
            }
            if (l.isBlank()) {
                var j = i + 1
                while (j < lines.size && lines[j].isBlank()) j++
                val nextIsItem = j < lines.size && LIST.matchEntire(lines[j])?.let {
                    it.groupValues[1].length == indent && it.groupValues[2][0].isDigit() == ordered
                } == true
                if (j < lines.size && (indentOf(lines[j]) >= contentIndent || nextIsItem)) {
                    if (nextIsItem) loose = true
                    items.last() += ""
                    i++; continue
                }
                break
            }
            if (indentOf(l) > indent) {
                items.last() += l.drop(minOf(indentOf(l), contentIndent))
                i++; continue
            }
            if (!startsBlock(l) && lines[i - 1].isNotBlank()) { // lazy continuation
                items.last() += l.trim()
                i++; continue
            }
            break
        }
        val isTask = !ordered && items.any { TASK.containsMatchIn(it.first()) }
        sb.append(if (ordered) (if (startNum != 1) "<ol start=\"$startNum\">" else "<ol>") else if (isTask) "<ul class=\"task\">" else "<ul>").append('\n')
        for (item in items) {
            sb.append("<li>")
            var head = item.first()
            TASK.find(head)?.let { t ->
                val checked = t.groupValues[1].isNotBlank()
                sb.append("<input type=\"checkbox\" disabled").append(if (checked) " checked" else "").append("> ")
                head = head.substring(t.range.last + 1)
            }
            val body = listOf(head) + item.drop(1)
            if (!loose && body.drop(1).none { it.isBlank() || startsBlock(it) }) {
                sb.append(inline(body.joinToString("\n") { it.trim() }))
            } else if (!loose) {
                // first line inline, nested blocks after it
                val restStart = body.indexOfFirst { it.isBlank() || startsBlock(it) }.let { if (it <= 0) 1 else it }
                sb.append(inline(body.take(restStart).joinToString("\n") { it.trim() })).append('\n')
                blocks(body.drop(restStart), sb)
            } else {
                blocks(body, sb)
            }
            sb.append("</li>\n")
        }
        sb.append(if (ordered) "</ol>\n" else "</ul>\n")
        return i
    }

    private val TASK = Regex("^\\[([ xX])]\\s+")

    private fun splitRow(row: String): List<String> {
        var r = row.trim()
        if (r.startsWith("|")) r = r.substring(1)
        if (r.endsWith("|") && !r.endsWith("\\|")) r = r.dropLast(1)
        val cells = ArrayList<String>()
        val cur = StringBuilder()
        var k = 0
        while (k < r.length) {
            val c = r[k]
            if (c == '\\' && k + 1 < r.length && r[k + 1] == '|') { cur.append('|'); k += 2; continue }
            if (c == '|') { cells += cur.toString().trim(); cur.clear() } else cur.append(c)
            k++
        }
        cells += cur.toString().trim()
        return cells
    }

    private fun table(lines: List<String>, start: Int, sb: StringBuilder): Int {
        val header = splitRow(lines[start])
        val aligns = splitRow(lines[start + 1]).map {
            when {
                it.startsWith(":") && it.endsWith(":") -> "center"
                it.endsWith(":") -> "right"
                it.startsWith(":") -> "left"
                else -> null
            }
        }
        fun cell(tag: String, text: String, idx: Int) {
            sb.append('<').append(tag)
            aligns.getOrNull(idx)?.let { sb.append(" style=\"text-align:").append(it).append('"') }
            sb.append('>').append(inline(text)).append("</").append(tag).append('>')
        }
        sb.append("<table><thead><tr>")
        header.forEachIndexed { idx, h -> cell("th", h, idx) }
        sb.append("</tr></thead><tbody>\n")
        var i = start + 2
        while (i < lines.size && lines[i].isNotBlank() && '|' in lines[i]) {
            sb.append("<tr>")
            val cells = splitRow(lines[i])
            for (idx in header.indices) cell("td", cells.getOrElse(idx) { "" }, idx)
            sb.append("</tr>\n")
            i++
        }
        sb.append("</tbody></table>\n")
        return i
    }

    // ---- Inlines --------------------------------------------------------------------------

    private val CODE_SPAN = Regex("(`+)([\\s\\S]*?[^`])\\1(?!`)")
    private val BACKSLASH = Regex("\\\\([\\\\`*_{}\\[\\]()#+\\-.!>~|])")
    private val IMAGE = Regex("!\\[([^\\]]*)]\\(\\s*([^\\s)]+)(?:\\s+&quot;(.*?)&quot;)?\\s*\\)")
    private val LINK = Regex("\\[([^\\]]+)]\\(\\s*([^\\s)]+)(?:\\s+&quot;(.*?)&quot;)?\\s*\\)")
    private val AUTOLINK = Regex("&lt;((?:https?|mailto):[^\\s&]+(?:&amp;[^\\s&]+)*)&gt;")
    private val STRONG = Regex("\\*\\*(?=\\S)([\\s\\S]+?)(?<=\\S)\\*\\*|__(?=\\S)([\\s\\S]+?)(?<=\\S)__")
    private val EM = Regex("(?<![*\\w])\\*(?=[^\\s*])([\\s\\S]+?)(?<=[^\\s*])\\*(?!\\*)|(?<![_\\w])_(?=[^\\s_])([\\s\\S]+?)(?<=[^\\s_])_(?![_\\w])")
    private val STRIKE = Regex("~~(?=\\S)([\\s\\S]+?)(?<=\\S)~~")
    private val HARD_BREAK = Regex("(?: {2,}|\\\\)\\n")

    fun inline(text: String): String {
        val stash = ArrayList<String>()
        fun keep(html: String): String { stash += html; return "\u0000${stash.size - 1}\u0000" }

        var s = CODE_SPAN.replace(text) { keep("<code>" + escape(it.groupValues[2].trim()) + "</code>") }
        s = BACKSLASH.replace(s) { keep(escape(it.groupValues[1])) }
        s = escape(s)
        s = IMAGE.replace(s) {
            val title = it.groupValues[3].takeIf { t -> t.isNotEmpty() }?.let { t -> " title=\"$t\"" } ?: ""
            keep("<img src=\"${safeUrl(it.groupValues[2])}\" alt=\"${it.groupValues[1]}\"$title>")
        }
        s = LINK.replace(s) {
            val title = it.groupValues[3].takeIf { t -> t.isNotEmpty() }?.let { t -> " title=\"$t\"" } ?: ""
            "<a href=\"" + keep(safeUrl(it.groupValues[2])) + "\"$title>${it.groupValues[1]}</a>"
        }
        s = AUTOLINK.replace(s) { keep("<a href=\"${safeUrl(it.groupValues[1])}\">${it.groupValues[1]}</a>") }
        s = STRONG.replace(s) { "<strong>" + (it.groupValues[1].ifEmpty { it.groupValues[2] }) + "</strong>" }
        s = EM.replace(s) { "<em>" + (it.groupValues[1].ifEmpty { it.groupValues[2] }) + "</em>" }
        s = STRIKE.replace(s) { "<del>" + it.groupValues[1] + "</del>" }
        s = HARD_BREAK.replace(s, "<br>\n")
        // Restore stashed fragments (may be nested, so loop until stable).
        var prev: String
        do {
            prev = s
            s = Regex("\u0000(\\d+)\u0000").replace(s) { stash[it.groupValues[1].toInt()] }
        } while (s != prev)
        return s
    }

    /** Blocks script-capable URL schemes. [url] is already HTML-escaped. */
    fun safeUrl(url: String): String {
        val plain = url.replace("&amp;", "&").trim()
        val scheme = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):").find(plain)?.groupValues?.get(1)?.lowercase()
        return if (scheme == null || scheme in setOf("http", "https", "mailto", "ftp")) url else "#"
    }

    fun escape(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) when (c) {
            '&' -> sb.append("&amp;")
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '"' -> sb.append("&quot;")
            else -> sb.append(c)
        }
        return sb.toString()
    }

    private fun slug(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{N} -]"), "").trim().replace(Regex("\\s+"), "-")
}
