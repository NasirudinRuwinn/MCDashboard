package com.nsr.evdashboard.data.simulation

import com.nsr.evdashboard.domain.model.TelemetryFrame
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll

/**
 * Extreme and boundary values: Long limits, zero, ±1, and the signal periods used by
 * [SimulationEngine] (and their neighbours) so floor-modulo edges are hit directly.
 */
private val simulationEdgeLongs: List<Long> = buildList {
    addAll(listOf(Long.MIN_VALUE, Long.MIN_VALUE + 1, -1L, 0L, 1L, Long.MAX_VALUE - 1, Long.MAX_VALUE))
    listOf(
        SimulationEngine.SPEED_PERIOD_MILLIS,
        SimulationEngine.TURN_PERIOD_MILLIS,
        SimulationEngine.HIGH_BEAM_PERIOD_MILLIS,
        SimulationEngine.FUEL_PERIOD_MILLIS,
    ).forEach { period ->
        addAll(listOf(period - 1, period, period + 1, -period, -period - 1))
    }
}

/**
 * Any Long value: a third are edge values, a third lie within a few simulated cycles
 * of zero (negative included), and a third cover the full Long range.
 */
private fun Arb.Companion.simulationLong(): Arb<Long> = Arb.choice(
    Arb.element(simulationEdgeLongs),
    Arb.long(-1_000_000L..1_000_000L),
    Arb.long(),
)

/** Number of consecutive frames checked from each sampled start time. */
private const val SWEEP_STEPS = 20

private fun assertFrameInRange(frame: TelemetryFrame, tMillis: Long, seed: Long) {
    withClue("frameAt(tMillis=$tMillis, seed=$seed) = $frame") {
        withClue("spd in ${TelemetryFrame.SPD}") { (frame.spd in TelemetryFrame.SPD) shouldBe true }
        withClue("rpm in ${TelemetryFrame.RPM}") { (frame.rpm in TelemetryFrame.RPM) shouldBe true }
        withClue("fuel in ${TelemetryFrame.FUEL}") { (frame.fuel in TelemetryFrame.FUEL) shouldBe true }
        withClue("left in ${TelemetryFrame.BOOL}") { (frame.left in TelemetryFrame.BOOL) shouldBe true }
        withClue("right in ${TelemetryFrame.BOOL}") { (frame.right in TelemetryFrame.BOOL) shouldBe true }
        withClue("hb in ${TelemetryFrame.BOOL}") { (frame.hb in TelemetryFrame.BOOL) shouldBe true }
        frame.isValid() shouldBe true
    }
}

class SimulationRangePropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 17: Frame simulasi selalu dalam rentang valid - For all langkah waktu/seed yang diberikan ke SimulationEngine, setiap TelemetryFrame yang dihasilkan memiliki spd ∈ 0..300, rpm ∈ 0..20000, fuel ∈ 0..100, dan left, right, hb ∈ {0, 1}.
    // **Validates: Requirements 21.6**
    test("Property 17: every simulated frame is within the valid TelemetryFrame ranges") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.simulationLong(),
            Arb.simulationLong(),
        ) { start, seed ->
            // Consecutive time steps as frames() would produce them (default interval).
            // Plain Long addition may wrap past Long.MAX_VALUE; any wrapped value is
            // still a legal input to frameAt, so the range check must hold there too.
            var t = start
            repeat(SWEEP_STEPS) {
                assertFrameInRange(SimulationEngine.frameAt(t, seed), t, seed)
                t += SimulationEngine.DEFAULT_INTERVAL_MILLIS
            }
        }
    }
})
