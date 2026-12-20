package org.vortexnotepad.app.editor

import android.os.SystemClock
import android.text.Editable

/**
 * Per-document undo/redo history. Consecutive keystrokes are coalesced into a single step
 * (including IME "composing" replacements), and a newline starts a new step.
 */
class EditHistory(private val maxSteps: Int = 1000) {
    private class Edit(var start: Int, var before: String, var after: String, var time: Long)

    private val undoStack = ArrayDeque<Edit>()
    private val redoStack = ArrayDeque<Edit>()

    /** True while undo/redo is modifying the text, so the resulting change isn't recorded. */
    var applying = false
        private set

    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    fun record(start: Int, before: String, after: String) {
        if (applying || (before.isEmpty() && after.isEmpty()) || before == after) return
        redoStack.clear()
        val now = SystemClock.uptimeMillis()
        val last = undoStack.lastOrNull()
        if (last != null && now - last.time < 1500 && '\n' !in after && before.length <= 64) {
            val lastEnd = last.start + last.after.length
            // Typing / composing inside the region the previous step produced.
            if (start >= last.start && start + before.length <= lastEnd) {
                val rel = start - last.start
                last.after = last.after.substring(0, rel) + after + last.after.substring(rel + before.length)
                last.time = now
                return
            }
            // Backspacing just before the previous step's region.
            if (after.isEmpty() && start + before.length == last.start && last.after.isEmpty()) {
                last.start = start
                last.before = before + last.before
                last.time = now
                return
            }
        }
        undoStack.addLast(Edit(start, before, after, now))
        while (undoStack.size > maxSteps) undoStack.removeFirst()
    }

    /** Applies one undo step; returns the caret position to restore, or -1 if nothing to undo. */
    fun undo(text: Editable): Int {
        val e = undoStack.removeLastOrNull() ?: return -1
        apply(text, e.start, e.after.length, e.before)
        redoStack.addLast(e)
        return e.start + e.before.length
    }

    fun redo(text: Editable): Int {
        val e = redoStack.removeLastOrNull() ?: return -1
        apply(text, e.start, e.before.length, e.after)
        e.time = 0 // never merge new typing into a redone step
        undoStack.addLast(e)
        return e.start + e.after.length
    }

    private fun apply(text: Editable, start: Int, len: Int, replacement: String) {
        applying = true
        try {
            val s = start.coerceIn(0, text.length)
            text.replace(s, (s + len).coerceAtMost(text.length), replacement)
        } finally {
            applying = false
        }
    }
}
