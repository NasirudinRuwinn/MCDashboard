@file:OptIn(ExperimentalCoroutinesApi::class)

package com.nsr.evdashboard.ui.screen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.nsr.evdashboard.data.AlertManager
import com.nsr.evdashboard.data.BeepPlayer
import com.nsr.evdashboard.data.BleTelemetrySource
import com.nsr.evdashboard.data.OdometerService
import com.nsr.evdashboard.data.TelemetryRepository
import com.nsr.evdashboard.data.ble.BleEvent
import com.nsr.evdashboard.data.map.GeoPoint
import com.nsr.evdashboard.data.map.LocationProvider
import com.nsr.evdashboard.data.media.MediaController
import com.nsr.evdashboard.data.sensor.ClockProvider
import com.nsr.evdashboard.data.sensor.LeanExtremes
import com.nsr.evdashboard.data.sensor.MotionSensorService
import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.domain.logic.OdometerCalculator
import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.domain.model.MotionReading
import com.nsr.evdashboard.domain.model.NowPlaying
import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.domain.model.VehicleMode
import com.nsr.evdashboard.ui.screen.dashboard.BleController
import com.nsr.evdashboard.ui.screen.dashboard.DashboardEvent
import com.nsr.evdashboard.ui.screen.dashboard.DashboardViewModel
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.time.LocalTime

/**
 * Unit tests of [DashboardViewModel] (task 14.4).
 *
 * The real [TelemetryRepository], [OdometerService] and [AlertManager] run on top of fakes: a
 * fake BLE link (implementing both [BleController] and [BleTelemetrySource] so the ViewModel and
 * the repository see the same Connection_State), an in-memory [SettingsStore] that records
 * odometer writes, and fakes for sensors, media, clock and location.
 *
 * `Dispatchers.Main` (used by `viewModelScope`) is replaced with a [StandardTestDispatcher] on
 * the test scheduler, so virtual time drives everything and `runCurrent()` settles the work.
 * At 180 km/h a frame 1000 ms after the previous one adds 0.05 km (180 × 1000 / 3 600 000).
 *
 * Requirements: 7.5, 22.7, 23.3.
 */
class DashboardViewModelTest : FunSpec({

    context("background (Requirements 7.5, 22.7)") {

        test("onStop stops BLE and the sensors and saves the accumulated odometer") {
            dashTest(SettingsState(odometerKm = 100.0, autoSimulationFallback = false)) { h ->
                h.viewModel.onStart()
                runCurrent()
                h.ble.calls shouldContainExactly listOf("start")
                h.motion.startCalls shouldBe 1
                h.media.startCalls shouldBe 1
                // Requirement 7.6: the stored value is loaded before accumulating.
                h.odometerService.odometer.value shouldBe 100.0

                h.ble.connection.value = ConnectionState.CONNECTED
                runCurrent()
                h.repository.dataSource.value shouldBe DataSource.BLE

                h.emitBle(speed = 180)          // first BLE frame: Δt baseline, adds 0 km
                advanceTimeBy(1_000L)
                runCurrent()
                h.emitBle(speed = 180)          // +0.05 km, below the 0.1 km save step
                h.odometerService.odometer.value shouldBe (100.05 plusOrMinus DASH_ODO_EPS)
                h.store.odometerWrites.shouldBeEmpty()

                val stopJob = h.viewModel.onStop()
                runCurrent()

                stopJob.isCompleted shouldBe true
                // Requirement 22.7: scanning stops and GATT closes.
                h.ble.calls shouldContainExactly listOf("start", "stop")
                h.motion.stopCalls shouldBe 1
                h.media.stopCalls shouldBe 1
                // Requirement 7.5: the unsaved remainder is written once.
                h.store.odometerWrites.size shouldBe 1
                h.store.odometerWrites[0] shouldBe (100.05 plusOrMinus DASH_ODO_EPS)
                h.store.state.value.odometerKm shouldBe (100.05 plusOrMinus DASH_ODO_EPS)

                // Stopped: later frames no longer count.
                h.emitBle(speed = 180)
                advanceTimeBy(1_000L)
                runCurrent()
                h.emitBle(speed = 180)
                h.odometerService.odometer.value shouldBe (100.05 plusOrMinus DASH_ODO_EPS)
                h.store.odometerWrites.size shouldBe 1
            }
        }
    }

    context("manual disconnect (Requirement 23.3)") {

        test("Disconnect goes to BleController.disconnect and only Connect re-enables the link") {
            dashTest(SettingsState(autoSimulationFallback = false)) { h ->
                h.viewModel.onStart()
                runCurrent()
                h.ble.connection.value = ConnectionState.CONNECTED
                runCurrent()
                h.repository.dataSource.value shouldBe DataSource.BLE

                h.viewModel.disconnect()
                runCurrent()
                h.ble.calls shouldContainExactly listOf("start", "disconnect")
                // Without fallback the dashboard shows Data_Source NONE after the disconnect.
                h.repository.dataSource.value shouldBe DataSource.NONE

                // A background/foreground cycle must not call connect(), which would turn
                // auto-reconnect back on.
                h.viewModel.onStop()
                runCurrent()
                h.viewModel.onStart()
                runCurrent()
                h.ble.calls shouldContainExactly listOf("start", "disconnect", "stop", "start")
                h.ble.calls shouldNotContain "connect"

                // Connect re-enables auto-reconnect and starts BLE again while started.
                h.viewModel.connect()
                runCurrent()
                h.ble.calls.shouldContainExactly(
                    listOf("start", "disconnect", "stop", "start", "connect", "start"),
                )
            }
        }

        test("Connect without the Bluetooth permission asks for it instead of touching BLE") {
            dashTest(SettingsState(autoSimulationFallback = false)) { h ->
                h.bluetoothPermission = false
                val events = mutableListOf<DashboardEvent>()
                backgroundScope.launch { h.viewModel.events.collect { events += it } }
                runCurrent()

                h.viewModel.onStart()
                runCurrent()
                h.viewModel.connect()
                runCurrent()

                h.ble.calls.shouldBeEmpty()
                events shouldContainExactly listOf(DashboardEvent.BluetoothPermissionRequired)
            }
        }
    }
})

