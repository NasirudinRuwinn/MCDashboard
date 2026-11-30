@file:OptIn(ExperimentalCoroutinesApi::class)

package com.nsr.evdashboard.data

import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.data.storage.SettingsTransforms
import com.nsr.evdashboard.domain.logic.OdometerCalculator
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.domain.model.VehicleMode
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Unit tests of [OdometerService] fed with a fake [SourcedTelemetryFrame] flow, a fake
 * Data_Source flow and an in-memory [SettingsStore] that records every odometer write (task 9.3).
 *
 * Frames carry explicit `receivedAtMillis`, so Δt is controlled by the test. At 180 km/h a
 * frame 1000 ms after the previous one adds exactly 0.05 km (180 × 1000 / 3 600 000).
 *
 * Requirements: 7.4, 7.5, 7.6, 7.7.
 */
class OdometerServiceTest : FunSpec({

    context("loading (Requirement 7.6)") {

        test("start() loads the stored Odometer_Value") {
            runTest {
                val h = OdoTestHarness(this, storedKm = 1_234.5, source = DataSource.BLE)
                h.service.odometer.value shouldBe 0.0

                h.start()

                h.service.odometer.value shouldBe 1_234.5
                h.store.odometerWrites.shouldBeEmpty()
            }
        }
    }

    context("saving every 0.1 km (Requirement 7.4)") {

        test("BLE distance is saved each time it grew by 0.1 km since the last save") {
            runTest {
                val h = OdoTestHarness(this, storedKm = 50.0, source = DataSource.BLE)
                h.start()

                h.emit(atMillis = 0L, speed = 180, source = DataSource.BLE)       // first frame: 0 km
                h.service.odometer.value shouldBe 50.0

                h.emit(atMillis = 1_000L, speed = 180, source = DataSource.BLE)   // 50.05
                h.service.odometer.value shouldBe (50.05 plusOrMinus ODO_EPS)
                h.store.odometerWrites.shouldBeEmpty()

                h.emit(atMillis = 2_000L, speed = 180, source = DataSource.BLE)   // 50.10 → save
                h.store.odometerWrites.size shouldBe 1
                h.store.odometerWrites[0] shouldBe (50.1 plusOrMinus ODO_EPS)

                h.emit(atMillis = 3_000L, speed = 180, source = DataSource.BLE)   // 50.15
                h.store.odometerWrites.size shouldBe 1

                h.emit(atMillis = 4_000L, speed = 180, source = DataSource.BLE)   // 50.20 → save
                h.store.odometerWrites.size shouldBe 2
                h.store.odometerWrites[1] shouldBe (50.2 plusOrMinus ODO_EPS)
                h.store.state.value.odometerKm shouldBe (50.2 plusOrMinus ODO_EPS)
                h.service.odometer.value shouldBe (50.2 plusOrMinus ODO_EPS)
            }
        }
    }

    context("saving when going to background (Requirement 7.5)") {

        test("flush() saves the unsaved remainder once and stop() saves and stops counting") {
            runTest {
                val h = OdoTestHarness(this, storedKm = 50.0, source = DataSource.BLE)
                h.start()

                h.emit(atMillis = 0L, speed = 180, source = DataSource.BLE)
                h.emit(atMillis = 1_000L, speed = 180, source = DataSource.BLE)   // 50.05, below the step
                h.store.odometerWrites.shouldBeEmpty()

                h.service.flush()
                h.store.odometerWrites.size shouldBe 1
                h.store.odometerWrites[0] shouldBe (50.05 plusOrMinus ODO_EPS)
                h.store.state.value.odometerKm shouldBe (50.05 plusOrMinus ODO_EPS)

                // Nothing changed since: no second write.
                h.service.flush()
                h.store.odometerWrites.size shouldBe 1

                // The flush also reset the 0.1 km baseline: 50.10 is only 0.05 km after it.
                h.emit(atMillis = 2_000L, speed = 180, source = DataSource.BLE)
                h.store.odometerWrites.size shouldBe 1

                h.service.stop()
                h.store.odometerWrites.size shouldBe 2
                h.store.odometerWrites[1] shouldBe (50.1 plusOrMinus ODO_EPS)

                // Stopped: later frames are not collected.
                h.emit(atMillis = 3_000L, speed = 180, source = DataSource.BLE)
                h.service.odometer.value shouldBe (50.1 plusOrMinus ODO_EPS)
                h.store.odometerWrites.size shouldBe 2
            }
        }
    }

    context("simulation distance (Requirement 7.7)") {

        test("SIMULATION distance is shown on top of the stored value but never saved") {
            runTest {
                val h = OdoTestHarness(this, storedKm = 50.0, source = DataSource.SIMULATION)
                h.start()

                // 11 frames 1 s apart: 10 intervals × 0.05 km = 0.5 km of simulated distance.
                for (i in 0..10) {
                    h.emit(atMillis = i * 1_000L, speed = 180, source = DataSource.SIMULATION)
                }
                h.service.odometer.value shouldBe (50.5 plusOrMinus ODO_EPS)
                h.store.odometerWrites.shouldBeEmpty()

                // Neither flush nor the 0.1 km rule writes simulated distance.
                h.service.flush()
                h.store.odometerWrites.shouldBeEmpty()
                h.store.state.value.odometerKm shouldBe 50.0

                // Switching to BLE shows the real odometer without the simulated distance.
                h.dataSource.value = DataSource.BLE
                runCurrent()
                h.service.odometer.value shouldBe 50.0

                // First BLE frame after the source change adds nothing; then 0.1 km is saved.
                h.emit(atMillis = 11_000L, speed = 180, source = DataSource.BLE)
                h.emit(atMillis = 12_000L, speed = 180, source = DataSource.BLE)
                h.emit(atMillis = 13_000L, speed = 180, source = DataSource.BLE)
                h.store.odometerWrites.size shouldBe 1
                h.store.odometerWrites[0] shouldBe (50.1 plusOrMinus ODO_EPS)

                // The simulated distance is kept in memory for the next SIMULATION period.
                h.dataSource.value = DataSource.SIMULATION
                runCurrent()
                h.service.odometer.value shouldBe (50.6 plusOrMinus ODO_EPS)

                // Background with only simulated distance pending: nothing new to save.
                h.service.stop()
                h.store.odometerWrites.size shouldBe 1
                h.store.state.value.odometerKm shouldBe (50.1 plusOrMinus ODO_EPS)
            }
        }
    }
})

