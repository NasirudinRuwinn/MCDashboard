package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.ValidationResult
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotBeBlank
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll

/** Valid RPM_Max range from Property 20 / Requirement 12.6. */
private const val RPM_CFG_MAX_LOWER = 1000
private const val RPM_CFG_MAX_UPPER = 20000

/** One RPM configuration entered on the Settings screen. */
private data class RpmConfigCase(val rpmMax: Int, val redline: Int, val shift: Int)

/** Adds an offset without Int overflow, saturating at the Int bounds. */
private fun rpmCfgOffset(base: Int, delta: Long): Int =
    (base.toLong() + delta).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

/**
 * RPM_Max candidates: explicit boundary values around 1000 and 20000 (plus extremes),
 * the full valid range, dense bands at both bounds, and a wide band including negatives.
 */
private fun Arb.Companion.rpmCfgRpmMax(): Arb<Int> = Arb.choice(
    Arb.element(
        Int.MIN_VALUE, -1, 0, 1, 998, 999, 1000, 1001,
        8000, 12000, 19999, 20000, 20001, 20002, 50000, Int.MAX_VALUE,
    ),
    Arb.int(RPM_CFG_MAX_LOWER..RPM_CFG_MAX_UPPER),
    Arb.int(990..1010),
    Arb.int(19990..20010),
    Arb.int(-100_000..100_000),
)

/**
 * Redline_RPM / Shift_RPM candidates relative to [rpmMax]: equal or just around it,
 * at or below it (weighted twice so valid configurations are common), above it,
 * and any Int.
 */
private fun Arb.Companion.rpmCfgLimit(rpmMax: Int): Arb<Int> = Arb.choice(
    Arb.long(-3L..3L).map { rpmCfgOffset(rpmMax, it) },
    Arb.long(-20_000L..0L).map { rpmCfgOffset(rpmMax, it) },
    Arb.long(-20_000L..0L).map { rpmCfgOffset(rpmMax, it) },
    Arb.long(1L..20_000L).map { rpmCfgOffset(rpmMax, it) },
    Arb.int(),
)

private fun Arb.Companion.rpmConfigCase(): Arb<RpmConfigCase> = arbitrary {
    val rpmMax = Arb.rpmCfgRpmMax().bind()
    RpmConfigCase(
        rpmMax = rpmMax,
        redline = Arb.rpmCfgLimit(rpmMax).bind(),
        shift = Arb.rpmCfgLimit(rpmMax).bind(),
    )
}

/** Validity rule exactly as stated in Property 20. */
private fun expectedRpmConfigValid(case: RpmConfigCase): Boolean =
    case.rpmMax in RPM_CFG_MAX_LOWER..RPM_CFG_MAX_UPPER &&
        case.redline <= case.rpmMax &&
        case.shift <= case.rpmMax

class RpmConfigValidationPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 20: Validasi konfigurasi RPM - For all `rpmMax`, `redline`, `shift`, `validateRpmConfig` bernilai valid jika dan hanya jika `1000 ≤ rpmMax ≤ 20000` serta `redline ≤ rpmMax` dan `shift ≤ rpmMax`; selain itu menghasilkan error yang menyebutkan rentang valid.
    // **Validates: Requirements 12.6**
    test("Property 20: validateRpmConfig is valid iff 1000 <= rpmMax <= 20000, redline <= rpmMax, shift <= rpmMax; otherwise the error states the valid range") {
        checkAll(PropTestConfig(iterations = 100), Arb.rpmConfigCase()) { case ->
            val result = SettingsValidator.validateRpmConfig(case.rpmMax, case.redline, case.shift)
            withClue("validateRpmConfig(rpmMax=${case.rpmMax}, redline=${case.redline}, shift=${case.shift}) = $result") {
                result.isValid shouldBe expectedRpmConfigValid(case)

                if (!expectedRpmConfigValid(case)) {
                    val message = result.shouldBeInstanceOf<ValidationResult.Invalid>().message
                    message.shouldNotBeBlank()
                    if (case.rpmMax !in RPM_CFG_MAX_LOWER..RPM_CFG_MAX_UPPER) {
                        // RPM_Max itself is out of range: the message states 1000–20000.
                        message shouldContain RPM_CFG_MAX_LOWER.toString()
                        message shouldContain RPM_CFG_MAX_UPPER.toString()
                    } else {
                        // Redline or Shift exceeds RPM_Max: the message states the RPM_Max bound.
                        message shouldContain case.rpmMax.toString()
                    }
                }
            }
        }
    }
})
