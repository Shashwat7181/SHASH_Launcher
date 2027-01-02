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
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

data class RemoteAdminState(
    val adminNotice: String = "",
    val forceWallpaperUrl: String = "",
    val maintenanceLock: Boolean = false,
    val maintenancePinHash: String = "",
    val minimumVersionCode: Long? = null,
    val stableVersionCode: Long? = null,
    val betaEnabled: Boolean = true,
    val announcement: String = "",
    val emergencyKillSwitch: Boolean = false,
    val rolloutPercentage: Int = 100,
    val targetChannel: String = "stable",
    val minimumAndroidSdk: Int? = null,
    val targetVersionCode: Long? = null,
    val scheduledActivationAt: String = "",
    val configVersion: Long = 1L,
    val maintenancePinOverride: Boolean = false,
    val lastSyncedAt: Long = 0L,
    val forcedWallpaperUri: Uri? = null,
    val isSyncing: Boolean = false,
    val syncError: String? = null,
) {
    val isMaintenanceLocked: Boolean
        get() = maintenanceLock && !maintenancePinOverride
}

class RemoteAdminManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncInProgress = AtomicBoolean(false)
    private val mutableState = MutableStateFlow(readCachedState())

    val state: StateFlow<RemoteAdminState> = mutableState.asStateFlow()

    fun refresh(): Job = scope.launch {
        if (!syncInProgress.compareAndSet(false, true)) return@launch
        mutableState.value = mutableState.value.copy(isSyncing = true, syncError = null)
        try {
            val remoteConfig = fetchConfig()
            val forcedUri = when {
                remoteConfig.forceWallpaperUrl.isBlank() -> {
                    deleteCachedWallpaper()
                    preferences.edit().remove(KEY_CACHED_WALLPAPER_URL).apply()
                    null
                }

                remoteConfig.forceWallpaperUrl == preferences.getString(KEY_CACHED_WALLPAPER_URL, null) &&
                    wallpaperFileFor(remoteConfig.forceWallpaperUrl).isFile ->
                    Uri.fromFile(wallpaperFileFor(remoteConfig.forceWallpaperUrl))

                else -> {
                    val oldWallpaperUrl = preferences.getString(KEY_CACHED_WALLPAPER_URL, null)
                    val wallpaperFile = wallpaperFileFor(remoteConfig.forceWallpaperUrl)
                    downloadWallpaper(remoteConfig.forceWallpaperUrl, wallpaperFile)
                    preferences.edit().putString(KEY_CACHED_WALLPAPER_URL, remoteConfig.forceWallpaperUrl).apply()
                    oldWallpaperUrl?.takeIf { it != remoteConfig.forceWallpaperUrl }?.let {
                        wallpaperFileFor(it).delete()
                    }
                    Uri.fromFile(wallpaperFile)
                }
            }
            val updated = remoteConfig.copy(
                maintenancePinOverride = false,
                lastSyncedAt = System.currentTimeMillis(),
                forcedWallpaperUri = forcedUri,
            )
            preferences.edit()
                .putString(KEY_ADMIN_NOTICE, updated.adminNotice)
                .putString(KEY_FORCE_WALLPAPER_URL, updated.forceWallpaperUrl)
                .putBoolean(KEY_MAINTENANCE_LOCK, updated.maintenanceLock)
                .putString(KEY_MAINTENANCE_PIN_HASH, updated.maintenancePinHash)
                .putLong(KEY_MINIMUM_VERSION_CODE, updated.minimumVersionCode ?: -1L)
                .putLong(KEY_STABLE_VERSION_CODE, updated.stableVersionCode ?: -1L)
                .putBoolean(KEY_BETA_ENABLED, updated.betaEnabled)
                .putString(KEY_ANNOUNCEMENT, updated.announcement)
                .putBoolean(KEY_EMERGENCY_KILL_SWITCH, updated.emergencyKillSwitch)
                .putInt(KEY_ROLLOUT_PERCENTAGE, updated.rolloutPercentage)
                .putString(KEY_TARGET_CHANNEL, updated.targetChannel)
                .putInt(KEY_MINIMUM_ANDROID_SDK, updated.minimumAndroidSdk ?: -1)
                .putLong(KEY_TARGET_VERSION_CODE, updated.targetVersionCode ?: -1L)
                .putString(KEY_SCHEDULED_ACTIVATION_AT, updated.scheduledActivationAt)
                .putLong(KEY_CONFIG_VERSION, updated.configVersion)
                .putBoolean(KEY_MAINTENANCE_PIN_OVERRIDE, false)
                .putLong(KEY_LAST_SYNCED_AT, updated.lastSyncedAt)
                .apply()
            mutableState.value = updated
        } catch (exception: Exception) {
            Log.w(TAG, "Admin configuration sync failed; retaining cached settings", exception)
            mutableState.value = mutableState.value.copy(
                isSyncing = false,
                syncError = exception.message ?: "Sync failed",
            )
        } finally {
            syncInProgress.set(false)
            mutableState.value = mutableState.value.copy(isSyncing = false)
        }
    }

    fun unlockWithAdminPin(pin: String): Boolean {
        val expectedHash = mutableState.value.maintenancePinHash
        if (expectedHash.isBlank()) return false
        val suppliedHash = MessageDigest.getInstance("SHA-256")
            .digest(pin.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (!MessageDigest.isEqual(
                expectedHash.lowercase().toByteArray(Charsets.UTF_8),
                suppliedHash.toByteArray(Charsets.UTF_8),
            )
        ) return false
        preferences.edit().putBoolean(KEY_MAINTENANCE_PIN_OVERRIDE, true).apply()
        mutableState.value = mutableState.value.copy(maintenancePinOverride = true)
        return true
    }

    private fun readCachedState(): RemoteAdminState {
        val forceWallpaperUrl = preferences.getString(KEY_FORCE_WALLPAPER_URL, "").orEmpty()
        val cachedWallpaperUrl = preferences.getString(KEY_CACHED_WALLPAPER_URL, null)
        val wallpaperFile = cachedWallpaperUrl?.let(::wallpaperFileFor)
        val forcedWallpaperUri = wallpaperFile
            ?.takeIf {
                forceWallpaperUrl.isNotBlank() &&
                    forceWallpaperUrl == cachedWallpaperUrl &&
                    it.isFile
            }
            ?.let { Uri.fromFile(it) }
        return RemoteAdminState(
            adminNotice = preferences.getString(KEY_ADMIN_NOTICE, "").orEmpty(),
            forceWallpaperUrl = forceWallpaperUrl,
            maintenanceLock = preferences.getBoolean(KEY_MAINTENANCE_LOCK, false),
            maintenancePinHash = preferences.getString(KEY_MAINTENANCE_PIN_HASH, "").orEmpty(),
            minimumVersionCode = preferences.getLong(KEY_MINIMUM_VERSION_CODE, -1L)
                .takeIf { it >= 0L },
            stableVersionCode = preferences.getLong(KEY_STABLE_VERSION_CODE, -1L)
                .takeIf { it >= 0L },
            betaEnabled = preferences.getBoolean(KEY_BETA_ENABLED, true),
            announcement = preferences.getString(KEY_ANNOUNCEMENT, "").orEmpty(),
            emergencyKillSwitch = preferences.getBoolean(KEY_EMERGENCY_KILL_SWITCH, false),
            rolloutPercentage = preferences.getInt(KEY_ROLLOUT_PERCENTAGE, 100),
            targetChannel = preferences.getString(KEY_TARGET_CHANNEL, "stable").orEmpty(),
            minimumAndroidSdk = preferences.getInt(KEY_MINIMUM_ANDROID_SDK, -1)
                .takeIf { it >= 0 },
            targetVersionCode = preferences.getLong(KEY_TARGET_VERSION_CODE, -1L)
                .takeIf { it >= 0L },
            scheduledActivationAt = preferences.getString(KEY_SCHEDULED_ACTIVATION_AT, "").orEmpty(),
            configVersion = preferences.getLong(KEY_CONFIG_VERSION, 1L),
            maintenancePinOverride = preferences.getBoolean(KEY_MAINTENANCE_PIN_OVERRIDE, false),
            lastSyncedAt = preferences.getLong(KEY_LAST_SYNCED_AT, 0L),
            forcedWallpaperUri = forcedWallpaperUri,
        )
    }

    private fun fetchConfig(): RemoteAdminState {
        return try {
            fetchSupabaseConfig()
        } catch (primaryException: Exception) {
            Log.w(TAG, "Supabase admin config unavailable; using backend fallback", primaryException)
            try {
                fetchConfigFrom(BACKEND_CONFIG_URL)
            } catch (fallbackException: Exception) {
                Log.w(TAG, "Launcher backend admin config unavailable; using GitHub fallback", fallbackException)
                try {
                    fetchConfigFrom(GITHUB_CONFIG_URL)
                } catch (githubException: Exception) {
                    githubException.addSuppressed(primaryException)
                    githubException.addSuppressed(fallbackException)
                    throw githubException
                }
            }
        }
    }

    private fun fetchSupabaseConfig(): RemoteAdminState {
        val url = "${com.android.launcher3.BuildConfig.SUPABASE_URL}/rest/v1/launcher_config" +
        "?select=admin_notice,force_wallpaper_url,maintenance_lock,maintenance_pin_hash,minimum_version_code," +
            "stable_version_code,beta_enabled,announcement,emergency_kill_switch,rollout_percentage," +
            "target_channel,minimum_android_sdk,target_version_code,scheduled_activation_at,config_version" +
            "&id=eq.launcher&limit=1"
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = NETWORK_TIMEOUT_MS
            connection.readTimeout = NETWORK_TIMEOUT_MS
            connection.useCaches = false
            connection.requestMethod = "GET"
            connection.setRequestProperty("apikey", com.android.launcher3.BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            connection.setRequestProperty(
                "Authorization",
                "Bearer ${com.android.launcher3.BuildConfig.SUPABASE_PUBLISHABLE_KEY}",
            )
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Supabase admin config returned HTTP ${connection.responseCode}")
            }
            val array = org.json.JSONArray(connection.inputStream.use { readLimited(it, MAX_CONFIG_BYTES) })
            if (array.length() == 0) throw IOException("Supabase admin config is missing")
            val json = array.getJSONObject(0)
            return RemoteAdminState(
                adminNotice = json.optString("admin_notice").trim().take(MAX_NOTICE_LENGTH),
                forceWallpaperUrl = json.optString("force_wallpaper_url").trim(),
                maintenanceLock = json.optBoolean("maintenance_lock", false),
                maintenancePinHash = json.optString("maintenance_pin_hash").trim(),
                minimumVersionCode = json.opt("minimum_version_code")
                    ?.takeIf { it != JSONObject.NULL }
                    ?.toString()?.toLongOrNull(),
                stableVersionCode = json.opt("stable_version_code")
                    ?.takeIf { it != JSONObject.NULL }
                    ?.toString()?.toLongOrNull(),
                betaEnabled = json.optBoolean("beta_enabled", true),
                announcement = json.optString("announcement").trim().take(MAX_NOTICE_LENGTH),
                emergencyKillSwitch = json.optBoolean("emergency_kill_switch", false),
                rolloutPercentage = json.optInt("rollout_percentage", 100).coerceIn(0, 100),
                targetChannel = json.optString("target_channel", "stable"),
                minimumAndroidSdk = json.opt("minimum_android_sdk")
                    ?.takeIf { it != JSONObject.NULL }?.toString()?.toIntOrNull(),
                targetVersionCode = json.opt("target_version_code")
                    ?.takeIf { it != JSONObject.NULL }?.toString()?.toLongOrNull(),
                scheduledActivationAt = json.optString("scheduled_activation_at").trim(),
                configVersion = json.optLong("config_version", 1L),
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchConfigFrom(baseUrl: String): RemoteAdminState {
        val connection = URL("$baseUrl?t=${System.currentTimeMillis()}")
            .openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = NETWORK_TIMEOUT_MS
            connection.readTimeout = NETWORK_TIMEOUT_MS
            connection.useCaches = false
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-cache, no-store")
            connection.setRequestProperty("Pragma", "no-cache")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Admin config request returned HTTP ${connection.responseCode}")
            }
            val json = JSONObject(connection.inputStream.use { readLimited(it, MAX_CONFIG_BYTES) })
            return RemoteAdminState(
                adminNotice = json.optString("adminNotice", json.optString("admin_notice"))
                    .trim()
                    .take(MAX_NOTICE_LENGTH),
                forceWallpaperUrl = json.optString("forceWallpaperUrl", json.optString("force_wallpaper_url"))
                    .trim(),
                maintenanceLock = json.optBoolean(
                    "maintenanceLock",
                    json.optBoolean("maintenance_lock", false),
                ),
                maintenancePinHash = json.optString(
                    "maintenancePinHash",
                    json.optString("maintenance_pin_hash"),
                ).trim(),
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadWallpaper(imageUrl: String, wallpaperFile: File) {
        val temporaryFile = File(wallpaperFile.parentFile, "$WALLPAPER_FILE_NAME.tmp")
        try {
            var url = URL(imageUrl)
            repeat(MAX_REDIRECTS + 1) { redirect ->
                if (url.protocol != "https") throw IOException("Forced wallpaper URL must use HTTPS")
                val connection = url.openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = NETWORK_TIMEOUT_MS
                    connection.readTimeout = NETWORK_TIMEOUT_MS
                    connection.instanceFollowRedirects = false
                    connection.requestMethod = "GET"
                    when (val responseCode = connection.responseCode) {
                        in 300..399 -> {
                            if (redirect == MAX_REDIRECTS) throw IOException("Too many wallpaper redirects")
                            val location = connection.getHeaderField("Location")
                                ?: throw IOException("Wallpaper redirect did not include a destination")
                            url = URL(url, location)
                            if (url.protocol != "https") {
                                throw IOException("Forced wallpaper redirect must use HTTPS")
                            }
                            return@repeat
                        }

                        HttpURLConnection.HTTP_OK -> {
                            val contentType = connection.contentType.orEmpty().substringBefore(';').trim()
                            if (!contentType.startsWith("image/")) {
                                throw IOException("Forced wallpaper response is not an image")
                            }
                            if (connection.contentLengthLong > MAX_WALLPAPER_BYTES) {
                                throw IOException("Forced wallpaper exceeds the 20 MB limit")
                            }
                            connection.inputStream.use { input ->
                                FileOutputStream(temporaryFile).use { output ->
                                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                    var total = 0L
                                    while (true) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        total += count
                                        if (total > MAX_WALLPAPER_BYTES) {
                                            throw IOException("Forced wallpaper exceeds the 20 MB limit")
                                        }
                                        output.write(buffer, 0, count)
                                    }
                                }
                            }
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(temporaryFile.absolutePath, bounds)
                            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 ||
                                bounds.outWidth.toLong() * bounds.outHeight.toLong() > MAX_IMAGE_PIXELS
                            ) {
                                throw IOException("Forced wallpaper image dimensions are invalid or too large")
                            }
                            Files.move(
                                temporaryFile.toPath(),
                                wallpaperFile.toPath(),
                                StandardCopyOption.REPLACE_EXISTING,
                            )
                            return
                        }

                        else -> throw IOException("Wallpaper request returned HTTP $responseCode")
                    }
                } finally {
                    connection.disconnect()
                }
            }
            throw IOException("Wallpaper response did not contain an image")
        } finally {
            temporaryFile.delete()
        }
    }

    private fun deleteCachedWallpaper() {
        preferences.getString(KEY_CACHED_WALLPAPER_URL, null)
            ?.let(::wallpaperFileFor)
            ?.delete()
    }

    private fun wallpaperFileFor(imageUrl: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(imageUrl.toByteArray(Charsets.UTF_8))
            .joinToString(separator = "") { "%02x".format(it.toInt() and 0xff) }
        return File(appContext.filesDir, "$WALLPAPER_FILE_NAME-$hash")
    }

    private fun readLimited(input: java.io.InputStream, maxBytes: Int): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > maxBytes) throw IOException("Admin config exceeds the size limit")
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val TAG = "RemoteAdminManager"
        private const val BACKEND_CONFIG_URL =
            "https://django-backened-portfolio.onrender.com/api/launcher/config/"
        private const val GITHUB_CONFIG_URL =
            "https://raw.githubusercontent.com/Shashwat7181/SHASH_Launcher/main/admin/admin_config.json"
        private const val PREFERENCES_NAME = "remote_admin_config"
        private const val WALLPAPER_FILE_NAME = "admin-home-wallpaper"
        private const val KEY_ADMIN_NOTICE = "admin_notice"
        private const val KEY_FORCE_WALLPAPER_URL = "force_wallpaper_url"
        private const val KEY_CACHED_WALLPAPER_URL = "cached_wallpaper_url"
        private const val KEY_MAINTENANCE_LOCK = "maintenance_lock"
        private const val KEY_MAINTENANCE_PIN_OVERRIDE = "maintenance_pin_override"
        private const val KEY_MAINTENANCE_PIN_HASH = "maintenance_pin_hash"
        private const val KEY_MINIMUM_VERSION_CODE = "minimum_version_code"
        private const val KEY_STABLE_VERSION_CODE = "stable_version_code"
        private const val KEY_BETA_ENABLED = "beta_enabled"
        private const val KEY_ANNOUNCEMENT = "announcement"
        private const val KEY_EMERGENCY_KILL_SWITCH = "emergency_kill_switch"
        private const val KEY_ROLLOUT_PERCENTAGE = "rollout_percentage"
        private const val KEY_TARGET_CHANNEL = "target_channel"
        private const val KEY_MINIMUM_ANDROID_SDK = "minimum_android_sdk"
        private const val KEY_TARGET_VERSION_CODE = "target_version_code"
        private const val KEY_SCHEDULED_ACTIVATION_AT = "scheduled_activation_at"
        private const val KEY_CONFIG_VERSION = "config_version"
        private const val KEY_LAST_SYNCED_AT = "last_synced_at"
        private const val NETWORK_TIMEOUT_MS = 5_000
        private const val MAX_CONFIG_BYTES = 64 * 1024
        private const val MAX_NOTICE_LENGTH = 500
        private const val MAX_WALLPAPER_BYTES = 20L * 1024L * 1024L
        private const val MAX_IMAGE_PIXELS = 100_000_000L
        private const val MAX_REDIRECTS = 5

        @Volatile
        private var instance: RemoteAdminManager? = null

        fun getInstance(context: Context): RemoteAdminManager = instance ?: synchronized(this) {
            instance ?: RemoteAdminManager(context).also { instance = it }
        }
    }
}
