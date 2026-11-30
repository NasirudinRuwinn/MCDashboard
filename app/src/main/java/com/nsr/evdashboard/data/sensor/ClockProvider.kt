package com.nsr.evdashboard.data.sensor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * Source of the phone's wall-clock time for the Clock_Widget and the TIME Day/Night rule
 * (Requirements 6.1, 6.2, 6.3).
 */
interface ClockProvider {
    /**
     * Current local time truncated to the minute. Emits immediately on collection, then again
     * right after every minute boundary. Consecutive equal values are not emitted.
     */
    val time: Flow<LocalTime>

    /** Whether the phone is set to 24-hour format. Read on each access so changes are seen. */
    val is24Hour: Boolean
}

/**
 * Pure scheduling helpers for minute-boundary emission. Kept free of Android types so they can
 * be tested on the JVM with virtual time (task 10.7).
 */
object MinuteTicker {

    private const val NANOS_PER_MILLI = 1_000_000L
    private const val NANOS_PER_MINUTE = 60_000_000_000L

    /**
     * Milliseconds to wait from [now] until the start of the next minute, rounded up so the wait
     * never ends before the boundary.
     *
     * Result is in `1..60_000`. Exactly on a boundary (`hh:mm:00.000000000`) returns `60_000`.
     */
    fun millisUntilNextMinute(now: LocalTime): Long {
        val nanosIntoMinute = now.second * 1_000_000_000L + now.nano
        val remainingNanos = NANOS_PER_MINUTE - nanosIntoMinute // 1..60e9
        return (remainingNanos + NANOS_PER_MILLI - 1) / NANOS_PER_MILLI
    }

    /**
     * Flow of [now] truncated to the minute. Emits on collection, then delays until the next
     * minute boundary and emits again, forever.
     *
     * Whenever [resync] emits (for example when the user changes the system time or time zone),
     * the loop restarts: the current time is emitted at once and the next delay is recomputed.
     *
     * @param now wall-clock source; inject a virtual-time based lambda in tests.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun ticks(
        now: () -> LocalTime,
        resync: Flow<Unit> = emptyFlow(),
    ): Flow<LocalTime> =
        resync
            .onStart { emit(Unit) }
            .flatMapLatest { tickLoop(now) }
            .distinctUntilChanged()

    private fun tickLoop(now: () -> LocalTime): Flow<LocalTime> = flow {
        while (true) {
            emit(now().truncatedTo(ChronoUnit.MINUTES))
            // Re-read the clock after emit: a slow collector must not push the next tick late.
            // If the delay wakes marginally early, the same minute is emitted again, dropped by
            // distinctUntilChanged, and the next delay is only a few milliseconds.
            delay(millisUntilNextMinute(now()))
        }
    }
}

/**
 * [ClockProvider] backed by the phone's system clock and 12/24-hour setting.
 *
 * @param now wall-clock source; defaults to [LocalTime.now] in the current default zone, read on
 *   every call so time-zone changes are picked up.
 */
class SystemClockProvider(
    context: Context,
    private val now: () -> LocalTime = { LocalTime.now() },
) : ClockProvider {

    private val appContext: Context = context.applicationContext

    override val time: Flow<LocalTime> = MinuteTicker.ticks(now, systemTimeChanges(appContext))

    override val is24Hour: Boolean
        get() = DateFormat.is24HourFormat(appContext)

    private companion object {
        /** Emits when the system time, time zone, or 12/24-hour preference is changed. */
        fun systemTimeChanges(context: Context): Flow<Unit> = callbackFlow {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    trySend(Unit)
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            // System broadcasts are still delivered to a non-exported receiver.
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            awaitClose {
                try {
                    context.unregisterReceiver(receiver)
                } catch (e: IllegalArgumentException) {
                    // Already unregistered.
                }
            }
        }
    }
}
