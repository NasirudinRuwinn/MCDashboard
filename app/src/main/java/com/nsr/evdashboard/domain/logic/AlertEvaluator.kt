package com.nsr.evdashboard.domain.logic

/**
 * Pure hysteresis logic for Shift_Alert (Requirement 15.1, 15.2) and
 * Low_Energy_Alert (Requirement 16.2, 16.3).
 *
 * Each function takes the previous alert state plus the latest reading and
 * returns the next alert state. Inside the hysteresis band the previous state
 * is kept, which prevents flicker when the value hovers around the threshold.
 */
object AlertEvaluator {

    /** Shift_Alert turns off only once rpm drops below shiftRpm minus this margin. */
    const val SHIFT_HYSTERESIS_RPM: Int = 200

    /** Low_Energy_Alert turns off only once fuel rises above threshold plus this margin. */
    const val LOW_ENERGY_HYSTERESIS_PERCENT: Int = 3

    /**
     * - `rpm >= shiftRpm` → active
     * - `rpm < shiftRpm - 200` → inactive
     * - otherwise → keep [active]
     *
     * Arithmetic is done in Long so extreme Int inputs cannot overflow.
     */
    fun nextShiftAlert(active: Boolean, rpm: Int, shiftRpm: Int): Boolean {
        val value = rpm.toLong()
        val activateAt = shiftRpm.toLong()
        val deactivateBelow = activateAt - SHIFT_HYSTERESIS_RPM
        return when {
            value >= activateAt -> true
            value < deactivateBelow -> false
            else -> active
        }
    }

    /**
     * - `fuel <= threshold` → active
     * - `fuel > threshold + 3` → inactive
     * - otherwise → keep [active]
     *
     * Arithmetic is done in Long so extreme Int inputs cannot overflow.
     */
    fun nextLowEnergyAlert(active: Boolean, fuel: Int, threshold: Int): Boolean {
        val value = fuel.toLong()
        val activateAtOrBelow = threshold.toLong()
        val deactivateAbove = activateAtOrBelow + LOW_ENERGY_HYSTERESIS_PERCENT
        return when {
            value <= activateAtOrBelow -> true
            value > deactivateAbove -> false
            else -> active
        }
    }
}
