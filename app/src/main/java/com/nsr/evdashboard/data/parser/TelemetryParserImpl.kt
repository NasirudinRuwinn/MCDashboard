package com.nsr.evdashboard.data.parser

import com.nsr.evdashboard.domain.model.ParseErrorKind
import com.nsr.evdashboard.domain.model.ParseResult
import com.nsr.evdashboard.domain.model.TelemetryFrame
import java.math.BigDecimal

/**
 * Turns one JSON telemetry payload into a [TelemetryFrame] (Requirement 25).
 */
interface TelemetryParser {
    /**
     * Parses [json]. Fields missing from the payload take their value from [previous]
     * (Requirement 25.2). Never throws; failures are returned as [ParseResult.Error]
     * (Requirement 25.7).
     */
    fun parse(json: String, previous: TelemetryFrame): ParseResult
}

/**
 * Hand-written JSON parser for the ESP32 payload
 * `{"spd":42,"rpm":6200,"fuel":78,"left":0,"right":1,"hb":0}`.
 *
 * A dedicated tokenizer is used (instead of `org.json`, which is stubbed in JVM unit tests,
 * or kotlinx.serialization, which reports errors as exceptions without a reliable kind) so
 * the parser can tell the error kinds apart:
 *
 * - [ParseErrorKind.EMPTY]: the input is empty or only whitespace.
 * - [ParseErrorKind.TRUNCATED]: the input ends before the JSON document is complete.
 * - [ParseErrorKind.SYNTAX]: malformed JSON, a top-level value that is not an object,
 *   content after the closing `}`, or nesting deeper than [MAX_DEPTH].
 * - [ParseErrorKind.WRONG_TYPE]: a known field holds a non-number or a non-integral number.
 *   [ParseResult.Error.field] names the field.
 * - [ParseErrorKind.OUT_OF_RANGE]: a known field holds an integer outside its
 *   [TelemetryFrame] range. [ParseResult.Error.field] names the field.
 *
 * Syntax is checked for the whole document before any field is validated, so a document
 * that is both malformed and has a bad field value reports TRUNCATED/SYNTAX. Known fields are
 * validated in the order spd, rpm, fuel, left, right, hb and the first failure is reported.
 *
 * Integral numbers written with a fraction or exponent (`42.0`, `4.2e1`) are accepted as
 * integers; `42.5` is WRONG_TYPE. Unknown fields are parsed for syntax and then ignored
 * (Requirement 25.3). When a key appears more than once, the last occurrence wins.
 *
 * The class is stateless and safe to share between threads.
 */
class TelemetryParserImpl : TelemetryParser {

    override fun parse(json: String, previous: TelemetryFrame): ParseResult =
        try {
            parseOrFail(json, previous)
        } catch (failure: ParseFailure) {
            ParseResult.Error(failure.kind, failure.field, failure.message)
        } catch (e: Exception) {
            // Defensive net for Requirement 25.7: nothing may escape to the caller.
            ParseResult.Error(ParseErrorKind.SYNTAX, null, "Unexpected parser error: ${e.message}")
        }

    private fun parseOrFail(json: String, previous: TelemetryFrame): ParseResult {
        if (json.isBlank()) {
            return ParseResult.Error(ParseErrorKind.EMPTY, null, "Payload is empty")
        }

        val values = JsonReader(json, KNOWN_FIELDS).readTopLevelObject()

        val frame = TelemetryFrame(
            spd = resolveField(values, FIELD_SPD, TelemetryFrame.SPD, previous.spd),
            rpm = resolveField(values, FIELD_RPM, TelemetryFrame.RPM, previous.rpm),
            fuel = resolveField(values, FIELD_FUEL, TelemetryFrame.FUEL, previous.fuel),
            left = resolveField(values, FIELD_LEFT, TelemetryFrame.BOOL, previous.left),
            right = resolveField(values, FIELD_RIGHT, TelemetryFrame.BOOL, previous.right),
            hb = resolveField(values, FIELD_HB, TelemetryFrame.BOOL, previous.hb),
        )
        return ParseResult.Success(frame)
    }

