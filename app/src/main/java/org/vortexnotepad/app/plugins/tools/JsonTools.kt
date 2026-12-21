package org.vortexnotepad.app.plugins.tools

/** A parsed JSON value. Object member order is preserved. */
sealed class JsonNode {
    data class Obj(val members: List<Pair<String, JsonNode>>) : JsonNode() {
        operator fun get(key: String): JsonNode? = members.firstOrNull { it.first == key }?.second
    }
    data class Arr(val items: List<JsonNode>) : JsonNode()
    data class Str(val value: String) : JsonNode()
    data class Num(val raw: String) : JsonNode()
    data class Bool(val value: Boolean) : JsonNode()
    data object Null : JsonNode()
}

class JsonSyntaxException(message: String, val offset: Int, val line: Int, val column: Int) :
    Exception("$message (line $line, column $column)")

/** Strict RFC 8259 parser that reports the line and column of the first error. */
class JsonParser private constructor(private val s: String) {
    private var i = 0

    companion object {
        private const val MAX_DEPTH = 512
        fun parse(text: String): JsonNode = JsonParser(text).parseDocument()
    }

    private fun parseDocument(): JsonNode {
        if (s.startsWith('\uFEFF')) i = 1
        ws()
        if (i >= s.length) fail("Empty document")
        val v = value(0)
        ws()
        if (i < s.length) fail("Unexpected '${s[i]}' after the JSON value")
        return v
    }

    private fun fail(msg: String): Nothing {
        var line = 1
        var col = 1
        for (k in 0 until minOf(i, s.length)) {
            if (s[k] == '\n') { line++; col = 1 } else col++
        }
        throw JsonSyntaxException(msg, i, line, col)
    }

    private fun ws() {
        while (i < s.length && (s[i] == ' ' || s[i] == '\t' || s[i] == '\n' || s[i] == '\r')) i++
    }

    private fun value(depth: Int): JsonNode {
        if (depth > MAX_DEPTH) fail("Nesting too deep")
        if (i >= s.length) fail("Unexpected end of input")
        return when (val c = s[i]) {
            '{' -> obj(depth)
            '[' -> arr(depth)
            '"' -> JsonNode.Str(string())
            't' -> literal("true", JsonNode.Bool(true))
            'f' -> literal("false", JsonNode.Bool(false))
            'n' -> literal("null", JsonNode.Null)
            else -> if (c == '-' || c in '0'..'9') number() else fail("Unexpected '$c'")
        }
    }

    private fun literal(word: String, node: JsonNode): JsonNode {
        if (!s.startsWith(word, i)) fail("Invalid literal")
        i += word.length
        return node
    }

    private fun obj(depth: Int): JsonNode {
        i++ // {
        val members = ArrayList<Pair<String, JsonNode>>()
        ws()
        if (i < s.length && s[i] == '}') { i++; return JsonNode.Obj(members) }
        while (true) {
            ws()
            if (i >= s.length || s[i] != '"') fail("Expected a property name in double quotes")
            val key = string()
            ws()
            if (i >= s.length || s[i] != ':') fail("Expected ':' after property name")
            i++
            ws()
            members += key to value(depth + 1)
            ws()
            if (i >= s.length) fail("Unterminated object")
            when (s[i]) {
                ',' -> {
                    i++; ws()
                    if (i < s.length && s[i] == '}') fail("Trailing comma")
                }
                '}' -> { i++; return JsonNode.Obj(members) }
                else -> fail("Expected ',' or '}'")
            }
        }
    }

    private fun arr(depth: Int): JsonNode {
        i++ // [
        val items = ArrayList<JsonNode>()
        ws()
        if (i < s.length && s[i] == ']') { i++; return JsonNode.Arr(items) }
        while (true) {
            ws()
            items += value(depth + 1)
            ws()
            if (i >= s.length) fail("Unterminated array")
            when (s[i]) {
                ',' -> {
                    i++; ws()
                    if (i < s.length && s[i] == ']') fail("Trailing comma")
                }
                ']' -> { i++; return JsonNode.Arr(items) }
                else -> fail("Expected ',' or ']'")
            }
        }
    }

    private fun string(): String {
        i++ // opening quote
        val sb = StringBuilder()
        while (true) {
            if (i >= s.length) fail("Unterminated string")
            val c = s[i]
            when {
                c == '"' -> { i++; return sb.toString() }
                c == '\\' -> {
                    if (i + 1 >= s.length) fail("Unterminated escape")
                    when (val e = s[i + 1]) {
                        '"', '\\', '/' -> sb.append(e)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            val hex = s.substring(i + 2, minOf(i + 6, s.length))
                            if (hex.length != 4 || hex.any { it !in "0123456789abcdefABCDEF" }) { i++; fail("Invalid \\u escape") }
                            sb.append(hex.toInt(16).toChar())
                            i += 4
                        }
                        else -> { i++; fail("Invalid escape '\\$e'") }
                    }
                    i += 2
                }
                c < ' ' -> fail("Control character in string")
                else -> { sb.append(c); i++ }
            }
        }
    }

    private fun number(): JsonNode {
        val start = i
        if (s[i] == '-') i++
        if (i >= s.length) fail("Invalid number")
        if (s[i] == '0') i++
        else if (s[i] in '1'..'9') while (i < s.length && s[i].isAsciiDigit()) i++
        else fail("Invalid number")
        if (i < s.length && s[i] == '.') {
            i++
            if (i >= s.length || !s[i].isAsciiDigit()) fail("Expected digit after '.'")
            while (i < s.length && s[i].isAsciiDigit()) i++
        }
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            if (i >= s.length || !s[i].isAsciiDigit()) fail("Expected digit in exponent")
            while (i < s.length && s[i].isAsciiDigit()) i++
        }
        return JsonNode.Num(s.substring(start, i))
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'
}

