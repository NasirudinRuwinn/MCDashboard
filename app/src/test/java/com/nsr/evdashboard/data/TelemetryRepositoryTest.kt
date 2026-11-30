@file:OptIn(ExperimentalCoroutinesApi::class)

package com.nsr.evdashboard.data

import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.data.storage.SettingsTransforms
import com.nsr.evdashboard.domain.logic.OdometerCalculator
import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.domain.model.TelemetryState
import com.nsr.evdashboard.domain.model.VehicleMode
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Unit tests of [TelemetryRepository] with a fake BLE link, a fake simulation flow and an
 * in-memory [SettingsStore], driven with virtual time (task 9.3).
 *
 * The repository runs in `TestScope.backgroundScope` with [SharingStarted.Eagerly] and uses
 * the test scheduler as its clock. Every input is followed by `runCurrent()` before asserting.
 *
 * Note on virtual time: `advanceTimeBy(n)` runs tasks scheduled strictly before
 * `currentTime + n`; the following `runCurrent()` runs a timer due exactly at the new time.
 *
 * Requirements: 1.4, 21.1, 21.2, 21.3, 21.4, 23.4, 25.4, 25.6.
 */
class TelemetryRepositoryTest : FunSpec({

    // ---------------------------------------------------------------------------------------
    // Data_Source selection and switching (Requirements 21.1–21.4, 1.4)
    // ---------------------------------------------------------------------------------------

    context("Data_Source switching (Requirements 21.1, 21.2, 21.4, 1.4)") {

        test("NONE shows ZERO, CONNECTED switches to BLE, Demo_Mode forces SIMULATION") {
            runTest {
                val h = RepoTestHarness(this, SettingsState(autoSimulationFallback = false))
                runCurrent()

                // DISCONNECTED without fallback: NONE with a zero frame (21.4, 1.4).
                h.repo.dataSource.value shouldBe DataSource.NONE
                h.repo.telemetryState.value.frame shouldBe TelemetryFrame.ZERO
                h.repo.telemetryState.value.isStale shouldBe false
                h.bleFrames.subscriptionCount.value shouldBe 0
                h.simFrames.subscriptionCount.value shouldBe 0

                // CONNECTED: BLE frames are shown (21.2).
                h.connection.value = ConnectionState.CONNECTED
                runCurrent()
                h.repo.dataSource.value shouldBe DataSource.BLE
                h.bleFrames.subscriptionCount.value shouldBe 1
                h.emitBle(REPO_BLE_FRAME)
                h.repo.telemetryState.value.frame shouldBe REPO_BLE_FRAME

                // Demo_Mode wins over CONNECTED (21.1); BLE is no longer collected.
                h.store.update { it.copy(demoMode = true) }
                runCurrent()
                h.repo.dataSource.value shouldBe DataSource.SIMULATION
                h.bleFrames.subscriptionCount.value shouldBe 0
                h.simFrames.subscriptionCount.value shouldBe 1
                h.emitSim(REPO_SIM_FRAME)
                h.repo.telemetryState.value.frame shouldBe REPO_SIM_FRAME

                // A BLE frame arriving while SIMULATION is active is not shown.
                h.emitBle(REPO_BLE_FRAME_2)
                h.repo.telemetryState.value.frame shouldBe REPO_SIM_FRAME

                // Demo_Mode off while CONNECTED: back to BLE, simulation stops.
                h.store.update { it.copy(demoMode = false) }
                runCurrent()
                h.repo.dataSource.value shouldBe DataSource.BLE
                h.simFrames.subscriptionCount.value shouldBe 0
                h.emitBle(REPO_BLE_FRAME_2)
                h.repo.telemetryState.value.frame shouldBe REPO_BLE_FRAME_2

                // Disconnect without fallback: NONE resets the display to zero (21.4, 1.4).
                h.connection.value = ConnectionState.DISCONNECTED
                runCurrent()
                h.repo.dataSource.value shouldBe DataSource.NONE
                h.bleFrames.subscriptionCount.value shouldBe 0
                h.repo.telemetryState.value.frame shouldBe TelemetryFrame.ZERO
                h.repo.telemetryState.value.isStale shouldBe false
            }
        }
    }

    context("Auto_Simulation_Fallback (Requirements 21.3, 21.4)") {

        test("fallback runs the simulation whenever BLE is not CONNECTED, and turning it off gives NONE") {
            runTest {
                val h = RepoTestHarness(this, SettingsState(autoSimulationFallback = true))
                runCurrent()

                // DISCONNECTED with fallback: SIMULATION (21.3).
                h.repo.dataSource.value shouldBe DataSource.SIMULATION
                h.simFrames.subscriptionCount.value shouldBe 1
                h.emitSim(REPO_SIM_FRAME)
                h.repo.telemetryState.value.frame shouldBe REPO_SIM_FRAME

                // CONNECTED takes over from the fallback.
                h.connection.value = ConnectionState.CONNECTED
                runCurrent()
                h.repo.dataSource.value shouldBe DataSource.BLE
                h.simFrames.subscriptionCount.value shouldBe 0
                h.bleFrames.subscriptionCount.value shouldBe 1

                // Link lost: RECONNECTING is not CONNECTED, so the simulation resumes (21.3).
                h.connection.value = ConnectionState.RECONNECTING
                runCurrent()
                h.repo.dataSource.value shouldBe DataSource.SIMULATION
                h.bleFrames.subscriptionCount.value shouldBe 0
                h.simFrames.subscriptionCount.value shouldBe 1

                // Fallback turned off while not CONNECTED: NONE (21.4).
                h.store.update { it.copy(autoSimulationFallback = false) }
                runCurrent()
                h.repo.dataSource.value shouldBe DataSource.NONE
                h.simFrames.subscriptionCount.value shouldBe 0
                h.repo.telemetryState.value.frame shouldBe TelemetryFrame.ZERO
            }
        }
    }

    context("SourcedTelemetryFrame tagging") {

        test("frames carry their source and the receive time of the repository clock") {
            runTest {
                val h = RepoTestHarness(this, SettingsState(autoSimulationFallback = false))
                runCurrent()
                h.connection.value = ConnectionState.CONNECTED
                runCurrent()

                val collected = mutableListOf<SourcedTelemetryFrame>()
                backgroundScope.launch { h.repo.frames.collect { collected += it } }
                runCurrent()
                // The replayed event is the BLE activation marker, which is not a frame.
                collected.shouldBeEmpty()

                h.emitBle(REPO_BLE_FRAME)                 // t = 0
                advanceTimeBy(500L)
                h.emitBle(REPO_BLE_FRAME_2)               // t = 500
                h.store.update { it.copy(demoMode = true) }
                runCurrent()
                advanceTimeBy(100L)
                h.emitSim(REPO_SIM_FRAME)                 // t = 600

                collected shouldContainExactly listOf(
                    SourcedTelemetryFrame(REPO_BLE_FRAME, 0L, DataSource.BLE),
                    SourcedTelemetryFrame(REPO_BLE_FRAME_2, 500L, DataSource.BLE),
                    SourcedTelemetryFrame(REPO_SIM_FRAME, 600L, DataSource.SIMULATION),
                )
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Stale data detection (Requirement 23.4)
    // ---------------------------------------------------------------------------------------

    context("stale BLE data after 3 s without a valid frame (Requirement 23.4)") {

        test("turns stale exactly 3 s after the last frame and recovers on the next frame") {
            runTest {
                val h = RepoTestHarness(this, SettingsState(autoSimulationFallback = false))
                h.connection.value = ConnectionState.CONNECTED
                runCurrent()

                h.emitBle(REPO_BLE_FRAME)                 // t = 0
                advanceTimeBy(2_999L)
                runCurrent()
                h.repo.telemetryState.value.isStale shouldBe false

                advanceTimeBy(1L)                         // t = 3000
                runCurrent()
                h.repo.telemetryState.value shouldBe TelemetryState(
                    frame = REPO_BLE_FRAME,
                    lastValidAtMillis = 0L,
                    isStale = true,
                )

                h.emitBle(REPO_BLE_FRAME_2)               // t = 3000
                h.repo.telemetryState.value shouldBe TelemetryState(
                    frame = REPO_BLE_FRAME_2,
                    lastValidAtMillis = 3_000L,
                    isStale = false,
                )

                advanceTimeBy(3_000L)                     // t = 6000
                runCurrent()
                h.repo.telemetryState.value.isStale shouldBe true
            }
        }

        test("every valid frame restarts the 3 s timer") {
            runTest {
                val h = RepoTestHarness(this, SettingsState(autoSimulationFallback = false))
                h.connection.value = ConnectionState.CONNECTED
                runCurrent()

                h.emitBle(REPO_BLE_FRAME)                 // t = 0
                advanceTimeBy(2_000L)
                h.emitBle(REPO_BLE_FRAME_2)               // t = 2000
                advanceTimeBy(2_999L)                     // t = 4999
                runCurrent()
                h.repo.telemetryState.value.isStale shouldBe false

                advanceTimeBy(1L)                         // t = 5000
                runCurrent()
                h.repo.telemetryState.value.isStale shouldBe true
            }
        }

        test("CONNECTED without any frame turns stale 3 s after BLE became the source") {
            runTest {
                val h = RepoTestHarness(this, SettingsState(autoSimulationFallback = false))
                runCurrent()
                h.connection.value = ConnectionState.CONNECTED
                runCurrent()
                h.repo.telemetryState.value.isStale shouldBe false

                advanceTimeBy(3_000L)
                runCurrent()
                h.repo.telemetryState.value.isStale shouldBe true
                h.repo.telemetryState.value.frame shouldBe TelemetryFrame.ZERO
            }
        }

        test("SIMULATION and NONE never turn stale") {
            runTest {
                val h = RepoTestHarness(this, SettingsState(autoSimulationFallback = true))
                runCurrent()
                h.emitSim(REPO_SIM_FRAME)
                advanceTimeBy(10_000L)
                runCurrent()
                h.repo.dataSource.value shouldBe DataSource.SIMULATION
                h.repo.telemetryState.value.isStale shouldBe false

                h.store.update { it.copy(autoSimulationFallback = false) }
                runCurrent()
                advanceTimeBy(10_000L)
                runCurrent()
                h.repo.dataSource.value shouldBe DataSource.NONE
                h.repo.telemetryState.value.isStale shouldBe false
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Invalid frames and the corrupt packet counter (Requirements 25.4, 25.6)
    // ---------------------------------------------------------------------------------------

    context("invalid frames (Requirements 25.4, 25.6)") {

        test("out-of-range BLE frames leave Telemetry_State unchanged and are counted") {
            runTest {
                val h = RepoTestHarness(this, SettingsState(autoSimulationFallback = false))
                h.connection.value = ConnectionState.CONNECTED
                runCurrent()
                h.repo.corruptPacketCount.value shouldBe 0

                h.emitBle(REPO_BLE_FRAME)                 // t = 0
                val lastValid = TelemetryState(REPO_BLE_FRAME, lastValidAtMillis = 0L, isStale = false)
                h.repo.telemetryState.value shouldBe lastValid

                advanceTimeBy(1_000L)                     // t = 1000
                h.emitBle(REPO_BLE_FRAME.copy(spd = 301))
                h.repo.telemetryState.value shouldBe lastValid
                h.repo.corruptPacketCount.value shouldBe 1

                h.emitBle(REPO_BLE_FRAME.copy(left = 2))
                h.emitBle(REPO_BLE_FRAME.copy(rpm = -1))
                h.repo.telemetryState.value shouldBe lastValid
                h.repo.corruptPacketCount.value shouldBe 3

                // Invalid frames do not restart the stale timer.
                advanceTimeBy(2_000L)                     // t = 3000
                runCurrent()
                h.repo.telemetryState.value shouldBe lastValid.copy(isStale = true)
            }
        }

        test("the counter sums BLE parser/assembler errors and frames rejected by the repository") {
            runTest {
                val h = RepoTestHarness(this, SettingsState(autoSimulationFallback = false))
                h.bleCorrupt.value = 4
                runCurrent()
                h.repo.corruptPacketCount.value shouldBe 4

                h.connection.value = ConnectionState.CONNECTED
                runCurrent()
                h.emitBle(REPO_BLE_FRAME.copy(fuel = 101))
                h.repo.corruptPacketCount.value shouldBe 5

                // Parser errors inside the BLE layer never reach the repository as frames.
                h.bleCorrupt.value = 6
                runCurrent()
                h.repo.corruptPacketCount.value shouldBe 8
                h.repo.telemetryState.value.frame shouldBe TelemetryFrame.ZERO
            }
        }

        test("an out-of-range simulation frame is dropped and counted as well") {
            runTest {
                val h = RepoTestHarness(this, SettingsState(demoMode = true))
                runCurrent()
                h.emitSim(REPO_SIM_FRAME)

                h.emitSim(REPO_SIM_FRAME.copy(hb = 5))
                h.repo.telemetryState.value.frame shouldBe REPO_SIM_FRAME
                h.repo.corruptPacketCount.value shouldBe 1
            }
        }
    }
})

// -------------------------------------------------------------------------------------------
// Private helpers (prefixed names to avoid clashes with other test files in this package)
// -------------------------------------------------------------------------------------------

private val REPO_BLE_FRAME = TelemetryFrame(spd = 42, rpm = 6_200, fuel = 78, left = 0, right = 1, hb = 0)
private val REPO_BLE_FRAME_2 = TelemetryFrame(spd = 55, rpm = 7_100, fuel = 77, left = 1, right = 0, hb = 1)
private val REPO_SIM_FRAME = TelemetryFrame(spd = 90, rpm = 9_000, fuel = 60, left = 0, right = 0, hb = 1)

/** Builds a [TelemetryRepository] around fake sources that the test drives directly. */
private class RepoTestHarness(private val scope: TestScope, initialSettings: SettingsState) {
    val connection = MutableStateFlow(ConnectionState.DISCONNECTED)
    val bleFrames = MutableSharedFlow<TelemetryFrame>(extraBufferCapacity = 64)
    val bleCorrupt = MutableStateFlow(0)
    val simFrames = MutableSharedFlow<TelemetryFrame>(extraBufferCapacity = 64)
    val store = RepoFakeSettingsStore(initialSettings)

    private val ble = object : BleTelemetrySource {
        override val connectionState: StateFlow<ConnectionState> = connection
        override val frames: Flow<TelemetryFrame> = bleFrames
        override val corruptPacketCount: StateFlow<Int> = bleCorrupt
    }

    val repo = TelemetryRepository(
        ble = ble,
        simulationFrames = { simFrames },
        settingsStore = store,
        scope = scope.backgroundScope,
        nowMillis = { scope.testScheduler.currentTime },
        sharingStarted = SharingStarted.Eagerly,
    )

    /** Sends a BLE notification frame (dropped if BLE is not collected) and settles. */
    fun emitBle(frame: TelemetryFrame) {
        bleFrames.tryEmit(frame) shouldBe true
        scope.runCurrent()
    }

    /** Sends a simulation frame (dropped if the simulation is not collected) and settles. */
    fun emitSim(frame: TelemetryFrame) {
        simFrames.tryEmit(frame) shouldBe true
        scope.runCurrent()
    }
}

/** In-memory [SettingsStore]; settings changes are visible to collectors immediately. */
private class RepoFakeSettingsStore(initial: SettingsState) : SettingsStore {
    val state = MutableStateFlow(initial)

    override val settings: Flow<SettingsState> get() = state

    override val odometer: Flow<Double> get() = state.map { it.odometerKm }

    override suspend fun update(transform: (SettingsState) -> SettingsState) {
        state.update(transform)
    }

    override suspend fun setOdometer(km: Double) {
        if (!km.isFinite()) return
        val value = km.coerceIn(0.0, OdometerCalculator.MAX_ODOMETER_KM)
        state.update { it.copy(odometerKm = value) }
    }

    override suspend fun setVehicleMode(mode: VehicleMode) {
        update { SettingsTransforms.withVehicleMode(it, mode) }
    }

    override suspend fun setManualRpmConfig(rpmMax: Int, redlineRpm: Int, shiftRpm: Int) {
        update { SettingsTransforms.withManualRpmConfig(it, rpmMax, redlineRpm, shiftRpm) }
    }

    override suspend fun markServiceDone() {
        update(SettingsTransforms::withServiceDone)
    }

    override suspend fun setLeanCalibrationOffset(offsetDeg: Float) {
        update { it.copy(leanCalibrationOffset = offsetDeg) }
    }
}
