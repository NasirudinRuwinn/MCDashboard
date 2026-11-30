package com.nsr.evdashboard.ui.screen.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nsr.evdashboard.data.OdometerService
import com.nsr.evdashboard.data.TelemetryRepository
import com.nsr.evdashboard.data.sensor.MotionSensorService
import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.domain.logic.SettingsValidator
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.DayNightSource
import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.domain.model.ValidationResult
import com.nsr.evdashboard.domain.model.VehicleMode
import com.nsr.evdashboard.ui.theme.ThemeManager
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.floor

/**
 * Everything [SettingsScreen] renders.
 *
 * Numeric inputs are edited as text. Each `...Text` field holds the user's unsaved draft, or the
 * stored value when the field has not been edited since the last successful save. Each
 * `...Error` field holds the Indonesian validation message of the last failed save of that
 * section, or `null`.
 */
data class SettingsUiState(
    /** Stored settings (defaults until [loaded]). Toggles and selections read from here. */
    val settings: SettingsState = SettingsState(),
    /** `true` once the stored settings were read. */
    val loaded: Boolean = false,

    val rpmMaxText: String = settings.rpmMax.toString(),
    val redlineRpmText: String = settings.redlineRpm.toString(),
    val shiftRpmText: String = settings.shiftRpm.toString(),
    /** Error of the RPM_Max / Redline_RPM / Shift_RPM section (Requirement 12.6). */
    val rpmError: String? = null,

    val odometerText: String = formatOdometerInput(settings.odometerKm),
    /** Requirement 13.4. */
    val odometerError: String? = null,

    val lowEnergyThresholdText: String = settings.lowEnergyThreshold.toString(),
    /** Requirement 16.1. */
    val lowEnergyThresholdError: String? = null,

    val serviceIntervalText: String = settings.serviceIntervalKm.toString(),
    /** Requirement 17.1. */
    val serviceIntervalError: String? = null,

    /** LIGHT_SENSOR selected but the phone has no light sensor (Requirement 11.5). */
    val lightSensorUnavailable: Boolean = false,
    /** Parser errors plus Frame_Assembler overflows since app start (Requirement 25.6). */
    val corruptPacketCount: Int = 0,
    /** `false` when the phone lacks an accelerometer or gyroscope (Requirement 19.6). */
    val leanSensorsAvailable: Boolean = true,
)

/**
 * User actions of the Settings_Screen. Implemented by [SettingsViewModel]; lets UI tests drive
 * [SettingsContent] with a fake.
 */
interface SettingsActions {
    // Theme (Requirements 10.5, 10.6, 11.2–11.6)
    fun selectTheme(theme: BuiltInTheme)
    fun setAutoDayNightEnabled(enabled: Boolean)
    fun selectDayNightSource(source: DayNightSource)
    fun setDayStart(time: LocalTime)
    fun setNightStart(time: LocalTime)
    fun selectManualVariant(variant: ThemeVariant)

    // Vehicle (Requirements 12.1–12.6)
    fun selectVehicleMode(mode: VehicleMode)
    fun onRpmMaxChange(text: String)
    fun onRedlineRpmChange(text: String)
    fun onShiftRpmChange(text: String)
    fun saveRpmConfig()

    // Odometer (Requirements 13.1–13.4)
    fun onOdometerChange(text: String)
    fun saveOdometer()

    // Alerts (Requirements 15.4, 16.1, 16.4)
    fun onLowEnergyThresholdChange(text: String)
    fun saveLowEnergyThreshold()
    fun setBeepShiftAlert(enabled: Boolean)
    fun setBeepLowEnergy(enabled: Boolean)

    // Service (Requirements 17.1, 17.5)
    fun onServiceIntervalChange(text: String)
    fun saveServiceInterval()
    fun markServiceDone()

    // Screen and data source (Requirements 9.1, 20.1, 21.1, 21.3)
    fun setKeepScreenOn(enabled: Boolean)
    fun setDemoMode(enabled: Boolean)
    fun setAutoSimulationFallback(enabled: Boolean)
    fun setMiniMapEnabled(enabled: Boolean)

    // Sensors (Requirement 19.3)
    fun calibrateLean()
}

