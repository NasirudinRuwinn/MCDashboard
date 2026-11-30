package com.nsr.evdashboard.ui.screen.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nsr.evdashboard.data.AlertManager
import com.nsr.evdashboard.data.AlertState
import com.nsr.evdashboard.data.OdometerService
import com.nsr.evdashboard.data.TelemetryRepository
import com.nsr.evdashboard.data.ble.BleEvent
import com.nsr.evdashboard.data.ble.BleManager
import com.nsr.evdashboard.data.map.LocationProvider
import com.nsr.evdashboard.data.map.MiniMapState
import com.nsr.evdashboard.data.media.MediaController
import com.nsr.evdashboard.data.sensor.ClockProvider
import com.nsr.evdashboard.data.sensor.LeanExtremes
import com.nsr.evdashboard.data.sensor.MotionSensorService
import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.domain.logic.RidingInputTracker
import com.nsr.evdashboard.domain.logic.RidingStyleClassifier
import com.nsr.evdashboard.domain.logic.ServiceReminderCalculator
import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.domain.model.MotionReading
import com.nsr.evdashboard.domain.model.NowPlaying
import com.nsr.evdashboard.domain.model.RidingStyle
import com.nsr.evdashboard.domain.model.ServiceStatus
import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.domain.model.TelemetryState
import com.nsr.evdashboard.domain.model.VehicleMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalTime

/**
 * The parts of the BLE link that [DashboardViewModel] controls. Lets the ViewModel run in JVM
 * tests with a fake instead of a real [BleManager]; the app uses [BleManagerController].
 */
interface BleController {

    /** Current Connection_State (Requirement 22.8). */
    val connectionState: StateFlow<ConnectionState>

    /** Last known Bluetooth adapter on/off state (Requirement 22.6). */
    val bluetoothEnabled: StateFlow<Boolean>

    /** One-shot user-facing BLE messages (hot, no replay). */
    val events: Flow<BleEvent>

    /** Begins scanning when the app enters the foreground (Requirement 22.1). */
    fun start()

    /** Stops scanning and closes GATT when the app goes to the background (Requirement 22.7). */
    fun stop()

    /** User "Connect": re-enables auto-reconnect after [disconnect] (Requirement 23.3). */
    fun connect()

    /** User "Disconnect": DISCONNECTED and no auto-reconnect until [connect] (Requirement 23.3). */
    fun disconnect()
}

/** Exposes a [BleManager] as a [BleController] without changing [BleManager]. */
class BleManagerController(private val bleManager: BleManager) : BleController {
    override val connectionState: StateFlow<ConnectionState> get() = bleManager.connectionState
    override val bluetoothEnabled: StateFlow<Boolean> get() = bleManager.bluetoothEnabled
    override val events: Flow<BleEvent> get() = bleManager.events
    override fun start() = bleManager.start()
    override fun stop() = bleManager.stop()
    override fun connect() = bleManager.connect()
    override fun disconnect() = bleManager.disconnect()
}

/** One-shot messages for the dashboard (snackbar, dialog). [message] can be shown as-is. */
sealed interface DashboardEvent {
    val message: String

    /** Bluetooth is off: ask the user to turn it on (Requirement 22.6). */
    data object BluetoothDisabled : DashboardEvent {
        override val message: String = BleEvent.BluetoothDisabled.message
    }

    /** The ESP32 lacks the telemetry service or characteristic (Requirement 22.4). */
    data object ServiceNotFound : DashboardEvent {
        override val message: String = BleEvent.ServiceNotFound.message
    }

    /**
     * BLE needs the Bluetooth runtime permission. The screen shows the rationale / request flow
     * or, when permanently denied, the "open app settings" button (Requirements 27.7, 27.8).
     */
    data object BluetoothPermissionRequired : DashboardEvent {
        override val message: String = BleEvent.PermissionMissing.message
    }

    /** Any other informational message (no Bluetooth hardware, scan failure). */
    data class Message(override val message: String) : DashboardEvent
}

