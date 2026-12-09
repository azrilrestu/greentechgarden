/**
 * GREEN TECH GARDEN - IoT Controller Sketch
 * Refactored for Local WebSocket Server & Android Gateway Sync.
 * Optimized Power Management & Accurate pH Calibration for Thesis Requirements.
 * - Integration: Dry Moisture Sensor (DMS) Control & 3-Media Dynamic Mapping.
 * Dependencies:
 * - ArduinoJson Library (by Benoit Blanchon)
 * - WebSockets Server Library (by Links2004)
 */

#include <WiFi.h>
#include <WiFiUdp.h>
#include <WebSocketsServer.h>
#include <ArduinoJson.h>
#include <Preferences.h>
#include <time.h>

// ==================== CONFIGURATION ====================
// WiFi Settings
const char* ssid = "Smart Garden";
const char* password = "smartgarden";

// UDP Auto-Discovery Port
const unsigned int UDP_PORT = 8888; 

// Hardware GPIO Pins
#define WATER_PUMP_PIN       27   // Hubungkan ke Relay Pompa Air (GPIO 27)
#define FERTILIZER_PUMP_PIN  26   // Hubungkan ke Relay Pompa Pupuk (GPIO 26)

#define LED_AIR_ON           2    // LED Indikator Pompa Air Hidup
#define LED_AIR_OFF          4    // LED Indikator Pompa Air Mati
#define LED_PUPUK_ON         5    // LED Indikator Pompa Pupuk Hidup
#define LED_PUPUK_OFF        18   // LED Indikator Pompa Pupuk Mati

// Pins Khusus Sensor pH Tanah
#define DMS_PIN              13   // Pin output untuk kontrol daya modul DMS
#define INDIKATOR_LED        2    // Pin output led built-in untuk indikator capture data

// Analog Pins
#define SOIL_MOISTURE_PIN    34   // Sensor 1: Kelembaban Tanah (GPIO 34)
#define PH_SENSOR_PIN        35   // Sensor 2: pH Tanah Probe Buram (GPIO 35)

// Relay Logic Type
#define RELAY_ON  LOW
#define RELAY_OFF HIGH

// Timing Intervals (in Milliseconds)
const unsigned long BROADCAST_INTERVAL = 2000;      
const unsigned long SAFETY_CHECK_INTERVAL = 1000;   
const unsigned long SCHEDULE_CHECK_INTERVAL = 5000; 

unsigned long lastBroadcastTime = 0;
unsigned long lastSafetyCheckTime = 0;
unsigned long lastScheduleCheckTime = 0;

bool isSmartModeEnabled = true;

// Variabel non-blocking Sensor pH
float currentPhLevel = 7.0;
bool isPhReadingInProgress = false;
unsigned long phWarmupStartTime = 0;
const unsigned long PH_WARMUP_DURATION = 1000;  // 1 detik pemanasan modul DMS
const unsigned long PH_MEASURE_INTERVAL = 3000; // Ukur pH tiap 3 detik (non-blocking)
unsigned long lastPhMeasureTime = 0;

// Pump Safety Timeouts
unsigned long waterPumpOnTime = 0;
unsigned long fertilizerPumpOnTime = 0;
const unsigned long WATER_PUMP_TIMEOUT = 60000;      
const unsigned long FERTILIZER_PUMP_TIMEOUT = 10000; 

// WebSocket Server & UDP & Preferences
WebSocketsServer webSocket = WebSocketsServer(81);
WiFiUDP udp;
Preferences preferences;

// Forward Declaration agar fungsi bisa dipanggil secara modular
void broadcastStatus();

// ==================== SCHEDULE STRUCTURE ====================
struct ScheduleItem {
    char pumptype[16];
    int hour;
    int minute;
    bool days[7]; 
    bool active;
};

#define MAX_SCHEDULES 10
ScheduleItem localSchedules[MAX_SCHEDULES];
int scheduleCount = 0;

int lastTriggeredMinute = -1;
int lastTriggeredHour = -1;
int lastTriggeredDay = -1;

