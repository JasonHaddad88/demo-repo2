package org.vortexnotepad.app.plugins.tools

import org.w3c.dom.Attr
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.NodeList
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.xpath.XPathConstants
import javax.xml.xpath.XPathFactory

data class XmlProblem(val message: String, val line: Int, val column: Int)

/** XML utilities used by the XML Tools plugin and the Notepad++ XML importers. */
object XmlTools {

    private val TOKEN = Regex(
        "<!--[\\s\\S]*?(?:-->|\\z)" +
            "|<!\\[CDATA\\[[\\s\\S]*?(?:]]>|\\z)" +
            "|<\\?[\\s\\S]*?(?:\\?>|\\z)" +
            "|<!(?:[^>\\[]|\\[[^\\]]*])*>" +
            "|<(?:[^>\"']|\"[^\"]*\"|'[^']*')*>" +
            "|[^<]+|<",
    )
    private val TAG_NAME = Regex("^</?([^\\s/>]+)")

    private fun tokens(xml: String) = TOKEN.findAll(xml).map { it.value }.toList()
    private fun name(tag: String) = TAG_NAME.find(tag)?.groupValues?.get(1)
    private fun isOpenTag(t: String) = t.length > 1 && t[0] == '<' && t[1] != '/' && t[1] != '!' && t[1] != '?' && !t.endsWith("/>")

    fun prettyPrint(xml: String, indent: String = "    "): String {
        val toks = tokens(xml)
        val out = StringBuilder(xml.length + xml.length / 3)
        var depth = 0
        fun line(s: String) {
            if (out.isNotEmpty()) out.append('\n')
            repeat(depth) { out.append(indent) }
            out.append(s)
        }
        var i = 0
        while (i < toks.size) {
            val t = toks[i]
            when {
                t.startsWith("</") -> { depth = (depth - 1).coerceAtLeast(0); line(t) }
                isOpenTag(t) -> {
                    val nm = name(t)
                    val next = toks.getOrNull(i + 1)
                    val after = toks.getOrNull(i + 2)
                    fun closes(c: String?) = c != null && c.startsWith("</") && name(c) == nm
                    when {
                        closes(next) -> { line(t + next); i++ }
                        next != null && !next.startsWith("<") && closes(after) &&
                            (next.isBlank() || '\n' !in next.trim()) -> { line(t + next.trim() + after); i += 2 }
                        else -> { line(t); depth++ }
                    }
                }
                t.startsWith("<") -> line(t) // comments, CDATA, PIs, doctype, self-closing tags
                else -> t.trim().takeIf { it.isNotEmpty() }?.lines()?.forEach { line(it.trim()) }
            }
            i++
        }
        if (xml.endsWith("\n")) out.append('\n')
        return out.toString()
    }

    fun linearize(xml: String): String = tokens(xml).joinToString("") { t ->
        when {
            t.startsWith("<") -> t
            t.isBlank() -> ""
            else -> t.trim().replace(Regex("\\s*\\n\\s*"), " ")
        }
    }

    /** Hardened DOM parsing: no DTD fetching, no external entities. */
    fun parse(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            for ((feature, value) in listOf(
                "http://xml.org/sax/features/external-general-entities" to false,
                "http://xml.org/sax/features/external-parameter-entities" to false,
                "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
            )) runCatching { setFeature(feature, value) }
        }
        val builder = factory.newDocumentBuilder()
        builder.setErrorHandler(object : ErrorHandler {
            override fun warning(e: SAXParseException) = Unit
            override fun error(e: SAXParseException) = throw e
            override fun fatalError(e: SAXParseException) = throw e
        })
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        return builder.parse(InputSource(StringReader(xml.removePrefix("\uFEFF"))))
    }

    /** Returns null when well-formed, otherwise the first problem. */
    fun check(xml: String): XmlProblem? = try {
        parse(xml); null
    } catch (e: SAXParseException) {
        XmlProblem(e.message ?: "Malformed XML", e.lineNumber, e.columnNumber)
    } catch (e: Exception) {
        XmlProblem(e.message ?: e.javaClass.simpleName, -1, -1)
    }

    /** Evaluates [expression] and describes each match (or the scalar result). */
    fun xpath(xml: String, expression: String): List<String> {
        val doc = parse(xml)
        val xp = XPathFactory.newInstance().newXPath()
        val nodes = try {
            xp.evaluate(expression, doc, XPathConstants.NODESET) as NodeList
        } catch (e: Exception) {
            return listOf(xp.evaluate(expression, doc))
        }
        return (0 until nodes.length).map { idx ->
            when (val n = nodes.item(idx)) {
                is Attr -> "@${n.name} = \"${n.value}\""
                is Element -> "<${n.tagName}> " + n.textContent.trim().replace(Regex("\\s+"), " ").take(200)
                else -> if (n.nodeType == Node.TEXT_NODE) n.nodeValue.trim() else n.nodeName
            }
        }
    }
}
