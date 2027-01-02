package app.lawnchair.admin

import android.content.Context
import android.os.Build
import com.android.launcher3.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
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

    fun installIdHash(context: Context): String =
        MessageDigest.getInstance("SHA-256")
            .digest(installId(context).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun reportConnection(context: Context): Job = scope.launch {
        val appContext = context.applicationContext
        val installId = installId(appContext)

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

    @Synchronized
    private fun installId(context: Context): String {
        val preferences = context.applicationContext
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        return preferences.getString(KEY_INSTALL_ID, null)
            ?.takeIf(String::isNotBlank)
            ?: UUID.randomUUID().toString().also {
                preferences.edit().putString(KEY_INSTALL_ID, it).apply()
            }
    }
}
