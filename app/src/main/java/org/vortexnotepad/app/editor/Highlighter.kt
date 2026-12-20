package org.vortexnotepad.app.editor

import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import java.util.concurrent.Executors

/** Marker span types so we only ever remove our own spans. */
class SyntaxColorSpan(color: Int) : ForegroundColorSpan(color)
class SyntaxStyleSpan(style: Int) : StyleSpan(style)

/**
 * Regex-driven syntax highlighter.
 *
 * The whole document is tokenized on a background thread, but spans are only applied to the
 * region around the viewport, which keeps the span count (and therefore layout cost) bounded
 * no matter how large the file is.
 */
class Highlighter(
    private val editor: CodeEditText,
    private val colorFor: (Token) -> Int,
) {
    companion object {
        /** Above this size highlighting is switched off (like Notepad++ does for huge files). */
        const val MAX_CHARS = 1_500_000
        private const val MARGIN_LINES = 120
        private const val EDIT_DELAY_MS = 250L
    }

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "vortex-highlighter").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }
    private val main = Handler(Looper.getMainLooper())

    var language: Language = Languages.PLAIN
        set(value) {
            field = value
            rescanNow()
        }

    /** Set when the current document is too large to highlight. */
    var disabledForSize = false
        private set

    private var version = 0
    private var hits: IntArray? = null // packed triplets: start, end, token ordinal
    private var hitCount = 0
    private var appliedFirstLine = -1
    private var appliedLastLine = -1

    private val scanRunnable = Runnable { startScan() }

    fun onTextEdited() {
        version++
        hits = null
        main.removeCallbacks(scanRunnable)
        main.postDelayed(scanRunnable, EDIT_DELAY_MS)
    }

    fun rescanNow() {
        version++
        hits = null
        clearSpans()
        main.removeCallbacks(scanRunnable)
        main.post(scanRunnable)
    }

    fun onViewportChanged() {
        if (hits == null) return
        val layout = editor.layout ?: return
        val first = layout.getLineForVertical(editor.scrollY)
        val last = layout.getLineForVertical(editor.scrollY + editor.height)
        if (first < appliedFirstLine || last > appliedLastLine) applyVisible()
    }

    private fun startScan() {
        val lang = language
        val pattern = lang.pattern
        val text = editor.text ?: return
        disabledForSize = text.length > MAX_CHARS
        if (pattern == null || disabledForSize) {
            clearSpans()
            return
        }
        val snapshot = text.toString()
        val v = version
        val tokens = lang.tokens
        executor.execute {
            val result = try {
                scan(snapshot, pattern, tokens)
            } catch (t: Throwable) {
                null // pathological input (e.g. regex stack exhaustion): just skip highlighting
            }
            main.post {
                if (v == version && result != null) {
                    hits = result.first
                    hitCount = result.second
                    appliedFirstLine = -1
                    appliedLastLine = -1
                    if (editor.layout == null) editor.post { applyVisible() } else applyVisible()
                }
            }
        }
    }

    private fun scan(
        text: String,
        pattern: java.util.regex.Pattern,
        tokens: List<Token>,
    ): Pair<IntArray, Int> {
        var out = IntArray(3 * 1024)
        var n = 0
        val m = pattern.matcher(text)
        val groups = tokens.size
        while (m.find()) {
            val s = m.start()
            val e = m.end()
            if (e <= s) continue
            var tok = -1
            for (g in 1..groups) {
                if (m.start(g) != -1) { tok = tokens[g - 1].ordinal; break }
            }
            if (tok < 0) continue
            if (n * 3 + 3 > out.size) out = out.copyOf(out.size * 2)
            out[n * 3] = s; out[n * 3 + 1] = e; out[n * 3 + 2] = tok
            n++
        }
        return out to n
    }

    private fun clearSpans() {
        val text = editor.text ?: return
        text.getSpans(0, text.length, SyntaxColorSpan::class.java).forEach { text.removeSpan(it) }
        text.getSpans(0, text.length, SyntaxStyleSpan::class.java).forEach { text.removeSpan(it) }
        appliedFirstLine = -1
        appliedLastLine = -1
    }

    private fun applyVisible() {
        val h = hits ?: return
        val text = editor.text ?: return
        val layout = editor.layout ?: return
        if (layout.lineCount == 0) return
        val firstVisible = layout.getLineForVertical(editor.scrollY)
        val lastVisible = layout.getLineForVertical(editor.scrollY + editor.height.coerceAtLeast(1))
        val firstLine = (firstVisible - MARGIN_LINES).coerceAtLeast(0)
        val lastLine = (lastVisible + MARGIN_LINES).coerceAtMost(layout.lineCount - 1)
        val from = layout.getLineStart(firstLine)
        val to = layout.getLineEnd(lastLine).coerceAtMost(text.length)

        clearSpans()
        appliedFirstLine = firstLine
        appliedLastLine = lastLine

        // Binary search for the first hit that ends after `from`.
        var lo = 0
        var hi = hitCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (h[mid * 3 + 1] <= from) lo = mid + 1 else hi = mid
        }
        val tokens = Token.entries
        var i = lo
        while (i < hitCount) {
            val s = h[i * 3]
            if (s >= to) break
            val e = h[i * 3 + 1].coerceAtMost(text.length)
            val start = s.coerceAtLeast(from)
            val end = e.coerceAtMost(to)
            if (end > start) {
                val token = tokens[h[i * 3 + 2]]
                text.setSpan(SyntaxColorSpan(colorFor(token)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                when (token) {
                    Token.COMMENT -> text.setSpan(SyntaxStyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    Token.HEADING -> text.setSpan(SyntaxStyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    else -> Unit
                }
            }
            i++
        }
    }

    fun release() {
        main.removeCallbacks(scanRunnable)
        executor.shutdownNow()
    }
}
