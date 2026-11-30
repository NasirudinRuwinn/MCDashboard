package com.nsr.evdashboard.ui.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nsr.evdashboard.domain.logic.RpmSegmentMapper
import com.nsr.evdashboard.domain.logic.RpmZone
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes

/** Stable test tags and state descriptions of [RpmBarMeter]. */
object RpmBarMeterTags {
    /** Tag of the whole bar (carries [RpmBarMeterSemantics] properties). */
    const val ROOT: String = "rpm_bar_meter"

    /** `stateDescription` of a lit segment. */
    const val STATE_LIT: String = "lit"

    /** `stateDescription` of an unlit segment. */
    const val STATE_OFF: String = "off"

    /** Tag of segment [index] (0-based, low RPM first): `rpm_segment_<index>`. */
    fun segment(index: Int): String = "rpm_segment_$index"
}

/**
 * Custom semantics exposed on the [RpmBarMeterTags.ROOT] node so UI tests can check the bar
 * without counting pixels, e.g.
 * `onNodeWithTag(RpmBarMeterTags.ROOT).assert(SemanticsMatcher.expectValue(RpmBarMeterSemantics.LitSegmentCount, 7))`.
 */
object RpmBarMeterSemantics {
    /** Number of lit segments, independent of the Shift_Alert blink phase. */
    val LitSegmentCount: SemanticsPropertyKey<Int> = SemanticsPropertyKey("RpmLitSegmentCount")

    /** `true` while the bar is blinking for Shift_Alert. */
    val ShiftAlertActive: SemanticsPropertyKey<Boolean> = SemanticsPropertyKey("RpmShiftAlertActive")
}

/** 4 Hz blink for Shift_Alert (Requirement 15.1): 250 ms period, 125 ms on and 125 ms off. */
private const val SHIFT_BLINK_PERIOD_MILLIS: Int = 250

/** How far a LOW/MID segment blends toward the next zone color across its zone (gradient). */
private const val ZONE_BLEND_FRACTION: Float = 0.4f

/**
 * RPM_Bar_Meter: [RpmSegmentMapper.DEFAULT_SEGMENTS] (20) segments ordered from low to high RPM
 * (Requirement 3.1).
 *
 * - Lights `floor(min(rpm, rpmMax) / rpmMax × 20)` segments via [RpmSegmentMapper.litSegments]
 *   (Requirement 3.2).
 * - Colors each segment by [RpmSegmentMapper.segmentZone]: theme low color, a gradient through
 *   the mid color, and the redline color for segments at or above [redlineRpm]
 *   (Requirement 3.3).
 * - While [shiftAlert] is `true`, lit segments blink at 4 Hz (Requirement 15.1). The infinite
 *   transition only exists while the alert is active.
 *
 * Each segment carries tag [RpmBarMeterTags.segment] and `stateDescription`
 * [RpmBarMeterTags.STATE_LIT] / [RpmBarMeterTags.STATE_OFF]; the root carries
 * [RpmBarMeterSemantics.LitSegmentCount] and [RpmBarMeterSemantics.ShiftAlertActive].
 *
 * @param rpm current RPM from Telemetry_State.
 * @param rpmMax RPM_Max, top of the scale.
 * @param redlineRpm Redline_RPM, start of the redline zone.
 * @param shiftAlert whether Shift_Alert is active.
 * @param segmentHeight height of each segment.
 * @param segmentSpacing horizontal gap between segments.
 */
