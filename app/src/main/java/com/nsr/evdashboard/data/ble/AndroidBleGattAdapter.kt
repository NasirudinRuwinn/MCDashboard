package com.nsr.evdashboard.data.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import java.util.UUID

/**
 * [BleGattAdapter] backed by the Android Bluetooth LE APIs (API 26+).
 *
 * Every call that needs a runtime permission first checks it ([canScan] / [canConnect]) and
 * also catches `SecurityException`, so a missing or revoked permission becomes a `false` or
 * [NotificationSetupResult.FAILED] result instead of a crash. `@SuppressLint("MissingPermission")`
 * is only placed on methods that perform that check.
 *
 * GATT callbacks from a previous, already closed connection are ignored by comparing the
 * callback's `BluetoothGatt` with the current one.
 */
class AndroidBleGattAdapter(context: Context) : BleGattAdapter {

    private val appContext: Context = context.applicationContext
    private val bluetoothAdapter: BluetoothAdapter? =
        appContext.getSystemService(BluetoothManager::class.java)?.adapter

    @Volatile private var listener: BleGattAdapter.Listener? = null
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var notifyCharacteristicUuid: UUID? = null
    @Volatile private var pendingCccdUuid: UUID? = null
    private var receiverRegistered = false

    override val isBluetoothSupported: Boolean
        get() = bluetoothAdapter != null

    override val isBluetoothEnabled: Boolean
        get() = try {
            bluetoothAdapter?.isEnabled == true
        } catch (e: SecurityException) {
            false
        }

    override fun setListener(listener: BleGattAdapter.Listener?) {
        this.listener = listener
        if (listener != null) registerStateReceiver() else unregisterStateReceiver()
    }

    override fun hasRequiredPermissions(): Boolean = canScan() && canConnect()

    // ---- Scan -----------------------------------------------------------------------------

