package com.nsr.evdashboard.data.ble

import android.util.Log
import com.nsr.evdashboard.data.parser.TelemetryParser
import com.nsr.evdashboard.data.parser.TelemetryParserImpl
import com.nsr.evdashboard.domain.logic.BackoffPolicy
import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.ParseResult
import com.nsr.evdashboard.domain.model.TelemetryFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Scans for, connects to and receives telemetry from the ESP32 (Requirement 22, 25.6).
 *
 * Flow while started:
 * 1. Scan for [BleConstants.DEVICE_NAME] or [BleConstants.SERVICE_UUID] (22.1). If nothing is
 *    found within [scanTimeoutMillis] (10 s), stop, wait [scanPauseMillis] (5 s) and scan
 *    again (22.5). [connectionState] stays SCANNING during the pause.
 * 2. On a match, stop scanning and open a GATT connection (22.2), state CONNECTING.
 * 3. Request MTU 185, discover services, enable notifications on
 *    [BleConstants.CHARACTERISTIC_UUID] and write its CCCD (22.3). State becomes CONNECTED
 *    once the CCCD write succeeds. If the service or characteristic is missing, disconnect and
 *    emit [BleEvent.ServiceNotFound] (22.4).
 * 4. Notification bytes go through [FrameAssembler] then [TelemetryParser]. Valid frames are
 *    emitted on [frames]; parser errors and assembler overflows increment
 *    [corruptPacketCount] (25.6).
 *
 * Auto-reconnect (Requirement 23.1, 23.2): when a connection fails or drops without a user
 * request, the state becomes RECONNECTING and, after `BackoffPolicy.delaySeconds(attempt)`
 * (1, 2, 4, 8, 16, 30, 30, ... s), a direct GATT connection to the last device is opened. Each
 * failed attempt moves to the next delay. If the address is unknown or the direct connection
 * cannot even be started, the manager falls back to the normal scan cycle. A successful
 * subscription sets CONNECTED and resets the backoff to 1 s.
 *
 * Manual disconnect (Requirement 23.3): [disconnect] closes the link, cancels any pending
 * reconnect or scan timer, sets DISCONNECTED and disables automatic scanning and reconnecting
 * (also across [stop]/[start] and Bluetooth on/off) until [connect] is called.
 *
 * Bluetooth turned off sets DISCONNECTED and emits [BleEvent.BluetoothDisabled] (22.6) without
 * scheduling reconnects; turning it back on while started restarts scanning. [stop] stops
 * scanning, cancels pending timers and closes GATT (22.7).
 *
 * Threading: every input (public commands, adapter callbacks, timers) is queued on one channel
 * and handled sequentially by a single coroutine in [scope], so no locking is needed and the
 * non-thread-safe [FrameAssembler] is only touched from that coroutine. Public methods are
 * non-blocking and may be called from any thread. In tests, pass a `TestScope.backgroundScope`
 * so the never-ending input loop does not keep `runTest` waiting, and drive time with the test
 * scheduler.
 */
