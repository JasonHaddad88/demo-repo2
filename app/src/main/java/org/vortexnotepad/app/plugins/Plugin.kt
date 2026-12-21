package org.vortexnotepad.app.plugins

import android.content.Context
import org.vortexnotepad.app.editor.EditorScheme
import org.vortexnotepad.app.editor.Language
import org.vortexnotepad.app.editor.SchemeSpec

enum class PluginKind(val label: String) {
    BUILT_IN("Built-in"),
    NPP_UDL("Notepad++ User Defined Language"),
    NPP_THEME("Notepad++ theme"),
    VORTEX_JSON("Vortex plugin (.json)"),
    MARKDOWN_SNIPPETS("Snippet pack (.md)"),
}

data class Snippet(val title: String, val text: String)

class PluginCommand(val title: String, val run: (PluginHost) -> Unit)

/**
 * A plugin contributes any mix of commands, languages, editor color schemes, snippets and
 * extra key-bar keys. Installed plugins are declarative (XML / JSON / Markdown): they can't
 * run arbitrary code.
 */
data class Plugin(
    val id: String,
    val name: String,
    val kind: PluginKind,
    val version: String = "",
    val author: String = "",
    val description: String = "",
    val commands: List<PluginCommand> = emptyList(),
    val languages: List<Language> = emptyList(),
    val schemes: List<SchemeSpec> = emptyList(),
    val snippets: List<Snippet> = emptyList(),
    val keys: List<String> = emptyList(),
    /** File name inside the private plugins folder; null for built-ins. */
    val fileName: String? = null,
) {
    val isBuiltIn get() = kind == PluginKind.BUILT_IN

    fun summary(): String = buildList {
        if (commands.isNotEmpty()) add(plural(commands.size, "command"))
        if (languages.isNotEmpty()) add(languages.joinToString(", ") { it.displayName } + " highlighting")
        if (schemes.isNotEmpty()) add(plural(schemes.size, "color scheme"))
        if (snippets.isNotEmpty()) add(plural(snippets.size, "snippet"))
        if (keys.isNotEmpty()) add(plural(keys.size, "key"))
    }.joinToString(" · ")

    private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"
}

class PluginException(message: String) : Exception(message)

/** Another open tab, as seen by plugins (e.g. Compare). */
data class OpenDocument(val name: String, val text: String)

/** What a plugin command can see and do in the editor. */
interface PluginHost {
    val context: Context
    val languageId: String
    val fileName: String
    val scheme: EditorScheme

    fun text(): String
    fun selectionStart(): Int
    fun selectionEnd(): Int
    fun selectedText(): String = text().substring(minOf(selectionStart(), selectionEnd()), maxOf(selectionStart(), selectionEnd()))

    /** Replaces the whole document as a single undo step. */
    fun replaceText(newText: String)
    fun replaceRange(start: Int, end: Int, newText: String)
    fun insertAtCaret(text: String)
    fun goTo(line: Int, column: Int = 1)
    fun openNewDocument(text: String, name: String, languageId: String?)
    fun showHtml(title: String, html: String)
    /** Shows [message]; [copyable] adds a Copy button. */
    fun showMessage(title: String, message: String, copyable: Boolean = false)
    fun prompt(title: String, hint: String, onResult: (String) -> Unit)
    fun toast(message: String)

    /** The other open tabs (not the current one). */
    fun otherDocuments(): List<OpenDocument>
    /** Shows a list; [onChoice] receives the chosen index. */
    fun choose(title: String, items: List<String>, onChoice: (Int) -> Unit)
    fun clipboardText(): String?
    fun copyToClipboard(label: String, text: String, html: String? = null)
    /** Reads the current document's file as last saved; null for unsaved documents or on error. */
    fun loadSavedText(onResult: (String?) -> Unit)
    /** The current document encoded as it would be saved (its encoding and line endings). */
    fun encodedBytes(): ByteArray
    val encodingLabel: String
    /** Prints [html] with the Android print service, which can also save it as a PDF. */
    fun print(title: String, html: String)
}

/**
 * Applies [transform] to whole lines: the lines touched by the selection or, with no selection,
 * the paragraph (run of non-blank lines) around the caret.
 */
fun PluginHost.transformLines(transform: (String) -> String) {
    val text = text()
    val a = minOf(selectionStart(), selectionEnd())
    val b = maxOf(selectionStart(), selectionEnd())
    val (s, e) = if (a != b) {
        org.vortexnotepad.app.editor.EditOps.lineRange(text, a, b)
    } else {
        var (ls, le) = org.vortexnotepad.app.editor.EditOps.lineRange(text, a, a)
        fun blank(from: Int, to: Int) = text.substring(from, to).isBlank()
        while (ls > 0) {
            var ps = ls - 1
            while (ps > 0 && text[ps - 1] != '\n') ps--
            if (blank(ps, ls - 1)) break
            ls = ps
        }
        while (le < text.length) {
            var ne = le + 1
            while (ne < text.length && text[ne] != '\n') ne++
            if (blank(le + 1, ne)) break
            le = ne
        }
        ls to le
    }
    val src = text.substring(s, e)
    val out = transform(src)
    if (out != src) replaceRange(s, e, out)
}

/** Applies [transform] to the selection if there is one, otherwise to the whole document. */
fun PluginHost.transformSelectionOrAll(transform: (String) -> String) {
    val a = minOf(selectionStart(), selectionEnd())
    val b = maxOf(selectionStart(), selectionEnd())
    if (a != b) {
        val out = transform(text().substring(a, b))
        replaceRange(a, b, out)
    } else {
        val src = text()
        val out = transform(src)
        if (out != src) replaceText(out)
    }
}
