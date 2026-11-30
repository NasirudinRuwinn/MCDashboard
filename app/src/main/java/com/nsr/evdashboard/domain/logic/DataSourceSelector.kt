package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.DataSource

/**
 * Pure selection of the active [DataSource] (Requirement 21.1–21.4).
 *
 * Priority:
 * 1. Demo_Mode active → [DataSource.SIMULATION] (21.1)
 * 2. Connection_State is [ConnectionState.CONNECTED] → [DataSource.BLE] (21.2)
 * 3. Auto_Simulation_Fallback active → [DataSource.SIMULATION] (21.3)
 * 4. Otherwise → [DataSource.NONE] (21.4)
 */
object DataSourceSelector {

    fun select(
        demoMode: Boolean,
        connectionState: ConnectionState,
        autoSimulationFallback: Boolean,
    ): DataSource = when {
        demoMode -> DataSource.SIMULATION
        connectionState == ConnectionState.CONNECTED -> DataSource.BLE
        autoSimulationFallback -> DataSource.SIMULATION
        else -> DataSource.NONE
    }
}
