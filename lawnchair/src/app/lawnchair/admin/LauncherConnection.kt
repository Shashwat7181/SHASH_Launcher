package app.lawnchair.admin

import android.content.Context
import android.os.Build
import android.util.Log
import com.android.launcher3.BuildConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.MalformedURLException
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
    private const val TAG = "LauncherConnection"
    private const val PREFERENCES_NAME = "launcher_connection"
    private const val KEY_INSTALL_ID = "install_id"
    private const val KEY_TELEMETRY_CONSENT = "telemetry_consent"
    private const val KEY_CONSENTED_POLICY_URL = "consented_policy_url"
    private const val KEY_CONSENTED_POLICY_VERSION = "consented_policy_version"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun installIdHash(context: Context): String =
        MessageDigest.getInstance("SHA-256")
            .digest(installId(context).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun hasTelemetryConsent(context: Context, policyUrl: String, policyVersion: String): Boolean {
        if (!isPrivacyPolicyAvailable(policyUrl, policyVersion)) return false
        val preferences = context.applicationContext
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        return preferences.getBoolean(KEY_TELEMETRY_CONSENT, false) &&
            preferences.getString(KEY_CONSENTED_POLICY_URL, null) == policyUrl &&
            preferences.getString(KEY_CONSENTED_POLICY_VERSION, null) == policyVersion
    }

    fun grantTelemetryConsent(context: Context, policyUrl: String, policyVersion: String) {
        require(isPrivacyPolicyAvailable(policyUrl, policyVersion)) {
            "A valid HTTPS privacy policy and revision are required"
        }
        context.applicationContext
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_TELEMETRY_CONSENT, true)
            .putString(KEY_CONSENTED_POLICY_URL, policyUrl)
            .putString(KEY_CONSENTED_POLICY_VERSION, policyVersion)
            .apply()
    }

    fun isPrivacyPolicyAvailable(policyUrl: String, policyVersion: String): Boolean {
        if (policyVersion.isBlank()) return false
        return try {
            val url = URL(policyUrl)
            url.protocol.equals("https", true) && url.host.isNotBlank()
        } catch (_: MalformedURLException) {
            false
        }
    }

    fun revokeTelemetryConsent(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_TELEMETRY_CONSENT, false)
            .remove(KEY_CONSENTED_POLICY_URL)
            .remove(KEY_CONSENTED_POLICY_VERSION)
            .apply()
    }

    fun reportConnection(context: Context): Job = scope.launch {
        val appContext = context.applicationContext
        val adminState = RemoteAdminManager.getInstance(appContext).state.value
        if (!hasTelemetryConsent(
                appContext,
                adminState.privacyPolicyUrl,
                adminState.privacyPolicyVersion,
            )
        ) return@launch

        val installId = installId(appContext)

        val payload = JSONObject()
            .put("install_id", installId)
            .put("app_version_code", BuildConfig.VERSION_CODE)
            .put("app_version_name", BuildConfig.VERSION_NAME)
            .put("android_sdk", Build.VERSION.SDK_INT)
            .put("device_family", JSONObject.NULL)
            .put("privacy_consent", true)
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
            if (connection.responseCode !in 200..299) {
                throw IOException("Installation report returned HTTP ${connection.responseCode}")
            }
        } catch (exception: IOException) {
            Log.w(TAG, "Consented installation report failed", exception)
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
