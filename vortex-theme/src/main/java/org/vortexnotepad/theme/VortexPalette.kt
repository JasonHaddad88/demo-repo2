package org.vortexnotepad.theme

import android.content.Context
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt

/** Resolved colors of the active Vortex theme, for drawing code that can't use resources directly. */
data class VortexPalette(
    @ColorInt val editorBackground: Int,
    @ColorInt val editorText: Int,
    @ColorInt val gutterBackground: Int,
    @ColorInt val gutterText: Int,
    @ColorInt val gutterTextActive: Int,
    @ColorInt val gutterDivider: Int,
    @ColorInt val currentLine: Int,
    @ColorInt val selection: Int,
    @ColorInt val cursor: Int,
    @ColorInt val statusBackground: Int,
    @ColorInt val statusText: Int,
    @ColorInt val barBackground: Int,
    @ColorInt val primary: Int,
    @ColorInt val secondary: Int,
    @ColorInt val keyword: Int,
    @ColorInt val type: Int,
    @ColorInt val string: Int,
    @ColorInt val number: Int,
    @ColorInt val comment: Int,
    @ColorInt val function: Int,
    @ColorInt val tag: Int,
    @ColorInt val attr: Int,
    @ColorInt val operator: Int,
    @ColorInt val heading: Int,
) {
    companion object {
        /** Reads the palette from [context]'s theme (an Activity themed with a Vortex theme). */
        fun from(context: Context): VortexPalette {
            fun c(@AttrRes attr: Int): Int {
                val a = context.obtainStyledAttributes(intArrayOf(attr))
                try { return a.getColor(0, 0) } finally { a.recycle() }
            }
            return VortexPalette(
                editorBackground = c(R.attr.vxEditorBackground),
                editorText = c(R.attr.vxEditorText),
                gutterBackground = c(R.attr.vxGutterBackground),
                gutterText = c(R.attr.vxGutterText),
                gutterTextActive = c(R.attr.vxGutterTextActive),
                gutterDivider = c(R.attr.vxGutterDivider),
                currentLine = c(R.attr.vxCurrentLine),
                selection = c(R.attr.vxSelection),
                cursor = c(R.attr.vxCursor),
                statusBackground = c(R.attr.vxStatusBackground),
                statusText = c(R.attr.vxStatusText),
                barBackground = c(R.attr.vxBarBackground),
                primary = c(androidx.appcompat.R.attr.colorPrimary),
                secondary = c(com.google.android.material.R.attr.colorSecondary),
                keyword = c(R.attr.vxSynKeyword),
                type = c(R.attr.vxSynType),
                string = c(R.attr.vxSynString),
                number = c(R.attr.vxSynNumber),
                comment = c(R.attr.vxSynComment),
                function = c(R.attr.vxSynFunction),
                tag = c(R.attr.vxSynTag),
                attr = c(R.attr.vxSynAttr),
                operator = c(R.attr.vxSynOperator),
                heading = c(R.attr.vxSynHeading),
            )
        }

        /** `#RRGGBB` (or `#AARRGGBB`) for use in CSS/HTML. */
        fun css(@ColorInt color: Int): String {
            val a = (color ushr 24) and 0xFF
            return if (a == 0xFF) String.format(java.util.Locale.ROOT, "#%06X", color and 0xFFFFFF)
            else String.format(java.util.Locale.ROOT, "rgba(%d,%d,%d,%.3f)", (color shr 16) and 0xFF, (color shr 8) and 0xFF, color and 0xFF, a / 255f)
        }
    }
}
