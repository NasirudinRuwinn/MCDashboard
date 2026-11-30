package com.nsr.evdashboard.data.sensor

import com.nsr.evdashboard.domain.model.MotionReading
import kotlinx.coroutines.flow.StateFlow

/**
 * Lean angle and G-force from the phone's accelerometer and gyroscope (Requirement 19).
 *
 * Sensors are active only between [start] and [stop] (foreground only).
 */
interface MotionSensorService {

    /**
     * `false` when the phone lacks an accelerometer or a gyroscope. The dashboard then shows
     * "Sensor tidak tersedia" (Requirement 19.6) and [motion] never changes.
     */
    val sensorsAvailable: Boolean

    /**
     * Latest reading, updated at the sensor rate (≥ 20 Hz) while started (Requirement 19.1).
     * [MotionReading.leanAngleDeg] is calibrated and limited to −60°..+60°, positive to the right;
     * G-force is in g.
     */
    val motion: StateFlow<MotionReading>

    /** Maximum lean to the left and right since the last [resetMax] (Requirement 19.5). */
    val maxLean: StateFlow<LeanExtremes>

    /** Registers the sensor listeners. Safe to call repeatedly. */
    fun start()

    /** Unregisters the sensor listeners. Safe to call repeatedly. */
    fun stop()

    /**
     * Takes the current phone orientation as the zero lean angle and persists the offset
     * (Requirements 19.3, 19.4). Does nothing until a first reading is available.
     */
    fun calibrate()

    /** Resets the maximum left/right lean to 0 (Requirement 19.5). */
    fun resetMax()
}
