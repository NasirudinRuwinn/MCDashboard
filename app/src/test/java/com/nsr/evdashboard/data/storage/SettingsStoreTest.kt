package com.nsr.evdashboard.data.storage

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.DayNightConfig
import com.nsr.evdashboard.domain.model.DayNightSource
import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.domain.model.VehicleMode
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import java.time.LocalTime

/**
 * Unit tests for corrupt settings data (Requirement 28.4) and Vehicle_Mode RPM defaults
 * (Requirement 12.4), run on the JVM against [SettingsMapper] and [SettingsTransforms].
 *
 * Wrong-typed values are injected by storing a value under a key of another type with the same
 * name: DataStore [Preferences.Key] equality depends only on the name, so the reader finds the
 * foreign-typed value under the real key.
 */
class SettingsStoreTest : FunSpec({

    // ---------------------------------------------------------------------------------------
    // Requirement 28.4: corrupt data falls back to defaults and is logged
    // ---------------------------------------------------------------------------------------

    test("stored valid settings read back unchanged without logging") {
        val errors = mutableListOf<String>()
        SettingsMapper.read(SettingsMapper.toPreferences(base), recorder(errors)) shouldBe base
        errors.shouldBeEmpty()
    }

    test("missing keys use defaults without logging") {
        val errors = mutableListOf<String>()
        SettingsMapper.read(emptyPreferences(), recorder(errors)) shouldBe SettingsState()
        errors.shouldBeEmpty()
    }

    test("missing RPM keys use the defaults of the stored Vehicle_Mode") {
        val errors = mutableListOf<String>()
        val prefs = mutablePreferencesOf(SettingsMapper.Keys.VEHICLE_MODE to VehicleMode.DIGITAL_EV.name)

        SettingsMapper.read(prefs, recorder(errors)) shouldBe SettingsState(
            vehicleMode = VehicleMode.DIGITAL_EV,
            rpmMax = 8000,
            redlineRpm = 7000,
            shiftRpm = 6500,
        )
        errors.shouldBeEmpty()
    }

    (wrongTypeCases + unknownEnumCases).forEach { case ->
        test("${case.description} uses the default and logs '${case.keyName}'") {
            val errors = mutableListOf<String>()
            val prefs = SettingsMapper.toPreferences(base).toMutablePreferences()
            prefs.putAll(case.corruptValue)

            // Only the corrupt field changes; every other field keeps its stored value.
            SettingsMapper.read(prefs.toPreferences(), recorder(errors)) shouldBe case.expected(base)
            withClue("log messages: $errors") {
                errors.any { it.contains("'${case.keyName}'") } shouldBe true
            }
        }
    }

    test("every key with a wrong type yields the full default state and logs each key") {
        val errors = mutableListOf<String>()
        val prefs = mutablePreferencesOf()
        // String keys get an Int; all other keys (Int/Boolean/Double/Float) get a String.
        STRING_KEY_NAMES.forEach { name -> prefs[intPreferencesKey(name)] = 7 }
        NON_STRING_KEY_NAMES.forEach { name -> prefs[stringPreferencesKey(name)] = "corrupt" }

        SettingsMapper.read(prefs.toPreferences(), recorder(errors)) shouldBe SettingsState()
        (STRING_KEY_NAMES + NON_STRING_KEY_NAMES).forEach { name ->
            withClue("log messages for '$name': $errors") {
                errors.any { it.contains("'$name'") } shouldBe true
            }
        }
    }

    test("readOdometer with a wrong-typed odometer returns 0.0 and logs") {
        val errors = mutableListOf<String>()
        val prefs = mutablePreferencesOf(floatPreferencesKey("odometer_km") to 321.5f)

        SettingsMapper.readOdometer(prefs, recorder(errors)) shouldBe 0.0
        errors.any { it.contains("'odometer_km'") } shouldBe true
    }

    // ---------------------------------------------------------------------------------------
    // Requirement 12.4: Vehicle_Mode change applies default RPM only if not set manually
    // ---------------------------------------------------------------------------------------

    test("changing Vehicle_Mode applies the mode's default RPM when not set manually") {
        val start = base.copy(
            vehicleMode = VehicleMode.MANUAL_KARBU,
            rpmMax = 13000,
            redlineRpm = 10000,
            shiftRpm = 9800,
            rpmConfigManuallySet = false,
        )

        val ev = SettingsTransforms.withVehicleMode(start, VehicleMode.DIGITAL_EV)
        ev shouldBe start.copy(
            vehicleMode = VehicleMode.DIGITAL_EV,
            rpmMax = 8000,
            redlineRpm = 7000,
            shiftRpm = 6500,
        )

        val karbu = SettingsTransforms.withVehicleMode(ev, VehicleMode.MANUAL_KARBU)
        karbu shouldBe start.copy(
            vehicleMode = VehicleMode.MANUAL_KARBU,
            rpmMax = 12000,
            redlineRpm = 9500,
            shiftRpm = 9000,
        )
    }

    test("saving RPM manually marks it as manual and later Vehicle_Mode changes keep it") {
        val start = SettingsState(vehicleMode = VehicleMode.MANUAL_KARBU)

        val manual = SettingsTransforms.withManualRpmConfig(start, rpmMax = 10000, redlineRpm = 8000, shiftRpm = 7500)
        manual shouldBe start.copy(rpmMax = 10000, redlineRpm = 8000, shiftRpm = 7500, rpmConfigManuallySet = true)

        val ev = SettingsTransforms.withVehicleMode(manual, VehicleMode.DIGITAL_EV)
        ev shouldBe manual.copy(vehicleMode = VehicleMode.DIGITAL_EV)

        SettingsTransforms.withVehicleMode(ev, VehicleMode.MANUAL_KARBU) shouldBe manual
    }

    test("manual RPM flag survives persistence, so a Vehicle_Mode change after restart keeps manual RPM") {
        val manual = SettingsTransforms.withManualRpmConfig(
            SettingsState(vehicleMode = VehicleMode.MANUAL_KARBU),
            rpmMax = 10000,
            redlineRpm = 8000,
            shiftRpm = 7500,
        )
        val prefs = SettingsMapper.toPreferences(manual).toMutablePreferences()

        // Same read-transform-write sequence as DataStoreSettingsStore.update.
        SettingsMapper.write(prefs, SettingsTransforms.withVehicleMode(SettingsMapper.read(prefs), VehicleMode.DIGITAL_EV))

        SettingsMapper.read(prefs.toPreferences()) shouldBe manual.copy(vehicleMode = VehicleMode.DIGITAL_EV)
    }

    test("a corrupt manual RPM flag reads as not manual, so a Vehicle_Mode change applies defaults") {
        val manual = SettingsTransforms.withManualRpmConfig(
            SettingsState(vehicleMode = VehicleMode.MANUAL_KARBU),
            rpmMax = 10000,
            redlineRpm = 8000,
            shiftRpm = 7500,
        )
        val prefs = SettingsMapper.toPreferences(manual).toMutablePreferences()
        prefs[stringPreferencesKey("rpm_config_manually_set")] = "yes"

        SettingsMapper.write(prefs, SettingsTransforms.withVehicleMode(SettingsMapper.read(prefs), VehicleMode.DIGITAL_EV))

        SettingsMapper.read(prefs.toPreferences()) shouldBe SettingsState(
            vehicleMode = VehicleMode.DIGITAL_EV,
            rpmMax = 8000,
            redlineRpm = 7000,
            shiftRpm = 6500,
            rpmConfigManuallySet = false,
        )
    }
})

