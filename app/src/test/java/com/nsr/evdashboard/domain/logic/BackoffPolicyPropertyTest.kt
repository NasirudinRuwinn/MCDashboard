package com.nsr.evdashboard.domain.logic

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

/**
 * Attempt indices i ≥ 0. Half of the samples fall in 0..40 so the uncapped part of the
 * sequence (0..4) and the cap boundary (5) are hit often; the rest cover the whole
 * non-negative Int range to exercise overflow safety for large indices.
 */
private fun Arb.Companion.backoffAttemptIndex(): Arb<Int> = Arb.choice(
    Arb.int(0..40),
    Arb.int(0..Int.MAX_VALUE),
)

/**
 * Reference model min(2^i, 30) computed in Long arithmetic. For i ≥ 62, 2^i is far
 * above 30 (and would overflow a Long shift), so the result is the cap.
 */
private fun backoffReferenceDelaySeconds(i: Int): Int =
    if (i >= 62) 30 else minOf(1L shl i, 30L).toInt()

class BackoffPolicyPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 15: Backoff reconnect eksponensial dengan batas 30 detik - For all indeks percobaan i ≥ 0, BackoffPolicy.delaySeconds(i) sama dengan min(2^i, 30) mengikuti urutan 1, 2, 4, 8, 16, 30, 30, … dan tidak pernah menurun.
    // **Validates: Requirements 23.1**
    test("Property 15: delaySeconds(i) equals min(2^i, 30) and never decreases") {
        // Documented sequence prefix 1, 2, 4, 8, 16, 30, 30, ...
        (0..7).map { BackoffPolicy.delaySeconds(it) } shouldBe listOf(1, 2, 4, 8, 16, 30, 30, 30)

        checkAll(
            PropTestConfig(iterations = 100),
            Arb.backoffAttemptIndex(),
            Arb.backoffAttemptIndex(),
        ) { x, y ->
            val a = minOf(x, y)
            val b = maxOf(x, y)

            BackoffPolicy.delaySeconds(a) shouldBe backoffReferenceDelaySeconds(a)
            BackoffPolicy.delaySeconds(b) shouldBe backoffReferenceDelaySeconds(b)

            // Never decreasing: a ≤ b implies delay(a) ≤ delay(b), including the next step.
            BackoffPolicy.delaySeconds(a) shouldBeLessThanOrEqual BackoffPolicy.delaySeconds(b)
            if (a < Int.MAX_VALUE) {
                BackoffPolicy.delaySeconds(a) shouldBeLessThanOrEqual BackoffPolicy.delaySeconds(a + 1)
            }
        }
    }
})
