package org.vortexnotepad.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.vortexnotepad.app.editor.EditorScheme
import org.vortexnotepad.app.editor.Languages
import org.vortexnotepad.app.editor.Token
import org.vortexnotepad.app.plugins.tools.AlignTools
import org.vortexnotepad.app.plugins.tools.CaseTools
import org.vortexnotepad.app.plugins.tools.ConvertTools
import org.vortexnotepad.app.plugins.tools.CsvTools
import org.vortexnotepad.app.plugins.tools.DiffTools
import org.vortexnotepad.app.plugins.tools.SyntaxHtml
import org.vortexnotepad.app.plugins.tools.TextTools

class MorePluginToolsTest {

    // ---- Diff -----------------------------------------------------------------------------------
    /** Rebuilds both sides from the edit script, proving it's a valid diff. */
    private fun check(a: String, b: String) {
        val r = DiffTools.diff(a, b)
        val left = r.ops.filter { it.kind != DiffTools.Kind.INSERT }.map { r.left[it.a] }
        val right = r.ops.filter { it.kind != DiffTools.Kind.DELETE }.map { r.right[it.b] }
        assertEquals(DiffTools.splitLines(a), left)
        assertEquals(DiffTools.splitLines(b), right)
        r.ops.filter { it.kind == DiffTools.Kind.EQUAL }.forEach { assertEquals(r.left[it.a], r.right[it.b]) }
    }

    @Test fun diffIsMinimalAndValid() {
        val a = "a\nb\nc\nd\ne\n"
        val b = "a\nc\nd\nX\ne\nf\n"
        check(a, b)
        val r = DiffTools.diff(a, b)
        assertEquals(1, r.removed) // "b"
        assertEquals(2, r.added) // "X", "f"
        check("", "x\ny")
        check("x\ny", "")
        check("same", "same")
        val rnd = java.util.Random(7)
        repeat(30) {
            val x = List(rnd.nextInt(40)) { "l" + rnd.nextInt(6) }.joinToString("\n")
            val y = List(rnd.nextInt(40)) { "l" + rnd.nextInt(6) }.joinToString("\n")
            check(x, y)
        }
    }

    @Test fun unifiedDiffFormat() {
        val r = DiffTools.diff("one\ntwo\nthree\n", "one\n2\nthree\n")
        assertEquals("--- a/a.txt\n+++ b/b.txt\n@@ -1,3 +1,3 @@\n one\n-two\n+2\n three\n", DiffTools.unified(r, "a.txt", "b.txt"))
        assertEquals("", DiffTools.unified(DiffTools.diff("x", "x"), "a", "b"))
    }

    @Test fun sideBySideHighlightsChangedCharacters() {
        val html = DiffTools.sideBySideHtml(DiffTools.diff("val x = 1 <b>", "val x = 2 <b>"), "L", "R")
        assertTrue(html, html.contains("<mark>1</mark>") && html.contains("<mark>2</mark>"))
        assertTrue(html.contains("&lt;b&gt;"))
        assertTrue(DiffTools.sideBySideHtml(DiffTools.diff("a", "a"), "L", "R").contains("identical"))
    }

    // ---- CSV ------------------------------------------------------------------------------------
    @Test fun csvParsingAndConversion() {
        val csv = "name;city;age\n\"Doe; Jane\";\"Paris \"\"FR\"\"\";34\nBob;Oslo;\n"
        assertEquals(';', CsvTools.detectDelimiter(csv))
        val rows = CsvTools.parse(csv)
        assertEquals(listOf("Doe; Jane", "Paris \"FR\"", "34"), rows[1])
        assertEquals(listOf("Bob", "Oslo", ""), rows[2])
        val json = CsvTools.toJson(csv)
        assertTrue(json, json.contains("{\"name\": \"Doe; Jane\", \"city\": \"Paris \\\"FR\\\"\", \"age\": 34}"))
        assertTrue(json.contains("\"age\": null"))
        val back = CsvTools.fromJson(json)
        assertEquals("name,city,age\nDoe; Jane,\"Paris \"\"FR\"\"\",34\nBob,Oslo,\n", back)
    }

