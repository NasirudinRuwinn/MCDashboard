package com.nsr.evdashboard.ui.theme

import androidx.compose.ui.graphics.Color
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.ThemeVariant

/**
 * Day and Night palettes of the three Built_In_Themes (Requirements 10.1–10.4, 11.1).
 *
 * Speed text vs background contrast (WCAG 2.x, computed from the hex values below):
 *
 * | Theme          | Night (speed / bg)            | Day (speed / bg)              |
 * | -------------- | ----------------------------- | ----------------------------- |
 * | EV_NEON_RGB    | #E6FCFF / #05060F = 18.98 : 1 | #0A1030 / #F4F7FB = 17.30 : 1 |
 * | CYBER_CYAN     | #CCF7FF / #020B12 = 17.29 : 1 | #002B3D / #EEF8FB = 13.77 : 1 |
 * | STEALTH_AMBER  | #FFE2C2 / #0B0705 = 16.15 : 1 | #3A1400 / #FBF5EF = 15.16 : 1 |
 *
 * All six exceed the 7:1 minimum of Requirement 1.3. The speed text also stays above 7:1 on the
 * Night surfaces (14.88 : 1 or more) and on the white Day surfaces.
 */
object ThemePalettes {

    // -------------------------------------------------------------------------------------
    // EV_Neon_RGB: cyan, electric blue, magenta/violet, and amber accents (Requirement 10.2).
    // -------------------------------------------------------------------------------------

    val EvNeonRgbNight: ThemeConfig = ThemeConfig(
        theme = BuiltInTheme.EV_NEON_RGB,
        variant = ThemeVariant.NIGHT,
        background = Color(0xFF05060F),
        surface = Color(0xFF0E1124),
        surfaceVariant = Color(0xFF1A1F38),
        textPrimary = Color(0xFFE8F1FF),
        textSecondary = Color(0xFF9AA8C7),
        speedText = Color(0xFFE6FCFF),
        accentPrimary = Color(0xFF00E5FF),
        accentSecondary = Color(0xFFD500F9),
        accentGradient = listOf(
            Color(0xFF00E5FF), // cyan
            Color(0xFF2979FF), // electric blue
            Color(0xFFD500F9), // magenta/violet
            Color(0xFFFFC400), // amber
        ),
        rpmLow = Color(0xFF00E5FF),
        rpmMid = Color(0xFFD500F9),
        rpmRedline = Color(0xFFFF1744),
        rpmSegmentOff = Color(0xFF1A1F38),
        warning = Color(0xFFFF1744),
        serviceDueSoon = Color(0xFFFFD600),
        serviceOverdue = Color(0xFFFF1744),
        ridingEco = Color(0xFF00E676),
        ridingNormal = Color(0xFF2979FF),
        ridingPower = Color(0xFFFFC400),
        turnSignal = Color(0xFF00E676),
        highBeam = Color(0xFF448AFF),
        indicatorDim = Color(0xFF2A2F45),
    )

