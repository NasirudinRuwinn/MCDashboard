package com.nsr.evdashboard.data

import com.nsr.evdashboard.data.ble.BleManager
import com.nsr.evdashboard.data.simulation.SimulationEngine
import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.domain.logic.DataSourceSelector
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.domain.model.TelemetryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update

/**
 * One valid frame from the active Data_Source.
 *
 * @property frame the telemetry values (always within the valid [TelemetryFrame] ranges).
 * @property receivedAtMillis when the repository received the frame, from the repository's
 *   `nowMillis` clock (monotonic by default, virtual time in tests).
 * @property source the Data_Source that produced the frame.
 */
data class SourcedTelemetryFrame(
    val frame: TelemetryFrame,
    val receivedAtMillis: Long,
    val source: DataSource,
)

/**
 * Single source of the telemetry shown on the dashboard (Requirements 21.1–21.4, 23.4, 25.4,
 * 25.6, 1.4).
 *
 * - [dataSource] is [DataSourceSelector.select] applied to the BLE Connection_State and the
 *   Demo_Mode / Auto_Simulation_Fallback settings.
 * - The active source is switched with `flatMapLatest`: BLE frames, [SimulationEngine] frames,
 *   or, for NONE, [TelemetryFrame.ZERO] once (so Speed_Display shows "0", Requirement 1.4).
 *   Switching cancels the previous source, so a stopped simulation stops producing frames.
 * - [telemetryState] holds the last valid frame. Invalid frames never reach it (Requirement
 *   25.4): parser errors are dropped inside [BleManager], and any out-of-range frame from a
 *   source is dropped here and counted in [corruptPacketCount].
 * - While the source is BLE (which implies CONNECTED), [TelemetryState.isStale] becomes `true`
 *   when no valid frame arrived for [staleTimeoutMillis] (3 s) after the last frame, or after
 *   BLE became the source if no frame arrived yet (Requirement 23.4). The timer restarts on
 *   every frame and uses `delay`, so it follows virtual time in tests.
 *
 * Frames from BLE that arrive in the short window between the CCCD write and CONNECTED are not
 * shown, because the source only becomes BLE once the state is CONNECTED.
 *
 * @param ble BLE link; use [BleManagerTelemetrySource] (or the secondary constructor) in the app.
 * @param simulationFrames creates the Simulation_Engine frame flow; collected only while the
 *   source is SIMULATION.
 * @param settingsStore source of `demoMode` and `autoSimulationFallback`.
 * @param scope scope that owns the shared flows, typically an application-wide scope. In tests
 *   pass `TestScope.backgroundScope`.
 * @param nowMillis clock for [SourcedTelemetryFrame.receivedAtMillis],
 *   [TelemetryState.lastValidAtMillis] and the stale timer. In tests pass
 *   `{ testScheduler.currentTime }`.
 * @param sharingStarted sharing policy of all exposed flows. The default stops the upstream
 *   (including the simulation) 5 s after the last collector leaves; tests may pass
 *   `SharingStarted.Eagerly`.
 * @param staleTimeoutMillis time without a valid BLE frame before data is marked stale.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TelemetryRepository(
    private val ble: BleTelemetrySource,
    private val simulationFrames: () -> Flow<TelemetryFrame>,
    settingsStore: SettingsStore,
    scope: CoroutineScope,
    private val nowMillis: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
    sharingStarted: SharingStarted = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    private val staleTimeoutMillis: Long = STALE_TIMEOUT_MILLIS,
) {

    /** App wiring: wraps [bleManager] and uses [SimulationEngine.frames]. */
    constructor(
        bleManager: BleManager,
        simulationEngine: SimulationEngine,
        settingsStore: SettingsStore,
        scope: CoroutineScope,
    ) : this(
        ble = BleManagerTelemetrySource(bleManager),
        simulationFrames = simulationEngine::frames,
        settingsStore = settingsStore,
        scope = scope,
    )

    init {
        require(staleTimeoutMillis > 0) { "staleTimeoutMillis must be > 0, was $staleTimeoutMillis" }
    }

    private data class SourceSettings(val demoMode: Boolean, val autoSimulationFallback: Boolean)

    private sealed interface RepoEvent {
        /** [source] became the active Data_Source at [atMillis]. */
        data class Activated(val source: DataSource, val atMillis: Long) : RepoEvent

        data class Frame(val sourced: SourcedTelemetryFrame) : RepoEvent
    }

    /** Frames dropped here because a field was outside its valid range. */
    private val rejectedFrameCount = MutableStateFlow(0)

    /**
     * Active Data_Source (Requirements 21.1–21.4). Starts at NONE until the settings and
     * connection state have been read.
     */
    val dataSource: StateFlow<DataSource> = combine(
        ble.connectionState,
        settingsStore.settings
            .map { SourceSettings(it.demoMode, it.autoSimulationFallback) }
            .distinctUntilChanged(),
    ) { connection, settings ->
        DataSourceSelector.select(
            demoMode = settings.demoMode,
            connectionState = connection,
            autoSimulationFallback = settings.autoSimulationFallback,
        )
    }
        .distinctUntilChanged()
        .stateIn(scope, sharingStarted, DataSource.NONE)

    /**
     * Activation markers and valid frames of the active source. `replay = 1` lets a late
     * subscriber see the latest event; the stale timer is computed from event timestamps, so a
     * replayed event does not delay stale detection.
     */
    private val events: SharedFlow<RepoEvent> = dataSource
        .flatMapLatest(::eventsOf)
        .shareIn(scope, sharingStarted, replay = 1)

    /**
     * Valid frames of the active Data_Source, each tagged with its receive time and source.
     * Intended for OdometerService (task 9.2):
     *
     * - Accumulate `OdometerCalculator.accumulate(km, frame.spd, Δt)` with
     *   `Δt = receivedAtMillis − previous.receivedAtMillis`, where `previous` is the last frame
     *   collected **with the same [SourcedTelemetryFrame.source]**. Reset `previous` whenever the
     *   source changes; the first frame after a reset (or after subscribing) contributes 0 km.
     * - Source BLE → persisted Odometer_Value (Requirement 7.1); SIMULATION → separate in-memory
     *   value (7.7); NONE → ignore (it is a single [TelemetryFrame.ZERO]).
     * - The latest frame may be replayed to a new subscriber. It has the same
     *   `receivedAtMillis` as before, so a collector that kept its `previous` gets Δt = 0.
     */
    val frames: Flow<SourcedTelemetryFrame> = events
        .filterIsInstance<RepoEvent.Frame>()
        .map { it.sourced }

    /** Current Telemetry_State for the dashboard, including the stale flag (Requirement 23.4). */
    val telemetryState: StateFlow<TelemetryState> = events
        .transformLatest { event ->
            when (event) {
                is RepoEvent.Activated -> {
                    // SIMULATION emits right away and NONE emits ZERO, so only BLE needs this:
                    // connected but nothing received yet, so show zeros and go stale after 3 s.
                    if (event.source == DataSource.BLE) {
                        emitThenMarkStale(TelemetryState(), watchFromMillis = event.atMillis)
                    }
                }

                is RepoEvent.Frame -> {
                    val sourced = event.sourced
                    val state = TelemetryState(
                        frame = sourced.frame,
                        lastValidAtMillis = sourced.receivedAtMillis,
                        isStale = false,
                    )
                    if (sourced.source == DataSource.BLE) {
                        emitThenMarkStale(state, watchFromMillis = sourced.receivedAtMillis)
                    } else {
                        emit(state)
                    }
                }
            }
        }
        .distinctUntilChanged()
        .stateIn(scope, sharingStarted, TelemetryState())

    /**
     * Corrupt packet counter shown in Settings_Screen (Requirement 25.6): BLE parser errors and
     * Frame_Assembler overflows, plus out-of-range frames dropped by this repository. Kept in
     * memory only.
     */
    val corruptPacketCount: StateFlow<Int> = combine(
        ble.corruptPacketCount,
        rejectedFrameCount.asStateFlow(),
    ) { bleCount, rejected -> bleCount + rejected }
        .distinctUntilChanged()
        .stateIn(scope, sharingStarted, ble.corruptPacketCount.value)

    private fun eventsOf(source: DataSource): Flow<RepoEvent> = flow {
        emit(RepoEvent.Activated(source, nowMillis()))
        emitAll(
            framesOf(source).mapNotNull { frame ->
                if (frame.isValid()) {
                    RepoEvent.Frame(SourcedTelemetryFrame(frame, nowMillis(), source))
                } else {
                    rejectedFrameCount.update { it + 1 }
                    null
                }
            },
        )
    }

    private fun framesOf(source: DataSource): Flow<TelemetryFrame> = when (source) {
        DataSource.BLE -> ble.frames
        DataSource.SIMULATION -> simulationFrames()
        DataSource.NONE -> flowOf(TelemetryFrame.ZERO)
    }

    /**
     * Emits [state], waits until [staleTimeoutMillis] after [watchFromMillis], then emits the
     * stale copy. Cancelled by `transformLatest` when the next event arrives.
     */
    private suspend fun FlowCollector<TelemetryState>.emitThenMarkStale(
        state: TelemetryState,
        watchFromMillis: Long,
    ) {
        emit(state)
        val remaining = watchFromMillis + staleTimeoutMillis - nowMillis()
        if (remaining > 0) delay(remaining)
        emit(state.copy(isStale = true))
    }

    companion object {
        /** Requirement 23.4: no valid BLE frame for this long marks the data stale. */
        const val STALE_TIMEOUT_MILLIS: Long = 3_000L

        /** Upstream keep-alive after the last collector leaves (survives rotation). */
        const val STOP_TIMEOUT_MILLIS: Long = 5_000L

        private const val NANOS_PER_MILLI: Long = 1_000_000L
    }
}
