package com.nsr.evdashboard.domain.model

enum class ConnectionState { DISCONNECTED, SCANNING, CONNECTING, CONNECTED, RECONNECTING }

enum class DataSource { BLE, SIMULATION, NONE }

/** Default RPM_Max / Redline_RPM / Shift_RPM for a [VehicleMode] (Requirement 12.4). */
data class RpmConfig(
    val rpmMax: Int,
    val redlineRpm: Int,
    val shiftRpm: Int,
)

enum class VehicleMode {
    MANUAL_KARBU,
    DIGITAL_EV;

    /**
     * Default RPM configuration applied when the user has not set RPM values manually.
     * MANUAL_KARBU: 12000 / 9500 / 9000, DIGITAL_EV: 8000 / 7000 / 6500.
     */
    fun defaultRpmConfig(): RpmConfig = when (this) {
        MANUAL_KARBU -> RpmConfig(rpmMax = 12000, redlineRpm = 9500, shiftRpm = 9000)
        DIGITAL_EV -> RpmConfig(rpmMax = 8000, redlineRpm = 7000, shiftRpm = 6500)
    }
}

enum class RidingStyle { ECO, NORMAL, POWER }

enum class ServiceStatus { OK, DUE_SOON, OVERDUE }

enum class BuiltInTheme { EV_NEON_RGB, CYBER_CYAN, STEALTH_AMBER }

enum class ThemeVariant { DAY, NIGHT }

enum class DayNightSource { TIME, SYSTEM, LIGHT_SENSOR }
