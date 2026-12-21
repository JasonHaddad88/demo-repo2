package org.vortexnotepad.app.plugins.loaders

import org.vortexnotepad.app.editor.Language
import org.vortexnotepad.app.editor.SchemeSpec
import org.vortexnotepad.app.editor.Token
import org.vortexnotepad.app.editor.parseHexColor
import org.vortexnotepad.app.plugins.PluginException
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.util.regex.Pattern

internal fun Element.children(tag: String): List<Element> {
    val out = ArrayList<Element>()
    val nl = getElementsByTagName(tag)
    for (i in 0 until nl.length) out += nl.item(i) as Element
    return out
}

internal fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "plugin" }

/**
 * Imports Notepad++ "User Defined Language" files (userDefineLang.xml or a single exported
 * UDL, formats 1.0 and 2.1) into highlighting rules.
 */
object NppUdlLoader {

    fun isUdl(doc: Document) =
        doc.documentElement.nodeName == "NotepadPlus" && doc.documentElement.children("UserLang").isNotEmpty()

    fun load(doc: Document): List<Language> = doc.documentElement.children("UserLang").map(::language)

    private val NUMBER = "(?<![\\w.])(?:0[xX][0-9a-fA-F]+|\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)(?![\\w])"

    private fun language(el: Element): Language {
        val name = el.getAttribute("name").ifBlank { throw PluginException("UserLang without a name") }
        val exts = el.getAttribute("ext").split(Regex("\\s+")).map { it.trim().trimStart('.').lowercase() }.filter { it.isNotEmpty() }
        val caseIgnored = el.children("Global").firstOrNull()?.getAttribute("caseIgnored") == "yes" ||
            el.children("Settings").firstOrNull()?.getAttribute("caseIgnored") == "yes"
        val kw = el.children("Keywords").associate { it.getAttribute("name") to it.textContent.orEmpty() }

        val rules = ArrayList<Pair<Token, String>>()
        // Comments
        val comments = kw["Comments"]?.let(::coded)
        val lineOpen = ArrayList<String>()
        val blockPairs = ArrayList<Pair<String, String>>()
        if (comments != null) {
            lineOpen += comments["00"].orEmpty()
            val opens = comments["03"].orEmpty()
            val closes = comments["04"].orEmpty()
            opens.forEachIndexed { i, o -> blockPairs += o to (closes.getOrNull(i) ?: closes.firstOrNull() ?: "") }
        } else kw["Comment"]?.let { v1 -> // UDL 1.0: "1//" line comment, "0/* 0*/" block pair
            val toks = words(v1)
            lineOpen += toks.filter { it.startsWith("1") }.map { it.drop(1) }.filter { it.isNotEmpty() }
            val blocks = toks.filter { it.startsWith("0") }.map { it.drop(1) }
            blocks.chunked(2).forEach { if (it.size == 2 && it[0].isNotEmpty()) blockPairs += it[0] to it[1] }
        }
        blockPairs.filter { it.first.isNotEmpty() }.forEach { (o, c) ->
            rules += Token.COMMENT to (q(o) + "[\\s\\S]*?" + if (c.isEmpty()) "$" else "(?:${q(c)}|\\z)")
        }
        lineOpen.filter { it.isNotEmpty() }.forEach { rules += Token.COMMENT to (q(it) + "[^\\n]*") }

        // Delimiters (strings): 8 groups of open / escape / close.
        kw["Delimiters"]?.let(::coded)?.let { d ->
            for (g in 0 until 8) {
                val opens = d["%02d".format(g * 3)].orEmpty()
                val esc = d["%02d".format(g * 3 + 1)].orEmpty().firstOrNull().orEmpty()
                val closes = d["%02d".format(g * 3 + 2)].orEmpty()
                opens.forEachIndexed { i, o ->
                    if (o.isEmpty()) return@forEachIndexed
                    val c = closes.getOrNull(i) ?: closes.firstOrNull() ?: ""
                    val body = if (esc.isNotEmpty()) "(?:${q(esc)}[\\s\\S]|[\\s\\S])*?" else "[\\s\\S]*?"
                    val end = if (c.isEmpty()) "(?=\\n|\\z)" else "(?:${q(c)}|\\z)"
                    rules += Token.STRING to (q(o) + body + end)
                }
            }
        }

        // Keyword groups 1..8 (UDL 2.x) or Words1..4 (UDL 1.0).
        val groupTokens = listOf(Token.KEYWORD, Token.TYPE, Token.FUNCTION, Token.ATTR, Token.TAG, Token.HEADING, Token.NUMBER, Token.TYPE)
        for (k in 1..8) {
            val list = words(kw["Keywords$k"] ?: kw["Words$k"] ?: "")
            if (list.isEmpty()) continue
            val alt = list.distinct().sortedByDescending { it.length }.joinToString("|") { q(it) }
            val body = "(?<![\\w])(?:$alt)(?![\\w])"
            rules += groupTokens[k - 1] to (if (caseIgnored) "(?i:$body)" else body)
        }

        rules += Token.NUMBER to NUMBER

        val ops = words((kw["Operators1"] ?: kw["Operators"] ?: "") + " " + (kw["Operators2"] ?: ""))
        if (ops.isNotEmpty()) rules += Token.OPERATOR to ops.distinct().sortedByDescending { it.length }.joinToString("|") { q(it) }

        return try {
            Language(
                "udl:" + slug(name), name, exts, rules,
                lineComment = lineOpen.firstOrNull { it.isNotEmpty() },
                blockComment = blockPairs.firstOrNull { it.first.isNotEmpty() && it.second.isNotEmpty() },
            )
        } catch (e: Exception) {
            throw PluginException("Couldn't build highlighting for \"$name\": ${e.message}")
        }
    }

