package com.nsr.evdashboard.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nsr.evdashboard.data.map.GeoPoint
import com.nsr.evdashboard.data.map.MapProvider
import com.nsr.evdashboard.data.map.MiniMapState
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes
import java.util.Locale

/** Stable test tags for [MiniMapPanel]. */
object MiniMapPanelTags {
    const val ROOT = "minimap_panel"
    const val MAP = "minimap_map"
    const val PERMISSION_MESSAGE = "minimap_permission_message"
    const val PERMISSION_BUTTON = "minimap_permission_button"
    const val OFFLINE_STATUS = "minimap_offline_status"
    const val LAST_COORDINATES = "minimap_last_coordinates"
    const val DESTINATION_INPUT = "minimap_destination_input"
    const val NAVIGATE_BUTTON = "minimap_navigate_button"
}

// -----------------------------------------------------------------------------------------
// Texts and pure helpers
// -----------------------------------------------------------------------------------------

/** Explanation shown when the location permission is missing (Requirement 9.4). */
const val MINIMAP_PERMISSION_MESSAGE: String =
    "Izin lokasi diperlukan untuk menampilkan posisi Anda di peta mini."

/** Label of the button that requests the location permission (Requirement 9.4). */
const val MINIMAP_PERMISSION_BUTTON_TEXT: String = "Izinkan Lokasi"

/** Status shown when no internet connection is available (Requirement 9.5). */
const val MINIMAP_OFFLINE_TEXT: String = "Peta offline"

/** Shown instead of coordinates when no location fix is known yet. */
const val MINIMAP_NO_LOCATION_TEXT: String = "Lokasi terakhir belum diketahui"

/** Label of the navigation button (Requirement 9.6). */
const val MINIMAP_NAVIGATE_BUTTON_TEXT: String = "Navigasi"

/**
 * Formats [point] as `"lat, lon"` with five decimals (about 1 m), dot separator independent of
 * the device locale, e.g. `"-6.20000, 106.81667"`.
 */
fun formatCoordinates(point: GeoPoint): String =
    String.format(Locale.ROOT, "%.5f, %.5f", point.latitude, point.longitude)

/** Text of the last known location line shown while offline (Requirement 9.5). */
fun lastLocationText(point: GeoPoint?): String =
    if (point == null) MINIMAP_NO_LOCATION_TEXT else "Lokasi terakhir: ${formatCoordinates(point)}"

// -----------------------------------------------------------------------------------------
// Composable
// -----------------------------------------------------------------------------------------

private val PanelShape = RoundedCornerShape(12.dp)
private val MinTouchTarget = 56.dp

/**
 * Mini_Map_Panel (Requirements 9.3–9.7).
 *
 * - Talks to maps only through [mapProvider] (Requirement 9.7); this file has no map SDK imports.
 * - With location permission, renders [MapProvider.MiniMap] centered on [MiniMapState.location]
 *   (Requirement 9.3). Without it, shows an explanation and a button that calls
 *   [onRequestPermission] (Requirement 9.4).
 * - While [MiniMapState.isOnline] is `false`, shows "Peta offline" and the last known
 *   coordinates (Requirement 9.5).
 * - A destination field and "Navigasi" button (or the IME "Go" action) call
 *   [MapProvider.openDirections] with the trimmed destination (Requirement 9.6). The button is
 *   disabled while the field is blank.
 *
 * Stateless apart from the destination text, which survives configuration changes.
 *
 * @param mapHeight height of the map area. Fixed so the panel also works inside a vertical scroll.
 */
