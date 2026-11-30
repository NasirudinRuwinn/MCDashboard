package com.nsr.evdashboard.data

import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.domain.logic.OdometerCalculator
import com.nsr.evdashboard.domain.model.DataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Accumulates and persists Odometer_Value (Requirements 7.1, 7.2, 7.4–7.7, 13.2, 13.3).
 *
 * - [start] loads the stored Odometer_Value from [SettingsStore] (Requirement 7.6) and only then
 *   starts collecting [frames], so an early frame can never overwrite the stored value with a
 *   smaller one.
 * - BLE frames add `speed × Δt` to the persisted Odometer_Value via [OdometerCalculator]
 *   (Δt clamped to 2 s, Requirements 7.1, 7.2). Δt is measured between frames of the same
 *   source; the first frame after a source change, after [start], or after a NONE frame
 *   contributes 0 km.
 * - SIMULATION frames add to a separate in-memory distance that is never written to
 *   [SettingsStore] (Requirement 7.7). It survives source switches until the process ends or
 *   [setOdometer] is called.
 * - The value is saved whenever it grew by at least [saveStepKm] (0.1 km) since the last save
 *   (Requirement 7.4), on [flush] (call when the app goes to background, Requirement 7.5), and
 *   on [setOdometer] (Requirement 13.3).
 *
 * [odometer] is the value the dashboard shows for the active Data_Source: the persisted
 * Odometer_Value for BLE and NONE, and persisted value + simulated distance for SIMULATION
 * (so the demo continues from the real odometer without changing it). Requirements do not say
 * where the simulation value starts; this is an assumption.
 *
 * Other components must change the odometer through [setOdometer], not directly through
 * [SettingsStore.setOdometer]: the stored value is read only once, so a direct write would be
 * overwritten by the next save.
 *
 * @param frames valid frames tagged with source and receive time, normally
 *   [TelemetryRepository.frames].
 * @param dataSource active Data_Source, normally [TelemetryRepository.dataSource].
 * @param scope scope that runs the collection, typically an application-wide scope. In tests
 *   pass `TestScope.backgroundScope`.
 * @param saveStepKm minimum growth since the last save that triggers a new save.
 */