    @Test fun csvAlignAndTrimRoundTrip() {
        val csv = "id,name\n1,Vortex\n42,X\n"
        val aligned = CsvTools.align(csv)
        assertEquals("id, name\n1 , Vortex\n42, X\n", aligned)
        assertEquals(csv, CsvTools.trim(aligned))
        assertTrue(CsvTools.tableHtml("a,b\n1,<x>\n").contains("&lt;x&gt;"))
    }

    // ---- Case -----------------------------------------------------------------------------------
    @Test fun caseConversions() {
        assertEquals("parseHttpResponse", CaseTools.camelCase("parse HTTP response"))
        assertEquals("parse_http_response", CaseTools.snakeCase("parseHTTPResponse"))
        assertEquals("PARSE_HTTP_RESPONSE", CaseTools.constantCase("parse-http-response"))
        assertEquals("ParseHttpResponse", CaseTools.pascalCase("parse_http_response"))
        assertEquals("user-id-v2", CaseTools.kebabCase("userIdV2"))
        assertEquals("The Event Horizon", CaseTools.titleCase("the EVENT horizon"))
        assertEquals("Hello. World? Yes", CaseTools.sentenceCase("HELLO. WORLD? yes"))
        assertEquals("vORTEX 1", CaseTools.invertCase("Vortex 1"))
        assertEquals("  firstLine\nsecondLine", CaseTools.camelCase("  first line\nsecond line"))
    }

    // ---- Converter ------------------------------------------------------------------------------
    @Test fun converters() {
        assertEquals("&lt;a href=&quot;x&quot;&gt;Tom &amp; Jerry&#39;s&lt;/a&gt;", ConvertTools.htmlEncode("<a href=\"x\">Tom & Jerry's</a>"))
        assertEquals("caf&#233; &#128640;", ConvertTools.htmlEncode("café 🚀", nonAscii = true))
        assertEquals("<é © 🚀 &bogus;", ConvertTools.htmlDecode("&lt;&#xE9; &copy; &#128640; &bogus;"))
        assertEquals("caf\\u00E9", ConvertTools.unicodeEscape("café"))
        assertEquals("café 🚀 A", ConvertTools.unicodeUnescape("caf\\u00e9 \\u{1F680} \\x41"))
        val s = "line1\n\"quoted\"\t\\"
        assertEquals("line1\\n\\\"quoted\\\"\\t\\\\", ConvertTools.stringEscape(s))
        assertEquals(s, ConvertTools.stringUnescape(ConvertTools.stringEscape(s)))
        assertEquals("48 69", ConvertTools.hexEncode("Hi"))
        assertEquals("Hi ✓", ConvertTools.hexDecode(ConvertTools.hexEncode("Hi ✓")))
        assertEquals("Hi", ConvertTools.hexDecode("0x48, 0x69"))
        assertTrue(ConvertTools.hexDump("Vortex".toByteArray()).startsWith("00000000  56 6F 72 74 65 78"))
        assertTrue(ConvertTools.hexDump("Vortex".toByteArray()).trimEnd().endsWith("|Vortex|"))
    }

    @Test fun jwtNumbersAndTimestamps() {
        val jwt = ConvertTools.decodeJwt(
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiaWF0IjoxNTE2MjM5MDIyfQ.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c",
        )
        assertTrue(jwt.header, jwt.header.contains("\"alg\": \"HS256\""))
        assertTrue(jwt.payload.contains("\"name\": \"John Doe\""))
        assertTrue(jwt.notes.toString(), jwt.notes.any { it.contains("2018-01-18T01:30:22Z") })
        val nb = ConvertTools.numberBases("0xFF")
        assertTrue(nb, nb.contains("Decimal: 255") && nb.contains("Binary: 0b1111_1111") && nb.contains("Octal: 0o377"))
        assertTrue(ConvertTools.numberBases("65").contains("Character: A"))
        assertTrue(ConvertTools.timestamp("1516239022").contains("2018-01-18T01:30:22Z"))
        assertTrue(ConvertTools.timestamp("1516239022000").contains("2018-01-18T01:30:22Z"))
        assertTrue(ConvertTools.timestamp("2018-01-18T01:30:22Z").contains("Unix seconds: 1516239022"))
    }

