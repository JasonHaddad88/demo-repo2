package org.vortexnotepad.app.editor

import org.vortexnotepad.theme.VortexPalette

/**
 * The colors the editor draws with. Normally derived from the active Vortex theme, but a
 * plugin (e.g. an imported Notepad++ theme) can supply its own.
 */
data class EditorScheme(
    val name: String,
    val background: Int,
    val text: Int,
    val gutterBackground: Int,
    val gutterText: Int,
    val gutterTextActive: Int,
    val gutterDivider: Int,
    val currentLine: Int,
    val selection: Int,
    val cursor: Int,
    val tokens: Map<Token, Int>,
) {
    fun color(token: Token): Int = tokens[token] ?: text

    companion object {
        fun fromPalette(name: String, p: VortexPalette) = EditorScheme(
            name = name,
            background = p.editorBackground,
            text = p.editorText,
            gutterBackground = p.gutterBackground,
            gutterText = p.gutterText,
            gutterTextActive = p.gutterTextActive,
            gutterDivider = p.gutterDivider,
            currentLine = p.currentLine,
            selection = p.selection,
            cursor = p.cursor,
            tokens = mapOf(
                Token.KEYWORD to p.keyword,
                Token.TYPE to p.type,
                Token.STRING to p.string,
                Token.NUMBER to p.number,
                Token.COMMENT to p.comment,
                Token.FUNCTION to p.function,
                Token.TAG to p.tag,
                Token.ATTR to p.attr,
                Token.OPERATOR to p.operator,
                Token.HEADING to p.heading,
            ),
        )
    }
}

/**
 * A partial color scheme supplied by a plugin (e.g. a Notepad++ theme). Anything it doesn't
 * define falls back to the active Vortex theme.
 */
data class SchemeSpec(
    val name: String,
    val background: Int? = null,
    val text: Int? = null,
    val gutterBackground: Int? = null,
    val gutterText: Int? = null,
    val gutterTextActive: Int? = null,
    val gutterDivider: Int? = null,
    val currentLine: Int? = null,
    val selection: Int? = null,
    val cursor: Int? = null,
    val tokens: Map<Token, Int> = emptyMap(),
) {
    fun resolve(base: EditorScheme) = EditorScheme(
        name = name,
        background = background ?: base.background,
        text = text ?: base.text,
        gutterBackground = gutterBackground ?: background ?: base.gutterBackground,
        gutterText = gutterText ?: base.gutterText,
        gutterTextActive = gutterTextActive ?: cursor ?: base.gutterTextActive,
        gutterDivider = gutterDivider ?: base.gutterDivider,
        currentLine = currentLine ?: base.currentLine,
        selection = selection ?: base.selection,
        cursor = cursor ?: base.cursor,
        tokens = base.tokens + tokens,
    )
}

/** Parses `RRGGBB`, `#RRGGBB` or `#AARRGGBB` into an ARGB int (pure Kotlin, no Android deps). */
fun parseHexColor(value: String?): Int? {
    val v = value?.trim()?.removePrefix("#") ?: return null
    return when (v.length) {
        6 -> v.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
        8 -> v.toLongOrNull(16)?.toInt()
        3 -> v.map { "$it$it" }.joinToString("").toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
        else -> null
    }
}
