package app.lawnchair.admin

import android.content.Context
import android.os.Build
import com.android.launcher3.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

object LauncherConnection {
    private const val PREFERENCES_NAME = "launcher_connection"
    private const val KEY_INSTALL_ID = "install_id"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun reportConnection(context: Context): Job = scope.launch {
        val appContext = context.applicationContext
        val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        var installId = preferences.getString(KEY_INSTALL_ID, null)
        if (installId.isNullOrBlank()) {
            installId = UUID.randomUUID().toString()
            preferences.edit().putString(KEY_INSTALL_ID, installId).apply()
        }

        val payload = JSONObject()
            .put("install_id", installId)
            .put("app_version_code", BuildConfig.VERSION_CODE)
            .put("app_version_name", BuildConfig.VERSION_NAME)
            .put("android_sdk", Build.VERSION.SDK_INT)
            .put("device_family", "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(96))
            .put("last_seen_at", java.time.Instant.now().toString())

        val connection = URL(
            "${BuildConfig.SUPABASE_URL}/rest/v1/launcher_installations" +
                "?on_conflict=install_id",
        ).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.useCaches = false
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            connection.setRequestProperty(
                "Authorization",
                "Bearer ${BuildConfig.SUPABASE_PUBLISHABLE_KEY}",
            )
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal")
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use {
                it.write(payload.toString())
            }
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
