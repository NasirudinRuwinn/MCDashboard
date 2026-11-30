package com.nsr.evdashboard.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.RidingStyle
import com.nsr.evdashboard.domain.model.ServiceStatus
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.ui.theme.ColorContrast
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor

/** Stable test tags for the widgets in this file. */
object InfoWidgetTags {
    const val CLOCK = "info_clock"
    const val ODOMETER = "info_odometer"
    const val ODOMETER_VALUE = "info_odometer_value"
    const val RIDING_STYLE = "info_riding_style"
    const val SERVICE_BADGE = "info_service_badge"
    const val SERVICE_BADGE_TEXT = "info_service_badge_text"
}

// -----------------------------------------------------------------------------------------
// Pure formatting helpers (unit-testable without Compose)
// -----------------------------------------------------------------------------------------

/** Largest Odometer_Value that can be displayed (Requirement 7.8 / glossary). */
const val ODOMETER_DISPLAY_MAX_KM: Double = 999_999.9

/** Text shown on the overdue Service_Reminder badge (Requirement 17.4). */
const val SERVICE_OVERDUE_TEXT: String = "WAKTUNYA SERVIS"

private val CLOCK_24H_PATTERN: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * Formats [time] as hours and minutes (Requirement 6.1), following the system 12/24-hour
 * setting [is24Hour] (Requirement 6.3): `"HH:mm"` (e.g. `"07:05"`, `"18:30"`) or `"h:mm a"`
 * (e.g. `"7:05 AM"`, `"6:30 PM"`).
 *
 * Locale choice: digits are always ASCII because [DateTimeFormatter.ofPattern] uses
 * `DecimalStyle.STANDARD` regardless of locale. Only the AM/PM marker is locale-dependent, so
 * the 12-hour format uses the device [locale] by default to show the marker in the user's
 * language. Tests can pass a fixed locale (e.g. [Locale.US]) for deterministic output.
 */
