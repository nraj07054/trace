package com.homeboundlabs.trace.clink

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Turns a frame into a short audible tune and back.
 *
 * The tune is a two-note preamble (so the listener can find where data starts) followed by one
 * chord per byte: a low note carries the high nibble and a high note the low nibble, each picked
 * from 16 pitches 100 Hz apart. A 20-byte frame plays in about 1.3 seconds. Every note fades in
 * and out, so it sounds like a little chime, not a modem.
 *
 * Decoding uses the Goertzel filter (the energy at one frequency) on each note-length window.
 * Pure Kotlin, so it is unit-tested on the JVM by playing a tune into the decoder.
 */
class ToneModem(val sampleRate: Int = 44_100) {

    private val preambleLen = (PREAMBLE_SECONDS * sampleRate).roundToInt()
    private val symbolLen = (SYMBOL_SECONDS * sampleRate).roundToInt()
    private val fadeLen = (FADE_SECONDS * sampleRate).roundToInt()

    /** Samples, -1..1, for [frame]. Includes a little silence at both ends. */
    fun modulate(frame: ByteArray, volume: Float = 0.8f): FloatArray {
        val gap = (GAP_SECONDS * sampleRate).roundToInt()
        val out = FloatArray(gap + 2 * preambleLen + frame.size * symbolLen + gap)
        var at = gap
        tone(out, at, preambleLen, doubleArrayOf(PRE_1), volume); at += preambleLen
        tone(out, at, preambleLen, doubleArrayOf(PRE_2), volume); at += preambleLen
        for (b in frame) {
            val v = b.toInt() and 0xFF
            tone(out, at, symbolLen, doubleArrayOf(LOW[v ushr 4], HIGH[v and 0x0F]), volume * 0.6f)
            at += symbolLen
        }
        return out
    }

    private fun tone(out: FloatArray, start: Int, len: Int, freqs: DoubleArray, volume: Float) {
        for (i in 0 until len) {
            val env = when {
                i < fadeLen -> 0.5 - 0.5 * cos(PI * i / fadeLen)
                i >= len - fadeLen -> 0.5 - 0.5 * cos(PI * (len - i) / fadeLen)
                else -> 1.0
            }
            var s = 0.0
            for (f in freqs) s += sin(2 * PI * f * (start + i) / sampleRate)
            out[start + i] = (volume * env * s / freqs.size).toFloat()
        }
    }

    /** Result of a scan: the frame found and where its tune ended, so the caller can drop those samples. */
    data class Found(val frame: ByteArray, val endIndex: Int)

    /**
     * Looks for a whole frame anywhere in [samples]. Returns the first one whose CRC checks out,
     * or null. Cheap enough to run on a few seconds of audio several times a second.
     */
    fun demodulate(samples: FloatArray): Found? {
        val hop = sampleRate / 400 // 2.5 ms
        val win = preambleLen / 2
        var t = win
        while (t + preambleLen + symbolLen <= samples.size) {
            // A preamble boundary: the first note before t, the second after it.
            val a = purity(samples, t - win, win, PRE_1)
            if (a > 0.35) {
                val b = purity(samples, t, win, PRE_2)
                if (b > 0.35) {
                    val boundary = refineBoundary(samples, t, hop, win)
                    val dataStart = boundary + preambleLen
                    readFrame(samples, dataStart)?.let { return it }
                }
            }
            t += hop
        }
        return null
    }

    /** Moves the boundary guess to where the two preamble notes are most cleanly separated. */
    private fun refineBoundary(s: FloatArray, guess: Int, hop: Int, win: Int): Int {
        var best = guess
        var bestScore = -1.0
        var t = guess - 2 * hop
        val step = max(1, hop / 4)
        while (t <= guess + 6 * hop) {
            if (t - win >= 0 && t + win <= s.size) {
                val score = purity(s, t - win, win, PRE_1) + purity(s, t, win, PRE_2)
                if (score > bestScore) { bestScore = score; best = t }
            }
            t += step
        }
        return best
    }

    private fun readFrame(s: FloatArray, start: Int): Found? {
        // Try a few nearby starts: the preamble edge is only known to a millisecond or two.
        for (shift in intArrayOf(0, -sampleRate / 1000, sampleRate / 1000, -2 * sampleRate / 1000, 2 * sampleRate / 1000)) {
            val at = start + shift
            if (at < 0) continue
            val first = readByte(s, at, 0) ?: continue
            val total = Frame.lengthFromHeader(first) ?: continue
            if (at + total * symbolLen > s.size) return null // not all heard yet
            val bytes = ByteArray(total)
            bytes[0] = first.toByte()
            var ok = true
            for (k in 1 until total) {
                val v = readByte(s, at, k)
                if (v == null) { ok = false; break }
                bytes[k] = v.toByte()
            }
            if (ok && Frame.unwrap(bytes) != null) return Found(bytes, at + total * symbolLen)
        }
        return null
    }

    /** The byte in symbol [k], from the strongest low and high notes in the middle of its window. */
    private fun readByte(s: FloatArray, start: Int, k: Int): Int? {
        val edge = fadeLen
        val from = start + k * symbolLen + edge
        val len = symbolLen - 2 * edge
        if (from < 0 || from + len > s.size) return null
        val hi = strongest(s, from, len, LOW) ?: return null
        val lo = strongest(s, from, len, HIGH) ?: return null
        return (hi shl 4) or lo
    }

    private fun strongest(s: FloatArray, from: Int, len: Int, set: DoubleArray): Int? {
        var best = -1
        var bestP = 0.0
        var second = 0.0
        for (i in set.indices) {
            val p = goertzel(s, from, len, set[i])
            if (p > bestP) { second = bestP; bestP = p; best = i } else if (p > second) second = p
        }
        // Reject windows with no clear winner (silence or noise).
        return best.takeIf { bestP > 0 && bestP > 2.0 * second }
    }

    /** Share of the window's energy at [freq], 0..1. A clean tone at that pitch scores near 1. */
    private fun purity(s: FloatArray, from: Int, len: Int, freq: Double): Double {
        var energy = 0.0
        for (i in from until from + len) energy += s[i] * s[i]
        if (energy < 1e-9) return 0.0
        return goertzel(s, from, len, freq) / (energy * len / 2.0)
    }

    private fun goertzel(s: FloatArray, from: Int, len: Int, freq: Double): Double {
        val w = 2 * PI * freq / sampleRate
        val c = 2 * cos(w)
        var q1 = 0.0
        var q2 = 0.0
        for (i in from until from + len) {
            val q0 = c * q1 - q2 + s[i]
            q2 = q1
            q1 = q0
        }
        return q1 * q1 + q2 * q2 - c * q1 * q2
    }

    /** How long a frame of [bytes] plays, in seconds (without the silent margins). */
    fun seconds(bytes: Int): Double = 2 * PREAMBLE_SECONDS + bytes * SYMBOL_SECONDS

    companion object {
        const val PREAMBLE_SECONDS = 0.08
        const val SYMBOL_SECONDS = 0.05
        const val FADE_SECONDS = 0.006
        const val GAP_SECONDS = 0.05
        const val PRE_1 = 1046.5 // C6
        const val PRE_2 = 1568.0 // G6

        /** High nibble pitches and low nibble pitches, kept apart from each other and the preamble. */
        val LOW = DoubleArray(16) { 1800.0 + 100.0 * it }
        val HIGH = DoubleArray(16) { 3600.0 + 100.0 * it }
    }
}
