# Dokumentasi Sistem: Green Tech Garden (Smart Garden IoT)

Dokumen ini menjelaskan secara menyeluruh tentang arsitektur, teknologi, spesifikasi komponen perangkat keras, fitur utama, dan skema basis data dari proyek Tugas Akhir **Green Tech Garden** (Sistem Kebun Pintar Berbasis IoT & Aplikasi Android).

---

## 1. Tech Stack (Teknologi yang Digunakan)

Sistem kebun pintar ini membagi beban kerja secara cerdas antara perangkat keras lokal (IoT Node), perangkat seluler (Aplikasi Client Android), dan layanan penyimpanan data berbasis Cloud.

### 🔌 A. IoT Device & Firmware (ESP32)
Firmware ditulis dalam bahasa **C++** menggunakan ekosistem **Arduino IDE**:
*   **Mikrokontroler**: ESP32 (Dual-Core 240MHz dengan modul Wi-Fi onboard).
*   **Library Utama**:
    *   `WiFi.h` & `WiFiUdp.h`: Mengelola koneksi nirkabel dan melayani paket UDP Broadcast.
    *   `WebSocketsServer` (oleh Links2004): Menjalankan server WebSocket lokal berlatensi rendah pada port `81`.
    *   `ArduinoJson` (oleh Benoit Blanchon): Serialisasi dan deserialisasi data sensor serta penjadwalan berformat JSON.
    *   `Preferences.h`: Menggunakan memori Flash non-volatile internal ESP32 untuk menyimpan data penjadwalan secara permanen (jadwal tidak hilang meski alat mati lampu/mati listrik).
    *   `time.h`: Sinkronisasi waktu lokal WIB (GMT+7) via protokol NTP (*Network Time Protocol*) dari `pool.ntp.org`.