    /** Returns the validated value of [name], or [fallback] when the field is absent. */
    private fun resolveField(
        values: Map<String, JsonValue>,
        name: String,
        range: IntRange,
        fallback: Int,
    ): Int {
        val value = values[name] ?: return fallback
        val rangeText = "${range.first}..${range.last}"

        if (value !is JsonValue.Number) {
            throw ParseFailure(
                ParseErrorKind.WRONG_TYPE,
                name,
                "Field '$name' must be an integer but was ${value.typeName}",
            )
        }

        val decimal = try {
            BigDecimal(value.text)
        } catch (e: NumberFormatException) {
            // Only reachable for exponents beyond Int range, e.g. 1e9999999999.
            throw ParseFailure(
                ParseErrorKind.OUT_OF_RANGE,
                name,
                "Field '$name' value ${value.text} is outside $rangeText",
            )
        }

        if (!isIntegral(decimal)) {
            throw ParseFailure(
                ParseErrorKind.WRONG_TYPE,
                name,
                "Field '$name' must be an integer but was ${value.text}",
            )
        }

        val min = BigDecimal.valueOf(range.first.toLong())
        val max = BigDecimal.valueOf(range.last.toLong())
        if (decimal < min || decimal > max) {
            throw ParseFailure(
                ParseErrorKind.OUT_OF_RANGE,
                name,
                "Field '$name' value ${value.text} is outside $rangeText",
            )
        }
        return decimal.intValueExact()
    }

    private fun isIntegral(decimal: BigDecimal): Boolean =
        decimal.signum() == 0 || decimal.stripTrailingZeros().scale() <= 0

    /** Internal control-flow signal; always converted to [ParseResult.Error] in [parse]. */
    private class ParseFailure(
        val kind: ParseErrorKind,
        val field: String?,
        override val message: String,
    ) : RuntimeException(message) {
        // Stack traces are never used; skipping them keeps error paths cheap.
        override fun fillInStackTrace(): Throwable = this
    }

    /** Minimal JSON value model: only numbers keep their text, other types keep only their kind. */
    private sealed class JsonValue(val typeName: String) {
        class Number(val text: String) : JsonValue("number")
        object Str : JsonValue("string")
        object Bool : JsonValue("boolean")
        object Null : JsonValue("null")
        object Obj : JsonValue("object")
        object Arr : JsonValue("array")
    }

    /**
     * Single-use recursive-descent reader over [text]. Collects the values of [collectKeys]
     * from the top-level object and validates the syntax of everything else.
     */
    private class JsonReader(
        private val text: String,
        private val collectKeys: Set<String>,
    ) {
        private var pos = 0

        fun readTopLevelObject(): Map<String, JsonValue> {
            skipWhitespace()
            if (peek() != '{') {
                throw syntax("Payload must be a JSON object starting with '{'")
            }
            val values = readObject(depth = 1, collect = true)
            skipWhitespace()
            if (pos < text.length) {
                throw syntax("Unexpected content after closing '}' at position $pos")
            }
            return values
        }

        private fun readObject(depth: Int, collect: Boolean): Map<String, JsonValue> {
            checkDepth(depth)
            expect('{')
            val result = if (collect) HashMap<String, JsonValue>() else null

            skipWhitespace()
            if (peek() == '}') {
                pos++
                return result ?: emptyMap()
            }

            while (true) {
                skipWhitespace()
                if (peek() != '"') {
                    throw syntax("Expected field name at position $pos")
                }
                val key = readString()
                skipWhitespace()
                expect(':')
                val value = readValue(depth)
                if (result != null && key in collectKeys) {
                    result[key] = value
                }
                skipWhitespace()
                val separatorPos = pos
                when (val c = next()) {
                    ',' -> continue
                    '}' -> return result ?: emptyMap()
                    else -> throw syntax("Expected ',' or '}' but found '$c' at position $separatorPos")
                }
            }
        }

        private fun readArray(depth: Int) {
            checkDepth(depth)
            expect('[')
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return
            }
            while (true) {
                readValue(depth)
                skipWhitespace()
                val separatorPos = pos
                when (val c = next()) {
                    ',' -> continue
                    ']' -> return
                    else -> throw syntax("Expected ',' or ']' but found '$c' at position $separatorPos")
                }
            }
        }

