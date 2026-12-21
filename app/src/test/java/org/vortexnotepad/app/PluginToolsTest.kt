package org.vortexnotepad.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.vortexnotepad.app.plugins.tools.JsonNode
import org.vortexnotepad.app.plugins.tools.JsonParser
import org.vortexnotepad.app.plugins.tools.JsonTools
import org.vortexnotepad.app.plugins.tools.MarkdownRenderer
import org.vortexnotepad.app.plugins.tools.TextTools
import org.vortexnotepad.app.plugins.tools.XmlTools

class PluginToolsTest {

    // ---- JSON ----
    @Test fun jsonFormatAndMinifyRoundTrip() {
        val src = """{"a":[1,2,{"b":"x,{y}:z"}],"e":{},"f":[]}"""
        val pretty = JsonTools.format(src)
        assertEquals(
            "{\n    \"a\": [\n        1,\n        2,\n        {\n            \"b\": \"x,{y}:z\"\n        }\n    ],\n    \"e\": {},\n    \"f\": []\n}",
            pretty,
        )
        assertEquals(src, JsonTools.minify(pretty))
        assertEquals(JsonParser.parse(src), JsonParser.parse(pretty))
    }

    @Test fun jsonValidationReportsPosition() {
        val e = JsonTools.validate("{\n  \"a\": 1,\n  \"b\": tru\n}")
        assertNotNull(e)
        assertEquals(3, e!!.line)
        assertEquals(8, e.column)
        assertNotNull(JsonTools.validate("{\"a\":1,}"))
        assertNotNull(JsonTools.validate("[1 2]"))
        assertNull(JsonTools.validate(" {\"u\":\"\\u00e9\\n\", \"n\": -1.5e3} "))
    }

    @Test fun jsonParsesUnicodeAndKeepsOrder() {
        val n = JsonParser.parse("{\"z\":\"\\u00e9\",\"a\":null}") as JsonNode.Obj
        assertEquals(listOf("z", "a"), n.members.map { it.first })
        assertEquals(JsonNode.Str("é"), n["z"])
    }

    @Test fun jsonTreeEscapesHtml() {
        val html = JsonTools.treeHtml(JsonParser.parse("{\"<k>\":[\"<script>\"]}"))
        assertTrue(html.contains("&lt;script&gt;"))
        assertFalse(html.contains("<script>"))
        assertTrue(html.contains("1 item"))
    }

    // ---- XML ----
    @Test fun xmlPrettyPrintAndLinearize() {
        val src = "<?xml version=\"1.0\"?><root a=\"1>2\"><!-- c --><item>text</item><empty/><x></x><n><m>v</m></n></root>"
        val pretty = XmlTools.prettyPrint(src)
        assertEquals(
            """
            <?xml version="1.0"?>
            <root a="1>2">
                <!-- c -->
                <item>text</item>
                <empty/>
                <x></x>
                <n>
                    <m>v</m>
                </n>
            </root>
            """.trimIndent(),
            pretty,
        )
        assertEquals(src, XmlTools.linearize(pretty))
        assertNull(XmlTools.check(pretty))
    }

    @Test fun xmlCheckFindsErrorLine() {
        val p = XmlTools.check("<a>\n  <b>\n</a>")
        assertNotNull(p)
        assertEquals(3, p!!.line)
    }

    @Test fun xmlRejectsExternalEntities() {
        val xxe = "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><r>&x;</r>"
        val result = runCatching { XmlTools.parse(xxe).documentElement.textContent }.getOrDefault("")
        assertFalse(result.contains("root:"))
    }

    @Test fun xpathEvaluates() {
        val xml = "<lib><book id=\"1\"><t>A</t></book><book id=\"2\"><t>B</t></book></lib>"
        assertEquals(listOf("@id = \"1\"", "@id = \"2\""), XmlTools.xpath(xml, "//book/@id"))
        assertEquals(listOf("2"), XmlTools.xpath(xml, "count(//book)"))
    }

    // ---- Markdown ----
    @Test fun markdownBlocks() {
        val html = MarkdownRenderer.render(
            """
            # Title

            Some **bold**, *em*, ~~gone~~ and `code <x>`.

            - one
            - two
              - nested
            1. first
            2. second

            > quoted

            ```kotlin
            val a = 1 < 2
            ```

            | A | B |
            |:--|--:|
            | 1 | 2 |

            - [x] done
            - [ ] todo
            ---
            """.trimIndent(),
        )
        assertTrue(html, html.contains("<h1 id=\"title\">Title</h1>"))
        assertTrue(html.contains("<strong>bold</strong>") && html.contains("<em>em</em>") && html.contains("<del>gone</del>"))
        assertTrue(html.contains("<code>code &lt;x&gt;</code>"))
        assertTrue(html, html.contains("<li>two\n<ul>\n<li>nested</li>"))
        assertTrue(html.contains("<ol>\n<li>first</li>"))
        assertTrue(html.contains("<blockquote>\n<p>quoted</p>"))
        assertTrue(html.contains("<pre><code class=\"language-kotlin\">val a = 1 &lt; 2\n</code></pre>"))
        assertTrue(html.contains("<th style=\"text-align:left\">A</th><th style=\"text-align:right\">B</th>"))
        assertTrue(html.contains("<input type=\"checkbox\" disabled checked> done"))
        assertTrue(html.contains("<hr>"))
    }

    @Test fun markdownIsSafe() {
        val html = MarkdownRenderer.render("<script>alert(1)</script> [x](javascript:alert(1)) [ok](https://a.b/c_d_e)")
        assertFalse(html.contains("<script>"))
        assertTrue(html.contains("<a href=\"#\">x</a>"))
        assertTrue(html.contains("<a href=\"https://a.b/c_d_e\">ok</a>"))
    }

    @Test fun markdownSetextHeading() {
        assertTrue(MarkdownRenderer.render("Hello\n=====").contains("<h1 id=\"hello\">Hello</h1>"))
    }

    // ---- Text ----
    @Test fun textLineOps() {
        assertEquals("a\nB\nc\n", TextTools.sortLines("c\nB\na\n"))
        assertEquals("c\nB\na", TextTools.sortLines("a\nc\nB", descending = true))
        assertEquals("x\ny\n", TextTools.uniqueLines("x\ny\nx\n"))
        assertEquals("a\nb", TextTools.removeEmptyLines("a\n\n  \nb"))
        assertEquals("a b c", TextTools.joinLines("a\n b\nc\n"))
    }

    @Test fun textEncodings() {
        assertEquals("Vortex ✓", TextTools.base64Decode(TextTools.base64Encode("Vortex ✓")))
        assertEquals("a%20b%26c", TextTools.urlEncode("a b&c"))
        assertEquals("a b&c", TextTools.urlDecode("a%20b%26c"))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", TextTools.hash("abc", "MD5"))
        val st = TextTools.stats("one two\n\nthree")
        assertEquals(3, st.words)
        assertEquals(3, st.lines)
        assertEquals(2, st.paragraphs)
    }
}
