package com.nsr.evdashboard.data.storage

import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.VehicleMode
import kotlinx.coroutines.flow.Flow

/**
 * Persistent store for user settings and the odometer value (Requirement 28).
 *
 * The corrupt packet counter is not persisted; it lives in memory in the BLE/repository layer.
 */
interface SettingsStore {

    /** Current settings; emits defaults for missing or corrupt values (Requirement 28.4). */
    val settings: Flow<SettingsState>

    /** Atomically reads, transforms, and persists the settings (Requirement 28.1). */
    suspend fun update(transform: (SettingsState) -> SettingsState)

    /** Persisted Odometer_Value in km (same value as [SettingsState.odometerKm]). */
    val odometer: Flow<Double>

    /**
     * Persists [km] as Odometer_Value (Requirement 7.4, 7.5, 13.3). Values are clamped to
     * 0.0..999999.9; non-finite values are ignored.
     */
    suspend fun setOdometer(km: Double)

    /** Changes Vehicle_Mode and applies its default RPM config unless set manually (Requirement 12.3, 12.4). */
    suspend fun setVehicleMode(mode: VehicleMode) {
        update { SettingsTransforms.withVehicleMode(it, mode) }
    }

    /** Saves user-entered RPM values and marks them as manually set (Requirement 12.5). */
    suspend fun setManualRpmConfig(rpmMax: Int, redlineRpm: Int, shiftRpm: Int) {
        update { SettingsTransforms.withManualRpmConfig(it, rpmMax, redlineRpm, shiftRpm) }
    }

    /** "Servis Selesai": stores the current odometer as the last service odometer (Requirement 17.5). */
    suspend fun markServiceDone() {
        update(SettingsTransforms::withServiceDone)
    }

    /** Stores the lean angle calibration offset (Requirement 19.4). */
    suspend fun setLeanCalibrationOffset(offsetDeg: Float) {
        update { it.copy(leanCalibrationOffset = offsetDeg) }
    }
}
