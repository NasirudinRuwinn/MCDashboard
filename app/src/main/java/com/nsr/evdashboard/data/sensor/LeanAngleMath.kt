package com.nsr.evdashboard.data.sensor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Pure lean angle / G-force math for Requirement 19. No Android imports, so it runs on the JVM.
 *
 * Assumed mount (documented in README-level terms):
 * - The phone sits on the handlebar with the screen facing the rider. It may be held in portrait
 *   or landscape; sensor vectors are first remapped to *screen* coordinates with
 *   [LeanAngleMath.remapToScreen], so "screen up" is always the reference.
 * - The screen may be tilted back (pitch) by any moderate angle. Pitch is estimated from the
 *   slowly filtered gravity vector, so it does not need to be configured.
 * - Residual mount roll is removed by the user calibration (Requirement 19.3).
 *
 * Screen coordinates follow Android sensor conventions: +x to the right of the screen, +y to the
 * top of the screen, +z out of the screen toward the rider.
 *
 * Sign conventions: lean angle is positive when the motorcycle leans to the RIGHT and negative
 * to the LEFT. Lateral G is positive toward the right, longitudinal G is positive when
 * accelerating and negative when braking.
 */

/** A 3-axis sensor vector (accelerometer in m/s², gyroscope in rad/s). */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    val norm: Float get() = sqrt(x * x + y * y + z * z)
}

/** Lateral and longitudinal G-force in units of g. */
data class GForce(val lateral: Float, val longitudinal: Float)

/** Maximum lean to each side since the last reset, both as non-negative degrees (Requirement 19.5). */
data class LeanExtremes(val maxLeftDeg: Float = 0f, val maxRightDeg: Float = 0f)

object LeanAngleMath {

    /** Displayed Lean_Angle range is −60°..+60° (Requirement 19.1). */
    const val MAX_LEAN_DEG = 60f

    /** Internal limit for the raw (uncalibrated) filter state. */
    const val MAX_RAW_LEAN_DEG = 90f

    /** Standard gravity in m/s², used to express acceleration in g. */
    const val STANDARD_GRAVITY = 9.80665f

    private val RAD_TO_DEG = (180.0 / PI).toFloat()
    private val DEG_TO_RAD = (PI / 180.0).toFloat()
    private const val EPSILON = 1e-3f

    /**
     * Remaps a device-frame vector to screen coordinates for the given display rotation, expressed
     * in quarter turns (the value of `Display.getRotation()`: 0, 1 = 90°, 2 = 180°, 3 = 270°).
     * The z axis is perpendicular to the screen and is unchanged.
     */
    fun remapToScreen(v: Vec3, rotationQuarterTurns: Int): Vec3 = when (rotationQuarterTurns.mod(4)) {
        0 -> v
        1 -> Vec3(-v.y, v.x, v.z)
        2 -> Vec3(-v.x, -v.y, v.z)
        else -> Vec3(v.y, -v.x, v.z)
    }

    /**
     * Lean angle in degrees estimated from one accelerometer sample in screen coordinates.
     * Uses the y/z plane magnitude as the "upright" component, so screen pitch does not inflate the
     * angle. Returns `null` for a zero or non-finite vector.
     */
    fun accelLeanDeg(accel: Vec3): Float? {
        if (!accel.isFinite()) return null
        val upright = hypot(accel.y, accel.z)
        if (upright < EPSILON && abs(accel.x) < EPSILON) return null
        return atan2(-accel.x, upright) * RAD_TO_DEG
    }

    /**
     * Roll rate of the motorcycle in degrees per second, from a gyroscope sample and the gravity
     * estimate (both in screen coordinates). The roll axis is the bike's forward axis, which lies
     * in the screen's y/z plane perpendicular to "up"; with an upright screen this is `−gyro.z`.
     */
    fun leanRateDegPerSec(gyro: Vec3, gravity: Vec3): Float {
        val n = hypot(gravity.y, gravity.z)
        val rateRad = if (n < EPSILON) {
            -gyro.z
        } else {
            (gyro.y * gravity.z - gyro.z * gravity.y) / n
        }
        return rateRad * RAD_TO_DEG
    }

