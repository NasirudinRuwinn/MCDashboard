package com.nsr.evdashboard.ui.theme

import com.nsr.evdashboard.data.sensor.AmbientLightProvider
import com.nsr.evdashboard.data.sensor.ClockProvider
import com.nsr.evdashboard.data.sensor.LightSample
import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.domain.logic.DayNightContext
import com.nsr.evdashboard.domain.logic.LightLevelDebouncer
import com.nsr.evdashboard.domain.logic.ThemeSelector
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.DayNightConfig
import com.nsr.evdashboard.domain.model.DayNightSource
import com.nsr.evdashboard.domain.model.ThemeVariant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

/**
 * Resolved theme selection.
 *
 * @property theme Built_In_Theme stored in settings.
 * @property variant Day/Night variant chosen by [ThemeSelector.resolve].
 * @property lightSensorUnavailable `true` when LIGHT_SENSOR is selected but the phone has no
 *   light sensor; Settings_Screen shows a message (Requirement 11.5).
 */
data class ThemeState(
    val theme: BuiltInTheme,
    val variant: ThemeVariant,
    val lightSensorUnavailable: Boolean,
) {
    /** Palette for [theme] and [variant]. */
    val config: ThemeConfig = ThemePalettes.of(theme, variant)
}

/**
 * Theme_Manager (Requirements 10.5, 10.7, 10.8, 11.1–11.6): combines the stored theme and
 * Auto_Day_Night settings with the clock, system dark mode, and ambient light into the active
 * [ThemeConfig].
 *
 * Contains no Compose or Android framework code, so it runs in JVM tests with fake providers and
 * virtual time.
 *
 * The ambient light sensor is collected only while Auto_Day_Night is enabled with source
 * LIGHT_SENSOR and the phone has the sensor; otherwise it stays unregistered.
 *
 * @param settingsStore source of [com.nsr.evdashboard.domain.model.SettingsState.themeId] and
 *   [com.nsr.evdashboard.domain.model.SettingsState.dayNight]. The store already maps unknown
 *   stored theme ids to EV_Neon_RGB (Requirement 10.8).
 * @param clockProvider wall-clock minutes for the TIME source and the LIGHT_SENSOR fallback.
 * @param ambientLightProvider light sensor for the LIGHT_SENSOR source.
 * @param systemDarkMode whether system dark mode is on, for the SYSTEM source. Must emit an
 *   initial value (for example a `MutableStateFlow` that the Activity updates from
 *   `Configuration.uiMode`); no theme is resolved until it does.
 * @param scope scope that owns the shared state, typically an application-wide scope.
 * @param sharingStarted sharing policy of the exposed state flows. The default stops the
 *   upstream (and the light sensor) 5 s after the last collector leaves, for example when the
 *   app goes to the background.
 * @param lightRepeatIntervalMillis how often the last light sample is fed to the debouncer again
 *   while the sensor reports nothing new. `TYPE_LIGHT` only reports on change and
 *   [LightLevelDebouncer] only switches when it receives a sample, so without repeats a steady
 *   bright or dark level would never complete its 5 s hold.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ThemeManager(
    settingsStore: SettingsStore,
    clockProvider: ClockProvider,
    private val ambientLightProvider: AmbientLightProvider,
    systemDarkMode: Flow<Boolean>,
    scope: CoroutineScope,
    sharingStarted: SharingStarted = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    private val lightRepeatIntervalMillis: Long = LIGHT_REPEAT_INTERVAL_MILLIS,
) {

    init {
        require(lightRepeatIntervalMillis > 0) {
            "lightRepeatIntervalMillis must be > 0, was $lightRepeatIntervalMillis"
        }
    }

    private data class ThemeSettings(val theme: BuiltInTheme, val dayNight: DayNightConfig)

    private val themeSettings: Flow<ThemeSettings> = settingsStore.settings
        .map { ThemeSettings(it.themeId, it.dayNight) }
        .distinctUntilChanged()

    /** Debounced light variant, or `null` while unused or before a reading has settled. */
    private val lightVariant: Flow<ThemeVariant?> = themeSettings
        .map { it.dayNight.enabled && it.dayNight.source == DayNightSource.LIGHT_SENSOR }
        .distinctUntilChanged()
        .flatMapLatest { needed ->
            if (needed && ambientLightProvider.available) debouncedLightVariant() else flowOf(null)
        }

    /** Full resolved state; starts at EV_Neon_RGB Night until settings are loaded. */
    val state: StateFlow<ThemeState> = combine(
        themeSettings,
        clockProvider.time,
        systemDarkMode.distinctUntilChanged(),
        lightVariant,
    ) { settings, time, darkMode, light ->
        val resolution = ThemeSelector.resolve(
            settings.dayNight,
            DayNightContext(
                time = time,
                systemDarkMode = darkMode,
                lightSensorAvailable = ambientLightProvider.available,
                lightSensorVariant = light,
            ),
        )
        ThemeState(
            theme = settings.theme,
            variant = resolution.variant,
            lightSensorUnavailable = resolution.lightSensorUnavailable,
        )
    }
        .distinctUntilChanged()
        .stateIn(scope, sharingStarted, INITIAL_STATE)

    /** Active palette for [DashboardTheme]. */
    val themeConfig: StateFlow<ThemeConfig> = state
        .map { it.config }
        .distinctUntilChanged()
        .stateIn(scope, sharingStarted, INITIAL_STATE.config)

    /** `true` when LIGHT_SENSOR is selected but unavailable; for Settings_Screen (Requirement 11.5). */
    val lightSensorUnavailable: StateFlow<Boolean> = state
        .map { it.lightSensorUnavailable }
        .distinctUntilChanged()
        .stateIn(scope, sharingStarted, INITIAL_STATE.lightSensorUnavailable)

    /**
     * Feeds light samples (repeated every [lightRepeatIntervalMillis]) to two debouncers that
     * differ only in their initial variant. A debouncer changes its variant only after a bright
     * or dark run has been held for 5 s, and both see the same samples, so they agree exactly
     * once a reading has settled and stay in sync from then on. Until then this emits `null`,
     * and [ThemeSelector.resolve] uses the TIME rule.
     *
     * Debouncer state is created per collection, so switching away from LIGHT_SENSOR and back
     * starts fresh.
     */
    private fun debouncedLightVariant(): Flow<ThemeVariant?> = flow {
        val fromNight = LightLevelDebouncer(initialVariant = ThemeVariant.NIGHT)
        val fromDay = LightLevelDebouncer(initialVariant = ThemeVariant.DAY)
        var lastTimestamp = Long.MIN_VALUE
        emit(null)
        ambientLightProvider.samples
            .repeatLastSample(lightRepeatIntervalMillis)
            .collect { sample ->
                // A repeated sample's timestamp is extrapolated with coroutine delays and may run
                // a few ms ahead of the next real sensor timestamp. Never go backwards, because
                // the debouncer treats that as a clock jump and restarts its runs.
                val timestamp = maxOf(sample.timestampMillis, lastTimestamp)
                lastTimestamp = timestamp
                val a = fromNight.update(timestamp, sample.lux)
                val b = fromDay.update(timestamp, sample.lux)
                emit(if (a == b) a else null)
            }
    }.distinctUntilChanged()

    companion object {
        /** Repeat interval of the last light sample. */
        const val LIGHT_REPEAT_INTERVAL_MILLIS: Long = 1_000L

        /** Upstream keep-alive after the last collector leaves (survives rotation). */
        const val STOP_TIMEOUT_MILLIS: Long = 5_000L

        private val INITIAL_STATE = ThemeState(
            theme = ThemeSelector.DEFAULT_THEME,
            variant = ThemeVariant.NIGHT,
            lightSensorUnavailable = false,
        )
    }
}

/**
 * Emits each upstream sample, then re-emits it every [intervalMillis] with its timestamp advanced
 * by the elapsed repeats, until the next upstream sample replaces it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<LightSample>.repeatLastSample(intervalMillis: Long): Flow<LightSample> =
    transformLatest { sample ->
        emit(sample)
        var repeats = 1L
        while (true) {
            delay(intervalMillis)
            emit(sample.copy(timestampMillis = sample.timestampMillis + repeats * intervalMillis))
            repeats++
        }
    }
