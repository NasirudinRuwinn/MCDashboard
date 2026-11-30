package com.nsr.evdashboard.data.ble

import java.util.UUID

/** BLE identifiers of the ESP32 telemetry peripheral (Requirement 22, 29.4). */
object BleConstants {
    const val DEVICE_NAME: String = "BeatDigital_ESP32"
    val SERVICE_UUID: UUID = UUID.fromString("4fafc201-1fb5-459e-8fcc-c5c9c331914b")
    val CHARACTERISTIC_UUID: UUID = UUID.fromString("beb5483e-36e1-4688-b7f5-ea07361b26a8")

    /** Client Characteristic Configuration Descriptor, written to enable notifications. */
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    /** MTU requested after the GATT connection is established (Requirement 22.3). */
    const val REQUESTED_MTU: Int = 185
}

/**
 * Thin abstraction over the Android BLE stack (scanner, GATT client and the
 * Bluetooth adapter state broadcast), so [BleManager] can be tested with a fake.
 *
 * Contract:
 * - Methods return `false` (or a failure result) instead of throwing, including
 *   when a runtime permission is missing (`SecurityException`).
 * - Asynchronous results are delivered as [BleGattEvent]s to the [Listener] set with
 *   [setListener]. Events may arrive on any thread.
 * - The adapter handles at most one scan and one GATT connection at a time.
 */
interface BleGattAdapter {

    fun interface Listener {
        fun onEvent(event: BleGattEvent)
    }

    /**
     * Sets the receiver of [BleGattEvent]s. A non-null listener also starts observing
     * the Bluetooth adapter on/off state; `null` stops observing and drops later events.
     */
    fun setListener(listener: Listener?)

    /** True when the phone has a Bluetooth adapter. */
    val isBluetoothSupported: Boolean

    /** True when the Bluetooth adapter is currently on. */
    val isBluetoothEnabled: Boolean

    /**
     * True when the runtime permissions needed to scan and connect are granted
     * (API 31+: BLUETOOTH_SCAN and BLUETOOTH_CONNECT; API 30 and lower: ACCESS_FINE_LOCATION).
     */
    fun hasRequiredPermissions(): Boolean

    /**
     * Starts a BLE scan matching the device [deviceName] OR advertising [serviceUuid].
     * Matches are reported as [BleGattEvent.DeviceFound], failures as [BleGattEvent.ScanFailed].
     * Returns false when the scan could not be started.
     */
    fun startScan(deviceName: String, serviceUuid: UUID): Boolean

    fun stopScan()

    /**
     * Opens a GATT connection to [address]. The result arrives as
     * [BleGattEvent.Connected] or [BleGattEvent.Disconnected].
     * Returns false when the connection attempt could not be started.
     */
    fun connect(address: String): Boolean

    /** Requests [mtu]. The result arrives as [BleGattEvent.MtuChanged]. */
    fun requestMtu(mtu: Int): Boolean

    /** Starts service discovery. The result arrives as [BleGattEvent.ServicesDiscovered]. */
    fun discoverServices(): Boolean

    /**
     * Looks up [characteristicUuid] in [serviceUuid] on the discovered services, enables
     * local notifications and writes the [cccdUuid] descriptor. When
     * [NotificationSetupResult.WRITE_PENDING] is returned, the descriptor write result
     * arrives as [BleGattEvent.NotificationsEnabled].
     */
    fun enableNotifications(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        cccdUuid: UUID,
    ): NotificationSetupResult

    /** Requests a disconnect of the current GATT connection, if any. */
    fun disconnect()

    /** Releases the current GATT client, if any. No further events arrive for it. */
    fun close()
}

enum class NotificationSetupResult {
    /** CCCD write started; wait for [BleGattEvent.NotificationsEnabled]. */
    WRITE_PENDING,

    /** Notifications enabled without a descriptor write (characteristic has no CCCD). */
    ENABLED,
    SERVICE_NOT_FOUND,
    CHARACTERISTIC_NOT_FOUND,
    FAILED,
}

/** Asynchronous results from [BleGattAdapter]. */
sealed interface BleGattEvent {
    data class DeviceFound(val address: String, val name: String?) : BleGattEvent
    data class ScanFailed(val errorCode: Int) : BleGattEvent

    /** GATT link established (connection state CONNECTED with GATT_SUCCESS). */
    data object Connected : BleGattEvent

    /** GATT link lost or connection attempt failed; [status] is the GATT status code. */
    data class Disconnected(val status: Int) : BleGattEvent

    data class MtuChanged(val mtu: Int, val success: Boolean) : BleGattEvent
    data class ServicesDiscovered(val success: Boolean) : BleGattEvent
    data class NotificationsEnabled(val success: Boolean) : BleGattEvent

    /** Raw notification bytes of the telemetry characteristic (a copy owned by the receiver). */
    class CharacteristicChanged(val value: ByteArray) : BleGattEvent

    data class BluetoothStateChanged(val enabled: Boolean) : BleGattEvent
}