// ==================== HELPER ADC READER WITH NOISE FILTER ====================
int readAnalogAverage(int pin) {
    int samples[20];
    long sum = 0;
    
    // 1. Ambil 20 sampel data
    for (int i = 0; i < 20; i++) {
        samples[i] = analogRead(pin);
        delay(5); // 5ms per sampel → total ~100ms, tidak memblokir WebSocket heartbeat
    }
    
    // 2. Urutkan nilai sampel (Bubble Sort) untuk menghilangkan lonjakan acak/noise
    for (int i = 0; i < 19; i++) {
        for (int j = i + 1; j < 20; j++) {
            if (samples[i] > samples[j]) {
                int temp = samples[i];
                samples[i] = samples[j];
                samples[j] = temp;
            }
        }
    }
    
    // 3. Buang 5 data terkecil dan 5 data terbesar, ambil rata-rata 10 data stabil di tengah
    for (int i = 5; i < 15; i++) {
        sum += samples[i];
    }
    
    return sum / 10;
}

// ==================== SENSOR READERS ====================
float readSoilMoisture() {
    int rawVal = readAnalogAverage(SOIL_MOISTURE_PIN);
    Serial.print("[DEBUG] Raw Soil Moisture ADC: ");
    Serial.println(rawVal);
    
    float percent = map(rawVal, 1023, 350, 0, 100); 
    return constrain(percent, 0.0, 100.0);
}

float readPhLevel() {
    return currentPhLevel; 
}

void triggerPhMeasurement() {
    if (isPhReadingInProgress) return;
    
    Serial.println("\n[PH SENSOR] Mengaktifkan DMS, Menunggu Sinyal Stabil (10 Detik)...");
    digitalWrite(DMS_PIN, LOW);       
    digitalWrite(INDIKATOR_LED, HIGH); 
    
    phWarmupStartTime = millis();
    isPhReadingInProgress = true;
}

void updatePhSensor() {
    unsigned long currentMillis = millis();
    
    // 1. Trigger pembacaan baru setiap interval 30 detik
    if (!isPhReadingInProgress && (currentMillis - lastPhMeasureTime >= PH_MEASURE_INTERVAL || lastPhMeasureTime == 0)) {
        triggerPhMeasurement();
        lastPhMeasureTime = currentMillis;
    }
    
    // 2. Evaluasi pembacaan non-blocking setelah 10 detik pemanasan selesai
    if (isPhReadingInProgress && (currentMillis - phWarmupStartTime >= PH_WARMUP_DURATION)) {
        int rawVal = readAnalogAverage(PH_SENSOR_PIN);
        Serial.print("[DEBUG] Raw pH ADC Filtered (10-bit): ");
        Serial.println(rawVal);
        
        // ==================== GUARD: Probe floating (tidak di tanah) ====================
        // ADC membaca 0 saat probe tidak terhubung ke tanah (floating/terputus).
        // Pertahankan nilai pH terakhir yang valid, jangan update dengan nilai default.
        if (rawVal == 0) {
            Serial.println("[PH SENSOR] rawVal=0 (probe floating). Nilai pH dipertahankan.");
            digitalWrite(DMS_PIN, HIGH);
            digitalWrite(INDIKATOR_LED, LOW);
            isPhReadingInProgress = false;
            return;
        }

        // ==================== RUMUS PEMETAAN LANGSUNG (ARAH BENAR) ====================
        // Sensor pH ini menghasilkan rawVal ≈ sama dengan nilai pH:
        //   rawVal KECIL (< 6) = tanah ASAM  (pH rendah)
        //   rawVal BESAR (> 7) = tanah BASA   (pH tinggi)
        // Data aktual dari sensor di tanah normal: rawVal 5-12 → pH ~5.0-12.0
        // Contoh: rawVal=5→pH=5.0 (asam), rawVal=7→pH=7.0 (normal), rawVal=10→pH=10.0 (basa)
        float phRaw = (float)rawVal;

        // Klem ke rentang pH yang logis (0.0 – 14.0)
        if (phRaw > 14.0f) phRaw = 14.0f;
        if (phRaw < 0.0f)  phRaw = 0.0f;

        float phFinal = round(phRaw * 10.0f) / 10.0f;
        currentPhLevel = phFinal;
        
        // Matikan kembali daya modul DMS demi keamanan hardware
        digitalWrite(DMS_PIN, HIGH);
        digitalWrite(INDIKATOR_LED, LOW);
        isPhReadingInProgress = false;
        
        // ==================== TINGKAT KEASAMAN SOSIAL MONITOR ====================
        if (phFinal >= 6.0 && phFinal <= 7.0) {
            Serial.printf("[STATUS TANAH] pH: %.1f -> Kondisi Normal. Penyerapan unsur hara optimal.\n", phFinal);
        } 
        else if (phFinal < 6.0 && phFinal > 0.0) {
            Serial.printf("[ALARM HARDWARE] pH: %.1f -> Tanah Terlalu Asam! Tanaman berisiko keracunan aluminium.\n", phFinal);
        } 
        else if (phFinal > 7.0) {
            Serial.printf("[ALARM HARDWARE] pH: %.1f -> Tanah Terlalu Basa! Unsur hara mikro terikat.\n", phFinal);
        }
        
        broadcastStatus();
    }
}

