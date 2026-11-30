# Requirements Document

## Introduction

Dokumen ini mendefinisikan kebutuhan aplikasi Android **EV Motor Dashboard**, yaitu dashboard digital sepeda motor yang menerima data telemetri dari mikrokontroler ESP32 melalui Bluetooth Low Energy (BLE). Aplikasi mendukung motor dengan speedometer mekanis/analog (contoh: Honda Beat Karbu 2012) dan motor digital/EV (contoh: Polytron Fox-R / Fox 350), serta berjalan pada orientasi Landscape dan Portrait.

Batasan teknis yang diminta pengguna dan berlaku untuk seluruh proyek:

- Bahasa Kotlin, UI Jetpack Compose dengan Material 3.
- Penyimpanan pengaturan menggunakan DataStore Preferences.
- Arsitektur modular yang bisa di-build di Kiro IDE dan Android Studio menggunakan Gradle.
- Target perangkat: Android 8.0 (API 26) ke atas, dengan target SDK terbaru yang stabil (API 34 atau lebih baru).

Asumsi yang dipakai pada versi awal ini (dapat direvisi):

- Koneksi BLE, akumulasi odometer, dan sensor gerak aktif hanya selama aplikasi berada di foreground.
- Nilai `left`, `right`, dan `hb` dari ESP32 mencerminkan kondisi lampu fisik saat itu (ESP32 membaca kabel lampu yang sudah berkedip), sehingga aplikasi menampilkan nilai apa adanya.
- Jarak tempuh selama Simulation_Mode tidak ditambahkan ke odometer persisten agar odometer asli tidak tercemar data simulasi.
- Field `fuel` pada payload dipakai sebagai level bensin pada mode Manual/Karbu dan sebagai level baterai pada mode Digital/EV.

## Glossary

- **Dashboard_App**: Aplikasi Android EV Motor Dashboard secara keseluruhan.
- **Dashboard_Screen**: Layar utama yang menampilkan gauge, indikator, dan widget saat berkendara.
- **Settings_Screen**: Layar pengaturan tempat pengguna mengubah tema, mode kendaraan, ambang batas, dan opsi lainnya.
- **Settings_Store**: Komponen penyimpanan persisten pengaturan dan nilai odometer berbasis DataStore Preferences.
- **ESP32_Device**: Perangkat BLE peripheral bernama "BeatDigital_ESP32" yang mengirim data telemetri.
- **BLE_Manager**: Komponen yang memindai, menghubungkan, berlangganan notifikasi, dan menghubungkan ulang ke ESP32_Device.
- **Telemetry_Service_UUID**: UUID layanan BLE "4fafc201-1fb5-459e-8fcc-c5c9c331914b".
- **Telemetry_Characteristic_UUID**: UUID characteristic BLE "beb5483e-36e1-4688-b7f5-ea07361b26a8" yang mengirim payload telemetri melalui notifikasi.
- **Connection_State**: Status koneksi BLE dengan nilai DISCONNECTED, SCANNING, CONNECTING, CONNECTED, atau RECONNECTING.
- **Frame_Assembler**: Komponen yang menggabungkan potongan (fragmen) notifikasi BLE menjadi satu teks JSON utuh.
- **Telemetry_Parser**: Komponen yang mengubah teks JSON menjadi Telemetry_Frame.
- **Telemetry_Serializer**: Komponen yang mengubah Telemetry_Frame menjadi teks JSON dengan format yang sama dengan payload ESP32 (dipakai untuk simulasi, logging, dan pengujian round-trip).
- **Telemetry_Frame**: Satu paket data telemetri berisi `spd` (kecepatan km/h, bilangan bulat 0–300), `rpm` (bilangan bulat 0–20000), `fuel` (persentase bilangan bulat 0–100), `left`, `right`, dan `hb` (masing-masing 0 atau 1).
- **Telemetry_State**: Kondisi telemetri terkini yang ditampilkan Dashboard_Screen, dibentuk dari Telemetry_Frame valid terakhir.
- **Data_Source**: Sumber Telemetry_State yang aktif, bernilai BLE, SIMULATION, atau NONE.
- **Simulation_Engine**: Komponen yang menghasilkan Telemetry_Frame sintetis secara otomatis untuk pengujian tanpa ESP32_Device.
- **Simulation_Mode**: Kondisi saat Data_Source bernilai SIMULATION.
- **Demo_Mode**: Opsi di Settings_Screen yang memaksa Data_Source menjadi SIMULATION.
- **Auto_Simulation_Fallback**: Opsi di Settings_Screen yang mengaktifkan Simulation_Mode secara otomatis ketika BLE tidak berstatus CONNECTED.
- **Speed_Display**: Komponen yang menampilkan kecepatan dalam km/h berukuran besar.
- **RPM_Gauge**: Gauge RPM analog berbentuk arc/radial dengan jarum/indikator dan zona redline.
- **RPM_Bar_Meter**: Indikator RPM manual berbentuk bar bersegmen RGB bertahap dari rendah ke tinggi.
- **RPM_Max**: Nilai RPM tertinggi pada skala RPM_Gauge dan RPM_Bar_Meter, dapat diatur pengguna (1000–20000).
- **Redline_RPM**: Batas awal zona redline pada RPM_Gauge, dapat diatur pengguna (lebih kecil atau sama dengan RPM_Max).
- **Shift_RPM**: Ambang RPM yang memicu Shift_Alert, dapat diatur pengguna (lebih kecil atau sama dengan RPM_Max).
- **Indicator_Panel**: Komponen yang menampilkan indikator Sein Kiri, Sein Kanan, dan Lampu Jauh (High Beam).
- **Energy_Indicator**: Komponen yang menampilkan level bensin (%) atau baterai (%) sesuai Vehicle_Mode.
- **Clock_Widget**: Komponen jam digital yang menampilkan waktu sistem HP.
- **Odometer_Service**: Komponen yang mengakumulasi jarak tempuh dari kecepatan dikali selang waktu (v × Δt) dan menyimpannya ke Settings_Store.
- **Odometer_Value**: Total jarak tempuh dalam km dengan resolusi 0,1 km, rentang 0,0–999999,9 km.
- **Layout_Manager**: Komponen yang memilih tata letak Dashboard_Screen berdasarkan orientasi layar.
- **Mini_Map_Panel**: Panel peta mini dan petunjuk arah yang memakai lokasi dan layanan peta dari HP.
- **Map_Provider**: Antarmuka abstraksi penyedia peta/navigasi sehingga implementasi peta dapat diganti tanpa mengubah Dashboard_Screen.
- **Theme_Manager**: Komponen pusat yang menyediakan konfigurasi tema aktif (DashboardTheme / ThemeConfig) ke seluruh UI.
- **Built_In_Theme**: Salah satu dari tiga tema bawaan: EV_Neon_RGB, Cyber_Cyan, dan Stealth_Amber.
- **Auto_Day_Night**: Opsi yang memilih varian tema Day atau Night secara otomatis berdasarkan sumber yang dikonfigurasi (TIME, SYSTEM, atau LIGHT_SENSOR).
- **Vehicle_Mode**: Mode kendaraan bernilai MANUAL_KARBU atau DIGITAL_EV.
- **Riding_Style_Indicator**: Komponen yang menampilkan status gaya berkendara ECO, NORMAL, atau POWER.
- **Alert_Manager**: Komponen yang mengelola Shift_Alert dan Low_Energy_Alert, termasuk bunyi beep opsional.
- **Shift_Alert**: Peringatan visual (dan audio opsional) saat RPM mencapai atau melewati Shift_RPM.
- **Low_Energy_Alert**: Peringatan saat level bensin/baterai berada pada atau di bawah ambang yang diatur pengguna.
- **Service_Reminder**: Komponen pengingat servis berbasis Odometer_Value dan interval servis.
- **Media_Controller**: Kontrol musik ringkas (Play/Pause, Previous, Next) di Dashboard_Screen.
- **Motion_Sensor_Service**: Komponen yang membaca accelerometer dan gyroscope HP untuk menghitung Lean_Angle dan G_Force.
- **Lean_Angle**: Sudut kemiringan motor ke kiri/kanan dalam derajat relatif terhadap titik nol hasil kalibrasi.
- **G_Force**: Percepatan lateral dan longitudinal dalam satuan g.
- **Permission_Manager**: Komponen yang memeriksa dan meminta izin runtime Android.