fun formatClock(time: LocalTime, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    if (is24Hour) {
        CLOCK_24H_PATTERN.format(time)
    } else {
        DateTimeFormatter.ofPattern("h:mm a", locale).format(time)
    }

/**
 * Formats an Odometer_Value as `"123456.7 km"`: always one decimal, dot separator
 * (independent of the device locale), no grouping (Requirement 7.8).
 *
 * Rounding choice: the value is truncated (floored) to 0.1 km instead of rounded half-up.
 * A mechanical odometer only advances after the full 0.1 km has been covered, so showing
 * 12.35 km as "12.3" never claims distance that was not travelled, and the display never
 * jumps ahead of the stored value. The floor is applied to the shortest decimal
 * representation of the double (via [Double.toString]), so values such as 123456.7 that are
 * stored as 123456.69999… still display as "123456.7" rather than "123456.6".
 *
 * Non-finite or negative input shows "0.0 km"; input above [ODOMETER_DISPLAY_MAX_KM] is
 * clamped to it.
 */
fun formatOdometer(km: Double): String = "${formatOdometerNumber(km)} km"

/** Number part of [formatOdometer] without the unit, e.g. `"123456.7"`. */
fun formatOdometerNumber(km: Double): String {
    val clamped = when {
        km.isNaN() || km <= 0.0 -> 0.0
        km >= ODOMETER_DISPLAY_MAX_KM -> ODOMETER_DISPLAY_MAX_KM
        else -> km
    }
    return BigDecimal(clamped.toString())
        .setScale(1, RoundingMode.FLOOR)
        .toPlainString()
}

/**
 * Remaining service distance for the DUE_SOON badge (Requirement 17.3) as whole km, floored so
 * the badge never promises more distance than is actually left (e.g. 150.9 → `"150 km"`).
 * Non-finite or negative input shows `"0 km"`.
 */
fun formatRemainingServiceKm(remainingKm: Double): String {
    val whole = if (remainingKm.isNaN() || remainingKm <= 0.0) 0L else floor(remainingKm).toLong()
    return "$whole km"
}

/** Text shown on the Service_Reminder badge, or `null` when no badge is shown ([ServiceStatus.OK]). */
fun serviceBadgeText(status: ServiceStatus, remainingKm: Double): String? = when (status) {
    ServiceStatus.OK -> null
    ServiceStatus.DUE_SOON -> "SERVIS ${formatRemainingServiceKm(remainingKm)} lagi"
    ServiceStatus.OVERDUE -> SERVICE_OVERDUE_TEXT
}

/** Label of a [RidingStyle] on the Riding_Style_Indicator. */
fun ridingStyleLabel(style: RidingStyle): String = when (style) {
    RidingStyle.ECO -> "ECO"
    RidingStyle.NORMAL -> "NORMAL"
    RidingStyle.POWER -> "POWER"
}

/** Theme color of a [RidingStyle] (Requirement 14.4); each style maps to a different field. */
fun ridingStyleColor(style: RidingStyle, config: ThemeConfig): Color = when (style) {
    RidingStyle.ECO -> config.ridingEco
    RidingStyle.NORMAL -> config.ridingNormal
    RidingStyle.POWER -> config.ridingPower
}

/** Theme color of the Service_Reminder badge, or `null` for [ServiceStatus.OK]. */
fun serviceBadgeColor(status: ServiceStatus, config: ThemeConfig): Color? = when (status) {
    ServiceStatus.OK -> null
    ServiceStatus.DUE_SOON -> config.serviceDueSoon
    ServiceStatus.OVERDUE -> config.serviceOverdue
}

/**
 * Text/icon color on a Service_Reminder badge filled with [fill]: whichever of the theme's
 * [ThemeConfig.background] and [ThemeConfig.textPrimary] has the higher WCAG contrast against
 * [fill]. E.g. dark text on yellow, white text on the darker Day red.
 */
fun serviceBadgeContentColor(fill: Color, config: ThemeConfig): Color {
    val onBackground = ColorContrast.contrastRatio(config.background, fill)
    val onText = ColorContrast.contrastRatio(config.textPrimary, fill)
    return if (onBackground >= onText) config.background else config.textPrimary
}

// -----------------------------------------------------------------------------------------
// Composables
// -----------------------------------------------------------------------------------------

private val WidgetShape = RoundedCornerShape(8.dp)

/**
 * Digital clock showing the phone's system time (Requirements 6.1, 6.3). [time] should come
 * from `ClockProvider`, which emits right after each minute change (Requirement 6.2).
 */
@Composable
fun ClockWidget(
    time: LocalTime,
    is24Hour: Boolean,
    modifier: Modifier = Modifier,
) {
    val theme = LocalThemeConfig.current
    val text = remember(time, is24Hour) { formatClock(time, is24Hour) }
    Text(
        text = text,
        modifier = modifier.testTag(InfoWidgetTags.CLOCK),
        color = theme.textPrimary,
        fontSize = 22.sp,
        fontWeight = FontWeight.SemiBold,
        fontFamily = FontFamily.Monospace,
        maxLines = 1,
    )
}

/** Odometer_Value in km with one decimal, e.g. "ODO 123456.7 km" (Requirement 7.8). */
@Composable
fun OdometerView(
    odometerKm: Double,
    modifier: Modifier = Modifier,
) {
    val theme = LocalThemeConfig.current
    val text = remember(odometerKm) { formatOdometer(odometerKm) }
    Row(
        modifier = modifier.testTag(InfoWidgetTags.ODOMETER),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "ODO",
            color = theme.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            modifier = Modifier.testTag(InfoWidgetTags.ODOMETER_VALUE),
            color = theme.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

/**
 * Riding_Style_Indicator: shows ECO, NORMAL, or POWER in its own theme color
 * (Requirements 14.1–14.4).
 */
@Composable
fun RidingStyleIndicator(
    style: RidingStyle,
    modifier: Modifier = Modifier,
) {
    val theme = LocalThemeConfig.current
    val color = ridingStyleColor(style, theme)
    Text(
        text = ridingStyleLabel(style),
        modifier = modifier
            .testTag(InfoWidgetTags.RIDING_STYLE)
            .border(width = 2.dp, color = color, shape = WidgetShape)
            .background(color = theme.surface, shape = WidgetShape)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        color = color,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}

/**
 * Service_Reminder badge (Requirements 17.3, 17.4):
 * - [ServiceStatus.OK]: nothing is drawn (no node with [InfoWidgetTags.SERVICE_BADGE]).
 * - [ServiceStatus.DUE_SOON]: yellow badge with the remaining km.
 * - [ServiceStatus.OVERDUE]: red badge with "WAKTUNYA SERVIS".
 *
 * [remainingKm] is only used for DUE_SOON.
 */
@Composable
fun ServiceReminderBadge(
    status: ServiceStatus,
    remainingKm: Double,
    modifier: Modifier = Modifier,
) {
    val theme = LocalThemeConfig.current
    val color = serviceBadgeColor(status, theme) ?: return
    val text = serviceBadgeText(status, remainingKm) ?: return
    val contentColor = serviceBadgeContentColor(color, theme)
    Row(
        modifier = modifier
            .testTag(InfoWidgetTags.SERVICE_BADGE)
            .background(color = color, shape = WidgetShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Build,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = text,
            modifier = Modifier.testTag(InfoWidgetTags.SERVICE_BADGE_TEXT),
            color = contentColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

// -----------------------------------------------------------------------------------------
// Previews
// -----------------------------------------------------------------------------------------

@Composable
private fun InfoWidgetsPreviewContent(config: ThemeConfig) {
    DashboardTheme(config = config) {
        Column(
            modifier = Modifier
                .background(config.background)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ClockWidget(time = LocalTime.of(18, 30), is24Hour = true)
                ClockWidget(time = LocalTime.of(18, 30), is24Hour = false)
            }
            OdometerView(odometerKm = 123_456.7)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RidingStyleIndicator(style = RidingStyle.ECO)
                RidingStyleIndicator(style = RidingStyle.NORMAL)
                RidingStyleIndicator(style = RidingStyle.POWER)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ServiceReminderBadge(status = ServiceStatus.DUE_SOON, remainingKm = 150.4)
                ServiceReminderBadge(status = ServiceStatus.OVERDUE, remainingKm = -12.0)
                ServiceReminderBadge(status = ServiceStatus.OK, remainingKm = 1500.0)
            }
        }
    }
}

@Preview(name = "Info widgets - EV Neon Night")
@Composable
private fun InfoWidgetsNightPreview() {
    InfoWidgetsPreviewContent(ThemePalettes.of(BuiltInTheme.EV_NEON_RGB, ThemeVariant.NIGHT))
}

@Preview(name = "Info widgets - Stealth Amber Day")
@Composable
private fun InfoWidgetsDayPreview() {
    InfoWidgetsPreviewContent(ThemePalettes.of(BuiltInTheme.STEALTH_AMBER, ThemeVariant.DAY))
}
