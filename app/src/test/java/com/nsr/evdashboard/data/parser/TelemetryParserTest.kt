package com.nsr.evdashboard.data.parser

import com.nsr.evdashboard.domain.model.ParseErrorKind
import com.nsr.evdashboard.domain.model.ParseResult
import com.nsr.evdashboard.domain.model.TelemetryFrame
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf

/**
 * Example-based tests for the error cases of [TelemetryParserImpl] (Requirements 25.4, 25.5).
 * Every case checks [ParseResult.Error.kind] and [ParseResult.Error.field].
 */
class TelemetryParserTest : FunSpec({

    val parser: TelemetryParser = TelemetryParserImpl()

    // Non-zero so a wrongly successful parse cannot be mistaken for an error.
    val previous = TelemetryFrame(spd = 10, rpm = 2000, fuel = 50, left = 1, right = 0, hb = 1)

    fun parseError(json: String): ParseResult.Error =
        parser.parse(json, previous).shouldBeInstanceOf<ParseResult.Error>()

    fun expectError(json: String, kind: ParseErrorKind, field: String?) {
        val error = parseError(json)
        error.kind shouldBe kind
        error.field shouldBe field
        if (field != null) {
            error.message shouldContain field
        }
    }

    context("EMPTY") {
        listOf("" to "empty string", "   " to "spaces only", "\n\t\r " to "mixed whitespace")
            .forEach { (json, label) ->
                test("$label is EMPTY with no field") {
                    expectError(json, ParseErrorKind.EMPTY, null)
                }
            }
    }

    context("TRUNCATED") {
        listOf(
            "{",
            """{"spd":42""",
            """{"spd":42,"rpm":62""",
            """{"spd":42,"rpm":""",
            """{"sp""",
            """{"hb":tr""",
            """{"spd":42,"rpm":6200,"fuel":78,"left":0,"right":1,"hb":0""",
        ).forEach { json ->
            test("'$json' is TRUNCATED with no field") {
                expectError(json, ParseErrorKind.TRUNCATED, null)
            }
        }
    }

    context("SYNTAX") {
        listOf(
            "hello",
            "[1,2]",
            "42",
            """{spd:42}""",
            """{"spd":42,,"rpm":1}""",
            """{"spd":42 "rpm":1}""",
            """{"spd":42,}""",
            """{"spd":42}x""",
            """{"spd":42}{"spd":43}""",
            """{"spd":+1}""",
            """{"spd":01}""",
            """{"hb":nul}""",
        ).forEach { json ->
            test("'$json' is SYNTAX with no field") {
                expectError(json, ParseErrorKind.SYNTAX, null)
            }
        }
    }

    val fields = listOf("spd", "rpm", "fuel", "left", "right", "hb")

    context("WRONG_TYPE names the field") {
        val wrongValues = listOf("\"42\"", "true", "false", "null", "42.5", "0.5", "{}", "[]")
        fields.forEach { name ->
            wrongValues.forEach { value ->
                test("$name = $value is WRONG_TYPE") {
                    expectError("{\"$name\":$value}", ParseErrorKind.WRONG_TYPE, name)
                }
            }
        }
    }

    context("OUT_OF_RANGE names the field") {
        listOf(
            "spd" to "301",
            "spd" to "-1",
            "rpm" to "20001",
            "rpm" to "-1",
            "fuel" to "101",
            "fuel" to "-1",
            "left" to "2",
            "left" to "-1",
            "right" to "2",
            "right" to "-1",
            "hb" to "2",
            "hb" to "-1",
            "spd" to "3.01e2",
        ).forEach { (name, value) ->
            test("$name = $value is OUT_OF_RANGE") {
                expectError("{\"$name\":$value}", ParseErrorKind.OUT_OF_RANGE, name)
            }
        }
    }

    context("error precedence") {
        test("syntax error wins over an out-of-range value") {
            expectError("""{"spd":301,}""", ParseErrorKind.SYNTAX, null)
        }

        test("truncation wins over an out-of-range value") {
            expectError("""{"spd":301,"rpm":""", ParseErrorKind.TRUNCATED, null)
        }

        test("fields are validated in order spd, rpm, fuel, left, right, hb") {
            expectError("""{"hb":2,"spd":301}""", ParseErrorKind.OUT_OF_RANGE, "spd")
            expectError("""{"spd":"x","rpm":-1}""", ParseErrorKind.WRONG_TYPE, "spd")
            expectError("""{"rpm":"x","spd":500}""", ParseErrorKind.OUT_OF_RANGE, "spd")
            expectError("""{"right":true,"fuel":101}""", ParseErrorKind.OUT_OF_RANGE, "fuel")
            expectError("""{"hb":null,"left":2}""", ParseErrorKind.OUT_OF_RANGE, "left")
        }

        test("an invalid unknown field value does not produce a field error") {
            val result = parser.parse("""{"spd":42,"extra":"text","temp":-999}""", previous)
            result shouldBe ParseResult.Success(previous.copy(spd = 42))
        }
    }

    context("boundary values are not errors") {
        test("range limits and integral decimals are accepted") {
            parser.parse("""{"spd":300,"rpm":20000,"fuel":100,"left":1,"right":1,"hb":1}""", previous) shouldBe
                ParseResult.Success(TelemetryFrame(300, 20000, 100, 1, 1, 1))
            parser.parse("""{"spd":0,"rpm":0,"fuel":0,"left":0,"right":0,"hb":0}""", previous) shouldBe
                ParseResult.Success(TelemetryFrame.ZERO)
            parser.parse("""{"spd":42.0,"rpm":6.2e3}""", previous) shouldBe
                ParseResult.Success(previous.copy(spd = 42, rpm = 6200))
        }
    }

    test("EMPTY, TRUNCATED and SYNTAX errors carry a non-blank message") {
        listOf("", "{", "hello").forEach { json ->
            val error = parseError(json)
            error.field.shouldBeNull()
            error.message.isNotBlank() shouldBe true
        }
    }
})
