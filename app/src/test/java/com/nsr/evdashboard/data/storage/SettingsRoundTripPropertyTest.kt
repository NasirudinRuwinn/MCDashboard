package com.nsr.evdashboard.data.storage

import com.nsr.evdashboard.testutil.settingsState
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.checkAll

/**
 * Round-trip of [SettingsMapper] on JVM, without a device or a DataStore file.
 *
 * Every value produced by [Arb.Companion.settingsState] lies inside the ranges that
 * [SettingsMapper.read] accepts (minute-precision times, rpmMax 1000..20000 with
 * redline/shift <= rpmMax, odometer 0.0..999999.9, finite calibration offset), so no
 * extra constraint is needed here.
 */
class SettingsRoundTripPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 22: Round-trip penyimpanan pengaturan - For all SettingsState valid, menulis seluruh field ke SettingsStore lalu membacanya kembali menghasilkan SettingsState yang sama (round-trip property).
    // **Validates: Requirements 28.3**
    test("Property 22: read(write(state)) == state, also when overwriting previously stored settings") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.settingsState(),
            Arb.settingsState(),
        ) { state, previouslyStored ->
            val errors = mutableListOf<String>()
            val logger: SettingsErrorLogger = { errors += it }

            // Fresh store.
            SettingsMapper.read(SettingsMapper.toPreferences(state), logger) shouldBe state

            // Store that already holds other settings: write must overwrite every field.
            val prefs = SettingsMapper.toPreferences(previouslyStored).toMutablePreferences()
            SettingsMapper.write(prefs, state)
            SettingsMapper.read(prefs.toPreferences(), logger) shouldBe state

            errors.shouldBeEmpty()
        }
    }
})
