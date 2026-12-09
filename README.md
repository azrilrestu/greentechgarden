# Green Tech Garden - Smart Garden IoT & Android App

Green Tech Garden adalah sistem kebun pintar (*smart garden*) berbasis **Internet of Things (IoT)** yang menggabungkan pembacaan sensor tanah secara presisi, otomasi pompa air dan pupuk cair, serta visualisasi data terpadu melalui aplikasi Android. 

Sistem ini dirancang menggunakan arsitektur hibrida **Local WebSocket** untuk interaksi *real-time* berlatensi rendah (< 50ms) dan **Supabase Cloud Gateway** untuk penyimpanan grafik tren jangka panjang secara efisien.

---

## 📐 Arsitektur Sistem & Alur Data

Sistem ini membagi beban kerja secara cerdas antara perangkat keras lokal (ESP32) dan perangkat seluler (Android App):

```mermaid
graph TD
    subgraph Jaringan Lokal Wi-Fi (LAN)
        ESP32[ESP32 Controller] <-->|WebSocket Port 81 <br> Real-time Stream & Kontrol| Android[Android App Gateway]
        ESP32 <-->|UDP Port 4210 <br> Auto-Discovery| Android
    end
    
    subgraph Cloud Jaringan Internet
        Android -->|Throttled Sync 60s| Supabase[(Supabase Cloud Database)]
        ESP32 -->|Waktu Riil WIB| NTP[NTP Server pool.ntp.org]
    end
    
    Android -->|Visualisasi & Interaksi| User((User))
```

1. **UDP Auto-Discovery (Lokal):** Aplikasi Android memancarkan sinyal siaran (*broadcast*) ke port `4210` untuk menemukan ESP32 di jaringan Wi-Fi yang sama. ESP32 merespons dengan mengirimkan alamat IP lokalnya sehingga pengguna **tidak perlu memasukkan IP manual**.
2. **Komunikasi Real-time (Lokal):** ESP32 bertindak sebagai server WebSocket lokal pada port `81`. Aplikasi Android terhubung langsung ke IP lokal ESP32 untuk menerima data sensor tiap 2 detik dan mengirimkan perintah kontrol manual secara instan tanpa menggunakan kuota internet.
3. **Penyimpanan Tren (Cloud):** Aplikasi Android bertindak sebagai *Gateway*. HP Android akan menyaring data sensor yang mengalir cepat lalu mengunggah data ke database Supabase Cloud setiap 60 detik sekali (*Throttling*) guna menghemat kuota tulis database.
4. **Penjadwalan Offline Mandiri:** Jadwal penyiraman yang diset di HP Android dikirim dan disimpan permanen di memori Flash internal (`Preferences`) ESP32. ESP32 mencocokkan waktu dengan server NTP waktu internet secara berkala. Jadwal tetap berjalan otomatis meskipun HP Android sedang mati atau berada di luar rumah.

---

## 🛠️ Tech Stack (Teknologi yang Digunakan)

### 📱 1. Android Client App
Aplikasi mobile modern berkinerja tinggi, dibangun dengan teknologi:
* **Bahasa Pemrograman**: **Kotlin** - Menjamin penulisan kode yang aman, ekspresif, dan modern.
* **UI Framework**: **Jetpack Compose** - Deklaratif UI toolkit untuk membangun antarmuka premium dengan animasi yang halus dan responsif.
* **Arsitektur**: **MVVM (Model-View-ViewModel)** dengan **StateFlow** - Memisahkan logika bisnis dari UI untuk kemudahan pemeliharaan dan pengujian.
* **Koneksi Jaringan**:
  * **OkHttp WebSocket Client** - Menjaga koneksi tetap terbuka secara dua arah (*persistent*) ke ESP32 dengan latensi sangat rendah.
  * **UDP DatagramSocket** - Mengirimkan paket broadcast lokal untuk mencari perangkat ESP32 secara otomatis di subnet.
