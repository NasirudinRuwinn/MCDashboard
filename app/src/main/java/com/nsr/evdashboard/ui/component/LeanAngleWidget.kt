package com.nsr.evdashboard.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nsr.evdashboard.data.sensor.LeanAngleMath
import com.nsr.evdashboard.data.sensor.LeanExtremes
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.MotionReading
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Stable test tags and texts of [LeanAngleWidget]. */
object LeanAngleWidgetTags {
    const val ROOT = "lean_widget"
    const val ANGLE = "lean_widget_angle"
    const val DIRECTION = "lean_widget_direction"
    const val G_LAT = "lean_widget_g_lat"
    const val G_LONG = "lean_widget_g_long"
    const val MAX_LEFT = "lean_widget_max_left"
    const val MAX_RIGHT = "lean_widget_max_right"
    const val CALIBRATE = "lean_widget_calibrate"
    const val RESET_MAX = "lean_widget_reset_max"
    const val UNAVAILABLE = "lean_widget_unavailable"

    /** Text shown when the phone lacks an accelerometer or gyroscope (Requirement 19.6). */
    const val TEXT_UNAVAILABLE = "Sensor tidak tersedia"

    /** Content description of the calibration button (Requirement 19.3). */
    const val DESC_CALIBRATE = "Kalibrasi titik nol lean angle"

    /** Content description of the reset-maximum button (Requirement 19.5). */
    const val DESC_RESET_MAX = "Reset lean angle maksimum"
}

// -----------------------------------------------------------------------------------------
// Pure formatting helpers (unit-testable without Compose)
// -----------------------------------------------------------------------------------------

/** Direction label for a lean to the left (negative angle). */
const val LEAN_DIRECTION_LEFT: String = "KIRI"

/** Direction label for a lean to the right (positive angle). */
const val LEAN_DIRECTION_RIGHT: String = "KANAN"

/** Direction label when the rounded angle is 0°. */
const val LEAN_DIRECTION_UPRIGHT: String = "TEGAK"

/**
 * Magnitude of a Lean_Angle in whole degrees, rounded half-up and limited to
 * [LeanAngleMath.MAX_LEAN_DEG] (Requirements 19.1, 19.2). NaN counts as 0.
 */
fun leanAngleWholeDegrees(leanDeg: Float): Int = abs(LeanAngleMath.clampLean(leanDeg)).roundToInt()

/** Lean magnitude as text, e.g. `"23°"` (Requirement 19.2). */
fun formatLeanAngle(leanDeg: Float): String = "${leanAngleWholeDegrees(leanDeg)}°"

/**
 * Direction of a Lean_Angle (Requirement 19.2). Positive is right and negative is left, matching
 * [LeanAngleMath]. When the angle rounds to 0° the direction is [LEAN_DIRECTION_UPRIGHT], so the
 * label never contradicts the displayed number.
 */
fun leanDirectionLabel(leanDeg: Float): String = when {
    leanAngleWholeDegrees(leanDeg) == 0 -> LEAN_DIRECTION_UPRIGHT
    leanDeg > 0f -> LEAN_DIRECTION_RIGHT
    else -> LEAN_DIRECTION_LEFT
}

/**
 * G_Force with two decimals and a dot separator regardless of device locale, e.g. `"0.45"` or
 * `"-1.20"` (Requirement 19.2). Non-finite input shows `"0.00"`, and values that round to zero
 * never show as `"-0.00"`.
 */
fun formatGForce(g: Float): String {
    val value = if (g.isFinite()) g else 0f
    val text = String.format(Locale.ROOT, "%.2f", value)
    return if (text == "-0.00") "0.00" else text
}

// -----------------------------------------------------------------------------------------
// Composable
// -----------------------------------------------------------------------------------------

private val LeanWidgetShape = RoundedCornerShape(8.dp)

/**
 * Lean_Angle and G_Force widget (Requirement 19).
 *
 * Shows the calibrated Lean_Angle in whole degrees with its direction KIRI/KANAN, lateral and
 * longitudinal G_Force with two decimals (Requirement 19.2), the maximum lean to each side since
 * the last reset with a reset button (Requirement 19.5), and a calibration button that sets the
 * current orientation as zero (Requirement 19.3). When [sensorsAvailable] is `false`, only the
 * title and "Sensor tidak tersedia" are shown (Requirement 19.6).
 *
 * @param reading latest reading from `MotionSensorService`; lean is positive to the right.
 * @param extremes maximum left/right lean since the last reset, both non-negative degrees.
 */
