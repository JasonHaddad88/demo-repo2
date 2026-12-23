package com.nearbywalkie.app

/** Turns incoming audio packets from any number of talkers into one stream of frames. */
class Receiver(private val nameOf: (Long) -> String) {
    private class Stream(val burst: Int, val name: String) {
        val jitter = JitterBuffer(maxDepth = 40)
    }

    private val lock = Object()
    private val streams = HashMap<Long, Stream>()
    private val finishedBurst = HashMap<Long, Int>()

    /** Returns true if this packet started a new transmission. */
    fun offer(p: Packet): Boolean {
        synchronized(lock) {
            // Late or duplicate packets must not restart a burst that already ended.
            if (finishedBurst[p.senderId] == p.burst) return false
            var s = streams[p.senderId]
            if (p.body.isEmpty()) {
                if (s?.burst == p.burst) s.jitter.end(p.seq)
                return false
            }
            val pcm = Adpcm.decode(p.body, Audio.FRAME) ?: return false
            val started = s?.burst != p.burst
            if (started) {
                if (s == null && streams.size >= MAX_TALKERS) return false
                s = Stream(p.burst, nameOf(p.senderId))
                streams[p.senderId] = s
                lock.notifyAll()
            }
            s!!.jitter.offer(p.seq, pcm)
            return started
        }
    }

    val active: Boolean get() = synchronized(lock) { streams.isNotEmpty() }

    val talkers: List<String> get() = synchronized(lock) { streams.values.map { it.name } }

    /** Blocks until someone talks or the timeout passes. */
    fun awaitActive(timeoutMs: Long): Boolean = synchronized(lock) {
        if (streams.isEmpty()) lock.wait(timeoutMs)
        streams.isNotEmpty()
    }

    /** Mixes one frame from all talkers, or returns null if there is nothing audible yet. */
    fun mix(): ShortArray? = synchronized(lock) {
        var sum: IntArray? = null
        val it = streams.entries.iterator()
        while (it.hasNext()) {
            val (id, s) = it.next()
            val f = s.jitter.poll()
            if (f != null) {
                val acc = sum ?: IntArray(Audio.FRAME).also { a -> sum = a }
                for (i in f.indices) acc[i] += f[i].toInt()
            }
            if (s.jitter.finished) {
                if (finishedBurst.size > 256) finishedBurst.clear()
                finishedBurst[id] = s.burst
                it.remove()
            }
        }
        sum?.let { a -> ShortArray(a.size) { i -> a[i].coerceIn(-32768, 32767).toShort() } }
    }

    fun clear() = synchronized(lock) { streams.clear() }

    private companion object { const val MAX_TALKERS = 8 }
}

object Audio {
    const val RATE = 16000
    const val FRAME = 320
    const val FRAME_MS = 20
    /** Longest single transmission, so a stuck button or open VOX cannot hold the channel. */
    const val MAX_TALK_FRAMES = 60_000 / FRAME_MS
}