private fun recorder(sink: MutableList<String>): SettingsErrorLogger = { sink += it }

/** One corrupt key injected into [base] and the state [SettingsMapper.read] must return. */
private data class CorruptCase(
    val description: String,
    val keyName: String,
    val corruptValue: Preferences.Pair<*>,
    val expected: (SettingsState) -> SettingsState,
)

/** Valid stored settings where every field differs from its default. */
private val base = SettingsState(
    themeId = BuiltInTheme.CYBER_CYAN,
    dayNight = DayNightConfig(
        enabled = true,
        source = DayNightSource.SYSTEM,
        dayStart = LocalTime.of(7, 30),
        nightStart = LocalTime.of(19, 15),
        manualVariant = ThemeVariant.DAY,
    ),
    vehicleMode = VehicleMode.DIGITAL_EV,
    rpmMax = 15000,
    redlineRpm = 11000,
    shiftRpm = 10000,
    rpmConfigManuallySet = true,
    odometerKm = 12345.6,
    lowEnergyThreshold = 20,
    serviceIntervalKm = 3000,
    lastServiceOdoKm = 10000.0,
    beepShiftAlert = true,
    beepLowEnergy = true,
    keepScreenOn = false,
    demoMode = true,
    autoSimulationFallback = false,
    miniMapEnabled = true,
    leanCalibrationOffset = 1.5f,
)

