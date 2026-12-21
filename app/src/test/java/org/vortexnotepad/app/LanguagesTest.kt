package org.vortexnotepad.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.vortexnotepad.app.editor.Languages
import org.vortexnotepad.app.editor.Token

class LanguagesTest {

    private fun tokens(langId: String, src: String): List<Pair<Token, String>> {
        val lang = Languages.byId(langId)
        val m = lang.pattern!!.matcher(src)
        val out = mutableListOf<Pair<Token, String>>()
        while (m.find()) {
            if (m.end() == m.start()) continue
            val g = (1..lang.tokens.size).first { m.start(it) != -1 }
            out += lang.tokens[g - 1] to m.group()
        }
        return out
    }

    @Test fun allLanguagesCompile() {
        Languages.ALL.forEach { lang ->
            if (lang != Languages.PLAIN) assertNotNull(lang.displayName, lang.pattern)
            // Every rule must contribute exactly one capturing group.
            lang.pattern?.let { assertEquals(lang.displayName, lang.tokens.size, it.matcher("").groupCount()) }
        }
    }

    @Test fun commentMarkersInsideStringsAreStrings() {
        val t = tokens("kotlin", "val url = \"http://x\" // real comment")
        assertTrue(Token.STRING to "\"http://x\"" in t)
        assertTrue(Token.COMMENT to "// real comment" in t)
        assertTrue(Token.KEYWORD to "val" in t)
    }

    @Test fun kotlinRawStrings() {
        val t = tokens("kotlin", "val s = \"\"\"a \"b\" c\"\"\"")
        assertTrue(t.toString(), Token.STRING to "\"\"\"a \"b\" c\"\"\"" in t)
    }

    @Test fun pythonTripleQuoteAndHash() {
        val t = tokens("python", "def f():\n    \"\"\"doc # not comment\"\"\"\n    return 1 # yes")
        assertTrue(Token.KEYWORD to "def" in t)
        assertTrue(Token.STRING to "\"\"\"doc # not comment\"\"\"" in t)
        assertTrue(Token.COMMENT to "# yes" in t)
        assertTrue(Token.NUMBER to "1" in t)
    }

    @Test fun jsonKeysVsValues() {
        val t = tokens("json", "{\"name\": \"vortex\", \"n\": 3, \"ok\": true}")
        assertTrue(Token.ATTR to "\"name\"" in t)
        assertTrue(Token.STRING to "\"vortex\"" in t)
        assertTrue(Token.NUMBER to "3" in t)
        assertTrue(Token.KEYWORD to "true" in t)
    }

    @Test fun xmlTagsAttributes() {
        val t = tokens("xml", "<!-- c --><a href=\"x\">don't</a>")
        assertTrue(Token.COMMENT to "<!-- c -->" in t)
        assertTrue(Token.TAG to "<a" in t)
        assertTrue(Token.ATTR to "href" in t)
        assertTrue(t.none { it.first == Token.STRING && it.second.contains("don") })
    }

    @Test fun sqlIsCaseInsensitive() {
        val t = tokens("sql", "SELECT id FROM t -- note")
        assertTrue(Token.KEYWORD to "SELECT" in t)
        assertTrue(Token.KEYWORD to "FROM" in t)
        assertTrue(Token.COMMENT to "-- note" in t)
    }

    @Test fun unterminatedBlockCommentRunsToEnd() {
        val t = tokens("c", "int a; /* open\nint b;")
        assertTrue(Token.COMMENT to "/* open\nint b;" in t)
    }

    @Test fun longStringDoesNotOverflow() {
        val big = "x = \"" + "a\\\"".repeat(200_000) + "\""
        val t = tokens("python", big)
        assertEquals(Token.STRING, t.last().first)
    }

    @Test fun detectsLanguageFromFileName() {
        assertEquals("kotlin", Languages.forFileName("Main.kt").id)
        assertEquals("cpp", Languages.forFileName("x.HPP").id)
        assertEquals("makefile", Languages.forFileName("Makefile").id)
        assertEquals("dockerfile", Languages.forFileName("Dockerfile").id)
        assertEquals("dockerfile", Languages.forFileName("Dockerfile.dev").id)
        assertEquals("ruby", Languages.forFileName("Gemfile").id)
        assertEquals("groovy", Languages.forFileName("build.gradle").id)
        assertEquals("toml", Languages.forFileName("Cargo.toml").id)
        assertEquals("diff", Languages.forFileName("fix.patch").id)
        assertEquals("ps1", Languages.forFileName("deploy.ps1").id)
        assertEquals("text", Languages.forFileName("README").id)
        assertEquals("md", Languages.forFileName("README.md").id)
    }

    @Test fun newLanguages() {
        assertTrue(Token.ATTR to "\$name" in tokens("php", "<?php echo \$name; // hi"))
        assertTrue(Token.TYPE to ":sym" in tokens("ruby", "puts :sym # c"))
        assertTrue(Token.KEYWORD to "FROM" in tokens("dockerfile", "FROM alpine AS build\nRUN echo \${X}"))
        assertTrue(Token.FUNCTION to "Get-ChildItem" in tokens("ps1", "Get-ChildItem -Path \$env:HOME"))
        assertTrue(Token.TAG to "[server]" in tokens("toml", "[server]\nport = 8080"))
        val diff = tokens("diff", "--- a/x\n+++ b/x\n@@ -1 +1 @@\n-old\n+new\n")
        assertTrue(diff.toString(), Token.HEADING to "+++ b/x" in diff && Token.NUMBER to "-old" in diff && Token.STRING to "+new" in diff)
        assertTrue(Token.FUNCTION to "build" in tokens("makefile", "CC := gcc\nbuild: main.o\n\t\$(CC) main.o"))
        assertTrue(Token.STRING to "\"a,b\"" in tokens("csv", "\"a,b\",2"))
    }
}
