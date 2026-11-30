// TopAppBar / TimePicker are experimental in Material 3 1.3. consumeWindowInsets was experimental
// in older foundation-layout versions; the opt-in is harmless where it is already stable.
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.nsr.evdashboard.ui.screen.settings

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nsr.evdashboard.domain.logic.SettingsValidator
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.DayNightSource
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.domain.model.VehicleMode
import kotlinx.coroutines.flow.collectLatest
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Test tags of [SettingsScreen] / [SettingsContent]. */
object SettingsScreenTags {
    const val SCREEN = "settings_screen"
    const val LIST = "settings_list"
    const val BACK = "settings_back"
    const val LOADING = "settings_loading"

    fun theme(theme: BuiltInTheme): String = "settings_theme_${theme.name}"
    const val AUTO_DAY_NIGHT = "settings_auto_day_night"
    fun dayNightSource(source: DayNightSource): String = "settings_day_night_source_${source.name}"
    const val LIGHT_SENSOR_UNAVAILABLE = "settings_light_sensor_unavailable"
    const val DAY_START = "settings_day_start"
    const val NIGHT_START = "settings_night_start"
    fun manualVariant(variant: ThemeVariant): String = "settings_manual_variant_${variant.name}"
    const val TIME_PICKER_DIALOG = "settings_time_picker_dialog"
    const val TIME_PICKER_CONFIRM = "settings_time_picker_confirm"
    const val TIME_PICKER_CANCEL = "settings_time_picker_cancel"

    fun vehicleMode(mode: VehicleMode): String = "settings_vehicle_mode_${mode.name}"
    const val RPM_MAX = "settings_rpm_max"
    const val REDLINE_RPM = "settings_redline_rpm"
    const val SHIFT_RPM = "settings_shift_rpm"
    const val RPM_SAVE = "settings_rpm_save"
    const val RPM_ERROR = "settings_rpm_error"

    const val ODOMETER = "settings_odometer"
    const val ODOMETER_SAVE = "settings_odometer_save"
    const val ODOMETER_ERROR = "settings_odometer_error"

    const val LOW_ENERGY_THRESHOLD = "settings_low_energy_threshold"
    const val LOW_ENERGY_THRESHOLD_SAVE = "settings_low_energy_threshold_save"
    const val LOW_ENERGY_THRESHOLD_ERROR = "settings_low_energy_threshold_error"
    const val BEEP_SHIFT = "settings_beep_shift"
    const val BEEP_LOW_ENERGY = "settings_beep_low_energy"

    const val SERVICE_INTERVAL = "settings_service_interval"
    const val SERVICE_INTERVAL_SAVE = "settings_service_interval_save"
    const val SERVICE_INTERVAL_ERROR = "settings_service_interval_error"
    const val LAST_SERVICE = "settings_last_service"
    const val SERVICE_DONE = "settings_service_done"

    const val KEEP_SCREEN_ON = "settings_keep_screen_on"
    const val DEMO_MODE = "settings_demo_mode"
    const val AUTO_SIMULATION_FALLBACK = "settings_auto_simulation_fallback"
    const val MINI_MAP = "settings_mini_map"

    const val LEAN_CALIBRATE = "settings_lean_calibrate"
    const val LEAN_UNAVAILABLE = "settings_lean_unavailable"

    const val CORRUPT_PACKET_COUNT = "settings_corrupt_packet_count"
}

/** Indonesian labels used by the Settings_Screen. */
object SettingsLabels {
    const val TITLE = "Pengaturan"
    const val LIGHT_SENSOR_UNAVAILABLE = "Sensor cahaya tidak tersedia. Memakai jadwal waktu."
    const val SENSOR_UNAVAILABLE = "Sensor tidak tersedia"
    const val SERVICE_DONE = "Servis Selesai"

    fun themeName(theme: BuiltInTheme): String = when (theme) {
        BuiltInTheme.EV_NEON_RGB -> "EV Neon RGB"
        BuiltInTheme.CYBER_CYAN -> "Cyber Cyan"
        BuiltInTheme.STEALTH_AMBER -> "Stealth Amber"
    }

