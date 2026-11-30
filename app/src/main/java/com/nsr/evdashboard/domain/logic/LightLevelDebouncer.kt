package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.ThemeVariant

/**
 * Pure debouncer that turns ambient light readings into a Day/Night variant
 * (Requirement 11.4).
 *
 * - Switches to DAY once lux has stayed strictly above [dayLuxThreshold] (1000 lux) for at
 *   least [holdMillis] (5 s), measured from the first sample of the uninterrupted bright run.
 * - Switches to NIGHT once lux has stayed strictly below [nightLuxThreshold] (200 lux) for at
 *   least [holdMillis].
 * - Any reading in between (inclusive bounds), or a NaN reading, interrupts both runs; the
 *   previous variant is kept.
 * - A timestamp earlier than the previous sample (clock jump) restarts both runs but keeps the
 *   current variant.
 *
 * The switch is evaluated only when a sample arrives. Not thread-safe; call [update] from a
 * single coroutine/thread.
 */
class LightLevelDebouncer(
    initialVariant: ThemeVariant = ThemeVariant.NIGHT,
    private val dayLuxThreshold: Float = DAY_LUX_THRESHOLD,
    private val nightLuxThreshold: Float = NIGHT_LUX_THRESHOLD,
    private val holdMillis: Long = HOLD_MILLIS,
) {

    init {
        require(nightLuxThreshold < dayLuxThreshold) {
            "nightLuxThreshold ($nightLuxThreshold) must be < dayLuxThreshold ($dayLuxThreshold)"
        }
        require(holdMillis >= 0) { "holdMillis must be >= 0, was $holdMillis" }
    }

    /** Variant currently applied. */
    var current: ThemeVariant = initialVariant
        private set

    private var brightSinceMillis: Long? = null
    private var darkSinceMillis: Long? = null
    private var lastTimestampMillis: Long? = null

    /**
     * Records a light reading and returns the resulting variant.
     *
     * @param timestampMillis monotonic timestamp of the reading in milliseconds.
     * @param lux ambient light level in lux.
     */
    fun update(timestampMillis: Long, lux: Float): ThemeVariant {
        val last = lastTimestampMillis
        if (last != null && timestampMillis < last) {
            brightSinceMillis = null
            darkSinceMillis = null
        }
        lastTimestampMillis = timestampMillis

        when {
            lux > dayLuxThreshold -> {
                darkSinceMillis = null
                val since = brightSinceMillis ?: timestampMillis.also { brightSinceMillis = it }
                if (timestampMillis - since >= holdMillis) current = ThemeVariant.DAY
            }

            lux < nightLuxThreshold -> {
                brightSinceMillis = null
                val since = darkSinceMillis ?: timestampMillis.also { darkSinceMillis = it }
                if (timestampMillis - since >= holdMillis) current = ThemeVariant.NIGHT
            }

            else -> {
                // Mid-range or NaN: interrupt both runs, keep the previous variant.
                brightSinceMillis = null
                darkSinceMillis = null
            }
        }
        return current
    }

    /** Clears the run history and sets the current variant, e.g. when the source changes. */
    fun reset(variant: ThemeVariant = current) {
        current = variant
        brightSinceMillis = null
        darkSinceMillis = null
        lastTimestampMillis = null
    }

    companion object {
        /** DAY when lux is above this value (Requirement 11.4). */
        const val DAY_LUX_THRESHOLD: Float = 1000f

        /** NIGHT when lux is below this value (Requirement 11.4). */
        const val NIGHT_LUX_THRESHOLD: Float = 200f

        /** Minimum duration a condition must hold before switching (Requirement 11.4). */
        const val HOLD_MILLIS: Long = 5_000L
    }
}
