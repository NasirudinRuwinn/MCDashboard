package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.TelemetryFrame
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

/** Shift_RPM as allowed by settings: 0..RPM_Max, with RPM_Max at most 20000. */
private fun Arb.Companion.shiftAlertShiftRpm(): Arb<Int> = Arb.int(0..20_000)

/**
 * (rpm, shiftRpm) pairs. Half of the samples use any valid telemetry rpm; the other
 * half place rpm within ±400 of shiftRpm so the activation edge (rpm = shiftRpm), the
 * deactivation edge (rpm = shiftRpm − 200) and the hysteresis band between them are
 * hit often.
 */
private fun Arb.Companion.shiftAlertRpmAndShift(): Arb<Pair<Int, Int>> = arbitrary {
    val shiftRpm = Arb.shiftAlertShiftRpm().bind()
    val rpm = Arb.choice(
        Arb.int(TelemetryFrame.RPM),
        Arb.int(-400..400).map { offset -> (shiftRpm + offset).coerceIn(TelemetryFrame.RPM) },
    ).bind()
    rpm to shiftRpm
}

class ShiftAlertPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 11: Histeresis Shift_Alert - For all status sebelumnya, rpm, dan shiftRpm: nextShiftAlert bernilai true ketika rpm ≥ shiftRpm, false ketika rpm < shiftRpm − 200, dan mempertahankan status sebelumnya di zona antara keduanya.
    // **Validates: Requirements 15.1, 15.2**
    test("Property 11: nextShiftAlert activates at shiftRpm, deactivates below shiftRpm - 200, holds state in between") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.boolean(),
            Arb.shiftAlertRpmAndShift(),
        ) { previous, (rpm, shiftRpm) ->
            val next = AlertEvaluator.nextShiftAlert(previous, rpm, shiftRpm)

            when {
                rpm >= shiftRpm -> next shouldBe true
                rpm < shiftRpm - 200 -> next shouldBe false
                else -> next shouldBe previous
            }
        }
    }
})
