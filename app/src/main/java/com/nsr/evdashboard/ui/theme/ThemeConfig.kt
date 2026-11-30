package com.nsr.evdashboard.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.ThemeVariant
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Central color configuration of one Built_In_Theme in one Day/Night variant
 * (Requirements 10.1, 11.1). Every dashboard component reads its colors from here via
 * [LocalThemeConfig] instead of hard-coding them.
 *
 * All colors are opaque sRGB.
 *
 * @property background screen background.
 * @property surface background of cards, panels, and badges.
 * @property surfaceVariant subtle fill (inactive tracks, dividers).
 * @property textPrimary main text color.
 * @property textSecondary labels and units.
 * @property speedText Speed_Display digits; contrast with [background] is ≥ 7:1 (Requirement 1.3).
 * @property accentPrimary main accent (buttons, gauge arc, selected state).
 * @property accentSecondary secondary accent.
 * @property accentGradient accent gradient stops of the theme, ordered for drawing.
 * @property rpmLow RPM zone color for low RPM (Requirement 3.3).
 * @property rpmMid RPM zone color for mid RPM.
 * @property rpmRedline RPM zone color from Redline_RPM upward (Requirements 2.2, 3.3).
 * @property rpmSegmentOff color of an unlit RPM_Bar_Meter segment.
 * @property warning warning color for Shift_Alert edge flash and Low_Energy_Alert.
 * @property serviceDueSoon yellow Service_Reminder color (Requirement 17.3).
 * @property serviceOverdue red Service_Reminder color (Requirement 17.4).
 * @property ridingEco Riding_Style_Indicator color for ECO (Requirement 14.4).
 * @property ridingNormal Riding_Style_Indicator color for NORMAL.
 * @property ridingPower Riding_Style_Indicator color for POWER.
 * @property turnSignal lit turn signal icon color.
 * @property highBeam lit high beam icon color, blue (Requirement 4.3).
 * @property indicatorDim color of an unlit indicator icon (Requirement 4.4).
 */
@Immutable
data class ThemeConfig(
    val theme: BuiltInTheme,
    val variant: ThemeVariant,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val speedText: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val accentGradient: List<Color>,
    val rpmLow: Color,
    val rpmMid: Color,
    val rpmRedline: Color,
    val rpmSegmentOff: Color,
    val warning: Color,
    val serviceDueSoon: Color,
    val serviceOverdue: Color,
    val ridingEco: Color,
    val ridingNormal: Color,
    val ridingPower: Color,
    val turnSignal: Color,
    val highBeam: Color,
    val indicatorDim: Color,
) {
    /** `true` for the Night variant (dark background, light text). */
    val isDark: Boolean
        get() = variant == ThemeVariant.NIGHT

    /** WCAG contrast ratio of [speedText] against [background]. */
    val speedTextContrast: Double
        get() = ColorContrast.contrastRatio(speedText, background)
}

/** WCAG 2.x relative luminance and contrast ratio, used to check Requirement 1.3. */
object ColorContrast {

    /** Minimum contrast ratio required for the speed digits (WCAG AAA, Requirement 1.3). */
    const val MIN_SPEED_TEXT_CONTRAST: Double = 7.0

    /**
     * Relative luminance in `0.0..1.0` of the sRGB components of [color] (alpha is ignored).
     * Formula: https://www.w3.org/TR/WCAG21/#dfn-relative-luminance
     */
    fun relativeLuminance(color: Color): Double {
        val srgb = color.convert(ColorSpaces.Srgb)
        return 0.2126 * linearize(srgb.red) +
            0.7152 * linearize(srgb.green) +
            0.0722 * linearize(srgb.blue)
    }

    /**
     * Contrast ratio `(L1 + 0.05) / (L2 + 0.05)` with `L1` the lighter luminance, in `1.0..21.0`.
     * Symmetric in its arguments.
     */
    fun contrastRatio(a: Color, b: Color): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun linearize(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
}
