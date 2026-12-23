package com.nearbywalkie.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

internal fun tone(frame: Int, amp: Double = 8000.0, hz: Double = 440.0) = ShortArray(Audio.FRAME) {
    (amp * sin(2 * PI * hz * (frame * Audio.FRAME + it) / Audio.RATE)).toInt().toShort()
}

private fun flat(v: Int) = ShortArray(Audio.FRAME) { v.toShort() }

class AudioTest {
    @Test fun adpcmKeepsSpeechIntelligible() {
        val enc = Adpcm.Encoder()
        var signal = 0.0
        var noise = 0.0
        for (f in 0 until 50) {
            val pcm = tone(f)
            val out = Adpcm.decode(enc.encode(pcm), Audio.FRAME)!!
            if (f < 2) continue
            for (i in pcm.indices) {
                signal += pcm[i].toDouble() * pcm[i]
                noise += (pcm[i] - out[i]).toDouble().let { it * it }
            }
        }
        val snr = 10 * Math.log10(signal / noise)
        assertTrue("SNR was $snr dB", snr > 20)
    }

    @Test fun adpcmRejectsBadBlocks() {
        assertNull(Adpcm.decode(ByteArray(5), Audio.FRAME))
        val bad = ByteArray(Adpcm.HEADER + Audio.FRAME / 2).also { it[2] = 120 }
        assertNull(Adpcm.decode(bad, Audio.FRAME))
    }

    @Test fun jitterBufferReordersAndFinishes() {
        val j = JitterBuffer()
        for (s in listOf(1, 0, 3, 2, 5, 4)) j.offer(s, flat(s + 1))
        j.end(6)
        assertEquals((1..6).toList(), (0 until 6).map { j.poll()!![0].toInt() })
        assertNull(j.poll())
        assertTrue(j.finished)
    }

    @Test fun jitterBufferConcealsOneLostFrame() {
        val j = JitterBuffer()
        for (s in 0..6) if (s != 3) j.offer(s, flat(100 * (s + 1)))
        assertEquals(listOf(100, 200, 300, 150, 500, 600, 700), (0..6).map { j.poll()!![0].toInt() })
    }

    @Test fun jitterBufferGivesUpWhenTalkerVanishes() {
        val j = JitterBuffer()
        for (s in 0..5) j.offer(s, flat(1))
        repeat(80) { j.poll() }
        assertTrue(j.finished)
    }

    @Test fun jitterBufferCatchesUpInsteadOfLagging() {
        val j = JitterBuffer(prefill = 4, maxDepth = 25)
        for (s in 0..25) j.offer(s, flat(s))
        assertEquals(22, j.poll()!![0].toInt())
    }

    @Test fun receiverMixesTalkersWithoutOverflow() {
        val r = Receiver { "p$it" }
        for (id in 1L..2L) {
            val enc = Adpcm.Encoder()
            for (s in 0..9) r.offer(Packet(Packet.AUDIO, 1, id, 7, s, enc.encode(tone(s, 30000.0))))
        }
        assertEquals(setOf("p1", "p2"), r.talkers.toSet())
        var peak = 0
        var low = 0
        repeat(10) { r.mix()!!.forEach { v -> peak = maxOf(peak, v.toInt()); low = minOf(low, v.toInt()) } }
        assertEquals(32767, peak)
        assertEquals(-32768, low)
    }

    @Test fun lateDuplicateDoesNotReopenChannel() {
        val r = Receiver { "p" }
        val body = Adpcm.Encoder().encode(tone(0))
        for (s in 0..4) r.offer(Packet(Packet.AUDIO, 1, 1, 7, s, body))
        r.offer(Packet(Packet.AUDIO, 1, 1, 7, 5))
        repeat(6) { r.mix() }
        assertFalse(r.active)
        r.offer(Packet(Packet.AUDIO, 1, 1, 7, 4, body))
        assertFalse(r.active)
        r.offer(Packet(Packet.AUDIO, 1, 1, 8, 0, body))
        assertTrue(r.active)
    }
}