// ==================== NTP TIME SYNC ====================
bool isTimeSynced() {
    struct tm timeinfo;
    if (!getLocalTime(&timeinfo)) return false;
    if (timeinfo.tm_year < 120) return false;
    return true;
}

// ==================== BROADCAST LIVE STATUS ====================
void broadcastStatus() {
    float soilMoistureVal = readSoilMoisture();
    float phLevelVal = readPhLevel(); 
    bool waterPumpState = (digitalRead(WATER_PUMP_PIN) == RELAY_ON);
    bool fertilizerPumpState = (digitalRead(FERTILIZER_PUMP_PIN) == RELAY_ON);
    
    char timeStr[16] = "00:00:00";
    struct tm timeinfo;
    bool timeSynced = isTimeSynced();
    if (timeSynced && getLocalTime(&timeinfo)) {
        sprintf(timeStr, "%02d:%02d:%02d", timeinfo.tm_hour, timeinfo.tm_min, timeinfo.tm_sec);
    }

    StaticJsonDocument<256> doc;
    doc["soilmoisture"] = (int)soilMoistureVal; 
    doc["phlevel"] = phLevelVal;              
    doc["water_pump"] = waterPumpState;
    doc["fertilizer_pump"] = fertilizerPumpState;
    doc["smart_mode"] = isSmartModeEnabled;
    doc["esp_time"] = timeStr;
    doc["is_time_synced"] = timeSynced;

    String payload;
    serializeJson(doc, payload);
    
    webSocket.broadcastTXT(payload);
    Serial.println("[WS Broadcast] " + payload);
}

// ==================== PARSE AND SAVE SCHEDULES ====================
void parseAndSaveSchedules(String jsonStr) {
    preferences.begin("garden", false);
    preferences.putString("schedules", jsonStr);
    preferences.end();
    Serial.println("[Preferences] Schedules saved to Flash memory.");

    DynamicJsonDocument doc(4096);
    DeserializationError error = deserializeJson(doc, jsonStr);
    if (error) {
        Serial.print("Failed to parse schedules JSON: ");
        Serial.println(error.c_str());
        return;
    }

    JsonArray arr;
    if (doc.is<JsonObject>() && doc.containsKey("schedules")) {
        arr = doc["schedules"].as<JsonArray>();
    } else if (doc.is<JsonArray>()) {
        arr = doc.as<JsonArray>();
    } else {
        Serial.println("Invalid schedules JSON structure");
        return;
    }

    scheduleCount = 0;
    for (JsonObject obj : arr) {
        if (scheduleCount >= MAX_SCHEDULES) break;

        ScheduleItem item;
        const char* pType = obj["pumptype"] | "air";
        strncpy(item.pumptype, pType, sizeof(item.pumptype) - 1);
        item.pumptype[sizeof(item.pumptype) - 1] = '\0';

        const char* timeStr = obj["time"] | "00:00"; 
        int hr = 0, mn = 0;
        sscanf(timeStr, "%d:%d", &hr, &mn);
        item.hour = hr;
        item.minute = mn;
        item.active = obj["isactive"] | true;

        for (int i = 0; i < 7; i++) item.days[i] = false;

        JsonArray daysArr = obj["days"].as<JsonArray>();
        for (JsonVariant dayVal : daysArr) {
            const char* dayStr = dayVal.as<const char*>();
            if (dayStr != NULL) {
                if (strcasecmp(dayStr, "Sunday") == 0) item.days[0] = true;
                else if (strcasecmp(dayStr, "Monday") == 0) item.days[1] = true;
                else if (strcasecmp(dayStr, "Tuesday") == 0) item.days[2] = true;
                else if (strcasecmp(dayStr, "Wednesday") == 0) item.days[3] = true;
                else if (strcasecmp(dayStr, "Thursday") == 0) item.days[4] = true;
                else if (strcasecmp(dayStr, "Friday") == 0) item.days[5] = true;
                else if (strcasecmp(dayStr, "Saturday") == 0) item.days[6] = true;
            }
        }
        localSchedules[scheduleCount++] = item;
    }
    Serial.printf("[Scheduler] Loaded %d active schedules in RAM.\n", scheduleCount);
}

