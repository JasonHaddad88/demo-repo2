package com.nearbywalkie.app

import java.util.TreeMap

/**
 * Reorders one talker's frames and absorbs network jitter. The playback thread calls [poll]
 * once per frame period; the network thread calls [offer].
 */
class JitterBuffer(private val prefill: Int = 4, private val maxDepth: Int = 25) {
    private val frames = TreeMap<Int, ShortArray>()
    private var next = -1
    private var endSeq = Int.MAX_VALUE
    private var waited = 0
    private var missing = 0
    private var last: ShortArray? = null

    @get:Synchronized
    var finished = false
        private set

    @Synchronized
    fun offer(seq: Int, frame: ShortArray) {
        if (finished || (next >= 0 && seq < next)) return
        frames[seq] = frame
        // Too far behind live speech: drop the oldest audio and catch up.
        if (frames.size > maxDepth) {
            while (frames.size > prefill) frames.pollFirstEntry()
            next = frames.firstKey()
        }
    }

    @Synchronized
    fun end(seq: Int) { endSeq = minOf(endSeq, seq) }

    /** Next frame to play, or null when there is nothing to play this period. */
    @Synchronized
    fun poll(): ShortArray? {
        if (finished) return null
        if (next < 0) {
            waited++
            if (frames.size < prefill && endSeq == Int.MAX_VALUE && waited <= prefill * 2) return null
            if (frames.isEmpty()) {
                if (endSeq != Int.MAX_VALUE || waited > GIVE_UP) finished = true
                return null
            }
            next = frames.firstKey()
        }
        if (next >= endSeq) { finished = true; return null }
        val frame = frames.remove(next)
        if (frame != null) {
            next++
            missing = 0
            last = frame
            return frame
        }
        missing++
        if (missing > GIVE_UP) { finished = true; return null }
        // If nothing at all is queued the sender is merely late, so hold position. If later
        // frames are here this one was lost, so skip it. Fade the last frame over the gap.
        if (frames.isNotEmpty()) next++
        val faded = last?.takeIf { missing <= 3 } ?: return null
        return ShortArray(faded.size) { (faded[it] / 2).toShort() }.also { last = it }
    }

    private companion object { const val GIVE_UP = 50 }
}
