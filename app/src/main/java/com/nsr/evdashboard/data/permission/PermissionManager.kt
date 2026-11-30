package com.nsr.evdashboard.data.permission

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import com.nsr.evdashboard.data.storage.settingsDataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException

private const val TAG = "PermissionManager"

/**
 * Checks and requests runtime permissions (Requirements 27.6–27.8).
 *
 * Typical flow from the UI:
 * 1. [isGranted] → feature can run.
 * 2. Otherwise, if [needsRationaleDialog], show `PermissionRationaleDialog`, then call
 *    [markRationaleShown] (Requirement 27.6).
 * 3. [request] with a `RequestMultiplePermissions` launcher.
 * 4. In the launcher callback, [status] decides between "request again" (DENIED, Requirement
 *    27.7) and "open app settings" (PERMANENTLY_DENIED → [openAppSettings], Requirement 27.8).
 */
interface PermissionManager {

    /** Runtime permissions to pass to the `RequestMultiplePermissions` launcher. */
    fun manifestPermissions(permission: AppPermission): Array<String>

    /** Current grant state, without needing an Activity. */
    fun isGranted(permission: AppPermission): Boolean

    /**
     * Full status. Needs an [Activity] because `shouldShowRequestPermissionRationale` is
     * Activity-scoped; call it after the request callback to detect PERMANENTLY_DENIED.
     */
    suspend fun status(permission: AppPermission, activity: Activity): PermissionStatus

    /** Whether the explanation dialog must be shown before the first system prompt. */
    suspend fun needsRationaleDialog(permission: AppPermission): Boolean

    /** Persists that the explanation dialog for [permission] was shown. */
    suspend fun markRationaleShown(permission: AppPermission)

    /** Persists the "requested before" flag, then launches the system prompt. Call on the main thread. */
    suspend fun request(permission: AppPermission, launcher: ActivityResultLauncher<Array<String>>)

    /** Opens this app's page in the Android settings app. */
    fun openAppSettings()
}

/** DataStore keys owned by the permission package, stored in the app's single settings file. */
internal object PermissionPreferenceKeys {

    fun rationaleShown(permission: AppPermission): Preferences.Key<Boolean> =
        booleanPreferencesKey("permission_rationale_shown_${permission.name.lowercase()}")

    fun requestedBefore(permission: AppPermission): Preferences.Key<Boolean> =
        booleanPreferencesKey("permission_requested_${permission.name.lowercase()}")
}

/**
 * [PermissionManager] for Android. Flags live in the shared [settingsDataStore] (only one
 * DataStore instance may exist per file). Read/write errors are logged and treated as "flag not
 * set", so a broken file never crashes the permission flow.
 */
class AndroidPermissionManager(
    context: Context,
    private val dataStore: DataStore<Preferences> = context.applicationContext.settingsDataStore,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
) : PermissionManager {

    private val appContext: Context = context.applicationContext

    override fun manifestPermissions(permission: AppPermission): Array<String> =
        PermissionRules.manifestPermissions(permission, sdkInt).toTypedArray()

    override fun isGranted(permission: AppPermission): Boolean =
        PermissionRules.isGranted(permission, sdkInt, ::isPermissionGranted)

    override suspend fun status(permission: AppPermission, activity: Activity): PermissionStatus {
        val missing = PermissionRules.missingPermissions(permission, sdkInt, ::isPermissionGranted)
        if (missing.isEmpty()) return PermissionStatus.GRANTED
        val showRationale = missing.any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
        return PermissionRules.deriveStatus(
            granted = false,
            requestedBefore = readFlag(PermissionPreferenceKeys.requestedBefore(permission)),
            shouldShowRationale = showRationale,
        )
    }

    override suspend fun needsRationaleDialog(permission: AppPermission): Boolean =
        PermissionRules.needsRationaleDialog(
            granted = isGranted(permission),
            rationaleShown = readFlag(PermissionPreferenceKeys.rationaleShown(permission)),
        )

    override suspend fun markRationaleShown(permission: AppPermission) {
        writeFlag(PermissionPreferenceKeys.rationaleShown(permission))
    }

    override suspend fun request(permission: AppPermission, launcher: ActivityResultLauncher<Array<String>>) {
        writeFlag(PermissionPreferenceKeys.requestedBefore(permission))
        launcher.launch(manifestPermissions(permission))
    }

    override fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", appContext.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            appContext.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "App details settings unavailable; opening general settings", e)
            try {
                appContext.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e2: ActivityNotFoundException) {
                Log.e(TAG, "Settings app unavailable", e2)
            }
        }
    }

    private fun isPermissionGranted(name: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, name) == PackageManager.PERMISSION_GRANTED

    /** Reads a flag; missing, wrong-typed, or unreadable values count as `false`. */
    private suspend fun readFlag(key: Preferences.Key<Boolean>): Boolean {
        val prefs = dataStore.data
            .catch { e ->
                if (e is IOException) {
                    Log.e(TAG, "Failed to read permission flags", e)
                    emit(emptyPreferences())
                } else {
                    throw e
                }
            }
            .first()
        // Read through asMap() so a value of the wrong type is ignored instead of throwing.
        return prefs.asMap()[key] as? Boolean ?: false
    }

    private suspend fun writeFlag(key: Preferences.Key<Boolean>) {
        try {
            dataStore.edit { it[key] = true }
        } catch (e: IOException) {
            Log.e(TAG, "Failed to save permission flag ${key.name}", e)
        }
    }
}