@Composable
fun LeanAngleWidget(
    reading: MotionReading,
    extremes: LeanExtremes,
    sensorsAvailable: Boolean,
    onCalibrate: () -> Unit,
    onResetMax: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalThemeConfig.current
    Column(
        modifier = modifier
            .testTag(LeanAngleWidgetTags.ROOT)
            .background(color = theme.surface, shape = LeanWidgetShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "LEAN ANGLE",
            color = theme.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        if (sensorsAvailable) {
            LeanAngleContent(
                reading = reading,
                extremes = extremes,
                onCalibrate = onCalibrate,
                onResetMax = onResetMax,
                theme = theme,
            )
        } else {
            Text(
                text = LeanAngleWidgetTags.TEXT_UNAVAILABLE,
                modifier = Modifier.testTag(LeanAngleWidgetTags.UNAVAILABLE),
                color = theme.textSecondary,
                fontSize = 15.sp,
                maxLines = 2,
            )
        }
    }
}

/** Readings, extremes, and buttons; only composed when the motion sensors exist. */
@Composable
private fun LeanAngleContent(
    reading: MotionReading,
    extremes: LeanExtremes,
    onCalibrate: () -> Unit,
    onResetMax: () -> Unit,
    theme: ThemeConfig,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LeanDial(leanDeg = reading.leanAngleDeg, theme = theme)
            Column {
                Text(
                    text = formatLeanAngle(reading.leanAngleDeg),
                    modifier = Modifier.testTag(LeanAngleWidgetTags.ANGLE),
                    color = theme.textPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                )
                Text(
                    text = leanDirectionLabel(reading.leanAngleDeg),
                    modifier = Modifier.testTag(LeanAngleWidgetTags.DIRECTION),
                    color = theme.accentPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LabeledValue(
                label = "G LAT",
                value = "${formatGForce(reading.gLat)} g",
                tag = LeanAngleWidgetTags.G_LAT,
                theme = theme,
            )
            LabeledValue(
                label = "G LONG",
                value = "${formatGForce(reading.gLong)} g",
                tag = LeanAngleWidgetTags.G_LONG,
                theme = theme,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LabeledValue(
                label = "MAKS $LEAN_DIRECTION_LEFT",
                value = formatLeanAngle(extremes.maxLeftDeg),
                tag = LeanAngleWidgetTags.MAX_LEFT,
                theme = theme,
            )
            LabeledValue(
                label = "MAKS $LEAN_DIRECTION_RIGHT",
                value = formatLeanAngle(extremes.maxRightDeg),
                tag = LeanAngleWidgetTags.MAX_RIGHT,
                theme = theme,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WidgetButton(
                text = "KALIBRASI",
                icon = Icons.Filled.Tune,
                description = LeanAngleWidgetTags.DESC_CALIBRATE,
                tag = LeanAngleWidgetTags.CALIBRATE,
                onClick = onCalibrate,
                theme = theme,
            )
            WidgetButton(
                text = "RESET",
                icon = Icons.Filled.Refresh,
                description = LeanAngleWidgetTags.DESC_RESET_MAX,
                tag = LeanAngleWidgetTags.RESET_MAX,
                onClick = onResetMax,
                theme = theme,
            )
        }
    }
}

/** Small half-circle dial with a bar tilted by the lean angle (positive = clockwise = right). */
@Composable
private fun LeanDial(leanDeg: Float, theme: ThemeConfig) {
    val lean = LeanAngleMath.clampLean(leanDeg)
    Canvas(modifier = Modifier.size(width = 64.dp, height = 36.dp)) {
        val strokeWidth = 4.dp.toPx()
        val radius = minOf(size.width / 2f, size.height) - strokeWidth / 2f
        val pivot = Offset(size.width / 2f, size.height - strokeWidth / 2f)
        drawArc(
            color = theme.surfaceVariant,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(pivot.x - radius, pivot.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
        rotate(degrees = lean, pivot = pivot) {
            drawLine(
                color = theme.accentPrimary,
                start = pivot,
                end = Offset(pivot.x, pivot.y - radius),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun LabeledValue(label: String, value: String, tag: String, theme: ThemeConfig) {
    Column {
        Text(
            text = label,
            color = theme.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
        )
        Text(
            text = value,
            modifier = Modifier.testTag(tag),
            color = theme.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

@Composable
private fun WidgetButton(
    text: String,
    icon: ImageVector,
    description: String,
    tag: String,
    onClick: () -> Unit,
    theme: ThemeConfig,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(tag)
            .semantics { contentDescription = description },
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = theme.surfaceVariant,
            contentColor = theme.textPrimary,
        ),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// -----------------------------------------------------------------------------------------
// Previews
// -----------------------------------------------------------------------------------------

@Composable
private fun LeanAngleWidgetPreviewContent(config: ThemeConfig) {
    DashboardTheme(config = config) {
        Row(
            modifier = Modifier
                .background(config.background)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LeanAngleWidget(
                reading = MotionReading(leanAngleDeg = -23.4f, gLat = -0.43f, gLong = 0.127f),
                extremes = LeanExtremes(maxLeftDeg = 35.2f, maxRightDeg = 41.6f),
                sensorsAvailable = true,
                onCalibrate = {},
                onResetMax = {},
            )
            LeanAngleWidget(
                reading = MotionReading(leanAngleDeg = 0f, gLat = 0f, gLong = 0f),
                extremes = LeanExtremes(),
                sensorsAvailable = false,
                onCalibrate = {},
                onResetMax = {},
            )
        }
    }
}

@Preview(name = "Lean angle - EV Neon Night")
@Composable
private fun LeanAngleWidgetNightPreview() {
    LeanAngleWidgetPreviewContent(ThemePalettes.of(BuiltInTheme.EV_NEON_RGB, ThemeVariant.NIGHT))
}

@Preview(name = "Lean angle - Stealth Amber Day")
@Composable
private fun LeanAngleWidgetDayPreview() {
    LeanAngleWidgetPreviewContent(ThemePalettes.of(BuiltInTheme.STEALTH_AMBER, ThemeVariant.DAY))
}
