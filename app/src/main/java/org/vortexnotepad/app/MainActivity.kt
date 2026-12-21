package org.vortexnotepad.app

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.Formatter
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.vortexnotepad.app.editor.CodeEditText
import org.vortexnotepad.app.editor.CodeSymbol
import org.vortexnotepad.app.editor.EditOps
import org.vortexnotepad.app.editor.SymbolKind
import org.vortexnotepad.app.editor.SymbolScanner
import org.vortexnotepad.app.editor.TextEdit
import org.vortexnotepad.app.plugins.OpenDocument
import org.vortexnotepad.app.plugins.builtin.MorePlugins
import org.vortexnotepad.app.editor.EditorScheme
import org.vortexnotepad.app.plugins.PluginCommand
import org.vortexnotepad.app.plugins.PluginHost
import org.vortexnotepad.app.plugins.PluginRegistry
import org.vortexnotepad.app.plugins.Snippet
import org.vortexnotepad.app.ui.HtmlViewerActivity
import org.vortexnotepad.app.ui.PluginManagerActivity
import org.vortexnotepad.app.ui.applyVortexInsets
import org.vortexnotepad.theme.VortexPalette
import org.vortexnotepad.theme.VortexTheme
import org.vortexnotepad.theme.VortexVariant
import org.vortexnotepad.app.editor.Highlighter
import org.vortexnotepad.app.editor.Languages
import org.vortexnotepad.app.editor.Token
import org.vortexnotepad.app.io.Eol
import org.vortexnotepad.app.io.TextCodec
import org.vortexnotepad.app.io.TextEncoding
import org.vortexnotepad.app.model.Document
import org.vortexnotepad.app.model.SessionStore
import java.text.NumberFormat

class MainActivity : AppCompatActivity() {

    companion object {
        private const val MAX_FILE_BYTES = 8L * 1024 * 1024
        private const val DEFAULT_TEXT_SP = 14f
        private const val LANG_ID_BASE = 10_000
        private const val ENC_ID_BASE = 20_000
        private const val SCHEME_ID_BASE = 30_000
        private const val INDENT = "    "
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var session: SessionStore
    private lateinit var toolbar: MaterialToolbar
    private lateinit var tabs: TabLayout
    private lateinit var editor: CodeEditText
    private lateinit var statusLeft: TextView
    private lateinit var statusRight: TextView
    private lateinit var findBar: View
    private lateinit var findInput: EditText
    private lateinit var replaceInput: EditText
    private lateinit var optCase: Chip
    private lateinit var optWord: Chip
    private lateinit var optRegex: Chip
    private lateinit var highlighter: Highlighter
    private lateinit var registry: PluginRegistry
    private lateinit var scheme: EditorScheme
    private var registryVersion = -1

    private val docs = mutableListOf<Document>()
    private var current: Document? = null
    private var loading = false
    private var selectingTab = false
    private var pendingBefore = ""
    private var autoIndentAt = -1
    private var autoClose = true
    /** Offset of the closing bracket/quote we inserted automatically, or -1. */
    private var pendingCloser = -1
    /** Work decided in onTextChanged and done in afterTextChanged (auto-close / overtype). */
    private var autoAction: ((Editable) -> Unit)? = null
    private var internalEdit = false
    private var printWebView: android.webkit.WebView? = null
    private var afterSave: (() -> Unit)? = null
    private var saveAsTarget: Document? = null
    private val numberFormat = NumberFormat.getIntegerInstance()

    // ---- Storage Access Framework ----------------------------------------------------------
    private val openLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { openUri(it, persist = true) }
    }

