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
import android.provider.Settings
import android.util.Log
import com.android.launcher3.BuildConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

object LauncherTelemetry {
    private const val TAG = "LauncherTelemetry"
    private const val PING_URL = "https://django-backened-portfolio.onrender.com/api/launcher/ping/"
    private const val NETWORK_TIMEOUT_MS = 5_000
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ping(context: Context): Job = scope.launch {
        val appContext = context.applicationContext
        val payload = JSONObject()
            .put(
                "deviceId",
                Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID).orEmpty(),
            )
            .put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            .put("appVersion", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")

        try {
            val connection = URL(PING_URL).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = NETWORK_TIMEOUT_MS
                connection.readTimeout = NETWORK_TIMEOUT_MS
                connection.useCaches = false
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("Cache-Control", "no-cache, no-store")
                connection.outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                }
                val responseCode = connection.responseCode
                if (responseCode !in 200..299) {
                    throw IOException("Launcher telemetry ping returned HTTP $responseCode")
                }
            } finally {
                connection.disconnect()
            }
        } catch (exception: Exception) {
            Log.w(TAG, "Could not send launcher telemetry ping", exception)
        }
    }
}
