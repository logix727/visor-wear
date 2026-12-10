package com.logix727.visorwear.shared

import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * The "find me" sound: bursts of three fast rising chirps sweeping 2 → 4.5 kHz (where hearing is most
 * sensitive), with hard onsets and short gaps. Sweeps and sharp attacks are far easier to locate by ear
 * than a steady tone or a melody. One loop is ~1 s, 16-bit mono PCM.
 */
object FinderTone {
    const val SAMPLE_RATE = 44_100

    fun loop(): ShortArray {
        val out = ArrayList<Short>(SAMPLE_RATE)
        repeat(3) {
            chirp(out, fromHz = 2_000.0, toHz = 4_500.0, ms = 140)
            silence(out, ms = 60)
        }
        silence(out, ms = 340)
        return out.toShortArray()
    }

    private fun chirp(out: MutableList<Short>, fromHz: Double, toHz: Double, ms: Int) {
        val n = SAMPLE_RATE * ms / 1000
        val ramp = SAMPLE_RATE * 3 / 1000 // 3 ms: sharp but click-free
        var phase = 0.0
        for (i in 0 until n) {
            val f = fromHz + (toHz - fromHz) * i / n
            phase += 2 * PI * f / SAMPLE_RATE
            val env = min(1.0, min(i, n - 1 - i).toDouble() / ramp)
            out += (sin(phase) * env * 0.95 * Short.MAX_VALUE).toInt().toShort()
        }
    }

    private fun silence(out: MutableList<Short>, ms: Int) {
        repeat(SAMPLE_RATE * ms / 1000) { out += 0 }
    }
}