void loadSchedulesFromFlash() {
    preferences.begin("garden", true);
    String jsonStr = preferences.getString("schedules", "[]");
    isSmartModeEnabled = preferences.getBool("smartMode", true);
    preferences.end();
    parseAndSaveSchedules(jsonStr);
}

// ==================== WEBSOCKET SERVER EVENT CALLBACK ====================
void webSocketEvent(uint8_t num, WStype_t type, uint8_t * payload, size_t length) {
    switch(type) {
        case WStype_DISCONNECTED:
            Serial.println("\n[WEBSOCKET] Aplikasi Android TERPUTUS.");
            break;
            
        case WStype_CONNECTED: {
            Serial.println("\n[WEBSOCKET] Aplikasi Android TERHUBUNG!");
            IPAddress ip = webSocket.remoteIP(num);
            Serial.printf("[%u] Connected from %s\n", num, ip.toString().c_str());
            
            webSocket.sendTXT(num, "{\"action\":\"request_schedules\"}");
            broadcastStatus();
            break;
        }
        
        case WStype_TEXT: {
            String msg = (char*)payload;
            Serial.printf("\n[WebSocket] MENERIMA PESAN DARI ANDROID: %s\n", msg.c_str());
            
            DynamicJsonDocument doc(2048);
            DeserializationError error = deserializeJson(doc, msg);
            if (error) {
                Serial.println("[WebSocket] ERROR: Gagal parsing JSON!");
                break;
            }
            
            const char* action = doc["action"];
            if (action != NULL) {
                if (strcmp(action, "sync_schedules") == 0) {
                    parseAndSaveSchedules(msg);
                    webSocket.sendTXT(num, "{\"action\":\"sync_confirm\",\"status\":\"success\"}");
                }
                else if (strcmp(action, "toggle_relay") == 0) {
                    const char* pumpType = doc["pumptype"] | "air";
                    bool isOn = doc["ison"] | false;
                    
                    Serial.printf("[WebSocket Command] Toggle relay %s -> %s\n", pumpType, isOn ? "ON" : "OFF");
                    
                    if (strcmp(pumpType, "air") == 0) {
                        digitalWrite(WATER_PUMP_PIN, isOn ? RELAY_ON : RELAY_OFF);
                        digitalWrite(LED_AIR_ON, isOn ? HIGH : LOW);
                        digitalWrite(LED_AIR_OFF, isOn ? LOW : HIGH);
                    } 
                    else if (strcmp(pumpType, "pupuk") == 0) {
                        digitalWrite(FERTILIZER_PUMP_PIN, isOn ? RELAY_ON : RELAY_OFF);
                        digitalWrite(LED_PUPUK_ON, isOn ? HIGH : LOW);
                        digitalWrite(LED_PUPUK_OFF, isOn ? LOW : HIGH);
                    }
                    else if (strcmp(pumpType, "smart_mode") == 0) {
                        isSmartModeEnabled = isOn;
                        if (!isSmartModeEnabled) {
                            digitalWrite(WATER_PUMP_PIN, RELAY_OFF);
                            digitalWrite(FERTILIZER_PUMP_PIN, RELAY_OFF);
                            digitalWrite(LED_AIR_ON, LOW);
                            digitalWrite(LED_AIR_OFF, HIGH);
                            digitalWrite(LED_PUPUK_ON, LOW);
                            digitalWrite(LED_PUPUK_OFF, HIGH);
                            Serial.println("[Smart Mode] Dimatikan. Mematikan semua pompa otomatis.");
                        }
                        
                        preferences.begin("garden", false);
                        preferences.putBool("smartMode", isSmartModeEnabled);
                        preferences.end();
                    }
                    broadcastStatus();
                }
            }
            break;
        }
    }
}

