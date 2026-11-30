package com.nsr.evdashboard.data.parser

import com.nsr.evdashboard.domain.model.ParseResult
import com.nsr.evdashboard.testutil.jsonFields
import com.nsr.evdashboard.testutil.telemetryFrame
import com.nsr.evdashboard.testutil.telemetryJson
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll

// Feature: ev-motor-dashboard, Property 2: For all teks JSON valid yang berhasil diurai menjadi `p1`, mengurai `serialize(p1)` kembali menghasilkan `TelemetryFrame` yang sama dengan `p1`.
// **Validates: Requirements 26.3**
class TelemetryReparsePropertyTest : FunSpec({

    val parser = TelemetryParserImpl()
    val serializer = TelemetrySerializerImpl()

    test("Property 2: parse(serialize(parse(json))) equals parse(json) for valid telemetry JSON") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.choice(Arb.telemetryJson(), Arb.looseTelemetryJson()),
            Arb.telemetryFrame(),
            Arb.telemetryFrame(),
        ) { json, previous, previousForReparse ->
            val p1 = parser.parse(json, previous)
                .shouldBeInstanceOf<ParseResult.Success>()
                .frame

            // serialize(p1) carries every field, so the second parse must not depend on
            // whichever previous frame is supplied.
            parser.parse(serializer.serialize(p1), previousForReparse) shouldBe ParseResult.Success(p1)
        }
    }
})

/** Unknown keys, including case variants of known keys, that the parser must ignore. */
private val foreignKeys = listOf("temp", "volt", "odo", "SPD", "Rpm", "speed", "fuel_pct", "hb2", "")

/** Syntactically valid JSON values of every type, including nested known keys. */
private val foreignValues = listOf(
    "1",
    "-3.5e2",
    "\"x\"",
    "\"esc \\\" \\\\ \\u0041\"",
    "true",
    "false",
    "null",
    "{\"spd\":999}",
    "[1,2,{\"a\":[]}]",
)

private val whitespace = listOf("", " ", "\n", "\t", "\r\n ")

/** Integral spellings of [value] that the parser accepts as the same integer. */
private fun integralSpellings(value: Int): List<String> =
    listOf("$value", "$value.0", "${value}e0", "$value.00E+0")

/**
 * Valid telemetry JSON beyond the compact ESP32 format: any subset of the known fields
 * (possibly none), integral numbers written with a fraction or exponent, unknown fields,
 * shuffled order, and arbitrary whitespace.
 */
private fun Arb.Companion.looseTelemetryJson(): Arb<String> = arbitrary { rs ->
    val frame = Arb.telemetryFrame().bind()

    // bind() is a restricted suspend function, so it is only called directly in this
    // builder body or inside loops, never in non-inline lambdas such as joinToString's.
    val entries = mutableListOf<Pair<String, String>>()
    for ((key, value) in frame.jsonFields()) {
        if (Arb.boolean().bind()) {
            entries += key to Arb.element(integralSpellings(value)).bind()
        }
    }
    for (key in Arb.list(Arb.element(foreignKeys), 0..3).bind()) {
        entries += key to Arb.element(foreignValues).bind()
    }
    entries.shuffle(rs.random)

    val wsArb = Arb.element(whitespace)
    val json = StringBuilder()
    json.append(wsArb.bind()).append('{').append(wsArb.bind())
    for ((index, entry) in entries.withIndex()) {
        if (index > 0) json.append(',')
        json.append(wsArb.bind()).append('"').append(entry.first).append('"')
        json.append(wsArb.bind()).append(':').append(wsArb.bind())
        json.append(entry.second).append(wsArb.bind())
    }
    json.append('}').append(wsArb.bind())
    json.toString()
}
