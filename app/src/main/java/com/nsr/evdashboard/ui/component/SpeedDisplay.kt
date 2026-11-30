package com.nsr.evdashboard.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes

/** Test tags of [SpeedDisplay] for Compose UI tests. */
object SpeedDisplayTags {
    const val ROOT = "speed_display"
    const val VALUE = "speed_display_value"
    const val UNIT = "speed_display_unit"
    const val STATUS = "speed_display_status"
}

/** Fixed texts of [SpeedDisplay] (Requirements 1.1, 1.4). */
object SpeedDisplayTexts {
    const val UNIT = "km/h"
    const val NOT_CONNECTED = "TIDAK TERHUBUNG"
}

/**
 * Large speed readout in km/h (Requirement 1.1).
 *
 * The value is shown as-is without animation so a new frame appears on the next composition
 * (Requirement 1.2). While [dataSource] is [DataSource.NONE] the digits show "0" and the status
 * label "TIDAK TERHUBUNG" appears below (Requirement 1.4).
 *
 * The digits use `speedText` of the active theme, which has ≥ 7:1 contrast with the theme
 * `background` (Requirement 1.3), so this component draws no background of its own and must be
 * placed directly on the screen background.
 *
 * @param speedKmh `spd` of the current Telemetry_State; negative values are shown as 0.
 * @param dataSource active Data_Source.
 * @param valueFontSize size of the digits; layouts lower it on narrow screens (Requirement 8.5).
 */
@Composable
fun SpeedDisplay(
    speedKmh: Int,
    dataSource: DataSource,
    modifier: Modifier = Modifier,
    valueFontSize: TextUnit = 120.sp,
) {
    val theme = LocalThemeConfig.current
    val notConnected = dataSource == DataSource.NONE
    val shownSpeed = if (notConnected) 0 else speedKmh.coerceAtLeast(0)
    val unitFontSize = (valueFontSize.value * 0.22f).coerceAtLeast(14f).sp
    val statusFontSize = (valueFontSize.value * 0.14f).coerceAtLeast(12f).sp

    Column(
        modifier = modifier
            .testTag(SpeedDisplayTags.ROOT)
            .semantics {
                contentDescription = if (notConnected) {
                    "Kecepatan 0 ${SpeedDisplayTexts.UNIT}, ${SpeedDisplayTexts.NOT_CONNECTED}"
                } else {
                    "Kecepatan $shownSpeed ${SpeedDisplayTexts.UNIT}"
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = shownSpeed.toString(),
            modifier = Modifier.testTag(SpeedDisplayTags.VALUE),
            color = theme.speedText,
            fontSize = valueFontSize,
            lineHeight = valueFontSize,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = SpeedDisplayTexts.UNIT,
            modifier = Modifier.testTag(SpeedDisplayTags.UNIT),
            color = theme.textSecondary,
            fontSize = unitFontSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        if (notConnected) {
            Text(
                text = SpeedDisplayTexts.NOT_CONNECTED,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag(SpeedDisplayTags.STATUS),
                color = theme.warning,
                fontSize = statusFontSize,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                maxLines = 1,
            )
        }
    }
}

@Preview(name = "SpeedDisplay")
@Composable
private fun SpeedDisplayPreview() {
    DashboardTheme(config = ThemePalettes.Default) {
        Box(modifier = Modifier.background(LocalThemeConfig.current.background).padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                SpeedDisplay(speedKmh = 87, dataSource = DataSource.BLE)
                SpeedDisplay(speedKmh = 42, dataSource = DataSource.NONE)
            }
        }
    }
}