    /**
     * One complementary filter step. Integrates [rateDegPerSec] over [dtSec] and, when
     * [accelDeg] is not `null`, blends toward it with weight `dt / (timeConstant + dt)`.
     * The result is limited to ±[MAX_RAW_LEAN_DEG]. A non-positive [dtSec] returns [previousDeg].
     */
    fun complementaryStep(
        previousDeg: Float,
        rateDegPerSec: Float,
        dtSec: Float,
        accelDeg: Float?,
        timeConstantSec: Float,
    ): Float {
        if (dtSec <= 0f || !dtSec.isFinite()) return previousDeg
        val predicted = previousDeg + rateDegPerSec * dtSec
        val blended = if (accelDeg == null) {
            predicted
        } else {
            val alpha = timeConstantSec / (timeConstantSec + dtSec)
            alpha * predicted + (1f - alpha) * accelDeg
        }
        return if (blended.isFinite()) {
            blended.coerceIn(-MAX_RAW_LEAN_DEG, MAX_RAW_LEAN_DEG)
        } else {
            previousDeg
        }
    }

    /**
     * `true` when the accelerometer magnitude is within [band] (fraction of g) of 1 g, i.e. the
     * sample is dominated by gravity and can correct gyro drift. In a cornering bike the measured
     * magnitude is about `g / cos(lean)`, so corner samples are excluded and the gyro carries the
     * angle through the turn.
     */
    fun isAccelTrustworthy(accel: Vec3, band: Float): Boolean {
        val ratio = accel.norm / STANDARD_GRAVITY
        return ratio.isFinite() && abs(ratio - 1f) <= band
    }

    /** Limits a lean angle to ±[MAX_LEAN_DEG]; NaN becomes 0 (Requirement 19.1). */
    fun clampLean(deg: Float): Float =
        if (deg.isNaN()) 0f else deg.coerceIn(-MAX_LEAN_DEG, MAX_LEAN_DEG)

    /**
     * Calibrated, unclamped lean: [rawDeg] minus the calibration offset. A non-finite offset is
     * treated as 0.
     */
    fun calibratedLeanUnclampedDeg(rawDeg: Float, offsetDeg: Float): Float =
        rawDeg - (if (offsetDeg.isFinite()) offsetDeg else 0f)

    /**
     * Displayed Lean_Angle: [rawDeg] minus the calibration [offsetDeg], clamped to ±60°
     * (Requirements 19.1, 19.3).
     */
    fun calibratedLeanDeg(rawDeg: Float, offsetDeg: Float): Float =
        clampLean(calibratedLeanUnclampedDeg(rawDeg, offsetDeg))

    /**
     * Lateral and longitudinal G-force in g.
     *
     * @param accel current accelerometer sample (screen coordinates, m/s²).
     * @param gravity slowly filtered accelerometer vector, used only for the screen pitch.
     * @param leanDeg calibrated (true) lean angle of the motorcycle, positive to the right.
     *
     * Lateral G is measured along the world-horizontal axis perpendicular to the heading, so a
     * steady corner at lean θ reads about `tan(θ)`. Longitudinal G is measured along the bike's
     * forward axis.
     */
    fun gForce(accel: Vec3, gravity: Vec3, leanDeg: Float): GForce {
        val n = hypot(gravity.y, gravity.z)
        val cosPitch = if (n < EPSILON) 1f else gravity.y / n
        val sinPitch = if (n < EPSILON) 0f else gravity.z / n
        val lean = (if (leanDeg.isFinite()) leanDeg else 0f) * DEG_TO_RAD

        // Component along the bike's "up" axis and along its forward axis.
        val alongBikeUp = accel.y * cosPitch + accel.z * sinPitch
        val alongForward = accel.y * sinPitch - accel.z * cosPitch

        val lateral = (accel.x * cos(lean) + alongBikeUp * sin(lean)) / STANDARD_GRAVITY
        val longitudinal = alongForward / STANDARD_GRAVITY
        return GForce(
            lateral = if (lateral.isFinite()) lateral else 0f,
            longitudinal = if (longitudinal.isFinite()) longitudinal else 0f,
        )
    }

    /** Updates the maximum left/right lean with a displayed lean angle (Requirement 19.5). */
    fun updateExtremes(current: LeanExtremes, leanDeg: Float): LeanExtremes {
        val lean = clampLean(leanDeg)
        return when {
            lean > current.maxRightDeg -> current.copy(maxRightDeg = lean)
            -lean > current.maxLeftDeg -> current.copy(maxLeftDeg = -lean)
            else -> current
        }
    }