    fun dayNightSourceName(source: DayNightSource): String = when (source) {
        DayNightSource.TIME -> "Jadwal waktu"
        DayNightSource.SYSTEM -> "Mode gelap sistem"
        DayNightSource.LIGHT_SENSOR -> "Sensor cahaya"
    }

    fun variantName(variant: ThemeVariant): String = when (variant) {
        ThemeVariant.DAY -> "Siang (Day)"
        ThemeVariant.NIGHT -> "Malam (Night)"
    }

    fun vehicleModeName(mode: VehicleMode): String = when (mode) {
        VehicleMode.MANUAL_KARBU -> "Manual / Karbu"
        VehicleMode.DIGITAL_EV -> "Digital / EV"
    }
}

private enum class TimeTarget { DAY_START, NIGHT_START }

/**
 * Settings_Screen bound to [viewModel]. Shows [SettingsViewModel.messages] in a snackbar.
 *
 * @param onBack navigates back to the Dashboard_Screen (top bar back button).
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel, snackbarHostState) {
        // A newer message replaces the one on screen.
        viewModel.messages.collectLatest { snackbarHostState.showSnackbar(it) }
    }
    SettingsContent(
        state = state,
        actions = viewModel,
        onBack = onBack,
        modifier = modifier,
        snackbarHostState = snackbarHostState,
    )
}

/** Stateless Settings_Screen content; drive it with any [SettingsActions] in tests. */
@Composable
fun SettingsContent(
    state: SettingsUiState,
    actions: SettingsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        modifier = modifier.testTag(SettingsScreenTags.SCREEN),
        topBar = {
            TopAppBar(
                title = { Text(SettingsLabels.TITLE) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag(SettingsScreenTags.BACK),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        if (state.loaded) {
            SettingsList(state = state, actions = actions, innerPadding = innerPadding)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.testTag(SettingsScreenTags.LOADING))
            }
        }
    }
}

@Composable
private fun SettingsList(
    state: SettingsUiState,
    actions: SettingsActions,
    innerPadding: PaddingValues,
) {
    var editingTime by rememberSaveable { mutableStateOf<TimeTarget?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
            .imePadding()
            .testTag(SettingsScreenTags.LIST),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "theme") {
            ThemeSection(state, actions, onEditTime = { editingTime = it })
        }
        item(key = "vehicle") { VehicleSection(state, actions) }
        item(key = "odometer") { OdometerSection(state, actions) }
        item(key = "alerts") { AlertSection(state, actions) }
        item(key = "service") { ServiceSection(state, actions) }
        item(key = "display") { DisplaySection(state, actions) }
        item(key = "sensor") { SensorSection(state, actions) }
        item(key = "diagnostics") { DiagnosticsSection(state) }
    }

    val target = editingTime
    if (target != null) {
        val dayNight = state.settings.dayNight
        TimePickerDialog(
            title = if (target == TimeTarget.DAY_START) "Jam mulai siang" else "Jam mulai malam",
            initial = if (target == TimeTarget.DAY_START) dayNight.dayStart else dayNight.nightStart,
            onConfirm = { time ->
                if (target == TimeTarget.DAY_START) actions.setDayStart(time) else actions.setNightStart(time)
                editingTime = null
            },
            onDismiss = { editingTime = null },
        )
    }
}

// ---- Sections ---------------------------------------------------------------------------------

