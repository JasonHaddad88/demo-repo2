package org.vortexnotepad.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.vortexnotepad.app.editor.EditOps
import org.vortexnotepad.app.editor.Languages
import org.vortexnotepad.app.editor.SymbolKind
import org.vortexnotepad.app.editor.SymbolScanner
import org.vortexnotepad.app.editor.TextEdit

class EditorFeaturesTest {

    private fun apply(text: String, e: TextEdit?) = e!!.let { text.substring(0, it.start) + it.text + text.substring(it.end) }

    // ---- Toggle comment -----------------------------------------------------------------------
    @Test fun lineCommentAddsAtCommonIndentAndRemoves() {
        val src = "fun a() {\n    val x = 1\n\n        val y = 2\n}\n"
        val a = src.indexOf("    val x")
        val b = src.indexOf("val y") + 3
        val commented = apply(src, EditOps.toggleComment(src, a, b, Languages.KOTLIN))
        assertEquals("fun a() {\n    // val x = 1\n\n    //     val y = 2\n}\n", commented)
        val a2 = commented.indexOf("    // val x")
        val b2 = commented.indexOf("val y") + 3
        assertEquals(src, apply(commented, EditOps.toggleComment(commented, a2, b2, Languages.KOTLIN)))
    }

    @Test fun caretOnlyTogglesCurrentLineAndKeepsCaret() {
        val src = "x = 1\ny = 2\n"
        val caret = src.indexOf("y") + 2
        val e = EditOps.toggleComment(src, caret, caret, Languages.PYTHON)!!
        assertEquals("x = 1\n# y = 2\n", apply(src, e))
        assertEquals(caret + 2, e.selStart)
    }

    @Test fun selectionEndingAtLineStartExcludesThatLine() {
        val src = "a\nb\nc"
        val e = EditOps.toggleLineComment(src, 0, src.indexOf("b"), "--")
        assertEquals("-- a\nb\nc", apply(src, e))
    }

    @Test fun htmlFallsBackToBlockComment() {
        val src = "  <p>Hi</p>\n"
        val e = EditOps.toggleComment(src, 3, 3, Languages.HTML)
        val out = apply(src, e)
        assertEquals("  <!-- <p>Hi</p> -->\n", out)
        assertEquals(src, apply(out, EditOps.toggleComment(out, 3, 3, Languages.HTML)))
    }

    @Test fun blockCommentWrapsSelection() {
        val src = "int a = f(x, y);"
        val a = src.indexOf("x")
        val e = EditOps.toggleBlockComment(src, a, a + 4, "/*", "*/")
        assertEquals("int a = f(/* x, y */);", apply(src, e))
    }

    @Test fun plainTextHasNoCommentSyntax() {
        assertNull(EditOps.toggleComment("hello", 0, 0, Languages.PLAIN))
    }

    // ---- Move lines -----------------------------------------------------------------------------
    @Test fun moveLinesUpAndDown() {
        val src = "one\ntwo\nthree"
        val caret = src.indexOf("two") + 1
        val up = EditOps.moveLines(src, caret, caret, up = true)!!
        assertEquals("two\none\nthree", apply(src, up))
        assertEquals(1, up.selStart)
        val down = EditOps.moveLines(src, caret, caret, up = false)!!
        assertEquals("one\nthree\ntwo", apply(src, down))
        assertEquals("one\nthree\ntwo".indexOf("two") + 1, down.selStart)
        assertNull(EditOps.moveLines(src, 0, 0, up = true))
        assertNull(EditOps.moveLines(src, src.length, src.length, up = false))
    }

    // ---- Auto-close -----------------------------------------------------------------------------
    @Test fun autoCloseRules() {
        assertEquals(')', EditOps.autoCloser('(', 'f', null))
        assertEquals('}', EditOps.autoCloser('{', ' ', '\n'))
        assertNull(EditOps.autoCloser('(', ' ', 'x')) // right before a word
        assertEquals('"', EditOps.autoCloser('"', '=', null))
        assertNull(EditOps.autoCloser('\'', 't', 's')) // it's
        assertNull(EditOps.autoCloser('\'', 't', null)) // don't
        assertNull(EditOps.autoCloser('x', null, null))
    }

