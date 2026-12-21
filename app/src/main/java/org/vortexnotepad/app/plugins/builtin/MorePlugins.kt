package org.vortexnotepad.app.plugins.builtin

import org.vortexnotepad.app.editor.Languages
import org.vortexnotepad.app.plugins.Plugin
import org.vortexnotepad.app.plugins.PluginCommand
import org.vortexnotepad.app.plugins.PluginHost
import org.vortexnotepad.app.plugins.PluginKind
import org.vortexnotepad.app.plugins.tools.AlignTools
import org.vortexnotepad.app.plugins.tools.CaseTools
import org.vortexnotepad.app.plugins.tools.ConvertTools
import org.vortexnotepad.app.plugins.tools.CsvTools
import org.vortexnotepad.app.plugins.tools.DiffTools
import org.vortexnotepad.app.plugins.tools.MarkdownRenderer
import org.vortexnotepad.app.plugins.tools.SyntaxHtml
import org.vortexnotepad.app.plugins.transformLines
import org.vortexnotepad.app.plugins.transformSelectionOrAll

/**
 * More first-party plugins, modeled on popular Notepad++ plugins: Compare, CSV Lint,
 * NppConverter / MIME Tools, Code alignment, HEX-Editor and NppExport. Written from scratch.
 */
internal object MorePlugins {

    private const val AUTHOR = "Vortex Notepad"

    fun all(): List<Plugin> = listOf(
        compare(), csvTools(), changeCase(), converter(), generators(), codeAlignment(), hexViewer(), export(),
    )

    private fun page(h: PluginHost, title: String, body: String, css: String = "") =
        MarkdownRenderer.page(title, body, BuiltInPlugins.pageColors(h), css)

    /** The selection, or the whole document when nothing is selected. */
    private fun PluginHost.input() = selectedText().ifEmpty { text() }

    /** The selection if there is one, otherwise asks for a value. */
    private fun PluginHost.selectionOrPrompt(title: String, hint: String, then: (String) -> Unit) {
        val sel = selectedText().trim()
        if (sel.isNotEmpty()) then(sel) else prompt(title, hint, then)
    }

    // ---- Compare ------------------------------------------------------------------------------
    fun compare() = Plugin(
        id = "builtin.compare",
        name = "Compare",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Compares the current document with another tab, the clipboard or its last saved version, " +
            "side by side with changed lines and characters highlighted, or as a unified diff.",
        commands = listOf(
            PluginCommand("Compare with open tab…") { h -> pickTab(h) { other -> showDiff(h, other.name, other.text) } },
            PluginCommand("Compare with clipboard") { h ->
                val clip = h.clipboardText()
                if (clip.isNullOrEmpty()) h.toast("The clipboard has no text") else showDiff(h, "Clipboard", clip)
            },
            PluginCommand("Compare with last save") { h ->
                h.loadSavedText { saved ->
                    if (saved == null) h.toast("This document hasn't been saved to a file yet")
                    else showDiff(h, h.fileName + " (saved)", saved, savedOnLeft = true)
                }
            },
            PluginCommand("Unified diff with open tab…") { h ->
                pickTab(h) { other ->
                    val r = DiffTools.diff(h.text(), other.text)
                    if (r.identical) h.toast("The documents are identical")
                    else h.openNewDocument(DiffTools.unified(r, h.fileName, other.name), h.fileName.substringBeforeLast('.') + ".diff", Languages.DIFF.id)
                }
            },
        ),
    )

    private fun pickTab(h: PluginHost, then: (org.vortexnotepad.app.plugins.OpenDocument) -> Unit) {
        val others = h.otherDocuments()
        when (others.size) {
            0 -> h.toast("Open another tab to compare with")
            1 -> then(others[0])
            else -> h.choose("Compare with", others.map { it.name }) { then(others[it]) }
        }
    }

    private fun showDiff(h: PluginHost, otherName: String, otherText: String, savedOnLeft: Boolean = false) {
        val (ln, lt, rn, rt) = if (savedOnLeft) listOf(otherName, otherText, h.fileName, h.text())
        else listOf(h.fileName, h.text(), otherName, otherText)
        val r = DiffTools.diff(lt, rt)
        h.showHtml("Compare", page(h, "Compare", DiffTools.sideBySideHtml(r, ln, rn), DiffTools.CSS))
    }