/**
 * State holder of the Settings_Screen.
 *
 * - Toggles and selections are written to [SettingsStore] immediately (Requirement 28.1).
 * - Numeric fields keep a draft until the user presses the section's "Simpan" button. The draft
 *   is validated with [SettingsValidator]; invalid input is rejected and the message is shown
 *   next to the field (Requirements 12.6, 13.4, 16.1, 17.1). Valid input is written right away.
 * - Vehicle_Mode goes through [SettingsStore.setVehicleMode], which applies the mode's default
 *   RPM values unless the user set them manually (Requirement 12.4). Saving the RPM section goes
 *   through [SettingsStore.setManualRpmConfig], which marks them as manually set.
 * - The odometer is changed through [setOdometer] (normally [OdometerService.setOdometer]),
 *   never through [SettingsStore.setOdometer]: [OdometerService] reads the stored value only
 *   once, so a direct write would be overwritten by its next save (Requirements 13.2, 13.3).
 * - "Servis Selesai" first calls [flushOdometer] so the stored Odometer_Value catches up with
 *   [OdometerService]'s in-memory value (it can lag by < 0.1 km), then
 *   [SettingsStore.markServiceDone] copies the stored odometer into `lastServiceOdoKm`
 *   (Requirement 17.5).
 *
 * Confirmations and storage failures are sent once through [messages] (for a snackbar).
 *
 * All methods must be called on the main thread.
 *
 * @param setOdometer replaces Odometer_Value and persists it.
 * @param flushOdometer persists the in-memory Odometer_Value; returns after the write.
 * @param lightSensorUnavailable normally [ThemeManager.lightSensorUnavailable].
 * @param corruptPacketCount normally [TelemetryRepository.corruptPacketCount].
 * @param calibrateLeanAction normally [MotionSensorService.calibrate], which also persists the offset
 *   (Requirement 19.4).
 * @param leanSensorsAvailable normally [MotionSensorService.sensorsAvailable].
 */
