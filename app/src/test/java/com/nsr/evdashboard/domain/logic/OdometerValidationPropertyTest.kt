package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.ValidationResult
import com.nsr.evdashboard.testutil.odometerKm
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll

/**
 * One odometer input with its expected outcome: [expectedTenths] is the accepted value in
 * exact 0.1 km units, or null when the input must be rejected.
 */
private data class OdoValidationCase(
    val label: String,
    val input: String,
    val expectedTenths: Long?,
)

/**
 * Ways a user may type a number in 0.1 km resolution. The Settings_Screen input allows at
 * most one decimal digit (Requirement 13.1) with "," or "." as the separator.
 */
private enum class OdoNumeralStyle { DOT, COMMA, INTEGER_IF_WHOLE, LEADING_ZEROS, PADDED }

/** Letters that make a numeral non-numeric ("e"/"E" excluded to avoid scientific notation). */
private const val ODO_NON_NUMERIC_LETTERS = "abcdfghkmnopqrstuvwxyzKMB"

/** Characters for fuzzed near-numeral strings, including signs, exponent and separators. */
private val ODO_FUZZ_ALPHABET: List<Char> = "0123456789.,-+eE \tx".toList()

/** Odometer input tenths for the first value above 999999.9 km. */
private const val ODO_FIRST_ABOVE_MAX_TENTHS = 10_000_000L

/** Unsigned decimal numeral with at most one fractional digit (Requirement 13.1). */
private val ODO_ORACLE_NUMERAL = Regex("""(\d+)(?:[.,](\d))?""")

private fun odoKmToTenths(km: Double): Long = Math.round(km * 10.0)

private fun formatOdoTenths(tenths: Long, style: OdoNumeralStyle): String {
    val intPart = tenths / 10
    val frac = tenths % 10
    return when (style) {
        OdoNumeralStyle.DOT -> "$intPart.$frac"
        OdoNumeralStyle.COMMA -> "$intPart,$frac"
        OdoNumeralStyle.INTEGER_IF_WHOLE -> if (frac == 0L) "$intPart" else "$intPart.$frac"
        OdoNumeralStyle.LEADING_ZEROS -> "00$intPart,$frac"
        OdoNumeralStyle.PADDED -> " $intPart.$frac\t"
    }
}

/**
 * Independent oracle in integer arithmetic: the accepted value in tenths when [raw]
 * (trimmed) is a number in 0.0..999999.9, otherwise null. The integer part, without
 * leading zeros, must have at most 6 digits; any single decimal digit then stays
 * within 999999.9.
 */
private fun odoOracleTenths(raw: String): Long? {
    val match = ODO_ORACLE_NUMERAL.matchEntire(raw.trim()) ?: return null
    val intDigits = match.groupValues[1].trimStart('0')
    if (intDigits.length > 6) return null
    val intPart = if (intDigits.isEmpty()) 0L else intDigits.toLong()
    val frac = match.groupValues[2].ifEmpty { "0" }.toLong()
    return intPart * 10 + frac
}

/** Numbers in 0.0..999999.9 (via [odometerKm], whose edge cases include both bounds). */
private fun Arb.Companion.odoValidInRangeCase(): Arb<OdoValidationCase> = arbitrary {
    val tenths = odoKmToTenths(Arb.odometerKm().bind())
    val style = Arb.enum<OdoNumeralStyle>().bind()
    OdoValidationCase("in range", formatOdoTenths(tenths, style), tenths)
}

/** Numbers above 999999.9: from 1000000.0 up, including very long integers. */
private fun Arb.Companion.odoAboveMaxCase(): Arb<OdoValidationCase> = Arb.choice(
    arbitrary {
        val tenths = Arb.long(ODO_FIRST_ABOVE_MAX_TENTHS..9_999_999_999_999L).bind()
        val style = Arb.enum<OdoNumeralStyle>().bind()
        OdoValidationCase("above max", formatOdoTenths(tenths, style), null)
    },
    Arb.long(1_000_000L..Long.MAX_VALUE).map {
        OdoValidationCase("above max", it.toString(), null)
    },
)

/** Negative numbers, from -0.1 down to -999999.9, with or without a space after "-". */
private fun Arb.Companion.odoNegativeCase(): Arb<OdoValidationCase> = arbitrary {
    val tenths = Arb.long(1L..9_999_999L).bind()
    val style = Arb.enum<OdoNumeralStyle>().bind()
    val gap = if (Arb.boolean().bind()) " " else ""
    OdoValidationCase("negative", "-$gap${formatOdoTenths(tenths, style).trim()}", null)
}

/** Inputs that are not numbers: fixed malformed forms and numerals with a letter inserted. */
private fun Arb.Companion.odoNonNumericCase(): Arb<OdoValidationCase> = Arb.choice(
    Arb.element(
        "", "   ", "abc", "km", ".", ",", "1.2.3", "1,2,3", "1..5", "1,000.5",
        "12 3", "--1", "0x1F", "NaN", "Infinity", "satu",
    ).map { OdoValidationCase("non-number", it, null) },
    arbitrary {
        val numeral = formatOdoTenths(
            odoKmToTenths(Arb.odometerKm().bind()),
            Arb.enum<OdoNumeralStyle>().bind(),
        )
        val pos = Arb.int(0..numeral.length).bind()
        val letter = Arb.element(ODO_NON_NUMERIC_LETTERS.toList()).bind()
        val input = numeral.substring(0, pos) + letter + numeral.substring(pos)
        OdoValidationCase("non-number", input, null)
    },
)

/** Fuzzed strings near the numeral format; expected outcome comes from [odoOracleTenths]. */
private fun Arb.Companion.odoFuzzCase(): Arb<OdoValidationCase> =
    Arb.list(Arb.element(ODO_FUZZ_ALPHABET), 0..10).map { chars ->
        val input = chars.joinToString("")
        OdoValidationCase("fuzz", input, odoOracleTenths(input))
    }

private fun Arb.Companion.odoValidationCase(): Arb<OdoValidationCase> = Arb.choice(
    Arb.odoValidInRangeCase(),
    Arb.odoAboveMaxCase(),
    Arb.odoNegativeCase(),
    Arb.odoNonNumericCase(),
    Arb.odoFuzzCase(),
)

class OdometerValidationPropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 21: Validasi odometer awal - For all masukan odometer, `validateOdometer` bernilai valid jika dan hanya jika masukan berupa angka dengan `0.0 ≤ nilai ≤ 999999.9`; nilai bukan angka, negatif, atau di atas batas ditolak.
    // **Validates: Requirements 13.4**
    test("Property 21: validateOdometer accepts exactly numbers in 0.0..999999.9 and rejects non-numbers, negatives, and values above the maximum") {
        checkAll(PropTestConfig(iterations = 100), Arb.odoValidationCase()) { case ->
            val expectedTenths = case.expectedTenths
            val result = SettingsValidator.validateOdometer(case.input)
            withClue("${case.label}: validateOdometer(\"${case.input}\")") {
                if (expectedTenths != null) {
                    result shouldBe ValidationResult.Valid
                    // Exact: tenths / 10.0 is the nearest double to the decimal value.
                    SettingsValidator.parseOdometer(case.input) shouldBe expectedTenths / 10.0
                } else {
                    val invalid = result.shouldBeInstanceOf<ValidationResult.Invalid>()
                    invalid.message.isNotBlank() shouldBe true
                    SettingsValidator.parseOdometer(case.input) shouldBe null
                }
            }
        }
    }
})
