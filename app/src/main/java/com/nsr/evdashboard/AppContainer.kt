package com.nsr.evdashboard

import android.content.Context
import android.content.res.Configuration
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
// Aliased so the call does not clash with the [AppContainer.viewModelFactory] property.
import androidx.lifecycle.viewmodel.viewModelFactory as buildViewModelFactory
import com.nsr.evdashboard.data.AlertManager
import com.nsr.evdashboard.data.OdometerService
import com.nsr.evdashboard.data.TelemetryRepository
import com.nsr.evdashboard.data.ToneGeneratorBeepPlayer
import com.nsr.evdashboard.data.ble.AndroidBleGattAdapter
import com.nsr.evdashboard.data.ble.BleManager
import com.nsr.evdashboard.data.map.FusedLocationProvider
import com.nsr.evdashboard.data.map.GoogleMapProvider
import com.nsr.evdashboard.data.map.LocationProvider
import com.nsr.evdashboard.data.map.MapProvider
import com.nsr.evdashboard.data.media.MediaController
import com.nsr.evdashboard.data.media.MediaControllerImpl
import com.nsr.evdashboard.data.permission.AndroidPermissionManager
import com.nsr.evdashboard.data.permission.AppPermission
import com.nsr.evdashboard.data.permission.PermissionManager
import com.nsr.evdashboard.data.sensor.AmbientLightProvider
import com.nsr.evdashboard.data.sensor.AndroidAmbientLightProvider
import com.nsr.evdashboard.data.sensor.ClockProvider
import com.nsr.evdashboard.data.sensor.MotionSensorService
import com.nsr.evdashboard.data.sensor.MotionSensorServiceImpl
import com.nsr.evdashboard.data.sensor.SystemClockProvider
import com.nsr.evdashboard.data.simulation.SimulationEngine
import com.nsr.evdashboard.data.storage.DataStoreSettingsStore
import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.ui.screen.dashboard.BleManagerController
import com.nsr.evdashboard.ui.screen.dashboard.DashboardViewModel
import com.nsr.evdashboard.ui.screen.settings.SettingsViewModel
import com.nsr.evdashboard.ui.theme.ThemeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manual dependency container (Requirement 29.1): one instance of every app-wide component,
 * created on first use, plus the [viewModelFactory] for the screens.
 *
 * Owned by [EvDashboardApp], so all components live as long as the process. That keeps the BLE
 * link, telemetry, and odometer state across Activity recreation and rotation (Requirement 8.4).
 *
 * Components are `by lazy`, so nothing touches Bluetooth, sensors, DataStore, or Play services
 * until a screen asks for it.
 *
 * Dispatchers:
 * - [applicationScope] (`Dispatchers.Default`): BLE input loop (FrameAssembler + parser run here,
 *   off the main thread), shared telemetry/theme flows, odometer accumulation, and DataStore
 *   writes from the motion service. These components are thread-safe or confine their state to
 *   one coroutine.
 * - [mainScope] (`Dispatchers.Main.immediate`): work that must touch main-thread-only APIs,
 *   currently the temporary sensor run of [OnDemandMotionSensorService].
 *
 * Both scopes share one [SupervisorJob], so a failure in one component does not cancel others.
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    private val rootJob = SupervisorJob()

    /** Background scope for data pipelines that outlive any screen. */
    val applicationScope: CoroutineScope = CoroutineScope(rootJob + Dispatchers.Default)

    /** Main-thread scope for components whose APIs must be called on the main thread. */
    val mainScope: CoroutineScope = CoroutineScope(rootJob + Dispatchers.Main.immediate)

    private val _systemDarkMode = MutableStateFlow(isNightMode(appContext.resources.configuration))

    /**
     * System dark mode for the SYSTEM Day/Night source (Requirement 11.3). Updated by
     * [updateSystemDarkMode]; [EvDashboardApp] forwards configuration changes, and MainActivity
     * may call it too.
     */
    val systemDarkMode: StateFlow<Boolean> = _systemDarkMode.asStateFlow()

    /** Re-reads dark mode from [configuration] (`Configuration.uiMode`). */
    fun updateSystemDarkMode(configuration: Configuration) {
        _systemDarkMode.value = isNightMode(configuration)
    }

    // ---- Storage ----------------------------------------------------------------------------

    val settingsStore: SettingsStore by lazy { DataStoreSettingsStore(appContext) }

    // ---- Telemetry --------------------------------------------------------------------------

    val bleManager: BleManager by lazy {
        BleManager(adapter = AndroidBleGattAdapter(appContext), scope = applicationScope)
    }

    val simulationEngine: SimulationEngine by lazy { SimulationEngine() }

    val telemetryRepository: TelemetryRepository by lazy {
        TelemetryRepository(
            bleManager = bleManager,
            simulationEngine = simulationEngine,
            settingsStore = settingsStore,
            scope = applicationScope,
        )
    }

    val odometerService: OdometerService by lazy {
        OdometerService(
            repository = telemetryRepository,
            settingsStore = settingsStore,
            scope = applicationScope,
        )
    }

    val alertManager: AlertManager by lazy { AlertManager(beepPlayer = ToneGeneratorBeepPlayer()) }

    // ---- Theme ------------------------------------------------------------------------------

    val clockProvider: ClockProvider by lazy { SystemClockProvider(appContext) }

    val ambientLightProvider: AmbientLightProvider by lazy { AndroidAmbientLightProvider(appContext) }

    val themeManager: ThemeManager by lazy {
        ThemeManager(
            settingsStore = settingsStore,
            clockProvider = clockProvider,
            ambientLightProvider = ambientLightProvider,
            systemDarkMode = systemDarkMode,
            scope = applicationScope,
        )
    }

    // ---- Device services --------------------------------------------------------------------

    /**
     * Motion sensors wrapped in [OnDemandMotionSensorService], so calibration from
     * Settings_Screen works while the dashboard has stopped the sensors.
     */
    val motionSensorService: MotionSensorService by lazy {
        OnDemandMotionSensorService(
            delegate = MotionSensorServiceImpl(appContext, settingsStore, applicationScope),
            mainScope = mainScope,
        )
    }

    val mediaController: MediaController by lazy { MediaControllerImpl(appContext) }

    val mapProvider: MapProvider by lazy { GoogleMapProvider(appContext) }

    val locationProvider: LocationProvider by lazy { FusedLocationProvider(appContext) }

    val permissionManager: PermissionManager by lazy { AndroidPermissionManager(appContext) }

    // ---- ViewModels -------------------------------------------------------------------------

    /**
     * Creates [DashboardViewModel] and [SettingsViewModel]. Pass to `viewModel(factory = ...)`.
     * The initializers run only when a ViewModel is first requested, so the lazy components
     * above are created then.
     */
    val viewModelFactory: ViewModelProvider.Factory = buildViewModelFactory {
        initializer {
            DashboardViewModel(
                telemetryRepository = telemetryRepository,
                odometerService = odometerService,
                settingsStore = settingsStore,
                alertManager = alertManager,
                bleController = BleManagerController(bleManager),
                hasBluetoothPermission = { permissionManager.isGranted(AppPermission.BLUETOOTH) },
                motionSensorService = motionSensorService,
                mediaController = mediaController,
                clockProvider = clockProvider,
                locationProvider = locationProvider,
            )
        }
        initializer {
            SettingsViewModel(
                settingsStore = settingsStore,
                odometerService = odometerService,
                themeManager = themeManager,
                telemetryRepository = telemetryRepository,
                motionSensorService = motionSensorService,
            )
        }
    }

    private companion object {
        fun isNightMode(configuration: Configuration): Boolean =
            (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}
