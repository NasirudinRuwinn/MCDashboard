package com.nsr.evdashboard.ui.layout

import android.content.res.Configuration
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nsr.evdashboard.data.map.MapProvider
import com.nsr.evdashboard.data.map.MiniMapState
import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.domain.model.TelemetryState
import com.nsr.evdashboard.ui.component.ClockWidget
import com.nsr.evdashboard.ui.component.ConnectionStateBadge
import com.nsr.evdashboard.ui.component.DataSourceBadge
import com.nsr.evdashboard.ui.component.EnergyIndicator
import com.nsr.evdashboard.ui.component.IndicatorPanel
import com.nsr.evdashboard.ui.component.LeanAngleWidget
import com.nsr.evdashboard.ui.component.MediaControllerBar
import com.nsr.evdashboard.ui.component.MiniMapPanel
import com.nsr.evdashboard.ui.component.OdometerView
import com.nsr.evdashboard.ui.component.RidingStyleIndicator
import com.nsr.evdashboard.ui.component.RpmBarMeter
import com.nsr.evdashboard.ui.component.RpmGauge
import com.nsr.evdashboard.ui.component.ServiceReminderBadge
import com.nsr.evdashboard.ui.component.SpeedDisplay
import com.nsr.evdashboard.ui.component.StaleDataIndicator
import com.nsr.evdashboard.ui.screen.dashboard.ClockReading
import com.nsr.evdashboard.ui.screen.dashboard.DashboardUiState
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes
import java.time.LocalTime

/** Stable test tags of [DashboardLayout]. */
object DashboardLayoutTags {
    /** Root of the layout in both orientations. */
    const val ROOT = "dashboard_layout"

    /** Container of the landscape arrangement (present only in landscape). */
    const val LANDSCAPE = "dashboard_layout_landscape"

    /** Scrollable container of the portrait arrangement (present only in portrait). */
    const val PORTRAIT = "dashboard_layout_portrait"

    /** Landscape left column (RPM_Gauge and vehicle widgets); scrollable. */
    const val LEFT_COLUMN = "dashboard_layout_left"

    /** Landscape center column (Speed_Display); scrollable. */
    const val CENTER_COLUMN = "dashboard_layout_center"

    /** Landscape right column (lean angle, media, mini map); scrollable. */
    const val RIGHT_COLUMN = "dashboard_layout_right"

    const val TOP_BAR = "dashboard_top_bar"
    const val CLOCK_PLACEHOLDER = "dashboard_clock_placeholder"
    const val MINIMAP_TOGGLE = "dashboard_minimap_toggle"
    const val CONNECT_BUTTON = "dashboard_connect_button"
    const val DISCONNECT_BUTTON = "dashboard_disconnect_button"
    const val SETTINGS_BUTTON = "dashboard_settings_button"

    /** Blinking warning edge; composed only while Shift_Alert is active (Requirement 15.1). */
    const val SHIFT_ALERT_EDGE = "dashboard_shift_alert_edge"
}

/** Texts of the [DashboardLayout] controls. */
object DashboardLayoutTexts {
    const val CONNECT = "Hubungkan"
    const val DISCONNECT = "Putuskan"
    const val SETTINGS = "Pengaturan"
    const val SHOW_MINIMAP = "Tampilkan peta mini"
    const val HIDE_MINIMAP = "Sembunyikan peta mini"
    const val MINIMAP_SHOWN = "tampil"
    const val MINIMAP_HIDDEN = "tersembunyi"
    const val CLOCK_PLACEHOLDER = "--:--"
}

/**
 * User actions of the dashboard. All default to no-ops so UI tests can pass only what they
 * check. [onRequestMediaAccess] `null` hides the media access button.
 *
 * A plain class (identity equality): create it once with `remember` so the layout does not
 * recompose because of a new instance.
 */
