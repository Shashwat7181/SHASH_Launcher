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

import android.app.AlarmManager
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Environment
import android.os.Build
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.getSystemService
import app.lawnchair.admin.LauncherConnection
import app.lawnchair.admin.RemoteAdminManager
import com.android.launcher3.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import rikka.shizuku.Shizuku

data class LauncherUpdate(
    val versionCode: Long,
    val versionName: String,
    val changelog: String,
    val apkUrl: String,
    val channel: String = "stable",
    val isLatest: Boolean = false,
    val deltaUrl: String = "",
)

data class SoftwareUpdateState(
    val currentVersionCode: Long = 0L,
    val update: LauncherUpdate? = null,
    val releases: List<LauncherUpdate> = emptyList(),
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Int? = null,
    val downloadComplete: Boolean = false,
    val downloadedVersionCode: Long? = null,
    val isInstalling: Boolean = false,
    val installComplete: Boolean = false,
    val updateChannel: String = "stable",
    val wifiOnly: Boolean = false,
    val chargingOnly: Boolean = false,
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
    private val patchFile = File(apkFile.parentFile, PATCH_FILE_NAME)
    private val mutableState = MutableStateFlow(
        SoftwareUpdateState(
            currentVersionCode = installedVersionCode(),
            updateChannel = preferences.getString(KEY_UPDATE_CHANNEL, "stable") ?: "stable",
            wifiOnly = preferences.getBoolean(KEY_WIFI_ONLY, false),
            chargingOnly = preferences.getBoolean(KEY_CHARGING_ONLY, false),
        ),
    )
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val updateCheckInProgress = AtomicBoolean(false)

    val state: StateFlow<SoftwareUpdateState> = mutableState.asStateFlow()

    init {
        Shizuku.addRequestPermissionResultListener { requestCode, granted ->
            if (requestCode == SHIZUKU_INSTALL_PERMISSION_REQUEST &&
                granted == PackageManager.PERMISSION_GRANTED
            ) {
                installDownloadedUpdate()
            }
        }
        scope.launch {
            val savedId = preferences.getLong(KEY_DOWNLOAD_ID, INVALID_DOWNLOAD_ID)
            if (savedId != INVALID_DOWNLOAD_ID) {
                monitorDownload(savedId)
            } else if (apkFile.isFile) {
                mutableState.value = mutableState.value.copy(
                    downloadProgress = 100,
                    downloadComplete = true,
                    downloadedVersionCode = preferences.getLong(KEY_DOWNLOAD_VERSION_CODE, INVALID_VERSION_CODE),
                )
            }
            startAutomaticUpdateChecks()
            registerNetworkCallback()
        }
    }

    fun checkForUpdates(): Job = scope.launch {
        if (!hasInternetConnection()) {
            mutableState.value = mutableState.value.copy(
                isChecking = false,
                message = appContext.getString(com.android.launcher3.R.string.software_update_check_failed),
            )
            return@launch
        }
        if (!updateCheckInProgress.compareAndSet(false, true)) return@launch
        mutableState.value = mutableState.value.copy(isChecking = true, message = null)
        try {
            val remoteAdmin = RemoteAdminManager.getInstance(appContext)
            remoteAdmin.refresh().join()
            val adminState = remoteAdmin.state.value
            if (adminState.emergencyKillSwitch) {
                mutableState.value = mutableState.value.copy(
                    isChecking = false,
                    message = "Updates are temporarily disabled by the administrator.",
                )
                return@launch
            }
            if (adminState.targetInstallHashes.isNotEmpty() &&
                LauncherConnection.installIdHash(appContext) !in adminState.targetInstallHashes
            ) {
                mutableState.value = mutableState.value.copy(
                    isChecking = false,
                    update = null,
                    releases = emptyList(),
                    message = "This installation is not in the administrator's update audience.",
                )
                return@launch
            }
            val releases = fetchReleases(adminState)
            val update = releases.firstOrNull()
                ?: throw IOException("No published launcher releases were found")
            preferences.edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()
            scheduleNextCheck()
            mutableState.value = mutableState.value.copy(
                currentVersionCode = installedVersionCode(),
                update = update,
                releases = releases,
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
        } finally {
            updateCheckInProgress.set(false)
        }
    }

    fun checkForUpdatesIfDue(): Job = scope.launch {
        val lastCheck = preferences.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        val elapsed = System.currentTimeMillis() - lastCheck
        if (lastCheck == 0L || elapsed >= AUTOMATIC_CHECK_INTERVAL_MS) {
            checkForUpdates().join()
        }
    }

    private fun startAutomaticUpdateChecks() {
        val lastCheck = preferences.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        val elapsed = if (lastCheck == 0L) {
            AUTOMATIC_CHECK_INTERVAL_MS
        } else {
            (System.currentTimeMillis() - lastCheck)
                .coerceIn(0L, AUTOMATIC_CHECK_INTERVAL_MS)
        }
        if (elapsed >= AUTOMATIC_CHECK_INTERVAL_MS) {
            checkForUpdatesIfDue()
        }
        scheduleNextCheck()
    }

    fun runScheduledCheck(): Job = scope.launch {
        if (hasInternetConnection()) {
            checkForUpdatesIfDue().join()
        }
        scheduleNextCheck()
    }

    fun scheduleNextCheck() {
        val lastCheck = preferences.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        val remaining = if (lastCheck == 0L) {
            AUTOMATIC_RETRY_INTERVAL_MS
        } else {
            (AUTOMATIC_CHECK_INTERVAL_MS - (System.currentTimeMillis() - lastCheck))
                .coerceIn(AUTOMATIC_RETRY_INTERVAL_MS, AUTOMATIC_CHECK_INTERVAL_MS)
        }
        val intent = PendingIntent.getBroadcast(
            appContext,
            UPDATE_CHECK_REQUEST_CODE,
            Intent(appContext, UpdateCheckReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val trigger = SystemClock.elapsedRealtime() + remaining
        alarmManager.setWindow(
            AlarmManager.ELAPSED_REALTIME,
            trigger,
            AUTOMATIC_CHECK_WINDOW_MS,
            intent,
        )
    }

    fun downloadUpdate(update: LauncherUpdate? = mutableState.value.update): Job = scope.launch {
        val selectedUpdate = update
        if (selectedUpdate == null) {
            mutableState.value = mutableState.value.copy(
                message = appContext.getString(com.android.launcher3.R.string.software_update_no_update),
            )
            return@launch
        }
        if (!isAllowedDownloadUrl(selectedUpdate.apkUrl)) {
            mutableState.value = mutableState.value.copy(
                message = appContext.getString(com.android.launcher3.R.string.software_update_invalid_download),
            )
            return@launch
        }
        if (mutableState.value.wifiOnly && !isOnUnmeteredNetwork()) {
            mutableState.value = mutableState.value.copy(
                isDownloading = false,
                message = appContext.getString(com.android.launcher3.R.string.software_update_waiting_for_wifi),
            )
            return@launch
        }
        if (mutableState.value.chargingOnly && !isCharging()) {
            mutableState.value = mutableState.value.copy(
                isDownloading = false,
                message = appContext.getString(com.android.launcher3.R.string.software_update_waiting_for_charging),
            )
            return@launch
        }
        try {
            if (apkFile.exists() && !apkFile.delete()) {
                throw IOException("Could not remove the previous update APK")
            }
            if (patchFile.exists() && !patchFile.delete()) {
                throw IOException("Could not remove the previous update patch")
            }
            preferences.edit().remove(KEY_DOWNLOAD_VERSION_CODE).apply()
            val useDelta = selectedUpdate.deltaUrl.isNotBlank()
            val downloadUrl = if (useDelta) selectedUpdate.deltaUrl else selectedUpdate.apkUrl
            val destinationFile = if (useDelta) patchFile else apkFile
            val destinationName = if (useDelta) PATCH_FILE_NAME else APK_FILE_NAME
            val request = DownloadManager.Request(Uri.parse(downloadUrl))
                .setTitle(appContext.getString(com.android.launcher3.R.string.software_update_download_title))
                .setDescription(selectedUpdate.versionName)
                .setMimeType(APK_MIME_TYPE)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(!mutableState.value.wifiOnly)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(appContext, Environment.DIRECTORY_DOWNLOADS, destinationName)
            val downloadId = downloadManager.enqueue(request)
            preferences.edit()
                .putLong(KEY_DOWNLOAD_ID, downloadId)
                .putLong(KEY_DOWNLOAD_VERSION_CODE, selectedUpdate.versionCode)
                .putBoolean(KEY_DOWNLOAD_IS_DELTA, useDelta)
                .apply()
            mutableState.value = mutableState.value.copy(
                isDownloading = true,
                downloadProgress = 0,
                downloadComplete = false,
                downloadedVersionCode = selectedUpdate.versionCode,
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

    fun hasShizukuInstallPermission(): Boolean = try {
        Shizuku.pingBinder() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun requestShizukuInstallPermission() {
        if (!try { Shizuku.pingBinder() && !Shizuku.isPreV11() } catch (_: Throwable) { false }) {
            mutableState.value = mutableState.value.copy(
                message = appContext.getString(com.android.launcher3.R.string.software_update_shizuku_required),
            )
            return
        }
        try {
            Shizuku.requestPermission(SHIZUKU_INSTALL_PERMISSION_REQUEST)
        } catch (exception: Throwable) {
            Log.w(TAG, "Could not request Shizuku install permission", exception)
            mutableState.value = mutableState.value.copy(
                message = appContext.getString(com.android.launcher3.R.string.software_update_shizuku_required),
            )
        }
    }

    fun installDownloadedUpdate(): Job = scope.launch {
        if (!apkFile.isFile) {
            mutableState.value = mutableState.value.copy(
                isInstalling = false,
                message = appContext.getString(com.android.launcher3.R.string.software_update_download_failed),
            )
            return@launch
        }

        if (!hasMatchingSigningCertificate()) {
            mutableState.value = mutableState.value.copy(
                isInstalling = false,
                message = appContext.getString(com.android.launcher3.R.string.software_update_signature_mismatch),
            )
            return@launch
        }

        val shizukuAvailable = try {
            Shizuku.pingBinder() && !Shizuku.isPreV11()
        } catch (_: Throwable) {
            false
        }
        if (shizukuAvailable && !hasShizukuInstallPermission()) {
            requestShizukuInstallPermission()
            return@launch
        }

        mutableState.value = mutableState.value.copy(
            isInstalling = true,
            installComplete = false,
            message = null,
        )

        if (hasShizukuInstallPermission()) {
            installWithShizuku()
        } else {
            installWithAndroidPackageInstaller()
        }
    }

    private fun installWithShizuku() {
        val escapedPath = apkFile.absolutePath.replace("'", "'\\''")
        val command = "cp '$escapedPath' /data/local/tmp/shashwat-launcher-update.apk || exit \$?; " +
            "pm install -r -d --user 0 /data/local/tmp/shashwat-launcher-update.apk; " +
            "status=\$?; rm -f /data/local/tmp/shashwat-launcher-update.apk; exit \$status"
        try {
            val newProcess = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            )
            newProcess.isAccessible = true
            val process = newProcess.invoke(
                null,
                arrayOf("/system/bin/sh", "-c", command),
                null,
                null,
            ) as Process
            val exitCode = process.waitFor()
            process.inputStream.close()
            process.errorStream.close()
            process.outputStream.close()
            if (exitCode == 0) {
                updateInstallComplete()
            } else {
                mutableState.value = mutableState.value.copy(
                    isInstalling = false,
                    installComplete = false,
                    message = appContext.getString(com.android.launcher3.R.string.software_update_package_conflict),
                )
            }
        } catch (exception: Throwable) {
            Log.e(TAG, "Could not install with Shizuku", exception)
            mutableState.value = mutableState.value.copy(
                isInstalling = false,
                installComplete = false,
                message = appContext.getString(com.android.launcher3.R.string.software_update_install_failed),
            )
        }
    }

    private fun installWithAndroidPackageInstaller() {
        var sessionId: Int? = null
        val packageInstaller = appContext.packageManager.packageInstaller
        try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                appPackageName = appContext.packageName
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    setAllowDowngrade(true)
                    installFlags = installFlags or PackageManager.INSTALL_ALLOW_DOWNGRADE
                }
            }
            sessionId = packageInstaller.createSession(params)
            val session = packageInstaller.openSession(sessionId)
            try {
                session.openWrite("ShashwatLauncher.apk", 0, apkFile.length()).use { output ->
                    apkFile.inputStream().use { input ->
                        input.copyTo(output)
                    }
                    session.fsync(output)
                }
                val statusIntent = Intent(appContext, UpdateCheckReceiver::class.java).apply {
                    action = ACTION_UPDATE_INSTALL_STATUS
                }
                val statusPendingIntent = PendingIntent.getBroadcast(
                    appContext,
                    UPDATE_INSTALL_REQUEST_CODE,
                    statusIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(statusPendingIntent.intentSender)
            } finally {
                session.close()
            }
        } catch (exception: Exception) {
            sessionId?.let { runCatching { packageInstaller.abandonSession(it) } }
            Log.e(TAG, "Could not start the package installer session", exception)
            mutableState.value = mutableState.value.copy(
                isInstalling = false,
                installComplete = false,
                message = appContext.getString(com.android.launcher3.R.string.software_update_package_conflict),
            )
        }
    }

    private fun hasMatchingSigningCertificate(): Boolean {
        return try {
            val packageName = appContext.packageName
            val signatureFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val archiveInfo = appContext.packageManager.getPackageArchiveInfo(
                apkFile.absolutePath,
                signatureFlags,
            ) ?: return false

            val installedInfo = appContext.packageManager.getPackageInfo(
                packageName,
                signatureFlags,
            )

            val archiveSignatures = signingCertificateDigests(archiveInfo)
            val installedSignatures = signingCertificateDigests(installedInfo)
            archiveSignatures.isNotEmpty() &&
                installedSignatures.isNotEmpty() &&
                archiveSignatures == installedSignatures
        } catch (exception: Exception) {
            Log.w(TAG, "Could not verify APK signing certificates", exception)
            false
        }
    }

    private fun signingCertificateDigests(packageInfo: android.content.pm.PackageInfo): Set<String> {
        val certificates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.signingInfo?.apkContentsSigners?.map { it.toByteArray() }
        } else {
            packageInfo.signatures?.map { it.toByteArray() }
        }.orEmpty()
        val digest = MessageDigest.getInstance("SHA-256")
        return certificates.map {
            digest.digest(it).joinToString("") { byte ->
                (byte.toInt() and 0xff).toString(16).padStart(2, '0')
            }
        }.toSet()
    }

    fun unknownSourcesSettingsIntent(): Intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appContext.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun updateInstallMessage(message: String) {
        mutableState.value = mutableState.value.copy(
            isInstalling = false,
            installComplete = false,
            message = message,
        )
    }

    fun updateInstallComplete() {
        deleteCachedUpdate()
        mutableState.value = mutableState.value.copy(
            isInstalling = false,
            installComplete = true,
            downloadComplete = false,
            downloadedVersionCode = null,
            message = appContext.getString(com.android.launcher3.R.string.software_update_install_complete),
        )
    }

    fun setUpdateChannel(channel: String) {
        val normalized = channel.lowercase().takeIf {
            it in setOf("stable", "beta", "alpha", "nightly")
        } ?: "stable"
        preferences.edit().putString(KEY_UPDATE_CHANNEL, normalized).apply()
        mutableState.value = mutableState.value.copy(updateChannel = normalized)
        checkForUpdates()
    }

    fun setWifiOnly(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_WIFI_ONLY, enabled).apply()
        mutableState.value = mutableState.value.copy(wifiOnly = enabled)
    }

    fun setChargingOnly(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_CHARGING_ONLY, enabled).apply()
        mutableState.value = mutableState.value.copy(chargingOnly = enabled)
    }

    private fun isOnUnmeteredNetwork(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun isCharging(): Boolean {
        val batteryStatus = appContext.registerReceiver(
            null,
            android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED),
        )
        val status = batteryStatus?.getIntExtra(
            BatteryManager.EXTRA_STATUS,
            BatteryManager.BATTERY_STATUS_UNKNOWN,
        ) ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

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
                    if (preferences.getBoolean(KEY_DOWNLOAD_IS_DELTA, false)) {
                        try {
                            val oldApk = File(appContext.packageManager.getApplicationInfo(
                                appContext.packageName,
                                0,
                            ).sourceDir)
                            BsdiffPatcher.apply(oldApk, patchFile, apkFile)
                            patchFile.delete()
                        } catch (exception: Exception) {
                            patchFile.delete()
                            deleteCachedUpdate()
                            mutableState.value = mutableState.value.copy(
                                isDownloading = false,
                                message = appContext.getString(com.android.launcher3.R.string.software_update_delta_failed),
                            )
                            return
                        } finally {
                            preferences.edit().remove(KEY_DOWNLOAD_IS_DELTA).apply()
                        }
                    }
                    if (!apkFile.isFile) {
                        preferences.edit().remove(KEY_DOWNLOAD_VERSION_CODE).apply()
                    }
                    mutableState.value = mutableState.value.copy(
                        isDownloading = false,
                        downloadProgress = 100,
                        downloadComplete = apkFile.isFile,
                        downloadedVersionCode = if (apkFile.isFile) {
                            preferences.getLong(KEY_DOWNLOAD_VERSION_CODE, INVALID_VERSION_CODE)
                        } else {
                            null
                        },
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

    private fun fetchReleases(
        adminState: app.lawnchair.admin.RemoteAdminState,
    ): List<LauncherUpdate> {
        val connection = URL("$GITHUB_RELEASES_URL?per_page=10&t=${System.currentTimeMillis()}")
            .openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = NETWORK_TIMEOUT_MS
            connection.readTimeout = NETWORK_TIMEOUT_MS
            connection.useCaches = false
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connection.setRequestProperty("User-Agent", "Shashwat-Launcher-Updater")
            connection.setRequestProperty("Cache-Control", "no-cache, no-store")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Update check returned HTTP ${connection.responseCode}")
            }
            val releasesJson = JSONArray(connection.inputStream.use { readLimited(it, MAX_VERSION_JSON_BYTES) })

            val parsed = mutableListOf<LauncherUpdate>()
            for (index in 0 until releasesJson.length()) {
                val release = releasesJson.optJSONObject(index) ?: continue
                if (release.optBoolean("draft")) continue

                val body = release.optString("body")
                val versionCode = RELEASE_VERSION_CODE.find(body)?.groupValues?.get(1)?.toLongOrNull()
                    ?: continue
                if (versionCode < 1L) continue

                val assets = release.optJSONArray("assets") ?: continue
                val apkAsset = (0 until assets.length())
                    .map { assets.getJSONObject(it) }
                    .firstOrNull { it.optString("name") == APK_ASSET_NAME }
                    ?: (0 until assets.length())
                        .map { assets.getJSONObject(it) }
                        .filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
                        .singleOrNull()
                val apkUrl = apkAsset?.optString("browser_download_url")?.trim().orEmpty()
                if (!isAllowedDownloadUrl(apkUrl)) continue

                val fromCode = installedVersionCode()
                val deltaAsset = (0 until assets.length())
                    .map { assets.getJSONObject(it) }
                    .firstOrNull {
                        it.optString("name").contains(
                            ".from.$fromCode.",
                            ignoreCase = true,
                        ) && it.optString("name").endsWith(".bsdiff", ignoreCase = true)
                    }
                val deltaUrl = deltaAsset?.optString("browser_download_url")?.trim().orEmpty()
                    .takeIf { isAllowedDownloadUrl(it) }.orEmpty()

                parsed += LauncherUpdate(
                    versionCode = versionCode,
                    versionName = RELEASE_VERSION_NAME.find(body)?.groupValues?.get(1)
                        ?.take(MAX_VERSION_NAME_LENGTH)
                        ?: release.optString("tag_name", versionCode.toString()).take(MAX_VERSION_NAME_LENGTH),
                    changelog = body.replace(RELEASE_METADATA_LINES, "").trim().take(MAX_CHANGELOG_LENGTH),
                    apkUrl = apkUrl,
                    channel = RELEASE_CHANNEL.find(body)?.groupValues?.get(1)?.lowercase()
                        ?: if (release.optBoolean("prerelease")) "beta" else "stable",
                    isLatest = false,
                    deltaUrl = deltaUrl,
                )
            }
            if (parsed.isEmpty()) throw IOException("No published launcher APK releases were found")

            var selectedChannel = adminState.targetChannel
                .takeIf { it in setOf("stable", "beta", "alpha", "nightly") }
                ?: mutableState.value.updateChannel
            if (!adminState.betaEnabled &&
                selectedChannel in setOf("beta", "alpha", "nightly")
            ) {
                selectedChannel = "stable"
            }
            var channelReleases = parsed.filter { release ->
                release.channel == selectedChannel ||
                    (selectedChannel == "stable" && release.channel == "stable")
            }
            adminState.minimumVersionCode?.let { minimumVersionCode ->
                channelReleases = channelReleases.filter {
                    it.versionCode >= minimumVersionCode
                }
            }
            if (selectedChannel == "stable") {
                adminState.stableVersionCode?.let { stableVersionCode ->
                    channelReleases = channelReleases.filter {
                        it.versionCode == stableVersionCode
                    }
                }
            }
            if (adminState.targetVersionCode != null) {
                channelReleases = channelReleases.filter {
                    it.versionCode == adminState.targetVersionCode
                }
            }
            if (adminState.minimumAndroidSdk != null &&
                Build.VERSION.SDK_INT < adminState.minimumAndroidSdk
            ) {
                channelReleases = emptyList()
            }
            if (adminState.rolloutPercentage < 100) {
                val rolloutId = preferences.getString(KEY_ROLLOUT_ID, null)
                    ?: UUID.randomUUID().toString().also {
                        preferences.edit().putString(KEY_ROLLOUT_ID, it).apply()
                    }
                val rolloutHash = MessageDigest.getInstance("SHA-256")
                    .digest(rolloutId.toByteArray(Charsets.UTF_8))
                    .fold(0) { value, byte -> (value * 31 + (byte.toInt() and 0xff)) and 0x7fffffff }
                val included = (rolloutHash % 100) < adminState.rolloutPercentage
                if (!included) channelReleases = emptyList()
            }
            if (channelReleases.isEmpty()) throw IOException("No $selectedChannel launcher releases were found")

            val highestCode = channelReleases.maxOf { it.versionCode }
            return channelReleases
                .sortedWith(compareByDescending<LauncherUpdate> { it.versionCode }.thenByDescending { it.isLatest })
                .map { release ->
                    release.copy(isLatest = release.versionCode == highestCode)
                }
        } finally {
            connection.disconnect()
        }
    }

    private fun installedVersionCode(): Long = BuildConfig.VERSION_CODE.toLong()

    private fun hasInternetConnection(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun registerNetworkCallback() {
        connectivityManager.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (hasInternetConnection()) {
                        checkForUpdatesIfDue()
                    }
                }
            },
        )
    }

    private fun deleteCachedUpdate() {
        val downloadId = preferences.getLong(KEY_DOWNLOAD_ID, INVALID_DOWNLOAD_ID)
        if (downloadId != INVALID_DOWNLOAD_ID) downloadManager.remove(downloadId)
        if (apkFile.exists() && !apkFile.delete()) {
            Log.w(TAG, "Could not delete cached launcher update APK: ${apkFile.absolutePath}")
            return
        }
        patchFile.delete()
        preferences.edit()
            .remove(KEY_DOWNLOAD_ID)
            .remove(KEY_DOWNLOAD_VERSION_CODE)
            .remove(KEY_DOWNLOAD_IS_DELTA)
            .apply()
        mutableState.value = mutableState.value.copy(
            isDownloading = false,
            downloadProgress = null,
            downloadComplete = false,
            downloadedVersionCode = null,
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
        private const val GITHUB_RELEASES_URL =
            "https://api.github.com/repos/Shashwat7181/SHASH_Launcher/releases"
        private const val APK_ASSET_NAME = "ShashwatLauncher.1.0.play.release.apk"
        private val RELEASE_VERSION_CODE = Regex("""(?im)^Version code:\s*(\d+)\s*$""")
        private val RELEASE_VERSION_NAME = Regex("""(?im)^Version name:\s*(.+?)\s*$""")
        private val RELEASE_CHANNEL = Regex("""(?im)^Channel:\s*(stable|beta|alpha|nightly)\s*$""")
        private val RELEASE_METADATA_LINES = Regex("""(?im)^Version (?:code|name):.*(?:\r?\n)?""")
        private const val PREFERENCES_NAME = "software_update"
        private const val KEY_DOWNLOAD_ID = "download_id"
        private const val KEY_DOWNLOAD_VERSION_CODE = "download_version_code"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check"
        private const val KEY_UPDATE_CHANNEL = "update_channel"
        private const val KEY_WIFI_ONLY = "download_wifi_only"
        private const val KEY_CHARGING_ONLY = "download_charging_only"
        private const val KEY_DOWNLOAD_IS_DELTA = "download_is_delta"
        private const val KEY_ROLLOUT_ID = "rollout_install_id"
        private const val APK_FILE_NAME = "shashwat-launcher-update.apk"
        private const val PATCH_FILE_NAME = "shashwat-launcher-update.bsdiff"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        const val ACTION_UPDATE_INSTALL_STATUS = "app.lawnchair.update.INSTALL_STATUS"
        private const val INVALID_DOWNLOAD_ID = -1L
        private const val INVALID_VERSION_CODE = -1L
        private const val NETWORK_TIMEOUT_MS = 5_000
        private const val AUTOMATIC_CHECK_INTERVAL_MS = 48L * 60L * 60L * 1_000L
        private const val AUTOMATIC_RETRY_INTERVAL_MS = 4L * 60L * 60L * 1_000L
        private const val AUTOMATIC_CHECK_WINDOW_MS = 60L * 60L * 1_000L
        private const val UPDATE_CHECK_REQUEST_CODE = 7181
        private const val UPDATE_INSTALL_REQUEST_CODE = 7182
        private const val SHIZUKU_INSTALL_PERMISSION_REQUEST = 7183
        private const val MAX_VERSION_JSON_BYTES = 512 * 1024
        private const val MAX_VERSION_NAME_LENGTH = 100
        private const val MAX_CHANGELOG_LENGTH = 8_000
        private const val DOWNLOAD_POLL_INTERVAL_MS = 500L
        private val ALLOWED_DOWNLOAD_HOSTS = setOf(
            "github.com",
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
