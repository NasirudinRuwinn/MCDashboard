package com.nsr.evdashboard

import android.content.pm.FeatureInfo
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.ui.component.DataSourceBadge
import com.nsr.evdashboard.ui.component.StatusBadgeTags
import com.nsr.evdashboard.ui.component.StatusBadgeTexts
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.ThemePalettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke tests of the manifest and Demo_Mode badge (task 15.3, Requirements 27.1-27.5, 9.8, 21.7).
 */
@RunWith(AndroidJUnit4::class)
class AppSmokeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun manifestDeclaresRequiredPermissions() {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val declared = info.requestedPermissions?.toSet().orEmpty()
        listOf(
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
        ).forEach { permission ->
            assertTrue("Missing permission $permission", permission in declared)
        }
    }

    @Test
    fun bluetoothLeFeatureIsNotRequired() {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_CONFIGURATIONS,
        )
        val feature = info.reqFeatures?.firstOrNull { it.name == "android.hardware.bluetooth_le" }
        assertNotNull("bluetooth_le uses-feature must be declared", feature)
        assertEquals(0, feature!!.flags and FeatureInfo.FLAG_REQUIRED)
    }

    @Test
    fun mapsApiKeyMetaDataIsPresent() {
        val appInfo = context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.GET_META_DATA,
        )
        val metaData = appInfo.metaData
        assertNotNull(metaData)
        assertTrue(metaData.containsKey("com.google.android.geo.API_KEY"))
    }

    @Test
    fun demoModeShowsSimBadge() {
        composeTestRule.setContent {
            DashboardTheme(config = ThemePalettes.Default) {
                DataSourceBadge(dataSource = DataSource.SIMULATION)
            }
        }
        composeTestRule.onNodeWithTag(StatusBadgeTags.DATA_SOURCE_TEXT)
            .assertTextEquals(StatusBadgeTexts.SOURCE_SIMULATION)
    }
}
