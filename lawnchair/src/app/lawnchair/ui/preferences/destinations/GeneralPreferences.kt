/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Custom modules & administration engine for Shashwat Launcher.
 */

/*
 * Copyright 2022, Lawnchair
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

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lawnchair.admin.LauncherConnection
import app.lawnchair.admin.RemoteAdminManager
import app.lawnchair.preferences.PreferenceAdapter
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences.preferenceManager
import app.lawnchair.preferences2.asState
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.theme.color.ColorOption
import app.lawnchair.theme.color.ColorStyle
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.LocalPreferenceInteractor
import app.lawnchair.ui.preferences.components.FontPreference
import app.lawnchair.ui.preferences.components.NavigationActionPreference
import app.lawnchair.ui.preferences.components.NotificationDotsPreference
import app.lawnchair.ui.preferences.components.ThemePreference
import app.lawnchair.ui.preferences.components.colorpreference.ColorContrastWarning
import app.lawnchair.ui.preferences.components.colorpreference.ColorPreference
import app.lawnchair.ui.preferences.components.controls.ListPreference
import app.lawnchair.ui.preferences.components.controls.ListPreferenceEntry
import app.lawnchair.ui.preferences.components.controls.ClickablePreference
import app.lawnchair.ui.preferences.components.controls.SwitchPreference
import app.lawnchair.ui.preferences.components.controls.WarningPreference
import app.lawnchair.ui.preferences.components.layout.ExpandAndShrink
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import app.lawnchair.ui.preferences.components.notificationDotsEnabled
import app.lawnchair.ui.preferences.components.notificationServiceEnabled
import app.lawnchair.ui.preferences.destinations.icons.ThemedIconsState
import app.lawnchair.ui.preferences.navigation.GeneralAdvancedIcons
import app.lawnchair.ui.preferences.navigation.GeneralIconPack
import app.lawnchair.ui.preferences.navigation.GeneralIconShape
import app.lawnchair.ui.preferences.navigation.GeneralThemedIcons
import com.android.launcher3.R
import com.android.launcher3.Utilities
import java.text.DateFormat
import java.util.Date

@Composable
fun GeneralPreferences(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = preferenceManager()
    val prefs2 = preferenceManager2()
    val adminManager = remember { RemoteAdminManager.getInstance(context) }
    val adminState by adminManager.state.collectAsStateWithLifecycle()
    val policyUrl = adminState.privacyPolicyUrl
    val policyVersion = adminState.privacyPolicyVersion
    val privacyPolicyAvailable = LauncherConnection.isPrivacyPolicyAvailable(policyUrl, policyVersion)
    var showTelemetryConsent by remember { mutableStateOf(false) }
    var diagnosticsEnabled by remember(policyUrl, policyVersion) {
        mutableStateOf(
            LauncherConnection.hasTelemetryConsent(context, policyUrl, policyVersion),
        )
    }
    val iconPacks by LocalPreferenceInteractor.current.iconPacks.collectAsStateWithLifecycle()
    val themedIconsAdapter = prefs.themedIcons.getAdapter()
    val drawerThemedIconsAdapter = prefs.drawerThemedIcons.getAdapter()
    val iconShapeAdapter = prefs2.iconShape.getAdapter()

    val currentIconPackName = iconPacks
        .find { it.packageName == preferenceManager().iconPackPackage.get() }
        ?.name
    val themedIconsState = ThemedIconsState.getForSettings(
        themedIcons = themedIconsAdapter.state.value,
        drawerThemedIcons = drawerThemedIconsAdapter.state.value,
    )
    val themedIconsSubtitle = stringResource(id = themedIconsState.labelResourceId)
    val iconShapeSubtitle = iconShapeEntries(context)
        .firstOrNull { it.value == iconShapeAdapter.state.value }
        ?.label?.invoke()
        ?: stringResource(id = R.string.custom)

    if (showTelemetryConsent) {
        AlertDialog(
            onDismissRequest = { showTelemetryConsent = false },
            title = { Text(stringResource(R.string.admin_privacy_consent_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.admin_privacy_consent_message))
                    TextButton(onClick = { openPrivacyPolicy(context, policyUrl) }) {
                        Text(stringResource(R.string.admin_privacy_policy_link))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        LauncherConnection.grantTelemetryConsent(context, policyUrl, policyVersion)
                        diagnosticsEnabled = true
                        showTelemetryConsent = false
                        LauncherConnection.reportConnection(context)
                    },
                ) {
                    Text(stringResource(R.string.admin_privacy_allow))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTelemetryConsent = false }) {
                    Text(stringResource(R.string.admin_privacy_decline))
                }
            },
        )
    }

    PreferenceLayout(
        backArrowVisible = !LocalIsExpandedScreen.current,
        label = stringResource(id = R.string.general_label),
        modifier = modifier,
    ) {
        PreferenceGroup {
            SwitchPreference(
                adapter = prefs.allowRotation.getAdapter(),
                label = stringResource(id = R.string.home_screen_rotation_label),
                description = stringResource(id = R.string.home_screen_rotation_description),
            )
        }
        PreferenceGroup(heading = stringResource(R.string.admin_control_sync)) {
            val lastSynced = if (adminState.lastSyncedAt == 0L) {
                stringResource(R.string.admin_never_synced)
            } else {
                DateFormat.getDateTimeInstance().format(Date(adminState.lastSyncedAt))
            }
            PreferenceTemplate(
                title = {
                    Text(stringResource(R.string.admin_last_synced, lastSynced, adminState.configVersion))
                },
                description = adminState.syncError?.let { error -> { Text(error) } },
            )
            ClickablePreference(
                label = if (adminState.isSyncing) {
                    stringResource(R.string.admin_syncing)
                } else {
                    stringResource(R.string.admin_sync_now)
                },
                onClick = {
                    adminManager.refresh()
                },
            )
        }
        PreferenceGroup(heading = stringResource(R.string.admin_privacy_title)) {
            SwitchPreference(
                checked = diagnosticsEnabled,
                onCheckedChange = { enabled ->
                    if (enabled) {
                        showTelemetryConsent = true
                    } else {
                        LauncherConnection.revokeTelemetryConsent(context)
                        diagnosticsEnabled = false
                    }
                },
                label = stringResource(R.string.admin_privacy_share_label),
                description = stringResource(
                    if (privacyPolicyAvailable) {
                        if (diagnosticsEnabled) {
                            R.string.admin_privacy_on_description
                        } else {
                            R.string.admin_privacy_off_description
                        }
                    } else {
                        R.string.admin_privacy_policy_missing
                    },
                ),
                enabled = privacyPolicyAvailable || diagnosticsEnabled,
            )
            if (privacyPolicyAvailable) {
                ClickablePreference(
                    label = stringResource(R.string.admin_privacy_policy_link),
                    onClick = { openPrivacyPolicy(context, policyUrl) },
                )
            }
        }
        ExpandAndShrink(visible = prefs2.enableFontSelection.asState().value) {
            PreferenceGroup(heading = stringResource(id = R.string.font_label)) {
                FontPreference(
                    fontPref = prefs.fontWorkspace,
                    label = stringResource(R.string.fontWorkspace),
                )
                FontPreference(
                    fontPref = prefs.fontHeading,
                    label = stringResource(R.string.fontHeading),
                )
                FontPreference(
                    fontPref = prefs.fontHeadingMedium,
                    label = stringResource(R.string.fontHeadingMedium),
                )
                FontPreference(
                    fontPref = prefs.fontBody,
                    label = stringResource(R.string.fontBody),
                )
                FontPreference(
                    fontPref = prefs.fontBodyMedium,
                    label = stringResource(R.string.fontBodyMedium),
                )
            }
        }

        private fun openPrivacyPolicy(context: Context, policyUrl: String) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(policyUrl)))
            } catch (exception: ActivityNotFoundException) {
                Toast.makeText(context, R.string.admin_privacy_open_failed, Toast.LENGTH_LONG).show()
            }
        }

        PreferenceGroup(
            modifier = Modifier,
            heading = stringResource(id = R.string.icons),
        ) {
            NavigationActionPreference(
                label = stringResource(id = R.string.icon_pack),
                destination = GeneralIconPack,
                subtitle = currentIconPackName,
            )
            NavigationActionPreference(
                label = stringResource(id = R.string.themed_icon_title),
                destination = GeneralThemedIcons,
                subtitle = themedIconsSubtitle,
            )
            NavigationActionPreference(
                label = stringResource(id = R.string.icon_shape_label),
                destination = GeneralIconShape(ShapeRoute.APP_SHAPE),
                subtitle = iconShapeSubtitle,
                endWidget = {
                    IconShapePreview(iconShape = iconShapeAdapter.state.value)
                },
            )
            NavigationActionPreference(
                label = stringResource(id = R.string.advanced_icon_settings_title),
                destination = GeneralAdvancedIcons,
            )
        }

        val accentColorAdapter = prefs2.accentColor.getAdapter()
        val showColorStyle = !(Utilities.ATLEAST_S && accentColorAdapter.state.value == ColorOption.SystemAccent) ||
            !Utilities.ATLEAST_S

        PreferenceGroup(heading = stringResource(id = R.string.colors)) {
            ThemePreference()
            ColorPreference(preference = prefs2.accentColor)
            ExpandAndShrink(visible = showColorStyle) {
                ColorStylePreference(prefs2.colorStyle.getAdapter())
            }
        }

        val notificationEnabled by remember { notificationDotsEnabled(context) }.collectAsStateWithLifecycle(initialValue = false)
        val serviceEnabled = notificationServiceEnabled()
        val showNotificationCountAdapter = prefs2.showNotificationCount.getAdapter()
        val showNotificationCount = showNotificationCountAdapter.state.value
        val dotColor = prefs2.notificationDotColor.asState().value
        val dotTextColor = prefs2.notificationDotTextColor.asState().value

        PreferenceGroup(heading = stringResource(id = R.string.notification_dots)) {
            NotificationDotsPreference(enabled = notificationEnabled, serviceEnabled = serviceEnabled)
            val canDisplayNotificationDot = notificationEnabled && serviceEnabled
            ExpandAndShrink(visible = canDisplayNotificationDot) {
                ColorPreference(preference = prefs2.notificationDotColor)
            }
            ExpandAndShrink(visible = canDisplayNotificationDot) {
                SwitchPreference(
                    adapter = showNotificationCountAdapter,
                    label = stringResource(id = R.string.show_notification_count),
                )
            }
            ExpandAndShrink(visible = canDisplayNotificationDot && showNotificationCount) {
                ColorPreference(preference = prefs2.notificationDotTextColor)
            }
            ExpandAndShrink(visible = canDisplayNotificationDot && showNotificationCount) {
                NotificationDotColorContrastWarnings(
                    dotColor = dotColor,
                    dotTextColor = dotTextColor,
                )
            }
        }
    }
}

@Composable
private fun ColorStylePreference(
    adapter: PreferenceAdapter<ColorStyle>,
    modifier: Modifier = Modifier,
) {
    val entries = remember {
        ColorStyle.values().map { mode ->
            ListPreferenceEntry(
                value = mode,
                label = { stringResource(id = mode.nameResourceId) },
            )
        }
    }

    ListPreference(
        adapter = adapter,
        entries = entries,
        label = stringResource(id = R.string.color_style_label),
        modifier = modifier,
    )
}

@Composable
private fun NotificationDotColorContrastWarnings(
    dotColor: ColorOption,
    dotTextColor: ColorOption,
    modifier: Modifier = Modifier,
) {
    val dotColorIsDynamic = when (dotColor) {
        is ColorOption.SystemAccent,
        is ColorOption.WallpaperPrimary,
        is ColorOption.Default,
        -> true

        else -> false
    }

    if (dotColorIsDynamic && dotTextColor !is ColorOption.Default) {
        WarningPreference(
            text = stringResource(id = R.string.notification_dots_color_contrast_warning_sometimes),
            modifier = modifier,
        )
    } else {
        ColorContrastWarning(
            foregroundColor = dotTextColor,
            backgroundColor = dotColor,
            text = stringResource(id = R.string.notification_dots_color_contrast_warning_always),
            modifier = modifier,
        )
    }
}
