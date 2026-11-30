package com.nsr.evdashboard.domain.logic

/**
 * Pure odometer accumulation logic (Requirement 7.1, 7.2, 7.3).
 *
 * Distance added per valid frame = speed (km/h) × Δt (hours), where Δt is the
 * time since the previous valid frame.
 */
object OdometerCalculator {

    /** Maximum Δt used for a single accumulation step (Requirement 7.2). */
    const val MAX_DT_MILLIS: Long = 2_000L

    /** Upper bound of the odometer value in km. */
    const val MAX_ODOMETER_KM: Double = 999_999.9

    private const val MILLIS_PER_HOUR: Double = 3_600_000.0

    /**
     * Returns the new odometer value after travelling at [speedKmh] for [dtMillis].
     *
     * - Δt is clamped to [0, [MAX_DT_MILLIS]]; negative Δt counts as 0.
     * - Negative speed counts as 0 so the odometer never decreases (Requirement 7.3).
     * - The result is clamped to [MAX_ODOMETER_KM], but is never lower than [current],
     *   so the value stays monotonic even if [current] is already above the limit.
     * - A non-finite [current] is treated as 0.0.
     */
    fun accumulate(current: Double, speedKmh: Int, dtMillis: Long): Double {
        val base = if (current.isFinite()) current else 0.0
        val dt = dtMillis.coerceIn(0L, MAX_DT_MILLIS)
        val speed = speedKmh.coerceAtLeast(0)
        val distanceKm = speed.toDouble() * dt.toDouble() / MILLIS_PER_HOUR
        val next = (base + distanceKm).coerceAtMost(MAX_ODOMETER_KM)
        return maxOf(next, base)
    }
}
