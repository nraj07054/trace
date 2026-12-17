package com.homeboundlabs.trace.clink

import kotlin.math.sqrt

/**
 * Spots a clink in accelerometer readings: a sudden jolt while the phone was otherwise steady.
 *
 * It looks at how much acceleration changes from one reading to the next (the jolt), against a
 * running average of recent jolts. Two phones knocking together give one sharp spike; walking,
 * shaking or lifting the phone raise the average, so they don't count. After a clink it waits
 * [refractoryMs] before it will report another.
 *
 * Pure Kotlin, fed by the sensor code, so it is unit-tested with made-up readings.
 */
class BumpDetector(
    /** Smallest jolt, in m/s² between readings, that counts. Lower is more sensitive. The default
     *  catches a light tap between phones, so nobody has to bang their phones together. */
    var threshold: Float = LIGHT,
    /** The jolt must also be this many times the recent average. */
    private val quietFactor: Float = 5f,
    private val refractoryMs: Long = 700,
) {
    private var px = 0f
    private var py = 0f
    private var pz = 0f
    private var started = false
    private var average = 0f
    private var lastHitMs = Long.MIN_VALUE / 2
    /** The jolt in the last reading, for the light-tap check and the connection log. */
    var lastJolt = 0f
        private set

    /** Feeds one reading; returns true if it is a clink. [timeMs] only needs to increase. */
    fun feed(timeMs: Long, x: Float, y: Float, z: Float): Boolean {
        if (!started) {
            px = x; py = y; pz = z; started = true
            return false
        }
        val dx = x - px
        val dy = y - py
        val dz = z - pz
        px = x; py = y; pz = z
        val jolt = sqrt(dx * dx + dy * dy + dz * dz)
        lastJolt = jolt
        val hit = jolt > threshold && jolt > quietFactor * average && timeMs - lastHitMs > refractoryMs
        // The spike itself only nudges the average, so one clink doesn't hide the next.
        average = average * 0.94f + minOf(jolt, threshold) * 0.06f
        if (hit) lastHitMs = timeMs
        return hit
    }

    companion object {
        const val VERY_LIGHT = 1.5f
        const val LIGHT = 2.5f
        const val FIRM = 5f
        /** A tap this light only counts when the payer's phone felt a full clink at the same moment. */
        const val ASSIST = 1.2f
    }

    fun reset() {
        started = false
        average = 0f
        lastHitMs = Long.MIN_VALUE / 2
    }
}
