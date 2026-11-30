package com.nsr.evdashboard.ui.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nsr.evdashboard.domain.logic.RpmAngleMapper
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.domain.model.VehicleMode
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Stable test tags of [RpmGauge]. */
object RpmGaugeTags {
    /** Whole gauge (dial + center texts). */
    const val GAUGE: String = "rpm_gauge"

    /** Canvas layer with arc, redline zone, scale, and needle. */
    const val DIAL: String = "rpm_gauge_dial"

    /** Numeric RPM value in the center (Requirement 2.6). */
    const val VALUE: String = "rpm_gauge_value"

    /** Vehicle_Mode dependent gauge label (Requirement 12.2). */
    const val LABEL: String = "rpm_gauge_label"
}

/** Public constants and texts of [RpmGauge]. */
object RpmGaugeDefaults {
    /** Needle animation duration; must stay within 100..300 ms (Requirement 2.3). */
    const val NEEDLE_ANIMATION_MILLIS: Int = 200

    /** Unit hint drawn under the scale: scale labels are in thousands of RPM. */
    const val SCALE_UNIT_TEXT: String = "×1000"

    /** Gauge size used when the parent gives no bounded width or height. */
    val FallbackSize: Dp = 240.dp

    /** Gauge label for [vehicleMode] (Requirement 12.2). */
    fun label(vehicleMode: VehicleMode): String = when (vehicleMode) {
        VehicleMode.MANUAL_KARBU -> "RPM MESIN"
        VehicleMode.DIGITAL_EV -> "RPM MOTOR"
    }
}

/**
 * Analog RPM_Gauge (Requirement 2): a 270° arc from 0 to [rpmMax] with scale labels in
 * thousands (2.1), a redline zone from [redlineRpm] to [rpmMax] in the theme's `rpmRedline`
 * color (2.2), a needle animated over [RpmGaugeDefaults.NEEDLE_ANIMATION_MILLIS] ms (2.3) whose
 * angle comes from [RpmAngleMapper] and is therefore clamped at [rpmMax] (2.4), the numeric
 * [rpm] in the center (2.6), and a label that follows [vehicleMode] (12.2).
 *
 * The gauge is square. Its side is the smaller of the available width and height, so it fits
 * a 360 dp wide portrait screen; pass a size or `fillMaxWidth()` through [modifier] to control it.
 * Only the draw phase reruns while the needle animates.
 *
 * @param rpm current `rpm` from Telemetry_State; negative values are shown as 0.
 * @param rpmMax RPM_Max (1000..20000 after validation); values below 1 are treated as 1.
 * @param redlineRpm Redline_RPM; coerced into `0..rpmMax`.
 */
