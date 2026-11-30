package com.nsr.evdashboard.domain.logic

import com.nsr.evdashboard.domain.model.DayNightConfig
import com.nsr.evdashboard.domain.model.DayNightSource
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.testutil.dayNightConfig
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.orNull
import io.kotest.property.checkAll
import java.time.LocalTime

private const val DAY_NIGHT_TIME_NANOS_PER_DAY = 24L * 60 * 60 * 1_000_000_000

/** Any time of day with nanosecond precision. */
private fun Arb.Companion.dayNightTimeAnyTime(): Arb<LocalTime> =
    Arb.long(0L..DAY_NIGHT_TIME_NANOS_PER_DAY - 1).map { LocalTime.ofNanoOfDay(it) }

/**
 * Auto_Day_Night enabled with source TIME and dayStart < nightStart (the property's
 * precondition, guaranteed by [dayNightConfig]), paired with a time `t`. Half of the
 * samples use a uniform time of day; the other half sit on or right next to the
 * boundaries (dayStart, nightStart, ±1 ns, ±1 minute) so both edges of the half-open
 * range `dayStart ≤ t < nightStart` are hit often.
 */
private fun Arb.Companion.dayNightTimeConfigAndTime(): Arb<Pair<DayNightConfig, LocalTime>> = arbitrary {
    val cfg = Arb.dayNightConfig().bind().copy(enabled = true, source = DayNightSource.TIME)
    val boundary = Arb.element(cfg.dayStart, cfg.nightStart).bind()
    val nearBoundary = Arb.element(
        boundary,
        boundary.minusNanos(1),
        boundary.plusNanos(1),
        boundary.minusMinutes(1),
        boundary.plusMinutes(1),
    )
    val t = Arb.choice(Arb.dayNightTimeAnyTime(), nearBoundary).bind()
    cfg to t
}

/** Oracle taken directly from the Property 19 text. */
private fun dayNightTimeExpected(t: LocalTime, dayStart: LocalTime, nightStart: LocalTime): ThemeVariant =
    if (dayStart <= t && t < nightStart) ThemeVariant.DAY else ThemeVariant.NIGHT

class DayNightTimePropertyTest : FunSpec({

    // Feature: ev-motor-dashboard, Property 19: Varian Day/Night berbasis waktu - For all LocalTime t dengan sumber TIME dan rentang dayStart < nightStart, resolveVariant mengembalikan DAY bila dayStart ≤ t < nightStart dan NIGHT selain itu.
    // **Validates: Requirements 11.2**
    test("Property 19: TIME source resolves DAY iff dayStart <= t < nightStart, NIGHT otherwise") {
        checkAll(
            PropTestConfig(iterations = 100),
            Arb.dayNightTimeConfigAndTime(),
            Arb.boolean(),
            Arb.boolean(),
            Arb.enum<ThemeVariant>().orNull(),
        ) { (cfg, t), systemDarkMode, lightSensorAvailable, lightSensorVariant ->
            // Inputs that belong to other sources must not affect the TIME result.
            val ctx = DayNightContext(
                time = t,
                systemDarkMode = systemDarkMode,
                lightSensorAvailable = lightSensorAvailable,
                lightSensorVariant = lightSensorVariant,
            )

            (cfg.dayStart < cfg.nightStart) shouldBe true
            ThemeSelector.resolveVariant(cfg, ctx) shouldBe
                dayNightTimeExpected(t, cfg.dayStart, cfg.nightStart)
        }
    }
})
