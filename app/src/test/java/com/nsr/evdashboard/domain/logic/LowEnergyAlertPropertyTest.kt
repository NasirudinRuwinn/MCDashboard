package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.TelemetryFrame
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll

/** One Low_Energy_Alert evaluation input: previous state, fuel reading, threshold. */
private data class LowEnergyAlertCase(val active: Boolean, val fuel: Int, val threshold: Int)

/**
 * Mostly realistic inputs (threshold 5..50 as allowed by Settings, fuel 0..100) with
 * fuel concentrated within ±6 of the threshold so the activation edge, the hysteresis
 * band (threshold+1..threshold+3) and the deactivation edge are all hit often.
 * A small share uses arbitrary Int values to exercise the overflow-safe arithmetic.
 */
private fun Arb.Companion.lowEnergyAlertCase(): Arb<LowEnergyAlertCase> = arbitrary {
    val realistic = Arb.int(0..9).bind() != 0
    val active = Arb.boolean().bind()
    if (realistic) {
        val threshold = Arb.int(5..50).bind()
        val fuel = Arb.choice(
            Arb.int(threshold - 6..threshold + 6).map { it.coerceIn(TelemetryFrame.FUEL) },
            Arb.int(TelemetryFrame.FUEL),
        ).bind()
        LowEnergyAlertCase(active, fuel, threshold)
    } else {
        LowEnergyAlertCase(active, Arb.int().bind(), Arb.int().bind())
    }
}

class LowEnergyAlertPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 12: Histeresis Low_Energy_Alert - For all status sebelumnya, `fuel`, dan `threshold`: `nextLowEnergyAlert` bernilai true ketika `fuel ≤ threshold`, false ketika `fuel > threshold + 3`, dan mempertahankan status sebelumnya di zona antara keduanya.
    // **Validates: Requirements 16.2, 16.3**
    test("Property 12: Low_Energy_Alert activates at fuel <= threshold, deactivates above threshold + 3, otherwise holds") {
        checkAll(PropTestConfig(iterations = 100), Arb.lowEnergyAlertCase()) { case ->
            val fuel = case.fuel.toLong()
            val threshold = case.threshold.toLong()
            val expected = when {
                fuel <= threshold -> true
                fuel > threshold + 3 -> false
                else -> case.active
            }
            val actual = AlertEvaluator.nextLowEnergyAlert(case.active, case.fuel, case.threshold)
            withClue("nextLowEnergyAlert(active=${case.active}, fuel=${case.fuel}, threshold=${case.threshold})") {
                actual shouldBe expected
            }
        }
    }
})
