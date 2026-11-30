package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.RidingInput

/**
 * Pure, platform-free tracker that turns a stream of (timestamp, speed, rpm) samples into
 * [RidingInput] values for [RidingStyleClassifier] (Requirement 14.1, 14.2, 14.3).
 *
 * - Acceleration is the speed change across a sliding window of [windowMillis] (default 1 s):
 *   `(speedNow − speedOldest) / Δt`, where the oldest sample is the earliest one whose
 *   timestamp is within the window. With fewer than two samples in the window, or Δt = 0,
 *   acceleration is 0.
 * - `lowRpmStableMillis` is how long the instantaneous ECO condition
 *   ([RidingStyleClassifier.isEcoCondition]) has held without interruption, measured from the
 *   first sample at which it became true. It is 0 when the condition is currently false.
 * - A timestamp earlier than the previous sample resets the tracker (clock jump) before the
 *   new sample is processed.
 *
 * Not thread-safe; call [update] from a single coroutine/thread.
 */
class RidingInputTracker(
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
) {

    private data class Sample(val timestampMillis: Long, val speedKmh: Int)

    private val samples = ArrayDeque<Sample>()
    private var ecoSinceMillis: Long? = null

    init {
        require(windowMillis > 0) { "windowMillis must be > 0, was $windowMillis" }
    }

    /**
     * Records a sample and returns the [RidingInput] for it.
     *
     * @param timestampMillis monotonic timestamp of the sample in milliseconds.
     * @param speedKmh current speed in km/h (negative values are treated as 0).
     * @param rpm current rpm (negative values are treated as 0).
     * @param rpmMax current RPM_Max setting, passed through to the result.
     */
    fun update(timestampMillis: Long, speedKmh: Int, rpm: Int, rpmMax: Int): RidingInput {
        val last = samples.lastOrNull()
        if (last != null && timestampMillis < last.timestampMillis) {
            reset()
        }

        val speed = speedKmh.coerceAtLeast(0)
        val safeRpm = rpm.coerceAtLeast(0)

        samples.addLast(Sample(timestampMillis, speed))
        val windowStart = timestampMillis - windowMillis
        while (samples.size > 1 && samples.first().timestampMillis < windowStart) {
            samples.removeFirst()
        }

        val accel = computeAccel()

        val eco = RidingStyleClassifier.isEcoCondition(speed, safeRpm, rpmMax, accel)
        val stableMillis = if (eco) {
            val since = ecoSinceMillis ?: timestampMillis.also { ecoSinceMillis = it }
            (timestampMillis - since).coerceAtLeast(0L)
        } else {
            ecoSinceMillis = null
            0L
        }

        return RidingInput(
            rpm = safeRpm,
            rpmMax = rpmMax,
            accelKmhPerSec = accel,
            speedKmh = speed,
            lowRpmStableMillis = stableMillis,
        )
    }

    /** Clears all history, e.g. when the data source changes. */
    fun reset() {
        samples.clear()
        ecoSinceMillis = null
    }

    private fun computeAccel(): Double {
        if (samples.size < 2) return 0.0
        val oldest = samples.first()
        val newest = samples.last()
        val dtMillis = newest.timestampMillis - oldest.timestampMillis
        if (dtMillis <= 0L) return 0.0
        val dv = (newest.speedKmh - oldest.speedKmh).toDouble()
        return dv * MILLIS_PER_SECOND / dtMillis.toDouble()
    }

    companion object {
        /** Acceleration window length (Requirement 14.1: "jendela 1 detik"). */
        const val DEFAULT_WINDOW_MILLIS: Long = 1_000L

        private const val MILLIS_PER_SECOND: Double = 1_000.0
    }
}