    @SuppressLint("MissingPermission") // canScan() checked below.
    override fun startScan(deviceName: String, serviceUuid: UUID): Boolean {
        if (!canScan()) return false
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return false // null while Bluetooth is off
        // Filters in one list are OR-ed: match by advertised name or by service UUID.
        val filters = listOf(
            ScanFilter.Builder().setDeviceName(deviceName).build(),
            ScanFilter.Builder().setServiceUuid(ParcelUuid(serviceUuid)).build(),
        )
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        return try {
            scanner.startScan(filters, settings, scanCallback)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "startScan: permission missing", e)
            false
        } catch (e: IllegalStateException) {
            Log.w(TAG, "startScan: Bluetooth not ready", e)
            false
        }
    }

    @SuppressLint("MissingPermission") // canScan() checked below.
    override fun stopScan() {
        if (!canScan()) return
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return
        try {
            scanner.stopScan(scanCallback)
        } catch (e: SecurityException) {
            Log.w(TAG, "stopScan: permission missing", e)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "stopScan: Bluetooth not ready", e)
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            reportScanResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.firstOrNull()?.let { reportScanResult(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            emit(BleGattEvent.ScanFailed(errorCode))
        }
    }

    private fun reportScanResult(result: ScanResult) {
        // scanRecord.deviceName avoids BluetoothDevice.getName(), which needs BLUETOOTH_CONNECT.
        emit(BleGattEvent.DeviceFound(result.device.address, result.scanRecord?.deviceName))
    }

    // ---- GATT -----------------------------------------------------------------------------

    @SuppressLint("MissingPermission") // canConnect() checked below.
    override fun connect(address: String): Boolean {
        if (!canConnect()) return false
        val btAdapter = bluetoothAdapter ?: return false
        close()
        return try {
            val device = btAdapter.getRemoteDevice(address)
            val newGatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            gatt = newGatt
            newGatt != null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "connect: invalid address $address", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "connect: permission missing", e)
            false
        }
    }

    @SuppressLint("MissingPermission") // canConnect() checked below.
    override fun requestMtu(mtu: Int): Boolean {
        if (!canConnect()) return false
        val current = gatt ?: return false
        return try {
            current.requestMtu(mtu)
        } catch (e: SecurityException) {
            Log.w(TAG, "requestMtu: permission missing", e)
            false
        }
    }

    @SuppressLint("MissingPermission") // canConnect() checked below.
    override fun discoverServices(): Boolean {
        if (!canConnect()) return false
        val current = gatt ?: return false
        return try {
            current.discoverServices()
        } catch (e: SecurityException) {
            Log.w(TAG, "discoverServices: permission missing", e)
            false
        }
    }

    @SuppressLint("MissingPermission") // canConnect() checked below.
    override fun enableNotifications(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        cccdUuid: UUID,
    ): NotificationSetupResult {
        if (!canConnect()) return NotificationSetupResult.FAILED
        val current = gatt ?: return NotificationSetupResult.FAILED
        val service = current.getService(serviceUuid)
            ?: return NotificationSetupResult.SERVICE_NOT_FOUND
        val characteristic = service.getCharacteristic(characteristicUuid)
            ?: return NotificationSetupResult.CHARACTERISTIC_NOT_FOUND

        return try {
            notifyCharacteristicUuid = characteristicUuid
            if (!current.setCharacteristicNotification(characteristic, true)) {
                return NotificationSetupResult.FAILED
            }
            val descriptor = characteristic.getDescriptor(cccdUuid)
                ?: return NotificationSetupResult.ENABLED
            val value = if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else {
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            }
            pendingCccdUuid = cccdUuid
            if (writeDescriptor(current, descriptor, value)) {
                NotificationSetupResult.WRITE_PENDING
            } else {
                NotificationSetupResult.FAILED
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "enableNotifications: permission missing", e)
            NotificationSetupResult.FAILED
        }
    }

    /** Caller ([enableNotifications]) has checked [canConnect]. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeDescriptor(
        target: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            target.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        } else {
            descriptor.setValue(value)
            target.writeDescriptor(descriptor)
        }

    @SuppressLint("MissingPermission") // canConnect() checked below.
    override fun disconnect() {
        if (!canConnect()) return
        try {
            gatt?.disconnect()
        } catch (e: SecurityException) {
            Log.w(TAG, "disconnect: permission missing", e)
        }
    }

    @SuppressLint("MissingPermission") // canConnect() checked below.
    override fun close() {
        val current = gatt ?: return
        gatt = null
        pendingCccdUuid = null
        if (!canConnect()) return
        try {
            current.close()
        } catch (e: SecurityException) {
            Log.w(TAG, "close: permission missing", e)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) return
            when {
                newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS ->
                    emit(BleGattEvent.Connected)
                newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS ->
                    emit(BleGattEvent.Disconnected(status))
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (g !== gatt) return
            emit(BleGattEvent.MtuChanged(mtu, status == BluetoothGatt.GATT_SUCCESS))
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            emit(BleGattEvent.ServicesDiscovered(status == BluetoothGatt.GATT_SUCCESS))
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (g !== gatt || descriptor.uuid != pendingCccdUuid) return
            pendingCccdUuid = null
            emit(BleGattEvent.NotificationsEnabled(status == BluetoothGatt.GATT_SUCCESS))
        }

        // API 33+: value is passed directly and is safe from concurrent modification.
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            deliverNotification(g, characteristic, value)
        }

        // API 32 and lower: read the value from the characteristic.
        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return // Handled by the overload above.
            val value = characteristic.value ?: return
            deliverNotification(g, characteristic, value)
        }
    }

    private fun deliverNotification(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        if (g !== gatt || characteristic.uuid != notifyCharacteristicUuid) return
        emit(BleGattEvent.CharacteristicChanged(value.copyOf()))
    }

    // ---- Bluetooth on/off -----------------------------------------------------------------

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_ON -> emit(BleGattEvent.BluetoothStateChanged(enabled = true))
                BluetoothAdapter.STATE_TURNING_OFF,
                BluetoothAdapter.STATE_OFF -> emit(BleGattEvent.BluetoothStateChanged(enabled = false))
            }
        }
    }

    @Synchronized
    private fun registerStateReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // System broadcasts are still delivered to a non-exported receiver.
            appContext.registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            appContext.registerReceiver(stateReceiver, filter)
        }
        receiverRegistered = true
    }

    @Synchronized
    private fun unregisterStateReceiver() {
        if (!receiverRegistered) return
        try {
            appContext.unregisterReceiver(stateReceiver)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "State receiver was not registered", e)
        }
        receiverRegistered = false
    }

    // ---- Helpers --------------------------------------------------------------------------

    private fun emit(event: BleGattEvent) {
        listener?.onEvent(event)
    }

    /** API 31+: BLUETOOTH_SCAN. API 30 and lower: ACCESS_FINE_LOCATION is required for scan results. */
    private fun canScan(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            isGranted(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            isGranted(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    /** API 31+: BLUETOOTH_CONNECT. API 30 and lower: BLUETOOTH is an install-time permission. */
    private fun canConnect(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || isGranted(Manifest.permission.BLUETOOTH_CONNECT)

    private fun isGranted(permission: String): Boolean =
        appContext.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val TAG = "AndroidBleGattAdapter"
    }
}
