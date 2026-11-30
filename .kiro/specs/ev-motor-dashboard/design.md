# Design Document

## Overview

EV Motor Dashboard adalah aplikasi Android (Kotlin, Jetpack Compose + Material 3) yang menampilkan dashboard digital sepeda motor dari data telemetri ESP32 melalui BLE. Dokumen ini menjabarkan arsitektur, komponen, model data, properti korektness, penanganan error, dan strategi pengujian yang memenuhi seluruh 29 requirement pada `requirements.md`.

Prinsip desain utama:

- **Pemisahan lapisan tegas** (data / domain / ui) agar logika inti dapat diuji tanpa perangkat Android (Requirement 29.1). Logika murni (parser, serializer, frame assembler, odometer, klasifikasi gaya berkendara, pemilihan tema, backoff reconnect, pemetaan segmen RPM) ditempatkan di lapisan domain sebagai fungsi murni yang dapat diuji dengan property-based testing.
- **Satu sumber kebenaran state** per aliran data: `TelemetryState`, `ConnectionState`, `SettingsState`, dan `OdometerValue` diekspos sebagai `StateFlow` dan dikumpulkan UI melalui `collectAsStateWithLifecycle`.
- **Abstraksi di titik ketergantungan platform**: BLE, sensor gerak, media, lokasi/peta, dan jam dibungkus di balik antarmuka sehingga logika di atasnya dapat memakai implementasi palsu saat pengujian dan saat `Simulation_Mode`.
- **Reaktivitas dengan Kotlin Flow + Coroutines**: data telemetri mengalir sebagai `Flow<TelemetryFrame>` dari BLE atau Simulation_Engine; UI bereaksi tanpa polling.

### Keputusan Teknologi Utama

