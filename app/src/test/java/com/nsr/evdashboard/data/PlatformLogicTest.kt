@file:OptIn(ExperimentalCoroutinesApi::class)

package com.nsr.evdashboard.data

import com.nsr.evdashboard.data.sensor.LeanAngleMath
import com.nsr.evdashboard.data.sensor.LeanExtremes
import com.nsr.evdashboard.data.sensor.MinuteTicker
import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.TelemetryFrame
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalTime

/**
 * Unit tests for the pure platform helpers of task 10.7:
 * - [BeepScheduler] and [AlertManager]: shift beeps at least 2 seconds apart (Requirement 15.3)
 *   and exactly 3 low-energy beeps on the inactive → active transition (Requirement 16.4).
 * - [LeanAngleMath]: ±60° clamp (Requirement 19.1) and calibration offset (Requirement 19.3).
 * - [MinuteTicker]: emission right at each minute boundary (Requirement 6.2).
 */
class PlatformLogicTest : FunSpec({

    // ---------------------------------------------------------------------------------------
    // BeepScheduler
    // ---------------------------------------------------------------------------------------

    context("BeepScheduler shift beep spacing (Requirement 15.3)") {

        test("first beep is immediate, then no beep before 2000 ms and one beep at 2000 ms") {
            val scheduler = BeepScheduler()

            scheduler.platformShiftStep(0L).shiftBeep shouldBe true
            scheduler.platformShiftStep(1_000L).shiftBeep shouldBe false
            scheduler.platformShiftStep(1_999L).shiftBeep shouldBe false
            scheduler.platformShiftStep(2_000L).shiftBeep shouldBe true
            scheduler.platformShiftStep(3_999L).shiftBeep shouldBe false
            scheduler.platformShiftStep(4_000L).shiftBeep shouldBe true
        }

        test("evaluated every 50 ms for 10 s, beeps fall exactly every 2 s") {
            val scheduler = BeepScheduler()
            val beepTimes = mutableListOf<Long>()

            for (t in 0L..10_000L step 50L) {
                if (scheduler.platformShiftStep(t).shiftBeep) beepTimes += t
            }

            beepTimes shouldContainExactly listOf(0L, 2_000L, 4_000L, 6_000L, 8_000L, 10_000L)
            beepTimes.zipWithNext { a, b -> b - a }.all { it >= 2_000L } shouldBe true
        }

        test("spacing is kept across Shift_Alert off/on cycles") {
            val scheduler = BeepScheduler()

            scheduler.platformShiftStep(0L).shiftBeep shouldBe true
            scheduler.platformShiftStep(500L, active = false).shiftBeep shouldBe false
            // Alert active again only 1 s after the last beep: still too early.
            scheduler.platformShiftStep(1_000L).shiftBeep shouldBe false
            scheduler.platformShiftStep(2_000L).shiftBeep shouldBe true
        }

        test("no shift beep while the alert is inactive or the option is off") {
            val scheduler = BeepScheduler()

            scheduler.platformShiftStep(0L, active = false).shiftBeep shouldBe false
            scheduler.platformShiftStep(5_000L, enabled = false).shiftBeep shouldBe false
            // Nothing was played yet, so the first enabled, active step beeps at once.
            scheduler.platformShiftStep(5_100L).shiftBeep shouldBe true
        }

        test("custom interval is respected and negative values are rejected") {
            val scheduler = BeepScheduler(shiftMinIntervalMillis = 500L)
            scheduler.platformShiftStep(0L).shiftBeep shouldBe true
            scheduler.platformShiftStep(499L).shiftBeep shouldBe false
            scheduler.platformShiftStep(500L).shiftBeep shouldBe true

            shouldThrow<IllegalArgumentException> { BeepScheduler(shiftMinIntervalMillis = -1L) }
            shouldThrow<IllegalArgumentException> { BeepScheduler(lowEnergyBeepCount = -1) }
        }
    }

    context("BeepScheduler low-energy beeps (Requirement 16.4)") {

        test("rising edge with the option on yields exactly 3 beeps") {
            val decision = BeepScheduler().platformLowEnergyStep(0L, risingEdge = true, enabled = true)

            decision.lowEnergyBeeps shouldBe 3
            decision.lowEnergyBeeps shouldBe BeepScheduler.LOW_ENERGY_BEEP_COUNT
            decision.shiftBeep shouldBe false
        }

        test("no low-energy beeps without a rising edge or with the option off") {
            val scheduler = BeepScheduler()

            scheduler.platformLowEnergyStep(0L, risingEdge = false, enabled = true) shouldBe BeepDecision.NONE
            scheduler.platformLowEnergyStep(100L, risingEdge = true, enabled = false) shouldBe BeepDecision.NONE
            BeepDecision.NONE.isSilent shouldBe true
        }

        test("shift and low-energy beeps can be due in the same step") {
            val decision = BeepScheduler().evaluate(
                nowMillis = 0L,
                shiftActive = true,
                shiftBeepEnabled = true,
                lowEnergyRisingEdge = true,
                lowEnergyBeepEnabled = true,
            )

            decision shouldBe BeepDecision(shiftBeep = true, lowEnergyBeeps = 3)
            decision.isSilent shouldBe false
        }
    }

    // ---------------------------------------------------------------------------------------
    // AlertManager with a fake BeepPlayer and a fake clock
    // ---------------------------------------------------------------------------------------

    context("AlertManager beeps through BeepPlayer (Requirements 15.3, 16.4)") {

        val beepSettings = SettingsState(
            shiftRpm = 9_000,
            lowEnergyThreshold = 15,
            beepShiftAlert = true,
            beepLowEnergy = true,
        )

        test("low energy plays exactly 3 beeps once per inactive → active transition") {
            var now = 0L
            val player = PlatformRecordingBeepPlayer { now }
            val manager = AlertManager(beepPlayer = player, clock = { now })

            manager.update(platformFrame(fuel = 50), beepSettings).lowEnergyAlert shouldBe false
            manager.update(platformFrame(fuel = 15), beepSettings).lowEnergyAlert shouldBe true
            player.lowEnergyCounts shouldContainExactly listOf(3)

            // Staying active (also inside the hysteresis band 16..18) plays nothing more.
            now = 1_000L
            manager.update(platformFrame(fuel = 10), beepSettings).lowEnergyAlert shouldBe true
            manager.update(platformFrame(fuel = 18), beepSettings).lowEnergyAlert shouldBe true
            player.lowEnergyCounts shouldContainExactly listOf(3)

            // Above threshold + 3 turns it off; dropping again is a new transition.
            manager.update(platformFrame(fuel = 19), beepSettings).lowEnergyAlert shouldBe false
            manager.update(platformFrame(fuel = 14), beepSettings).lowEnergyAlert shouldBe true
            player.lowEnergyCounts shouldContainExactly listOf(3, 3)
            player.shiftBeepTimes.shouldBeEmpty()
        }

        test("clear() makes the next low-energy activation beep again") {
            val player = PlatformRecordingBeepPlayer { 0L }
            val manager = AlertManager(beepPlayer = player, clock = { 0L })

            manager.update(platformFrame(fuel = 5), beepSettings)
            manager.clear()
            manager.state.value shouldBe AlertState()
            manager.update(platformFrame(fuel = 5), beepSettings)

            player.lowEnergyCounts shouldContainExactly listOf(3, 3)
        }

        test("alerts activate but stay silent when both beep options are off") {
            val player = PlatformRecordingBeepPlayer { 0L }
            val manager = AlertManager(beepPlayer = player, clock = { 0L })
            val silentSettings = beepSettings.copy(beepShiftAlert = false, beepLowEnergy = false)

            val state = manager.update(platformFrame(rpm = 9_500, fuel = 5), silentSettings)

            state shouldBe AlertState(shiftAlert = true, lowEnergyAlert = true)
            player.shiftBeepTimes.shouldBeEmpty()
            player.lowEnergyCounts.shouldBeEmpty()
        }

        test("shift beeps are at least 2 s apart, including across hysteresis and re-activation") {
            var now = 0L
            val player = PlatformRecordingBeepPlayer { now }
            val manager = AlertManager(beepPlayer = player, clock = { now })

            fun step(atMillis: Long, rpm: Int): Boolean {
                now = atMillis
                return manager.update(platformFrame(rpm = rpm), beepSettings).shiftAlert
            }

            step(0L, 9_500) shouldBe true          // beep at 0
            step(1_000L, 9_600) shouldBe true      // too early
            step(2_000L, 9_600) shouldBe true      // beep at 2000
            step(2_500L, 8_900) shouldBe true      // still active (>= 8800), too early
            step(4_000L, 8_900) shouldBe true      // beep at 4000
            step(5_000L, 8_700) shouldBe false     // below 8800: off
            step(5_500L, 9_500) shouldBe true      // active again, only 1.5 s since last beep
            step(6_000L, 9_500) shouldBe true      // beep at 6000

            player.shiftBeepTimes shouldContainExactly listOf(0L, 2_000L, 4_000L, 6_000L)
            player.lowEnergyCounts.shouldBeEmpty()
        }

        test("release() clears the alerts and releases the player") {
            val player = PlatformRecordingBeepPlayer { 0L }
            val manager = AlertManager(beepPlayer = player, clock = { 0L })
            manager.update(platformFrame(rpm = 9_500, fuel = 5), beepSettings)

            manager.release()

            manager.state.value shouldBe AlertState()
            player.releaseCount shouldBe 1
        }
    }

    // ---------------------------------------------------------------------------------------
    // LeanAngleMath
    // ---------------------------------------------------------------------------------------

    context("LeanAngleMath clamp (Requirement 19.1)") {

        test("values inside ±60° are unchanged") {
            LeanAngleMath.clampLean(0f) shouldBe 0f
            LeanAngleMath.clampLean(30f) shouldBe 30f
            LeanAngleMath.clampLean(-45.5f) shouldBe -45.5f
            LeanAngleMath.clampLean(60f) shouldBe 60f
            LeanAngleMath.clampLean(-60f) shouldBe -60f
        }

        test("values beyond ±60° are clamped, infinities included, and NaN becomes 0") {
            LeanAngleMath.clampLean(75f) shouldBe 60f
            LeanAngleMath.clampLean(-75f) shouldBe -60f
            LeanAngleMath.clampLean(Float.POSITIVE_INFINITY) shouldBe 60f
            LeanAngleMath.clampLean(Float.NEGATIVE_INFINITY) shouldBe -60f
            LeanAngleMath.clampLean(Float.NaN) shouldBe 0f
            LeanAngleMath.MAX_LEAN_DEG shouldBe 60f
        }
    }

    context("LeanAngleMath calibration offset (Requirement 19.3)") {

        test("calibrating at the current raw angle makes that angle the zero point") {
            val mountTilt = 7.5f
            LeanAngleMath.calibratedLeanDeg(rawDeg = mountTilt, offsetDeg = mountTilt) shouldBe 0f
            LeanAngleMath.calibratedLeanDeg(rawDeg = 37.5f, offsetDeg = mountTilt) shouldBe 30f
            LeanAngleMath.calibratedLeanDeg(rawDeg = -22.5f, offsetDeg = mountTilt) shouldBe -30f
        }

        test("offset is applied before the ±60° clamp") {
            // 70 − 5 = 65 → 60; −50 − 15 = −65 → −60; 65 − 10 = 55 stays.
            LeanAngleMath.calibratedLeanDeg(rawDeg = 70f, offsetDeg = 5f) shouldBe 60f
            LeanAngleMath.calibratedLeanDeg(rawDeg = -50f, offsetDeg = 15f) shouldBe -60f
            LeanAngleMath.calibratedLeanDeg(rawDeg = 65f, offsetDeg = 10f) shouldBe 55f

            LeanAngleMath.calibratedLeanUnclampedDeg(rawDeg = 70f, offsetDeg = 5f) shouldBe 65f
            LeanAngleMath.calibratedLeanUnclampedDeg(rawDeg = -60f, offsetDeg = 7.5f) shouldBe -67.5f
        }

        test("a non-finite offset is treated as 0") {
            LeanAngleMath.calibratedLeanDeg(rawDeg = 10f, offsetDeg = Float.NaN) shouldBe 10f
            LeanAngleMath.calibratedLeanDeg(rawDeg = 10f, offsetDeg = Float.POSITIVE_INFINITY) shouldBe 10f
            LeanAngleMath.calibratedLeanUnclampedDeg(rawDeg = 80f, offsetDeg = Float.NEGATIVE_INFINITY) shouldBe 80f
        }

        test("a NaN raw angle displays as 0") {
            LeanAngleMath.calibratedLeanDeg(rawDeg = Float.NaN, offsetDeg = 0f) shouldBe 0f
        }
    }

    context("LeanAngleMath maximum lean tracking (Requirement 19.5)") {

        test("tracks the largest left and right lean separately, clamped to 60°") {
            var extremes = LeanExtremes()

            extremes = LeanAngleMath.updateExtremes(extremes, 20f)
            extremes shouldBe LeanExtremes(maxLeftDeg = 0f, maxRightDeg = 20f)

            extremes = LeanAngleMath.updateExtremes(extremes, -35f)
            extremes shouldBe LeanExtremes(maxLeftDeg = 35f, maxRightDeg = 20f)

            // Smaller leans on either side do not change the maxima.
            extremes = LeanAngleMath.updateExtremes(extremes, 15f)
            extremes = LeanAngleMath.updateExtremes(extremes, -10f)
            extremes shouldBe LeanExtremes(maxLeftDeg = 35f, maxRightDeg = 20f)

            extremes = LeanAngleMath.updateExtremes(extremes, 90f)
            extremes = LeanAngleMath.updateExtremes(extremes, -80f)
            extremes shouldBe LeanExtremes(maxLeftDeg = 60f, maxRightDeg = 60f)
        }
    }

    // ---------------------------------------------------------------------------------------
    // MinuteTicker (ClockProvider scheduling)
    // ---------------------------------------------------------------------------------------

    context("MinuteTicker.millisUntilNextMinute (Requirement 6.2)") {

        test("returns the time left until the next minute boundary, rounded up") {
            MinuteTicker.millisUntilNextMinute(LocalTime.of(10, 15, 30)) shouldBe 30_000L
            MinuteTicker.millisUntilNextMinute(LocalTime.of(23, 59, 59, 500_000_000)) shouldBe 500L
            MinuteTicker.millisUntilNextMinute(LocalTime.of(10, 15, 59, 999_000_000)) shouldBe 1L
            // 1 ns before the boundary still waits a full millisecond, never 0.
            MinuteTicker.millisUntilNextMinute(LocalTime.of(10, 15, 59, 999_999_999)) shouldBe 1L
            // 1 ns after a boundary: 59 999 999 999 ns rounds up to 60 000 ms.
            MinuteTicker.millisUntilNextMinute(LocalTime.of(10, 15, 0, 1)) shouldBe 60_000L
        }

        test("exactly on a boundary waits a full minute") {
            MinuteTicker.millisUntilNextMinute(LocalTime.of(10, 15)) shouldBe 60_000L
            MinuteTicker.millisUntilNextMinute(LocalTime.MIDNIGHT) shouldBe 60_000L
        }
    }

    context("MinuteTicker.ticks with virtual time (Requirement 6.2)") {

        test("emits at once, then exactly at every minute boundary and never early") {
            runTest {
                val base = LocalTime.of(10, 15, 30)
                val emissions = platformCollectTicks(now = { base.plusNanos(platformVirtualNanos()) })

                runCurrent()
                emissions shouldContainExactly listOf(0L to LocalTime.of(10, 15))

                advanceTimeBy(29_999L)
                runCurrent()
                emissions.size shouldBe 1

                advanceTimeBy(1L)
                runCurrent()
                emissions shouldContainExactly listOf(
                    0L to LocalTime.of(10, 15),
                    30_000L to LocalTime.of(10, 16),
                )

                advanceTimeBy(120_000L)
                runCurrent()
                emissions shouldContainExactly listOf(
                    0L to LocalTime.of(10, 15),
                    30_000L to LocalTime.of(10, 16),
                    90_000L to LocalTime.of(10, 17),
                    150_000L to LocalTime.of(10, 18),
                )
            }
        }

        test("emitted values are truncated to the minute and cross midnight") {
            runTest {
                val base = LocalTime.of(23, 59, 45, 123_000_000)
                val emissions = platformCollectTicks(now = { base.plusNanos(platformVirtualNanos()) })

                runCurrent()
                // 23:59:45.123 → next boundary after 14 877 ms.
                advanceTimeBy(14_877L)
                runCurrent()

                emissions shouldContainExactly listOf(
                    0L to LocalTime.of(23, 59),
                    14_877L to LocalTime.MIDNIGHT,
                )
            }
        }

        test("resync after a system time change emits at once and reschedules the next tick") {
            runTest {
                val base = LocalTime.of(10, 15, 30)
                var offsetNanos = 0L
                val resync = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
                val emissions = platformCollectTicks(
                    now = { base.plusNanos(platformVirtualNanos() + offsetNanos) },
                    resync = resync,
                )
                runCurrent()

                // Resync without a clock change: same minute, dropped as a duplicate.
                advanceTimeBy(5_000L)
                runCurrent()
                resync.tryEmit(Unit) shouldBe true
                runCurrent()
                emissions shouldContainExactly listOf(0L to LocalTime.of(10, 15))

                // At 10:15:40 the user moves the clock forward 5 minutes to 10:20:40.
                advanceTimeBy(5_000L)
                runCurrent()
                offsetNanos = 5L * 60L * 1_000_000_000L
                resync.tryEmit(Unit) shouldBe true
                runCurrent()
                emissions shouldContainExactly listOf(
                    0L to LocalTime.of(10, 15),
                    10_000L to LocalTime.of(10, 20),
                )

                // Next tick at 10:21:00, i.e. 20 s later in virtual time.
                advanceTimeBy(19_999L)
                runCurrent()
                emissions.size shouldBe 2
                advanceTimeBy(1L)
                runCurrent()
                emissions.last() shouldBe (30_000L to LocalTime.of(10, 21))
                emissions.size shouldBe 3
            }
        }
    }
})

