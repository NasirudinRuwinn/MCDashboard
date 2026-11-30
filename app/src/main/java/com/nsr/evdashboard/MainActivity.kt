package com.nsr.evdashboard

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.nsr.evdashboard.data.permission.AppPermission
import com.nsr.evdashboard.data.permission.PermissionManager
import com.nsr.evdashboard.data.permission.PermissionRules
import com.nsr.evdashboard.data.permission.PermissionStatus
import com.nsr.evdashboard.ui.component.PermissionRationaleDialog
import com.nsr.evdashboard.ui.screen.dashboard.DashboardScreen
import com.nsr.evdashboard.ui.screen.dashboard.DashboardViewModel
import com.nsr.evdashboard.ui.screen.settings.SettingsScreen
import com.nsr.evdashboard.ui.screen.settings.SettingsViewModel
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "MainActivity"

/** Navigation routes (string routes work on every navigation-compose 2.x version). */
object AppRoutes {
    const val DASHBOARD = "dashboard"
    const val SETTINGS = "settings"
}

/** Test tags of [MainActivity] content. */
object MainActivityTags {
    const val LOADING = "app_loading"
}

/**
 * Single Activity of the app.
 *
 * - Edge-to-edge window; screens apply insets through their `Scaffold`s.
 * - [DashboardTheme] from `ThemeManager.themeConfig`, so a theme change re-themes every screen
 *   without restarting (Requirement 10.5) and the stored theme is applied on start (10.7).
 * - `NavHost` with Dashboard ↔ Settings. ViewModels are scoped to their back stack entry and
 *   created with `AppContainer.viewModelFactory`. All long-lived state (BLE, telemetry, odometer)
 *   lives in [AppContainer], and the manifest's `configChanges` keeps this Activity across
 *   rotation, so the BLE link survives orientation changes (Requirement 8.4).
 * - Shows a loading screen until the stored settings were read (Requirement 28.2).
 * - Runtime permissions: the explanation dialog is shown before the first system prompt
 *   (Requirement 27.6); denial keeps the dashboard running (27.7); a permanent denial is
 *   reported to Dashboard_Screen so it offers the app settings page instead (27.8). On first
 *   start the Bluetooth permission is requested once so BLE can start (Requirement 22.1).
 */
class MainActivity : ComponentActivity() {

    private val container: AppContainer by lazy { appContainer }
    private val permissionManager: PermissionManager by lazy { container.permissionManager }

    /** `true` once the stored settings were read (and the stored theme resolved). */
    private var settingsReady by mutableStateOf(false)

    /** Permission whose explanation dialog is showing, or `null`. */
    private var pendingRationale by mutableStateOf<AppPermission?>(null)

    /** Bluetooth permission is PERMANENTLY_DENIED; only the app settings page can grant it. */
    private var bluetoothPermanentlyDenied by mutableStateOf(false)

    /**
     * Incremented after every permission result. The dashboard route forwards it to
     * [DashboardViewModel.onPermissionsChanged]; this covers requests not started from a
     * Dashboard_Screen button (the automatic first-start request).
     */
    private var permissionResults by mutableIntStateOf(0)

    // Launchers must be registered before the Activity is STARTED, so they are properties.
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permissionResults++
        refreshBluetoothStatus()
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        // BleManager watches BluetoothAdapter.ACTION_STATE_CHANGED itself; nothing to do here.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        container.updateSystemDarkMode(resources.configuration)

        lifecycleScope.launch { loadSettingsThenAskBluetooth() }

