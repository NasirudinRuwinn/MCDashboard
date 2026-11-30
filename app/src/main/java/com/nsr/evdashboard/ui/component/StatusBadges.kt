package com.nsr.evdashboard.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes

/** Test tags of [DataSourceBadge], [ConnectionStateBadge], and [StaleDataIndicator]. */
object StatusBadgeTags {
    const val DATA_SOURCE = "data_source_badge"
    const val DATA_SOURCE_TEXT = "data_source_badge_text"
    const val CONNECTION_STATE = "connection_state_badge"
    const val CONNECTION_STATE_TEXT = "connection_state_badge_text"
    const val STALE_DATA = "stale_data_indicator"
    const val STALE_DATA_TEXT = "stale_data_indicator_text"
}

/** Texts shown by the status badges (Requirements 21.7, 22.8, 23.4). */
object StatusBadgeTexts {
    const val SOURCE_BLE = "BLE"
    const val SOURCE_SIMULATION = "SIM"
    const val SOURCE_NONE = "OFF"
    const val STALE_DATA = "DATA TERTUNDA"

    /** Badge text of [source]: "BLE", "SIM", or "OFF" (Requirement 21.7). */
    fun dataSource(source: DataSource): String = when (source) {
        DataSource.BLE -> SOURCE_BLE
        DataSource.SIMULATION -> SOURCE_SIMULATION
        DataSource.NONE -> SOURCE_NONE
    }

    /** Indonesian label of [state] (Requirement 22.8). */
    fun connectionState(state: ConnectionState): String = when (state) {
        ConnectionState.DISCONNECTED -> "TERPUTUS"
        ConnectionState.SCANNING -> "MEMINDAI"
        ConnectionState.CONNECTING -> "MENGHUBUNGKAN"
        ConnectionState.CONNECTED -> "TERHUBUNG"
        ConnectionState.RECONNECTING -> "MENGHUBUNGKAN ULANG"
    }
}

/** Badge of the active Data_Source with the text "BLE", "SIM", or "OFF" (Requirement 21.7). */
@Composable
fun DataSourceBadge(
    dataSource: DataSource,
    modifier: Modifier = Modifier,
) {
    val theme = LocalThemeConfig.current
    StatusPill(
        text = StatusBadgeTexts.dataSource(dataSource),
        color = dataSourceColor(theme, dataSource),
        rootTag = StatusBadgeTags.DATA_SOURCE,
        textTag = StatusBadgeTags.DATA_SOURCE_TEXT,
        modifier = modifier,
    )
}

/** Badge of the current Connection_State with a colored status dot (Requirement 22.8). */
@Composable
fun ConnectionStateBadge(
    connectionState: ConnectionState,
    modifier: Modifier = Modifier,
) {
    val theme = LocalThemeConfig.current
    StatusPill(
        text = StatusBadgeTexts.connectionState(connectionState),
        color = connectionStateColor(theme, connectionState),
        rootTag = StatusBadgeTags.CONNECTION_STATE,
        textTag = StatusBadgeTags.CONNECTION_STATE_TEXT,
        modifier = modifier,
        showDot = true,
    )
}

/**
 * "DATA TERTUNDA" indicator (Requirement 23.4). Shown only while [connectionState] is
 * [ConnectionState.CONNECTED] and [isStale] is `true` (no valid Telemetry_Frame for 3 seconds);
 * otherwise nothing is composed.
 *
 * @param isStale `TelemetryState.isStale`.
 */
@Composable
fun StaleDataIndicator(
    isStale: Boolean,
    connectionState: ConnectionState,
    modifier: Modifier = Modifier,
) {
    if (!isStale || connectionState != ConnectionState.CONNECTED) return
    val theme = LocalThemeConfig.current
    Box(
        modifier = modifier
            .testTag(StatusBadgeTags.STALE_DATA)
            .background(theme.warning, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = StatusBadgeTexts.STALE_DATA,
            modifier = Modifier.testTag(StatusBadgeTags.STALE_DATA_TEXT),
            color = theme.background,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            maxLines = 1,
        )
    }
}

private val PillShape = RoundedCornerShape(percent = 50)

@Composable
private fun StatusPill(
    text: String,
    color: Color,
    rootTag: String,
    textTag: String,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
) {
    val theme = LocalThemeConfig.current
    Row(
        modifier = modifier
            .testTag(rootTag)
            .background(theme.surface, PillShape)
            .border(width = 1.dp, color = color, shape = PillShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showDot) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color, CircleShape),
            )
        }
        Text(
            text = text,
            modifier = Modifier.testTag(textTag),
            color = color,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            maxLines = 1,
        )
    }
}

private fun dataSourceColor(theme: ThemeConfig, source: DataSource): Color = when (source) {
    DataSource.BLE -> theme.accentPrimary
    DataSource.SIMULATION -> theme.accentSecondary
    DataSource.NONE -> theme.textSecondary
}

private fun connectionStateColor(theme: ThemeConfig, state: ConnectionState): Color =
    when (state) {
        ConnectionState.CONNECTED -> theme.accentPrimary
        ConnectionState.SCANNING, ConnectionState.CONNECTING -> theme.accentSecondary
        ConnectionState.RECONNECTING -> theme.warning
        ConnectionState.DISCONNECTED -> theme.textSecondary
    }

@Preview(name = "StatusBadges")
@Composable
private fun StatusBadgesPreview() {
    DashboardTheme(config = ThemePalettes.Default) {
        Column(
            modifier = Modifier
                .background(LocalThemeConfig.current.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DataSource.entries.forEach { DataSourceBadge(dataSource = it) }
            }
            ConnectionState.entries.forEach { ConnectionStateBadge(connectionState = it) }
            StaleDataIndicator(isStale = true, connectionState = ConnectionState.CONNECTED)
        }
    }
}