## Requirements

### Requirement 1: Tampilan Kecepatan

**User Story:** Sebagai pengendara, saya ingin melihat kecepatan dalam ukuran besar, sehingga saya dapat membacanya sekilas saat berkendara.

#### Acceptance Criteria

1. THE Speed_Display SHALL menampilkan nilai `spd` dari Telemetry_State sebagai bilangan bulat dengan satuan "km/h" di area utama Dashboard_Screen.
2. WHEN Telemetry_State berubah, THE Speed_Display SHALL menampilkan nilai kecepatan baru dalam waktu 100 ms sejak Telemetry_Frame diterima.
3. THE Speed_Display SHALL menampilkan angka kecepatan dengan rasio kontras minimal 7:1 terhadap latar belakang pada setiap Built_In_Theme dan setiap varian Day/Night.
4. WHILE Data_Source bernilai NONE, THE Speed_Display SHALL menampilkan nilai "0" beserta label status "TIDAK TERHUBUNG".

### Requirement 2: RPM Analog Gauge

**User Story:** Sebagai pengendara, saya ingin melihat RPM dalam bentuk gauge analog dengan jarum yang bergerak halus, sehingga saya dapat merasakan putaran mesin seperti panel instrumen asli.

#### Acceptance Criteria

1. THE RPM_Gauge SHALL menampilkan skala RPM berbentuk arc dari 0 hingga RPM_Max beserta label angka skala.
2. THE RPM_Gauge SHALL menampilkan zona redline berwarna berbeda dari Redline_RPM hingga RPM_Max.
3. WHEN nilai `rpm` pada Telemetry_State berubah, THE RPM_Gauge SHALL menggerakkan jarum dari posisi sebelumnya ke posisi baru menggunakan interpolasi animasi dengan durasi antara 100 ms dan 300 ms.
4. IF nilai `rpm` melebihi RPM_Max, THEN THE RPM_Gauge SHALL menempatkan jarum pada posisi RPM_Max.
5. FOR ALL nilai `rpm` antara 0 dan RPM_Max, THE RPM_Gauge SHALL menghasilkan sudut jarum yang naik secara monoton seiring kenaikan nilai `rpm`.
6. THE RPM_Gauge SHALL menampilkan nilai `rpm` numerik di dalam area gauge.

### Requirement 3: RPM Segmented Bar Meter

**User Story:** Sebagai pengendara, saya ingin indikator RPM berupa bar bersegmen RGB bertahap, sehingga saya dapat membaca tingkat putaran mesin dengan cepat tanpa membaca angka.

#### Acceptance Criteria

