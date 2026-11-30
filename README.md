# EV Motor Dashboard

Aplikasi dashboard sepeda motor listrik untuk Android (Kotlin + Jetpack Compose). Aplikasi menampilkan telemetri (kecepatan, baterai, daya, suhu, odometer, dan lainnya) yang diterima dari motor lewat BLE, lengkap dengan peringatan, peta, kontrol media, sudut kemiringan (lean angle), dan mode simulasi tanpa perangkat keras.

> **Catatan:** kode proyek ini ditulis tanpa dikompilasi di lingkungan pembuatnya. Sync/build pertama kemungkinan memerlukan perbaikan kecil (import, versi dependensi, dan sejenisnya).

## Struktur proyek

```
.
├── build.gradle.kts, settings.gradle.kts, gradle.properties
├── gradle/                    # version catalog (libs.versions.toml) dan wrapper
├── gradlew, gradlew.bat
├── local.defaults.properties  # nilai default MAPS_API_KEY (di-commit)
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/java/com/nsr/evdashboard/
        │   ├── AppContainer.kt, EvDashboardApp.kt, MainActivity.kt
        │   ├── OnDemandMotionSensorService.kt
        │   ├── data/
        │   │   ├── ble/          # BleManager, adapter GATT, FrameAssembler
        │   │   ├── parser/       # parser dan serializer telemetri
        │   │   ├── simulation/   # sumber data simulasi
        │   │   ├── storage/      # penyimpanan (DataStore)
        │   │   ├── sensor/       # sensor gerak, cahaya, lean angle
        │   │   ├── media/        # kontrol media
        │   │   ├── map/          # penyedia peta dan lokasi
        │   │   ├── permission/   # manajemen izin
        │   │   └── (AlertManager, BeepPlayer, OdometerService, TelemetryRepository, ...)
        │   ├── domain/
        │   │   ├── model/        # model data
        │   │   └── logic/        # logika murni
        │   └── ui/
        │       ├── screen/       # layar aplikasi
        │       ├── component/    # komponen dashboard
        │       ├── theme/        # tema
        │       └── layout/       # pengelola layout
        ├── test/                 # unit test JVM (Kotest)
        └── androidTest/          # test instrumentasi / Compose UI
```

## Prasyarat

- JDK 17
- Android SDK Platform 35 (`compileSdk = 35`, `minSdk = 26`) dan Build-Tools yang sesuai
- Perangkat Android (API 26+) atau emulator

## Membuka dan membangun proyek

### Kiro IDE (atau editor + terminal)

1. Buka folder proyek ini.
2. Buat `local.properties` di root dan isi lokasi SDK, contoh:
   ```
   sdk.dir=C\:\\Users\\NAMA\\AppData\\Local\\Android\\Sdk
   ```
3. File `gradle/wrapper/gradle-wrapper.jar` tidak ada di repositori ini. Buat dengan Gradle terpasang:
   ```
   gradle wrapper --gradle-version 8.9
   ```
   Alternatif: buka proyek sekali di Android Studio dan lakukan sync, yang menyiapkan wrapper.
4. Jalankan build: `.\gradlew.bat assembleDebug`

### Android Studio

1. **File > Open**, pilih folder proyek.
2. Tunggu Gradle sync selesai (SDK path terisi otomatis di `local.properties`).
3. Pilih konfigurasi `app` lalu **Run**.

## Mengisi MAPS_API_KEY

1. Buat API key Google Maps (Maps SDK for Android) di Google Cloud Console.
2. Buat `secrets.properties` di root proyek (tidak di-commit):
   ```
   MAPS_API_KEY=isi_api_key_anda
   ```
Tanpa file ini, build memakai nilai placeholder dari `local.defaults.properties` dan peta tidak akan tampil.

## Menjalankan di perangkat

1. Aktifkan **Opsi pengembang > USB debugging** di perangkat, lalu sambungkan lewat USB.
2. Pastikan perangkat terdeteksi: `adb devices`
3. Pasang aplikasi: `.\gradlew.bat installDebug`

## Menjalankan test

```
.\gradlew.bat testDebugUnitTest            # unit test JVM
.\gradlew.bat connectedDebugAndroidTest    # test instrumentasi (perangkat/emulator terhubung)
```

## Membuat APK

### APK debug

```
.\gradlew.bat assembleDebug
```
Hasil: `app/build/outputs/apk/debug/app-debug.apk`

### APK release

1. Buat keystore (simpan di luar repositori atau pastikan tidak di-commit; `*.jks` dan `keystore.properties` sudah ada di `.gitignore`):
   ```
   keytool -genkeypair -v -keystore release.jks -alias evdashboard -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Buat `keystore.properties` di root proyek:
   ```
   storeFile=release.jks
   storePassword=...
   keyAlias=evdashboard
   keyPassword=...
   ```
3. `app/build.gradle.kts` sudah membaca `keystore.properties` lewat `signingConfigs` (blok `release`). Jika file tidak ada, APK release tidak ditandatangani.
4. Build: `.\gradlew.bat assembleRelease`

   Hasil: `app/build/outputs/apk/release/app-release.apk`

## Acuan Firmware ESP32

Bagian ini menjadi acuan firmware ESP32 agar kompatibel dengan aplikasi (Requirement 29.4).

### Contoh payload

ESP32 mengirim JSON UTF-8 lewat notifikasi BLE:

```json
{"spd":42,"rpm":6200,"fuel":78,"left":0,"right":1,"hb":0}
```

### Rentang field

| Field   | Tipe    | Rentang       | Keterangan                  |
|---------|---------|---------------|-----------------------------|
| `spd`   | integer | 0 sampai 300  | Kecepatan (km/h)            |
| `rpm`   | integer | 0 sampai 20000| RPM                         |
| `fuel`  | integer | 0 sampai 100  | Level bensin/baterai (%)    |
| `left`  | integer | 0 atau 1      | Sein kiri                   |
| `right` | integer | 0 atau 1      | Sein kanan                  |
| `hb`    | integer | 0 atau 1      | Lampu jauh (high beam)      |

### Perilaku parser

- Field yang hilang memakai nilai dari paket sebelumnya.
- Field yang tidak dikenal diabaikan.
- Nilai di luar rentang atau bertipe salah menolak seluruh paket; paket sebelumnya tetap dipakai.

### Parameter BLE

| Item                | Nilai                                                      |
|---------------------|------------------------------------------------------------|
| Nama perangkat      | `BeatDigital_ESP32`                                        |
| Service UUID        | `4fafc201-1fb5-459e-8fcc-c5c9c331914b`                     |
| Characteristic UUID | `beb5483e-36e1-4688-b7f5-ea07361b26a8` (properti `NOTIFY`) |
| CCCD                | `00002902-0000-1000-8000-00805f9b34fb` (wajib ada, aplikasi menulisnya untuk mengaktifkan notifikasi) |
| MTU yang diminta    | 185 byte                                                   |

Payload contoh sekitar 57 byte, lebih panjang dari batas default 20 byte (MTU 23), sehingga aplikasi meminta MTU 185 setelah terhubung.

### Fragmentasi

Payload boleh terpecah ke beberapa notifikasi. Aplikasi menggabungkan potongan sampai kurung kurawal seimbang, lalu mengirim JSON utuh ke parser. Buffer maksimum 512 byte; jika melebihi tanpa paket lengkap, buffer dibuang.

### Arah data

Aplikasi hanya menerima notifikasi (read-only) dan tidak mengirim data apa pun ke ESP32.
