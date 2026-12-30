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

package app.lawnchair.ui.preferences.destinations

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.update.SoftwareUpdateManager
import com.android.launcher3.BuildConfig
import com.android.launcher3.R

private const val TAG = "SoftwareUpdateScreen"
private const val WEBSITE_URL = "https://shashwatmishra.ai.studio"

@Composable
fun SoftwareUpdatePreferences(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val manager = SoftwareUpdateManager.getInstance(context)
    val state by manager.state.collectAsStateWithLifecycle()

    LaunchedEffect(manager) {
        manager.checkForUpdates()
    }

    PreferenceLayout(
        label = stringResource(R.string.software_update),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        PreferenceGroup {
            PreferenceTemplate(
                title = {
                    Text(
                        stringResource(
                            R.string.software_update_current_version,
                            BuildConfig.VERSION_DISPLAY_NAME,
                            BuildConfig.VERSION_CODE,
                        ),
                    )
                },
                description = {
                    val availableUpdate = state.update?.takeIf { it.versionCode > state.currentVersionCode }
                    Text(
                        state.message ?: availableUpdate?.let {
                            stringResource(R.string.software_update_available, it.versionName)
                        } ?: stringResource(R.string.software_update_not_checked),
                    )
                },
            )
            ClickablePreference(
                label = if (state.isChecking) {
                    stringResource(R.string.software_update_checking)
                } else {
                    stringResource(R.string.software_update_check)
                },
                onClick = { manager.checkForUpdates() },
            )
            state.message?.let { message ->
                PreferenceTemplate(title = { Text(message) })
            }
        }

        state.update?.takeIf { it.versionCode > state.currentVersionCode }?.let { update ->
            PreferenceGroup(heading = stringResource(R.string.software_update_changelog)) {
                PreferenceTemplate(
                    title = { Text(stringResource(R.string.software_update_available, update.versionName)) },
                    description = { Text(update.changelog.ifBlank { stringResource(R.string.software_update_download_unavailable) }) },
                )
                when {
                    state.isDownloading -> {
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            LinearProgressIndicator(
                                progress = { (state.downloadProgress ?: 0) / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = stringResource(R.string.software_update_progress, state.downloadProgress ?: 0),
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }

                    state.downloadComplete -> {
                        ClickablePreference(
                            label = stringResource(R.string.software_update_install),
                            onClick = {
                                if (!context.packageManager.canRequestPackageInstalls()) {
                                    context.startActivity(manager.unknownSourcesSettingsIntent())
                                } else {
                                    try {
                                        context.startActivity(manager.installDownloadedUpdate())
                                    } catch (exception: Exception) {
                                        Log.e(TAG, "Could not open the package installer", exception)
                                    }
                                }
                            },
                        )
                    }

                    update.versionCode > state.currentVersionCode && update.apkUrl.isNotBlank() -> {
                        ClickablePreference(
                            label = stringResource(R.string.software_update_download),
                            onClick = { manager.downloadUpdate() },
                        )
                    }

                    update.versionCode > state.currentVersionCode -> {
                        PreferenceTemplate(
                            title = { Text(stringResource(R.string.software_update_download_unavailable)) },
                        )
                    }
                }
            }
        }

        if (state.releases.isNotEmpty()) {
            PreferenceGroup(heading = stringResource(R.string.software_update_version_history)) {
                state.releases.forEach { release ->
                    val badges = buildList {
                        if (release.isLatest) add("Latest")
                        if (release.channel == "stable") add("Stable")
                        if (release.channel == "beta") add("Beta")
                        if (release.channel == "alpha") add("Alpha")
                        if (release.channel == "nightly") add("Nightly")
                        if (release.versionCode == state.currentVersionCode) add("Installed")
                    }.joinToString("  •  ")
                    val actionLabel = when {
                        release.versionCode == state.currentVersionCode ->
                            stringResource(R.string.software_update_installed)
                        release.versionCode < state.currentVersionCode ->
                            stringResource(R.string.software_update_downgrade)
                        else -> stringResource(R.string.software_update_download)
                    }
                    if (release.versionCode == state.currentVersionCode) {
                        PreferenceTemplate(
                            title = { Text(release.versionName) },
                            description = { Text("$badges • Build ${release.versionCode}") },
                        )
                    } else if (state.downloadComplete &&
                        state.downloadedVersionCode == release.versionCode
                    ) {
                        ClickablePreference(
                            label = stringResource(R.string.software_update_install),
                            subtitle = "$badges • Build ${release.versionCode}",
                            onClick = {
                                if (!context.packageManager.canRequestPackageInstalls()) {
                                    context.startActivity(manager.unknownSourcesSettingsIntent())
                                } else {
                                    try {
                                        context.startActivity(manager.installDownloadedUpdate())
                                    } catch (exception: Exception) {
                                        Log.e(TAG, "Could not open the package installer", exception)
                                    }
                                }
                            },
                        )
                    } else {
                        ClickablePreference(
                            label = actionLabel,
                            subtitle = "$badges • Build ${release.versionCode}",
                            onClick = { manager.downloadUpdate(release) },
                        )
                    }
                }
            }
        }

        PreferenceGroup {
            ClickablePreference(
                label = stringResource(R.string.software_update_website),
                subtitle = WEBSITE_URL,
                onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WEBSITE_URL)))
                    } catch (exception: Exception) {
                        Log.e(TAG, "Could not open the launcher website", exception)
                    }
                },
            )
        }
    }
}
