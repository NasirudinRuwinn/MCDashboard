package com.nsr.evdashboard.domain.model

import kotlinx.serialization.Serializable

/**
 * One telemetry packet from the ESP32, matching the BLE JSON payload
 * `{"spd":42,"rpm":6200,"fuel":78,"left":0,"right":1,"hb":0}`.
 *
 * Valid ranges are exposed in [Companion] (Requirement 25.1, 21.6).
 */
@Serializable
data class TelemetryFrame(
    val spd: Int,    // 0..300 km/h
    val rpm: Int,    // 0..20000
    val fuel: Int,   // 0..100 %
    val left: Int,   // 0 | 1
    val right: Int,  // 0 | 1
    val hb: Int,     // 0 | 1
) {
    /** True when every field is within its valid Telemetry_Frame range. */
    fun isValid(): Boolean =
        spd in SPD && rpm in RPM && fuel in FUEL &&
            left in BOOL && right in BOOL && hb in BOOL

    companion object {
        val ZERO = TelemetryFrame(spd = 0, rpm = 0, fuel = 0, left = 0, right = 0, hb = 0)
        val SPD: IntRange = 0..300
        val RPM: IntRange = 0..20000
        val FUEL: IntRange = 0..100
        val BOOL: IntRange = 0..1
    }
}

/** Current telemetry shown on the dashboard, built from the last valid [TelemetryFrame]. */
data class TelemetryState(
    val frame: TelemetryFrame = TelemetryFrame.ZERO,
    val lastValidAtMillis: Long = 0,
    val isStale: Boolean = false,      // Requirement 23.4 (> 3 seconds without a valid frame)
)