    private fun q(s: String): String = Pattern.quote(s)

    /** Splits a keyword list, honouring "quoted multi-word" entries. */
    internal fun words(text: String): List<String> =
        Regex("\"([^\"]*)\"|(\\S+)").findAll(text).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.filter { it.isNotEmpty() }.toList()

    /** Parses UDL 2.x coded lists such as `00// 01 02 03/* 04*/` into code → values. */
    internal fun coded(text: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        for (tok in words(text)) {
            if (tok.length >= 2 && tok[0].isDigit() && tok[1].isDigit()) {
                out.getOrPut(tok.substring(0, 2)) { ArrayList() }.add(tok.substring(2))
            }
        }
        return out
    }
}

/** Imports Notepad++ theme files (e.g. `Obsidian.xml`, `stylers.model.xml`) as editor color schemes. */
object NppThemeLoader {

    fun isTheme(doc: Document): Boolean {
        val root = doc.documentElement
        return root.nodeName == "NotepadPlus" && root.children("UserLang").isEmpty() &&
            (root.children("GlobalStyles").isNotEmpty() || root.children("LexerStyles").isNotEmpty())
    }

    fun load(doc: Document, name: String): SchemeSpec {
        val root = doc.documentElement
        val widgets = root.children("WidgetStyle").associateBy { it.getAttribute("name").trim().lowercase() }
        fun fg(e: Element?) = e?.getAttribute("fgColor")?.let(::parseHexColor)
        fun bg(e: Element?) = e?.getAttribute("bgColor")?.let(::parseHexColor)

        val lexers = root.children("LexerType").associateBy { it.getAttribute("name").lowercase() }
        val preferred = listOf("cpp", "java", "c", "cs", "javascript.js", "javascript", "python", "xml", "html", "markdown")
        fun style(vararg names: String): Element? {
            val wanted = names.map { it.replace(" ", "").uppercase() }
            val ordered = preferred.mapNotNull { lexers[it] } + lexers.values
            for (lexer in ordered) for (ws in lexer.children("WordsStyle")) {
                if (ws.getAttribute("name").replace(" ", "").uppercase() in wanted && ws.getAttribute("fgColor").isNotBlank()) return ws
            }
            return null
        }

        val default = widgets["default style"]
        val tokens = LinkedHashMap<Token, Int>()
        fun put(t: Token, vararg names: String) { fg(style(*names))?.let { tokens[t] = it } }
        put(Token.KEYWORD, "INSTRUCTION WORD", "KEYWORD", "KEYWORDS", "WORD")
        put(Token.TYPE, "TYPE WORD", "CLASS NAME", "CLASSNAME", "TYPE")
        put(Token.STRING, "STRING", "DOUBLESTRING", "STRING DOUBLE")
        put(Token.NUMBER, "NUMBER")
        put(Token.COMMENT, "COMMENT LINE", "COMMENTLINE", "COMMENT")
        put(Token.FUNCTION, "FUNCTION", "DEF NAME", "DEFNAME", "METHOD", "PREPROCESSOR")
        put(Token.TAG, "TAG", "TAGNAME")
        put(Token.ATTR, "ATTRIBUTE", "ATTRIBUTE NAME")
        put(Token.OPERATOR, "OPERATOR")
        put(Token.HEADING, "HEADER1", "HEADER 1", "HEADING")

        val caret = fg(widgets["caret colour"]) ?: fg(widgets["caret color"])
        return SchemeSpec(
            name = name,
            background = bg(default) ?: bg(style("DEFAULT")),
            text = fg(default) ?: fg(style("DEFAULT", "IDENTIFIER")),
            gutterBackground = bg(widgets["line number margin"]),
            gutterText = fg(widgets["line number margin"]),
            gutterTextActive = caret,
            currentLine = bg(widgets["current line background colour"]) ?: bg(widgets["current line background color"]),
            selection = bg(widgets["selected text colour"])?.let { (it and 0x00FFFFFF) or 0x99000000.toInt() },
            cursor = caret,
            tokens = tokens,
        ).also {
            if (it.background == null && tokens.isEmpty()) throw PluginException("No colors found in this Notepad++ theme")
        }
    }
}