// -------------------------------------------------------------------------------------------
// Private helpers (prefixed names to avoid clashes with other test files in this package)
// -------------------------------------------------------------------------------------------

/** Tolerance for sums of 0.05 km steps in floating point. */
private const val ODO_EPS = 1e-9

private fun odoFrame(speed: Int): TelemetryFrame =
    TelemetryFrame(spd = speed, rpm = 5_000, fuel = 80, left = 0, right = 0, hb = 0)

/** Builds an [OdometerService] around fake inputs that the test drives directly. */
private class OdoTestHarness(
    private val scope: TestScope,
    storedKm: Double,
    source: DataSource,
) {
    val frames = MutableSharedFlow<SourcedTelemetryFrame>(extraBufferCapacity = 64)
    val dataSource = MutableStateFlow(source)
    val store = OdoFakeSettingsStore(SettingsState(odometerKm = storedKm))

    val service = OdometerService(
        frames = frames,
        dataSource = dataSource,
        settingsStore = store,
        scope = scope.backgroundScope,
    )

    /** Starts the service and lets it load the stored value and subscribe to the inputs. */
    fun start() {
        service.start()
        scope.runCurrent()
    }

    /** Sends one frame received at [atMillis] (dropped when the service is stopped) and settles. */
    fun emit(atMillis: Long, speed: Int, source: DataSource) {
        frames.tryEmit(SourcedTelemetryFrame(odoFrame(speed), atMillis, source)) shouldBe true
        scope.runCurrent()
    }
}

/** In-memory [SettingsStore] that records every [setOdometer] call. */
private class OdoFakeSettingsStore(initial: SettingsState) : SettingsStore {
    val state = MutableStateFlow(initial)
    val odometerWrites = mutableListOf<Double>()

    override val settings: Flow<SettingsState> get() = state

    override val odometer: Flow<Double> get() = state.map { it.odometerKm }

    override suspend fun update(transform: (SettingsState) -> SettingsState) {
        state.update(transform)
    }

    override suspend fun setOdometer(km: Double) {
        if (!km.isFinite()) return
        val value = km.coerceIn(0.0, OdometerCalculator.MAX_ODOMETER_KM)
        odometerWrites += value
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