1. THE RPM_Bar_Meter SHALL menampilkan 20 segmen yang tersusun berurutan dari RPM rendah ke RPM tinggi.
2. WHEN nilai `rpm` pada Telemetry_State berubah, THE RPM_Bar_Meter SHALL menyalakan sejumlah segmen sebesar floor(min(rpm, RPM_Max) / RPM_Max × 20).
3. THE RPM_Bar_Meter SHALL mewarnai segmen dengan gradasi warna dari tema aktif, dimulai dari warna zona rendah, warna zona menengah, hingga warna zona redline untuk segmen yang mewakili RPM pada atau di atas Redline_RPM.
4. FOR ALL pasangan nilai `rpm` a dan b dengan a ≤ b, THE RPM_Bar_Meter SHALL menyalakan jumlah segmen untuk a yang lebih kecil atau sama dengan jumlah segmen untuk b.

### Requirement 4: Indikator Sein dan Lampu Jauh

**User Story:** Sebagai pengendara, saya ingin melihat status sein kiri, sein kanan, dan lampu jauh, sehingga saya mengetahui kondisi lampu motor.

#### Acceptance Criteria

1. WHEN nilai `left` pada Telemetry_State bernilai 1, THE Indicator_Panel SHALL menampilkan ikon Sein Kiri dalam keadaan menyala.
2. WHEN nilai `right` pada Telemetry_State bernilai 1, THE Indicator_Panel SHALL menampilkan ikon Sein Kanan dalam keadaan menyala.
3. WHEN nilai `hb` pada Telemetry_State bernilai 1, THE Indicator_Panel SHALL menampilkan ikon Lampu Jauh dalam keadaan menyala dengan warna biru.
4. WHEN nilai `left`, `right`, atau `hb` pada Telemetry_State bernilai 0, THE Indicator_Panel SHALL menampilkan ikon terkait dalam keadaan redup.

### Requirement 5: Indikator Bensin / Baterai

**User Story:** Sebagai pengendara, saya ingin melihat level bensin atau baterai dalam persen, sehingga saya tahu kapan harus mengisi bahan bakar atau mengisi daya.

#### Acceptance Criteria

1. THE Energy_Indicator SHALL menampilkan nilai `fuel` dari Telemetry_State dalam satuan persen beserta bar level visual.
2. WHILE Vehicle_Mode bernilai MANUAL_KARBU, THE Energy_Indicator SHALL menampilkan label "BENSIN" dan ikon bahan bakar.
3. WHILE Vehicle_Mode bernilai DIGITAL_EV, THE Energy_Indicator SHALL menampilkan label "BATERAI" dan ikon baterai.

### Requirement 6: Jam Digital

**User Story:** Sebagai pengendara, saya ingin melihat jam di dashboard, sehingga saya tidak perlu membuka layar lain untuk mengetahui waktu.

#### Acceptance Criteria

1. THE Clock_Widget SHALL menampilkan waktu sistem HP dalam format jam dan menit.
2. WHEN pergantian menit terjadi pada waktu sistem HP, THE Clock_Widget SHALL memperbarui tampilan waktu dalam waktu 1 detik.
3. THE Clock_Widget SHALL mengikuti pengaturan format 12 jam atau 24 jam pada sistem HP.

### Requirement 7: Akumulasi Odometer

**User Story:** Sebagai pengendara, saya ingin odometer bertambah otomatis sesuai jarak yang ditempuh, sehingga saya memiliki catatan total jarak tempuh motor.

#### Acceptance Criteria

1. WHILE Data_Source bernilai BLE, WHEN Telemetry_Frame valid diterima, THE Odometer_Service SHALL menambahkan jarak sebesar kecepatan (km/h) × Δt (jam) ke Odometer_Value, dengan Δt adalah selang waktu sejak Telemetry_Frame valid sebelumnya.
2. IF Δt antara dua Telemetry_Frame valid melebihi 2 detik, THEN THE Odometer_Service SHALL memakai Δt sebesar 2 detik untuk perhitungan jarak tersebut.
3. FOR ALL urutan Telemetry_Frame valid dengan kecepatan ≥ 0, THE Odometer_Service SHALL menghasilkan Odometer_Value yang tidak pernah berkurang.
4. WHEN akumulasi jarak menambah Odometer_Value sebesar minimal 0,1 km sejak penyimpanan terakhir, THE Odometer_Service SHALL menyimpan Odometer_Value ke Settings_Store.
5. WHEN Dashboard_App berpindah ke background, THE Odometer_Service SHALL menyimpan Odometer_Value terkini ke Settings_Store.
6. WHEN Dashboard_App dijalankan, THE Odometer_Service SHALL memuat Odometer_Value terakhir dari Settings_Store.
7. WHILE Data_Source bernilai SIMULATION, THE Odometer_Service SHALL mengakumulasi jarak simulasi pada nilai terpisah yang tidak disimpan ke Settings_Store.
8. THE Dashboard_Screen SHALL menampilkan Odometer_Value dalam satuan km dengan satu angka desimal.

### Requirement 8: Tata Letak Responsif Landscape dan Portrait

**User Story:** Sebagai pengendara, saya ingin dashboard tampil rapi di mode Landscape maupun Portrait, sehingga saya bisa memasang HP dengan orientasi apa pun.

#### Acceptance Criteria

1. WHILE orientasi layar adalah Landscape, THE Layout_Manager SHALL menyusun Speed_Display di bagian tengah dengan RPM_Gauge dan widget pendukung di sisi kiri dan kanan.
2. WHILE orientasi layar adalah Portrait, THE Layout_Manager SHALL menyusun RPM_Gauge dan Speed_Display di bagian atas dengan widget pendukung bertumpuk secara vertikal di bawahnya.
3. WHEN orientasi layar berubah, THE Layout_Manager SHALL menerapkan tata letak yang sesuai dalam waktu 500 ms.
4. WHEN orientasi layar berubah, THE Dashboard_App SHALL mempertahankan Connection_State, Telemetry_State, dan Odometer_Value tanpa memutus koneksi BLE.
5. THE Layout_Manager SHALL menampilkan seluruh komponen Dashboard_Screen tanpa terpotong pada layar dengan lebar terkecil 360 dp di kedua orientasi.

