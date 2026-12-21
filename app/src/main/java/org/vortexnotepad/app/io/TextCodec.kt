package org.vortexnotepad.app.io

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

enum class Eol(val sequence: String, val label: String) {
    CRLF("\r\n", "Windows (CR LF)"),
    LF("\n", "Unix (LF)"),
    CR("\r", "Macintosh (CR)"),
}

enum class TextEncoding(val label: String, val charsetName: String, val bom: ByteArray) {
    UTF8("UTF-8", "UTF-8", byteArrayOf()),
    UTF8_BOM("UTF-8-BOM", "UTF-8", byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())),
    UTF16LE("UTF-16 LE BOM", "UTF-16LE", byteArrayOf(0xFF.toByte(), 0xFE.toByte())),
    UTF16BE("UTF-16 BE BOM", "UTF-16BE", byteArrayOf(0xFE.toByte(), 0xFF.toByte())),
    WINDOWS_1252("ANSI (Windows-1252)", "windows-1252", byteArrayOf()),
    ISO_8859_1("ISO-8859-1", "ISO-8859-1", byteArrayOf());

    val charset: Charset get() = Charset.forName(charsetName)
}

/** Decoded text is always normalized to '\n' line endings; the original EOL style is remembered. */
data class DecodedText(val text: String, val encoding: TextEncoding, val eol: Eol)

object TextCodec {

    fun decode(bytes: ByteArray): DecodedText {
        val encoding = detectEncoding(bytes)
        val body = ByteBuffer.wrap(bytes, encoding.bom.size, bytes.size - encoding.bom.size)
        val raw = encoding.charset.decode(body).toString()
        val eol = detectEol(raw)
        return DecodedText(normalize(raw), encoding, eol)
    }

    fun encode(text: String, encoding: TextEncoding, eol: Eol): ByteArray {
        val withEol = if (eol == Eol.LF) text else text.replace("\n", eol.sequence)
        val body = withEol.toByteArray(encoding.charset)
        return if (encoding.bom.isEmpty()) body else encoding.bom + body
    }

    fun detectEncoding(bytes: ByteArray): TextEncoding {
        for (enc in listOf(TextEncoding.UTF8_BOM, TextEncoding.UTF16LE, TextEncoding.UTF16BE)) {
            if (bytes.size >= enc.bom.size && enc.bom.indices.all { bytes[it] == enc.bom[it] }) return enc
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
            TextEncoding.UTF8
        } catch (e: CharacterCodingException) {
            TextEncoding.WINDOWS_1252
        }
    }

    fun detectEol(text: CharSequence): Eol {
        val i = text.indexOfAny(charArrayOf('\r', '\n'))
        if (i < 0) return Eol.LF
        if (text[i] == '\n') return Eol.LF
        return if (i + 1 < text.length && text[i + 1] == '\n') Eol.CRLF else Eol.CR
    }

    fun normalize(text: String): String =
        if (text.indexOf('\r') < 0) text else text.replace("\r\n", "\n").replace('\r', '\n')

    /** Heuristic binary check: NUL bytes in the first 8 KiB of a non-UTF-16 file. */
    fun looksBinary(bytes: ByteArray, encoding: TextEncoding): Boolean {
        if (encoding == TextEncoding.UTF16LE || encoding == TextEncoding.UTF16BE) return false
        val n = minOf(bytes.size, 8192)
        for (i in 0 until n) if (bytes[i] == 0.toByte()) return true
        return false
    }
}
