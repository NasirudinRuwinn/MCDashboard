package com.nsr.evdashboard.data

import android.os.SystemClock
import com.nsr.evdashboard.domain.logic.AlertEvaluator
import com.nsr.evdashboard.domain.model.SettingsState
import com.nsr.evdashboard.domain.model.TelemetryFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Current alert flags shown by the dashboard. */
data class AlertState(
    /** Shift_Alert: blink RPM_Bar_Meter and screen edge at 4 Hz (Requirement 15.1). */
    val shiftAlert: Boolean = false,
    /** Low_Energy_Alert: blink Energy_Indicator in warning color at 1 Hz (Requirement 16.2). */
    val lowEnergyAlert: Boolean = false,
)

/**
 * Manages Shift_Alert and Low_Energy_Alert (Requirement 15, 16).
 *
 * Call [update] for every new telemetry frame. Alert states follow the hysteresis rules in
 * [AlertEvaluator]; beep timing is decided by [BeepScheduler] and played through [beepPlayer].
 *
 * When no telemetry is available (Data_Source NONE), call [clear] instead of feeding
 * `TelemetryFrame.ZERO`, otherwise its `fuel = 0` would raise Low_Energy_Alert.
 *
 * The blink frequencies (4 Hz, 1 Hz) are rendered by the UI components from [state].
 */
class AlertManager(
    private val beepPlayer: BeepPlayer,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val scheduler: BeepScheduler = BeepScheduler(),
) {
    private val lock = Any()

    private val _state = MutableStateFlow(AlertState())
    val state: StateFlow<AlertState> = _state.asStateFlow()

    /**
     * Evaluates [frame] against the thresholds in [settings], updates [state], plays any due
     * beeps, and returns the new state.
     */
    fun update(frame: TelemetryFrame, settings: SettingsState): AlertState {
        val (next, decision) = synchronized(lock) {
            val previous = _state.value
            val nextState = AlertState(
                shiftAlert = AlertEvaluator.nextShiftAlert(
                    active = previous.shiftAlert,
                    rpm = frame.rpm,
                    shiftRpm = settings.shiftRpm,
                ),
                lowEnergyAlert = AlertEvaluator.nextLowEnergyAlert(
                    active = previous.lowEnergyAlert,
                    fuel = frame.fuel,
                    threshold = settings.lowEnergyThreshold,
                ),
            )
            val beeps = scheduler.evaluate(
                nowMillis = clock(),
                shiftActive = nextState.shiftAlert,
                shiftBeepEnabled = settings.beepShiftAlert,
                lowEnergyRisingEdge = !previous.lowEnergyAlert && nextState.lowEnergyAlert,
                lowEnergyBeepEnabled = settings.beepLowEnergy,
            )
            _state.value = nextState
            nextState to beeps
        }
        play(decision)
        return next
    }

    /**
     * Turns both alerts off without beeping, e.g. when Data_Source becomes NONE. A later
     * [update] that raises Low_Energy_Alert again counts as a new inactive → active transition.
     * The shift beep spacing is kept, so beeps stay at least 2 seconds apart.
     */
    fun clear() {
        synchronized(lock) {
            _state.value = AlertState()
        }
    }

    /** Clears the alerts and releases the [beepPlayer]. */
    fun release() {
        clear()
        beepPlayer.release()
    }

    private fun play(decision: BeepDecision) {
        if (decision.isSilent) return
        if (decision.shiftBeep) beepPlayer.playShiftBeep()
        if (decision.lowEnergyBeeps > 0) beepPlayer.playLowEnergyBeeps(decision.lowEnergyBeeps)
    }
}
