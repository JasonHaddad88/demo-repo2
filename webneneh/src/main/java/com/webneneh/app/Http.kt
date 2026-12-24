package com.webneneh.app

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object Http {
    private const val MAX_BYTES = 4 * 1024 * 1024

    class Reply(val body: ByteArray?, val etag: String?, val modified: String?)

    /** The site asked us to slow down. */
    class Busy(code: Int) : IOException("HTTP $code")

    /** [Reply.body] is null when nothing changed since [etag] or [modified]. Throws on any failure. */
    fun get(url: String, etag: String? = null, modified: String? = null): Reply {
        val c = URL(TestRoute.of(url)).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Webneneh/1.0")
            etag?.let { c.setRequestProperty("If-None-Match", it) }
            modified?.let { c.setRequestProperty("If-Modified-Since", it) }
            val code = c.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) return Reply(null, etag, modified)
            if (code == 429 || code == HttpURLConnection.HTTP_UNAVAILABLE) throw Busy(code)
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException("reply too large")
                }
            }
            return Reply(out.toByteArray(), c.getHeaderField("ETag"), c.getHeaderField("Last-Modified"))
        } finally { c.disconnect() }
    }
}