### Requirement 9: Mini Map dan Petunjuk Arah

**User Story:** Sebagai pengendara, saya ingin melihat peta mini dan petunjuk arah dari HP di dashboard, sehingga saya bisa bernavigasi tanpa berpindah aplikasi.

#### Acceptance Criteria

1. WHERE opsi Mini Map diaktifkan di Settings_Screen, THE Dashboard_Screen SHALL menampilkan Mini_Map_Panel.
2. THE Dashboard_Screen SHALL menyediakan tombol toggle untuk menampilkan atau menyembunyikan Mini_Map_Panel secara langsung.
3. WHILE izin lokasi diberikan dan koneksi internet tersedia, THE Mini_Map_Panel SHALL menampilkan peta yang berpusat pada lokasi HP dan memperbarui posisi minimal setiap 2 detik.
4. IF izin lokasi belum diberikan, THEN THE Mini_Map_Panel SHALL menampilkan pesan penjelasan dan tombol untuk meminta izin lokasi.
5. IF koneksi internet tidak tersedia, THEN THE Mini_Map_Panel SHALL menampilkan status "Peta offline" dan tetap menampilkan koordinat lokasi terakhir yang diketahui.
6. WHEN pengguna memasukkan tujuan dan menekan tombol navigasi, THE Mini_Map_Panel SHALL meminta Map_Provider membuka petunjuk arah menuju tujuan tersebut.
7. THE Mini_Map_Panel SHALL mengakses layanan peta hanya melalui antarmuka Map_Provider.
8. THE Dashboard_App SHALL membaca kunci API layanan peta dari konfigurasi build di luar kode sumber yang di-commit.

### Requirement 10: Sistem Tema Dinamis

**User Story:** Sebagai pengguna, saya ingin mengganti tema dashboard dari menu Settings, sehingga tampilan sesuai selera saya.

#### Acceptance Criteria

1. THE Theme_Manager SHALL menyediakan konfigurasi tema terpusat yang berisi warna latar, warna teks, warna aksen, warna gradasi RPM, dan warna peringatan untuk setiap Built_In_Theme.
2. THE Theme_Manager SHALL menyediakan Built_In_Theme EV_Neon_RGB dengan aksen gradasi cyan, electric blue, magenta/violet, dan amber.
3. THE Theme_Manager SHALL menyediakan Built_In_Theme Cyber_Cyan dengan aksen biru-cyan elektrik.
4. THE Theme_Manager SHALL menyediakan Built_In_Theme Stealth_Amber dengan aksen oranye-merah hangat.
5. WHEN pengguna memilih tema di Settings_Screen, THE Theme_Manager SHALL menerapkan tema tersebut ke seluruh layar Dashboard_App dalam waktu 500 ms tanpa memulai ulang aplikasi.
6. WHEN pengguna memilih tema di Settings_Screen, THE Settings_Store SHALL menyimpan identitas tema yang dipilih.
7. WHEN Dashboard_App dijalankan, THE Theme_Manager SHALL menerapkan tema yang tersimpan di Settings_Store.
8. IF Settings_Store tidak berisi tema tersimpan atau berisi identitas tema yang tidak dikenal, THEN THE Theme_Manager SHALL menerapkan EV_Neon_RGB.

### Requirement 11: Auto Day/Night Theme

**User Story:** Sebagai pengendara, saya ingin tampilan otomatis menyesuaikan siang dan malam, sehingga dashboard tetap terbaca tanpa menyilaukan.

#### Acceptance Criteria

1. THE Theme_Manager SHALL menyediakan varian Day dan varian Night untuk setiap Built_In_Theme.
2. WHERE Auto_Day_Night aktif dengan sumber TIME, THE Theme_Manager SHALL menerapkan varian Day antara jam mulai siang dan jam mulai malam yang diatur pengguna (bawaan 06:00 dan 18:00) dan varian Night di luar rentang tersebut.
3. WHERE Auto_Day_Night aktif dengan sumber SYSTEM, THE Theme_Manager SHALL menerapkan varian Night ketika mode gelap sistem HP aktif dan varian Day ketika mode gelap sistem HP nonaktif.
4. WHERE Auto_Day_Night aktif dengan sumber LIGHT_SENSOR, THE Theme_Manager SHALL menerapkan varian Day ketika cahaya sekitar di atas 1000 lux selama minimal 5 detik dan varian Night ketika cahaya sekitar di bawah 200 lux selama minimal 5 detik.
5. IF sumber LIGHT_SENSOR dipilih dan HP tidak memiliki sensor cahaya, THEN THE Theme_Manager SHALL memakai sumber TIME dan Settings_Screen SHALL menampilkan pesan bahwa sensor cahaya tidak tersedia.
6. WHERE Auto_Day_Night nonaktif, THE Theme_Manager SHALL menerapkan varian yang dipilih manual oleh pengguna di Settings_Screen.

### Requirement 12: Mode Kendaraan

**User Story:** Sebagai pemilik motor karbu atau motor listrik, saya ingin memilih mode kendaraan, sehingga label dan indikator sesuai jenis motor saya.

#### Acceptance Criteria

