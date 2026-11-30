package com.nsr.evdashboard.ui.component

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.domain.model.VehicleMode
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes

/** Test tags and semantic strings of [EnergyIndicator]. */
object EnergyIndicatorTags {
    const val ROOT = "energy_indicator"
    const val LABEL = "energy_label"
    const val ICON = "energy_icon"
    const val PERCENT = "energy_percent"
    const val BAR = "energy_bar"
    const val BAR_FILL = "energy_bar_fill"

    const val LABEL_FUEL = "BENSIN"
    const val LABEL_BATTERY = "BATERAI"

    /** Icon content descriptions, so a test can tell the fuel and battery icons apart. */
    const val ICON_FUEL = "Ikon bahan bakar"
    const val ICON_BATTERY = "Ikon baterai"

    /** `stateDescription` of [ROOT] while Low_Energy_Alert is active. */
    const val STATE_ALERT = "peringatan energi rendah"

    /** `stateDescription` of [ROOT] while Low_Energy_Alert is inactive. */
    const val STATE_NORMAL = "normal"
}

/** Blink period of Low_Energy_Alert: 1 Hz (Requirement 16.2). */
private const val LOW_ENERGY_BLINK_PERIOD_MS = 1000

/** Alpha of the warning content during the "off" half of a blink. */
private const val BLINK_OFF_ALPHA = 0.25f

/**
 * Energy_Indicator: fuel or battery level in percent with a level bar (Requirement 5.1).
 *
 * The label and icon follow [vehicleMode]: "BENSIN" with a fuel pump icon for MANUAL_KARBU
 * (Requirement 5.2), "BATERAI" with a battery icon for DIGITAL_EV (Requirement 5.3).
 *
 * While [lowEnergyAlert] is `true`, the percentage, icon, and bar use the theme `warning` color and
 * blink at 1 Hz (500 ms on, 500 ms dimmed; Requirement 16.2). The infinite transition only exists
 * while the alert is active, so an idle indicator does not animate.
 *
 * @param fuelPercent `fuel` from Telemetry_State; values outside 0..100 are clamped for display.
 * @param vehicleMode active Vehicle_Mode.
 * @param lowEnergyAlert `true` while Low_Energy_Alert is active (state owned by Alert_Manager).
 */
@Composable
fun EnergyIndicator(
    fuelPercent: Int,
    vehicleMode: VehicleMode,
    lowEnergyAlert: Boolean,
    modifier: Modifier = Modifier,
) {
    val theme = LocalThemeConfig.current
    val percent = fuelPercent.coerceIn(TelemetryFrame.FUEL)
    val content = energyContent(vehicleMode)

    val blinkAlpha = if (lowEnergyAlert) lowEnergyBlinkAlpha() else 1f
    val levelColor = if (lowEnergyAlert) theme.warning else theme.accentPrimary
    val valueColor = if (lowEnergyAlert) theme.warning else theme.textPrimary
    val iconColor = if (lowEnergyAlert) theme.warning else theme.textSecondary

    Column(
        modifier = modifier
            .testTag(EnergyIndicatorTags.ROOT)
            .semantics {
                stateDescription = if (lowEnergyAlert) {
                    EnergyIndicatorTags.STATE_ALERT
                } else {
                    EnergyIndicatorTags.STATE_NORMAL
                }
            }
            .background(theme.surface, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = content.icon,
                contentDescription = content.iconDescription,
                tint = iconColor,
                modifier = Modifier
                    .size(24.dp)
                    .alpha(blinkAlpha)
                    .testTag(EnergyIndicatorTags.ICON),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = content.label,
                color = theme.textSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag(EnergyIndicatorTags.LABEL),
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "$percent%",
                color = valueColor,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .alpha(blinkAlpha)
                    .testTag(EnergyIndicatorTags.PERCENT),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .background(theme.surfaceVariant, RoundedCornerShape(5.dp))
                .testTag(EnergyIndicatorTags.BAR),
        ) {
            if (percent > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(percent / 100f)
                        .alpha(blinkAlpha)
                        .background(levelColor, RoundedCornerShape(5.dp))
                        .testTag(EnergyIndicatorTags.BAR_FILL),
                )
            }
        }
    }
}

/** Square-wave alpha: 1.0 for the first half of each 1000 ms period, dimmed for the second. */
@Composable
private fun lowEnergyBlinkAlpha(): Float {
    val transition = rememberInfiniteTransition(label = "lowEnergyBlink")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = BLINK_OFF_ALPHA,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = LOW_ENERGY_BLINK_PERIOD_MS
                // Default keyframe easing is linear; the 1 ms ramp makes it a square wave.
                1f at 0
                1f at LOW_ENERGY_BLINK_PERIOD_MS / 2 - 1
                BLINK_OFF_ALPHA at LOW_ENERGY_BLINK_PERIOD_MS / 2
                BLINK_OFF_ALPHA at LOW_ENERGY_BLINK_PERIOD_MS
            },
            repeatMode = RepeatMode.Restart,
        ),
        label = "lowEnergyBlinkAlpha",
    )
    return alpha
}

private data class EnergyContent(
    val label: String,
    val icon: ImageVector,
    val iconDescription: String,
)

private fun energyContent(mode: VehicleMode): EnergyContent = when (mode) {
    VehicleMode.MANUAL_KARBU -> EnergyContent(
        label = EnergyIndicatorTags.LABEL_FUEL,
        icon = Icons.Filled.LocalGasStation,
        iconDescription = EnergyIndicatorTags.ICON_FUEL,
    )

    VehicleMode.DIGITAL_EV -> EnergyContent(
        label = EnergyIndicatorTags.LABEL_BATTERY,
        icon = Icons.Filled.BatteryFull,
        iconDescription = EnergyIndicatorTags.ICON_BATTERY,
    )
}

@Preview(name = "Energy - fuel 78% (Night)", showBackground = true, widthDp = 220)
@Composable
private fun EnergyIndicatorFuelPreview() {
    DashboardTheme(config = ThemePalettes.of(BuiltInTheme.EV_NEON_RGB, ThemeVariant.NIGHT)) {
        EnergyIndicator(fuelPercent = 78, vehicleMode = VehicleMode.MANUAL_KARBU, lowEnergyAlert = false)
    }
}

@Preview(name = "Energy - battery 12% alert (Day)", showBackground = true, widthDp = 220)
@Composable
private fun EnergyIndicatorBatteryAlertPreview() {
    DashboardTheme(config = ThemePalettes.of(BuiltInTheme.CYBER_CYAN, ThemeVariant.DAY)) {
        EnergyIndicator(fuelPercent = 12, vehicleMode = VehicleMode.DIGITAL_EV, lowEnergyAlert = true)
    }
}
