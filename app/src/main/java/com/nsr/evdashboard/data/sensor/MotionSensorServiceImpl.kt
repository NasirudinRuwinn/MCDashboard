package com.nsr.evdashboard.data.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.Surface
import com.nsr.evdashboard.data.storage.SettingsStore
import com.nsr.evdashboard.domain.model.MotionReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * [MotionSensorService] backed by `TYPE_ACCELEROMETER` + `TYPE_GYROSCOPE` at
 * [SensorManager.SENSOR_DELAY_GAME] (about 50 Hz, Requirement 19.1).
 *
 * The lean angle comes from [LeanAngleFilter] (complementary filter, gyro-driven, drift-corrected
 * by the accelerometer). Sensor vectors are remapped to screen coordinates using the current
 * display rotation, so the phone can be mounted in portrait or landscape with the screen facing
 * the rider. See `LeanAngleMath.kt` for the assumed mount and sign conventions.
 *
 * Known limitation: without vehicle speed, a long steady corner slowly decays toward the
 * accelerometer angle only when the accelerometer magnitude is close to 1 g; corner samples
 * (magnitude ≈ g / cos(lean)) are excluded, so the gyro carries the angle through the turn.
 *
 * [start] and [stop] must be called on the main thread. Sensor and display callbacks are
 * delivered on the main looper. The calibration offset is read from and saved to
 * [SettingsStore] in [scope].
 */
class MotionSensorServiceImpl(
    private val sensorManager: SensorManager?,
    private val displayManager: DisplayManager?,
    private val settingsStore: SettingsStore,
    private val scope: CoroutineScope,
    private val samplingPeriodUs: Int = SensorManager.SENSOR_DELAY_GAME,
) : MotionSensorService {

    constructor(context: Context, settingsStore: SettingsStore, scope: CoroutineScope) : this(
        sensorManager = context.applicationContext.getSystemService(SensorManager::class.java),
        displayManager = context.applicationContext.getSystemService(DisplayManager::class.java),
        settingsStore = settingsStore,
        scope = scope,
    )

    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val mainHandler = Handler(Looper.getMainLooper())

    override val sensorsAvailable: Boolean
        get() = accelerometer != null && gyroscope != null

    private val _motion = MutableStateFlow(MotionReading(0f, 0f, 0f))
    override val motion: StateFlow<MotionReading> = _motion.asStateFlow()

    private val _maxLean = MutableStateFlow(LeanExtremes())
    override val maxLean: StateFlow<LeanExtremes> = _maxLean.asStateFlow()

    /** Guards [filter], [offsetDeg] and [rotation]. */
    private val lock = Any()
    private val filter = LeanAngleFilter()
    private var offsetDeg = 0f
    private var rotation = Surface.ROTATION_0

    private var started = false
    private var offsetJob: Job? = null

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            if (event == null) return
            val values = event.values ?: return
            if (values.size < 3) return
            when (event.sensor?.type) {
                Sensor.TYPE_ACCELEROMETER -> onAccelerometer(values, event.timestamp)
                Sensor.TYPE_GYROSCOPE -> onGyroscope(values, event.timestamp)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) refreshRotation()
        }
    }

    override fun start() {
        if (started) return
        val manager = sensorManager ?: return
        val accel = accelerometer ?: return
        val gyro = gyroscope ?: return

        synchronized(lock) {
            filter.reset()
            rotation = currentRotation()
        }
        offsetJob = scope.launch {
            settingsStore.settings
                .map { it.leanCalibrationOffset }
                .distinctUntilChanged()
                .catch { e -> Log.w(TAG, "Cannot read lean calibration offset", e) }
                .collect { value ->
                    synchronized(lock) { offsetDeg = if (value.isFinite()) value else 0f }
                }
        }
        displayManager?.registerDisplayListener(displayListener, mainHandler)

        val accelOk = manager.registerListener(sensorListener, accel, samplingPeriodUs, mainHandler)
        val gyroOk = manager.registerListener(sensorListener, gyro, samplingPeriodUs, mainHandler)
        started = true
        if (!accelOk || !gyroOk) {
            Log.w(TAG, "Sensor registration failed (accelerometer=$accelOk, gyroscope=$gyroOk)")
            stop()
        }
    }

    override fun stop() {
        if (!started) return
        started = false
        sensorManager?.unregisterListener(sensorListener)
        displayManager?.unregisterDisplayListener(displayListener)
        offsetJob?.cancel()
        offsetJob = null
        synchronized(lock) { filter.reset() }
    }

    override fun calibrate() {
        val newOffset = synchronized(lock) {
            val raw = filter.rawLeanDeg ?: return
            offsetDeg = raw
            raw
        }
        scope.launch {
            try {
                settingsStore.setLeanCalibrationOffset(newOffset)
            } catch (e: IOException) {
                Log.e(TAG, "Failed to save lean calibration offset", e)
            }
        }
    }

    override fun resetMax() {
        _maxLean.value = LeanExtremes()
    }

    private fun onAccelerometer(values: FloatArray, timestampNanos: Long) {
        synchronized(lock) {
            filter.onAccelerometer(toScreen(values), timestampNanos)
        }
    }

    private fun onGyroscope(values: FloatArray, timestampNanos: Long) {
        val reading = synchronized(lock) {
            val raw = filter.onGyroscope(toScreen(values), timestampNanos) ?: return
            val accel = filter.lastAccel ?: return
            val gravity = filter.gravity ?: accel
            val trueLean = LeanAngleMath.calibratedLeanUnclampedDeg(raw, offsetDeg)
            val g = LeanAngleMath.gForce(accel, gravity, trueLean)
            MotionReading(
                leanAngleDeg = LeanAngleMath.clampLean(trueLean),
                gLat = g.lateral,
                gLong = g.longitudinal,
            )
        }
        _motion.value = reading
        _maxLean.update { LeanAngleMath.updateExtremes(it, reading.leanAngleDeg) }
    }

    /** Must be called while holding [lock]. */
    private fun toScreen(values: FloatArray): Vec3 =
        LeanAngleMath.remapToScreen(Vec3(values[0], values[1], values[2]), rotation)

    private fun refreshRotation() {
        val newRotation = currentRotation()
        synchronized(lock) {
            if (newRotation != rotation) {
                rotation = newRotation
                // Axes changed meaning; re-seed from the next samples instead of jumping.
                filter.reset()
            }
        }
    }

    private fun currentRotation(): Int =
        displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0

    private companion object {
        const val TAG = "MotionSensorService"
    }
}
