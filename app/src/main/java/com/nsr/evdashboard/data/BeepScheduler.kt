package com.nsr.evdashboard.data

/**
 * Beeps to play for one alert evaluation step.
 *
 * @property shiftBeep play one Shift_Alert beep now (Requirement 15.3).
 * @property lowEnergyBeeps number of Low_Energy_Alert beeps to play now, 0 or
 *   [BeepScheduler.LOW_ENERGY_BEEP_COUNT] (Requirement 16.4).
 */
data class BeepDecision(
    val shiftBeep: Boolean,
    val lowEnergyBeeps: Int,
) {
    val isSilent: Boolean get() = !shiftBeep && lowEnergyBeeps == 0

    companion object {
        val NONE = BeepDecision(shiftBeep = false, lowEnergyBeeps = 0)
    }
}

/**
 * Pure beep timing logic for [AlertManager]. Has no Android dependencies so it can be
 * unit-tested on the JVM.
 *
 * - Shift_Alert: while the alert is active and its beep option is on, one beep is due whenever
 *   at least [shiftMinIntervalMillis] has passed since the previous shift beep. The last beep
 *   time is kept across alert on/off cycles, so two shift beeps are never closer than the
 *   interval (Requirement 15.3).
 * - Low_Energy_Alert: when the caller reports an inactive → active transition and the beep
 *   option is on, [lowEnergyBeepCount] beeps are due once (Requirement 16.4).
 *
 * `nowMillis` must come from a monotonic clock (e.g. `SystemClock.elapsedRealtime()`).
 * Not thread-safe; callers must serialize access.
 */
class BeepScheduler(
    private val shiftMinIntervalMillis: Long = SHIFT_MIN_INTERVAL_MILLIS,
    private val lowEnergyBeepCount: Int = LOW_ENERGY_BEEP_COUNT,
) {
    init {
        require(shiftMinIntervalMillis >= 0) { "shiftMinIntervalMillis must be >= 0" }
        require(lowEnergyBeepCount >= 0) { "lowEnergyBeepCount must be >= 0" }
    }

    private var lastShiftBeepAtMillis: Long? = null

    /**
     * @param nowMillis current monotonic time.
     * @param shiftActive Shift_Alert state after this step.
     * @param shiftBeepEnabled the "Beep Shift Alert" setting.
     * @param lowEnergyRisingEdge true only on the step where Low_Energy_Alert went from
     *   inactive to active.
     * @param lowEnergyBeepEnabled the "Beep Low Energy" setting.
     */
    fun evaluate(
        nowMillis: Long,
        shiftActive: Boolean,
        shiftBeepEnabled: Boolean,
        lowEnergyRisingEdge: Boolean,
        lowEnergyBeepEnabled: Boolean,
    ): BeepDecision {
        val shiftBeep = shiftActive && shiftBeepEnabled && shiftIntervalElapsed(nowMillis)
        if (shiftBeep) lastShiftBeepAtMillis = nowMillis

        val lowEnergyBeeps = if (lowEnergyRisingEdge && lowEnergyBeepEnabled) lowEnergyBeepCount else 0

        return if (!shiftBeep && lowEnergyBeeps == 0) {
            BeepDecision.NONE
        } else {
            BeepDecision(shiftBeep = shiftBeep, lowEnergyBeeps = lowEnergyBeeps)
        }
    }

    private fun shiftIntervalElapsed(nowMillis: Long): Boolean {
        val last = lastShiftBeepAtMillis ?: return true
        return nowMillis - last >= shiftMinIntervalMillis
    }

    companion object {
        /** Minimum gap between Shift_Alert beeps (Requirement 15.3). */
        const val SHIFT_MIN_INTERVAL_MILLIS: Long = 2_000L

        /** Beeps played when Low_Energy_Alert becomes active (Requirement 16.4). */
        const val LOW_ENERGY_BEEP_COUNT: Int = 3
    }
}
