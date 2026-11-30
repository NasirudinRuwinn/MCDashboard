package com.nsr.evdashboard.data.simulation

import com.nsr.evdashboard.domain.model.TelemetryFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.roundToInt

/**
 * Produces synthetic [TelemetryFrame]s for Simulation_Mode (Requirement 21.5, 21.6).
 *
 * All signal shapes are computed by the pure function [frameAt], which maps a
 * simulated time and a seed to one frame:
 * - Speed follows a repeating cycle: accelerate 0 → 120 km/h, cruise, decelerate
 *   back to 0, then stand still.
 * - RPM is proportional to speed ([RPM_PER_KMH] rpm per km/h).
 * - Left and right turn signals blink in alternating windows (never both at once),
 *   and the high beam switches on and off on its own cycle.
 * - Fuel drops gradually from 100 % to 0 % and then jumps back to 100 %.
 *
 * Every periodic signal uses floor-modulo on the time, so any `Long` time
 * (negative values and `Long.MAX_VALUE` included) and any seed produce a frame
 * whose fields are inside the valid [TelemetryFrame] ranges. The seed only shifts
 * the phase of each signal.
 *
 * @param seed phase seed passed to [frameAt] by [frames].
 * @param intervalMillis delay between emitted frames, 1..100 ms (≥ 10 Hz).
 */
class SimulationEngine(
    private val seed: Long = 0L,
    private val intervalMillis: Long = DEFAULT_INTERVAL_MILLIS,
) {
    init {
        require(intervalMillis in 1L..MAX_INTERVAL_MILLIS) {
            "intervalMillis must be in 1..$MAX_INTERVAL_MILLIS, was $intervalMillis"
        }
    }

    /**
     * Cold flow that emits a frame immediately and then every [intervalMillis].
     *
     * Simulated time advances by [intervalMillis] per frame, so output is
     * deterministic for a given seed and works with virtual time in tests.
     * Collection never completes on its own; cancel the collecting coroutine to stop.
     */
    fun frames(): Flow<TelemetryFrame> = flow {
        var tMillis = 0L
        while (true) {
            emit(frameAt(tMillis, seed))
            delay(intervalMillis)
            tMillis += intervalMillis
        }
    }

    companion object {
        /** Default frame interval: 50 ms (20 Hz). */
        const val DEFAULT_INTERVAL_MILLIS: Long = 50L

        /** Longest allowed frame interval: 100 ms (10 Hz, Requirement 21.5). */
        const val MAX_INTERVAL_MILLIS: Long = 100L

        /** Peak simulated speed in km/h. */
        const val MAX_SPEED_KMH: Int = 120

        /** RPM per km/h; 120 km/h gives 9600 rpm. */
        const val RPM_PER_KMH: Int = 80

        // Speed cycle (ms): accelerate, cruise, decelerate, stand still.
        private const val ACCEL_END = 14_000L
        private const val CRUISE_END = 20_000L
        private const val DECEL_END = 32_000L
        const val SPEED_PERIOD_MILLIS: Long = 36_000L

        // Turn signals: left window, pause, right window, pause.
        const val TURN_PERIOD_MILLIS: Long = 24_000L
        private const val TURN_WINDOW_MILLIS = 6_000L
        private const val BLINK_PERIOD_MILLIS = 700L
        private const val BLINK_ON_MILLIS = 350L

        // High beam: on for the first part of each cycle.
        const val HIGH_BEAM_PERIOD_MILLIS: Long = 20_000L
        private const val HIGH_BEAM_ON_MILLIS = 8_000L

        /** Time for fuel to drop from 100 % to 0 % before resetting to 100 %. */
        const val FUEL_PERIOD_MILLIS: Long = 180_000L

        private const val SALT_SPEED = 0x1L
        private const val SALT_TURN = 0x2L
        private const val SALT_HIGH_BEAM = 0x3L
        private const val SALT_FUEL = 0x4L

        /**
         * Pure function: returns the simulated frame at [tMillis] for [seed].
         * The result is always within the valid [TelemetryFrame] ranges.
         */
        fun frameAt(tMillis: Long, seed: Long): TelemetryFrame {
            val spd = speedAt(phase(tMillis, seed, SALT_SPEED, SPEED_PERIOD_MILLIS))
                .coerceIn(TelemetryFrame.SPD)
            val rpm = (spd * RPM_PER_KMH).coerceIn(TelemetryFrame.RPM)

            val turnPhase = phase(tMillis, seed, SALT_TURN, TURN_PERIOD_MILLIS)
            val blinkOn = turnPhase.mod(BLINK_PERIOD_MILLIS) < BLINK_ON_MILLIS
            val leftWindow = turnPhase < TURN_WINDOW_MILLIS
            val rightWindow = turnPhase >= 2 * TURN_WINDOW_MILLIS &&
                turnPhase < 3 * TURN_WINDOW_MILLIS
            val left = if (leftWindow && blinkOn) 1 else 0
            val right = if (rightWindow && blinkOn) 1 else 0

            val hbPhase = phase(tMillis, seed, SALT_HIGH_BEAM, HIGH_BEAM_PERIOD_MILLIS)
            val hb = if (hbPhase < HIGH_BEAM_ON_MILLIS) 1 else 0

            val fuelPhase = phase(tMillis, seed, SALT_FUEL, FUEL_PERIOD_MILLIS)
            // fuelPhase in [0, FUEL_PERIOD) → used in [0, 100], so fuel in [0, 100].
            val used = (fuelPhase * 101L / FUEL_PERIOD_MILLIS).toInt()
            val fuel = (100 - used).coerceIn(TelemetryFrame.FUEL)

            return TelemetryFrame(
                spd = spd,
                rpm = rpm,
                fuel = fuel,
                left = left.coerceIn(TelemetryFrame.BOOL),
                right = right.coerceIn(TelemetryFrame.BOOL),
                hb = hb.coerceIn(TelemetryFrame.BOOL),
            )
        }

        /** Speed in km/h for a phase in [0, SPEED_PERIOD_MILLIS). */
        private fun speedAt(p: Long): Int {
            val fraction = when {
                p < ACCEL_END -> smoothStep(p.toDouble() / ACCEL_END)
                p < CRUISE_END -> 1.0
                p < DECEL_END -> 1.0 - smoothStep((p - CRUISE_END).toDouble() / (DECEL_END - CRUISE_END))
                else -> 0.0
            }
            return (fraction * MAX_SPEED_KMH).roundToInt().coerceIn(0, MAX_SPEED_KMH)
        }

        /** Smooth ease-in/ease-out curve on [0, 1]. */
        private fun smoothStep(x: Double): Double {
            val c = x.coerceIn(0.0, 1.0)
            return c * c * (3.0 - 2.0 * c)
        }

        /**
         * Phase of [tMillis] within [period], shifted by a seed-derived offset.
         * Always in [0, period) for any time and seed; no overflow because both
         * terms are below [period] before the final modulo.
         */
        private fun phase(tMillis: Long, seed: Long, salt: Long, period: Long): Long {
            val offset = mix(seed, salt).mod(period)
            return (tMillis.mod(period) + offset).mod(period)
        }

        /** Spreads seed bits so each signal gets a different phase offset. */
        private fun mix(seed: Long, salt: Long): Long {
            var z = seed + salt * -0x61c8864680b583ebL // 0x9E3779B97F4A7C15
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L // 0xBF58476D1CE4E5B9
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L // 0x94D049BB133111EB
            return z xor (z ushr 31)
        }
    }
}
