package org.vortexnotepad.app.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatEditText

/**
 * The Vortex editing surface: an EditText with a line-number gutter, current-line glow,
 * monospace text, optional word wrap and pinch-to-zoom.
 */
class CodeEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.editTextStyle,
) : AppCompatEditText(context, attrs, defStyleAttr) {

    var onCaretChanged: ((Int, Int) -> Unit)? = null
    var onViewportChanged: (() -> Unit)? = null
    var onZoomChanged: ((Float) -> Unit)? = null

    var showLineNumbers = true
        set(value) { field = value; updateGutter() }

    var wordWrap = false
        set(value) {
            field = value
            setHorizontallyScrolling(!value)
            scrollTo(0, scrollY)
            requestLayout()
            invalidate()
        }

    /** Number of logical lines (newline count + 1), maintained incrementally. */
    var logicalLineCount = 1
        private set

    private val density = resources.displayMetrics.density
    private val scaledDensity = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)
    private val basePad = (6 * density).toInt()
    private var gutterWidth = 0

    private val gutterBgPaint = Paint()
    private val gutterDividerPaint = Paint().apply { strokeWidth = density }
    private val currentLinePaint = Paint()
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }
    private var numberColor = 0
    private var numberActiveColor = 0

    /** Colors in use; set via [applyScheme]. */
    var scheme: EditorScheme? = null
        private set

    fun applyScheme(s: EditorScheme) {
        scheme = s
        setBackgroundColor(s.background)
        setTextColor(s.text)
        highlightColor = s.selection
        gutterBgPaint.color = s.gutterBackground
        gutterDividerPaint.color = s.gutterDivider
        currentLinePaint.color = s.currentLine
        numberColor = s.gutterText
        numberActiveColor = s.gutterTextActive
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            textCursorDrawable = android.graphics.drawable.GradientDrawable().apply {
                setColor(s.cursor)
                setSize((2 * density).toInt().coerceAtLeast(2), 1)
            }
        }
        invalidate()
    }

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            setTextSizeSp(textSizeSp * detector.scaleFactor)
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            onZoomChanged?.invoke(textSizeSp)
        }
    })

    val textSizeSp: Float get() = textSize / scaledDensity

    // Cache for logical-line lookup when word wrap makes visual != logical lines.
    private var cacheOffset = 0
    private var cacheLine = 0

    init {
        typeface = Typeface.MONOSPACE
        setHorizontallyScrolling(true)
        setLineSpacing(0f, 1.12f)
        isHorizontalScrollBarEnabled = true
        isVerticalScrollBarEnabled = true
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                if (count > 0) logicalLineCount -= countNewlines(s, start, start + count)
            }

            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (count > 0) logicalLineCount += countNewlines(s, start, start + count)
                if (start < cacheOffset) { cacheOffset = 0; cacheLine = 0 }
            }

            override fun afterTextChanged(s: Editable) {
                if (logicalLineCount < 1) logicalLineCount = 1
                updateGutter()
            }
        })
        updateGutter()
    }

    fun setTextSizeSp(sp: Float) {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp.coerceIn(8f, 40f))
        updateGutter()
    }

    override fun setTextSize(unit: Int, size: Float) {
        super.setTextSize(unit, size)
        @Suppress("SENSELESS_COMPARISON")
        if (numberPaint != null) updateGutter()
    }

    private fun updateGutter() {
        @Suppress("SENSELESS_COMPARISON")
        if (numberPaint == null) return // called from super constructor
        numberPaint.textSize = textSize * 0.82f
        val newWidth = if (showLineNumbers) {
            val digits = logicalLineCount.toString().length.coerceAtLeast(3)
            (numberPaint.measureText("9".repeat(digits)) + 18 * density).toInt()
        } else 0
        val wanted = newWidth + basePad * 2
        if (newWidth != gutterWidth || paddingLeft != wanted) {
            gutterWidth = newWidth
            setPadding(wanted, paddingTop, paddingRight, paddingBottom)
        }
        invalidate()
    }

    /** 0-based logical line containing [offset]. */
    fun logicalLineOf(offset: Int): Int {
        val text = text ?: return 0
        val target = offset.coerceIn(0, text.length)
        if (!wordWrap) layout?.let { return it.getLineForOffset(target) }
        if (target < cacheOffset) { cacheOffset = 0; cacheLine = 0 }
        cacheLine += countNewlines(text, cacheOffset, target)
        cacheOffset = target
        return cacheLine
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (scaleDetector.isInProgress || event.pointerCount > 1) {
            // Let the pinch zoom own multi-touch gestures.
            if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) cancelLongPress()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        @Suppress("SENSELESS_COMPARISON")
        if (numberPaint != null) {
            onCaretChanged?.invoke(selStart, selEnd)
            invalidate()
        }
    }

    override fun onScrollChanged(horiz: Int, vert: Int, oldHoriz: Int, oldVert: Int) {
        super.onScrollChanged(horiz, vert, oldHoriz, oldVert)
        onViewportChanged?.invoke()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        onViewportChanged?.invoke()
    }

    override fun onDraw(canvas: Canvas) {
        val layout = layout
        if (layout == null) { super.onDraw(canvas); return }
        val top = extendedPaddingTop
        val caret = selectionEnd.coerceAtLeast(0)

        // Current-line glow (spans the whole visual block of the caret's logical line).
        if (selectionStart == selectionEnd && hasFocus()) {
            val text = text!!
            var startOff = caret
            while (startOff > 0 && text[startOff - 1] != '\n') startOff--
            var endOff = caret
            while (endOff < text.length && text[endOff] != '\n') endOff++
            val l0 = layout.getLineForOffset(startOff)
            val l1 = layout.getLineForOffset(endOff)
            canvas.drawRect(
                scrollX.toFloat(), (top + layout.getLineTop(l0)).toFloat(),
                (scrollX + width).toFloat(), (top + layout.getLineBottom(l1)).toFloat(),
                currentLinePaint,
            )
        }

        super.onDraw(canvas)

        if (!showLineNumbers || gutterWidth == 0) return
        val left = scrollX.toFloat()
        val right = left + gutterWidth
        canvas.drawRect(left, scrollY.toFloat(), right, (scrollY + height).toFloat(), gutterBgPaint)
        canvas.drawLine(right, scrollY.toFloat(), right, (scrollY + height).toFloat(), gutterDividerPaint)

        val first = layout.getLineForVertical((scrollY - top).coerceAtLeast(0))
        val last = layout.getLineForVertical(scrollY + height - top)
        val caretLine = layout.getLineForOffset(caret)
        val text = text!!
        var logical = logicalLineOf(layout.getLineStart(first))
        // If the first visible visual line is a wrapped continuation, it carries no number.
        val numberX = right - 8 * density
        for (i in first..last) {
            val start = layout.getLineStart(i)
            val isLineStart = start == 0 || text[start - 1] == '\n'
            if (i > first && isLineStart) logical++
            if (isLineStart) {
                numberPaint.color = if (isInLogicalLine(layout, caretLine, i, text)) numberActiveColor else numberColor
                canvas.drawText((logical + 1).toString(), numberX, (top + layout.getLineBaseline(i)).toFloat(), numberPaint)
            }
        }
    }

    private fun isInLogicalLine(layout: android.text.Layout, caretVisualLine: Int, visualLine: Int, text: CharSequence): Boolean {
        if (caretVisualLine == visualLine) return true
        if (!wordWrap || caretVisualLine < visualLine) return false
        // caret is on a wrapped continuation; check there is no newline between them
        val from = layout.getLineStart(visualLine)
        val to = layout.getLineStart(caretVisualLine)
        return countNewlines(text, from, to) == 0
    }

    private fun countNewlines(s: CharSequence, from: Int, to: Int): Int {
        var n = 0
        var i = from.coerceAtLeast(0)
        val end = to.coerceAtMost(s.length)
        while (i < end) { if (s[i] == '\n') n++; i++ }
        return n
    }
}
