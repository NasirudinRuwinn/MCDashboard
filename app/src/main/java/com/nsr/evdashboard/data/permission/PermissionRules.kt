package com.nsr.evdashboard.data.permission

/** App features that need runtime permissions (Requirement 27). */
enum class AppPermission { BLUETOOTH, LOCATION }

/** Runtime permission state shown to the user (Requirements 27.7, 27.8). */
enum class PermissionStatus {
    GRANTED,

    /** Not granted, but the system will still show the permission prompt. */
    DENIED,

    /** Not granted and the system no longer shows the prompt; only app settings can grant it. */
    PERMANENTLY_DENIED,
}

/**
 * Android-independent permission rules, kept pure so they can be unit-tested on the JVM.
 * Permission names are spelled out as strings so tests don't depend on the Android SDK stubs.
 */
object PermissionRules {

    const val BLUETOOTH_SCAN = "android.permission.BLUETOOTH_SCAN"
    const val BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT"
    const val ACCESS_FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
    const val ACCESS_COARSE_LOCATION = "android.permission.ACCESS_COARSE_LOCATION"

    /** Android 12 (API 31), where BLUETOOTH_SCAN/CONNECT replace location for BLE. */
    const val SDK_S = 31

    /**
     * Runtime permissions to request for [permission] on [sdkInt]:
     * - BLUETOOTH, API ≥ 31: BLUETOOTH_SCAN + BLUETOOTH_CONNECT.
     * - BLUETOOTH, API ≤ 30: ACCESS_FINE_LOCATION (needed for BLE scan results).
     * - LOCATION (mini map): ACCESS_FINE_LOCATION + ACCESS_COARSE_LOCATION. Requesting both lets
     *   the user pick approximate location on API ≥ 31.
     */
    fun manifestPermissions(permission: AppPermission, sdkInt: Int): List<String> = when (permission) {
        AppPermission.BLUETOOTH ->
            if (sdkInt >= SDK_S) listOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT) else listOf(ACCESS_FINE_LOCATION)

        AppPermission.LOCATION -> listOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
    }

    /**
     * Whether [permission] is usable given the per-permission grant check [isPermissionGranted].
     * BLUETOOTH needs every mapped permission; LOCATION needs either fine or coarse, because the
     * map works with approximate location.
     */
    fun isGranted(permission: AppPermission, sdkInt: Int, isPermissionGranted: (String) -> Boolean): Boolean {
        val required = manifestPermissions(permission, sdkInt)
        return when (permission) {
            AppPermission.BLUETOOTH -> required.all(isPermissionGranted)
            AppPermission.LOCATION -> required.any(isPermissionGranted)
        }
    }

    /**
     * Mapped permissions that still block [permission]. Empty when [isGranted] is true; otherwise
     * the not-granted permissions (for LOCATION that is all of them, since none is granted).
     */
    fun missingPermissions(
        permission: AppPermission,
        sdkInt: Int,
        isPermissionGranted: (String) -> Boolean,
    ): List<String> =
        if (isGranted(permission, sdkInt, isPermissionGranted)) {
            emptyList()
        } else {
            manifestPermissions(permission, sdkInt).filterNot(isPermissionGranted)
        }

    /**
     * Status from the three observable facts:
     * - granted → GRANTED;
     * - never requested → DENIED (the prompt will still appear);
     * - requested before and the system would show a rationale → DENIED (prompt still appears);
     * - requested before and no rationale → PERMANENTLY_DENIED ("don't ask again", or a second
     *   denial on Android 11+), so only the app settings page can grant it (Requirement 27.8).
     */
    fun deriveStatus(granted: Boolean, requestedBefore: Boolean, shouldShowRationale: Boolean): PermissionStatus =
        when {
            granted -> PermissionStatus.GRANTED
            requestedBefore && !shouldShowRationale -> PermissionStatus.PERMANENTLY_DENIED
            else -> PermissionStatus.DENIED
        }

    /**
     * Whether the app's own explanation dialog must be shown before asking the system
     * (Requirement 27.6): only while not granted and the explanation was never shown.
     */
    fun needsRationaleDialog(granted: Boolean, rationaleShown: Boolean): Boolean = !granted && !rationaleShown
}
