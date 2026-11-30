package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.TelemetryFrame
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll

/** Gauge arc used for one sample: any start angle and a non-negative sweep. */
private data class RpmAngleArc(val start: Float, val sweep: Float)

/**
 * One sample for Property 10: an rpmMax >= 1, an ordered pair a <= b, an RPM strictly
 * above rpmMax, and the gauge arc.
 */
private data class RpmAngleCase(
    val rpmMax: Int,
    val low: Int,
    val high: Int,
    val overMax: Int,
    val arc: RpmAngleArc,
)

/** Default 135°/270° arc mixed with arbitrary finite arcs (sweep >= 0, 0.01° resolution). */
private fun Arb.Companion.rpmAngleArc(): Arb<RpmAngleArc> = Arb.choice(
    Arb.constant(RpmAngleArc(RpmAngleMapper.DEFAULT_ARC_START, RpmAngleMapper.DEFAULT_ARC_SWEEP)),
    arbitrary {
        RpmAngleArc(
            start = Arb.int(-36_000..36_000).bind() / 100f,
            sweep = Arb.int(0..36_000).bind() / 100f,
        )
    },
)

/** RPM values: mostly the telemetry range (and a bit beyond), sometimes extreme. */
private fun Arb.Companion.rpmAngleRpm(): Arb<Int> = Arb.choice(
    Arb.int(TelemetryFrame.RPM),
    Arb.int(0..30_000),
    Arb.int(0..Int.MAX_VALUE),
)

/**
 * Cases built so that rpmMax <= Int.MAX_VALUE - 1, which always leaves room for an RPM
 * strictly above rpmMax without Int overflow.
 */
private fun Arb.Companion.rpmAngleCase(): Arb<RpmAngleCase> = arbitrary {
    val rpmMax = Arb.choice(Arb.int(1_000..20_000), Arb.int(1..Int.MAX_VALUE - 1)).bind()
    val a = Arb.rpmAngleRpm().bind()
    val b = Arb.rpmAngleRpm().bind()
    // Offset in 1..(Int.MAX_VALUE - rpmMax), computed in Long to avoid overflow.
    val headroom = Int.MAX_VALUE.toLong() - rpmMax
    val offset = 1L + Arb.int(0..Int.MAX_VALUE).map { it.toLong() }.bind() % headroom
    RpmAngleCase(
        rpmMax = rpmMax,
        low = minOf(a, b),
        high = maxOf(a, b),
        overMax = (rpmMax + offset).toInt(),
        arc = Arb.rpmAngleArc().bind(),
    )
}

class RpmAnglePropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 10: Sudut jarum RPM monoton dan ter-clamp - For all pasangan `rpm` `a ≤ b` dengan `rpmMax` ≥ 1, `angleDegrees(a) ≤ angleDegrees(b)`, dan untuk setiap `rpm > rpmMax`, `angleDegrees(rpm) = angleDegrees(rpmMax)`.
    // **Validates: Requirements 2.5, 2.4**
    test("Property 10: needle angle is monotonic in rpm and clamped at rpmMax") {
        checkAll(PropTestConfig(iterations = 100), Arb.rpmAngleCase()) { c ->
            fun angle(rpm: Int): Float =
                RpmAngleMapper.angleDegrees(rpm, c.rpmMax, c.arc.start, c.arc.sweep)

            val angleLow = angle(c.low)
            val angleHigh = angle(c.high)
            withClue("monotonic: a=${c.low}, b=${c.high}, rpmMax=${c.rpmMax}, arc=${c.arc}") {
                angleLow shouldBeLessThanOrEqual angleHigh
            }

            // Both sides clamp to rpmMax and evaluate the same Float expression,
            // so exact equality is expected.
            withClue("clamp: rpm=${c.overMax}, rpmMax=${c.rpmMax}, arc=${c.arc}") {
                angle(c.overMax) shouldBe angle(c.rpmMax)
            }
        }
    }
})
