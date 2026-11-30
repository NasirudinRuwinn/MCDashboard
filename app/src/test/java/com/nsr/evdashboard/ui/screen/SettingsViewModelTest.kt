@file:OptIn(ExperimentalCoroutinesApi::class)

package com.nsr.evdashboard.ui.screen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.domain.logic.OdometerCalculator
import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.VehicleMode
import com.nsr.evdashboard.ui.screen.settings.SettingsViewModel
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/**
 * Unit tests of [SettingsViewModel] (task 14.4) with an in-memory [SettingsStore] that logs every
 * write. The odometer lambdas stand in for OdometerService: `setOdometer` records and stores the
 * value, `flushOdometer` writes an in-memory odometer that is ahead of the stored one.
 *
 * `Dispatchers.Main` (used by `viewModelScope`) runs on the test scheduler; `uiState` and
 * `messages` are collected in the background so their latest values can be asserted.
 *
 * Requirements: 12.4, 12.6, 13.4, 17.5 (plus 16.1 and 17.1 input ranges).
 */
class SettingsViewModelTest : FunSpec({

    context("input validation (Requirements 12.6, 13.4, 16.1, 17.1)") {

        test("invalid RPM values are rejected with a message naming the valid range and not saved") {
            setTest(SettingsState()) { h ->
                val vm = h.viewModel

                vm.onRpmMaxChange("8000")
                vm.onRedlineRpmChange("9000")
                vm.onShiftRpmChange("7000")
                vm.saveRpmConfig()
                runCurrent()
                vm.uiState.value.rpmError shouldBe "Redline RPM harus antara 0 dan RPM Max (8000)."
                // The rejected draft stays in the field.
                vm.uiState.value.rpmMaxText shouldBe "8000"
                vm.uiState.value.redlineRpmText shouldBe "9000"

                vm.onRedlineRpmChange("7000")
                vm.onShiftRpmChange("8500")
                vm.saveRpmConfig()
                runCurrent()
                vm.uiState.value.rpmError shouldBe "Shift RPM harus antara 0 dan RPM Max (8000)."

                vm.onRpmMaxChange("500")
                vm.saveRpmConfig()
                runCurrent()
                vm.uiState.value.rpmError shouldBe "RPM Max harus antara 1000 dan 20000."

                vm.onRpmMaxChange("abc")
                vm.saveRpmConfig()
                runCurrent()
                vm.uiState.value.rpmError shouldBe SettingsViewModel.RPM_MAX_NOT_A_NUMBER
                vm.uiState.value.rpmError shouldBe "RPM Max harus berupa angka bulat antara 1000 dan 20000."

                h.store.operations.shouldBeEmpty()
                h.store.state.value shouldBe SettingsState()
                h.messages.shouldBeEmpty()
            }
        }

        test("invalid odometer input is rejected with a message, a valid value is saved") {
            setTest(SettingsState(odometerKm = 10.0)) { h ->
                val vm = h.viewModel
                val range = "Rentang valid 0,0 hingga 999999,9 km."
                val rejected = listOf(
                    "-5" to "Odometer tidak boleh negatif. $range",
                    "abc" to "Odometer harus berupa angka. $range",
                    "1000000" to "Odometer melebihi batas maksimum. $range",
                    "12.34" to "Odometer maksimal satu angka desimal. $range",
                )
                for ((input, message) in rejected) {
                    vm.onOdometerChange(input)
                    vm.saveOdometer()
                    runCurrent()
                    vm.uiState.value.odometerError shouldBe message
                    vm.uiState.value.odometerText shouldBe input
                }
                h.setOdometerCalls.shouldBeEmpty()
                h.store.operations.shouldBeEmpty()
                h.store.state.value.odometerKm shouldBe 10.0

                // Comma as decimal separator is accepted (Requirement 13.1).
                vm.onOdometerChange("12345,6")
                vm.saveOdometer()
                runCurrent()
                h.setOdometerCalls shouldContainExactly listOf(12345.6)
                h.store.state.value.odometerKm shouldBe 12345.6
                vm.uiState.value.odometerError shouldBe null
                vm.uiState.value.odometerText shouldBe "12345.6"
                h.messages shouldContain "Odometer diatur ke 12345.6 km."
            }
        }

        test("out-of-range low energy threshold and service interval are rejected and not saved") {
            setTest(SettingsState()) { h ->
                val vm = h.viewModel

                for (input in listOf("4", "51")) {
                    vm.onLowEnergyThresholdChange(input)
                    vm.saveLowEnergyThreshold()
                    runCurrent()
                    vm.uiState.value.lowEnergyThresholdError shouldBe
                        "Ambang energi rendah harus antara 5% dan 50%."
                }
                vm.onLowEnergyThresholdChange("x")
                vm.saveLowEnergyThreshold()
                runCurrent()
                vm.uiState.value.lowEnergyThresholdError shouldBe SettingsViewModel.LOW_ENERGY_NOT_A_NUMBER

                for (input in listOf("499", "20001")) {
                    vm.onServiceIntervalChange(input)
                    vm.saveServiceInterval()
                    runCurrent()
                    vm.uiState.value.serviceIntervalError shouldBe
                        "Interval servis harus antara 500 dan 20000 km."
                }
                vm.onServiceIntervalChange("")
                vm.saveServiceInterval()
                runCurrent()
                vm.uiState.value.serviceIntervalError shouldBe SettingsViewModel.SERVICE_INTERVAL_NOT_A_NUMBER

                h.store.operations.shouldBeEmpty()
                h.store.state.value.lowEnergyThreshold shouldBe 15
                h.store.state.value.serviceIntervalKm shouldBe 2000
                h.messages.shouldBeEmpty()
            }
        }
    }

    context("Servis Selesai (Requirement 17.5)") {

        test("flushes the in-memory odometer first, then stores it as the last service odometer") {
            // The stored value lags the in-memory OdometerService value (< 0.1 km).
            setTest(SettingsState(odometerKm = 1_234.4, lastServiceOdoKm = 0.0)) { h ->
                h.inMemoryOdometerKm = 1_234.5

                h.viewModel.markServiceDone()
                runCurrent()

                val ops = h.store.operations
                ops.indexOf(SET_OP_FLUSH) shouldBeLessThan ops.indexOf(SET_OP_MARK_SERVICE_DONE)
                ops.indexOf(SET_OP_FLUSH) shouldBe 0
                // Uses the flushed value, not the stale stored 1234.4.
                h.store.state.value.lastServiceOdoKm shouldBe 1_234.5
                h.store.state.value.odometerKm shouldBe 1_234.5
                h.messages shouldContain "Servis dicatat pada odometer 1234.5 km."
            }
        }
    }

    context("Vehicle_Mode defaults (Requirement 12.4)") {

        test("changing Vehicle_Mode applies the mode's default RPM values when not set manually") {
            setTest(SettingsState()) { h ->
                val vm = h.viewModel
                // An unsaved draft is dropped so the field shows the new mode's value.
                vm.onRpmMaxChange("9999")

                vm.selectVehicleMode(VehicleMode.DIGITAL_EV)
                runCurrent()
                with(h.store.state.value) {
                    vehicleMode shouldBe VehicleMode.DIGITAL_EV
                    rpmMax shouldBe 8000
                    redlineRpm shouldBe 7000
                    shiftRpm shouldBe 6500
                    rpmConfigManuallySet shouldBe false
                }
                vm.uiState.value.rpmMaxText shouldBe "8000"
                vm.uiState.value.redlineRpmText shouldBe "7000"
                vm.uiState.value.shiftRpmText shouldBe "6500"

                vm.selectVehicleMode(VehicleMode.MANUAL_KARBU)
                runCurrent()
                with(h.store.state.value) {
                    vehicleMode shouldBe VehicleMode.MANUAL_KARBU
                    rpmMax shouldBe 12000
                    redlineRpm shouldBe 9500
                    shiftRpm shouldBe 9000
                }
            }
        }

        test("changing Vehicle_Mode keeps RPM values the user saved manually") {
            setTest(SettingsState()) { h ->
                val vm = h.viewModel
                vm.onRpmMaxChange("10000")
                vm.onRedlineRpmChange("8500")
                vm.onShiftRpmChange("8000")
                vm.saveRpmConfig()
                runCurrent()
                vm.uiState.value.rpmError shouldBe null
                h.messages shouldContain SettingsViewModel.MSG_RPM_SAVED
                h.store.state.value.rpmConfigManuallySet shouldBe true

                vm.selectVehicleMode(VehicleMode.DIGITAL_EV)
                runCurrent()
                with(h.store.state.value) {
                    vehicleMode shouldBe VehicleMode.DIGITAL_EV
                    rpmMax shouldBe 10000
                    redlineRpm shouldBe 8500
                    shiftRpm shouldBe 8000
                }
                vm.uiState.value.rpmMaxText shouldBe "10000"
            }
        }
    }
})

