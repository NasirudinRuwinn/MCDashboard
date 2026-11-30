package com.nsr.evdashboard.domain.model

/** Kinds of telemetry parse failure (Requirement 25.4, 25.5). */
enum class ParseErrorKind { EMPTY, TRUNCATED, SYNTAX, WRONG_TYPE, OUT_OF_RANGE }

/** Parser outcome. The parser returns this instead of throwing (Requirement 25.7). */
sealed interface ParseResult {
    data class Success(val frame: TelemetryFrame) : ParseResult

    /** [field] names the offending field for WRONG_TYPE and OUT_OF_RANGE, otherwise null. */
    data class Error(val kind: ParseErrorKind, val field: String?, val message: String) : ParseResult
}

/** Settings input validation outcome (Requirement 12.6, 13.4, 16.1, 17.1). */
sealed interface ValidationResult {
    data object Valid : ValidationResult

    /** [message] is shown to the user and states the valid range. */
    data class Invalid(val message: String) : ValidationResult

    val isValid: Boolean get() = this is Valid
}