class OdometerService(
    private val frames: Flow<SourcedTelemetryFrame>,
    private val dataSource: Flow<DataSource>,
    private val settingsStore: SettingsStore,
    private val scope: CoroutineScope,
    private val saveStepKm: Double = SAVE_STEP_KM,
) {

    /** App wiring: uses the frames and Data_Source of [repository]. */
    constructor(
        repository: TelemetryRepository,
        settingsStore: SettingsStore,
        scope: CoroutineScope,
    ) : this(
        frames = repository.frames,
        dataSource = repository.dataSource,
        settingsStore = settingsStore,
        scope = scope,
    )

    init {
        require(saveStepKm.isFinite() && saveStepKm > 0.0) { "saveStepKm must be > 0, was $saveStepKm" }
    }

    /** Guards the mutable fields below. Never held across a [SettingsStore] call. */
    private val stateMutex = Mutex()

    /** Serializes the initial load. */
    private val loadMutex = Mutex()

    /**
     * Serializes writes to [SettingsStore]. Each write takes the latest value while holding this
     * lock, so the last completed write always carries the newest value.
     */
    private val persistMutex = Mutex()

    private val jobLock = Any()

    // Guarded by stateMutex.
    private var persistedKm = 0.0
    private var saveBaselineKm = 0.0
    private var storedKm = 0.0
    private var simulationDistanceKm = 0.0
    private var displaySource = DataSource.NONE
    private var previous: SourcedTelemetryFrame? = null
    private var lastProcessed: SourcedTelemetryFrame? = null

    @Volatile
    private var loaded = false

    // Guarded by jobLock.
    private var job: Job? = null

    private val _odometer = MutableStateFlow(0.0)

    /**
     * Odometer value to display for the active Data_Source, in km (Requirement 7.8 formats it
     * with one decimal). 0.0 until the stored value has been loaded.
     */
    val odometer: StateFlow<Double> = _odometer.asStateFlow()

    /**
     * Loads the stored Odometer_Value (first call only), then accumulates frames until [stop].
     * Calling it while already running does nothing.
     */
    fun start() {
        synchronized(jobLock) {
            if (job?.isActive == true) return
            job = scope.launch {
                ensureLoaded()
                // Time spent stopped must not count as Δt.
                stateMutex.withLock { previous = null }
                coroutineScope {
                    launch { dataSource.collect { onDataSource(it) } }
                    frames.collect { onFrame(it) }
                }
            }
        }
    }

    /**
     * Stops collecting frames (so upstream sources such as the simulation can stop) and saves
     * the current value. Call [start] to resume.
     */
    suspend fun stop() {
        val running = synchronized(jobLock) { job.also { job = null } }
        running?.cancelAndJoin()
        flush()
    }

    /**
     * Saves the current Odometer_Value to [SettingsStore] if it changed since the last save
     * (Requirement 7.5). Returns after the write finished. Does nothing before the stored value
     * was loaded, because nothing can have been accumulated yet.
     */
    suspend fun flush() {
        if (!loaded) return
        persistLatest()
    }

    /**
     * Replaces Odometer_Value with [km] and saves it (Requirements 13.2, 13.3). Also resets the
     * 0.1 km save baseline and the simulated distance, so the dashboard shows exactly [km].
     * [km] is clamped to 0.0..999999.9; a non-finite value is ignored. Validation of user input
     * happens in SettingsValidator before this call.
     */
    suspend fun setOdometer(km: Double) {
        if (!km.isFinite()) return
        val value = km.coerceIn(0.0, OdometerCalculator.MAX_ODOMETER_KM)
        // Loading afterwards would overwrite the new value with the old stored one.
        ensureLoaded()
        stateMutex.withLock {
            persistedKm = value
            simulationDistanceKm = 0.0
            publish()
        }
        persistLatest()
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return
            val stored = settingsStore.odometer.first()
            val value = if (stored.isFinite()) {
                stored.coerceIn(0.0, OdometerCalculator.MAX_ODOMETER_KM)
            } else {
                0.0
            }
            stateMutex.withLock {
                persistedKm = value
                saveBaselineKm = value
                storedKm = value
                publish()
            }
            loaded = true
        }
    }

    private suspend fun onDataSource(source: DataSource) {
        stateMutex.withLock {
            displaySource = source
            publish()
        }
    }

    private suspend fun onFrame(sourced: SourcedTelemetryFrame) {
        val saveDue = stateMutex.withLock {
            // A replayed frame (same timestamp and values) after a restart is skipped.
            if (sourced == lastProcessed) return@withLock false
            lastProcessed = sourced

            val prev = previous
            previous = if (sourced.source == DataSource.NONE) null else sourced
            if (prev == null || prev.source != sourced.source) return@withLock false

            val dtMillis = sourced.receivedAtMillis - prev.receivedAtMillis
            val speed = sourced.frame.spd
            when (sourced.source) {
                DataSource.BLE -> {
                    persistedKm = OdometerCalculator.accumulate(persistedKm, speed, dtMillis)
                    publish()
                    persistedKm - saveBaselineKm >= saveStepKm - SAVE_STEP_EPSILON_KM
                }

                DataSource.SIMULATION -> {
                    simulationDistanceKm =
                        OdometerCalculator.accumulate(simulationDistanceKm, speed, dtMillis)
                    publish()
                    false
                }

                DataSource.NONE -> false
            }
        }
        if (saveDue) persistLatest()
    }

    /** Writes the latest persisted value if it differs from the last written one. */
    private suspend fun persistLatest() {
        persistMutex.withLock {
            val value = stateMutex.withLock {
                saveBaselineKm = persistedKm
                if (persistedKm == storedKm) return@withLock null
                storedKm = persistedKm
                persistedKm
            } ?: return
            // Not cancellable: storedKm is already updated, so an interrupted write (e.g. by
            // stop()) would otherwise be skipped by the following flush.
            withContext(NonCancellable) { settingsStore.setOdometer(value) }
        }
    }

    /** Must be called while holding [stateMutex]. */
    private fun publish() {
        _odometer.value = when (displaySource) {
            DataSource.SIMULATION ->
                (persistedKm + simulationDistanceKm).coerceAtMost(OdometerCalculator.MAX_ODOMETER_KM)

            DataSource.BLE, DataSource.NONE -> persistedKm
        }
    }

    companion object {
        /** Requirement 7.4: save after every 0.1 km of growth. */
        const val SAVE_STEP_KM: Double = 0.1

        /** Tolerance for floating-point sums that should reach [SAVE_STEP_KM] exactly. */
        private const val SAVE_STEP_EPSILON_KM: Double = 1e-9
    }
}
