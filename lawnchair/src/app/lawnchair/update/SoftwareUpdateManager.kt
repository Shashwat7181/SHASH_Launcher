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

package app.lawnchair.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.getSystemService
import com.android.launcher3.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

data class LauncherUpdate(
    val versionCode: Long,
    val versionName: String,
    val changelog: String,
    val apkUrl: String,
)

data class SoftwareUpdateState(
    val currentVersionCode: Long = 0L,
    val update: LauncherUpdate? = null,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Int? = null,
    val downloadComplete: Boolean = false,
    val message: String? = null,
)

class SoftwareUpdateManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadManager = appContext.getSystemService<DownloadManager>()
        ?: error("DownloadManager is unavailable")
    private val apkFile = File(
        appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir,
        APK_FILE_NAME,
    )
    private val mutableState = MutableStateFlow(
        SoftwareUpdateState(currentVersionCode = installedVersionCode()),
    )

    val state: StateFlow<SoftwareUpdateState> = mutableState.asStateFlow()

    init {
        scope.launch {
            cleanupInstalledUpdate()
            val savedId = preferences.getLong(KEY_DOWNLOAD_ID, INVALID_DOWNLOAD_ID)
            if (savedId != INVALID_DOWNLOAD_ID) {
                monitorDownload(savedId)
            } else if (apkFile.isFile &&
                preferences.getLong(KEY_DOWNLOAD_VERSION_CODE, INVALID_VERSION_CODE) > installedVersionCode()
            ) {
                mutableState.value = mutableState.value.copy(
                    downloadProgress = 100,
                    downloadComplete = true,
                )
            }
        }
    }

    fun checkForUpdates(): Job = scope.launch {
        mutableState.value = mutableState.value.copy(isChecking = true, message = null)
        try {
            val update = fetchUpdate()
            if (update.versionCode <= installedVersionCode()) {
                deleteCachedUpdate()
            }
            mutableState.value = mutableState.value.copy(
                currentVersionCode = installedVersionCode(),
                update = update,
                isChecking = false,
                message = if (update.versionCode > installedVersionCode()) {
                    null
                } else {
                    appContext.getString(com.android.launcher3.R.string.software_update_no_update)
                },
            )
        } catch (exception: Exception) {
            mutableState.value = mutableState.value.copy(
                isChecking = false,
                message = exception.message ?: appContext.getString(com.android.launcher3.R.string.software_update_check_failed),
            )
        }
    }

    fun downloadUpdate(): Job = scope.launch {
        val update = mutableState.value.update
        if (update == null) {
            mutableState.value = mutableState.value.copy(
                message = appContext.getString(com.android.launcher3.R.string.software_update_no_update),
            )
            return@launch
        }
        if (update.versionCode <= installedVersionCode()) {
            deleteCachedUpdate()
            mutableState.value = mutableState.value.copy(
                message = appContext.getString(com.android.launcher3.R.string.software_update_no_update),
            )
            return@launch
        }
        if (!isAllowedDownloadUrl(update.apkUrl)) {
            mutableState.value = mutableState.value.copy(
                message = appContext.getString(com.android.launcher3.R.string.software_update_invalid_download),
            )
            return@launch
        }
        try {
            if (apkFile.exists() && !apkFile.delete()) {
                throw IOException("Could not remove the previous update APK")
            }
            preferences.edit().remove(KEY_DOWNLOAD_VERSION_CODE).apply()
            val request = DownloadManager.Request(Uri.parse(update.apkUrl))
                .setTitle(appContext.getString(com.android.launcher3.R.string.software_update_download_title))
                .setDescription(update.versionName)
                .setMimeType(APK_MIME_TYPE)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(appContext, Environment.DIRECTORY_DOWNLOADS, APK_FILE_NAME)
            val downloadId = downloadManager.enqueue(request)
            preferences.edit()
                .putLong(KEY_DOWNLOAD_ID, downloadId)
                .putLong(KEY_DOWNLOAD_VERSION_CODE, update.versionCode)
                .apply()
            mutableState.value = mutableState.value.copy(
                isDownloading = true,
                downloadProgress = 0,
                downloadComplete = false,
                message = null,
            )
            monitorDownload(downloadId)
        } catch (exception: Exception) {
            deleteCachedUpdate()
            mutableState.value = mutableState.value.copy(
                isDownloading = false,
                message = exception.message ?: appContext.getString(com.android.launcher3.R.string.software_update_download_failed),
            )
        }
    }

    fun installDownloadedUpdate(): Intent {
        if (!apkFile.isFile) throw IOException("The update APK has not finished downloading")
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME_TYPE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun unknownSourcesSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appContext.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private suspend fun monitorDownload(downloadId: Long) {
        while (true) {
            val query = DownloadManager.Query().setFilterById(downloadId)
            val status = downloadManager.query(query).use { cursor ->
                if (!cursor.moveToFirst()) {
                    deleteCachedUpdate()
                    mutableState.value = mutableState.value.copy(
                        isDownloading = false,
                        message = appContext.getString(com.android.launcher3.R.string.software_update_download_failed),
                    )
                    return
                }
                val downloadStatus = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                if (total > 0) {
                    mutableState.value = mutableState.value.copy(downloadProgress = ((downloaded * 100) / total).toInt())
                }
                downloadStatus
            }
            when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    preferences.edit().remove(KEY_DOWNLOAD_ID).apply()
                    if (!apkFile.isFile) {
                        preferences.edit().remove(KEY_DOWNLOAD_VERSION_CODE).apply()
                    }
                    mutableState.value = mutableState.value.copy(
                        isDownloading = false,
                        downloadProgress = 100,
                        downloadComplete = apkFile.isFile,
                        message = if (apkFile.isFile) null else appContext.getString(com.android.launcher3.R.string.software_update_download_failed),
                    )
                    return
                }

                DownloadManager.STATUS_FAILED -> {
                    deleteCachedUpdate()
                    mutableState.value = mutableState.value.copy(
                        isDownloading = false,
                        message = appContext.getString(com.android.launcher3.R.string.software_update_download_failed),
                    )
                    return
                }
            }
            delay(DOWNLOAD_POLL_INTERVAL_MS)
        }
    }

    private fun fetchUpdate(): LauncherUpdate {
        return try {
            fetchUpdateFrom(BACKEND_UPDATE_URL)
        } catch (primaryException: Exception) {
            Log.w(TAG, "Launcher backend update feed unavailable; using GitHub fallback", primaryException)
            try {
                fetchUpdateFrom(GITHUB_VERSION_URL)
            } catch (fallbackException: Exception) {
                fallbackException.addSuppressed(primaryException)
                throw fallbackException
            }
        }
    }

    private fun fetchUpdateFrom(baseUrl: String): LauncherUpdate {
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
                throw IOException("Update check returned HTTP ${connection.responseCode}")
            }
            val json = JSONObject(connection.inputStream.use { readLimited(it, MAX_VERSION_JSON_BYTES) })
            val versionCode = json.optLong("versionCode", json.optLong("version_code", -1L))
            if (versionCode < 1L) throw IOException("Update feed has an invalid versionCode")
            return LauncherUpdate(
                versionCode = versionCode,
                versionName = json.optString("versionName", json.optString("version_name", versionCode.toString()))
                    .take(MAX_VERSION_NAME_LENGTH),
                changelog = json.optString("changelog").take(MAX_CHANGELOG_LENGTH),
                apkUrl = json.optString("apkUrl", json.optString("apk_url")).trim(),
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun installedVersionCode(): Long = BuildConfig.VERSION_CODE.toLong()

    private fun cleanupInstalledUpdate() {
        val downloadedVersionCode = preferences.getLong(KEY_DOWNLOAD_VERSION_CODE, INVALID_VERSION_CODE)
        if (downloadedVersionCode <= installedVersionCode()) {
            deleteCachedUpdate()
        }
    }

    private fun deleteCachedUpdate() {
        val downloadId = preferences.getLong(KEY_DOWNLOAD_ID, INVALID_DOWNLOAD_ID)
        if (downloadId != INVALID_DOWNLOAD_ID) downloadManager.remove(downloadId)
        if (apkFile.exists() && !apkFile.delete()) {
            Log.w(TAG, "Could not delete cached launcher update APK: ${apkFile.absolutePath}")
            return
        }
        preferences.edit()
            .remove(KEY_DOWNLOAD_ID)
            .remove(KEY_DOWNLOAD_VERSION_CODE)
            .apply()
        mutableState.value = mutableState.value.copy(
            isDownloading = false,
            downloadProgress = null,
            downloadComplete = false,
        )
    }

    private fun isAllowedDownloadUrl(value: String): Boolean = runCatching {
        val url = URL(value)
        url.protocol == "https" && url.host.lowercase() in ALLOWED_DOWNLOAD_HOSTS
    }.getOrDefault(false)

    private fun readLimited(input: java.io.InputStream, maxBytes: Int): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > maxBytes) throw IOException("Update feed exceeds the size limit")
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val TAG = "SoftwareUpdateManager"
        private const val BACKEND_UPDATE_URL =
            "https://django-backened-portfolio.onrender.com/api/launcher/update/"
        private const val GITHUB_VERSION_URL =
            "https://raw.githubusercontent.com/Shashwat7181/SHASH_Launcher/main/update/version.json"
        private const val PREFERENCES_NAME = "software_update"
        private const val KEY_DOWNLOAD_ID = "download_id"
        private const val KEY_DOWNLOAD_VERSION_CODE = "download_version_code"
        private const val APK_FILE_NAME = "shashwat-launcher-update.apk"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val INVALID_DOWNLOAD_ID = -1L
        private const val INVALID_VERSION_CODE = -1L
        private const val NETWORK_TIMEOUT_MS = 5_000
        private const val MAX_VERSION_JSON_BYTES = 128 * 1024
        private const val MAX_VERSION_NAME_LENGTH = 100
        private const val MAX_CHANGELOG_LENGTH = 8_000
        private const val DOWNLOAD_POLL_INTERVAL_MS = 500L
        private val ALLOWED_DOWNLOAD_HOSTS = setOf(
            "django-backened-portfolio.onrender.com",
            "github.com",
            "raw.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "objects.githubusercontent.com",
            "githubusercontent.com",
        )

        @Volatile
        private var instance: SoftwareUpdateManager? = null

        fun getInstance(context: Context): SoftwareUpdateManager = instance ?: synchronized(this) {
            instance ?: SoftwareUpdateManager(context).also { instance = it }
        }
    }
}