* **Serialisasi Data**: **Kotlinx Serialization** - Library berkinerja tinggi untuk mengonversi objek Kotlin ke format JSON saat berkomunikasi dengan WebSocket dan Supabase.
* **Cloud Integration**: **Supabase Kotlin SDK (Postgrest, Auth, Realtime)** - Menangani registrasi & login pengguna, sinkronisasi cloud, serta sinkronisasi perubahan database secara real-time.

### 🔌 2. ESP32 Firmware (IoT Device)
Program mikrokontroler ditulis menggunakan framework Arduino C++:
* **Board**: **ESP32** (dual-core 240MHz dengan Wi-Fi terintegrasi).
* **Fitur & Library Utama**:
  * **`WiFi.h` & `WiFiUdp.h`** - Mengelola konektivitas nirkabel dan menerima sinyal auto-discovery di port `4210`.
  * **`WebSocketsServer` (oleh Links2004)** - Menjalankan server WebSocket lokal di port `81` untuk melayani request dari aplikasi Android.
  * **`ArduinoJson` (oleh Benoit Blanchon)** - Melakukan parsing JSON jadwal dari Android dan menyusun payload data sensor ke format JSON.
  * **`Preferences.h`** - Menggunakan memori Flash non-volatile internal ESP32 untuk menyimpan konfigurasi jadwal penyiraman secara permanen (data tetap aman jika alat mati lampu).
  * **`time.h`** - Sinkronisasi waktu lokal WIB dengan protokol NTP (*Network Time Protocol*) dari `pool.ntp.org`.

### ☁️ 3. Cloud Backend & Database
Menggunakan **Supabase** sebagai Backend-as-a-Service (BaaS) berbasis serverless:
* **Database**: **PostgreSQL** - Menyimpan data historis sensor, status relay, dan daftar penjadwalan.
* **Supabase Realtime** - Mengalirkan perubahan data dari database cloud langsung ke aplikasi Android saat pengguna berada di luar jaringan lokal.
* **Supabase Auth** - Sistem otentikasi aman untuk akun pengguna (*Email & Password*).

---

## 🔌 Spesifikasi Hardware & Pinout ESP32

Berikut adalah peta pinout (*GPIO Mapping*) pada board ESP32:

| Nama Komponen | Pin ESP32 | Tipe Pin | Keterangan |
| :--- | :---: | :---: | :--- |
| **Relay Pompa Air** | GPIO 26 | Output | Mengontrol aliran listrik pompa air penyiraman (*Active-LOW*). |
| **Relay Pompa Pupuk** | GPIO 27 | Output | Mengontrol aliran listrik pompa nutrisi/pupuk cair (*Active-LOW*). |
| **LED Air ON** | GPIO 2 | Output | Lampu indikator fisik ketika pompa air sedang hidup (*Active-HIGH*). |
| **LED Air OFF** | GPIO 4 | Output | Lampu indikator fisik ketika pompa air sedang mati (*Active-HIGH*). |
| **LED Pupuk ON** | GPIO 5 | Output | Lampu indikator fisik ketika pompa pupuk sedang hidup (*Active-HIGH*). |
| **LED Pupuk OFF** | GPIO 18 | Output | Lampu indikator fisik ketika pompa pupuk sedang mati (*Active-HIGH*). |
| **Sensor Kelembapan Tanah** | GPIO 34 | Analog (ADC1) | Membaca analog kelembapan tanah (ADC1 aman dari konflik Wi-Fi). |
| **Sensor pH Tanah** | GPIO 35 | Analog (ADC1) | Membaca analog tingkat keasaman tanah. |

---

## 💡 Fitur-Fitur Utama & Mekanisme Kerja

### 1. UDP Auto-Discovery (Bebas Input IP Manual)
* **Cara Kerja**: Aplikasi Android memancarkan paket broadcast UDP berisi teks `"DISCOVER_ESP32"` ke port `4210`. ESP32 yang sedang mendengarkan port tersebut akan menangkap sinyal dan mengirimkan IP lokalnya (misalnya `"ESP32_IP:192.168.1.15"`).
* **Keuntungan**: Pengguna tidak perlu lagi memeriksa alamat IP ESP32 di Serial Monitor dan mengetiknya secara manual di aplikasi. Cukup klik **"Cari Otomatis"** di menu Profile.

