package com.nsr.evdashboard.testutil

import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.DayNightConfig
import com.nsr.evdashboard.domain.model.DayNightSource
import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.domain.model.VehicleMode
import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import java.time.LocalTime

/** Shared Kotest generators for the ev-motor-dashboard spec. */

/** Telemetry_Frame with every field inside its valid range (Requirement 21.6, 25.1). */
fun Arb.Companion.telemetryFrame(): Arb<TelemetryFrame> = arbitrary {
    TelemetryFrame(
        spd = Arb.int(TelemetryFrame.SPD).bind(),
        rpm = Arb.int(TelemetryFrame.RPM).bind(),
        fuel = Arb.int(TelemetryFrame.FUEL).bind(),
        left = Arb.int(TelemetryFrame.BOOL).bind(),
        right = Arb.int(TelemetryFrame.BOOL).bind(),
        hb = Arb.int(TelemetryFrame.BOOL).bind(),
    )
}

/** Key/value pairs of a frame in the ESP32 payload field order. */
fun TelemetryFrame.jsonFields(): List<Pair<String, Int>> = listOf(
    "spd" to spd,
    "rpm" to rpm,
    "fuel" to fuel,
    "left" to left,
    "right" to right,
    "hb" to hb,
)

/**
 * Builds a JSON object text from key/value pairs. With [spaced] = true, optional
 * whitespace is inserted around separators (still valid JSON).
 */
fun jsonObjectOf(fields: List<Pair<String, Int>>, spaced: Boolean = false): String {
    val sep = if (spaced) ", " else ","
    val colon = if (spaced) ": " else ":"
    return fields.joinToString(separator = sep, prefix = "{", postfix = "}") { (k, v) ->
        "\"$k\"$colon$v"
    }
}

/**
 * Valid telemetry JSON text paired with the frame it encodes. Field order is shuffled
 * and whitespace is optional, so it covers inputs beyond the compact ESP32 format.
 */
fun Arb.Companion.telemetryJsonWithFrame(): Arb<Pair<TelemetryFrame, String>> = arbitrary { rs ->
    val frame = Arb.telemetryFrame().bind()
    val fields = frame.jsonFields().shuffled(rs.random)
    val spaced = Arb.boolean().bind()
    frame to jsonObjectOf(fields, spaced)
}

/** Valid telemetry JSON text containing all six fields with in-range values. */
fun Arb.Companion.telemetryJson(): Arb<String> = Arb.telemetryJsonWithFrame().map { it.second }

private const val MINUTES_PER_DAY = 24 * 60

private fun minuteOfDayToTime(minute: Int): LocalTime = LocalTime.of(minute / 60, minute % 60)

/**
 * Valid DayNightConfig: minute precision (as persisted) and dayStart < nightStart.
 */
fun Arb.Companion.dayNightConfig(): Arb<DayNightConfig> = arbitrary {
    val dayMinute = Arb.int(0..MINUTES_PER_DAY - 2).bind()
    val nightMinute = Arb.int(dayMinute + 1..MINUTES_PER_DAY - 1).bind()
    DayNightConfig(
        enabled = Arb.boolean().bind(),
        source = Arb.enum<DayNightSource>().bind(),
        dayStart = minuteOfDayToTime(dayMinute),
        nightStart = minuteOfDayToTime(nightMinute),
        manualVariant = Arb.enum<ThemeVariant>().bind(),
    )
}

/** Odometer value in km with 0.1 km resolution, range 0.0..999999.9. */
fun Arb.Companion.odometerKm(): Arb<Double> = Arb.long(0L..9_999_999L).map { it / 10.0 }

/**
 * SettingsState with every field inside its valid range (Requirement 28.3):
 * rpmMax 1000..20000, redline and shift <= rpmMax, lowEnergyThreshold 5..50,
 * serviceIntervalKm 500..20000, odometer values 0.0..999999.9.
 */
fun Arb.Companion.settingsState(): Arb<SettingsState> = arbitrary {
    val rpmMax = Arb.int(1000..20000).bind()
    SettingsState(
        themeId = Arb.enum<BuiltInTheme>().bind(),
        dayNight = Arb.dayNightConfig().bind(),
        vehicleMode = Arb.enum<VehicleMode>().bind(),
        rpmMax = rpmMax,
        redlineRpm = Arb.int(0..rpmMax).bind(),
        shiftRpm = Arb.int(0..rpmMax).bind(),
        rpmConfigManuallySet = Arb.boolean().bind(),
        odometerKm = Arb.odometerKm().bind(),
        lowEnergyThreshold = Arb.int(5..50).bind(),
        serviceIntervalKm = Arb.int(500..20000).bind(),
        lastServiceOdoKm = Arb.odometerKm().bind(),
        beepShiftAlert = Arb.boolean().bind(),
        beepLowEnergy = Arb.boolean().bind(),
        keepScreenOn = Arb.boolean().bind(),
        demoMode = Arb.boolean().bind(),
        autoSimulationFallback = Arb.boolean().bind(),
        miniMapEnabled = Arb.boolean().bind(),
        // Calibration offset in degrees, hundredth-degree resolution, -60..+60.
        leanCalibrationOffset = Arb.int(-6000..6000).bind() / 100f,
    )
}