    private val createLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val doc = saveAsTarget
        saveAsTarget = null
        if (uri == null || doc == null) { afterSave = null; return@registerForActivityResult }
        takePermission(uri)
        doc.uri = uri
        doc.name = displayName(uri) ?: doc.name
        rememberRecent(uri, doc.name)
        if (doc.language == Languages.PLAIN) {
            doc.language = Languages.forFileName(doc.name)
            if (doc === current) highlighter.language = doc.language
        }
        writeDocument(doc)
    }

    // ---- Lifecycle -------------------------------------------------------------------------
    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("vortex", MODE_PRIVATE)
        VortexTheme.applyBeforeCreate(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        session = SessionStore(this)
        // Plugins first: restored tabs may use plugin-provided languages.
        registry = PluginRegistry.get(this)
        registryVersion = registry.version

        toolbar = findViewById(R.id.toolbar)
        tabs = findViewById(R.id.tabs)
        editor = findViewById(R.id.editor)
        statusLeft = findViewById(R.id.status_left)
        statusRight = findViewById(R.id.status_right)
        findBar = findViewById(R.id.find_bar)
        findInput = findViewById(R.id.find_input)
        replaceInput = findViewById(R.id.replace_input)
        optCase = findViewById(R.id.opt_case)
        optWord = findViewById(R.id.opt_word)
        optRegex = findViewById(R.id.opt_regex)
        setSupportActionBar(toolbar)

        applyInsets()
        setupEditor()
        setupFindBar()
        setupTabs()
        setupKeyBar()

        val restored = session.load()
        if (restored != null && restored.docs.isNotEmpty()) {
            docs += restored.docs
            docs.forEach { addTab(it) }
            selectDoc(docs[restored.activeIndex])
        } else {
            newDocument()
        }
        handleIntent(intent)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (findBar.visibility == View.VISIBLE) hideFindBar()
                else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (registry.version != registryVersion) refreshPlugins()
    }

    override fun onPause() {
        super.onPause()
        persistSession()
    }

    override fun onDestroy() {
        highlighter.release()
        super.onDestroy()
    }

    private fun applyInsets() = applyVortexInsets(findViewById(R.id.root), findViewById(R.id.top_bar))

    private fun persistSession() {
        captureEditorState()
        runCatching { session.save(docs, docs.indexOf(current).coerceAtLeast(0)) }
    }

    // ---- Editor ----------------------------------------------------------------------------
    private fun setupEditor() {
        editor.setTextSizeSp(prefs.getFloat("textSize", DEFAULT_TEXT_SP))
        editor.wordWrap = prefs.getBoolean("wordWrap", false)
        editor.showLineNumbers = prefs.getBoolean("lineNumbers", true)
        autoClose = prefs.getBoolean("autoClose", true)
        editor.onZoomChanged = { sp -> prefs.edit().putFloat("textSize", sp).apply() }
        editor.onCaretChanged = { _, _ -> updateStatus() }

        applyEditorScheme(rescan = false)
        highlighter = Highlighter(editor) { scheme.color(it) }
        editor.onViewportChanged = { highlighter.onViewportChanged() }

        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                if (!loading) pendingBefore = s.subSequence(start, start + count).toString()
            }

            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (loading) return
                val doc = current ?: return
                val inserted = s.subSequence(start, start + count).toString()
                doc.history.record(start, pendingBefore, inserted)
                val user = !doc.history.applying && !internalEdit
                autoIndentAt = if (user && inserted == "\n" && pendingBefore.isEmpty()) start + 1 else -1
                if (user) planAutoClose(s, start, before, count) else if (!internalEdit) pendingCloser = -1
                if (!doc.dirty) { doc.dirty = true; refreshTab(doc) }
            }

            override fun afterTextChanged(s: Editable) {
                if (loading) return
                highlighter.onTextEdited()
                val at = autoIndentAt
                autoIndentAt = -1
                autoAction?.let { action ->
                    autoAction = null
                    internalEdit = true
                    try { action(s) } finally { internalEdit = false }
                }
                if (at > 0 && at <= s.length) {
                    pendingCloser = -1
                    internalEdit = true
                    try { autoIndent(s, at) } finally { internalEdit = false }
                }
                updateStatus()
            }
        })
    }

    /**
     * Auto-closing brackets and quotes: typing `(` adds `)`, typing `)` right before an
     * auto-inserted `)` steps over it, and Backspace on an empty pair removes both.
     */
    private fun planAutoClose(s: CharSequence, start: Int, before: Int, count: Int) {
        val prevCloser = pendingCloser
        pendingCloser = -1
        if (!autoClose) return
        // A single typed character (possibly committed over an IME composition of the same prefix).
        if (count == before + 1 && s.subSequence(start, start + before).toString() == pendingBefore) {
            val at = start + count - 1
            val c = s[at]
            if (c in EditOps.CLOSERS && prevCloser == at && at + 1 < s.length && s[at + 1] == c) {
                autoAction = { t -> t.delete(at + 1, at + 2) }
                return
            }
            val closer = EditOps.autoCloser(c, if (at > 0) s[at - 1] else null, if (at + 1 < s.length) s[at + 1] else null)
            if (closer != null) {
                autoAction = { t ->
                    t.insert(at + 1, closer.toString())
                    editor.setSelection(at + 1)
                    pendingCloser = at + 1
                }
                return
            }
            if (prevCloser >= at) pendingCloser = prevCloser + 1 // typing inside the pair
            return
        }
        // Backspace on the opening half of an empty auto-closed pair.
        if (before == 1 && count == 0 && prevCloser == start + 1 && start < s.length) {
            val opener = pendingBefore.firstOrNull()
            if (opener != null && EditOps.autoCloser(opener, null, null) == s[start]) {
                autoAction = { t -> t.delete(start, start + 1) }
            }
        }
    }

    /** Copies the previous line's indentation; adds a level after `{`, `[`, `(` (and `:` in Python). */
    private fun autoIndent(s: Editable, at: Int) {
        var ls = at - 1
        while (ls > 0 && s[ls - 1] != '\n') ls--
        var le = ls
        while (le < at - 1 && (s[le] == ' ' || s[le] == '\t')) le++
        val ws = s.subSequence(ls, le).toString()
        val prev = if (at >= 2) s[at - 2] else '\n'
        val next = if (at < s.length) s[at] else '\n'
        val opens = prev == '{' || prev == '[' || prev == '(' || (prev == ':' && current?.language?.id == Languages.PYTHON.id)
        when {
            opens && EditOps.autoCloser(prev, null, null) == next -> {
                s.insert(at, ws + INDENT + "\n" + ws)
                editor.setSelection(at + ws.length + INDENT.length)
            }
            opens -> s.insert(at, ws + INDENT)
            ws.isNotEmpty() -> s.insert(at, ws)
        }
    }

    /** Editor colors: the active Vortex theme, or a plugin-provided scheme layered on top of it. */
    private fun applyEditorScheme(rescan: Boolean = true) {
        val base = EditorScheme.fromPalette(getString(R.string.editor_colors_theme), VortexPalette.from(this))
        val chosen = prefs.getString("editorScheme", "").orEmpty()
        scheme = registry.schemes().firstOrNull { it.name == chosen }?.resolve(base) ?: base
        editor.applyScheme(scheme)
        if (rescan) highlighter.rescanNow()
    }

    private fun captureEditorState() {
        val doc = current ?: return
        doc.text = editor.text?.toString() ?: ""
        doc.selStart = editor.selectionStart.coerceAtLeast(0)
        doc.selEnd = editor.selectionEnd.coerceAtLeast(0)
        doc.scrollY = editor.scrollY
    }

    private fun loadIntoEditor(doc: Document) {
        pendingCloser = -1
        autoAction = null
        loading = true
        editor.setText(doc.text)
        loading = false
        val len = editor.text?.length ?: 0
        editor.setSelection(doc.selStart.coerceIn(0, len), doc.selEnd.coerceIn(0, len))
        val y = doc.scrollY
        editor.post { editor.scrollTo(0, y); highlighter.onViewportChanged() }
        highlighter.language = doc.language
        if (doc.text.length > Highlighter.MAX_CHARS && doc.language.pattern != null) toast(getString(R.string.highlight_disabled))
        updateStatus()
        invalidateOptionsMenu()
    }

    private fun updateStatus() {
        val doc = current ?: return
        val text = editor.text ?: return
        val caret = editor.selectionEnd.coerceAtLeast(0)
        val line = editor.logicalLineOf(caret) + 1
        var ls = caret
        while (ls > 0 && text[ls - 1] != '\n') ls--
        val col = caret - ls + 1
        val sel = kotlin.math.abs(editor.selectionEnd - editor.selectionStart)
        val left = StringBuilder("Ln $line, Col $col")
        if (sel > 0) left.append("  ·  Sel ").append(numberFormat.format(sel))
        else left.append("  ·  ").append(numberFormat.format(editor.logicalLineCount)).append(" lines")
        statusLeft.text = left
        val eol = when (doc.eol) { Eol.CRLF -> "CRLF"; Eol.LF -> "LF"; Eol.CR -> "CR" }
        statusRight.text = "${doc.language.displayName}  ·  ${doc.encoding.label}  ·  $eol"
    }

    // ---- Tabs ------------------------------------------------------------------------------
    private fun setupTabs() {
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                if (!selectingTab) (tab.tag as? Document)?.let { switchTo(it) }
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
    }

    private fun addTab(doc: Document) {
        val view = LayoutInflater.from(this).inflate(R.layout.tab_item, tabs, false)
        view.findViewById<ImageView>(R.id.tab_close).setOnClickListener { closeDocument(doc) }
        val tab = tabs.newTab().setCustomView(view).setTag(doc)
        selectingTab = true
        tabs.addTab(tab, false)
        selectingTab = false
        refreshTab(doc)
    }

    private fun tabFor(doc: Document): TabLayout.Tab? =
        (0 until tabs.tabCount).map { tabs.getTabAt(it)!! }.firstOrNull { it.tag === doc }

    private fun refreshTab(doc: Document) {
        val tab = tabFor(doc) ?: return
        val title = tab.customView?.findViewById<TextView>(R.id.tab_title) ?: return
        title.text = if (doc.dirty) "● ${doc.name}" else doc.name
        title.setTextColor(if (doc.dirty) ContextCompat.getColor(this, org.vortexnotepad.theme.R.color.vortex_cyan) else 0xFFFFFFFF.toInt())
    }

    private fun selectDoc(doc: Document) {
        switchTo(doc)
        selectingTab = true
        tabFor(doc)?.select()
        selectingTab = false
    }

    private fun switchTo(doc: Document) {
        if (doc === current) return
        captureEditorState()
        current = doc
        loadIntoEditor(doc)
    }

    private fun nextUntitledName(): String {
        val used = docs.filter { it.isUntitled }.map { it.name }.toSet()
        var n = 1
        while (getString(R.string.untitled, n) in used) n++
        return getString(R.string.untitled, n)
    }

    private fun newDocument(text: String = "", name: String = nextUntitledName()): Document {
        val doc = Document(
            id = System.nanoTime(),
            name = name,
            uri = null,
            text = text,
            language = Languages.PLAIN,
            dirty = text.isNotEmpty(),
        )
        docs += doc
        addTab(doc)
        selectDoc(doc)
        return doc
    }

    private fun closeDocument(doc: Document, onClosed: (() -> Unit)? = null) {
        if (doc === current) captureEditorState()
        if (doc.dirty && (doc.text.isNotEmpty() || !doc.isUntitled)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.save_changes_title)
                .setMessage(getString(R.string.save_changes_msg, doc.name))
                .setPositiveButton(R.string.save) { _, _ ->
                    saveDocument(doc) { removeDocument(doc); onClosed?.invoke() }
                }
                .setNegativeButton(R.string.dont_save) { _, _ -> removeDocument(doc); onClosed?.invoke() }
                .setNeutralButton(R.string.cancel, null)
                .show()
        } else {
            removeDocument(doc)
            onClosed?.invoke()
        }
    }

    private fun removeDocument(doc: Document) {
        val idx = docs.indexOf(doc)
        if (idx < 0) return
        val wasCurrent = doc === current
        docs.removeAt(idx)
        tabFor(doc)?.let { selectingTab = true; tabs.removeTab(it); selectingTab = false }
        if (wasCurrent) current = null
        if (docs.isEmpty()) newDocument()
        else if (wasCurrent) selectDoc(docs[idx.coerceAtMost(docs.size - 1)])
        persistSession()
    }

    private fun closeAll() {
        val first = docs.firstOrNull() ?: return
        closeDocument(first) {
            if (docs.size > 1 || docs.first().dirty || !docs.first().isUntitled) closeAll()
        }
    }

    // ---- Opening ---------------------------------------------------------------------------
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data?.let { openUri(it, persist = false) }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { shared ->
                newDocument(TextCodec.normalize(shared))
            }
        }
        intent.action = null // don't re-handle on recreation
    }

    private fun openUri(uri: Uri, persist: Boolean) {
        docs.firstOrNull { it.uri == uri }?.let { selectDoc(it); return }
        if (persist) takePermission(uri)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val size = contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
                    } ?: -1L
                    if (size > MAX_FILE_BYTES) error(getString(R.string.file_too_large, Formatter.formatShortFileSize(this@MainActivity, size)))
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("no data")
                    if (bytes.size > MAX_FILE_BYTES) error(getString(R.string.file_too_large, Formatter.formatShortFileSize(this@MainActivity, bytes.size.toLong())))
                    TextCodec.decode(bytes) to (displayName(uri) ?: uri.lastPathSegment ?: "file")
                }
            }
            result.onSuccess { (decoded, name) ->
                // Replace a pristine "new 1" tab, as Notepad++ does.
                val pristine = current?.takeIf { docs.size == 1 && it.isUntitled && !it.dirty && (editor.text?.isEmpty() != false) }
                val doc = Document(
                    id = System.nanoTime(),
                    name = name,
                    uri = uri,
                    text = decoded.text,
                    language = Languages.forFileName(name),
                    encoding = decoded.encoding,
                    eol = decoded.eol,
                )
                docs += doc
                addTab(doc)
                selectDoc(doc)
                pristine?.let { removeDocument(it) }
                rememberRecent(uri, name)
            }.onFailure { toast(getString(R.string.open_failed, it.message ?: it.javaClass.simpleName)) }
        }
    }

    private fun takePermission(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    // ---- Saving ----------------------------------------------------------------------------
    private fun saveDocument(doc: Document, then: (() -> Unit)? = null) {
        if (doc === current) captureEditorState()
        afterSave = then
        if (doc.uri == null) saveAs(doc) else writeDocument(doc)
    }

    private fun saveAs(doc: Document) {
        if (doc === current) captureEditorState()
        saveAsTarget = doc
        val suggested = if (doc.isUntitled && '.' !in doc.name) {
            doc.name + (doc.language.extensions.firstOrNull()?.let { ".$it" } ?: ".txt")
        } else doc.name
        createLauncher.launch(suggested)
    }

    private fun writeDocument(doc: Document) {
        val uri = doc.uri ?: return
        val bytes = TextCodec.encode(doc.text, doc.encoding, doc.eol)
        val savedText = doc.text
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val out = runCatching { contentResolver.openOutputStream(uri, "wt") }.getOrNull()
                        ?: contentResolver.openOutputStream(uri, "w")
                        ?: error("cannot write")
                    out.use { it.write(bytes) }
                }
            }
            result.onSuccess {
                val live = if (doc === current) editor.text?.toString() else doc.text
                doc.dirty = live != savedText
                refreshTab(doc)
                updateStatus()
                toast(getString(R.string.saved, doc.name))
                afterSave?.also { afterSave = null }?.invoke()
            }.onFailure {
                afterSave = null
                toast(getString(R.string.save_failed, it.message ?: it.javaClass.simpleName))
            }
        }
    }

    private fun saveAll() {
        captureEditorState()
        docs.filter { it.dirty && it.uri != null }.forEach { writeDocument(it) }
        docs.firstOrNull { it.dirty && it.uri == null }?.let { selectDoc(it); saveAs(it) }
    }

    // ---- Coding key bar ----------------------------------------------------------------------
    /** Keys that phone keyboards bury: undo/redo, Tab and common code punctuation. */
    private fun setupKeyBar() {
        val bar = findViewById<android.widget.LinearLayout>(R.id.key_bar)
        bar.removeAllViews()
        val accent = com.google.android.material.color.MaterialColors.getColor(bar, androidx.appcompat.R.attr.colorPrimary)
        val pad = (12 * resources.displayMetrics.density).toInt()
        fun button(label: String?, icon: Int?, desc: String, onClick: () -> Unit) {
            val b = com.google.android.material.button.MaterialButton(
                this, null, com.google.android.material.R.attr.borderlessButtonStyle,
            ).apply {
                if (label != null) text = label
                if (icon != null) {
                    setIconResource(icon)
                    iconTint = android.content.res.ColorStateList.valueOf(accent)
                    iconPadding = 0
                }
                isAllCaps = false
                minWidth = 0
                minimumWidth = 0
                insetTop = 0
                insetBottom = 0
                setPadding(pad, 0, pad, 0)
                setTextColor(accent)
                typeface = android.graphics.Typeface.MONOSPACE
                textSize = 16f
                contentDescription = desc
                isFocusable = false // keep focus (and the keyboard) on the editor
                setOnClickListener { onClick() }
            }
            bar.addView(b, android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            ))
        }
        button(null, R.drawable.ic_undo, getString(R.string.action_undo)) { undo() }
        button(null, R.drawable.ic_redo, getString(R.string.action_redo)) { redo() }
        button("⇥", null, "Tab") { indent(outdent = false) }
        val symbols = listOf("{", "}", "(", ")", "[", "]", ";", "\"", "'", "<", ">", "=", "/", "\\", "|", "&", "!", "#", "$", "_", ":", "*", "+", "-", "`", "~", "%", "^", "@", "?", ",", ".")
        val pluginKeys = registry.enabled().flatMap { it.keys }.distinct().filter { it !in symbols }
        for (sym in pluginKeys + symbols) {
            button(sym, null, sym) { insertAtCaret(sym) }
        }
        button(null, R.drawable.ic_extension, getString(R.string.menu_plugins)) { showPluginsSheet() }
    }

    private fun insertAtCaret(s: String) {
        val t = editor.text ?: return
        val a = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        val b = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        t.replace(a, b, s)
        editor.setSelection(a + s.length)
    }

    // ---- Find / replace --------------------------------------------------------------------
    private fun setupFindBar() {
        findViewById<ImageButton>(R.id.find_next).setOnClickListener { find(forward = true) }
        findViewById<ImageButton>(R.id.find_prev).setOnClickListener { find(forward = false) }
        findViewById<ImageButton>(R.id.find_close).setOnClickListener { hideFindBar() }
        findViewById<View>(R.id.replace_one).setOnClickListener { replaceOne() }
        findViewById<View>(R.id.replace_all).setOnClickListener { replaceAll() }
        findViewById<View>(R.id.find_all).setOnClickListener { findAll() }
        findInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { find(true); true } else false
        }
    }

    private fun showFindBar() {
        findBar.visibility = View.VISIBLE
        val sel = selectedText()
        if (sel.isNotEmpty() && '\n' !in sel) findInput.setText(sel)
        findInput.requestFocus()
        findInput.selectAll()
        getSystemService(InputMethodManager::class.java)?.showSoftInput(findInput, 0)
    }

    private fun hideFindBar() {
        findBar.visibility = View.GONE
        editor.requestFocus()
    }

    private fun selectedText(): String {
        val t = editor.text ?: return ""
        val a = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        val b = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        return t.substring(a, b)
    }

    private fun buildRegex(): Regex? {
        val query = findInput.text.toString()
        if (query.isEmpty()) return null
        var pattern = if (optRegex.isChecked) query else Regex.escape(query)
        if (optWord.isChecked) pattern = "\\b(?:$pattern)\\b"
        val options = buildSet {
            add(RegexOption.MULTILINE)
            if (!optCase.isChecked) add(RegexOption.IGNORE_CASE)
        }
        return try { Regex(pattern, options) } catch (e: Exception) { toast(getString(R.string.bad_regex)); null }
    }

    private fun find(forward: Boolean): Boolean {
        val re = buildRegex() ?: return false
        val text = editor.text?.toString() ?: return false
        val selA = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        val selB = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        val match = if (forward) {
            re.findAll(text, selB).firstOrNull { it.value.isNotEmpty() }
                ?: re.findAll(text, 0).firstOrNull { it.value.isNotEmpty() }
        } else {
            re.findAll(text).filter { it.value.isNotEmpty() && it.range.first < selA }.lastOrNull()
                ?: re.findAll(text).filter { it.value.isNotEmpty() }.lastOrNull()
        }
        if (match == null) {
            toast(getString(R.string.not_found, findInput.text))
            return false
        }
        editor.requestFocus()
        editor.setSelection(match.range.first, match.range.last + 1)
        editor.post { editor.bringPointIntoView(match.range.last + 1) }
        return true
    }

    private fun replacementFor(re: Regex, input: String): String {
        val repl = replaceInput.text.toString()
        return if (optRegex.isChecked) re.replace(input, repl.replace("\\n", "\n").replace("\\t", "\t"))
        else repl
    }

    private fun replaceOne() {
        val re = buildRegex() ?: return
        val t = editor.text ?: return
        val sel = selectedText()
        if (sel.isNotEmpty() && re.matches(sel)) {
            val a = minOf(editor.selectionStart, editor.selectionEnd)
            val b = maxOf(editor.selectionStart, editor.selectionEnd)
            val r = replacementFor(re, sel)
            t.replace(a, b, r)
            editor.setSelection(a + r.length)
        }
        find(forward = true)
    }

    private fun replaceAll() {
        val re = buildRegex() ?: return
        val t = editor.text ?: return
        val source = t.toString()
        val count = re.findAll(source).count { it.value.isNotEmpty() }
        if (count == 0) { toast(getString(R.string.not_found, findInput.text)); return }
        val result = if (optRegex.isChecked) {
            re.replace(source, replaceInput.text.toString().replace("\\n", "\n").replace("\\t", "\t"))
        } else {
            re.replace(source, Regex.escapeReplacement(replaceInput.text.toString()))
        }
        replaceWhole(result)
        toast(getString(R.string.replaced_count, count))
    }

    /** Replaces the full text as one undoable step, keeping the caret roughly in place. */
    private fun replaceWhole(newText: String) {
        val t = editor.text ?: return
        if (t.toString() == newText) return
        val caret = editor.selectionEnd.coerceAtMost(newText.length)
        t.replace(0, t.length, newText)
        editor.setSelection(caret.coerceIn(0, newText.length))
    }

    // ---- Edit commands ---------------------------------------------------------------------
    private fun undo() {
        val doc = current ?: return
        val t = editor.text ?: return
        val pos = doc.history.undo(t)
        if (pos >= 0) editor.setSelection(pos.coerceIn(0, t.length))
    }

    private fun redo() {
        val doc = current ?: return
        val t = editor.text ?: return
        val pos = doc.history.redo(t)
        if (pos >= 0) editor.setSelection(pos.coerceIn(0, t.length))
    }

    private fun lineBounds(t: CharSequence, from: Int, to: Int): Pair<Int, Int> {
        var s = from.coerceIn(0, t.length)
        while (s > 0 && t[s - 1] != '\n') s--
        var e = to.coerceIn(0, t.length)
        while (e < t.length && t[e] != '\n') e++
        return s to e
    }

    private fun duplicateLine() {
        val t = editor.text ?: return
        val (s, e) = lineBounds(t, editor.selectionStart, editor.selectionEnd)
        val line = t.substring(s, e)
        t.insert(e, "\n" + line)
    }

    private fun deleteLine() {
        val t = editor.text ?: return
        val (s, e) = lineBounds(t, editor.selectionStart, editor.selectionEnd)
        when {
            e < t.length -> t.delete(s, e + 1)
            s > 0 -> t.delete(s - 1, e)
            else -> t.delete(s, e)
        }
    }

    private fun transformSelection(f: (String) -> String) {
        val t = editor.text ?: return
        val a = minOf(editor.selectionStart, editor.selectionEnd)
        val b = maxOf(editor.selectionStart, editor.selectionEnd)
        if (a == b) return
        val out = f(t.substring(a, b))
        t.replace(a, b, out)
        editor.setSelection(a, a + out.length)
    }

    private fun applyEdit(e: TextEdit?) {
        e ?: return
        val t = editor.text ?: return
        t.replace(e.start, e.end, e.text)
        editor.setSelection(e.selStart.coerceIn(0, t.length), e.selEnd.coerceIn(0, t.length))
    }

    private fun toggleComment(block: Boolean) {
        val doc = current ?: return
        val text = editor.text?.toString() ?: return
        val lang = doc.language
        val a = editor.selectionStart.coerceAtLeast(0)
        val b = editor.selectionEnd.coerceAtLeast(0)
        val edit = if (block) {
            lang.blockComment?.let { EditOps.toggleBlockComment(text, a, b, it.first, it.second) }
                ?: lang.lineComment?.let { EditOps.toggleLineComment(text, a, b, it) }
        } else EditOps.toggleComment(text, a, b, lang)
        if (edit == null) toast(getString(R.string.no_comment_syntax, lang.displayName)) else applyEdit(edit)
    }

    private fun moveLines(up: Boolean) {
        val text = editor.text?.toString() ?: return
        applyEdit(EditOps.moveLines(text, editor.selectionStart.coerceAtLeast(0), editor.selectionEnd.coerceAtLeast(0), up))
    }

    // ---- Lists (Function List, Find All) -------------------------------------------------------
    /** A bottom sheet with an optional filter box over a long, tappable list. */
    private fun <T> showListSheet(
        title: String,
        items: List<T>,
        label: (T) -> CharSequence,
        filterText: ((T) -> String)?,
        onPick: (T) -> Unit,
    ) {
        val sheet = BottomSheetDialog(this)
        val d = resources.displayMetrics.density
        val accent = com.google.android.material.color.MaterialColors.getColor(editor, androidx.appcompat.R.attr.colorPrimary)
        val rowBg = android.util.TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
        var shown = items
        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                val tv = (convertView as? TextView) ?: TextView(this@MainActivity).apply {
                    setPadding((20 * d).toInt(), (9 * d).toInt(), (20 * d).toInt(), (9 * d).toInt())
                    typeface = android.graphics.Typeface.MONOSPACE
                    textSize = 14f
                    setBackgroundResource(rowBg)
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
                tv.text = label(shown[position])
                return tv
            }
        }
        val list = android.widget.ListView(this).apply {
            this.adapter = adapter
            divider = null
            isNestedScrollingEnabled = true
            setOnItemClickListener { _, _, pos, _ -> sheet.dismiss(); onPick(shown[pos]) }
        }
        val root = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }
        root.addView(TextView(this).apply {
            text = title
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
            setTextColor(accent)
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (6 * d).toInt())
        })
        if (filterText != null && items.size > 8) {
            root.addView(EditText(this).apply {
                hint = getString(R.string.filter_hint)
                isSingleLine = true
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        val q = s.toString().trim()
                        shown = if (q.isEmpty()) items else items.filter { filterText(it).contains(q, ignoreCase = true) }
                        adapter.notifyDataSetChanged()
                    }
                })
            }, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = (16 * d).toInt(); marginEnd = (16 * d).toInt()
            })
        }
        root.addView(list, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.6f).toInt()))
        // Keep the keyboard down until the user taps the filter box.
        root.isFocusableInTouchMode = true
        root.requestFocus()
        sheet.setContentView(root)
        sheet.behavior.peekHeight = (resources.displayMetrics.heightPixels * 0.6f).toInt()
        sheet.show()
    }

    private fun showFunctionList() {
        val doc = current ?: return
        val text = editor.text?.toString() ?: return
        val lang = doc.language
        lifecycleScope.launch {
            val symbols = withContext(Dispatchers.Default) { runCatching { SymbolScanner.scan(text, lang) }.getOrDefault(emptyList()) }
            if (symbols.isEmpty()) {
                toast(getString(R.string.no_symbols, lang.displayName))
                return@launch
            }
            showListSheet(
                getString(R.string.action_function_list) + " · " + doc.name,
                symbols,
                label = { sym -> symbolLabel(sym) },
                filterText = { it.name },
            ) { sym -> selectRange(sym.offset, sym.offset + sym.name.length.coerceAtMost(text.length - sym.offset)) }
        }
    }

    private fun symbolLabel(sym: CodeSymbol): CharSequence {
        val (glyph, token) = when (sym.kind) {
            SymbolKind.CLASS -> "◆" to Token.TYPE
            SymbolKind.FUNCTION -> "ƒ" to Token.FUNCTION
            SymbolKind.SECTION -> "§" to Token.TAG
            SymbolKind.HEADING -> "#" to Token.HEADING
            SymbolKind.VARIABLE -> "•" to Token.ATTR
        }
        val sb = android.text.SpannableStringBuilder("  ".repeat(sym.depth))
        val s0 = sb.length
        sb.append(glyph).append(' ')
        sb.setSpan(android.text.style.ForegroundColorSpan(scheme.color(token)), s0, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append(sym.name)
        val s1 = sb.length
        sb.append("  :").append(sym.line.toString())
        sb.setSpan(android.text.style.ForegroundColorSpan(scheme.gutterText), s1, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    private fun selectRange(start: Int, end: Int) {
        val len = editor.text?.length ?: return
        editor.requestFocus()
        editor.setSelection(start.coerceIn(0, len), end.coerceIn(0, len))
        editor.post { editor.bringPointIntoView(end.coerceIn(0, len)) }
    }

    private data class Hit(val start: Int, val end: Int, val line: Int, val lineText: String, val col: Int)

    /** Find All in Current Document: every match with its line, in a tappable list. */
    private fun findAll() {
        val re = buildRegex() ?: return
        val text = editor.text?.toString() ?: return
        val query = findInput.text.toString()
        lifecycleScope.launch {
            val hits = withContext(Dispatchers.Default) {
                val out = ArrayList<Hit>()
                var line = 1
                var pos = 0
                var lineStart = 0
                for (m in re.findAll(text)) {
                    if (m.value.isEmpty()) continue
                    while (pos < m.range.first) {
                        if (text[pos] == '\n') { line++; lineStart = pos + 1 }
                        pos++
                    }
                    var le = text.indexOf('\n', lineStart)
                    if (le < 0) le = text.length
                    out += Hit(m.range.first, m.range.last + 1, line, text.substring(lineStart, le), m.range.first - lineStart)
                    if (out.size >= 10_000) break
                }
                out
            }
            if (hits.isEmpty()) { toast(getString(R.string.not_found, query)); return@launch }
            val width = hits.last().line.toString().length
            showListSheet(
                getString(R.string.find_all_title, hits.size, query),
                hits,
                label = { h ->
                    val shownFrom = (h.col - 30).coerceAtLeast(0)
                    val snippet = h.lineText.substring(shownFrom).take(160)
                    val prefix = h.line.toString().padStart(width) + "  " + (if (shownFrom > 0) "…" else "")
                    val sb = android.text.SpannableStringBuilder(prefix + snippet)
                    sb.setSpan(android.text.style.ForegroundColorSpan(scheme.gutterText), 0, prefix.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val ms = prefix.length + (h.col - shownFrom)
                    val me = (ms + (h.end - h.start)).coerceAtMost(sb.length)
                    if (ms < me) {
                        sb.setSpan(android.text.style.BackgroundColorSpan(scheme.selection), ms, me, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sb.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), ms, me, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    sb
                },
                filterText = { it.lineText },
            ) { h -> selectRange(h.start, h.end) }
        }
    }

    // ---- Recent files, sharing, printing ------------------------------------------------------
    private fun recentList(): List<Pair<String, String>> = runCatching {
        val arr = org.json.JSONArray(prefs.getString("recent", "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> o.getString("uri") to o.getString("name") } }
    }.getOrDefault(emptyList())

    private fun saveRecent(list: List<Pair<String, String>>) {
        val arr = org.json.JSONArray()
        list.take(15).forEach { (u, n) -> arr.put(org.json.JSONObject().put("uri", u).put("name", n)) }
        prefs.edit().putString("recent", arr.toString()).apply()
    }

    /** Only files we hold a lasting permission for can be reopened later. */
    private fun rememberRecent(uri: Uri, name: String) {
        val persisted = runCatching { contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission } }.getOrDefault(false)
        if (!persisted) return
        saveRecent(listOf(uri.toString() to name) + recentList().filter { it.first != uri.toString() })
    }

    private fun showRecentFiles() {
        val recent = recentList()
        if (recent.isEmpty()) { toast(getString(R.string.recent_empty)); return }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.action_recent)
            .setItems(recent.map { it.second }.toTypedArray()) { _, i ->
                val uri = Uri.parse(recent[i].first)
                val ok = runCatching { contentResolver.persistedUriPermissions.any { it.uri == uri } }.getOrDefault(false)
                if (ok) openUri(uri, persist = false)
                else {
                    toast(getString(R.string.recent_gone, recent[i].second))
                    saveRecent(recent.filterIndexed { j, _ -> j != i })
                }
            }
            .setNeutralButton(R.string.recent_clear) { _, _ -> saveRecent(emptyList()) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun shareCurrent() {
        captureEditorState()
        val doc = current ?: return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TITLE, doc.name).putExtra(Intent.EXTRA_SUBJECT, doc.name)
        when {
            doc.uri != null && !doc.dirty -> send.putExtra(Intent.EXTRA_STREAM, doc.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            doc.text.length <= 200_000 -> send.putExtra(Intent.EXTRA_TEXT, doc.text)
            else -> { toast(getString(R.string.share_too_large)); return }
        }
        runCatching { startActivity(Intent.createChooser(send, getString(R.string.share_chooser, doc.name))) }
            .onFailure { toast(it.message ?: it.javaClass.simpleName) }
    }

    private fun printCurrent() {
        captureEditorState()
        guarded { pluginHost.print(current?.name ?: "document", MorePlugins.colored(pluginHost)) }
    }

    private fun goToLineDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = getString(R.string.goto_hint, editor.logicalLineCount)
        }
        val container = FrameLayout(this).apply {
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.goto_title)
            .setView(container)
            .setPositiveButton(R.string.go) { _, _ -> input.text.toString().toIntOrNull()?.let { goToLine(it) } }
            .setNegativeButton(R.string.cancel, null)
            .show()
        input.requestFocus()
    }

    private fun goToLine(line: Int) {
        val t = editor.text ?: return
        var remaining = line.coerceIn(1, editor.logicalLineCount) - 1
        var off = 0
        while (remaining > 0 && off < t.length) {
            if (t[off] == '\n') remaining--
            off++
        }
        editor.requestFocus()
        editor.setSelection(off)
        editor.post { editor.bringPointIntoView(off) }
    }

    // ---- Menu ------------------------------------------------------------------------------
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        val langMenu = menu.findItem(R.id.menu_language).subMenu!!
        Languages.all.forEachIndexed { i, lang ->
            langMenu.add(R.id.group_language, LANG_ID_BASE + i, i, lang.displayName).isCheckable = true
        }
        langMenu.setGroupCheckable(R.id.group_language, true, true)
        val encMenu = menu.findItem(R.id.menu_encoding).subMenu!!
        TextEncoding.entries.forEachIndexed { i, enc ->
            encMenu.add(R.id.group_encoding, ENC_ID_BASE + i, i, enc.label).isCheckable = true
        }
        encMenu.setGroupCheckable(R.id.group_encoding, true, true)
        val schemeMenu = menu.findItem(R.id.menu_editor_colors).subMenu!!
        schemeMenu.add(R.id.group_scheme, SCHEME_ID_BASE, 0, R.string.editor_colors_theme).isCheckable = true
        registry.schemes().forEachIndexed { i, spec ->
            schemeMenu.add(R.id.group_scheme, SCHEME_ID_BASE + 1 + i, i + 1, spec.name).isCheckable = true
        }
        schemeMenu.setGroupCheckable(R.id.group_scheme, true, true)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val doc = current ?: return super.onPrepareOptionsMenu(menu)
        menu.findItem(R.id.action_word_wrap)?.isChecked = editor.wordWrap
        menu.findItem(R.id.action_line_numbers)?.isChecked = editor.showLineNumbers
        menu.findItem(R.id.action_auto_close)?.isChecked = autoClose
        menu.findItem(LANG_ID_BASE + Languages.all.indexOfFirst { it.id == doc.language.id })?.isChecked = true
        menu.findItem(ENC_ID_BASE + doc.encoding.ordinal)?.isChecked = true
        menu.findItem(when (doc.eol) { Eol.CRLF -> R.id.eol_crlf; Eol.LF -> R.id.eol_lf; Eol.CR -> R.id.eol_cr })?.isChecked = true
        menu.findItem(
            when (VortexTheme.current(this)) {
                VortexVariant.EVENT_HORIZON -> R.id.theme_light
                VortexVariant.SYSTEM -> R.id.theme_system
                VortexVariant.SINGULARITY -> R.id.theme_black
                VortexVariant.DEEP_VORTEX -> R.id.theme_dark
            },
        )?.isChecked = true
        val chosenScheme = prefs.getString("editorScheme", "").orEmpty()
        val schemeIdx = registry.schemes().indexOfFirst { it.name == chosenScheme }
        menu.findItem(SCHEME_ID_BASE + 1 + schemeIdx)?.isChecked = true
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val doc = current
        val id = item.itemId
        if (doc != null && id >= LANG_ID_BASE && id < LANG_ID_BASE + Languages.all.size) {
            doc.language = Languages.all[id - LANG_ID_BASE]
            highlighter.language = doc.language
            updateStatus()
            invalidateOptionsMenu()
            return true
        }
        if (doc != null && id >= ENC_ID_BASE && id < ENC_ID_BASE + TextEncoding.entries.size) {
            doc.encoding = TextEncoding.entries[id - ENC_ID_BASE]
            markDirty(doc)
            return true
        }
        if (id >= SCHEME_ID_BASE && id <= SCHEME_ID_BASE + registry.schemes().size) {
            val name = if (id == SCHEME_ID_BASE) "" else registry.schemes()[id - SCHEME_ID_BASE - 1].name
            prefs.edit().putString("editorScheme", name).apply()
            applyEditorScheme()
            invalidateOptionsMenu()
            return true
        }
        when (id) {
            R.id.action_plugins -> showPluginsSheet()
            R.id.action_function_list -> showFunctionList()
            R.id.action_recent -> showRecentFiles()
            R.id.action_share -> shareCurrent()
            R.id.action_print -> printCurrent()
            R.id.action_toggle_comment -> toggleComment(block = false)
            R.id.action_toggle_block_comment -> toggleComment(block = true)
            R.id.action_move_up -> moveLines(up = true)
            R.id.action_move_down -> moveLines(up = false)
            R.id.action_auto_close -> {
                autoClose = !autoClose
                prefs.edit().putBoolean("autoClose", autoClose).apply()
            }
            R.id.action_plugin_manager -> startActivity(Intent(this, PluginManagerActivity::class.java))
            R.id.action_new -> newDocument()
            R.id.action_open, R.id.action_open_quick -> openLauncher.launch(arrayOf("text/*", "application/*"))
            R.id.action_save -> doc?.let { saveDocument(it) }
            R.id.action_save_as -> doc?.let { saveAs(it) }
            R.id.action_save_all -> saveAll()
            R.id.action_close -> doc?.let { closeDocument(it) }
            R.id.action_close_all -> closeAll()
            R.id.action_undo -> undo()
            R.id.action_redo -> redo()
            R.id.action_find -> showFindBar()
            R.id.action_goto -> goToLineDialog()
            R.id.action_select_all -> { editor.requestFocus(); editor.selectAll() }
            R.id.action_duplicate_line -> duplicateLine()
            R.id.action_delete_line -> deleteLine()
            R.id.action_upper -> transformSelection { it.uppercase() }
            R.id.action_lower -> transformSelection { it.lowercase() }
            R.id.action_trim -> replaceWhole((editor.text ?: "").toString().replace(Regex("[ \\t]+$", RegexOption.MULTILINE), ""))
            R.id.action_word_wrap -> {
                editor.wordWrap = !editor.wordWrap
                prefs.edit().putBoolean("wordWrap", editor.wordWrap).apply()
                editor.post { highlighter.rescanNow() }
            }
            R.id.action_line_numbers -> {
                editor.showLineNumbers = !editor.showLineNumbers
                prefs.edit().putBoolean("lineNumbers", editor.showLineNumbers).apply()
            }
            R.id.action_zoom_in -> zoom(editor.textSizeSp + 1f)
            R.id.action_zoom_out -> zoom(editor.textSizeSp - 1f)
            R.id.action_zoom_reset -> zoom(DEFAULT_TEXT_SP)
            R.id.eol_crlf -> doc?.let { it.eol = Eol.CRLF; markDirty(it) }
            R.id.eol_lf -> doc?.let { it.eol = Eol.LF; markDirty(it) }
            R.id.eol_cr -> doc?.let { it.eol = Eol.CR; markDirty(it) }
            R.id.theme_system -> selectTheme(VortexVariant.SYSTEM)
            R.id.theme_dark -> selectTheme(VortexVariant.DEEP_VORTEX)
            R.id.theme_light -> selectTheme(VortexVariant.EVENT_HORIZON)
            R.id.theme_black -> selectTheme(VortexVariant.SINGULARITY)
            R.id.action_about -> showAbout()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun markDirty(doc: Document) {
        doc.dirty = true
        refreshTab(doc)
        updateStatus()
        invalidateOptionsMenu()
    }

    private fun zoom(sp: Float) {
        editor.setTextSizeSp(sp)
        prefs.edit().putFloat("textSize", editor.textSizeSp).apply()
    }

    private fun selectTheme(variant: VortexVariant) {
        persistSession()
        VortexTheme.select(this, variant)
    }

    private fun showAbout() {
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        MaterialAlertDialogBuilder(this)
            .setIcon(R.mipmap.ic_launcher)
            .setTitle(R.string.app_name)
            .setMessage(getString(R.string.about_body, version))
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    // ---- Plugins -----------------------------------------------------------------------------
    /** Re-reads plugin contributions after plugins were installed, removed or toggled. */
    private fun refreshPlugins() {
        registryVersion = registry.version
        for (doc in docs) {
            val builtIn = Languages.ALL.any { it === doc.language }
            if (!builtIn) doc.language = Languages.byId(doc.language.id)
            if (doc.language == Languages.PLAIN && !doc.isUntitled) doc.language = Languages.forFileName(doc.name)
        }
        current?.let { if (highlighter.language !== it.language) highlighter.language = it.language }
        setupKeyBar()
        applyEditorScheme()
        updateStatus()
        invalidateOptionsMenu()
    }

    private val pluginHost = object : PluginHost {
        override val context get() = this@MainActivity
        override val languageId get() = current?.language?.id ?: Languages.PLAIN.id
        override val fileName get() = current?.name ?: "untitled"
        override val scheme get() = this@MainActivity.scheme

        override fun text() = editor.text?.toString() ?: ""
        override fun selectionStart() = editor.selectionStart.coerceAtLeast(0)
        override fun selectionEnd() = editor.selectionEnd.coerceAtLeast(0)
        override fun replaceText(newText: String) = replaceWhole(newText)
        override fun replaceRange(start: Int, end: Int, newText: String) {
            val t = editor.text ?: return
            t.replace(start, end, newText)
            editor.setSelection(start, start + newText.length)
        }
        override fun insertAtCaret(text: String) = this@MainActivity.insertAtCaret(text)
        override fun goTo(line: Int, column: Int) {
            goToLine(line)
            val t = editor.text ?: return
            var end = editor.selectionStart
            while (end < t.length && t[end] != '\n') end++
            editor.setSelection((editor.selectionStart + column - 1).coerceIn(editor.selectionStart, end))
        }
        override fun openNewDocument(text: String, name: String, languageId: String?) {
            val d = newDocument(text, name)
            if (languageId != null) {
                d.language = Languages.byId(languageId)
                highlighter.language = d.language
                updateStatus()
            }
        }
        override fun showHtml(title: String, html: String) = HtmlViewerActivity.show(this@MainActivity, title, html)
        override fun showMessage(title: String, message: String, copyable: Boolean) {
            val b = MaterialAlertDialogBuilder(this@MainActivity).setTitle(title).setMessage(message).setPositiveButton(R.string.ok, null)
            if (copyable) b.setNeutralButton(R.string.copy) { _, _ ->
                getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText(title, message))
                toast(getString(R.string.copied))
            }
            b.show().findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)
        }
        override fun prompt(title: String, hint: String, onResult: (String) -> Unit) {
            val input = EditText(this@MainActivity).apply { this.hint = hint; isSingleLine = true }
            val container = FrameLayout(this@MainActivity).apply {
                val pad = (20 * resources.displayMetrics.density).toInt()
                setPadding(pad, pad / 2, pad, 0)
                addView(input)
            }
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(title)
                .setView(container)
                .setPositiveButton(R.string.ok) { _, _ -> guarded { onResult(input.text.toString()) } }
                .setNegativeButton(R.string.cancel, null)
                .show()
            input.requestFocus()
        }
        override fun toast(message: String) = this@MainActivity.toast(message)

        override fun otherDocuments(): List<OpenDocument> {
            captureEditorState()
            return docs.filter { it !== current }.map { OpenDocument(it.name, it.text) }
        }

        override fun choose(title: String, items: List<String>, onChoice: (Int) -> Unit) {
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(title)
                .setItems(items.toTypedArray()) { _, i -> guarded { onChoice(i) } }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        override fun clipboardText(): String? =
            getSystemService(android.content.ClipboardManager::class.java)?.primaryClip
                ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()

        override fun copyToClipboard(label: String, text: String, html: String?) {
            val clip = if (html != null) android.content.ClipData.newHtmlText(label, text, html)
            else android.content.ClipData.newPlainText(label, text)
            getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(clip)
        }

        override fun loadSavedText(onResult: (String?) -> Unit) {
            val uri = current?.uri ?: return onResult(null)
            lifecycleScope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                        if (bytes.size > MAX_FILE_BYTES) null else TextCodec.decode(bytes).text
                    }.getOrNull()
                }
                guarded { onResult(text) }
            }
        }

        override fun encodedBytes(): ByteArray {
            val doc = current ?: return ByteArray(0)
            return TextCodec.encode(text(), doc.encoding, doc.eol)
        }

        override val encodingLabel get() = current?.let { "${it.encoding.label} · ${it.eol.label}" } ?: ""

        override fun print(title: String, html: String) {
            val pm = getSystemService(android.print.PrintManager::class.java) ?: return
            val web = android.webkit.WebView(this@MainActivity)
            web.settings.javaScriptEnabled = false
            web.settings.allowFileAccess = false
            web.webViewClient = object : android.webkit.WebViewClient() {
                private var done = false
                override fun onPageFinished(view: android.webkit.WebView, url: String?) {
                    if (done) return
                    done = true
                    pm.print("Vortex Notepad – $title", view.createPrintDocumentAdapter(title), android.print.PrintAttributes.Builder().build())
                    printWebView = null
                }
            }
            printWebView = web // keep it alive until the page is laid out
            web.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        }
    }

    private fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            pluginHost.showMessage(getString(R.string.plugin_error), e.message ?: e.javaClass.simpleName)
        }
    }

    private fun runPluginCommand(c: PluginCommand) = guarded { c.run(pluginHost) }

    private fun insertSnippet(s: Snippet) = insertAtCaret(s.text)

    /** The Plugins palette: every enabled plugin's commands and snippets, like Notepad++'s Plugins menu. */
    private fun showPluginsSheet() {
        val sheet = BottomSheetDialog(this)
        val d = resources.displayMetrics.density
        val rowBg = android.util.TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
        val list = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(0, (8 * d).toInt(), 0, (24 * d).toInt())
        }
        fun header(text: String) = list.addView(TextView(this).apply {
            this.text = text
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
            setTextColor(com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary))
            setPadding((20 * d).toInt(), (14 * d).toInt(), (20 * d).toInt(), (4 * d).toInt())
        })
        fun row(text: String, onClick: () -> Unit) = list.addView(TextView(this).apply {
            this.text = text
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
            setPadding((28 * d).toInt(), (11 * d).toInt(), (20 * d).toInt(), (11 * d).toInt())
            setBackgroundResource(rowBg)
            setOnClickListener { sheet.dismiss(); onClick() }
        })
        val plugins = registry.enabled().filter { it.commands.isNotEmpty() || it.snippets.isNotEmpty() }
        if (plugins.isEmpty()) header(getString(R.string.no_plugin_commands))
        for (p in plugins) {
            header(p.name)
            p.commands.forEach { c -> row(c.title) { runPluginCommand(c) } }
            p.snippets.forEach { sn -> row("✂  " + sn.title) { insertSnippet(sn) } }
        }
        list.addView(View(this).apply {
            setBackgroundColor(scheme.gutterDivider)
        }, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, (1 * d).toInt().coerceAtLeast(1)).apply {
            topMargin = (10 * d).toInt(); bottomMargin = (4 * d).toInt()
        })
        row(getString(R.string.install_current_as_plugin)) { installCurrentAsPlugin() }
        row(getString(R.string.plugin_manager)) { startActivity(Intent(this, PluginManagerActivity::class.java)) }
        sheet.setContentView(android.widget.ScrollView(this).apply { addView(list) })
        sheet.show()
    }

    private fun installCurrentAsPlugin() {
        captureEditorState()
        val doc = current ?: return
        val text = doc.text
        val name = if ('.' in doc.name) doc.name else doc.name + when {
            text.trimStart().startsWith("<") -> ".xml"
            text.trimStart().startsWith("{") -> ".json"
            else -> ".md"
        }
        try {
            val p = registry.install(name, text.toByteArray(Charsets.UTF_8))
            toast(getString(R.string.plugin_installed, p.name))
            refreshPlugins()
        } catch (e: Exception) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.plugin_install_failed)
                .setMessage(e.message ?: e.javaClass.simpleName)
                .setPositiveButton(R.string.ok, null)
                .show()
        }
    }

    // ---- Keyboard shortcuts (Notepad++-style) ------------------------------------------------
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val ctrl = event.isCtrlPressed
            val shift = event.isShiftPressed
            val handled = when {
                ctrl && event.keyCode == KeyEvent.KEYCODE_S && shift -> { saveAll(); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_S -> { current?.let { saveDocument(it) }; true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_N -> { newDocument(); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_W -> { current?.let { closeDocument(it) }; true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_H -> { showFindBar(); replaceInput.requestFocus(); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_G -> { goToLineDialog(); true }
                ctrl && shift && event.keyCode == KeyEvent.KEYCODE_P -> { showPluginsSheet(); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_P -> { printCurrent(); true }
                ctrl && shift && event.keyCode == KeyEvent.KEYCODE_O -> { showFunctionList(); true }
                ctrl && shift && event.keyCode == KeyEvent.KEYCODE_F -> { showFindBar(); findAll(); true }
                ctrl && shift && event.keyCode == KeyEvent.KEYCODE_Q -> { toggleComment(block = true); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_Q -> { toggleComment(block = false); true }
                ctrl && shift && event.keyCode == KeyEvent.KEYCODE_DPAD_UP -> { moveLines(up = true); true }
                ctrl && shift && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> { moveLines(up = false); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_F -> { showFindBar(); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_O -> { openLauncher.launch(arrayOf("text/*", "application/*")); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_Z && shift -> { redo(); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_Z -> { undo(); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_Y -> { redo(); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_D -> { duplicateLine(); true }
                ctrl && shift && event.keyCode == KeyEvent.KEYCODE_L -> { deleteLine(); true }
                ctrl && shift && event.keyCode == KeyEvent.KEYCODE_U -> { transformSelection { it.uppercase() }; true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_U -> { transformSelection { it.lowercase() }; true }
                ctrl && (event.keyCode == KeyEvent.KEYCODE_PLUS || event.keyCode == KeyEvent.KEYCODE_EQUALS) -> { zoom(editor.textSizeSp + 1f); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_MINUS -> { zoom(editor.textSizeSp - 1f); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_0 -> { zoom(DEFAULT_TEXT_SP); true }
                ctrl && event.keyCode == KeyEvent.KEYCODE_TAB -> { cycleTab(if (shift) -1 else 1); true }
                event.keyCode == KeyEvent.KEYCODE_F3 -> { find(!shift); true }
                !ctrl && event.keyCode == KeyEvent.KEYCODE_TAB && editor.hasFocus() -> { indent(shift); true }
                else -> false
            }
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun cycleTab(delta: Int) {
        if (docs.size < 2) return
        val i = docs.indexOf(current)
        selectDoc(docs[(i + delta + docs.size) % docs.size])
    }

    private fun indent(outdent: Boolean) {
        val t = editor.text ?: return
        val a = minOf(editor.selectionStart, editor.selectionEnd)
        val b = maxOf(editor.selectionStart, editor.selectionEnd)
        if (!outdent && a == b) { t.insert(a, INDENT); return }
        val (s, e) = lineBounds(t, a, b)
        val block = t.substring(s, e)
        val out = block.split('\n').joinToString("\n") { line ->
            if (!outdent) INDENT + line
            else if (line.startsWith('\t')) line.substring(1)
            else line.substring(line.takeWhile { it == ' ' }.length.coerceAtMost(INDENT.length))
        }
        t.replace(s, e, out)
        editor.setSelection(s, s + out.length)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