// -------------------------------------------------------------------------------------------
// Private helpers (prefixed names to avoid clashes with other test files in this package)
// -------------------------------------------------------------------------------------------

private const val SET_OP_FLUSH = "flushOdometer"
private const val SET_OP_MARK_SERVICE_DONE = "markServiceDone"

/**
 * Runs [body] with `Dispatchers.Main` on the test scheduler and a [SetHarness]. The ViewModel
 * is registered in a [ViewModelStore] and cleared afterwards, which cancels `viewModelScope`.
 */
private fun setTest(
    initial: SettingsState,
    body: suspend TestScope.(SetHarness) -> Unit,
): TestResult = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    val viewModelStore = ViewModelStore()
    try {
        val harness = SetHarness(this, viewModelStore, initial)
        runCurrent()
        this.body(harness)
    } finally {
        viewModelStore.clear()
        runCurrent()
        Dispatchers.resetMain()
    }
}

private class SetHarness(
    scope: TestScope,
    viewModelStore: ViewModelStore,
    initial: SettingsState,
) {
    val store = SetFakeSettingsStore(initial)
    val setOdometerCalls = mutableListOf<Double>()

    /** Odometer held by the (stand-in) OdometerService; written by `flushOdometer`. */
    var inMemoryOdometerKm: Double = initial.odometerKm

    val viewModel: SettingsViewModel = ViewModelProvider(
        viewModelStore,
        SetSingleFactory(
            SettingsViewModel(
                settingsStore = store,
                setOdometer = { km ->
                    setOdometerCalls += km
                    inMemoryOdometerKm = km
                    store.setOdometer(km)
                },
                flushOdometer = {
                    store.operations += SET_OP_FLUSH
                    store.setOdometer(inMemoryOdometerKm)
                },
                lightSensorUnavailable = MutableStateFlow(false),
                corruptPacketCount = MutableStateFlow(0),
                calibrateLeanAction = {},
            ),
        ),
    )[SettingsViewModel::class.java]

    val messages = mutableListOf<String>()

    init {
        scope.backgroundScope.launch { viewModel.uiState.collect { } }
        scope.backgroundScope.launch { viewModel.messages.collect { messages += it } }
    }
}