    @Test fun generators() {
        assertTrue(Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}").matches(ConvertTools.uuid()))
        val pw = ConvertTools.password()
        assertEquals(20, pw.length)
        assertTrue(pw.any { it.isUpperCase() } && pw.any { it.isLowerCase() } && pw.any { it.isDigit() })
        assertTrue(ConvertTools.lorem(2).startsWith("Lorem ipsum"))
    }

    // ---- Alignment ------------------------------------------------------------------------------
    @Test fun alignAssignmentsColonsAndColumns() {
        assertEquals("x       = 1\nlonger += 2\nfoo     = bar == baz", AlignTools.align("x = 1\nlonger += 2\nfoo = bar == baz", "="))
        assertEquals("    a == b", AlignTools.align("    a == b", "="))
        assertEquals("name:    Vortex\nversion: 1.0", AlignTools.align("name: Vortex\nversion: 1.0", ":"))
        assertEquals("1,   22, 3\n444, 5,  6", AlignTools.align("1,22,3\n444,5,6", ","))
        assertEquals("a   => 1\nbbb => 2", AlignTools.align("a => 1\nbbb => 2", "=>"))
    }

    // ---- Text tools -----------------------------------------------------------------------------
    @Test fun moreTextTools() {
        assertEquals("file1\nfile2\nfile10\n", TextTools.sortLinesNatural("file10\nfile2\nfile1\n"))
        assertEquals("b\naa\nccc", TextTools.sortLinesByLength("ccc\naa\nb"))
        assertEquals(" 1. a\n 2. b\n 3. c\n 4. d\n 5. e\n 6. f\n 7. g\n 8. h\n 9. i\n10. j", TextTools.numberLines("a\nb\nc\nd\ne\nf\ng\nh\ni\nj"))
        assertEquals("a\n\nb", TextTools.collapseBlankLines("a\n\n\n  \n\nb"))
        assertEquals(listOf("the" to 3, "vortex" to 2), TextTools.wordFrequency("The vortex, the VORTEX and the end", 2))
        val shuffled = TextTools.shuffleLines("1\n2\n3\n4\n5\n", java.util.Random(1))
        assertEquals("1\n2\n3\n4\n5\n", TextTools.sortLines(shuffled))
    }

    // ---- Colored HTML export -------------------------------------------------------------------
    @Test fun syntaxHtmlColorsAndEscapes() {
        val scheme = EditorScheme(
            "t", 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFF888888.toInt(), 0xFFFFFFFF.toInt(),
            0xFF222222.toInt(), 0xFF101010.toInt(), 0x557C4DFF, 0xFF00E5FF.toInt(), mapOf(Token.KEYWORD to 0xFFC792FF.toInt()),
        )
        val html = SyntaxHtml.page("val a = \"<x>\" /* multi\nline */\n", Languages.KOTLIN, scheme, "A&B.kt")
        assertTrue(html, html.contains("<span class=\"kw\">val</span>"))
        assertTrue(html.contains("<span class=\"st\">&quot;&lt;x&gt;&quot;</span>") || html.contains("<span class=\"st\">\"&lt;x&gt;\"</span>"))
        // The block comment is closed at the end of line 1 and reopened on line 2.
        assertTrue(html.contains("<span class=\"co\">/* multi</span></td></tr>"))
        assertTrue(html.contains("<td class=\"ln\">2</td><td class=\"src\"><span class=\"co\">line */</span>"))
        assertFalse(html.contains("<td class=\"ln\">3</td>"))
        assertTrue(html.contains(".kw{color:#C792FF}"))
        assertTrue(html.contains("<title>A&amp;B.kt</title>"))
    }
}
