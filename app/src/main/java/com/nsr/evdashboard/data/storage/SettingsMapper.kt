package com.nsr.evdashboard.data.storage

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nsr.evdashboard.domain.logic.SettingsValidator
import com.nsr.evdashboard.domain.model.DayNightConfig
import com.nsr.evdashboard.domain.model.SettingsState
import java.time.LocalTime

/** Receives a message describing a corrupt or unreadable setting (Requirement 28.4). */
typealias SettingsErrorLogger = (message: String) -> Unit

/** Logger that discards messages; default for pure/JVM use. */
val NoOpSettingsErrorLogger: SettingsErrorLogger = {}

/**
 * Pure mapping between DataStore [Preferences] and [SettingsState] (Requirement 28).
 *
 * Reading never throws: every key is read on its own, and a missing key yields the default
 * value silently, while a key with the wrong type, an unknown enum name, or an out-of-range
 * value yields the default value and is reported to the [SettingsErrorLogger].
 *
 * Writing stores every field of [SettingsState], so `read(write(s)) == s` for every valid
 * state (Property 22).
 */
object SettingsMapper {

    /** Preference keys, one per [SettingsState] field. */
    object Keys {
        val THEME_ID = stringPreferencesKey("theme_id")
        val DAY_NIGHT_ENABLED = booleanPreferencesKey("day_night_enabled")
        val DAY_NIGHT_SOURCE = stringPreferencesKey("day_night_source")
        /** Minute of day (0..1439). */
        val DAY_START_MINUTE = intPreferencesKey("day_start_minute")
        /** Minute of day (0..1439). */
        val NIGHT_START_MINUTE = intPreferencesKey("night_start_minute")
        val MANUAL_VARIANT = stringPreferencesKey("manual_variant")
        val VEHICLE_MODE = stringPreferencesKey("vehicle_mode")
        val RPM_MAX = intPreferencesKey("rpm_max")
        val REDLINE_RPM = intPreferencesKey("redline_rpm")
        val SHIFT_RPM = intPreferencesKey("shift_rpm")
        val RPM_CONFIG_MANUALLY_SET = booleanPreferencesKey("rpm_config_manually_set")
        val ODOMETER_KM = doublePreferencesKey("odometer_km")
        val LOW_ENERGY_THRESHOLD = intPreferencesKey("low_energy_threshold")
        val SERVICE_INTERVAL_KM = intPreferencesKey("service_interval_km")
        val LAST_SERVICE_ODO_KM = doublePreferencesKey("last_service_odo_km")
        val BEEP_SHIFT_ALERT = booleanPreferencesKey("beep_shift_alert")
        val BEEP_LOW_ENERGY = booleanPreferencesKey("beep_low_energy")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val DEMO_MODE = booleanPreferencesKey("demo_mode")
        val AUTO_SIMULATION_FALLBACK = booleanPreferencesKey("auto_simulation_fallback")
        val MINI_MAP_ENABLED = booleanPreferencesKey("mini_map_enabled")
        val LEAN_CALIBRATION_OFFSET = floatPreferencesKey("lean_calibration_offset")
    }

    private const val MINUTES_PER_DAY = 24 * 60
    private val MINUTE_OF_DAY_RANGE = 0 until MINUTES_PER_DAY
    private val RPM_MAX_RANGE = SettingsValidator.RPM_MAX_MIN..SettingsValidator.RPM_MAX_MAX
    private val LOW_ENERGY_RANGE = SettingsValidator.LOW_ENERGY_MIN..SettingsValidator.LOW_ENERGY_MAX
    private val SERVICE_INTERVAL_RANGE =
        SettingsValidator.SERVICE_INTERVAL_MIN_KM..SettingsValidator.SERVICE_INTERVAL_MAX_KM

