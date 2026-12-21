package org.vortexnotepad.app

import android.text.SpannableStringBuilder
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.vortexnotepad.app.editor.EditHistory

@RunWith(RobolectricTestRunner::class)
class EditHistoryTest {

    @Test fun typingCoalescesAndUndoRedoRoundTrips() {
        val h = EditHistory()
        val text = SpannableStringBuilder("")
        for ((i, c) in "hello".withIndex()) { text.insert(i, c.toString()); h.record(i, "", c.toString()) }
        text.insert(5, "\n"); h.record(5, "", "\n")
        assertEquals("hello\n", text.toString())

        h.undo(text)
        assertEquals("hello", text.toString())
        h.undo(text) // whole word in one step
        assertEquals("", text.toString())
        h.redo(text)
        assertEquals("hello", text.toString())
        h.redo(text)
        assertEquals("hello\n", text.toString())
    }

    @Test fun backspacesCoalesce() {
        val h = EditHistory()
        val text = SpannableStringBuilder("abc")
        text.delete(2, 3); h.record(2, "c", "")
        text.delete(1, 2); h.record(1, "b", "")
        h.undo(text)
        assertEquals("abc", text.toString())
    }
}