@Composable
fun MiniMapPanel(
    mapProvider: MapProvider,
    state: MiniMapState,
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier,
    mapHeight: Dp = 180.dp,
) {
    val theme = LocalThemeConfig.current
    var destination by rememberSaveable { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val canNavigate = destination.isNotBlank()

    val navigate: () -> Unit = {
        val trimmed = destination.trim()
        if (trimmed.isNotEmpty()) {
            keyboard?.hide()
            focusManager.clearFocus()
            mapProvider.openDirections(trimmed)
        }
    }

    Column(
        modifier = modifier
            .testTag(MiniMapPanelTags.ROOT)
            .clip(PanelShape)
            .background(theme.surface)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(mapHeight)
                .clip(RoundedCornerShape(8.dp))
                .background(theme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (state.hasLocationPermission) {
                mapProvider.MiniMap(
                    modifier = Modifier
                        .matchParentSize()
                        .testTag(MiniMapPanelTags.MAP),
                    state = state,
                )
            } else {
                PermissionPrompt(theme = theme, onRequestPermission = onRequestPermission)
            }
        }

        if (!state.isOnline) {
            OfflineStatus(theme = theme, location = state.location)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = destination,
                onValueChange = { destination = it },
                modifier = Modifier
                    .weight(1f)
                    .testTag(MiniMapPanelTags.DESTINATION_INPUT),
                placeholder = { Text(text = "Tujuan", color = theme.textSecondary) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { navigate() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = theme.textPrimary,
                    unfocusedTextColor = theme.textPrimary,
                    focusedBorderColor = theme.accentPrimary,
                    unfocusedBorderColor = theme.textSecondary,
                    cursorColor = theme.accentPrimary,
                    focusedContainerColor = theme.surface,
                    unfocusedContainerColor = theme.surface,
                ),
            )
            Button(
                onClick = navigate,
                enabled = canNavigate,
                modifier = Modifier
                    .heightIn(min = MinTouchTarget)
                    .testTag(MiniMapPanelTags.NAVIGATE_BUTTON),
                colors = ButtonDefaults.buttonColors(
                    containerColor = theme.accentPrimary,
                    contentColor = theme.background,
                    disabledContainerColor = theme.surfaceVariant,
                    disabledContentColor = theme.textSecondary,
                ),
            ) {
                Icon(
                    imageVector = Icons.Filled.Navigation,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = MINIMAP_NAVIGATE_BUTTON_TEXT, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PermissionPrompt(theme: ThemeConfig, onRequestPermission: () -> Unit) {
    Column(
        modifier = Modifier.padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.LocationOff,
            contentDescription = null,
            tint = theme.textSecondary,
            modifier = Modifier.size(28.dp),
        )
        Text(
            text = MINIMAP_PERMISSION_MESSAGE,
            modifier = Modifier.testTag(MiniMapPanelTags.PERMISSION_MESSAGE),
            color = theme.textPrimary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = onRequestPermission,
            modifier = Modifier
                .heightIn(min = MinTouchTarget)
                .testTag(MiniMapPanelTags.PERMISSION_BUTTON),
            colors = ButtonDefaults.buttonColors(
                containerColor = theme.accentPrimary,
                contentColor = theme.background,
            ),
        ) {
            Text(text = MINIMAP_PERMISSION_BUTTON_TEXT, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun OfflineStatus(theme: ThemeConfig, location: GeoPoint?) {
    val locationText = remember(location) { lastLocationText(location) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.CloudOff,
            contentDescription = null,
            tint = theme.warning,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = MINIMAP_OFFLINE_TEXT,
            modifier = Modifier.testTag(MiniMapPanelTags.OFFLINE_STATUS),
            color = theme.warning,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            text = locationText,
            modifier = Modifier.testTag(MiniMapPanelTags.LAST_COORDINATES),
            color = theme.textPrimary,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 2,
        )
    }
}

// -----------------------------------------------------------------------------------------
// Previews
// -----------------------------------------------------------------------------------------

/** Preview-only provider that draws a placeholder instead of a real map. */
private object PreviewMapProvider : MapProvider {
    @Composable
    override fun MiniMap(modifier: Modifier, state: MiniMapState) {
        val theme = LocalThemeConfig.current
        Box(
            modifier = modifier.background(theme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = state.location?.let(::formatCoordinates) ?: "Peta",
                color = theme.textSecondary,
                fontFamily = FontFamily.Monospace,
            )
        }
    }

    override fun openDirections(destination: String) = Unit
}

private val PreviewLocation = GeoPoint(latitude = -6.2, longitude = 106.816666)

@Composable
private fun MiniMapPreviewContent(config: ThemeConfig, state: MiniMapState) {
    DashboardTheme(config = config) {
        Box(
            modifier = Modifier
                .background(config.background)
                .padding(12.dp)
                .width(360.dp),
        ) {
            MiniMapPanel(
                mapProvider = PreviewMapProvider,
                state = state,
                onRequestPermission = {},
            )
        }
    }
}

@Preview(name = "Mini map - online, EV Neon Night")
@Composable
private fun MiniMapOnlinePreview() {
    MiniMapPreviewContent(
        config = ThemePalettes.of(BuiltInTheme.EV_NEON_RGB, ThemeVariant.NIGHT),
        state = MiniMapState(location = PreviewLocation, hasLocationPermission = true, isOnline = true),
    )
}

@Preview(name = "Mini map - offline, Cyber Cyan Day")
@Composable
private fun MiniMapOfflinePreview() {
    MiniMapPreviewContent(
        config = ThemePalettes.of(BuiltInTheme.CYBER_CYAN, ThemeVariant.DAY),
        state = MiniMapState(location = PreviewLocation, hasLocationPermission = true, isOnline = false),
    )
}

@Preview(name = "Mini map - no permission, Stealth Amber Night")
@Composable
private fun MiniMapNoPermissionPreview() {
    MiniMapPreviewContent(
        config = ThemePalettes.of(BuiltInTheme.STEALTH_AMBER, ThemeVariant.NIGHT),
        state = MiniMapState(hasLocationPermission = false),
    )
}