// -------------------------------------------------------------------------------------------
// Private helpers (unique names to avoid clashes with other test files in this package)
// -------------------------------------------------------------------------------------------

/** Fake [BeepPlayer] that records when and how it was asked to beep. */
private class PlatformRecordingBeepPlayer(private val clock: () -> Long) : BeepPlayer {
    val shiftBeepTimes = mutableListOf<Long>()
    val lowEnergyCounts = mutableListOf<Int>()
    var releaseCount = 0
        private set

    override fun playShiftBeep() {
        shiftBeepTimes += clock()
    }

    override fun playLowEnergyBeeps(count: Int) {
        lowEnergyCounts += count
    }

    override fun release() {
        releaseCount++
    }
}

private fun platformFrame(rpm: Int = 3_000, fuel: Int = 50): TelemetryFrame =
    TelemetryFrame(spd = 40, rpm = rpm, fuel = fuel, left = 0, right = 0, hb = 0)

/** One scheduler step that only concerns the shift beep. */
private fun BeepScheduler.platformShiftStep(
    nowMillis: Long,
    active: Boolean = true,
    enabled: Boolean = true,
): BeepDecision = evaluate(
    nowMillis = nowMillis,
    shiftActive = active,
    shiftBeepEnabled = enabled,
    lowEnergyRisingEdge = false,
    lowEnergyBeepEnabled = false,
)

/** One scheduler step that only concerns the low-energy beeps. */
private fun BeepScheduler.platformLowEnergyStep(
    nowMillis: Long,
    risingEdge: Boolean,
    enabled: Boolean,
): BeepDecision = evaluate(
    nowMillis = nowMillis,
    shiftActive = false,
    shiftBeepEnabled = false,
    lowEnergyRisingEdge = risingEdge,
    lowEnergyBeepEnabled = enabled,
)

/** Virtual time of this [TestScope] in nanoseconds. */
private fun TestScope.platformVirtualNanos(): Long = testScheduler.currentTime * 1_000_000L

/**
 * Collects [MinuteTicker.ticks] in the background scope (cancelled when the test ends) and
 * records each emission together with the virtual time in milliseconds.
 */
private fun TestScope.platformCollectTicks(
    now: () -> LocalTime,
    resync: MutableSharedFlow<Unit>? = null,
): List<Pair<Long, LocalTime>> {
    val emissions = mutableListOf<Pair<Long, LocalTime>>()
    val ticks = if (resync == null) MinuteTicker.ticks(now) else MinuteTicker.ticks(now, resync)
    backgroundScope.launch {
        ticks.collect { emissions += testScheduler.currentTime to it }
    }
    return emissions
}
