package org.vortexnotepad.app.plugins.tools

/** CSV / TSV parsing, conversion and column alignment (in the spirit of the CSV Lint plugin). */
object CsvTools {

    private val CANDIDATES = charArrayOf(',', ';', '\t', '|')

    /** Picks the delimiter that splits the first lines into the most consistent number of columns. */
    fun detectDelimiter(text: String): Char {
        val sample = text.lineSequence().filter { it.isNotBlank() }.take(20).toList()
        if (sample.isEmpty()) return ','
        return CANDIDATES.maxByOrNull { d ->
            val counts = sample.map { line -> parseLine(line, d).size }
            val first = counts.first()
            if (first <= 1) -1.0 else counts.count { it == first }.toDouble() / counts.size * 100 + first
        } ?: ','
    }

    private fun parseLine(line: String, d: Char) = parse(line, d).firstOrNull() ?: emptyList()

    /** RFC 4180 parsing: quoted fields may contain delimiters, doubled quotes and newlines. */
    fun parse(text: String, delimiter: Char = detectDelimiter(text)): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var i = 0
        var quoted = false
        var fieldStarted = false
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ } else quoted = false
                } else field.append(c)
            } else when {
                c == '"' && field.isBlank() -> { field.setLength(0); quoted = true; fieldStarted = true }
                c == delimiter -> { row += field.toString(); field.setLength(0); fieldStarted = true }
                c == '\r' && i + 1 < text.length && text[i + 1] == '\n' -> Unit
                c == '\n' -> {
                    row += field.toString(); field.setLength(0)
                    if (!(row.size == 1 && row[0].isEmpty() && !fieldStarted)) rows += row
                    row = ArrayList(); fieldStarted = false
                }
                else -> { field.append(c); fieldStarted = true }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty() || fieldStarted) { row += field.toString(); rows += row }
        return rows
    }

    fun quote(value: String, delimiter: Char): String =
        if (value.any { it == delimiter || it == '"' || it == '\n' || it == '\r' } || value != value.trim()) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else value

    fun write(rows: List<List<String>>, delimiter: Char = ','): String =
        rows.joinToString("\n") { r -> r.joinToString(delimiter.toString()) { quote(it, delimiter) } } + "\n"

    /** First row as keys; each further row becomes a JSON object. Numbers and booleans stay unquoted. */
    fun toJson(text: String): String {
        val rows = parse(text)
        if (rows.isEmpty()) return "[]\n"
        val header = rows.first().mapIndexed { i, h -> h.trim().ifEmpty { "column${i + 1}" } }
        val sb = StringBuilder("[\n")
        rows.drop(1).forEachIndexed { ri, r ->
            sb.append("    {")
            header.forEachIndexed { i, h ->
                if (i > 0) sb.append(", ")
                sb.append(jsonString(h)).append(": ").append(jsonValue(r.getOrElse(i) { "" }))
            }
            sb.append('}').append(if (ri < rows.size - 2) ",\n" else "\n")
        }
        return sb.append("]\n").toString()
    }

    private val JSON_NUMBER = Regex("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?")

    private fun jsonValue(v: String): String = when {
        v.isEmpty() -> "null"
        v == "true" || v == "false" -> v
        JSON_NUMBER.matches(v) && v.length < 16 -> v
        else -> jsonString(v)
    }

    fun jsonString(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
        return sb.append('"').toString()
    }

    /** A JSON array of objects (or of arrays) to CSV; columns are the union of keys in first-seen order. */
    fun fromJson(json: String, delimiter: Char = ','): String {
        val root = JsonParser.parse(json)
        val items = (root as? JsonNode.Arr)?.items ?: listOf(root)
        fun cell(n: JsonNode?): String = when (n) {
            null, JsonNode.Null -> ""
            is JsonNode.Str -> n.value
            is JsonNode.Num -> n.raw
            is JsonNode.Bool -> n.value.toString()
            else -> JsonTools.minify(render(n))
        }
        if (items.all { it is JsonNode.Arr }) return write(items.map { (it as JsonNode.Arr).items.map(::cell) }, delimiter)
        val keys = LinkedHashSet<String>()
        items.forEach { (it as? JsonNode.Obj)?.members?.forEach { (k, _) -> keys += k } }
        if (keys.isEmpty()) throw IllegalArgumentException("Expected a JSON array of objects")
        val rows = ArrayList<List<String>>()
        rows += keys.toList()
        items.forEach { item -> rows += keys.map { k -> cell((item as? JsonNode.Obj)?.get(k)) } }
        return write(rows, delimiter)
    }

    private fun render(n: JsonNode): String = when (n) {
        is JsonNode.Obj -> n.members.joinToString(",", "{", "}") { (k, v) -> jsonString(k) + ":" + render(v) }
        is JsonNode.Arr -> n.items.joinToString(",", "[", "]") { render(it) }
        is JsonNode.Str -> jsonString(n.value)
        is JsonNode.Num -> n.raw
        is JsonNode.Bool -> n.value.toString()
        JsonNode.Null -> "null"
    }

    /** Pads every column to the same width so the file reads as a table. */
    fun align(text: String, delimiter: Char = detectDelimiter(text)): String {
        val rows = parse(text, delimiter).map { r -> r.map { quote(it.trim(), delimiter) } }
        if (rows.isEmpty()) return text
        val cols = rows.maxOf { it.size }
        val widths = IntArray(cols) { c -> rows.maxOf { it.getOrNull(c)?.length ?: 0 } }
        val sep = if (delimiter == '\t') "\t" else "$delimiter "
        return rows.joinToString("\n") { r ->
            r.mapIndexed { c, v -> if (c == r.size - 1) v else v.padEnd(widths[c]) }.joinToString(sep)
        } + "\n"
    }

    /** Removes the padding added by [align]. */
    fun trim(text: String, delimiter: Char = detectDelimiter(text)): String =
        write(parse(text, delimiter).map { r -> r.map { it.trim() } }, delimiter)

    fun tableHtml(text: String, maxRows: Int = 5_000): String {
        val rows = parse(text)
        if (rows.isEmpty()) return "<p>No rows.</p>"
        val esc = MarkdownRenderer::escape
        val cols = rows.maxOf { it.size }
        val sb = StringBuilder()
        sb.append("<p class=\"sum\">").append(rows.size - 1).append(" rows × ").append(cols).append(" columns</p>")
        sb.append("<table class=\"csv\"><thead><tr><th>#</th>")
        for (c in 0 until cols) sb.append("<th>").append(esc(rows[0].getOrElse(c) { "" })).append("</th>")
        sb.append("</tr></thead><tbody>")
        rows.drop(1).take(maxRows).forEachIndexed { i, r ->
            sb.append("<tr><td class=\"ln\">").append(i + 1).append("</td>")
            for (c in 0 until cols) {
                val v = r.getOrElse(c) { "" }
                val num = JSON_NUMBER.matches(v.trim())
                sb.append(if (num) "<td class=\"n\">" else "<td>").append(esc(v)).append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</tbody></table>")
        if (rows.size - 1 > maxRows) sb.append("<p>… ${rows.size - 1 - maxRows} more rows not shown.</p>")
        return sb.toString()
    }

    const val CSS = "table.csv{font:13px/1.4 sans-serif;border-collapse:collapse} table.csv th{position:sticky;top:0}" +
        "table.csv td,table.csv th{white-space:nowrap;padding:4px 10px} td.n{text-align:right;font-family:monospace}" +
        "td.ln{opacity:.55;text-align:right} .sum{font-size:14px}"
}