@Immutable
class DashboardActions(
    /** "Connect" button (Requirement 23.3). */
    val onConnect: () -> Unit = {},
    /** "Disconnect" button (Requirement 23.3). */
    val onDisconnect: () -> Unit = {},
    /** Mini map toggle button (Requirement 9.2). */
    val onToggleMiniMap: () -> Unit = {},
    /** Gear button: navigate to Settings_Screen. */
    val onOpenSettings: () -> Unit = {},
    /** Mini_Map_Panel "Izinkan Lokasi" button (Requirement 9.4). */
    val onRequestLocationPermission: () -> Unit = {},
    /** Lean_Angle calibration (Requirement 19.3). */
    val onCalibrateLean: () -> Unit = {},
    /** Lean_Angle maximum reset (Requirement 19.5). */
    val onResetLeanMax: () -> Unit = {},
    /** Requirement 18.2. */
    val onPlayPause: () -> Unit = {},
    /** Requirement 18.3. */
    val onNextTrack: () -> Unit = {},
    /** Requirement 18.4. */
    val onPreviousTrack: () -> Unit = {},
    /** Opens the notification-access settings (Requirement 18.5). */
    val onRequestMediaAccess: (() -> Unit)? = null,
)

/**
 * Layout_Manager sizing rules (Requirements 8.1, 8.2, 8.5). Pure functions of the available
 * space so the components shrink on narrow screens instead of being cut off.
 */
object LayoutManager {

    /** Outer horizontal padding of the dashboard. */
    val HorizontalPadding: Dp = 12.dp

    /** Outer vertical padding of the dashboard. */
    val VerticalPadding: Dp = 8.dp

    /** Gap between the three landscape columns. */
    val ColumnSpacing: Dp = 12.dp

    /** Used when the parent gives unbounded constraints (e.g. inside another scroll). */
    val FallbackWidth: Dp = 360.dp
    val FallbackHeight: Dp = 320.dp

    /** Landscape column weights: left (RPM_Gauge), center (Speed_Display), right (widgets). */
    const val LEFT_WEIGHT: Float = 0.95f
    const val CENTER_WEIGHT: Float = 1f
    const val RIGHT_WEIGHT: Float = 1.25f
    private const val TOTAL_WEIGHT: Float = LEFT_WEIGHT + CENTER_WEIGHT + RIGHT_WEIGHT

    /** Width of the three bold speed digits is about 1.7× the font size; this adds margin. */
    private const val SPEED_DIGITS_WIDTH_FACTOR: Float = 1.9f

    /** `true` for [Configuration.ORIENTATION_LANDSCAPE]; anything else uses the portrait layout. */
    fun isLandscape(orientation: Int): Boolean = orientation == Configuration.ORIENTATION_LANDSCAPE

    /** Width of each landscape column for a row of [rowWidth]: `(left, center, right)`. */
    fun landscapeColumnWidths(rowWidth: Dp): Triple<Dp, Dp, Dp> {
        val usable = (rowWidth - ColumnSpacing * 2).coerceAtLeast(0.dp)
        return Triple(
            usable * (LEFT_WEIGHT / TOTAL_WEIGHT),
            usable * (CENTER_WEIGHT / TOTAL_WEIGHT),
            usable * (RIGHT_WEIGHT / TOTAL_WEIGHT),
        )
    }

    /** Square RPM_Gauge side in landscape: fills the left column without exceeding the row. */
    fun landscapeGaugeSide(leftWidth: Dp, rowHeight: Dp): Dp = minOf(leftWidth, rowHeight)

    /** Speed digit size in landscape, limited by the center column width and the row height. */
    fun landscapeSpeedSize(centerWidth: Dp, rowHeight: Dp): Dp =
        minOf(centerWidth / SPEED_DIGITS_WIDTH_FACTOR, rowHeight * 0.36f).coerceIn(40.dp, 150.dp)

    /** Square RPM_Gauge side in portrait; never wider than [contentWidth]. */
    fun portraitGaugeSide(contentWidth: Dp): Dp =
        minOf(contentWidth, (contentWidth * 0.85f).coerceIn(160.dp, 340.dp))

    /** Speed digit size in portrait. */
    fun portraitSpeedSize(contentWidth: Dp): Dp =
        minOf(contentWidth / SPEED_DIGITS_WIDTH_FACTOR, (contentWidth / 2.4f).coerceIn(56.dp, 120.dp))

    /**
     * Indicator icon size so the Indicator_Panel (3 icons, 2 × 16 dp gaps, 24 dp padding) fits
     * in [availableWidth].
     */
    fun indicatorIconSize(availableWidth: Dp): Dp =
        ((availableWidth - 56.dp) / 3f).coerceIn(28.dp, 48.dp)
}

