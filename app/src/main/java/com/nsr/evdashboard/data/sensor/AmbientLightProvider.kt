package com.nsr.evdashboard.data.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * One ambient light reading.
 *
 * @property timestampMillis monotonic timestamp in milliseconds (sensor event time), suitable for
 *   `LightLevelDebouncer.update`.
 * @property lux ambient light level in lux.
 */
data class LightSample(val timestampMillis: Long, val lux: Float)

/** Ambient light sensor used by the LIGHT_SENSOR Day/Night source (Requirements 11.4, 11.5). */
interface AmbientLightProvider {
    /** `false` when the phone has no `Sensor.TYPE_LIGHT`; Theme_Manager then falls back to TIME. */
    val available: Boolean

    /**
     * Light readings while collected. The sensor listener is registered on collection and
     * unregistered when collection stops. Empty (completes at once) when [available] is `false`.
     *
     * `TYPE_LIGHT` is an on-change sensor: a new sample arrives only when the level changes.
     */
    val samples: Flow<LightSample>
}

/** [AmbientLightProvider] backed by [SensorManager] and `Sensor.TYPE_LIGHT`. */
class AndroidAmbientLightProvider(
    private val sensorManager: SensorManager?,
    private val samplingPeriodUs: Int = SensorManager.SENSOR_DELAY_NORMAL,
) : AmbientLightProvider {

    constructor(context: Context) : this(
        context.applicationContext.getSystemService(SensorManager::class.java),
    )

    private val lightSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)

    override val available: Boolean
        get() = lightSensor != null

    override val samples: Flow<LightSample> = run {
        val manager = sensorManager
        val sensor = lightSensor
        if (manager == null || sensor == null) {
            emptyFlow<LightSample>()
        } else {
            callbackFlow<LightSample> {
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent?) {
                        if (event == null) return
                        val values = event.values ?: return
                        if (values.isEmpty()) return
                        trySend(LightSample(event.timestamp / NANOS_PER_MILLI, values[0]))
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                val registered = manager.registerListener(listener, sensor, samplingPeriodUs)
                if (!registered) close()
                awaitClose { manager.unregisterListener(listener) }
            }
        }
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