// -------------------------------------------------------------------------------------------
// Private helpers (prefixed names to avoid clashes with other test files in this package)
// -------------------------------------------------------------------------------------------

/** Tolerance for sums of 0.05 km steps in floating point. */
private const val DASH_ODO_EPS = 1e-9

/**
 * Runs [body] with `Dispatchers.Main` on the test scheduler and a [DashHarness]. The ViewModel
 * is registered in a [ViewModelStore] and cleared afterwards, which cancels `viewModelScope`.
 */
private fun dashTest(
    initial: SettingsState,
    body: suspend TestScope.(DashHarness) -> Unit,
): TestResult = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    val viewModelStore = ViewModelStore()
    try {
        val harness = DashHarness(this, viewModelStore, initial)
        runCurrent()
        this.body(harness)
    } finally {
        viewModelStore.clear()
        runCurrent()
        Dispatchers.resetMain()
    }
}

/** Builds a [DashboardViewModel] around real services backed by fakes. */
private class DashHarness(
    private val scope: TestScope,
    viewModelStore: ViewModelStore,
    initial: SettingsState,
) {
    val ble = DashFakeBle()
    val store = DashFakeSettingsStore(initial)
    val beeps = DashFakeBeepPlayer()
    val motion = DashFakeMotionSensorService()
    val media = DashFakeMediaController()
    val clock = DashFakeClockProvider()
    val location = DashFakeLocationProvider()

    /** Read by the ViewModel on every permission refresh. */
    var bluetoothPermission = true

    val repository = TelemetryRepository(
        ble = ble,
        simulationFrames = { emptyFlow<TelemetryFrame>() },
        settingsStore = store,
        scope = scope.backgroundScope,
        nowMillis = { scope.testScheduler.currentTime },
        sharingStarted = SharingStarted.Eagerly,
    )

    val odometerService = OdometerService(
        repository = repository,
        settingsStore = store,
        scope = scope.backgroundScope,
    )

    val alertManager = AlertManager(
        beepPlayer = beeps,
        clock = { scope.testScheduler.currentTime },
    )

    val viewModel: DashboardViewModel = ViewModelProvider(
        viewModelStore,
        DashSingleFactory(
            DashboardViewModel(
                telemetryRepository = repository,
                odometerService = odometerService,
                settingsStore = store,
                alertManager = alertManager,
                bleController = ble,
                hasBluetoothPermission = { bluetoothPermission },
                motionSensorService = motion,
                mediaController = media,
                clockProvider = clock,
                locationProvider = location,
            ),
        ),
    )[DashboardViewModel::class.java]

    /** Sends one BLE notification frame at the current virtual time and settles. */
    fun emitBle(speed: Int) {
        ble.bleFrames.tryEmit(
            TelemetryFrame(spd = speed, rpm = 5_000, fuel = 80, left = 0, right = 0, hb = 0),
        ) shouldBe true
        scope.runCurrent()
    }
}

