package com.webneneh.app

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.SAXParserFactory

/** Reads RSS 2.0, Atom and news sitemaps. */
object FeedParser {
    class Entry(val title: String, val link: String, val source: String, val time: Long?, val sections: List<String> = emptyList())

    fun parse(input: InputStream): List<Entry> {
        val handler = Handler()
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        factory.newSAXParser().parse(input, handler)
        return handler.entries
    }

    fun parseDate(s: String): Long? {
        val t = s.trim()
        val readers = listOf<(String) -> Instant>(
            { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() },
            { OffsetDateTime.parse(it).toInstant() },
            { Instant.parse(it) }
        )
        for (r in readers) try { return r(t).toEpochMilli() } catch (_: Exception) {}
        return null
    }

    private const val NEWS_SITEMAP = "http://www.google.com/schemas/sitemap-news/0.9"

    private class Handler : DefaultHandler() {
        val entries = ArrayList<Entry>()
        private var inside = false
        private var depth = 0
        private var itemDepth = 0
        private val text = StringBuilder()
        private var title = ""
        private var link = ""
        private var source = ""
        private var date: Long? = null
        private var sections = ArrayList<String>()

        // Never load anything a feed's DTD points at.
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

        override fun startElement(uri: String?, local: String, q: String?, a: Attributes) {
            depth++
            text.setLength(0)
            if (local == "item" || local == "entry" || local == "url") {
                inside = true; itemDepth = depth
                title = ""; link = ""; source = ""; date = null; sections = ArrayList()
            } else if (inside && local == "link" && link.isEmpty()) {
                val rel = a.getValue("rel")
                if (rel == null || rel == "alternate") link = a.getValue("href").orEmpty()
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) { text.append(ch, start, length) }

        override fun endElement(uri: String?, local: String, q: String?) {
            // Only direct children count: media groups and Atom sources nest their own titles.
            val direct = inside && depth == itemDepth + 1 || (inside && depth == itemDepth + 2 && uri == NEWS_SITEMAP)
            val value = text.toString().trim()
            if (direct) when (local) {
                "title" -> if (title.isEmpty()) title = value
                "link", "loc" -> if (link.isEmpty()) link = value
                "category" -> sections += value
                "source" -> source = value
                "pubDate", "published", "date", "publication_date" -> parseDate(value)?.let { date = it }
                "updated" -> if (date == null) date = parseDate(value)
            }
            if (inside && depth == itemDepth) {
                inside = false
                if (title.isNotEmpty() && (link.startsWith("https://") || link.startsWith("http://"))) {
                    entries += Entry(title, link, source, date, sections)
                }
            }
            text.setLength(0)
            depth--
        }
    }
}
