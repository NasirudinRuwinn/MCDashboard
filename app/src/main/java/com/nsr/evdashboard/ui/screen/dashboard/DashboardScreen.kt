package com.nsr.evdashboard.ui.screen.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.nsr.evdashboard.data.map.MapProvider
import com.nsr.evdashboard.domain.model.DataSource
import com.nsr.evdashboard.ui.layout.DashboardActions
import com.nsr.evdashboard.ui.layout.DashboardLayout
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import kotlinx.coroutines.launch

/** Stable test tags of [DashboardScreen]. */
object DashboardScreenTags {
    const val ROOT = "dashboard_screen"
    const val LOADING = "dashboard_loading"
    const val SNACKBAR_HOST = "dashboard_snackbar_host"
    const val BLUETOOTH_PERMISSION_NOTICE = "dashboard_bt_permission_notice"
    const val REQUEST_PERMISSION_BUTTON = "dashboard_request_bt_permission"
    const val OPEN_APP_SETTINGS_BUTTON = "dashboard_open_app_settings"
    const val BLUETOOTH_OFF_NOTICE = "dashboard_bt_off_notice"
    const val ENABLE_BLUETOOTH_BUTTON = "dashboard_enable_bluetooth"
}

/** Texts of [DashboardScreen] notices and snackbar actions (Requirements 22.6, 27.7, 27.8). */
object DashboardScreenTexts {
    const val PERMISSION_DENIED_SIMULATION =
        "Izin Bluetooth belum diberikan. Dashboard memakai data simulasi."
    const val PERMISSION_DENIED_NO_DATA =
        "Izin Bluetooth belum diberikan. Dashboard berjalan tanpa data motor."
    const val REQUEST_PERMISSION_AGAIN = "Minta izin lagi"
    const val OPEN_APP_SETTINGS = "Buka pengaturan aplikasi"
    const val BLUETOOTH_OFF = "Bluetooth mati. Nyalakan Bluetooth untuk terhubung ke BeatDigital_ESP32."
    const val ENABLE_BLUETOOTH = "Nyalakan Bluetooth"
    const val SNACKBAR_ENABLE = "Nyalakan"
    const val SNACKBAR_ALLOW = "Izinkan"
    const val SNACKBAR_SETTINGS = "Pengaturan"

    /** Permission notice message for the active Data_Source (SIMULATION or NONE, Requirement 27.7). */
    fun permissionDenied(dataSource: DataSource): String =
        if (dataSource == DataSource.SIMULATION) PERMISSION_DENIED_SIMULATION else PERMISSION_DENIED_NO_DATA
}

