package com.example.greentechgarden.ui

import android.app.Application
import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.greentechgarden.data.RelayStatus
import com.example.greentechgarden.data.Schedule
import com.example.greentechgarden.data.ScheduleInsert
import com.example.greentechgarden.data.ScheduleUpdate
import com.example.greentechgarden.data.SensorData
import com.example.greentechgarden.data.SensorTrendPoint
import com.example.greentechgarden.data.SensorTrendSummary
import com.example.greentechgarden.data.SupabaseManager
import com.example.greentechgarden.data.EspLiveState
import com.example.greentechgarden.data.WsScheduleSync
import com.example.greentechgarden.data.WsRelayToggle
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.OffsetDateTime
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.SocketTimeoutException

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val TAG = "HomeViewModel"
    private var autoRefreshStarted = false
    @Volatile private var sensorRequestInFlight = false
    @Volatile private var sensorTrendRequestInFlight = false
    @Volatile private var relayRequestInFlight = false
    @Volatile private var scheduleRequestInFlight = false

    private val _espIpAddress = MutableStateFlow("192.168.43.100")
    val espIpAddress: StateFlow<String> = _espIpAddress.asStateFlow()

    private var webSocket: WebSocket? = null
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS)
        .build()

    private var lastSupabaseSaveTime = 0L

    // ==================== WEBSOCKET STABILITY GUARD ====================
    // Menyimpan nilai sensor terakhir yang terkonfirmasi valid
    private var lastValidPhLevel: Float? = null
    private var lastValidSoilMoisture: Float? = null
    // Timestamp saat WebSocket pertama kali terbuka (untuk debounce)
    private var wsOpenTimestamp: Long = 0L
    // Flag: koneksi dianggap stabil setelah 1500ms dari onOpen()
    @Volatile private var isWsConnectionStable = false

    private val _sensorData = MutableStateFlow<SensorData?>(null)
    val sensorData: StateFlow<SensorData?> = _sensorData.asStateFlow()

    private val _lastUpdate = MutableStateFlow("")
    val lastUpdate: StateFlow<String> = _lastUpdate.asStateFlow()

    private val _sensorTrendSummary = MutableStateFlow(SensorTrendSummary())
    val sensorTrendSummary: StateFlow<SensorTrendSummary> = _sensorTrendSummary.asStateFlow()

    private val _relayStatuses = MutableStateFlow<List<RelayStatus>>(emptyList())
    val relayStatuses: StateFlow<List<RelayStatus>> = _relayStatuses.asStateFlow()

    private val _schedules = MutableStateFlow<List<Schedule>>(emptyList())
    val schedules: StateFlow<List<Schedule>> = _schedules.asStateFlow()

    private val _scheduleMessage = MutableStateFlow<String?>(null)
    val scheduleMessage: StateFlow<String?> = _scheduleMessage.asStateFlow()

    private val _controlMessage = MutableStateFlow<String?>(null)
    val controlMessage: StateFlow<String?> = _controlMessage.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(false)
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    private val _authLoading = MutableStateFlow(true)
    val authLoading: StateFlow<Boolean> = _authLoading.asStateFlow()

    private val _authMessage = MutableStateFlow<String?>(null)
    val authMessage: StateFlow<String?> = _authMessage.asStateFlow()

    private val _currentUserEmail = MutableStateFlow<String?>(null)
    val currentUserEmail: StateFlow<String?> = _currentUserEmail.asStateFlow()

    private val _webSocketStatus = MutableStateFlow("Sedang Mencari ESP32...")
    val webSocketStatus: StateFlow<String> = _webSocketStatus.asStateFlow()

    init {
        Log.d(TAG, "ViewModel Created")
        observeAuthState()
        discoverEsp32Ip() // Auto-discover ESP32 IP saat app pertama dibuka
    }

    fun startLoading() {
        viewModelScope.launch {
            try {
                Log.d(TAG, "Starting data load...")
                fetchLatestData()
                fetchSensorTrendSummary()
                fetchRelayStatus()
                fetchSchedules()
            } catch (e: Throwable) {
                Log.e(TAG, "Error loading data: ${e.message}")
            }
        }
    }

    private fun observeAuthState() {
        viewModelScope.launch {
            _isAuthenticated.value = SupabaseManager.isAuthenticated()
            _currentUserEmail.value = SupabaseManager.currentUserEmail()
            _authLoading.value = false

            val client = SupabaseManager.client ?: return@launch
            client.auth.sessionStatus.collect { status ->
                when (status) {
                    SessionStatus.Initializing -> _authLoading.value = true
                    is SessionStatus.Authenticated -> {
                        _authLoading.value = false
                        _isAuthenticated.value = true
                        _currentUserEmail.value = SupabaseManager.currentUserEmail()
                        startLoading()
                        if (!autoRefreshStarted) {
                            autoRefreshStarted = true
                            startAutomaticRefresh()
                        }
                    }
                    is SessionStatus.NotAuthenticated -> {
                        _authLoading.value = false
                        _isAuthenticated.value = false
                        _currentUserEmail.value = null
                        _schedules.value = emptyList()
                    }
                    else -> _authLoading.value = false
                }
            }
        }
    }

    private fun startAutomaticRefresh() {
        // Polling ringan sebagai cadangan utama agar request tidak menumpuk.
        viewModelScope.launch {
            while (true) {
                if (_isAuthenticated.value) {
                    fetchLatestData()
                }
                delay(5000)
            }
        }

        // Jalankan Realtime di background untuk sensor_data dan relay_status
        viewModelScope.launch {
            try {
                val client = SupabaseManager.client ?: return@launch
                client.realtime.connect()
                val channel = client.realtime.channel("db_changes")
                
                val sensorFlow = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "sensor_data"
                }
                
                val relayFlow = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "relay_status"
                }
                
                channel.subscribe()
                
                // Collect masing-masing flow secara paralel
                launch { sensorFlow.collect { fetchLatestData() } }
                launch { relayFlow.collect { fetchRelayStatus() } }
                
            } catch (e: Exception) {
                Log.e(TAG, "Realtime error: ${e.message}")
            }
        }
    }

    fun fetchLatestData() {
        viewModelScope.launch(Dispatchers.IO) {
            if (sensorRequestInFlight) return@launch
            try {
                if (!_isAuthenticated.value) return@launch
                sensorRequestInFlight = true
                val client = SupabaseManager.client ?: return@launch
                val data = client.from("sensor_data")
                    .select {
                        order("createdat", order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                        limit(1)
                    }.decodeSingleOrNull<SensorData>()
                
                if (data != null && (data.id != _sensorData.value?.id)) {
                    _sensorData.value = data
                    _lastUpdate.value = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                    fetchSensorTrendSummary()
                    Log.d(TAG, "Data updated: Soil=${data.soilmoisture}")
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Sensor Error: ${e.message}")
            } finally {
                sensorRequestInFlight = false
            }
        }
    }

    fun fetchSensorTrendSummary() {
        viewModelScope.launch(Dispatchers.IO) {
            if (sensorTrendRequestInFlight) return@launch
            try {
                if (!_isAuthenticated.value) return@launch
                sensorTrendRequestInFlight = true
                val client = SupabaseManager.client ?: return@launch
                val data = client.from("sensor_data")
                    .select {
                        order("createdat", order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                        limit(1000)
                    }
                    .decodeList<SensorData>()

                _sensorTrendSummary.value = buildSensorTrendSummary(data)
            } catch (e: Throwable) {
                Log.e(TAG, "Sensor trend error: ${e.message}")
            } finally {
                sensorTrendRequestInFlight = false
            }
        }
    }

    fun fetchRelayStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            if (relayRequestInFlight) return@launch
            try {
                if (!_isAuthenticated.value) return@launch
                relayRequestInFlight = true
                val client = SupabaseManager.client ?: return@launch
                val data = client.from("relay_status")
                    .select().decodeList<RelayStatus>().toMutableList()
                
                // Tambahkan sakelar virtual "smart_mode" agar UI otomatis merender tombol tanpa perlu tambah tabel DB
                if (data.none { it.pumptype == "smart_mode" }) {
                    data.add(RelayStatus(id = -1, pumptype = "smart_mode", ison = true))
                }

                // Urutkan berdasarkan pumptype agar "air" selalu di atas dan "pupuk" selalu di bawah (alphabetical)
                _relayStatuses.value = data.sortedBy { it.pumptype }
            } catch (e: Throwable) {
                Log.e(TAG, "Relay Error: ${e.message}")
            } finally {
                relayRequestInFlight = false
            }
        }
    }

    fun fetchSchedules() {
        viewModelScope.launch(Dispatchers.IO) {
            if (scheduleRequestInFlight) return@launch
            try {
                if (!_isAuthenticated.value) return@launch
                scheduleRequestInFlight = true
                _schedules.value = loadSchedules()
                syncSchedulesToEsp()
            } catch (e: Throwable) {
                Log.e(TAG, "Schedule Error: ${e.message}")
            } finally {
                scheduleRequestInFlight = false
            }
        }
    }

    fun addSchedule(pumpType: String, time: String, days: List<String>, isActive: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _scheduleMessage.value = null
                SupabaseManager.insertSchedule(
                    ScheduleInsert(
                        pumptype = pumpType,
                        time = time,
                        days = days,
                        isactive = isActive
                    )
                )
                fetchSchedules()
                _scheduleMessage.value = "Jadwal berhasil ditambahkan."
            } catch (e: Throwable) {
                Log.e(TAG, "Add Schedule Error: ${e.message}")
                _scheduleMessage.value = "Gagal menambah jadwal: ${mapGenericError(e)}"
            }
        }
    }

    fun updateSchedule(scheduleId: Long, pumpType: String, time: String, days: List<String>, isActive: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _scheduleMessage.value = null
                SupabaseManager.updateSchedule(
                    scheduleId = scheduleId,
                    schedule = ScheduleUpdate(
                        pumptype = pumpType,
                        time = time,
                        days = days,
                        isactive = isActive
                    )
                )
                fetchSchedules()
                _scheduleMessage.value = "Jadwal berhasil diperbarui."
            } catch (e: Throwable) {
                Log.e(TAG, "Update Schedule Error: ${e.message}")
                _scheduleMessage.value = "Gagal memperbarui jadwal: ${mapGenericError(e)}"
            }
        }
    }

    fun deleteSchedule(scheduleId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _scheduleMessage.value = null
                SupabaseManager.deleteSchedule(scheduleId)
                val refreshedSchedules = loadSchedules()
                _schedules.value = refreshedSchedules

                if (refreshedSchedules.any { it.id == scheduleId }) {
                    _scheduleMessage.value = "Gagal hapus jadwal: data masih ada di server."
                } else {
                    _scheduleMessage.value = "Jadwal berhasil dihapus."
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Delete Schedule Error: ${e.message}")
                _scheduleMessage.value = "Gagal hapus jadwal: ${mapGenericError(e)}"
            }
        }
    }

    fun clearScheduleMessage() {
        _scheduleMessage.value = null
    }

    fun signIn(email: String, password: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _authMessage.value = null
                SupabaseManager.signIn(email.trim(), password)
                _authMessage.value = "Login berhasil."
            } catch (e: Throwable) {
                Log.e(TAG, "Sign In Error: ${e.message}")
                _authMessage.value = mapSignInError(e)
            }
        }
    }

    fun signOut() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                SupabaseManager.signOut()
                _authMessage.value = "Logout berhasil."
            } catch (e: Throwable) {
                Log.e(TAG, "Sign Out Error: ${e.message}")
                _authMessage.value = "Logout gagal: ${mapGenericError(e)}"
            }
        }
    }

    fun clearAuthMessage() {
        _authMessage.value = null
    }

    private fun mapSignInError(error: Throwable): String {
        val rawMessage = error.message.orEmpty()
        val normalized = rawMessage.lowercase()

        // Handle generic network exceptions like UnknownHostException, ConnectException, etc.
        if (error is java.net.UnknownHostException || error is java.net.ConnectException ||
            "network" in normalized || "timeout" in normalized || "unable to resolve host" in normalized || "failed to connect" in normalized) {
            return "Koneksi internet terputus. Silakan periksa jaringan Anda."
        }

        return when {
            "invalid login credentials" in normalized -> "Login gagal: email atau password salah."
            "email not confirmed" in normalized -> "Login gagal: email belum terverifikasi."
            "invalid email" in normalized -> "Login gagal: format email tidak valid."
            else -> "Terjadi kesalahan sistem. Silakan coba lagi nanti."
        }
    }

    private fun mapGenericError(error: Throwable): String {
        val rawMessage = error.message.orEmpty().lowercase()
        if (error is java.net.UnknownHostException || error is java.net.ConnectException ||
            "network" in rawMessage || "timeout" in rawMessage || "unable to resolve host" in rawMessage || "failed to connect" in rawMessage) {
            return "Koneksi internet terputus. Silakan periksa jaringan Anda."
        }
        return "Terjadi kesalahan sistem. Coba beberapa saat lagi."
    }

    private suspend fun loadSchedules(): List<Schedule> {
        val client = SupabaseManager.client ?: return emptyList()
        val data = client.from("schedules")
            .select()
            .decodeList<Schedule>()
        // Urutkan jadwal berdasarkan jam
        return data.sortedBy { it.time }
    }

    private fun buildSensorTrendSummary(data: List<SensorData>): SensorTrendSummary {
        val today = LocalDate.now()
        val parsedData = data.mapNotNull { sensor ->
            sensor.createdat.toLocalDateTimeOrNull()?.let { dateTime -> dateTime to sensor }
        }
        val todayData = parsedData.filter { it.first.toLocalDate() == today }
        val monthData = data.filter {
            val date = it.createdat.toLocalDateOrNull()
            date?.year == today.year && date.month == today.month
        }
        val yearData = data.filter { it.createdat.toLocalDateOrNull()?.year == today.year }

        return SensorTrendSummary(
            daily = buildDailyTrend(todayData),
            monthly = buildMonthlyTrend(monthData, today),
            yearly = buildYearlyTrend(yearData)
        )
    }

    private fun buildDailyTrend(data: List<Pair<LocalDateTime, SensorData>>): List<SensorTrendPoint> {
        val grouped = data.groupBy { it.first.hour }
        return (0..23).map { hour ->
            val values = grouped[hour].orEmpty().map { it.second }
            SensorTrendPoint(
                label = "%02d".format(hour),
                soilMoisture = values.mapNotNull { it.soilmoisture }.averageOrNull()?.toFloat(),
                phLevel = values.mapNotNull { it.phlevel }.averageOrNull()?.toFloat()
            )
        }
    }

    private fun buildMonthlyTrend(data: List<SensorData>, today: LocalDate): List<SensorTrendPoint> {
        val grouped = data.groupBy { it.createdat.toLocalDateOrNull()?.dayOfMonth }
        return (1..today.lengthOfMonth()).map { day ->
            val values = grouped[day].orEmpty()
            SensorTrendPoint(
                label = day.toString(),
                soilMoisture = values.mapNotNull { it.soilmoisture }.averageOrNull()?.toFloat(),
                phLevel = values.mapNotNull { it.phlevel }.averageOrNull()?.toFloat()
            )
        }
    }

    private fun buildYearlyTrend(data: List<SensorData>): List<SensorTrendPoint> {
        val grouped = data.groupBy { it.createdat.toLocalDateOrNull()?.monthValue }
        return (1..12).map { month ->
            val values = grouped[month].orEmpty()
            SensorTrendPoint(
                label = Month.of(month).name.take(3),
                soilMoisture = values.mapNotNull { it.soilmoisture }.averageOrNull()?.toFloat(),
                phLevel = values.mapNotNull { it.phlevel }.averageOrNull()?.toFloat()
            )
        }
    }

    private fun String?.toLocalDateOrNull(): LocalDate? {
        if (this.isNullOrBlank()) return null
        // Konversi ke zona waktu lokal perangkat (WIB +7) sebelum ekstrak tanggal
        // Tanpa ini, data jam 23:00 WIB (= 16:00 UTC) bisa terbaca sebagai hari sebelumnya
        return runCatching {
            OffsetDateTime.parse(this)
                .atZoneSameInstant(java.time.ZoneId.systemDefault())
                .toLocalDate()
        }.getOrNull()
            ?: runCatching { LocalDateTime.parse(this).toLocalDate() }.getOrNull()
    }

    private fun String?.toLocalDateTimeOrNull(): LocalDateTime? {
        if (this.isNullOrBlank()) return null
        // Konversi ke zona waktu lokal perangkat (WIB +7) sebelum ekstrak datetime
        return runCatching {
            OffsetDateTime.parse(this)
                .atZoneSameInstant(java.time.ZoneId.systemDefault())
                .toLocalDateTime()
        }.getOrNull()
            ?: runCatching { LocalDateTime.parse(this) }.getOrNull()
    }

    private fun List<Float>.averageOrNull(): Double? {
        if (isEmpty()) return null
        return average()
    }

    fun toggleRelay(relay: RelayStatus) {
        val targetState = !relay.ison
        
        // Optimistic UI Update: Langsung ubah UI secara instan agar terasa sangat responsif (Real-time)
        val currentRelays = _relayStatuses.value.map {
            if (it.pumptype == relay.pumptype) it.copy(ison = targetState) else it
        }
        _relayStatuses.value = currentRelays

        viewModelScope.launch(Dispatchers.IO) {
            try {
                _controlMessage.value = null
                
                Log.d(TAG, "=== DEBUG TOGGLE ===")
                Log.d(TAG, "Pump Type: ${relay.pumptype}, Target State: $targetState")
                
                // 1. Kirim lokal via WebSocket
                val togglePayload = WsRelayToggle(
                    action = "toggle_relay",
                    pumptype = relay.pumptype,
                    ison = targetState
                )
                val jsonStr = kotlinx.serialization.json.Json.encodeToString(WsRelayToggle.serializer(), togglePayload)
                Log.d(TAG, "Generated JSON: $jsonStr")
                
                val sentLocally = webSocket?.send(jsonStr) ?: false
                Log.d(TAG, "sentLocally = $sentLocally, webSocket is null? ${webSocket == null}")
                
                if (sentLocally) {
                    Log.d(TAG, "Sent relay toggle via WebSocket: $jsonStr")
                    // Backup status baru ke Supabase secara background
                    SupabaseManager.updateRelayStatus(relay.pumptype, targetState)
                } else {
                    Log.w(TAG, "WebSocket disconnected, sending via Supabase Cloud fallback")
                    SupabaseManager.updateRelayStatus(relay.pumptype, targetState)
                }
                Log.d(TAG, "=== END DEBUG TOGGLE ===")
                
            } catch (e: Throwable) {
                Log.e(TAG, "Toggle Error: ${e.message}")
                e.printStackTrace()
                // Revert optimistic update
                val revertedRelays = _relayStatuses.value.map {
                    if (it.pumptype == relay.pumptype) it.copy(ison = relay.ison) else it
                }
                _relayStatuses.value = revertedRelays
                // Tampilkan pesan error yang user-friendly di UI (production-ready)
                _controlMessage.value = "Gagal mengubah status pompa: ${mapGenericError(e)}"
            }
        }
    }

    fun setEspIpAddress(ip: String) {
        if (_espIpAddress.value != ip) {
            _espIpAddress.value = ip
            connectWebSocket()
        }
    }

    fun connectWebSocket() {
        webSocket?.close(1000, "Reconnecting")
        val ip = _espIpAddress.value
        if (ip.isBlank()) {
            _webSocketStatus.value = "IP ESP32 Kosong/Belum Terdeteksi"
            return
        }
        
        Log.d(TAG, "Connecting to WebSocket: ws://$ip:81")
        _webSocketStatus.value = "Menghubungkan ke $ip..."
        val request = Request.Builder()
            .url("ws://$ip:81")
            .build()
            
        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                Log.d(TAG, "WebSocket Connected to ESP32 at $ip")
                _webSocketStatus.value = "🟢 Terhubung ke ESP32 ($ip)"
                // Reset flag dan catat waktu koneksi dibuka.
                // Data WebSocket pertama diabaikan selama 1500ms (debounce stabilisasi)
                isWsConnectionStable = false
                wsOpenTimestamp = System.currentTimeMillis()
                viewModelScope.launch {
                    delay(1500L)
                    isWsConnectionStable = true
                    Log.d(TAG, "WebSocket now stable, accepting sensor data.")
                }
                // Segera muat relay status dari Supabase saat WebSocket terhubung
                // agar ControlScreen tidak tertahan di "Connecting to hardware..."
                // menunggu pesan pertama yang mungkin terlambat datang dari ESP32.
                fetchRelayStatus()
                syncSchedulesToEsp()
            }
            
            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                    if (text.contains("\"action\"") && text.contains("\"request_schedules\"")) {
                        syncSchedulesToEsp()
                        return
                    }

                    // ==================== WEBSOCKET STABILITY GUARD ====================
                    // Abaikan semua data sensor selama 1500ms pertama setelah koneksi dibuka.
                    // Ini mencegah data noise/parsial dari fase reconnecting masuk ke UI.
                    if (!isWsConnectionStable) {
                        Log.w(TAG, "[STABILITY GUARD] Ignoring data — WS not yet stable (${System.currentTimeMillis() - wsOpenTimestamp}ms elapsed)")
                        return
                    }

                    val state = json.decodeFromString<EspLiveState>(text)

                    // ==================== PH PLAUSIBILITY CHECK ====================
                    // Jika nilai pH baru melompat lebih dari 2.0 unit dari nilai valid terakhir
                    // dalam satu pembacaan, ini dianggap noise/transisi dan nilai lama dipertahankan.
                    val prevPh = lastValidPhLevel
                    val incomingPh = state.phlevel
                    val safePh: Float = if (prevPh != null && Math.abs(incomingPh - prevPh) > 2.0f) {
                        Log.w(TAG, "[PH GUARD] Suspicious jump detected: $prevPh -> $incomingPh. Holding last valid value.")
                        prevPh // Pakai nilai lama yang sudah valid
                    } else {
                        lastValidPhLevel = incomingPh // Nilai valid, simpan sebagai referensi baru
                        incomingPh
                    }

                    // Update UI sensor data dengan nilai yang sudah divalidasi
                    _sensorData.value = SensorData(
                        id = null,
                        createdat = state.esp_time ?: SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.getDefault()).format(Date()),
                        soilmoisture = state.soilmoisture,
                        phlevel = safePh
                    )
                    _lastUpdate.value = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

                    // Update UI relay status instan
                    val currentRelays = _relayStatuses.value.map { relay ->
                        if (relay.pumptype == "air") {
                            relay.copy(ison = state.water_pump)
                        } else if (relay.pumptype == "pupuk") {
                            relay.copy(ison = state.fertilizer_pump)
                        } else if (relay.pumptype == "smart_mode") {
                            relay.copy(ison = state.smart_mode)
                        } else {
                            relay
                        }
                    }
                    _relayStatuses.value = currentRelays

                    // Throttling: Backup data ke Supabase tiap 60 detik
                    throttleSaveSensorToSupabase(state.soilmoisture, safePh)

                } catch (e: Exception) {
                    Log.e(TAG, "Error parsing WebSocket message: ${e.message}")
                }
            }
            
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "WebSocket Closed, reconnecting in 5s...")
                _webSocketStatus.value = "🔴 Terputus dari ESP32"
                // Reset stability flag agar siklus debounce berjalan ulang saat reconnect
                isWsConnectionStable = false
                viewModelScope.launch {
                    delay(5000)
                    connectWebSocket()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
                Log.e(TAG, "WebSocket Failure: ${t.message}, reconnecting in 5s...")
                _webSocketStatus.value = "🔴 Koneksi Gagal (Mencoba ulang...)"
                // Reset stability flag agar siklus debounce berjalan ulang saat reconnect
                isWsConnectionStable = false
                viewModelScope.launch {
                    delay(5000)
                    connectWebSocket()
                }
            }
        })
    }

    fun syncSchedulesToEsp() {
        viewModelScope.launch {
            try {
                val activeSchedules = _schedules.value.filter { it.isactive }
                val syncPayload = WsScheduleSync(
                    action = "sync_schedules",
                    schedules = activeSchedules
                )
                val jsonStr = kotlinx.serialization.json.Json.encodeToString(WsScheduleSync.serializer(), syncPayload)
                val sent = webSocket?.send(jsonStr) ?: false
                if (sent) {
                    Log.d(TAG, "Sent synced schedules to ESP: $jsonStr")
                } else {
                    Log.w(TAG, "Could not send schedules: WebSocket disconnected")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to encode/send schedules: ${e.message}")
            }
        }
    }
    
    fun discoverEsp32Ip() {
        _webSocketStatus.value = "Mencari alat otomatis..."
        viewModelScope.launch(Dispatchers.IO) {
            var multicastLock: WifiManager.MulticastLock? = null
            try {
                // Ambil WifiManager dan aktifkan MulticastLock agar broadcast/multicast tidak di-block oleh sistem
                val wifiManager = getApplication<Application>().getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicastLock = wifiManager?.createMulticastLock("Esp32DiscoveryLock")?.apply {
                    setReferenceCounted(true)
                    acquire()
                }

                val sendData = "DISCOVER_ESP32".toByteArray()
                
                // Cari semua IPv4 interface address yang bukan loopback
                val localAddresses = mutableListOf<Pair<java.net.InetAddress, java.net.InetAddress>>() // Pair<LocalIP, BroadcastIP>
                
                val interfaces = java.net.NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements()) {
                    val networkInterface = interfaces.nextElement()
                    if (networkInterface.isLoopback) continue
                    for (interfaceAddress in networkInterface.interfaceAddresses) {
                        val address = interfaceAddress.address
                        if (address is java.net.Inet4Address) {
                            // Hitung broadcast address
                            var broadcast = interfaceAddress.broadcast
                            if (broadcast == null) {
                                val ipBytes = address.address
                                val prefix = interfaceAddress.networkPrefixLength
                                if (prefix in 1..30) {
                                    try {
                                        val netmask = (-1 shl (32 - prefix.toInt()))
                                        val broadcastBytes = ByteArray(4)
                                        for (i in 0..3) {
                                            val shift = 24 - (i * 8)
                                            val maskByte = ((netmask ushr shift) and 0xFF).toByte()
                                            broadcastBytes[i] = (ipBytes[i].toInt() or maskByte.toInt().inv()).toByte()
                                        }
                                        broadcast = java.net.InetAddress.getByAddress(broadcastBytes)
                                    } catch (e: Exception) {
                                        Log.e(TAG, "Error computing manual broadcast address: ${e.message}")
                                    }
                                }
                            }
                            
                            // Fallback jika broadcast masih null (asumsikan subnet mask /24 yang sangat umum)
                            if (broadcast == null) {
                                try {
                                    val ipBytes = address.address
                                    ipBytes[3] = 255.toByte()
                                    broadcast = java.net.InetAddress.getByAddress(ipBytes)
                                } catch (e: Exception) {}
                            }
                            
                            if (broadcast != null) {
                                localAddresses.add(Pair(address, broadcast))
                            }
                        }
                    }
                }
                
                // Tambahkan fallback standar hotspot berbagai pabrikan (Samsung, Pixel, Xiaomi, dll) jika tidak terdeteksi
                try {
                    localAddresses.add(Pair(java.net.InetAddress.getByName("192.168.43.1"), java.net.InetAddress.getByName("192.168.43.255")))
                } catch (e: Exception) {}
                try {
                    localAddresses.add(Pair(java.net.InetAddress.getByName("192.168.49.1"), java.net.InetAddress.getByName("192.168.49.255")))
                } catch (e: Exception) {}
                try {
                    localAddresses.add(Pair(java.net.InetAddress.getByName("192.168.45.1"), java.net.InetAddress.getByName("192.168.45.255")))
                } catch (e: Exception) {}
                
                var foundIp: String? = null
                
                // Jalankan pencarian secara paralel untuk setiap interface
                val jobs = localAddresses.distinct().map { (localIp, broadcastIp) ->
                    launch(Dispatchers.IO) {
                        var socket: java.net.DatagramSocket? = null
                        try {
                            // Bind socket ke IP interface lokal agar dipaksa melewati interface tersebut (menghindari cellular routing)
                            socket = java.net.DatagramSocket(java.net.InetSocketAddress(localIp, 0))
                            socket.broadcast = true
                            socket.soTimeout = 2500 // Tunggu respons 2.5 detik pada interface ini
                            
                            Log.d(TAG, "Starting discovery on interface: $localIp, sending to: $broadcastIp")
                            
                            // Kirim paket 3 kali
                            for (attempt in 1..3) {
                                try {
                                    val sendPacket = java.net.DatagramPacket(sendData, sendData.size, broadcastIp, 8888)
                                    socket.send(sendPacket)
                                    // Kirim juga ke 255.255.255.255 dari socket ini
                                    val globalPacket = java.net.DatagramPacket(sendData, sendData.size, java.net.InetAddress.getByName("255.255.255.255"), 8888)
                                    socket.send(globalPacket)
                                } catch (e: Exception) {
                                    Log.w(TAG, "Failed to send packet from $localIp: ${e.message}")
                                }
                                delay(100)
                            }
                            
                            // Tunggu balasan
                            val receiveData = ByteArray(1024)
                            val receivePacket = java.net.DatagramPacket(receiveData, receiveData.size)
                            socket.receive(receivePacket)
                            
                            val response = String(receivePacket.data, 0, receivePacket.length)
                            if (response.startsWith("ESP32_IP:")) {
                                val ip = response.substringAfter("ESP32_IP:").trim()
                                Log.d(TAG, "Interface $localIp berhasil menemukan ESP32 di IP: $ip")
                                foundIp = ip
                            }
                        } catch (e: java.net.SocketTimeoutException) {
                            Log.d(TAG, "Discovery timeout on interface: $localIp")
                        } catch (e: Exception) {
                            Log.e(TAG, "Error on interface $localIp: ${e.message}")
                        } finally {
                            socket?.close()
                        }
                    }
                }.toMutableList()
                
                // Tambahkan pencarian menggunakan socket unbound sebagai fallback/safety net
                jobs.add(launch(Dispatchers.IO) {
                    var socket: java.net.DatagramSocket? = null
                    try {
                        socket = java.net.DatagramSocket()
                        socket.broadcast = true
                        socket.soTimeout = 2500
                        Log.d(TAG, "Starting discovery on unbound default socket")
                        for (attempt in 1..3) {
                            try {
                                val globalPacket = java.net.DatagramPacket(sendData, sendData.size, java.net.InetAddress.getByName("255.255.255.255"), 8888)
                                socket.send(globalPacket)
                                
                                // Kirim ke berbagai range subnet hotspot pabrikan standar
                                val subnets = listOf("192.168.43.255", "192.168.49.255", "192.168.45.255")
                                for (subnet in subnets) {
                                    try {
                                        val hotspotPacket = java.net.DatagramPacket(sendData, sendData.size, java.net.InetAddress.getByName(subnet), 8888)
                                        socket.send(hotspotPacket)
                                    } catch (e: Exception) {}
                                }
                            } catch (e: Exception) {}
                            delay(100)
                        }
                        
                        val receiveData = ByteArray(1024)
                        val receivePacket = java.net.DatagramPacket(receiveData, receiveData.size)
                        socket.receive(receivePacket)
                        
                        val response = String(receivePacket.data, 0, receivePacket.length)
                        if (response.startsWith("ESP32_IP:")) {
                            val ip = response.substringAfter("ESP32_IP:").trim()
                            Log.d(TAG, "Unbound socket berhasil menemukan ESP32 di IP: $ip")
                            foundIp = ip
                        }
                    } catch (e: Exception) {
                        Log.d(TAG, "Unbound socket discovery timeout/failed: ${e.message}")
                    } finally {
                        socket?.close()
                    }
                })
                
                // Tunggu semua job selesai atau jika foundIp sudah terisi
                // Kita tunggu maksimal 3.5 detik
                var elapsed = 0
                while (foundIp == null && elapsed < 35) {
                    delay(100)
                    elapsed++
                }
                
                // Cancel semua job jika sudah selesai
                jobs.forEach { it.cancel() }
                
                val ip = foundIp
                if (ip != null) {
                    withContext(Dispatchers.Main) {
                        _espIpAddress.value = ip
                        _controlMessage.value = "ESP32_IP_FOUND"
                        connectWebSocket()
                    }
                } else {
                    throw Exception("Tidak ada respons dari alat ESP32.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "UDP Discovery Failed: ${e.message}")
                withContext(Dispatchers.Main) {
                    _controlMessage.value = "ESP32_IP_NOT_FOUND"
                    if (_espIpAddress.value.isNotBlank()) {
                        Log.d(TAG, "Discovery gagal, mencoba IP terakhir: ${_espIpAddress.value}")
                        _webSocketStatus.value = "Gagal temukan otomatis. Mencoba IP terakhir (${_espIpAddress.value})..."
                        connectWebSocket()
                    } else {
                        _webSocketStatus.value = "Gagal menemukan otomatis. Masukkan IP Manual."
                    }
                }
            } finally {
                try {
                    if (multicastLock?.isHeld == true) {
                        multicastLock.release()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error releasing MulticastLock: ${e.message}")
                }
            }
        }
    }

    private fun throttleSaveSensorToSupabase(soilmoisture: Float, phlevel: Float) {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastSupabaseSaveTime >= 60000) {
            lastSupabaseSaveTime = currentTime
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val client = SupabaseManager.client ?: return@launch
                    val data = SensorData(
                        soilmoisture = soilmoisture,
                        phlevel = phlevel
                    )
                    client.from("sensor_data").insert(data)
                    Log.d(TAG, "Throttled sensor data saved to Supabase: Soil=$soilmoisture, pH=$phlevel")
                } catch (e: Throwable) {
                    Log.e(TAG, "Error saving throttled sensor data: ${e.message}")
                }
            }
        }
    }

    fun clearControlMessage() {
        _controlMessage.value = null
    }
}