/** Hands out one pre-built ViewModel so it can live in a [ViewModelStore]. */
private class SetSingleFactory(private val viewModel: ViewModel) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel as T
}

/**
 * In-memory [SettingsStore] that logs every write in [operations]. The default interface methods
 * hold the production logic (SettingsTransforms), so the overrides log and delegate to them.
 */
private class SetFakeSettingsStore(initial: SettingsState) : SettingsStore {
    val state = MutableStateFlow(initial)
    val operations = mutableListOf<String>()

    override val settings: Flow<SettingsState> get() = state

    override val odometer: Flow<Double> get() = state.map { it.odometerKm }

    override suspend fun update(transform: (SettingsState) -> SettingsState) {
        operations += "update"
        state.update(transform)
    }

    override suspend fun setOdometer(km: Double) {
        operations += "setOdometer"
        if (!km.isFinite()) return
        val value = km.coerceIn(0.0, OdometerCalculator.MAX_ODOMETER_KM)
        state.update { it.copy(odometerKm = value) }
    }

    override suspend fun setVehicleMode(mode: VehicleMode) {
        operations += "setVehicleMode"
        super.setVehicleMode(mode)
    }

    override suspend fun setManualRpmConfig(rpmMax: Int, redlineRpm: Int, shiftRpm: Int) {
        operations += "setManualRpmConfig"
        super.setManualRpmConfig(rpmMax, redlineRpm, shiftRpm)
    }

    override suspend fun markServiceDone() {
        operations += SET_OP_MARK_SERVICE_DONE
        super.markServiceDone()
    }

    override suspend fun setLeanCalibrationOffset(offsetDeg: Float) {
        operations += "setLeanCalibrationOffset"
        super.setLeanCalibrationOffset(offsetDeg)
    }
}
