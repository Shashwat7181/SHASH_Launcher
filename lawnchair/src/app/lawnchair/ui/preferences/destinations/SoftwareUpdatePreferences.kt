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
import app.lawnchair.ui.ModalBottomSheetContent
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.util.LocalBottomSheetHandler
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.preferences.components.layout.TwoTabPreferenceLayout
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
    val bottomSheetHandler = LocalBottomSheetHandler.current

    LaunchedEffect(state.isDownloading, state.isInstalling, state.downloadProgress) {
        when {
            state.isDownloading -> {
                bottomSheetHandler.show {
                    ModalBottomSheetContent(
                        title = { Text(stringResource(R.string.software_update_download_title)) },
                        buttons = {},
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                        ) {
                            LinearProgressIndicator(
                                progress = { (state.downloadProgress ?: 0) / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = stringResource(
                                    R.string.software_update_progress,
                                    state.downloadProgress ?: 0,
                                ),
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
            }

            state.isInstalling -> {
                bottomSheetHandler.show {
                    ModalBottomSheetContent(
                        title = { Text(stringResource(R.string.software_update_installing)) },
                        buttons = {},
                    ) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    }
                }
            }

            else -> bottomSheetHandler.hide()
        }
    }

    LaunchedEffect(manager) {
        manager.checkForUpdates()
    }

    TwoTabPreferenceLayout(
        label = stringResource(R.string.software_update),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
        firstPageLabel = stringResource(R.string.software_update_tab),
        firstPageContent = {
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
                ClickablePreference(
                    label = stringResource(R.string.software_update_channel),
                    subtitle = state.updateChannel.replaceFirstChar { it.titlecase() },
                    onClick = {
                        val channels = listOf("stable", "beta", "alpha", "nightly")
                        val next = channels[(channels.indexOf(state.updateChannel) + 1) % channels.size]
                        manager.setUpdateChannel(next)
                    },
                )
                ClickablePreference(
                    label = stringResource(R.string.software_update_wifi_only),
                    subtitle = if (state.wifiOnly) {
                        stringResource(R.string.software_update_wifi_only_enabled)
                    } else {
                        "Off"
                    },
                    onClick = { manager.setWifiOnly(!state.wifiOnly) },
                )
                ClickablePreference(
                    label = stringResource(R.string.software_update_charging_only),
                    subtitle = if (state.chargingOnly) {
                        stringResource(R.string.software_update_charging_only_enabled)
                    } else {
                        "Off"
                    },
                    onClick = { manager.setChargingOnly(!state.chargingOnly) },
                )
            }

            state.update?.let { update ->
                PreferenceGroup(
                    heading = if (update.versionCode > state.currentVersionCode) {
                        stringResource(R.string.software_update_changelog)
                    } else {
                        stringResource(R.string.software_update_installed)
                    },
                ) {
                    PreferenceTemplate(
                        title = {
                            Text(
                                if (update.versionCode > state.currentVersionCode) {
                                    stringResource(R.string.software_update_available, update.versionName)
                                } else {
                                    "${update.versionName} • Build ${update.versionCode}"
                                },
                            )
                        },
                        description = {
                            Text(
                                update.changelog.ifBlank {
                                    if (update.versionCode == state.currentVersionCode) {
                                        stringResource(R.string.software_update_installed)
                                    } else {
                                        stringResource(R.string.software_update_download_unavailable)
                                    }
                                },
                            )
                        },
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

                        state.downloadComplete && state.downloadedVersionCode == update.versionCode -> {
                            ClickablePreference(
                                label = stringResource(R.string.software_update_install),
                                onClick = { manager.installDownloadedUpdate() },
                            )
                        }

                        update.apkUrl.isNotBlank() -> {
                            ClickablePreference(
                                label = if (update.versionCode == state.currentVersionCode) {
                                    stringResource(R.string.software_update_reinstall)
                                } else {
                                    stringResource(R.string.software_update_download)
                                },
                                onClick = { manager.downloadUpdate(update) },
                            )
                        }

                        else -> {
                            PreferenceTemplate(
                                title = { Text(stringResource(R.string.software_update_download_unavailable)) },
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
        },
        secondPageLabel = stringResource(R.string.software_update_downgrade_tab),
        secondPageContent = {
            val previousRelease = state.releases
                .filter { it.versionCode < state.currentVersionCode }
                .maxByOrNull { it.versionCode }
            if (previousRelease == null) {
                PreferenceGroup {
                    PreferenceTemplate(
                        title = {
                            Text(
                                if (state.releases.isEmpty()) {
                                    stringResource(R.string.software_update_not_checked)
                                } else {
                                    stringResource(R.string.software_update_no_previous_build)
                                },
                            )
                        },
                    )
                }
            } else {
                PreferenceGroup(heading = stringResource(R.string.software_update_version_history)) {
                    listOf(previousRelease).forEach { release ->
                            val badges = buildList {
                                if (release.isLatest) add("Latest")
                                if (release.channel == "stable") add("Stable")
                                if (release.channel == "beta") add("Beta")
                                if (release.channel == "alpha") add("Alpha")
                                if (release.channel == "nightly") add("Nightly")
                                if (release.versionCode == state.currentVersionCode) add("Installed")
                            }.joinToString(" • ")

                            if (release.versionCode == state.currentVersionCode) {
                                if (state.downloadComplete &&
                                    state.downloadedVersionCode == release.versionCode
                                ) {
                                    ClickablePreference(
                                        label = stringResource(R.string.software_update_install),
                                        subtitle = "$badges • Build ${release.versionCode}",
                                        onClick = { manager.installDownloadedUpdate() },
                                    )
                                } else {
                                    ClickablePreference(
                                        label = stringResource(R.string.software_update_reinstall),
                                        subtitle = "$badges • Build ${release.versionCode}",
                                        onClick = { manager.downloadUpdate(release) },
                                    )
                                }
                            } else if (state.downloadComplete &&
                                state.downloadedVersionCode == release.versionCode
                            ) {
                                ClickablePreference(
                                    label = stringResource(R.string.software_update_install),
                                    subtitle = "$badges • Build ${release.versionCode}",
                                    onClick = { manager.installDownloadedUpdate() },
                                )
                            } else {
                                ClickablePreference(
                                    label = stringResource(R.string.software_update_downgrade),
                                    subtitle = "${release.versionName} • Build ${release.versionCode}",
                                    onClick = { manager.downloadUpdate(release) },
                                )
                            }
                        }
                }
            }
        },
    )
}
