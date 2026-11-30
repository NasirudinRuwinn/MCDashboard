package com.nsr.evdashboard
package com.nsr.evdashboard

import android.util.Log
import com.nsr.evdashboard.data.sensor.MotionSensorService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Wraps a [MotionSensorService] so [calibrate] also works while the dashboard has stopped the
 * sensors (Requirement 19.3).
 *
 * Settings_Screen is a separate navigation destination, so the dashboard's ON_STOP has already
 * called [stop] when the user presses "Kalibrasi" there. The wrapped service ignores [calibrate]
 * until it has a reading, so calibration would silently do nothing. This wrapper:
 *
 * - forwards [start] / [stop] from the dashboard and remembers whether the dashboard wants the
 *   sensors running;
 * - on [calibrate] while the sensors run, calibrates immediately;
 * - otherwise starts the sensors, waits for the first new reading (at most
 *   [firstReadingTimeoutMillis]), calibrates, and stops the sensors again unless the dashboard
 *   started them in the meantime.
 *
 * A dashboard [stop] during a temporary calibration run is deferred until the run finishes, so
 * the two users of the sensors never cut each other off.
 *
 * All methods must be called on the main thread, as required by the wrapped service;
 * [mainScope] must use `Dispatchers.Main.immediate` so the temporary run starts and observes the
 * sensor flow without missing the first reading.
 */
class OnDemandMotionSensorService(
    private val delegate: MotionSensorService,
    private val mainScope: CoroutineScope,
    private val firstReadingTimeoutMillis: Long = FIRST_READING_TIMEOUT_MILLIS,
) : MotionSensorService by delegate {

    /** `true` between the dashboard's [start] and [stop]. */
    private var startedByOwner = false

    /** Temporary sensor run for a calibration requested while stopped. */
    private var calibrationJob: Job? = null

    override fun start() {
        startedByOwner = true
        delegate.start()
    }

    override fun stop() {
        startedByOwner = false
        // A running calibration stops the sensors itself when it finishes.
        if (calibrationJob?.isActive != true) delegate.stop()
    }

    override fun calibrate() {
        if (!delegate.sensorsAvailable) return
        if (startedByOwner) {
            delegate.calibrate()
            return
        }
        if (calibrationJob?.isActive == true) return // Already calibrating.
        calibrationJob = mainScope.launch {
            try {
                delegate.start()
                // drop(1) skips the value left over from the previous run; the next value is the
                // first reading after start(), so the filter has an angle to calibrate against.
                val reading = withTimeoutOrNull(firstReadingTimeoutMillis) {
                    delegate.motion.drop(1).first()
                }
                if (reading != null) {
                    delegate.calibrate()
                } else {
                    Log.w(TAG, "No motion reading within $firstReadingTimeoutMillis ms; calibration skipped")
                }
            } finally {
                if (!startedByOwner) delegate.stop()
            }
        }
    }

    companion object {
        /** Sensors report at about 50 Hz, so a first reading normally arrives within 100 ms. */
        const val FIRST_READING_TIMEOUT_MILLIS: Long = 2_000L

        private const val TAG = "OnDemandMotionSensor"
    }
}