/** Clock_Widget input: time truncated to the minute plus the phone's 12/24-hour setting. */
data class ClockReading(val time: LocalTime, val is24Hour: Boolean)

private val DefaultSettings = SettingsState()

/**
 * Everything [DashboardScreen] renders. Settings-derived fields keep the [SettingsState]
 * defaults until [settingsLoaded] is `true`.
 */
data class DashboardUiState(
    /** Last valid telemetry, including the stale flag (Requirement 23.4). */
    val telemetry: TelemetryState = TelemetryState(),
    /** Active Data_Source for the "BLE"/"SIM"/"OFF" badge (Requirement 21.7). */
    val dataSource: DataSource = DataSource.NONE,
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    /** `false` → show the "turn Bluetooth on" prompt (Requirement 22.6). */
    val bluetoothEnabled: Boolean = true,
    /** `false` → show the "request permission again" button (Requirement 27.7). */
    val hasBluetoothPermission: Boolean = false,

    val vehicleMode: VehicleMode = DefaultSettings.vehicleMode,
    val rpmMax: Int = DefaultSettings.rpmMax,
    val redlineRpm: Int = DefaultSettings.redlineRpm,
    val shiftRpm: Int = DefaultSettings.shiftRpm,
    /** Mini_Map_Panel shown (Requirements 9.1, 9.2); persisted as `miniMapEnabled`. */
    val miniMapVisible: Boolean = DefaultSettings.miniMapEnabled,
    /** Keep Screen On option (Requirement 20). */
    val keepScreenOn: Boolean = DefaultSettings.keepScreenOn,

    /** Shift_Alert: RPM bar and screen edge blink at 4 Hz (Requirement 15.1). */
    val shiftAlert: Boolean = false,
    /** Low_Energy_Alert: Energy_Indicator blinks at 1 Hz (Requirement 16.2). */
    val lowEnergyAlert: Boolean = false,
    /** Riding_Style_Indicator status (Requirements 14.1–14.3). */
    val ridingStyle: RidingStyle = RidingStyle.NORMAL,

    /** Odometer value for the active Data_Source in km (Requirement 7.8). */
    val odometerKm: Double = 0.0,
    /** Service_Reminder status (Requirements 17.3, 17.4). */
    val serviceStatus: ServiceStatus = ServiceStatus.OK,
    /** Remaining km until the next service; negative when overdue (Requirement 17.2). */
    val serviceRemainingKm: Double = DefaultSettings.serviceIntervalKm.toDouble(),

    /** Lean_Angle and G_Force (Requirements 19.1, 19.2). */
    val motion: MotionReading = MotionReading(leanAngleDeg = 0f, gLat = 0f, gLong = 0f),
    /** Maximum lean left/right since the last reset (Requirement 19.5). */
    val leanExtremes: LeanExtremes = LeanExtremes(),
    /** `false` → "Sensor tidak tersedia" (Requirement 19.6). */
    val sensorsAvailable: Boolean = true,

    /** Active track, or `null` when unknown (Requirement 18.5). */
    val nowPlaying: NowPlaying? = null,
    /** Notification-listener access granted (Requirement 18.5). */
    val hasMediaAccess: Boolean = false,

    /** Clock_Widget value; `null` until the first tick. */
    val clock: ClockReading? = null,

    /** Input for Mini_Map_Panel / MapProvider (Requirements 9.3–9.5). */
    val miniMap: MiniMapState = MiniMapState(),

    /** `true` once the stored settings were read (Requirement 28.2). */
    val settingsLoaded: Boolean = false,
) {
    val frame: TelemetryFrame get() = telemetry.frame
    val speedKmh: Int get() = telemetry.frame.spd
    val rpm: Int get() = telemetry.frame.rpm
    val fuelPercent: Int get() = telemetry.frame.fuel
    val leftSignalOn: Boolean get() = telemetry.frame.left == 1
    val rightSignalOn: Boolean get() = telemetry.frame.right == 1
    val highBeamOn: Boolean get() = telemetry.frame.hb == 1
    val isStale: Boolean get() = telemetry.isStale
}