    val EvNeonRgbDay: ThemeConfig = ThemeConfig(
        theme = BuiltInTheme.EV_NEON_RGB,
        variant = ThemeVariant.DAY,
        background = Color(0xFFF4F7FB),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFD9DEEA),
        textPrimary = Color(0xFF0A1030),
        textSecondary = Color(0xFF4A5578),
        speedText = Color(0xFF0A1030),
        accentPrimary = Color(0xFF00838F),
        accentSecondary = Color(0xFFAA00FF),
        accentGradient = listOf(
            Color(0xFF00838F), // cyan (darkened for daylight)
            Color(0xFF2962FF), // electric blue
            Color(0xFFAA00FF), // magenta/violet
            Color(0xFFFF8F00), // amber
        ),
        rpmLow = Color(0xFF00838F),
        rpmMid = Color(0xFFAA00FF),
        rpmRedline = Color(0xFFD50000),
        rpmSegmentOff = Color(0xFFD9DEEA),
        warning = Color(0xFFD50000),
        serviceDueSoon = Color(0xFFFFB300),
        serviceOverdue = Color(0xFFD50000),
        ridingEco = Color(0xFF2E7D32),
        ridingNormal = Color(0xFF2962FF),
        ridingPower = Color(0xFFFF8F00),
        turnSignal = Color(0xFF2E7D32),
        highBeam = Color(0xFF2962FF),
        indicatorDim = Color(0xFFC5CBD8),
    )

    // -------------------------------------------------------------------------------------
    // Cyber_Cyan: electric blue-cyan accents (Requirement 10.3).
    // -------------------------------------------------------------------------------------

    val CyberCyanNight: ThemeConfig = ThemeConfig(
        theme = BuiltInTheme.CYBER_CYAN,
        variant = ThemeVariant.NIGHT,
        background = Color(0xFF020B12),
        surface = Color(0xFF0A1A24),
        surfaceVariant = Color(0xFF0F2633),
        textPrimary = Color(0xFFDDF7FF),
        textSecondary = Color(0xFF8FB3C2),
        speedText = Color(0xFFCCF7FF),
        accentPrimary = Color(0xFF00E5FF),
        accentSecondary = Color(0xFF00B0FF),
        accentGradient = listOf(
            Color(0xFF18FFFF),
            Color(0xFF00E5FF),
            Color(0xFF00B0FF),
            Color(0xFF2979FF),
        ),
        rpmLow = Color(0xFF18FFFF),
        rpmMid = Color(0xFF00B0FF),
        rpmRedline = Color(0xFFFF1744),
        rpmSegmentOff = Color(0xFF0F2633),
        warning = Color(0xFFFF1744),
        serviceDueSoon = Color(0xFFFFEA00),
        serviceOverdue = Color(0xFFFF1744),
        ridingEco = Color(0xFF1DE9B6),
        ridingNormal = Color(0xFF40C4FF),
        ridingPower = Color(0xFFFF6E40),
        turnSignal = Color(0xFF00E676),
        highBeam = Color(0xFF448AFF),
        indicatorDim = Color(0xFF1C3340),
    )

    val CyberCyanDay: ThemeConfig = ThemeConfig(
        theme = BuiltInTheme.CYBER_CYAN,
        variant = ThemeVariant.DAY,
        background = Color(0xFFEEF8FB),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFD3E6EC),
        textPrimary = Color(0xFF002B3D),
        textSecondary = Color(0xFF3F6475),
        speedText = Color(0xFF002B3D),
        accentPrimary = Color(0xFF00838F),
        accentSecondary = Color(0xFF0277BD),
        accentGradient = listOf(
            Color(0xFF00ACC1),
            Color(0xFF0097A7),
            Color(0xFF0277BD),
            Color(0xFF1565C0),
        ),
        rpmLow = Color(0xFF00ACC1),
        rpmMid = Color(0xFF0277BD),
        rpmRedline = Color(0xFFD50000),
        rpmSegmentOff = Color(0xFFD3E6EC),
        warning = Color(0xFFD50000),
        serviceDueSoon = Color(0xFFFFB300),
        serviceOverdue = Color(0xFFD50000),
        ridingEco = Color(0xFF00897B),
        ridingNormal = Color(0xFF0277BD),
        ridingPower = Color(0xFFE64A19),
        turnSignal = Color(0xFF2E7D32),
        highBeam = Color(0xFF2962FF),
        indicatorDim = Color(0xFFBFD3DA),
    )

    // -------------------------------------------------------------------------------------
    // Stealth_Amber: warm orange-red accents (Requirement 10.4).
    // -------------------------------------------------------------------------------------

    val StealthAmberNight: ThemeConfig = ThemeConfig(
        theme = BuiltInTheme.STEALTH_AMBER,
        variant = ThemeVariant.NIGHT,
        background = Color(0xFF0B0705),
        surface = Color(0xFF1A120D),
        surfaceVariant = Color(0xFF2A1C14),
        textPrimary = Color(0xFFFFEBD6),
        textSecondary = Color(0xFFB89A82),
        speedText = Color(0xFFFFE2C2),
        accentPrimary = Color(0xFFFF8F00),
        accentSecondary = Color(0xFFFF3D00),
        accentGradient = listOf(
            Color(0xFFFFC400),
            Color(0xFFFF9100),
            Color(0xFFFF6D00),
            Color(0xFFFF3D00),
        ),
        rpmLow = Color(0xFFFFC400),
        rpmMid = Color(0xFFFF6D00),
        rpmRedline = Color(0xFFFF1744),
        rpmSegmentOff = Color(0xFF2A1C14),
        warning = Color(0xFFFF1744),
        serviceDueSoon = Color(0xFFFFD600),
        serviceOverdue = Color(0xFFFF1744),
        ridingEco = Color(0xFF76FF03),
        ridingNormal = Color(0xFFFFAB40),
        ridingPower = Color(0xFFFF3D00),
        turnSignal = Color(0xFF00E676),
        highBeam = Color(0xFF448AFF),
        indicatorDim = Color(0xFF3A2A20),
    )

    val StealthAmberDay: ThemeConfig = ThemeConfig(
        theme = BuiltInTheme.STEALTH_AMBER,
        variant = ThemeVariant.DAY,
        background = Color(0xFFFBF5EF),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFEADBCF),
        textPrimary = Color(0xFF3A1400),
        textSecondary = Color(0xFF7A5238),
        speedText = Color(0xFF3A1400),
        accentPrimary = Color(0xFFE65100),
        accentSecondary = Color(0xFFBF360C),
        accentGradient = listOf(
            Color(0xFFFFA000),
            Color(0xFFF57C00),
            Color(0xFFE65100),
            Color(0xFFBF360C),
        ),
        rpmLow = Color(0xFFFFA000),
        rpmMid = Color(0xFFE65100),
        rpmRedline = Color(0xFFC62828),
        rpmSegmentOff = Color(0xFFEADBCF),
        warning = Color(0xFFC62828),
        serviceDueSoon = Color(0xFFFFB300),
        serviceOverdue = Color(0xFFC62828),
        ridingEco = Color(0xFF558B2F),
        ridingNormal = Color(0xFFEF6C00),
        ridingPower = Color(0xFFBF360C),
        turnSignal = Color(0xFF2E7D32),
        highBeam = Color(0xFF2962FF),
        indicatorDim = Color(0xFFD8C7B9),
    )

    /** Every palette, 3 themes × 2 variants, e.g. for contrast tests. */
    val all: List<ThemeConfig> = listOf(
        EvNeonRgbNight,
        EvNeonRgbDay,
        CyberCyanNight,
        CyberCyanDay,
        StealthAmberNight,
        StealthAmberDay,
    )

    /** Palette applied before settings have loaded (EV_Neon_RGB Night, Requirement 10.8). */
    val Default: ThemeConfig = EvNeonRgbNight

    /** Palette of [theme] in [variant]. Returns the same instance for the same arguments. */
    fun of(theme: BuiltInTheme, variant: ThemeVariant): ThemeConfig = when (theme) {
        BuiltInTheme.EV_NEON_RGB -> when (variant) {
            ThemeVariant.DAY -> EvNeonRgbDay
            ThemeVariant.NIGHT -> EvNeonRgbNight
        }

        BuiltInTheme.CYBER_CYAN -> when (variant) {
            ThemeVariant.DAY -> CyberCyanDay
            ThemeVariant.NIGHT -> CyberCyanNight
        }

        BuiltInTheme.STEALTH_AMBER -> when (variant) {
            ThemeVariant.DAY -> StealthAmberDay
            ThemeVariant.NIGHT -> StealthAmberNight
        }
    }
}
