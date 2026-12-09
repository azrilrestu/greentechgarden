package com.example.greentechgarden.data

import kotlinx.serialization.Serializable

@Serializable
data class SensorData(
    val id: Long? = null,
    val createdat: String? = null,
    val soilmoisture: Float? = null,
    val phlevel: Float? = null
)

data class SensorTrendPoint(
    val label: String,
    val soilMoisture: Float? = null,
    val phLevel: Float? = null
)

data class SensorTrendSummary(
    val daily: List<SensorTrendPoint> = emptyList(),
    val monthly: List<SensorTrendPoint> = emptyList(),
    val yearly: List<SensorTrendPoint> = emptyList()
)

@Serializable
data class RelayStatus(
    val id: Long? = null,
    val pumptype: String,
    val ison: Boolean,
    val updatedat: String? = null
)

@Serializable
data class Schedule(
    val id: Long? = null,
    val pumptype: String,
    val time: String,
    val days: List<String>,
    val isactive: Boolean = true
)

@Serializable
data class ScheduleInsert(
    val pumptype: String,
    val time: String,
    val days: List<String>,
    val isactive: Boolean = true
)

@Serializable
data class ScheduleUpdate(
    val pumptype: String? = null,
    val time: String? = null,
    val days: List<String>? = null,
    val isactive: Boolean? = null
)

@Serializable
data class EspLiveState(
    val soilmoisture: Float,
    val phlevel: Float,
    val water_pump: Boolean,
    val fertilizer_pump: Boolean,
    val smart_mode: Boolean = true,
    val esp_time: String? = null,
    val is_time_synced: Boolean = false
)

@Serializable
data class WsScheduleSync(
    val action: String,
    val schedules: List<Schedule>
)

@Serializable
data class WsRelayToggle(
    val action: String,
    val pumptype: String,
    val ison: Boolean
)