@Composable
fun RpmBarMeter(
    rpm: Int,
    rpmMax: Int,
    redlineRpm: Int,
    shiftAlert: Boolean,
    modifier: Modifier = Modifier,
    segmentHeight: Dp = 24.dp,
    segmentSpacing: Dp = 3.dp,
) {
    val theme = LocalThemeConfig.current
    val totalSegments = RpmSegmentMapper.DEFAULT_SEGMENTS
    val lit = RpmSegmentMapper.litSegments(rpm, rpmMax, totalSegments)
    val segmentColors = remember(theme, rpmMax, redlineRpm) {
        segmentColors(theme, rpmMax, redlineRpm, totalSegments)
    }
    val blinkOn = if (shiftAlert) rememberShiftBlinkOn().value else true
    val shape = RoundedCornerShape(percent = 20)

    Row(
        modifier = modifier
            .testTag(RpmBarMeterTags.ROOT)
            .semantics {
                this[RpmBarMeterSemantics.LitSegmentCount] = lit
                this[RpmBarMeterSemantics.ShiftAlertActive] = shiftAlert
            },
        horizontalArrangement = Arrangement.spacedBy(segmentSpacing),
    ) {
        for (index in 0 until totalSegments) {
            val isLit = index < lit
            val color = if (isLit && blinkOn) segmentColors[index] else theme.rpmSegmentOff
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(segmentHeight)
                    .background(color = color, shape = shape)
                    .testTag(RpmBarMeterTags.segment(index))
                    .semantics {
                        stateDescription =
                            if (isLit) RpmBarMeterTags.STATE_LIT else RpmBarMeterTags.STATE_OFF
                    },
            )
        }
    }
}

/**
 * `true` during the first half of each [SHIFT_BLINK_PERIOD_MILLIS] cycle. Reading the returned
 * state recomposes only when the phase flips (8 times per second), not on every frame.
 */
@Composable
private fun rememberShiftBlinkOn(): State<Boolean> {
    val transition = rememberInfiniteTransition(label = "shiftAlertBlink")
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = SHIFT_BLINK_PERIOD_MILLIS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shiftAlertBlinkPhase",
    )
    return remember(phase) { derivedStateOf { phase.value < 0.5f } }
}

/**
 * Lit color of every segment. LOW segments blend from `rpmLow` toward `rpmMid`, MID segments
 * blend from `rpmMid` toward `rpmRedline`, and REDLINE segments use `rpmRedline` exactly.
 */
private fun segmentColors(
    theme: ThemeConfig,
    rpmMax: Int,
    redlineRpm: Int,
    totalSegments: Int,
): List<Color> {
    val zones = List(totalSegments) { index ->
        RpmSegmentMapper.segmentZone(index, rpmMax, redlineRpm, totalSegments)
    }
    val lowCount = zones.count { it == RpmZone.LOW }
    val midCount = zones.count { it == RpmZone.MID }
    return zones.mapIndexed { index, zone ->
        when (zone) {
            RpmZone.LOW -> lerp(
                theme.rpmLow,
                theme.rpmMid,
                zoneFraction(position = index, count = lowCount) * ZONE_BLEND_FRACTION,
            )

            RpmZone.MID -> lerp(
                theme.rpmMid,
                theme.rpmRedline,
                zoneFraction(position = index - lowCount, count = midCount) * ZONE_BLEND_FRACTION,
            )

            RpmZone.REDLINE -> theme.rpmRedline
        }
    }
}

/** Position of a segment inside its zone in `0f..1f`; 0f for a single-segment zone. */
private fun zoneFraction(position: Int, count: Int): Float =
    if (count <= 1) 0f else position.coerceIn(0, count - 1).toFloat() / (count - 1).toFloat()

@Preview(name = "RpmBarMeter", widthDp = 360)
@Composable
private fun RpmBarMeterPreview() {
    val theme = ThemePalettes.Default
    DashboardTheme(config = theme) {
        Column(
            modifier = Modifier
                .background(theme.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RpmBarMeter(
                rpm = 4200,
                rpmMax = 12000,
                redlineRpm = 9500,
                shiftAlert = false,
                modifier = Modifier.fillMaxWidth(),
            )
            RpmBarMeter(
                rpm = 10500,
                rpmMax = 12000,
                redlineRpm = 9500,
                shiftAlert = true,
                modifier = Modifier.width(320.dp),
            )
        }
    }
}