/** Hands out one pre-built ViewModel so it can live in a [ViewModelStore]. */
private class DashSingleFactory(private val viewModel: ViewModel) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel as T
}

/**
 * Fake BLE link seen by both the ViewModel ([BleController]) and the repository
 * ([BleTelemetrySource]). Records control calls in order; [disconnect] goes DISCONNECTED like
 * the real BleManager.
 */
private class DashFakeBle : BleController, BleTelemetrySource {
    val connection = MutableStateFlow(ConnectionState.DISCONNECTED)
    val bleFrames = MutableSharedFlow<TelemetryFrame>(extraBufferCapacity = 64)
    val bleEvents = MutableSharedFlow<BleEvent>(extraBufferCapacity = 16)
    val enabled = MutableStateFlow(true)
    val corrupt = MutableStateFlow(0)
    val calls = mutableListOf<String>()

    override val connectionState: StateFlow<ConnectionState> get() = connection
    override val bluetoothEnabled: StateFlow<Boolean> get() = enabled
    override val events: Flow<BleEvent> get() = bleEvents
    override val frames: Flow<TelemetryFrame> get() = bleFrames
    override val corruptPacketCount: StateFlow<Int> get() = corrupt

    override fun start() {
        calls += "start"
    }

    override fun stop() {
        calls += "stop"
    }

    override fun connect() {
        calls += "connect"
    }

    override fun disconnect() {
        calls += "disconnect"
        connection.value = ConnectionState.DISCONNECTED
    }
}

/** In-memory [SettingsStore] that records every [setOdometer] call. */
private class DashFakeSettingsStore(initial: SettingsState) : SettingsStore {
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

    // The default implementations are the production logic; delegate to them.
    override suspend fun setVehicleMode(mode: VehicleMode) = super.setVehicleMode(mode)

    override suspend fun setManualRpmConfig(rpmMax: Int, redlineRpm: Int, shiftRpm: Int) =
        super.setManualRpmConfig(rpmMax, redlineRpm, shiftRpm)

    override suspend fun markServiceDone() = super.markServiceDone()

    override suspend fun setLeanCalibrationOffset(offsetDeg: Float) =
        super.setLeanCalibrationOffset(offsetDeg)
}

private class DashFakeBeepPlayer : BeepPlayer {
    var shiftBeeps = 0
    var lowEnergyBeeps = 0

    override fun playShiftBeep() {
        shiftBeeps++
    }

    override fun playLowEnergyBeeps(count: Int) {
        if (count > 0) lowEnergyBeeps += count
    }

    override fun release() = Unit
}

private class DashFakeMotionSensorService : MotionSensorService {
    var startCalls = 0
    var stopCalls = 0
    var calibrateCalls = 0
    var resetMaxCalls = 0

    override val sensorsAvailable: Boolean = true
    override val motion: StateFlow<MotionReading> =
        MutableStateFlow(MotionReading(leanAngleDeg = 0f, gLat = 0f, gLong = 0f))
    override val maxLean: StateFlow<LeanExtremes> = MutableStateFlow(LeanExtremes())

    override fun start() {
        startCalls++
    }

    override fun stop() {
        stopCalls++
    }

    override fun calibrate() {
        calibrateCalls++
    }

    override fun resetMax() {
        resetMaxCalls++
    }
}

private class DashFakeMediaController : MediaController {
    var startCalls = 0
    var stopCalls = 0

    override val nowPlaying: StateFlow<NowPlaying?> = MutableStateFlow<NowPlaying?>(null)
    override val hasAccess: Boolean = false

    override fun playPause() = Unit
    override fun next() = Unit
    override fun previous() = Unit

    override fun start() {
        startCalls++
    }

    override fun stop() {
        stopCalls++
    }

    override fun openAccessSettings() = Unit
}

private class DashFakeClockProvider : ClockProvider {
    override val time: Flow<LocalTime> = MutableStateFlow(LocalTime.of(10, 0))
    override val is24Hour: Boolean = true
}

private class DashFakeLocationProvider : LocationProvider {
    override val hasLocationPermission: Boolean = false
    override val lastKnownLocation: StateFlow<GeoPoint?> = MutableStateFlow<GeoPoint?>(null)
    override val locations: Flow<GeoPoint> = emptyFlow()
    override val isOnline: Flow<Boolean> = flowOf(true)
}
