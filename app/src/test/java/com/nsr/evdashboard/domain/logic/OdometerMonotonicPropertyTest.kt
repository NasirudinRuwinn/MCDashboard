package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.testutil.odometerKm
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll

/** One accumulation step: speed (km/h) >= 0 and Δt (ms) >= 0. */
private data class OdoMonotonicStep(val speedKmh: Int, val dtMillis: Long)

/**
 * Steps mixing realistic telemetry speeds (0..300 km/h) and Δt up to 5 s (covers the
 * 2 s clamp) with extreme non-negative values, so overflow and clamping paths are hit.
 */
private fun Arb.Companion.odoMonotonicStep(): Arb<OdoMonotonicStep> = arbitrary {
    OdoMonotonicStep(
        speedKmh = Arb.choice(Arb.int(TelemetryFrame.SPD), Arb.int(0..Int.MAX_VALUE)).bind(),
        dtMillis = Arb.choice(Arb.long(0L..5_000L), Arb.long(0L..Long.MAX_VALUE)).bind(),
    )
}

class OdometerMonotonicPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 8: Odometer tidak pernah berkurang - For all barisan pasangan (kecepatan ≥ 0, Δt ≥ 0), melakukan akumulasi berurutan menghasilkan nilai odometer yang monoton tidak menurun pada setiap langkah.
    // **Validates: Requirements 7.3**
    test("Property 8: sequential accumulation never decreases the odometer") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.odometerKm(),
            Arb.list(Arb.odoMonotonicStep(), 1..50),
        ) { start, steps ->
            var current = start
            steps.forEachIndexed { index, step ->
                val next = OdometerCalculator.accumulate(current, step.speedKmh, step.dtMillis)
                withClue("step $index: accumulate($current, ${step.speedKmh}, ${step.dtMillis})") {
                    next shouldBeGreaterThanOrEqual current
                }
                current = next
            }
        }
    }
})
