package org.vortexnotepad.app.model

import android.net.Uri
import org.vortexnotepad.app.editor.EditHistory
import org.vortexnotepad.app.editor.Language
import org.vortexnotepad.app.io.Eol
import org.vortexnotepad.app.io.TextEncoding

/** One open tab. While a document is the active tab, the editor owns its live text. */
class Document(
    val id: Long,
    var name: String,
    var uri: Uri?,
    var text: String,
    var language: Language,
    var encoding: TextEncoding = TextEncoding.UTF8,
    var eol: Eol = Eol.LF,
    var dirty: Boolean = false,
    var selStart: Int = 0,
    var selEnd: Int = 0,
    var scrollY: Int = 0,
) {
    val history = EditHistory()
    val isUntitled get() = uri == null
}
