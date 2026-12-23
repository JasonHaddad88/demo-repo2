package com.nearbywalkie.app

import java.nio.ByteBuffer

/** Wire format shared by every phone. Anything malformed parses to null and is dropped. */
class Packet(
    val type: Int,
    val channel: Int,
    val senderId: Long,
    /** AUDIO: identifies one press of the talk button. */
    val burst: Int = 0,
    /** AUDIO: frame number within the burst. */
    val seq: Int = 0,
    /** HELLO/BYE: UTF-8 name. AUDIO: ADPCM block, or empty to mark the end of the burst. */
    val body: ByteArray = ByteArray(0)
) {
    val name: String
        get() = String(body, Charsets.UTF_8).filter { !it.isISOControl() }.trim().ifEmpty { "Unknown" }

    fun toBytes(): ByteArray = ByteBuffer.allocate(HEADER + body.size)
        .putInt(MAGIC).put(type.toByte()).put(channel.toByte())
        .putLong(senderId).putInt(burst).putInt(seq).put(body).array()

    companion object {
        const val HELLO = 1
        const val HELLO_REPLY = 2
        const val BYE = 3
        const val AUDIO = 4

        const val HEADER = 22
        const val MAX_NAME_BYTES = 64
        const val MAX_SIZE = 512
        private const val MAGIC = 0x4E574B31 // "NWK1"

        fun parse(data: ByteArray, length: Int): Packet? {
            if (length < HEADER || length > MAX_SIZE || length > data.size) return null
            val b = ByteBuffer.wrap(data, 0, length)
            if (b.int != MAGIC) return null
            val type = b.get().toInt()
            val channel = b.get().toInt()
            if (type !in HELLO..AUDIO || channel !in Channels.RANGE) return null
            val p = Packet(type, channel, b.long, b.int, b.int, ByteArray(length - HEADER).also { b.get(it) })
            if (type != AUDIO && p.body.size > MAX_NAME_BYTES) return null
            if (type == AUDIO && p.seq < 0) return null
            return p
        }

        /** Trims to the byte limit without cutting a character in half. */
        fun nameBytes(name: String): ByteArray {
            var n = name.trim()
            while (n.toByteArray().size > MAX_NAME_BYTES) {
                n = n.substring(0, n.offsetByCodePoints(n.length, -1))
            }
            return n.toByteArray()
        }
    }
}

object Channels {
    val RANGE = 1..22
}
