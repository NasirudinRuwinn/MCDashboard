package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.ServiceStatus

/**
 * Pure service reminder logic (Requirement 17.2, 17.3, 17.4).
 */
object ServiceReminderCalculator {

    /** Lower bound (inclusive) of the DUE_SOON range in km (Requirement 17.3). */
    const val DUE_SOON_MIN_KM: Double = 1.0

    /** Upper bound (inclusive) of the DUE_SOON range in km (Requirement 17.3). */
    const val DUE_SOON_MAX_KM: Double = 200.0

    /**
     * Remaining distance until the next service in km:
     * last service odometer + service interval − current odometer (Requirement 17.2).
     *
     * The result is negative once the service is overdue.
     */
    fun remainingKm(lastServiceOdo: Double, intervalKm: Int, odometer: Double): Double =
        lastServiceOdo + intervalKm.toDouble() - odometer

    /**
     * Service status for a remaining distance:
     * - [ServiceStatus.OVERDUE] when [remainingKm] ≤ 0 (Requirement 17.4)
     * - [ServiceStatus.DUE_SOON] when 1 ≤ [remainingKm] ≤ 200 (Requirement 17.3)
     * - [ServiceStatus.OK] otherwise, including values between 0 and 1 km
     *   and NaN.
     */
    fun status(remainingKm: Double): ServiceStatus = when {
        remainingKm <= 0.0 -> ServiceStatus.OVERDUE
        remainingKm >= DUE_SOON_MIN_KM && remainingKm <= DUE_SOON_MAX_KM -> ServiceStatus.DUE_SOON
        else -> ServiceStatus.OK
    }
}
