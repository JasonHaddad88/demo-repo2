package org.vortexnotepad.app.plugins.tools

/**
 * Line diff (Myers' O(ND) algorithm) with unified-diff and side-by-side HTML output: the
 * Android counterpart of the Notepad++ "Compare" plugin.
 */
object DiffTools {

    enum class Kind { EQUAL, DELETE, INSERT }

    /** One line of the edit script; [a]/[b] are 0-based line indexes (-1 when absent). */
    data class Op(val kind: Kind, val a: Int, val b: Int)

    data class Result(val left: List<String>, val right: List<String>, val ops: List<Op>) {
        val added get() = ops.count { it.kind == Kind.INSERT }
        val removed get() = ops.count { it.kind == Kind.DELETE }
        val identical get() = added == 0 && removed == 0
    }

    /** Beyond this many differences the middle of the files is reported as one replaced block. */
    const val MAX_EDIT_DISTANCE = 2_000

    fun splitLines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val body = if (text.endsWith("\n")) text.dropLast(1) else text
        return body.split('\n').map { it.removeSuffix("\r") }
    }

    fun diff(left: String, right: String, ignoreWhitespace: Boolean = false): Result =
        diffLines(splitLines(left), splitLines(right), ignoreWhitespace)

    fun diffLines(a: List<String>, b: List<String>, ignoreWhitespace: Boolean = false): Result {
        // Intern lines as ints so comparisons are cheap.
        val ids = HashMap<String, Int>()
        fun key(s: String) = if (ignoreWhitespace) s.replace(Regex("\\s+"), " ").trim() else s
        val x = IntArray(a.size) { ids.getOrPut(key(a[it])) { ids.size } }
        val y = IntArray(b.size) { ids.getOrPut(key(b[it])) { ids.size } }

        var pre = 0
        while (pre < x.size && pre < y.size && x[pre] == y[pre]) pre++
        var suf = 0
        while (suf < x.size - pre && suf < y.size - pre && x[x.size - 1 - suf] == y[y.size - 1 - suf]) suf++

        val ops = ArrayList<Op>(maxOf(a.size, b.size) + 16)
        for (i in 0 until pre) ops += Op(Kind.EQUAL, i, i)
        val midA = x.copyOfRange(pre, x.size - suf)
        val midB = y.copyOfRange(pre, y.size - suf)
        val middle = myers(midA, midB) ?: (
            List(midA.size) { Op(Kind.DELETE, it, -1) } + List(midB.size) { Op(Kind.INSERT, -1, it) }
            )
        for (op in middle) ops += Op(op.kind, if (op.a >= 0) op.a + pre else -1, if (op.b >= 0) op.b + pre else -1)
        for (i in 0 until suf) ops += Op(Kind.EQUAL, x.size - suf + i, y.size - suf + i)
        return Result(a, b, ops)
    }

    private fun myers(a: IntArray, b: IntArray): List<Op>? {
        val n = a.size
        val m = b.size
        if (n == 0) return List(m) { Op(Kind.INSERT, -1, it) }
        if (m == 0) return List(n) { Op(Kind.DELETE, it, -1) }
        val max = n + m
        val off = max + 1
        val v = IntArray(2 * max + 3)
        val trace = ArrayList<IntArray>()
        var found = -1
        outer@ for (d in 0..minOf(max, MAX_EDIT_DISTANCE)) {
            // Snapshot of the furthest-reaching paths after d-1 edits, for k in [-d, d].
            trace += v.copyOfRange(off - d, off + d + 1)
            var k = -d
            while (k <= d) {
                var xx = if (k == -d || (k != d && v[off + k - 1] < v[off + k + 1])) v[off + k + 1] else v[off + k - 1] + 1
                var yy = xx - k
                while (xx < n && yy < m && a[xx] == b[yy]) { xx++; yy++ }
                v[off + k] = xx
                if (xx >= n && yy >= m) { found = d; break@outer }
                k += 2
            }
        }
        if (found < 0) return null

        val out = ArrayList<Op>(n + m)
        var xx = n
        var yy = m
        for (d in found downTo 1) {
            val snap = trace[d]
            fun vAt(k: Int) = snap[k + d]
            val k = xx - yy
            val prevK = if (k == -d || (k != d && vAt(k - 1) < vAt(k + 1))) k + 1 else k - 1
            val prevX = vAt(prevK)
            val prevY = prevX - prevK
            while (xx > prevX && yy > prevY) { out += Op(Kind.EQUAL, xx - 1, yy - 1); xx--; yy-- }
            if (xx == prevX) out += Op(Kind.INSERT, -1, yy - 1) else out += Op(Kind.DELETE, xx - 1, -1)
            xx = prevX
            yy = prevY
        }
        while (xx > 0 && yy > 0) { out += Op(Kind.EQUAL, xx - 1, yy - 1); xx--; yy-- }
        out.reverse()
        return out
    }

    /** Standard unified diff (`diff -u`) with [context] lines around each change. */
    fun unified(r: Result, leftName: String, rightName: String, context: Int = 3): String {
        if (r.identical) return ""
        val sb = StringBuilder("--- a/$leftName\n+++ b/$rightName\n")
        val ops = r.ops
        var i = 0
        while (i < ops.size) {
            if (ops[i].kind == Kind.EQUAL) { i++; continue }
            // Grow the hunk while changes are within 2*context of each other.
            val start = (i - context).coerceAtLeast(0)
            var end = i
            var lastChange = i
            while (end < ops.size) {
                if (ops[end].kind != Kind.EQUAL) lastChange = end
                else if (end - lastChange > 2 * context) break
                end++
            }
            end = minOf(ops.size, lastChange + context + 1)
            val hunk = ops.subList(start, end)
            val aStart = hunk.firstOrNull { it.a >= 0 }?.a ?: (r.ops.take(start).lastOrNull { it.a >= 0 }?.a?.plus(1) ?: 0)
            val bStart = hunk.firstOrNull { it.b >= 0 }?.b ?: (r.ops.take(start).lastOrNull { it.b >= 0 }?.b?.plus(1) ?: 0)
            val aLen = hunk.count { it.kind != Kind.INSERT }
            val bLen = hunk.count { it.kind != Kind.DELETE }
            sb.append("@@ -").append(range(aStart, aLen)).append(" +").append(range(bStart, bLen)).append(" @@\n")
            for (op in hunk) when (op.kind) {
                Kind.EQUAL -> sb.append(' ').append(r.left[op.a]).append('\n')
                Kind.DELETE -> sb.append('-').append(r.left[op.a]).append('\n')
                Kind.INSERT -> sb.append('+').append(r.right[op.b]).append('\n')
            }
            i = end
        }
        return sb.toString()
    }

    private fun range(start: Int, len: Int) = when (len) {
        0 -> "$start,0"
        1 -> "${start + 1}"
        else -> "${start + 1},$len"
    }

    /** A row of the side-by-side view: either side may be empty. */
    data class Row(val a: Int, val b: Int, val kind: Kind?)

    /** Pairs deletions with the insertions that follow them so changed lines sit side by side. */
    fun rows(r: Result): List<Row> {
        val out = ArrayList<Row>()
        var i = 0
        val ops = r.ops
        while (i < ops.size) {
            val op = ops[i]
            if (op.kind == Kind.EQUAL) { out += Row(op.a, op.b, Kind.EQUAL); i++; continue }
            val dels = ArrayList<Int>()
            val ins = ArrayList<Int>()
            while (i < ops.size && ops[i].kind != Kind.EQUAL) {
                if (ops[i].kind == Kind.DELETE) dels += ops[i].a else ins += ops[i].b
                i++
            }
            for (j in 0 until maxOf(dels.size, ins.size)) {
                val a = dels.getOrElse(j) { -1 }
                val b = ins.getOrElse(j) { -1 }
                out += Row(a, b, if (a >= 0 && b >= 0) null else if (a >= 0) Kind.DELETE else Kind.INSERT)
            }
        }
        return out
    }

    /** Common prefix and suffix lengths of two changed lines, for in-line highlighting. */
    fun inlineSpan(a: String, b: String): Pair<Int, Int> {
        var p = 0
        while (p < a.length && p < b.length && a[p] == b[p]) p++
        var s = 0
        while (s < a.length - p && s < b.length - p && a[a.length - 1 - s] == b[b.length - 1 - s]) s++
        return p to s
    }

    /**
     * The comparison as an HTML body fragment: side by side on wide screens, stacked (one
     * column, like a unified diff) on phones. Unchanged runs longer than 2 * [context] lines
     * are folded (when [foldUnchanged]); changed characters are marked inside changed lines.
     */
    fun sideBySideHtml(r: Result, leftName: String, rightName: String, foldUnchanged: Boolean = true, context: Int = 3): String {
        fun esc(s: String) = MarkdownRenderer.escape(s).ifEmpty { "&#8203;" }
        val sb = StringBuilder()
        sb.append("<p class=\"sum\"><b>").append(MarkdownRenderer.escape(leftName)).append("</b> → <b>")
            .append(MarkdownRenderer.escape(rightName)).append("</b><br>")
        if (r.identical) sb.append("The files are identical.</p>")
        else sb.append("<span class=\"del\">−").append(r.removed).append("</span> &nbsp; <span class=\"ins\">+")
            .append(r.added).append("</span> lines</p>")
        val rows = rows(r)
        val near = BooleanArray(rows.size)
        for (i in rows.indices) if (rows[i].kind != Kind.EQUAL) {
            for (j in (i - context).coerceAtLeast(0)..(i + context).coerceAtMost(rows.size - 1)) near[j] = true
        }
        val visible = rows.indices.filter { !foldUnchanged || r.identical || near[it] }

        // Pre-render each row's two sides once, with in-line marks for changed pairs.
        fun sides(row: Row): Pair<String?, String?> {
            val left = if (row.a >= 0) r.left[row.a] else null
            val right = if (row.b >= 0) r.right[row.b] else null
            if (row.kind == null && left != null && right != null) {
                val (p, s) = inlineSpan(left, right)
                fun mark(t: String) = esc(t.substring(0, p)) + "<mark>" + MarkdownRenderer.escape(t.substring(p, t.length - s)) + "</mark>" + esc(t.substring(t.length - s))
                return mark(left) to mark(right)
            }
            return left?.let(::esc) to right?.let(::esc)
        }
        fun fold(n: Int, cols: Int) = "<tr class=\"fold\"><td colspan=\"$cols\">⋯ $n unchanged line${if (n == 1) "" else "s"} ⋯</td></tr>"

        // Side by side.
        sb.append("<table class=\"diff sbs\"><colgroup><col class=\"lnc\"><col><col class=\"lnc\"><col></colgroup>")
        var prev = -1
        for (i in visible) {
            if (i - prev > 1) sb.append(fold(i - prev - 1, 4))
            prev = i
            val row = rows[i]
            val (l, rt) = sides(row)
            val lc = when { l == null -> "gap"; row.kind == Kind.EQUAL -> ""; else -> "del" }
            val rc = when { rt == null -> "gap"; row.kind == Kind.EQUAL -> ""; else -> "ins" }
            sb.append("<tr><td class=\"ln\">").append(if (row.a >= 0) row.a + 1 else "").append("</td><td class=\"").append(lc).append("\">")
                .append(l ?: "").append("</td><td class=\"ln\">").append(if (row.b >= 0) row.b + 1 else "").append("</td><td class=\"")
                .append(rc).append("\">").append(rt ?: "").append("</td></tr>")
        }
        if (rows.size - 1 - prev > 0) sb.append(fold(rows.size - 1 - prev, 4))
        sb.append("</table>")

        // Stacked.
        sb.append("<table class=\"diff inl\"><colgroup><col class=\"lnc\"><col class=\"lnc\"><col class=\"sg\"><col></colgroup>")
        prev = -1
        fun line(a: Int, b: Int, sign: String, cls: String, html: String) {
            sb.append("<tr><td class=\"ln\">").append(if (a >= 0) a + 1 else "").append("</td><td class=\"ln\">").append(if (b >= 0) b + 1 else "")
                .append("</td><td class=\"sg ").append(cls).append("\">").append(sign).append("</td><td class=\"").append(cls).append("\">")
                .append(html).append("</td></tr>")
        }
        for (i in visible) {
            if (i - prev > 1) sb.append(fold(i - prev - 1, 4))
            prev = i
            val row = rows[i]
            val (l, rt) = sides(row)
            if (row.kind == Kind.EQUAL) line(row.a, row.b, "", "", l ?: "")
            else {
                if (l != null) line(row.a, -1, "−", "del", l)
                if (rt != null) line(-1, row.b, "+", "ins", rt)
            }
        }
        if (rows.size - 1 - prev > 0) sb.append(fold(rows.size - 1 - prev, 4))
        sb.append("</table>")
        return sb.toString()
    }

    const val CSS = "table.diff{border-collapse:collapse;width:100%;font:12px/1.45 monospace;table-layout:fixed;display:table;border:0}" +
        "col.lnc{width:2.6em} col.sg{width:1.3em} table.inl{display:none}" +
        "@media (max-width:640px){table.sbs{display:none} table.inl{display:table}}" +
        "table.diff td{border:0;padding:0 6px;white-space:pre-wrap;word-break:break-all;vertical-align:top}" +
        "td.ln{text-align:right;opacity:.55;user-select:none;padding:0 4px} td.sg{text-align:center;padding:0}" +
        "td.del{background:rgba(255,61,154,.18)} td.ins{background:rgba(0,229,255,.16)}" +
        "td.gap{background:repeating-linear-gradient(45deg,transparent,transparent 4px,rgba(128,128,128,.12) 4px,rgba(128,128,128,.12) 8px)}" +
        "td.del mark{background:rgba(255,61,154,.45);color:inherit} td.ins mark{background:rgba(0,229,255,.42);color:inherit}" +
        "tr.fold td{text-align:center;opacity:.6;padding:4px} .sum{font-size:14px} .del{color:#FF3D9A} .ins{color:#00B8D4}"
}
