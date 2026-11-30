package com.nsr.evdashboard.domain.logic

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

private const val RPM_SEGMENT_TOTAL = 20

/** One case: rpmMax >= 1 and two RPM values 0 <= lowerRpm <= upperRpm. */
private data class RpmSegmentCase(val rpmMax: Int, val lowerRpm: Int, val upperRpm: Int)

/** RPM drawn below, around, or far above [rpmMax], so the clamp is exercised. */
private fun Arb.Companion.rpmSegmentRpm(rpmMax: Int): Arb<Int> {
    val doubleMax = (rpmMax.toLong() * 2).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    return Arb.choice(
        Arb.int(0..rpmMax),
        Arb.int(rpmMax..doubleMax),
        Arb.int(0..Int.MAX_VALUE),
    )
}

/**
 * rpmMax mixes realistic values (1..20000, covers RPM_Max 1000..20000 from settings)
 * with the full positive Int range; the two RPM values are sorted so lowerRpm <= upperRpm.
 */
private fun Arb.Companion.rpmSegmentCase(): Arb<RpmSegmentCase> = arbitrary {
    val rpmMax = Arb.choice(Arb.int(1..20000), Arb.int(1..Int.MAX_VALUE)).bind()
    val a = Arb.rpmSegmentRpm(rpmMax).bind()
    val b = Arb.rpmSegmentRpm(rpmMax).bind()
    RpmSegmentCase(rpmMax, minOf(a, b), maxOf(a, b))
}

/**
 * Reference for floor(min(rpm, rpmMax) / rpmMax × total), computed independently of the
 * implementation: count the thresholds k in 1..total with k / total <= min(rpm, rpmMax) / rpmMax,
 * i.e. k × rpmMax <= min(rpm, rpmMax) × total (exact Long arithmetic, no overflow).
 */
private fun expectedLitSegmentsReference(rpm: Int, rpmMax: Int, total: Int): Int {
    val scaledRpm = minOf(rpm, rpmMax).toLong() * total
    return (1..total).count { k -> k.toLong() * rpmMax <= scaledRpm }
}

class RpmSegmentPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 9: Pemetaan segmen RPM eksak dan monoton - For all `rpm` ≥ 0 dan `rpmMax` ≥ 1, `litSegments(rpm, rpmMax, 20)` sama dengan `floor(min(rpm, rpmMax) / rpmMax × 20)`, selalu berada di rentang 0..20, dan tidak menurun seiring kenaikan `rpm`.
    // **Validates: Requirements 3.2, 3.4**
    test("Property 9: litSegments is exact, within 0..20, and non-decreasing in rpm") {
        checkAll(PropTestConfig(iterations = 100), Arb.rpmSegmentCase()) { case ->
            val (rpmMax, lowerRpm, upperRpm) = case
            val litLower = RpmSegmentMapper.litSegments(lowerRpm, rpmMax, RPM_SEGMENT_TOTAL)
            val litUpper = RpmSegmentMapper.litSegments(upperRpm, rpmMax, RPM_SEGMENT_TOTAL)

            withClue("litSegments($lowerRpm, $rpmMax, $RPM_SEGMENT_TOTAL)") {
                litLower shouldBe expectedLitSegmentsReference(lowerRpm, rpmMax, RPM_SEGMENT_TOTAL)
                litLower shouldBeInRange 0..RPM_SEGMENT_TOTAL
            }
            withClue("litSegments($upperRpm, $rpmMax, $RPM_SEGMENT_TOTAL)") {
                litUpper shouldBe expectedLitSegmentsReference(upperRpm, rpmMax, RPM_SEGMENT_TOTAL)
                litUpper shouldBeInRange 0..RPM_SEGMENT_TOTAL
            }
            withClue("monotonic: rpm $lowerRpm <= $upperRpm with rpmMax $rpmMax") {
                litLower shouldBeLessThanOrEqual litUpper
            }
        }
    }
})
