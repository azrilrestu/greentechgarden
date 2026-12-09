package com.example.greentechgarden.data

import android.util.Log
import com.example.greentechgarden.data.ScheduleUpdate
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import com.example.greentechgarden.data.ScheduleInsert
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.realtime.Realtime
import io.ktor.client.engine.okhttp.OkHttp

object SupabaseManager {
    private const val TAG = "SupabaseManager"
    private const val SUPABASE_URL = "https://lhudlbclspefubrttsmj.supabase.co"
    private const val SUPABASE_KEY = "sb_publishable_ywleZ6J8UIFCL9piLGYTLA_-7GPfiNz"

    private var _client: SupabaseClient? = null

    val client: SupabaseClient?
        get() {
            if (_client == null) {
                try {
                    Log.d(TAG, "Initializing Supabase...")
                    _client = createSupabaseClient(SUPABASE_URL, SUPABASE_KEY) {
                        httpEngine = OkHttp.create()
                        install(Auth)
                        install(Postgrest)
                        install(Realtime)
                    }
                } catch (e: Throwable) {
                    Log.e(TAG, "CRITICAL FAILURE: ${e.message}", e)
                    return null
                }
            }
            return _client
        }

    suspend fun updateRelayStatus(pumpType: String, isOn: Boolean) {
        val safeClient = client ?: return
        try {
            safeClient.from("relay_status").update(
                mapOf("ison" to isOn)
            ) {
                filter {
                    eq("pumptype", pumpType)
                }
            }
            Log.d(TAG, "Relay update sent: pumptype=$pumpType, ison=$isOn")
        } catch (e: Exception) {
            Log.e(TAG, "Update Error: ${e.message}", e)
            throw e
        }
    }

    suspend fun signIn(email: String, password: String) {
        val safeClient = client ?: return
        safeClient.auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
    }

    suspend fun signOut() {
        client?.auth?.signOut()
    }

    fun currentUserEmail(): String? {
        return client?.auth?.currentSessionOrNull()?.user?.email
    }

    fun isAuthenticated(): Boolean {
        return client?.auth?.currentSessionOrNull() != null
    }

    suspend fun insertSchedule(schedule: ScheduleInsert) {
        val safeClient = client ?: return
        try {
            safeClient.from("schedules").insert(schedule)
        } catch (e: Exception) {
            Log.e(TAG, "Insert Schedule Error: ${e.message}")
            throw e
        }
    }

    suspend fun updateSchedule(scheduleId: Long, schedule: ScheduleUpdate) {
        val safeClient = client ?: return
        try {
            safeClient.from("schedules").update(schedule) {
                filter {
                    eq("id", scheduleId)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Update Schedule Error: ${e.message}")
            throw e
        }
    }

    suspend fun deleteSchedule(scheduleId: Long) {
        val safeClient = client ?: return
        try {
            safeClient.from("schedules").delete {
                filter {
                    eq("id", scheduleId)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Delete Schedule Error: ${e.message}")
            throw e
        }
    }
}