private val wrongTypeCases = listOf(
    CorruptCase("theme_id stored as Int", "theme_id", intPreferencesKey("theme_id") to 1) {
        it.copy(themeId = BuiltInTheme.EV_NEON_RGB)
    },
    CorruptCase("day_night_enabled stored as String", "day_night_enabled", stringPreferencesKey("day_night_enabled") to "true") {
        it.copy(dayNight = it.dayNight.copy(enabled = false))
    },
    CorruptCase("day_night_source stored as Boolean", "day_night_source", booleanPreferencesKey("day_night_source") to true) {
        it.copy(dayNight = it.dayNight.copy(source = DayNightSource.TIME))
    },
    CorruptCase("day_start_minute stored as String", "day_start_minute", stringPreferencesKey("day_start_minute") to "450") {
        it.copy(dayNight = it.dayNight.copy(dayStart = LocalTime.of(6, 0)))
    },
    CorruptCase("vehicle_mode stored as Int", "vehicle_mode", intPreferencesKey("vehicle_mode") to 1) {
        // Stored RPM values stay valid for the default mode, so only the mode changes.
        it.copy(vehicleMode = VehicleMode.MANUAL_KARBU)
    },
    CorruptCase("rpm_max stored as String", "rpm_max", stringPreferencesKey("rpm_max") to "15000") {
        // rpmMax falls back to the DIGITAL_EV default 8000; stored redline 11000 > 8000 is then
        // inconsistent, so the whole RPM config falls back to the DIGITAL_EV defaults.
        it.copy(rpmMax = 8000, redlineRpm = 7000, shiftRpm = 6500)
    },
    CorruptCase("shift_rpm stored as Boolean", "shift_rpm", booleanPreferencesKey("shift_rpm") to true) {
        it.copy(shiftRpm = 6500)
    },
    CorruptCase(
        "rpm_config_manually_set stored as Int",
        "rpm_config_manually_set",
        intPreferencesKey("rpm_config_manually_set") to 1,
    ) {
        it.copy(rpmConfigManuallySet = false)
    },
    CorruptCase("odometer_km stored as Float", "odometer_km", floatPreferencesKey("odometer_km") to 12345.6f) {
        it.copy(odometerKm = 0.0)
    },
    CorruptCase("last_service_odo_km stored as String", "last_service_odo_km", stringPreferencesKey("last_service_odo_km") to "10000") {
        it.copy(lastServiceOdoKm = 0.0)
    },
    CorruptCase("low_energy_threshold stored as Long", "low_energy_threshold", longPreferencesKey("low_energy_threshold") to 20L) {
        it.copy(lowEnergyThreshold = 15)
    },
    CorruptCase("service_interval_km stored as Double", "service_interval_km", doublePreferencesKey("service_interval_km") to 3000.0) {
        it.copy(serviceIntervalKm = 2000)
    },
    CorruptCase("keep_screen_on stored as String", "keep_screen_on", stringPreferencesKey("keep_screen_on") to "false") {
        it.copy(keepScreenOn = true)
    },
    CorruptCase(
        "auto_simulation_fallback stored as Int",
        "auto_simulation_fallback",
        intPreferencesKey("auto_simulation_fallback") to 0,
    ) {
        it.copy(autoSimulationFallback = true)
    },
    CorruptCase(
        "lean_calibration_offset stored as Double",
        "lean_calibration_offset",
        doublePreferencesKey("lean_calibration_offset") to 1.5,
    ) {
        it.copy(leanCalibrationOffset = 0f)
    },
)

private val unknownEnumCases = listOf(
    CorruptCase("unknown theme_id 'RAINBOW'", "theme_id", SettingsMapper.Keys.THEME_ID to "RAINBOW") {
        it.copy(themeId = BuiltInTheme.EV_NEON_RGB)
    },
    CorruptCase("wrong-case theme_id 'cyber_cyan'", "theme_id", SettingsMapper.Keys.THEME_ID to "cyber_cyan") {
        it.copy(themeId = BuiltInTheme.EV_NEON_RGB)
    },
    CorruptCase("unknown day_night_source 'MOON'", "day_night_source", SettingsMapper.Keys.DAY_NIGHT_SOURCE to "MOON") {
        it.copy(dayNight = it.dayNight.copy(source = DayNightSource.TIME))
    },
    CorruptCase("empty manual_variant", "manual_variant", SettingsMapper.Keys.MANUAL_VARIANT to "") {
        it.copy(dayNight = it.dayNight.copy(manualVariant = ThemeVariant.NIGHT))
    },
    CorruptCase("unknown vehicle_mode 'SCOOTER'", "vehicle_mode", SettingsMapper.Keys.VEHICLE_MODE to "SCOOTER") {
        it.copy(vehicleMode = VehicleMode.MANUAL_KARBU)
    },
)

private val STRING_KEY_NAMES = listOf("theme_id", "day_night_source", "manual_variant", "vehicle_mode")

private val NON_STRING_KEY_NAMES = listOf(
    "day_night_enabled",
    "day_start_minute",
    "night_start_minute",
    "rpm_max",
    "redline_rpm",
    "shift_rpm",
    "rpm_config_manually_set",
    "odometer_km",
    "low_energy_threshold",
    "service_interval_km",
    "last_service_odo_km",
    "beep_shift_alert",
    "beep_low_energy",
    "keep_screen_on",
    "demo_mode",
    "auto_simulation_fallback",
    "mini_map_enabled",
    "lean_calibration_offset",
)