    // ---- Function List --------------------------------------------------------------------------
    private fun names(lang: org.vortexnotepad.app.editor.Language, src: String) = SymbolScanner.scan(src, lang).map { it.name }

    @Test fun kotlinSymbolsSkipComments() {
        val src = """
            package demo
            // fun commented() {}
            data class Orbit(val r: Double) {
                fun period(): Double = 1.0
                private suspend fun <T> List<T>.spin(x: Int) {}
            }
            object Registry
            val s = "fun notReal() {}"
        """.trimIndent()
        val syms = SymbolScanner.scan(src, Languages.KOTLIN)
        assertEquals(listOf("Orbit", "period", "spin", "Registry"), syms.map { it.name })
        assertEquals(SymbolKind.CLASS, syms[0].kind)
        assertEquals(3, syms[0].line)
        assertEquals(0, syms[0].depth)
        assertEquals(1, syms[1].depth)
    }

    @Test fun pythonAndGoAndJs() {
        assertEquals(listOf("Engine", "start", "helper"), names(Languages.PYTHON, "class Engine:\n    def start(self):\n        pass\n\nasync def helper():\n    '''def fake(): pass'''\n"))
        assertEquals(listOf("Server", "Serve", "main"), names(Languages.GO, "type Server struct{}\n\nfunc (s *Server) Serve() {}\n\nfunc main() {}\n"))
        val js = "export class App {\n  render() {\n    if (x) {\n    }\n  }\n}\nconst add = (a, b) => a + b\nfunction boot() {}\n"
        assertEquals(listOf("App", "render", "add", "boot"), names(Languages.JAVASCRIPT, js))
    }

    @Test fun cAndJavaFunctions() {
        val c = "#include <stdio.h>\nstatic int add(int a, int b) {\n    return a + b;\n}\nint main(void)\n{\n    if (add(1, 2) > 2) {\n    }\n    return 0;\n}\nstruct point { int x; };\n"
        assertEquals(listOf("add", "main", "point"), names(Languages.C, c))
        val java = "public class Shop {\n    public static void main(String[] args) {\n        for (int i = 0; i < 3; i++) {\n        }\n    }\n    private List<String> items() throws IOException {\n        return null;\n    }\n}\n"
        assertEquals(listOf("Shop", "main", "items"), names(Languages.JAVA, java))
    }

    @Test fun markdownHeadingsNestAndIgnoreCodeBlocks() {
        val md = "# Title\n\n## Part A\n\n```\n# not a heading\n```\n### Detail\n"
        val syms = SymbolScanner.scan(md, Languages.MARKDOWN)
        assertEquals(listOf("Title", "Part A", "Detail"), syms.map { it.name })
        assertEquals(listOf(0, 1, 2), syms.map { it.depth })
    }

    @Test fun sectionsAndTargets() {
        assertEquals(listOf("package", "dependencies"), names(Languages.TOML, "[package]\nname = \"x\"\n\n[dependencies]\n"))
        assertEquals(listOf("all", "clean"), names(Languages.MAKEFILE, "CC := gcc\nall: main.o\n\t\$(CC) -o app\nclean:\n\trm -f *.o\n"))
        assertEquals(listOf("users"), names(Languages.SQL, "-- create table nope\nCREATE TABLE IF NOT EXISTS users (id int);"))
    }

    @Test fun everyLanguageSymbolRuleHasANameGroup() {
        for (lang in Languages.ALL) for (rule in lang.symbols) {
            assertTrue("${lang.displayName}: ${rule.pattern}", rule.pattern.matcher("").groupCount() >= 1)
        }
    }
}
