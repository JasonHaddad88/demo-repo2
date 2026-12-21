package org.vortexnotepad.app.plugins.builtin

import org.vortexnotepad.app.editor.Token
import org.vortexnotepad.app.plugins.Plugin
import org.vortexnotepad.app.plugins.PluginCommand
import org.vortexnotepad.app.plugins.PluginHost
import org.vortexnotepad.app.plugins.PluginKind
import org.vortexnotepad.app.plugins.tools.JsonParser
import org.vortexnotepad.app.plugins.tools.JsonSyntaxException
import org.vortexnotepad.app.plugins.tools.JsonTools
import org.vortexnotepad.app.plugins.tools.MarkdownRenderer
import org.vortexnotepad.app.plugins.tools.TextTools
import org.vortexnotepad.app.plugins.tools.XmlTools
import org.vortexnotepad.app.plugins.transformSelectionOrAll
import org.vortexnotepad.theme.VortexPalette
import java.text.DateFormat
import java.util.Date

/**
 * First-party plugins covering what the most popular Notepad++ plugins do for Markdown, XML
 * and JSON files (MarkdownViewer++, XML Tools, JSON Viewer) plus TextFX/MIME-style text tools.
 * They are written from scratch for Android.
 */
object BuiltInPlugins {

    fun all(): List<Plugin> = listOf(markdownViewer(), xmlTools(), jsonTools(), textTools()) + MorePlugins.all()

    private const val AUTHOR = "Vortex Notepad"

    fun pageColors(host: PluginHost): MarkdownRenderer.PageColors = pageColors(host.scheme)

    fun pageColors(s: org.vortexnotepad.app.editor.EditorScheme): MarkdownRenderer.PageColors {
        fun css(c: Int) = VortexPalette.css(c)
        return MarkdownRenderer.PageColors(
            background = css(s.background),
            text = css(s.text),
            heading = css(s.color(Token.HEADING)),
            link = css(s.color(Token.ATTR)),
            accent = css(s.color(Token.KEYWORD)),
            muted = css(s.color(Token.COMMENT)),
            border = css(s.gutterDivider),
            codeBackground = css(s.gutterBackground),
            string = css(s.color(Token.STRING)),
            number = css(s.color(Token.NUMBER)),
        )
    }

    private fun baseName(host: PluginHost) = host.fileName.substringBeforeLast('.')

    fun markdownViewer() = Plugin(
        id = "builtin.markdown",
        name = "Markdown Viewer",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Renders the current Markdown document as a styled preview, or exports it to HTML.",
        commands = listOf(
            PluginCommand("Preview Markdown") { h ->
                h.showHtml(h.fileName, MarkdownRenderer.page(h.fileName, MarkdownRenderer.render(h.text()), pageColors(h)))
            },
            PluginCommand("Export as HTML") { h ->
                val html = MarkdownRenderer.page(baseName(h), MarkdownRenderer.render(h.text()), pageColors(h))
                h.openNewDocument(html, baseName(h) + ".html", "html")
            },
        ),
    )

    fun xmlTools() = Plugin(
        id = "builtin.xml",
        name = "XML Tools",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Pretty print, linearize, check well-formedness and evaluate XPath expressions.",
        commands = listOf(
            PluginCommand("Pretty print") { h -> h.transformSelectionOrAll { XmlTools.prettyPrint(it) } },
            PluginCommand("Linearize") { h -> h.transformSelectionOrAll { XmlTools.linearize(it) } },
            PluginCommand("Check XML syntax") { h ->
                val p = XmlTools.check(h.text())
                if (p == null) h.toast("No XML syntax error detected")
                else {
                    if (p.line > 0) h.goTo(p.line, p.column.coerceAtLeast(1))
                    h.showMessage("XML error", if (p.line > 0) "Line ${p.line}, column ${p.column}:\n${p.message}" else p.message)
                }
            },
            PluginCommand("Evaluate XPath…") { h ->
                h.prompt("XPath expression", "//element/@attribute") { expr ->
                    val results = XmlTools.xpath(h.text(), expr)
                    h.showMessage(
                        "XPath: $expr",
                        if (results.isEmpty()) "No match" else "${results.size} result(s)\n\n" + results.joinToString("\n"),
                        copyable = true,
                    )
                }
            },
        ),
    )