    /** Builds [SettingsState] from [prefs]; never throws. */
    fun read(prefs: Preferences, log: SettingsErrorLogger = NoOpSettingsErrorLogger): SettingsState {
        val d = SettingsState()
        val r = Reader(prefs, log)

        val vehicleMode = r.enumValue(Keys.VEHICLE_MODE, d.vehicleMode)

        val dayNight = DayNightConfig(
            enabled = r.boolean(Keys.DAY_NIGHT_ENABLED, d.dayNight.enabled),
            source = r.enumValue(Keys.DAY_NIGHT_SOURCE, d.dayNight.source),
            dayStart = minuteToTime(
                r.int(Keys.DAY_START_MINUTE, timeToMinute(d.dayNight.dayStart), MINUTE_OF_DAY_RANGE),
            ),
            nightStart = minuteToTime(
                r.int(Keys.NIGHT_START_MINUTE, timeToMinute(d.dayNight.nightStart), MINUTE_OF_DAY_RANGE),
            ),
            manualVariant = r.enumValue(Keys.MANUAL_VARIANT, d.dayNight.manualVariant),
        )

        // Missing RPM keys fall back to the defaults of the stored vehicle mode (Requirement 12.4).
        val modeDefaults = vehicleMode.defaultRpmConfig()
        var rpmMax = r.int(Keys.RPM_MAX, modeDefaults.rpmMax, RPM_MAX_RANGE)
        var redline = r.int(Keys.REDLINE_RPM, modeDefaults.redlineRpm, 0..Int.MAX_VALUE)
        var shift = r.int(Keys.SHIFT_RPM, modeDefaults.shiftRpm, 0..Int.MAX_VALUE)
        if (redline > rpmMax || shift > rpmMax) {
            log(
                "Inconsistent RPM config (max=$rpmMax, redline=$redline, shift=$shift); " +
                    "using defaults for $vehicleMode",
            )
            rpmMax = modeDefaults.rpmMax
            redline = modeDefaults.redlineRpm
            shift = modeDefaults.shiftRpm
        }

        return SettingsState(
            themeId = r.enumValue(Keys.THEME_ID, d.themeId),
            dayNight = dayNight,
            vehicleMode = vehicleMode,
            rpmMax = rpmMax,
            redlineRpm = redline,
            shiftRpm = shift,
            rpmConfigManuallySet = r.boolean(Keys.RPM_CONFIG_MANUALLY_SET, d.rpmConfigManuallySet),
            odometerKm = r.odometer(Keys.ODOMETER_KM, d.odometerKm),
            lowEnergyThreshold = r.int(Keys.LOW_ENERGY_THRESHOLD, d.lowEnergyThreshold, LOW_ENERGY_RANGE),
            serviceIntervalKm = r.int(Keys.SERVICE_INTERVAL_KM, d.serviceIntervalKm, SERVICE_INTERVAL_RANGE),
            lastServiceOdoKm = r.odometer(Keys.LAST_SERVICE_ODO_KM, d.lastServiceOdoKm),
            beepShiftAlert = r.boolean(Keys.BEEP_SHIFT_ALERT, d.beepShiftAlert),
            beepLowEnergy = r.boolean(Keys.BEEP_LOW_ENERGY, d.beepLowEnergy),
            keepScreenOn = r.boolean(Keys.KEEP_SCREEN_ON, d.keepScreenOn),
            demoMode = r.boolean(Keys.DEMO_MODE, d.demoMode),
            autoSimulationFallback = r.boolean(Keys.AUTO_SIMULATION_FALLBACK, d.autoSimulationFallback),
            miniMapEnabled = r.boolean(Keys.MINI_MAP_ENABLED, d.miniMapEnabled),
            leanCalibrationOffset = r.finiteFloat(Keys.LEAN_CALIBRATION_OFFSET, d.leanCalibrationOffset),
        )
    }

    /** Writes every field of [state] into [prefs], overwriting existing (possibly corrupt) values. */
    fun write(prefs: MutablePreferences, state: SettingsState) {
        prefs[Keys.THEME_ID] = state.themeId.name
        prefs[Keys.DAY_NIGHT_ENABLED] = state.dayNight.enabled
        prefs[Keys.DAY_NIGHT_SOURCE] = state.dayNight.source.name
        prefs[Keys.DAY_START_MINUTE] = timeToMinute(state.dayNight.dayStart)
        prefs[Keys.NIGHT_START_MINUTE] = timeToMinute(state.dayNight.nightStart)
        prefs[Keys.MANUAL_VARIANT] = state.dayNight.manualVariant.name
        prefs[Keys.VEHICLE_MODE] = state.vehicleMode.name
        prefs[Keys.RPM_MAX] = state.rpmMax
        prefs[Keys.REDLINE_RPM] = state.redlineRpm
        prefs[Keys.SHIFT_RPM] = state.shiftRpm
        prefs[Keys.RPM_CONFIG_MANUALLY_SET] = state.rpmConfigManuallySet
        prefs[Keys.ODOMETER_KM] = state.odometerKm
        prefs[Keys.LOW_ENERGY_THRESHOLD] = state.lowEnergyThreshold
        prefs[Keys.SERVICE_INTERVAL_KM] = state.serviceIntervalKm
        prefs[Keys.LAST_SERVICE_ODO_KM] = state.lastServiceOdoKm
        prefs[Keys.BEEP_SHIFT_ALERT] = state.beepShiftAlert
        prefs[Keys.BEEP_LOW_ENERGY] = state.beepLowEnergy
        prefs[Keys.KEEP_SCREEN_ON] = state.keepScreenOn
        prefs[Keys.DEMO_MODE] = state.demoMode
        prefs[Keys.AUTO_SIMULATION_FALLBACK] = state.autoSimulationFallback
        prefs[Keys.MINI_MAP_ENABLED] = state.miniMapEnabled
        prefs[Keys.LEAN_CALIBRATION_OFFSET] = state.leanCalibrationOffset
    }

