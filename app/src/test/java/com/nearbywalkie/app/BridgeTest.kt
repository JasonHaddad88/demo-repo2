package com.nearbywalkie.app

import org.junit.Assert.*
import org.junit.Test

class BridgeTest {
    private var frames = 0
    private var ends = 0
    private val bridge = BridgeUplink(Vox(), object : BridgeUplink.Sink {
        override fun frame(pcm: ShortArray) { frames++ }
        override fun end() { ends++ }
    })
    private val quiet = ShortArray(Audio.FRAME)
    private val loud = tone(0)

    private fun feed(f: ShortArray, n: Int, keyed: Boolean = false) = repeat(n) { bridge.onMic(f, keyed) }

    @Test fun silenceIsNeverRelayed() {
        feed(quiet, 500)
        assertEquals(0, frames)
    }

    @Test fun relaysSpeechWithPrerollAndEndsOnce() {
        feed(quiet, 20)
        feed(loud, 10)
        assertTrue(bridge.relaying)
        // 8 frames of pre-roll (which include the first loud one), then the remaining 9.
        assertEquals(17, frames)
        feed(quiet, 40)
        assertFalse(bridge.relaying)
        assertEquals(1, ends)
    }

    @Test fun shortPausesDoNotCutSpeech() {
        feed(loud, 10); feed(quiet, 20); feed(loud, 10)
        assertEquals(0, ends)
    }

    @Test fun neverHearsItselfOrTheSquelchTail() {
        feed(loud, 100, keyed = true)
        feed(loud, BridgeUplink.TAIL_FRAMES - 1)
        assertEquals(0, frames)
    }

    @Test fun stuckNoiseReleasesTheChannelUntilItGoesQuiet() {
        feed(loud, Audio.MAX_TALK_FRAMES + 500)
        assertFalse(bridge.relaying)
        assertEquals(1, ends)
        feed(quiet, 40); feed(loud, 5)
        assertTrue(bridge.relaying)
    }

    @Test fun levelBarAndSliderShareOneScale() {
        assertEquals(100.0, Vox.loudnessAt(0), 0.01)
        assertEquals(6000.0, Vox.loudnessAt(100), 0.01)
        for (x in 0..100) assertEquals(x, Vox.positionOf(Vox.loudnessAt(x)))
    }
}