1. THE Settings_Screen SHALL menyediakan pilihan Vehicle_Mode MANUAL_KARBU dan DIGITAL_EV.
2. WHEN pengguna mengubah Vehicle_Mode, THE Dashboard_Screen SHALL memperbarui label dan ikon Energy_Indicator dan label RPM_Gauge dalam waktu 500 ms.
3. WHEN pengguna mengubah Vehicle_Mode, THE Settings_Store SHALL menyimpan Vehicle_Mode yang dipilih.
4. WHEN Vehicle_Mode diubah dan pengguna belum pernah mengatur RPM_Max, Redline_RPM, dan Shift_RPM secara manual, THE Dashboard_App SHALL menerapkan nilai bawaan mode tersebut (MANUAL_KARBU: RPM_Max 12000, Redline_RPM 9500, Shift_RPM 9000; DIGITAL_EV: RPM_Max 8000, Redline_RPM 7000, Shift_RPM 6500).
5. THE Settings_Screen SHALL menyediakan input RPM_Max, Redline_RPM, dan Shift_RPM.
6. IF pengguna memasukkan Redline_RPM atau Shift_RPM yang lebih besar dari RPM_Max, atau RPM_Max di luar rentang 1000–20000, THEN THE Settings_Screen SHALL menolak nilai tersebut dan menampilkan pesan kesalahan yang menyebutkan rentang yang valid.

### Requirement 13: Pengaturan Odometer Awal

**User Story:** Sebagai pemilik motor, saya ingin mengatur angka odometer awal, sehingga odometer aplikasi sesuai dengan odometer motor saya.

#### Acceptance Criteria

1. THE Settings_Screen SHALL menyediakan input angka odometer dalam km dengan maksimal satu angka desimal.
2. WHEN pengguna menyimpan nilai odometer yang valid, THE Odometer_Service SHALL mengganti Odometer_Value dengan nilai tersebut dan Dashboard_Screen SHALL menampilkan nilai baru dalam waktu 500 ms.
3. WHEN pengguna menyimpan nilai odometer yang valid, THE Settings_Store SHALL menyimpan nilai tersebut sebagai Odometer_Value.
4. IF pengguna memasukkan nilai odometer yang bukan angka, negatif, atau lebih besar dari 999999,9, THEN THE Settings_Screen SHALL menolak nilai tersebut dan menampilkan pesan kesalahan.

### Requirement 14: Indikator Gaya Berkendara Eco / Power

**User Story:** Sebagai pengendara, saya ingin melihat apakah gaya berkendara saya hemat atau agresif, sehingga saya bisa mengatur cara berkendara.

#### Acceptance Criteria

1. WHEN nilai `rpm` mencapai atau melebihi 70% RPM_Max atau percepatan yang dihitung dari perubahan kecepatan dalam jendela 1 detik mencapai atau melebihi 5 km/h per detik, THE Riding_Style_Indicator SHALL menampilkan status POWER.
2. WHEN kecepatan lebih dari 0, nilai `rpm` di bawah 50% RPM_Max, dan besar perubahan kecepatan di bawah 2 km/h per detik selama minimal 3 detik berturut-turut, THE Riding_Style_Indicator SHALL menampilkan status ECO.
3. WHEN kondisi POWER dan kondisi ECO tidak terpenuhi, THE Riding_Style_Indicator SHALL menampilkan status NORMAL.
4. THE Riding_Style_Indicator SHALL menampilkan status ECO, NORMAL, dan POWER dengan warna yang berbeda dari tema aktif.

### Requirement 15: Shift / RPM Warning Alert

**User Story:** Sebagai pengendara motor manual, saya ingin peringatan tegas saat RPM mencapai batas perpindahan gigi, sehingga saya tidak memaksa mesin.

#### Acceptance Criteria

1. WHEN nilai `rpm` mencapai atau melebihi Shift_RPM, THE Alert_Manager SHALL mengaktifkan Shift_Alert berupa kedipan RPM_Bar_Meter dan tepi layar berwarna peringatan dengan frekuensi 4 Hz.
2. WHILE Shift_Alert aktif, WHEN nilai `rpm` turun di bawah Shift_RPM dikurangi 200, THE Alert_Manager SHALL menonaktifkan Shift_Alert.
3. WHERE opsi Beep Shift Alert diaktifkan di Settings_Screen, WHEN Shift_Alert aktif, THE Alert_Manager SHALL membunyikan beep dengan jeda minimal 2 detik antar beep.
4. THE Settings_Screen SHALL menyediakan opsi untuk mengaktifkan atau menonaktifkan beep Shift_Alert dengan nilai bawaan nonaktif.

### Requirement 16: Peringatan Bensin / Baterai Rendah

**User Story:** Sebagai pengendara, saya ingin diperingatkan saat bensin atau baterai hampir habis, sehingga saya tidak kehabisan energi di jalan.

#### Acceptance Criteria

1. THE Settings_Screen SHALL menyediakan input ambang Low_Energy_Alert dalam persen dengan rentang 5–50 dan nilai bawaan 15.
2. WHEN nilai `fuel` berada pada atau di bawah ambang Low_Energy_Alert, THE Alert_Manager SHALL mengaktifkan Low_Energy_Alert berupa Energy_Indicator berwarna peringatan yang berkedip dengan frekuensi 1 Hz.
3. WHILE Low_Energy_Alert aktif, WHEN nilai `fuel` naik di atas ambang Low_Energy_Alert ditambah 3, THE Alert_Manager SHALL menonaktifkan Low_Energy_Alert.
4. WHERE opsi Beep Low Energy diaktifkan di Settings_Screen, WHEN Low_Energy_Alert berubah dari nonaktif menjadi aktif, THE Alert_Manager SHALL membunyikan beep sebanyak 3 kali.

### Requirement 17: Pengingat Servis Berbasis Odometer

**User Story:** Sebagai pemilik motor, saya ingin diingatkan saat jadwal servis tiba berdasarkan jarak tempuh, sehingga motor terawat.

#### Acceptance Criteria