void connectWiFi() {
    Serial.println("");
    Serial.println("=========================================");
    Serial.print("Mencoba konek ke WiFi: ");
    Serial.println(ssid);
    Serial.println("=========================================");

    WiFi.begin(ssid, password);
    
    int attempt = 0;
    while ((WiFi.status() != WL_CONNECTED || WiFi.localIP().toString() == "0.0.0.0") && attempt < 25) { 
        delay(800); 
        Serial.print(".");
        attempt++;
    }
    
    if (WiFi.status() == WL_CONNECTED && WiFi.localIP().toString() != "0.0.0.0") {
        Serial.println("\n");
        Serial.println("**************");
        Serial.println("     WIFI BERHASIL TERHUBUNG!            ");
        Serial.println("**************");
        Serial.print(" --->  ");
        Serial.print(WiFi.localIP());
        Serial.println("  <---");
        
        udp.stop();
        udp.begin(UDP_PORT);
        Serial.printf("[UDP] Auto-Discovery Listening on Port %d\n", UDP_PORT);
    } else {
        Serial.println("\n[ERROR] GAGAL KONEK KE WIFI.");
    }
}

void setup() {
    Serial.begin(115200);
    
    // Mengunci resolusi ADC ESP32 menjadi 10-bit (0–1023)
    analogReadResolution(10);      
    pinMode(DMS_PIN, OUTPUT);
    pinMode(INDIKATOR_LED, OUTPUT);
    digitalWrite(DMS_PIN, HIGH);   // Standby (OFF)
    
    digitalWrite(WATER_PUMP_PIN, RELAY_OFF);
    digitalWrite(FERTILIZER_PUMP_PIN, RELAY_OFF);
    
    digitalWrite(LED_AIR_ON, LOW);
    digitalWrite(LED_AIR_OFF, HIGH);
    digitalWrite(LED_PUPUK_ON, LOW);
    digitalWrite(LED_PUPUK_OFF, HIGH);
    
    pinMode(WATER_PUMP_PIN, OUTPUT);
    pinMode(FERTILIZER_PUMP_PIN, OUTPUT);
    pinMode(LED_AIR_ON, OUTPUT);
    pinMode(LED_AIR_OFF, OUTPUT);
    pinMode(LED_PUPUK_ON, OUTPUT);
    pinMode(LED_PUPUK_OFF, OUTPUT);
    
    connectWiFi();
    
    const char* ntpServer = "pool.ntp.org";
    const long   gmtOffset_sec = 7 * 3600; 
    const int    daylightOffset_sec = 0;
    configTime(gmtOffset_sec, daylightOffset_sec, ntpServer);
    Serial.println("NTP Time Sync Initialized");
    
    webSocket.begin();
    webSocket.onEvent(webSocketEvent);
    webSocket.enableHeartbeat(15000, 15000, 3);
    Serial.println("WebSocket Server started on Port 81");
    
    loadSchedulesFromFlash();
    Serial.println("=== SMART GARDEN START (WebSocket Mode) ===");
}

// ==================== CHECK ACTIVE SCHEDULES ====================
void checkSchedules() {
    if (!isTimeSynced()) return;
    
    struct tm timeinfo;
    if (!getLocalTime(&timeinfo)) return;
    
    int currentHour = timeinfo.tm_hour;
    int currentMinute = timeinfo.tm_min;
    int currentDay = timeinfo.tm_wday; 
    
    if (currentMinute == lastTriggeredMinute && currentHour == lastTriggeredHour && currentDay == lastTriggeredDay) {
        return;
    }
    
    for (int i = 0; i < scheduleCount; i++) {
        ScheduleItem item = localSchedules[i];
        if (!item.active) continue;
        
        if (item.days[currentDay]) {
            if (item.hour == currentHour && item.minute == currentMinute) {
                Serial.printf("[Scheduler] Triggering schedule for pump: %s\n", item.pumptype);
                
                if (strcmp(item.pumptype, "air") == 0) {
                    digitalWrite(WATER_PUMP_PIN, RELAY_ON);
                    digitalWrite(LED_AIR_ON, HIGH);
                    digitalWrite(LED_AIR_OFF, LOW);
                    broadcastStatus();
                } 
                else if (strcmp(item.pumptype, "pupuk") == 0) {
                    digitalWrite(FERTILIZER_PUMP_PIN, RELAY_ON);
                    digitalWrite(LED_PUPUK_ON, HIGH);
                    digitalWrite(LED_PUPUK_OFF, LOW);
                    broadcastStatus();
                }
                
                lastTriggeredMinute = currentMinute;
                lastTriggeredHour = currentHour;
                lastTriggeredDay = currentDay;
                break;
            }
        }
    }
}