        private fun readValue(depth: Int): JsonValue {
            skipWhitespace()
            return when (val c = peek()) {
                '{' -> {
                    readObject(depth + 1, collect = false)
                    JsonValue.Obj
                }
                '[' -> {
                    readArray(depth + 1)
                    JsonValue.Arr
                }
                '"' -> {
                    readString()
                    JsonValue.Str
                }
                't' -> {
                    readLiteral("true")
                    JsonValue.Bool
                }
                'f' -> {
                    readLiteral("false")
                    JsonValue.Bool
                }
                'n' -> {
                    readLiteral("null")
                    JsonValue.Null
                }
                else -> {
                    if (c == '-' || c in '0'..'9') {
                        JsonValue.Number(readNumber())
                    } else {
                        throw syntax("Unexpected character '$c' at position $pos")
                    }
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val builder = StringBuilder()
            while (true) {
                val c = next()
                when {
                    c == '"' -> return builder.toString()
                    c == '\\' -> builder.append(readEscape())
                    c < ' ' -> throw syntax("Unescaped control character in string at position ${pos - 1}")
                    else -> builder.append(c)
                }
            }
        }

        private fun readEscape(): Char {
            val escapePos = pos
            return when (val e = next()) {
                '"', '\\', '/' -> e
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> {
                    var code = 0
                    repeat(4) {
                        val hexPos = pos
                        val digit = Character.digit(next(), 16)
                        if (digit < 0) {
                            throw syntax("Invalid \\u escape at position $hexPos")
                        }
                        code = code * 16 + digit
                    }
                    code.toChar()
                }
                else -> throw syntax("Invalid escape '\\$e' at position $escapePos")
            }
        }

        private fun readLiteral(word: String) {
            for (expected in word) {
                if (pos >= text.length) throw truncated()
                if (text[pos] != expected) {
                    throw syntax("Invalid literal at position $pos, expected '$word'")
                }
                pos++
            }
        }

        /** Reads a JSON number: `-? (0 | [1-9][0-9]*) (.[0-9]+)? ([eE][+-]?[0-9]+)?`. */
        private fun readNumber(): String {
            val start = pos
            if (peek() == '-') pos++

            val first = peek()
            when (first) {
                '0' -> pos++
                in '1'..'9' -> readDigits()
                else -> throw syntax("Invalid number at position $pos")
            }

            if (pos < text.length && text[pos] == '.') {
                pos++
                requireDigit()
                readDigits()
            }

            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                requireDigit()
                readDigits()
            }

            return text.substring(start, pos)
        }

        private fun requireDigit() {
            if (peek() !in '0'..'9') {
                throw syntax("Expected digit at position $pos")
            }
        }

        private fun readDigits() {
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }

        private fun skipWhitespace() {
            while (pos < text.length) {
                when (text[pos]) {
                    ' ', '\t', '\n', '\r' -> pos++
                    else -> return
                }
            }
        }

        private fun checkDepth(depth: Int) {
            if (depth > MAX_DEPTH) {
                throw syntax("JSON nesting deeper than $MAX_DEPTH levels")
            }
        }

        /** Current character without consuming it; TRUNCATED at end of input. */
        private fun peek(): Char {
            if (pos >= text.length) throw truncated()
            return text[pos]
        }

        /** Consumes and returns the current character; TRUNCATED at end of input. */
        private fun next(): Char {
            val c = peek()
            pos++
            return c
        }

        private fun expect(expected: Char) {
            val at = pos
            val c = next()
            if (c != expected) {
                throw syntax("Expected '$expected' but found '$c' at position $at")
            }
        }

        private fun truncated(): ParseFailure =
            ParseFailure(ParseErrorKind.TRUNCATED, null, "Payload ended unexpectedly at position ${text.length}")

        private fun syntax(message: String): ParseFailure =
            ParseFailure(ParseErrorKind.SYNTAX, null, message)
    }

    companion object {
        const val FIELD_SPD = "spd"
        const val FIELD_RPM = "rpm"
        const val FIELD_FUEL = "fuel"
        const val FIELD_LEFT = "left"
        const val FIELD_RIGHT = "right"
        const val FIELD_HB = "hb"

        /** Maximum object/array nesting depth accepted; deeper input is a SYNTAX error. */
        const val MAX_DEPTH = 32

        private val KNOWN_FIELDS: Set<String> =
            setOf(FIELD_SPD, FIELD_RPM, FIELD_FUEL, FIELD_LEFT, FIELD_RIGHT, FIELD_HB)
    }
}