class BleManager(
    private val adapter: BleGattAdapter,
    private val scope: CoroutineScope,
    private val parser: TelemetryParser = TelemetryParserImpl(),
    private val assembler: FrameAssembler = FrameAssembler(),
    private val scanTimeoutMillis: Long = SCAN_TIMEOUT_MILLIS,
    private val scanPauseMillis: Long = SCAN_PAUSE_MILLIS,
) {

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)

    /** Current BLE connection state (Requirement 22.8). */
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _frames = MutableSharedFlow<TelemetryFrame>(
        extraBufferCapacity = FRAME_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Valid telemetry frames received from the ESP32, in arrival order. */
    val frames: SharedFlow<TelemetryFrame> = _frames.asSharedFlow()

    private val _corruptPacketCount = MutableStateFlow(0)

    /** Parser errors plus assembler buffer overflows since this manager was created. */
    val corruptPacketCount: StateFlow<Int> = _corruptPacketCount.asStateFlow()

    private val _events = MutableSharedFlow<BleEvent>(
        extraBufferCapacity = EVENT_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** One-shot user-facing messages (no replay; collect while the UI is visible). */
    val events: SharedFlow<BleEvent> = _events.asSharedFlow()

    private val _bluetoothEnabled = MutableStateFlow(adapter.isBluetoothEnabled)

    /**
     * Last known Bluetooth adapter on/off state. Lets the UI keep showing the
     * "turn Bluetooth on" prompt (Requirement 22.6) after the one-shot event.
     */
    val bluetoothEnabled: StateFlow<Boolean> = _bluetoothEnabled.asStateFlow()

    private val inbox = Channel<Input>(Channel.UNLIMITED)
    private val gattListener = BleGattAdapter.Listener { event -> inbox.trySend(Input.Gatt(event)) }

    // State below is only accessed from the input loop coroutine.
    private var phase = Phase.STOPPED
    private var timerJob: Job? = null
    private var timerToken = 0
    private var lastFrame = TelemetryFrame.ZERO
    private var parserErrorCount = 0

    /** Address of the last device a connection was started to (used by auto-reconnect). */
    private var lastDeviceAddress: String? = null

    /** Index passed to [BackoffPolicy.delaySeconds] for the next reconnect delay. */
    private var reconnectAttempt = 0

    /** True after a user [disconnect]; blocks automatic scanning/reconnecting until [connect]. */
    private var userDisconnected = false

    init {
        scope.launch {
            for (input in inbox) {
                try {
                    handle(input)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Keep the loop alive; an adapter bug must not kill BLE handling for good.
                    Log.e(TAG, "Failed to handle $input", e)
                }
            }
        }
    }

    /**
     * Starts BLE when the app enters the foreground (Requirement 22.1). Calling it again while
     * idle (e.g. after permissions were granted or Bluetooth was enabled) retries the scan.
     * After a user [disconnect] it only attaches the listener and stays DISCONNECTED.
     */
    fun start() {
        inbox.trySend(Input.Start)
    }

    /** Stops scanning and closes GATT when the app goes to the background (Requirement 22.7). */
    fun stop() {
        inbox.trySend(Input.Stop)
    }

    /**
     * User "Connect" button: re-enables automatic scanning/reconnecting after [disconnect] and,
     * while started, connects now (scan, or an immediate attempt when a reconnect is pending).
     * While stopped it only re-enables; the next [start] begins scanning.
     */
    fun connect() {
        inbox.trySend(Input.Connect)
    }

    /**
     * User "Disconnect" button (Requirement 23.3): closes the connection, cancels a pending
     * reconnect, sets DISCONNECTED and keeps auto-reconnect off until [connect] is called.
     */
    fun disconnect() {
        inbox.trySend(Input.Disconnect)
    }

    private fun handle(input: Input) {
        when (input) {
            Input.Start -> handleStart()
            Input.Stop -> handleStop()
            Input.Connect -> handleConnect()
            Input.Disconnect -> handleDisconnect()
            is Input.Timer -> if (input.token == timerToken) handleTimer(input.kind)
            is Input.Gatt -> handleGattEvent(input.event)
        }
    }

    private fun handleStart() {
        when (phase) {
            Phase.STOPPED -> {
                adapter.setListener(gattListener)
                if (userDisconnected) goIdle() else beginScanCycle()
            }
            Phase.IDLE -> if (!userDisconnected) beginScanCycle()
            else -> Unit // Already scanning, waiting to reconnect or connected.
        }
    }

    private fun handleStop() {
        if (phase == Phase.STOPPED) return
        cancelTimer() // Also cancels a pending reconnect.
        releaseRadio()
        adapter.setListener(null)
        phase = Phase.STOPPED
        reconnectAttempt = 0
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    private fun handleConnect() {
        userDisconnected = false
        when (phase) {
            Phase.STOPPED -> Unit // Background: the next start() scans.
            Phase.IDLE -> beginScanCycle()
            Phase.SCAN_PAUSED -> {
                cancelTimer()
                beginScanCycle()
            }
            Phase.RECONNECT_WAIT -> {
                // Skip the remaining backoff delay and try right away.
                cancelTimer()
                reconnectAttempt = 0
                attemptReconnect()
            }
            else -> Unit // Already scanning, connecting or connected.
        }
    }

    private fun handleDisconnect() {
        userDisconnected = true
        if (phase == Phase.STOPPED) return
        cancelTimer() // Cancels a pending reconnect or scan timer.
        releaseRadio()
        goIdle()
    }

    private fun handleTimer(kind: TimerKind) {
        timerJob = null
        when (kind) {
            TimerKind.SCAN_TIMEOUT -> if (phase == Phase.SCANNING) pauseScan()
            TimerKind.SCAN_RESTART -> if (phase == Phase.SCAN_PAUSED) beginScanCycle()
            TimerKind.RECONNECT -> if (phase == Phase.RECONNECT_WAIT) attemptReconnect()
        }
    }

    private fun handleGattEvent(event: BleGattEvent) {
        when (event) {
            is BleGattEvent.DeviceFound -> onDeviceFound(event.address)
            is BleGattEvent.ScanFailed -> onScanFailed(event.errorCode)
            BleGattEvent.Connected -> onGattConnected()
            is BleGattEvent.MtuChanged -> if (phase == Phase.REQUESTING_MTU) discoverServices()
            is BleGattEvent.ServicesDiscovered -> onServicesDiscovered(event.success)
            is BleGattEvent.NotificationsEnabled -> onNotificationsEnabled(event.success)
            is BleGattEvent.CharacteristicChanged -> onNotification(event.value)
            is BleGattEvent.Disconnected -> if (phase.hasGatt) handleConnectionLost()
            is BleGattEvent.BluetoothStateChanged -> onBluetoothStateChanged(event.enabled)
        }
    }

    // ---- Scanning -------------------------------------------------------------------------

    /** Checks preconditions, then starts a scan; otherwise goes idle with a user message. */
    private fun beginScanCycle() {
        if (blockIfRadioUnavailable()) return
        startScan()
    }

    /**
     * Returns true (after emitting the reason and going idle) when BLE cannot be used now:
     * no adapter, missing permission or Bluetooth off.
     */
    private fun blockIfRadioUnavailable(): Boolean {
        val blocker = when {
            !adapter.isBluetoothSupported -> BleEvent.BluetoothUnsupported
            !adapter.hasRequiredPermissions() -> BleEvent.PermissionMissing
            !adapter.isBluetoothEnabled -> BleEvent.BluetoothDisabled
            else -> null
        }
        if (blocker == null) {
            _bluetoothEnabled.value = true
            return false
        }
        if (blocker == BleEvent.BluetoothDisabled) _bluetoothEnabled.value = false
        _events.tryEmit(blocker)
        goIdle()
        return true
    }

    private fun startScan() {
        phase = Phase.SCANNING
        _connectionState.value = ConnectionState.SCANNING
        if (adapter.startScan(BleConstants.DEVICE_NAME, BleConstants.SERVICE_UUID)) {
            schedule(TimerKind.SCAN_TIMEOUT, scanTimeoutMillis)
        } else {
            // Could not start (e.g. stack busy); retry after the normal pause.
            pauseScan()
        }
    }

    /** Requirement 22.5: stop the current scan and scan again after [scanPauseMillis]. */
    private fun pauseScan() {
        adapter.stopScan()
        phase = Phase.SCAN_PAUSED
        _connectionState.value = ConnectionState.SCANNING
        schedule(TimerKind.SCAN_RESTART, scanPauseMillis)
    }

    private fun onScanFailed(errorCode: Int) {
        if (phase != Phase.SCANNING) return
        _events.tryEmit(BleEvent.ScanFailed(errorCode))
        pauseScan()
    }

    private fun onDeviceFound(address: String) {
        if (phase != Phase.SCANNING) return // Late or duplicate scan result.
        cancelTimer()
        adapter.stopScan()
        connectTo(address, reconnecting = false)
    }

    // ---- Connection setup -----------------------------------------------------------------

    /**
     * Opens a GATT connection to [address]. During a [reconnecting] attempt the state stays
     * RECONNECTING until the subscription succeeds.
     */
    private fun connectTo(address: String, reconnecting: Boolean) {
        lastDeviceAddress = address
        assembler.reset()
        phase = Phase.CONNECTING
        _connectionState.value =
            if (reconnecting) ConnectionState.RECONNECTING else ConnectionState.CONNECTING
        if (adapter.connect(address)) return
        if (reconnecting) {
            // The direct connection could not even be started: look for the device again.
            closeGatt()
            startScan()
        } else {
            handleConnectionLost()
        }
    }

    private fun onGattConnected() {
        if (phase != Phase.CONNECTING) return
        phase = Phase.REQUESTING_MTU
        // A refused MTU request is not fatal: FrameAssembler handles any notification size.
        if (!adapter.requestMtu(BleConstants.REQUESTED_MTU)) discoverServices()
    }

    private fun discoverServices() {
        phase = Phase.DISCOVERING
        if (!adapter.discoverServices()) handleConnectionLost()
    }

    private fun onServicesDiscovered(success: Boolean) {
        if (phase != Phase.DISCOVERING) return
        if (!success) {
            handleConnectionLost()
            return
        }
        val result = adapter.enableNotifications(
            serviceUuid = BleConstants.SERVICE_UUID,
            characteristicUuid = BleConstants.CHARACTERISTIC_UUID,
            cccdUuid = BleConstants.CCCD_UUID,
        )
        when (result) {
            NotificationSetupResult.WRITE_PENDING -> phase = Phase.SUBSCRIBING
            NotificationSetupResult.ENABLED -> onSubscribed()
            NotificationSetupResult.SERVICE_NOT_FOUND,
            NotificationSetupResult.CHARACTERISTIC_NOT_FOUND -> onTelemetryServiceMissing()
            NotificationSetupResult.FAILED -> handleConnectionLost()
        }
    }

    private fun onNotificationsEnabled(success: Boolean) {
        if (phase != Phase.SUBSCRIBING) return
        if (success) onSubscribed() else handleConnectionLost()
    }

    /** Reached on every successful (re)connection; resets the backoff to 1 s (Requirement 23.2). */
    private fun onSubscribed() {
        phase = Phase.CONNECTED
        reconnectAttempt = 0
        _connectionState.value = ConnectionState.CONNECTED
    }

    /**
     * Requirement 22.4: wrong device or firmware. Disconnect and go idle without retrying, so
     * the app does not loop on the same device; [start] or a user Connect retries.
     */
    private fun onTelemetryServiceMissing() {
        closeGatt()
        _events.tryEmit(BleEvent.ServiceNotFound)
        goIdle()
    }

    /**
     * Single entry point for a connection that failed or dropped without a user request
     * (Requirement 23.1): close GATT, set RECONNECTING and schedule the next attempt.
     *
     * When Bluetooth is off (or turning off) no reconnect is scheduled; the manager goes idle
     * with [BleEvent.BluetoothDisabled] and scanning resumes when Bluetooth turns back on.
     */
    private fun handleConnectionLost() {
        closeGatt()
        if (!adapter.isBluetoothEnabled) {
            cancelTimer()
            // The later BluetoothStateChanged(false) is then ignored as "no change".
            _bluetoothEnabled.value = false
            _events.tryEmit(BleEvent.BluetoothDisabled)
            goIdle()
            return
        }
        if (userDisconnected) {
            goIdle() // Defensive: a user disconnect already left the connection phases.
            return
        }
        scheduleReconnect()
    }

    /** Waits `BackoffPolicy.delaySeconds(reconnectAttempt)` in state RECONNECTING. */
    private fun scheduleReconnect() {
        val delayMillis = BackoffPolicy.delaySeconds(reconnectAttempt) * MILLIS_PER_SECOND
        if (reconnectAttempt < Int.MAX_VALUE) reconnectAttempt++
        phase = Phase.RECONNECT_WAIT
        _connectionState.value = ConnectionState.RECONNECTING
        schedule(TimerKind.RECONNECT, delayMillis)
    }

    /**
     * Reconnect timer fired: connect directly to [lastDeviceAddress], or scan when it is unknown.
     * A failed attempt comes back through [handleConnectionLost] with the next backoff delay.
     */
    private fun attemptReconnect() {
        if (blockIfRadioUnavailable()) return
        val address = lastDeviceAddress
        if (address == null) {
            startScan()
        } else {
            connectTo(address, reconnecting = true)
        }
    }

    // ---- Notifications --------------------------------------------------------------------

    private fun onNotification(bytes: ByteArray) {
        // Notifications may arrive just before the CCCD write callback.
        if (phase != Phase.CONNECTED && phase != Phase.SUBSCRIBING) return
        for (json in assembler.append(bytes)) {
            when (val result = parser.parse(json, lastFrame)) {
                is ParseResult.Success -> {
                    lastFrame = result.frame
                    _frames.tryEmit(result.frame)
                }
                is ParseResult.Error -> {
                    parserErrorCount++
                    Log.w(TAG, "Corrupt telemetry packet (${result.kind}): ${result.message}")
                }
            }
        }
        _corruptPacketCount.value = parserErrorCount + assembler.corruptPacketCount
    }

    // ---- Bluetooth adapter state ----------------------------------------------------------

    private fun onBluetoothStateChanged(enabled: Boolean) {
        // TURNING_OFF and OFF both report "disabled"; react only to real changes.
        if (_bluetoothEnabled.value == enabled) return
        _bluetoothEnabled.value = enabled
        if (phase == Phase.STOPPED) return
        if (enabled) {
            if (phase == Phase.IDLE && !userDisconnected) beginScanCycle()
        } else {
            // Requirement 22.6. Cancelling the timer also drops a pending reconnect, so a
            // disabled adapter does not cause a reconnect loop.
            cancelTimer()
            releaseRadio()
            _events.tryEmit(BleEvent.BluetoothDisabled)
            goIdle()
        }
    }

    // ---- Helpers --------------------------------------------------------------------------

    /**
     * Started but not scanning or connected; waits for [start], [connect] or Bluetooth turning
     * on. Ends any reconnect sequence, so the next one starts again at 1 s.
     */
    private fun goIdle() {
        phase = Phase.IDLE
        reconnectAttempt = 0
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    /** Stops an active scan and closes an open GATT connection, depending on [phase]. */
    private fun releaseRadio() {
        when {
            phase == Phase.SCANNING -> adapter.stopScan()
            phase.hasGatt -> closeGatt()
        }
    }

    private fun closeGatt() {
        adapter.disconnect()
        adapter.close()
        assembler.reset()
    }

    private fun schedule(kind: TimerKind, delayMillis: Long) {
        cancelTimer()
        val token = ++timerToken
        timerJob = scope.launch {
            delay(delayMillis)
            inbox.send(Input.Timer(kind, token))
        }
    }

    /** Cancels the pending timer; bumping the token also discards an already queued firing. */
    private fun cancelTimer() {
        timerJob?.cancel()
        timerJob = null
        timerToken++
    }

    /** [hasGatt] is true for phases in which a GATT client is open. */
    private enum class Phase(val hasGatt: Boolean) {
        /** [stop] called or never started; listener detached. */
        STOPPED(false),

        /** Started, but blocked (no permission, Bluetooth off, service missing) or user disconnect. */
        IDLE(false),
        SCANNING(false),
        SCAN_PAUSED(false),

        /** Link lost; GATT closed and a [TimerKind.RECONNECT] timer is pending. */
        RECONNECT_WAIT(false),
        CONNECTING(true),
        REQUESTING_MTU(true),
        DISCOVERING(true),
        SUBSCRIBING(true),
        CONNECTED(true),
    }

    private enum class TimerKind { SCAN_TIMEOUT, SCAN_RESTART, RECONNECT }

    private sealed interface Input {
        data object Start : Input
        data object Stop : Input
        data object Connect : Input
        data object Disconnect : Input
        data class Timer(val kind: TimerKind, val token: Int) : Input
        data class Gatt(val event: BleGattEvent) : Input
    }

    companion object {
        /** Requirement 22.5: scan window before pausing. */
        const val SCAN_TIMEOUT_MILLIS: Long = 10_000

        /** Requirement 22.5: pause between scan windows. */
        const val SCAN_PAUSE_MILLIS: Long = 5_000

        private const val TAG = "BleManager"
        private const val MILLIS_PER_SECOND = 1_000L
        private const val FRAME_BUFFER_CAPACITY = 64
        private const val EVENT_BUFFER_CAPACITY = 16
    }
}
