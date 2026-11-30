# Implementation Plan: EV Motor Dashboard

## Overview

Rencana implementasi ini mengubah `design.md` menjadi langkah coding bertahap dalam Kotlin (Jetpack Compose + Material 3, DataStore Preferences, Kotest). Urutannya: setup proyek Gradle, logika domain murni beserta property test, adapter data (DataStore, simulasi, BLE, sensor, media, peta, izin), komponen UI dan tema, ViewModel dan layar, wiring di `AppContainer`/`MainActivity`, lalu README.

Konvensi path:

- Paket dasar `com.nsr.evdashboard` (dapat diganti saat setup proyek).
- `main/` berarti `app/src/main/java/com/nsr/evdashboard/`, `test/` berarti `app/src/test/java/com/nsr/evdashboard/`, `androidTest/` berarti `app/src/androidTest/java/com/nsr/evdashboard/`.
- Setiap property test memakai Kotest `checkAll(PropTestConfig(iterations = 100), ...)` dan diawali komentar `// Feature: ev-motor-dashboard, Property {number}: {property_text}`.
- Setiap property test ditulis di berkas test sendiri agar task dapat berjalan paralel tanpa konflik berkas.

## Tasks

- [x] 1. Setup proyek Gradle, struktur paket, dan manifest
  - Buat proyek Android single-module `app` dengan Gradle Kotlin DSL, version catalog `gradle/libs.versions.toml`, dan Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/*`)
  - Atur `minSdk = 26`, `targetSdk`/`compileSdk` = 34 atau lebih baru, Java/Kotlin JVM target 17, Compose BOM, Material 3, `lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`, `navigation-compose`, DataStore Preferences, `kotlinx-serialization-json`, `kotlinx-coroutines`, `maps-compose` + `play-services-location`, `material3-window-size-class`
  - Tambahkan dependensi test: Kotest (`kotest-runner-junit5`, `kotest-assertions-core`, `kotest-property`), `kotlinx-coroutines-test`, Compose UI test (`ui-test-junit4`), dan konfigurasi `useJUnitPlatform()` untuk unit test
  - Terapkan Secrets Gradle Plugin yang membaca `MAPS_API_KEY` dari `secrets.properties` (masuk `.gitignore`) dengan `local.defaults.properties` berisi nilai placeholder
  - Buat paket kosong `data/` (ble, parser, simulation, storage, sensor, media, map, permission), `domain/` (model, logic), `ui/` (screen, component, theme, layout)
  - Isi `AndroidManifest.xml`: `BLUETOOTH_SCAN` (dengan `usesPermissionFlags="neverForLocation"`) dan `BLUETOOTH_CONNECT`; `BLUETOOTH` dan `BLUETOOTH_ADMIN` dengan `maxSdkVersion="30"`; `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `INTERNET`, `ACCESS_NETWORK_STATE`; `<uses-feature android:name="android.hardware.bluetooth_le" android:required="false"/>`; meta-data API key Maps dari placeholder manifest; `MainActivity` dengan `android:configChanges="orientation|screenSize|screenLayout|keyboardHidden|smallestScreenSize"`
  - Tambahkan `.gitignore` untuk `local.properties`, `secrets.properties`, `build/`, `.gradle/`
  - _Requirements: 29.1, 29.2, 27.1, 27.2, 27.3, 27.4, 27.5, 9.8, 8.4_

- [x] 2. Model domain, parser, dan serializer telemetri
  - [x] 2.1 Buat model data domain
    - Buat `main/domain/model/` berisi `TelemetryFrame` (`@Serializable`, konstanta rentang `SPD`, `RPM`, `FUEL`, `BOOL`, `ZERO`), `TelemetryState`, `ConnectionState`, `DataSource`, `VehicleMode`, `RidingStyle`, `ServiceStatus`, `BuiltInTheme`, `ThemeVariant`, `DayNightSource`, `RidingInput`, `DayNightConfig`, `SettingsState`, `MotionReading`, `NowPlaying`, `ParseResult`, `ParseErrorKind`, `ValidationResult`
    - Tambahkan fungsi `VehicleMode.defaultRpmConfig()` yang mengembalikan RPM_Max/Redline_RPM/Shift_RPM bawaan (MANUAL_KARBU 12000/9500/9000, DIGITAL_EV 8000/7000/6500)
    - Tambahkan generator Kotest bersama di `test/testutil/Generators.kt` untuk `TelemetryFrame` valid, `SettingsState` valid, dan string JSON telemetri
    - _Requirements: 25.1, 12.4, 21.6, 28.3_

  - [x] 2.2 Implementasikan `TelemetryParser`
    - Buat `main/data/parser/TelemetryParserImpl.kt` dengan `parse(json, previous): ParseResult` yang tidak pernah melempar exception (bungkus seluruh proses dengan penanganan error internal)
    - Bedakan error `EMPTY`, `TRUNCATED`, `SYNTAX`, `WRONG_TYPE` (menyebut nama field), dan `OUT_OF_RANGE` (menyebut nama field)
    - Isi field yang tidak ada dari `previous`, abaikan field yang tidak dikenal
    - _Requirements: 25.1, 25.2, 25.3, 25.4, 25.5, 25.7_

  - [x] 2.3 Implementasikan `TelemetrySerializer`
    - Buat `main/data/parser/TelemetrySerializerImpl.kt` yang menghasilkan JSON ringkas `{"spd":..,"rpm":..,"fuel":..,"left":..,"right":..,"hb":..}` sesuai payload ESP32
    - _Requirements: 26.1_

  - [x] 2.4 Tulis property test round-trip serialize lalu parse
    - Berkas `test/data/parser/TelemetryRoundTripPropertyTest.kt`
    - **Property 1: Telemetry round-trip (serialize lalu parse adalah identitas)**
    - **Validates: Requirements 26.2, 25.1**

  - [x] 2.5 Tulis property test parse stabil melalui serialisasi
    - Berkas `test/data/parser/TelemetryReparsePropertyTest.kt`
    - **Property 2: Telemetry parse stabil melalui serialisasi**
    - **Validates: Requirements 26.3**

  - [x] 2.6 Tulis property test field hilang memakai nilai sebelumnya
    - Berkas `test/data/parser/TelemetryMissingFieldPropertyTest.kt`
    - **Property 3: Field hilang memakai nilai sebelumnya**
    - **Validates: Requirements 25.2**

  - [x] 2.7 Tulis property test field tak dikenal diabaikan
    - Berkas `test/data/parser/TelemetryUnknownFieldPropertyTest.kt`
    - **Property 4: Field tak dikenal diabaikan**
    - **Validates: Requirements 25.3**

  - [x] 2.8 Tulis property test parser tidak pernah melempar exception
    - Berkas `test/data/parser/TelemetryParserNoThrowPropertyTest.kt`, gunakan `Arb.string()` dan string JSON yang dimutasi/dipotong
    - **Property 5: Parser tidak pernah melempar exception**
    - **Validates: Requirements 25.7**

  - [x] 2.9 Tulis unit test kasus error parser
    - Berkas `test/data/parser/TelemetryParserTest.kt`: string kosong, JSON terpotong, sintaks salah, tipe salah per field, nilai di luar rentang per field (mis. `spd` 301, `rpm` -1, `left` 2), dan pastikan `kind`/`field` pada `ParseResult.Error` benar
    - _Requirements: 25.4, 25.5_

- [x] 3. Frame assembler BLE
  - [x] 3.1 Implementasikan `FrameAssembler`
    - Buat `main/data/ble/FrameAssembler.kt` dengan `append(chunk: ByteArray): List<String>` yang menyimpan buffer UTF-8, membuang karakter sebelum `{` pertama, menghitung keseimbangan kurung kurawal (memperhitungkan string ber-escape), dan mengeluarkan beberapa objek berurutan dari satu notifikasi
    - Kosongkan buffer dan tambah `corruptPacketCount` bila buffer melebihi 512 byte tanpa frame utuh
    - _Requirements: 24.1, 24.2, 24.3, 24.4_

  - [x] 3.2 Tulis property test frame assembler lintas fragmentasi
    - Berkas `test/data/ble/FrameAssemblerPropertyTest.kt`, generator barisan JSON valid dengan sampah opsional di depan dan strategi potong 1..512 byte
    - **Property 6: Frame assembler mempertahankan JSON lintas fragmentasi**
    - **Validates: Requirements 24.5, 24.1, 24.2, 24.4**

  - [x] 3.3 Tulis unit test overflow buffer
    - Berkas `test/data/ble/FrameAssemblerTest.kt`: buffer > 512 byte tanpa `}` penutup mengosongkan buffer dan menambah `corruptPacketCount`, lalu frame berikutnya tetap terbaca
    - _Requirements: 24.3_

- [x] 4. Logika perhitungan domain
  - [x] 4.1 Implementasikan `OdometerCalculator`
    - Buat `main/domain/logic/OdometerCalculator.kt`: `accumulate(current, speedKmh, dtMillis)` dengan Δt di-clamp ke 2000 ms, Δt negatif diperlakukan 0, hasil di-clamp ke 999999.9 km
    - _Requirements: 7.1, 7.2, 7.3_

  - [x] 4.2 Tulis property test akumulasi odometer v×Δt
    - Berkas `test/domain/logic/OdometerAccumulatePropertyTest.kt`, sertakan Δt > 2 detik
    - **Property 7: Akumulasi odometer sesuai v×Δt dengan clamp Δt**
    - **Validates: Requirements 7.1, 7.2**

  - [x] 4.3 Tulis property test odometer tidak pernah berkurang
    - Berkas `test/domain/logic/OdometerMonotonicPropertyTest.kt`
    - **Property 8: Odometer tidak pernah berkurang**
    - **Validates: Requirements 7.3**

  - [x] 4.4 Implementasikan `RpmSegmentMapper` dan `RpmAngleMapper`
    - Buat `main/domain/logic/RpmMappers.kt`: `litSegments` = `floor(min(rpm, rpmMax) / rpmMax × 20)` dengan aritmetika integer, dan `angleDegrees` linier ter-clamp ke `rpmMax`
    - Tambahkan fungsi `segmentZone(index, rpmMax, redlineRpm)` yang mengembalikan zona LOW/MID/REDLINE untuk pewarnaan
    - _Requirements: 2.4, 2.5, 3.2, 3.3, 3.4_

  - [x] 4.5 Tulis property test pemetaan segmen RPM
    - Berkas `test/domain/logic/RpmSegmentPropertyTest.kt`
    - **Property 9: Pemetaan segmen RPM eksak dan monoton**
    - **Validates: Requirements 3.2, 3.4**

  - [x] 4.6 Tulis property test sudut jarum RPM
    - Berkas `test/domain/logic/RpmAnglePropertyTest.kt`
    - **Property 10: Sudut jarum RPM monoton dan ter-clamp**
    - **Validates: Requirements 2.5, 2.4**

  - [x] 4.7 Implementasikan `AlertEvaluator`
    - Buat `main/domain/logic/AlertEvaluator.kt` dengan histeresis `nextShiftAlert` (aktif `rpm ≥ shiftRpm`, nonaktif `rpm < shiftRpm − 200`) dan `nextLowEnergyAlert` (aktif `fuel ≤ threshold`, nonaktif `fuel > threshold + 3`)
    - _Requirements: 15.1, 15.2, 16.2, 16.3_

  - [x] 4.8 Tulis property test histeresis Shift_Alert
    - Berkas `test/domain/logic/ShiftAlertPropertyTest.kt`
    - **Property 11: Histeresis Shift_Alert**
    - **Validates: Requirements 15.1, 15.2**

  - [x] 4.9 Tulis property test histeresis Low_Energy_Alert
    - Berkas `test/domain/logic/LowEnergyAlertPropertyTest.kt`
    - **Property 12: Histeresis Low_Energy_Alert**
    - **Validates: Requirements 16.2, 16.3**

  - [x] 4.10 Implementasikan `RidingStyleClassifier` dan pelacak input
    - Buat `main/domain/logic/RidingStyleClassifier.kt` dengan `classify(RidingInput)` berprioritas POWER → ECO → NORMAL
    - Buat `RidingInputTracker` murni (input: timestamp, kecepatan, rpm) yang menghitung akselerasi dalam jendela 1 detik dan durasi kondisi ECO berturut-turut (`lowRpmStableMillis`)
    - _Requirements: 14.1, 14.2, 14.3_

  - [x] 4.11 Tulis property test klasifikasi gaya berkendara
    - Berkas `test/domain/logic/RidingStylePropertyTest.kt`
    - **Property 13: Klasifikasi gaya berkendara konsisten dan tunggal**
    - **Validates: Requirements 14.1, 14.2, 14.3**

  - [x] 4.12 Implementasikan `ServiceReminderCalculator`
    - Buat `main/domain/logic/ServiceReminderCalculator.kt` dengan `remainingKm` dan `status` (OVERDUE ≤ 0, DUE_SOON 1..200, OK selain itu)
    - _Requirements: 17.2, 17.3, 17.4_

  - [x] 4.13 Tulis property test sisa jarak servis
    - Berkas `test/domain/logic/ServiceReminderPropertyTest.kt`
    - **Property 14: Perhitungan sisa jarak servis dan status**
    - **Validates: Requirements 17.2, 17.3, 17.4**

  - [x] 4.14 Implementasikan `BackoffPolicy`
    - Buat `main/domain/logic/BackoffPolicy.kt` dengan `delaySeconds(i) = min(2^i, 30)` tanpa overflow untuk `i` besar
    - _Requirements: 23.1_

  - [x] 4.15 Tulis property test backoff reconnect
    - Berkas `test/domain/logic/BackoffPolicyPropertyTest.kt`
    - **Property 15: Backoff reconnect eksponensial dengan batas 30 detik**
    - **Validates: Requirements 23.1**

  - [x] 4.16 Implementasikan `DataSourceSelector`
    - Buat `main/domain/logic/DataSourceSelector.kt` dengan `select(demoMode, connectionState, autoSimulationFallback): DataSource`
    - _Requirements: 21.1, 21.2, 21.3, 21.4_

  - [x] 4.17 Tulis property test pemilihan Data_Source
    - Berkas `test/domain/logic/DataSourceSelectorPropertyTest.kt`, ekshaustif atas enum dan boolean
    - **Property 16: Pemilihan Data_Source**
    - **Validates: Requirements 21.1, 21.2, 21.3, 21.4**

- [x] 5. Pemilihan tema dan validasi pengaturan
  - [x] 5.1 Implementasikan `ThemeSelector`
    - Buat `main/domain/logic/ThemeSelector.kt`: `resolveTheme(storedId)` dengan fallback `EV_NEON_RGB`, `resolveVariant(cfg, ctx)` untuk sumber TIME, SYSTEM, LIGHT_SENSOR, dan mode manual
    - Buat `LightLevelDebouncer` murni: DAY bila lux > 1000 selama ≥ 5 detik, NIGHT bila lux < 200 selama ≥ 5 detik, selain itu varian sebelumnya dipertahankan
    - Fallback ke TIME bila `ctx.lightSensorAvailable == false`, dan kembalikan flag `lightSensorUnavailable` untuk ditampilkan Settings_Screen
    - _Requirements: 10.8, 11.2, 11.3, 11.4, 11.5, 11.6_

  - [x] 5.2 Tulis property test pemilihan tema
    - Berkas `test/domain/logic/ThemeResolvePropertyTest.kt`
    - **Property 18: Pemilihan tema untuk identitas tak dikenal**
    - **Validates: Requirements 10.8**

  - [x] 5.3 Tulis property test varian Day/Night berbasis waktu
    - Berkas `test/domain/logic/DayNightTimePropertyTest.kt`
    - **Property 19: Varian Day/Night berbasis waktu**
    - **Validates: Requirements 11.2**

  - [x] 5.4 Tulis unit test sumber SYSTEM, LIGHT_SENSOR, dan manual
    - Berkas `test/domain/logic/ThemeSelectorTest.kt`: dark mode sistem, ambang 1000/200 lux dengan durasi 5 detik, fallback sensor cahaya tidak tersedia, varian manual
    - _Requirements: 11.3, 11.4, 11.5, 11.6_

  - [x] 5.5 Implementasikan `SettingsValidator`
    - Buat `main/domain/logic/SettingsValidator.kt`: `validateRpmConfig` (1000 ≤ rpmMax ≤ 20000, redline ≤ rpmMax, shift ≤ rpmMax) dengan pesan error yang menyebutkan rentang valid; `validateOdometer(raw)` menerima angka 0.0–999999.9 dengan maksimal satu desimal (terima koma atau titik); `validateLowEnergyThreshold` (5–50); `validateServiceInterval` (500–20000)
    - _Requirements: 12.6, 13.1, 13.4, 16.1, 17.1_

  - [x] 5.6 Tulis property test validasi konfigurasi RPM
    - Berkas `test/domain/logic/RpmConfigValidationPropertyTest.kt`
    - **Property 20: Validasi konfigurasi RPM**
    - **Validates: Requirements 12.6**

  - [x] 5.7 Tulis property test validasi odometer awal
    - Berkas `test/domain/logic/OdometerValidationPropertyTest.kt`
    - **Property 21: Validasi odometer awal**
    - **Validates: Requirements 13.4**

- [x] 6. Checkpoint - Pastikan seluruh test domain lulus
  - Ensure all tests pass, ask the user if questions arise.

- [x] 7. Penyimpanan pengaturan dan simulasi
  - [x] 7.1 Implementasikan `SettingsStore` berbasis DataStore Preferences
    - Buat `main/data/storage/DataStoreSettingsStore.kt` yang memetakan setiap field `SettingsState` ke `Preferences.Key`, `odometer` sebagai `doublePreferencesKey("odometer_km")` (penghitung paket rusak cukup disimpan di memori)
    - Baca per-key dengan nilai bawaan bila key hilang/bertipe salah/enum tidak dikenal dan catat error ke `Log`; tangani `IOException` dengan `emptyPreferences()`
    - Pisahkan pemetaan `Preferences ↔ SettingsState` ke fungsi murni `SettingsMapper` agar bisa diuji tanpa perangkat
    - Implementasikan `setVehicleMode(mode)` yang menerapkan `defaultRpmConfig()` bila `rpmConfigManuallySet == false`, dan set `rpmConfigManuallySet = true` saat pengguna menyimpan RPM manual
    - _Requirements: 28.1, 28.2, 28.4, 10.6, 12.3, 12.4, 13.3, 17.5, 19.4_

  - [x] 7.2 Tulis property test round-trip penyimpanan pengaturan
    - Berkas `test/data/storage/SettingsRoundTripPropertyTest.kt`, uji `SettingsMapper` atau DataStore dengan file sementara (`PreferenceDataStoreFactory.create` + `TemporaryFolder`)
    - **Property 22: Round-trip penyimpanan pengaturan**
    - **Validates: Requirements 28.3**

  - [x] 7.3 Tulis unit test data rusak dan default Vehicle_Mode
    - Berkas `test/data/storage/SettingsStoreTest.kt`: key bertipe salah/enum tak dikenal memakai nilai bawaan; perubahan Vehicle_Mode menerapkan default RPM hanya bila belum diatur manual
    - _Requirements: 28.4, 12.4_

  - [x] 7.4 Implementasikan `SimulationEngine`
    - Buat `main/data/simulation/SimulationEngine.kt` dengan fungsi murni `frameAt(tMillis, seed)` dan `frames(): Flow<TelemetryFrame>` berinterval ≤ 100 ms
    - Kecepatan bervariasi 0–120 km/h (siklus akselerasi/deselerasi), `rpm` sebanding kecepatan, sein kiri/kanan dan lampu jauh bergantian, `fuel` menurun bertahap lalu kembali ke 100; semua nilai di-clamp ke rentang valid
    - _Requirements: 21.5, 21.6_

  - [x] 7.5 Tulis property test frame simulasi dalam rentang valid
    - Berkas `test/data/simulation/SimulationRangePropertyTest.kt`, generator waktu dan seed
    - **Property 17: Frame simulasi selalu dalam rentang valid**
    - **Validates: Requirements 21.6**

- [x] 8. BLE manager
  - [x] 8.1 Implementasikan pemindaian dan koneksi BLE
    - Buat `main/data/ble/BleManager.kt` dan antarmuka `BleGattAdapter` agar alur dapat diuji dengan fake
    - Scan dengan `ScanFilter` nama "BeatDigital_ESP32" atau Service UUID; timeout 10 detik lalu jeda 5 detik dan scan ulang; hentikan scan saat ditemukan lalu `connectGatt`
    - Setelah terhubung: `requestMtu(185)`, `discoverServices`, aktifkan notifikasi + tulis CCCD descriptor pada Characteristic UUID; bila tidak ditemukan putus koneksi dan emit pesan "Layanan telemetri tidak ditemukan"
    - Teruskan byte notifikasi (overload `onCharacteristicChanged` API 33 + fallback `characteristic.value`) ke `FrameAssembler` → `TelemetryParser`, ekspos `frames`, `connectionState`, `corruptPacketCount`, dan `events` (pesan error)
    - Deteksi Bluetooth mati via `BluetoothAdapter.ACTION_STATE_CHANGED`, set DISCONNECTED dan emit event permintaan menyalakan Bluetooth
    - `start()`/`stop()` untuk siklus foreground; `stop()` menghentikan scan dan menutup GATT
    - _Requirements: 22.1, 22.2, 22.3, 22.4, 22.5, 22.6, 22.7, 25.6_

  - [x] 8.2 Tambahkan auto-reconnect dan disconnect manual pada `BleManager`
    - Disconnect tak terduga → RECONNECTING dan coba ulang dengan `BackoffPolicy`; berhasil → CONNECTED dan reset indeks backoff
    - `disconnect()` dari pengguna → DISCONNECTED dan matikan auto-reconnect hingga `connect()` dipanggil
    - _Requirements: 23.1, 23.2, 23.3_

  - [x] 8.3 Tulis integration test BLE dengan fake GATT
    - Berkas `test/data/ble/BleManagerTest.kt` memakai fake `BleGattAdapter` dan `TestScope`/virtual time: alur scan→connect→MTU→notify, timeout scan 10+5 detik, layanan tidak ditemukan, urutan jeda reconnect 1,2,4,8,16,30, dan disconnect manual menghentikan reconnect
    - _Requirements: 22.2, 22.3, 22.4, 22.5, 23.1, 23.2, 23.3_

- [x] 9. Repositori telemetri dan layanan odometer
  - [x] 9.1 Implementasikan `TelemetryRepository`
    - Buat `main/data/TelemetryRepository.kt` yang menggabungkan `BleManager.connectionState` dan `SettingsStore.settings` melalui `DataSourceSelector`, lalu `flatMapLatest` ke `BleManager.frames`, `SimulationEngine.frames()`, atau sumber kosong (NONE → `TelemetryFrame.ZERO`)
    - Ekspos `telemetryState`, `dataSource`, dan `corruptPacketCount` (gabungan dari parser dan assembler) sebagai `StateFlow`
    - Tandai `isStale = true` bila CONNECTED dan tidak ada frame valid selama 3 detik
    - _Requirements: 21.1, 21.2, 21.3, 21.4, 23.4, 25.4, 25.6, 1.4_

  - [x] 9.2 Implementasikan `OdometerService`
    - Buat `main/data/OdometerService.kt` yang memuat odometer dari `SettingsStore` saat start, mengakumulasi via `OdometerCalculator` untuk frame BLE, dan mengakumulasi frame SIMULATION ke nilai terpisah yang tidak disimpan
    - Simpan ke `SettingsStore` setiap kenaikan ≥ 0,1 km sejak penyimpanan terakhir dan saat `flush()` (dipanggil saat background)
    - `setOdometer(km)` mengganti nilai dan menyimpannya; ekspos `odometer: StateFlow<Double>` (nilai yang ditampilkan sesuai Data_Source)
    - _Requirements: 7.1, 7.2, 7.4, 7.5, 7.6, 7.7, 13.2, 13.3_

  - [x] 9.3 Tulis unit test repositori dan layanan odometer
    - Berkas `test/data/TelemetryRepositoryTest.kt` dan `test/data/OdometerServiceTest.kt` dengan fake source: perpindahan Data_Source, stale 3 detik, frame error tidak mengubah state dan menambah penghitung, odometer simulasi tidak tersimpan, penyimpanan setiap 0,1 km, flush saat background
    - _Requirements: 7.4, 7.5, 7.7, 21.1, 21.3, 23.4, 25.4, 25.6_

- [x] 10. Layanan platform pendukung
  - [x] 10.1 Implementasikan `ClockProvider` dan `AmbientLightProvider`
    - Buat `main/data/sensor/ClockProvider.kt`: `Flow<LocalTime>` yang emit tepat setelah pergantian menit (delay sampai awal menit berikutnya) dan `is24Hour` dari `DateFormat.is24HourFormat`
    - Buat `main/data/sensor/AmbientLightProvider.kt` yang membaca `Sensor.TYPE_LIGHT` dan mengekspos `available`
    - _Requirements: 6.1, 6.2, 6.3, 11.4, 11.5_

  - [x] 10.2 Implementasikan `MotionSensorService`
    - Buat `main/data/sensor/MotionSensorServiceImpl.kt` memakai accelerometer + gyroscope (`SENSOR_DELAY_GAME`, ≥ 20 Hz) dengan complementary filter; Lean_Angle dikurangi offset kalibrasi dan di-clamp −60°..+60°; G_Force lateral/longitudinal dalam g
    - `calibrate()` menyimpan offset ke `SettingsStore`; `resetMax()` mengatur ulang Lean_Angle maksimum kiri/kanan; `sensorsAvailable` false bila salah satu sensor tidak ada
    - Ekstrak perhitungan lean angle ke fungsi murni `LeanAngleMath` agar dapat diuji
    - _Requirements: 19.1, 19.3, 19.4, 19.5, 19.6_

  - [x] 10.3 Implementasikan `MediaController`
    - Buat `main/data/media/MediaControllerImpl.kt`: kirim `KEYCODE_MEDIA_PLAY_PAUSE`/`NEXT`/`PREVIOUS` via `AudioManager.dispatchMediaKeyEvent`
    - Buat `NotificationListenerService` kosong untuk akses `MediaSessionManager.getActiveSessions`; bila akses diberikan, ekspos `nowPlaying` (judul, artis) dari sesi aktif; daftarkan service di manifest
    - _Requirements: 18.2, 18.3, 18.4, 18.5_

  - [x] 10.4 Implementasikan `MapProvider` dan `LocationProvider`
    - Buat `main/data/map/MapProvider.kt` (antarmuka) dan `GoogleMapProvider.kt` (`maps-compose`) yang memusatkan kamera pada lokasi HP; `openDirections(destination)` membuka intent `google.navigation:q=` dengan fallback URL Maps
    - Buat `main/data/map/LocationProvider.kt` memakai `FusedLocationProviderClient` interval ≤ 2 detik, plus status konektivitas via `ConnectivityManager.NetworkCallback` dan lokasi terakhir yang diketahui
    - _Requirements: 9.3, 9.5, 9.6, 9.7, 9.8_

  - [x] 10.5 Implementasikan `PermissionManager`
    - Buat `main/data/permission/PermissionManager.kt` yang memetakan `AppPermission` (BLUETOOTH, LOCATION) ke izin runtime sesuai API level (API ≥ 31: SCAN+CONNECT; API ≤ 30: FINE_LOCATION), status GRANTED/DENIED/PERMANENTLY_DENIED, flag "penjelasan sudah ditampilkan" di DataStore, dan `openAppSettings()` via `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`
    - Buat composable `PermissionRationaleDialog` di `main/ui/component/PermissionRationaleDialog.kt` yang tampil sebelum permintaan izin pertama
    - _Requirements: 27.6, 27.7, 27.8_

  - [x] 10.6 Implementasikan `AlertManager`
    - Buat `main/data/AlertManager.kt` yang memakai `AlertEvaluator` untuk status Shift_Alert dan Low_Energy_Alert, memutar beep via `ToneGenerator`: Shift dengan jeda minimal 2 detik antar beep (bila opsi aktif), Low Energy 3 kali saat transisi nonaktif → aktif (bila opsi aktif)
    - Pisahkan penjadwalan beep ke kelas murni `BeepScheduler` (input waktu, output keputusan beep) agar dapat diuji
    - _Requirements: 15.1, 15.2, 15.3, 16.2, 16.3, 16.4_

  - [x] 10.7 Tulis unit test layanan platform murni
    - Berkas `test/data/PlatformLogicTest.kt`: `BeepScheduler` (jeda 2 detik, tepat 3 beep saat transisi), `LeanAngleMath` (clamp ±60°, offset kalibrasi), penjadwalan emit `ClockProvider` pada pergantian menit
    - _Requirements: 15.3, 16.4, 19.1, 19.3, 6.2_

- [x] 11. Checkpoint - Pastikan seluruh test lapisan data lulus
  - Ensure all tests pass, ask the user if questions arise.

- [x] 12. Sistem tema Compose
  - [x] 12.1 Implementasikan `ThemeConfig`, palet tema, dan `ThemeManager`
    - Buat `main/ui/theme/ThemeConfig.kt` berisi warna latar, teks, aksen, gradasi RPM (low/mid/redline), peringatan, servis kuning/merah, warna ECO/NORMAL/POWER, dan biru lampu jauh
    - Definisikan palet Day dan Night untuk EV_Neon_RGB (cyan, electric blue, magenta/violet, amber), Cyber_Cyan (biru-cyan elektrik), dan Stealth_Amber (oranye-merah hangat) dengan teks kecepatan yang memenuhi kontras ≥ 7:1
    - Buat `DashboardTheme` composable yang menyediakan `MaterialTheme` + `LocalThemeConfig`, dan `ThemeManager` yang menggabungkan `SettingsStore`, `ThemeSelector`, dark mode sistem, `ClockProvider`, dan `AmbientLightProvider` menjadi `StateFlow<ThemeConfig>`
    - _Requirements: 10.1, 10.2, 10.3, 10.4, 10.5, 10.7, 10.8, 11.1, 11.2, 11.3, 11.4, 11.5, 11.6, 1.3_

  - [x] 12.2 Tulis unit test rasio kontras tema
    - Berkas `test/ui/theme/ThemeContrastTest.kt`: hitung rasio kontras WCAG warna teks kecepatan vs latar untuk 3 tema × 2 varian, harus ≥ 7:1
    - _Requirements: 1.3_

- [x] 13. Komponen UI dashboard
  - [x] 13.1 Buat `SpeedDisplay`, `DataSourceBadge`, dan `ConnectionStateBadge`
    - Berkas `main/ui/component/SpeedDisplay.kt` dan `main/ui/component/StatusBadges.kt`: kecepatan bilangan bulat besar + "km/h"; saat NONE tampilkan "0" + "TIDAK TERHUBUNG"; badge "BLE"/"SIM"/"OFF"; badge Connection_State dan indikator "DATA TERTUNDA"
    - _Requirements: 1.1, 1.2, 1.4, 21.7, 22.8, 23.4_

  - [x] 13.2 Buat `RpmGauge`
    - Berkas `main/ui/component/RpmGauge.kt`: Canvas arc 0..RPM_Max dengan label skala, zona redline berwarna dari Redline_RPM, jarum memakai `animateFloatAsState(tween(200))` dan `RpmAngleMapper`, nilai rpm numerik di tengah, label RPM sesuai Vehicle_Mode
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.6, 12.2_

  - [x] 13.3 Buat `RpmBarMeter`
    - Berkas `main/ui/component/RpmBarMeter.kt`: 20 segmen memakai `RpmSegmentMapper.litSegments` dan `segmentZone` untuk warna gradasi tema; berkedip 4 Hz saat Shift_Alert aktif
    - _Requirements: 3.1, 3.2, 3.3, 15.1_

  - [x] 13.4 Buat `IndicatorPanel` dan `EnergyIndicator`
    - Berkas `main/ui/component/IndicatorPanel.kt`: ikon Sein Kiri/Kanan menyala atau redup, Lampu Jauh biru saat `hb = 1`, semua redup saat `isStale`
    - Berkas `main/ui/component/EnergyIndicator.kt`: persen + bar level, label "BENSIN"/ikon bahan bakar atau "BATERAI"/ikon baterai sesuai Vehicle_Mode, warna peringatan berkedip 1 Hz saat Low_Energy_Alert aktif
    - _Requirements: 4.1, 4.2, 4.3, 4.4, 5.1, 5.2, 5.3, 16.2, 23.4_

  - [x] 13.5 Buat `ClockWidget`, `OdometerView`, `RidingStyleIndicator`, dan `ServiceReminderBadge`
    - Berkas `main/ui/component/InfoWidgets.kt`: jam HH:mm atau h:mm a sesuai `is24Hour`; odometer "123456.7 km" satu desimal; ECO/NORMAL/POWER dengan warna tema berbeda; badge servis kuning (sisa km) atau merah "WAKTUNYA SERVIS"
    - _Requirements: 6.1, 6.3, 7.8, 14.4, 17.3, 17.4_

  - [x] 13.6 Buat `MediaControllerBar` dan `LeanAngleWidget`
    - Berkas `main/ui/component/MediaControllerBar.kt`: tombol Previous/Play-Pause/Next minimal 56×56 dp, judul + artis bila tersedia
    - Berkas `main/ui/component/LeanAngleWidget.kt`: Lean_Angle bulat + arah KIRI/KANAN, G_Force dua desimal, maksimum kiri/kanan + tombol reset dan kalibrasi, teks "Sensor tidak tersedia" bila sensor tidak ada
    - _Requirements: 18.1, 18.5, 19.2, 19.3, 19.5, 19.6_

  - [x] 13.7 Buat `MiniMapPanel`
    - Berkas `main/ui/component/MiniMapPanel.kt`: memakai `MapProvider` saja; tampilkan penjelasan + tombol minta izin bila izin lokasi belum ada; "Peta offline" + koordinat terakhir bila tanpa internet; input tujuan + tombol navigasi yang memanggil `openDirections`
    - _Requirements: 9.3, 9.4, 9.5, 9.6, 9.7_

  - [x] 13.8 Tulis Compose UI test komponen dashboard
    - Berkas `androidTest/ui/component/DashboardComponentsTest.kt` dengan `createComposeRule`: SpeedDisplay (nilai, NONE), IndicatorPanel (menyala/redup/stale), EnergyIndicator label per mode, DataSource badge, ClockWidget 12/24 jam, ServiceReminderBadge, LeanAngleWidget tanpa sensor, MiniMapPanel dengan fake `MapProvider` (tanpa izin, offline, `openDirections` dipanggil), MediaControllerBar dengan fake controller (ukuran tombol dan perintah terkirim)
    - _Requirements: 1.1, 1.4, 4.1, 4.2, 4.3, 4.4, 5.2, 5.3, 6.3, 9.4, 9.5, 9.6, 17.3, 17.4, 18.1, 18.2, 18.3, 18.4, 19.6, 21.7_

- [x] 14. ViewModel dan layar
  - [x] 14.1 Implementasikan `DashboardViewModel`
    - Berkas `main/ui/screen/dashboard/DashboardViewModel.kt`: gabungkan `TelemetryRepository`, `OdometerService`, `SettingsStore`, `AlertManager`, `RidingInputTracker` + `RidingStyleClassifier`, `ServiceReminderCalculator`, `MotionSensorService`, `MediaController`, `ClockProvider`, `LocationProvider` menjadi `StateFlow<DashboardUiState>`
    - Sediakan `onStart()` (mulai BLE bila izin ada, aktifkan sensor) dan `onStop()` (hentikan BLE, `OdometerService.flush()`), aksi connect/disconnect, toggle mini map, kalibrasi, reset lean max
    - _Requirements: 7.5, 7.6, 9.2, 14.1, 14.2, 14.3, 15.1, 16.2, 17.2, 19.1, 22.1, 22.7, 23.3, 27.7_

  - [x] 14.2 Implementasikan `LayoutManager` dan `DashboardScreen`
    - Berkas `main/ui/layout/LayoutManager.kt`: Landscape → Speed_Display di tengah, RPM_Gauge dan widget di kiri/kanan; Portrait → RPM_Gauge + Speed_Display di atas, widget bertumpuk vertikal dalam `verticalScroll`; ukuran adaptif agar tidak terpotong di lebar 360 dp
    - Berkas `main/ui/screen/dashboard/DashboardScreen.kt`: kumpulkan state dengan `collectAsStateWithLifecycle`, susun komponen task 13, tepi layar berkedip 4 Hz saat Shift_Alert, tombol toggle Mini Map, tombol Connect/Disconnect, permintaan menyalakan Bluetooth, tombol minta izin ulang/buka pengaturan aplikasi, `LifecycleEventEffect` ON_START/ON_STOP ke ViewModel, dan `keepScreenOn` via flag window `FLAG_KEEP_SCREEN_ON` sesuai pengaturan
    - _Requirements: 8.1, 8.2, 8.3, 8.5, 9.1, 9.2, 15.1, 20.2, 20.3, 22.6, 22.8, 27.7, 27.8_

  - [x] 14.3 Implementasikan `SettingsViewModel` dan `SettingsScreen`
    - Berkas `main/ui/screen/settings/SettingsViewModel.kt` dan `SettingsScreen.kt`: pilihan tema, Auto_Day_Night (sumber, jam mulai siang/malam, varian manual, pesan sensor cahaya tidak tersedia), Vehicle_Mode, input RPM_Max/Redline_RPM/Shift_RPM, odometer awal, ambang Low_Energy_Alert, interval servis, tombol "Servis Selesai", beep Shift (default nonaktif) dan Low Energy, Keep Screen On (default aktif), Demo_Mode, Auto_Simulation_Fallback, Mini Map, kalibrasi Lean_Angle, penghitung paket rusak
    - Validasi melalui `SettingsValidator` dan tampilkan pesan kesalahan; simpan langsung ke `SettingsStore` (≤ 1 detik)
    - _Requirements: 9.1, 10.5, 10.6, 11.5, 11.6, 12.1, 12.2, 12.3, 12.5, 12.6, 13.1, 13.2, 13.3, 13.4, 15.4, 16.1, 16.4, 17.1, 17.5, 19.3, 20.1, 21.1, 21.3, 25.6, 28.1_

  - [x] 14.4 Tulis unit test ViewModel
    - Berkas `test/ui/screen/DashboardViewModelTest.kt` dan `test/ui/screen/SettingsViewModelTest.kt` dengan fake dependensi: onStop menghentikan BLE dan flush odometer, disconnect manual, validasi input ditolak dengan pesan, "Servis Selesai" menyimpan odometer servis terakhir, perubahan Vehicle_Mode menerapkan default RPM
    - _Requirements: 7.5, 12.4, 12.6, 13.4, 17.5, 22.7, 23.3_

  - [x] 14.5 Tulis Compose UI test tata letak responsif
    - Berkas `androidTest/ui/layout/LayoutManagerTest.kt`: render Landscape dan Portrait pada lebar 360 dp, pastikan seluruh komponen ada dan tidak terpotong (`assertIsDisplayed` setelah scroll)
    - _Requirements: 8.1, 8.2, 8.5_

- [x] 15. Wiring aplikasi
  - [x] 15.1 Implementasikan `AppContainer` dan `ViewModelProvider.Factory`
    - Berkas `main/AppContainer.kt` dan `main/EvDashboardApp.kt` (subclass `Application`): instansiasi tunggal `SettingsStore`, `BleManager`, `SimulationEngine`, `TelemetryRepository`, `OdometerService`, `AlertManager`, `ThemeManager`, `MotionSensorService`, `MediaController`, `MapProvider`, `LocationProvider`, `ClockProvider`, `AmbientLightProvider`, `PermissionManager`; factory untuk `DashboardViewModel` dan `SettingsViewModel`; daftarkan `android:name` di manifest
    - _Requirements: 29.1, 8.4_

  - [x] 15.2 Implementasikan `MainActivity` dan navigasi
    - Berkas `main/MainActivity.kt`: `enableEdgeToEdge`, `DashboardTheme` dari `ThemeManager`, `NavHost` Dashboard ↔ Settings, pemuatan pengaturan sebelum data pertama tampil (splash/loading sampai `SettingsStore.settings.first()`), dan `ActivityResultContracts.RequestMultiplePermissions` yang terhubung ke `PermissionManager`
    - _Requirements: 10.5, 10.7, 28.2, 27.6, 27.7, 8.4_

  - [x] 15.3 Tulis smoke test manifest dan integrasi
    - Berkas `androidTest/AppSmokeTest.kt`: verifikasi izin yang dideklarasikan via `PackageManager.getPackageInfo(GET_PERMISSIONS)`, fitur `bluetooth_le` tidak wajib, meta-data API key Maps terbaca, dan Dashboard tampil dengan Demo_Mode memakai badge "SIM"
    - _Requirements: 27.1, 27.2, 27.3, 27.4, 27.5, 9.8, 21.7_

- [x] 16. Checkpoint - Pastikan seluruh test lulus dan `gradlew assembleDebug` berhasil
  - Ensure all tests pass, ask the user if questions arise.

- [x] 17. Dokumentasi README
  - [x] 17.1 Tulis README struktur proyek dan langkah build
    - Berkas `README.md` di root proyek: ringkasan aplikasi, ringkasan struktur folder (`app/`, `data/`, `domain/`, `ui/`, `test/`, `androidTest/`, `gradle/`), prasyarat (JDK 17, Android SDK 34+)
    - Langkah membuka proyek di Kiro IDE (buka folder, set `sdk.dir` di `local.properties`, jalankan `.\gradlew.bat` dari terminal) dan di Android Studio (Open project, Gradle sync)
    - Langkah mengisi `MAPS_API_KEY` di `secrets.properties`, menjalankan di perangkat (`gradlew installDebug`, USB debugging), menjalankan test (`gradlew testDebugUnitTest`, `gradlew connectedDebugAndroidTest`)
    - Langkah membuat APK debug (`gradlew assembleDebug`, lokasi `app/build/outputs/apk/debug/`) dan APK release (buat keystore, konfigurasi `signingConfigs` membaca dari `keystore.properties` yang tidak di-commit, `gradlew assembleRelease`)
    - _Requirements: 29.3_

  - [x] 17.2 Tambahkan acuan firmware ESP32 di README
    - Tambahkan bagian contoh payload `{"spd":42,"rpm":6200,"fuel":78,"left":0,"right":1,"hb":0}`, rentang tiap field, nama perangkat "BeatDigital_ESP32", Service UUID `4fafc201-1fb5-459e-8fcc-c5c9c331914b`, Characteristic UUID `beb5483e-36e1-4688-b7f5-ea07361b26a8`, MTU 185 byte, dan catatan bahwa payload boleh terfragmentasi
    - _Requirements: 29.4_

- [x] 18. Final checkpoint - Pastikan seluruh test lulus
  - Ensure all tests pass, ask the user if questions arise.

## Notes

- Task bertanda `*` bersifat opsional dan dapat dilewati untuk MVP yang lebih cepat.
- Setiap task merujuk ke acceptance criteria spesifik untuk keterlacakan.
- Property test (Kotest, minimal 100 iterasi) memvalidasi 22 properti korektness pada `design.md`; unit test memvalidasi contoh spesifik dan edge case.
- Checkpoint memastikan validasi bertahap per lapisan.
- Requirement yang bergantung pada pengamatan visual langsung (kelancaran animasi 2.3, waktu respon 100–500 ms pada 1.2, 8.3, 10.5, 12.2, 13.2) diimplementasikan lewat task terkait tetapi hanya diuji sebagian lewat UI test.
- Paket dasar `com.nsr.evdashboard` adalah asumsi dan dapat diganti di task 1.

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1"] },
    { "id": 1, "tasks": ["2.1"] },
    { "id": 2, "tasks": ["2.2", "2.3", "3.1", "4.1", "4.4", "4.7", "4.10", "4.12", "4.14", "4.16", "5.1", "5.5"] },
    { "id": 3, "tasks": ["2.4", "2.5", "2.6", "2.7", "2.8", "2.9", "3.2", "3.3", "4.2", "4.3", "4.5", "4.6", "4.8", "4.9", "4.11", "4.13", "4.15", "4.17", "5.2", "5.3", "5.4", "5.6", "5.7"] },
    { "id": 4, "tasks": ["6"] },
    { "id": 5, "tasks": ["7.1", "7.4", "8.1", "10.1", "10.3", "10.4", "10.6"] },
    { "id": 6, "tasks": ["7.2", "7.3", "7.5", "8.2", "10.2", "10.5", "12.1"] },
    { "id": 7, "tasks": ["8.3", "9.1", "10.7", "12.2"] },
    { "id": 8, "tasks": ["9.2"] },
    { "id": 9, "tasks": ["9.3"] },
    { "id": 10, "tasks": ["11"] },
    { "id": 11, "tasks": ["13.1", "13.2", "13.3", "13.4", "13.5", "13.6", "13.7"] },
    { "id": 12, "tasks": ["13.8", "14.1"] },
    { "id": 13, "tasks": ["14.2", "14.3"] },
    { "id": 14, "tasks": ["14.4", "14.5", "15.1"] },
    { "id": 15, "tasks": ["15.2"] },
    { "id": 16, "tasks": ["15.3"] },
    { "id": 17, "tasks": ["16"] },
    { "id": 18, "tasks": ["17.1"] },
    { "id": 19, "tasks": ["17.2"] },
    { "id": 20, "tasks": ["18"] }
  ]
}
```
