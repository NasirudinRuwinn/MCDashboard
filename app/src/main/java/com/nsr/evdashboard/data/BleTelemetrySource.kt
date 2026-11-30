package com.nsr.evdashboard.data

import com.nsr.evdashboard.data.ble.BleManager
import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.TelemetryFrame
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The parts of the BLE link that [TelemetryRepository] needs. Lets the repository run in JVM
 * tests with a fake link instead of a real [BleManager].
 */
interface BleTelemetrySource {

    /** Current BLE Connection_State. */
    val connectionState: StateFlow<ConnectionState>

    /** Valid frames received over BLE, in arrival order (hot; no replay expected). */
    val frames: Flow<TelemetryFrame>

    /** Parser errors plus Frame_Assembler overflows (Requirement 25.6). */
    val corruptPacketCount: StateFlow<Int>
}

/** Exposes a [BleManager] as a [BleTelemetrySource] without changing [BleManager]. */
class BleManagerTelemetrySource(private val bleManager: BleManager) : BleTelemetrySource {
    override val connectionState: StateFlow<ConnectionState> get() = bleManager.connectionState
    override val frames: Flow<TelemetryFrame> get() = bleManager.frames
    override val corruptPacketCount: StateFlow<Int> get() = bleManager.corruptPacketCount
}
