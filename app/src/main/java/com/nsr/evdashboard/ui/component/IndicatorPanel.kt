package com.nsr.evdashboard.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes

/** Test tags and semantic strings of [IndicatorPanel]. */
object IndicatorPanelTags {
    const val PANEL = "indicator_panel"
    const val LEFT_SIGNAL = "indicator_left_signal"
    const val RIGHT_SIGNAL = "indicator_right_signal"
    const val HIGH_BEAM = "indicator_high_beam"

    /** `stateDescription` of a lit indicator. */
    const val STATE_ON = "menyala"

    /** `stateDescription` of an unlit (dimmed) indicator. */
    const val STATE_OFF = "redup"

    const val DESC_LEFT_SIGNAL = "Sein kiri"
    const val DESC_RIGHT_SIGNAL = "Sein kanan"
    const val DESC_HIGH_BEAM = "Lampu jauh"
}

/**
 * Indicator_Panel: Sein Kiri, Lampu Jauh, and Sein Kanan icons (Requirement 4).
 *
 * The values are shown as received from the ESP32 (it already reads the blinking lamp wire), so
 * this component does not blink by itself. A lit turn signal uses `turnSignal`, a lit high beam
 * uses the blue `highBeam` color (Requirement 4.3), and an unlit icon uses `indicatorDim`
 * (Requirement 4.4). While [isStale] is `true` every icon is dimmed regardless of its value
 * (Requirement 23.4).
 *
 * Each icon exposes its state through `stateDescription` ([IndicatorPanelTags.STATE_ON] /
 * [IndicatorPanelTags.STATE_OFF]) for UI tests and accessibility.
 *
 * @param leftOn `true` when `left == 1`.
 * @param rightOn `true` when `right == 1`.
 * @param highBeamOn `true` when `hb == 1`.
 * @param isStale `true` when telemetry is stale (no valid frame for 3 seconds while CONNECTED).
 * @param iconSize size of each icon.
 */
@Composable
fun IndicatorPanel(
    leftOn: Boolean,
    rightOn: Boolean,
    highBeamOn: Boolean,
    isStale: Boolean,
    modifier: Modifier = Modifier,
    iconSize: Dp = 48.dp,
) {
    val theme = LocalThemeConfig.current
    val leftLit = leftOn && !isStale
    val rightLit = rightOn && !isStale
    val highBeamLit = highBeamOn && !isStale

    Row(
        modifier = modifier
            .testTag(IndicatorPanelTags.PANEL)
            .background(theme.surface, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IndicatorIcon(
            lit = leftLit,
            litColor = theme.turnSignal,
            description = IndicatorPanelTags.DESC_LEFT_SIGNAL,
            tag = IndicatorPanelTags.LEFT_SIGNAL,
            size = iconSize,
        ) { color -> drawTurnArrow(color, pointsLeft = true) }

        IndicatorIcon(
            lit = highBeamLit,
            litColor = theme.highBeam,
            description = IndicatorPanelTags.DESC_HIGH_BEAM,
            tag = IndicatorPanelTags.HIGH_BEAM,
            size = iconSize,
        ) { color -> drawHighBeam(color) }

        IndicatorIcon(
            lit = rightLit,
            litColor = theme.turnSignal,
            description = IndicatorPanelTags.DESC_RIGHT_SIGNAL,
            tag = IndicatorPanelTags.RIGHT_SIGNAL,
            size = iconSize,
        ) { color -> drawTurnArrow(color, pointsLeft = false) }
    }
}

/** One indicator glyph drawn in [litColor] when [lit], otherwise in the theme's `indicatorDim`. */
@Composable
private fun IndicatorIcon(
    lit: Boolean,
    litColor: Color,
    description: String,
    tag: String,
    size: Dp,
    drawGlyph: DrawScope.(Color) -> Unit,
) {
    val color = if (lit) litColor else LocalThemeConfig.current.indicatorDim
    val state = if (lit) IndicatorPanelTags.STATE_ON else IndicatorPanelTags.STATE_OFF

    Box(
        modifier = Modifier
            .size(size)
            .testTag(tag)
            .semantics {
                contentDescription = description
                stateDescription = state
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) { drawGlyph(color) }
    }
}

/**
 * Turn signal arrow: triangular head plus a rectangular stem. Drawn by hand instead of an
 * auto-mirrored Material icon so the physical left/right direction never flips in RTL locales.
 */
private fun DrawScope.drawTurnArrow(color: Color, pointsLeft: Boolean) {
    val w = size.width
    val h = size.height
    // Coordinates are written for a left-pointing arrow and mirrored for the right one.
    fun x(fraction: Float): Float = if (pointsLeft) w * fraction else w * (1f - fraction)

    val path = Path().apply {
        moveTo(x(0.05f), h * 0.5f)
        lineTo(x(0.5f), h * 0.12f)
        lineTo(x(0.5f), h * 0.34f)
        lineTo(x(0.95f), h * 0.34f)
        lineTo(x(0.95f), h * 0.66f)
        lineTo(x(0.5f), h * 0.66f)
        lineTo(x(0.5f), h * 0.88f)
        close()
    }
    drawPath(path = path, color = color)
}

/** High beam glyph: a D-shaped lamp on the right with straight horizontal beams on the left. */
private fun DrawScope.drawHighBeam(color: Color) {
    val w = size.width
    val h = size.height

    val lamp = Path().apply {
        moveTo(w * 0.55f, h * 0.15f)
        cubicTo(w * 1.0f, h * 0.15f, w * 1.0f, h * 0.85f, w * 0.55f, h * 0.85f)
        close()
    }
    drawPath(path = lamp, color = color)

    val strokeWidth = h * 0.08f
    listOf(0.22f, 0.40f, 0.60f, 0.78f).forEach { yFraction ->
        drawLine(
            color = color,
            start = Offset(w * 0.06f, h * yFraction),
            end = Offset(w * 0.42f, h * yFraction),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

@Preview(name = "Indicator panel - left + high beam (Night)", showBackground = true)
@Composable
private fun IndicatorPanelNightPreview() {
    DashboardTheme(config = ThemePalettes.of(BuiltInTheme.EV_NEON_RGB, ThemeVariant.NIGHT)) {
        IndicatorPanel(leftOn = true, rightOn = false, highBeamOn = true, isStale = false)
    }
}

@Preview(name = "Indicator panel - right (Day)", showBackground = true)
@Composable
private fun IndicatorPanelDayPreview() {
    DashboardTheme(config = ThemePalettes.of(BuiltInTheme.CYBER_CYAN, ThemeVariant.DAY)) {
        IndicatorPanel(leftOn = false, rightOn = true, highBeamOn = false, isStale = false)
    }
}

@Preview(name = "Indicator panel - stale (all dimmed)", showBackground = true)
@Composable
private fun IndicatorPanelStalePreview() {
    DashboardTheme(config = ThemePalettes.of(BuiltInTheme.STEALTH_AMBER, ThemeVariant.NIGHT)) {
        IndicatorPanel(leftOn = true, rightOn = true, highBeamOn = true, isStale = true)
    }
}
