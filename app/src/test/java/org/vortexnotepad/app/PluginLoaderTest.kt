package org.vortexnotepad.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.vortexnotepad.app.editor.Token
import org.vortexnotepad.app.plugins.Plugin
import org.vortexnotepad.app.plugins.PluginException
import org.vortexnotepad.app.plugins.PluginKind
import org.vortexnotepad.app.plugins.loaders.PluginLoader
import org.vortexnotepad.app.plugins.loaders.VortexJsonLoader
import java.io.File

class PluginLoaderTest {

    private fun repoFile(path: String): File =
        listOf(File(path), File("../$path")).firstOrNull { it.exists() } ?: error("missing $path")

    private fun load(path: String): Plugin {
        val f = repoFile(path)
        return PluginLoader.load(f.name, f.readBytes())
    }

    private fun tokens(plugin: Plugin, src: String): List<Pair<Token, String>> {
        val lang = plugin.languages.first()
        val m = lang.pattern!!.matcher(src)
        val out = mutableListOf<Pair<Token, String>>()
        while (m.find()) {
            if (m.end() == m.start()) continue
            val g = (1..lang.tokens.size).first { m.start(it) != -1 }
            out += lang.tokens[g - 1] to m.group()
        }
        return out
    }

    @Test fun loadsNotepadPlusPlusUdl() {
        val p = load("examples/plugins/TOML.udl.xml")
        assertEquals(PluginKind.NPP_UDL, p.kind)
        val lang = p.languages.single()
        assertEquals("TOML", lang.displayName)
        assertEquals(listOf("toml"), lang.extensions)
        val t = tokens(p, "title = \"a # b\" # note\nflag = true\nn = 42\nml = '''x'''")
        assertTrue(t.toString(), Token.STRING to "\"a # b\"" in t)
        assertTrue(Token.COMMENT to "# note" in t)
        assertTrue(Token.KEYWORD to "true" in t)
        assertTrue(Token.NUMBER to "42" in t)
        assertTrue(t.toString(), Token.STRING to "'''x'''" in t)
    }

    @Test fun loadsVortexNotepadPlusPlusThemesBack() {
        for (name in listOf("Deep Vortex", "Event Horizon", "Singularity")) {
            val p = load("themes/notepad++/$name.xml")
            assertEquals(PluginKind.NPP_THEME, p.kind)
            val s = p.schemes.single()
            assertEquals(name, s.name)
            assertNotNull(s.background)
            assertNotNull(s.tokens[Token.KEYWORD])
            assertNotNull(s.tokens[Token.TAG])
        }
        val black = load("themes/notepad++/Singularity.xml").schemes.single()
        assertEquals(0xFF000000.toInt(), black.background)
        assertEquals(0xFFC792FF.toInt(), black.tokens[Token.KEYWORD])
    }

    @Test fun loadsJsonPlugin() {
        val p = load("examples/plugins/log-tools.vxplugin.json")
        assertEquals(PluginKind.VORTEX_JSON, p.kind)
        assertEquals("example.logtools", p.id)
        assertEquals(4, p.commands.size)
        assertEquals(listOf("=>", "->", "::"), p.keys)
        assertEquals("Log Tools: Amber Terminal", p.schemes.single().name)
        val t = tokens(p, "2026-01-02 03:04:05 ERROR [main] failed at 10.0.0.1")
        assertTrue(t.toString(), Token.KEYWORD to "ERROR" in t)
        assertTrue(Token.NUMBER to "2026-01-02 03:04:05" in t)
        assertTrue(Token.TAG to "[main]" in t)
        assertTrue(Token.ATTR to "10.0.0.1" in t)
        val lang = p.languages.single()
        assertEquals("#", lang.lineComment)
        val syms = org.vortexnotepad.app.editor.SymbolScanner.scan("# === Startup ===\n2026-01-02 ERROR [db] connection lost\n", lang)
        assertEquals(listOf("Startup", "connection lost"), syms.map { it.name })
    }

    @Test fun udlCommentsDriveToggleComment() {
        val lang = load("examples/plugins/TOML.udl.xml").languages.single()
        assertEquals("#", lang.lineComment)
    }

    @Test fun loadsMarkdownSnippetPack() {
        val p = load("examples/plugins/kotlin-snippets.md")
        assertEquals(PluginKind.MARKDOWN_SNIPPETS, p.kind)
        assertEquals("Kotlin Snippets", p.name)
        assertEquals(listOf("main function", "data class", "when expression", "coroutine launch"), p.snippets.map { it.title })
        assertTrue(p.snippets.first().text.startsWith("fun main("))
        assertEquals(listOf("->", "?:", "!!"), p.keys)
    }

    @Test fun rejectsWindowsDllPlugins() {
        val dll = byteArrayOf('M'.code.toByte(), 'Z'.code.toByte(), 0x90.toByte(), 0)
        for (name in listOf("JSONViewer.dll", "renamed.json")) {
            try {
                PluginLoader.load(name, dll); fail()
            } catch (e: PluginException) {
                assertTrue(e.message!!.contains("Windows"))
            }
        }
    }

    @Test fun rejectsUnrelatedFiles() {
        for ((name, text) in listOf(
            "pom.xml" to "<project><a/></project>",
            "data.json" to "{\"hello\": 1}",
            "notes.md" to "# Just notes\n\nno snippets here",
            "broken.json" to "{\"vortexPlugin\":1,\"name\":",
        )) {
            try {
                PluginLoader.load(name, text.toByteArray()); fail(name)
            } catch (e: PluginException) {
                assertTrue(e.message!!.isNotBlank())
            }
        }
    }

    @Test fun badRegexInJsonPluginIsReported() {
        val json = """{"vortexPlugin":1,"name":"Bad","languages":[{"name":"X","rules":[{"token":"keyword","pattern":"(unclosed"}]}]}"""
        try { VortexJsonLoader.load(json); fail() } catch (e: PluginException) { assertTrue(e.message!!.contains("Bad pattern")) }
    }

    @Test fun capturingGroupsBecomeNonCapturing() {
        assertEquals("(?:a|b)(?:c)", VortexJsonLoader.toNonCapturing("(a|b)(?<n>c)"))
        assertEquals("\\(x\\)[(]", VortexJsonLoader.toNonCapturing("\\(x\\)[(]"))
        assertEquals("(?<=a)(?<!b)(?=c)", VortexJsonLoader.toNonCapturing("(?<=a)(?<!b)(?=c)"))
    }
}