1. THE Settings_Screen SHALL menyediakan input interval servis dalam km dengan rentang 500–20000 dan nilai bawaan 2000.
2. THE Service_Reminder SHALL menghitung sisa jarak servis sebagai odometer servis terakhir + interval servis − Odometer_Value.
3. WHILE sisa jarak servis berada di antara 1 km dan 200 km, THE Dashboard_Screen SHALL menampilkan indikator servis berwarna kuning beserta sisa jarak dalam km.
4. WHILE sisa jarak servis kurang dari atau sama dengan 0 km, THE Dashboard_Screen SHALL menampilkan indikator servis berwarna merah dengan teks "WAKTUNYA SERVIS".
5. WHEN pengguna menekan tombol "Servis Selesai" di Settings_Screen, THE Service_Reminder SHALL mengatur odometer servis terakhir sama dengan Odometer_Value saat itu dan Settings_Store SHALL menyimpan nilai tersebut.

### Requirement 18: Quick Media Controller

**User Story:** Sebagai pengendara, saya ingin mengontrol musik dari dashboard, sehingga saya tidak perlu membuka aplikasi musik saat berkendara.

#### Acceptance Criteria

1. THE Media_Controller SHALL menampilkan tombol Play/Pause, Previous, dan Next di Dashboard_Screen dengan area sentuh minimal 56 dp × 56 dp.
2. WHEN pengguna menekan tombol Play/Pause, THE Media_Controller SHALL mengirim perintah play/pause ke pemutar media yang sedang aktif di HP.
3. WHEN pengguna menekan tombol Next, THE Media_Controller SHALL mengirim perintah lagu berikutnya ke pemutar media yang sedang aktif di HP.
4. WHEN pengguna menekan tombol Previous, THE Media_Controller SHALL mengirim perintah lagu sebelumnya ke pemutar media yang sedang aktif di HP.
5. WHERE pengguna memberikan akses informasi media, THE Media_Controller SHALL menampilkan judul lagu dan nama artis dari pemutar media yang sedang aktif.

### Requirement 19: Lean Angle dan G-Force

**User Story:** Sebagai pengendara, saya ingin melihat sudut kemiringan motor saat menikung, sehingga saya mengetahui seberapa dalam motor miring.

#### Acceptance Criteria

1. WHILE Dashboard_Screen tampil, THE Motion_Sensor_Service SHALL menghitung Lean_Angle dalam rentang −60° hingga +60° dan G_Force lateral serta longitudinal dengan frekuensi pembaruan minimal 20 Hz.
2. THE Dashboard_Screen SHALL menampilkan Lean_Angle dalam derajat bulat beserta arah kiri/kanan, serta G_Force dengan dua angka desimal.
3. WHEN pengguna menekan tombol kalibrasi saat motor dalam posisi tegak, THE Motion_Sensor_Service SHALL menetapkan orientasi HP saat itu sebagai titik nol Lean_Angle.
4. WHEN kalibrasi selesai, THE Settings_Store SHALL menyimpan nilai offset kalibrasi.
5. THE Dashboard_Screen SHALL menampilkan Lean_Angle maksimum ke kiri dan ke kanan sejak reset terakhir beserta tombol reset.
6. IF HP tidak memiliki accelerometer atau gyroscope, THEN THE Dashboard_Screen SHALL menampilkan teks "Sensor tidak tersedia" pada widget Lean_Angle.

### Requirement 20: Keep Screen On

**User Story:** Sebagai pengendara, saya ingin layar tetap menyala selama dashboard aktif, sehingga tampilan tidak mati di tengah perjalanan.

#### Acceptance Criteria

1. THE Settings_Screen SHALL menyediakan opsi Keep Screen On dengan nilai bawaan aktif.
2. WHERE opsi Keep Screen On aktif, WHILE Dashboard_Screen tampil di foreground, THE Dashboard_App SHALL menjaga layar HP tetap menyala.
3. WHERE opsi Keep Screen On nonaktif, THE Dashboard_App SHALL mengikuti batas waktu layar sistem HP.

### Requirement 21: Simulation / Demo Mode dan Pemilihan Sumber Data

**User Story:** Sebagai pengembang atau pengguna, saya ingin mode simulasi data otomatis, sehingga seluruh gauge dan indikator dapat diuji tanpa ESP32.

#### Acceptance Criteria

1. WHILE Demo_Mode aktif, THE Dashboard_App SHALL menetapkan Data_Source menjadi SIMULATION.
2. WHILE Demo_Mode nonaktif dan Connection_State bernilai CONNECTED, THE Dashboard_App SHALL menetapkan Data_Source menjadi BLE.
3. WHERE Auto_Simulation_Fallback aktif, WHILE Demo_Mode nonaktif dan Connection_State bukan CONNECTED, THE Dashboard_App SHALL menetapkan Data_Source menjadi SIMULATION.
4. WHERE Auto_Simulation_Fallback nonaktif, WHILE Demo_Mode nonaktif dan Connection_State bukan CONNECTED, THE Dashboard_App SHALL menetapkan Data_Source menjadi NONE.
5. WHILE Simulation_Mode aktif, THE Simulation_Engine SHALL menghasilkan Telemetry_Frame minimal 10 kali per detik dengan kecepatan bervariasi 0–120 km/h, `rpm` yang sebanding dengan kecepatan, sein kiri/kanan dan lampu jauh yang bergantian menyala, serta `fuel` yang menurun bertahap.
6. FOR ALL Telemetry_Frame yang dihasilkan Simulation_Engine, THE Simulation_Engine SHALL menghasilkan nilai setiap field dalam rentang valid Telemetry_Frame.
7. THE Dashboard_Screen SHALL menampilkan badge Data_Source aktif dengan teks "BLE", "SIM", atau "OFF".

### Requirement 22: Pemindaian dan Koneksi BLE

**User Story:** Sebagai pengendara, saya ingin aplikasi menemukan dan terhubung ke ESP32 secara otomatis, sehingga data motor langsung tampil.

