package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.ValidationResult

/**
 * Pure validation of user-entered settings (Requirement 12.6, 13.1, 13.4, 16.1, 17.1).
 *
 * Every function returns [ValidationResult.Valid] or [ValidationResult.Invalid] with a
 * user-facing Indonesian message that states the valid range. Nothing here throws.
 */
object SettingsValidator {

    const val RPM_MAX_MIN: Int = 1_000
    const val RPM_MAX_MAX: Int = 20_000

    const val ODOMETER_MIN_KM: Double = 0.0
    const val ODOMETER_MAX_KM: Double = 999_999.9

    const val LOW_ENERGY_MIN: Int = 5
    const val LOW_ENERGY_MAX: Int = 50

    const val SERVICE_INTERVAL_MIN_KM: Int = 500
    const val SERVICE_INTERVAL_MAX_KM: Int = 20_000

    /** Unsigned decimal with at most one fractional digit; "," or "." as separator. */
    private val ODOMETER_PATTERN = Regex("""^\d+([.,]\d)?$""")

    /** Unsigned decimal with any number of fractional digits (used to pick an error message). */
    private val ANY_DECIMAL_PATTERN = Regex("""^\d+([.,]\d+)?$""")

    /** Negative decimal (used to pick an error message). */
    private val NEGATIVE_PATTERN = Regex("""^-\s*\d+([.,]\d+)?$""")

    /**
     * Valid iff `1000 ≤ rpmMax ≤ 20000`, `redline ≤ rpmMax`, and `shift ≤ rpmMax`
     * (Requirement 12.6, Property 20). The first failing rule determines the message.
     */
    fun validateRpmConfig(rpmMax: Int, redline: Int, shift: Int): ValidationResult = when {
        rpmMax !in RPM_MAX_MIN..RPM_MAX_MAX -> ValidationResult.Invalid(
            "RPM Max harus antara $RPM_MAX_MIN dan $RPM_MAX_MAX.",
        )
        redline > rpmMax -> ValidationResult.Invalid(
            "Redline RPM harus antara 0 dan RPM Max ($rpmMax).",
        )
        shift > rpmMax -> ValidationResult.Invalid(
            "Shift RPM harus antara 0 dan RPM Max ($rpmMax).",
        )
        else -> ValidationResult.Valid
    }

    /**
     * Valid iff [raw] (trimmed) is a number in 0.0..999999.9 with at most one decimal
     * digit, using "," or "." as the decimal separator (Requirement 13.1, 13.4, Property 21).
     */
    fun validateOdometer(raw: String): ValidationResult {
        val text = raw.trim()
        return when {
            text.isEmpty() -> ValidationResult.Invalid(
                "Odometer wajib diisi. ${odometerRangeText()}",
            )
            NEGATIVE_PATTERN.matches(text) -> ValidationResult.Invalid(
                "Odometer tidak boleh negatif. ${odometerRangeText()}",
            )
            !ANY_DECIMAL_PATTERN.matches(text) -> ValidationResult.Invalid(
                "Odometer harus berupa angka. ${odometerRangeText()}",
            )
            !ODOMETER_PATTERN.matches(text) -> ValidationResult.Invalid(
                "Odometer maksimal satu angka desimal. ${odometerRangeText()}",
            )
            else -> {
                val value = text.replace(',', '.').toDoubleOrNull()
                if (value != null && value >= ODOMETER_MIN_KM && value <= ODOMETER_MAX_KM) {
                    ValidationResult.Valid
                } else {
                    ValidationResult.Invalid(
                        "Odometer melebihi batas maksimum. ${odometerRangeText()}",
                    )
                }
            }
        }
    }

    /**
     * Returns the odometer value in km when [raw] passes [validateOdometer], otherwise null.
     * Lets callers save the parsed value without duplicating the parsing rules.
     */
    fun parseOdometer(raw: String): Double? {
        if (!validateOdometer(raw).isValid) return null
        return raw.trim().replace(',', '.').toDoubleOrNull()
    }

    /** Valid iff `5 ≤ percent ≤ 50` (Requirement 16.1). */
    fun validateLowEnergyThreshold(percent: Int): ValidationResult =
        if (percent in LOW_ENERGY_MIN..LOW_ENERGY_MAX) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid(
                "Ambang energi rendah harus antara $LOW_ENERGY_MIN% dan $LOW_ENERGY_MAX%.",
            )
        }

    /** Valid iff `500 ≤ km ≤ 20000` (Requirement 17.1). */
    fun validateServiceInterval(km: Int): ValidationResult =
        if (km in SERVICE_INTERVAL_MIN_KM..SERVICE_INTERVAL_MAX_KM) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid(
                "Interval servis harus antara $SERVICE_INTERVAL_MIN_KM dan $SERVICE_INTERVAL_MAX_KM km.",
            )
        }

    private fun odometerRangeText(): String = "Rentang valid 0,0 hingga 999999,9 km."
}