class SettingsViewModel(
    private val settingsStore: SettingsStore,
    private val setOdometer: suspend (Double) -> Unit,
    private val flushOdometer: suspend () -> Unit,
    lightSensorUnavailable: StateFlow<Boolean>,
    corruptPacketCount: StateFlow<Int>,
    private val calibrateLeanAction: () -> Unit,
    private val leanSensorsAvailable: Boolean = true,
) : ViewModel(), SettingsActions {

    /** App wiring with the real services. */
    constructor(
        settingsStore: SettingsStore,
        odometerService: OdometerService,
        themeManager: ThemeManager,
        telemetryRepository: TelemetryRepository,
        motionSensorService: MotionSensorService,
    ) : this(
        settingsStore = settingsStore,
        setOdometer = odometerService::setOdometer,
        flushOdometer = odometerService::flush,
        lightSensorUnavailable = themeManager.lightSensorUnavailable,
        corruptPacketCount = telemetryRepository.corruptPacketCount,
        calibrateLeanAction = motionSensorService::calibrate,
        leanSensorsAvailable = motionSensorService.sensorsAvailable,
    )

    /** Unsaved text of the numeric fields; `null` means "show the stored value". */
    private data class Drafts(
        val rpmMax: String? = null,
        val redlineRpm: String? = null,
        val shiftRpm: String? = null,
        val rpmError: String? = null,
        val odometer: String? = null,
        val odometerError: String? = null,
        val lowEnergyThreshold: String? = null,
        val lowEnergyThresholdError: String? = null,
        val serviceInterval: String? = null,
        val serviceIntervalError: String? = null,
    )

    private val drafts = MutableStateFlow(Drafts())

    private val _messages = MutableSharedFlow<String>(
        extraBufferCapacity = MESSAGE_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** One-shot confirmations and errors for a snackbar. Not replayed. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** Stored settings; `null` until first read. */
    private val settings: StateFlow<SettingsState?> = settingsStore.settings
        .stateIn<SettingsState?>(viewModelScope, SharingStarted.Eagerly, null)

    val uiState: StateFlow<SettingsUiState> = combine(
        settings,
        drafts,
        lightSensorUnavailable,
        corruptPacketCount,
    ) { stored, d, lightUnavailable, corrupt ->
        val s = stored ?: SettingsState()
        SettingsUiState(
            settings = s,
            loaded = stored != null,
            rpmMaxText = d.rpmMax ?: s.rpmMax.toString(),
            redlineRpmText = d.redlineRpm ?: s.redlineRpm.toString(),
            shiftRpmText = d.shiftRpm ?: s.shiftRpm.toString(),
            rpmError = d.rpmError,
            odometerText = d.odometer ?: formatOdometerInput(s.odometerKm),
            odometerError = d.odometerError,
            lowEnergyThresholdText = d.lowEnergyThreshold ?: s.lowEnergyThreshold.toString(),
            lowEnergyThresholdError = d.lowEnergyThresholdError,
            serviceIntervalText = d.serviceInterval ?: s.serviceIntervalKm.toString(),
            serviceIntervalError = d.serviceIntervalError,
            lightSensorUnavailable = lightUnavailable,
            corruptPacketCount = corrupt,
            leanSensorsAvailable = leanSensorsAvailable,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = SettingsUiState(
            lightSensorUnavailable = lightSensorUnavailable.value,
            corruptPacketCount = corruptPacketCount.value,
            leanSensorsAvailable = leanSensorsAvailable,
        ),
    )

    // ---- Theme ------------------------------------------------------------------------------

    override fun selectTheme(theme: BuiltInTheme) = updateSettings { it.copy(themeId = theme) }

    override fun setAutoDayNightEnabled(enabled: Boolean) =
        updateSettings { it.copy(dayNight = it.dayNight.copy(enabled = enabled)) }

    override fun selectDayNightSource(source: DayNightSource) =
        updateSettings { it.copy(dayNight = it.dayNight.copy(source = source)) }

    override fun setDayStart(time: LocalTime) {
        val minute = time.truncatedTo(ChronoUnit.MINUTES)
        updateSettings { it.copy(dayNight = it.dayNight.copy(dayStart = minute)) }
    }

    override fun setNightStart(time: LocalTime) {
        val minute = time.truncatedTo(ChronoUnit.MINUTES)
        updateSettings { it.copy(dayNight = it.dayNight.copy(nightStart = minute)) }
    }

    override fun selectManualVariant(variant: ThemeVariant) =
        updateSettings { it.copy(dayNight = it.dayNight.copy(manualVariant = variant)) }

    // ---- Vehicle ----------------------------------------------------------------------------

    /**
     * Requirements 12.3, 12.4. Drops unsaved RPM drafts so the fields show the values that
     * apply to the new mode.
     */
    override fun selectVehicleMode(mode: VehicleMode) {
        drafts.update { it.copy(rpmMax = null, redlineRpm = null, shiftRpm = null, rpmError = null) }
        viewModelScope.launch { persist { settingsStore.setVehicleMode(mode) } }
    }

    override fun onRpmMaxChange(text: String) =
        drafts.update { it.copy(rpmMax = text, rpmError = null) }

    override fun onRedlineRpmChange(text: String) =
        drafts.update { it.copy(redlineRpm = text, rpmError = null) }

    override fun onShiftRpmChange(text: String) =
        drafts.update { it.copy(shiftRpm = text, rpmError = null) }

    /** Validates and saves RPM_Max, Redline_RPM, and Shift_RPM (Requirements 12.5, 12.6). */
    override fun saveRpmConfig() {
        val d = drafts.value
        viewModelScope.launch {
            val s = currentSettings()
            val rpmMax = parseInt(d.rpmMax ?: s.rpmMax.toString())
            val redline = parseInt(d.redlineRpm ?: s.redlineRpm.toString())
            val shift = parseInt(d.shiftRpm ?: s.shiftRpm.toString())
            val error = when {
                rpmMax == null -> RPM_MAX_NOT_A_NUMBER
                redline == null || redline < 0 -> rpmLimitMessage("Redline RPM", rpmMax)
                shift == null || shift < 0 -> rpmLimitMessage("Shift RPM", rpmMax)
                else -> SettingsValidator.validateRpmConfig(rpmMax, redline, shift).errorOrNull()
            }
            if (error != null || rpmMax == null || redline == null || shift == null) {
                drafts.update { it.copy(rpmError = error) }
                return@launch
            }
            val saved = persist {
                settingsStore.setManualRpmConfig(rpmMax = rpmMax, redlineRpm = redline, shiftRpm = shift)
            }
            if (saved) {
                drafts.update { it.copy(rpmMax = null, redlineRpm = null, shiftRpm = null, rpmError = null) }
                _messages.tryEmit(MSG_RPM_SAVED)
            }
        }
    }

    // ---- Odometer ---------------------------------------------------------------------------

    override fun onOdometerChange(text: String) =
        drafts.update { it.copy(odometer = text, odometerError = null) }

    /** Validates and saves the initial odometer (Requirements 13.2–13.4). */
    override fun saveOdometer() {
        val text = drafts.value.odometer ?: return
        val validation = SettingsValidator.validateOdometer(text)
        val km = SettingsValidator.parseOdometer(text)
        if (validation is ValidationResult.Invalid || km == null) {
            drafts.update { it.copy(odometerError = validation.errorOrNull() ?: ODOMETER_INVALID) }
            return
        }
        viewModelScope.launch {
            val saved = persist { setOdometer(km) }
            if (saved) {
                drafts.update { it.copy(odometer = null, odometerError = null) }
                _messages.tryEmit("Odometer diatur ke ${formatOdometerInput(km)} km.")
            }
        }
    }

    // ---- Alerts -----------------------------------------------------------------------------

    override fun onLowEnergyThresholdChange(text: String) =
        drafts.update { it.copy(lowEnergyThreshold = text, lowEnergyThresholdError = null) }

    /** Requirement 16.1: 5–50 %. */
    override fun saveLowEnergyThreshold() {
        val text = drafts.value.lowEnergyThreshold ?: return
        val percent = parseInt(text)
        val error = if (percent == null) {
            LOW_ENERGY_NOT_A_NUMBER
        } else {
            SettingsValidator.validateLowEnergyThreshold(percent).errorOrNull()
        }
        if (error != null || percent == null) {
            drafts.update { it.copy(lowEnergyThresholdError = error) }
            return
        }
        viewModelScope.launch {
            val saved = persist { settingsStore.update { it.copy(lowEnergyThreshold = percent) } }
            if (saved) {
                drafts.update { it.copy(lowEnergyThreshold = null, lowEnergyThresholdError = null) }
                _messages.tryEmit(MSG_LOW_ENERGY_SAVED)
            }
        }
    }

    /** Requirement 15.4. */
    override fun setBeepShiftAlert(enabled: Boolean) =
        updateSettings { it.copy(beepShiftAlert = enabled) }

    /** Requirement 16.4. */
    override fun setBeepLowEnergy(enabled: Boolean) =
        updateSettings { it.copy(beepLowEnergy = enabled) }

    // ---- Service ----------------------------------------------------------------------------

    override fun onServiceIntervalChange(text: String) =
        drafts.update { it.copy(serviceInterval = text, serviceIntervalError = null) }

    /** Requirement 17.1: 500–20000 km. */
    override fun saveServiceInterval() {
        val text = drafts.value.serviceInterval ?: return
        val km = parseInt(text)
        val error = if (km == null) {
            SERVICE_INTERVAL_NOT_A_NUMBER
        } else {
            SettingsValidator.validateServiceInterval(km).errorOrNull()
        }
        if (error != null || km == null) {
            drafts.update { it.copy(serviceIntervalError = error) }
            return
        }
        viewModelScope.launch {
            val saved = persist { settingsStore.update { it.copy(serviceIntervalKm = km) } }
            if (saved) {
                drafts.update { it.copy(serviceInterval = null, serviceIntervalError = null) }
                _messages.tryEmit(MSG_SERVICE_INTERVAL_SAVED)
            }
        }
    }

    /**
     * "Servis Selesai" (Requirement 17.5): flushes the in-memory odometer first so the stored
     * value is current, then stores it as the last service odometer.
     */
    override fun markServiceDone() {
        viewModelScope.launch {
            val saved = persist {
                flushOdometer()
                settingsStore.markServiceDone()
            }
            if (saved) {
                // Read the store directly: the cached [settings] may not have the update yet.
                val odometer = settingsStore.settings.first().lastServiceOdoKm
                _messages.tryEmit("Servis dicatat pada odometer ${formatOdometerInput(odometer)} km.")
            }
        }
    }

    // ---- Screen and data source -------------------------------------------------------------

    /** Requirement 20.1. */
    override fun setKeepScreenOn(enabled: Boolean) =
        updateSettings { it.copy(keepScreenOn = enabled) }

    /** Requirement 21.1. */
    override fun setDemoMode(enabled: Boolean) =
        updateSettings { it.copy(demoMode = enabled) }

    /** Requirement 21.3. */
    override fun setAutoSimulationFallback(enabled: Boolean) =
        updateSettings { it.copy(autoSimulationFallback = enabled) }

    /** Requirement 9.1. */
    override fun setMiniMapEnabled(enabled: Boolean) =
        updateSettings { it.copy(miniMapEnabled = enabled) }

    // ---- Sensors ----------------------------------------------------------------------------

    /**
     * Requirement 19.3: takes the current phone orientation as zero lean. The motion service
     * persists the offset itself (Requirement 19.4).
     */
    override fun calibrateLean() {
        if (!leanSensorsAvailable) {
            _messages.tryEmit(MSG_SENSOR_UNAVAILABLE)
            return
        }
        calibrateLeanAction()
        _messages.tryEmit(MSG_LEAN_CALIBRATED)
    }

    // ---- Internals --------------------------------------------------------------------------

    private suspend fun currentSettings(): SettingsState =
        settings.value ?: settingsStore.settings.first()

    private fun updateSettings(transform: (SettingsState) -> SettingsState) {
        viewModelScope.launch { persist { settingsStore.update(transform) } }
    }

    /** Runs a storage write; reports a failure through [messages]. Returns `true` on success. */
    private suspend fun persist(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: IOException) {
        Log.e(TAG, "Failed to save settings", e)
        _messages.tryEmit(MSG_SAVE_FAILED)
        false
    }

    private fun parseInt(text: String): Int? = text.trim().toIntOrNull()

    private fun ValidationResult.errorOrNull(): String? = (this as? ValidationResult.Invalid)?.message

    private fun rpmLimitMessage(field: String, rpmMax: Int): String =
        "$field harus berupa angka bulat antara 0 dan RPM Max ($rpmMax)."

    companion object {
        /** Keeps upstream flows alive across configuration changes. */
        const val STOP_TIMEOUT_MILLIS: Long = 5_000L

        private const val TAG = "SettingsViewModel"
        private const val MESSAGE_BUFFER_CAPACITY = 8

        const val MSG_RPM_SAVED = "Pengaturan RPM disimpan."
        const val MSG_LOW_ENERGY_SAVED = "Ambang energi rendah disimpan."
        const val MSG_SERVICE_INTERVAL_SAVED = "Interval servis disimpan."
        const val MSG_LEAN_CALIBRATED = "Posisi HP saat ini ditetapkan sebagai titik nol Lean Angle."
        const val MSG_SENSOR_UNAVAILABLE = "Sensor tidak tersedia."
        const val MSG_SAVE_FAILED = "Gagal menyimpan pengaturan. Coba lagi."

        val RPM_MAX_NOT_A_NUMBER: String =
            "RPM Max harus berupa angka bulat antara ${SettingsValidator.RPM_MAX_MIN} dan " +
                "${SettingsValidator.RPM_MAX_MAX}."
        val LOW_ENERGY_NOT_A_NUMBER: String =
            "Ambang energi rendah harus berupa angka bulat antara ${SettingsValidator.LOW_ENERGY_MIN}% " +
                "dan ${SettingsValidator.LOW_ENERGY_MAX}%."
        val SERVICE_INTERVAL_NOT_A_NUMBER: String =
            "Interval servis harus berupa angka bulat antara ${SettingsValidator.SERVICE_INTERVAL_MIN_KM} " +
                "dan ${SettingsValidator.SERVICE_INTERVAL_MAX_KM} km."
        private const val ODOMETER_INVALID = "Odometer tidak valid. Rentang valid 0,0 hingga 999999,9 km."
    }
}

/**
 * Odometer as editable text with one decimal, e.g. "12345.6". Rounds down so the field never
 * shows more distance than was actually recorded.
 */
fun formatOdometerInput(km: Double): String {
    val safe = if (km.isFinite()) km.coerceIn(0.0, SettingsValidator.ODOMETER_MAX_KM) else 0.0
    // The small epsilon keeps values such as 0.3 (stored as 0.29999…) at 0.3.
    val tenths = floor(safe * 10.0 + 1e-6) / 10.0
    return String.format(Locale.ROOT, "%.1f", tenths)
}