/** Requirements 10.5, 10.6, 11.2–11.6. */
@Composable
private fun ThemeSection(
    state: SettingsUiState,
    actions: SettingsActions,
    onEditTime: (TimeTarget) -> Unit,
) {
    val dayNight = state.settings.dayNight
    SettingsSection(title = "Tema") {
        Column(modifier = Modifier.selectableGroup()) {
            BuiltInTheme.entries.forEach { theme ->
                RadioRow(
                    label = SettingsLabels.themeName(theme),
                    selected = state.settings.themeId == theme,
                    onClick = { actions.selectTheme(theme) },
                    tag = SettingsScreenTags.theme(theme),
                )
            }
        }
        SwitchRow(
            title = "Auto Day/Night",
            subtitle = "Pilih varian siang atau malam secara otomatis",
            checked = dayNight.enabled,
            onCheckedChange = actions::setAutoDayNightEnabled,
            tag = SettingsScreenTags.AUTO_DAY_NIGHT,
        )
        if (dayNight.enabled) {
            SubLabel("Sumber Auto Day/Night")
            Column(modifier = Modifier.selectableGroup()) {
                DayNightSource.entries.forEach { source ->
                    RadioRow(
                        label = SettingsLabels.dayNightSourceName(source),
                        selected = dayNight.source == source,
                        onClick = { actions.selectDayNightSource(source) },
                        tag = SettingsScreenTags.dayNightSource(source),
                    )
                }
            }
            if (state.lightSensorUnavailable) {
                ErrorText(SettingsLabels.LIGHT_SENSOR_UNAVAILABLE, SettingsScreenTags.LIGHT_SENSOR_UNAVAILABLE)
            }
            // TIME uses the schedule; LIGHT_SENSOR falls back to it (Requirement 11.5).
            if (dayNight.source != DayNightSource.SYSTEM) {
                TimeRow(
                    label = "Jam mulai siang",
                    time = dayNight.dayStart,
                    onClick = { onEditTime(TimeTarget.DAY_START) },
                    tag = SettingsScreenTags.DAY_START,
                )
                TimeRow(
                    label = "Jam mulai malam",
                    time = dayNight.nightStart,
                    onClick = { onEditTime(TimeTarget.NIGHT_START) },
                    tag = SettingsScreenTags.NIGHT_START,
                )
            }
        } else {
            SubLabel("Varian tampilan")
            Column(modifier = Modifier.selectableGroup()) {
                ThemeVariant.entries.forEach { variant ->
                    RadioRow(
                        label = SettingsLabels.variantName(variant),
                        selected = dayNight.manualVariant == variant,
                        onClick = { actions.selectManualVariant(variant) },
                        tag = SettingsScreenTags.manualVariant(variant),
                    )
                }
            }
        }
    }
}

/** Requirements 12.1–12.6. */
@Composable
private fun VehicleSection(state: SettingsUiState, actions: SettingsActions) {
    val focusManager = LocalFocusManager.current
    val save = {
        focusManager.clearFocus()
        actions.saveRpmConfig()
    }
    SettingsSection(title = "Mode Kendaraan & RPM") {
        Column(modifier = Modifier.selectableGroup()) {
            VehicleMode.entries.forEach { mode ->
                RadioRow(
                    label = SettingsLabels.vehicleModeName(mode),
                    selected = state.settings.vehicleMode == mode,
                    onClick = { actions.selectVehicleMode(mode) },
                    tag = SettingsScreenTags.vehicleMode(mode),
                )
            }
        }
        HintText(
            if (state.settings.rpmConfigManuallySet) {
                "Nilai RPM diatur manual; mengganti mode tidak mengubahnya."
            } else {
                "Nilai RPM bawaan mode diterapkan saat mode diganti."
            },
        )
        NumberField(
            value = state.rpmMaxText,
            onValueChange = actions::onRpmMaxChange,
            label = "RPM Max (${SettingsValidator.RPM_MAX_MIN}–${SettingsValidator.RPM_MAX_MAX})",
            tag = SettingsScreenTags.RPM_MAX,
            isError = state.rpmError != null,
            imeAction = ImeAction.Next,
        )
        NumberField(
            value = state.redlineRpmText,
            onValueChange = actions::onRedlineRpmChange,
            label = "Redline RPM (≤ RPM Max)",
            tag = SettingsScreenTags.REDLINE_RPM,
            isError = state.rpmError != null,
            imeAction = ImeAction.Next,
        )
        NumberField(
            value = state.shiftRpmText,
            onValueChange = actions::onShiftRpmChange,
            label = "Shift RPM (≤ RPM Max)",
            tag = SettingsScreenTags.SHIFT_RPM,
            isError = state.rpmError != null,
            onDone = save,
        )
        state.rpmError?.let { ErrorText(it, SettingsScreenTags.RPM_ERROR) }
        Button(
            onClick = save,
            modifier = Modifier.testTag(SettingsScreenTags.RPM_SAVE),
        ) { Text("Simpan RPM") }
    }
}

