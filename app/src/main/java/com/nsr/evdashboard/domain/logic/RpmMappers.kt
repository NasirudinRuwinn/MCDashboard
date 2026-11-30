package com.nsr.evdashboard.domain.logic

/**
 * Colour zone of one RPM_Bar_Meter segment (Requirement 3.3).
 * The UI maps each zone to the low / mid / redline colour of the active theme.
 */
enum class RpmZone { LOW, MID, REDLINE }

/**
 * Maps an RPM value to the RPM_Bar_Meter segments (Requirements 3.2, 3.3, 3.4).
 *
 * Segment `i` (0-based) lights up exactly when
 * `floor(min(rpm, rpmMax) / rpmMax * totalSegments) >= i + 1`,
 * i.e. when `rpm * totalSegments >= (i + 1) * rpmMax`. That RPM is called the
 * segment's threshold below.
 */
object RpmSegmentMapper {

    const val DEFAULT_SEGMENTS: Int = 20

    /**
     * Number of lit segments: `floor(min(rpm, rpmMax) / rpmMax * totalSegments)`.
     *
     * Uses integer (Long) arithmetic, so there is no floating-point rounding and no overflow.
     * Negative `rpm` counts as 0. Returns 0 when `rpmMax` or `totalSegments` is not positive.
     * The result is always in `0..totalSegments` and never decreases as `rpm` increases.
     */
    fun litSegments(rpm: Int, rpmMax: Int, totalSegments: Int = DEFAULT_SEGMENTS): Int {
        if (rpmMax <= 0 || totalSegments <= 0) return 0
        val clamped = rpm.coerceIn(0, rpmMax).toLong()
        // Both operands are non-negative, so integer division equals floor.
        return (clamped * totalSegments / rpmMax).toInt()
    }

    /**
     * Colour zone of segment [index] (0-based, low RPM first).
     *
     * - REDLINE when the segment's threshold is at or above [redlineRpm]. A lit REDLINE segment
     *   therefore always means `rpm >= redlineRpm`.
     * - MID when the threshold is at or above half of [redlineRpm].
     * - LOW otherwise.
     *
     * Zones never go "down" as [index] increases (LOW, then MID, then REDLINE).
     * [index] is coerced into `0 until totalSegments`. Returns LOW when `rpmMax` or
     * `totalSegments` is not positive.
     */
    fun segmentZone(
        index: Int,
        rpmMax: Int,
        redlineRpm: Int,
        totalSegments: Int = DEFAULT_SEGMENTS,
    ): RpmZone {
        if (rpmMax <= 0 || totalSegments <= 0) return RpmZone.LOW
        val i = index.coerceIn(0, totalSegments - 1).toLong()
        // threshold = (i + 1) * rpmMax / totalSegments; compare without division.
        val thresholdScaled = (i + 1) * rpmMax          // threshold * totalSegments
        val redlineScaled = redlineRpm.toLong() * totalSegments
        return when {
            thresholdScaled >= redlineScaled -> RpmZone.REDLINE
            thresholdScaled * 2 >= redlineScaled -> RpmZone.MID
            else -> RpmZone.LOW
        }
    }
}

/**
 * Maps an RPM value to the RPM_Gauge needle angle (Requirements 2.4, 2.5).
 */
object RpmAngleMapper {

    /** Default arc: starts at 135° (bottom-left) and sweeps 270° clockwise. */
    const val DEFAULT_ARC_START: Float = 135f
    const val DEFAULT_ARC_SWEEP: Float = 270f

    /**
     * Needle angle in degrees: `arcStart + arcSweep * min(rpm, rpmMax) / rpmMax`.
     *
     * - `rpm > rpmMax` gives the same angle as `rpmMax` (Requirement 2.4).
     * - Negative `rpm` gives the same angle as 0.
     * - For `arcSweep >= 0` the angle never decreases as `rpm` increases (Requirement 2.5).
     *   Float division, multiplication by a non-negative factor, and addition are all monotonic
     *   under IEEE rounding, so this also holds for the computed Float value.
     * - Returns `arcStart` when `rpmMax` is not positive.
     */
    fun angleDegrees(
        rpm: Int,
        rpmMax: Int,
        arcStart: Float = DEFAULT_ARC_START,
        arcSweep: Float = DEFAULT_ARC_SWEEP,
    ): Float {
        if (rpmMax <= 0) return arcStart
        val fraction = rpm.coerceIn(0, rpmMax).toFloat() / rpmMax.toFloat()
        return arcStart + arcSweep * fraction
    }
}