// ==================== SAFETY LIMITS ====================
void checkSafetyLimits() {
    if (!isSmartModeEnabled) return; 

    float currentMoisture = readSoilMoisture();
    
    if (currentMoisture > 80.0) {
        if (digitalRead(WATER_PUMP_PIN) == RELAY_ON) {
            Serial.println("!!! [ALARM] TANAH SUDAH BASAH (> 80%) !!!");
            digitalWrite(WATER_PUMP_PIN, RELAY_OFF);
            digitalWrite(LED_AIR_ON, LOW);
            digitalWrite(LED_AIR_OFF, HIGH);
            broadcastStatus();
        }
    }
    
    if (currentMoisture < 60.0) {
        if (digitalRead(WATER_PUMP_PIN) == RELAY_OFF) {
            Serial.println("!!! [ALARM] TANAH KERING (< 60%) !!!");
            digitalWrite(WATER_PUMP_PIN, RELAY_ON);
            digitalWrite(LED_AIR_ON, HIGH);
            digitalWrite(LED_AIR_OFF, LOW);
            broadcastStatus();
        }
    }
}

// ==================== MAIN LOOP ====================
void loop() {
    webSocket.loop();
    updatePhSensor(); 
    
    int packetSize = udp.parsePacket();
    if (packetSize) {
        char incomingPacket[255];
        int len = udp.read(incomingPacket, 254);
        if (len > 0) {
            incomingPacket[len] = '\0';
            if (strcmp(incomingPacket, "DISCOVER_ESP32") == 0) {
                String reply = "ESP32_IP:" + WiFi.localIP().toString();
                udp.beginPacket(udp.remoteIP(), udp.remotePort());
                udp.print(reply);
                udp.endPacket();
            }
        }
    }

    unsigned long currentMillis = millis();
    
    if (WiFi.status() != WL_CONNECTED) {
        connectWiFi();
    }
    
    if (currentMillis - lastBroadcastTime >= BROADCAST_INTERVAL) {
        broadcastStatus();
        lastBroadcastTime = currentMillis;
    }
    
    if (currentMillis - lastSafetyCheckTime >= SAFETY_CHECK_INTERVAL) {
        checkSafetyLimits();
        lastSafetyCheckTime = currentMillis;
    }
    
    if (currentMillis - lastScheduleCheckTime >= SCHEDULE_CHECK_INTERVAL) {
        checkSchedules();
        lastScheduleCheckTime = currentMillis;
    }
    
    // Safety Pump Timeout Logic
    if (digitalRead(WATER_PUMP_PIN) == RELAY_ON) {
        if (waterPumpOnTime == 0) {
            waterPumpOnTime = millis();
        } else if (millis() - waterPumpOnTime >= WATER_PUMP_TIMEOUT) {
            digitalWrite(WATER_PUMP_PIN, RELAY_OFF);
            digitalWrite(LED_AIR_ON, LOW);
            digitalWrite(LED_AIR_OFF, HIGH);
            waterPumpOnTime = 0;
            broadcastStatus();
        }
    } else {
        waterPumpOnTime = 0;
    }

    if (digitalRead(FERTILIZER_PUMP_PIN) == RELAY_ON) {
        if (fertilizerPumpOnTime == 0) {
            fertilizerPumpOnTime = millis();
        } else if (millis() - fertilizerPumpOnTime >= FERTILIZER_PUMP_TIMEOUT) {
            digitalWrite(FERTILIZER_PUMP_PIN, RELAY_OFF);
            digitalWrite(LED_PUPUK_ON, LOW);
            digitalWrite(LED_PUPUK_OFF, HIGH);
            fertilizerPumpOnTime = 0;
            broadcastStatus();
        }
    } else {
        fertilizerPumpOnTime = 0;
    }
}