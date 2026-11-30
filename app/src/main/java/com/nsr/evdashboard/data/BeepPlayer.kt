package com.nsr.evdashboard.data

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.util.Log

/** Plays alert beeps. Abstracted so [AlertManager] can be tested with a fake. */
interface BeepPlayer {
    /** Plays one short Shift_Alert beep. */
    fun playShiftBeep()

    /** Plays [count] Low_Energy_Alert beeps in sequence. Does nothing when [count] <= 0. */
    fun playLowEnergyBeeps(count: Int)

    /** Stops pending beeps and frees audio resources. Later calls to play methods are ignored. */
    fun release()
}

/**
 * [BeepPlayer] backed by [ToneGenerator].
 *
 * All [ToneGenerator] access happens on the main looper, so the play methods may be called from
 * any thread. The generator is created lazily on the first beep; if the platform refuses to
 * create one (the constructor throws [RuntimeException] when audio resources are exhausted),
 * the beep is skipped and creation is retried on the next beep.
 *
 * A new tone stops the tone currently playing, so a shift beep that lands inside a low-energy
 * sequence cuts that single tone short.
 */
class ToneGeneratorBeepPlayer(
    private val streamType: Int = AudioManager.STREAM_NOTIFICATION,
    private val volume: Int = DEFAULT_VOLUME,
) : BeepPlayer {

    private val handler = Handler(Looper.getMainLooper())

    // Only touched on the main looper.
    private var toneGenerator: ToneGenerator? = null

    @Volatile
    private var released = false

    override fun playShiftBeep() {
        if (released) return
        handler.post { startTone(SHIFT_TONE, SHIFT_TONE_MILLIS) }
    }

    override fun playLowEnergyBeeps(count: Int) {
        if (released || count <= 0) return
        repeat(count) { index ->
            handler.postDelayed(
                { startTone(LOW_ENERGY_TONE, LOW_ENERGY_TONE_MILLIS) },
                index * LOW_ENERGY_SPACING_MILLIS,
            )
        }
    }

    override fun release() {
        if (released) return
        released = true
        // Drops pending beeps posted by this handler only.
        handler.removeCallbacksAndMessages(null)
        handler.post {
            toneGenerator?.let { generator ->
                try {
                    generator.stopTone()
                    generator.release()
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Failed to release ToneGenerator", e)
                }
            }
            toneGenerator = null
        }
    }

    private fun startTone(toneType: Int, durationMillis: Int) {
        if (released) return
        val generator = obtainGenerator() ?: return
        try {
            if (!generator.startTone(toneType, durationMillis)) {
                Log.w(TAG, "ToneGenerator refused tone $toneType")
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "ToneGenerator failed; recreating on next beep", e)
            try {
                generator.release()
            } catch (ignored: RuntimeException) {
                // Already unusable; nothing more to free.
            }
            toneGenerator = null
        }
    }

    private fun obtainGenerator(): ToneGenerator? {
        toneGenerator?.let { return it }
        return try {
            ToneGenerator(streamType, volume).also { toneGenerator = it }
        } catch (e: RuntimeException) {
            Log.w(TAG, "ToneGenerator unavailable; beep skipped", e)
            null
        }
    }

    private companion object {
        const val TAG = "BeepPlayer"
        const val DEFAULT_VOLUME = 80 // ToneGenerator range 0..100
        const val SHIFT_TONE = ToneGenerator.TONE_PROP_BEEP
        const val SHIFT_TONE_MILLIS = 150
        const val LOW_ENERGY_TONE = ToneGenerator.TONE_PROP_BEEP
        const val LOW_ENERGY_TONE_MILLIS = 200
        const val LOW_ENERGY_SPACING_MILLIS = 400L
    }
}