    private fun Vec3.isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
}

/**
 * Stateful complementary filter built on [LeanAngleMath]. Pure Kotlin and not thread-safe; the
 * caller serializes access. All vectors are in screen coordinates; timestamps are in nanoseconds
 * (sensor event time).
 *
 * @param timeConstantSec how quickly the accelerometer corrects gyro drift. Longer values follow
 *   corners better and drift-correct more slowly.
 * @param gravityTimeConstantSec low-pass time constant of the gravity estimate used for the
 *   screen pitch. It is long so that sustained acceleration or braking does not shift the pitch.
 * @param accelTrustBand see [LeanAngleMath.isAccelTrustworthy].
 * @param maxGapSec a gyro gap longer than this re-seeds the angle from the accelerometer.
 */
class LeanAngleFilter(
    private val timeConstantSec: Float = DEFAULT_TIME_CONSTANT_SEC,
    private val gravityTimeConstantSec: Float = DEFAULT_GRAVITY_TIME_CONSTANT_SEC,
    private val accelTrustBand: Float = DEFAULT_ACCEL_TRUST_BAND,
    private val maxGapSec: Float = DEFAULT_MAX_GAP_SEC,
) {
    /** Latest accelerometer sample, or `null` before the first one. */
    var lastAccel: Vec3? = null
        private set

    /** Slowly filtered accelerometer vector, or `null` before the first sample. */
    var gravity: Vec3? = null
        private set

    /** Raw (uncalibrated) lean angle in degrees, or `null` until it can be computed. */
    var rawLeanDeg: Float? = null
        private set

    private var lastAccelNanos = 0L
    private var lastGyroNanos = 0L

    /** Feeds an accelerometer sample. */
    fun onAccelerometer(accel: Vec3, timestampNanos: Long) {
        val previous = gravity
        gravity = if (previous == null || lastAccelNanos == 0L) {
            accel
        } else {
            val dt = (timestampNanos - lastAccelNanos) / NANOS_PER_SECOND
            if (dt <= 0f || dt > maxGapSec) {
                accel
            } else {
                val k = dt / (gravityTimeConstantSec + dt)
                Vec3(
                    previous.x + k * (accel.x - previous.x),
                    previous.y + k * (accel.y - previous.y),
                    previous.z + k * (accel.z - previous.z),
                )
            }
        }
        lastAccel = accel
        lastAccelNanos = timestampNanos
        if (rawLeanDeg == null) rawLeanDeg = LeanAngleMath.accelLeanDeg(accel)
    }

    /**
     * Feeds a gyroscope sample and returns the updated raw lean angle, or `null` while no
     * accelerometer sample has arrived yet.
     */
    fun onGyroscope(gyro: Vec3, timestampNanos: Long): Float? {
        val accel = lastAccel ?: return null
        val gravityNow = gravity ?: accel
        val previousLean = rawLeanDeg
        val dt = if (lastGyroNanos == 0L) -1f else (timestampNanos - lastGyroNanos) / NANOS_PER_SECOND
        lastGyroNanos = timestampNanos

        val accelDeg = LeanAngleMath.accelLeanDeg(accel)
        rawLeanDeg = if (previousLean == null || dt <= 0f || dt > maxGapSec) {
            accelDeg ?: previousLean
        } else {
            LeanAngleMath.complementaryStep(
                previousDeg = previousLean,
                rateDegPerSec = LeanAngleMath.leanRateDegPerSec(gyro, gravityNow),
                dtSec = dt,
                accelDeg = accelDeg?.takeIf { LeanAngleMath.isAccelTrustworthy(accel, accelTrustBand) },
                timeConstantSec = timeConstantSec,
            )
        }
        return rawLeanDeg
    }

    /** Clears all state; the next samples re-seed the filter (e.g. after a display rotation). */
    fun reset() {
        lastAccel = null
        gravity = null
        rawLeanDeg = null
        lastAccelNanos = 0L
        lastGyroNanos = 0L
    }

    companion object {
        const val DEFAULT_TIME_CONSTANT_SEC = 3f
        const val DEFAULT_GRAVITY_TIME_CONSTANT_SEC = 5f
        const val DEFAULT_ACCEL_TRUST_BAND = 0.05f
        const val DEFAULT_MAX_GAP_SEC = 0.5f
        private const val NANOS_PER_SECOND = 1_000_000_000f
    }
}