    /** Convenience: a fresh [Preferences] containing every field of [state]. */
    fun toPreferences(state: SettingsState): Preferences =
        mutablePreferencesOf().also { write(it, state) }.toPreferences()

    /** Reads only the odometer key; never throws. */
    fun readOdometer(prefs: Preferences, log: SettingsErrorLogger = NoOpSettingsErrorLogger): Double =
        Reader(prefs, log).odometer(Keys.ODOMETER_KM, SettingsState().odometerKm)

    /** Persisted time resolution is one minute. */
    internal fun timeToMinute(time: LocalTime): Int = time.hour * 60 + time.minute

    internal fun minuteToTime(minute: Int): LocalTime = LocalTime.of(minute / 60, minute % 60)

    /**
     * Per-key typed reads. Values are taken from [Preferences.asMap] as `Any?` and type-checked
     * explicitly, so a value stored with a different type never raises ClassCastException.
     */
    // Members are left without `private` so the inline [enumValue] may call them; the class itself
    // is private, so nothing leaks outside this file.
    private class Reader(private val prefs: Preferences, val log: SettingsErrorLogger) {

        fun raw(key: Preferences.Key<*>): Any? = try {
            prefs.asMap()[key]
        } catch (e: Exception) {
            log("Failed to read setting '${key.name}': ${e.message}")
            null
        }

        fun wrongType(key: Preferences.Key<*>, value: Any) {
            log("Setting '${key.name}' has wrong type ${value::class.simpleName}; using default")
        }

        fun boolean(key: Preferences.Key<Boolean>, default: Boolean): Boolean =
            when (val v = raw(key)) {
                null -> default
                is Boolean -> v
                else -> default.also { wrongType(key, v) }
            }

        fun int(key: Preferences.Key<Int>, default: Int, range: IntRange): Int =
            when (val v = raw(key)) {
                null -> default
                is Int -> if (v in range) {
                    v
                } else {
                    log("Setting '${key.name}' value $v outside $range; using default")
                    default
                }
                else -> default.also { wrongType(key, v) }
            }

        /** Odometer-like value: finite and within 0.0..999999.9 km. */
        fun odometer(key: Preferences.Key<Double>, default: Double): Double =
            when (val v = raw(key)) {
                null -> default
                is Double -> if (v.isFinite() &&
                    v >= SettingsValidator.ODOMETER_MIN_KM &&
                    v <= SettingsValidator.ODOMETER_MAX_KM
                ) {
                    v
                } else {
                    log("Setting '${key.name}' value $v outside valid odometer range; using default")
                    default
                }
                else -> default.also { wrongType(key, v) }
            }

        fun finiteFloat(key: Preferences.Key<Float>, default: Float): Float =
            when (val v = raw(key)) {
                null -> default
                is Float -> if (v.isFinite()) {
                    v
                } else {
                    log("Setting '${key.name}' value $v is not finite; using default")
                    default
                }
                else -> default.also { wrongType(key, v) }
            }

        inline fun <reified E : Enum<E>> enumValue(key: Preferences.Key<String>, default: E): E =
            when (val v = raw(key)) {
                null -> default
                is String -> enumValues<E>().firstOrNull { it.name == v }
                    ?: default.also { log("Setting '${key.name}' has unknown value '$v'; using default") }
                else -> default.also { wrongType(key, v) }
            }
    }
}