        setContent { AppContent() }
    }

    override fun onResume() {
        super.onResume()
        // The user may have changed permissions in the system settings app.
        refreshBluetoothStatus()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        container.updateSystemDarkMode(newConfig)
    }

    @Composable
    private fun AppContent() {
        val themeConfig by container.themeManager.themeConfig.collectAsStateWithLifecycle()
        DashboardTheme(config = themeConfig) {
            if (!settingsReady) {
                LoadingScreen()
            } else {
                AppNavHost()
            }
            pendingRationale?.let { permission ->
                PermissionRationaleDialog(
                    permission = permission,
                    onConfirm = { onRationaleConfirmed(permission) },
                    onDismiss = { onRationaleDismissed(permission) },
                )
            }
        }
    }

    @Composable
    private fun AppNavHost() {
        val navController = rememberNavController()
        NavHost(navController = navController, startDestination = AppRoutes.DASHBOARD) {
            composable(AppRoutes.DASHBOARD) {
                val viewModel: DashboardViewModel = viewModel(factory = container.viewModelFactory)
                val results = permissionResults
                LaunchedEffect(viewModel, results) {
                    if (results > 0) viewModel.onPermissionsChanged()
                }
                DashboardScreen(
                    viewModel = viewModel,
                    mapProvider = container.mapProvider,
                    onRequestBluetoothPermission = { requestPermission(AppPermission.BLUETOOTH) },
                    onRequestLocationPermission = { requestPermission(AppPermission.LOCATION) },
                    onOpenAppSettings = { permissionManager.openAppSettings() },
                    onOpenSettings = {
                        navController.navigate(AppRoutes.SETTINGS) { launchSingleTop = true }
                    },
                    onEnableBluetooth = ::requestEnableBluetooth,
                    bluetoothPermissionPermanentlyDenied = bluetoothPermanentlyDenied,
                )
            }
            composable(AppRoutes.SETTINGS) {
                val viewModel: SettingsViewModel = viewModel(factory = container.viewModelFactory)
                SettingsScreen(
                    viewModel = viewModel,
                    // Pops back to the dashboard; a no-op if already there (double tap on back).
                    onBack = { navController.popBackStack(AppRoutes.DASHBOARD, inclusive = false) },
                )
            }
        }
    }

    @Composable
    private fun LoadingScreen() {
        val theme = LocalThemeConfig.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.background)
                .testTag(MainActivityTags.LOADING),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = theme.accentPrimary)
        }
    }

    // ---- Startup ------------------------------------------------------------------------------

    /**
     * Reads the stored settings before any screen shows data (Requirement 28.2), waits briefly
     * for Theme_Manager to resolve the stored theme so the first frame uses it (10.7), then asks
     * for the Bluetooth permission once if it was never explained (Requirements 22.1, 27.6).
     */
    private suspend fun loadSettingsThenAskBluetooth() {
        val settings = container.settingsStore.settings.first()
        withTimeoutOrNull(THEME_WAIT_MILLIS) {
            container.themeManager.state.first { it.theme == settings.themeId }
        }
        settingsReady = true
        if (pendingRationale == null && permissionManager.needsRationaleDialog(AppPermission.BLUETOOTH)) {
            pendingRationale = AppPermission.BLUETOOTH
        }
    }

    // ---- Permissions --------------------------------------------------------------------------

    /** Shows the explanation first if it was never shown (Requirement 27.6), else asks the system. */
    private fun requestPermission(permission: AppPermission) {
        lifecycleScope.launch {
            if (permissionManager.needsRationaleDialog(permission)) {
                pendingRationale = permission
            } else {
                launchSystemRequest(permission)
            }
        }
    }

    private fun onRationaleConfirmed(permission: AppPermission) {
        pendingRationale = null
        lifecycleScope.launch {
            permissionManager.markRationaleShown(permission)
            launchSystemRequest(permission)
        }
    }

    /** "Nanti saja": the app keeps running without the feature (Requirement 27.7). */
    private fun onRationaleDismissed(permission: AppPermission) {
        pendingRationale = null
        lifecycleScope.launch {
            permissionManager.markRationaleShown(permission)
            refreshBluetoothStatus()
        }
    }

    /** Runs on the main thread (lifecycleScope), as [PermissionManager.request] requires. */
    private suspend fun launchSystemRequest(permission: AppPermission) {
        if (permissionManager.isGranted(permission)) {
            permissionResults++
            return
        }
        permissionManager.request(permission, permissionLauncher)
    }

    /** Re-evaluates whether the Bluetooth permission is permanently denied (Requirement 27.8). */
    private fun refreshBluetoothStatus() {
        lifecycleScope.launch {
            bluetoothPermanentlyDenied =
                permissionManager.status(AppPermission.BLUETOOTH, this@MainActivity) ==
                PermissionStatus.PERMANENTLY_DENIED
        }
    }

    // ---- Bluetooth ----------------------------------------------------------------------------

    /**
     * Asks the system to turn Bluetooth on (Requirement 22.6). On API 31+ the intent needs
     * BLUETOOTH_CONNECT, so without it the permission is requested instead.
     */
    @SuppressLint("MissingPermission") // BLUETOOTH_CONNECT is checked below on API 31+.
    private fun requestEnableBluetooth() {
        if (Build.VERSION.SDK_INT >= PermissionRules.SDK_S &&
            ContextCompat.checkSelfPermission(this, PermissionRules.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermission(AppPermission.BLUETOOTH)
            return
        }
        try {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } catch (e: SecurityException) {
            Log.w(TAG, "Enabling Bluetooth needs BLUETOOTH_CONNECT", e)
            requestPermission(AppPermission.BLUETOOTH)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No activity handles ACTION_REQUEST_ENABLE; opening Bluetooth settings", e)
            openBluetoothSettings()
        }
    }

    private fun openBluetoothSettings() {
        try {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "Bluetooth settings unavailable", e)
        }
    }

    private companion object {
        /** Upper bound for waiting on the stored theme before the first screen is shown. */
        const val THEME_WAIT_MILLIS = 500L
    }
}
