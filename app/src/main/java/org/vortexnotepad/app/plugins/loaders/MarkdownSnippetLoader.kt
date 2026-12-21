package org.vortexnotepad.app.plugins.loaders

import org.vortexnotepad.app.plugins.Plugin
import org.vortexnotepad.app.plugins.PluginException
import org.vortexnotepad.app.plugins.PluginKind
import org.vortexnotepad.app.plugins.Snippet

/**
 * Loads a snippet pack written in Markdown: optional `---` front matter (name, author,
 * version, description, keys), then each `##` heading followed by a fenced code block
 * becomes an insertable snippet.
 */
object MarkdownSnippetLoader {

    private val FENCE = Regex("^ {0,3}(`{3,}|~{3,}).*$")
    private val HEADING = Regex("^ {0,3}(#{1,6})\\s+(.+?)\\s*#*\\s*$")

    fun load(text: String, fileName: String): Plugin {
        val lines = text.replace("\r\n", "\n").removePrefix("\uFEFF").split('\n')
        val meta = LinkedHashMap<String, String>()
        var i = 0
        if (lines.firstOrNull()?.trim() == "---") {
            i = 1
            while (i < lines.size && lines[i].trim() != "---") {
                val l = lines[i]
                val colon = l.indexOf(':')
                if (colon > 0) meta[l.substring(0, colon).trim().lowercase()] = l.substring(colon + 1).trim().trim('"', '\'')
                i++
            }
            i++
        }
        var title: String? = null
        var docTitle: String? = null
        val snippets = ArrayList<Snippet>()
        val perTitle = HashMap<String, Int>()
        while (i < lines.size) {
            val l = lines[i]
            HEADING.matchEntire(l)?.let { m ->
                if (m.groupValues[1].length == 1 && docTitle == null) docTitle = m.groupValues[2] else title = m.groupValues[2]
            }
            val fence = FENCE.matchEntire(l)
            if (fence != null) {
                val marker = fence.groupValues[1]
                val body = StringBuilder()
                var j = i + 1
                while (j < lines.size) {
                    val t = lines[j].trim()
                    if (t.length >= marker.length && t.all { it == marker[0] }) break
                    body.append(lines[j]).append('\n'); j++
                }
                val t = title
                if (t != null) {
                    val n = (perTitle[t] ?: 0) + 1
                    perTitle[t] = n
                    snippets += Snippet(if (n == 1) t else "$t ($n)", body.toString().removeSuffix("\n"))
                }
                i = j + 1
                continue
            }
            i++
        }
        if (snippets.isEmpty()) {
            throw PluginException("No snippets found. A Markdown snippet pack needs \"## Title\" headings, each followed by a fenced ``` code block.")
        }
        val name = meta["name"] ?: docTitle ?: fileName.substringBeforeLast('.')
        return Plugin(
            id = meta["id"] ?: ("md." + slug(name)),
            name = name,
            kind = PluginKind.MARKDOWN_SNIPPETS,
            version = meta["version"].orEmpty(),
            author = meta["author"].orEmpty(),
            description = meta["description"].orEmpty(),
            snippets = snippets,
            keys = meta["keys"]?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }.orEmpty(),
        )
    }
}
