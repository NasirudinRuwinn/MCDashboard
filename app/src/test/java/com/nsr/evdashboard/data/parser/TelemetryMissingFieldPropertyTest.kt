package com.nsr.evdashboard.data.parser

import com.nsr.evdashboard.domain.model.ParseResult
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.testutil.jsonFields
import com.nsr.evdashboard.testutil.jsonObjectOf
import com.nsr.evdashboard.testutil.telemetryFrame
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

/** Number of telemetry fields in the ESP32 payload (spd, rpm, fuel, left, right, hb). */
private const val FIELD_COUNT = 6

/** Whether the field at [index] (payload order) is removed under [removedMask]. */
private fun isRemoved(removedMask: Int, index: Int): Boolean = ((removedMask shr index) and 1) == 1

/**
 * Frame the parser must return: for each field, the value from [previous] when the field is
 * removed from the JSON, otherwise the value from [frame]. Indexes follow [jsonFields] order.
 */
private fun expectedFrame(frame: TelemetryFrame, previous: TelemetryFrame, removedMask: Int) =
    TelemetryFrame(
        spd = if (isRemoved(removedMask, 0)) previous.spd else frame.spd,
        rpm = if (isRemoved(removedMask, 1)) previous.rpm else frame.rpm,
        fuel = if (isRemoved(removedMask, 2)) previous.fuel else frame.fuel,
        left = if (isRemoved(removedMask, 3)) previous.left else frame.left,
        right = if (isRemoved(removedMask, 4)) previous.right else frame.right,
        hb = if (isRemoved(removedMask, 5)) previous.hb else frame.hb,
    )

class TelemetryMissingFieldPropertyTest : FunSpec({

    val parser: TelemetryParser = TelemetryParserImpl()

    // Feature: ev-motor-dashboard, Property 3: For all TelemetryFrame f, previous p, dan subset field yang dihapus dari JSON f, hasil parse memakai nilai dari p untuk setiap field yang hilang dan nilai dari f untuk field yang ada.
    // Validates: Requirements 25.2
    test("Property 3: missing fields take their value from previous, present fields from the JSON") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.telemetryFrame(),
            Arb.telemetryFrame(),
            // Bit i set = field i removed; 0..63 covers every subset, including none and all.
            Arb.int(0 until (1 shl FIELD_COUNT)),
            Arb.boolean(),
        ) { frame, previous, removedMask, spaced ->
            val keptFields = frame.jsonFields().filterIndexed { index, _ -> !isRemoved(removedMask, index) }
            val json = jsonObjectOf(keptFields, spaced)

            parser.parse(json, previous) shouldBe
                ParseResult.Success(expectedFrame(frame, previous, removedMask))
        }
    }
})