### 📱 B. Mobile Client (Android App)
Aplikasi mobile native yang berfungsi sebagai pusat kontrol terpadu (*Gateway*):
*   **Bahasa Pemrograman**: Kotlin (Modern, expressive, & type-safe).
*   **UI Framework**: Jetpack Compose (Deklaratif UI toolkit untuk transisi dan animasi modern bertema gelap/*dark mode*).
*   **Arsitektur**: MVVM (Model-View-ViewModel) dengan Kotlin Coroutines & StateFlow untuk reaktivitas UI secara langsung.
*   **Protokol Komunikasi**:
    *   **UDP Datagram Socket**: Mengirimkan sinyal penemuan otomatis (*auto-discovery*) di jaringan lokal Wi-Fi.
    *   **OkHttp WebSockets**: Membuka koneksi persisten berlatensi rendah (< 50ms) ke server WebSocket ESP32.
*   **Cloud Integration**: Supabase Kotlin SDK (Auth, Postgrest, Realtime).

### ☁️ C. Cloud Backend (Supabase BaaS)
Sebagai penampung data historis dan jalur kendali jarak jauh (di luar jaringan lokal):
*   **Database**: PostgreSQL (Menyimpan data historis sensor, status relay pompa, dan daftar jadwal).
*   **Supabase Realtime**: Menyinkronkan perubahan status dari cloud langsung ke aplikasi Android.
*   **Supabase Auth**: Autentikasi pengguna secara aman dengan metode *Email & Password*.

---

## 2. Komponen Perangkat Keras & Peta Pinout ESP32

Berikut adalah daftar komponen perangkat keras yang digunakan pada node IoT beserta konfigurasi Pin GPIO pada mikrokontroler ESP32:

| Nama Komponen | Pin ESP32 | Tipe Pin | Keterangan / Kegunaan |
| :--- | :---: | :---: | :--- |
| **Relay Pompa Air** | GPIO 26 | Digital Output | Mengontrol sakelar listrik pompa air penyiraman (*Active-LOW*). |
| **Relay Pompa Pupuk** | GPIO 27 | Digital Output | Mengontrol sakelar listrik pompa pupuk cair (*Active-LOW*). |
| **LED Air ON** | GPIO 2 | Digital Output | Lampu indikator fisik ketika pompa air menyala (*Active-HIGH*). |
| **LED Air OFF** | GPIO 4 | Digital Output | Lampu indikator fisik ketika pompa air mati (*Active-HIGH*). |
| **LED Pupuk ON** | GPIO 5 | Digital Output | Lampu indikator fisik ketika pompa pupuk menyala (*Active-HIGH*). |
| **LED Pupuk OFF** | GPIO 18 | Digital Output | Lampu indikator fisik ketika pompa pupuk mati (*Active-HIGH*). |
| **Sensor Kelembapan Tanah** | GPIO 34 | Analog Input (ADC1) | Membaca tingkat kelembapan tanah (ADC1 aman dari konflik Wi-Fi). |
| **Sensor pH Tanah** | GPIO 35 | Analog Input (ADC1) | Membaca tingkat keasaman (pH) tanah. |

---

## 3. Fitur Utama & Mekanisme Kerja

### 1. Auto-Discovery via UDP (Bebas Input IP Manual)
*   **Mekanisme**: Aplikasi Android memancarkan paket broadcast UDP berisi teks `"DISCOVER_ESP32"` ke port `4210`. ESP32 yang tersambung di jaringan Wi-Fi yang sama akan mendengarkan sinyal tersebut dan langsung membalas dengan IP lokalnya (contoh: `ESP32_IP:192.168.1.15`).
*   **Manfaat**: Pengguna tidak perlu mengecek IP ESP32 di komputer/Serial Monitor dan mengetiknya secara manual di HP.

### 2. Local WebSocket Stream (Real-Time & Hemat Kuota)
*   **Mekanisme**: ESP32 bertindak sebagai server WebSocket lokal pada port `81`. Aplikasi Android bertindak sebagai klien. Data sensor (kelembapan dan pH) dikirim otomatis oleh ESP32 setiap 2 detik sekali.
*   **Manfaat**: Kontrol manual dan pembacaan sensor terasa instan dengan respons di bawah 50 milidetik tanpa memakan kuota internet.

### 3. Dual Control Mode & Fallback Cloud
*   **Mekanisme**: Jika aplikasi Android mendeteksi koneksi WebSocket lokal terputus (karena pengguna berada di luar rumah), perintah kendali otomatis dialihkan (*fallback*) melalui Supabase Cloud Database.

### 4. Smart Safety Limit (Otomasi Proteksi Tanaman)
Berjalan langsung di atas firmware ESP32 untuk menghindari ketergantungan pada koneksi HP/Cloud:
*   **Auto-OFF Pompa**: Jika kelembapan tanah terdeteksi **> 80%**, pompa air akan otomatis dimatikan seketika untuk mencegah akar tanaman membusuk akibat kelebihan air.
*   **Auto-ON Pompa**: Jika kelembapan tanah terdeteksi **< 60%**, pompa air akan otomatis dinyalakan untuk mencegah tanaman layu.

### 5. Safety Timeout Fail-safe (Pencegah Pompa Terbakar)
Guna mengantisipasi sensor kelembapan rusak atau kabel lepas, ESP32 dilengkapi dengan pembatas durasi menyala (*timeout*) maksimal secara perangkat keras:
*   **Pompa Air**: Maksimal menyala **60 detik** dalam satu siklus, lalu mati otomatis.
*   **Pompa Pupuk**: Maksimal menyala **10 detik** untuk mencegah kelebihan dosis nutrisi/pupuk kimia.

### 6. Offline Memory & Time Sync Scheduler
*   Jadwal penyiraman yang dikonfigurasi lewat aplikasi Android dikirim sebagai payload JSON ke ESP32.
*   ESP32 menyimpan jadwal tersebut ke Flash Memory internal (`Preferences`). Jadwal akan tetap berjalan tepat waktu meskipun listrik padam atau koneksi internet terputus sementara.
*   ESP32 menyinkronkan waktu internalnya secara presisi menggunakan **NTP Server** (`pool.ntp.org`) dengan zona waktu Asia/Jakarta (GMT+7).

---

## 4. Skema Database (Supabase PostgreSQL)

Database Supabase terdiri dari 3 tabel utama untuk mengelola status sensor, pompa, dan penjadwalan:

### A. Tabel `sensor_data`
Menyimpan riwayat pembacaan sensor yang dikirim dari HP Android Gateway (dengan pembatasan throttle unggah setiap 60 detik).
```sql
CREATE TABLE public.sensor_data (
    id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    createdat timestamp with time zone DEFAULT now() NOT NULL,
    soilmoisture real,
    phlevel real
);
```

### B. Tabel `relay_status`
Menyimpan status sakelar pompa air dan pompa pupuk saat ini.
```sql
CREATE TABLE public.relay_status (
    id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    pumptype text NOT NULL, -- 'air', 'pupuk', 'smart_mode'
    ison boolean DEFAULT false NOT NULL
);
```

### C. Tabel `schedules`
Menyimpan alarm/jadwal penyiraman otomatis berdasarkan jam dan hari.
```sql
CREATE TABLE public.schedules (
    id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    pumptype text NOT NULL, -- 'air', 'pupuk', 'both'
    time text NOT NULL,     -- Format "HH:MM" (contoh: "07:30")
    days text[] NOT NULL,   -- Array hari (contoh: '{"Senin", "Rabu", "Jumat"}')
    isactive boolean DEFAULT true NOT NULL
);
```