#### Acceptance Criteria

1. WHEN Dashboard_App masuk ke foreground dan izin Bluetooth sudah diberikan, THE BLE_Manager SHALL memulai pemindaian perangkat BLE dengan filter nama "BeatDigital_ESP32" atau Telemetry_Service_UUID.
2. WHEN ESP32_Device ditemukan, THE BLE_Manager SHALL menghentikan pemindaian dan memulai koneksi GATT ke ESP32_Device.
3. WHEN koneksi GATT berhasil, THE BLE_Manager SHALL meminta MTU 185 byte, menemukan layanan Telemetry_Service_UUID, dan mengaktifkan notifikasi pada Telemetry_Characteristic_UUID.
4. IF Telemetry_Service_UUID atau Telemetry_Characteristic_UUID tidak ditemukan pada ESP32_Device, THEN THE BLE_Manager SHALL memutus koneksi dan menampilkan pesan "Layanan telemetri tidak ditemukan".
5. IF pemindaian tidak menemukan ESP32_Device dalam 10 detik, THEN THE BLE_Manager SHALL menghentikan pemindaian, menunggu 5 detik, lalu memulai pemindaian kembali.
6. IF Bluetooth HP dalam keadaan mati, THEN THE BLE_Manager SHALL menetapkan Connection_State menjadi DISCONNECTED dan Dashboard_App SHALL menampilkan permintaan untuk menyalakan Bluetooth.
7. WHEN Dashboard_App berpindah ke background, THE BLE_Manager SHALL menghentikan pemindaian dan menutup koneksi GATT.
8. THE Dashboard_Screen SHALL menampilkan Connection_State terkini.

### Requirement 23: Auto-Reconnect dan Deteksi Data Basi

**User Story:** Sebagai pengendara, saya ingin aplikasi terhubung kembali otomatis jika koneksi terputus, sehingga dashboard tetap berfungsi tanpa campur tangan saya.

#### Acceptance Criteria

1. IF koneksi ke ESP32_Device terputus tanpa permintaan pengguna, THEN THE BLE_Manager SHALL menetapkan Connection_State menjadi RECONNECTING dan mencoba menghubungkan kembali dengan jeda 1, 2, 4, 8, 16, lalu 30 detik untuk setiap percobaan berikutnya.
2. WHEN percobaan reconnect berhasil, THE BLE_Manager SHALL menetapkan Connection_State menjadi CONNECTED dan mengatur ulang jeda percobaan ke 1 detik.
3. WHEN pengguna menekan tombol Disconnect, THE BLE_Manager SHALL memutus koneksi, menetapkan Connection_State menjadi DISCONNECTED, dan menghentikan auto-reconnect hingga pengguna menekan tombol Connect.
4. IF Connection_State bernilai CONNECTED dan tidak ada Telemetry_Frame valid selama 3 detik, THEN THE Dashboard_Screen SHALL menampilkan indikator "DATA TERTUNDA" dan Indicator_Panel SHALL meredupkan ikon sein dan lampu jauh.

### Requirement 24: Penggabungan Fragmen Paket BLE

**User Story:** Sebagai pengembang, saya ingin paket BLE yang terpecah digabung dengan benar, sehingga payload JSON yang lebih panjang dari ukuran notifikasi tetap terbaca.

#### Acceptance Criteria

1. WHEN notifikasi BLE diterima, THE Frame_Assembler SHALL menambahkan isi notifikasi ke buffer dan mengeluarkan setiap teks JSON yang diawali "{" dan diakhiri "}" dengan jumlah kurung kurawal seimbang sebagai satu frame utuh.
2. WHEN satu notifikasi berisi lebih dari satu objek JSON lengkap, THE Frame_Assembler SHALL mengeluarkan setiap objek JSON sebagai frame terpisah sesuai urutan kedatangan.
3. IF buffer Frame_Assembler melebihi 512 byte tanpa membentuk frame utuh, THEN THE Frame_Assembler SHALL mengosongkan buffer dan menambah penghitung paket rusak.
4. IF karakter sebelum "{" pertama di buffer bukan bagian dari objek JSON, THEN THE Frame_Assembler SHALL membuang karakter tersebut.
5. FOR ALL teks JSON valid yang dipecah menjadi fragmen dengan ukuran berapa pun antara 1 dan 512 byte, THE Frame_Assembler SHALL mengeluarkan teks JSON yang identik dengan teks aslinya.

### Requirement 25: Parser JSON Telemetri

**User Story:** Sebagai pengembang, saya ingin payload JSON diurai dengan aman, sehingga data terpotong atau tidak valid tidak membuat aplikasi crash atau menampilkan nilai salah.

#### Acceptance Criteria

1. WHEN teks JSON valid dengan field `spd`, `rpm`, `fuel`, `left`, `right`, dan `hb` diterima, THE Telemetry_Parser SHALL menghasilkan Telemetry_Frame dengan nilai field yang sama.
2. WHEN teks JSON valid hanya berisi sebagian field Telemetry_Frame, THE Telemetry_Parser SHALL menghasilkan Telemetry_Frame yang memakai nilai Telemetry_State sebelumnya untuk field yang tidak ada.
3. WHEN teks JSON valid berisi field yang tidak dikenal, THE Telemetry_Parser SHALL mengabaikan field tersebut dan mengurai field yang dikenal.
4. IF teks JSON terpotong, kosong, atau sintaksnya tidak valid, THEN THE Telemetry_Parser SHALL mengembalikan hasil error yang menyebutkan jenis kesalahan dan Telemetry_State SHALL tetap tidak berubah.
5. IF nilai field memiliki tipe yang salah atau berada di luar rentang valid Telemetry_Frame, THEN THE Telemetry_Parser SHALL mengembalikan hasil error yang menyebutkan nama field dan Telemetry_State SHALL tetap tidak berubah.
6. WHEN Telemetry_Parser mengembalikan hasil error, THE Dashboard_App SHALL menambah penghitung paket rusak yang dapat dilihat di Settings_Screen.
7. FOR ALL teks masukan berupa string sembarang, THE Telemetry_Parser SHALL mengembalikan Telemetry_Frame atau hasil error tanpa melempar exception ke pemanggil.

