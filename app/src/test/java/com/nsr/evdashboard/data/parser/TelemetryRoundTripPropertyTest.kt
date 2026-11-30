package com.nsr.evdashboard.data.parser

import com.nsr.evdashboard.domain.model.ParseResult
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.testutil.telemetryFrame
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

/**
 * "Any previous" frame: every field is an arbitrary Int, including values outside the
 * telemetry ranges, because the parser must ignore `previous` when all fields are present.
 */
private fun Arb.Companion.anyPreviousFrame(): Arb<TelemetryFrame> = arbitrary {
    TelemetryFrame(
        spd = Arb.int().bind(),
        rpm = Arb.int().bind(),
        fuel = Arb.int().bind(),
        left = Arb.int().bind(),
        right = Arb.int().bind(),
        hb = Arb.int().bind(),
    )
}

class TelemetryRoundTripPropertyTest : FunSpec({

    val parser: TelemetryParser = TelemetryParserImpl()
    val serializer: TelemetrySerializer = TelemetrySerializerImpl()

    // Feature: ev-motor-dashboard, Property 1: Telemetry round-trip (serialize lalu parse adalah identitas) - For all TelemetryFrame valid f, parse(serialize(f), previous) menghasilkan ParseResult.Success(f) yang sama dengan f, untuk previous apa pun.
    // **Validates: Requirements 26.2, 25.1**
    test("Property 1: parse(serialize(f), previous) returns Success(f) for any previous") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.telemetryFrame(),
            Arb.anyPreviousFrame(),
        ) { frame, previous ->
            val json = serializer.serialize(frame)

            parser.parse(json, previous) shouldBe ParseResult.Success(frame)
        }
    }
})
