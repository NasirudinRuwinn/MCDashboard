package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.RidingInput
import com.nsr.evdashboard.domain.model.RidingStyle
import com.nsr.evdashboard.domain.model.TelemetryFrame
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.double
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlin.math.abs

/** RPM_Max as accepted by settings validation (Requirement 12.6): 1000..20000. */
private fun Arb.Companion.ridingStyleRpmMax(): Arb<Int> = Arb.int(1_000..20_000)

/**
 * rpm for a given RPM_Max: any telemetry rpm (may exceed RPM_Max), or a value within ±3
 * of the 70% (POWER) or 50% (ECO) threshold so both boundaries are hit often, including
 * fractional thresholds when RPM_Max is not a multiple of 10.
 */
private fun ridingStyleRpmFor(rpmMax: Int): Arb<Int> = Arb.choice(
    Arb.int(TelemetryFrame.RPM),
    Arb.int(-3..3).map { (rpmMax * 7 / 10 + it).coerceIn(TelemetryFrame.RPM) },
    Arb.int(-3..3).map { (rpmMax / 2 + it).coerceIn(TelemetryFrame.RPM) },
)

/**
 * Finite acceleration in km/h/s: hundredth resolution (hits ±2.0 and 5.0 exactly),
 * explicit boundary values, and arbitrary finite doubles.
 */
private fun Arb.Companion.ridingStyleAccel(): Arb<Double> = Arb.choice(
    Arb.int(-2_000..2_000).map { it / 100.0 },
    Arb.element(-5.0, -4.99, -2.0, -1.99, -0.0, 0.0, 1.99, 2.0, 4.99, 5.0),
    Arb.double(-50.0..50.0, includeNonFiniteEdgeCases = false),
)

/** Speed 0..300 km/h with speed = 0 sampled often. */
private fun Arb.Companion.ridingStyleSpeed(): Arb<Int> =
    Arb.choice(Arb.constant(0), Arb.int(TelemetryFrame.SPD))

/** Duration of stable ECO conditions, concentrated around the 3 second boundary. */
private fun Arb.Companion.ridingStyleStableMillis(): Arb<Long> = Arb.choice(
    Arb.long(0L..10_000L),
    Arb.element(0L, 2_999L, 3_000L, 3_001L),
)

/** General RidingInput covering all three classes and their boundaries. */
private fun Arb.Companion.ridingStyleGeneralInput(): Arb<RidingInput> = arbitrary {
    val rpmMax = Arb.ridingStyleRpmMax().bind()
    RidingInput(
        rpm = ridingStyleRpmFor(rpmMax).bind(),
        rpmMax = rpmMax,
        accelKmhPerSec = Arb.ridingStyleAccel().bind(),
        speedKmh = Arb.ridingStyleSpeed().bind(),
        lowRpmStableMillis = Arb.ridingStyleStableMillis().bind(),
    )
}

/**
 * RidingInput near the ECO region (rpm up to just above 50%, |accel| up to 3 km/h/s),
 * so ECO and its boundaries are exercised often rather than only by chance.
 */
private fun Arb.Companion.ridingStyleNearEcoInput(): Arb<RidingInput> = arbitrary {
    val rpmMax = Arb.ridingStyleRpmMax().bind()
    RidingInput(
        rpm = Arb.int(0..(rpmMax / 2 + 3)).bind(),
        rpmMax = rpmMax,
        accelKmhPerSec = Arb.int(-300..300).bind() / 100.0,
        speedKmh = Arb.ridingStyleSpeed().bind(),
        lowRpmStableMillis = Arb.ridingStyleStableMillis().bind(),
    )
}

private fun Arb.Companion.ridingStyleInput(): Arb<RidingInput> =
    Arb.choice(Arb.ridingStyleGeneralInput(), Arb.ridingStyleNearEcoInput())

/**
 * Reference oracle written from the Property 13 text. Percentages are compared exactly
 * by cross-multiplication: rpm ≥ 70% rpmMax ⇔ 10·rpm ≥ 7·rpmMax, rpm < 50% rpmMax ⇔ 2·rpm < rpmMax.
 */
private fun ridingStyleExpected(input: RidingInput): RidingStyle {
    val rpm = input.rpm.toLong()
    val rpmMax = input.rpmMax.toLong()
    val power = 10L * rpm >= 7L * rpmMax || input.accelKmhPerSec >= 5.0
    val eco = input.speedKmh > 0 &&
        2L * rpm < rpmMax &&
        abs(input.accelKmhPerSec) < 2.0 &&
        input.lowRpmStableMillis >= 3_000L
    return when {
        power -> RidingStyle.POWER
        eco -> RidingStyle.ECO
        else -> RidingStyle.NORMAL
    }
}

class RidingStylePropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 13: Klasifikasi gaya berkendara konsisten dan tunggal - For all RidingInput, RidingStyleClassifier.classify mengembalikan tepat satu RidingStyle sesuai aturan prioritas: POWER bila rpm ≥ 70% rpmMax atau akselerasi ≥ 5 km/h/s; ECO bila kondisi POWER tidak terpenuhi dan speed > 0, rpm < 50% rpmMax, serta |perubahan kecepatan| < 2 km/h/s selama ≥ 3 detik; selain itu NORMAL.
    // **Validates: Requirements 14.1, 14.2, 14.3**
    test("Property 13: classify returns exactly one style following POWER -> ECO -> NORMAL priority") {
        checkAll(PropTestConfig(iterations = 100), Arb.ridingStyleInput()) { input ->
            val style = RidingStyleClassifier.classify(input)

            // Exactly one style, and the same one on every call (consistent).
            RidingStyle.entries.toList() shouldContain style
            RidingStyleClassifier.classify(input) shouldBe style

            style shouldBe ridingStyleExpected(input)
        }
    }
})
