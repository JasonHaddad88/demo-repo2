package com.nearbywalkie.app

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Decides when the attached radio is receiving, from the loudness of the microphone input.
 * Opens after [attackFrames] loud frames in a row and closes after [hangFrames] quiet ones.
 */
class Vox(private val attackFrames: Int = 2, private val hangFrames: Int = 35) {
    @Volatile var threshold = 800.0
    var open = false
        private set
    private var loud = 0
    private var quiet = 0

    fun update(level: Double): Boolean {
        if (level >= threshold) { loud++; quiet = 0 } else { quiet++; loud = 0 }
        if (!open && loud >= attackFrames) open = true
        else if (open && quiet >= hangFrames) open = false
        return open
    }

    fun reset() { open = false; loud = 0; quiet = 0 }

    companion object {
        fun rms(frame: ShortArray): Double {
            var sum = 0.0
            for (s in frame) sum += s.toDouble() * s
            return sqrt(sum / frame.size)
        }

        /** Slider position 0..100 to loudness (RMS 100 to 6000, logarithmic). */
        fun loudnessAt(position: Int): Double = 100 * 60.0.pow(position.coerceIn(0, 100) / 100.0)

        /** Inverse of [loudnessAt], so the level bar and the slider share one scale. */
        fun positionOf(loudness: Double): Int =
            if (loudness <= 100) 0 else (100 * ln(loudness / 100) / ln(60.0)).roundToInt().coerceAtMost(100)
    }
}