/**
 * Dashboard_Screen: wires [DashboardViewModel] to the stateless [DashboardLayout].
 *
 * - Collects [DashboardViewModel.uiState] with `collectAsStateWithLifecycle`; shows a loading
 *   indicator until the stored settings were read (Requirement 28.2).
 * - Forwards ON_START / ON_STOP of [LocalLifecycleOwner] to [DashboardViewModel.onStart] /
 *   [DashboardViewModel.onStop] (BLE, sensors, odometer save; Requirements 7.5, 22.1, 22.7).
 *   Inside a `NavHost` the owner is the back stack entry, so leaving the dashboard for Settings
 *   also stops BLE and saves the odometer; returning starts them again.
 * - Keeps the screen on while composed and Keep Screen On is enabled (Requirements 20.2, 20.3).
 * - Shows [DashboardViewModel.events] as snackbars (Requirements 22.4, 22.6).
 * - Shows a "turn Bluetooth on" notice (22.6) and, without the Bluetooth permission, a notice
 *   with "Minta izin lagi" / "Buka pengaturan aplikasi" (27.7, 27.8).
 *
 * Activity-specific work stays with the caller: permission launchers, the rationale dialog,
 * and the `BluetoothAdapter.ACTION_REQUEST_ENABLE` intent. After a permission request button
 * is used, the next ON_RESUME (the system dialog closing) calls
 * [DashboardViewModel.onPermissionsChanged], so the caller does not need to.
 *
 * @param mapProvider used only by the Mini_Map_Panel (Requirement 9.7).
 * @param onRequestBluetoothPermission shows the rationale (first time) and requests the
 *   Bluetooth permission (Requirements 27.6, 27.7).
 * @param onRequestLocationPermission same for the location permission (Requirement 9.4).
 * @param onOpenAppSettings opens the app page in the system settings (Requirement 27.8).
 * @param onOpenSettings navigates to Settings_Screen.
 * @param onEnableBluetooth asks the system to turn Bluetooth on (Requirement 22.6).
 * @param bluetoothPermissionPermanentlyDenied `true` once `PermissionManager.status` reported
 *   PERMANENTLY_DENIED; hides "Minta izin lagi", which would no longer show a system prompt.
 */
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    mapProvider: MapProvider,
    onRequestBluetoothPermission: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
    modifier: Modifier = Modifier,
    bluetoothPermissionPermanentlyDenied: Boolean = false,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val theme = LocalThemeConfig.current
    val snackbarHostState = remember { SnackbarHostState() }

    // Set when a permission request button is used; consumed on the next ON_RESUME, which
    // follows the system permission dialog closing.
    var awaitingPermissionResult by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onStart() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onStop() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (awaitingPermissionResult) {
            awaitingPermissionResult = false
            viewModel.onPermissionsChanged()
        }
    }

    KeepScreenOn(enabled = state.keepScreenOn)

    val currentOnRequestBluetooth by rememberUpdatedState(onRequestBluetoothPermission)
    val currentOnRequestLocation by rememberUpdatedState(onRequestLocationPermission)
    val currentOnOpenAppSettings by rememberUpdatedState(onOpenAppSettings)
    val currentOnOpenSettings by rememberUpdatedState(onOpenSettings)
    val currentOnEnableBluetooth by rememberUpdatedState(onEnableBluetooth)
    val currentPermanentlyDenied by rememberUpdatedState(bluetoothPermissionPermanentlyDenied)

    val requestBluetoothPermission: () -> Unit = remember {
        {
            awaitingPermissionResult = true
            currentOnRequestBluetooth()
        }
    }
    val requestLocationPermission: () -> Unit = remember {
        {
            awaitingPermissionResult = true
            currentOnRequestLocation()
        }
    }

    val actions = remember(viewModel) {
        DashboardActions(
            onConnect = viewModel::connect,
            onDisconnect = viewModel::disconnect,
            onToggleMiniMap = viewModel::toggleMiniMap,
            onOpenSettings = { currentOnOpenSettings() },
            onRequestLocationPermission = requestLocationPermission,
            onCalibrateLean = viewModel::calibrateLean,
            onResetLeanMax = viewModel::resetLeanMax,
            onPlayPause = viewModel::playPause,
            onNextTrack = viewModel::nextTrack,
            onPreviousTrack = viewModel::previousTrack,
            onRequestMediaAccess = viewModel::openMediaAccessSettings,
        )
    }

    // One-shot messages while the screen is at least STARTED. Each event dismisses the current
    // snackbar so the newest message shows without waiting.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.events.collect { event ->
                val (actionLabel, action) = snackbarActionFor(
                    event = event,
                    permanentlyDenied = currentPermanentlyDenied,
                    onEnableBluetooth = { currentOnEnableBluetooth() },
                    onRequestPermission = requestBluetoothPermission,
                    onOpenAppSettings = { currentOnOpenAppSettings() },
                )
                snackbarHostState.currentSnackbarData?.dismiss()
                launch {
                    val result = snackbarHostState.showSnackbar(
                        message = event.message,
                        actionLabel = actionLabel,
                        withDismissAction = actionLabel != null,
                        duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) action?.invoke()
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.testTag(DashboardScreenTags.ROOT),
        containerColor = theme.background,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.testTag(DashboardScreenTags.SNACKBAR_HOST),
            ) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = theme.surface,
                    contentColor = theme.textPrimary,
                    actionColor = theme.accentPrimary,
                    dismissActionContentColor = theme.textSecondary,
                )
            }
        },
    ) { innerPadding ->
        if (!state.settingsLoaded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.testTag(DashboardScreenTags.LOADING),
                    color = theme.accentPrimary,
                )
            }
        } else {
            DashboardLayout(
                state = state,
                mapProvider = mapProvider,
                actions = actions,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                notices = {
                    if (!state.hasBluetoothPermission) {
                        BluetoothPermissionNotice(
                            dataSource = state.dataSource,
                            permanentlyDenied = bluetoothPermissionPermanentlyDenied,
                            onRequestPermission = requestBluetoothPermission,
                            onOpenAppSettings = onOpenAppSettings,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (!state.bluetoothEnabled) {
                        BluetoothOffNotice(
                            onEnableBluetooth = onEnableBluetooth,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
            )
        }
    }
}

/**
 * Keeps the display on while this composable is in the composition and [enabled] is `true`
 * (Requirements 20.2, 20.3).
 *
 * Uses `View.keepScreenOn` on the hosting Compose view: while that view is visible the window
 * manager treats it exactly like `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON`. Compared with
 * adding the window flag it needs no Activity lookup through `ContextWrapper`s, and the flag ends
 * by itself when the view is hidden or detached. On dispose (leaving the dashboard) it is
 * cleared so other screens follow the system screen timeout.
 */
@Composable
private fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

/** Snackbar action label and handler for [event]; `(null, null)` for plain messages. */
private fun snackbarActionFor(
    event: DashboardEvent,
    permanentlyDenied: Boolean,
    onEnableBluetooth: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
): Pair<String?, (() -> Unit)?> = when (event) {
    DashboardEvent.BluetoothDisabled -> DashboardScreenTexts.SNACKBAR_ENABLE to onEnableBluetooth
    DashboardEvent.BluetoothPermissionRequired ->
        if (permanentlyDenied) {
            DashboardScreenTexts.SNACKBAR_SETTINGS to onOpenAppSettings
        } else {
            DashboardScreenTexts.SNACKBAR_ALLOW to onRequestPermission
        }
    DashboardEvent.ServiceNotFound, is DashboardEvent.Message -> null to null
}

// -----------------------------------------------------------------------------------------
// Notices
// -----------------------------------------------------------------------------------------

/**
 * Shown while the Bluetooth permission is missing: the dashboard keeps running on SIMULATION or
 * NONE (Requirement 27.7). Offers "Minta izin lagi" unless the permission is permanently denied,
 * and always "Buka pengaturan aplikasi" (Requirement 27.8).
 */
@Composable
fun BluetoothPermissionNotice(
    dataSource: DataSource,
    permanentlyDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NoticeCard(
        icon = Icons.Filled.Block,
        message = DashboardScreenTexts.permissionDenied(dataSource),
        modifier = modifier.testTag(DashboardScreenTags.BLUETOOTH_PERMISSION_NOTICE),
    ) {
        if (!permanentlyDenied) {
            NoticeButton(
                text = DashboardScreenTexts.REQUEST_PERMISSION_AGAIN,
                tag = DashboardScreenTags.REQUEST_PERMISSION_BUTTON,
                onClick = onRequestPermission,
            )
        }
        NoticeButton(
            text = DashboardScreenTexts.OPEN_APP_SETTINGS,
            tag = DashboardScreenTags.OPEN_APP_SETTINGS_BUTTON,
            onClick = onOpenAppSettings,
        )
    }
}

/** Shown while Bluetooth is off (Requirement 22.6). */
@Composable
fun BluetoothOffNotice(
    onEnableBluetooth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NoticeCard(
        icon = Icons.Filled.BluetoothDisabled,
        message = DashboardScreenTexts.BLUETOOTH_OFF,
        modifier = modifier.testTag(DashboardScreenTags.BLUETOOTH_OFF_NOTICE),
    ) {
        NoticeButton(
            text = DashboardScreenTexts.ENABLE_BLUETOOTH,
            tag = DashboardScreenTags.ENABLE_BLUETOOTH_BUTTON,
            onClick = onEnableBluetooth,
        )
    }
}

private val NoticeShape = RoundedCornerShape(10.dp)

@Composable
private fun NoticeCard(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
    buttons: @Composable RowScope.() -> Unit,
) {
    val theme = LocalThemeConfig.current
    Column(
        modifier = modifier
            .background(theme.surface, NoticeShape)
            .border(width = 1.dp, color = theme.warning, shape = NoticeShape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = theme.warning,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                color = theme.textPrimary,
                fontSize = 14.sp,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
            content = buttons,
        )
    }
}

/** Text button that wraps to two lines instead of overflowing on a 360 dp screen. */
@Composable
private fun RowScope.NoticeButton(text: String, tag: String, onClick: () -> Unit) {
    val theme = LocalThemeConfig.current
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .weight(1f, fill = false)
            .heightIn(min = 48.dp)
            .testTag(tag),
        colors = ButtonDefaults.textButtonColors(contentColor = theme.accentPrimary),
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}
