package com.nsr.evdashboard.domain.logic

/**
 * Pure exponential backoff policy for BLE auto-reconnect (Requirement 23.1).
 *
 * Delay sequence in seconds for attempt index 0, 1, 2, ...:
 * 1, 2, 4, 8, 16, 30, 30, 30, ...
 */
object BackoffPolicy {

    /** Upper bound of the reconnect delay in seconds. */
    const val MAX_DELAY_SECONDS: Int = 30

    /**
     * Returns `min(2^attemptIndex, 30)` seconds.
     *
     * - A negative [attemptIndex] is treated as 0 (delay of 1 second).
     * - No overflow for large indices: 2^5 = 32 already exceeds the cap, so any
     *   index ≥ 5 returns [MAX_DELAY_SECONDS] without computing the power.
     */
    fun delaySeconds(attemptIndex: Int): Int {
        val i = attemptIndex.coerceAtLeast(0)
        if (i >= CAP_EXPONENT) return MAX_DELAY_SECONDS
        return minOf(1 shl i, MAX_DELAY_SECONDS)
    }

    /** Smallest exponent where 2^i exceeds [MAX_DELAY_SECONDS] (2^5 = 32). */
    private const val CAP_EXPONENT: Int = 5
}