/** Requirements 13.1–13.4. */
@Composable
private fun OdometerSection(state: SettingsUiState, actions: SettingsActions) {
    val focusManager = LocalFocusManager.current
    val save = {
        focusManager.clearFocus()
        actions.saveOdometer()
    }
    SettingsSection(title = "Odometer") {
        NumberField(
            value = state.odometerText,
            onValueChange = actions::onOdometerChange,
            label = "Odometer awal",
            tag = SettingsScreenTags.ODOMETER,
            isError = state.odometerError != null,
            decimal = true,
            suffix = "km",
            onDone = save,
        )
        HintText("Maksimal satu angka desimal, 0,0–999999,9 km.")
        state.odometerError?.let { ErrorText(it, SettingsScreenTags.ODOMETER_ERROR) }
        Button(
            onClick = save,
            modifier = Modifier.testTag(SettingsScreenTags.ODOMETER_SAVE),
        ) { Text("Simpan Odometer") }
    }
}

/** Requirements 15.4, 16.1, 16.4. */
@Composable
private fun AlertSection(state: SettingsUiState, actions: SettingsActions) {
    val focusManager = LocalFocusManager.current
    val save = {
        focusManager.clearFocus()
        actions.saveLowEnergyThreshold()
    }
    val energyName = if (state.settings.vehicleMode == VehicleMode.DIGITAL_EV) "baterai" else "bensin"
    SettingsSection(title = "Peringatan") {
        NumberField(
            value = state.lowEnergyThresholdText,
            onValueChange = actions::onLowEnergyThresholdChange,
            label = "Ambang $energyName rendah " +
                "(${SettingsValidator.LOW_ENERGY_MIN}–${SettingsValidator.LOW_ENERGY_MAX})",
            tag = SettingsScreenTags.LOW_ENERGY_THRESHOLD,
            isError = state.lowEnergyThresholdError != null,
            suffix = "%",
            onDone = save,
        )
        state.lowEnergyThresholdError?.let { ErrorText(it, SettingsScreenTags.LOW_ENERGY_THRESHOLD_ERROR) }
        Button(
            onClick = save,
            modifier = Modifier.testTag(SettingsScreenTags.LOW_ENERGY_THRESHOLD_SAVE),
        ) { Text("Simpan Ambang") }
        SwitchRow(
            title = "Beep Shift Alert",
            subtitle = "Bunyi saat RPM mencapai Shift RPM",
            checked = state.settings.beepShiftAlert,
            onCheckedChange = actions::setBeepShiftAlert,
            tag = SettingsScreenTags.BEEP_SHIFT,
        )
        SwitchRow(
            title = "Beep energi rendah",
            subtitle = "Bunyi 3 kali saat $energyName mencapai ambang",
            checked = state.settings.beepLowEnergy,
            onCheckedChange = actions::setBeepLowEnergy,
            tag = SettingsScreenTags.BEEP_LOW_ENERGY,
        )
    }
}

/** Requirements 17.1, 17.5. */
@Composable
private fun ServiceSection(state: SettingsUiState, actions: SettingsActions) {
    val focusManager = LocalFocusManager.current
    val save = {
        focusManager.clearFocus()
        actions.saveServiceInterval()
    }
    SettingsSection(title = "Servis") {
        NumberField(
            value = state.serviceIntervalText,
            onValueChange = actions::onServiceIntervalChange,
            label = "Interval servis " +
                "(${SettingsValidator.SERVICE_INTERVAL_MIN_KM}–${SettingsValidator.SERVICE_INTERVAL_MAX_KM})",
            tag = SettingsScreenTags.SERVICE_INTERVAL,
            isError = state.serviceIntervalError != null,
            suffix = "km",
            onDone = save,
        )
        state.serviceIntervalError?.let { ErrorText(it, SettingsScreenTags.SERVICE_INTERVAL_ERROR) }
        Button(
            onClick = save,
            modifier = Modifier.testTag(SettingsScreenTags.SERVICE_INTERVAL_SAVE),
        ) { Text("Simpan Interval") }
        Text(
            text = "Servis terakhir pada odometer ${formatOdometerInput(state.settings.lastServiceOdoKm)} km",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(SettingsScreenTags.LAST_SERVICE),
        )
        OutlinedButton(
            onClick = actions::markServiceDone,
            modifier = Modifier.testTag(SettingsScreenTags.SERVICE_DONE),
        ) { Text(SettingsLabels.SERVICE_DONE) }
    }
}

