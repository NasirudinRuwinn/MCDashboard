package com.nsr.evdashboard.data.storage

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.nsr.evdashboard.domain.logic.SettingsValidator
import com.nsr.evdashboard.domain.model.SettingsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

private const val TAG = "SettingsStore"

/** File name of the app's single Preferences DataStore. */
const val SETTINGS_DATASTORE_NAME = "ev_dashboard_settings"

/**
 * The app's single Preferences DataStore instance. Only one DataStore may exist per file, so
 * other components that need extra keys (e.g. permission rationale flags) must reuse this.
 * A corrupt file is replaced with empty preferences, so every setting falls back to its
 * default (Requirement 28.4).
 */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SETTINGS_DATASTORE_NAME,
    corruptionHandler = ReplaceFileCorruptionHandler { e ->
        Log.e(TAG, "Settings file corrupt; resetting to defaults", e)
        emptyPreferences()
    },
)

/** Logger that writes setting errors to the Android log. */
val AndroidSettingsErrorLogger: SettingsErrorLogger = { message -> Log.e(TAG, message) }

/**
 * [SettingsStore] backed by DataStore Preferences (Requirement 28). Field ↔ key mapping lives in
 * [SettingsMapper]; this class only adds IO and error handling.
 */
class DataStoreSettingsStore(
    private val dataStore: DataStore<Preferences>,
    private val log: SettingsErrorLogger = AndroidSettingsErrorLogger,
) : SettingsStore {

    constructor(context: Context) : this(context.applicationContext.settingsDataStore)

    /** Raw preferences; a read IOException yields empty preferences (all defaults). */
    private val preferences: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) {
            log("Failed to read settings: ${e.message}")
            emit(emptyPreferences())
        } else {
            throw e
        }
    }

    override val settings: Flow<SettingsState> = preferences
        .map { SettingsMapper.read(it, log) }
        .distinctUntilChanged()

    override val odometer: Flow<Double> = preferences
        .map { SettingsMapper.readOdometer(it, log) }
        .distinctUntilChanged()

    /**
     * Reads the current state inside the DataStore transaction, so concurrent updates (e.g.
     * odometer saves and settings edits) are serialized and none is lost. A write IOException
     * is logged and the change is dropped instead of crashing the caller.
     */
    override suspend fun update(transform: (SettingsState) -> SettingsState) {
        try {
            dataStore.edit { prefs ->
                val current = SettingsMapper.read(prefs, log)
                SettingsMapper.write(prefs, transform(current))
            }
        } catch (e: IOException) {
            log("Failed to save settings: ${e.message}")
        }
    }

    override suspend fun setOdometer(km: Double) {
        if (!km.isFinite()) {
            log("Ignoring non-finite odometer value $km")
            return
        }
        val value = km.coerceIn(SettingsValidator.ODOMETER_MIN_KM, SettingsValidator.ODOMETER_MAX_KM)
        try {
            dataStore.edit { prefs -> prefs[SettingsMapper.Keys.ODOMETER_KM] = value }
        } catch (e: IOException) {
            log("Failed to save odometer: ${e.message}")
        }
    }
}
