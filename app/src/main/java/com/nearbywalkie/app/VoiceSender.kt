package com.nearbywalkie.app

import kotlin.random.Random

/** Encodes one transmission at a time and hands it to the network. */
class VoiceSender(private val send: (burst: Int, seq: Int, body: ByteArray) -> Unit) : BridgeUplink.Sink {
    private var encoder: Adpcm.Encoder? = null
    private var burst = 0
    private var seq = 0

    override fun frame(pcm: ShortArray) {
        val e = encoder ?: Adpcm.Encoder().also {
            encoder = it
            burst = Random.nextInt()
            seq = 0
        }
        send(burst, seq++, e.encode(pcm))
    }

    override fun end() {
        if (encoder == null) return
        encoder = null
        // Repeated because losing the end marker leaves listeners waiting.
        repeat(3) { send(burst, seq, ByteArray(0)) }
    }
}
