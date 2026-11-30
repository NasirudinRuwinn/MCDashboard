package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.DayNightConfig
import com.nsr.evdashboard.domain.model.DayNightSource
import com.nsr.evdashboard.domain.model.ThemeVariant
import java.time.LocalTime

/**
 * Runtime inputs needed to resolve the Day/Night variant (Requirement 11).
 *
 * @property time current local time of the phone (used by [DayNightSource.TIME]).
 * @property systemDarkMode whether the system dark mode is active (used by [DayNightSource.SYSTEM]).
 * @property lightSensorAvailable whether the phone has an ambient light sensor.
 * @property lightSensorVariant debounced variant from [LightLevelDebouncer], or `null` when no
 *   light reading has settled yet. While `null`, the LIGHT_SENSOR source uses the TIME rule.
 */
data class DayNightContext(
    val time: LocalTime,
    val systemDarkMode: Boolean = false,
    val lightSensorAvailable: Boolean = false,
    val lightSensorVariant: ThemeVariant? = null,
)

/**
 * Result of resolving the Day/Night variant.
 *
 * @property variant the variant to apply.
 * @property effectiveSource the source actually used, or `null` when Auto_Day_Night is disabled
 *   (manual variant). Equals [DayNightSource.TIME] when LIGHT_SENSOR fell back to TIME.
 * @property lightSensorUnavailable `true` when LIGHT_SENSOR was selected but the phone has no
 *   light sensor; Settings_Screen shows a message in that case (Requirement 11.5).
 */
data class VariantResolution(
    val variant: ThemeVariant,
    val effectiveSource: DayNightSource?,
    val lightSensorUnavailable: Boolean,
)

/** Pure theme and Day/Night variant selection (Requirement 10.8, 11.2–11.6). */
object ThemeSelector {

    /** Theme applied when nothing (or an unknown id) is stored (Requirement 10.8). */
    val DEFAULT_THEME: BuiltInTheme = BuiltInTheme.EV_NEON_RGB

    /**
     * Maps a stored theme identity to a [BuiltInTheme].
     *
     * The identity is the enum [BuiltInTheme.name] (exact, case-sensitive match, as written by
     * Settings_Store). `null`, empty, or unknown identities resolve to [DEFAULT_THEME].
     */
    fun resolveTheme(storedId: String?): BuiltInTheme {
        if (storedId.isNullOrEmpty()) return DEFAULT_THEME
        return BuiltInTheme.entries.firstOrNull { it.name == storedId } ?: DEFAULT_THEME
    }

    /** Convenience wrapper returning only the variant of [resolve]. */
    fun resolveVariant(cfg: DayNightConfig, ctx: DayNightContext): ThemeVariant =
        resolve(cfg, ctx).variant

    /**
     * Resolves the Day/Night variant:
     * - Auto_Day_Night disabled → [DayNightConfig.manualVariant] (11.6).
     * - TIME → [variantForTime] with the configured day/night start (11.2).
     * - SYSTEM → NIGHT when system dark mode is on, DAY otherwise (11.3).
     * - LIGHT_SENSOR → the debounced light variant (11.4); falls back to TIME and sets
     *   [VariantResolution.lightSensorUnavailable] when there is no light sensor (11.5).
     *   Uses the TIME rule while no light reading has settled yet.
     */
    fun resolve(cfg: DayNightConfig, ctx: DayNightContext): VariantResolution {
        if (!cfg.enabled) {
            return VariantResolution(
                variant = cfg.manualVariant,
                effectiveSource = null,
                lightSensorUnavailable = false,
            )
        }
        return when (cfg.source) {
            DayNightSource.TIME -> VariantResolution(
                variant = variantForTime(ctx.time, cfg.dayStart, cfg.nightStart),
                effectiveSource = DayNightSource.TIME,
                lightSensorUnavailable = false,
            )

            DayNightSource.SYSTEM -> VariantResolution(
                variant = if (ctx.systemDarkMode) ThemeVariant.NIGHT else ThemeVariant.DAY,
                effectiveSource = DayNightSource.SYSTEM,
                lightSensorUnavailable = false,
            )

            DayNightSource.LIGHT_SENSOR -> {
                if (!ctx.lightSensorAvailable) {
                    VariantResolution(
                        variant = variantForTime(ctx.time, cfg.dayStart, cfg.nightStart),
                        effectiveSource = DayNightSource.TIME,
                        lightSensorUnavailable = true,
                    )
                } else {
                    VariantResolution(
                        variant = ctx.lightSensorVariant
                            ?: variantForTime(ctx.time, cfg.dayStart, cfg.nightStart),
                        effectiveSource = DayNightSource.LIGHT_SENSOR,
                        lightSensorUnavailable = false,
                    )
                }
            }
        }
    }

    /**
     * TIME rule (Requirement 11.2): DAY when `dayStart ≤ t < nightStart`, NIGHT otherwise.
     *
     * If `dayStart > nightStart` the day range wraps past midnight (DAY when `t ≥ dayStart` or
     * `t < nightStart`). If both are equal the day range is empty and the result is NIGHT.
     */
    fun variantForTime(t: LocalTime, dayStart: LocalTime, nightStart: LocalTime): ThemeVariant {
        val isDay = when {
            dayStart < nightStart -> t >= dayStart && t < nightStart
            dayStart > nightStart -> t >= dayStart || t < nightStart
            else -> false
        }
        return if (isDay) ThemeVariant.DAY else ThemeVariant.NIGHT
    }
}
