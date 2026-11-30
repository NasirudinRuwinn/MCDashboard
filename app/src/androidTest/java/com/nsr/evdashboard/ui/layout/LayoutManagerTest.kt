package com.nsr.evdashboard.ui.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nsr.evdashboard.data.map.GeoPoint
import com.nsr.evdashboard.data.map.MapProvider
import com.nsr.evdashboard.data.map.MiniMapState
import com.nsr.evdashboard.data.sensor.LeanExtremes
import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.domain.model.MotionReading
import com.nsr.evdashboard.domain.model.NowPlaying
import com.nsr.evdashboard.domain.model.RidingStyle
import com.nsr.evdashboard.domain.model.ServiceStatus
import com.nsr.evdashboard.domain.model.TelemetryFrame
import com.nsr.evdashboard.domain.model.TelemetryState
import com.nsr.evdashboard.domain.model.VehicleMode
import com.nsr.evdashboard.ui.component.EnergyIndicatorTags
import com.nsr.evdashboard.ui.component.IndicatorPanelTags
import com.nsr.evdashboard.ui.component.InfoWidgetTags
import com.nsr.evdashboard.ui.component.LeanAngleWidgetTags
import com.nsr.evdashboard.ui.component.MediaControllerBarTags
import com.nsr.evdashboard.ui.component.MiniMapPanelTags
import com.nsr.evdashboard.ui.component.RpmBarMeterTags
import com.nsr.evdashboard.ui.component.RpmGaugeTags
import com.nsr.evdashboard.ui.component.SpeedDisplayTags
import com.nsr.evdashboard.ui.component.StatusBadgeTags
import com.nsr.evdashboard.ui.screen.dashboard.ClockReading
import com.nsr.evdashboard.ui.screen.dashboard.DashboardUiState
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.ThemePalettes
import java.time.LocalTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI tests of the responsive [DashboardLayout] (task 14.5, Requirements 8.1, 8.2, 8.5).
 *
 * The smallest supported phone is 360 dp wide:
 * - Portrait renders the dashboard at 360 × 760 dp (width 360 dp).
 * - Landscape renders it at 760 × 360 dp, i.e. the same phone rotated (height 360 dp).
 *
 * The size is forced with [DeviceConfigurationOverride.Companion.ForcedSize] instead of
 * `Modifier.requiredSize`: ForcedSize lowers the density when the test device is smaller than
 * the requested size, so the whole 760 dp landscape layout stays inside the window and
 * `assertIsDisplayed` is meaningful on any emulator orientation. `requiredSize(760.dp, 360.dp)`
 * would overflow a portrait emulator and push the left and right columns off screen.
 *
 * Every component is scrolled into view (when it sits in a scroll container), must be displayed,
 * must lie horizontally inside the dashboard, must be fully visible vertically in its scroll
 * viewport, and its key texts must not be clipped.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LayoutManagerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /** Draws a placeholder instead of a real map; the layout only talks to [MapProvider]. */
    private class FakeMapProvider : MapProvider {
        @Composable
        override fun MiniMap(modifier: Modifier, state: MiniMapState) {
            Box(modifier = modifier) { Text(text = "fake map") }
        }

        override fun openDirections(destination: String) = Unit
    }

    /**
     * Worst case widths: three-digit speed, six-digit odometer, all signals on, service badge
     * shown (DUE_SOON), lean sensors and media track available, mini map visible and online.
     */
    private val state = DashboardUiState(
        telemetry = TelemetryState(
            frame = TelemetryFrame(spd = 188, rpm = 6200, fuel = 64, left = 1, right = 1, hb = 1),
            lastValidAtMillis = 1_000L,
            isStale = false,
        ),
        dataSource = DataSource.BLE,
        connectionState = ConnectionState.CONNECTED,
        bluetoothEnabled = true,
        hasBluetoothPermission = true,
        vehicleMode = VehicleMode.MANUAL_KARBU,
        rpmMax = 12000,
        redlineRpm = 9500,
        shiftRpm = 9000,
        miniMapVisible = true,
        keepScreenOn = true,
        shiftAlert = false,
        lowEnergyAlert = false,
        ridingStyle = RidingStyle.POWER,
        odometerKm = 123456.7,
        serviceStatus = ServiceStatus.DUE_SOON,
        serviceRemainingKm = 150.0,
        motion = MotionReading(leanAngleDeg = -23f, gLat = 0.42f, gLong = -0.18f),
        leanExtremes = LeanExtremes(maxLeftDeg = 31f, maxRightDeg = 27f),
        sensorsAvailable = true,
        nowPlaying = NowPlaying(title = "Sepanjang Jalan Kenangan", artist = "Tetty Kadi"),
        hasMediaAccess = true,
        clock = ClockReading(time = LocalTime.of(18, 5), is24Hour = true),
        miniMap = MiniMapState(
            location = GeoPoint(latitude = -6.2, longitude = 106.816666),
            hasLocationPermission = true,
            isOnline = true,
        ),
        settingsLoaded = true,
    )

    // ---------------------------------------------------------------------------------------
    // Tags
    // ---------------------------------------------------------------------------------------

    /** Top bar: Data_Source and Connection_State badges, clock, and action buttons. */
    private val topBarTags = listOf(
        StatusBadgeTags.DATA_SOURCE,
        StatusBadgeTags.CONNECTION_STATE,
        InfoWidgetTags.CLOCK,
        DashboardLayoutTags.MINIMAP_TOGGLE,
        DashboardLayoutTags.DISCONNECT_BUTTON,
        DashboardLayoutTags.SETTINGS_BUTTON,
    )

    /** Landscape left column: RPM_Gauge and vehicle widgets. */
    private val leftColumnTags = listOf(
        RpmGaugeTags.GAUGE,
        EnergyIndicatorTags.ROOT,
        InfoWidgetTags.RIDING_STYLE,
        InfoWidgetTags.ODOMETER,
        InfoWidgetTags.SERVICE_BADGE,
    )

    /** Landscape center column: Speed_Display with indicators and RPM bar. */
    private val centerColumnTags = listOf(
        IndicatorPanelTags.PANEL,
        IndicatorPanelTags.LEFT_SIGNAL,
        IndicatorPanelTags.RIGHT_SIGNAL,
        IndicatorPanelTags.HIGH_BEAM,
        SpeedDisplayTags.ROOT,
        RpmBarMeterTags.ROOT,
    )

    /** Landscape right column: lean angle, media, and mini map, including their controls. */
    private val rightColumnTags = listOf(
        LeanAngleWidgetTags.ROOT,
        LeanAngleWidgetTags.CALIBRATE,
        LeanAngleWidgetTags.RESET_MAX,
        MediaControllerBarTags.ROOT,
        MediaControllerBarTags.PREVIOUS,
        MediaControllerBarTags.PLAY_PAUSE,
        MediaControllerBarTags.NEXT,
        MiniMapPanelTags.ROOT,
        MiniMapPanelTags.MAP,
        MiniMapPanelTags.DESTINATION_INPUT,
        MiniMapPanelTags.NAVIGATE_BUTTON,
    )

    private val allComponentTags = topBarTags + leftColumnTags + centerColumnTags + rightColumnTags

    /** Texts that must render on one line without being cut off. */
    private val textTags = listOf(
        SpeedDisplayTags.VALUE,
        SpeedDisplayTags.UNIT,
        RpmGaugeTags.VALUE,
        RpmGaugeTags.LABEL,
        InfoWidgetTags.CLOCK,
        InfoWidgetTags.ODOMETER_VALUE,
        InfoWidgetTags.RIDING_STYLE,
        InfoWidgetTags.SERVICE_BADGE_TEXT,
        EnergyIndicatorTags.LABEL,
        EnergyIndicatorTags.PERCENT,
        StatusBadgeTags.DATA_SOURCE_TEXT,
        StatusBadgeTags.CONNECTION_STATE_TEXT,
        LeanAngleWidgetTags.ANGLE,
    )

    // ---------------------------------------------------------------------------------------
    // Portrait (Requirements 8.2, 8.5)
    // ---------------------------------------------------------------------------------------

    @Test
    fun portrait_360dpWide_gaugeAndSpeedOnTop_widgetsStackedBelow() {
        setDashboard(PortraitSize, isLandscape = false)
        val root = rootBounds(PortraitSize)

        node(DashboardLayoutTags.PORTRAIT).assertExists()
        node(DashboardLayoutTags.LANDSCAPE).assertDoesNotExist()

        // Measured before any scrolling, so all positions share the same scroll offset.
        val topBar = bounds(DashboardLayoutTags.TOP_BAR)
        val gauge = bounds(RpmGaugeTags.GAUGE)
        val speed = bounds(SpeedDisplayTags.ROOT)
        assertAtOrBelow("RPM_Gauge below the top bar", upper = topBar, lower = gauge)
        assertAtOrBelow("Speed_Display below RPM_Gauge", upper = gauge, lower = speed)

        // Widgets stacked vertically below the gauge and speed, in layout order.
        val stack = listOf(
            listOf(SpeedDisplayTags.ROOT),
            listOf(IndicatorPanelTags.PANEL),
            listOf(RpmBarMeterTags.ROOT),
            listOf(EnergyIndicatorTags.ROOT),
            listOf(InfoWidgetTags.RIDING_STYLE, InfoWidgetTags.ODOMETER),
            listOf(InfoWidgetTags.SERVICE_BADGE),
            listOf(LeanAngleWidgetTags.ROOT),
            listOf(MediaControllerBarTags.ROOT),
            listOf(MiniMapPanelTags.ROOT),
        )
        stack.zipWithNext().forEach { (upperGroup, lowerGroup) ->
            upperGroup.forEach { upperTag ->
                lowerGroup.forEach { lowerTag ->
                    assertAtOrBelow("$lowerTag below $upperTag", bounds(upperTag), bounds(lowerTag))
                }
            }
        }

        // Riding style and odometer share one row: side by side, not stacked.
        val riding = bounds(InfoWidgetTags.RIDING_STYLE)
        val odometer = bounds(InfoWidgetTags.ODOMETER)
        assertTrue(
            "Riding style $riding must be left of the odometer $odometer",
            riding.right <= odometer.left + Tolerance,
        )

        // Single column: every component lies inside the 360 dp width.
        allComponentTags.forEach { tag -> assertInsideHorizontally(tag, bounds(tag), root) }
    }

    @Test
    fun portrait_360dpWide_everyComponentDisplayedWithoutClipping() {
        setDashboard(PortraitSize, isLandscape = false)
        val root = rootBounds(PortraitSize)

        // The whole portrait dashboard is one scroll container that fills the root.
        allComponentTags.forEach { tag -> assertNotCutOff(tag, root = root, viewport = root) }
        textTags.forEach { tag -> assertTextNotClipped(tag) }
    }

    // ---------------------------------------------------------------------------------------
    // Landscape (Requirements 8.1, 8.5)
    // ---------------------------------------------------------------------------------------

    @Test
    fun landscape_360dpTall_speedInCenter_gaugeAndWidgetsOnSides() {
        setDashboard(LandscapeSize, isLandscape = true)
        val root = rootBounds(LandscapeSize)

        node(DashboardLayoutTags.LANDSCAPE).assertExists()
        node(DashboardLayoutTags.PORTRAIT).assertDoesNotExist()

        val left = bounds(DashboardLayoutTags.LEFT_COLUMN)
        val center = bounds(DashboardLayoutTags.CENTER_COLUMN)
        val right = bounds(DashboardLayoutTags.RIGHT_COLUMN)
        val topBar = bounds(DashboardLayoutTags.TOP_BAR)

        // Three columns left → center → right, inside the dashboard, below the top bar.
        assertTrue("Left column $left must end before center $center", left.right <= center.left + Tolerance)
        assertTrue("Center column $center must end before right $right", center.right <= right.left + Tolerance)
        listOf(left, center, right).forEach { column ->
            assertInsideHorizontally("column", column, root)
            assertAtOrBelow("column below the top bar", upper = topBar, lower = column)
        }

        // Each component sits in its column (horizontal position does not depend on scrolling).
        leftColumnTags.forEach { assertInsideHorizontally(it, bounds(it), left) }
        centerColumnTags.forEach { assertInsideHorizontally(it, bounds(it), center) }
        rightColumnTags.forEach { assertInsideHorizontally(it, bounds(it), right) }
        topBarTags.forEach { assertInsideHorizontally(it, bounds(it), root) }

        // Speed_Display in the middle, RPM_Gauge on its left, widgets on its right.
        val speed = bounds(SpeedDisplayTags.ROOT)
        val gauge = bounds(RpmGaugeTags.GAUGE)
        val lean = bounds(LeanAngleWidgetTags.ROOT)
        assertTrue("RPM_Gauge $gauge must be left of Speed_Display $speed", gauge.right <= speed.left + Tolerance)
        assertTrue("Lean widget $lean must be right of Speed_Display $speed", speed.right <= lean.left + Tolerance)
    }

    @Test
    fun landscape_360dpTall_everyComponentDisplayedWithoutClipping() {
        setDashboard(LandscapeSize, isLandscape = true)
        val root = rootBounds(LandscapeSize)

        // The top bar does not scroll; each column is its own scroll viewport.
        topBarTags.forEach { tag -> assertNotCutOff(tag, root = root, viewport = root) }
        mapOf(
            DashboardLayoutTags.LEFT_COLUMN to leftColumnTags,
            DashboardLayoutTags.CENTER_COLUMN to centerColumnTags,
            DashboardLayoutTags.RIGHT_COLUMN to rightColumnTags,
        ).forEach { (columnTag, tags) ->
            val viewport = bounds(columnTag)
            tags.forEach { tag -> assertNotCutOff(tag, root = root, viewport = viewport) }
        }
        textTags.forEach { tag -> assertTextNotClipped(tag) }
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private fun setDashboard(size: DpSize, isLandscape: Boolean) {
        val mapProvider = FakeMapProvider()
        composeTestRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
                DashboardTheme(config = ThemePalettes.Default) {
                    val actions = remember { DashboardActions() }
                    DashboardLayout(
                        state = state,
                        mapProvider = mapProvider,
                        actions = actions,
                        isLandscape = isLandscape,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun node(tag: String): SemanticsNodeInteraction =
        composeTestRule.onNodeWithTag(tag, useUnmergedTree = true)

    private fun bounds(tag: String): DpRect = node(tag).getUnclippedBoundsInRoot()

    /** Bounds of the dashboard root; also verifies the forced test size was applied. */
    private fun rootBounds(expected: DpSize): DpRect {
        val root = bounds(DashboardLayoutTags.ROOT)
        root.width().assertIsEqualTo(expected.width, subject = "dashboard width", tolerance = Tolerance)
        root.height().assertIsEqualTo(expected.height, subject = "dashboard height", tolerance = Tolerance)
        return root
    }

    /**
     * Scrolls [tag] into view when it sits in a scroll container, then checks it is displayed,
     * has a non-empty size, lies horizontally inside [root], and is fully visible vertically in
     * its [viewport] (when it is not taller than the viewport).
     */
    private fun assertNotCutOff(tag: String, root: DpRect, viewport: DpRect) {
        val interaction = node(tag)
        interaction.assertExists()
        if (interaction.fetchSemanticsNode().hasScrollableAncestor()) {
            interaction.performScrollTo()
        }
        interaction.assertIsDisplayed()

        val b = interaction.getUnclippedBoundsInRoot()
        assertTrue("$tag has an empty size: $b", b.width() > 0.dp && b.height() > 0.dp)
        assertInsideHorizontally(tag, b, root)
        if (b.height() <= viewport.height()) {
            assertTrue(
                "$tag is cut off vertically after scrolling: $b, viewport $viewport",
                b.top >= viewport.top - Tolerance && b.bottom <= viewport.bottom + Tolerance,
            )
        }
    }

    /** The text of [tag] must fit its layout: no clipped width and no extra lines. */
    private fun assertTextNotClipped(tag: String) {
        val interaction = node(tag)
        if (interaction.fetchSemanticsNode().hasScrollableAncestor()) {
            interaction.performScrollTo()
        }
        val results = mutableListOf<TextLayoutResult>()
        val action = interaction.fetchSemanticsNode().config
            .getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        val hasLayout = action?.invoke(results) ?: false
        assertTrue("$tag exposes no text layout", hasLayout && results.isNotEmpty())
        val layout = results.first()
        assertFalse(
            "Text of $tag is cut off (\"${layout.layoutInput.text}\", " +
                "overflowWidth=${layout.didOverflowWidth}, overflowHeight=${layout.didOverflowHeight})",
            layout.hasVisualOverflow,
        )
    }

    private fun assertInsideHorizontally(name: String, inner: DpRect, outer: DpRect) {
        assertTrue(
            "$name $inner is cut off horizontally; it must lie inside $outer",
            inner.left >= outer.left - Tolerance && inner.right <= outer.right + Tolerance,
        )
    }

    private fun assertAtOrBelow(message: String, upper: DpRect, lower: DpRect) {
        assertTrue("$message (upper $upper, lower $lower)", lower.top >= upper.bottom - Tolerance)
    }

    private fun SemanticsNode.hasScrollableAncestor(): Boolean {
        var current = parent
        while (current != null) {
            if (current.config.getOrNull(SemanticsActions.ScrollBy) != null) return true
            current = current.parent
        }
        return false
    }

    private fun DpRect.width(): Dp = right - left

    private fun DpRect.height(): Dp = bottom - top

    private companion object {
        /** Smallest supported phone (360 dp wide) in portrait. */
        val PortraitSize = DpSize(width = 360.dp, height = 760.dp)

        /** The same phone rotated: 360 dp tall. */
        val LandscapeSize = DpSize(width = 760.dp, height = 360.dp)

        /** Allows rounding to whole pixels, also when ForcedSize lowers the density. */
        val Tolerance: Dp = 1.dp
    }
}