/** JSON utilities used by the JSON Tools plugin. Formatting works token-wise and keeps content. */
object JsonTools {

    fun format(src: String, indent: String = "    "): String {
        val sb = StringBuilder(src.length + src.length / 4)
        var depth = 0
        var i = 0
        val n = src.length
        fun newline() { sb.append('\n'); repeat(depth) { sb.append(indent) } }
        while (i < n) {
            val c = src[i]
            when {
                c == '"' -> {
                    val end = stringEnd(src, i)
                    sb.append(src, i, end)
                    i = end
                    continue
                }
                c == '/' && i + 1 < n && src[i + 1] == '/' -> { // JSONC line comment
                    val end = src.indexOf('\n', i).let { if (it < 0) n else it }
                    sb.append(src, i, end).also { newline() }
                    i = end + 1
                    continue
                }
                c == '/' && i + 1 < n && src[i + 1] == '*' -> {
                    val end = src.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                    sb.append(src, i, end)
                    i = end
                    continue
                }
                c == '{' || c == '[' -> {
                    val close = if (c == '{') '}' else ']'
                    var j = i + 1
                    while (j < n && src[j].isWhitespace()) j++
                    if (j < n && src[j] == close) {
                        sb.append(c).append(close); i = j + 1; continue
                    }
                    sb.append(c); depth++; newline()
                }
                c == '}' || c == ']' -> { depth = (depth - 1).coerceAtLeast(0); trimTrailingSpace(sb); newline(); sb.append(c) }
                c == ',' -> { sb.append(','); newline() }
                c == ':' -> sb.append(": ")
                c.isWhitespace() -> Unit
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    fun minify(src: String): String {
        val sb = StringBuilder(src.length)
        var i = 0
        while (i < src.length) {
            val c = src[i]
            if (c == '"') {
                val end = stringEnd(src, i)
                sb.append(src, i, end)
                i = end
                continue
            }
            if (!c.isWhitespace()) sb.append(c)
            i++
        }
        return sb.toString()
    }

    /** Returns null when valid, otherwise the syntax error. */
    fun validate(src: String): JsonSyntaxException? =
        try { JsonParser.parse(src); null } catch (e: JsonSyntaxException) { e }

    /** Collapsible HTML tree of [node] (no JavaScript needed: uses `<details>`). */
    fun treeHtml(node: JsonNode, maxNodes: Int = 20_000): String {
        val sb = StringBuilder()
        var budget = maxNodes
        fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun label(key: String?) = if (key == null) "" else "<span class=\"k\">${esc(key)}</span>: "
        fun walk(key: String?, n: JsonNode) {
            if (--budget < 0) { if (budget == -1) sb.append("<div class=\"more\">…</div>"); return }
            when (n) {
                is JsonNode.Obj -> {
                    sb.append("<details open><summary>").append(label(key)).append("<span class=\"b\">{ }</span> <span class=\"c\">")
                        .append(n.members.size).append(if (n.members.size == 1) " key" else " keys").append("</span></summary><div class=\"ch\">")
                    n.members.forEach { (k, v) -> walk(k, v) }
                    sb.append("</div></details>")
                }
                is JsonNode.Arr -> {
                    sb.append("<details open><summary>").append(label(key)).append("<span class=\"b\">[ ]</span> <span class=\"c\">")
                        .append(n.items.size).append(if (n.items.size == 1) " item" else " items").append("</span></summary><div class=\"ch\">")
                    n.items.forEachIndexed { idx, v -> walk(idx.toString(), v) }
                    sb.append("</div></details>")
                }
                is JsonNode.Str -> sb.append("<div>").append(label(key)).append("<span class=\"s\">\"").append(esc(n.value)).append("\"</span></div>")
                is JsonNode.Num -> sb.append("<div>").append(label(key)).append("<span class=\"n\">").append(n.raw).append("</span></div>")
                is JsonNode.Bool -> sb.append("<div>").append(label(key)).append("<span class=\"w\">").append(n.value).append("</span></div>")
                JsonNode.Null -> sb.append("<div>").append(label(key)).append("<span class=\"w\">null</span></div>")
            }
        }
        walk(null, node)
        return sb.toString()
    }

    private fun trimTrailingSpace(sb: StringBuilder) {
        while (sb.isNotEmpty() && (sb.last() == ' ' || sb.last() == '\t')) sb.setLength(sb.length - 1)
        // remove an empty line left behind by a trailing comma before a closing bracket
        while (sb.isNotEmpty() && sb.last() == '\n') sb.setLength(sb.length - 1)
    }

    /** Index just past the string literal that starts at [start] (a double quote). */
    private fun stringEnd(src: String, start: Int): Int {
        var i = start + 1
        while (i < src.length) {
            when (src[i]) {
                '\\' -> i += 2
                '"' -> return i + 1
                '\n' -> return i // unterminated; stop at end of line
                else -> i++
            }
        }
        return src.length
    }
}
