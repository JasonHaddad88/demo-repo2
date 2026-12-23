package com.nearbywalkie.app

/**
 * IMA ADPCM, 4 bits per sample. Every block starts with its own predictor state,
 * so a lost packet never corrupts the ones after it.
 *
 * Block layout: predictor (int16 BE), step index (uint8), then packed nibbles.
 */
object Adpcm {
    const val HEADER = 3

    private val INDEX = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)
    private val STEP = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66,
        73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408,
        449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066,
        2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630,
        9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767
    )

    private class State(var predictor: Int = 0, var index: Int = 0) {
        fun apply(code: Int) {
            val step = STEP[index]
            var diff = step shr 3
            if (code and 4 != 0) diff += step
            if (code and 2 != 0) diff += step shr 1
            if (code and 1 != 0) diff += step shr 2
            predictor = (if (code and 8 != 0) predictor - diff else predictor + diff)
                .coerceIn(-32768, 32767)
            index = (index + INDEX[code and 7]).coerceIn(0, STEP.size - 1)
        }
    }

    /** Keeps state between frames so the step size stays adapted. */
    class Encoder {
        private val s = State()

        fun encode(pcm: ShortArray): ByteArray {
            val out = ByteArray(HEADER + (pcm.size + 1) / 2)
            out[0] = (s.predictor shr 8).toByte()
            out[1] = s.predictor.toByte()
            out[2] = s.index.toByte()
            for (i in pcm.indices) {
                val step = STEP[s.index]
                var delta = pcm[i] - s.predictor
                var code = 0
                if (delta < 0) { code = 8; delta = -delta }
                if (delta >= step) { code = code or 4; delta -= step }
                if (delta >= step shr 1) { code = code or 2; delta -= step shr 1 }
                if (delta >= step shr 2) code = code or 1
                s.apply(code)
                val at = HEADER + i / 2
                out[at] = (out[at].toInt() or (code shl (4 * (i and 1)))).toByte()
            }
            return out
        }
    }

    /** Returns null if the block is not exactly one frame of [samples] samples. */
    fun decode(block: ByteArray, samples: Int): ShortArray? {
        if (block.size != HEADER + (samples + 1) / 2) return null
        val index = block[2].toInt() and 0xff
        if (index >= STEP.size) return null
        val s = State((block[0].toInt() shl 8) or (block[1].toInt() and 0xff), index)
        return ShortArray(samples) { i ->
            s.apply((block[HEADER + i / 2].toInt() shr (4 * (i and 1))) and 0xf)
            s.predictor.toShort()
        }
    }
}