### Requirement 26: Serializer Telemetri dan Round-Trip

**User Story:** Sebagai pengembang, saya ingin Telemetry_Frame dapat diubah kembali menjadi JSON, sehingga simulasi, logging, dan pengujian memakai format yang sama dengan ESP32.

#### Acceptance Criteria

1. THE Telemetry_Serializer SHALL mengubah Telemetry_Frame menjadi teks JSON dengan field `spd`, `rpm`, `fuel`, `left`, `right`, dan `hb` sesuai format payload ESP32_Device.
2. FOR ALL Telemetry_Frame valid, mengurai hasil Telemetry_Serializer dengan Telemetry_Parser SHALL menghasilkan Telemetry_Frame yang sama dengan aslinya (round-trip property).
3. FOR ALL teks JSON valid yang berhasil diurai Telemetry_Parser, mengurai, men-serialisasi, lalu mengurai kembali SHALL menghasilkan Telemetry_Frame yang sama dengan hasil penguraian pertama.

### Requirement 27: Izin Aplikasi

**User Story:** Sebagai pengguna, saya ingin aplikasi meminta izin yang diperlukan dengan jelas, sehingga fitur BLE, peta, dan media berfungsi di versi Android saya.

#### Acceptance Criteria

1. THE Dashboard_App SHALL mendeklarasikan izin BLUETOOTH_SCAN dan BLUETOOTH_CONNECT pada AndroidManifest.xml untuk Android 12 (API 31) ke atas.
2. THE Dashboard_App SHALL mendeklarasikan izin BLUETOOTH dan BLUETOOTH_ADMIN dengan batas maxSdkVersion 30 pada AndroidManifest.xml untuk Android 11 ke bawah.
3. THE Dashboard_App SHALL mendeklarasikan izin ACCESS_FINE_LOCATION dan ACCESS_COARSE_LOCATION untuk pemindaian BLE pada Android 11 ke bawah dan untuk Mini_Map_Panel.
4. THE Dashboard_App SHALL mendeklarasikan izin INTERNET dan ACCESS_NETWORK_STATE untuk layanan peta.
5. THE Dashboard_App SHALL mendeklarasikan fitur `android.hardware.bluetooth_le` sebagai fitur yang tidak wajib, sehingga aplikasi tetap dapat dipasang dan Simulation_Mode tetap dapat dipakai pada HP tanpa BLE.
6. WHEN fitur yang membutuhkan izin runtime pertama kali dipakai, THE Permission_Manager SHALL menampilkan penjelasan singkat tujuan izin sebelum meminta izin ke sistem.
7. IF pengguna menolak izin Bluetooth, THEN THE Dashboard_App SHALL tetap menjalankan Dashboard_Screen dengan Data_Source SIMULATION atau NONE sesuai pengaturan Auto_Simulation_Fallback dan menampilkan tombol untuk meminta izin kembali.
8. IF pengguna menolak izin secara permanen, THEN THE Permission_Manager SHALL menampilkan tombol yang membuka halaman pengaturan aplikasi di sistem Android.

### Requirement 28: Penyimpanan Pengaturan

**User Story:** Sebagai pengguna, saya ingin seluruh pengaturan tersimpan, sehingga saya tidak perlu mengatur ulang setiap kali membuka aplikasi.

#### Acceptance Criteria

1. WHEN pengguna mengubah pengaturan di Settings_Screen, THE Settings_Store SHALL menyimpan nilai baru dalam waktu 1 detik.
2. WHEN Dashboard_App dijalankan, THE Settings_Store SHALL memuat seluruh pengaturan tersimpan sebelum Dashboard_Screen menampilkan data pertama.
3. FOR ALL nilai pengaturan valid, menyimpan nilai ke Settings_Store lalu membacanya kembali SHALL menghasilkan nilai yang sama (round-trip property).
4. IF data di Settings_Store rusak atau tidak dapat dibaca, THEN THE Settings_Store SHALL memakai nilai bawaan untuk pengaturan yang rusak dan mencatat kesalahan ke log aplikasi.

### Requirement 29: Struktur Proyek dan Dokumentasi Build

**User Story:** Sebagai pengembang, saya ingin struktur proyek yang rapi beserta panduan build, sehingga saya bisa menjalankan dan membuat APK di Kiro IDE atau Android Studio.

#### Acceptance Criteria

1. THE Dashboard_App SHALL memisahkan kode ke dalam paket terpisah untuk lapisan data (BLE, parser, simulasi, penyimpanan, sensor), lapisan domain (model dan logika perhitungan), dan lapisan UI (layar, komponen, tema).
2. THE Dashboard_App SHALL menyertakan Gradle wrapper sehingga perintah `gradlew assembleDebug` menghasilkan APK debug tanpa instalasi Gradle terpisah.
3. THE Dashboard_App SHALL menyertakan berkas README yang berisi ringkasan struktur folder proyek, langkah membuka proyek di Kiro IDE dan Android Studio, langkah menjalankan aplikasi di perangkat, dan langkah membuat APK debug serta release.
4. THE Dashboard_App SHALL menyertakan contoh payload JSON dan daftar UUID BLE pada README sebagai acuan firmware ESP32_Device.
