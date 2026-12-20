package org.vortexnotepad.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.vortexnotepad.app.io.Eol
import org.vortexnotepad.app.io.TextCodec
import org.vortexnotepad.app.io.TextEncoding

class TextCodecTest {

    @Test fun roundTripsCrlfUtf8() {
        val bytes = "a\r\nb\r\nçé".toByteArray(Charsets.UTF_8)
        val d = TextCodec.decode(bytes)
        assertEquals("a\nb\nçé", d.text)
        assertEquals(TextEncoding.UTF8, d.encoding)
        assertEquals(Eol.CRLF, d.eol)
        assertArrayEquals(bytes, TextCodec.encode(d.text, d.encoding, d.eol))
    }

    @Test fun detectsBoms() {
        val utf8bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "hi".toByteArray()
        assertEquals(TextEncoding.UTF8_BOM, TextCodec.decode(utf8bom).encoding)
        assertEquals("hi", TextCodec.decode(utf8bom).text)

        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "hé\n".toByteArray(Charsets.UTF_16LE)
        val d = TextCodec.decode(utf16)
        assertEquals(TextEncoding.UTF16LE, d.encoding)
        assertEquals("hé\n", d.text)
        assertArrayEquals(utf16, TextCodec.encode(d.text, d.encoding, d.eol))
    }

    @Test fun fallsBackToAnsiForInvalidUtf8() {
        val bytes = byteArrayOf('c'.code.toByte(), 0xE9.toByte()) // "cé" in Windows-1252
        val d = TextCodec.decode(bytes)
        assertEquals(TextEncoding.WINDOWS_1252, d.encoding)
        assertEquals("cé", d.text)
    }

    @Test fun classicMacLineEndings() {
        val d = TextCodec.decode("a\rb\r".toByteArray())
        assertEquals(Eol.CR, d.eol)
        assertEquals("a\nb\n", d.text)
        assertEquals("a\rb\r", String(TextCodec.encode(d.text, d.encoding, Eol.CR)))
    }
}