    fun jsonTools() = Plugin(
        id = "builtin.json",
        name = "JSON Tools",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Format, minify and validate JSON, and browse it as a collapsible tree.",
        commands = listOf(
            PluginCommand("Format JSON") { h -> h.transformSelectionOrAll { JsonTools.format(it) } },
            PluginCommand("Minify JSON") { h -> h.transformSelectionOrAll { JsonTools.minify(it) } },
            PluginCommand("Validate JSON") { h ->
                val e = JsonTools.validate(h.text())
                if (e == null) h.toast("Valid JSON")
                else { h.goTo(e.line, e.column); h.showMessage("Invalid JSON", e.message ?: "") }
            },
            PluginCommand("Tree view") { h ->
                try {
                    val node = JsonParser.parse(h.text())
                    h.showHtml(h.fileName, MarkdownRenderer.page(h.fileName, JsonTools.treeHtml(node), pageColors(h)))
                } catch (e: JsonSyntaxException) {
                    h.goTo(e.line, e.column)
                    h.showMessage("Invalid JSON", e.message ?: "")
                }
            },
        ),
    )

    fun textTools() = Plugin(
        id = "builtin.text",
        name = "Text Tools",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Sort (A→Z, natural, by length), shuffle, dedupe, number and clean up lines, Base64/URL encode and decode, " +
            "hashes, statistics and word frequency. " +
            "Works on the selection, or the whole document when nothing is selected.",
        commands = listOf(
            PluginCommand("Sort lines A → Z") { h -> h.transformSelectionOrAll { TextTools.sortLines(it) } },
            PluginCommand("Sort lines Z → A") { h -> h.transformSelectionOrAll { TextTools.sortLines(it, descending = true) } },
            PluginCommand("Remove duplicate lines") { h -> h.transformSelectionOrAll(TextTools::uniqueLines) },
            PluginCommand("Remove empty lines") { h -> h.transformSelectionOrAll(TextTools::removeEmptyLines) },
            PluginCommand("Sort lines naturally (2 < 10)") { h -> h.transformSelectionOrAll(TextTools::sortLinesNatural) },
            PluginCommand("Sort lines by length") { h -> h.transformSelectionOrAll(TextTools::sortLinesByLength) },
            PluginCommand("Shuffle lines") { h -> h.transformSelectionOrAll { TextTools.shuffleLines(it) } },
            PluginCommand("Reverse line order") { h -> h.transformSelectionOrAll(TextTools::reverseLines) },
            PluginCommand("Collapse blank lines") { h -> h.transformSelectionOrAll(TextTools::collapseBlankLines) },
            PluginCommand("Trim leading and trailing spaces") { h -> h.transformSelectionOrAll(TextTools::trimBothEnds) },
            PluginCommand("Number lines") { h -> h.transformSelectionOrAll(TextTools::numberLines) },
            PluginCommand("Join lines") { h -> h.transformSelectionOrAll(TextTools::joinLines) },
            PluginCommand("Base64 encode") { h -> h.transformSelectionOrAll(TextTools::base64Encode) },
            PluginCommand("Base64 decode") { h -> h.transformSelectionOrAll(TextTools::base64Decode) },
            PluginCommand("URL encode") { h -> h.transformSelectionOrAll(TextTools::urlEncode) },
            PluginCommand("URL decode") { h -> h.transformSelectionOrAll(TextTools::urlDecode) },
            PluginCommand("Hashes (MD5 / SHA-1 / SHA-256)") { h ->
                val src = h.selectedText().ifEmpty { h.text() }
                h.showMessage(
                    "Hashes",
                    listOf("MD5", "SHA-1", "SHA-256").joinToString("\n\n") { "$it\n${TextTools.hash(src, it)}" },
                    copyable = true,
                )
            },
            PluginCommand("Statistics") { h ->
                val st = TextTools.stats(h.selectedText().ifEmpty { h.text() })
                h.showMessage(
                    "Statistics",
                    "Characters: ${st.characters}\nCharacters (no spaces): ${st.charactersNoSpaces}\n" +
                        "Words: ${st.words}\nLines: ${st.lines}\nParagraphs: ${st.paragraphs}",
                )
            },
            PluginCommand("Word frequency") { h ->
                val top = TextTools.wordFrequency(h.selectedText().ifEmpty { h.text() })
                h.showMessage(
                    "Word frequency",
                    if (top.isEmpty()) "No words" else top.joinToString("\n") { (w, n) -> "$n  $w" },
                    copyable = true,
                )
            },
            PluginCommand("Insert date / time") { h ->
                h.insertAtCaret(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date()))
            },
        ),
    )
}