/**
 * State holder of the Dashboard_Screen.
 *
 * Combines telemetry, Data_Source and Connection_State, settings, alerts, riding style, odometer
 * and service reminder, motion sensors, media, clock, and mini map location into [uiState].
 *
 * Foreground lifecycle (called by the screen on ON_START / ON_STOP):
 * - [onStart]: starts BLE when the Bluetooth permission is granted (Requirement 22.1; without
 *   it the dashboard keeps running on SIMULATION or NONE, Requirement 27.7), motion sensors
 *   (19.1), media session observation, odometer accumulation (loads the stored value first,
 *   Requirement 7.6), and per-frame alert / riding style evaluation.
 * - [onStop]: stops BLE (Requirement 22.7), sensors, media, and frame evaluation, then stops the
 *   [OdometerService], which saves the current value (Requirement 7.5). The returned [Job]
 *   completes after the save. [viewModelScope] outlives ON_STOP, so the save is not cancelled.
 *
 * Location updates run only while the mini map is visible and the screen is started.
 *
 * All methods must be called on the main thread.
 *
 * @param hasBluetoothPermission current grant state of the BLE runtime permissions, typically
 *   `{ permissionManager.isGranted(AppPermission.BLUETOOTH) }`.
 * @param ridingInputTracker turns frames into [RidingStyleClassifier] input; only used from
 *   the main thread.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(
    private val telemetryRepository: TelemetryRepository,
    private val odometerService: OdometerService,
    private val settingsStore: SettingsStore,
    private val alertManager: AlertManager,
    private val bleController: BleController,
    private val hasBluetoothPermission: () -> Boolean,
    private val motionSensorService: MotionSensorService,
    private val mediaController: MediaController,
    private val clockProvider: ClockProvider,
    private val locationProvider: LocationProvider,
    private val ridingInputTracker: RidingInputTracker = RidingInputTracker(),
) : ViewModel() {

    private val started = MutableStateFlow(false)
    private val bluetoothPermission = MutableStateFlow(hasBluetoothPermission())
    private val locationPermission = MutableStateFlow(locationProvider.hasLocationPermission)
    private val mediaAccess = MutableStateFlow(mediaController.hasAccess)
    private val ridingStyle = MutableStateFlow(RidingStyle.NORMAL)

    /** Bumped on [onStart] so the 12/24-hour setting is re-read after returning to the app. */
    private val clockRefresh = MutableStateFlow(0)

    /** Keeps OdometerService start/stop calls in call order. */
    private val odometerLifecycle = Mutex()

    /** Per-frame alert and riding style evaluation; active between [onStart] and [onStop]. */
    private var frameJob: Job? = null

    private val localEvents = MutableSharedFlow<DashboardEvent>(
        extraBufferCapacity = EVENT_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Stored settings; `null` until first read. */
    private val settings: StateFlow<SettingsState?> = settingsStore.settings
        .stateIn<SettingsState?>(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * One-shot messages: Bluetooth disabled (Requirement 22.6), telemetry service not found
     * (22.4), Bluetooth permission required (27.7), and other BLE notices. Not replayed;
     * collect while the screen is started.
     */
    val events: SharedFlow<DashboardEvent> = merge(
        localEvents,
        bleController.events.map(::toDashboardEvent),
    ).shareIn(viewModelScope, SharingStarted.WhileSubscribed())

    private data class LinkPart(
        val telemetry: TelemetryState,
        val dataSource: DataSource,
        val connectionState: ConnectionState,
        val bluetoothEnabled: Boolean,
        val hasBluetoothPermission: Boolean,
    )

    private data class VehiclePart(
        val settings: SettingsState,
        val odometerKm: Double,
        val alerts: AlertState,
        val ridingStyle: RidingStyle,
        val serviceRemainingKm: Double,
        val serviceStatus: ServiceStatus,
    )

    private data class DevicePart(
        val motion: MotionReading,
        val leanExtremes: LeanExtremes,
        val nowPlaying: NowPlaying?,
        val hasMediaAccess: Boolean,
        val clock: ClockReading?,
    )

    private data class MiniMapRequest(val active: Boolean, val hasPermission: Boolean)

    private val linkPart: Flow<LinkPart> = combine(
        telemetryRepository.telemetryState,
        telemetryRepository.dataSource,
        bleController.connectionState,
        bleController.bluetoothEnabled,
        bluetoothPermission,
    ) { telemetry, source, connection, btEnabled, btPermission ->
        LinkPart(telemetry, source, connection, btEnabled, btPermission)
    }

    private val vehiclePart: Flow<VehiclePart> = combine(
        settings.filterNotNull(),
        odometerService.odometer,
        alertManager.state,
        ridingStyle,
    ) { s, odometerKm, alerts, style ->
        // Requirement 17.2: last service odometer + interval − Odometer_Value.
        val remaining = ServiceReminderCalculator.remainingKm(
            lastServiceOdo = s.lastServiceOdoKm,
            intervalKm = s.serviceIntervalKm,
            odometer = odometerKm,
        )
        VehiclePart(
            settings = s,
            odometerKm = odometerKm,
            alerts = alerts,
            ridingStyle = style,
            serviceRemainingKm = remaining,
            serviceStatus = ServiceReminderCalculator.status(remaining),
        )
    }

    private val clockReading: Flow<ClockReading?> =
        combine<LocalTime, Int, ClockReading?>(clockProvider.time, clockRefresh) { time, _ ->
            ClockReading(time, clockProvider.is24Hour)
        }.onStart { emit(null) }

    private val devicePart: Flow<DevicePart> = combine(
        motionSensorService.motion,
        motionSensorService.maxLean,
        mediaController.nowPlaying,
        mediaAccess,
        clockReading,
    ) { motion, extremes, nowPlaying, access, clock ->
        DevicePart(motion, extremes, nowPlaying, access, clock)
    }

    /**
     * Mini map input. Location updates (≤ 2 s, Requirement 9.3) and connectivity are observed
     * only while the screen is started and the mini map is visible; otherwise the last known
     * location is shown without requesting updates.
     */
    private val miniMapState: Flow<MiniMapState> = combine(
        started,
        settings.map { it?.miniMapEnabled == true },
        locationPermission,
    ) { isStarted, visible, permission ->
        MiniMapRequest(active = isStarted && visible, hasPermission = permission)
    }
        .distinctUntilChanged()
        .flatMapLatest { request -> miniMapStateFor(request) }

    /** Dashboard state for the screen; upstream stops 5 s after the last collector leaves. */
    val uiState: StateFlow<DashboardUiState> = combine(
        linkPart,
        vehiclePart,
        devicePart,
        miniMapState,
    ) { link, vehicle, device, miniMap ->
        val s = vehicle.settings
        DashboardUiState(
            telemetry = link.telemetry,
            dataSource = link.dataSource,
            connectionState = link.connectionState,
            bluetoothEnabled = link.bluetoothEnabled,
            hasBluetoothPermission = link.hasBluetoothPermission,
            vehicleMode = s.vehicleMode,
            rpmMax = s.rpmMax,
            redlineRpm = s.redlineRpm,
            shiftRpm = s.shiftRpm,
            miniMapVisible = s.miniMapEnabled,
            keepScreenOn = s.keepScreenOn,
            shiftAlert = vehicle.alerts.shiftAlert,
            lowEnergyAlert = vehicle.alerts.lowEnergyAlert,
            ridingStyle = vehicle.ridingStyle,
            odometerKm = vehicle.odometerKm,
            serviceStatus = vehicle.serviceStatus,
            serviceRemainingKm = vehicle.serviceRemainingKm,
            motion = device.motion,
            leanExtremes = device.leanExtremes,
            sensorsAvailable = motionSensorService.sensorsAvailable,
            nowPlaying = device.nowPlaying,
            hasMediaAccess = device.hasMediaAccess,
            clock = device.clock,
            miniMap = miniMap,
            settingsLoaded = true,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = DashboardUiState(
            bluetoothEnabled = bleController.bluetoothEnabled.value,
            hasBluetoothPermission = bluetoothPermission.value,
            sensorsAvailable = motionSensorService.sensorsAvailable,
            hasMediaAccess = mediaAccess.value,
        ),
    )

    // ---- Lifecycle --------------------------------------------------------------------------

    /** Dashboard entered the foreground (ON_START). Safe to call repeatedly. */
    fun onStart() {
        refreshPermissions()
        started.value = true
        // Requirement 22.1: scan only with permission; otherwise SIMULATION/NONE (27.7).
        if (bluetoothPermission.value) bleController.start()
        motionSensorService.start()
        mediaController.start()
        mediaAccess.value = mediaController.hasAccess
        clockRefresh.update { it + 1 }
        viewModelScope.launch {
            // Loads the stored Odometer_Value before accumulating (Requirement 7.6).
            odometerLifecycle.withLock { odometerService.start() }
        }
        startFrameProcessing()
    }

    /**
     * Dashboard left the foreground (ON_STOP). Stops BLE (Requirement 22.7) and sensors, then
     * saves the odometer (Requirement 7.5). The returned job completes after the save.
     */
    fun onStop(): Job {
        started.value = false
        frameJob?.cancel()
        frameJob = null
        bleController.stop()
        motionSensorService.stop()
        mediaController.stop()
        return viewModelScope.launch {
            // OdometerService.stop() stops accumulating and flushes the value to SettingsStore.
            odometerLifecycle.withLock { odometerService.stop() }
        }
    }

    /**
     * Re-reads the Bluetooth and location permissions, e.g. after the system permission dialog
     * returned. Starts BLE when the Bluetooth permission was just granted while started
     * (Requirement 27.7).
     */
    fun onPermissionsChanged() {
        refreshPermissions()
        if (started.value && bluetoothPermission.value) bleController.start()
    }

    // ---- User actions -----------------------------------------------------------------------

    /**
     * "Connect" button: re-enables auto-reconnect after a manual disconnect and connects now
     * (Requirement 23.3). Without the Bluetooth permission, emits
     * [DashboardEvent.BluetoothPermissionRequired] instead (Requirement 27.7).
     */
    fun connect() {
        refreshPermissions()
        if (!bluetoothPermission.value) {
            localEvents.tryEmit(DashboardEvent.BluetoothPermissionRequired)
            return
        }
        bleController.connect()
        // BLE may never have been started if the permission was granted only now.
        if (started.value) bleController.start()
    }

    /** "Disconnect" button: DISCONNECTED and no auto-reconnect until [connect] (Requirement 23.3). */
    fun disconnect() {
        bleController.disconnect()
    }

    /** Toggle button for the Mini_Map_Panel (Requirement 9.2); the choice is persisted. */
    fun toggleMiniMap() {
        viewModelScope.launch {
            settingsStore.update { it.copy(miniMapEnabled = !it.miniMapEnabled) }
        }
    }

    /** Shows or hides the Mini_Map_Panel and persists the choice (Requirements 9.1, 9.2). */
    fun setMiniMapVisible(visible: Boolean) {
        viewModelScope.launch {
            settingsStore.update { it.copy(miniMapEnabled = visible) }
        }
    }

    /** Sets the current orientation as zero lean; the service persists the offset (19.3, 19.4). */
    fun calibrateLean() {
        motionSensorService.calibrate()
    }

    /** Resets the maximum left/right lean (Requirement 19.5). */
    fun resetLeanMax() {
        motionSensorService.resetMax()
    }

    /** Requirement 18.2. */
    fun playPause() {
        mediaController.playPause()
    }

    /** Requirement 18.3. */
    fun nextTrack() {
        mediaController.next()
    }

    /** Requirement 18.4. */
    fun previousTrack() {
        mediaController.previous()
    }

    /** Opens the notification-access settings so track metadata can be shown (Requirement 18.5). */
    fun openMediaAccessSettings() {
        mediaController.openAccessSettings()
    }

    // ---- Internals --------------------------------------------------------------------------

    /**
     * Evaluates every valid frame of the active Data_Source: Shift_Alert and Low_Energy_Alert
     * (Requirements 15.1, 16.2) and the riding style (14.1–14.3).
     *
     * For Data_Source NONE the repository emits one [TelemetryFrame.ZERO]; feeding it to the
     * [AlertManager] would raise Low_Energy_Alert (fuel = 0) and beep, so alerts are cleared
     * instead and the riding style falls back to NORMAL.
     */
    private fun startFrameProcessing() {
        if (frameJob?.isActive == true) return
        // Time spent stopped must not count towards acceleration or the ECO duration.
        ridingInputTracker.reset()
        frameJob = viewModelScope.launch {
            var lastSource: DataSource? = null
            telemetryRepository.frames.collect { sourced ->
                if (sourced.source != lastSource) {
                    ridingInputTracker.reset()
                    lastSource = sourced.source
                }
                if (sourced.source == DataSource.NONE) {
                    alertManager.clear()
                    ridingStyle.value = RidingStyle.NORMAL
                    return@collect
                }
                val s = settings.value ?: settings.filterNotNull().first()
                alertManager.update(sourced.frame, s)
                val input = ridingInputTracker.update(
                    timestampMillis = sourced.receivedAtMillis,
                    speedKmh = sourced.frame.spd,
                    rpm = sourced.frame.rpm,
                    rpmMax = s.rpmMax,
                )
                ridingStyle.value = RidingStyleClassifier.classify(input)
            }
        }
    }

    private fun miniMapStateFor(request: MiniMapRequest): Flow<MiniMapState> {
        if (!request.active) {
            return locationProvider.lastKnownLocation.map { location ->
                MiniMapState(
                    location = location,
                    hasLocationPermission = request.hasPermission,
                    isOnline = true,
                )
            }
        }
        return channelFlow {
            if (request.hasPermission) {
                // Collecting registers the OS location request; fixes are published through
                // lastKnownLocation, which also keeps the last position while offline (9.5).
                launch { locationProvider.locations.collect { } }
            }
            combine(
                locationProvider.lastKnownLocation,
                locationProvider.isOnline.onStart { emit(true) }.distinctUntilChanged(),
            ) { location, online ->
                MiniMapState(
                    location = location,
                    hasLocationPermission = request.hasPermission,
                    isOnline = online,
                )
            }.collect { send(it) }
        }
    }

    private fun refreshPermissions() {
        bluetoothPermission.value = hasBluetoothPermission()
        locationPermission.value = locationProvider.hasLocationPermission
    }

    private fun toDashboardEvent(event: BleEvent): DashboardEvent = when (event) {
        BleEvent.BluetoothDisabled -> DashboardEvent.BluetoothDisabled
        BleEvent.ServiceNotFound -> DashboardEvent.ServiceNotFound
        BleEvent.PermissionMissing -> DashboardEvent.BluetoothPermissionRequired
        BleEvent.BluetoothUnsupported -> DashboardEvent.Message(event.message)
        is BleEvent.ScanFailed -> DashboardEvent.Message(event.message)
    }

    /**
     * The Activity always passes ON_STOP (and thus [onStop], which saves the odometer) before the
     * ViewModel is cleared. This only releases the radio and sensors if that did not happen;
     * [viewModelScope] is already cancelled here, so no odometer save can be started.
     */
    override fun onCleared() {
        if (started.value) {
            started.value = false
            bleController.stop()
            motionSensorService.stop()
            mediaController.stop()
        }
        super.onCleared()
    }

    companion object {
        /** Keeps upstream flows alive across configuration changes. */
        const val STOP_TIMEOUT_MILLIS: Long = 5_000L

        private const val EVENT_BUFFER_CAPACITY = 16
    }
}
