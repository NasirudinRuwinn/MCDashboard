@file:OptIn(ExperimentalCoroutinesApi::class)

package com.nsr.evdashboard.data.ble

import com.nsr.evdashboard.domain.model.ConnectionState
import com.nsr.evdashboard.domain.model.TelemetryFrame
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.UUID

/**
 * Integration tests of [BleManager] against a recording fake [BleGattAdapter], driven with
 * virtual time from kotlinx-coroutines-test.
 *
 * Every test runs inside [runTest]; the manager's input loop and timers live in
 * `TestScope.backgroundScope`. BleManager handles inputs on a coroutine, so each pushed fake
 * event or public call is followed by `runCurrent()` before asserting.
 *
 * Note on virtual time: `advanceTimeBy(n)` runs tasks scheduled strictly before
 * `currentTime + n`; the following `runCurrent()` runs a timer due exactly at the new time.
 *
 * Requirements: 22.2, 22.3, 22.4, 22.5, 23.1, 23.2, 23.3, 25.6.
 */
class BleManagerTest : FunSpec({

    // ---------------------------------------------------------------------------------------
    // Requirement 22.2, 22.3: scan -> connect -> MTU -> discover -> notify
    // ---------------------------------------------------------------------------------------

    test("start scans with name and service filter, then connects, requests MTU 185 and subscribes") {
        runTest {
            val h = BleManagerTestHarness(this)

            h.manager.start()
            h.settle()
            h.state shouldBe ConnectionState.SCANNING
            h.gatt.scanRequests shouldContainExactly listOf(BleConstants.DEVICE_NAME to BleConstants.SERVICE_UUID)

            h.push(BleGattEvent.DeviceFound(DEVICE_ADDRESS, BleConstants.DEVICE_NAME))
            h.state shouldBe ConnectionState.CONNECTING
            h.gatt.calls shouldContainExactly listOf(
                "setListener(attached)",
                "startScan",
                "stopScan",
                "connect($DEVICE_ADDRESS)",
            )

            h.push(BleGattEvent.Connected)
            h.gatt.calls.last() shouldBe "requestMtu(${BleConstants.REQUESTED_MTU})"
            h.state shouldBe ConnectionState.CONNECTING

            h.push(BleGattEvent.MtuChanged(BleConstants.REQUESTED_MTU, success = true))
            h.gatt.calls.last() shouldBe "discoverServices"

            h.push(BleGattEvent.ServicesDiscovered(success = true))
            h.gatt.calls.last() shouldBe "enableNotifications"
            h.gatt.notificationRequests shouldContainExactly listOf(
                Triple(BleConstants.SERVICE_UUID, BleConstants.CHARACTERISTIC_UUID, BleConstants.CCCD_UUID),
            )
            // CONNECTED only after the CCCD write succeeds.
            h.state shouldBe ConnectionState.CONNECTING

            h.push(BleGattEvent.NotificationsEnabled(success = true))
            h.state shouldBe ConnectionState.CONNECTED
            h.gatt.calls shouldContainExactly listOf(
                "setListener(attached)",
                "startScan",
                "stopScan",
                "connect($DEVICE_ADDRESS)",
                "requestMtu(185)",
                "discoverServices",
                "enableNotifications",
            )

            // The scan timeout was cancelled on discovery: nothing restarts the scan later.
            h.advance(60_000)
            h.state shouldBe ConnectionState.CONNECTED
            h.gatt.count("startScan") shouldBe 1
            h.events.shouldBeEmpty()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Requirement 24 / 25.6 through BleManager: fragments, frames and corrupt packet counter
    // ---------------------------------------------------------------------------------------

    test("notification bytes split across chunks produce one frame on frames") {
        runTest {
            val h = BleManagerTestHarness(this)
            h.connectFully()
            val bytes = VALID_PAYLOAD.encodeToByteArray()

            h.push(BleGattEvent.CharacteristicChanged(bytes.copyOfRange(0, 20)))
            h.frames.shouldBeEmpty()

            h.push(BleGattEvent.CharacteristicChanged(bytes.copyOfRange(20, 41)))
            h.frames.shouldBeEmpty()

            h.push(BleGattEvent.CharacteristicChanged(bytes.copyOfRange(41, bytes.size)))
            h.frames shouldContainExactly listOf(VALID_FRAME)
            h.manager.corruptPacketCount.value shouldBe 0
        }
    }

    test("invalid JSON increments corruptPacketCount and emits no frame; later valid frames still arrive") {
        runTest {
            val h = BleManagerTestHarness(this)
            h.connectFully()

            h.push(BleGattEvent.CharacteristicChanged("""{"spd":"fast"}""".encodeToByteArray()))
            h.manager.corruptPacketCount.value shouldBe 1
            h.frames.shouldBeEmpty()

            h.push(BleGattEvent.CharacteristicChanged("""{"spd":42,,}""".encodeToByteArray()))
            h.manager.corruptPacketCount.value shouldBe 2
            h.frames.shouldBeEmpty()

            h.push(BleGattEvent.CharacteristicChanged(VALID_PAYLOAD.encodeToByteArray()))
            h.frames shouldContainExactly listOf(VALID_FRAME)
            h.manager.corruptPacketCount.value shouldBe 2
            h.state shouldBe ConnectionState.CONNECTED
        }
    }

    // ---------------------------------------------------------------------------------------
    // Requirement 22.5: scan timeout 10 s, pause 5 s, scan again
    // ---------------------------------------------------------------------------------------

    test("scan stops after 10 s without a device and restarts after a 5 s pause") {
        runTest {
            val h = BleManagerTestHarness(this)
            h.manager.start()
            h.settle()
            h.gatt.count("startScan") shouldBe 1

            h.advance(9_999)
            h.gatt.count("stopScan") shouldBe 0

            h.advance(1) // t = 10 s
            h.gatt.count("stopScan") shouldBe 1
            h.gatt.count("startScan") shouldBe 1
            h.state shouldBe ConnectionState.SCANNING

            h.advance(4_999)
            h.gatt.count("startScan") shouldBe 1

            h.advance(1) // t = 15 s
            h.gatt.count("startScan") shouldBe 2
            h.state shouldBe ConnectionState.SCANNING

            // The next window behaves the same: stop at t = 25 s, scan again at t = 30 s.
            h.advance(10_000)
            h.gatt.count("stopScan") shouldBe 2
            h.advance(5_000)
            h.gatt.count("startScan") shouldBe 3
            h.gatt.count("connect") shouldBe 0
        }
    }

    // ---------------------------------------------------------------------------------------
    // Requirement 22.4: service or characteristic missing
    // ---------------------------------------------------------------------------------------

    listOf(
        NotificationSetupResult.SERVICE_NOT_FOUND,
        NotificationSetupResult.CHARACTERISTIC_NOT_FOUND,
    ).forEach { missing ->
        test("$missing disconnects, emits 'Layanan telemetri tidak ditemukan' and does not retry") {
            runTest {
                val h = BleManagerTestHarness(this)
                h.gatt.notificationResult = missing

                h.manager.start()
                h.settle()
                h.push(BleGattEvent.DeviceFound(DEVICE_ADDRESS, BleConstants.DEVICE_NAME))
                h.completeHandshake()

                h.gatt.calls.takeLast(3) shouldContainExactly listOf("enableNotifications", "disconnect", "close")
                h.events shouldContainExactly listOf<BleEvent>(BleEvent.ServiceNotFound)
                h.events.single().message shouldBe "Layanan telemetri tidak ditemukan"
                h.state shouldBe ConnectionState.DISCONNECTED

                h.advance(120_000)
                h.state shouldBe ConnectionState.DISCONNECTED
                h.gatt.count("connect") shouldBe 1
                h.gatt.count("startScan") shouldBe 1
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Requirement 23.1, 23.2: auto-reconnect backoff
    // ---------------------------------------------------------------------------------------

    test("unexpected disconnects reconnect after 1, 2, 4, 8, 16, 30 and 30 seconds") {
        runTest {
            val h = BleManagerTestHarness(this)
            h.connectFully()

            h.push(BleGattEvent.Disconnected(status = 8))
            h.state shouldBe ConnectionState.RECONNECTING
            h.gatt.calls.takeLast(2) shouldContainExactly listOf("disconnect", "close")

            listOf(1, 2, 4, 8, 16, 30, 30).forEachIndexed { attempt, delaySeconds ->
                withClue("attempt ${attempt + 1}, expected delay $delaySeconds s") {
                    val connectsBefore = h.gatt.count("connect")

                    h.advance(delaySeconds * 1_000L - 1)
                    h.gatt.count("connect") shouldBe connectsBefore
                    h.state shouldBe ConnectionState.RECONNECTING

                    h.advance(1)
                    h.gatt.count("connect") shouldBe connectsBefore + 1
                    h.gatt.calls.last() shouldBe "connect($DEVICE_ADDRESS)"
                    h.state shouldBe ConnectionState.RECONNECTING

                    // The attempt fails.
                    h.push(BleGattEvent.Disconnected(status = 133))
                    h.state shouldBe ConnectionState.RECONNECTING
                }
            }
            // Reconnect uses the known address directly instead of scanning.
            h.gatt.count("startScan") shouldBe 1
        }
    }

    test("a successful reconnect sets CONNECTED and resets the next delay to 1 second") {
        runTest {
            val h = BleManagerTestHarness(this)
            h.connectFully()

            // Two failed attempts: delays 1 s and 2 s are used up.
            h.push(BleGattEvent.Disconnected(status = 8))
            h.advance(1_000)
            h.push(BleGattEvent.Disconnected(status = 133))
            h.advance(2_000)
            h.gatt.count("connect") shouldBe 3
            h.state shouldBe ConnectionState.RECONNECTING

            h.completeHandshake()
            h.state shouldBe ConnectionState.CONNECTED

            h.push(BleGattEvent.Disconnected(status = 8))
            h.state shouldBe ConnectionState.RECONNECTING
            h.advance(999)
            h.gatt.count("connect") shouldBe 3
            h.advance(1)
            h.gatt.count("connect") shouldBe 4
        }
    }

    // ---------------------------------------------------------------------------------------
    // Requirement 23.3: manual disconnect stops auto-reconnect until connect()
    // ---------------------------------------------------------------------------------------

    test("disconnect while connected closes GATT, sets DISCONNECTED and never reconnects until connect()") {
        runTest {
            val h = BleManagerTestHarness(this)
            h.connectFully()

            h.manager.disconnect()
            h.settle()
            h.state shouldBe ConnectionState.DISCONNECTED
            h.gatt.calls.takeLast(2) shouldContainExactly listOf("disconnect", "close")

            // A late link-loss callback must not start a reconnect.
            h.push(BleGattEvent.Disconnected(status = 0))
            h.advance(120_000)
            h.state shouldBe ConnectionState.DISCONNECTED
            h.gatt.count("connect") shouldBe 1
            h.gatt.count("startScan") shouldBe 1

            h.manager.connect()
            h.settle()
            h.state shouldBe ConnectionState.SCANNING
            h.gatt.count("startScan") shouldBe 2
        }
    }

    test("disconnect during a pending reconnect cancels it, also across stop() and start()") {
        runTest {
            val h = BleManagerTestHarness(this)
            h.connectFully()

            h.push(BleGattEvent.Disconnected(status = 8))
            h.state shouldBe ConnectionState.RECONNECTING

            h.manager.disconnect()
            h.settle()
            h.state shouldBe ConnectionState.DISCONNECTED

            h.advance(60_000)
            h.gatt.count("connect") shouldBe 1
            h.state shouldBe ConnectionState.DISCONNECTED

            // Going to the background and back does not resume scanning after a user disconnect.
            h.manager.stop()
            h.manager.start()
            h.settle()
            h.state shouldBe ConnectionState.DISCONNECTED
            h.advance(60_000)
            h.gatt.count("startScan") shouldBe 1
            h.gatt.count("connect") shouldBe 1

            h.manager.connect()
            h.settle()
            h.state shouldBe ConnectionState.SCANNING
            h.gatt.count("startScan") shouldBe 2
        }
    }
})

private const val DEVICE_ADDRESS = "24:6F:28:AA:BB:CC"
private const val VALID_PAYLOAD = """{"spd":42,"rpm":6200,"fuel":78,"left":0,"right":1,"hb":0}"""
private val VALID_FRAME = TelemetryFrame(spd = 42, rpm = 6200, fuel = 78, left = 0, right = 1, hb = 0)

/**
 * Wires a [BleManager] to a [RecordingBleGattAdapter] inside a [TestScope] and collects
 * [BleManager.frames] and [BleManager.events] (both have no replay, so collectors subscribe
 * in `init` before any test input).
 */
private class BleManagerTestHarness(private val testScope: TestScope) {
    val gatt = RecordingBleGattAdapter()
    val manager = BleManager(gatt, testScope.backgroundScope)
    val frames = mutableListOf<TelemetryFrame>()
    val events = mutableListOf<BleEvent>()

    val state: ConnectionState get() = manager.connectionState.value

    init {
        testScope.backgroundScope.launch { manager.frames.collect { frames += it } }
        testScope.backgroundScope.launch { manager.events.collect { events += it } }
        settle()
    }

    /** Runs everything due at the current virtual time (input loop, collectors, timers). */
    fun settle() = testScope.runCurrent()

    /** Delivers [event] as the adapter would, then lets the manager handle it. */
    fun push(event: BleGattEvent) {
        gatt.emit(event)
        settle()
    }

    /** Advances virtual time by [millis] and runs tasks due at the new time. */
    fun advance(millis: Long) {
        testScope.advanceTimeBy(millis)
        settle()
    }

    /** GATT connected -> MTU -> services -> CCCD write succeeded. */
    fun completeHandshake() {
        push(BleGattEvent.Connected)
        push(BleGattEvent.MtuChanged(BleConstants.REQUESTED_MTU, success = true))
        push(BleGattEvent.ServicesDiscovered(success = true))
        if (gatt.notificationResult == NotificationSetupResult.WRITE_PENDING) {
            push(BleGattEvent.NotificationsEnabled(success = true))
        }
    }

    /** start() -> device found -> handshake, ending in CONNECTED. */
    fun connectFully() {
        manager.start()
        settle()
        push(BleGattEvent.DeviceFound(DEVICE_ADDRESS, BleConstants.DEVICE_NAME))
        completeHandshake()
        check(state == ConnectionState.CONNECTED) { "Expected CONNECTED but was $state" }
    }
}

/**
 * Fake [BleGattAdapter]: records every call in [calls] (in order), returns configurable
 * results and forwards test-pushed events to the listener set by [BleManager].
 */
private class RecordingBleGattAdapter : BleGattAdapter {
    private var listener: BleGattAdapter.Listener? = null

    val calls = mutableListOf<String>()
    val scanRequests = mutableListOf<Pair<String, UUID>>()
    val notificationRequests = mutableListOf<Triple<UUID, UUID, UUID>>()

    override var isBluetoothSupported: Boolean = true
    override var isBluetoothEnabled: Boolean = true
    var permissionsGranted: Boolean = true
    var notificationResult: NotificationSetupResult = NotificationSetupResult.WRITE_PENDING

    /** Number of recorded calls whose name (text before '(') equals [name]. */
    fun count(name: String): Int = calls.count { it.substringBefore('(') == name }

    fun emit(event: BleGattEvent) {
        val target = checkNotNull(listener) { "No listener attached; cannot deliver $event" }
        target.onEvent(event)
    }

    override fun setListener(listener: BleGattAdapter.Listener?) {
        this.listener = listener
        calls += if (listener == null) "setListener(null)" else "setListener(attached)"
    }

    override fun hasRequiredPermissions(): Boolean = permissionsGranted

    override fun startScan(deviceName: String, serviceUuid: UUID): Boolean {
        calls += "startScan"
        scanRequests += deviceName to serviceUuid
        return true
    }

    override fun stopScan() {
        calls += "stopScan"
    }

    override fun connect(address: String): Boolean {
        calls += "connect($address)"
        return true
    }

    override fun requestMtu(mtu: Int): Boolean {
        calls += "requestMtu($mtu)"
        return true
    }

    override fun discoverServices(): Boolean {
        calls += "discoverServices"
        return true
    }

    override fun enableNotifications(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        cccdUuid: UUID,
    ): NotificationSetupResult {
        calls += "enableNotifications"
        notificationRequests += Triple(serviceUuid, characteristicUuid, cccdUuid)
        return notificationResult
    }

    override fun disconnect() {
        calls += "disconnect"
    }

    override fun close() {
        calls += "close"
    }
}
