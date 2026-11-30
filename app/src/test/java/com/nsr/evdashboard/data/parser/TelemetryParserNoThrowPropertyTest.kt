package com.nsr.evdashboard.data.parser

import com.nsr.evdashboard.domain.model.ParseResult
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.testutil.jsonFields
import com.nsr.evdashboard.testutil.telemetryFrame
import com.nsr.evdashboard.testutil.telemetryJson
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll

/**
 * Characters that drive the parser into its different branches: structural tokens, number
 * and literal characters, escapes, whitespace, control characters, non-ASCII and a lone
 * surrogate.
 */
private val JSON_ALPHABET: List<Char> =
    "{}[]\":,.-+eE0123456789 \t\n\r\\/ubfnrtalsx".toList() +
        listOf('\u0000', '\u001F', '\u00E9', '\uD83D', '\uFFFF')

/** Values placed into a known field to reach the number/type validation edge cases. */
private val ODD_VALUES: List<String> = listOf(
    "1e99999999999",
    "-1e99999999999",
    "1e-99999999999",
    "10e2147483647",
    "100e2147483647",
    "1e2147483648",
    "0e-2147483648",
    "-0",
    "-0.0",
    "1.5",
    "300.0000000001",
    "9".repeat(400),
    "\"42\"",
    "null",
    "true",
    "false",
    "[]",
    "{}",
    "[1,{\"a\":[null]}]",
    "\"\\u00zz\"",
    "\"\\uD83D\"",
    "01",
    "1.",
    ".5",
    "1e",
    "-",
)

/** Any previous frame, including out-of-range values; it must not affect whether parse throws. */
private fun Arb.Companion.anyPrevious(): Arb<TelemetryFrame> = arbitrary {
    TelemetryFrame(
        spd = Arb.int().bind(),
        rpm = Arb.int().bind(),
        fuel = Arb.int().bind(),
        left = Arb.int().bind(),
        right = Arb.int().bind(),
        hb = Arb.int().bind(),
    )
}

/** Random text built only from [JSON_ALPHABET], so it often looks almost like JSON. */
private fun Arb.Companion.jsonAlphabetString(): Arb<String> =
    Arb.list(Arb.element(JSON_ALPHABET), 0..64).map { it.joinToString("") }

/** Valid telemetry JSON cut off at a random position (strictly shorter than the original). */
private fun Arb.Companion.truncatedTelemetryJson(): Arb<String> = arbitrary {
    val json = Arb.telemetryJson().bind()
    json.take(Arb.int(0 until json.length).bind())
}

/** Valid telemetry JSON with 1..5 random insert/replace/delete edits. */
private fun Arb.Companion.mutatedTelemetryJson(): Arb<String> = arbitrary {
    val text = StringBuilder(Arb.telemetryJson().bind())
    repeat(Arb.int(1..5).bind()) {
        val op = Arb.int(0..2).bind()
        val ch = Arb.element(JSON_ALPHABET).bind()
        when {
            op == 0 || text.isEmpty() -> text.insert(Arb.int(0..text.length).bind(), ch)
            op == 1 -> text.setCharAt(Arb.int(0 until text.length).bind(), ch)
            else -> text.deleteCharAt(Arb.int(0 until text.length).bind())
        }
    }
    text.toString()
}

/** Objects or arrays nested up to 5000 levels, optionally left unclosed. */
private fun Arb.Companion.deeplyNestedJson(): Arb<String> = arbitrary {
    val depth = Arb.int(1..5_000).bind()
    val closed = Arb.boolean().bind()
    if (Arb.boolean().bind()) {
        "{\"x\":".repeat(depth) + "0" + (if (closed) "}".repeat(depth) else "")
    } else {
        "{\"spd\":" + "[".repeat(depth) + (if (closed) "]".repeat(depth) + "}" else "")
    }
}

/** Telemetry JSON where one known field holds a value from [ODD_VALUES]. */
private fun Arb.Companion.telemetryJsonWithOddValue(): Arb<String> = arbitrary {
    val fields = Arb.telemetryFrame().bind().jsonFields()
    val index = Arb.int(fields.indices).bind()
    val odd = Arb.element(ODD_VALUES).bind()
    fields.mapIndexed { i, (key, value) -> "\"$key\":" + if (i == index) odd else value.toString() }
        .joinToString(separator = ",", prefix = "{", postfix = "}")
}

class TelemetryParserNoThrowPropertyTest : FunSpec({

    val parser: TelemetryParser = TelemetryParserImpl()

    val inputs: List<Pair<String, Arb<String>>> = listOf(
        "Arb.string()" to Arb.string(),
        "JSON-alphabet string" to Arb.jsonAlphabetString(),
        "truncated JSON" to Arb.truncatedTelemetryJson(),
        "mutated JSON" to Arb.mutatedTelemetryJson(),
        "deeply nested JSON" to Arb.deeplyNestedJson(),
        "JSON with odd field value" to Arb.telemetryJsonWithOddValue(),
        "valid JSON" to Arb.telemetryJson(),
    )

    // Feature: ev-motor-dashboard, Property 5: Parser tidak pernah melempar exception - For all string masukan sembarang, parse mengembalikan ParseResult.Success atau ParseResult.Error tanpa pernah melempar exception ke pemanggil.
    // **Validates: Requirements 25.7**
    test("Property 5: parse never throws and always returns Success or Error") {
        for ((name, inputArb) in inputs) {
            withClue("input kind: $name") {
                checkAll(
                    PropTestConfig(iterations = 100),
                    inputArb,
                    Arb.anyPrevious(),
                ) { input, previous ->
                    // shouldNotThrowAny catches any Throwable, including StackOverflowError.
                    val result = shouldNotThrowAny { parser.parse(input, previous) }

                    (result is ParseResult.Success || result is ParseResult.Error) shouldBe true
                }
            }
        }
    }
})
