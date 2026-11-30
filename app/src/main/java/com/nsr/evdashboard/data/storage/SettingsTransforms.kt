package com.nsr.evdashboard.data.storage

import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.VehicleMode

/** Pure state transitions used by [SettingsStore] implementations; testable without a device. */
object SettingsTransforms {

    /**
     * Changes the vehicle mode (Requirement 12.3). When the user has never set the RPM values
     * manually, the mode's default RPM_Max / Redline_RPM / Shift_RPM are applied (Requirement 12.4).
     */
    fun withVehicleMode(state: SettingsState, mode: VehicleMode): SettingsState {
        if (state.rpmConfigManuallySet) return state.copy(vehicleMode = mode)
        val defaults = mode.defaultRpmConfig()
        return state.copy(
            vehicleMode = mode,
            rpmMax = defaults.rpmMax,
            redlineRpm = defaults.redlineRpm,
            shiftRpm = defaults.shiftRpm,
        )
    }

    /**
     * Stores RPM values entered by the user and marks them as manually set, so later vehicle
     * mode changes keep them. Callers validate the values with `SettingsValidator` first.
     */
    fun withManualRpmConfig(state: SettingsState, rpmMax: Int, redlineRpm: Int, shiftRpm: Int): SettingsState =
        state.copy(
            rpmMax = rpmMax,
            redlineRpm = redlineRpm,
            shiftRpm = shiftRpm,
            rpmConfigManuallySet = true,
        )

    /** "Servis Selesai": last service odometer becomes the current odometer (Requirement 17.5). */
    fun withServiceDone(state: SettingsState): SettingsState =
        state.copy(lastServiceOdoKm = state.odometerKm)
}