/** Current orientation from [LocalConfiguration] (Requirement 8.3: follows rotation directly). */
@Composable
@ReadOnlyComposable
fun isLandscapeOrientation(): Boolean =
    LayoutManager.isLandscape(LocalConfiguration.current.orientation)

/**
 * Stateless Dashboard_Screen layout (Layout_Manager, Requirement 8).
 *
 * - Landscape (8.1): Speed_Display in the center column; RPM_Gauge with vehicle widgets on the
 *   left; lean angle, media, and mini map on the right.
 * - Portrait (8.2): RPM_Gauge and Speed_Display at the top, the other widgets stacked below in
 *   one `verticalScroll` column.
 * - Every column scrolls vertically and component sizes derive from the available space via
 *   [LayoutManager], so nothing is cut off at 360 dp (8.5).
 * - While Shift_Alert is active, the screen edge blinks in the theme warning color at 4 Hz
 *   (15.1); the RPM_Bar_Meter blinks by itself.
 * - Mini_Map_Panel is composed only while [DashboardUiState.miniMapVisible] (9.1); the top bar
 *   has its toggle (9.2), Connect/Disconnect (23.3), and the Settings button.
 *
 * Orientation follows the configuration; no Activity recreation is needed, so state survives
 * rotation (8.4) and the layout switches on the next frame (8.3).
 *
 * @param isLandscape override for tests; defaults to [isLandscapeOrientation].
 * @param notices optional cards shown under the top bar (Bluetooth off, permission denied).
 */
@Composable
fun DashboardLayout(
    state: DashboardUiState,
    mapProvider: MapProvider,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = isLandscapeOrientation(),
    notices: @Composable ColumnScope.() -> Unit = {},
) {
    val theme = LocalThemeConfig.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(theme.background)
            .testTag(DashboardLayoutTags.ROOT),
    ) {
        val width = if (constraints.hasBoundedWidth) maxWidth else LayoutManager.FallbackWidth
        if (isLandscape) {
            LandscapeDashboard(state, mapProvider, actions, notices)
        } else {
            PortraitDashboard(
                state = state,
                mapProvider = mapProvider,
                actions = actions,
                contentWidth = (width - LayoutManager.HorizontalPadding * 2).coerceAtLeast(0.dp),
                notices = notices,
            )
        }
        if (state.shiftAlert) {
            ShiftAlertEdge(modifier = Modifier.matchParentSize())
        }
    }
}

// -----------------------------------------------------------------------------------------
// Landscape
// -----------------------------------------------------------------------------------------

