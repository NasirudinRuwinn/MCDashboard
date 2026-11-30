package com.nsr.evdashboard.domain.model

import java.time.LocalTime

/** Auto Day/Night configuration (Requirement 11). */
data class DayNightConfig(
    val enabled: Boolean,
    val source: DayNightSource,
    val dayStart: LocalTime = LocalTime.of(6, 0),
    val nightStart: LocalTime = LocalTime.of(18, 0),
    val manualVariant: ThemeVariant = ThemeVariant.NIGHT,
)

/** All persisted user settings (Requirement 28). Defaults follow the requirements. */
data class SettingsState(
    val themeId: BuiltInTheme = BuiltInTheme.EV_NEON_RGB,
    val dayNight: DayNightConfig = DayNightConfig(false, DayNightSource.TIME),
    val vehicleMode: VehicleMode = VehicleMode.MANUAL_KARBU,
    val rpmMax: Int = 12000,
    val redlineRpm: Int = 9500,
    val shiftRpm: Int = 9000,
    val rpmConfigManuallySet: Boolean = false,
    val odometerKm: Double = 0.0,
    val lowEnergyThreshold: Int = 15,     // 5..50
    val serviceIntervalKm: Int = 2000,    // 500..20000
    val lastServiceOdoKm: Double = 0.0,
    val beepShiftAlert: Boolean = false,
    val beepLowEnergy: Boolean = false,
    val keepScreenOn: Boolean = true,
    val demoMode: Boolean = false,
    val autoSimulationFallback: Boolean = true,
    val miniMapEnabled: Boolean = false,
    val leanCalibrationOffset: Float = 0f,
)
