package org.vortexnotepad.app.plugins.loaders

import org.vortexnotepad.app.io.TextCodec
import org.vortexnotepad.app.plugins.Plugin
import org.vortexnotepad.app.plugins.PluginException
import org.vortexnotepad.app.plugins.PluginKind
import org.vortexnotepad.app.plugins.tools.XmlTools
import org.xml.sax.SAXParseException

/** Detects a plugin file's format and loads it. Throws [PluginException] with a readable reason. */
object PluginLoader {

    const val MAX_BYTES = 2 * 1024 * 1024

    val WINDOWS_PLUGIN_MESSAGE =
        "This is a Windows Notepad++ plugin (a .dll). Those are compiled x86 programs written against " +
            "the Win32 API and Scintilla, so no Android app can load them. Vortex Notepad installs " +
            "Notepad++ User Defined Languages and themes (.xml), Vortex plugins (.json) and snippet packs (.md); " +
            "the built-in Markdown Viewer, XML Tools, JSON Tools and Text Tools cover the most popular Windows plugins."

    fun load(fileName: String, bytes: ByteArray): Plugin {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext in setOf("dll", "exe", "zip") || (bytes.size > 1 && bytes[0] == 'M'.code.toByte() && bytes[1] == 'Z'.code.toByte())) {
            throw PluginException(WINDOWS_PLUGIN_MESSAGE)
        }
        if (bytes.size > MAX_BYTES) throw PluginException("Plugin file is too large")
        val text = TextCodec.decode(bytes).text
        val trimmed = text.trimStart('\uFEFF', ' ', '\t', '\n', '\r')
        return when {
            trimmed.startsWith("<") -> loadXml(text, fileName)
            trimmed.startsWith("{") -> VortexJsonLoader.load(text)
            ext in setOf("md", "markdown") || trimmed.startsWith("---") || trimmed.contains("```") ->
                MarkdownSnippetLoader.load(text, fileName)
            else -> throw PluginException("Unsupported plugin file. Use a Notepad++ UDL or theme (.xml), a Vortex plugin (.json) or a snippet pack (.md).")
        }
    }

    private fun loadXml(text: String, fileName: String): Plugin {
        val doc = try {
            XmlTools.parse(text)
        } catch (e: SAXParseException) {
            throw PluginException("Malformed XML at line ${e.lineNumber}: ${e.message}")
        } catch (e: Exception) {
            throw PluginException("Malformed XML: ${e.message}")
        }
        return when {
            NppUdlLoader.isUdl(doc) -> {
                val langs = NppUdlLoader.load(doc)
                val names = langs.joinToString(", ") { it.displayName }
                Plugin(
                    id = "udl." + slug(names),
                    name = names,
                    kind = PluginKind.NPP_UDL,
                    description = "Syntax highlighting imported from a Notepad++ User Defined Language" +
                        langs.flatMap { it.extensions }.takeIf { it.isNotEmpty() }?.joinToString(", ", " (", ")") { ".$it" }.orEmpty(),
                    languages = langs,
                )
            }
            NppThemeLoader.isTheme(doc) -> {
                val name = fileName.substringBeforeLast('.').ifBlank { "Notepad++ theme" }
                Plugin(
                    id = "nppTheme." + slug(name),
                    name = name,
                    kind = PluginKind.NPP_THEME,
                    description = "Editor colors imported from a Notepad++ theme. Choose it under Editor Colors in the menu.",
                    schemes = listOf(NppThemeLoader.load(doc, name)),
                )
            }
            else -> throw PluginException("This XML isn't a Notepad++ User Defined Language or theme file.")
        }
    }
}