@Composable
fun RpmGauge(
    rpm: Int,
    rpmMax: Int,
    redlineRpm: Int,
    vehicleMode: VehicleMode,
    modifier: Modifier = Modifier,
) {
    val theme = LocalThemeConfig.current
    val safeMax = rpmMax.coerceAtLeast(1)
    val safeRedline = redlineRpm.coerceIn(0, safeMax)
    val displayRpm = rpm.coerceAtLeast(0)
    val inRedline = displayRpm >= safeRedline
    val label = RpmGaugeDefaults.label(vehicleMode)

    val targetAngle = RpmAngleMapper.angleDegrees(rpm, safeMax, ARC_START, ARC_SWEEP)
    val needleAngle by animateFloatAsState(
        targetValue = targetAngle,
        animationSpec = tween(
            durationMillis = RpmGaugeDefaults.NEEDLE_ANIMATION_MILLIS,
            easing = FastOutSlowInEasing,
        ),
        label = "rpmNeedleAngle",
    )
    val textMeasurer = rememberTextMeasurer()

    BoxWithConstraints(
        modifier = modifier.testTag(RpmGaugeTags.GAUGE),
        contentAlignment = Alignment.Center,
    ) {
        val side: Dp = when {
            constraints.hasBoundedWidth && constraints.hasBoundedHeight -> minOf(maxWidth, maxHeight)
            constraints.hasBoundedWidth -> maxWidth
            constraints.hasBoundedHeight -> maxHeight
            else -> RpmGaugeDefaults.FallbackSize
        }
        val density = LocalDensity.current
        val valueFontSize = with(density) { (side * VALUE_TEXT_FRACTION).toSp() }
        val labelFontSize = with(density) { (side * LABEL_TEXT_FRACTION).toSp() }

        Box(modifier = Modifier.size(side), contentAlignment = Alignment.Center) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(RpmGaugeTags.DIAL)
                    .semantics { contentDescription = "$label $displayRpm" }
                    .drawWithCache {
                        val d = size.minDimension
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val stroke = d * ARC_STROKE_FRACTION
                        val radius = d / 2f - stroke / 2f
                        val arcTopLeft = Offset(center.x - radius, center.y - radius)
                        val arcSize = Size(radius * 2f, radius * 2f)

                        val redlineAngle =
                            RpmAngleMapper.angleDegrees(safeRedline, safeMax, ARC_START, ARC_SWEEP)
                        val redlineOffset = redlineAngle - ARC_START
                        val redlineSweep = ARC_START + ARC_SWEEP - redlineAngle

                        // Thin solid strip just inside the arc marks the redline zone even when
                        // the active arc covers it.
                        val stripWidth = d * REDLINE_STRIP_FRACTION
                        val stripRadius = radius - stroke / 2f - d * TICK_GAP_FRACTION / 2f
                        val stripTopLeft = Offset(center.x - stripRadius, center.y - stripRadius)
                        val stripSize = Size(stripRadius * 2f, stripRadius * 2f)

                        val accentColors = theme.accentGradient.ifEmpty { listOf(theme.accentPrimary) }
                        val activeBrush = accentSweepBrush(accentColors, center, redlineOffset)

                        // Scale ticks and labels.
                        val tickOuter = radius - stroke / 2f - d * TICK_GAP_FRACTION
                        val majorLen = d * MAJOR_TICK_FRACTION
                        val minorLen = d * MINOR_TICK_FRACTION
                        val majorWidth = d * MAJOR_TICK_WIDTH_FRACTION
                        val minorWidth = majorWidth / 2f
                        val scaleFontSize = (d * SCALE_TEXT_FRACTION).toSp()
                        val ticks = buildScaleTicks(safeMax)
                        val tickLines = ticks.map { tick ->
                            val angle = RpmAngleMapper.angleDegrees(tick.rpm, safeMax, ARC_START, ARC_SWEEP)
                            val len = if (tick.major) majorLen else minorLen
                            TickLine(
                                start = pointOnCircle(center, tickOuter - len, angle),
                                end = pointOnCircle(center, tickOuter, angle),
                                color = if (tick.rpm >= safeRedline) theme.rpmRedline else theme.textSecondary,
                                width = if (tick.major) majorWidth else minorWidth,
                            )
                        }
                        val scaleLabels = ticks.mapNotNull { tick ->
                            val text = tick.label ?: return@mapNotNull null
                            val angle = RpmAngleMapper.angleDegrees(tick.rpm, safeMax, ARC_START, ARC_SWEEP)
                            val layout = textMeasurer.measure(
                                text = text,
                                style = TextStyle(
                                    color = if (tick.rpm >= safeRedline) theme.rpmRedline else theme.textPrimary,
                                    fontSize = scaleFontSize,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                            val halfExtent = max(layout.size.width, layout.size.height) / 2f
                            val labelRadius = tickOuter - majorLen - d * LABEL_GAP_FRACTION - halfExtent
                            val anchor = pointOnCircle(center, labelRadius, angle)
                            PlacedText(
                                layout = layout,
                                topLeft = Offset(
                                    anchor.x - layout.size.width / 2f,
                                    anchor.y - layout.size.height / 2f,
                                ),
                            )
                        }
                        val unitLayout = textMeasurer.measure(
                            text = RpmGaugeDefaults.SCALE_UNIT_TEXT,
                            style = TextStyle(
                                color = theme.textSecondary,
                                fontSize = scaleFontSize,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                        val unitTopLeft = Offset(
                            center.x - unitLayout.size.width / 2f,
                            center.y + radius * UNIT_RADIUS_FRACTION - unitLayout.size.height / 2f,
                        )

                        val needleWidth = d * NEEDLE_WIDTH_FRACTION
                        val needleInner = radius * NEEDLE_INNER_FRACTION
                        val needleOuter = radius + stroke / 2f
                        val trackStroke = Stroke(width = stroke, cap = StrokeCap.Butt)
                        val glowStroke = Stroke(width = stroke * GLOW_STROKE_FACTOR, cap = StrokeCap.Butt)
                        val stripStroke = Stroke(width = stripWidth, cap = StrokeCap.Butt)

                        onDrawBehind {
                            // 1. Background track over the whole scale.
                            drawArc(
                                color = theme.surfaceVariant,
                                startAngle = ARC_START,
                                sweepAngle = ARC_SWEEP,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = trackStroke,
                            )

                            // 2. Redline zone (Requirement 2.2).
                            if (redlineSweep > 0f) {
                                drawArc(
                                    color = theme.rpmRedline.copy(alpha = REDLINE_ZONE_ALPHA),
                                    startAngle = redlineAngle,
                                    sweepAngle = redlineSweep,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = trackStroke,
                                )
                                drawArc(
                                    color = theme.rpmRedline,
                                    startAngle = redlineAngle,
                                    sweepAngle = redlineSweep,
                                    useCenter = false,
                                    topLeft = stripTopLeft,
                                    size = stripSize,
                                    style = stripStroke,
                                )
                            }

                            // 3. Active arc up to the animated needle: accent gradient below
                            //    Redline_RPM, solid redline color above it, each with a soft glow.
                            val activeSweep = (needleAngle - ARC_START).coerceIn(0f, ARC_SWEEP)
                            val normalSweep = minOf(activeSweep, redlineOffset)
                            if (normalSweep > 0f) {
                                // The sweep gradient starts at 0° (3 o'clock); rotate so it starts
                                // at the arc start and follows the arc.
                                rotate(degrees = ARC_START, pivot = center) {
                                    drawArc(
                                        brush = activeBrush,
                                        startAngle = 0f,
                                        sweepAngle = normalSweep,
                                        useCenter = false,
                                        topLeft = arcTopLeft,
                                        size = arcSize,
                                        alpha = GLOW_ALPHA,
                                        style = glowStroke,
                                    )
                                    drawArc(
                                        brush = activeBrush,
                                        startAngle = 0f,
                                        sweepAngle = normalSweep,
                                        useCenter = false,
                                        topLeft = arcTopLeft,
                                        size = arcSize,
                                        style = trackStroke,
                                    )
                                }
                            }
                            val overSweep = activeSweep - redlineOffset
                            if (overSweep > 0f) {
                                drawArc(
                                    color = theme.rpmRedline,
                                    startAngle = redlineAngle,
                                    sweepAngle = overSweep,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    alpha = GLOW_ALPHA,
                                    style = glowStroke,
                                )
                                drawArc(
                                    color = theme.rpmRedline,
                                    startAngle = redlineAngle,
                                    sweepAngle = overSweep,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = trackStroke,
                                )
                            }

                            // 4. Scale ticks, labels, and unit hint (Requirement 2.1).
                            tickLines.forEach { line ->
                                drawLine(
                                    color = line.color,
                                    start = line.start,
                                    end = line.end,
                                    strokeWidth = line.width,
                                    cap = StrokeCap.Round,
                                )
                            }
                            scaleLabels.forEach { placed -> drawText(placed.layout, topLeft = placed.topLeft) }
                            drawText(unitLayout, topLeft = unitTopLeft)

                            // 5. Needle on the outer ring, leaving the center free for the value.
                            val needleColor =
                                if (redlineSweep > 0f && needleAngle >= redlineAngle) {
                                    theme.rpmRedline
                                } else {
                                    theme.accentPrimary
                                }
                            val needleStart = pointOnCircle(center, needleInner, needleAngle)
                            val needleEnd = pointOnCircle(center, needleOuter, needleAngle)
                            drawLine(
                                color = needleColor,
                                start = needleStart,
                                end = needleEnd,
                                strokeWidth = needleWidth * GLOW_STROKE_FACTOR * 2f,
                                cap = StrokeCap.Round,
                                alpha = GLOW_ALPHA,
                            )
                            drawLine(
                                color = theme.textPrimary,
                                start = needleStart,
                                end = needleEnd,
                                strokeWidth = needleWidth,
                                cap = StrokeCap.Round,
                            )
                        }
                    },
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = displayRpm.toString(),
                    modifier = Modifier.testTag(RpmGaugeTags.VALUE),
                    color = if (inRedline) theme.rpmRedline else theme.textPrimary,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(
                        fontSize = valueFontSize,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                        textAlign = TextAlign.Center,
                    ),
                )
                Text(
                    text = label,
                    modifier = Modifier.testTag(RpmGaugeTags.LABEL),
                    color = theme.textSecondary,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(
                        fontSize = labelFontSize,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    ),
                )
            }
        }
    }
}

// Arc geometry (Compose angles: 0° = 3 o'clock, clockwise). 135° + 270° leaves the bottom open.
private const val ARC_START: Float = RpmAngleMapper.DEFAULT_ARC_START
private const val ARC_SWEEP: Float = RpmAngleMapper.DEFAULT_ARC_SWEEP

// Sizes as fractions of the gauge side, so the gauge scales with the available space.
private const val ARC_STROKE_FRACTION = 0.06f
private const val TICK_GAP_FRACTION = 0.02f
private const val REDLINE_STRIP_FRACTION = 0.008f
private const val MAJOR_TICK_FRACTION = 0.05f
private const val MINOR_TICK_FRACTION = 0.025f
private const val MAJOR_TICK_WIDTH_FRACTION = 0.008f
private const val LABEL_GAP_FRACTION = 0.01f
private const val SCALE_TEXT_FRACTION = 0.055f
private const val VALUE_TEXT_FRACTION = 0.16f
private const val LABEL_TEXT_FRACTION = 0.055f
private const val UNIT_RADIUS_FRACTION = 0.8f
private const val NEEDLE_WIDTH_FRACTION = 0.012f
private const val NEEDLE_INNER_FRACTION = 0.62f
private const val GLOW_STROKE_FACTOR = 1.8f
private const val GLOW_ALPHA = 0.25f
private const val REDLINE_ZONE_ALPHA = 0.35f

/** At most this many labelled intervals on the scale, so labels stay readable at 360 dp. */
private const val MAX_MAJOR_INTERVALS = 12
private const val RPM_PER_LABEL_UNIT = 1000

private data class ScaleTick(val rpm: Int, val major: Boolean, val label: String?)

private data class TickLine(val start: Offset, val end: Offset, val color: Color, val width: Float)

private data class PlacedText(val layout: TextLayoutResult, val topLeft: Offset)

/**
 * Major ticks every multiple of 1000 RPM (labelled in thousands) with at most
 * [MAX_MAJOR_INTERVALS] intervals, a minor tick halfway between majors, and an unlabelled end
 * tick at [rpmMax] when it is not a multiple of the step.
 */
private fun buildScaleTicks(rpmMax: Int): List<ScaleTick> {
    // Smallest multiple of 1000 that keeps the number of intervals <= MAX_MAJOR_INTERVALS.
    val span = MAX_MAJOR_INTERVALS * RPM_PER_LABEL_UNIT
    val step = ((rpmMax + span - 1) / span).coerceAtLeast(1) * RPM_PER_LABEL_UNIT
    val half = step / 2
    val ticks = ArrayList<ScaleTick>()
    var value = 0
    while (value <= rpmMax) {
        ticks += ScaleTick(rpm = value, major = true, label = (value / RPM_PER_LABEL_UNIT).toString())
        val minor = value + half
        if (half > 0 && minor < rpmMax) ticks += ScaleTick(rpm = minor, major = false, label = null)
        value += step
    }
    if (rpmMax % step != 0) ticks += ScaleTick(rpm = rpmMax, major = true, label = null)
    return ticks
}

/** Point at [radius] from [center] in direction [angleDegrees] (Compose angle convention). */
private fun pointOnCircle(center: Offset, radius: Float, angleDegrees: Float): Offset {
    val rad = angleDegrees * (PI.toFloat() / 180f)
    return Offset(center.x + cos(rad) * radius, center.y + sin(rad) * radius)
}

/**
 * Sweep gradient through [colors] spread over the first [spanDegrees] degrees from 0°, holding
 * the last color afterwards. Drawn inside `rotate(ARC_START)` so 0° is the arc start.
 */
private fun accentSweepBrush(colors: List<Color>, center: Offset, spanDegrees: Float): Brush {
    if (colors.size == 1) return SolidColor(colors.first())
    val end = spanDegrees.coerceIn(1f, 360f) / 360f
    val stops = ArrayList<Pair<Float, Color>>(colors.size + 1)
    colors.forEachIndexed { index, color ->
        stops += (end * index / (colors.size - 1)) to color
    }
    if (end < 1f) stops += 1f to colors.last()
    return Brush.sweepGradient(*stops.toTypedArray(), center = center)
}

@Preview(name = "RpmGauge - Manual/Karbu", widthDp = 320, heightDp = 320)
@Composable
private fun RpmGaugeKarbuPreview() {
    DashboardTheme(config = ThemePalettes.Default) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LocalThemeConfig.current.background),
            contentAlignment = Alignment.Center,
        ) {
            RpmGauge(
                rpm = 6200,
                rpmMax = 12000,
                redlineRpm = 9500,
                vehicleMode = VehicleMode.MANUAL_KARBU,
            )
        }
    }
}

@Preview(name = "RpmGauge - Digital/EV redline, Day", widthDp = 360, heightDp = 300)
@Composable
private fun RpmGaugeEvRedlinePreview() {
    DashboardTheme(config = ThemePalettes.of(BuiltInTheme.CYBER_CYAN, ThemeVariant.DAY)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LocalThemeConfig.current.background),
            contentAlignment = Alignment.Center,
        ) {
            RpmGauge(
                rpm = 7400,
                rpmMax = 8000,
                redlineRpm = 7000,
                vehicleMode = VehicleMode.DIGITAL_EV,
            )
        }
    }
}