    // ---- CSV ----------------------------------------------------------------------------------
    fun csvTools() = Plugin(
        id = "builtin.csv",
        name = "CSV Tools",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Views CSV/TSV files as a table, lines up their columns and converts between CSV and JSON. " +
            "The delimiter (comma, semicolon, tab or pipe) is detected automatically.",
        commands = listOf(
            PluginCommand("Table view") { h -> h.showHtml(h.fileName, page(h, h.fileName, CsvTools.tableHtml(h.text()), CsvTools.CSS)) },
            PluginCommand("Align columns") { h -> h.transformSelectionOrAll { CsvTools.align(it) } },
            PluginCommand("Trim columns") { h -> h.transformSelectionOrAll { CsvTools.trim(it) } },
            PluginCommand("Convert CSV → JSON") { h ->
                h.openNewDocument(CsvTools.toJson(h.input()), h.fileName.substringBeforeLast('.') + ".json", Languages.JSON.id)
            },
            PluginCommand("Convert JSON → CSV") { h ->
                h.openNewDocument(CsvTools.fromJson(h.input()), h.fileName.substringBeforeLast('.') + ".csv", Languages.CSV.id)
            },
        ),
    )

    // ---- Case ---------------------------------------------------------------------------------
    fun changeCase() = Plugin(
        id = "builtin.case",
        name = "Change Case",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Title Case, Sentence case, iNVERT cASE and identifier styles: camelCase, PascalCase, " +
            "snake_case, CONSTANT_CASE, kebab-case and dot.case.",
        commands = listOf(
            PluginCommand("UPPERCASE") { h -> h.transformSelectionOrAll { it.uppercase() } },
            PluginCommand("lowercase") { h -> h.transformSelectionOrAll { it.lowercase() } },
            PluginCommand("Title Case") { h -> h.transformSelectionOrAll(CaseTools::titleCase) },
            PluginCommand("Sentence case") { h -> h.transformSelectionOrAll(CaseTools::sentenceCase) },
            PluginCommand("iNVERT cASE") { h -> h.transformSelectionOrAll(CaseTools::invertCase) },
            PluginCommand("camelCase") { h -> h.transformSelectionOrAll(CaseTools::camelCase) },
            PluginCommand("PascalCase") { h -> h.transformSelectionOrAll(CaseTools::pascalCase) },
            PluginCommand("snake_case") { h -> h.transformSelectionOrAll(CaseTools::snakeCase) },
            PluginCommand("CONSTANT_CASE") { h -> h.transformSelectionOrAll(CaseTools::constantCase) },
            PluginCommand("kebab-case") { h -> h.transformSelectionOrAll(CaseTools::kebabCase) },
            PluginCommand("dot.case") { h -> h.transformSelectionOrAll(CaseTools::dotCase) },
        ),
    )

    // ---- Converter ----------------------------------------------------------------------------
    fun converter() = Plugin(
        id = "builtin.converter",
        name = "Converter",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "HTML entities, string and Unicode escapes, hex, JSON Web Tokens, number bases and Unix timestamps. " +
            "Works on the selection, or the whole document when nothing is selected.",
        commands = listOf(
            PluginCommand("HTML encode") { h -> h.transformSelectionOrAll { ConvertTools.htmlEncode(it) } },
            PluginCommand("HTML encode (incl. non-ASCII)") { h -> h.transformSelectionOrAll { ConvertTools.htmlEncode(it, nonAscii = true) } },
            PluginCommand("HTML decode") { h -> h.transformSelectionOrAll(ConvertTools::htmlDecode) },
            PluginCommand("Escape string (\\n, \\\", …)") { h -> h.transformSelectionOrAll(ConvertTools::stringEscape) },
            PluginCommand("Unescape string") { h -> h.transformSelectionOrAll(ConvertTools::stringUnescape) },
            PluginCommand("Unicode escape (\\uXXXX)") { h -> h.transformSelectionOrAll(ConvertTools::unicodeEscape) },
            PluginCommand("Unicode unescape") { h -> h.transformSelectionOrAll(ConvertTools::unicodeUnescape) },
            PluginCommand("Text → hex") { h -> h.transformSelectionOrAll { ConvertTools.hexEncode(it) } },
            PluginCommand("Hex → text") { h -> h.transformSelectionOrAll(ConvertTools::hexDecode) },
            PluginCommand("Decode JWT") { h ->
                val jwt = ConvertTools.decodeJwt(h.input())
                h.showMessage(
                    "JSON Web Token",
                    "Header\n${jwt.header}\n\nPayload\n${jwt.payload}\n\n${jwt.notes.joinToString("\n")}",
                    copyable = true,
                )
            },
            PluginCommand("Number bases (dec / hex / oct / bin)") { h ->
                h.selectionOrPrompt("Number", "255, 0xFF, 0b1010, 0o17") { h.showMessage("Number bases", ConvertTools.numberBases(it), copyable = true) }
            },
            PluginCommand("Timestamp ↔ date") { h ->
                h.selectionOrPrompt("Timestamp or date", "1766300000 or 2026-12-21T10:30:00Z") {
                    h.showMessage("Timestamp", ConvertTools.timestamp(it), copyable = true)
                }
            },
        ),
    )

