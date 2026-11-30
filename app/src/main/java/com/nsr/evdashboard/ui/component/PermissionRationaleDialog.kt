package com.nsr.evdashboard.ui.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.nsr.evdashboard.data.permission.AppPermission

/**
 * Explains why a runtime permission is needed before the system prompt is shown for the first
 * time (Requirement 27.6). [onConfirm] should mark the rationale as shown and launch the request;
 * [onDismiss] should mark it as shown and keep the app running without the feature
 * (Requirement 27.7).
 */
@Composable
fun PermissionRationaleDialog(
    permission: AppPermission,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val content = rationaleContent(permission)
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        icon = { Icon(imageVector = content.icon, contentDescription = null) },
        title = { Text(text = content.title) },
        text = { Text(text = content.message) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(text = "Lanjutkan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "Nanti saja") }
        },
    )
}

private data class RationaleContent(val icon: ImageVector, val title: String, val message: String)

private fun rationaleContent(permission: AppPermission): RationaleContent = when (permission) {
    AppPermission.BLUETOOTH -> RationaleContent(
        icon = Icons.Filled.Bluetooth,
        title = "Izin Bluetooth",
        message = "Aplikasi memerlukan izin Bluetooth untuk mencari dan terhubung ke perangkat " +
            "BeatDigital_ESP32, sehingga kecepatan, RPM, bensin/baterai, dan lampu motor dapat " +
            "tampil di dashboard. Pada Android 11 ke bawah, sistem meminta izin lokasi untuk " +
            "pemindaian Bluetooth. Tanpa izin ini, dashboard tetap berjalan dengan data simulasi " +
            "atau tanpa data.",
    )

    AppPermission.LOCATION -> RationaleContent(
        icon = Icons.Filled.LocationOn,
        title = "Izin Lokasi",
        message = "Aplikasi memerlukan izin lokasi untuk menampilkan posisi Anda di peta mini " +
            "dan membuka petunjuk arah. Lokasi hanya dipakai selama dashboard terbuka.",
    )
}