### 2. Local WebSocket Stream (Real-time & Hemat Kuota)
* **Cara Kerja**: Komunikasi sensor dan kontrol dilakukan langsung via WebSocket port `81` di jaringan LAN Wi-Fi lokal.
* **Keuntungan**: Latensi respons di bawah 50 milidetik dan 100% bebas kuota internet karena data tidak perlu memutar ke server cloud terlebih dahulu.

### 3. Dual Mode Control & Fallback Otomatis
* **Mode Lokal**: Jika HP terhubung ke Wi-Fi yang sama, kendali relay pompa dikirim instan via WebSocket.
* **Mode Cloud**: Jika HP terputus dari Wi-Fi lokal (misal saat pengguna bepergian), aplikasi otomatis mengirim perintah ke database Supabase Cloud. Layanan cloud ini kemudian disinkronkan ke ESP32.

### 4. Smart Safety Limit (Otomasi Perlindungan Tanaman)
* Terintegrasi langsung pada firmware ESP32 untuk menghindari ketergantungan pada HP/Cloud:
  * **Auto-OFF Pompa**: Pompa air langsung dimatikan jika kelembapan tanah terdeteksi melebihi **80%** untuk mencegah pembusukan akar akibat kelebihan air.
  * **Auto-ON Pompa**: Pompa air otomatis dinyalakan jika kelembapan tanah berada di bawah **60%** agar tanaman tidak layu.

### 5. Safety Timeout Fail-safe (Pengaman Pompa Terbakar)
* Untuk mengantisipasi sensor rusak atau kabel lepas, ESP32 memiliki timer pembatas internal:
  * **Pompa Air**: Otomatis mati setelah menyala selama **60 detik**.
  * **Pompa Pupuk**: Otomatis mati setelah menyala selama **10 detik** (menghindari kelebihan dosis pupuk kimia).

### 6. Offline Memory & Time Sync Scheduler
* Penjadwalan penyiraman dikirim dalam format JSON ke ESP32 dan disimpan di Flash Memory (`Preferences`).
* Perangkat mencocokkan waktu secara presisi menggunakan **NTP Server**.
* Penjadwalan mendukung pemetaan hari yang fleksibel (Bahasa Indonesia/Bahasa Inggris, misal: `"Sen"`, `"Monday"`, `"Min"`) dan tipe pompa lengkap (`"water"`, `"fertilizer"`, `"both"`).

---

## 🚀 Panduan Setup & Instalasi

### 1. Konfigurasi Perangkat Keras (ESP32)
1. Buka software **Arduino IDE** di komputer Anda.
2. Masuk ke **Tools > Manage Libraries...**, cari dan instal library berikut:
   * **`WebSockets`** oleh *Links2004*
   * **`ArduinoJson`** oleh *Benoit Blanchon*
3. Hubungkan board ESP32 Anda ke komputer via kabel USB.
4. Sesuaikan nama Wi-Fi dan password pada file [code.iot.ino](file:///c:/Users/mamat/AndroidStudioProjects/GREENTECHGARDEN/code.iot.ino):
   ```cpp
   const char* ssid = "NAMA_WIFI_ANDA";
   const char* password = "PASSWORD_WIFI_ANDA";
   ```
5. Pilih Board `ESP32 Dev Module` dan Port yang sesuai, lalu lakukan **Upload** kode.
6. Sekarang ESP32 siap menerima koneksi auto-discovery di port `4210` dan melayani WebSocket di port `81`.

### 2. Konfigurasi Aplikasi Android
1. Pastikan HP Android Anda terhubung ke **jaringan Wi-Fi yang sama** dengan alat ESP32.
2. Jalankan proyek Android menggunakan **Android Studio**.
3. Buka tab **Profile** di aplikasi -> klik **Ubah Hardware** -> pilih **Cari Otomatis** untuk mendeteksi IP ESP32 secara instan.
4. Aplikasi akan terhubung via WebSocket secara real-time.
# greentechgarden
# greentechgarden
