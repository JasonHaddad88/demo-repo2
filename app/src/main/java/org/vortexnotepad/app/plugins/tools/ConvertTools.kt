package org.vortexnotepad.app.plugins.tools

import java.math.BigInteger
import java.security.SecureRandom
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.UUID

/** Encoders, decoders and generators (the NppConverter / MIME Tools side of Notepad++ plugins). */
object ConvertTools {

    // ---- HTML entities ------------------------------------------------------------------------
    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0",
        "copy" to "©", "reg" to "®", "trade" to "™", "hellip" to "…", "mdash" to "—", "ndash" to "–",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "laquo" to "«", "raquo" to "»",
        "euro" to "€", "pound" to "£", "yen" to "¥", "cent" to "¢", "sect" to "§", "deg" to "°",
        "plusmn" to "±", "times" to "×", "divide" to "÷", "middot" to "·", "bull" to "•", "para" to "¶",
        "larr" to "←", "rarr" to "→", "uarr" to "↑", "darr" to "↓", "hearts" to "♥", "check" to "✓",
    )

    fun htmlEncode(text: String, nonAscii: Boolean = false): String = buildString(text.length + 16) {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            when {
                cp == '&'.code -> append("&amp;")
                cp == '<'.code -> append("&lt;")
                cp == '>'.code -> append("&gt;")
                cp == '"'.code -> append("&quot;")
                cp == '\''.code -> append("&#39;")
                nonAscii && cp > 126 -> append("&#").append(cp).append(';')
                else -> appendCodePoint(cp)
            }
            i += Character.charCount(cp)
        }
    }

    fun htmlDecode(text: String): String =
        Regex("&(#[xX][0-9a-fA-F]{1,6}|#\\d{1,7}|[A-Za-z][A-Za-z0-9]{1,8});").replace(text) { m ->
            val v = m.groupValues[1]
            val cp = when {
                v.startsWith("#x") || v.startsWith("#X") -> v.substring(2).toIntOrNull(16)
                v.startsWith("#") -> v.substring(1).toIntOrNull()
                else -> null
            }
            when {
                cp != null && Character.isValidCodePoint(cp) -> String(Character.toChars(cp))
                cp == null -> NAMED[v] ?: m.value
                else -> m.value
            }
        }

    // ---- Escapes ------------------------------------------------------------------------------
    /** Non-ASCII characters to `\uXXXX` (surrogate pairs for astral characters). */
    fun unicodeEscape(text: String): String = buildString {
        for (c in text) if (c.code in 32..126 || c == '\n' || c == '\t' || c == '\r') append(c) else append("\\u%04X".format(Locale.ROOT, c.code))
    }

    fun unicodeUnescape(text: String): String =
        Regex("\\\\u\\{([0-9a-fA-F]{1,6})\\}|\\\\u([0-9a-fA-F]{4})|\\\\U([0-9a-fA-F]{8})|\\\\x([0-9a-fA-F]{2})").replace(text) { m ->
            val hex = m.groupValues.drop(1).first { it.isNotEmpty() }
            val cp = hex.toInt(16)
            if (Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
        }

    /** Escapes text for a double-quoted string literal in JSON / Java / Kotlin / JS / C#. */
    fun stringEscape(text: String): String = CsvTools.jsonString(text).let { it.substring(1, it.length - 1) }

    fun stringUnescape(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '\\' || i + 1 >= text.length) { sb.append(c); i++; continue }
            val n = text[i + 1]
            i += 2
            when (n) {
                'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); '0' -> sb.append('\u0000')
                '"', '\'', '\\', '/' -> sb.append(n)
                'u' -> {
                    val hex = text.substring(i, minOf(i + 4, text.length))
                    val v = if (hex.length == 4) hex.toIntOrNull(16) else null
                    if (v != null) { sb.append(v.toChar()); i += 4 } else sb.append("\\u")
                }
                else -> sb.append('\\').append(n)
            }
        }
        return sb.toString()
    }

    // ---- Hex ----------------------------------------------------------------------------------
    fun hexEncode(text: String, separator: String = " "): String =
        text.toByteArray(Charsets.UTF_8).joinToString(separator) { "%02X".format(Locale.ROOT, it) }

    fun hexDecode(text: String): String {
        val clean = text.replace(Regex("0[xX]|[\\s,:;-]"), "")
        require(clean.length % 2 == 0 && clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) { "Not a hex string" }
        return String(ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }, Charsets.UTF_8)
    }

    /** Classic 16-bytes-per-row hex dump: offset, hex bytes, ASCII. */
    fun hexDump(bytes: ByteArray, limit: Int = bytes.size): String {
        val sb = StringBuilder()
        val n = minOf(limit, bytes.size)
        var off = 0
        while (off < n) {
            sb.append("%08X  ".format(Locale.ROOT, off))
            for (j in 0 until 16) {
                if (off + j < n) sb.append("%02X ".format(Locale.ROOT, bytes[off + j])) else sb.append("   ")
                if (j == 7) sb.append(' ')
            }
            sb.append(" |")
            for (j in 0 until minOf(16, n - off)) {
                val b = bytes[off + j].toInt() and 0xFF
                sb.append(if (b in 32..126) b.toChar() else '.')
            }
            sb.append("|\n")
            off += 16
        }
        return sb.toString()
    }

    // ---- JWT ----------------------------------------------------------------------------------
    data class Jwt(val header: String, val payload: String, val notes: List<String>)

    /** Decodes (does not verify) a JSON Web Token. */
    fun decodeJwt(token: String): Jwt {
        val parts = token.trim().removePrefix("Bearer ").trim().split('.')
        require(parts.size >= 2) { "A JWT has the form header.payload.signature" }
        fun part(s: String) = String(Base64.getUrlDecoder().decode(s.padEnd((s.length + 3) / 4 * 4, '=')), Charsets.UTF_8)
        val header = JsonTools.format(part(parts[0]))
        val payloadRaw = part(parts[1])
        val payload = JsonTools.format(payloadRaw)
        val notes = ArrayList<String>()
        (JsonParser.parse(payloadRaw) as? JsonNode.Obj)?.let { obj ->
            for (claim in listOf("iat" to "Issued", "nbf" to "Not before", "exp" to "Expires")) {
                val v = (obj[claim.first] as? JsonNode.Num)?.raw?.toDoubleOrNull()?.toLong() ?: continue
                notes += "${claim.second}: ${isoUtc(v * 1000)}" +
                    if (claim.first == "exp" && v * 1000 < System.currentTimeMillis()) " (expired)" else ""
            }
        }
        notes += "Signature not verified."
        return Jwt(header, payload, notes)
    }

    // ---- Numbers and time ---------------------------------------------------------------------
    /** Parses 255, 0xFF, 0b1111_1111, 0o377, -42 and shows it in every base. */
    fun numberBases(input: String): String {
        val s = input.trim().replace("_", "").lowercase(Locale.ROOT)
        val neg = s.startsWith("-")
        val body = s.removePrefix("-").removePrefix("+")
        val v = when {
            body.startsWith("0x") -> BigInteger(body.substring(2), 16)
            body.startsWith("0b") -> BigInteger(body.substring(2), 2)
            body.startsWith("0o") -> BigInteger(body.substring(2), 8)
            body.endsWith("h") && body.dropLast(1).all { it.isDigit() || it in 'a'..'f' } -> BigInteger(body.dropLast(1), 16)
            else -> BigInteger(body)
        }.let { if (neg) it.negate() else it }
        val sign = if (v.signum() < 0) "-" else ""
        val abs = v.abs()
        return "Decimal: $v\nHex: ${sign}0x${abs.toString(16).uppercase(Locale.ROOT)}\nOctal: ${sign}0o${abs.toString(8)}\n" +
            "Binary: ${sign}0b${abs.toString(2).reversed().chunked(4).joinToString("_").reversed()}" +
            if (abs.bitLength() <= 21 && v.signum() >= 0 && Character.isValidCodePoint(v.toInt()) && v.toInt() >= 32) {
                "\nCharacter: " + String(Character.toChars(v.toInt())) + " (U+" + "%04X".format(Locale.ROOT, v.toInt()) + ")"
            } else ""
    }

    fun isoUtc(epochMillis: Long): String =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(Instant.ofEpochMilli(epochMillis).atOffset(ZoneOffset.UTC))

    /** A Unix timestamp (seconds or milliseconds) to ISO-8601, or an ISO-8601 date-time to a timestamp. */
    fun timestamp(input: String): String {
        val s = input.trim()
        s.toLongOrNull()?.let { n ->
            val millis = if (kotlin.math.abs(n) >= 100_000_000_000L) n else n * 1000
            return "UTC: ${isoUtc(millis)}\nLocal: ${Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault())}"
        }
        val instant = runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull()
            ?: runCatching { Instant.parse(s) }.getOrNull()
            ?: runCatching { java.time.LocalDateTime.parse(s).toInstant(ZoneOffset.UTC) }.getOrNull()
            ?: runCatching { java.time.LocalDate.parse(s).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()
            ?: throw IllegalArgumentException("Select a Unix timestamp or an ISO-8601 date such as 2026-12-21T10:30:00Z")
        return "Unix seconds: ${instant.epochSecond}\nUnix milliseconds: ${instant.toEpochMilli()}"
    }

    // ---- Generators ---------------------------------------------------------------------------
    private val random = SecureRandom()

    fun uuid(): String = UUID.randomUUID().toString()

    fun password(length: Int = 20): String {
        val sets = listOf("ABCDEFGHJKLMNPQRSTUVWXYZ", "abcdefghijkmnopqrstuvwxyz", "23456789", "!#%+-=?@_~")
        val all = sets.joinToString("")
        val chars = ArrayList<Char>()
        sets.forEach { chars += it[random.nextInt(it.length)] } // at least one of each
        repeat(length - sets.size) { chars += all[random.nextInt(all.length)] }
        chars.shuffle(random)
        return chars.joinToString("")
    }

    private val LOREM = ("lorem ipsum dolor sit amet consectetur adipiscing elit sed do eiusmod tempor incididunt ut labore " +
        "et dolore magna aliqua ut enim ad minim veniam quis nostrud exercitation ullamco laboris nisi ut aliquip ex ea " +
        "commodo consequat duis aute irure dolor in reprehenderit in voluptate velit esse cillum dolore eu fugiat nulla " +
        "pariatur excepteur sint occaecat cupidatat non proident sunt in culpa qui officia deserunt mollit anim id est laborum").split(' ')

    fun lorem(paragraphs: Int = 1): String = (0 until paragraphs).joinToString("\n\n") { p ->
        if (p == 0) LOREM.joinToString(" ").replaceFirstChar { it.uppercase() } + "."
        else (0 until 5).joinToString(" ") {
            val n = 8 + random.nextInt(10)
            (0 until n).joinToString(" ") { LOREM[random.nextInt(LOREM.size)] }.replaceFirstChar { c -> c.uppercase() } + "."
        }
    }
}