    // ---- Generators ---------------------------------------------------------------------------
    fun generators() = Plugin(
        id = "builtin.generators",
        name = "Generators",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Inserts UUIDs, strong random passwords, placeholder text and timestamps at the caret.",
        commands = listOf(
            PluginCommand("Insert UUID") { h -> h.insertAtCaret(ConvertTools.uuid()) },
            PluginCommand("Insert random password") { h -> h.insertAtCaret(ConvertTools.password()) },
            PluginCommand("Insert Lorem ipsum") { h -> h.insertAtCaret(ConvertTools.lorem(3) + "\n") },
            PluginCommand("Insert Unix timestamp") { h -> h.insertAtCaret((System.currentTimeMillis() / 1000).toString()) },
            PluginCommand("Insert ISO 8601 date-time (UTC)") { h ->
                h.insertAtCaret(ConvertTools.isoUtc(System.currentTimeMillis() / 1000 * 1000))
            },
        ),
    )

    // ---- Code alignment -----------------------------------------------------------------------
    fun codeAlignment() = Plugin(
        id = "builtin.align",
        name = "Code Alignment",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Lines up assignments, colons or comma-separated columns on the selected lines, " +
            "or on the paragraph around the caret.",
        commands = listOf(
            PluginCommand("Align on =") { h -> h.transformLines { AlignTools.align(it, "=") } },
            PluginCommand("Align on :") { h -> h.transformLines { AlignTools.align(it, ":") } },
            PluginCommand("Align on ,") { h -> h.transformLines { AlignTools.align(it, ",") } },
            PluginCommand("Align on…") { h ->
                h.prompt("Align on", "=>, //, #, …") { token ->
                    if (token.isNotEmpty()) h.transformLines { AlignTools.align(it, token) }
                }
            },
        ),
    )

    // ---- Hex ----------------------------------------------------------------------------------
    private const val HEX_LIMIT = 256 * 1024

    fun hexViewer() = Plugin(
        id = "builtin.hex",
        name = "Hex Viewer",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Shows the bytes of the document as they would be saved (with its encoding and line endings) in a classic hex dump.",
        commands = listOf(
            PluginCommand("Hex view") { h ->
                val bytes = h.encodedBytes()
                val dump = ConvertTools.hexDump(bytes, HEX_LIMIT)
                val note = "${bytes.size} bytes · ${MarkdownRenderer.escape(h.encodingLabel)}" +
                    if (bytes.size > HEX_LIMIT) " · first ${HEX_LIMIT / 1024} KiB shown" else ""
                h.showHtml(
                    "Hex: " + h.fileName,
                    page(h, h.fileName, "<p class=\"sum\">$note</p><pre class=\"hex\">${MarkdownRenderer.escape(dump)}</pre>", ".hex{font-size:12px;white-space:pre} .sum{font-size:14px}"),
                )
            },
        ),
    )

    // ---- Export -------------------------------------------------------------------------------
    fun export() = Plugin(
        id = "builtin.export",
        name = "Export",
        kind = PluginKind.BUILT_IN,
        version = "1.0",
        author = AUTHOR,
        description = "Exports the document with its syntax colors and line numbers as HTML, copies it as rich text, " +
            "or prints it (Android's print dialog can also save a PDF).",
        commands = listOf(
            PluginCommand("Export as colored HTML") { h ->
                h.openNewDocument(colored(h), h.fileName.substringBeforeLast('.') + ".html", Languages.HTML.id)
            },
            PluginCommand("Copy as colored HTML") { h ->
                h.copyToClipboard(h.fileName, h.input(), colored(h, h.input()))
                h.toast("Copied with colors")
            },
            PluginCommand("Print / Save as PDF") { h -> h.print(h.fileName, colored(h)) },
        ),
    )

    fun colored(h: PluginHost, text: String = h.text()): String =
        SyntaxHtml.page(text, Languages.byId(h.languageId), h.scheme, h.fileName)
}
