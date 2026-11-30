package com.nsr.evdashboard.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nsr.evdashboard.data.map.GeoPoint
import com.nsr.evdashboard.data.map.MapProvider
import com.nsr.evdashboard.data.map.MiniMapState
import com.nsr.evdashboard.data.sensor.LeanExtremes
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.domain.model.MotionReading
import com.nsr.evdashboard.domain.model.NowPlaying
import com.nsr.evdashboard.domain.model.ServiceStatus
import com.nsr.evdashboard.domain.model.VehicleMode
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.ThemePalettes
import java.time.LocalTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI tests of the dashboard components (task 13.8).
 *
 * Every test renders one component inside [DashboardTheme] with [ThemePalettes.Default] and checks
 * texts, test tags, and semantics exposed by the component. Color checks capture the node to a
 * bitmap and look for a pixel of the expected theme color.
 */
@RunWith(AndroidJUnit4::class)
class DashboardComponentsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val theme = ThemePalettes.Default

    private fun setThemedContent(content: @Composable () -> Unit) {
        composeTestRule.setContent {
            DashboardTheme(config = theme) {
                Box(modifier = Modifier.background(theme.background)) { content() }
            }
        }
    }

    private fun hasStateDescription(value: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    /** `true` when the captured node contains at least one pixel exactly equal to [color]. */
    private fun nodeContainsColor(tag: String, color: Color): Boolean {
        val pixels = composeTestRule.onNodeWithTag(tag).captureToImage().toPixelMap()
        val target = color.toArgb()
        for (y in 0 until pixels.height) {
            for (x in 0 until pixels.width) {
                if (pixels[x, y].toArgb() == target) return true
            }
        }
        return false
    }

    // ---------------------------------------------------------------------------------------
    // SpeedDisplay (Requirements 1.1, 1.4)
    // ---------------------------------------------------------------------------------------

    @Test
    fun speedDisplay_showsSpeedAndUnit_whenConnected() {
        setThemedContent { SpeedDisplay(speedKmh = 87, dataSource = DataSource.BLE) }

        composeTestRule.onNodeWithTag(SpeedDisplayTags.VALUE).assertTextEquals("87")
        composeTestRule.onNodeWithTag(SpeedDisplayTags.UNIT).assertTextEquals(SpeedDisplayTexts.UNIT)
        composeTestRule.onNodeWithTag(SpeedDisplayTags.STATUS).assertDoesNotExist()
    }

    @Test
    fun speedDisplay_showsZeroAndNotConnected_whenDataSourceNone() {
        setThemedContent { SpeedDisplay(speedKmh = 42, dataSource = DataSource.NONE) }

        composeTestRule.onNodeWithTag(SpeedDisplayTags.VALUE).assertTextEquals("0")
        composeTestRule.onNodeWithTag(SpeedDisplayTags.STATUS)
            .assertIsDisplayed()
            .assertTextEquals(SpeedDisplayTexts.NOT_CONNECTED)
    }

    // ---------------------------------------------------------------------------------------
    // IndicatorPanel (Requirements 4.1–4.4, 23.4)
    // ---------------------------------------------------------------------------------------

    @Test
    fun indicatorPanel_litAndDimmedIconsFollowTelemetry() {
        setThemedContent {
            IndicatorPanel(leftOn = true, rightOn = false, highBeamOn = true, isStale = false)
        }

        composeTestRule.onNodeWithTag(IndicatorPanelTags.LEFT_SIGNAL)
            .assert(hasStateDescription(IndicatorPanelTags.STATE_ON))
        composeTestRule.onNodeWithTag(IndicatorPanelTags.RIGHT_SIGNAL)
            .assert(hasStateDescription(IndicatorPanelTags.STATE_OFF))
        composeTestRule.onNodeWithTag(IndicatorPanelTags.HIGH_BEAM)
            .assert(hasStateDescription(IndicatorPanelTags.STATE_ON))

        assertTrue(
            "Lit high beam must be drawn in the theme's blue highBeam color",
            nodeContainsColor(IndicatorPanelTags.HIGH_BEAM, theme.highBeam),
        )
    }

    @Test
    fun indicatorPanel_rightOnlyAndAllOff() {
        var right by mutableStateOf(true)
        setThemedContent {
            IndicatorPanel(leftOn = false, rightOn = right, highBeamOn = false, isStale = false)
        }

        composeTestRule.onNodeWithTag(IndicatorPanelTags.LEFT_SIGNAL)
            .assert(hasStateDescription(IndicatorPanelTags.STATE_OFF))
        composeTestRule.onNodeWithTag(IndicatorPanelTags.RIGHT_SIGNAL)
            .assert(hasStateDescription(IndicatorPanelTags.STATE_ON))
        composeTestRule.onNodeWithTag(IndicatorPanelTags.HIGH_BEAM)
            .assert(hasStateDescription(IndicatorPanelTags.STATE_OFF))

        right = false
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(IndicatorPanelTags.RIGHT_SIGNAL)
            .assert(hasStateDescription(IndicatorPanelTags.STATE_OFF))
    }

    @Test
    fun indicatorPanel_dimsEverything_whenStale() {
        setThemedContent {
            IndicatorPanel(leftOn = true, rightOn = true, highBeamOn = true, isStale = true)
        }

        listOf(
            IndicatorPanelTags.LEFT_SIGNAL,
            IndicatorPanelTags.RIGHT_SIGNAL,
            IndicatorPanelTags.HIGH_BEAM,
        ).forEach { tag ->
            composeTestRule.onNodeWithTag(tag)
                .assert(hasStateDescription(IndicatorPanelTags.STATE_OFF))
        }
    }

    // ---------------------------------------------------------------------------------------
    // EnergyIndicator (Requirements 5.2, 5.3)
    // ---------------------------------------------------------------------------------------

    @Test
    fun energyIndicator_labelAndIconFollowVehicleMode() {
        var mode by mutableStateOf(VehicleMode.MANUAL_KARBU)
        setThemedContent {
            EnergyIndicator(fuelPercent = 78, vehicleMode = mode, lowEnergyAlert = false)
        }

        composeTestRule.onNodeWithTag(EnergyIndicatorTags.LABEL)
            .assertTextEquals(EnergyIndicatorTags.LABEL_FUEL)
        composeTestRule.onNodeWithTag(EnergyIndicatorTags.ICON)
            .assertContentDescriptionEquals(EnergyIndicatorTags.ICON_FUEL)
        composeTestRule.onNodeWithTag(EnergyIndicatorTags.PERCENT).assertTextEquals("78%")

        mode = VehicleMode.DIGITAL_EV
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(EnergyIndicatorTags.LABEL)
            .assertTextEquals(EnergyIndicatorTags.LABEL_BATTERY)
        composeTestRule.onNodeWithTag(EnergyIndicatorTags.ICON)
            .assertContentDescriptionEquals(EnergyIndicatorTags.ICON_BATTERY)
    }

    // ---------------------------------------------------------------------------------------
    // DataSourceBadge (Requirement 21.7)
    // ---------------------------------------------------------------------------------------

    @Test
    fun dataSourceBadge_showsBleSimOff() {
        var source by mutableStateOf(DataSource.BLE)
        setThemedContent { DataSourceBadge(dataSource = source) }

        val expected = mapOf(
            DataSource.BLE to "BLE",
            DataSource.SIMULATION to "SIM",
            DataSource.NONE to "OFF",
        )
        expected.forEach { (dataSource, text) ->
            source = dataSource
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(StatusBadgeTags.DATA_SOURCE_TEXT).assertTextEquals(text)
        }
    }

    // ---------------------------------------------------------------------------------------
    // ClockWidget (Requirement 6.3)
    // ---------------------------------------------------------------------------------------

    @Test
    fun clockWidget_followsTwentyFourHourSetting() {
        var is24Hour by mutableStateOf(true)
        val originalLocale = Locale.getDefault()
        // Fixed locale so the AM/PM marker of the 12-hour format is deterministic.
        Locale.setDefault(Locale.US)
        try {
            setThemedContent { ClockWidget(time = LocalTime.of(18, 5), is24Hour = is24Hour) }

            composeTestRule.onNodeWithTag(InfoWidgetTags.CLOCK).assertTextEquals("18:05")

            is24Hour = false
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(InfoWidgetTags.CLOCK).assertTextEquals("6:05 PM")
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun clockWidget_padsHourInTwentyFourHourFormat() {
        setThemedContent { ClockWidget(time = LocalTime.of(7, 5), is24Hour = true) }

        composeTestRule.onNodeWithTag(InfoWidgetTags.CLOCK).assertTextEquals("07:05")
    }

    // ---------------------------------------------------------------------------------------
    // ServiceReminderBadge (Requirements 17.3, 17.4)
    // ---------------------------------------------------------------------------------------

    @Test
    fun serviceReminderBadge_dueSoon_showsRemainingKmInYellow() {
        setThemedContent {
            ServiceReminderBadge(status = ServiceStatus.DUE_SOON, remainingKm = 150.4)
        }

        composeTestRule.onNodeWithTag(InfoWidgetTags.SERVICE_BADGE_TEXT)
            .assertTextEquals("SERVIS 150 km lagi")
        assertTrue(
            "DUE_SOON badge must use the yellow serviceDueSoon color",
            nodeContainsColor(InfoWidgetTags.SERVICE_BADGE, theme.serviceDueSoon),
        )
    }

    @Test
    fun serviceReminderBadge_overdue_showsServiceTextInRed() {
        setThemedContent {
            ServiceReminderBadge(status = ServiceStatus.OVERDUE, remainingKm = -12.0)
        }

        composeTestRule.onNodeWithTag(InfoWidgetTags.SERVICE_BADGE_TEXT)
            .assertTextEquals(SERVICE_OVERDUE_TEXT)
        assertEquals("WAKTUNYA SERVIS", SERVICE_OVERDUE_TEXT)
        assertTrue(
            "OVERDUE badge must use the red serviceOverdue color",
            nodeContainsColor(InfoWidgetTags.SERVICE_BADGE, theme.serviceOverdue),
        )
    }

    @Test
    fun serviceReminderBadge_ok_showsNothing() {
        setThemedContent { ServiceReminderBadge(status = ServiceStatus.OK, remainingKm = 1500.0) }

        composeTestRule.onNodeWithTag(InfoWidgetTags.SERVICE_BADGE).assertDoesNotExist()
    }

    // ---------------------------------------------------------------------------------------
    // LeanAngleWidget (Requirement 19.6)
    // ---------------------------------------------------------------------------------------

    @Test
    fun leanAngleWidget_showsUnavailableText_withoutSensors() {
        setThemedContent {
            LeanAngleWidget(
                reading = MotionReading(leanAngleDeg = 0f, gLat = 0f, gLong = 0f),
                extremes = LeanExtremes(),
                sensorsAvailable = false,
                onCalibrate = {},
                onResetMax = {},
            )
        }

        composeTestRule.onNodeWithTag(LeanAngleWidgetTags.UNAVAILABLE)
            .assertIsDisplayed()
            .assertTextEquals("Sensor tidak tersedia")
        composeTestRule.onNodeWithTag(LeanAngleWidgetTags.ANGLE).assertDoesNotExist()
        composeTestRule.onNodeWithTag(LeanAngleWidgetTags.CALIBRATE).assertDoesNotExist()
        composeTestRule.onNodeWithTag(LeanAngleWidgetTags.RESET_MAX).assertDoesNotExist()
    }

    // ---------------------------------------------------------------------------------------
    // MiniMapPanel with a fake MapProvider (Requirements 9.4, 9.5, 9.6)
    // ---------------------------------------------------------------------------------------

    /** Records `openDirections` calls and draws a placeholder instead of a real map. */
    private class FakeMapProvider : MapProvider {
        val directionRequests = mutableListOf<String>()

        @Composable
        override fun MiniMap(modifier: Modifier, state: MiniMapState) {
            Box(modifier = modifier) { Text(text = "fake map") }
        }

        override fun openDirections(destination: String) {
            directionRequests += destination
        }
    }

    @Test
    fun miniMapPanel_withoutPermission_showsExplanationAndRequestButton() {
        val mapProvider = FakeMapProvider()
        var permissionRequests = 0
        setThemedContent {
            MiniMapPanel(
                mapProvider = mapProvider,
                state = MiniMapState(hasLocationPermission = false, isOnline = true),
                onRequestPermission = { permissionRequests++ },
            )
        }

        composeTestRule.onNodeWithTag(MiniMapPanelTags.MAP).assertDoesNotExist()
        composeTestRule.onNodeWithTag(MiniMapPanelTags.PERMISSION_MESSAGE)
            .assertIsDisplayed()
            .assertTextEquals(MINIMAP_PERMISSION_MESSAGE)
        composeTestRule.onNodeWithTag(MiniMapPanelTags.PERMISSION_BUTTON)
            .assertIsDisplayed()
            .performClick()

        composeTestRule.runOnIdle { assertEquals(1, permissionRequests) }
    }

    @Test
    fun miniMapPanel_offline_showsStatusAndLastCoordinates() {
        val mapProvider = FakeMapProvider()
        val lastKnown = GeoPoint(latitude = -6.2, longitude = 106.816666)
        setThemedContent {
            MiniMapPanel(
                mapProvider = mapProvider,
                state = MiniMapState(
                    location = lastKnown,
                    hasLocationPermission = true,
                    isOnline = false,
                ),
                onRequestPermission = {},
            )
        }

        composeTestRule.onNodeWithTag(MiniMapPanelTags.OFFLINE_STATUS)
            .assertIsDisplayed()
            .assertTextEquals("Peta offline")
        composeTestRule.onNodeWithTag(MiniMapPanelTags.LAST_COORDINATES)
            .assertTextEquals("Lokasi terakhir: -6.20000, 106.81667")
        composeTestRule.onNodeWithTag(MiniMapPanelTags.MAP).assertExists()
    }

    @Test
    fun miniMapPanel_navigateButton_callsOpenDirectionsWithTrimmedDestination() {
        val mapProvider = FakeMapProvider()
        setThemedContent {
            MiniMapPanel(
                mapProvider = mapProvider,
                state = MiniMapState(
                    location = GeoPoint(latitude = -6.2, longitude = 106.8),
                    hasLocationPermission = true,
                    isOnline = true,
                ),
                onRequestPermission = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }

        composeTestRule.onNodeWithTag(MiniMapPanelTags.MAP).assertExists()
        composeTestRule.onNodeWithTag(MiniMapPanelTags.OFFLINE_STATUS).assertDoesNotExist()
        composeTestRule.onNodeWithTag(MiniMapPanelTags.NAVIGATE_BUTTON).assertIsNotEnabled()

        composeTestRule.onNodeWithTag(MiniMapPanelTags.DESTINATION_INPUT)
            .performTextInput("  Monas Jakarta  ")
        composeTestRule.onNodeWithTag(MiniMapPanelTags.NAVIGATE_BUTTON)
            .assertIsEnabled()
            .performClick()

        composeTestRule.runOnIdle {
            assertEquals(listOf("Monas Jakarta"), mapProvider.directionRequests)
        }
    }

    // ---------------------------------------------------------------------------------------
    // MediaControllerBar with a fake controller (Requirements 18.1–18.4)
    // ---------------------------------------------------------------------------------------

    @Test
    fun mediaControllerBar_buttonsAreAtLeast56dp() {
        setThemedContent {
            MediaControllerBar(
                nowPlaying = null,
                onPrevious = {},
                onPlayPause = {},
                onNext = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }

        listOf(
            MediaControllerBarTags.PREVIOUS,
            MediaControllerBarTags.PLAY_PAUSE,
            MediaControllerBarTags.NEXT,
        ).forEach { tag ->
            composeTestRule.onNodeWithTag(tag)
                .assertIsDisplayed()
                .assertWidthIsAtLeast(MEDIA_BUTTON_MIN_SIZE)
                .assertHeightIsAtLeast(MEDIA_BUTTON_MIN_SIZE)
        }
        assertTrue(MEDIA_BUTTON_MIN_SIZE >= 56.dp)
    }

    @Test
    fun mediaControllerBar_sendsCommandsAndShowsTrack() {
        // Fake controller: each lambda records the command it would send to the media session.
        val commands = mutableListOf<String>()
        setThemedContent {
            MediaControllerBar(
                nowPlaying = NowPlaying(title = "Sepanjang Jalan Kenangan", artist = "Tetty Kadi"),
                onPrevious = { commands += "previous" },
                onPlayPause = { commands += "playPause" },
                onNext = { commands += "next" },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        composeTestRule.onNodeWithTag(MediaControllerBarTags.TITLE)
            .assertTextEquals("Sepanjang Jalan Kenangan")
        composeTestRule.onNodeWithTag(MediaControllerBarTags.ARTIST).assertTextEquals("Tetty Kadi")

        composeTestRule.onNodeWithTag(MediaControllerBarTags.PLAY_PAUSE).performClick()
        composeTestRule.runOnIdle { assertEquals(listOf("playPause"), commands) }

        composeTestRule.onNodeWithTag(MediaControllerBarTags.NEXT).performClick()
        composeTestRule.runOnIdle { assertEquals(listOf("playPause", "next"), commands) }

        composeTestRule.onNodeWithTag(MediaControllerBarTags.PREVIOUS).performClick()
        composeTestRule.runOnIdle {
            assertEquals(listOf("playPause", "next", "previous"), commands)
        }
    }
}
