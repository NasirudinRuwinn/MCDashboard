package com.nsr.evdashboard.data.ble

/** One-shot user-facing events emitted by [BleManager]. [message] is shown as-is. */
sealed class BleEvent(val message: String) {

    /** Requirement 22.4: the telemetry service or characteristic is missing on the device. */
    data object ServiceNotFound : BleEvent("Layanan telemetri tidak ditemukan")

    /** Requirement 22.6: ask the user to turn Bluetooth on. */
    data object BluetoothDisabled : BleEvent("Bluetooth mati. Nyalakan Bluetooth untuk terhubung ke ESP32.")

    /** The phone has no Bluetooth adapter; only Simulation_Mode can be used. */
    data object BluetoothUnsupported : BleEvent("HP ini tidak mendukung Bluetooth")

    /** Requirement 22.1 / 27.7: BLE runtime permissions are not granted. */
    data object PermissionMissing : BleEvent("Izin Bluetooth belum diberikan")

    /** The system reported a scan error; scanning is retried after the pause. */
    data class ScanFailed(val errorCode: Int) : BleEvent("Pemindaian BLE gagal (kode $errorCode)")
}