@Composable
private fun LandscapeDashboard(
    state: DashboardUiState,
    mapProvider: MapProvider,
    actions: DashboardActions,
    notices: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                horizontal = LayoutManager.HorizontalPadding,
                vertical = LayoutManager.VerticalPadding,
            )
            .testTag(DashboardLayoutTags.LANDSCAPE),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(DashboardLayoutTags.TOP_BAR),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusBadges(state)
            Spacer(modifier = Modifier.weight(1f))
            DashboardClock(state.clock)
            DashboardActionButtons(state, actions)
        }

        notices()

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val rowWidth = if (constraints.hasBoundedWidth) maxWidth else LayoutManager.FallbackWidth * 2
            val rowHeight = if (constraints.hasBoundedHeight) maxHeight else LayoutManager.FallbackHeight
            val (leftWidth, centerWidth, rightWidth) = LayoutManager.landscapeColumnWidths(rowWidth)
            val gaugeSide = LayoutManager.landscapeGaugeSide(leftWidth, rowHeight)
            val speedSize = LayoutManager.landscapeSpeedSize(centerWidth, rowHeight)

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(LayoutManager.ColumnSpacing),
            ) {
                ScrollColumn(
                    modifier = Modifier
                        .weight(LayoutManager.LEFT_WEIGHT)
                        .fillMaxHeight()
                        .testTag(DashboardLayoutTags.LEFT_COLUMN),
                    minHeight = rowHeight,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RpmGauge(
                        rpm = state.rpm,
                        rpmMax = state.rpmMax,
                        redlineRpm = state.redlineRpm,
                        vehicleMode = state.vehicleMode,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(gaugeSide),
                    )
                    EnergyIndicator(
                        fuelPercent = state.fuelPercent,
                        vehicleMode = state.vehicleMode,
                        lowEnergyAlert = state.lowEnergyAlert,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    RidingStyleIndicator(style = state.ridingStyle)
                    OdometerView(odometerKm = state.odometerKm)
                    ServiceReminderBadge(
                        status = state.serviceStatus,
                        remainingKm = state.serviceRemainingKm,
                    )
                }

                ScrollColumn(
                    modifier = Modifier
                        .weight(LayoutManager.CENTER_WEIGHT)
                        .fillMaxHeight()
                        .testTag(DashboardLayoutTags.CENTER_COLUMN),
                    minHeight = rowHeight,
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                ) {
                    IndicatorPanel(
                        leftOn = state.leftSignalOn,
                        rightOn = state.rightSignalOn,
                        highBeamOn = state.highBeamOn,
                        isStale = state.isStale,
                        iconSize = LayoutManager.indicatorIconSize(centerWidth),
                    )
                    SpeedDisplay(
                        speedKmh = state.speedKmh,
                        dataSource = state.dataSource,
                        valueFontSize = with(LocalDensity.current) { speedSize.toSp() },
                    )
                    StaleDataIndicator(
                        isStale = state.isStale,
                        connectionState = state.connectionState,
                    )
                    RpmBarMeter(
                        rpm = state.rpm,
                        rpmMax = state.rpmMax,
                        redlineRpm = state.redlineRpm,
                        shiftAlert = state.shiftAlert,
                        modifier = Modifier.fillMaxWidth(),
                        segmentHeight = 20.dp,
                        segmentSpacing = 2.dp,
                    )
                }

                ScrollColumn(
                    modifier = Modifier
                        .weight(LayoutManager.RIGHT_WEIGHT)
                        .fillMaxHeight()
                        .testTag(DashboardLayoutTags.RIGHT_COLUMN),
                    minHeight = rowHeight,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LeanAngleWidget(
                        reading = state.motion,
                        extremes = state.leanExtremes,
                        sensorsAvailable = state.sensorsAvailable,
                        onCalibrate = actions.onCalibrateLean,
                        onResetMax = actions.onResetLeanMax,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    DashboardMediaBar(state, actions)
                    if (state.miniMapVisible) {
                        MiniMapPanel(
                            mapProvider = mapProvider,
                            state = state.miniMap,
                            onRequestPermission = actions.onRequestLocationPermission,
                            modifier = Modifier.fillMaxWidth(),
                            mapHeight = minOf(160.dp, rightWidth * 0.6f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Column that scrolls when its content is taller than the screen. The inner [minHeight] lets
 * [verticalArrangement] center content when it is shorter.
 */
@Composable
private fun ScrollColumn(
    modifier: Modifier,
    minHeight: Dp,
    verticalArrangement: Arrangement.Vertical,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight),
            verticalArrangement = verticalArrangement,
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

// -----------------------------------------------------------------------------------------
// Portrait
// -----------------------------------------------------------------------------------------

@Composable
private fun PortraitDashboard(
    state: DashboardUiState,
    mapProvider: MapProvider,
    actions: DashboardActions,
    contentWidth: Dp,
    notices: @Composable ColumnScope.() -> Unit,
) {
    val speedSize = LayoutManager.portraitSpeedSize(contentWidth)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = LayoutManager.HorizontalPadding,
                vertical = LayoutManager.VerticalPadding,
            )
            .testTag(DashboardLayoutTags.PORTRAIT),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Two rows so badges, clock, and buttons fit a 360 dp wide screen.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(DashboardLayoutTags.TOP_BAR),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StatusBadges(state)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DashboardClock(state.clock)
                Spacer(modifier = Modifier.weight(1f))
                DashboardActionButtons(state, actions)
            }
        }

        notices()

        RpmGauge(
            rpm = state.rpm,
            rpmMax = state.rpmMax,
            redlineRpm = state.redlineRpm,
            vehicleMode = state.vehicleMode,
            modifier = Modifier
                .fillMaxWidth()
                .height(LayoutManager.portraitGaugeSide(contentWidth)),
        )
        SpeedDisplay(
            speedKmh = state.speedKmh,
            dataSource = state.dataSource,
            valueFontSize = with(LocalDensity.current) { speedSize.toSp() },
        )
        StaleDataIndicator(isStale = state.isStale, connectionState = state.connectionState)
        IndicatorPanel(
            leftOn = state.leftSignalOn,
            rightOn = state.rightSignalOn,
            highBeamOn = state.highBeamOn,
            isStale = state.isStale,
            iconSize = LayoutManager.indicatorIconSize(contentWidth),
        )
        RpmBarMeter(
            rpm = state.rpm,
            rpmMax = state.rpmMax,
            redlineRpm = state.redlineRpm,
            shiftAlert = state.shiftAlert,
            modifier = Modifier.fillMaxWidth(),
        )
        EnergyIndicator(
            fuelPercent = state.fuelPercent,
            vehicleMode = state.vehicleMode,
            lowEnergyAlert = state.lowEnergyAlert,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RidingStyleIndicator(style = state.ridingStyle)
            OdometerView(odometerKm = state.odometerKm)
        }
        ServiceReminderBadge(status = state.serviceStatus, remainingKm = state.serviceRemainingKm)
        LeanAngleWidget(
            reading = state.motion,
            extremes = state.leanExtremes,
            sensorsAvailable = state.sensorsAvailable,
            onCalibrate = actions.onCalibrateLean,
            onResetMax = actions.onResetLeanMax,
            modifier = Modifier.fillMaxWidth(),
        )
        DashboardMediaBar(state, actions)
        if (state.miniMapVisible) {
            MiniMapPanel(
                mapProvider = mapProvider,
                state = state.miniMap,
                onRequestPermission = actions.onRequestLocationPermission,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// -----------------------------------------------------------------------------------------
// Shared pieces
// -----------------------------------------------------------------------------------------

/** Data_Source badge (Requirement 21.7) and Connection_State badge (Requirement 22.8). */
@Composable
private fun StatusBadges(state: DashboardUiState) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DataSourceBadge(dataSource = state.dataSource)
        ConnectionStateBadge(connectionState = state.connectionState)
    }
}

/** Clock_Widget, or "--:--" until the first clock tick arrives. */
@Composable
private fun DashboardClock(clock: ClockReading?) {
    if (clock != null) {
        ClockWidget(time = clock.time, is24Hour = clock.is24Hour)
    } else {
        Text(
            text = DashboardLayoutTexts.CLOCK_PLACEHOLDER,
            modifier = Modifier.testTag(DashboardLayoutTags.CLOCK_PLACEHOLDER),
            color = LocalThemeConfig.current.textSecondary,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

/**
 * Mini map toggle (Requirement 9.2), Connect/Disconnect (Requirement 23.3), and Settings.
 * "Putuskan" is offered in every state except DISCONNECTED, so the user can also stop scanning
 * and auto-reconnect.
 */
@Composable
private fun DashboardActionButtons(state: DashboardUiState, actions: DashboardActions) {
    val theme = LocalThemeConfig.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        val mapVisible = state.miniMapVisible
        IconButton(
            onClick = actions.onToggleMiniMap,
            modifier = Modifier
                .testTag(DashboardLayoutTags.MINIMAP_TOGGLE)
                .semantics {
                    stateDescription = if (mapVisible) {
                        DashboardLayoutTexts.MINIMAP_SHOWN
                    } else {
                        DashboardLayoutTexts.MINIMAP_HIDDEN
                    }
                },
        ) {
            Icon(
                imageVector = Icons.Filled.Map,
                contentDescription = if (mapVisible) {
                    DashboardLayoutTexts.HIDE_MINIMAP
                } else {
                    DashboardLayoutTexts.SHOW_MINIMAP
                },
                tint = if (mapVisible) theme.accentPrimary else theme.textSecondary,
            )
        }

        val canDisconnect = state.connectionState != ConnectionState.DISCONNECTED
        TextButton(
            onClick = if (canDisconnect) actions.onDisconnect else actions.onConnect,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(
                    if (canDisconnect) {
                        DashboardLayoutTags.DISCONNECT_BUTTON
                    } else {
                        DashboardLayoutTags.CONNECT_BUTTON
                    },
                ),
            contentPadding = ButtonDefaults.TextButtonWithIconContentPadding,
            colors = ButtonDefaults.textButtonColors(
                contentColor = if (canDisconnect) theme.textPrimary else theme.accentPrimary,
            ),
        ) {
            Icon(
                imageVector = if (canDisconnect) Icons.Filled.BluetoothDisabled else Icons.Filled.Bluetooth,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (canDisconnect) DashboardLayoutTexts.DISCONNECT else DashboardLayoutTexts.CONNECT,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }

        IconButton(
            onClick = actions.onOpenSettings,
            modifier = Modifier.testTag(DashboardLayoutTags.SETTINGS_BUTTON),
        ) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = DashboardLayoutTexts.SETTINGS,
                tint = theme.textPrimary,
            )
        }
    }
}

@Composable
private fun DashboardMediaBar(state: DashboardUiState, actions: DashboardActions) {
    MediaControllerBar(
        nowPlaying = state.nowPlaying,
        onPrevious = actions.onPreviousTrack,
        onPlayPause = actions.onPlayPause,
        onNext = actions.onNextTrack,
        modifier = Modifier.fillMaxWidth(),
        hasAccess = state.hasMediaAccess,
        onRequestAccess = actions.onRequestMediaAccess,
    )
}

/** Shift_Alert edge flash: 4 Hz, 125 ms on / 125 ms off (Requirement 15.1). */
private const val SHIFT_EDGE_BLINK_PERIOD_MILLIS: Int = 250
private val ShiftEdgeWidth: Dp = 8.dp

/**
 * Warning-colored frame around the screen that blinks at 4 Hz. The animation value is read only
 * in the draw phase, so blinking does not recompose the dashboard. Draws on top of the content
 * and does not consume touches.
 */
@Composable
private fun ShiftAlertEdge(modifier: Modifier = Modifier) {
    val color = LocalThemeConfig.current.warning
    val transition = rememberInfiniteTransition(label = "shiftAlertEdge")
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = SHIFT_EDGE_BLINK_PERIOD_MILLIS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shiftAlertEdgePhase",
    )
    Spacer(
        modifier = modifier
            .testTag(DashboardLayoutTags.SHIFT_ALERT_EDGE)
            .drawBehind {
                if (phase.value < 0.5f) {
                    val stroke = ShiftEdgeWidth.toPx()
                    drawRect(
                        color = color,
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(width = stroke),
                    )
                }
            },
    )
}

// -----------------------------------------------------------------------------------------
// Previews
// -----------------------------------------------------------------------------------------

private object PreviewMapProvider : MapProvider {
    @Composable
    override fun MiniMap(modifier: Modifier, state: MiniMapState) {
        Spacer(modifier = modifier.background(LocalThemeConfig.current.surfaceVariant))
    }

    override fun openDirections(destination: String) = Unit
}

private val PreviewState = DashboardUiState(
    telemetry = TelemetryState(frame = TelemetryFrame(spd = 87, rpm = 7400, fuel = 62, left = 1, right = 0, hb = 1)),
    dataSource = DataSource.BLE,
    connectionState = ConnectionState.CONNECTED,
    hasBluetoothPermission = true,
    odometerKm = 12345.6,
    clock = ClockReading(time = LocalTime.of(18, 30), is24Hour = true),
    miniMapVisible = true,
    miniMap = MiniMapState(hasLocationPermission = true),
    settingsLoaded = true,
)

@Composable
private fun DashboardLayoutPreviewContent(config: ThemeConfig, isLandscape: Boolean) {
    DashboardTheme(config = config) {
        DashboardLayout(
            state = PreviewState,
            mapProvider = PreviewMapProvider,
            actions = DashboardActions(),
            isLandscape = isLandscape,
        )
    }
}

@Preview(name = "Dashboard - portrait 360 dp", widthDp = 360, heightDp = 760)
@Composable
private fun DashboardPortraitPreview() {
    DashboardLayoutPreviewContent(ThemePalettes.Default, isLandscape = false)
}

@Preview(name = "Dashboard - landscape 360 dp high", widthDp = 740, heightDp = 360)
@Composable
private fun DashboardLandscapePreview() {
    DashboardLayoutPreviewContent(ThemePalettes.Default, isLandscape = true)
}
