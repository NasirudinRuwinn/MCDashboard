package com.nsr.evdashboard.data.parser

import com.nsr.evdashboard.domain.model.ParseResult
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.testutil.jsonFields
import com.nsr.evdashboard.testutil.telemetryFrame
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.filter
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll

// Feature: ev-motor-dashboard, Property 4: For all `TelemetryFrame` valid `f` dan kumpulan pasangan key asing (di luar `spd,rpm,fuel,left,right,hb`), mengurai JSON `f` dengan field asing tersebut menghasilkan `TelemetryFrame` yang sama dengan mengurai JSON `f` tanpa field asing.
// **Validates: Requirements 25.3**
class TelemetryUnknownFieldPropertyTest : FunSpec({

    val parser = TelemetryParserImpl()

    test("Property 4: unknown fields are ignored by the telemetry parser") {
        checkAll(
            PropTestConfig(iterations = 100),
            unknownFieldCaseArb,
            Arb.telemetryFrame(),
        ) { case, previous ->
            val withoutUnknown = parser.parse(case.jsonWithoutUnknown, previous)
            val withUnknown = parser.parse(case.jsonWithUnknown, previous)

            withoutUnknown shouldBe ParseResult.Success(case.frame)
            withUnknown shouldBe withoutUnknown
        }
    }
})

/** One generated input: the frame plus its JSON with and without foreign fields. */
private data class UnknownFieldCase(
    val frame: TelemetryFrame,
    val jsonWithoutUnknown: String,
    val jsonWithUnknown: String,
)

private val KNOWN_KEYS: Set<String> = setOf("spd", "rpm", "fuel", "left", "right", "hb")

/** Characters that never need escaping inside a JSON key. */
private val KEY_CHARS: List<Char> = ('a'..'z') + ('A'..'Z') + ('0'..'9') + listOf('_', '-')

/**
 * Foreign key names. Keys contain no escape sequences, so the decoded key equals the raw
 * text and the filter guarantees no collision with a known field. Case variants such as
 * "SPD" or near misses such as "spd2" stay in, since the parser matches keys exactly.
 */
private val unknownKeyArb: Arb<String> = arbitrary {
    val length = Arb.int(1..12).bind()
    buildString(length) {
        repeat(length) { append(Arb.element(KEY_CHARS).bind()) }
    }
}.filter { it !in KNOWN_KEYS }

/** Valid JSON number text: `-? (0 | [1-9][0-9]*) (.[0-9]+)? ([eE][+-]?[0-9]+)?`. */
private val jsonNumberArb: Arb<String> = arbitrary {
    val sign = if (Arb.boolean().bind()) "-" else ""
    val intPart = if (Arb.int(0..4).bind() == 0) "0" else Arb.long(1L..Long.MAX_VALUE).bind().toString()
    val fraction = if (Arb.boolean().bind()) "." + Arb.int(0..999_999).bind() else ""
    val exponent = if (Arb.boolean().bind()) {
        Arb.element(listOf("e", "E", "e+", "E-", "e-")).bind() + Arb.int(0..400).bind()
    } else {
        ""
    }
    sign + intPart + fraction + exponent
}

/** String pieces, including escapes and characters that look like JSON structure. */
private val STRING_PIECES: List<String> = listOf(
    "a", "Z", "0", " ", "{", "}", "[", "]", ":", ",", "spd", "\u00e9",
    "\\\"", "\\\\", "\\/", "\\n", "\\t", "\\u00e9", "\\u007B", "\\u007D",
)

/** Valid JSON string literal (quotes included). */
private val jsonStringArb: Arb<String> = arbitrary {
    "\"" + Arb.list(Arb.element(STRING_PIECES), 0..8).bind().joinToString("") + "\""
}

/**
 * Valid JSON value text of any type. Nested objects may reuse known keys ("spd", ...)
 * with any value; only top-level fields count, so those must be ignored too.
 * [depth] bounds the nesting so the total stays far below the parser's MAX_DEPTH.
 */
private fun jsonValueArb(depth: Int): Arb<String> = arbitrary {
    val maxKind = if (depth <= 0) 4 else 6
    when (Arb.int(0..maxKind).bind()) {
        0 -> jsonNumberArb.bind()
        1 -> jsonStringArb.bind()
        2 -> "true"
        3 -> "false"
        4 -> "null"
        5 -> {
            // bind() is a suspend call, so members are built in an inline loop rather
            // than inside joinToString's (non-inline) transform lambda.
            val members = mutableListOf<String>()
            repeat(Arb.int(0..3).bind()) {
                val key = if (Arb.boolean().bind()) {
                    Arb.element(KNOWN_KEYS.toList()).bind()
                } else {
                    unknownKeyArb.bind()
                }
                members += "\"$key\":" + jsonValueArb(depth - 1).bind()
            }
            members.joinToString(separator = ",", prefix = "{", postfix = "}")
        }
        else -> {
            val items = mutableListOf<String>()
            repeat(Arb.int(0..3).bind()) {
                items += jsonValueArb(depth - 1).bind()
            }
            items.joinToString(separator = ",", prefix = "[", postfix = "]")
        }
    }
}

private fun jsonObjectText(entries: List<Pair<String, String>>, spaced: Boolean): String {
    val separator = if (spaced) ", " else ","
    val colon = if (spaced) ": " else ":"
    return entries.joinToString(separator = separator, prefix = "{", postfix = "}") { (key, value) ->
        "\"$key\"$colon$value"
    }
}

/**
 * Builds the JSON of a valid frame (all six fields, shuffled order), then inserts 1..5
 * foreign fields at random positions. Known fields keep the same relative order in both
 * texts.
 */
private val unknownFieldCaseArb: Arb<UnknownFieldCase> = arbitrary { rs ->
    val frame = Arb.telemetryFrame().bind()
    val known = frame.jsonFields()
        .map { (key, value) -> key to value.toString() }
        .shuffled(rs.random)

    val merged = known.toMutableList()
    repeat(Arb.int(1..5).bind()) {
        val foreign = unknownKeyArb.bind() to jsonValueArb(depth = 2).bind()
        merged.add(Arb.int(0..merged.size).bind(), foreign)
    }

    val spaced = Arb.boolean().bind()
    UnknownFieldCase(
        frame = frame,
        jsonWithoutUnknown = jsonObjectText(known, spaced),
        jsonWithUnknown = jsonObjectText(merged, spaced),
    )
}
