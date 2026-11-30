package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.DayNightConfig
import com.nsr.evdashboard.domain.model.DayNightSource
import com.nsr.evdashboard.domain.model.ThemeVariant
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import java.time.LocalTime

private val THEME_SELECTOR_TEST_NOON: LocalTime = LocalTime.of(12, 0)
private val THEME_SELECTOR_TEST_LATE_NIGHT: LocalTime = LocalTime.of(23, 0)

/** Auto_Day_Night enabled with [source] and the default 06:00 / 18:00 day range. */
private fun themeSelectorTestAutoConfig(source: DayNightSource): DayNightConfig =
    DayNightConfig(enabled = true, source = source)

/** Feeds the same [lux] reading to [debouncer] at each timestamp and returns the last result. */
private fun themeSelectorTestFeed(
    debouncer: LightLevelDebouncer,
    lux: Float,
    timestamps: LongProgression,
): ThemeVariant {
    var result = debouncer.current
    for (t in timestamps) result = debouncer.update(t, lux)
    return result
}

class ThemeSelectorTest : FunSpec({

    // ---------------------------------------------------------------------------------------
    // Requirement 11.3: SYSTEM source follows system dark mode.
    // ---------------------------------------------------------------------------------------

    test("SYSTEM: dark mode on resolves NIGHT even at noon") {
        val result = ThemeSelector.resolve(
            themeSelectorTestAutoConfig(DayNightSource.SYSTEM),
            DayNightContext(time = THEME_SELECTOR_TEST_NOON, systemDarkMode = true),
        )

        result.variant shouldBe ThemeVariant.NIGHT
        result.effectiveSource shouldBe DayNightSource.SYSTEM
        result.lightSensorUnavailable shouldBe false
    }

    test("SYSTEM: dark mode off resolves DAY even late at night") {
        val result = ThemeSelector.resolve(
            themeSelectorTestAutoConfig(DayNightSource.SYSTEM),
            DayNightContext(time = THEME_SELECTOR_TEST_LATE_NIGHT, systemDarkMode = false),
        )

        result.variant shouldBe ThemeVariant.DAY
        result.effectiveSource shouldBe DayNightSource.SYSTEM
        result.lightSensorUnavailable shouldBe false
    }

    test("SYSTEM: light sensor inputs do not affect the result") {
        val cfg = themeSelectorTestAutoConfig(DayNightSource.SYSTEM)
        val ctx = DayNightContext(
            time = THEME_SELECTOR_TEST_NOON,
            systemDarkMode = true,
            lightSensorAvailable = true,
            lightSensorVariant = ThemeVariant.DAY,
        )

        ThemeSelector.resolveVariant(cfg, ctx) shouldBe ThemeVariant.NIGHT
    }

    // ---------------------------------------------------------------------------------------
    // Requirement 11.4: LIGHT_SENSOR thresholds 1000 / 200 lux held for 5 seconds.
    // ---------------------------------------------------------------------------------------

    test("LightLevelDebouncer: above 1000 lux switches to DAY only after 5 seconds") {
        val debouncer = LightLevelDebouncer(initialVariant = ThemeVariant.NIGHT)

        debouncer.update(0L, 1001f) shouldBe ThemeVariant.NIGHT
        debouncer.update(2_500L, 1500f) shouldBe ThemeVariant.NIGHT
        debouncer.update(4_999L, 1001f) shouldBe ThemeVariant.NIGHT
        debouncer.update(5_000L, 1001f) shouldBe ThemeVariant.DAY
        debouncer.current shouldBe ThemeVariant.DAY
    }

    test("LightLevelDebouncer: below 200 lux switches to NIGHT only after 5 seconds") {
        val debouncer = LightLevelDebouncer(initialVariant = ThemeVariant.DAY)

        debouncer.update(10_000L, 199f) shouldBe ThemeVariant.DAY
        debouncer.update(14_999L, 0f) shouldBe ThemeVariant.DAY
        debouncer.update(15_000L, 199f) shouldBe ThemeVariant.NIGHT
    }

    test("LightLevelDebouncer: exactly 1000 lux is not bright enough for DAY") {
        val debouncer = LightLevelDebouncer(initialVariant = ThemeVariant.NIGHT)

        themeSelectorTestFeed(debouncer, 1000f, 0L..10_000L step 500L) shouldBe ThemeVariant.NIGHT
    }

    test("LightLevelDebouncer: exactly 200 lux is not dark enough for NIGHT") {
        val debouncer = LightLevelDebouncer(initialVariant = ThemeVariant.DAY)

        themeSelectorTestFeed(debouncer, 200f, 0L..10_000L step 500L) shouldBe ThemeVariant.DAY
    }

    test("LightLevelDebouncer: mid-range lux keeps the previous variant") {
        val fromDay = LightLevelDebouncer(initialVariant = ThemeVariant.DAY)
        themeSelectorTestFeed(fromDay, 500f, 0L..20_000L step 1_000L) shouldBe ThemeVariant.DAY

        val fromNight = LightLevelDebouncer(initialVariant = ThemeVariant.NIGHT)
        themeSelectorTestFeed(fromNight, 500f, 0L..20_000L step 1_000L) shouldBe ThemeVariant.NIGHT
    }

    test("LightLevelDebouncer: a mid-range reading restarts the 5 second bright run") {
        val debouncer = LightLevelDebouncer(initialVariant = ThemeVariant.NIGHT)

        themeSelectorTestFeed(debouncer, 2000f, 0L..4_000L step 1_000L) shouldBe ThemeVariant.NIGHT
        debouncer.update(4_500L, 500f) shouldBe ThemeVariant.NIGHT

        // New bright run starts at 5000 ms, so DAY needs a sample at >= 10000 ms.
        themeSelectorTestFeed(debouncer, 2000f, 5_000L..9_999L step 1_000L) shouldBe ThemeVariant.NIGHT
        debouncer.update(9_999L, 2000f) shouldBe ThemeVariant.NIGHT
        debouncer.update(10_000L, 2000f) shouldBe ThemeVariant.DAY
    }

    test("LightLevelDebouncer: a dark reading interrupts a bright run") {
        val debouncer = LightLevelDebouncer(initialVariant = ThemeVariant.NIGHT)

        debouncer.update(0L, 1200f)
        debouncer.update(3_000L, 100f) shouldBe ThemeVariant.NIGHT
        // Bright run restarts at 4000 ms; 8000 ms is only 4 s into it.
        debouncer.update(4_000L, 1200f) shouldBe ThemeVariant.NIGHT
        debouncer.update(8_000L, 1200f) shouldBe ThemeVariant.NIGHT
        debouncer.update(9_000L, 1200f) shouldBe ThemeVariant.DAY
    }

    test("LIGHT_SENSOR: resolve uses the debounced light variant over the clock") {
        val cfg = themeSelectorTestAutoConfig(DayNightSource.LIGHT_SENSOR)
        val debouncer = LightLevelDebouncer(initialVariant = ThemeVariant.NIGHT)
        val lightVariant = themeSelectorTestFeed(debouncer, 5000f, 0L..5_000L step 1_000L)
        lightVariant shouldBe ThemeVariant.DAY

        // 23:00 would be NIGHT under the TIME rule; the sensor reading wins.
        val result = ThemeSelector.resolve(
            cfg,
            DayNightContext(
                time = THEME_SELECTOR_TEST_LATE_NIGHT,
                systemDarkMode = true,
                lightSensorAvailable = true,
                lightSensorVariant = lightVariant,
            ),
        )

        result.variant shouldBe ThemeVariant.DAY
        result.effectiveSource shouldBe DayNightSource.LIGHT_SENSOR
        result.lightSensorUnavailable shouldBe false
    }

    test("LIGHT_SENSOR: NIGHT light variant wins at noon") {
        val result = ThemeSelector.resolve(
            themeSelectorTestAutoConfig(DayNightSource.LIGHT_SENSOR),
            DayNightContext(
                time = THEME_SELECTOR_TEST_NOON,
                lightSensorAvailable = true,
                lightSensorVariant = ThemeVariant.NIGHT,
            ),
        )

        result.variant shouldBe ThemeVariant.NIGHT
        result.effectiveSource shouldBe DayNightSource.LIGHT_SENSOR
    }

    test("LIGHT_SENSOR: before any reading settles the TIME rule is used") {
        val cfg = themeSelectorTestAutoConfig(DayNightSource.LIGHT_SENSOR)

        val atNoon = ThemeSelector.resolve(
            cfg,
            DayNightContext(time = THEME_SELECTOR_TEST_NOON, lightSensorAvailable = true),
        )
        atNoon.variant shouldBe ThemeVariant.DAY
        atNoon.effectiveSource shouldBe DayNightSource.LIGHT_SENSOR
        atNoon.lightSensorUnavailable shouldBe false

        ThemeSelector.resolveVariant(
            cfg,
            DayNightContext(time = THEME_SELECTOR_TEST_LATE_NIGHT, lightSensorAvailable = true),
        ) shouldBe ThemeVariant.NIGHT
    }

    // ---------------------------------------------------------------------------------------
    // Requirement 11.5: no light sensor → fall back to TIME and flag it for Settings_Screen.
    // ---------------------------------------------------------------------------------------

    test("LIGHT_SENSOR without sensor: falls back to TIME and flags lightSensorUnavailable") {
        val cfg = themeSelectorTestAutoConfig(DayNightSource.LIGHT_SENSOR)

        val atNoon = ThemeSelector.resolve(
            cfg,
            DayNightContext(time = THEME_SELECTOR_TEST_NOON, lightSensorAvailable = false),
        )
        atNoon.variant shouldBe ThemeVariant.DAY
        atNoon.effectiveSource shouldBe DayNightSource.TIME
        atNoon.lightSensorUnavailable shouldBe true

        val lateNight = ThemeSelector.resolve(
            cfg,
            DayNightContext(time = THEME_SELECTOR_TEST_LATE_NIGHT, lightSensorAvailable = false),
        )
        lateNight.variant shouldBe ThemeVariant.NIGHT
        lateNight.effectiveSource shouldBe DayNightSource.TIME
        lateNight.lightSensorUnavailable shouldBe true
    }

    test("LIGHT_SENSOR without sensor: a stale light variant is ignored") {
        val result = ThemeSelector.resolve(
            themeSelectorTestAutoConfig(DayNightSource.LIGHT_SENSOR),
            DayNightContext(
                time = THEME_SELECTOR_TEST_NOON,
                lightSensorAvailable = false,
                lightSensorVariant = ThemeVariant.NIGHT,
            ),
        )

        result.variant shouldBe ThemeVariant.DAY
        result.lightSensorUnavailable shouldBe true
    }

    test("LIGHT_SENSOR without sensor: fallback uses the user's day and night start times") {
        val cfg = themeSelectorTestAutoConfig(DayNightSource.LIGHT_SENSOR).copy(
            dayStart = LocalTime.of(8, 0),
            nightStart = LocalTime.of(17, 0),
        )

        ThemeSelector.resolveVariant(
            cfg,
            DayNightContext(time = LocalTime.of(7, 59), lightSensorAvailable = false),
        ) shouldBe ThemeVariant.NIGHT
        ThemeSelector.resolveVariant(
            cfg,
            DayNightContext(time = LocalTime.of(8, 0), lightSensorAvailable = false),
        ) shouldBe ThemeVariant.DAY
        ThemeSelector.resolveVariant(
            cfg,
            DayNightContext(time = LocalTime.of(17, 0), lightSensorAvailable = false),
        ) shouldBe ThemeVariant.NIGHT
    }

    test("lightSensorUnavailable is false for TIME and SYSTEM sources") {
        val ctx = DayNightContext(time = THEME_SELECTOR_TEST_NOON, lightSensorAvailable = false)

        ThemeSelector.resolve(themeSelectorTestAutoConfig(DayNightSource.TIME), ctx)
            .lightSensorUnavailable shouldBe false
        ThemeSelector.resolve(themeSelectorTestAutoConfig(DayNightSource.SYSTEM), ctx)
            .lightSensorUnavailable shouldBe false
    }

    // ---------------------------------------------------------------------------------------
    // Requirement 11.6: Auto_Day_Night disabled → manual variant.
    // ---------------------------------------------------------------------------------------

    test("manual: Auto_Day_Night disabled applies the manual variant for every source and context") {
        val contexts = listOf(
            DayNightContext(time = THEME_SELECTOR_TEST_NOON),
            DayNightContext(
                time = THEME_SELECTOR_TEST_LATE_NIGHT,
                systemDarkMode = true,
                lightSensorAvailable = true,
                lightSensorVariant = ThemeVariant.NIGHT,
            ),
            DayNightContext(
                time = THEME_SELECTOR_TEST_NOON,
                systemDarkMode = false,
                lightSensorAvailable = true,
                lightSensorVariant = ThemeVariant.DAY,
            ),
            DayNightContext(time = THEME_SELECTOR_TEST_LATE_NIGHT, lightSensorAvailable = false),
        )

        for (manual in ThemeVariant.entries) {
            for (source in DayNightSource.entries) {
                val cfg = DayNightConfig(enabled = false, source = source, manualVariant = manual)
                for (ctx in contexts) {
                    val result = ThemeSelector.resolve(cfg, ctx)
                    result.variant shouldBe manual
                    result.effectiveSource.shouldBeNull()
                    result.lightSensorUnavailable shouldBe false
                    ThemeSelector.resolveVariant(cfg, ctx) shouldBe manual
                }
            }
        }
    }
})