| Area | Pilihan | Alasan |
| --- | --- | --- |
| Bahasa & UI | Kotlin + Jetpack Compose + Material 3 | Diminta pengguna; Compose memudahkan tata letak responsif dan animasi gauge. |
| Penyimpanan | DataStore Preferences | Diminta pengguna; API asinkron berbasis Flow, aman dari korupsi parsial. |
| Dependency wiring | Manual DI via `AppContainer` + `ViewModelProvider.Factory` | Modular, tanpa menambah ketergantungan berat; mudah di-build di Kiro IDE dan Android Studio. |
| BLE | Android `BluetoothLeScanner` + `BluetoothGatt` API | API platform; tidak perlu pustaka pihak ketiga. |
| JSON | `kotlinx.serialization` untuk serializer; parser telemetri ditulis manual di atas `org.json`/manual tokenizer agar bisa mengembalikan error terstruktur tanpa exception | Kontrol penuh atas validasi rentang dan hasil `Result`. |
| Property testing | Kotest property testing (`checkAll`) | Standar matang untuk PBT di Kotlin. [Kotest proptest](https://kotest.io/docs/proptest/property-based-testing.html) |
| Peta | Antarmuka `MapProvider`; implementasi default `maps-compose` (Google Maps) | Requirement 9.7 menuntut abstraksi agar implementasi dapat diganti. |
| API key peta | Secrets Gradle Plugin membaca dari `secrets.properties`/`local.properties` ke `BuildConfig`/manifest | Requirement 9.8: kunci di luar kode sumber yang di-commit. [Secrets Gradle Plugin](https://developers.google.com/maps/documentation/android-sdk/secrets-gradle-plugin) |

## Architecture

### Diagram Lapisan

```mermaid
graph TD
    subgraph UI["UI Layer (Compose + Material 3)"]
        DS[DashboardScreen]
        SS[SettingsScreen]
        LM[LayoutManager]
        TH[Theme / ThemeManager]
        VM_D[DashboardViewModel]
        VM_S[SettingsViewModel]
    end

    subgraph Domain["Domain Layer (pure logic, unit-tested)"]
        PARSE[TelemetryParser]
        SER[TelemetrySerializer]
        FA[FrameAssembler]
        ODO[OdometerCalculator]
        RID[RidingStyleClassifier]
        ALERT[AlertEvaluator]
        SRV[ServiceReminderCalculator]
        THSEL[ThemeSelector]
        BACK[BackoffPolicy]
        RPMMAP[RpmSegmentMapper / RpmAngleMapper]
        MODEL[(Models: TelemetryFrame, TelemetryState, SettingsState)]
    end

    subgraph Data["Data Layer (platform adapters)"]
        BLE[BleManager]
        SIM[SimulationEngine]
        REPO[TelemetryRepository / DataSourceSelector]
        STORE[SettingsStore - DataStore]
        SENS[MotionSensorService]
        MEDIA[MediaController]
        MAP[MapProvider impl]
        LOC[LocationProvider]
        CLK[ClockProvider]
        PERM[PermissionManager]
    end

    DS --> VM_D
    SS --> VM_S
    VM_D --> REPO
    VM_D --> ODO
    VM_D --> RID
    VM_D --> ALERT
    VM_D --> SRV
    VM_S --> STORE
    REPO --> BLE
    REPO --> SIM
    BLE --> FA --> PARSE --> MODEL
    SIM --> SER
    VM_D --> THSEL
    BLE --> BACK
    RPMMAP --> DS
    STORE --> VM_S
    STORE --> VM_D
```

### Aliran Data Telemetri

```mermaid
sequenceDiagram
    participant E as ESP32_Device
    participant B as BleManager
    participant F as FrameAssembler
    participant P as TelemetryParser
    participant R as TelemetryRepository
    participant V as DashboardViewModel
    participant U as DashboardScreen

    E-->>B: Notifikasi BLE (fragmen byte)
    B->>F: append(bytes)
    F-->>B: emit teks JSON utuh (0..n frame)
    B->>P: parse(json, previousState)
    alt JSON valid & dalam rentang
        P-->>R: Result.Success(TelemetryFrame)
        R->>V: TelemetryState baru
        V->>U: render (spd, rpm, fuel, indikator)
    else error
        P-->>R: Result.Error(reason)
        R->>V: corruptPacketCount++ (state tetap)
    end
```

### Pemilihan Sumber Data (DataSourceSelector)

`DataSourceSelector` adalah fungsi murni yang menentukan `DataSource` dari `demoMode`, `connectionState`, dan `autoSimulationFallback` (Requirement 21.1–21.4). `TelemetryRepository` mengobservasi hasilnya dan mengarahkan UI ke `Flow` yang sesuai:

```mermaid
stateDiagram-v2
    [*] --> Evaluate
    Evaluate --> SIMULATION: demoMode == true
    Evaluate --> BLE: !demoMode && CONNECTED
    Evaluate --> SIMULATION: !demoMode && !CONNECTED && autoFallback
    Evaluate --> NONE: !demoMode && !CONNECTED && !autoFallback
```

### Siklus Hidup & Foreground-Only

Sesuai asumsi requirement, BLE, odometer, dan sensor gerak hanya aktif di foreground. `DashboardViewModel` dan adapter data mengamati `Lifecycle`:

- `ON_START`/`ON_RESUME`: mulai scan BLE (bila izin ada), aktifkan sensor, muat `Settings`.
- `ON_PAUSE`/`ON_STOP`: hentikan scan, tutup GATT, simpan `OdometerValue` (Requirement 7.5, 22.7).

Perubahan orientasi ditangani Compose tanpa recreate Activity (`android:configChanges` mencakup `orientation|screenSize|screenLayout`) sehingga `ConnectionState`, `TelemetryState`, dan `OdometerValue` dipertahankan (Requirement 8.4). `LayoutManager` memilih komposisi berdasarkan `WindowSizeClass`/orientasi.

## Components and Interfaces

### Domain Layer (fungsi & logika murni)

```kotlin
// Hasil generik tanpa exception ke pemanggil
sealed interface ParseResult {
    data class Success(val frame: TelemetryFrame) : ParseResult
    data class Error(val kind: ParseErrorKind, val field: String?, val message: String) : ParseResult
}

enum class ParseErrorKind { EMPTY, TRUNCATED, SYNTAX, WRONG_TYPE, OUT_OF_RANGE }

interface TelemetryParser {
    // Requirement 25: tidak pernah melempar exception; field hilang diisi dari previous
    fun parse(json: String, previous: TelemetryFrame): ParseResult
}

interface TelemetrySerializer {
    // Requirement 26: format sama dengan payload ESP32
    fun serialize(frame: TelemetryFrame): String
}

class FrameAssembler {
    // Requirement 24: gabungkan fragmen, keluarkan JSON dengan kurung seimbang
    fun append(chunk: ByteArray): List<String>   // 0..n frame utuh
    var corruptPacketCount: Int; private set
}

object OdometerCalculator {
    // Requirement 7: jarak = v(km/h) * dt(jam), dt di-clamp ke 2 detik, monoton
    fun accumulate(current: Double, speedKmh: Int, dtMillis: Long): Double
}

object RidingStyleClassifier {
    // Requirement 14
    fun classify(input: RidingInput): RidingStyle   // ECO | NORMAL | POWER
}

object AlertEvaluator {
    // Requirement 15 & 16: histeresis shift & low-energy
    fun nextShiftAlert(active: Boolean, rpm: Int, shiftRpm: Int): Boolean
    fun nextLowEnergyAlert(active: Boolean, fuel: Int, threshold: Int): Boolean
}

object ServiceReminderCalculator {
    // Requirement 17
    fun remainingKm(lastServiceOdo: Double, intervalKm: Int, odometer: Double): Double
    fun status(remainingKm: Double): ServiceStatus   // OK | DUE_SOON | OVERDUE
}

object ThemeSelector {
    // Requirement 10.8 & 11: pilih tema + varian day/night
    fun resolveTheme(storedId: String?): BuiltInTheme
    fun resolveVariant(cfg: DayNightConfig, ctx: DayNightContext): ThemeVariant
}

object BackoffPolicy {
    // Requirement 23.1: 1,2,4,8,16,30,30,... detik
    fun delaySeconds(attemptIndex: Int): Int
}

object RpmSegmentMapper {
    // Requirement 3.2 & 3.4
    fun litSegments(rpm: Int, rpmMax: Int, totalSegments: Int = 20): Int
}

object RpmAngleMapper {
    // Requirement 2.4 & 2.5: sudut monoton, di-clamp ke RPM_Max
    fun angleDegrees(rpm: Int, rpmMax: Int, arcStart: Float, arcSweep: Float): Float
}

object SettingsValidator {
    // Requirement 12.6, 13.4, 16.1, 17.1
    fun validateRpmConfig(rpmMax: Int, redline: Int, shift: Int): ValidationResult
    fun validateOdometer(raw: String): ValidationResult
}
```

### Data Layer (adapter platform)

```kotlin
interface TelemetrySource {
    val frames: Flow<TelemetryFrame>
    val source: DataSource
}

class BleManager(...) {
    val connectionState: StateFlow<ConnectionState>
    val frames: Flow<TelemetryFrame>
    val corruptPacketCount: StateFlow<Int>
    fun start(); fun stop(); fun connect(); fun disconnect()
}

class SimulationEngine {
    fun frames(): Flow<TelemetryFrame>   // >= 10 Hz, semua field dalam rentang
}

class TelemetryRepository(
    bleManager: BleManager,
    simulationEngine: SimulationEngine,
    settingsStore: SettingsStore,
) {
    val telemetryState: StateFlow<TelemetryState>
    val dataSource: StateFlow<DataSource>
}

interface SettingsStore {
    val settings: Flow<SettingsState>
    suspend fun update(transform: (SettingsState) -> SettingsState)
    val odometer: Flow<Double>
    suspend fun setOdometer(km: Double)
}

interface MotionSensorService {
    val motion: Flow<MotionReading>   // leanAngle, gLat, gLong, >= 20 Hz
    fun calibrate(); fun resetMax()
    val sensorsAvailable: Boolean
}

interface MediaController {
    val nowPlaying: StateFlow<NowPlaying?>
    fun playPause(); fun next(); fun previous()
    val hasAccess: Boolean
}

interface MapProvider {
    @Composable fun MiniMap(modifier: Modifier, state: MiniMapState)
    fun openDirections(destination: String)   // Requirement 9.6
}

interface ClockProvider { val time: Flow<LocalTime>; val is24Hour: Boolean }

interface PermissionManager {
    fun status(permission: AppPermission): PermissionStatus
    fun request(permission: AppPermission)
    fun openAppSettings()
}
```

### UI Layer (Compose)

- `DashboardScreen` — menyusun komponen via `LayoutManager`; mengobservasi `DashboardUiState` dari `DashboardViewModel`.
- Komponen: `SpeedDisplay`, `RpmGauge` (Canvas arc + jarum beranimasi), `RpmBarMeter` (20 segmen), `IndicatorPanel`, `EnergyIndicator`, `ClockWidget`, `OdometerView`, `RidingStyleIndicator`, `ServiceReminderBadge`, `MediaControllerBar`, `LeanAngleWidget`, `DataSourceBadge`, `ConnectionStateBadge`, `MiniMapPanel`.
- `SettingsScreen` — form bertema: tema, Vehicle_Mode, RPM config, odometer awal, ambang alert, interval servis, beep, keep-screen-on, demo/fallback, kalibrasi, Auto_Day_Night.
- `Theme` — `DashboardTheme`/`ThemeConfig` menyediakan `MaterialTheme` + palet kustom (warna gradasi RPM, warna peringatan) melalui `CompositionLocal`.

### Pemetaan Komponen ke Requirement

| Komponen | Requirement |
| --- | --- |
| SpeedDisplay | 1 |
| RpmGauge / RpmAngleMapper | 2 |
| RpmBarMeter / RpmSegmentMapper | 3 |
| IndicatorPanel | 4, 23.4 |
| EnergyIndicator | 5, 16 |
| ClockWidget / ClockProvider | 6 |
| OdometerService / OdometerCalculator | 7, 13 |
| LayoutManager | 8 |
| MiniMapPanel / MapProvider | 9 |
| ThemeManager / ThemeSelector | 10, 11 |
| SettingsScreen / SettingsValidator | 12, 13, 16, 17, 20 |
| RidingStyleIndicator / RidingStyleClassifier | 14 |
| AlertManager / AlertEvaluator | 15, 16 |
| ServiceReminder / ServiceReminderCalculator | 17 |
| MediaController | 18 |
| MotionSensorService / LeanAngleWidget | 19 |
| SimulationEngine / DataSourceSelector | 21 |
| BleManager / FrameAssembler / BackoffPolicy | 22, 23, 24 |
| TelemetryParser / TelemetrySerializer | 25, 26 |
| PermissionManager | 27 |
| SettingsStore | 28 |
| Struktur proyek + README | 29 |

## Data Models

```kotlin
@Serializable
data class TelemetryFrame(
    val spd: Int,    // 0..300 km/h
    val rpm: Int,    // 0..20000
    val fuel: Int,   // 0..100 %
    val left: Int,   // 0 | 1
    val right: Int,  // 0 | 1
    val hb: Int,     // 0 | 1
) {
    companion object {
        val ZERO = TelemetryFrame(0, 0, 0, 0, 0, 0)
        val SPD = 0..300; val RPM = 0..20000; val FUEL = 0..100; val BOOL = 0..1
    }
}

data class TelemetryState(
    val frame: TelemetryFrame = TelemetryFrame.ZERO,
    val lastValidAtMillis: Long = 0,
    val isStale: Boolean = false,      // Requirement 23.4 (> 3 detik tanpa frame)
)

enum class ConnectionState { DISCONNECTED, SCANNING, CONNECTING, CONNECTED, RECONNECTING }
enum class DataSource { BLE, SIMULATION, NONE }
enum class VehicleMode { MANUAL_KARBU, DIGITAL_EV }
enum class RidingStyle { ECO, NORMAL, POWER }
enum class ServiceStatus { OK, DUE_SOON, OVERDUE }
enum class BuiltInTheme { EV_NEON_RGB, CYBER_CYAN, STEALTH_AMBER }
enum class ThemeVariant { DAY, NIGHT }
enum class DayNightSource { TIME, SYSTEM, LIGHT_SENSOR }

data class RidingInput(
    val rpm: Int, val rpmMax: Int,
    val accelKmhPerSec: Double,
    val speedKmh: Int,
    val lowRpmStableMillis: Long,
)

data class DayNightConfig(
    val enabled: Boolean,
    val source: DayNightSource,
    val dayStart: LocalTime = LocalTime.of(6, 0),
    val nightStart: LocalTime = LocalTime.of(18, 0),
    val manualVariant: ThemeVariant = ThemeVariant.NIGHT,
)

data class SettingsState(
    val themeId: BuiltInTheme = BuiltInTheme.EV_NEON_RGB,
    val dayNight: DayNightConfig = DayNightConfig(false, DayNightSource.TIME),
    val vehicleMode: VehicleMode = VehicleMode.MANUAL_KARBU,
    val rpmMax: Int = 12000,
    val redlineRpm: Int = 9500,
    val shiftRpm: Int = 9000,
    val rpmConfigManuallySet: Boolean = false,
    val odometerKm: Double = 0.0,
    val lowEnergyThreshold: Int = 15,     // 5..50
    val serviceIntervalKm: Int = 2000,    // 500..20000
    val lastServiceOdoKm: Double = 0.0,
    val beepShiftAlert: Boolean = false,
    val beepLowEnergy: Boolean = false,
    val keepScreenOn: Boolean = true,
    val demoMode: Boolean = false,
    val autoSimulationFallback: Boolean = true,
    val miniMapEnabled: Boolean = false,
    val leanCalibrationOffset: Float = 0f,
)

data class MotionReading(val leanAngleDeg: Float, val gLat: Float, val gLong: Float)
data class NowPlaying(val title: String, val artist: String)
```

### Format Payload JSON ESP32

Contoh payload (acuan firmware, Requirement 29.4):

```json
{"spd":42,"rpm":6200,"fuel":78,"left":0,"right":1,"hb":0}
```

- Service UUID: `4fafc201-1fb5-459e-8fcc-c5c9c331914b`
- Characteristic UUID: `beb5483e-36e1-4688-b7f5-ea07361b26a8`
- Nama perangkat: `BeatDigital_ESP32`, MTU diminta 185 byte.

### Skema Penyimpanan (DataStore Preferences)

Setiap field `SettingsState` dipetakan ke satu `Preferences.Key`. `OdometerValue` disimpan sebagai `doublePreferencesKey("odometer_km")`. Pembacaan memakai nilai bawaan bila key tidak ada atau bertipe salah (Requirement 28.4).

## Correctness Properties

*A property is a characteristic or behavior that should hold true across all valid executions of a system — essentially, a formal statement about what the system should do. Properties serve as the bridge between human-readable specifications and machine-verifiable correctness guarantees.*

Properti berikut diturunkan dari acceptance criteria yang bersifat logika murni (lihat prework). Masing-masing ditujukan untuk satu property-based test (Kotest `checkAll`, minimal 100 iterasi).

### Property 1: Telemetry round-trip (serialize lalu parse adalah identitas)

*For all* `TelemetryFrame` valid `f`, `parse(serialize(f), previous)` menghasilkan `ParseResult.Success(f)` yang sama dengan `f`, untuk `previous` apa pun.

**Validates: Requirements 26.2, 25.1**

### Property 2: Telemetry parse stabil melalui serialisasi

*For all* teks JSON valid yang berhasil diurai menjadi `p1`, mengurai `serialize(p1)` kembali menghasilkan `TelemetryFrame` yang sama dengan `p1`.

**Validates: Requirements 26.3**

### Property 3: Field hilang memakai nilai sebelumnya

*For all* `TelemetryFrame` `f`, `previous` `p`, dan subset field yang dihapus dari JSON `f`, hasil parse memakai nilai dari `p` untuk setiap field yang hilang dan nilai dari `f` untuk field yang ada.

**Validates: Requirements 25.2**

### Property 4: Field tak dikenal diabaikan

*For all* `TelemetryFrame` valid `f` dan kumpulan pasangan key asing (di luar `spd,rpm,fuel,left,right,hb`), mengurai JSON `f` dengan field asing tersebut menghasilkan `TelemetryFrame` yang sama dengan mengurai JSON `f` tanpa field asing.

**Validates: Requirements 25.3**

### Property 5: Parser tidak pernah melempar exception

*For all* string masukan sembarang, `parse` mengembalikan `ParseResult.Success` atau `ParseResult.Error` tanpa pernah melempar exception ke pemanggil.

**Validates: Requirements 25.7**

### Property 6: Frame assembler mempertahankan JSON lintas fragmentasi

*For all* barisan teks JSON valid yang digabung lalu dipecah menjadi fragmen berukuran sembarang antara 1 dan 512 byte, urutan frame yang dikeluarkan `FrameAssembler` identik dan berurutan dengan barisan JSON asli (termasuk membuang karakter non-JSON sebelum "{" dan memisahkan beberapa objek dalam satu notifikasi).

**Validates: Requirements 24.5, 24.1, 24.2, 24.4**

### Property 7: Akumulasi odometer sesuai v×Δt dengan clamp Δt

*For all* kecepatan `v` ≥ 0 dan Δt ≥ 0, `accumulate(cur, v, dt)` menambah `cur` sebesar `v × min(dt, 2000ms)` dikonversi ke jam, sehingga hasil selalu ≥ `cur`.

**Validates: Requirements 7.1, 7.2**

### Property 8: Odometer tidak pernah berkurang

*For all* barisan pasangan (kecepatan ≥ 0, Δt ≥ 0), melakukan akumulasi berurutan menghasilkan nilai odometer yang monoton tidak menurun pada setiap langkah.

**Validates: Requirements 7.3**

### Property 9: Pemetaan segmen RPM eksak dan monoton

*For all* `rpm` ≥ 0 dan `rpmMax` ≥ 1, `litSegments(rpm, rpmMax, 20)` sama dengan `floor(min(rpm, rpmMax) / rpmMax × 20)`, selalu berada di rentang 0..20, dan tidak menurun seiring kenaikan `rpm`.

**Validates: Requirements 3.2, 3.4**

### Property 10: Sudut jarum RPM monoton dan ter-clamp

*For all* pasangan `rpm` `a ≤ b` dengan `rpmMax` ≥ 1, `angleDegrees(a) ≤ angleDegrees(b)`, dan untuk setiap `rpm > rpmMax`, `angleDegrees(rpm) = angleDegrees(rpmMax)`.

**Validates: Requirements 2.5, 2.4**

### Property 11: Histeresis Shift_Alert

*For all* status sebelumnya, `rpm`, dan `shiftRpm`: `nextShiftAlert` bernilai true ketika `rpm ≥ shiftRpm`, false ketika `rpm < shiftRpm − 200`, dan mempertahankan status sebelumnya di zona antara keduanya.

**Validates: Requirements 15.1, 15.2**

### Property 12: Histeresis Low_Energy_Alert

*For all* status sebelumnya, `fuel`, dan `threshold`: `nextLowEnergyAlert` bernilai true ketika `fuel ≤ threshold`, false ketika `fuel > threshold + 3`, dan mempertahankan status sebelumnya di zona antara keduanya.

**Validates: Requirements 16.2, 16.3**

### Property 13: Klasifikasi gaya berkendara konsisten dan tunggal

*For all* `RidingInput`, `RidingStyleClassifier.classify` mengembalikan tepat satu `RidingStyle` sesuai aturan prioritas: POWER bila `rpm ≥ 70% rpmMax` atau akselerasi `≥ 5 km/h/s`; ECO bila kondisi POWER tidak terpenuhi dan `speed > 0`, `rpm < 50% rpmMax`, serta |perubahan kecepatan| `< 2 km/h/s` selama ≥ 3 detik; selain itu NORMAL.

**Validates: Requirements 14.1, 14.2, 14.3**

### Property 14: Perhitungan sisa jarak servis dan status

*For all* `lastServiceOdo`, `intervalKm`, dan `odometer`, `remainingKm` sama dengan `lastServiceOdo + intervalKm − odometer`, dan `status(remainingKm)` bernilai OVERDUE ketika `remainingKm ≤ 0`, DUE_SOON ketika `1 ≤ remainingKm ≤ 200`, serta OK selain itu.

**Validates: Requirements 17.2, 17.3, 17.4**

### Property 15: Backoff reconnect eksponensial dengan batas 30 detik

*For all* indeks percobaan `i ≥ 0`, `BackoffPolicy.delaySeconds(i)` sama dengan `min(2^i, 30)` mengikuti urutan 1, 2, 4, 8, 16, 30, 30, … dan tidak pernah menurun.

**Validates: Requirements 23.1**

### Property 16: Pemilihan Data_Source

*For all* kombinasi `demoMode`, `connectionState`, dan `autoSimulationFallback`, `DataSourceSelector` menghasilkan: SIMULATION bila `demoMode` aktif; selain itu BLE bila `CONNECTED`; selain itu SIMULATION bila `autoSimulationFallback` aktif; selain itu NONE.

**Validates: Requirements 21.1, 21.2, 21.3, 21.4**

### Property 17: Frame simulasi selalu dalam rentang valid

*For all* langkah waktu/seed yang diberikan ke `SimulationEngine`, setiap `TelemetryFrame` yang dihasilkan memiliki `spd ∈ 0..300`, `rpm ∈ 0..20000`, `fuel ∈ 0..100`, dan `left, right, hb ∈ {0, 1}`.

**Validates: Requirements 21.6**

### Property 18: Pemilihan tema untuk identitas tak dikenal

*For all* string identitas tema sembarang, `ThemeSelector.resolveTheme` mengembalikan `BuiltInTheme` yang cocok bila string dikenal, dan `EV_NEON_RGB` bila string null, kosong, atau tidak dikenal.

**Validates: Requirements 10.8**

### Property 19: Varian Day/Night berbasis waktu

*For all* `LocalTime` `t` dengan sumber TIME dan rentang `dayStart < nightStart`, `resolveVariant` mengembalikan DAY bila `dayStart ≤ t < nightStart` dan NIGHT selain itu.

**Validates: Requirements 11.2**

### Property 20: Validasi konfigurasi RPM

*For all* `rpmMax`, `redline`, `shift`, `validateRpmConfig` bernilai valid jika dan hanya jika `1000 ≤ rpmMax ≤ 20000` serta `redline ≤ rpmMax` dan `shift ≤ rpmMax`; selain itu menghasilkan error yang menyebutkan rentang valid.

**Validates: Requirements 12.6**

### Property 21: Validasi odometer awal

*For all* masukan odometer, `validateOdometer` bernilai valid jika dan hanya jika masukan berupa angka dengan `0.0 ≤ nilai ≤ 999999.9`; nilai bukan angka, negatif, atau di atas batas ditolak.

**Validates: Requirements 13.4**

### Property 22: Round-trip penyimpanan pengaturan

*For all* `SettingsState` valid, menulis seluruh field ke `SettingsStore` lalu membacanya kembali menghasilkan `SettingsState` yang sama (round-trip property).

**Validates: Requirements 28.3**

## Error Handling

### BLE

- **Bluetooth mati**: `ConnectionState = DISCONNECTED`; tampilkan permintaan menyalakan Bluetooth (Requirement 22.6).
- **Layanan/characteristic tidak ditemukan**: putus koneksi, tampilkan "Layanan telemetri tidak ditemukan" (Requirement 22.4).
- **Scan gagal/timeout 10 detik**: hentikan scan, tunggu 5 detik, ulangi (Requirement 22.5).
- **Disconnect tak terduga**: `RECONNECTING` + `BackoffPolicy` (Requirement 23.1); `onCharacteristicChanged(gatt, characteristic, value)` (overload API 33) dipakai untuk mendapatkan byte dengan aman, dengan fallback ke `characteristic.value` pada versi lama. [BluetoothGattCallback](https://developer.android.com/reference/android/bluetooth/BluetoothGattCallback) (konten dirangkum untuk kepatuhan lisensi).
- **MTU tidak dikabulkan**: tetap lanjut; `FrameAssembler` menangani fragmentasi apa pun ukuran notifikasi.
- **Data basi > 3 detik**: tampilkan "DATA TERTUNDA" dan redupkan indikator (Requirement 23.4).

### Parsing & Framing

- `TelemetryParser` mengembalikan `ParseResult.Error` (bukan exception) untuk JSON kosong, terpotong, sintaks salah, tipe salah, atau di luar rentang; `TelemetryState` tidak berubah dan `corruptPacketCount` bertambah (Requirement 25.4–25.7, 25.6).
- `FrameAssembler` mengosongkan buffer dan menambah `corruptPacketCount` bila buffer > 512 byte tanpa frame utuh (Requirement 24.3).

### Penyimpanan

- DataStore membaca per-key dengan nilai bawaan bila key hilang/bertipe salah; error dicatat ke log (Requirement 28.4).

### Sensor, Peta, Media, Izin

- Tidak ada accelerometer/gyroscope → widget Lean_Angle menampilkan "Sensor tidak tersedia" (Requirement 19.6).
- Sumber LIGHT_SENSOR tanpa sensor cahaya → fallback ke TIME + pesan di Settings (Requirement 11.5).
- Izin lokasi belum diberikan → Mini_Map_Panel menampilkan penjelasan + tombol minta izin (Requirement 9.4); internet tidak ada → "Peta offline" + koordinat terakhir (Requirement 9.5).
- Izin Bluetooth ditolak → tetap jalan dengan SIMULATION/NONE + tombol minta ulang (Requirement 27.7); ditolak permanen → tombol buka pengaturan aplikasi (Requirement 27.8).
- Media tanpa akses `NotificationListener`/`MEDIA_CONTENT_CONTROL` → kontrol tetap tampil namun metadata kosong; minta pengguna mengaktifkan akses. [MediaSessionManager](https://developer.android.com/reference/android/media/session/MediaSessionManager) (dirangkum untuk kepatuhan lisensi).

## Testing Strategy

Pendekatan ganda: **property-based tests** untuk logika murni yang bervariasi terhadap input, dan **unit/UI/integration tests** untuk contoh, edge case, dan titik integrasi platform.

### Property-Based Testing

- Pustaka: **Kotest** property testing (`io.kotest:kotest-property`) dengan `checkAll`/`forAll`. Tidak mengimplementasikan PBT dari nol. [Kotest proptest](https://kotest.io/docs/proptest/property-based-testing.html) (dirangkum untuk kepatuhan lisensi).
- Minimal **100 iterasi** per properti: `checkAll(PropTestConfig(iterations = 100), genA, genB) { ... }`.
- Setiap property test diberi komentar penanda mengikuti format:
  `// Feature: ev-motor-dashboard, Property {number}: {property_text}`
- Setiap properti pada bagian Correctness Properties diimplementasikan oleh **satu** property test:
  - Property 1–5 → `TelemetryParser`/`TelemetrySerializer` (generator `TelemetryFrame` dalam rentang; generator string arbitrary untuk Property 5).
  - Property 6 → `FrameAssembler` (generator barisan JSON valid + strategi fragmentasi 1..512 byte).
  - Property 7–8 → `OdometerCalculator` (generator kecepatan & Δt, termasuk Δt > 2 detik).
  - Property 9–10 → `RpmSegmentMapper` & `RpmAngleMapper`.
  - Property 11–12 → `AlertEvaluator` (zona histeresis).
  - Property 13 → `RidingStyleClassifier`.
  - Property 14 → `ServiceReminderCalculator`.
  - Property 15 → `BackoffPolicy`.
  - Property 16 → `DataSourceSelector` (ekshaustif atas enum/boolean).
  - Property 17 → `SimulationEngine` (banyak langkah waktu).
  - Property 18–19 → `ThemeSelector`.
  - Property 20–21 → `SettingsValidator`.
  - Property 22 → `SettingsStore` round-trip (via serializer model murni atau DataStore test dengan file sementara).

### Unit & Edge-Case Tests

- Edge case eksplisit yang tidak dijadikan properti: buffer assembler > 512 byte (24.3), input parser rusak/out-of-range per field (25.4, 25.5), fallback LIGHT_SENSOR (11.5), data rusak di DataStore (28.4), stale > 3 detik (23.4), default nilai per Vehicle_Mode (12.4).
- Fokus unit test pada contoh representatif dan titik integrasi; hindari duplikasi cakupan yang sudah dijamin property test.

### UI Tests (Compose)

- `createComposeRule` untuk SpeedDisplay (1.1, 1.4), IndicatorPanel (4.1–4.4), EnergyIndicator label per mode (5.2, 5.3), DataSource badge (21.7), ClockWidget format (6.x).
- Tata letak responsif landscape/portrait dan lebar 360 dp (8.1, 8.2, 8.5) diuji dengan konfigurasi perangkat berbeda; pertahankan state saat rotasi (8.4) via `configChanges`.
- Kontras ≥ 7:1 (1.3) diuji dengan perhitungan rasio kontras atas palet tiap tema/varian.

### Integration & Smoke Tests

- BLE: fake `BluetoothGatt`/sumber byte untuk alur scan→connect→MTU→notify (22.x) dan auto-reconnect (23.1–23.3); 1–3 contoh, bukan PBT.
- Media (18.x): fake `MediaController` memverifikasi perintah play/pause/next/previous terkirim.
- Peta (9.x): fake `MapProvider` memverifikasi `openDirections` dipanggil; smoke test bahwa `BuildConfig` API key terbaca dari secrets (9.8) — tanpa memuat tile nyata.
- Smoke/struktur (27.x, 29.x): verifikasi manifest mendeklarasikan izin sesuai API level, fitur `bluetooth_le` non-wajib, dan `gradlew assembleDebug` menghasilkan APK.

### Mengapa sebagian requirement tidak memakai PBT

Requirement UI/layout (1, 4, 5, 6, 8, 20), integrasi platform (9, 18, 22, 27), dan setup/dokumentasi (29) tidak memiliki pernyataan "untuk semua input X berlaku P(X)" yang bermakna — perilakunya tidak bervariasi secara berarti terhadap input atau menguji perilaku layanan eksternal. Requirement tersebut memakai UI test, integration test dengan 1–3 contoh, atau smoke test, sesuai panduan kapan PBT tidak sesuai.
