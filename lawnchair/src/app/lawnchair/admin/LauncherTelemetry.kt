/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Custom modules & administration engine for Shashwat Launcher.
 */

/*
 * Copyright 2026, Shashwat Launcher
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.lawnchair.admin

import android.content.Context
import android.os.Build
import android.util.Log
import com.android.launcher3.BuildConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

object LauncherTelemetry {
    private const val TAG = "LauncherTelemetry"
    private const val NETWORK_TIMEOUT_MS = 5_000
    private const val PREFERENCES_NAME = "launcher_telemetry"
    private const val KEY_CONSENT_DECISION = "consent_decision"
    private const val KEY_CONSENT_GRANTED = "consent_granted"
    private const val KEY_INSTALL_ID = "anonymous_install_id"
    private const val KEY_LAST_HEARTBEAT_DAY = "last_heartbeat_day"
    private const val CONSENT_PREFS_NAME = "launcher_privacy"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ping(context: Context): Job = scope.launch {
        val appContext = context.applicationContext
        if (!isConsentGranted(appContext)) return@launch
        upsertInstallation(appContext)
        val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        val day = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        if (preferences.getString(KEY_LAST_HEARTBEAT_DAY, "") != day) {
            recordEvent(appContext, "launcher_opened", null)
            preferences.edit().putString(KEY_LAST_HEARTBEAT_DAY, day).apply()
        }
    }

    fun hasConsentDecision(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(CONSENT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CONSENT_DECISION, false)

    fun isConsentGranted(context: Context): Boolean =
        hasConsentDecision(context) &&
            context.applicationContext.getSharedPreferences(CONSENT_PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_CONSENT_GRANTED, false)

    fun setConsent(context: Context, granted: Boolean) {
        context.applicationContext.getSharedPreferences(CONSENT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CONSENT_DECISION, true)
            .putBoolean(KEY_CONSENT_GRANTED, granted)
            .apply()
        if (granted) ping(context)
    }

    fun recordEvent(context: Context, eventName: String, metadata: JSONObject? = null): Job =
        scope.launch {
            val appContext = context.applicationContext
            if (!isConsentGranted(appContext)) return@launch
            val payload = JSONObject()
                .put("install_id", installId(appContext))
                .put("event_name", eventName.take(64))
                .put("event_time", java.time.Instant.now().toString())
                .apply {
                    if (metadata != null) put("metadata", metadata)
                }
            postSupabase("launcher_events", payload)
        }

    private fun upsertInstallation(context: Context) {
        val payload = JSONObject()
            .put("install_id", installId(context))
            .put("app_version_code", BuildConfig.VERSION_CODE)
            .put("app_version_name", BuildConfig.VERSION_NAME)
            .put("android_sdk", Build.VERSION.SDK_INT)
            .put("device_family", "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(96))
            .put("last_seen_at", java.time.Instant.now().toString())
        postSupabase("launcher_installations?on_conflict=install_id", payload, upsert = true)
    }

    private fun postSupabase(path: String, payload: JSONObject, upsert: Boolean = false) {
        val connection = URL("${BuildConfig.SUPABASE_URL}/rest/v1/$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = NETWORK_TIMEOUT_MS
            connection.readTimeout = NETWORK_TIMEOUT_MS
            connection.useCaches = false
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            connection.setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_PUBLISHABLE_KEY}")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Prefer", if (upsert) "resolution=merge-duplicates,return=minimal" else "return=minimal")
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Supabase telemetry returned HTTP $code")
        } finally {
            connection.disconnect()
        }
    }

    private fun installId(context: Context): String {
        val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        var installId = preferences.getString(KEY_INSTALL_ID, null)
        if (installId.isNullOrBlank()) {
            installId = UUID.randomUUID().toString()
            preferences.edit().putString(KEY_INSTALL_ID, installId).apply()
        }
        return installId
    }
}