/** Requirements 9.1, 20.1, 21.1, 21.3. */
@Composable
private fun DisplaySection(state: SettingsUiState, actions: SettingsActions) {
    SettingsSection(title = "Layar & Sumber Data") {
        SwitchRow(
            title = "Keep Screen On",
            subtitle = "Layar tetap menyala selama dashboard tampil",
            checked = state.settings.keepScreenOn,
            onCheckedChange = actions::setKeepScreenOn,
            tag = SettingsScreenTags.KEEP_SCREEN_ON,
        )
        SwitchRow(
            title = "Demo Mode",
            subtitle = "Selalu memakai data simulasi",
            checked = state.settings.demoMode,
            onCheckedChange = actions::setDemoMode,
            tag = SettingsScreenTags.DEMO_MODE,
        )
        SwitchRow(
            title = "Auto Simulation Fallback",
            subtitle = "Pakai data simulasi saat ESP32 tidak terhubung",
            checked = state.settings.autoSimulationFallback,
            onCheckedChange = actions::setAutoSimulationFallback,
            tag = SettingsScreenTags.AUTO_SIMULATION_FALLBACK,
        )
        SwitchRow(
            title = "Mini Map",
            subtitle = "Tampilkan peta mini di dashboard",
            checked = state.settings.miniMapEnabled,
            onCheckedChange = actions::setMiniMapEnabled,
            tag = SettingsScreenTags.MINI_MAP,
        )
    }
}

/** Requirement 19.3. */
@Composable
private fun SensorSection(state: SettingsUiState, actions: SettingsActions) {
    SettingsSection(title = "Lean Angle") {
        HintText("Tekan kalibrasi saat motor dalam posisi tegak.")
        Button(
            onClick = actions::calibrateLean,
            enabled = state.leanSensorsAvailable,
            modifier = Modifier.testTag(SettingsScreenTags.LEAN_CALIBRATE),
        ) { Text("Kalibrasi Lean Angle") }
        if (!state.leanSensorsAvailable) {
            ErrorText(SettingsLabels.SENSOR_UNAVAILABLE, SettingsScreenTags.LEAN_UNAVAILABLE)
        }
    }
}

/** Requirement 25.6. */
@Composable
private fun DiagnosticsSection(state: SettingsUiState) {
    SettingsSection(title = "Diagnostik", showDivider = false) {
        Text(
            text = "Paket rusak: ${state.corruptPacketCount}",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.testTag(SettingsScreenTags.CORRUPT_PACKET_COUNT),
        )
    }
}

// ---- Building blocks --------------------------------------------------------------------------

@Composable
private fun SettingsSection(
    title: String,
    showDivider: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        content()
        if (showDivider) HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun SubLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ErrorText(text: String, tag: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.testTag(tag),
    )
}

/** Whole row toggles; the switch itself has no separate click target. */
@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Whole row selects; use inside a `Modifier.selectableGroup()` column. */
@Composable
private fun RadioRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(12.dp))
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
    isError: Boolean,
    decimal: Boolean = false,
    suffix: String? = null,
    imeAction: ImeAction = ImeAction.Done,
    onDone: () -> Unit = {},
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        label = { Text(label) },
        suffix = if (suffix != null) {
            { Text(suffix) }
        } else {
            null
        },
        isError = isError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

@Composable
private fun TimeRow(
    label: String,
    time: LocalTime,
    onClick: () -> Unit,
    tag: String,
) {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.testTag(tag),
        ) { Text(formatTime(time, is24Hour)) }
    }
}

@Composable
private fun TimePickerDialog(
    title: String,
    initial: LocalTime,
    onConfirm: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
) {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val pickerState = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = is24Hour,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(SettingsScreenTags.TIME_PICKER_DIALOG),
        title = { Text(title) },
        text = { TimePicker(state = pickerState) },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(LocalTime.of(pickerState.hour, pickerState.minute)) },
                modifier = Modifier.testTag(SettingsScreenTags.TIME_PICKER_CONFIRM),
            ) { Text("OK") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(SettingsScreenTags.TIME_PICKER_CANCEL),
            ) { Text("Batal") }
        },
    )
}

private fun formatTime(time: LocalTime, is24Hour: Boolean): String {
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    return time.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}
