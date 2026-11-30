package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.RidingInput
import com.nsr.evdashboard.domain.model.RidingStyle
import kotlin.math.abs

/**
 * Pure riding style classification (Requirement 14.1, 14.2, 14.3).
 *
 * Priority: POWER → ECO → NORMAL. Exactly one [RidingStyle] is returned for every input.
 *
 * - POWER: `rpm ≥ 70% rpmMax` or acceleration `≥ 5 km/h/s`.
 * - ECO: not POWER, `speed > 0`, `rpm < 50% rpmMax`, `|acceleration| < 2 km/h/s`,
 *   and those ECO conditions have held for at least 3 seconds (`lowRpmStableMillis ≥ 3000`).
 * - NORMAL: otherwise.
 *
 * Percentage thresholds use integer arithmetic on Long to avoid floating point rounding
 * and overflow. A non-positive `rpmMax` is treated as 1.
 */
object RidingStyleClassifier {

    /** POWER when rpm reaches this percentage of RPM_Max (Requirement 14.1). */
    const val POWER_RPM_PERCENT: Long = 70L

    /** POWER when acceleration reaches this value in km/h per second (Requirement 14.1). */
    const val POWER_ACCEL_KMH_PER_SEC: Double = 5.0

    /** ECO requires rpm below this percentage of RPM_Max (Requirement 14.2). */
    const val ECO_RPM_PERCENT: Long = 50L

    /** ECO requires |acceleration| below this value in km/h per second (Requirement 14.2). */
    const val ECO_MAX_ABS_ACCEL_KMH_PER_SEC: Double = 2.0

    /** ECO conditions must hold for at least this long (Requirement 14.2). */
    const val ECO_MIN_STABLE_MILLIS: Long = 3_000L

    fun classify(input: RidingInput): RidingStyle = when {
        isPowerCondition(input.rpm, input.rpmMax, input.accelKmhPerSec) -> RidingStyle.POWER
        isEcoCondition(input.speedKmh, input.rpm, input.rpmMax, input.accelKmhPerSec) &&
            input.lowRpmStableMillis >= ECO_MIN_STABLE_MILLIS -> RidingStyle.ECO
        else -> RidingStyle.NORMAL
    }

    /** True when `rpm ≥ 70% rpmMax` or `accel ≥ 5 km/h/s`. NaN acceleration never triggers POWER. */
    fun isPowerCondition(rpm: Int, rpmMax: Int, accelKmhPerSec: Double): Boolean {
        val max = rpmMax.coerceAtLeast(1).toLong()
        val highRpm = rpm.toLong() * 100L >= POWER_RPM_PERCENT * max
        val hardAccel = accelKmhPerSec >= POWER_ACCEL_KMH_PER_SEC
        return highRpm || hardAccel
    }

    /**
     * Instantaneous ECO condition without the duration requirement:
     * `speed > 0`, `rpm < 50% rpmMax`, and `|accel| < 2 km/h/s`. NaN acceleration is never ECO.
     */
    fun isEcoCondition(speedKmh: Int, rpm: Int, rpmMax: Int, accelKmhPerSec: Double): Boolean {
        val max = rpmMax.coerceAtLeast(1).toLong()
        val moving = speedKmh > 0
        val lowRpm = rpm.toLong() * 100L < ECO_RPM_PERCENT * max
        val steady = abs(accelKmhPerSec) < ECO_MAX_ABS_ACCEL_KMH_PER_SEC
        return moving && lowRpm && steady
    }
}
