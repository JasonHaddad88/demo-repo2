package com.nearbywalkie.app

/**
 * Radio-to-phones half of the bridge. Listens to the microphone and relays to the sink
 * while the attached radio is receiving speech.
 */
class BridgeUplink(val vox: Vox, private val sink: Sink) {
    interface Sink {
        fun frame(pcm: ShortArray)
        fun end()
    }

    @Volatile var relaying = false
        private set
    private val preroll = ArrayDeque<ShortArray>()
    private var muted = 0
    private var sent = 0
    private var lockedOut = false
    private var quiet = 0

    /** [radioKeyed]: this phone is playing into the radio, so the mic only hears ourselves. */
    fun onMic(frame: ShortArray, radioKeyed: Boolean) {
        if (radioKeyed) muted = TAIL_FRAMES
        if (muted > 0) {
            muted--
            stop()
            vox.reset()
            preroll.clear()
            return
        }
        val level = Vox.rms(frame)
        if (lockedOut) {
            quiet = if (level < vox.threshold) quiet + 1 else 0
            if (quiet < UNLOCK_FRAMES) return
            lockedOut = false
            vox.reset()
        }
        if (!vox.update(level)) {
            stop()
            preroll.addLast(frame)
            if (preroll.size > PREROLL_FRAMES) preroll.removeFirst()
            return
        }
        if (!relaying) {
            relaying = true
            sent = 0
            // Send what was heard just before the VOX opened, so the first syllable survives.
            preroll.forEach(sink::frame)
            preroll.clear()
        }
        sink.frame(frame)
        if (++sent >= Audio.MAX_TALK_FRAMES) {
            stop()
            lockedOut = true
            quiet = 0
        }
    }

    fun stop() {
        if (relaying) { relaying = false; sink.end() }
    }

    companion object {
        const val PREROLL_FRAMES = 8
        /** Ignore the radio's squelch tail for this long after we stop transmitting. */
        const val TAIL_FRAMES = 30
        const val UNLOCK_FRAMES = 35
    }
}
