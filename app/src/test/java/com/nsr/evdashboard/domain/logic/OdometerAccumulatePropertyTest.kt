package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.testutil.odometerKm
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll

/**
 * Δt in milliseconds, always ≥ 0. Roughly half of the samples fall inside the
 * unclamped window 0..2000 ms and half are above 2 seconds (up to 1 hour plus
 * very large gaps), so the clamp from Requirement 7.2 is always exercised.
 */
private fun Arb.Companion.odoAccumDeltaMillis(): Arb<Long> = Arb.choice(
    Arb.long(0L..OdometerCalculator.MAX_DT_MILLIS),
    Arb.long(OdometerCalculator.MAX_DT_MILLIS + 1..3_600_000L),
    Arb.long(3_600_001L..Long.MAX_VALUE),
)

/** Reference model: cur + v × min(Δt, 2000 ms) in hours, capped at 999999.9 km. */
private fun odoAccumExpected(current: Double, speedKmh: Int, dtMillis: Long): Double {
    val dtClamped = minOf(dtMillis, 2_000L)
    val distanceKm = speedKmh.toDouble() * dtClamped.toDouble() / 3_600_000.0
    return minOf(current + distanceKm, 999_999.9)
}

class OdometerAccumulatePropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 7: Akumulasi odometer sesuai v×Δt dengan clamp Δt - For all kecepatan v ≥ 0 dan Δt ≥ 0, accumulate(cur, v, dt) menambah cur sebesar v × min(dt, 2000ms) dikonversi ke jam, sehingga hasil selalu ≥ cur.
    // **Validates: Requirements 7.1, 7.2**
    test("Property 7: accumulate adds v × min(dt, 2000 ms) in hours and never goes below cur") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.odometerKm(),
            Arb.int(TelemetryFrame.SPD),
            Arb.odoAccumDeltaMillis(),
        ) { current, speedKmh, dtMillis ->
            val result = OdometerCalculator.accumulate(current, speedKmh, dtMillis)

            result shouldBe (odoAccumExpected(current, speedKmh, dtMillis) plusOrMinus 1e-9)
            result shouldBeGreaterThanOrEqual current

            if (dtMillis > OdometerCalculator.MAX_DT_MILLIS) {
                // Any gap longer than 2 seconds counts exactly as 2 seconds.
                result shouldBe OdometerCalculator.accumulate(
                    current,
                    speedKmh,
                    OdometerCalculator.MAX_DT_MILLIS,
                )
            }
        }
    }
})
